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
 * How many independent arrivals there are in a period. Drawing a value takes time in proportion to the mean.
 */
public class Poisson extends Distribution<Integer> {
    private final double mean;

    public Poisson(double mean) {
        this(mean, anySeed());
    }

    public Poisson(double mean, long seed) {
        super(seed);
        this.mean = positive("Mean", mean);
    }

    @Override
    protected Integer sample(RandomGenerator random) {
        var count = 0;
        for (var time = random.nextExponential(); time < mean; time += random.nextExponential()) {
            count++;
        }
        return count;
    }
}
