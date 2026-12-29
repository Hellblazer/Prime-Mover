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

import java.util.Arrays;
import java.util.random.RandomGenerator;

/**
 * Values spread like the measured ones, from the least to the greatest, with those in between interpolated. To draw only
 * the measured values themselves, use {@link Choice}.
 */
public class Empirical extends ContinuousDistribution {
    private final double[] measured;

    public Empirical(double[] measured) {
        this(measured, anySeed());
    }

    public Empirical(double[] measured, long seed) {
        super(seed);
        if (measured.length < 2) {
            throw new IllegalArgumentException("At least two values are needed: " + measured.length);
        }
        this.measured = measured.clone();
        for (var value : this.measured) {
            finite("Value", value);
        }
        Arrays.sort(this.measured);
    }

    @Override
    protected Double sample(RandomGenerator random) {
        final var position = random.nextDouble() * (measured.length - 1);
        final var index = (int) position;
        return measured[index] + (position - index) * (measured[index + 1] - measured[index]);
    }
}
