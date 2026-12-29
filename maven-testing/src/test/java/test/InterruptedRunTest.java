/*
 * Copyright (C) 2023 Hal Hildebrand. All rights reserved.
 *
 * This file is part of the Prime Mover Event Driven Simulation Framework.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package test;

import com.hellblazer.primeMover.Simulation;
import com.hellblazer.primeMover.annotations.Entity;
import com.hellblazer.primeMover.api.Kronos;
import com.hellblazer.primeMover.api.SimulationException;
import com.hellblazer.primeMover.controllers.SimulationController;
import com.hellblazer.primeMover.controllers.SteppingController;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A run whose thread is interrupted ends with an exception, and keeps the events that have not run.
 */
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
public class InterruptedRunTest {
    static final AtomicInteger RAN = new AtomicInteger();

    @Entity
    public static class Actor {
        public void tick() {
            RAN.incrementAndGet();
        }

        /** The interrupt arrives while this runs */
        public void interrupt(Thread thread) {
            thread.interrupt();
            // Wait until the loop has noticed: it clears the interrupt while it waits for this event
            while (thread.isInterrupted()) {
                Thread.onSpinWait();
            }
            RAN.incrementAndGet();
            Kronos.blockingSleep(1);
            RAN.incrementAndGet();
        }

        public void hang(Thread thread, CountDownLatch release) throws InterruptedException {
            thread.interrupt();
            release.await();
        }

        public void sleepForever(AtomicInteger ended) {
            try {
                while (true) {
                    Kronos.blockingSleep(1);
                }
            } finally {
                ended.incrementAndGet();
            }
        }
    }

    @BeforeEach
    public void before() {
        RAN.set(0);
    }

    @AfterEach
    public void after() {
        Kronos.setController(null);
    }

    @Test
    public void interruptedBeforeTheLoop() throws Exception {
        try (var controller = new SimulationController()) {
            Kronos.setController(controller);
            var actor = new Actor();
            for (int i = 0; i < 10; i++) {
                actor.tick();
            }
            Thread.currentThread().interrupt();
            assertThrows(SimulationException.class, controller::eventLoop);
            assertThrows(SimulationException.class, controller::singleStep);
            assertTrue(Thread.interrupted(), "the thread stays interrupted");
            assertEquals(0, RAN.get());
            assertEquals(0, controller.getTotalEvents());

            controller.eventLoop();
            assertEquals(10, RAN.get());
            assertEquals(10, controller.getTotalEvents());
        }
    }

    @Test
    public void theEventUnderWayFinishesFirst() throws Exception {
        try (var controller = new SimulationController()) {
            Kronos.setController(controller);
            var actor = new Actor();
            actor.interrupt(Thread.currentThread());
            actor.tick();
            assertThrows(SimulationException.class, controller::eventLoop);
            assertTrue(Thread.interrupted());
            assertEquals(1, RAN.get());

            controller.eventLoop();
            assertEquals(3, RAN.get());
        }
    }

    @Test
    public void anEventThatDoesNotFinishIsLeft() throws Exception {
        var release = new CountDownLatch(1);
        try (var controller = new SimulationController()) {
            Kronos.setController(controller);
            var actor = new Actor();
            actor.hang(Thread.currentThread(), release);
            actor.tick();
            var e = assertThrows(SimulationException.class, controller::eventLoop);
            assertTrue(e.getMessage().contains("hang"), e.getMessage());
            assertTrue(Thread.interrupted());
            assertEquals(0, RAN.get());
            release.countDown();
        }
    }

    @Test
    public void simulationRunThrows() {
        Thread.currentThread().interrupt();
        assertThrows(SimulationException.class, () -> Simulation.run(() -> new Actor().tick()));
        assertTrue(Thread.interrupted());
        assertEquals(0, RAN.get());
    }

    @Test
    public void steppingThrows() throws Exception {
        try (var controller = new SteppingController()) {
            Kronos.setController(controller);
            new Actor().tick();
            Thread.currentThread().interrupt();
            assertThrows(SimulationException.class, controller::stepOne);
            assertThrows(SimulationException.class, controller::step);
            assertTrue(Thread.interrupted());
            assertTrue(controller.hasMoreEvents());
            assertTrue(controller.stepOne());
            assertEquals(1, RAN.get());
        }
    }

    @Test
    public void closeWhileInterruptedStillEndsBlockedEvents() throws Exception {
        var ended = new AtomicInteger();
        var controller = new SimulationController();
        Kronos.setController(controller);
        controller.setEndTime(10);
        var actor = new Actor();
        actor.sleepForever(ended);
        actor.sleepForever(ended);
        controller.eventLoop();
        Thread.currentThread().interrupt();
        controller.close();
        assertTrue(Thread.interrupted());
        final var deadline = System.nanoTime() + 10_000_000_000L;
        while (ended.get() < 2) {
            assertTrue(System.nanoTime() < deadline, "still blocked: " + ended);
            Thread.sleep(1);
        }
    }
}
