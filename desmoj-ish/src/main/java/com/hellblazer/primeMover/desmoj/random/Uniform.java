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
 * All values from min, up to but not including max, are equally likely.
 */
public class Uniform extends ContinuousDistribution {
    private final double min;
    private final double max;

    public Uniform(double min, double max) {
        this(min, max, anySeed());
    }

    public Uniform(double min, double max, long seed) {
        super(seed);
        if (!(min < max)) {
            throw new IllegalArgumentException("Min must be less than max: " + min + ", " + max);
        }
        this.min = finite("Min", min);
        this.max = finite("Max", max);
    }

    @Override
    protected Double sample(RandomGenerator random) {
        return random.nextDouble(min, max);
    }
}
