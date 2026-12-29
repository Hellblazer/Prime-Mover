/**
 * Copyright (C) 2024 Hal Hildebrand. All rights reserved.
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

package com.hellblazer.primeMover.desmoj;

import com.hellblazer.primeMover.api.Event;
import com.hellblazer.primeMover.desmoj.stats.Tally;
import com.hellblazer.primeMover.runtime.Devi;
import com.hellblazer.primeMover.runtime.EventImpl;
import com.hellblazer.primeMover.runtime.Kairos;

import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

/**
 * The callers that are blocked in a primitive, in the order in which they are to be served: by priority, and in the
 * order they came within a priority.
 * <p>
 * A primitive checks its state and, if the caller must wait, calls {@link #suspend} in the same event. In a second event
 * it could miss a change of state between the two.
 *
 * @param <R> what a caller waits for
 */
final class WaitList<R> implements Iterable<WaitList.Waiter<R>> {
    /** Wait without a time limit */
    static final long FOREVER = Long.MAX_VALUE;

    static final class Waiter<R> {
        private final EventImpl event;
        private final long      since;
        private final Object    ifTimedOut;
        private       Event     timer;
        final         R         request;
        final         int       priority;

        private Waiter(EventImpl event, R request, int priority, long since, Object ifTimedOut) {
            this.event = event;
            this.request = request;
            this.priority = priority;
            this.since = since;
            this.ifTimedOut = ifTimedOut;
        }
    }

    private final Devi            controller;
    private final Runnable        afterTimeout;
    private final List<Waiter<R>> waiters = new LinkedList<>();
    private final WaitStatistics  statistics;

    /**
     * @param afterTimeout run when a waiter has given up, which can make way for those behind it
     */
    WaitList(Devi controller, Runnable afterTimeout) {
        this.controller = controller;
        this.afterTimeout = afterTimeout;
        this.statistics = new WaitStatistics(controller);
    }

    WaitList(Devi controller) {
        this(controller, () -> {
        });
    }

    /**
     * Keep the caller of the running blocking event waiting after the event ends, until {@link #resume}. What the event
     * method itself returns is then ignored.
     *
     * @param timeout    how long the caller waits at most, or {@link #FOREVER}
     * @param ifTimedOut what the caller's call returns if it has waited that long
     */
    void suspend(R request, int priority, long timeout, Object ifTimedOut) {
        requireTimeout(timeout);
        final var now = controller.getCurrentTime();
        final var waiter = new Waiter<>(controller.swapCaller(null), request, priority, now, ifTimedOut);
        final var position = waiters.listIterator(waiters.size());
        while (position.hasPrevious()) {
            if (position.previous().priority >= priority) {
                position.next();
                break;
            }
        }
        position.add(waiter);
        statistics.began();
        if (timeout <= Long.MAX_VALUE - 1 - now) {
            waiter.timer = controller.eventOf(timeout, () -> Kairos.run(() -> expire(waiter)));
        }
    }

    /**
     * Check a timeout before anything changes.
     */
    static void requireTimeout(long timeout) {
        if (timeout < 0) {
            throw new IllegalArgumentException("Timeout cannot be negative: " + timeout);
        }
    }

    /**
     * Return the value from the call that the waiter is blocked in, at the current time.
     */
    void resume(Waiter<R> waiter, Object value) {
        waiters.remove(waiter);
        if (waiter.timer != null) {
            waiter.timer.cancel();
        }
        statistics.served(waiter.since);
        proceed(waiter, value);
    }

    /**
     * Count a caller that did not have to wait.
     */
    void passed() {
        statistics.passed();
    }

    private void expire(Waiter<R> waiter) {
        waiters.remove(waiter);
        statistics.gaveUp();
        proceed(waiter, waiter.ifTimedOut);
        afterTimeout.run();
    }

    private void proceed(Waiter<R> waiter, Object value) {
        waiter.event.setTime(controller.getCurrentTime());
        waiter.event.getContinuation().setReturnValue(value);
        controller.post(waiter.event);
    }

    boolean isEmpty() {
        return waiters.isEmpty();
    }

    int size() {
        return waiters.size();
    }

    Waiter<R> first() {
        return waiters.getFirst();
    }

    /** Over the waiters as they are now, so that they can be resumed meanwhile */
    @Override
    public Iterator<Waiter<R>> iterator() {
        return List.copyOf(waiters).iterator();
    }

    /** How long those who were served had waited, with 0 for those who did not have to */
    Tally waits() {
        return statistics.waits();
    }

    /**
     * Add the statistics under names that begin with the prefix, or as they are if it is empty.
     */
    void report(String prefix, Map<String, Number> report) {
        statistics.report(prefix, report);
    }

    void reset() {
        statistics.reset();
    }
}
