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

import java.util.Map;
import java.util.Queue;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;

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
 *   <tr><td>{@link #isCalledFromEvent()}</td><td>Yes</td><td>Answers for the thread that calls it</td></tr>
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
    private static final int MIN_SWEEP_SIZE = 1024;

    private final    EventLoop       loop          = new EventLoop(this);
    private final    EventFactory    factory       = new EventFactory();
    final            EventReporter   reporter      = new EventReporter(this);
    final            EventStatistics statistics    = new EventStatistics();
    // Written by the event loop
    volatile         EventImpl       caller;
    volatile         EventImpl       currentEvent;
    volatile         long            currentTime   = 0;
    /** The events cancelled since cancelled events were last removed from the queue. */
    private final    AtomicLong      cancellations = new AtomicLong();
    private          long            sequence      = 0;
    private          EventListener   eventLog;
    private volatile String          name          = "Simulation";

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
        if (time < 0) {
            throw new IllegalArgumentException("Current time cannot be negative: " + time);
        }
        currentTime = time;
    }

    /**
     * Run the call at once, on this thread and with this as the thread's controller, for setting up a simulation:
     * <pre>{@code
     * controller.run(() -> new Customer().arrive());
     * controller.eventLoop();
     * }</pre>
     * Afterwards the thread has the controller that it had before, or none, also if the call throws an exception. This
     * does not run the events that the call posts, and does not make the call an event, as {@code Kronos.run} does.
     * <p>
     * The call can block only if an event of this controller makes it. A running
     * {@link com.hellblazer.primeMover.controllers.SimulationController} still refuses events, and changes of its clock,
     * from another thread: use its {@code submit} for that.
     *
     * @param call creates entities and posts events
     */
    public void run(Runnable call) {
        Objects.requireNonNull(call, "call cannot be null");
        final var previous = Framework.queryController();
        Framework.setController(this);
        try {
            call.run();
        } finally {
            Framework.setController(previous);
        }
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
        return EventCapture.of(this, delay, call);
    }

    /**
     * @return true if the controller is collecting debug information as to the
     *         source of where the event was raised
     */
    @Override
    public boolean isDebugEvents() {
        return factory.isDebugEvents();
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
        factory.setDebugEvents(debug);
    }

    /**
     * @return true if the controller is tracking event sources
     */
    @Override
    public boolean isTrackEventSources() {
        return factory.isTrackEventSources();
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
        factory.setTrackEventSources(track);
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
        if (EventCapture.isActive()) {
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
        postEvent(currentTime + EventCapture.delay(this), entity, event, arguments);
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
        EventCapture.posted(this, posting);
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
    public void addEventListener(EventListener listener) {
        reporter.add(listener);
    }

    @Override
    public void removeEventListener(EventListener listener) {
        reporter.remove(listener);
    }

    /**
     * Create the event that is about to be posted
     */
    protected EventImpl createEvent(long time, EntityReference entity, int event, Object... arguments) {
        return factory.create(currentEvent, time, entity, event, arguments);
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
        if (event.getTime() < 0) {
            throw new IllegalArgumentException("[Devi] Event time cannot be negative: " + event.getTime());
        }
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
        reporter.posted(event);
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
     * Take the event that waits for the current one, and put another in its place. This is part of the interface for
     * blocking primitives, such as those of the {@code desmoj-ish} module, and is of no use to others.
     * <p>
     * When a {@code @Blocking} method returns, the event that called it goes on. A primitive that wants it to wait longer
     * takes it with {@code swapCaller(null)}, keeps it, and posts it when it is to go on:
     * <pre>{@code
     * @Blocking
     * public void await() {
     *     waiters.addLast(controller.swapCaller(null));
     * }
     *
     * public void signal() {
     *     if (!waiters.isEmpty()) {
     *         var waiter = waiters.removeFirst();
     *         waiter.setTime(controller.getCurrentTime());
     *         waiter.getContinuation().setReturnValue(null);  // what await() returns
     *         controller.post(waiter);
     *     }
     * }
     * }</pre>
     * <ul>
     *   <li>Call this only from an event of this controller. It is not synchronized.</li>
     *   <li>Keep what it returns: an event that is taken and never posted stays blocked. A second call in the same event
     *   returns what the first one put there, so {@code null} here.</li>
     *   <li>Set the time and the return value before posting the event. It still has the time at which it blocked.</li>
     * </ul>
     * See {@code framework/BLOCKING_PRIMITIVES_SPI.md} for the whole interface.
     *
     * @param newCaller the event that is to wait for the current one, or null for none
     * @return the event that waited for it, or null if there was none
     * @see #post(EventImpl)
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
        return statistics.getStart();
    }

    protected final void setSimulationStart(long simulationStart) {
        statistics.setStart(simulationStart);
    }

    /**
     * @return the simulation clock at the end of the simulation
     */
    public long getSimulationEnd() {
        return statistics.getEnd();
    }

    protected final void setSimulationEnd(long simulationEnd) {
        statistics.setEnd(simulationEnd);
    }

    /**
     * Answer the spectrum of events. It is empty unless {@link #isTrackSpectrum()}. The map is the controller's own, so
     * it changes as events run.
     *
     * @return a Map where the key is the signature of the event, and the value
     *         is the number of times the event was invoked
     */
    public Map<String, Long> getSpectrum() {
        return statistics.getSpectrum();
    }

    /**
     * @return the total number of events processed during the simulation
     */
    public long getTotalEvents() {
        return statistics.getTotalEvents();
    }

    /**
     * @return true if the controller counts events by signature
     * @see #getSpectrum()
     */
    public boolean isTrackSpectrum() {
        return statistics.isTrackSpectrum();
    }

    /**
     * Configure whether the controller counts events by signature. This costs a map update for each event.
     *
     * @param track true to count events by signature
     * @see #getSpectrum()
     */
    public void setTrackSpectrum(boolean track) {
        statistics.setTrackSpectrum(track);
    }

    /**
     * Set the event count and the simulation end to zero, and empty the spectrum
     */
    protected final void resetStatistics() {
        statistics.reset();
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
        statistics.count(event);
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
     * {@inheritDoc}
     */
    @Override
    public final boolean isCalledFromEvent() {
        return EventLoop.isCalledFromEvent(this);
    }

    /**
     * The event was cancelled, by any thread
     */
    final void eventCancelled(EventImpl event) {
        cancellations.incrementAndGet();
        reporter.cancelled(event);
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
}
