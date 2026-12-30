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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Which threads may post events to a controller, through classes transformed by the plugin.
 */
public class PostingThreadTest {
    static final List<Object> SEEN = new CopyOnWriteArrayList<>();

    @Entity
    public static class Actor {
        public void hit(Object what) {
            SEEN.add(what);
        }

        /** Let another thread post while this event runs */
        public void meet(CountDownLatch running, CountDownLatch posted) throws InterruptedException {
            running.countDown();
            assertTrue(posted.await(10, TimeUnit.SECONDS));
            Kronos.blockingSleep(5);
            hit("after the refusal");
        }

        /** Run another simulation, whose event posts to the one that runs this event */
        public void nest(SimulationController outer, Actor other) throws Exception {
            try (var inner = new SimulationController()) {
                Kronos.setController(inner);
                new Inner().post(outer, other);
                inner.eventLoop();
            }
        }
    }

    @Entity
    public static class Closer {
        /** Close another simulation, whose blocked event posts to the one that runs this event as it ends */
        public void closeNested(SimulationController outer, Actor other) throws Exception {
            var inner = new SimulationController();
            Kronos.setController(inner);
            inner.setEndTime(5);
            new Inner().postAtTheEnd(outer, other);
            inner.eventLoop();
            inner.close();
            SEEN.add("closed");
        }
    }

    @Entity
    public static class Inner {
        public void postAtTheEnd(SimulationController outer, Actor other) {
            try {
                Kronos.blockingSleep(10);
            } finally {
                Kronos.setController(outer);
                other.hit("from the end of the inner simulation");
            }
        }

        public void post(SimulationController outer, Actor other) {
            Kronos.setController(outer);
            other.hit("from the inner simulation");
        }
    }

    private SimulationController controller;

    @BeforeEach
    public void setUp() {
        SEEN.clear();
        controller = new SimulationController();
        Kronos.setController(controller);
    }

    @AfterEach
    public void tearDown() throws Exception {
        controller.close();
        Kronos.setController(null);
    }

    @Test
    public void anotherThreadCannotPostToARunningSimulation() throws Exception {
        final var actor = new Actor();
        final var running = new CountDownLatch(1);
        final var posted = new CountDownLatch(1);
        final var thrown = new AtomicReference<Throwable>();
        final var other = Thread.ofPlatform().name("intruder").start(() -> {
            Kronos.setController(controller);
            try {
                assertTrue(running.await(10, TimeUnit.SECONDS));
                actor.hit("refused");
            } catch (Throwable e) {
                thrown.set(e);
            }
            controller.submit(() -> actor.hit("submitted"));
            posted.countDown();
        });
        actor.meet(running, posted);
        controller.eventLoop();
        other.join();

        final var refusal = assertInstanceOf(IllegalStateException.class, thrown.get());
        assertTrue(refusal.getMessage().contains("intruder"), refusal::getMessage);
        assertTrue(refusal.getMessage().contains("submit(Runnable)"), refusal::getMessage);
        assertEquals(List.of("after the refusal", "submitted"), SEEN.stream().sorted().toList());
    }

    @Test
    public void anyThreadCanPostWhileTheSimulationIsStopped() throws Exception {
        final var actor = new Actor();
        for (int i = 0; i < 2; i++) {
            final var what = i;
            final var other = Thread.ofPlatform().start(() -> {
                Kronos.setController(controller);
                actor.hit(what);
            });
            other.join();
            controller.eventLoop();
        }
        assertEquals(List.of(0, 1), SEEN);
    }

    @Test
    public void anEventOfANestedSimulationCanPostToTheOuterOne() throws Exception {
        new Actor().nest(controller, new Actor());
        controller.eventLoop();
        assertEquals(List.of("from the inner simulation"), SEEN);
    }

    @Test
    public void anEventThatEndsWithANestedSimulationCanPostToTheOuterOne() throws Exception {
        new Closer().closeNested(controller, new Actor());
        controller.eventLoop();
        assertEquals(List.of("closed", "from the end of the inner simulation"), SEEN);
    }

    @Test
    public void anotherThreadCanPostToARunningRealTimeController() throws Exception {
        try (var realTime = new RealTimeController("test")) {
            Kronos.setController(realTime);
            realTime.start();
            new Actor().hit("posted");
            for (int i = 0; i < 1000 && SEEN.isEmpty(); i++) {
                Thread.sleep(10);
            }
            assertEquals(List.of("posted"), SEEN);
        }
    }
}
