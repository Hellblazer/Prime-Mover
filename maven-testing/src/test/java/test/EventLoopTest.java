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
import com.hellblazer.primeMover.annotations.NonEvent;
import com.hellblazer.primeMover.api.Kronos;
import com.hellblazer.primeMover.controllers.RealTimeController;
import com.hellblazer.primeMover.controllers.SimulationController;
import com.hellblazer.primeMover.runtime.SimulationEnd;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Where the event loop stops, and calls handed to it from other threads.
 */
public class EventLoopTest {
    static final List<Object> SEEN = Collections.synchronizedList(new ArrayList<>());

    private SimulationController controller;

    @Entity
    public static class Clock {
        public void note() {
            SEEN.add(Kronos.currentTime());
        }

        public void sleepPastTheEnd() {
            Kronos.sleep(1000);
        }
    }

    @Entity
    public static class Receiver {
        private final int[] next;
        private       int   left;

        public Receiver(int senders, int callsEach) {
            next = new int[senders];
            left = senders * callsEach;
        }

        /** Keeps the loop alive, and its clock moving, until every call is in */
        public void tick() {
            if (left > 0) {
                Kronos.sleep(1);
                tick();
            }
        }

        public void receive(int sender, int n) {
            if (next[sender] == n) {
                next[sender]++;
            } else {
                SEEN.add("sender " + sender + " call " + n + " came when expecting " + next[sender]);
            }
            left--;
        }
    }

    @BeforeEach
    public void before() {
        SEEN.clear();
        controller = new SimulationController();
        Kronos.setController(controller);
    }

    @AfterEach
    public void after() {
        Kronos.setController(null);
    }

    private static void noteAt(long... times) {
        var clock = new Clock();
        for (var time : times) {
            Kronos.runAt(clock::note, time);
        }
    }

    @Test
    public void eventsAtOrAfterTheEndTimeDoNotRun() throws Exception {
        controller.setEndTime(20);
        noteAt(10, 19, 20, 1000);
        controller.eventLoop();
        assertEquals(List.of(10L, 19L), SEEN);
        assertEquals(19, controller.getSimulationEnd());
    }

    @Test
    public void sleepingPastTheEndTimeDoesNotSkipEarlierEvents() throws Exception {
        controller.setEndTime(100);
        new Clock().sleepPastTheEnd();
        noteAt(10, 20);
        controller.eventLoop();
        assertEquals(List.of(10L, 20L), SEEN);
    }

    @Test
    public void aSecondLoopCarriesOnWithWhatIsQueued() throws Exception {
        controller.setEndTime(20);
        noteAt(10, 30);
        controller.eventLoop();
        assertEquals(List.of(10L), SEEN);
        controller.setEndTime(40);
        controller.eventLoop();
        assertEquals(List.of(10L, 30L), SEEN);
    }

    @Test
    public void endSimulationRecordsTheEnd() {
        noteAt(10, 30);
        Kronos.endSimulationAt(20);
        assertThrows(SimulationEnd.class, controller::eventLoop);
        assertEquals(List.of(10L), SEEN);
        assertEquals(20, controller.getSimulationEnd());
    }

    @Test
    public void anEventCannotPostIntoThePast() throws Exception {
        Kronos.runAt(() -> {
            assertThrows(IllegalArgumentException.class, () -> noteAt(9));
            Kronos.sleep(100);
            noteAt(10, 50);  // before this event's clock, but not before the event
        }, 10);
        controller.eventLoop();
        assertEquals(List.of(10L, 50L), SEEN);
    }

    @Test
    public void aSubmittedCallRunsAtTheTimeOfTheLastEvent() throws Exception {
        controller.submit(() -> SEEN.add("start " + Kronos.currentTime()));
        Kronos.runAt(() -> {
            controller.submit(() -> SEEN.add("during " + Kronos.currentTime()));
            Kronos.sleep(500);
        }, 10);
        noteAt(20);
        controller.eventLoop();
        assertEquals(List.of("start 0", "during 10", 20L), SEEN);
    }

    @Test
    public void aLoopThatRanDryContinuesFromItsClock() throws Exception {
        noteAt(10, 20);
        controller.eventLoop();
        controller.submit(() -> new Clock().note());
        controller.eventLoop();
        assertEquals(List.of(10L, 20L, 20L), SEEN);
        assertEquals(20, controller.getSimulationEnd());

        SEEN.clear();
        controller.setStartTime(5);
        controller.submit(() -> new Clock().note());
        controller.eventLoop();
        assertEquals(List.of(5L), SEEN);
        assertEquals(2, controller.getTotalEvents());
    }

    @Test
    public void clearDropsEverythingAndBeginsAgain() throws Exception {
        controller.setEndTime(20);
        noteAt(10, 30);
        controller.eventLoop();
        controller.submit(() -> SEEN.add("dropped"));
        controller.clear();
        controller.setEndTime(100);
        controller.eventLoop();
        assertEquals(List.of(10L), SEEN);
        assertEquals(0, controller.getTotalEvents());
        assertEquals(0, controller.getCurrentTime());
    }

    @Entity
    public static class Busy {
        private long last = Long.MIN_VALUE;

        /** Moves its clock ahead with sleep, as entities do, and is often late */
        public void tick() {
            sawEvent();
            Kronos.sleep(1000);
            tick();
        }

        public void handOff(Receiver receiver, int sender, int n, CountDownLatch done) {
            receiver.receive(sender, n);
            done.countDown();
        }

        private void sawEvent() {
            last = Math.max(last, Kronos.getController().getCurrentEvent().getTime());
        }

        @NonEvent
        public void handedOff() {
            var now = Kronos.currentTime();
            if (now < last) {
                SEEN.add("clock went back from " + last + " to " + now);
            }
            last = now;
        }
    }

    @Test
    public void aRealTimeControllerTakesCallsInOrderWithoutTurningBack() throws Exception {
        int senders = 8;
        int calls = 2000;
        try (var realTime = new RealTimeController("test")) {
            var done = new CountDownLatch(senders * calls);
            var receiver = new Receiver(senders, calls);
            var busy = new Busy();
            Kronos.setController(realTime);
            busy.tick();
            realTime.submit(busy::handedOff);
            realTime.start();
            for (int s = 0; s < senders; s++) {
                int sender = s;
                Thread.ofPlatform().daemon().start(() -> {
                    for (int i = 0; i < calls; i++) {
                        int n = i;
                        realTime.submit(() -> {
                            busy.handedOff();
                            busy.handOff(receiver, sender, n, done);
                        });
                    }
                });
            }
            assertTrue(done.await(60, TimeUnit.SECONDS), "not all calls arrived");
            realTime.stop();
        }
        assertEquals(List.of(), SEEN);
    }

    @Test
    public void callsFromManyThreadsAllArriveInTheOrderEachSentThem() throws Exception {
        int senders = 8;
        int calls = 5000;
        var receiver = new Receiver(senders, calls);
        receiver.tick();
        for (int s = 0; s < senders; s++) {
            int sender = s;
            Thread.ofPlatform().daemon().start(() -> {
                for (int i = 0; i < calls; i++) {
                    int n = i;
                    controller.submit(() -> receiver.receive(sender, n));
                }
            });
        }
        assertTimeoutPreemptively(java.time.Duration.ofSeconds(60), () -> {
            Kronos.setController(controller);
            controller.eventLoop();
        });
        assertEquals(List.of(), SEEN);
    }
}
