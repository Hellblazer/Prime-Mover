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
 * All whole numbers from min to max, both included, are equally likely.
 */
public class UniformInteger extends Distribution<Integer> {
    private final int min;
    private final int max;

    public UniformInteger(int min, int max) {
        this(min, max, anySeed());
    }

    public UniformInteger(int min, int max, long seed) {
        super(seed);
        if (min > max) {
            throw new IllegalArgumentException("Min must not be more than max: " + min + ", " + max);
        }
        this.min = min;
        this.max = max;
    }

    @Override
    protected Integer sample(RandomGenerator random) {
        return (int) random.nextLong(min, max + 1L);
    }
}
