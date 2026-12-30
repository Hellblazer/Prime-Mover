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

import java.time.Duration;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The processor of events, the continuation of time. This is the central
 * control interface of PrimeMover.
 * <p>
 * <b>Thread Safety Model: Single Event Processing with Virtual Thread Execution</b>
 * <p>
 * Devi enforces single-threaded event processing semantics using a {@link Semaphore}
 * to serialize event evaluation. Each event executes in its own virtual thread, but
 * only one event evaluates at a time. This provides:
 * <ul>
 *   <li>Predictable, deterministic event ordering</li>
 *   <li>Safe access to controller state during event processing</li>
 *   <li>Efficient blocking via virtual thread continuations</li>
 *   <li>No need for synchronization in entity code</li>
 * </ul>
 * <p>
 * <b>Virtual Thread Execution Model</b>
 * <p>
 * Events execute in virtual threads created by {@link Executors#newVirtualThreadPerTaskExecutor()}.
 * Virtual threads are lightweight (thousands can run concurrently) and use cooperative
 * scheduling. When an event blocks (e.g., {@code Kronos.blockingSleep()}), the virtual
 * thread yields without consuming an OS thread, allowing other events to run efficiently.
 * <p>
 * The {@code serializer} semaphore ensures that despite concurrent virtual thread execution,
 * only one event is actively evaluating at any moment. This maintains simulation determinism
 * while leveraging virtual threads for efficient blocking operations.
 * <p>
 * <b>Thread-Safe Operations</b>
 * <table border="1">
 *   <tr><th>Operation</th><th>Thread-Safe?</th><th>Notes</th></tr>
 *   <tr><td>{@link #postEvent(EntityReference, int, Object...)}</td><td>Implementation-dependent</td><td>Subclasses override {@code post()} with their own thread-safety model</td></tr>
 *   <tr><td>{@link #getCurrentTime()}</td><td>Yes (volatile read)</td><td>Safe to call from any thread, but value may change between calls</td></tr>
 *   <tr><td>{@link #getCurrentEvent()}</td><td>No</td><td>Only safe during event processing from the current event's virtual thread</td></tr>
 *   <tr><td>{@link #setCurrentTime(long)}</td><td>No</td><td>Must be called before simulation starts or from event processing</td></tr>
 *   <tr><td>{@link #advance(long)}</td><td>No</td><td>Only safe from the event processing context</td></tr>
 *   <tr><td>{@link #clear()}</td><td>No</td><td>Only safe when simulation is not running</td></tr>
 * </table>
 * <p>
 * <b>Event Processing Flow</b>
 * <ol>
 *   <li>Event posted via {@code post(EventImpl)} (thread-safety depends on subclass)</li>
 *   <li>{@code evaluate(EventImpl)} acquires the {@code serializer} semaphore</li>
 *   <li>Event invoked in a virtual thread via {@code executor.execute()}</li>
 *   <li>Virtual thread executes entity method, may block and yield</li>
 *   <li>Event completes, releases semaphore, posts continuation/result events</li>
 * </ol>
 * <p>
 * <b>Blocking Event Continuations</b>
 * <p>
 * When an event calls {@code Kronos.blockingSleep()} or similar blocking operations:
 * <ol>
 *   <li>{@link #postContinuingEvent} creates a blocking event and a continuation event</li>
 *   <li>The continuation event captures the current virtual thread continuation state</li>
 *   <li>The blocking event is posted and evaluated normally</li>
 *   <li>When the blocking event completes, the continuation event is posted</li>
 *   <li>The continuation resumes the original virtual thread from its park point</li>
 * </ol>
 * Virtual threads make this efficient because parking doesn't block OS threads.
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
 * // Multiple threads can post events concurrently
 * executor.submit(() -> entity1.action());
 * executor.submit(() -> entity2.action());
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
    /**
     * The controller whose event the current thread runs
     */
    private static final ThreadLocal<Devi>               RUNNING           = new ThreadLocal<>();
    /**
     * How long {@link #close()} waits for events to finish
     */
    private static final Duration                        CLOSE_TIMEOUT     = Duration.ofSeconds(5);
    /**
     * The events that are blocked, in the order that they blocked
     */
    private final    Map<Thread, Continuation>           blocked           = Collections.synchronizedMap(
    new LinkedHashMap<>());
    /**
     * The threads of blocked events that were ended by {@link #close()}. Nothing waits for their results.
     */
    private final    Set<Thread>                         abandoned         = ConcurrentHashMap.newKeySet();
    private volatile boolean                             closed            = false;
    private static final int                             MIN_SWEEP_SIZE    = 1024;
    private final    ExecutorService                     executor;
    private final    Semaphore                           serializer        = new Semaphore(1);
    private volatile EventImpl                           caller;
    /** The events cancelled since cancelled events were last removed from the queue. */
    private final    AtomicLong                          cancellations     = new AtomicLong();
    private volatile EventImpl                           currentEvent;
    /** The controller whose event runs this one, while it does */
    private volatile Devi                                outer;
    /** The blocked event that {@link #close()} is waiting for, while it does */
    private volatile Ending                              ending;
    private volatile long                                currentTime       = 0;
    private          boolean                             debugEvents       = false;
    /** Null if there are none, so that events then cost only a check */
    private volatile EventListeners                      listeners;
    private          EventListener                       eventLog;
    private volatile CompletableFuture<EvaluationResult> futureSailor;
    private          boolean                             trackEventSources = false;
    private          long                                sequence          = 0;

    // Statistics, which any thread may read while events run
    private volatile String                              name              = "Simulation";
    private volatile long                                simulationStart   = 0;
    private volatile long                                simulationEnd     = 0;
    private final    AtomicLong                          totalEvents       = new AtomicLong();
    private final    Map<String, Long>                   spectrum          = new ConcurrentHashMap<>();
    private volatile boolean                             trackSpectrum     = false;

    public Devi() {
        executor = Executors.newVirtualThreadPerTaskExecutor();
    }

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
     */
    @Override
    public void clear() {
        currentTime = 0;
        caller = null;
        currentEvent = null;
        futureSailor = null;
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
        closed = true;
        final Map<Thread, Continuation> toEnd;
        synchronized (blocked) {
            toEnd = new LinkedHashMap<>(blocked);
        }
        final var deadline = System.nanoTime() + CLOSE_TIMEOUT.toNanos();
        final var closer = RUNNING.get();
        var allEnded = true;
        for (var entry : toEnd.entrySet()) {
            ending = Thread.currentThread().isInterrupted() ? null : new Ending(entry.getKey(), closer);
            // One that has just been resumed is running, and ends as soon as it blocks again
            if (entry.getValue().abandon()) {
                final var left = Math.max(1, deadline - System.nanoTime());
                if (Thread.currentThread().isInterrupted()) {
                    allEnded = false;
                    continue;
                }
                boolean ended;
                try {
                    ended = entry.getKey().join(Duration.ofNanos(left));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    allEnded = false;
                    continue;
                }
                if (!ended) {
                    logger.warn("[Devi] An event did not end when the controller was closed: {}", entry.getKey());
                    allEnded = false;
                }
            }
        }
        ending = null;
        executor.shutdown();
        if (allEnded && !isCalledFromEvent()) {
            // The running event may be waiting for this thread, so do not wait for ever
            final var left = Math.max(1, deadline - System.nanoTime());
            try {
                if (!executor.awaitTermination(left, TimeUnit.NANOSECONDS)) {
                    logger.warn("[Devi] An event is still running after the controller was closed: {}", currentEvent);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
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
        if (abandoned.contains(Thread.currentThread())) {
            throw new SimulationEnd("The controller was closed");
        }
        final var current = currentEvent;
        final var sailorMoon = futureSailor;

        if (current == null || sailorMoon == null) {
            throw new IllegalStateException(
            "[Devi] A blocking call can only be made from an event, and none is running: " + entity.__signatureFor(event)
            + ". Post an event that makes the call");
        }
        assert !sailorMoon.isDone() : "Future sailor is already done";

        final var ct = currentTime;
        final var continuingEvent = current.clone(ct);
        var blockingEvent = createEvent(ct, entity, event, arguments);
        final var thread = Thread.currentThread();
        final var continuation = new Continuation();
        blocked.put(thread, continuation);
        try {
            if (closed) {
                continuation.abandon();
            }
            return continuingEvent.park(continuation, sailorMoon, new EvaluationResult(blockingEvent, continuingEvent));
        } finally {
            blocked.remove(thread);
            if (continuation.isAbandoned()) {
                abandoned.add(thread);
            }
        }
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
        if (!serializer.tryAcquire()) {
            try {
                serializer.acquire();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new SimulationException("[Devi] Interrupted while waiting to run: " + next.getSignature(), e);
            }
        }
        try {
            if (!next.start()) {
                return;
            }
            assert caller == null;
            assert futureSailor == null;
            assert currentEvent == null;
            outer = RUNNING.get();
            evaluation(next);
        } finally {
            caller = null;
            outer = null;
            serializer.release();
        }
    }

    /**
     * Post the event to be evaluated
     *
     * @param event
     */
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
     * event processing guarantee enforced by the {@code serializer} semaphore in {@link #evaluate(EventImpl)}.
     * Safety guarantees:
     * <ul>
     *   <li><b>Serialization</b>: Only one event evaluates at a time, so {@code caller} field access is serialized</li>
     *   <li><b>Context Requirement</b>: Must only be called from event processing context (inside {@code @Entity} method)</li>
     *   <li><b>No External Locking</b>: Do not attempt to synchronize calls to this method; it will break the threading model</li>
     *   <li><b>Virtual Thread Safe</b>: Safe to use from virtual threads because serialization happens at event level, not thread level</li>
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
     * @throws AssertionError if called when {@code serializer} is not held (debug builds only)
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

    private void count(EventImpl event) {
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
        var running = RUNNING.get();
        if (running == null || running == this) {
            return running == this;
        }
        // An event that ends because its controller is closed runs while the closing event waits for it
        final var end = running.ending;
        running = end != null && end.thread == Thread.currentThread() ? end.closer : running.outer;
        while (running != null && running != this) {
            running = running.outer;
        }
        return running == this;
    }

    private Runnable eval(EventImpl event) {
        return () -> {
            Devi prev = Framework.getCurrentController();
            try {
                RUNNING.set(this);
                Framework.setController(this);
                final var result = event.invoke();
                if (abandoned.contains(Thread.currentThread())) {
                    eventEnded(event);
                    return;
                }
                final var sailorMoon = futureSailor;
                if (sailorMoon == null || !sailorMoon.complete(new EvaluationResult(result))) {
                    logger.warn("[Devi] The controller stopped waiting for: {}", event.getSignature());
                    eventEnded(event);
                }
            } catch (SimulationEnd e) {
                if (abandoned.contains(Thread.currentThread())) {
                    eventFailed(event, e);
                    return;
                }
                logger.info("[Devi] Simulation ended at time {}", currentTime);
                fail(event, e);
            } catch (Throwable e) {
                fail(event, e);
            } finally {
                abandoned.remove(Thread.currentThread());
                Framework.setController(prev);
                RUNNING.remove();
            }
        };
    }

    private void fail(EventImpl event, Throwable e) {
        if (abandoned.contains(Thread.currentThread())) {
            logger.warn("[Devi] Event failed when the controller was closed: {}", event.getSignature(), e);
            eventFailed(event, e);
            return;
        }
        final var sailorMoon = futureSailor;
        if (sailorMoon == null || !sailorMoon.completeExceptionally(e)) {
            logger.warn("[Devi] The controller stopped waiting for: {}", event.getSignature(), e);
            eventThrew(event, e);
        }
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

    private void eventThrew(EventImpl event, Throwable thrown) {
        if (thrown instanceof SimulationEnd) {
            eventEnded(event);
        } else {
            eventFailed(event, thrown);
        }
    }

    /**
     * Wait until the event has finished or blocked. If this thread is interrupted, the event still has
     * {@link #CLOSE_TIMEOUT} to do so. If it does not, no more events can run, because events run one at a time.
     */
    private EvaluationResult await(CompletableFuture<EvaluationResult> sailorMoon, EventImpl event)
    throws ExecutionException, SimulationException {
        InterruptedException interrupt = null;
        var deadline = 0L;
        try {
            while (true) {
                try {
                    return interrupt == null ? sailorMoon.get()
                                             : sailorMoon.get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
                } catch (InterruptedException e) {
                    if (interrupt == null) {
                        interrupt = e;
                        deadline = System.nanoTime() + CLOSE_TIMEOUT.toNanos();
                    }
                } catch (TimeoutException e) {
                    // Unless the event has just finished or blocked after all, its own thread reports from here how it ends
                    if (sailorMoon.completeExceptionally(e)) {
                        closed = true;
                        executor.shutdown();
                        count(event);
                        throw new SimulationException("[Devi] Interrupted, and the controller was closed because this " +
                                                      "event is still running: " + event.getSignature(), interrupt);
                    }
                }
            }
        } finally {
            if (interrupt != null) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * For controllers to call before they take an event from their queue, so that an interrupted run ends with the
     * events that have not run still queued. The thread stays interrupted.
     *
     * @throws SimulationException if the current thread is interrupted
     */
    protected final void requireNotInterrupted() throws SimulationException {
        if (Thread.currentThread().isInterrupted()) {
            throw new SimulationException("[Devi] Interrupted at time " + currentTime + ", before the next event");
        }
    }

    private void evaluation(EventImpl next) throws SimulationException {
        logger.trace("evaluating: {}", next);
        final var sailorMoon = futureSailor = new CompletableFuture<>();
        currentEvent = next;
        currentTime = next.getTime();
        caller = next.getCaller();
        EvaluationResult result = null;
        try {
            if (next.isContinuation()) {
                if (!next.getContinuation().isAbandoned()) {
                    eventResumed(next);
                }
                if (!next.proceed()) {
                    throw new SimulationEnd("The controller was closed");
                }
            } else {
                if (executor.isShutdown()) {
                    throw new SimulationEnd("The controller was closed");
                }
                eventStarted(next);
                executor.execute(eval(next));
            }
            result = await(sailorMoon, next);
        } catch (RejectedExecutionException e) {
            // Closed since the check above
            final var end = new SimulationEnd("The controller was closed", e);
            eventFailed(next, end);
            throw end;
        } catch (ExecutionException e) {
            currentEvent = null;
            final var blocked = caller;
            if (blocked != null && !(e.getCause() instanceof SimulationEnd)) {
                // A caller is blocked on this event, so the failure is the caller's to handle
                post(blocked.resume(currentTime, null, e.getCause()));
                recordEvent(next);
                eventFailed(next, e.getCause());
                return;
            }
            count(next);
            eventThrew(next, e.getCause());
            if (e.getCause() instanceof SimulationEnd se) {
                throw se;
            }
            if (e.getCause() instanceof SimulationException se) {
                throw se;
            }
            var entityName = next.getReference() != null
                             ? next.getReference().getClass().getSimpleName()
                             : "unknown";
            throw new SimulationException(
                "[Devi] Event evaluation failed for entity " + entityName +
                " at time " + currentTime + ": " + next.getSignature(),
                e.getCause());
        } finally {
            futureSailor = null;
            currentEvent = null;
        }

        assert result != null;

        if (result.t != null) {
            count(next);
            eventThrew(next, result.t);
            var entityName = next.getReference() != null
                             ? next.getReference().getClass().getSimpleName()
                             : "unknown";
            logger.error("[Devi] Event evaluation failed for entity {} at time {}: {}",
                        entityName, currentTime, next.getSignature(), result.t);
            if (result.t instanceof SimulationException se) {
                throw se;
            }
            if (result.t instanceof SimulationEnd se) {
                throw se;
            }
            throw new SimulationException(
                "[Devi] Event evaluation failed for entity " + entityName +
                " at time " + currentTime + ": " + next.getSignature(),
                result.t);
        }

        final var cc = caller;
        if (result.blockingEvent != null) {
            result.continuingEvent.setCaller(cc);
            result.blockingEvent.setCaller(result.continuingEvent);
            post(result.blockingEvent);
            recordEvent(next);
            eventBlocked(next, result.blockingEvent);
        } else {
            if (cc != null) {
                final var ct = currentTime;
                post(cc.resume(ct, result.result, result.t));
            }
            recordEvent(next);
            eventEnded(next);
        }
    }

    /** The thread of an event that is being ended, and the controller whose event waits for that, or null */
    private record Ending(Thread thread, Devi closer) {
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

    record EvaluationResult(Throwable t, Object result, EventImpl blockingEvent, EventImpl continuingEvent) {

        EvaluationResult(Object o) {
            this(null, o, null, null);
        }

        public EvaluationResult(Throwable t) {
            this(t, null, null, null);
        }

        EvaluationResult(EventImpl blocking, EventImpl continuing) {
            this(null, null, blocking, continuing);
        }
    }
}
