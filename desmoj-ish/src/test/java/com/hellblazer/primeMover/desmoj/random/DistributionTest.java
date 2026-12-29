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

import org.apache.commons.math3.distribution.ExponentialDistribution;
import org.apache.commons.math3.distribution.GammaDistribution;
import org.apache.commons.math3.distribution.GeometricDistribution;
import org.apache.commons.math3.distribution.IntegerDistribution;
import org.apache.commons.math3.distribution.LogNormalDistribution;
import org.apache.commons.math3.distribution.NormalDistribution;
import org.apache.commons.math3.distribution.PoissonDistribution;
import org.apache.commons.math3.distribution.RealDistribution;
import org.apache.commons.math3.distribution.TriangularDistribution;
import org.apache.commons.math3.distribution.UniformIntegerDistribution;
import org.apache.commons.math3.distribution.UniformRealDistribution;
import org.apache.commons.math3.distribution.WeibullDistribution;
import org.apache.commons.math3.stat.inference.ChiSquareTest;
import org.apache.commons.math3.stat.inference.KolmogorovSmirnovTest;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Compares the values drawn with the distributions of commons-math3, which share no code with these.
 */
public class DistributionTest {
    private static final long SEED = 20261229;
    /** The seed is fixed, so a test that passes once always does */
    private static final double SIGNIFICANCE = 0.001;

    private static void assertFits(RealDistribution expected, ContinuousDistribution actual) {
        var values = IntStream.range(0, 20_000).mapToDouble(i -> actual.sample()).toArray();
        var p = new KolmogorovSmirnovTest(null).kolmogorovSmirnovTest(expected, values);
        assertTrue(p > SIGNIFICANCE, actual.getClass().getSimpleName() + ": p = " + p);
    }

    private static void assertFits(IntegerDistribution expected, int cells, Distribution<Integer> actual) {
        var n = 20_000;
        var observed = new long[cells + 1];
        for (int i = 0; i < n; i++) {
            observed[Math.min(cells, actual.sample())]++;
        }
        var probabilities = new double[cells + 1];
        for (int i = 0; i < cells; i++) {
            probabilities[i] = expected.probability(i) * n;
        }
        probabilities[cells] = (1 - expected.cumulativeProbability(cells - 1)) * n;
        var p = new ChiSquareTest().chiSquareTest(probabilities, observed);
        assertTrue(p > SIGNIFICANCE, actual.getClass().getSimpleName() + ": p = " + p);
    }

    @Test
    public void continuousValuesFit() {
        assertFits(new UniformRealDistribution(null, 5, 15), new Uniform(5, 15, SEED));
        assertFits(new ExponentialDistribution(null, 7), new Exponential(7, SEED));
        assertFits(new NormalDistribution(null, 100, 15), new Normal(100, 15, SEED));
        assertFits(new LogNormalDistribution(null, 1, 0.5), new LogNormal(1, 0.5, SEED));
        assertFits(new TriangularDistribution(null, 5, 8, 20), new Triangular(5, 8, 20, SEED));
        assertFits(new TriangularDistribution(null, 5, 5, 20), new Triangular(5, 5, 20, SEED));
        assertFits(new TriangularDistribution(null, 5, 20, 20), new Triangular(5, 20, 20, SEED));
        assertFits(new GammaDistribution(null, 2.5, 3), new Gamma(2.5, 3, SEED));
        assertFits(new GammaDistribution(null, 0.4, 3), new Gamma(0.4, 3, SEED));
        assertFits(new GammaDistribution(null, 4, 2.5), new Erlang(4, 10, SEED));
        assertFits(new WeibullDistribution(null, 1.5, 10), new Weibull(1.5, 10, SEED));
        assertFits(new UniformRealDistribution(null, 0, 2), new Empirical(new double[] { 2, 0, 1 }, SEED));
    }

    @Test
    public void wholeNumbersFit() {
        assertFits(new PoissonDistribution(null, 4, 1e-12, 1000), 12, new Poisson(4, SEED));
        assertFits(new GeometricDistribution(null, 0.3), 15, new Geometric(0.3, SEED));
        assertFits(new UniformIntegerDistribution(null, 0, 5), 5, new UniformInteger(0, 5, SEED));
        assertEquals(0, new Geometric(1).sample());
        assertEquals(Integer.MAX_VALUE, new UniformInteger(Integer.MAX_VALUE, Integer.MAX_VALUE).sample());
    }

    @Test
    public void aLogNormalCanBeGivenByItsMean() {
        var distribution = LogNormal.withMean(50, 20, SEED);
        assertEquals(50, IntStream.range(0, 100_000).mapToDouble(i -> distribution.sample()).average().orElseThrow(),
                     0.3);
    }

    @Test
    public void choicesFollowTheirWeights() {
        var weights = new LinkedHashMap<String, Integer>();
        weights.put("never", 0);
        weights.put("seldom", 1);
        weights.put("often", 3);
        var choice = new Choice<>(weights, SEED);
        var coin = new Bernoulli(0.25, SEED);
        var often = 0;
        var heads = 0;
        for (int i = 0; i < 10_000; i++) {
            var each = choice.sample();
            assertNotEquals("never", each);
            often += each.equals("often") ? 1 : 0;
            heads += coin.sample() ? 1 : 0;
        }
        assertEquals(7500, often, 150);
        assertEquals(2500, heads, 150);
    }

    @Test
    public void durationsAreWholeAndNotNegative() {
        assertEquals(11, new Constant(10.5).sampleDuration());
        assertEquals(105, new Constant(10.5).sampleDuration(10));
        assertThrows(IllegalStateException.class, () -> new Constant(-1).sampleDuration());
        assertThrows(IllegalStateException.class, () -> new Constant(-0.4).sampleDuration());
        var truncated = new Normal(1, 5, SEED).truncated(0, Double.POSITIVE_INFINITY);
        for (int i = 0; i < 10_000; i++) {
            assertTrue(truncated.sampleDuration() >= 0);
        }
        assertThrows(IllegalStateException.class, () -> new Constant(5).truncated(0, 1).sample());
    }

    @Test
    public void aSeedRepeatsItsValues() {
        var distribution = new Exponential(100);
        var again = new Exponential(100, distribution.seed());
        var first = distribution.sample();
        assertEquals(first, again.sample());
        assertNotEquals(first, distribution.sample());
        distribution.reset();
        assertEquals(first, distribution.sample());
        distribution.reset(SEED);
        assertEquals(new Exponential(100, SEED).sample(), distribution.sample());
    }

    @Test
    public void streamsDifferByNameAndReplication() {
        var seeds = new HashSet<Long>();
        for (int i = 0; i < 100; i++) {
            var streams = new Streams(SEED).replication(i);
            for (var name : new String[] { "", "a", "b", "ab", "ba", "arrivals", "service" }) {
                assertTrue(seeds.add(streams.seed(name)));
                assertEquals(streams.seed(name), new Streams(SEED).replication(i).seed(name));
            }
        }
    }

    @Test
    public void badParametersAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> new Exponential(0));
        assertThrows(IllegalArgumentException.class, () -> new Exponential(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> new Uniform(5, 5));
        assertThrows(IllegalArgumentException.class, () -> new Uniform(0, Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> new Triangular(5, 4, 10));
        assertThrows(IllegalArgumentException.class, () -> new Normal(0, -1));
        assertThrows(IllegalArgumentException.class, () -> new Erlang(0, 1));
        assertThrows(IllegalArgumentException.class, () -> new Bernoulli(1.1));
        assertThrows(IllegalArgumentException.class, () -> new Geometric(0));
        assertThrows(IllegalArgumentException.class, () -> new Empirical(new double[] { 1 }));
        assertThrows(IllegalArgumentException.class, () -> new Choice<>(new LinkedHashMap<String, Integer>()));
    }
}
