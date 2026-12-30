/**
 * Copyright (C) 2008 Hal Hildebrand. All rights reserved.
 * 
 * This file is part of the Prime Mover Event Driven Simulation Framework.
 * 
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU Affero General Public License as published by the Free
 * Software Foundation, either version 3 of the License, or (at your option) any
 * later version.
 * 
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more
 * details.
 * 
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */

package com.hellblazer.primeMover.runtime;

import java.io.PrintStream;
import java.lang.ref.WeakReference;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicIntegerFieldUpdater;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.hellblazer.primeMover.api.Event;
import com.hellblazer.primeMover.api.EntityReference;
import com.hellblazer.primeMover.runtime.Devi.EvaluationResult;

/**
 * Represents the simulated event.
 * <p>
 * Event source tracking uses weak references to prevent memory leaks in long-running simulations.
 * When {@link Devi#setTrackEventSources(boolean)} is enabled, each event stores a weak reference
 * to its source event. This allows the garbage collector to reclaim completed events even when
 * newer events reference them in the source chain. As a result, {@link #printTrace()} may show
 * incomplete event chains if intermediate events have been garbage collected.
 * </p>
 * <p>
 * Event source tracking is intended for debugging and development purposes only and should not
 * be relied upon in production environments where complete event traces are required.
 * </p>
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 *
 */
public class EventImpl implements Cloneable, Comparable<EventImpl>, Event {
    private static final Logger       logger           = LoggerFactory.getLogger(EventImpl.class);
    private static final int          PENDING          = 0;
    private static final int          STARTED          = 1;
    private static final int          CANCELLED        = 2;

    private static final AtomicIntegerFieldUpdater<EventImpl> STATE = AtomicIntegerFieldUpdater.newUpdater(
    EventImpl.class, "state");
    /**
     * The arguments for the event, until it is done or cancelled
     */
    private Object[]                  arguments;
    /**
     * The caller of an event, if this is a blocking event
     */
    private volatile EventImpl        caller;
    /**
     * The continuation state of the event
     */
    private volatile Continuation     continuation;
    private final String              debugInfo;
    /**
     * The event
     */
    private final     int             event;
    /**
     * The entity which is the target of the event
     */
    private EntityReference reference;

    /**
     * Cached signature for the event, computed lazily on first access.
     * Cached to allow signature access even after clearReferences() is called.
     */
    private String cachedSignature;

    /**
     * The event that was the source of this event. Uses WeakReference to prevent memory
     * leaks in long event chains.
     */
    private final WeakReference<Event> sourceRef;

    /**
     * The instant in time when this event was raised
     */
    private volatile long time;

    /**
     * The order in which the controller was given this event, which orders events that have the same time
     */
    private long sequence;

    /**
     * PENDING until the event is evaluated or cancelled, whichever is first
     */
    private volatile int state = PENDING;

    /**
     * True once this has resumed an event that was blocked
     */
    private volatile boolean resumption;

    /**
     * The event as it was posted, if this is the continuation of it. Listeners only ever see that one.
     */
    private EventImpl origin;

    /**
     * The listeners were told that this event has finished. Guarded by this event, so that they hear of it once, and of
     * nothing after it.
     */
    private boolean reported;

    /**
     * The controller that queued this event, to tell when it is cancelled. Only while it can be, so that an event that
     * is held does not keep its controller alive.
     */
    private Devi controller;

    EventImpl(long time, Event sourceEvent, EntityReference reference, int ordinal, Object... arguments) {
        this(null, time, sourceEvent, reference, ordinal, arguments);
    }

    EventImpl(String debugInfo, long time, Event sourceEvent, EntityReference reference, int ordinal,
              Object... arguments) {
        assert reference != null;
        this.debugInfo = debugInfo;
        this.time = time;
        this.reference = reference;
        event = ordinal;
        this.arguments = arguments;
        sourceRef = sourceEvent == null ? null : new WeakReference<>(sourceEvent);
    }

    public EventImpl clone(long time) {
        EventImpl clone;
        try {
            clone = (EventImpl) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new IllegalStateException("[EventImpl] Clone operation not supported for event: " + this, e);
        }

        clone.continuation = null;
        clone.time = time;
        clone.state = PENDING;
        clone.resumption = false;
        clone.origin = origin();

        return clone;
    }

    /**
     * Cancel this event. Safe to call from any thread.
     * <p>
     * A blocking event, and the continuation of a blocked caller, cannot be cancelled: the caller would never resume.
     */
    @Override
    public boolean cancel() {
        if (caller != null || continuation != null || !STATE.compareAndSet(this, PENDING, CANCELLED)) {
            return false;
        }
        // The event may stay queued for a long time, so keep its signature but let go of the entity and arguments
        getSignature();
        reference = null;
        arguments = null;
        final var queuedBy = controller;
        controller = null;
        if (queuedBy != null) {
            queuedBy.eventCancelled(this);
        }
        return true;
    }

    /**
     * Events are ordered by time. Events with the same time are ordered by when they were posted.
     */
    @Override
    public int compareTo(EventImpl event) {
        final var byTime = Long.compare(time, event.time);
        return byTime != 0 ? byTime : Long.compare(sequence, event.sequence);
    }

    public EventImpl getCaller() {
        return caller;
    }

    public EntityReference getReference() {
        return reference;
    }

    @Override
    public String getSignature() {
        // The controller may clear the reference while another thread cancels the event
        final var target = reference;
        if (cachedSignature == null && target != null) {
            cachedSignature = target.__signatureFor(event);
        }
        final var signature = cachedSignature;
        return signature != null ? signature : "<unknown>";
    }

    @Override
    public Event getSource() {
        return sourceRef == null ? null : sourceRef.get();
    }

    @Override
    public long getTime() {
        return time;
    }

    /**
     * SUSPENDS the calling thread. Despite the setter-like name, this is not a
     * simple state mutation: it delegates to {@link Continuation#park}, which
     * parks the calling thread via {@link java.util.concurrent.locks.LockSupport#park()}
     * and returns only when {@link Continuation#resume()} unparks it.
     * <p>
     * Never call this method from a test's main thread (or any thread without a
     * resumer) - doing so parks that thread forever with no way to return. Call
     * it from a dedicated (virtual) thread and resume the returned continuation
     * from elsewhere, e.g. a controller's event loop.
     */
    public Object park(CompletableFuture<EvaluationResult> sailorMoon, EvaluationResult result) throws Throwable {
        return park(new Continuation(), sailorMoon, result);
    }

    Object park(Continuation newCont, CompletableFuture<EvaluationResult> sailorMoon, EvaluationResult result)
    throws Throwable {
        continuation = newCont;
        return newCont.park(sailorMoon, result);
    }

    /**
     * @return true if this did not run an event of its own, but resumed one that was blocked. That event has already
     * been counted.
     */
    public boolean isResumption() {
        return resumption;
    }

    @Override
    public boolean isCancelled() {
        return state == CANCELLED;
    }

    @Override
    public void printTrace() {
        printTrace(System.err);
    }

    @Override
    public void printTrace(PrintStream s) {
        // PrintStream is already thread-safe for concurrent writes
        s.println(this);
        var eventSource = getSource();
        while (eventSource != null) {
            s.println("\tat " + eventSource);
            eventSource = eventSource.getSource();
        }
    }

    /**
     * @param caller
     */
    public void setCaller(EventImpl caller) {
        this.caller = caller;
    }

    @Override
    public String toString() {
        return String.format("%s : %s%s%s", time, getSignature(), continuation == null ? "" : " : c",
                             debugInfo == null ? "" : " @ " + debugInfo);
    }

    /**
     * Get the continuation associated with this event. Made public to allow
     * blocking primitives in other packages to set return values.
     */
    public Continuation getContinuation() {
        return continuation;
    }

    Object invoke() throws Throwable {

        final var result = reference.__invoke(event, arguments);

        return result;
    }

    boolean isContinuation() {
        final var cont = continuation;
        return cont != null;
    }

    /**
     * Clears fields that hold strong references to allow garbage collection.
     * <p>
     * This method should be called by controller implementations after event processing is complete
     * and the event is no longer needed. It nulls out the {@code reference} (entity), {@code arguments}
     * and {@code caller} fields to break strong reference chains that would otherwise prevent garbage collection.
     * <p>
     * <b>When to call:</b>
     * <ul>
     *   <li>After {@link #invoke()} completes successfully</li>
     *   <li>After {@link Devi#recordEvent(EventImpl)} finishes</li>
     *   <li>Before discarding the event object from controller state</li>
     * </ul>
     * <p>
     * <b>Why this matters:</b> In long-running simulations, completed events can accumulate
     * if they remain reachable through controller data structures. Even if the event itself
     * becomes unreachable, strong references to entities and caller chains prevent garbage
     * collection. Calling this method breaks those chains, allowing the GC to reclaim memory.
     * <p>
     * <b>Note:</b> This is an internal cleanup method intended for controller implementations.
     * Do not call this method if the event may be used again (e.g., for retry or replay).
     */
    public void clearReferences() {
        // Whoever keeps the event can still ask what it was
        getSignature();
        reference = null;
        arguments = null;
        caller = null;
    }

    /**
     * @return false if the blocked event was abandoned, and does not resume
     */
    boolean proceed() {
        final var cont = continuation;
//        assert (cont != null &&
//                cont.isParked()) : "continuation != null: %s parked: %s".formatted(cont != null,
//                                                                                   cont == null ? false
//                                                                                                : cont.isParked());
        continuation = null;
        resumption = true;
        logger.trace("Continuing: {}", this);
        return cont.tryResume();
    }

    EventImpl resume(long currentTime, Object result, Throwable exception) {
        time = currentTime;
        final var current = continuation;
        if (current != null) {
            current.setReturnState(result, exception);
        }
        return this;
    }

    /**
     * @return the event that was posted: this one, or the one that this is a continuation of
     */
    EventImpl origin() {
        final var first = origin;
        return first == null ? this : first;
    }

    boolean isReported() {
        return reported;
    }

    void setReported() {
        reported = true;
    }

    long getSequence() {
        return sequence;
    }

    /**
     * The controller dropped this, and is not told if it is cancelled after that
     */
    void dropped() {
        controller = null;
    }

    void queuedBy(Devi controller, long sequence) {
        this.controller = controller;
        this.sequence = sequence;
    }

    /**
     * Mark the event as started, after which it cannot be cancelled.
     *
     * @return false if the event was cancelled, and so must not run
     */
    boolean start() {
        final var started = STATE.compareAndSet(this, PENDING, STARTED) || state != CANCELLED;
        if (started) {
            controller = null;
        }
        return started;
    }

    /**
     * Set the time for this event. Made public to allow blocking primitives
     * in other packages to schedule events at specific times.
     */
    public void setTime(long time) {
        this.time = time;
    }
}
