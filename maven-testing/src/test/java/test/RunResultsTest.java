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

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.hellblazer.primeMover.ControllerReport;
import com.hellblazer.primeMover.Simulation;
import com.hellblazer.primeMover.annotations.Entity;
import com.hellblazer.primeMover.api.Kronos;
import com.hellblazer.primeMover.api.SimulationException;
import com.hellblazer.primeMover.builders.SimulationBuilder;
import com.hellblazer.primeMover.controllers.RealTimeController;
import com.hellblazer.primeMover.controllers.SimulationController;
import com.hellblazer.primeMover.controllers.SteppingController;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What a run answers when it ends, where it starts, which controller is current afterwards, and what reports say.
 */
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
public class RunResultsTest {
    static final List<Object> SEEN = new CopyOnWriteArrayList<>();

    @Entity
    public static class Actor {
        public void note(String what) {
            SEEN.add(what);
        }

        public void noteLater(String what, long delay) {
            Kronos.sleep(delay);
            note(what);
        }

        public void end() {
            Kronos.endSimulation();
        }

        public void nested() throws SimulationException {
            var outer = Kronos.getController();
            SEEN.add(Simulation.run(() -> new Actor().note("inner")).totalEvents());
            assertSame(outer, Kronos.getController());
            note("outer");
        }

        public void fail(String why) throws SimulationException {
            throw new SimulationException(why);
        }

        public void describe() {
            SEEN.add(Kronos.getController().getCurrentEvent().toString());
        }
    }

    @Entity
    public static class Heir extends Actor {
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
    public void runAnswersItsResultWhenAnEventEndsIt() throws Exception {
        var result = Simulation.run(() -> {
            var actor = new Actor();
            actor.note("a");
            actor.end();
            actor.noteLater("too late", 100);
        });
        assertEquals("a", SEEN.getFirst());
        assertFalse(SEEN.contains("too late"));
        assertEquals(1, result.simulationEnd());
        assertTrue(result.totalEvents() >= 3, () -> "" + result);
    }

    @Test
    public void controllerStaysCurrentAfterItsLoop() throws Exception {
        try (var controller = new SimulationController()) {
            Kronos.setController(controller);
            new Actor().note("first");
            controller.eventLoop();
            new Actor().note("second");
            controller.eventLoop();
        }
        assertEquals(List.of("first", "second"), SEEN);
    }

    @Test
    public void nestedRunRestoresTheOuterController() throws Exception {
        try (var controller = new SimulationController()) {
            Kronos.setController(controller);
            new Actor().nested();
            controller.eventLoop();
        }
        assertEquals(List.of("inner", 1L, "outer"), SEEN);
    }

    @Test
    public void steppingStartsWhereTheFirstStepDid() throws Exception {
        try (var controller = new SteppingController()) {
            Kronos.setController(controller);
            new Actor().noteLater("a", 10);
            while (controller.stepOne()) {
                assertEquals(0, controller.getSimulationStart());
            }
            assertEquals(10, controller.getSimulationEnd());
        }
    }

    @Test
    public void steppingEndsAtTheEndTime() throws Exception {
        try (var controller = (SteppingController) SimulationBuilder.builder()
                                                                    .controllerType(SteppingController.class)
                                                                    .startTime(100)
                                                                    .endTime(105)
                                                                    .build()) {
            var actor = new Actor();
            actor.noteLater("a", 4);
            actor.noteLater("b", 5);
            controller.step();
            assertEquals(List.of("a"), SEEN);
            assertEquals(100, controller.getSimulationStart());
            assertFalse(controller.hasMoreEvents());
            assertFalse(controller.stepOne());
        }
    }

    @Test
    public void singleStepsCountInTheLoopThatFollows() throws Exception {
        try (var controller = new SimulationController()) {
            Kronos.setController(controller);
            controller.setStartTime(5);
            var actor = new Actor();
            actor.note("a");
            actor.note("b");
            controller.singleStep();
            assertEquals(1, controller.getTotalEvents());
            controller.eventLoop();
            assertEquals(2, controller.getTotalEvents());
            assertEquals(5, controller.getSimulationStart());
        }
        assertEquals(List.of("a", "b"), SEEN);
    }

    @Test
    public void realTimeStopsAtTheEndTime() throws Exception {
        final var end = 50_000_000L;
        try (var controller = (RealTimeController) SimulationBuilder.builder()
                                                                    .controllerType(RealTimeController.class)
                                                                    .endTime(end)
                                                                    .build()) {
            var actor = new Actor();
            actor.noteLater("before", end / 2);
            actor.noteLater("after", end * 2);
            controller.start();
            awaitEnd(controller);
            assertTrue(controller.getSimulationEnd() >= end);
            assertEquals(List.of("before"), SEEN);
        }
    }

    @Test
    public void realTimeStopsAtTheEndTimeWithNothingQueued() throws Exception {
        try (var controller = new RealTimeController("idle")) {
            controller.start();
            controller.setEndTime(1_000_000);
            awaitEnd(controller);
        }
    }

    @Test
    public void realTimeDropsALaterEventWhenTheClockPassesTheEndTime() throws Exception {
        // The clock moves by one at each reading, so it reaches the end time between any two of them
        for (long end = 1; end < 20; end++) {
            final var now = new AtomicLong();
            try (var controller = new RealTimeController("ticking") {
                @Override
                protected long advance() {
                    return now.getAndIncrement();
                }
            }) {
                Kronos.setController(controller);
                controller.setEndTime(end);
                new Actor().noteLater("too late", 3_600_000_000_000L);
                controller.start();
                awaitEnd(controller);
            }
            assertEquals(List.of(), SEEN, "end time " + end);
        }
    }

    @Test
    public void debugSourceOfAnInheritedEvent() throws Exception {
        try (var controller = new SimulationController()) {
            Kronos.setController(controller);
            controller.setDebugEvents(true);
            new Heir().describe();
            controller.eventLoop();
        }
        assertTrue(SEEN.getFirst().toString().contains("RunResultsTest.java"), () -> "" + SEEN);
    }

    @Test
    public void beginningAgainResetsTheCountAndTheSpectrum() throws Exception {
        try (var controller = new SimulationController()) {
            Kronos.setController(controller);
            for (int run = 0; run < 2; run++) {
                controller.setStartTime(0);
                new Actor().note("a");
                controller.eventLoop();
                assertEquals(1, controller.getTotalEvents());
                assertEquals(List.of(1L), List.copyOf(controller.getSpectrum().values()));
            }
        }
    }

    @Test
    public void aFailureInRealTimeIsLoggedWithItsMessage() throws Exception {
        final var logged = new ListAppender<ILoggingEvent>();
        final var logger = (Logger) LoggerFactory.getLogger(RealTimeController.class);
        logged.list = new CopyOnWriteArrayList<>();
        logged.start();
        logger.addAppender(logged);
        try (var controller = new RealTimeController("test")) {
            Kronos.setController(controller);
            controller.setEndTime(20_000_000);
            new Actor().fail("the reason");
            controller.start();
            awaitEnd(controller);
        } finally {
            logger.detachAppender(logged);
        }
        final var errors = logged.list.stream().filter(e -> e.getLevel() == Level.ERROR).toList();
        assertEquals(1, errors.size());
        assertEquals("the reason", errors.getFirst().getThrowableProxy().getMessage());
    }

    @Test
    public void reportIsJsonInAnyLocale() {
        final var locale = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag("ar-EG-u-nu-arab"));
        try {
            var json = new ControllerReport("a\u0001\"b", 1, 20, 3, Map.of("e", 7L)).toJson();
            assertTrue(json.contains("\"a\\u0001\\\"b\""), json);
            assertTrue(json.contains("\"endTime\": 20"), json);
            assertTrue(json.contains("\"e\": 7"), json);
        } finally {
            Locale.setDefault(locale);
        }
    }

    private static void awaitEnd(RealTimeController controller) throws InterruptedException {
        final var deadline = System.nanoTime() + 10_000_000_000L;
        while (controller.getSimulationEnd() == 0) {
            assertTrue(System.nanoTime() < deadline, "still running");
            Thread.sleep(1);
        }
    }
}
