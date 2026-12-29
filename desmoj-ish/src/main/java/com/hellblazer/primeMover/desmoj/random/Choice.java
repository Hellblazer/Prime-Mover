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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.random.RandomGenerator;

/**
 * One of several things, each with a weight. It is twice as likely as another if its weight is twice as much.
 *
 * @param <T> the type of the things
 */
public class Choice<T> extends Distribution<T> {
    private final List<T>  things;
    /** The weight of each thing and of all before it */
    private final double[] upTo;

    public Choice(Map<T, ? extends Number> weights) {
        this(weights, anySeed());
    }

    /**
     * @param weights in an order that is always the same, as that of a {@link LinkedHashMap} or a sorted map is.
     *                Otherwise, as with {@code Map.of}, the same seed can give other values in the next run.
     */
    public Choice(Map<T, ? extends Number> weights, long seed) {
        super(seed);
        final var ordered = new LinkedHashMap<T, Number>(weights);
        things = List.copyOf(ordered.keySet());
        upTo = new double[things.size()];
        var total = 0.0;
        var i = 0;
        for (var weight : ordered.values()) {
            if (!(weight.doubleValue() >= 0)) {
                throw new IllegalArgumentException("Weight cannot be negative: " + weight);
            }
            total += weight.doubleValue();
            upTo[i++] = total;
        }
        positive("The sum of the weights", total);
    }

    @Override
    protected T sample(RandomGenerator random) {
        final var u = random.nextDouble() * upTo[upTo.length - 1];
        for (int i = 0; ; i++) {
            if (u < upTo[i] || i == upTo.length - 1) {
                return things.get(i);
            }
        }
    }
}
