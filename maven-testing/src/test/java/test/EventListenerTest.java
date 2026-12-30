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
import com.hellblazer.primeMover.annotations.Blocking;
import com.hellblazer.primeMover.annotations.Entity;
import com.hellblazer.primeMover.api.EntityReference;
import com.hellblazer.primeMover.api.Event;
import com.hellblazer.primeMover.api.EventListener;
import com.hellblazer.primeMover.api.Kronos;
import com.hellblazer.primeMover.api.SimulationException;
import com.hellblazer.primeMover.controllers.RealTimeController;
import com.hellblazer.primeMover.controllers.SimulationController;
import com.hellblazer.primeMover.controllers.SteppingController;
import com.hellblazer.primeMover.runtime.Devi;
import com.hellblazer.primeMover.runtime.EventImpl;
import com.hellblazer.primeMover.runtime.EventTrail;
import com.hellblazer.primeMover.runtime.SimulationEnd;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What event listeners are told, and that events which fail are counted.
 */
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
public class EventListenerTest {

    @Entity
    public static class Worker {
        public void work() {
        }

        public void nap(long time) {
            Kronos.blockingSleep(time);
            Kronos.blockingSleep(time);
        }

        public void late() {
            Kronos.sleep(7);
        }

        public void fail() {
            throw new IllegalStateException("broken");
        }

        public void napThenFail() {
            Kronos.blockingSleep(5);
            throw new IllegalStateException("broken");
        }

        @Blocking
        public void failBlocking() {
            throw new IllegalStateException("broken");
        }

        public void handles() {
            try {
                failBlocking();
            } catch (IllegalStateException e) {
                // expected
            }
        }

        /** Real time passes in the finally block, for the end to be reported too early if it can be */
        public void slowly(Runnable then, Runnable over) throws InterruptedException {
            try {
                then.run();
            } finally {
                Thread.sleep(20);
                over.run();
            }
        }

        public void closes(boolean thenBlock) throws Exception {
            ((Devi) Kronos.getController()).close();
            if (thenBlock) {
                Kronos.blockingSleep(1);
            }
        }

        public void catchesTheEnd() {
            try {
                stuck(null);
            } catch (SimulationEnd e) {
                // carries on, and ends
            }
        }

        @Blocking
        public void stuck(Object nothing) {
            Kronos.createChannel(String.class).take();
        }

        public void end() {
            Kronos.endSimulation();
        }

        public void stuck() {
            Kronos.createChannel(String.class).take();
        }
    }

    /** Writes down each call, and checks that each event has a valid history. */
    static class Recorder implements EventListener {
        final List<String>       calls    = Collections.synchronizedList(new ArrayList<>());
        final Map<Event, String> state    = Collections.synchronizedMap(new IdentityHashMap<>());
        final List<String>       invalid  = Collections.synchronizedList(new ArrayList<>());
        /** The event may be ended as it blocks, or before */
        boolean                  closing;
        final List<Throwable>    failures = Collections.synchronizedList(new ArrayList<>());

        @Override
        public void posted(Event event, long time) {
            next("posted", null, event, time);
        }

        @Override
        public void started(Event event, long time) {
            next("started", "posted", event, time);
        }

        @Override
        public void blocked(Event event, Event on, long time) {
            next("blocked", "started", event, time);
            if (!"posted".equals(state.get(on))) {
                invalid.add("blocked on something not posted: " + on);
            }
        }

        @Override
        public void resumed(Event event, long time) {
            next("resumed", "blocked", event, time);
            state.put(event, "started");
        }

        @Override
        public void ended(Event event, long time) {
            next("ended", "started", event, time);
        }

        @Override
        public void failed(Event event, Throwable failure, long time) {
            failures.add(failure);
            final var from = failure instanceof SimulationEnd && !(closing && "started".equals(state.get(event)))
                             ? "blocked" : "started";
            next("failed", from, event, time);
        }

        @Override
        public void cancelled(Event event, long time) {
            next("cancelled", "posted", event, time);
        }

        private void next(String what, String from, Event event, long time) {
            final var before = state.put(event, what);
            if (!Objects.equals(from, before)) {
                invalid.add(what + " after " + before + ": " + event);
            }
            calls.add(time + " " + what + " " + shortName(event));
        }

        List<String> of(String name) {
            return calls.stream().filter(c -> c.endsWith(" " + name)).map(c -> c.substring(0, c.lastIndexOf(' '))).toList();
        }
    }

    static String shortName(Event event) {
        final var signature = event.getSignature();
        final var name = signature.substring(0, signature.indexOf('('));
        return name.substring(Math.max(name.lastIndexOf('.'), name.lastIndexOf(' ')) + 1);
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> void sneakyThrow(Throwable e) throws T {
        throw (T) e;
    }

    private static Recorder record(Devi controller) {
        final var recorder = new Recorder();
        controller.addEventListener(recorder);
        Kronos.setController(controller);
        return recorder;
    }

    @AfterEach
    public void after() {
        Kronos.setController(null);
    }

    @Test
    public void anEventIsPostedStartedAndEnded() throws Exception {
        try (var controller = new SimulationController()) {
            var recorder = record(controller);
            new Worker().late();
            controller.eventLoop();
            assertEquals(List.of("0 posted", "0 started", "7 ended"), recorder.of("late"));
            assertEquals(List.of(), recorder.invalid);
        }
    }

    @Test
    public void aBlockedEventStaysTheSameEvent() throws Exception {
        try (var controller = new SimulationController()) {
            var recorder = record(controller);
            var worker = new Worker();
            var nap = controller.eventOf(() -> worker.nap(5));
            controller.eventLoop();
            assertEquals(List.of("0 posted", "0 started", "0 blocked", "5 resumed", "5 blocked", "10 resumed",
                                 "10 ended"), recorder.of("nap"));
            assertEquals("ended", recorder.state.get(nap));
            assertEquals(3, recorder.state.size());
            assertTrue(recorder.state.values().stream().allMatch("ended"::equals), () -> "" + recorder.calls);
            assertEquals(List.of(), recorder.invalid);
            assertEquals(3, controller.getTotalEvents());
            assertTrue(nap.getSignature().contains("nap"));
        }
    }

    @Test
    public void aFlagCanTellWhetherAnEventIsRunning() throws Exception {
        final var running = new AtomicReference<Event>();
        final var wrong = new ArrayList<String>();
        final var ends = new AtomicInteger();
        try (var controller = new SimulationController()) {
            follow(controller, running, wrong, ends);
            Kronos.setController(controller);
            var worker = new Worker();
            worker.nap(5);
            worker.nap(3);
            worker.handles();
            worker.late();
            controller.eventLoop();
            assertEquals(List.of(), wrong);
            assertNull(running.get());
            assertEquals(8, ends.get());

            worker.stuck();
            worker.closes(false);
            // The call that the closed event waited for is still queued
            assertThrows(SimulationEnd.class, controller::eventLoop);
            assertEquals(List.of(), wrong);
            assertEquals("closes", controllerWasClosedBy.get());
        }
    }

    private static final AtomicReference<String> controllerWasClosedBy = new AtomicReference<>();

    private static void follow(Devi controller, AtomicReference<Event> running, List<String> wrong,
                               AtomicInteger ends) {
        controller.addEventListener(new EventListener() {
            private void set(String what, Event event) {
                if (!running.compareAndSet(null, event)) {
                    wrong.add(what + " " + event);
                }
            }

            @Override
            public void started(Event event, long time) {
                set("started", event);
            }

            @Override
            public void resumed(Event event, long time) {
                set("resumed", event);
            }

            @Override
            public void blocked(Event event, Event on, long time) {
                running.compareAndSet(event, null);
            }

            @Override
            public void ended(Event event, long time) {
                running.compareAndSet(event, null);
                ends.incrementAndGet();
            }

            @Override
            public void failed(Event event, Throwable failure, long time) {
                running.compareAndSet(event, null);
                final var still = running.get();
                if (failure instanceof SimulationEnd && still != null) {
                    controllerWasClosedBy.set(shortName(still));
                }
            }
        });
    }

    @Test
    public void nothingIsReportedOfAnEventAfterItsEnd() throws Exception {
        for (int i = 0; i < 200; i++) {
            final Recorder recorder;
            try (var controller = new SimulationController()) {
                recorder = record(controller);
                recorder.closing = true;
                new Worker().closes(true);
                try {
                    controller.eventLoop();
                } catch (SimulationEnd e) {
                    // the controller was closed
                }
            }
            assertEquals("0 failed", recorder.of("closes").getLast(), () -> "" + recorder.calls);
            assertEquals(List.of(), recorder.invalid);
        }
    }

    /** The event ends after the controller stopped waiting, while it still builds the exception that says so */
    @Test
    public void anEventThatEndsAsTheControllerGivesUpIsReported() throws Exception {
        final var givingUp = new CountDownLatch(1);
        final var entity = new EntityReference() {
            @Override
            public Object __invoke(int event, Object[] arguments) throws Throwable {
                givingUp.await();
                return null;
            }

            @Override
            public String __signatureFor(int event) {
                // Asked for by the loop's thread once it has given up. Then the event ends before the loop goes on
                if (Thread.currentThread().isVirtual()) {
                    return "Slow.event()";
                }
                givingUp.countDown();
                try {
                    Thread.sleep(200);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return "Slow.event()";
            }
        };
        final var ended = new CountDownLatch(1);
        try (var controller = new SimulationController()) {
            controller.setTrackSpectrum(false);
            final var loop = Thread.ofPlatform().unstarted(
            () -> assertThrows(SimulationException.class, controller::eventLoop));
            controller.addEventListener(new EventListener() {
                @Override
                public void started(Event event, long time) {
                    loop.interrupt();
                }

                @Override
                public void ended(Event event, long time) {
                    ended.countDown();
                }
            });
            controller.postEvent(entity, 0);
            loop.start();
            loop.join();
            assertTrue(ended.await(10, TimeUnit.SECONDS));
            assertEquals(1, controller.getTotalEvents());
        }
    }

    @Test
    public void aFailedEventIsReportedAndCounted() throws Exception {
        try (var controller = new SimulationController()) {
            var recorder = record(controller);
            new Worker().fail();
            assertThrows(SimulationException.class, controller::eventLoop);
            assertEquals(List.of("0 posted", "0 started", "0 failed"), recorder.of("fail"));
            assertEquals("broken", recorder.failures.getFirst().getMessage());
            assertEquals(1, controller.getTotalEvents());
            assertEquals(1, controller.getSpectrum().values().stream().mapToLong(n -> n).sum());
        }
    }

    @Test
    public void anEventThatFailsAfterItBlockedIsCountedOnce() throws Exception {
        try (var controller = new SimulationController()) {
            var recorder = record(controller);
            new Worker().napThenFail();
            assertThrows(SimulationException.class, controller::eventLoop);
            assertEquals("5 failed", recorder.of("napThenFail").getLast());
            assertEquals(2, controller.getTotalEvents());
            assertEquals(List.of(), recorder.invalid);
        }
    }

    @Test
    public void aFailedCallDoesNotFailItsCaller() throws Exception {
        try (var controller = new SimulationController()) {
            var recorder = record(controller);
            new Worker().handles();
            controller.eventLoop();
            assertEquals(List.of("0 posted", "0 started", "0 failed"), recorder.of("failBlocking"));
            assertEquals(List.of("0 posted", "0 started", "0 blocked", "0 resumed", "0 ended"),
                         recorder.of("handles"));
            assertTrue(recorder.calls.indexOf("0 failed failBlocking") < recorder.calls.indexOf("0 resumed handles"));
            assertEquals(2, controller.getTotalEvents());
            assertEquals(List.of(), recorder.invalid);
        }
    }

    /** Controllers may override recordEvent to know when all that was posted is done, resumptions included */
    @Test
    public void recordEventIsCalledAfterWhatTheEventLeadsToIsPosted() throws Exception {
        final var posts = new AtomicInteger();
        final var records = new AtomicInteger();
        final var idle = new ArrayList<String>();
        try (var controller = new SimulationController() {
            @Override
            public void post(EventImpl event) {
                posts.incrementAndGet();
                super.post(event);
            }

            @Override
            protected void recordEvent(EventImpl event) {
                super.recordEvent(event);
                if (records.incrementAndGet() == posts.get()) {
                    idle.add(shortName(event));
                }
            }
        }) {
            Kronos.setController(controller);
            new Worker().nap(5);
            controller.eventLoop();
            assertEquals(5, records.get());
            assertEquals(List.of("nap"), idle);

            new Worker().handles();
            controller.eventLoop();
            assertEquals(8, records.get());
            assertEquals(List.of("nap", "handles"), idle);

            new Worker().fail();
            assertThrows(SimulationException.class, controller::eventLoop);
            assertEquals(8, records.get());
            assertEquals(6, controller.getTotalEvents());
        }
    }

    @Test
    public void endingTheSimulationIsNotAFailure() throws Exception {
        try (var controller = new SimulationController()) {
            var recorder = record(controller);
            new Worker().end();
            assertThrows(SimulationEnd.class, controller::eventLoop);
            assertEquals(List.of("0 posted", "0 started", "0 ended"), recorder.of("end"));
            assertEquals(List.of("0 posted", "1 started", "1 ended"), recorder.of("endSimulation"));
            assertEquals(List.of(), recorder.failures);
        }
    }

    @Test
    public void aCancelledEventIsReportedOnce() throws Exception {
        try (var controller = new SimulationController()) {
            var recorder = record(controller);
            var worker = new Worker();
            var event = controller.eventOf(10, worker::work);
            assertTrue(event.cancel());
            assertFalse(event.cancel());
            controller.eventLoop();
            assertEquals(List.of("0 posted", "0 cancelled"), recorder.of("work"));
            assertEquals(0, controller.getTotalEvents());
            assertEquals(List.of(), recorder.invalid);
        }
    }

    @Test
    public void closingEndsTheHistoryOfABlockedEvent() throws Exception {
        final Recorder recorder;
        try (var controller = new SimulationController()) {
            recorder = record(controller);
            new Worker().stuck();
            controller.eventLoop();
            assertEquals("0 blocked", recorder.of("stuck").getLast());
        }
        assertEquals("0 failed", recorder.of("stuck").getLast());
        assertInstanceOf(SimulationEnd.class, recorder.failures.getFirst());
        assertEquals(List.of(), recorder.invalid);
    }

    /** Whoever stops a controller on the word of its listener relies on this */
    @Test
    public void theCodeOfAnEventIsOverWhenItsEndIsReported() throws Exception {
        final var over = new AtomicInteger();
        final var seen = Collections.synchronizedList(new ArrayList<Integer>());
        final var finished = new CountDownLatch(3);
        try (var controller = new RealTimeController("over")) {
            controller.addEventListener(new EventListener() {
                private void finish(Event event) {
                    if (shortName(event).equals("slowly")) {
                        seen.add(over.get());
                        finished.countDown();
                        if (finished.getCount() == 0) {
                            controller.stop();
                        }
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
            Kronos.setController(controller);
            var worker = new Worker();
            Runnable fails = () -> {
                throw new IllegalStateException("broken");
            };
            worker.slowly(() -> { }, over::incrementAndGet);
            worker.slowly(fails, over::incrementAndGet);
            worker.slowly(() -> { }, over::incrementAndGet);
            controller.start();
            assertTrue(finished.await(30, TimeUnit.SECONDS));
            assertEquals(List.of(1, 2, 3), seen);
        }
    }

    @Test
    public void aBlockedEventIsReportedAgainWhenItsStoppedControllerCloses() throws Exception {
        final var blocked = new CountDownLatch(3);
        final Recorder recorder;
        final List<String> atStop;
        try (var controller = new RealTimeController("stopping")) {
            recorder = record(controller);
            controller.addEventListener(new EventListener() {
                @Override
                public void blocked(Event event, Event on, long time) {
                    blocked.countDown();
                }
            });
            new Worker().stuck();           // blocks on a channel
            new Worker().catchesTheEnd();   // blocks on a call that blocks on a channel
            controller.start();
            assertTrue(blocked.await(30, TimeUnit.SECONDS), () -> "" + recorder.calls);
            controller.stop();
            while (controller.getCurrentEvent() != null) {
                Thread.sleep(1);
            }
            atStop = List.copyOf(recorder.calls);
            Thread.sleep(50);
            assertEquals(atStop, recorder.calls);
        }
        assertTrue(recorder.of("catchesTheEnd").getLast().endsWith(" ended"), () -> "" + recorder.calls);
        assertTrue(recorder.of("stuck").getLast().endsWith(" failed"), () -> "" + recorder.calls);
    }

    @Test
    public void cancellingADroppedEventIsNotReported() throws Exception {
        try (var controller = new RealTimeController("dropping")) {
            var recorder = record(controller);
            var worker = new Worker();
            controller.start();
            var stopped = controller.eventOf(TimeUnit.HOURS.toNanos(1), worker::work);
            controller.stop();
            assertTrue(stopped.cancel());
            assertTrue(stopped.isCancelled());
            var cleared = controller.eventOf(TimeUnit.HOURS.toNanos(1), worker::work);
            controller.clear();
            assertTrue(cleared.cancel());
            assertEquals(List.of("posted", "posted"),
                         recorder.of("work").stream().map(c -> c.substring(c.indexOf(' ') + 1)).toList());
        }
        try (var controller = new SimulationController(); var stepping = new SteppingController()) {
            for (var each : List.of(controller, stepping)) {
                var recorder = record(each);
                var event = each.eventOf(10, new Worker()::work);
                each.clear();
                assertTrue(event.cancel());
                assertEquals(List.of("0 posted"), recorder.of("work"));
            }
        }
    }

    @Test
    public void aSubmittedCallIsPostedAtTheNextStart() throws Exception {
        final var ran = new CountDownLatch(1);
        try (var controller = new RealTimeController("submitting")) {
            var recorder = record(controller);
            controller.submit(ran::countDown);
            assertEquals(List.of(), recorder.calls);
            controller.start();
            assertTrue(ran.await(30, TimeUnit.SECONDS));
            assertEquals(1, recorder.calls.stream().filter(c -> c.contains(" posted ")).count());
        }
    }

    @Test
    public void theSourceIsTheEventThatWasReported() throws Exception {
        try (var controller = new SimulationController()) {
            var sources = new ArrayList<Event>();
            controller.addEventListener(new EventListener() {
                @Override
                public void posted(Event event, long time) {
                    sources.add(event.getSource());
                }
            });
            controller.setTrackEventSources(true);
            Kronos.setController(controller);
            var worker = new Worker();
            var nap = controller.eventOf(() -> worker.nap(5));
            controller.eventLoop();
            assertEquals(3, sources.size());
            assertNull(sources.get(0));
            assertSame(nap, sources.get(1));
            assertSame(nap, sources.get(2));
        }
    }

    @Test
    public void aListenerThatThrowsDoesNoHarm() throws Exception {
        try (var controller = new SimulationController()) {
            EventListener broken = new EventListener() {
                @Override
                public void posted(Event event, long time) {
                    throw new IllegalStateException("listener");
                }

                @Override
                public void started(Event event, long time) {
                    throw new AssertionError("listener");
                }

                @Override
                public void ended(Event event, long time) {
                    EventListenerTest.<RuntimeException>sneakyThrow(new IOException("listener"));
                }
            };
            controller.addEventListener(broken);
            var recorder = record(controller);
            new Worker().work();
            controller.eventLoop();
            assertEquals(List.of("0 posted", "0 started", "0 ended"), recorder.of("work"));
        }
    }

    @Test
    public void listenersCanBeAddedTwiceAndRemoved() throws Exception {
        try (var controller = new SimulationController()) {
            var recorder = record(controller);
            controller.addEventListener(recorder);
            new Worker().work();
            controller.eventLoop();
            assertEquals(3, recorder.calls.size());
            controller.removeEventListener(recorder);
            controller.removeEventListener(recorder);
            new Worker().work();
            controller.eventLoop();
            assertEquals(3, recorder.calls.size());
            assertThrows(NullPointerException.class, () -> controller.addEventListener(null));
        }
    }

    @Test
    public void steppingControllerCountsAndReportsFailures() throws Exception {
        try (var controller = new SteppingController()) {
            var recorder = record(controller);
            new Worker().fail();
            new Worker().work();
            assertThrows(SimulationException.class, controller::stepOne);
            assertTrue(controller.stepOne());
            assertEquals(2, controller.getTotalEvents());
            assertEquals("0 failed", recorder.of("fail").getLast());
            assertEquals("0 ended", recorder.of("work").getLast());
        }
    }

    /** What an application needs to wait for its events, whether they succeed or not */
    @Test
    public void everyEventOfARealTimeControllerFinishes() throws Exception {
        final int rounds = 200;
        final var posted = new AtomicInteger();
        final var finished = new CountDownLatch(rounds * 6);
        try (var controller = new RealTimeController("finishing")) {
            controller.addEventListener(new EventListener() {
                @Override
                public void posted(Event event, long time) {
                    posted.incrementAndGet();
                }

                @Override
                public void ended(Event event, long time) {
                    finished.countDown();
                }

                @Override
                public void failed(Event event, Throwable failure, long time) {
                    finished.countDown();
                }
            });
            var recorder = record(controller);
            controller.start();
            var worker = new Worker();
            for (int i = 0; i < rounds; i++) {
                worker.work();
                worker.fail();
                worker.nap(10);     // and two sleeps
                worker.late();
            }
            assertTrue(finished.await(30, TimeUnit.SECONDS), () -> "left: " + finished.getCount());
            assertEquals(rounds * 6, posted.get());
            assertEquals(rounds * 6, controller.getTotalEvents());
            assertEquals(List.of(), recorder.invalid);
        }
    }

    @Test
    public void theTrailAndTheEventLogAreListeners() throws Exception {
        final var log = (Logger) LoggerFactory.getLogger("EventListenerTest.trail");
        final var lines = new ListAppender<ILoggingEvent>();
        lines.start();
        log.setLevel(Level.INFO);
        log.setAdditive(false);
        log.addAppender(lines);
        try (var controller = new SimulationController()) {
            Kronos.setController(controller);
            controller.setEventLogger(log);
            new Worker().work();
            controller.eventLoop();
            assertEquals(1, lines.list.size());
            assertTrue(lines.list.getFirst().getFormattedMessage().startsWith("0 : "));
            controller.setEventLogger(null);

            lines.list.clear();
            controller.addEventListener(new EventTrail(log));
            new Worker().fail();
            assertThrows(SimulationException.class, controller::eventLoop);
            final var trail = lines.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
            assertEquals(3, trail.size(), () -> "" + trail);
            assertTrue(trail.get(0).startsWith("0 posted #1 ") && trail.get(0).endsWith(" for 0"), () -> "" + trail);
            assertTrue(trail.get(1).startsWith("0 started #1 "), () -> "" + trail);
            assertTrue(trail.get(2).endsWith(": java.lang.IllegalStateException: broken"), () -> "" + trail);
        } finally {
            log.detachAppender(lines);
        }
    }
}
