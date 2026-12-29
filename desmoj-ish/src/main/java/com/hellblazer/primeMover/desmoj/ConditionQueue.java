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

import com.hellblazer.primeMover.annotations.Blocking;
import com.hellblazer.primeMover.annotations.Entity;
import com.hellblazer.primeMover.api.Event;
import com.hellblazer.primeMover.desmoj.report.Reportable;
import com.hellblazer.primeMover.runtime.Devi;
import com.hellblazer.primeMover.runtime.EventImpl;
import com.hellblazer.primeMover.runtime.Framework;
import com.hellblazer.primeMover.runtime.Kairos;

import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Lets entities wait until something is true of the model, such as that the tide is in and a tug is free.
 * <pre>{@code
 * // the one who waits
 * harbour.waitUntil(() -> tide.isHigh() && tugs > 0);
 * tugs--;
 *
 * // whoever changes what a condition depends on
 * tugs++;
 * harbour.changed();
 * }</pre>
 * Nothing notices a change by itself, so {@link #changed()} must be called after each one that can make a condition true.
 * <p>
 * Conditions are checked in the order that the entities came, passing over those that are false. An entity whose
 * condition holds goes on until it blocks or ends before the next condition is checked, so what it changes meanwhile
 * counts for the others. It checks its condition itself as it goes on, and keeps its place if an event in between has
 * made it false. So it can rely on its condition.
 * <p>
 * It belongs to the controller of the thread that creates it.
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
@Entity(Primitive.class)
public class ConditionQueue implements Reportable {
    /** An entity that waits, which stays in the queue until it has found its condition true or given up */
    static final class Waiter {
        private final BooleanSupplier condition;
        private final long            timeout;
        private       long            since;
        private       Event           timer;
        /** The caller to resume, while it is suspended */
        private       EventImpl       suspended;
        private       boolean         entered;
        private       boolean         expired;

        private Waiter(BooleanSupplier condition, long timeout) {
            this.condition = condition;
            this.timeout = timeout;
        }
    }

    private final String         name;
    private final Devi           controller = Framework.getController();
    private final List<Waiter>   waiters    = new LinkedList<>();
    private final WaitStatistics statistics = new WaitStatistics(controller);

    public ConditionQueue() {
        this("ConditionQueue");
    }

    public ConditionQueue(String name) {
        this.name = Objects.requireNonNull(name, "name cannot be null");
    }

    /**
     * Wait until the condition is true, which it may be already.
     *
     * @param condition only looks at the model, and changes nothing
     */
    public void waitUntil(BooleanSupplier condition) {
        waitUntil(condition, WaitList.FOREVER);
    }

    /**
     * Wait until the condition is true, but give up after the given time. If it is true when the time is over, that
     * counts.
     *
     * @return false if the condition was not true in time
     */
    public boolean waitUntil(BooleanSupplier condition, long timeout) {
        // A plain method, so that the last check runs in the caller's own event, with nothing between it and the caller
        Objects.requireNonNull(condition, "condition cannot be null");
        WaitList.requireTimeout(timeout);
        if (condition.getAsBoolean() && !isSomeoneAhead()) {
            statistics.passed();
            return true;
        }
        final var waiter = new Waiter(condition, timeout);
        boolean holds;
        do {
            suspend(waiter);
            try {
                holds = condition.getAsBoolean();
            } catch (RuntimeException | Error e) {
                // The model may go on after this, and those behind must not wait for this one
                statistics.failed();
                leave(waiter);
                throw e;
            }
        } while (!holds && !waiter.expired);
        if (holds) {
            statistics.served(waiter.since);
        } else {
            statistics.gaveUp();
        }
        leave(waiter);
        return holds;
    }

    private void leave(Waiter waiter) {
        waiters.remove(waiter);
        if (waiter.timer != null) {
            waiter.timer.cancel();
        }
        changed();
    }

    private boolean isSomeoneAhead() {
        return waiters.stream().anyMatch(waiter -> isGoingOn(waiter) || waiter.condition.getAsBoolean());
    }

    /** Whether it has been resumed, but has not left the queue or been suspended again */
    private static boolean isGoingOn(Waiter waiter) {
        return waiter.suspended == null;
    }

    /**
     * Keep the caller waiting until its condition or its time limit has to be looked at.
     */
    @Blocking
    void suspend(Waiter waiter) {
        if (waiter.expired) {
            return;
        }
        waiter.suspended = controller.swapCaller(null);
        if (!waiter.entered) {
            waiter.entered = true;
            waiter.since = controller.getCurrentTime();
            waiters.add(waiter);
            statistics.began();
            if (waiter.timeout <= Long.MAX_VALUE - 1 - waiter.since) {
                waiter.timer = controller.eventOf(waiter.timeout, () -> Kairos.run(() -> expire(waiter)));
            }
        }
        check();
    }

    private void expire(Waiter waiter) {
        waiter.expired = true;
        // First those ahead, whose check may still be in the event queue
        check();
        if (!isGoingOn(waiter)) {
            resume(waiter);
        }
    }

    private void resume(Waiter waiter) {
        final var caller = waiter.suspended;
        waiter.suspended = null;
        caller.setTime(controller.getCurrentTime());
        caller.getContinuation().setReturnValue(null);
        controller.post(caller);
    }

    /**
     * Check the conditions of those waiting, once the running event has blocked or ended.
     */
    public void changed() {
        // An event of its own, since the clock of one that has slept is ahead of the others
        Kairos.run(this::check);
    }

    /**
     * Let the first go on whose condition is true. When it leaves the queue, or is suspended again, the others are
     * checked.
     */
    private void check() {
        for (var waiter : waiters) {
            if (isGoingOn(waiter)) {
                return;
            }
            if (waiter.condition.getAsBoolean()) {
                resume(waiter);
                return;
            }
        }
    }

    /**
     * How many are waiting.
     */
    public int waiting() {
        return waiters.size();
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public String type() {
        return "ConditionQueue";
    }

    @Override
    public Map<String, Number> statistics() {
        final var statistics = new LinkedHashMap<String, Number>();
        this.statistics.report("", statistics);
        return statistics;
    }

    @Override
    public void reset() {
        statistics.reset();
    }
}
