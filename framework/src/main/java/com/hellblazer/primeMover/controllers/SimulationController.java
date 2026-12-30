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

package com.hellblazer.primeMover.controllers;

import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Queue;
import java.util.concurrent.LinkedBlockingQueue;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.hellblazer.primeMover.api.SimulationException;
import com.hellblazer.primeMover.runtime.Devi;
import com.hellblazer.primeMover.runtime.EventImpl;
import com.hellblazer.primeMover.runtime.SimulationEnd;

/**
 * Single-threaded discrete event simulation controller that gathers statistics
 * of the events processed.
 * <p>
 * Thread safety model:
 * <ul>
 *   <li>The event loop ({@link #eventLoop()}) runs one event at a time, on virtual threads of the controller</li>
 *   <li>Event posting via {@link #post(EventImpl)} is not thread-safe. While the simulation runs, it is refused from other
 *       threads</li>
 *   <li>Other threads hand their calls to {@link #submit(Runnable)}, which runs them as events</li>
 *   <li>The spectrum map uses ConcurrentHashMap for safe reads during simulation</li>
 * </ul>
 *
 * <h2>Event Spectrum Tracking</h2>
 * <p>
 * SimulationController can track the distribution of event types processed during simulation.
 * The <em>event spectrum</em> is a histogram showing how many times each event signature (method)
 * was executed, providing insight into simulation behavior and performance characteristics.
 *
 * <h3>Purpose and Use Cases</h3>
 * <ul>
 *   <li><b>Performance Analysis:</b> Identify event hotspots and bottlenecks by finding
 *       which events dominate execution time</li>
 *   <li><b>Simulation Validation:</b> Verify that the simulation produces the expected
 *       distribution of events (e.g., ensuring rare events actually occur)</li>
 *   <li><b>Debugging:</b> Understand simulation dynamics by examining which events fire
 *       and how frequently they occur</li>
 *   <li><b>Profiling:</b> Compare event distributions across different simulation
 *       configurations or parameter values</li>
 * </ul>
 *
 * <h3>Usage Pattern</h3>
 * <pre>{@code
 * // Enable spectrum tracking (enabled by default)
 * var controller = new SimulationController();
 * controller.setTrackSpectrum(true);  // Optional - tracking is on by default
 *
 * // Run simulation
 * Kronos.setController(controller);
 * // ... create entities and schedule events ...
 * controller.eventLoop();
 *
 * // Analyze event distribution
 * System.out.println("Event spectrum:");
 * for (var entry : controller.getSpectrum().entrySet()) {
 *     System.out.println("  " + entry.getValue() + " events: " + entry.getKey());
 * }
 * }</pre>
 *
 * <h3>Event Signatures</h3>
 * <p>
 * The spectrum uses event signatures as keys. An event signature is the fully-qualified
 * method name that was transformed into an event, such as:
 * <ul>
 *   <li>{@code com.example.MyEntity.processOrder(Order)}</li>
 *   <li>{@code <demo.EventThroughput: void stringOperation(java.lang.String)>}</li>
 *   <li>{@code <hello.HelloWorld: void event1()>}</li>
 * </ul>
 * <p>
 * Each signature represents a unique event type in your simulation. The spectrum map
 * counts how many times each signature was processed during the simulation run.
 *
 * <h3>Performance Impact</h3>
 * <ul>
 *   <li><b>CPU Overhead:</b> One HashMap lookup and increment per event processed (typically
 *       nanoseconds per event)</li>
 *   <li><b>Memory Usage:</b> O(n) where n = number of unique event signatures in the simulation.
 *       Each signature requires a String key and Long value in the spectrum map</li>
 *   <li><b>Recommendation:</b> Keep tracking enabled for development and analysis. Disable
 *       with {@link #setTrackSpectrum(boolean)} only if profiling shows it's a bottleneck
 *       (unlikely except for very high-throughput simulations with millions of events)</li>
 * </ul>
 *
 * <h3>Thread Safety</h3>
 * <p>
 * The spectrum map uses {@link java.util.concurrent.ConcurrentHashMap} for thread-safe updates and reads.
 * While SimulationController's event loop is single-threaded, the spectrum can be safely
 * read from other threads during or after simulation (useful for monitoring tools).
 *
 * <h3>Example Output</h3>
 * <pre>
 * Event spectrum:
 *   100000 events: &lt;demo.EventThroughput: void stringOperation(java.lang.String)&gt;
 *   1 events: &lt;demo.EventThroughput: void finish()&gt;
 *   1 events: &lt;demo.EventThroughput: void start()&gt;
 * </pre>
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 * @see #setTrackSpectrum(boolean)
 * @see #getSpectrum()
 * @see StatisticalController
 */
public class SimulationController extends Devi implements StatisticalController {
    private static final Logger log = LoggerFactory.getLogger(SimulationController.class);

    protected long               endTime           = Long.MAX_VALUE;
    protected Queue<EventImpl>   eventQueue;
    protected volatile boolean   simulationRunning = false;

    /** The thread that runs the event loop, while it does */
    private volatile Thread       loop;
    private final Queue<Runnable> submitted = new LinkedBlockingQueue<>();
    /** The time of the event last processed. A submitted call runs no earlier. */
    private       long            lastEventTime;
    /** The time of the submitted calls last accepted. Later ones run no earlier, which keeps a sender's order. */
    private       long            lastCallTime;
    /** Calls were accepted, and no event after their time has run yet */
    private       boolean         callsAccepted;
    /** The next event loop continues the last one, instead of beginning at the start time */
    private       boolean         continuing;

    public SimulationController() {
        this(new PriorityQueue<>());
    }

    public SimulationController(Queue<EventImpl> eventQueue) {
        this.eventQueue = eventQueue;
        super.setName("Prime Mover Simulation Event Evaluation");
        super.setTrackSpectrum(true);
    }

    /**
     * Drop all queued events and submitted calls, and reset the clock and the statistics. The next event loop begins at
     * the start time.
     */
    @Override
    public void clear() {
        if (simulationRunning) {
            throw new IllegalStateException("Cannot clear the controller while the simulation is running");
        }
        super.clear();
        drop(eventQueue);
        submitted.clear();
        resetStatistics();
        continuing = false;
    }

    /**
     * Process events in time order until there are none left, or the next one is at or after the end time.
     * <p>
     * Events at or after the end time stay queued. Calling this again carries on from where the clock stopped, with the
     * events queued since and those left over if the end time has moved. To begin again at the start time, with the
     * event count at zero, call {@link #setStartTime(long)} or {@link #clear()} first.
     * <p>
     * The current thread waits while the events run on threads of this controller.
     *
     * @throws SimulationException if an event fails, or the current thread is interrupted. An event that is running then
     *                             has five seconds to finish or block, the events that have not run stay queued, and the
     *                             thread stays interrupted.
     * @throws IllegalStateException if the start time is after the end time
     * @throws SimulationEnd       if an event ended the simulation, for example with {@code Kronos.endSimulation()}
     */
    public void eventLoop() throws SimulationException {
        if (!continuing && getSimulationStart() > endTime) {
            throw new IllegalStateException(
            "Start time (" + getSimulationStart() + ") cannot be after end time (" + endTime + ")");
        }
        simulationRunning = true;
        loop = Thread.currentThread();
        try {
            if (!continuing) {
                begin();
            } else {
                lastCallTime = Math.max(lastCallTime, getCurrentTime());
            }
            callsAccepted = false;
            log.info("[SimulationController] Simulation '{}' started at time {}", getName(), getCurrentTime());
            try {
                run(new Source());
            } finally {
                setSimulationEnd(getCurrentTime());
                log.info("[SimulationController] Simulation '{}' ended at time {} ({} events processed)",
                        getName(), getSimulationEnd(), getTotalEvents());
            }
        } finally {
            loop = null;
            simulationRunning = false;
        }
    }

    /**
     * Answer the scheduled end time of the simulation.
     * <p>
     * The end time determines when the event loop terminates. Events scheduled
     * at or after this time will not be processed.
     *
     * @return the scheduled end time (in simulation time units)
     */
    public long getEndTime() {
        return endTime;
    }

    /**
     * Answer the start time of the simulation.
     * <p>
     * This is the time value at which the simulation began execution,
     * as set by {@link #setStartTime(long)} or defaulting to 0.
     *
     * @return the simulation start time (in simulation time units)
     */
    public long getStartTime() {
        return getSimulationStart();
    }

    /**
     * Set the scheduled end time of the simulation.
     * <p>
     * The end time determines when {@link #eventLoop()} will terminate. Events scheduled
     * at times greater than or equal to this value will not be processed.
     * <p>
     * <b>Valid Call Timing:</b>
     * <ul>
     *   <li>BEFORE calling {@link #eventLoop()} - configures when simulation should stop</li>
     *   <li>DURING event processing - dynamically adjusts simulation termination time</li>
     * </ul>
     * <p>
     * <b>Typical Usage Pattern:</b>
     * <pre>{@code
     * var controller = new SimulationController();
     * controller.setCurrentTime(0);    // Set initial clock to 0
     * controller.setStartTime(0);      // Simulation begins at time 0
     * controller.setEndTime(1000);     // Simulation terminates at time 1000
     * // ... schedule initial events ...
     * controller.eventLoop();          // Run until time >= 1000
     * }</pre>
     * <p>
     * <b>Relationship to Other Time Methods:</b>
     * <ul>
     *   <li>{@link #setStartTime(long)} - defines where simulation begins</li>
     *   <li>{@link #setCurrentTime(long)} - sets the initial simulation clock value</li>
     *   <li>{@link Devi#getCurrentTime()} - reads the current simulation time</li>
     * </ul>
     *
     * @param endTime the simulation end time (in simulation time units)
     * @throws IllegalArgumentException if endTime is negative
     * @throws IllegalArgumentException if endTime is less than the current start time
     */
    public void setEndTime(long endTime) {
        if (endTime < 0) {
            throw new IllegalArgumentException("End time cannot be negative: " + endTime);
        }
        if (endTime < getSimulationStart()) {
            throw new IllegalArgumentException(
            "End time (" + endTime + ") cannot be less than start time (" + getSimulationStart() + ")");
        }
        this.endTime = endTime;
    }

    /**
     * Set the name of the simulation.
     * 
     * @param name
     */
    @Override
    public void setName(String name) {
        super.setName(name);
    }

    /**
     * Set the start time of the simulation.
     * <p>
     * This defines the initial time value when the simulation begins. When {@link #eventLoop()}
     * starts, it will set the simulation clock to this value (or 0 if negative).
     * <p>
     * <b>Valid Call Timing:</b>
     * <ul>
     *   <li>BEFORE calling {@link #eventLoop()} - configures initial simulation time</li>
     *   <li>NOT VALID during or after {@link #eventLoop()} - will not affect running simulation</li>
     * </ul>
     * <p>
     * <b>Typical Usage Pattern:</b>
     * <pre>{@code
     * var controller = new SimulationController();
     * controller.setStartTime(0);      // Simulation will begin at time 0
     * controller.setEndTime(1000);     // Simulation will end at time 1000
     * // ... schedule initial events ...
     * controller.eventLoop();          // Clock starts at startTime
     * }</pre>
     * <p>
     * <b>Relationship to Other Time Methods:</b>
     * <ul>
     *   <li>{@link #setCurrentTime(long)} - sets the current simulation clock before the loop starts</li>
     *   <li>{@link #setEndTime(long)} - defines when simulation terminates</li>
     *   <li>{@link #getSimulationStart()} - retrieves the actual start time used</li>
     * </ul>
     * <p>
     * <b>Important Notes:</b>
     * <ul>
     *   <li>Negative values are normalized to 0 when {@link #eventLoop()} starts</li>
     *   <li>This also sets the simulation clock, so events posted before the loop are at the start time</li>
     *   <li>Events that are already queued keep their times</li>
     * </ul>
     *
     * @param startTime the simulation start time (in simulation time units)
     * @throws IllegalArgumentException if startTime is negative
     * @throws IllegalStateException if called during simulation execution
     */
    public void setStartTime(long startTime) {
        if (startTime < 0) {
            throw new IllegalArgumentException("Start time cannot be negative: " + startTime);
        }
        if (simulationRunning) {
            throw new IllegalStateException("Cannot change start time while simulation is running");
        }
        setSimulationStart(startTime);
        // Events that are posted before the loop begin at the start time
        super.setCurrentTime(startTime);
        continuing = false;
    }

    /**
     * Set the current simulation time.
     * <p>
     * This method directly sets the simulation clock to the specified value. It is typically
     * used BEFORE starting the simulation to initialize the clock.
     * <p>
     * <b>Valid Call Timing:</b>
     * <ul>
     *   <li>BEFORE calling {@link #eventLoop()} - initializes the simulation clock</li>
     *   <li>NOT RECOMMENDED during event processing - the event loop manages time advancement</li>
     * </ul>
     * <p>
     * <b>Typical Usage Pattern:</b>
     * <pre>{@code
     * var controller = new SimulationController();
     * controller.setStartTime(0);      // Simulation begins at time 0
     * controller.setCurrentTime(0);    // Initialize clock to 0
     * controller.setEndTime(1000);     // Simulation ends at time 1000
     * // ... schedule initial events ...
     * controller.eventLoop();          // Run simulation
     * }</pre>
     * <p>
     * <b>Relationship to Other Time Methods:</b>
     * <ul>
     *   <li>{@link #setStartTime(long)} - defines the logical start time for statistics</li>
     *   <li>{@link #setEndTime(long)} - defines when simulation terminates</li>
     *   <li>{@link Devi#getCurrentTime()} - reads the current simulation time</li>
     *   <li>{@link Devi#advance(long)} - advances time by a relative duration</li>
     * </ul>
     * <p>
     * <b>Important Notes:</b>
     * <ul>
     *   <li>This method sets the absolute time value, not a relative offset</li>
     *   <li>During event processing, time is advanced automatically by the event loop</li>
     *   <li>Already-scheduled events with times before the new current time will still execute</li>
     *   <li>{@link #setStartTime(long)} sets the clock too, and the first loop begins at the start time</li>
     * </ul>
     *
     * @param time the simulation time to set (in simulation time units)
     * @throws IllegalArgumentException if time is negative
     * @throws IllegalStateException if called during simulation execution
     */
    @Override
    public void setCurrentTime(long time) {
        if (time < 0) {
            throw new IllegalArgumentException("Current time cannot be negative: " + time);
        }
        if (simulationRunning) {
            throw new IllegalStateException(
            "Cannot directly set current time during simulation - time is managed by the event loop");
        }
        super.setCurrentTime(time);
    }

    private void begin() {
        resetStatistics();
        final var start = getSimulationStart();
        super.setCurrentTime(start);  // Use super to bypass validation for internal initialization
        lastEventTime = start;
        lastCallTime = start;
        continuing = true;
    }

    /**
     * Process the next queued event, dropping any cancelled events before it. The next {@link #eventLoop()} carries on
     * from there.
     *
     * @throws NoSuchElementException if there are no more events
     * @throws SimulationException
     */
    public void singleStep() throws SimulationException {
        requireNotInterrupted();
        var next = eventQueue.remove();
        if (!continuing) {
            begin();
        }
        try {
            while (!step(next)) {
                // it was cancelled
                next = eventQueue.remove();
            }
        } finally {
            setSimulationEnd(getCurrentTime());
        }
    }

    /**
     * Run one event.
     *
     * @return false if the event was cancelled, and so did not run
     */
    private boolean step(EventImpl event) throws SimulationException {
        try {
            evaluate(event);
            return !event.isCancelled();
        } finally {
            if (!event.isCancelled()) {
                passed(event);
            }
        }
    }

    /**
     * Note that the event has run, or failed.
     */
    private void passed(EventImpl event) {
        lastEventTime = event.getTime();
        if (lastEventTime > lastCallTime) {
            callsAccepted = false;
        }
        // Clear references to allow garbage collection of entities and caller chains
        event.clearReferences();
    }

    private final class Source extends EventSource {
        @Override
        protected EventImpl next() throws SimulationException {
            if (!callsAccepted || eventQueue.isEmpty()) {
                acceptSubmitted();
            }
            final var next = eventQueue.peek();
            if (next == null || !next.isCancelled() && next.getTime() >= endTime) {
                return null;
            }
            requireNotInterrupted();
            // Another thread may cancel the event at any moment, so the loop looks at the queue again after each one
            return eventQueue.remove();
        }

        /** An interrupt does not matter if there is nothing left to run, which next() knows */
        @Override
        protected boolean endsWhenInterrupted() {
            return false;
        }

        @Override
        protected void ran(EventImpl event) {
            passed(event);
        }

        @Override
        protected boolean failed(EventImpl event, Throwable failure) {
            passed(event);
            return false;
        }
    }

    /**
     * Advance the clock, as {@code Kronos.sleep} does. While {@link #eventLoop()} runs, only its events may do this.
     *
     * @throws IllegalStateException    if the event loop is running, and this is called from a thread that does not run
     *                                  one of its events
     * @throws IllegalArgumentException if the duration is negative
     */
    @Override
    public void advance(long duration) {
        if (isRunningElsewhere()) {
            throw new IllegalStateException(refusal("advance the clock by " + duration));
        }
        super.advance(duration);
    }

    /**
     * Queue an event. While {@link #eventLoop()} runs, only its events may do this.
     *
     * @throws IllegalStateException    if the event loop is running, and this is called from a thread that does not run
     *                                  one of its events
     * @throws IllegalArgumentException if the event is for a time before that of the running event
     */
    @Override
    public void post(EventImpl event) {
        if (isRunningElsewhere()) {
            throw new IllegalStateException(refusal("post " + event));
        }
        requireNotPast(event);
        enqueue(eventQueue, event);
    }

    /**
     * Hand this controller a call from any thread. This is the only safe way for a thread other than the one running
     * the simulation to give a running controller work. Posting an event or moving the clock from another thread is refused.
     * <p>
     * The event loop runs the call as an event at the time of the event it last processed, after any events already
     * queued for that time. This may be before a time that event reached with {@code sleep}. Event methods that the
     * call invokes are posted to this controller. Calls from one thread run in the order they were submitted. When a
     * call arrives depends on thread timing, so a run that uses this is not repeatable.
     * <p>
     * Calls do not hold up the simulation: once the loop has accepted the calls that are waiting, it accepts more only
     * after it has processed a later event, or when nothing is queued. A call that has to wait for a later event runs
     * at that event's time, so how much simulated time passes before a call runs depends on what is queued here.
     * <p>
     * The event loop does not wait for calls: it returns when nothing is queued, or when the next event is at or after
     * the end time. In the second case it can leave behind calls that arrived after the last ones it accepted. A call
     * left behind, or submitted while the loop is not running, waits for the next {@link #eventLoop()}, and runs no
     * earlier than where the clock stopped.
     * <p>
     * With nothing else queued, the loop goes on for as long as calls keep coming. Calls do not move the clock, so the
     * end time does not stop it.
     *
     * @param call the call to run in the simulation
     */
    public void submit(Runnable call) {
        submitted.add(Objects.requireNonNull(call, "call cannot be null"));
    }

    /**
     * @return true if the event loop is running, and this thread neither started it nor runs one of its events
     */
    private boolean isRunningElsewhere() {
        final var running = loop;
        return running != null && running != Thread.currentThread() && !isCalledFromEvent();
    }

    private String refusal(String what) {
        return "Cannot " + what + " from thread '" + Thread.currentThread().getName() + "' while '" + getName() +
               "' is running on another thread: hand the call to submit(Runnable)";
    }

    private void acceptSubmitted() {
        // Take only what is there now, so that a steady stream of calls cannot hold up the simulation
        int waiting = submitted.size();
        if (waiting == 0) {
            return;
        }
        callsAccepted = true;
        lastCallTime = Math.max(lastCallTime, lastEventTime);
        for (; waiting > 0; waiting--) {
            postCall(lastCallTime, submitted.remove());
        }
    }
}
