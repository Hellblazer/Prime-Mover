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

import com.hellblazer.primeMover.annotations.Blocking;
import com.hellblazer.primeMover.annotations.Entity;
import com.hellblazer.primeMover.annotations.NonEvent;
import com.hellblazer.primeMover.api.Kronos;
import com.hellblazer.primeMover.api.SynchronousQueue;
import com.hellblazer.primeMover.controllers.SimulationController;
import com.hellblazer.primeMover.controllers.SteppingController;
import com.hellblazer.primeMover.runtime.Devi;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs random models on the controllers and on a small simulator that shares no code with them, and compares each step's
 * order, time and result, and the number of events.
 * <p>
 * A model is a list of scripts. A script calls only later ones, so every model ends.
 */
@Timeout(value = 300, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
public class RandomModelsTest {
    private static final int MODELS   = 500;
    private static final int CHANNELS = 2;
    /** Models that grow beyond this are left out */
    private static final int MAX_STEPS = 3000;

    enum Kind {
        NOTHING, SLEEP, BLOCKING_SLEEP, CALL, BLOCKING_CALL, VALUE_CALL, FAILING_CALL, RUN, RUN_AT, CANCEL,
        PUT, TAKE, OFFER, POLL, TIMED_OFFER, TIMED_POLL;

        boolean callsScript() {
            return ordinal() >= CALL.ordinal() && ordinal() <= CANCEL.ordinal();
        }
    }

    /**
     * @param target the script to call, or the channel to use
     * @param time   the delay, time limit or duration
     */
    record Op(Kind kind, int target, int time) {
    }

    /** How a script is run: as a plain event, or as one that its caller waits for */
    enum Call {
        PLAIN, BLOCKING, VALUE, FAILING
    }

    private static Op[][]       scripts;
    private static List<String> log;

    private static Op[][] randomScripts(Random random) {
        var result = new Op[3 + random.nextInt(6)][];
        for (var i = 0; i < result.length; i++) {
            result[i] = new Op[1 + random.nextInt(7)];
            var later = result.length - 1 - i;
            for (var j = 0; j < result[i].length; j++) {
                var kind = Kind.values()[random.nextInt(Kind.values().length)];
                if (kind.callsScript() && later == 0) {
                    kind = Kind.BLOCKING_SLEEP;
                }
                var target = kind.callsScript() ? i + 1 + random.nextInt(later) : random.nextInt(CHANNELS);
                result[i][j] = new Op(kind, target, random.nextInt(4));
            }
        }
        return result;
    }

    private static String line(long time, String step, Object result) {
        return time + " " + step + " " + result;
    }

    @Entity
    public static class Actor {
        private final String                         id;
        private final List<SynchronousQueue<String>> channels;

        Actor(String id, List<SynchronousQueue<String>> channels) {
            this.id = id;
            this.channels = channels;
        }

        public void act(int script) {
            perform(script);
        }

        @Blocking
        public void actAndWait(int script) {
            perform(script);
        }

        public int value(int script) {
            perform(script);
            return script * 7;
        }

        public int fail(int script) {
            perform(script);
            throw new IllegalArgumentException("failed " + script);
        }

        @NonEvent
        void perform(int script) {
            for (var i = 0; i < scripts[script].length; i++) {
                var op = scripts[script][i];
                var step = id + "." + script + ":" + i;
                var callee = new Actor(step, channels);
                var target = op.target;
                var time = op.time;
                Object result = null;
                switch (op.kind) {
                    case NOTHING -> {
                    }
                    case SLEEP -> Kronos.sleep(time);
                    case BLOCKING_SLEEP -> Kronos.blockingSleep(time);
                    case CALL -> callee.act(target);
                    case BLOCKING_CALL -> callee.actAndWait(target);
                    case VALUE_CALL -> result = callee.value(target);
                    case FAILING_CALL -> {
                        try {
                            callee.fail(target);
                        } catch (IllegalArgumentException e) {
                            result = e.getMessage();
                        }
                    }
                    case RUN -> Kronos.run(() -> {
                        log.add(line(Kronos.currentTime(), step, "run"));
                        callee.act(target);
                    });
                    case RUN_AT -> Kronos.runAt(() -> {
                        log.add(line(Kronos.currentTime(), step, "runAt"));
                        callee.perform(target);
                    }, Kronos.currentTime() + time);
                    case CANCEL -> {
                        var event = Kronos.eventOf(time, () -> callee.act(target));
                        if (time % 2 == 0) {
                            result = event.cancel();
                        }
                    }
                    case PUT -> channels.get(target).put(step);
                    case TAKE -> result = channels.get(target).take();
                    case OFFER -> result = channels.get(target).offer(step);
                    case POLL -> result = channels.get(target).poll();
                    case TIMED_OFFER -> result = channels.get(target).offer(step, time);
                    case TIMED_POLL -> result = channels.get(target).poll(time);
                }
                log.add(line(Kronos.currentTime(), step, result));
            }
        }
    }

    /**
     * The simulator to compare with: a queue of actions, and the scripts as state machines without threads
     */
    private static class Reference {
        private record Action(long time, long sequence, Runnable body) {
        }

        private static class Frame {
            final int    script;
            final String id;
            final Call   call;
            final Frame  caller;
            int          next = 0;

            Frame(int script, String id, Call call, Frame caller) {
                this.script = script;
                this.id = id;
                this.call = call;
                this.caller = caller;
            }

            String step() {
                return id + "." + script + ":" + next;
            }
        }

        /**
         * A frame that waits at a channel. One that takes offers nothing.
         */
        private static class Waiter {
            final Frame  frame;
            final String offered;
            final Object resultOfOffer;
            Action       limit;

            Waiter(Frame frame, String offered, Object resultOfOffer) {
                this.frame = frame;
                this.offered = offered;
                this.resultOfOffer = resultOfOffer;
            }
        }

        final List<String>                log      = new ArrayList<>();
        int                               events   = 0;
        private final PriorityQueue<Action> queue  = new PriorityQueue<>(
        Comparator.comparingLong(Action::time).thenComparingLong(Action::sequence));
        private final List<List<Waiter>>  channels = new ArrayList<>();
        private long                      now      = 0;
        private long                      sequence = 0;

        Reference() {
            for (var i = 0; i < CHANNELS; i++) {
                channels.add(new ArrayList<>());
            }
        }

        Action post(long time, Runnable body) {
            var action = new Action(time, sequence++, () -> {
                events++;
                body.run();
            });
            queue.add(action);
            return action;
        }

        /** Post what goes on with a blocked event, which is not counted as another event */
        private void resume(Frame frame, Object result) {
            queue.add(new Action(now, sequence++, () -> finishStep(frame, result)));
        }

        /** @return false if the model is too large */
        boolean run() {
            while (!queue.isEmpty()) {
                if (log.size() > MAX_STEPS) {
                    return false;
                }
                var action = queue.remove();
                now = action.time;
                action.body.run();
            }
            return true;
        }

        void start(int script, String id, Call call, Frame caller) {
            perform(new Frame(script, id, call, caller));
        }

        private void finishStep(Frame frame, Object result) {
            log.add(line(now, frame.step(), result));
            frame.next++;
            perform(frame);
        }

        /** Go on with a script until it blocks or ends */
        private void perform(Frame frame) {
            while (frame.next < scripts[frame.script].length) {
                var op = scripts[frame.script][frame.next];
                var step = frame.step();
                var target = op.target;
                var time = op.time;
                Object result = null;
                switch (op.kind) {
                    case NOTHING -> {
                    }
                    case SLEEP -> now += time;
                    case CALL -> post(now, () -> start(target, step, Call.PLAIN, null));
                    case RUN -> post(now, () -> {
                        log.add(line(now, step, "run"));
                        post(now, () -> start(target, step, Call.PLAIN, null));
                    });
                    case RUN_AT -> post(now + time, () -> {
                        log.add(line(now, step, "runAt"));
                        start(target, step, Call.PLAIN, null);
                    });
                    case CANCEL -> {
                        var action = post(now + time, () -> start(target, step, Call.PLAIN, null));
                        if (time % 2 == 0) {
                            result = queue.remove(action);
                        }
                    }
                    case OFFER -> result = offer(target, step);
                    case POLL -> result = poll(target);
                    default -> {
                        // The rest are blocking events
                        post(now, () -> block(frame, op, step));
                        return;
                    }
                }
                log.add(line(now, step, result));
                frame.next++;
            }
            switch (frame.call) {
                case PLAIN -> {
                }
                case BLOCKING -> resume(frame.caller, null);
                case VALUE -> resume(frame.caller, frame.script * 7);
                case FAILING -> resume(frame.caller, "failed " + frame.script);
            }
        }

        private void block(Frame frame, Op op, String step) {
            switch (op.kind) {
                case BLOCKING_SLEEP -> {
                    now += op.time;
                    resume(frame, null);
                }
                case BLOCKING_CALL -> start(op.target, step, Call.BLOCKING, frame);
                case VALUE_CALL -> start(op.target, step, Call.VALUE, frame);
                case FAILING_CALL -> start(op.target, step, Call.FAILING, frame);
                case PUT -> {
                    if (offer(op.target, step)) {
                        resume(frame, null);
                    } else {
                        channels.get(op.target).add(new Waiter(frame, step, null));
                    }
                }
                case TIMED_OFFER -> {
                    if (offer(op.target, step)) {
                        resume(frame, true);
                    } else {
                        await(op, new Waiter(frame, step, true), false);
                    }
                }
                case TAKE -> {
                    var element = poll(op.target);
                    if (element != null) {
                        resume(frame, element);
                    } else {
                        channels.get(op.target).add(new Waiter(frame, null, null));
                    }
                }
                case TIMED_POLL -> {
                    var element = poll(op.target);
                    if (element != null) {
                        resume(frame, element);
                    } else {
                        await(op, new Waiter(frame, null, null), null);
                    }
                }
                default -> throw new IllegalStateException(op.toString());
            }
        }

        private void await(Op op, Waiter waiter, Object resultAtLimit) {
            if (op.time == 0) {
                resume(waiter.frame, resultAtLimit);
                return;
            }
            channels.get(op.target).add(waiter);
            waiter.limit = post(now + op.time, () -> {
                channels.get(op.target).remove(waiter);
                resume(waiter.frame, resultAtLimit);
            });
        }

        private boolean offer(int channel, String element) {
            var waiters = channels.get(channel);
            if (waiters.isEmpty() || waiters.getFirst().offered != null) {
                return false;
            }
            var taker = waiters.removeFirst();
            queue.remove(taker.limit);
            resume(taker.frame, element);
            return true;
        }

        private String poll(int channel) {
            var waiters = channels.get(channel);
            if (waiters.isEmpty() || waiters.getFirst().offered == null) {
                return null;
            }
            var giver = waiters.removeFirst();
            queue.remove(giver.limit);
            resume(giver.frame, giver.resultOfOffer);
            return giver.offered;
        }
    }

    interface Runner<C> {
        void run(C controller) throws Exception;
    }

    private static <C extends Devi> List<String> run(C controller, Runner<C> runner) throws Exception {
        try (controller) {
            log = new ArrayList<>();
            Kronos.setController(controller);
            var channels = List.of(Kronos.createChannel(String.class), Kronos.createChannel(String.class));
            new Actor("A", channels).act(0);
            new Actor("B", channels).act(1);
            new Actor("C", channels).act(0);
            runner.run(controller);
            // Closing ends the blocked events, which may log more
            return List.copyOf(log);
        }
    }

    @Test
    public void controllersAgreeWithTheReference() throws Exception {
        var compared = 0;
        for (var seed = 0; seed < MODELS; seed++) {
            scripts = randomScripts(new Random(seed));
            var reference = new Reference();
            reference.post(0, () -> reference.start(0, "A", Call.PLAIN, null));
            reference.post(0, () -> reference.start(1, "B", Call.PLAIN, null));
            reference.post(0, () -> reference.start(0, "C", Call.PLAIN, null));
            if (!reference.run()) {
                continue;
            }
            compared++;

            var loop = new SimulationController();
            assertEquals(reference.log, run(loop, SimulationController::eventLoop), "event loop, seed " + seed);
            assertEquals(reference.events, loop.getTotalEvents(), "event loop, seed " + seed);

            var stopped = new SimulationController();
            assertEquals(reference.log, run(stopped, c -> {
                for (var end = 1L; end < 400; end += 1 + end % 3) {
                    c.setEndTime(end);
                    c.eventLoop();
                }
            }), "stopped and continued, seed " + seed);
            assertEquals(reference.events, stopped.getTotalEvents(), "stopped and continued, seed " + seed);

            var stepping = new SteppingController();
            assertEquals(reference.log, run(stepping, SteppingController::step), "stepping, seed " + seed);
            assertEquals(reference.events, stepping.getTotalEvents(), "stepping, seed " + seed);

            var single = new SteppingController();
            assertEquals(reference.log, run(single, c -> {
                while (c.stepOne()) {
                }
            }), "one at a time, seed " + seed);
            assertEquals(reference.events, single.getTotalEvents(), "one at a time, seed " + seed);
        }
        assertTrue(compared > MODELS / 2, "compared only " + compared);
    }
}
