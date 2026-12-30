/**
 * Copyright (C) 2008 Hal Hildebrand. All rights reserved.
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

package test;

import com.hellblazer.primeMover.annotations.Entity;
import com.hellblazer.primeMover.api.Kronos;
import com.hellblazer.primeMover.controllers.RealTimeController;
import com.hellblazer.primeMover.controllers.SimulationController;
import com.hellblazer.primeMover.runtime.Devi;
import com.hellblazer.primeMover.runtime.EventImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Event loops on virtual threads, with enough events for the JIT compiler to compile the loop. GraalVM then loses track
 * of which thread a scoped value is bound on, so these fail there if the runtime depends on one.
 */
public class LongRunTest {
    private static final int EVENTS = 1_500_000;

    @Entity
    public static class Chain {
        private final Devi           controller;
        private final CountDownLatch done;
        private       int            left = EVENTS;

        public Chain(Devi controller, CountDownLatch done) {
            this.controller = controller;
            this.done = done;
        }

        public void next() {
            if (--left == 0) {
                done.countDown();
            } else if (left % 2 == 0) {
                controller.eventOf(this::next);
            } else {
                next();
            }
        }
    }

    @AfterEach
    public void after() {
        Kronos.setController(null);
    }

    @Test
    public void aSimulationRunsOnAVirtualThread() throws Exception {
        try (var controller = new SimulationController()) {
            Kronos.setController(controller);
            new Chain(controller, new CountDownLatch(1)).next();
            final var failure = new AtomicReference<Throwable>();
            final var loop = Thread.ofVirtual().start(() -> {
                try {
                    controller.eventLoop();
                } catch (Throwable e) {
                    failure.set(e);
                }
            });
            assertTrue(loop.join(Duration.ofMinutes(1)));
            assertNull(failure.get());
            assertEquals(EVENTS, controller.getTotalEvents());
        }
    }

    @Test
    public void aRealTimeControllerKeepsRunning() throws Exception {
        try (var controller = new RealTimeController("long")) {
            Kronos.setController(controller);
            final var done = new CountDownLatch(1);
            new Chain(controller, done).next();
            controller.start();
            assertTrue(done.await(1, TimeUnit.MINUTES), () -> "Events run: " + controller.getTotalEvents());
        }
    }

    @Test
    public void aRealTimeControllerStopsWhenItsLoopFails() throws Exception {
        final var stopped = new CountDownLatch(1);
        try (var controller = new RealTimeController("failing") {
            @Override
            protected void recordEvent(EventImpl event) {
                throw new IllegalStateException("cannot record");
            }

            @Override
            public void stop() {
                super.stop();
                stopped.countDown();
            }
        }) {
            Kronos.setController(controller);
            new Chain(controller, new CountDownLatch(1)).next();
            controller.start();
            assertTrue(stopped.await(10, TimeUnit.SECONDS));
            assertFalse(controller.isRunning());
        }
    }
}
