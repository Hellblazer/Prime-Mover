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
 * True with a given probability.
 */
public class Bernoulli extends Distribution<Boolean> {
    private final double probability;

    public Bernoulli(double probability) {
        this(probability, anySeed());
    }

    public Bernoulli(double probability, long seed) {
        super(seed);
        this.probability = probability(probability);
    }

    @Override
    protected Boolean sample(RandomGenerator random) {
        return random.nextDouble() < probability;
    }
}
