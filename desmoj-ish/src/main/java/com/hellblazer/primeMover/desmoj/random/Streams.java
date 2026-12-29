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

/**
 * Derives the seeds of a model's distributions from a single one.
 * <p>
 * A seed depends only on the name it is asked for by. So a new distribution in a model leaves the values of the others
 * as they are, and two variants of a model can be compared under the same arrivals and the same service times.
 *
 * @param seed the single seed
 */
public record Streams(long seed) {
    /**
     * The seed for the distribution of this name. Two with the same name would draw the same values.
     */
    public long seed(String name) {
        var hash = mix(seed);
        for (var c : name.toCharArray()) {
            hash = mix(hash ^ c);
        }
        return mix(hash ^ name.length());
    }

    /**
     * The streams of one repetition of the model, which are independent of those of the others.
     */
    public Streams replication(int number) {
        return new Streams(mix(mix(seed + 1) + number));
    }

    /** The mixing function of SplitMix64 */
    private static long mix(long z) {
        z += 0x9e3779b97f4a7c15L;
        z = (z ^ (z >>> 30)) * 0xbf58476d1ce4e5b9L;
        z = (z ^ (z >>> 27)) * 0x94d049bb133111ebL;
        return z ^ (z >>> 31);
    }
}
