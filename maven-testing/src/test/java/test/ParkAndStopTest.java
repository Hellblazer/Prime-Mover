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
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Blocked events wake only when the simulation resumes them, and a real time controller can stop during an event.
 */
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
public class ParkAndStopTest {
    static final List<Object> SEEN = new CopyOnWriteArrayList<>();

    static volatile Thread         sleeper;
    static volatile CountDownLatch sleeperDone;

    @Entity
    public static class Actor {
        public void sleepWithLeftoverPermit() {
            LockSupport.unpark(Thread.currentThread());
            Kronos.blockingSleep(50);
            SEEN.add(Kronos.currentTime());
            Kronos.blockingSleep(50);
            SEEN.add(Kronos.currentTime());
        }

        public void sleepWhileInterrupted() {
            Thread.currentThread().interrupt();
            Kronos.blockingSleep(50);
            SEEN.add(Kronos.currentTime());
            SEEN.add(Thread.interrupted());
        }

        public void sleepUntilInterrupted() {
            sleeper = Thread.currentThread();
            try {
                Kronos.blockingSleep(50);
            } catch (Throwable e) {
                SEEN.add(e.getClass());
            }
            sleeperDone.countDown();
        }

        public void hold(CountDownLatch entered, CountDownLatch release, CountDownLatch left) throws Exception {
            entered.countDown();
            release.await();
            left.countDown();
        }

        public void take(SynchronousQueue<String> channel) {
            SEEN.add(channel.take());
        }

        public void offer(SynchronousQueue<String> channel) {
            Kronos.blockingSleep(1);
            SEEN.add(channel.offer("offered"));
        }

        public void signal(CountDownLatch latch) {
            latch.countDown();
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

    @Test
    public void aLeftoverUnparkPermitDoesNotWakeABlockedEvent() throws Exception {
        var controller = new SimulationController();
        Kronos.setController(controller);
        new Actor().sleepWithLeftoverPermit();
        Kronos.runAt(() -> SEEN.add("between"), 25);
        controller.eventLoop();
        assertEquals(List.of("between", 50L, 100L), SEEN);
    }

    @Test
    public void anEarlierInterruptDoesNotWakeABlockedEvent() throws Exception {
        var controller = new SimulationController();
        Kronos.setController(controller);
        new Actor().sleepWhileInterrupted();
        controller.eventLoop();
        assertEquals(List.of(50L, true), SEEN);
    }

    @Test
    public void aBlockedEventThatIsInterruptedSeesTheSimulationEnd() throws Exception {
        sleeperDone = new CountDownLatch(1);
        try (var controller = new SteppingController()) {
            Kronos.setController(controller);
            new Actor().sleepUntilInterrupted();
            controller.stepOne();
            sleeper.interrupt();
            sleeperDone.await();
        }
        assertEquals(List.of(SimulationEnd.class), SEEN);
    }

    @Test
    public void anOfferedElementReachesTheWaitingTaker() throws Exception {
        var controller = new SimulationController();
        Kronos.setController(controller);
        SynchronousQueue<String> channel = Kronos.createChannel(String.class);
        new Actor().take(channel);
        new Actor().offer(channel);
        controller.eventLoop();
        assertEquals(Set.of(true, "offered"), Set.copyOf(SEEN));
    }

    @Test
    public void aRealTimeControllerCanStopDuringAnEventAndStartAgain() throws Exception {
        var uncaught = new CopyOnWriteArrayList<Throwable>();
        var handler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, e) -> uncaught.add(e));
        try (var controller = new RealTimeController("test")) {
            Kronos.setController(controller);
            var actor = new Actor();
            var entered = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            var left = new CountDownLatch(1);
            actor.hold(entered, release, left);
            controller.start();
            entered.await();
            controller.stop();

            var again = new CountDownLatch(1);
            actor.signal(again);
            controller.start();
            assertFalse(again.await(200, TimeUnit.MILLISECONDS), "ran while the first event was still running");
            release.countDown();
            left.await();
            again.await();
            controller.stop();
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(handler);
        }
        assertEquals(List.of(), uncaught);
    }
}
