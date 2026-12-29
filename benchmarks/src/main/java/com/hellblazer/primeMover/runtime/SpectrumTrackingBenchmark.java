/**
 * Copyright (C) 2025 Hal Hildebrand. All rights reserved.
 *
 * This file is part of the Prime Mover Event Driven Simulation Framework.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General
 * Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any
 * later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied
 * warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU Affero General Public License for more
 * details.
 *
 * You should have received a copy of the GNU Affero General Public License along with this program.  If not, see
 * <http://www.gnu.org/licenses/>.
 */

package com.hellblazer.primeMover.runtime;


import org.openjdk.jmh.annotations.*;
import org.openjdk.jmh.infra.Blackhole;

import java.util.concurrent.TimeUnit;

/**
 * JMH benchmark for comparing event spectrum tracking overhead
 * Measures the cost of tracking event type counts in ConcurrentHashMap
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
@State(Scope.Thread)
@OperationsPerInvocation(EventBenchmark.EVENTS)
@Warmup(iterations = 10, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 10, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(value = 3, jvmArgsAppend = {"-Xms2g", "-Xmx2g"})
public class SpectrumTrackingBenchmark extends EventBenchmark {

    @State(Scope.Benchmark)
    public static class SpectrumState {
        @Param({"false", "true"})
        public boolean trackSpectrum;
    }

    @Setup(Level.Iteration)
    public void setup(SpectrumState state) {
        start(false, state.trackSpectrum, false);
    }

    @TearDown(Level.Iteration)
    public void teardown() throws Exception {
        stop();
    }

    /**
     * Raise five event types in turn
     */
    @Benchmark
    @OperationsPerInvocation(EVENTS * 5)
    public void mixedEventTypes(SpectrumState state, Blackhole blackhole) throws Exception {
        raise(() -> {
            entity.eventNoPayload();
            entity.eventWithPrimitive(42);
            entity.eventWithMultiplePrimitives(1, 2L, 3.0);
            entity.blockingEventNoPayload();
            blackhole.consume(entity.blockingEventWithReturn());
        });
        blackhole.consume(controller.getSpectrum().size());
    }

    /**
     * Raise a single event type
     */
    @Benchmark
    public void singleEventType(SpectrumState state) throws Exception {
        raise(() -> entity.eventNoPayload());
    }
}
