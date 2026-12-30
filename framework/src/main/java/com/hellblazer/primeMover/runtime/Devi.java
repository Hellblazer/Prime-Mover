/**
 * Copyright (C) 2008 Hal Hildebrand. All rights reserved.
 *
 * This file is part of the Prime Mover Event Driven Simulation Framework.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General
 * Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any
 * later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied
 * warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more
 * details.
 *
 * You should have received a copy of the GNU Affero General Public License along with this program. If not, see
 * <http://www.gnu.org/licenses/>.
 */

package com.hellblazer.primeMover.runtime;

import java.util.Objects;

import com.hellblazer.primeMover.api.Controller;
import com.hellblazer.primeMover.api.Event;
import com.hellblazer.primeMover.api.EventListener;
import com.hellblazer.primeMover.api.SimulationException;
import com.hellblazer.primeMover.api.EntityReference;
import com.hellblazer.primeMover.ControllerReport;

import java.util.HashSet;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The processor of events, the continuation of time. This is the central
 * control interface of PrimeMover.
 * <p>
 * <b>Execution</b>
 * <p>
 * A controller runs one event at a time, so entities need no synchronization among themselves. Events run on virtual
 * threads of the controller, never on the thread that calls the event loop, which waits. As long as no event blocks, all
 * events of a run share one thread. When one blocks, its thread parks with the event's stack, and another thread goes
 * on with the loop. An event stays on the same thread from its start to its end.
 * <p>
 * <b>What events share</b>
 * <p>
 * Because events share threads, what an event leaves on its thread is there for a later one: a {@link ThreadLocal} it
 * has set, or a lock it has not released. The controller of {@link Kairos}, the context class loader and the interrupt
 * status are set back after each event. The end of an event is not the end of its thread: use an {@link EventListener} to follow events.
 * <p>
 * <b>Thread-Safe Operations</b>
 * <table border="1">
 *   <tr><th>Operation</th><th>Thread-Safe?</th><th>Notes</th></tr>
 *   <tr><td>{@link #postEvent(EntityReference, int, Object...)}</td><td>Implementation-dependent</td><td>Subclasses override {@code post()} with their own thread-safety model</td></tr>
 *   <tr><td>{@link #getCurrentTime()}</td><td>Yes (volatile read)</td><td>Safe to call from any thread, but value may change between calls</td></tr>
 *   <tr><td>{@link #getCurrentEvent()}</td><td>No</td><td>Only safe during event processing from the current event's thread</td></tr>
 *   <tr><td>{@link #setCurrentTime(long)}</td><td>No</td><td>Must be called before simulation starts or from event processing</td></tr>
 *   <tr><td>{@link #advance(long)}</td><td>No</td><td>Only safe from the event processing context</td></tr>
 *   <tr><td>{@link #clear()}</td><td>No</td><td>Only safe when simulation is not running</td></tr>
 * </table>
 * <p>
 * <b>Event Processing Flow</b>
 * <ol>
 *   <li>The event is posted via {@code post(EventImpl)} (thread-safety depends on the subclass)</li>
 *   <li>The controller's event loop asks its {@link EventSource} for the next event, and sets the clock to its time</li>
 *   <li>The entity's method runs, and may block</li>
 *   <li>When it has finished, the event that waits for it, if there is one, is posted with its result</li>
 * </ol>
 * <p>
 * <b>Blocking Event Continuations</b>
 * <p>
 * When an event calls {@code Kronos.blockingSleep()} or similar blocking operations:
 * <ol>
 *   <li>{@link #postContinuingEvent} creates the event to wait for, and one that will carry on with the caller</li>
 *   <li>The first is posted, and the caller's thread passes the event loop on and parks</li>
 *   <li>When the event it waits for has finished, the second is posted with the result</li>
 *   <li>When that one's time comes, the caller's thread goes on from where it parked</li>
 * </ol>
 * Only an event can block. A blocking call from another thread fails with an {@link IllegalStateException}, also if an
 * event started that thread.
 * <p>
 * <b>External Synchronization Required For:</b>
 * <ul>
 *   <li>Modifying controller configuration during simulation ({@code setCurrentTime}, {@code setDebugEvents}, etc.)</li>
 *   <li>Accessing statistics or state from threads outside event processing</li>
 *   <li>Multiple threads posting events (depends on subclass {@code post()} implementation)</li>
 * </ul>
 * <p>
 * <b>Subclass Thread-Safety Responsibility</b>
 * <p>
 * Subclasses must implement {@code post(EventImpl)} with their own thread-safety model:
 * <ul>
 *   <li>{@link com.hellblazer.primeMover.controllers.SimulationController}: Single-threaded, no locking</li>
 *   <li>{@link com.hellblazer.primeMover.controllers.RealTimeController}: Thread-safe with {@code ReentrantLock}</li>
 *   <li>{@link com.hellblazer.primeMover.controllers.SteppingController}: Single-threaded, no locking</li>
 * </ul>
 * <p>
 * <b>Example Usage: Single-Threaded Event Posting</b>
 * <pre>{@code
 * var controller = new SimulationController();
 *
 * // Configuration must happen before simulation starts
 * controller.setCurrentTime(0);
 * controller.setEndTime(1_000_000);
 *
 * // Post initial events (single-threaded)
 * entity.someMethod(); // Transformed to post event
 *
 * // Run simulation (blocks until completion)
 * controller.eventLoop();
 *
 * // Read results after completion (safe)
 * long endTime = controller.getCurrentTime();
 * }</pre>
 * <p>
 * <b>Example Usage: Multi-Threaded Event Posting</b>
 * <pre>{@code
 * var controller = new RealTimeController("My Simulation");
 *
 * // Start animation thread
 * controller.start();
 *
 * // Other threads hand it their calls. An event method that is called without the controller bound to the thread fails
 * executor.submit(() -> controller.submit(() -> entity1.action()));
 * executor.submit(() -> controller.submit(() -> entity2.action()));
 *
 * // Stop and read statistics
 * controller.stop();
 * long events = controller.getTotalEvents();
 * }</pre>
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
abstract public class Devi implements Controller, AutoCloseable {
    private static final Logger logger = LoggerFactory.getLogger(Devi.class);
    // Not scoped values: on GraalVM 25 a virtual thread that has none bound can see those of other threads
    /**
     * Collects what the current thread posts during {@link #eventOf(Runnable)}
     */
    private static final ThreadLocal<Posted>             POSTED            = new ThreadLocal<>();
    private static final int                             MIN_SWEEP_SIZE    = 1024;
    private final    EventLoop                           loop              = new EventLoop(this);
    // Written by the event loop
    volatile         EventImpl                           caller;
    /** The events cancelled since cancelled events were last removed from the queue. */
    private final    AtomicLong                          cancellations     = new AtomicLong();
    volatile         EventImpl                           currentEvent;
    volatile         long                                currentTime       = 0;
    private          boolean                             debugEvents       = false;
    /** Null if there are none, so that events then cost only a check */
    private volatile EventListeners                      listeners;
    private          EventListener                       eventLog;
    private          boolean                             trackEventSources = false;
    private          long                                sequence          = 0;

    // Statistics, which any thread may read while events run
    private volatile String                              name              = "Simulation";
    private volatile long                                simulationStart   = 0;
    private volatile long                                simulationEnd     = 0;
    private final    AtomicLong                          totalEvents       = new AtomicLong();
    private final    Map<String, Long>                   spectrum          = new ConcurrentHashMap<>();
    private volatile boolean                             trackSpectrum     = false;

    /**
     * Advance the current time of the controller. The clock stops at {@link Long#MAX_VALUE}, which no event is after.
     *
     * @param duration
     * @throws IllegalArgumentException if the duration is negative
     */
    @Override
    public void advance(long duration) {
        if (duration < 0) {
            throw new IllegalArgumentException("[Devi] Duration cannot be negative: " + duration);
        }
        final var current = currentTime;
        currentTime = duration > Long.MAX_VALUE - current ? Long.MAX_VALUE : current + duration;
    }

    /**
     * Reinitialize the state of the controller
     *
     * @throws IllegalStateException if an event of the controller calls this
     */
    @Override
    public void clear() {
        if (currentEvent != null && isCalledFromEvent()) {
            throw new IllegalStateException("[Devi] An event cannot clear its own controller: " + getName());
        }
        currentTime = 0;
        caller = null;
        currentEvent = null;
    }

    /**
     * End the events that are blocked, and release the threads of this controller. A blocked event never resumes: the
     * call it is blocked in throws a {@link SimulationEnd}, so that its {@code finally} blocks run. They end one at a
     * time, in the order that they blocked. An event that is running is left to finish.
     * <p>
     * This waits up to five seconds in all for events to finish, and does not wait for an event that calls it. No event
     * starts after that. A simulation that still has events to run ends with a {@link SimulationEnd}, which
     * {@link com.hellblazer.primeMover.controllers.SteppingController} takes as the normal end.
     * <p>
     * If the current thread is interrupted, this ends the blocked events without waiting for them, and the thread stays
     * interrupted.
     */
    @Override
    public void close() throws Exception {
        loop.close();
    }

    /**
     * Answer the current event of the controller
     *
     * @return
     */
    @Override
    public Event getCurrentEvent() {
        return currentEvent;
    }

    /**
     * Answer the current instant in time of the controller
     *
     * @return
     */
    @Override
    public long getCurrentTime() {
        return currentTime;
    }

    /**
     * Set the current time of the controller
     *
     * @param time
     */
    @Override
    public void setCurrentTime(long time) {
        currentTime = time;
    }

    /**
     * Run the call at once and answer the one event it posts to this controller, so that the event can be cancelled.
     *
     * @param call posts exactly one non-blocking event, normally by calling an event method
     * @return the event posted
     * @throws IllegalStateException if the call posted no event, or more than one, or made a blocking call. Events
     *                               already posted stay scheduled.
     */
    public Event eventOf(Runnable call) {
        return eventOf(0, call);
    }

    /**
     * As {@link #eventOf(Runnable)}, with the event scheduled for the given delay from now. The current time does not
     * change. A call that names its own time, such as {@code runAt}, keeps that time.
     *
     * @param delay how long from now the event is to run
     * @param call  posts exactly one non-blocking event, normally by calling an event method
     * @return the event posted
     * @throws IllegalArgumentException if the delay is negative
     * @throws IllegalStateException    as for {@link #eventOf(Runnable)}
     */
    public Event eventOf(long delay, Runnable call) {
        if (delay < 0) {
            throw new IllegalArgumentException("[Devi] Delay cannot be negative: " + delay);
        }
        final var posted = new Posted(this, delay);
        final var enclosing = POSTED.get();
        POSTED.set(posted);
        try {
            call.run();
        } finally {
            if (enclosing == null) {
                POSTED.remove();
            } else {
                POSTED.set(enclosing);
            }
        }
        if (posted.count != 1) {
            throw new IllegalStateException("[Devi] Expected the call to post one event, but it posted " + posted.count);
        }
        return posted.event;
    }

    /**
     * @return true if the controller is collecting debug information as to the
     *         source of where the event was raised
     */
    @Override
    public boolean isDebugEvents() {
        return debugEvents;
    }

    /**
     * Configure the collecting of debug information for raised events. When debug
     * is enabled, the controller will record the source location where an event was
     * raised. The collection of debug information for events is expensive and
     * significantly impacts the performance of the simulation event processing.
     *
     * @param debug - true to trigger the collecting of event debug information
     */
    @Override
    public void setDebugEvents(boolean debug) {
        debugEvents = debug;
    }

    /**
     * @return true if the controller is tracking event sources
     */
    @Override
    public boolean isTrackEventSources() {
        return trackEventSources;
    }

    /**
     * Configure whether the controller will track the source event of a raised
     * event. An event refers to its source weakly, so tracking does not keep
     * processed events in memory, and a chain ends where its earlier events have
     * been garbage collected.
     *
     * @param track - true to track event sources
     */
    @Override
    public void setTrackEventSources(boolean track) {
        trackEventSources = track;
    }

    /**
     * Post the event to be evaluated. The event is blocking, meaning that it will
     * cause the caller to block execution until the event is processed, continuing
     * with the result of the blocking event
     *
     * @param entity    - the target of the event
     * @param event     - the event
     * @param arguments - the arguments to the event
     * @return
     * @throws IllegalStateException if this is not called from an event, as only an event can block
     * @throws Throwable
     */
    @Override
    public Object postContinuingEvent(EntityReference entity, int event, Object... arguments) throws Throwable {
        if (POSTED.get() != null) {
            throw new IllegalStateException("[Devi] A blocking call cannot be made inside eventOf");
        }
        return loop.block(entity, event, arguments);
    }

    /**
     * Post the event to be evaluated
     *
     * @param entity    - the target of the event
     * @param event     - the event event
     * @param arguments - the arguments to the event
     */
    @Override
    public void postEvent(EntityReference entity, int event, Object... arguments) {
        var time = currentTime;
        final var posted = POSTED.get();
        if (posted != null && posted.controller == this) {
            time += posted.delay;
        }
        postEvent(time, entity, event, arguments);
    }

    /**
     * Post the event to be evaluated at the specified instant in time
     *
     * @param time      - the instant in time the event is to be processed
     * @param entity    - the target of the event
     * @param event     - the event event
     * @param arguments - the arguments to the event
     */
    @Override
    public void postEvent(long time, EntityReference entity, int event, Object... arguments) {
        final var posting = createEvent(time, entity, event, arguments);
        post(posting);
        final var posted = POSTED.get();
        if (posted != null) {
            posted.add(this, posting);
        }
    }

    /**
     * Log each event as it starts, at info level. For a record of everything that happens to events, add an
     * {@link EventTrail} instead.
     *
     * @param log the logger, or null to stop logging
     */
    @Override
    public synchronized void setEventLogger(Logger log) {
        if (eventLog != null) {
            removeEventListener(eventLog);
        }
        eventLog = log == null ? null : new EventListener() {
            @Override
            public void started(Event event, long time) {
                log.info(event.toString());
            }
        };
        if (eventLog != null) {
            addEventListener(eventLog);
        }
    }

    @Override
    public synchronized void addEventListener(EventListener listener) {
        listeners = EventListeners.with(listeners, Objects.requireNonNull(listener, "listener cannot be null"));
    }

    @Override
    public synchronized void removeEventListener(EventListener listener) {
        listeners = EventListeners.without(listeners, listener);
    }

    protected EventImpl createEvent(long time, EntityReference entity, int event, Object... arguments) {
        final var running = trackEventSources ? currentEvent : null;
        Event sourceEvent = running == null ? null : running.origin();

        if (debugEvents) {
            // Use getName() instead of getCanonicalName() for reliable matching
            // getCanonicalName() can return null for anonymous/local classes
            // An inherited event method is a method of a superclass
            final var entityClassNames = new HashSet<String>();
            for (Class<?> c = entity.getClass(); c != Object.class && c != null; c = c.getSuperclass()) {
                entityClassNames.add(c.getName());
            }
            var frame = StackWalker.getInstance()
                                   .walk(stream -> stream.dropWhile(f -> !entityClassNames.contains(f.getClassName()))
                                                         .skip(1)
                                                         .findFirst()
                                                         .map(StackWalker.StackFrame::toStackTraceElement)
                                                         .orElse(null));
            if (frame != null) {
                return new EventImpl(frame.toString(), time, sourceEvent, entity, event, arguments);
            }
        }
        return new EventImpl(time, sourceEvent, entity, event, arguments);
    }

    /**
     * Drop any cancelled events from the head of the queue, and answer the next event without removing it.
     *
     * @return the next event, or null if there are none
     */
    protected static EventImpl peekPending(Queue<EventImpl> queue) {
        var head = queue.peek();
        while (head != null && head.isCancelled()) {
            queue.remove();
            head = queue.peek();
        }
        return head;
    }

    /**
     * Post a call to run as an event of this controller.
     */
    protected final void postCall(long time, Runnable call) {
        postEvent(time, StaticEntityReference.to(Kairos.RUN_METHOD), 0, call);
    }

    /**
     * Refuse an event for a time before that of the event now running, which would turn the clock back. For
     * controllers whose clock is the time of their events.
     *
     * @throws IllegalArgumentException if the event is in the past
     */
    protected final void requireNotPast(EventImpl event) {
        final var running = currentEvent;
        if (running != null && event.getTime() < running.getTime()) {
            throw new IllegalArgumentException(
            "[Devi] Cannot post " + event + ", before the running event " + running);
        }
    }

    /**
     * Number the event, see {@link #sequence(EventImpl)}, and add it to the queue. A cancelled event stays in the queue
     * until its time comes, so this first removes them all if more events have been cancelled since the last time than
     * half the queue holds. Small queues are left alone. Call this under the queue's lock, if it has one.
     *
     * @param queue - the queue of this controller
     * @param event - the event to add to it
     */
    protected final void enqueue(Queue<EventImpl> queue, EventImpl event) {
        final var size = queue.size();
        // Cancelled events that have left the queue are still counted. That is harmless: every sweep is paid for by as
        // many cancellations as half the events it looks at.
        if (size >= MIN_SWEEP_SIZE && cancellations.get() > size / 2) {
            // Reset first, so that an event cancelled by another thread during the sweep is not missed
            cancellations.set(0);
            queue.removeIf(EventImpl::isCancelled);
        }
        sequence(event);
        queue.add(event);
        eventPosted(event);
    }

    /**
     * Drop all queued events, for controllers that stop or are cleared. Listeners hear no more of them. Call this under
     * the queue's lock, if it has one.
     *
     * @param queue - the queue of this controller
     */
    protected final void drop(Queue<EventImpl> queue) {
        queue.forEach(EventImpl::dropped);
        queue.clear();
    }

    /**
     * Number the event in the order of posting, so that events with the same time run in that order. A controller's
     * {@code post} calls this before it queues the event, under its queue's lock if it has one.
     *
     * @param event - the event about to be queued
     */
    protected final void sequence(EventImpl event) {
        event.queuedBy(this, sequence++);
    }

    /**
     * The heart of the event processing loop. This is where the events are
     * evaluated. A cancelled event is ignored and leaves the clock as it was.
     *
     * @param next - the event to evaluate.
     * @throws SimulationException - if an exception occurs during the evaluation of
     *                             the event.
     */
    protected final void evaluate(EventImpl next) throws SimulationException {
        Objects.requireNonNull(next, "Event cannot be null");
        loop.run(new EventSource() {
            private EventImpl event = next;

            @Override
            protected EventImpl next() {
                final var only = event;
                event = null;
                return only;
            }

            @Override
            protected boolean endsWhenInterrupted() {
                return false;
            }
        });
    }

    /**
     * Run the events that the source gives, until it has no more, and wait for that. The events run on threads of this
     * controller, never on the thread that calls this.
     *
     * @param source what to run
     * @throws SimulationException   if an event fails, unless the source carries on, or if this thread is interrupted
     * @throws SimulationEnd         if an event ends the simulation, or the controller was closed
     * @throws IllegalStateException if this is called from an event of this controller
     */
    protected final void run(EventSource source) throws SimulationException {
        loop.run(source);
    }

    /**
     * Post the event to be evaluated. Made public to allow blocking primitives
     * in other packages to schedule continuation events.
     */
    abstract public void post(EventImpl event);

    /**
     * Swaps the current event caller for continuation management in blocking primitives.
     * <p>
     * <b>⚠ Internal SPI Method - Do Not Use Directly ⚠</b>
     * <p>
     * This method is part of the blocking primitives Service Provider Interface (SPI) and is used
     * exclusively by blocking primitive implementations (SimSignal, SimCondition, SimQueue, etc.)
     * to manage event continuations across primitive boundaries. Direct use outside the blocking
     * primitives SPI is not supported and will cause undefined behavior including:
     * <ul>
     *   <li>Lost event continuations leading to deadlocked entities</li>
     *   <li>Incorrect event chain ordering and causality violations</li>
     *   <li>Memory leaks from orphaned continuation state</li>
     *   <li>Non-deterministic simulation behavior</li>
     * </ul>
     * <p>
     * <b>Purpose and Motivation</b>
     * <p>
     * When an entity calls a blocking method (annotated with {@code @Blocking}), the framework
     * creates a continuation event that will resume the entity when the blocking operation completes.
     * The {@code caller} field tracks this continuation chain so that when the blocking operation
     * finishes, the framework knows which event to resume.
     * <p>
     * Blocking primitives need to intercept this continuation chain to defer entity resumption
     * until a resource becomes available. For example:
     * <ul>
     *   <li><b>SimSignal.await()</b>: Entity blocks until signal() is called</li>
     *   <li><b>SimQueue.dequeue()</b>: Entity blocks until queue has items</li>
     *   <li><b>SimCondition.waitFor()</b>: Entity blocks until condition is true</li>
     * </ul>
     * <p>
     * The primitive:
     * <ol>
     *   <li>Calls {@code swapCaller(null)} to capture and clear the current continuation</li>
     *   <li>Stores the captured continuation in a wait queue/list</li>
     *   <li>Returns from the blocking method without resuming (entity is "passivated")</li>
     *   <li>Later, when the resource is available:
     *     <ul>
     *       <li>Retrieves the continuation from storage</li>
     *       <li>Sets the event time and return value</li>
     *       <li>Posts the continuation event to resume the entity</li>
     *     </ul>
     *   </li>
     * </ol>
     * <p>
     * <b>Capture and Restore Pattern</b>
     * <p>
     * The canonical usage pattern for blocking primitives is:
     * <pre>{@code
     * // CAPTURE PHASE - in @Blocking method (e.g., SimSignal.await())
     * @Blocking
     * public void await() {
     *     // Check if immediate resumption is possible
     *     if (pendingSignals > 0) {
     *         pendingSignals--;
     *         return;  // Return immediately, no blocking needed
     *     }
     *
     *     // Capture the continuation and store it
     *     EventImpl waiter = controller.swapCaller(null);  // Returns current caller, sets to null
     *     waiters.addLast(waiter);  // Store for later resumption
     *     // Method returns; caller remains null, so framework doesn't auto-resume
     * }
     *
     * // RESTORE PHASE - in non-blocking method (e.g., SimSignal.signal())
     * public void signal() {
     *     if (!waiters.isEmpty()) {
     *         EventImpl waiter = waiters.removeFirst();  // Retrieve stored continuation
     *         waiter.setTime(controller.getCurrentTime());  // Schedule at current time
     *         waiter.getContinuation().setReturnValue(null);  // Set return value
     *         controller.post(waiter);  // Post for evaluation (resumes entity)
     *     }
     * }
     * }</pre>
     * <p>
     * <b>Threading Model and Safety Guarantees</b>
     * <p>
     * This method is <b>NOT inherently thread-safe</b>. It relies on Devi's single-threaded
     * event processing guarantee: a controller runs one event at a time.
     * Safety guarantees:
     * <ul>
     *   <li><b>Serialization</b>: Only one event evaluates at a time, so {@code caller} field access is serialized</li>
     *   <li><b>Context Requirement</b>: Must only be called from event processing context (inside {@code @Entity} method)</li>
     *   <li><b>No External Locking</b>: Do not attempt to synchronize calls to this method; it will break the threading model</li>
     * </ul>
     * <p>
     * <b>⚠ Common Pitfalls and Misuse Scenarios ⚠</b>
     * <ol>
     *   <li><b>Calling from non-event context</b>: Will corrupt caller chain
     *     <pre>{@code
     *     // ❌ WRONG - called from external thread
     *     executor.submit(() -> controller.swapCaller(null));
     *     }</pre>
     *   </li>
     *   <li><b>Failing to store captured caller</b>: Causes continuation loss
     *     <pre>{@code
     *     // ❌ WRONG - caller captured but not stored
     *     controller.swapCaller(null);
     *     // caller is now lost, entity will never resume
     *     }</pre>
     *   </li>
     *   <li><b>Posting continuation without setting time/value</b>: Causes incorrect behavior
     *     <pre>{@code
     *     // ❌ WRONG - missing time and return value setup
     *     EventImpl waiter = waiters.poll();
     *     controller.post(waiter);  // Will resume at stale time with undefined return value
     *
     *     // ✅ CORRECT
     *     EventImpl waiter = waiters.poll();
     *     waiter.setTime(controller.getCurrentTime());
     *     waiter.getContinuation().setReturnValue(result);
     *     controller.post(waiter);
     *     }</pre>
     *   </li>
     *   <li><b>Calling swapCaller(null) twice without restore</b>: Loses first continuation
     *     <pre>{@code
     *     // ❌ WRONG - second call overwrites first
     *     EventImpl first = controller.swapCaller(null);
     *     EventImpl second = controller.swapCaller(null);  // first is lost!
     *     }</pre>
     *   </li>
     * </ol>
     * <p>
     * <b>Complete Working Example: SimSignal Implementation</b>
     * <pre>{@code
     * @Entity
     * public class SimSignal {
     *     private final Devi controller;
     *     private final Deque<EventImpl> waiters = new ArrayDeque<>();
     *     private int pendingSignals = 0;
     *
     *     // BLOCKING PRIMITIVE: Captures continuation and stores for later
     *     @Blocking
     *     public void await() {
     *         // Fast path: consume pending signal without blocking
     *         if (pendingSignals > 0) {
     *             pendingSignals--;
     *             return;  // Immediate return, no continuation needed
     *         }
     *
     *         // Slow path: block until signaled
     *         EventImpl waiter = controller.swapCaller(null);  // Capture continuation
     *         waiters.addLast(waiter);  // Store in FIFO queue
     *         // Returns without posting continuation - entity is now passivated
     *     }
     *
     *     // NON-BLOCKING: Resumes waiting entity or stores signal
     *     public void signal() {
     *         if (!waiters.isEmpty()) {
     *             // Resume first waiter
     *             EventImpl waiter = waiters.removeFirst();
     *             waiter.setTime(controller.getCurrentTime());  // Resume at current time
     *             waiter.getContinuation().setReturnValue(null);  // await() returns void
     *             controller.post(waiter);  // Schedule continuation event
     *         } else {
     *             // No waiter yet - store signal for next await()
     *             pendingSignals++;
     *         }
     *     }
     * }
     * }</pre>
     * <p>
     * <b>Design Rationale: Why Public Visibility?</b>
     * <p>
     * Prior to BEAD-06 (blocking primitives refactoring), this method was {@code protected} because
     * all blocking primitives lived in the {@code com.hellblazer.primeMover.runtime} package alongside
     * Devi. When blocking primitives were extracted to the {@code desmoj-ish} module for better separation
     * of concerns, visibility changed to {@code public} to maintain SPI access while preserving module
     * boundaries. This is an intentional API surface expansion for the blocking primitives SPI.
     * <p>
     * <b>Related SPI Documentation</b>
     * <ul>
     *   <li>{@link #post(EventImpl)} - Posts events for continuation scheduling (also part of SPI)</li>
     *   <li>{@link EventImpl#getContinuation()} - Accesses continuation state for return value/exception</li>
     *   <li>{@link EventImpl#setTime(long)} - Adjusts event timing for deferred resume</li>
     *   <li>{@link EventImpl#setCaller(EventImpl)} - Links events in continuation chain</li>
     *   <li>{@code framework/BLOCKING_PRIMITIVES_SPI.md} - Complete SPI design documentation</li>
     *   <li>{@code framework/SPI_STABILITY_CONTRACT.md} - SPI stability guarantees</li>
     * </ul>
     * <p>
     * <b>Historical Context</b>
     * <ul>
     *   <li><b>BEAD-06</b>: Visibility changed from protected to public for cross-module SPI access</li>
     *   <li><b>BEAD-4qb</b>: Formalized blocking primitives SPI design and contracts</li>
     *   <li><b>BEAD-4bs</b>: Enhanced Javadoc with comprehensive usage examples and warnings</li>
     * </ul>
     *
     * @param newCaller the new caller to set, or {@code null} to clear current caller for capture
     * @return the previous caller event before the swap (for capture/restore pattern), may be {@code null}
     * @see #post(EventImpl)
     * @see #postContinuingEvent(EntityReference, int, Object...)
     * @see EventImpl#getContinuation()
     * @see EventImpl#setTime(long)
     */
    public EventImpl swapCaller(EventImpl newCaller) {
        var tmp = caller;
        caller = newCaller;
        return tmp;
    }

    /**
     * @return the name of this controller
     */
    public String getName() {
        return name;
    }

    /**
     * Set the name of this controller. A controller whose name may change makes this public.
     */
    protected void setName(String name) {
        this.name = name;
    }

    /**
     * @return the simulation clock at the beginning of the simulation
     */
    public long getSimulationStart() {
        return simulationStart;
    }

    protected final void setSimulationStart(long simulationStart) {
        this.simulationStart = simulationStart;
    }

    /**
     * @return the simulation clock at the end of the simulation
     */
    public long getSimulationEnd() {
        return simulationEnd;
    }

    protected final void setSimulationEnd(long simulationEnd) {
        this.simulationEnd = simulationEnd;
    }

    /**
     * Answer the spectrum of events. It is empty unless {@link #isTrackSpectrum()}. The map is the controller's own, so
     * it changes as events run.
     *
     * @return a Map where the key is the signature of the event, and the value
     *         is the number of times the event was invoked
     */
    public Map<String, Long> getSpectrum() {
        return spectrum;
    }

    /**
     * @return the total number of events processed during the simulation
     */
    public long getTotalEvents() {
        return totalEvents.get();
    }

    /**
     * @return true if the controller counts events by signature
     * @see #getSpectrum()
     */
    public boolean isTrackSpectrum() {
        return trackSpectrum;
    }

    /**
     * Configure whether the controller counts events by signature. This costs a map update for each event.
     *
     * @param track true to count events by signature
     * @see #getSpectrum()
     */
    public void setTrackSpectrum(boolean track) {
        trackSpectrum = track;
    }

    /**
     * Set the event count and the simulation end to zero, and empty the spectrum
     */
    protected final void resetStatistics() {
        totalEvents.set(0);
        spectrum.clear();
        simulationEnd = 0;
    }

    /**
     * Count an event that has run. {@link #evaluate(EventImpl)} calls this once for each event it takes from the queue
     * and runs without throwing an exception, after what that event leads to has been posted. That includes the
     * {@linkplain EventImpl#isResumption() resumptions} of blocked events, which this does not count, and a blocking
     * call whose exception goes to its caller. It does not call this for a cancelled event, or for one whose exception
     * leaves {@code evaluate}: that one is counted, but not here.
     * <p>
     * To follow events, also those that fail, use {@link #addEventListener(EventListener)}.
     *
     * @param event the event being recorded
     */
    protected void recordEvent(EventImpl event) {
        count(event);
    }

    void count(EventImpl event) {
        if (event.isResumption()) {
            return;
        }
        totalEvents.incrementAndGet();
        if (trackSpectrum) {
            spectrum.merge(event.getSignature(), 1L, Long::sum);
        }
    }

    /**
     * Generate a report of the simulation statistics.
     *
     * @return a ControllerReport containing all statistics
     */
    public ControllerReport report() {
        return new ControllerReport(
            getName(),
            getSimulationStart(),
            getSimulationEnd(),
            getTotalEvents(),
            getSpectrum()
        );
    }

    /**
     * @return true if one of this controller's events is running on this thread, or is waiting for this thread because
     *         it is running or closing another controller
     */
    protected final boolean isCalledFromEvent() {
        return EventLoop.isCalledFromEvent(this);
    }

    // These tell the event listeners, if there are any. An event that was resumed is reported as the one that was posted.

    /**
     * The event is in the queue
     */
    final void eventPosted(EventImpl event) {
        final var told = listeners;
        if (told != null && !event.isContinuation()) {
            told.posted(event, currentTime);
        }
    }

    /**
     * The event is about to run
     */
    final void eventStarted(EventImpl event) {
        final var told = listeners;
        if (told != null) {
            told.started(event, currentTime);
        }
    }

    /**
     * The event waits for the blocking call, which has been posted
     */
    final void eventBlocked(EventImpl event, EventImpl blockingCall) {
        final var told = listeners;
        if (told != null) {
            final var origin = event.origin();
            // close() may be ending the event at this moment, which its own thread reports
            synchronized (origin) {
                if (!origin.isReported()) {
                    told.blocked(origin, blockingCall, currentTime);
                }
            }
        }
    }

    /**
     * The event is about to carry on
     */
    final void eventResumed(EventImpl event) {
        final var told = listeners;
        if (told != null) {
            final var origin = event.origin();
            synchronized (origin) {
                if (!origin.isReported()) {
                    told.resumed(origin, currentTime);
                }
            }
        }
    }

    /**
     * The event has finished. What it leads to has been posted, and the event is counted.
     */
    final void eventEnded(EventImpl event) {
        final var told = listeners;
        if (told != null) {
            final var origin = event.origin();
            synchronized (origin) {
                if (!origin.isReported()) {
                    origin.setReported();
                    told.ended(origin, currentTime);
                }
            }
        }
    }

    /**
     * As {@link #eventEnded(EventImpl)}, for an event that threw an exception. One that ended the simulation with a
     * {@link SimulationEnd} has ended instead, unless it was blocked when the controller was closed.
     */
    final void eventFailed(EventImpl event, Throwable failure) {
        final var told = listeners;
        if (told != null) {
            final var origin = event.origin();
            synchronized (origin) {
                if (!origin.isReported()) {
                    origin.setReported();
                    told.failed(origin, failure, currentTime);
                }
            }
        }
    }

    /**
     * The event was cancelled, by any thread
     */
    final void eventCancelled(EventImpl event) {
        cancellations.incrementAndGet();
        final var told = listeners;
        if (told != null) {
            told.cancelled(event, currentTime);
        }
    }

    /**
     * The event has finished, by throwing this if it is not null
     */
    final void eventThrew(EventImpl event, Throwable thrown) {
        if (thrown == null || thrown instanceof SimulationEnd) {
            eventEnded(event);
        } else {
            eventFailed(event, thrown);
        }
    }

    /**
     * For controllers to call before they take an event from their queue, so that an interrupted run ends with the
     * events that have not run still queued. The thread that waits for the run stays interrupted.
     *
     * @throws SimulationException if the thread that waits for the run is interrupted, or outside a run, this thread
     */
    protected final void requireNotInterrupted() throws SimulationException {
        if (loop.isInterrupted()) {
            throw interruptedBeforeNext();
        }
    }

    final SimulationException interruptedBeforeNext() {
        return new SimulationException("[Devi] Interrupted at time " + currentTime + ", before the next event");
    }

    /**
     * What a controller tells the event loop: which event is next, and what to do after it. The loop calls these methods
     * from its own threads, one at a time and never while an event runs, except for {@link #wake()}. What one call
     * writes, the next one sees.
     */
    protected abstract static class EventSource {
        /**
         * Take the next event to run from the queue. This must not wait.
         *
         * @return the event, or null if there is none to run now
         * @throws SimulationException to end the run with that exception
         */
        protected abstract EventImpl next() throws SimulationException;

        /**
         * @return true if a run goes on when {@link #next()} has no event, and {@link #await()} waits for one
         */
        protected boolean waits() {
            return false;
        }

        /**
         * Wait until {@link #next()} may have an event. It may return early.
         *
         * @return false to end the run
         */
        protected boolean await() throws SimulationException {
            return false;
        }

        /**
         * The thread that waits for the run is interrupted, and {@link #next()} is about to be called.
         *
         * @return true to end the run with a {@link SimulationException}, false to go on and call {@link #next()}
         */
        protected boolean endsWhenInterrupted() {
            return true;
        }

        /**
         * The thread that waits for the run was interrupted: make {@link #await()} return. Called from that thread.
         */
        protected void wake() {
        }

        /**
         * The event has finished or blocked, and what follows from that is posted.
         */
        protected void ran(EventImpl event) {
        }

        /**
         * The event has failed, and no other event waits for its result.
         *
         * @param failure a {@link SimulationException}, or a {@link SimulationEnd} if the event ended the simulation
         * @return true to go on with the next event, false to end the run with the failure
         */
        protected boolean failed(EventImpl event, Throwable failure) {
            return false;
        }
    }

    private static class Posted {
        private final Devi  controller;
        private final long  delay;
        private       int   count;
        private       Event event;

        private Posted(Devi controller, long delay) {
            this.controller = controller;
            this.delay = delay;
        }

        private void add(Devi postedTo, Event posted) {
            if (postedTo == controller) {
                count++;
                event = posted;
            }
        }
    }
}
