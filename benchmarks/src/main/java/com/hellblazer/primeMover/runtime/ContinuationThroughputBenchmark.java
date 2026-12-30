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
import java.util.function.LongConsumer;

/**
 * JMH benchmark for measuring continuation (blocking event) throughput in Prime Mover
 * Measures virtual thread continuation overhead and return value throughput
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
public class ContinuationThroughputBenchmark extends EventBenchmark {
    private int completed;

    @Setup(Level.Iteration)
    public void setup() {
        start(false, true, false);
    }

    @TearDown(Level.Iteration)
    public void teardown() throws Exception {
        stop();
    }

    @Benchmark
    public int sleep() throws Exception {
        return runSleeps(Kairos::sleep, EVENTS);
    }

    @Benchmark
    public int blockingSleep() throws Exception {
        return runSleeps(Kairos::blockingSleep, EVENTS);
    }

    // Count calls that returned. A plain sleep advances the clock without raising another event.
    int runSleeps(LongConsumer sleep, int count) throws Exception {
        Framework.setController(controller);
        completed = 0;
        Kairos.run(() -> {
            for (var i = 0; i < count; i++) {
                sleep.accept(1);
                completed++;
            }
        });
        controller.eventLoop();
        if (completed != count) {
            throw new IllegalStateException("Completed " + completed + " of " + count + " sleeps");
        }
        return completed;
    }

    /**
     * Baseline: blocking event with no payload
     */
    @Benchmark
    public void blockingEventNoPayload() throws Exception {
        raise(() -> entity.blockingEventNoPayload());
    }

    /**
     * Blocking event with return value
     */
    @Benchmark
    public void blockingEventWithReturn(Blackhole blackhole) throws Exception {
        raise(() -> blackhole.consume(entity.blockingEventWithReturn()));
    }

    /**
     * Blocking event with parameter and return value
     */
    @Benchmark
    public void blockingEventWithParamAndReturn(Blackhole blackhole) throws Exception {
        raise(() -> blackhole.consume(entity.blockingEventWithParamAndReturn(42)));
    }

    /**
     * Blocking event with typical payload and return value
     */
    @Benchmark
    public void blockingEventTypicalPayload(Blackhole blackhole) throws Exception {
        raise(() -> blackhole.consume(entity.blockingEventTypicalPayload("test", 123, 3.14)));
    }
}
