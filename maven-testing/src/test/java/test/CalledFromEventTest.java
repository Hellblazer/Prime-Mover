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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.hellblazer.primeMover.annotations.Entity;
import com.hellblazer.primeMover.api.Controller;
import com.hellblazer.primeMover.api.Event;
import com.hellblazer.primeMover.api.EventListener;
import com.hellblazer.primeMover.api.Kronos;
import com.hellblazer.primeMover.api.SimulationException;
import com.hellblazer.primeMover.controllers.RealTimeController;
import com.hellblazer.primeMover.controllers.SimulationController;
import com.hellblazer.primeMover.controllers.SteppingController;

/**
 * Asking a controller whether the current thread runs one of its events
 */
public class CalledFromEventTest {
    static final List<String> SEEN = new CopyOnWriteArrayList<>();

    static void see(String where, Controller asked) {
        SEEN.add(where + " " + asked.isCalledFromEvent());
    }

    static void await(BooleanSupplier condition) throws InterruptedException {
        final var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (!condition.getAsBoolean()) {
            assertTrue(System.nanoTime() < deadline, "timed out, after " + SEEN);
            Thread.sleep(1);
        }
    }

    @Entity
    public static class Actor {
        public void ask(String where, Controller asked) {
            see(where, asked);
        }

        public void block(Controller asked) {
            see("before", asked);
            Kronos.blockingSleep(5);
            see("after", asked);
        }

        public void blockUntilClosed(Controller asked) {
            try {
                Kronos.blockingSleep(10);
            } finally {
                see("ending", asked);
            }
        }

        public void bindAnother(Controller asked, Controller another) {
            Kronos.setController(another);
            see("own", asked);
            see("bound", another);
        }

        public void startThread(Controller asked) throws InterruptedException {
            Thread.ofVirtual().start(() -> see("started thread", asked)).join();
        }

        public void meet(CountDownLatch running, CountDownLatch asked) throws InterruptedException {
            running.countDown();
            assertTrue(asked.await(10, TimeUnit.SECONDS));
        }

        /** Ask while an event of the other controller waits for this one */
        public void askWhenAwaited(Controller asked, CountDownLatch running, CompletableFuture<Thread> waiting)
        throws Exception {
            running.countDown();
            final var thread = waiting.get(60, TimeUnit.SECONDS);
            // On a stalled machine, closing may have given up by now, and the other event be over
            await(() -> switch (thread.getState()) {
                case WAITING, TIMED_WAITING, TERMINATED -> true;
                default -> SEEN.contains("closed");
            });
            see("running", asked);
        }

        public void close(SimulationController other, CompletableFuture<Thread> waiting) throws Exception {
            waiting.complete(Thread.currentThread());
            other.close();
            SEEN.add("closed");
        }

        public void run(SimulationController other, CompletableFuture<Thread> waiting) throws Exception {
            waiting.complete(Thread.currentThread());
            other.eventLoop();
            SEEN.add("ran");
        }

        /** Run another simulation, whose event asks about the one that runs this event */
        public void nest(Controller outer) throws Exception {
            try (var inner = new SimulationController()) {
                inner.run(() -> {
                    new Actor().ask("outer from inner", outer);
                    new Actor().ask("inner from inner", inner);
                });
                inner.eventLoop();
                see("inner from outer", inner);
            }
        }
    }

    @BeforeEach
    @AfterEach
    public void reset() {
        SEEN.clear();
        Kronos.setController(null);
    }

    @Test
    public void trueInAnEventAlsoAfterItBlocked() throws Exception {
        try (var controller = new SimulationController()) {
            controller.run(() -> {
                see("set-up", controller);
                new Actor().block(controller);
                new Actor().ask("other event", controller);
            });
            controller.eventLoop();
            see("after the run", controller);
            assertEquals(List.of("set-up false", "before true", "other event true", "after true",
                                 "after the run false"), SEEN);
        }
    }

    @Test
    public void trueInAnEventThatEndsBecauseItsControllerIsClosed() throws Exception {
        try (var controller = new SimulationController()) {
            controller.setEndTime(5);
            controller.run(() -> new Actor().blockUntilClosed(controller));
            controller.eventLoop();
            assertEquals(List.of(), SEEN);
            controller.close();
            // On a stalled machine, closing may have given up
            await(() -> !SEEN.isEmpty());
            assertEquals(List.of("ending true"), SEEN);
        }
    }

    @Test
    public void doesNotDependOnTheControllerThatIsBound() throws Exception {
        try (var controller = new SimulationController(); var another = new SimulationController()) {
            controller.run(() -> new Actor().bindAnother(controller, another));
            controller.eventLoop();
            assertEquals(List.of("own true", "bound false"), SEEN);
        }
    }

    @Test
    public void falseOnOtherThreadsWhileAnEventRuns() throws Exception {
        try (var controller = new SimulationController()) {
            final var running = new CountDownLatch(1);
            final var asked = new CountDownLatch(1);
            Kronos.setController(controller);
            new Actor().startThread(controller);
            new Actor().meet(running, asked);
            final var other = Thread.ofPlatform().start(() -> {
                try {
                    if (running.await(10, TimeUnit.SECONDS)) {
                        Kronos.setController(controller);
                        see("other thread", controller);
                    }
                } catch (InterruptedException e) {
                    SEEN.add(e.toString());
                } finally {
                    asked.countDown();
                }
            });
            controller.eventLoop();
            other.join();
            assertEquals(List.of("started thread false", "other thread false"), SEEN);
        }
    }

    @Test
    public void trueForTheControllerWhoseEventRunsAnother() throws Exception {
        try (var controller = new SimulationController()) {
            Kronos.setController(controller);
            new Actor().nest(controller);
            controller.eventLoop();
            assertEquals(List.of("outer from inner true", "inner from inner true", "inner from outer false"), SEEN);
        }
    }

    @Test
    public void falseInTheRunningEventOfAControllerThatIsClosed() throws Exception {
        try (var controller = new SimulationController(); var other = new SimulationController()) {
            final var running = new CountDownLatch(1);
            final var waiting = new CompletableFuture<Thread>();
            Kronos.setController(other);
            new Actor().askWhenAwaited(controller, running, waiting);
            final var thread = start(other);
            assertTrue(running.await(60, TimeUnit.SECONDS));
            Kronos.setController(controller);
            new Actor().close(other, waiting);
            controller.eventLoop();
            thread.join();
            // In any order, as closing may have given up
            assertEquals(Set.of("running false", "closed"), Set.copyOf(SEEN));
        }
    }

    @Test
    public void falseInTheRunningEventOfAControllerThatIsToRunAgain() throws Exception {
        try (var controller = new SimulationController(); var other = new SimulationController()) {
            final var running = new CountDownLatch(1);
            final var waiting = new CompletableFuture<Thread>();
            Kronos.setController(other);
            new Actor().askWhenAwaited(controller, running, waiting);
            final var thread = start(other);
            assertTrue(running.await(60, TimeUnit.SECONDS));
            Kronos.setController(controller);
            new Actor().run(other, waiting);
            controller.eventLoop();
            thread.join();
            assertEquals(List.of("running false", "ran"), SEEN);
        }
    }

    private static Thread start(SimulationController controller) {
        return Thread.ofPlatform().start(() -> {
            try {
                controller.eventLoop();
            } catch (SimulationException e) {
                // It was closed
            }
        });
    }

    @Test
    public void trueInAListenerOnTheThreadOfTheEvent() throws Exception {
        try (var controller = new SimulationController()) {
            controller.addEventListener(new EventListener() {
                @Override
                public void posted(Event event, long time) {
                    see("posted", controller);
                }

                @Override
                public void started(Event event, long time) {
                    see("started", controller);
                }

                @Override
                public void ended(Event event, long time) {
                    see("ended", controller);
                }
            });
            controller.run(() -> new Actor().ask("event", controller));
            controller.eventLoop();
            assertEquals(List.of("posted false", "started true", "event true", "ended true"), SEEN);
        }
    }

    @Test
    public void otherControllersAnswerToo() throws Exception {
        try (var stepping = new SteppingController(); var realTime = new RealTimeController("test")) {
            stepping.run(() -> new Actor().ask("stepping", stepping));
            stepping.step();

            final var done = new CountDownLatch(1);
            realTime.addEventListener(new EventListener() {
                @Override
                public void ended(Event event, long time) {
                    done.countDown();
                }
            });
            realTime.start();
            realTime.submit(() -> see("real time", realTime));
            assertTrue(done.await(10, TimeUnit.SECONDS));
            assertFalse(realTime.isCalledFromEvent());
            assertEquals(List.of("stepping true", "real time true"), SEEN);
        }
    }

    @Test
    public void aControllerThatDoesNotAnswerSaysSo() {
        final var controller = (Controller) java.lang.reflect.Proxy.newProxyInstance(
        getClass().getClassLoader(), new Class<?>[] { Controller.class },
        (proxy, method, arguments) -> java.lang.reflect.InvocationHandler.invokeDefault(proxy, method, arguments));
        assertThrows(UnsupportedOperationException.class, controller::isCalledFromEvent);
    }
}
