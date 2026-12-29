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

package com.hellblazer.primeMover.desmoj.stats;

import com.hellblazer.primeMover.desmoj.report.Reportable;
import com.hellblazer.primeMover.runtime.Devi;
import com.hellblazer.primeMover.runtime.Framework;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Statistics of a value that changes over simulated time, such as the length of a queue. Each value counts for as long as
 * it holds.
 * <p>
 * They run from when this was created or last reset, or from the start of the simulation if that is later. An event that
 * moves the clock on with {@code Kronos.sleep} can be followed by one at an earlier time. The time between the two then
 * counts once, with the values of the first event.
 */
public class TimeWeighted implements Reportable {
    private final String name;
    private final Devi   controller;
    private       double value;
    private       double sum;
    private       double min;
    private       double max;
    private       long   begin;
    private       long   last;

    /**
     * Follow a value on the clock of the controller of this thread.
     */
    public TimeWeighted(String name, double initial) {
        this(name, Framework.getController(), initial);
    }

    public TimeWeighted(String name, Devi controller, double initial) {
        this.name = Objects.requireNonNull(name, "name cannot be null");
        this.controller = Objects.requireNonNull(controller, "controller cannot be null");
        this.value = requireFinite(initial);
        restart();
    }

    /**
     * The value is this from now on.
     */
    public void set(double newValue) {
        requireFinite(newValue);
        final var from = Math.max(last, controller.getSimulationStart());
        final var now = Math.max(from, controller.getCurrentTime());
        sum += value * (now - from);
        begin = Math.max(begin, controller.getSimulationStart());
        last = now;
        value = newValue;
        min = Math.min(min, value);
        max = Math.max(max, value);
    }

    /**
     * The value changes by this much now.
     */
    public void add(double difference) {
        set(value + difference);
    }

    /** The value now */
    public double value() {
        return value;
    }

    /**
     * The average until now. It is the value itself if no time has passed.
     */
    public double mean() {
        final var start = controller.getSimulationStart();
        final var from = Math.max(last, start);
        final var now = Math.max(from, controller.getCurrentTime());
        final var observed = now - Math.max(begin, start);
        return observed == 0 ? value : (sum + value * (now - from)) / observed;
    }

    public double min() {
        return min;
    }

    public double max() {
        return max;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public String type() {
        return "TimeWeighted";
    }

    @Override
    public Map<String, Number> statistics() {
        final var statistics = new LinkedHashMap<String, Number>();
        statistics.put("value", value);
        statistics.put("mean", mean());
        statistics.put("minimum", min);
        statistics.put("maximum", max);
        return statistics;
    }

    @Override
    public void reset() {
        restart();
    }

    private void restart() {
        sum = 0;
        min = value;
        max = value;
        begin = controller.getCurrentTime();
        last = begin;
    }

    private static double requireFinite(double value) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("Not a finite value: " + value);
        }
        return value;
    }
}
