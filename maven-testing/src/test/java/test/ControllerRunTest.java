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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.hellblazer.primeMover.annotations.Entity;
import com.hellblazer.primeMover.api.Kronos;
import com.hellblazer.primeMover.controllers.SimulationController;

/**
 * Setting up a simulation inside {@code controller.run}
 */
public class ControllerRunTest {
    static final List<String> SEEN = new CopyOnWriteArrayList<>();

    @Entity
    public static class Actor {
        public void act(String what) {
            SEEN.add(what + " at " + Kronos.currentTime());
        }

        /** Runs the call on another thread while this event runs */
        public void actWhile(Runnable call) {
            CompletableFuture.runAsync(call).orTimeout(10, TimeUnit.SECONDS).join();
            SEEN.add("clock at " + Kronos.currentTime());
            Kronos.sleep(7);
            SEEN.add("own sleep at " + Kronos.currentTime());
        }

        public void actIn(SimulationController other) {
            final var own = Kronos.getController();
            other.run(() -> {
                assertSame(other, Kronos.getController());
                new Actor().act("other");
            });
            assertSame(own, Kronos.getController());
            Kronos.sleep(5);
            act("own");
        }
    }

    @BeforeEach
    @AfterEach
    public void reset() {
        SEEN.clear();
        Kronos.setController(null);
    }

    @Test
    public void setsUpWithoutLeavingTheControllerBehind() throws Exception {
        try (var controller = new SimulationController()) {
            controller.run(() -> {
                final var actor = new Actor();
                Kronos.sleep(10);
                actor.act("event");
                assertEquals(List.of(), SEEN, "the call only posts");
            });
            assertNull(Kronos.queryController());

            controller.eventLoop();
            assertEquals(List.of("event at 10"), SEEN);
            assertNull(Kronos.queryController());
        }
    }

    @Test
    public void nestedCallsPutBackTheControllerBefore() throws Exception {
        try (var outer = new SimulationController(); var inner = new SimulationController()) {
            outer.run(() -> {
                inner.run(() -> {
                    assertSame(inner, Kronos.getController());
                    new Actor().act("inner");
                });
                assertSame(outer, Kronos.getController());
                new Actor().act("outer");
            });
            inner.eventLoop();
            assertEquals(List.of("inner at 0"), SEEN);
            outer.eventLoop();
            assertEquals(List.of("inner at 0", "outer at 0"), SEEN);
        }
    }

    @Test
    public void anExceptionPutsBackTheControllerBefore() throws Exception {
        try (var before = new SimulationController(); var controller = new SimulationController()) {
            Kronos.setController(before);
            final var thrown = new IllegalStateException("set-up failed");
            assertSame(thrown, assertThrows(IllegalStateException.class, () -> controller.run(() -> {
                throw thrown;
            })));
            assertSame(before, Kronos.getController());
        }
    }

    @Test
    public void anEventCanSetUpAnotherController() throws Exception {
        try (var controller = new SimulationController(); var other = new SimulationController()) {
            controller.run(() -> new Actor().actIn(other));
            controller.eventLoop();
            assertEquals(List.of("own at 5"), SEEN);
            other.eventLoop();
            assertEquals(List.of("own at 5", "other at 0"), SEEN);
        }
    }

    @Test
    public void anotherThreadCannotMoveTheClockOfARunningSimulation() throws Exception {
        try (var controller = new SimulationController()) {
            final var refusals = new CopyOnWriteArrayList<Throwable>();
            controller.run(() -> new Actor().actWhile(() -> {
                refusals.add(assertThrows(IllegalStateException.class, () -> controller.run(() -> Kronos.sleep(5))));
                Kronos.setController(controller);
                refusals.add(assertThrows(IllegalStateException.class, () -> Kronos.sleep(5)));
                refusals.add(assertThrows(IllegalStateException.class, () -> controller.advance(5)));
            }));
            controller.eventLoop();
            assertEquals(3, refusals.size());
            for (var refusal : refusals) {
                assertTrue(refusal.getMessage().contains("submit(Runnable)"), refusal::getMessage);
            }
            assertEquals(List.of("clock at 0", "own sleep at 7"), SEEN);

            // It no longer runs, so any thread may set it up
            CompletableFuture.runAsync(() -> controller.run(() -> Kronos.sleep(5))).get(10, TimeUnit.SECONDS);
            assertEquals(12, controller.getCurrentTime());
        }
    }
}
