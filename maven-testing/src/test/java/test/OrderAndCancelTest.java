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

import com.hellblazer.primeMover.annotations.Blocking;
import com.hellblazer.primeMover.annotations.Entity;
import com.hellblazer.primeMover.api.Event;
import com.hellblazer.primeMover.api.Kronos;
import com.hellblazer.primeMover.controllers.RealTimeController;
import com.hellblazer.primeMover.controllers.SimulationController;
import com.hellblazer.primeMover.controllers.SteppingController;
import com.hellblazer.primeMover.runtime.EventImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Queue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The order of same-time events, and cancelling events, through classes transformed by the plugin.
 */
public class OrderAndCancelTest {
    static final List<Object> SEEN = new CopyOnWriteArrayList<>();

    @Entity
    public static class Actor {
        private Event next;

        public void hit(int i) {
            SEEN.add(i);
        }

        public void postAll(int n) {
            for (int i = 0; i < n; i++) {
                hit(i);
            }
        }

        public void blockThenHit(int i) {
            Kronos.blockingSleep(10);
            SEEN.add(i);
        }

        public void plan(int i) {
            Kronos.sleep(100);
            next = Kronos.eventOf(() -> hit(i));
        }

        public void cancelPlan() {
            SEEN.add(next.cancel());
            SEEN.add(next.cancel());
            SEEN.add(next.isCancelled());
        }

        public void live(int acts) {
            SEEN.add(Kronos.currentTime());
            if (acts > 1) {
                next = Kronos.eventOf(10, () -> live(acts - 1));
                SEEN.add(next.getTime());
                SEEN.add(Kronos.currentTime());
            }
        }

        public void latch(CountDownLatch done) {
            done.countDown();
        }

        @Blocking
        public void blocking() {
        }

        public void blockingInEventOf() {
            try {
                Kronos.eventOf(this::blocking);
            } catch (IllegalStateException e) {
                SEEN.add("refused");
            }
        }

        public void cancelSelfWhileBlocked() {
            var me = Kronos.getController().getCurrentEvent();
            Kronos.runAt(() -> SEEN.add(me.cancel()), 5);
            Kronos.blockingSleep(10);
            SEEN.add("resumed");
        }
    }

    private SimulationController controller;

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

    private static List<Object> upTo(int n) {
        return IntStream.range(0, n).mapToObj(i -> (Object) i).toList();
    }

    @Test
    public void sameTimeEventsRunInPostingOrder() throws Exception {
        for (var pending : new int[] { 0, 1, 5, 100 }) {
            before();
            for (int i = 0; i < pending; i++) {
                Kronos.runAt(() -> {
                }, 1000 + i);
            }
            new Actor().postAll(50);
            controller.eventLoop();
            assertEquals(upTo(50), SEEN, "with " + pending + " later events queued");
        }
    }

    @Test
    public void resumedCallersKeepTheirOrder() throws Exception {
        for (int i = 0; i < 20; i++) {
            new Actor().blockThenHit(i);
        }
        controller.eventLoop();
        assertEquals(upTo(20), SEEN);
    }

    @Test
    public void steppingControllerKeepsPostingOrder() throws Exception {
        try (var stepping = new SteppingController()) {
            Kronos.setController(stepping);
            new Actor().postAll(50);
            stepping.step();
            assertEquals(upTo(50), SEEN);
        }
    }

    @Test
    public void cancelledEventNeitherRunsNorCountsNorMovesTheClock() throws Exception {
        var actor = new Actor();
        actor.plan(1);
        Kronos.runAt(actor::cancelPlan, 50);
        controller.eventLoop();
        assertEquals(List.of(true, false, true), SEEN);
        assertEquals(50, controller.getSimulationEnd());
        assertEquals(3, controller.getTotalEvents());
    }

    @Test
    public void anEventThatRanCannotBeCancelled() throws Exception {
        var actor = new Actor();
        var event = Kronos.eventOf(() -> actor.hit(1));
        controller.eventLoop();
        assertFalse(event.cancel());
        assertFalse(event.isCancelled());
        assertEquals(List.of(1), SEEN);
    }

    @Test
    public void aStartedEventThatIsBlockedCannotBeCancelled() throws Exception {
        new Actor().cancelSelfWhileBlocked();
        controller.eventLoop();
        assertEquals(List.of(false, "resumed"), SEEN);
    }

    @Test
    public void eventOfNeedsExactlyOneNonBlockingEvent() throws Exception {
        var actor = new Actor();
        assertThrows(IllegalStateException.class, () -> Kronos.eventOf(() -> {
        }));
        assertThrows(IllegalStateException.class, () -> Kronos.eventOf(() -> {
            actor.hit(1);
            actor.hit(2);
        }));
        actor.blockingInEventOf();
        controller.eventLoop();
        assertEquals(List.of(1, 2, "refused"), SEEN);
    }

    @Test
    public void anyScheduledEventCanBeCancelled() throws Exception {
        assertTrue(Kronos.eventOf(() -> Kronos.endSimulationAt(5)).cancel());
        Kronos.runAt(() -> SEEN.add("after"), 10);
        controller.eventLoop();
        assertEquals(List.of("after"), SEEN);
    }

    @Test
    public void aDelayedEventLeavesTheClockAlone() throws Exception {
        new Actor().live(3);
        controller.eventLoop();
        assertEquals(List.of(0L, 10L, 0L, 10L, 20L, 10L, 20L), SEEN);
        assertEquals(3, controller.getTotalEvents());
    }

    @Test
    public void aDelayedEventCanBeCancelledAndItsTimeRead() throws Exception {
        var actor = new Actor();
        var cancelled = Kronos.eventOf(10, () -> actor.hit(1));
        var ran = Kronos.eventOf(20, () -> Kronos.run(() -> SEEN.add(Kronos.currentTime())));
        assertThrows(IllegalArgumentException.class, () -> Kronos.eventOf(-1, () -> actor.hit(1)));
        assertTrue(cancelled.cancel());
        controller.eventLoop();
        assertEquals(List.of(20L), SEEN);
        assertEquals(10, cancelled.getTime());
        assertEquals(20, ran.getTime());
    }

    @Test
    public void aHeldEventDoesNotKeepItsSourcesAlive() throws Exception {
        controller.setTrackEventSources(true);
        var actor = new Actor();
        actor.live(3);
        controller.eventLoop();
        assertEquals(20, actor.next.getTime());
        for (int i = 0; i < 100 && actor.next.getSource() != null; i++) {
            System.gc();
            Thread.sleep(10);
        }
        assertNull(actor.next.getSource());
    }

    @Test
    public void steppingControllerDoesNotCountAnEventCancelledAsItSteps() throws Exception {
        var cancelNow = new AtomicReference<Event>();
        try (var stepping = new SteppingController(new PriorityQueue<>() {
            @Override
            public EventImpl poll() {
                var event = cancelNow.getAndSet(null);
                if (event != null) {
                    event.cancel();
                }
                return super.poll();
            }
        })) {
            Kronos.setController(stepping);
            var actor = new Actor();
            var first = Kronos.eventOf(() -> actor.hit(1));
            actor.hit(2);
            cancelNow.set(first);
            assertTrue(stepping.stepOne());
            assertEquals(List.of(2), SEEN);
            assertEquals(1, stepping.getTotalEvents());
        }
    }

    @Test
    public void steppingControllerSkipsCancelledEvents() throws Exception {
        try (var stepping = new SteppingController()) {
            Kronos.setController(stepping);
            var actor = new Actor();
            var first = Kronos.eventOf(() -> actor.hit(1));
            actor.hit(2);
            var last = Kronos.eventOf(() -> actor.hit(3));
            first.cancel();
            last.cancel();
            assertTrue(stepping.stepOne());
            assertEquals(List.of(2), SEEN);
            assertFalse(stepping.hasMoreEvents());
            assertFalse(stepping.stepOne());
            assertEquals(1, stepping.getTotalEvents());
        }
    }

    @Test
    public void realTimeControllerSkipsCancelledEvents() throws Exception {
        try (var realTime = new RealTimeController("test")) {
            Kronos.setController(realTime);
            var actor = new Actor();
            var done = new CountDownLatch(1);
            var event = Kronos.eventOf(() -> actor.hit(1));
            actor.latch(done);
            assertTrue(event.cancel());
            realTime.start();
            assertTrue(done.await(30, TimeUnit.SECONDS));
            assertEquals(List.of(), SEEN);
            realTime.stop();
        }
    }

    /**
     * Timers that are set and cancelled again must not pile up until their time comes
     */
    private static void setAndCancelTimers(Queue<EventImpl> queue) {
        var actor = new Actor();
        for (int i = 0; i < 100_000; i++) {
            var timer = Kronos.eventOf(1_000_000, () -> actor.hit(-1));
            if (i % 1000 == 0) {
                Kronos.runAt(() -> SEEN.add(Kronos.currentTime()), 100 - i / 1000);
            }
            assertTrue(timer.cancel());
            assertTrue(queue.size() < 2000, "Events queued: " + queue.size());
        }
    }

    @Test
    public void cancelledEventsDoNotPileUp() throws Exception {
        var queue = new PriorityQueue<EventImpl>();
        try (var simulation = new SimulationController(queue)) {
            Kronos.setController(simulation);
            setAndCancelTimers(queue);
            simulation.eventLoop();
            assertEquals(LongStream.rangeClosed(1, 100).mapToObj(t -> (Object) t).toList(), SEEN);
        }
    }

    @Test
    public void cancelledEventsDoNotPileUpWhenStepping() throws Exception {
        var queue = new PriorityQueue<EventImpl>();
        try (var stepping = new SteppingController(queue)) {
            Kronos.setController(stepping);
            setAndCancelTimers(queue);
            while (stepping.stepOne()) {
            }
            assertEquals(LongStream.rangeClosed(1, 100).mapToObj(t -> (Object) t).toList(), SEEN);
        }
    }

    @Test
    public void cancelledEventsDoNotPileUpInRealTime() throws Exception {
        class Exposed extends RealTimeController {
            Exposed() {
                super("test");
            }

            Queue<EventImpl> queue() {
                return eventQueue;
            }
        }
        try (var realTime = new Exposed()) {
            Kronos.setController(realTime);
            setAndCancelTimers(realTime.queue());
        }
    }

    @Test
    public void theNextPostAfterAMassCancelShrinksTheQueue() throws Exception {
        var queue = new PriorityQueue<EventImpl>();
        try (var simulation = new SimulationController(queue)) {
            Kronos.setController(simulation);
            var actor = new Actor();
            var timers = new ArrayList<Event>();
            for (int i = 0; i < 100_000; i++) {
                timers.add(Kronos.eventOf(1_000 + i, () -> actor.hit(-1)));
            }
            for (int i = 0; i < 10; i++) {
                actor.hit(i);
            }
            // Any thread may cancel
            var canceller = Thread.ofPlatform().start(() -> timers.forEach(Event::cancel));
            canceller.join();
            assertEquals(100_010, queue.size());
            actor.hit(10);
            assertEquals(11, queue.size());
            simulation.eventLoop();
            assertEquals(upTo(11), SEEN);
        }
    }

    @Test
    public void theQueueIsNotSearchedMoreOftenThanEventsAreCancelled() throws Exception {
        var sweeps = new AtomicInteger();
        var queue = new PriorityQueue<EventImpl>() {
            @Override
            public boolean removeIf(Predicate<? super EventImpl> filter) {
                sweeps.incrementAndGet();
                return super.removeIf(filter);
            }
        };
        try (var stepping = new SteppingController(queue)) {
            Kronos.setController(stepping);
            var actor = new Actor();
            for (int i = 0; i < 10_000; i++) {
                Kronos.runAt(() -> {
                }, 1_000_000);
            }
            // These leave the queue one by one, long before it is searched
            for (int i = 0; i < 20_000; i++) {
                Kronos.eventOf(() -> actor.hit(-1)).cancel();
                assertNotNull(stepping.peekNextEvent());
            }
            assertEquals(List.of(), SEEN);
            assertEquals(10_000, queue.size());
            assertTrue(sweeps.get() <= 4, "Sweeps: " + sweeps);
        }
    }

    @Test
    public void aCancelledEventLetsGoOfItsArguments() throws Exception {
        var actor = new Actor();
        var argument = new CountDownLatch(1);
        var released = new WeakReference<>(argument);
        var event = eventOf(actor, argument);
        argument = null;
        event.cancel();
        for (int i = 0; i < 100 && released.get() != null; i++) {
            System.gc();
            Thread.sleep(10);
        }
        assertNull(released.get());
        assertTrue(event.isCancelled());
    }

    private static Event eventOf(Actor actor, CountDownLatch argument) {
        return Kronos.eventOf(() -> actor.latch(argument));
    }
}
