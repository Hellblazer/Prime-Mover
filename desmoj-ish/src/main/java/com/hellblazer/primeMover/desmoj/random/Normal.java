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
 * The normal, or Gaussian, distribution. Its values can be negative: see {@link #truncated}.
 */
public class Normal extends ContinuousDistribution {
    private final double mean;
    private final double standardDeviation;

    public Normal(double mean, double standardDeviation) {
        this(mean, standardDeviation, anySeed());
    }

    public Normal(double mean, double standardDeviation, long seed) {
        super(seed);
        this.mean = finite("Mean", mean);
        this.standardDeviation = positive("Standard deviation", standardDeviation);
    }

    @Override
    protected Double sample(RandomGenerator random) {
        return mean + standardDeviation * random.nextGaussian();
    }
}
