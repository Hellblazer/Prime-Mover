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

import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;
import java.util.random.RandomGeneratorFactory;

/**
 * A source of random values. Each has a random stream of its own, so the same seed gives the same values however the
 * rest of the model changes. {@link Streams} derives the seeds of a model's distributions from one.
 *
 * @param <T> the type of the values
 */
public abstract class Distribution<T> {
    private static final RandomGeneratorFactory<RandomGenerator> FACTORY = RandomGeneratorFactory.of(
    "L64X128MixRandom");

    private long            seed;
    private RandomGenerator random;

    protected Distribution(long seed) {
        reset(seed);
    }

    /**
     * Draw the next value.
     */
    public T sample() {
        return Objects.requireNonNull(sample(random));
    }

    /**
     * Draw a value, with the generator as the only source of chance.
     */
    protected abstract T sample(RandomGenerator random);

    /**
     * Begin the same values again.
     */
    public final void reset() {
        reset(seed);
    }

    /**
     * Begin the values of another seed.
     */
    public final void reset(long newSeed) {
        seed = newSeed;
        random = FACTORY.create(newSeed);
    }

    /**
     * The seed, to repeat a run that did not choose one.
     */
    public final long seed() {
        return seed;
    }

    static long anySeed() {
        return ThreadLocalRandom.current().nextLong();
    }

    static double positive(String what, double value) {
        if (!(value > 0) || Double.isInfinite(value)) {
            throw new IllegalArgumentException(what + " must be positive: " + value);
        }
        return value;
    }

    static double finite(String what, double value) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(what + " must be finite: " + value);
        }
        return value;
    }

    static double probability(double value) {
        if (!(value >= 0 && value <= 1)) {
            throw new IllegalArgumentException("Probability must be from 0 to 1: " + value);
        }
        return value;
    }
}
