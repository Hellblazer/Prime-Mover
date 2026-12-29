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

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.options.OptionsBuilder;
import org.openjdk.jmh.runner.options.TimeValue;
import org.openjdk.jmh.runner.options.VerboseMode;

/**
 * Runs every benchmark briefly with every parameter combination, so that one that no longer works fails the build. The
 * scores of such a run mean nothing.
 */
class BenchmarksRunTest {

    @Test
    void everyBenchmarkRuns() throws Exception {
        var options = new OptionsBuilder().forks(0)
                                          .warmupIterations(0)
                                          .measurementIterations(1)
                                          .measurementTime(TimeValue.milliseconds(10))
                                          .shouldFailOnError(true)
                                          .verbosity(VerboseMode.SILENT)
                                          .build();
        var ran = new Runner(options).run()
                                     .stream()
                                     .map(result -> result.getParams().getBenchmark().split("\\."))
                                     .map(name -> name[name.length - 2])
                                     .collect(Collectors.toSet());

        assertEquals(Set.of("EventThroughputBenchmark", "ContinuationThroughputBenchmark", "TrackingOverheadBenchmark",
                            "SpectrumTrackingBenchmark", "MemoryOverheadBenchmark",
                            "ContinuationBenchmark", "TransformationBenchmark"), ran);
    }
}
