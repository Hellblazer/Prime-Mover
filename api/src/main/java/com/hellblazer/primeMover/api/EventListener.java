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
 * {@code Kronos.blockingSleep}, is an event of its own that the caller is blocked on.
 *
 * <p>Some events never finish. One that is still queued when its controller is stopped or cleared is dropped, and nothing
 * more is reported for it, not even if it is cancelled. One that is blocked then is not reported again until something
 * resumes it in a later run, or {@code close()} ends it: it has then failed, or ended if it catches the
 * {@code SimulationEnd}. So each event that is posted gets at most one of {@link #ended}, {@link #failed} and
 * {@link #cancelled}.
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
 * Dropped events are not counted down, so after a stop that dropped some the count stays above zero, also through the
 * next start. Set it again after such a stop, when no event is running and before anything new is posted: to the number
 * of events that are blocked, or to zero if there are none.
 *
 * <p>To know whether an event is running now, keep the running event in an {@code AtomicReference}. Set it in
 * {@link #started} and {@link #resumed}, and in {@link #blocked}, {@link #ended} and {@link #failed} call
 * {@code running.compareAndSet(event, null)}. All five are needed, because others start and end while an event is
 * blocked. So is the comparison: a running event that closes its controller is still running when the blocked events have
 * failed.
 *
 * <p><b>Threads:</b> {@link #posted} and {@link #cancelled} are called by the thread that posts or cancels the event.
 * The others are called between events, so not two at a time, with one exception: the end of an event that outlives its
 * controller, or that {@code close()} ends, is reported by the event's own thread. What an event did is visible to the
 * listener when it ends, and by then the event is counted, and what it leads to is posted. So when as many events have
 * ended, failed or been cancelled as were posted, the controller has nothing left to do.
 *
 * <p><b>When an event has ended or failed, its own code is over</b>, including {@code finally} blocks. From then on it is
 * safe to stop the controller, as far as that event is concerned.
 *
 * <p><b>A listener only observes.</b> The controller waits for it, and for {@link #posted} it may hold the lock of its
 * queue, so a listener should be quick and not wait for other threads. It should not call event methods, and
 * should not cancel an event in {@link #posted} or close the controller in {@link #blocked}: the listeners after it would
 * hear of these in the wrong order. To react with an event, hand a call to the controller's {@code submit(Runnable)}. What a listener throws is logged, and does not
 * affect the event or the other listeners.
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
public interface EventListener {

    /**
     * The event was queued, for {@link Event#getTime()}. This is called before the event can start, and before the call
     * that posts it returns. A call handed to {@code submit(Runnable)} is posted when the controller accepts it: if the
     * controller is not running, at its next start.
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
