// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hellblazer.primeMover.controllers;

import com.hellblazer.primeMover.api.EntityReference;
import com.hellblazer.primeMover.api.SimulationException;
import com.hellblazer.primeMover.runtime.Kairos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(value = 15, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class ControllerContractTest {
    private static class Callback implements EntityReference {
        final List<Integer> calls = new ArrayList<>();

        @Override
        public Object __invoke(int event, Object[] args) {
            calls.add(event);
            if (args != null && args.length != 0) ((Runnable) args[0]).run();
            return null;
        }

        @Override
        public String __signatureFor(int event) {
            return "callback" + event;
        }
    }

    @Test
    void clockAdvancesAndDynamicCutoffLeaveDeferredEventsQueued() throws Exception {
        try (var c = new SimulationController()) {
            var target = new Callback();
            c.setEndTime(10);
            c.postEvent(0, target, 0, (Runnable) () -> c.advance(20));
            c.postEvent(5, target, 5, (Runnable) () -> c.setEndTime(8));
            c.postEvent(8, target, 8);
            c.postEvent(100, target, 100);
            c.eventLoop();
            assertEquals(List.of(0, 5), target.calls);
            c.setEndTime(10);
            c.eventLoop();
            assertEquals(List.of(0, 5, 8), target.calls);
            assertEquals(8, c.getSimulationEnd());
        }
    }

    /**
     * For a fixed, finite set of posts, let Q be the pending events ordered by
     * (timestamp, posting index), and E the exclusive end. No callbacks post,
     * cancel or throw. After k dispatches the trace is the first k elements of
     * the original order and Q is its remaining suffix. Initially k = 0.
     * If the head time is below E, removing that minimum preserves the invariant
     * and decreases |Q| by one. Advancing a callback's clock changes neither Q
     * nor E. Otherwise every remaining time is at least E, so the trace is
     * exactly the eligible prefix. The empty queue gives the same conclusion.
     *
     * Check the implementation against independent time buckets for all
     * 4^3 timestamp assignments and five cutoffs. Each callback advances beyond
     * every possible cutoff. Dynamic cutoffs are tested separately.
     */
    @Test
    void allSmallSchedulesMatchExclusiveSortedPrefix() throws Exception {
        for (int schedule = 0; schedule < 64; schedule++) {
            for (int end = 0; end <= 4; end++) {
                try (var c = new SimulationController()) {
                    c.setEndTime(end);
                    var target = new Callback();
                    var posted = new ArrayList<Integer>();
                    for (int i = 0; i < 3; i++) {
                        int time = (schedule >> (2 * i)) & 3;
                        posted.add(time);
                        c.postEvent(time, target, i, (Runnable) () -> c.advance(5));
                    }
                    // Bucket by timestamp, keeping the original post ordinals within each bucket.
                    var expected = new ArrayList<Integer>();
                    for (int t = 0; t < end; t++) {
                        for (int i = 0; i < posted.size(); i++) {
                            if (posted.get(i) == t) expected.add(i);
                        }
                    }
                    c.eventLoop();
                    assertEquals(expected, target.calls, "schedule=" + schedule + ", end=" + end);
                    assertEquals(expected.size(), c.getTotalEvents());
                }
            }
        }
    }

    @Test
    void clearDiscardsPendingWorkAndMeasurementsButRetainsSettings() throws Exception {
        var target = new Callback();
        try (var c = new SimulationController()) {
            c.setEndTime(10);
            c.setTrackSpectrum(true);
            c.postEvent(1, target, 1);
            c.postEvent(2, target, 2);
            c.singleStep();
            assertFalse(c.getSpectrum().isEmpty());
            c.clear();
            assertEquals(0, c.getTotalEvents());
            assertEquals(0, c.getCurrentTime());
            assertTrue(c.getSpectrum().isEmpty());
            assertEquals(10, c.getEndTime());
            assertTrue(c.isTrackSpectrum());
            c.eventLoop();
            assertEquals(List.of(1), target.calls);
        }
        try (var c = new SteppingController()) {
            c.postEvent(1, target, 1);
            c.postEvent(2, target, 2);
            assertTrue(c.stepOne());
            c.clear();
            assertFalse(c.hasMoreEvents());
            assertEquals(0, c.getTotalEvents());
            assertEquals(0, c.getSimulationEnd());
        }
        try (var c = new RealTimeController("reset")) {
            c.postEvent(1, target, 1);
            c.clear();
            assertTrue(c.eventQueue.isEmpty());
        }
    }

    @Test
    void interruptionPreservesBothEventsForRetry() throws Exception {
        try (var c = new SimulationController()) {
            var target = new Callback();
            c.postEvent(1, target, 1);
            c.postEvent(2, target, 2);
            Thread.currentThread().interrupt();
            try {
                assertThrows(SimulationException.class, c::eventLoop);
                assertTrue(Thread.currentThread().isInterrupted());
            } finally {
                Thread.interrupted();
            }
            assertTrue(target.calls.isEmpty());
            assertEquals(0, c.getTotalEvents());
            c.eventLoop();
            assertEquals(List.of(1, 2), target.calls);
            assertEquals(2, c.getTotalEvents());
        }
    }

    @Test
    void closeUnwindsBlockedCallerWithoutRunningPastCutoff() throws Exception {
        var unwound = new AtomicBoolean();
        var continued = new AtomicBoolean();
        try (var c = new SimulationController()) {
            c.setEndTime(10);
            c.postEvent(0, new Callback(), 0, (Runnable) () -> {
                try {
                    Kairos.blockingSleep(20);
                    continued.set(true);
                } finally {
                    unwound.set(true);
                }
            });
            c.eventLoop();
            assertFalse(unwound.get());
        }
        assertTrue(unwound.get());
        assertFalse(continued.get());
    }

    @Test
    void invalidTimeDoesNotMutateController() throws Exception {
        try (var c = new SteppingController()) {
            c.advance(4);
            assertThrows(IllegalArgumentException.class, () -> c.setCurrentTime(-1));
            assertThrows(IllegalArgumentException.class, () -> c.advance(-1));
            assertThrows(IllegalArgumentException.class, () -> c.postEvent(-1, new Callback(), 1));
            assertEquals(4, c.getCurrentTime());
            assertFalse(c.hasMoreEvents());
        }
        try (var c = new RealTimeController("clock")) {
            assertThrows(IllegalArgumentException.class, () -> c.setCurrentTime(-1));
            assertEquals(0, c.getCurrentTime());
        }
        try (var c = new SimulationController()) {
            assertThrows(IllegalArgumentException.class, () -> c.postEvent(-1, new Callback(), 1));
            c.eventLoop();
            assertEquals(0, c.getTotalEvents());
        }
    }
}
