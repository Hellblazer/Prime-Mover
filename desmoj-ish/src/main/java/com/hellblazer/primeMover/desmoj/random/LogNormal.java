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
 * Values whose logarithm is normally distributed, such as the time a person takes for a task.
 */
public class LogNormal extends ContinuousDistribution {
    private final double mu;
    private final double sigma;

    public LogNormal(double mu, double sigma) {
        this(mu, sigma, anySeed());
    }

    /**
     * @param mu    the mean of the logarithm
     * @param sigma the standard deviation of the logarithm
     */
    public LogNormal(double mu, double sigma, long seed) {
        super(seed);
        this.mu = finite("Mu", mu);
        this.sigma = positive("Sigma", sigma);
    }

    /**
     * The distribution whose values, not their logarithms, have this mean and standard deviation.
     */
    public static LogNormal withMean(double mean, double standardDeviation, long seed) {
        final var ratio = positive("Standard deviation", standardDeviation) / positive("Mean", mean);
        final var variance = Math.log1p(ratio * ratio);
        return new LogNormal(Math.log(mean) - variance / 2, Math.sqrt(variance), seed);
    }

    @Override
    protected Double sample(RandomGenerator random) {
        return Math.exp(mu + sigma * random.nextGaussian());
    }
}
