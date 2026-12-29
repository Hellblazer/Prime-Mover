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
 * The time that a number of phases take one after the other, each exponential with the same mean.
 */
public class Erlang extends Gamma {
    public Erlang(int phases, double mean) {
        this(phases, mean, anySeed());
    }

    /**
     * @param mean of all phases together
     */
    public Erlang(int phases, double mean, long seed) {
        super(positive("Phases", phases), positive("Mean", mean) / phases, seed);
    }
}
