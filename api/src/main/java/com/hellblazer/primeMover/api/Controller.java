/**
 * Copyright (C) 2010 Hal Hildebrand. All rights reserved.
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
package com.hellblazer.primeMover.api;

import org.slf4j.Logger;

/**
 * The central control interface for Prime Mover's event-driven simulation framework. A Controller
 * manages the simulation clock, schedules and processes events, and maintains the execution context
 * for simulation entities.
 *
 * <p>Controllers are responsible for:
 * <ul>
 *   <li>Maintaining the simulation clock and advancing logical time</li>
 *   <li>Scheduling events at specific simulation times</li>
 *   <li>Processing events in time-ordered sequence</li>
 *   <li>Managing virtual thread continuations for blocking operations</li>
 *   <li>Providing debugging and tracing capabilities</li>
 * </ul>
 *
 * <p><b>Thread Safety:</b> Controllers are typically accessed through thread-local storage via
 * {@link Kronos#getController()}. An event always starts with the controller that runs it.
 *
 * <p><b>Implementations:</b>
 * <ul>
 *   <li>{@code SimulationController} - Standard discrete event simulation with statistics</li>
 *   <li>{@code SteppingController} - Step-through execution for debugging</li>
 *   <li>{@code RealTimeController} - Real-time paced simulation</li>
 * </ul>
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 * @see Kronos
 * @see Event
 * @see EntityReference
 */
public interface Controller {

    /**
     * Adds a listener that is told when events are posted, started, blocked, resumed, ended, failed and
     * cancelled. Adding a listener again has no effect. Listeners can be added and removed at any time, and stay
     * when the controller is cleared. A controller without listeners spends next to nothing on this.
     *
     * @param listener the listener to add (must not be null)
     * @throws UnsupportedOperationException if this controller does not support listeners
     * @see EventListener
     */
    default void addEventListener(EventListener listener) {
        throw new UnsupportedOperationException("Event listeners are not supported by " + getClass().getName());
    }

    /**
     * Removes a listener. Does nothing if it was not added.
     *
     * @param listener the listener to remove
     * @see #addEventListener(EventListener)
     */
    default void removeEventListener(EventListener listener) {
    }

    /**
     * Advances the simulation clock forward by the specified duration. This method updates the
     * current time without processing events—it's typically used for initialization or special
     * time manipulation scenarios.
     *
     * <p><b>Note:</b> Most simulation code should use {@link Kronos#sleep(long)} instead, which
     * calls this on the current controller.
     *
     * @param duration the number of time units to advance (must be non-negative)
     * @throws IllegalArgumentException if duration is negative
     * @see #setCurrentTime(long)
     * @see Kronos#sleep(long)
     */
    void advance(long duration);

    /**
     * Reinitializes the controller to its initial state, clearing all pending events and resetting
     * the simulation clock. This method is used to prepare for a new simulation run without creating
     * a new controller instance.
     *
     * <p><b>Effects:</b>
     * <ul>
     *   <li>Clears the event queue, and calls submitted from other threads that have not run (if applicable)</li>
     *   <li>Resets simulation time to 0</li>
     *   <li>Clears statistics (if applicable)</li>
     *   <li>Maintains configuration settings (debug flags, loggers)</li>
     * </ul>
     *
     * <p><b>Warning:</b> This does not reset the state of simulation entities. Entity state must
     * be managed separately.
     */
    void clear();

    /**
     * Returns the event currently being processed by this controller. This provides access to
     * event metadata such as scheduled time, signature, and event source chain.
     *
     * <p><b>Usage:</b> Primarily used for debugging, logging, and introspection during event
     * processing.
     *
     * <p>This does not say which thread the event is on: see {@link #isCalledFromEvent()}.
     *
     * @return the current event being processed, or null if no event is currently executing
     * @see Event
     * @see #isCalledFromEvent()
     */
    Event getCurrentEvent();

    /**
     * Returns the current logical time of the simulation clock. This is the time of the event
     * currently being processed, or the time of the next event to be processed if no event is
     * currently executing.
     *
     * <p>The simulation time is a logical clock measured in arbitrary time units (commonly
     * milliseconds or microseconds). It advances discretely as events are processed.
     *
     * @return the current simulation time (non-negative)
     * @see #setCurrentTime(long)
     * @see Kronos#currentTime()
     */
    long getCurrentTime();

    /**
     * Returns whether the calling thread is running an event of this controller. The controller runs one event at a
     * time, so if this is true, waiting here for another event, for example on a lock or a latch, may never end.
     *
     * <p>Any thread can ask. The answer is also true
     * <ul>
     *   <li>in an {@link EventListener}, when the controller calls it from the thread of an event</li>
     *   <li>in an event of another controller, while an event of this one waits for it because it started the run that
     *       the other event is in, or because it closes that controller and the other event was blocked</li>
     *   <li>in an event that is ending because its controller was closed, or that was interrupted while it was
     *       blocked. Other events can run at the same time as that one</li>
     * </ul>
     * It is false on a thread that an event has started, and on the thread that called the event loop, which only
     * waits. It does not depend on which controller is bound to the thread.
     *
     * <p>It is also false in the running event of a controller that something else started, even while an event of this
     * one closes that controller, or waits for its run to end before running it again. So false does not promise that
     * no event of this controller waits for the caller.
     *
     * @return true if the calling thread is running an event of this controller
     * @throws UnsupportedOperationException if this controller does not support the question
     * @see #getCurrentEvent()
     */
    default boolean isCalledFromEvent() {
        throw new UnsupportedOperationException("isCalledFromEvent is not supported by " + getClass().getName());
    }

    /**
     * Returns whether the controller is collecting detailed debug information about where events
     * are raised. When enabled, the controller records stack traces at event creation points.
     *
     * <p><b>Performance Impact:</b> Debug mode has significant overhead due to stack trace
     * collection and should only be enabled for troubleshooting.
     *
     * @return true if debug information is being collected
     * @see #setDebugEvents(boolean)
     */
    boolean isDebugEvents();

    /**
     * Returns whether the controller is tracking event source chains. When enabled, each event
     * maintains a reference to the event that caused it to be raised.
     *
     * <p><b>Memory Impact:</b> The reference is weak, so tracking does not keep processed events in
     * memory. A chain ends where its earlier events have been garbage collected.
     *
     * @return true if event sources are being tracked
     * @see #setTrackEventSources(boolean)
     * @see Event#getSource()
     */
    boolean isTrackEventSources();

    /**
     * Posts a blocking event that suspends the calling virtual thread until the event completes.
     * This method is used to implement continuation-based blocking operations via
     * {@link Kronos#blockingSleep(long)} and synchronous channel operations.
     *
     * <p>The calling thread will be suspended (using virtual thread continuations) and resumed
     * when the event completes execution. This enables CSP-style synchronous communication
     * patterns within the discrete event simulation.
     *
     * <p><b>Thread Model:</b> Only an event can make this call, on its own thread. From any other thread it fails.
     *
     * <p><b>Example Use Case:</b> Channel operations where a sender blocks until a receiver is ready.
     *
     * @param entity the target entity for the event (must not be null)
     * @param event the event ordinal identifying which method to invoke
     * @param arguments the arguments to pass to the event method
     * @return the return value from the event method (may be null)
     * @throws Throwable if the event method throws an exception
     * @throws IllegalArgumentException if entity is null or event ordinal is invalid
     * @see #postEvent(EntityReference, int, Object...)
     * @see Kronos#blockingSleep(long)
     */
    Object postContinuingEvent(EntityReference entity, int event, Object... arguments) throws Throwable;

    /**
     * Posts an event to be evaluated at the current simulation time. The event will be processed
     * in time order, after any events already posted for the same time.
     *
     * <p>This is the standard mechanism for scheduling events. The calling code continues
     * immediately—it does not wait for the event to execute.
     *
     * @param entity the target entity for the event (must not be null)
     * @param event the event ordinal identifying which method to invoke
     * @param arguments the arguments to pass to the event method
     * @throws IllegalArgumentException if entity is null or event ordinal is invalid
     * @see #postEvent(long, EntityReference, int, Object...)
     */
    void postEvent(EntityReference entity, int event, Object... arguments);

    /**
     * Posts an event to be evaluated at the specified absolute simulation time. The event will
     * be processed in time order, after any events already posted for the same time.
     *
     * <p><b>Time Semantics:</b> The time parameter is an absolute simulation time, not a relative
     * duration. To schedule an event 100 time units in the future, use
     * {@code getCurrentTime() + 100}.
     *
     * <p><b>Example:</b>
     * <pre>{@code
     * // Schedule an event 1000 time units from now
     * controller.postEvent(
     *     controller.getCurrentTime() + 1000,
     *     entityRef,
     *     methodOrdinal,
     *     arg1, arg2
     * );
     * }</pre>
     *
     * @param time the absolute simulation time at which to process the event
     * @param entity the target entity for the event (must not be null)
     * @param event the event ordinal identifying which method to invoke
     * @param arguments the arguments to pass to the event method
     * @throws IllegalArgumentException if the time is negative or before that of the event now running, on a controller
     *         other than {@code RealTimeController}
     * @see #postEvent(EntityReference, int, Object...)
     */
    void postEvent(long time, EntityReference entity, int event, Object... arguments);

    /**
     * Sets the simulation clock to the specified absolute time. This method directly manipulates
     * the clock and is typically only used during initialization or for special simulation control
     * scenarios.
     *
     * <p><b>Warning:</b> Setting time arbitrarily can violate event ordering. Ensure the new time
     * does not precede pending events in the queue.
     *
     * @param time the new simulation time (must be non-negative)
     * @throws IllegalArgumentException if time is negative or precedes pending events
     * @see #advance(long)
     * @see #getCurrentTime()
     */
    void setCurrentTime(long time);

    /**
     * Configures whether the controller collects debug information for raised events. When enabled,
     * the controller records stack traces showing where each event was created, which is invaluable
     * for debugging unexpected event scheduling.
     *
     * <p><b>Performance:</b> Debug mode walks the stack for each event raised. With events that do
     * almost nothing, this lowers throughput by 10% to 20% and allocates about 1.3 KB more per event.
     * Leave it off unless you need to know where events are raised.
     *
     * <p><b>Recovery Guidance:</b> To diagnose event scheduling issues, enable debug mode, run
     * a minimal reproduction case, then examine event sources using {@link Event#getSource()} and
     * {@link Event#printTrace()}.
     *
     * @param debug true to enable debug information collection, false to disable
     * @see #isDebugEvents()
     * @see Event#printTrace()
     */
    void setDebugEvents(boolean debug);

    /**
     * Configures an SLF4J logger to log each event as it starts, at info level: its scheduled time, its
     * signature and, with {@link #setDebugEvents(boolean)}, where it was raised. For a record of everything that
     * happens to events, including their ends and failures, add an {@code EventTrail} with
     * {@link #addEventListener(EventListener)}.
     *
     * <p><b>Example:</b>
     * <pre>{@code
     * Logger eventLog = LoggerFactory.getLogger("simulation.events");
     * controller.setEventLogger(eventLog);
     * }</pre>
     *
     * @param eventLog the logger to use for event tracing, or null to disable logging
     */
    void setEventLogger(Logger eventLog);

    /**
     * Configures whether the controller tracks event source chains. When enabled, each event
     * maintains a reference to the event that caused it to be scheduled, enabling causal analysis
     * via {@link Event#getSource()} and {@link Event#printTrace()}.
     *
     * <p><b>Memory Impact:</b> The reference is weak and costs about 32 bytes per event. Processed
     * events can still be garbage collected, so memory does not grow with the length of the
     * simulation, but a chain ends where its earlier events have been collected.
     *
     * <p>Combine with {@link #setDebugEvents(boolean)} to also see where each event was raised. For a
     * complete record of a long simulation, use {@link #addEventListener(EventListener)} instead.
     *
     * @param track true to enable event source tracking, false to disable
     * @see #isTrackEventSources()
     * @see Event#getSource()
     * @see Event#printTrace()
     */
    void setTrackEventSources(boolean track);

}
