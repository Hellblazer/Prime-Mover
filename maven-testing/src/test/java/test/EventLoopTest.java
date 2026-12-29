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
import com.hellblazer.primeMover.api.Event;
import com.hellblazer.primeMover.api.Kronos;
import com.hellblazer.primeMover.controllers.RealTimeController;
import com.hellblazer.primeMover.controllers.SimulationController;
import com.hellblazer.primeMover.controllers.SteppingController;
import com.hellblazer.primeMover.runtime.EventImpl;
import com.hellblazer.primeMover.runtime.SimulationEnd;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.PriorityQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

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
    public void eventsPostedBeforeTheLoopAreAtTheStartTime() throws Exception {
        controller.setStartTime(100);
        new Clock().note();
        Kronos.sleep(10);
        new Clock().note();
        controller.eventLoop();
        assertEquals(List.of(100L, 110L), SEEN);
        assertEquals(100, controller.getSimulationStart());
        assertEquals(110, controller.getSimulationEnd());
    }

    @Test
    public void aCallSubmittedBetweenLoopsDoesNotTurnBackTheClock() throws Exception {
        new Clock().sleepPastTheEnd();
        controller.eventLoop();
        assertEquals(1000, controller.getCurrentTime());
        controller.submit(() -> {
            SEEN.add("first " + Kronos.currentTime());
            // An event before the clock is still allowed, and the next call must not overtake the last one
            controller.submit(() -> SEEN.add("third " + Kronos.currentTime()));
        });
        controller.submit(() -> SEEN.add("second " + Kronos.currentTime()));
        controller.eventLoop();
        assertEquals(List.of("first 1000", "second 1000", "third 1000"), SEEN);
        assertEquals(1000, controller.getCurrentTime());
    }

    @Test
    public void callsStayInOrderWhenTheNextLoopHasEarlierEvents() throws Exception {
        controller.setEndTime(100);
        new Clock().sleepPastTheEnd();
        controller.eventLoop();
        controller.setEndTime(5000);
        Kronos.setController(controller);
        controller.submit(() -> SEEN.add("one"));
        Kronos.runAt(() -> {
            SEEN.add(Kronos.currentTime());
            controller.submit(() -> SEEN.add("two"));
        }, 150);
        noteAt(2000);
        controller.eventLoop();
        assertEquals(List.of(150L, "one", 2000L, "two"), SEEN);
    }

    @Test
    public void clearDropsWhatASteppingControllerHasQueued() throws Exception {
        try (var stepping = new SteppingController()) {
            Kronos.setController(stepping);
            noteAt(10);
            stepping.step();
            noteAt(20);
            stepping.clear();
            assertFalse(stepping.hasMoreEvents());
            assertEquals(0, stepping.getTotalEvents());
            assertEquals(0, stepping.getCurrentTime());
        }
    }

    @Test
    public void clearDropsWhatAStoppedRealTimeControllerHasQueued() throws Exception {
        try (var realTime = new RealTimeController("test")) {
            Kronos.setController(realTime);
            var entered = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            realTime.start();
            realTime.submit(() -> {
                entered.countDown();
                try {
                    release.await();
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            });
            entered.await();
            assertThrows(IllegalStateException.class, realTime::clear, "it is running");
            realTime.stop();
            assertThrows(IllegalStateException.class, realTime::clear, "its last event is still running");
            release.countDown();
            while (realTime.getCurrentEvent() != null) {
                Thread.sleep(1);
            }
            realTime.submit(() -> SEEN.add("submitted"));
            Kronos.runAt(() -> SEEN.add("posted"), 0);
            realTime.clear();
            assertEquals(0, realTime.getCurrentTime());
            runUntilLast(realTime, System.nanoTime());
        }
        assertEquals(List.of(), SEEN);
    }

    /** Cancels an event as the loop takes it from the queue, as another thread could */
    private SimulationController cancelling(AtomicReference<Event> target) {
        var cancelling = new SimulationController(new PriorityQueue<>() {
            @Override
            public EventImpl poll() {
                var event = target.getAndSet(null);
                if (event != null) {
                    event.cancel();
                }
                return super.poll();
            }
        });
        Kronos.setController(cancelling);
        return cancelling;
    }

    @Test
    public void anEventCancelledAsTheLoopTakesItIsSkipped() throws Exception {
        var target = new AtomicReference<Event>();
        controller = cancelling(target);
        target.set(Kronos.eventOf(10, () -> new Clock().note()));
        controller.eventLoop();
        assertEquals(0, controller.getCurrentTime());
        assertEquals(0, controller.getTotalEvents());
        controller.submit(() -> SEEN.add(Kronos.currentTime()));
        controller.eventLoop();
        assertEquals(List.of(0L), SEEN);
    }

    @Test
    public void anEventCancelledAsTheLoopTakesItDoesNotLetOnePastTheEndRun() throws Exception {
        var target = new AtomicReference<Event>();
        controller = cancelling(target);
        controller.setEndTime(100);
        target.set(Kronos.eventOf(10, () -> new Clock().note()));
        Kronos.runAt(() -> SEEN.add("past the end"), 500);
        controller.eventLoop();
        assertEquals(List.of(), SEEN);
    }

    @Test
    public void aSteadyStreamOfCallsDoesNotHoldUpTheSimulation() throws Exception {
        // Each call submits the next, and gives an entity work too, so one is always waiting
        var calls = new AtomicInteger();
        var clock = new Clock();
        var again = new Runnable() {
            @Override
            public void run() {
                if (calls.incrementAndGet() < 10_000) {
                    clock.sleepPastTheEnd();
                    controller.submit(this);
                }
            }
        };
        controller.submit(again);
        for (int i = 1; i <= 50; i++) {
            Kronos.runAt(() -> SEEN.add(calls.get()), i);
        }
        controller.eventLoop();
        assertEquals(IntStream.rangeClosed(1, 50).boxed().toList(), SEEN);
        assertEquals(10_000, calls.get());
    }

    @Test
    public void aCallSubmittedToAStoppedRealTimeControllerRunsWhenTheClockBegins() throws Exception {
        long carriedOn = TimeUnit.HOURS.toNanos(1);
        try (var realTime = new RealTimeController("test")) {
            realTime.submit(() -> SEEN.add("before"));
            runUntilLast(realTime, System.nanoTime() - carriedOn);
            assertEquals("before", SEEN.removeFirst());
            var stoppedAt = realTime.getCurrentTime();
            assertTrue(stoppedAt >= carriedOn);

            SEEN.clear();
            realTime.submit(() -> SEEN.add(Kronos.currentTime()));
            runUntilLast(realTime, System.nanoTime() - stoppedAt);
            assertTrue((long) SEEN.get(0) >= stoppedAt, "ran at " + SEEN.get(0) + " after " + stoppedAt);

            SEEN.clear();
            realTime.submit(() -> SEEN.add(Kronos.currentTime()));
            runUntilLast(realTime, System.nanoTime());
            assertTrue((long) SEEN.get(0) < carriedOn, "a plain start begins again, but ran at " + SEEN.get(0));
        }
    }

    @Test
    public void aRealTimeControllerWorksAfterStartAndStopRaced() throws Exception {
        for (int i = 0; i < 300; i++) {
            try (var realTime = new RealTimeController("test")) {
                realTime.start();
                var together = new CyclicBarrier(2);
                var stopping = Thread.ofPlatform().daemon().start(() -> {
                    try {
                        together.await();
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                    realTime.stop();
                });
                together.await();
                // Stopped or not when this runs, the controller has to work after both are done and it is started
                for (int spin = i; spin > 0; spin--) {
                    Thread.onSpinWait();
                }
                realTime.start();
                stopping.join();
                realTime.start();
                var ran = new CountDownLatch(1);
                realTime.submit(ran::countDown);
                assertTrue(ran.await(10, TimeUnit.SECONDS), "the call never ran, try " + i);
                realTime.stop();
            }
        }
    }

    private static void runUntilLast(RealTimeController realTime, long offset) throws Exception {
        var last = new CountDownLatch(1);
        realTime.start(offset);
        realTime.submit(last::countDown);
        assertTrue(last.await(60, TimeUnit.SECONDS));
        realTime.stop();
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
