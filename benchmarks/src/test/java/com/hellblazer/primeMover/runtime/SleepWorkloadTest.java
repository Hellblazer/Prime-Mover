// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hellblazer.primeMover.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SleepWorkloadTest {
    @Test
    void sameWorkAndElapsedTimeWithAndWithoutSuspension() throws Exception {
        var workload = new ContinuationThroughputBenchmark();
        workload.setup();
        try {
            var controller = workload.controller;
            assertEquals(7, workload.runSleeps(Kairos::sleep, 7));
            assertEquals(7, controller.getCurrentTime());
            assertEquals(1, controller.getTotalEvents());

            assertEquals(7, workload.runSleeps(Kairos::blockingSleep, 7));
            assertEquals(14, controller.getCurrentTime());
            assertTrue(controller.getTotalEvents() > 2);
        } finally {
            workload.teardown();
        }
    }
}
