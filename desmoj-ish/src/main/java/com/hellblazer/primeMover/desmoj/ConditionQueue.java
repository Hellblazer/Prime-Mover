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
import com.hellblazer.primeMover.desmoj.report.Reportable;
import com.hellblazer.primeMover.runtime.Framework;
import com.hellblazer.primeMover.runtime.Kairos;

import java.util.LinkedHashMap;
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
 * condition holds goes on until it blocks or ends before the next condition is checked. So it can rely on its condition,
 * and what it changes meanwhile counts for the others.
 * <p>
 * It belongs to the controller of the thread that creates it.
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
@Entity(Primitive.class)
public class ConditionQueue implements Reportable {
    private final String                    name;
    private final WaitList<BooleanSupplier> waiters = new WaitList<>(Framework.getController());
    /** True from when an entity is let go until it has run */
    private       boolean                   letting = false;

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
    @Blocking
    public void waitUntil(BooleanSupplier condition) {
        enter(condition, WaitList.FOREVER);
    }

    /**
     * Wait until the condition is true, but give up after the given time.
     *
     * @return false if the condition was not true in time
     */
    @Blocking
    public boolean waitUntil(BooleanSupplier condition, long timeout) {
        return enter(condition, timeout);
    }

    private boolean enter(BooleanSupplier condition, long timeout) {
        Objects.requireNonNull(condition, "condition cannot be null");
        waiters.suspend(condition, 0, timeout, false);
        changed();
        return false;
    }

    /**
     * Check the conditions of those waiting.
     */
    public void changed() {
        if (letting) {
            return;
        }
        for (var waiter : waiters) {
            if (waiter.request.getAsBoolean()) {
                waiters.resume(waiter, true);
                letting = true;
                // Runs after the event that has just been posted for the waiter
                Kairos.run(() -> {
                    letting = false;
                    changed();
                });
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
        waiters.report("", statistics);
        return statistics;
    }

    @Override
    public void reset() {
        waiters.reset();
    }
}
