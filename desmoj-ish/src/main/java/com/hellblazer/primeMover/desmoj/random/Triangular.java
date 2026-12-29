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
 * Values between two bounds with a peak, for when little more than a guess is known. The peak can be at a bound.
 */
public class Triangular extends ContinuousDistribution {
    private final double min;
    private final double mode;
    private final double max;

    public Triangular(double min, double mode, double max) {
        this(min, mode, max, anySeed());
    }

    public Triangular(double min, double mode, double max, long seed) {
        super(seed);
        if (!(min <= mode && mode <= max && min < max)) {
            throw new IllegalArgumentException("Must have min <= mode <= max: " + min + ", " + mode + ", " + max);
        }
        this.min = finite("Min", min);
        this.mode = mode;
        this.max = finite("Max", max);
    }

    @Override
    protected Double sample(RandomGenerator random) {
        final var u = random.nextDouble();
        return u < (mode - min) / (max - min) ? min + Math.sqrt(u * (max - min) * (mode - min))
                                              : max - Math.sqrt((1 - u) * (max - min) * (max - mode));
    }
}
