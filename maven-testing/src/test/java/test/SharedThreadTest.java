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
import com.hellblazer.primeMover.api.Event;
import com.hellblazer.primeMover.api.EventListener;
import com.hellblazer.primeMover.api.Kronos;
import com.hellblazer.primeMover.api.SimulationException;
import com.hellblazer.primeMover.controllers.RealTimeController;
import com.hellblazer.primeMover.controllers.SimulationController;
import com.hellblazer.primeMover.controllers.SteppingController;
import com.hellblazer.primeMover.runtime.Devi;
import com.hellblazer.primeMover.runtime.EventImpl;
import com.hellblazer.primeMover.runtime.SimulationEnd;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Events share the loop's thread until one blocks. What one leaves behind on it must not reach the next.
 */
@Timeout(60)
public class SharedThreadTest {
    static final List<Object> SEEN    = new CopyOnWriteArrayList<>();
    static final Set<Thread>  THREADS = Collections.newSetFromMap(new ConcurrentHashMap<>());

    static volatile Thread blocked;

    @Entity
    public static class Actor {
        public void note(Object what) {
            THREADS.add(Thread.currentThread());
            SEEN.add(what);
        }

        public void interruptItself() {
            Thread.currentThread().interrupt();
        }

        public void seeInterrupt() {
            SEEN.add(Thread.currentThread().isInterrupted());
        }

        public void goOn() {
            Kronos.sleep(1);
            goOn();
        }

        public void blockForEver() {
            while (true) {
                Kronos.blockingSleep(1);
            }
        }

        public void sleep() {
            Kronos.blockingSleep(5);
        }

        public void clear(SimulationController own) {
            SEEN.add(assertThrows(IllegalStateException.class, own::clear).getClass());
        }

        public void reset(SteppingController own) {
            own.reset();
        }

        public void setLoader(ClassLoader loader) {
            Thread.currentThread().setContextClassLoader(loader);
        }

        public void seeLoader() {
            SEEN.add(Thread.currentThread().getContextClassLoader());
        }

        public void blockThenFinish(int round) {
            try {
                Kronos.blockingSleep(1);
                if (round % 2 == 0) {
                    throw new IllegalStateException("Round " + round);
                }
            } finally {
                Thread.yield();
                SEEN.add(round);
            }
        }

        public void bindAnother(SimulationController other) {
            Kronos.setController(other);
        }

        public void seeController() {
            SEEN.add(Kronos.getController());
        }

        public void bindAnotherAndBlock(SimulationController own, SimulationController other) {
            Kronos.runAt(this::seeController, 5);
            Kronos.blockingSleep(10);
            Kronos.setController(other);
            assertThrows(IllegalStateException.class, () -> Kronos.blockingSleep(10));
            Kronos.setController(own);
            Kronos.blockingSleep(10);
            SEEN.add(Kronos.currentTime());
        }

        public void sleepUntilInterrupted() {
            blocked = Thread.currentThread();
            try {
                Kronos.blockingSleep(50);
            } catch (SimulationEnd e) {
                SEEN.add("ended");
            }
        }

        public void interruptTheBlocked() {
            blocked.interrupt();
            while (blocked.isAlive()) {
                Thread.onSpinWait();
            }
        }

        public void runAgain(SimulationController own) throws SimulationException {
            own.eventLoop();
        }

        public void blockOnAnotherThread(SimulationController own) throws InterruptedException {
            Thread.ofVirtual().start(() -> {
                Kronos.setController(own);
                try {
                    Kronos.blockingSleep(1);
                } catch (Throwable e) {
                    SEEN.add(e.getClass());
                }
            }).join();
        }

        public void sleepAndNote(int times) {
            for (int i = 0; i < times; i++) {
                Kronos.blockingSleep(1);
                THREADS.add(Thread.currentThread());
            }
            SEEN.add(times);
        }

        public void count(CountDownLatch latch) {
            latch.countDown();
        }

        public void remember() {
            blocked = Thread.currentThread();
        }
    }

    private SimulationController controller;

    @BeforeEach
    public void before() {
        SEEN.clear();
        THREADS.clear();
        controller = new SimulationController();
        Kronos.setController(controller);
    }

    @AfterEach
    public void after() throws Exception {
        controller.close();
        Kronos.setController(null);
    }

    @Test
    public void eventsThatDoNotBlockShareAThreadThatIsNotTheCallers() throws Exception {
        final var actor = new Actor();
        for (int i = 0; i < 100; i++) {
            actor.note(i);
        }
        controller.eventLoop();
        assertEquals(1, THREADS.size());
        assertFalse(THREADS.contains(Thread.currentThread()));
    }

    @Test
    public void anInterruptDoesNotReachTheNextEvent() throws Exception {
        final var actor = new Actor();
        actor.interruptItself();
        actor.seeInterrupt();
        controller.eventLoop();
        assertEquals(List.of(false), SEEN);
        assertFalse(Thread.interrupted());
    }

    @Test
    public void anInterruptDoesNotStopARealTimeController() throws Exception {
        try (var realTime = new RealTimeController("interrupted")) {
            Kronos.setController(realTime);
            final var actor = new Actor();
            final var done = new CountDownLatch(1);
            actor.interruptItself();
            actor.remember();
            realTime.start();
            while (realTime.getTotalEvents() < 2) {
                Thread.sleep(1);
            }
            // Now the thread waits for an event
            for (int i = 0; i < 100; i++) {
                blocked.interrupt();
                Thread.yield();
            }
            actor.count(done);
            assertTrue(done.await(10, TimeUnit.SECONDS));
        }
    }

    @Test
    public void theNextEventHasItsOwnController() throws Exception {
        try (var other = new SimulationController()) {
            final var actor = new Actor();
            actor.bindAnother(other);
            actor.seeController();
            controller.eventLoop();
            assertEquals(List.of(controller), SEEN);
        }
    }

    @Test
    public void aBlockedEventKeepsItsOwnController() throws Exception {
        try (var other = new SimulationController()) {
            new Actor().bindAnotherAndBlock(controller, other);
            controller.eventLoop();
            assertEquals(List.of(controller, 20L), SEEN);
        }
    }

    @Test
    public void theRunGoesOnWhenABlockedEventWasInterrupted() throws Exception {
        final var actor = new Actor();
        actor.sleepUntilInterrupted();
        Kronos.runAt(actor::interruptTheBlocked, 10);
        Kronos.runAt(() -> actor.note("last"), 100);
        controller.eventLoop();
        assertEquals(List.of("ended", "last"), SEEN);
    }

    @Test
    public void anEventCannotRunItsOwnController() throws Exception {
        new Actor().runAgain(controller);
        final var e = assertThrows(SimulationException.class, controller::eventLoop);
        assertInstanceOf(IllegalStateException.class, e.getCause());
    }

    @Test
    public void onlyTheEventsOwnThreadCanBlock() throws Exception {
        new Actor().blockOnAnotherThread(controller);
        controller.eventLoop();
        assertEquals(List.of(IllegalStateException.class), SEEN);
    }

    @Test
    public void theFailureShowsWhoStartedTheRun() {
        Kronos.run(() -> {
            throw new IllegalArgumentException("no");
        });
        final var e = assertThrows(SimulationException.class, controller::eventLoop);
        assertTrue(List.of(e.getStackTrace()).stream().anyMatch(f -> f.getClassName().equals(getClass().getName())));
        assertInstanceOf(IllegalArgumentException.class, e.getCause());
    }

    @Test
    public void manyEventsBlockAndGoOn() throws Exception {
        final var actor = new Actor();
        for (int i = 0; i < 1000; i++) {
            actor.sleepAndNote(i % 20);
        }
        controller.eventLoop();
        assertEquals(1000, SEEN.size());
        // An event that blocks needs a thread, and those of the ones that never block or have ended are used again
        assertTrue(THREADS.size() < 1000, () -> THREADS.size() + " threads");
        assertEquals(1000 + 50 * 190, controller.getTotalEvents());
    }

    @Test
    public void aRunCanBeCutUpIntoSteps() throws Exception {
        final var actor = new Actor();
        for (int i = 0; i < 100; i++) {
            actor.sleepAndNote(5);
        }
        for (int time = 1; time < 10; time++) {
            controller.setEndTime(time);
            controller.eventLoop();
        }
        controller.setEndTime(Long.MAX_VALUE);
        controller.eventLoop();
        assertEquals(100, SEEN.size());
        assertEquals(600, controller.getTotalEvents());
    }

    @Test
    public void closingFromManyThreadsWhileEventsBlock() throws Exception {
        for (int i = 0; i < 200; i++) {
            final var realTime = new RealTimeController("closing");
            Kronos.setController(realTime);
            final var actor = new Actor();
            for (int j = 0; j < 20; j++) {
                actor.sleepAndNote(1_000_000);
            }
            final var running = new CountDownLatch(1);
            actor.count(running);
            realTime.start();
            running.await();
            final var closers = java.util.stream.IntStream.range(0, 3).mapToObj(n -> Thread.ofPlatform().start(() -> {
                try {
                    realTime.close();
                } catch (Exception e) {
                    SEEN.add(e);
                }
            })).toList();
            for (var closer : closers) {
                closer.join();
            }
        }
        assertEquals(List.of(), SEEN);
    }

    @Test
    public void theContextClassLoaderIsTheOneOfTheRun() throws Exception {
        final var own = Thread.currentThread().getContextClassLoader();
        try (var controller = new SimulationController()) {
            Kronos.setController(controller);
            final var actor = new Actor();
            actor.setLoader(new ClassLoader(own) {
            });
            actor.seeLoader();
            controller.eventLoop();
        }
        assertEquals(List.of(own), SEEN);
    }

    /** Another thread stops the controller, and starts it again, as soon as it hears that the event is over */
    @Test
    public void aControllerCanBeStoppedOnceItsEventIsReportedOver() throws Exception {
        final var rounds = 1000;
        final var over = new SynchronousQueue<Integer>();
        try (var controller = new RealTimeController("stopped when over")) {
            Kronos.setController(controller);
            final var actor = new Actor();
            controller.addEventListener(new EventListener() {
                private void finish(Event event) {
                    if (event.getSignature().contains("blockThenFinish")) {
                        // The other thread may stop, start and post while this is still in the callback
                        final var finished = SEEN.size();
                        assertDoesNotThrow(() -> over.offer(finished, 10, TimeUnit.SECONDS));
                    }
                }

                @Override
                public void ended(Event event, long time) {
                    finish(event);
                }

                @Override
                public void failed(Event event, Throwable failure, long time) {
                    finish(event);
                }
            });
            for (var round = 1; round <= rounds; round++) {
                controller.start();
                actor.blockThenFinish(round);
                assertEquals(round, over.poll(10, TimeUnit.SECONDS), "finished after round " + round);
                controller.stop();
            }
        }
        assertEquals(rounds, SEEN.size());
    }

    /** A virtual thread keeps its CPU until it parks, and a simulation that does not block never does */
    @Test
    public void anEndlessSimulationLetsOtherVirtualThreadsRun() throws Exception {
        closeFromAVirtualThread(false);
    }

    @Test
    public void anEndlessSimulationThatBlocksLetsOtherVirtualThreadsRun() throws Exception {
        closeFromAVirtualThread(true);
    }

    private static void closeFromAVirtualThread(boolean blocking) throws Exception {
        final var controllers = new ArrayList<SimulationController>();
        final var loops = new ArrayList<Thread>();
        for (var i = 0; i <= Runtime.getRuntime().availableProcessors(); i++) {
            final var controller = new SimulationController();
            Kronos.setController(controller);
            if (blocking) {
                // Their threads pass the loop to one another, which leaves no more room for others
                for (var j = 0; j < 20; j++) {
                    new Actor().blockForEver();
                }
            } else {
                new Actor().goOn();
            }
            controllers.add(controller);
            loops.add(Thread.ofPlatform().daemon().start(() -> assertThrows(SimulationEnd.class,
                                                                            controller::eventLoop)));
        }
        final var closer = Thread.ofVirtual().start(() -> {
            for (var controller : controllers) {
                assertDoesNotThrow(controller::close);
            }
        });
        try {
            assertTrue(closer.join(Duration.ofSeconds(30)), "closed");
            for (var loop : loops) {
                assertTrue(loop.join(Duration.ofSeconds(10)), "ended");
            }
        } finally {
            for (var controller : controllers) {
                controller.close();
            }
        }
    }

    /** A controller of its own, whose source says nothing about interrupts */
    static class OwnController extends Devi {
        private final Queue<EventImpl> queue = new PriorityQueue<>();

        @Override
        public void post(EventImpl event) {
            enqueue(queue, event);
        }

        void go() throws SimulationException {
            run(new EventSource() {
                @Override
                protected EventImpl next() {
                    return queue.poll();
                }
            });
        }
    }

    @Test
    public void anInterruptEndsTheRunOfAnySourceBeforeItsNextEvent() throws Exception {
        try (var controller = new OwnController()) {
            Kronos.setController(controller);
            new Actor().goOn();
            final var runner = Thread.currentThread();
            Thread.ofPlatform().start(() -> {
                assertDoesNotThrow(() -> Thread.sleep(50));
                runner.interrupt();
            });
            final var failure = assertThrows(SimulationException.class, controller::go);
            assertTrue(Thread.interrupted());
            assertTrue(failure.getMessage().contains("before the next event"), failure.getMessage());
            assertEquals(1, controller.queue.size(), "The next event is still queued");
        }
    }

    @Test
    public void anEventThatIsAboutToBlockEndsWhenAListenerClosesItsController() throws Exception {
        final var failures = new CopyOnWriteArrayList<Throwable>();
        final var over = new CountDownLatch(1);
        final var controller = new SimulationController();
        Kronos.setController(controller);
        controller.addEventListener(new EventListener() {
            @Override
            public void blocked(Event event, Event on, long time) {
                assertDoesNotThrow(controller::close);
            }

            @Override
            public void failed(Event event, Throwable failure, long time) {
                failures.add(failure);
                over.countDown();
            }
        });
        new Actor().sleep();
        assertThrows(SimulationEnd.class, controller::eventLoop);
        assertTrue(over.await(10, TimeUnit.SECONDS), "The event has ended");
        assertInstanceOf(SimulationEnd.class, failures.getFirst());
    }

    @Test
    public void anEventCannotClearItsController() throws Exception {
        try (var controller = new SimulationController(); var stepping = new SteppingController()) {
            Kronos.setController(controller);
            new Actor().clear(controller);
            controller.eventLoop();
            assertEquals(List.of(IllegalStateException.class), SEEN);

            Kronos.setController(stepping);
            new Actor().reset(stepping);
            final var failure = assertThrows(SimulationException.class, stepping::step);
            assertInstanceOf(IllegalStateException.class, failure.getCause());
        }
    }
}
