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

package com.hellblazer.primeMover.desmoj.random;

import java.util.random.RandomGenerator;

/**
 * A distribution of real numbers.
 */
public abstract class ContinuousDistribution extends Distribution<Double> {
    protected ContinuousDistribution(long seed) {
        super(seed);
    }

    /**
     * Draw a value as a length of simulated time, rounded to a whole number.
     *
     * @throws IllegalStateException if the value is negative. Use {@link #truncated} if the distribution can be.
     */
    public long sampleDuration() {
        return sampleDuration(1);
    }

    /**
     * Draw a value and multiply it by the units of simulated time that 1 stands for. Rounding matters less the more
     * there are.
     *
     * @throws IllegalStateException if the value is negative. Use {@link #truncated} if the distribution can be.
     */
    public long sampleDuration(double scale) {
        final var duration = sample() * scale;
        // Before rounding, which would make 0 of a value such as -0.4
        if (!(duration >= 0)) {
            throw new IllegalStateException(
            "Negative duration " + duration + ". Use truncated(0, Double.POSITIVE_INFINITY) to leave these out");
        }
        return Math.round(duration);
    }

    /**
     * This distribution without the values outside the bounds, which are drawn again. The mean of what is left differs
     * from that of this distribution. The new one begins with this one's seed, and leaves this one as it is.
     */
    public ContinuousDistribution truncated(double min, double max) {
        if (!(min < max)) {
            throw new IllegalArgumentException("Min must be less than max: " + min + ", " + max);
        }
        final var whole = this;
        return new ContinuousDistribution(seed()) {
            private static final int TRIES = 100_000;

            @Override
            protected Double sample(RandomGenerator random) {
                for (int i = 0; i < TRIES; i++) {
                    final var value = whole.sample(random);
                    if (value >= min && value <= max) {
                        return value;
                    }
                }
                throw new IllegalStateException("No value from " + min + " to " + max + " in " + TRIES + " tries");
            }
        };
    }
}
