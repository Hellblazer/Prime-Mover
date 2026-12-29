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
 * The time until something fails. With a shape below 1 failures become rarer with age, and with one above 1 more
 * frequent.
 */
public class Weibull extends ContinuousDistribution {
    private final double shape;
    private final double scale;

    public Weibull(double shape, double scale) {
        this(shape, scale, anySeed());
    }

    public Weibull(double shape, double scale, long seed) {
        super(seed);
        this.shape = positive("Shape", shape);
        this.scale = positive("Scale", scale);
    }

    @Override
    protected Double sample(RandomGenerator random) {
        return scale * Math.pow(random.nextExponential(), 1 / shape);
    }
}
