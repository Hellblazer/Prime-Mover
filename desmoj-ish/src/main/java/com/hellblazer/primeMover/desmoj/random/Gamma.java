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
 * The gamma distribution. Its mean is shape times scale.
 */
public class Gamma extends ContinuousDistribution {
    private final double shape;
    private final double scale;

    public Gamma(double shape, double scale) {
        this(shape, scale, anySeed());
    }

    public Gamma(double shape, double scale, long seed) {
        super(seed);
        this.shape = positive("Shape", shape);
        this.scale = positive("Scale", scale);
    }

    @Override
    protected Double sample(RandomGenerator random) {
        if (shape < 1) {
            return scale * standard(shape + 1, random) * Math.pow(1 - random.nextDouble(), 1 / shape);
        }
        return scale * standard(shape, random);
    }

    /**
     * The method of Marsaglia and Tsang (2000), for shapes from 1.
     */
    private static double standard(double shape, RandomGenerator random) {
        final var d = shape - 1.0 / 3;
        final var c = 1 / Math.sqrt(9 * d);
        while (true) {
            final var x = random.nextGaussian();
            final var root = 1 + c * x;
            if (root > 0) {
                final var v = root * root * root;
                final var u = 1 - random.nextDouble();
                if (Math.log(u) < x * x / 2 + d - d * v + d * Math.log(v)) {
                    return d * v;
                }
            }
        }
    }
}
