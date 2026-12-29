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
import org.apache.commons.math3.distribution.TDistribution;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Statistics of single observations, such as how long each customer stayed. For a value that holds for some time, such as
 * the length of a queue, use {@link TimeWeighted}.
 */
public class Tally implements Reportable {
    private final String name;
    private       long   count;
    private       double mean;
    /** The sum of the squared differences from the mean, by Welford's method */
    private       double squares;
    private       double min;
    private       double max;

    public Tally(String name) {
        this.name = Objects.requireNonNull(name, "name cannot be null");
        clear();
    }

    /**
     * @throws IllegalArgumentException if the value is infinite or NaN
     */
    public void add(double value) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("Not a finite value: " + value);
        }
        count++;
        final var difference = value - mean;
        mean += difference / count;
        squares += difference * (value - mean);
        min = Math.min(min, value);
        max = Math.max(max, value);
    }

    public long count() {
        return count;
    }

    /**
     * @return the mean, or NaN if there are no observations
     */
    public double mean() {
        return count == 0 ? Double.NaN : mean;
    }

    /**
     * @return the sample standard deviation, or NaN if there are fewer than two observations
     */
    public double standardDeviation() {
        return count < 2 ? Double.NaN : Math.sqrt(squares / (count - 1));
    }

    /**
     * @return the smallest observation, or NaN if there are none
     */
    public double min() {
        return count == 0 ? Double.NaN : min;
    }

    /**
     * @return the largest observation, or NaN if there are none
     */
    public double max() {
        return count == 0 ? Double.NaN : max;
    }

    /**
     * Half the width of the confidence interval around the mean, by Student's t distribution.
     * <p>
     * This holds only if the observations are independent, as the results of replications are. Those within one run seldom
     * are: when one customer waits long, so does the next. The interval would come out too narrow.
     *
     * @param level such as 0.95
     * @return NaN if there are fewer than two observations
     */
    public double halfWidth(double level) {
        if (!(level > 0 && level < 1)) {
            throw new IllegalArgumentException("Level must be between 0 and 1: " + level);
        }
        if (count < 2) {
            return Double.NaN;
        }
        final var t = new TDistribution(null, count - 1).inverseCumulativeProbability((1 + level) / 2);
        return t * standardDeviation() / Math.sqrt(count);
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public String type() {
        return "Tally";
    }

    @Override
    public Map<String, Number> statistics() {
        final var statistics = new LinkedHashMap<String, Number>();
        statistics.put("count", count);
        statistics.put("mean", mean());
        statistics.put("standardDeviation", standardDeviation());
        statistics.put("minimum", min());
        statistics.put("maximum", max());
        return statistics;
    }

    @Override
    public void reset() {
        clear();
    }

    private void clear() {
        count = 0;
        mean = 0;
        squares = 0;
        min = Double.POSITIVE_INFINITY;
        max = Double.NEGATIVE_INFINITY;
    }
}
