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

package com.hellblazer.primeMover.api;

/**
 * Told what happens to the events of a controller, see {@link Controller#addEventListener(EventListener)}. Implement
 * the methods you need.
 *
 * <p>An event is posted once, and then either cancelled or started. An event that has started may be blocked and
 * resumed any number of times, and finishes once: it has {@link #ended} or {@link #failed}. A blocking call, such as
 * {@code Kronos.blockingSleep}, is an event of its own that the caller is blocked on. An event that is still queued
 * when its controller is stopped, cleared or closed is dropped, and nothing more is reported for it.
 *
 * <p>All calls for one event get the same {@link Event} object, which is also the one that {@code Kronos.eventOf}
 * answers. The time is that of the controller's clock at the call. It can be later than {@link Event#getTime()},
 * because an event can sleep.
 *
 * <p><b>Example:</b> count what is unfinished, whether it succeeds or not.
 * <pre>{@code
 * controller.addEventListener(new EventListener() {
 *     public void posted(Event event, long time)                       { unfinished.incrementAndGet(); }
 *     public void cancelled(Event event, long time)                    { unfinished.decrementAndGet(); }
 *     public void ended(Event event, long time)                        { unfinished.decrementAndGet(); }
 *     public void failed(Event event, Throwable failure, long time)    { unfinished.decrementAndGet(); }
 * });
 * }</pre>
 *
 * <p>To know whether an event is running now, keep a flag that is set by {@link #started} and {@link #resumed}, and
 * cleared by {@link #blocked}, {@link #ended} and {@link #failed}. All five are needed: while an event is blocked, others
 * start and end.
 *
 * <p><b>Threads:</b> {@link #posted} and {@link #cancelled} are called by the thread that posts or cancels the event.
 * The others are called between events, so not two at a time, with one exception: the end of an event that outlives its
 * controller, or that {@code close()} ends, is reported by the event's own thread. What an event did is visible to the
 * listener when it ends, and by then the event is counted, and what it leads to is posted. So when as many events have
 * ended, failed or been cancelled as were posted, the controller has nothing left to do.
 *
 * <p><b>A listener only observes.</b> The controller waits for it, and for {@link #posted} it may hold the lock of its
 * queue, so a listener should be quick and not wait for other threads. It should not call event methods. To react with
 * an event, hand a call to the controller's {@code submit(Runnable)}. What a listener throws is logged, and does not
 * affect the event or the other listeners.
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
public interface EventListener {

    /**
     * The event was queued, for {@link Event#getTime()}.
     */
    default void posted(Event event, long time) {
    }

    /**
     * The event is about to run.
     */
    default void started(Event event, long time) {
    }

    /**
     * The event made a blocking call and waits for its result.
     *
     * @param on the event that is the blocking call. It was posted just before this.
     */
    default void blocked(Event event, Event on, long time) {
    }

    /**
     * The event is about to carry on after a blocking call, which has answered or thrown an exception.
     */
    default void resumed(Event event, long time) {
    }

    /**
     * The event has finished. This includes an event that ended the simulation, with {@code Kronos.endSimulation()}.
     */
    default void ended(Event event, long time) {
    }

    /**
     * The event has finished by throwing an exception. If it was a blocking call, the exception goes to the caller,
     * which has not failed itself unless this is called for it too.
     *
     * @param failure what the event threw. For an event that was blocked when its controller was closed, a
     *                {@code SimulationEnd}.
     */
    default void failed(Event event, Throwable failure, long time) {
    }

    /**
     * The event was cancelled, and will not run.
     */
    default void cancelled(Event event, long time) {
    }
}
