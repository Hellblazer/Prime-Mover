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
import com.hellblazer.primeMover.api.SynchronousQueue;
import com.hellblazer.primeMover.controllers.RealTimeController;
import com.hellblazer.primeMover.controllers.SimulationController;
import com.hellblazer.primeMover.controllers.SteppingController;
import com.hellblazer.primeMover.runtime.SimulationEnd;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Closing a controller with blocked events, ending a real time run from an event, channel time limits, and what is
 * refused or counted.
 */
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
public class ShutdownAndLimitsTest {
    static final List<Object> SEEN = new CopyOnWriteArrayList<>();

    @Entity
    public static class Actor {
        public void sleepThrice() {
            for (int i = 0; i < 3; i++) {
                Kronos.blockingSleep(10);
            }
        }

        public void sleepForever() {
            while (true) {
                Kronos.blockingSleep(10);
            }
        }

        public void takeForever(String name, SynchronousQueue<String> channel, CountDownLatch started) {
            started.countDown();
            try {
                channel.take();
            } catch (SimulationEnd e) {
                SEEN.add(name + " ended");
            } finally {
                try {
                    Kronos.blockingSleep(1);
                } catch (SimulationEnd e) {
                    SEEN.add(name + " cannot block");
                }
            }
        }

        public void ignoresTheEnd() {
            while (true) {
                try {
                    Kronos.blockingSleep(10);
                } catch (Throwable e) {
                    Thread.onSpinWait();
                }
                Thread.yield();
            }
        }

        public void end() {
            Kronos.endSimulation();
        }

        public void signal(CountDownLatch latch) {
            latch.countDown();
        }

        public void sleepBackwards() {
            Kronos.sleep(50);
            SEEN.add(assertThrows(IllegalArgumentException.class, () -> Kronos.sleep(-40)).getClass());
            SEEN.add(assertThrows(IllegalArgumentException.class, () -> Kronos.blockingSleep(-40)).getClass());
            SEEN.add(Kronos.currentTime());
        }

        public void sleepToTheEndOfTime() {
            Kronos.blockingSleep(1);
            Kronos.blockingSleep(Long.MAX_VALUE);
            SEEN.add("woke");
        }

        public void poll(SynchronousQueue<String> channel, long limit) {
            SEEN.add("poll " + channel.poll(limit) + " @ " + Kronos.currentTime());
        }

        public void offer(SynchronousQueue<String> channel, String data, long limit) {
            SEEN.add("offer " + data + " " + channel.offer(data, limit) + " @ " + Kronos.currentTime());
        }

        public void takeAfter(SynchronousQueue<String> channel, long delay) {
            Kronos.blockingSleep(delay);
            SEEN.add("take " + channel.take() + " @ " + Kronos.currentTime());
        }

        public void putAfter(SynchronousQueue<String> channel, String data, long delay) {
            Kronos.blockingSleep(delay);
            channel.put(data);
            SEEN.add("put " + data + " @ " + Kronos.currentTime());
        }

        public void close(AutoCloseable controller) throws Exception {
            controller.close();
            SEEN.add("closed");
        }

        public void closeAndBlock(AutoCloseable controller) throws Exception {
            controller.close();
            try {
                Kronos.blockingSleep(1);
            } catch (SimulationEnd e) {
                SEEN.add("cannot block");
            }
        }

        public void closeFromAnotherSimulation(AutoCloseable controller) throws Exception {
            try (var inner = new SimulationController()) {
                Kronos.setController(inner);
                new Actor().close(controller);
                inner.eventLoop();
            }
            SEEN.add("inner closed");
        }

        public void sleepAndClose(AutoCloseable controller) throws Exception {
            Kronos.blockingSleep(10);
            controller.close();
            SEEN.add("closed");
        }

        public void run(SimulationController inner) throws Exception {
            Kronos.setController(inner);
            inner.eventLoop();
        }

        public void waitForAThreadThatCloses(AutoCloseable controller) throws Exception {
            var closing = Thread.ofVirtual().start(() -> {
                try {
                    controller.close();
                    SEEN.add("closed");
                } catch (Exception e) {
                    SEEN.add(e);
                }
            });
            closing.join();
            SEEN.add("joined");
        }

        public int value() {
            return 7;
        }
    }

    @BeforeEach
    public void before() {
        SEEN.clear();
    }

    @AfterEach
    public void after() {
        Kronos.setController(null);
    }

    private static SimulationController controller() {
        var controller = new SimulationController();
        Kronos.setController(controller);
        return controller;
    }

    @Test
    public void aRunEndsWithEventsStillBlocked() throws Exception {
        var started = new CountDownLatch(2);
        Simulation.run(() -> {
            var channel = Kronos.createChannel(String.class);
            new Actor().takeForever("a", channel, started);
            new Actor().takeForever("b", channel, started);
        });
        assertEquals(List.of("a ended", "a cannot block", "b ended", "b cannot block"), SEEN);
    }

    @Test
    public void aRunEndsAtItsTimeLimit() throws Exception {
        var result = Simulation.run(() -> new Actor().sleepForever(), 100);
        assertEquals(100, result.simulationEnd());
        // The event and its ten sleeps
        assertEquals(11, result.totalEvents());
    }

    @Test
    public void closeDoesNotWaitForAnEventThatIgnoresIt() throws Exception {
        Simulation.run(() -> new Actor().ignoresTheEnd(), 100);
    }

    @Test
    public void steppingAndRealTimeControllersCloseToo() throws Exception {
        var started = new CountDownLatch(1);
        var stepping = new SteppingController();
        Kronos.setController(stepping);
        new Actor().takeForever("stepping", Kronos.createChannel(String.class), started);
        stepping.step();
        stepping.close();

        // Not stopped first
        var realTimeStarted = new CountDownLatch(1);
        var realTime = new RealTimeController("close");
        Kronos.setController(realTime);
        new Actor().takeForever("real time", Kronos.createChannel(String.class), realTimeStarted);
        realTime.start();
        realTimeStarted.await();
        realTime.close();
        assertEquals(List.of("stepping ended", "stepping cannot block", "real time ended", "real time cannot block"),
                     SEEN);
    }

    @Test
    public void anEventCanCloseItsController() throws Exception {
        var controller = controller();
        new Actor().takeForever("blocked", Kronos.createChannel(String.class), new CountDownLatch(1));
        new Actor().close(controller);
        // The take is still queued
        assertThrows(SimulationEnd.class, controller::eventLoop);
        assertEquals(List.of("blocked ended", "blocked cannot block", "closed"), SEEN);
        controller.close();
    }

    @Test
    public void noEventRunsAfterAnEventClosesItsController() throws Exception {
        var controller = controller();
        new Actor().closeAndBlock(controller);
        new Actor().signal(new CountDownLatch(1));
        assertThrows(SimulationEnd.class, controller::eventLoop);
        controller.close();
        assertEquals(List.of("cannot block"), SEEN);
        assertEquals(0, controller.getSpectrum().keySet().stream().filter(s -> s.contains("signal")).count());
    }

    @Test
    public void anEventCanCloseARealTimeOrSteppingController() throws Exception {
        var stepping = new SteppingController();
        Kronos.setController(stepping);
        new Actor().close(stepping);
        stepping.step();
        stepping.close();

        var realTime = new RealTimeController("close from an event");
        Kronos.setController(realTime);
        new Actor().close(realTime);
        realTime.start();
        while (SEEN.size() < 2) {
            Thread.sleep(1);
        }
        realTime.close();
        assertEquals(List.of("closed", "closed"), SEEN);
    }

    @Test
    public void anEventOfAnInnerSimulationCanCloseTheOuterOne() throws Exception {
        var controller = controller();
        new Actor().closeFromAnotherSimulation(controller);
        controller.eventLoop();
        assertEquals(List.of("closed", "inner closed"), SEEN);
    }

    @Test
    public void aResumedEventOfAnInnerSimulationCanCloseTheOuterOne() throws Exception {
        var outer = new SimulationController();
        try (var inner = controller()) {
            new Actor().sleepAndClose(outer);
            inner.setEndTime(5);
            inner.eventLoop();
            assertEquals(List.of(), SEEN);

            // The event began outside the outer simulation, and goes on inside it
            inner.setEndTime(100);
            Kronos.setController(outer);
            new Actor().run(inner);
            var start = System.nanoTime();
            outer.eventLoop();
            assertEquals(List.of("closed"), SEEN);
            assertTrue(System.nanoTime() - start < 4_000_000_000L, "waited for itself");
        }
    }

    @Test
    public void anEventCanWaitForAThreadThatClosesItsController() throws Exception {
        var controller = controller();
        new Actor().waitForAThreadThatCloses(controller);
        controller.eventLoop();
        assertEquals(List.of("closed", "joined"), SEEN);
    }

    @Test
    public void closingWhileEventsResume() throws Exception {
        for (int i = 0; i < 200; i++) {
            var realTime = new RealTimeController("resuming");
            Kronos.setController(realTime);
            var latch = new CountDownLatch(1);
            for (int j = 0; j < 5; j++) {
                new Actor().sleepForever();
            }
            new Actor().signal(latch);
            realTime.start();
            latch.await();
            realTime.close();
        }
    }

    @Test
    public void anEventCanEndARealTimeRun() throws Exception {
        var controller = new RealTimeController("end");
        Kronos.setController(controller);
        controller.start();
        new Actor().end();
        while (controller.getSimulationEnd() == 0) {
            Thread.sleep(1);
        }

        // It is stopped, and can start again
        var latch = new CountDownLatch(1);
        new Actor().signal(latch);
        controller.start();
        latch.await();
        controller.close();
    }

    @Test
    public void aRealTimeControllerSaysWhetherItIsRunning() throws Exception {
        try (var controller = new RealTimeController("running")) {
            Kronos.setController(controller);
            assertFalse(controller.isRunning());
            controller.start();
            assertTrue(controller.isRunning());
            controller.stop();
            assertFalse(controller.isRunning());

            // An event ends it
            controller.start();
            new Actor().end();
            awaitStop(controller);

            // It reaches its end time
            controller.setEndTime(1);
            controller.start();
            awaitStop(controller);
        }
    }

    private static void awaitStop(RealTimeController controller) throws Exception {
        final var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (controller.isRunning()) {
            assertTrue(System.nanoTime() < deadline, "still running");
            Thread.sleep(1);
        }
    }

    @Test
    public void timeOnlyMovesForward() throws Exception {
        var controller = controller();
        new Actor().sleepBackwards();
        controller.eventLoop();
        assertEquals(List.of(IllegalArgumentException.class, IllegalArgumentException.class, 50L), SEEN);
    }

    @Test
    public void aSleepCannotPassTheEndOfTime() throws Exception {
        try (var controller = controller()) {
            new Actor().sleepToTheEndOfTime();
            controller.eventLoop();
            assertEquals(Long.MAX_VALUE, controller.getSimulationEnd());
        }
        assertEquals(List.of(), SEEN);
    }

    @Test
    public void pollGivesUpAtItsTimeLimit() throws Exception {
        var controller = controller();
        var channel = Kronos.createChannel(String.class);
        new Actor().poll(channel, 0);
        new Actor().poll(channel, 5);
        // The one that gave up is no longer waiting, so this goes to the next
        new Actor().putAfter(channel, "x", 7);
        new Actor().takeAfter(channel, 6);
        controller.eventLoop();
        assertEquals(List.of("poll null @ 0", "poll null @ 5", "take x @ 7", "put x @ 7"), SEEN);
    }

    @Test
    public void pollTakesWhatArrivesInTime() throws Exception {
        var controller = controller();
        var channel = Kronos.createChannel(String.class);
        new Actor().poll(channel, 100);
        new Actor().poll(channel, Long.MAX_VALUE);
        new Actor().putAfter(channel, "x", 3);
        new Actor().putAfter(channel, "y", 4);
        new Actor().putAfter(channel, "z", 8);
        new Actor().poll(channel, 100);
        controller.eventLoop();
        assertEquals(List.of("poll x @ 3", "put x @ 3", "poll y @ 4", "put y @ 4", "poll z @ 8", "put z @ 8"), SEEN);
        assertEquals(8, controller.getSimulationEnd());
    }

    @Test
    public void offerWaitsForAConsumer() throws Exception {
        var controller = controller();
        var channel = Kronos.createChannel(String.class);
        new Actor().offer(channel, "none", 0);
        new Actor().offer(channel, "late", 5);
        new Actor().offer(channel, "taken", 100);
        new Actor().takeAfter(channel, 6);
        controller.eventLoop();
        assertEquals(List.of("offer none false @ 0", "offer late false @ 5", "offer taken true @ 6", "take taken @ 6"),
                     SEEN);
    }

    @Test
    public void onlyAnEventCanBlock() {
        controller();
        var outside = assertThrows(IllegalStateException.class, () -> new Actor().value());
        assertTrue(outside.getMessage().contains("can only be made from an event"), outside.getMessage());
        assertTrue(assertThrows(IllegalStateException.class, () -> Kronos.blockingSleep(1)).getMessage()
                                                                                          .contains("from an event"));
        assertTrue(assertThrows(IllegalStateException.class,
                                () -> Kronos.createChannel(String.class).take()).getMessage()
                                                                                .contains("from an event"));
    }

    @Test
    public void anEventIsCountedOnce() throws Exception {
        var controller = controller();
        new Actor().sleepThrice();
        controller.eventLoop();
        // The event and its three sleeps
        assertEquals(4, controller.getTotalEvents());
        assertEquals(List.of(1L, 3L), controller.getSpectrum().values().stream().sorted().toList());
    }
}
