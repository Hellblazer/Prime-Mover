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

package com.hellblazer.primeMover.runtime;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.hellblazer.primeMover.api.EntityReference;
import com.hellblazer.primeMover.api.SimulationException;
import com.hellblazer.primeMover.runtime.Devi.EventSource;

/**
 * Runs the events of one controller, one at a time.
 * <p>
 * One virtual thread at a time <em>has the loop</em>: it takes the next event and runs it, over and over. Most events
 * never block, so a run needs no thread but that one. When an event blocks, its thread has to keep the event's stack,
 * so it passes the loop on before it parks: to the blocked event that is next, if that is what comes next, or else to
 * a spare thread. The thread of a resumed event has the loop from then on, and the one that resumed it becomes a spare.
 * <p>
 * Only the thread that has the loop touches the loop's state, and passing the loop on is a volatile write that the next
 * thread reads, so that state needs no lock. After it has passed the loop on, a thread must not touch it.
 * <p>
 * The thread that starts a run only waits for it to end, because an event may stay blocked when the run is over.
 */
final class EventLoop {
    private static final Logger             logger        = LoggerFactory.getLogger(Devi.class);
    /** What the current thread runs events for, if it does. Not a scoped value: see {@link EventCapture} */
    private static final ThreadLocal<EventScope> SCOPE    = new ThreadLocal<>();
    /** How long {@link #close()}, and a run whose thread is interrupted, wait for events to finish */
    private static final Duration           CLOSE_TIMEOUT = Duration.ofSeconds(5);
    /** How many idle threads a run keeps, for events that block */
    private static final int                MAX_SPARES    = 4;
    /** How long events run before the thread lets other virtual threads have its CPU */
    private static final long               SLICE_NANOS   = 5_000_000;
    /** How many events there are between two looks at the clock, if they are short */
    private static final int                MAX_UNCHECKED = 64;

    private final Devi                      devi;
    private final ExecutorService           executor      = Executors.newVirtualThreadPerTaskExecutor();
    /** The events that are blocked or were ended by {@link #close()}, in the order that they blocked */
    private final Map<Thread, Continuation> blocked       = Collections.synchronizedMap(new LinkedHashMap<>());
    /** Held by a run, from its start until its last event has finished or blocked */
    private final Semaphore                 turn          = new Semaphore(1);
    private final ArrayDeque<Spare>         spares        = new ArrayDeque<>(MAX_SPARES);
    private volatile Run                    run;
    private volatile boolean                closed;
    // For share(), used by the thread that has the loop
    private long                            sliceStart    = System.nanoTime();
    private long                            lastLook      = sliceStart;
    private int                             toLook        = 1;
    private int                             unchecked     = 1;

    EventLoop(Devi devi) {
        this.devi = devi;
    }

    /**
     * @return true if an event of the controller runs on this thread, or waits for this thread because it is running or
     *         closing another controller
     */
    static boolean isCalledFromEvent(Devi controller) {
        final var scope = SCOPE.get();
        return scope != null && scope.isWithin(controller);
    }

    /**
     * @return true if the thread that started the run is interrupted, or if there is no run, the current thread
     */
    boolean isInterrupted() {
        final var current = run;
        return current != null && SCOPE.get() == current.scope ? current.interrupted
                                                               : Thread.currentThread().isInterrupted();
    }

    /**
     * Run the events of the source until it has no more. If this thread is interrupted, the run ends before its next
     * event. If the event that is running does not finish in time, the controller is closed, because events run one at a
     * time.
     */
    void run(EventSource source) throws SimulationException {
        takeTurn();
        final var thread = Thread.currentThread();
        final var outer = SCOPE.get();
        final var current = new Run(source, new EventScope(devi, false), thread);
        current.scope.addWaiting(outer);
        current.interrupted = thread.isInterrupted();
        run = current;
        final var first = take(current, false);
        if (first != null) {
            hand(first);
        }
        try {
            await(current);
        } finally {
            current.scope.removeWaiting(outer);
        }
        final var failure = current.failure;
        if (failure == null) {
            return;
        }
        if (current.wrapped) {
            // It was made on a thread of the loop, whose stack says nothing about who started the run
            failure.setStackTrace(new Throwable().getStackTrace());
        }
        switch (failure) {
            case SimulationException e -> throw e;
            case RuntimeException e -> throw e;
            case Error e -> throw e;
            default -> throw new SimulationException("[Devi] The event loop failed", failure);
        }
    }

    private void takeTurn() throws SimulationException {
        if (turn.tryAcquire()) {
            return;
        }
        if (closed) {
            throw new SimulationEnd("The controller was closed");
        }
        if (isCalledFromEvent(devi)) {
            throw new IllegalStateException("[Devi] An event cannot run the controller that runs it: " + devi.getName());
        }
        try {
            turn.acquire();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SimulationException("[Devi] Interrupted while waiting for another run to end", e);
        }
    }

    private void await(Run current) throws SimulationException {
        var interrupted = false;
        var deadline = 0L;
        try {
            while (!current.done) {
                if (interrupted) {
                    final var left = deadline - System.nanoTime();
                    if (left <= 0) {
                        giveUp(current);
                        return;
                    }
                    LockSupport.parkNanos(this, left);
                } else {
                    LockSupport.park(this);
                }
                if (Thread.currentThread().isInterrupted()) {
                    // Set this first: once the interrupt is cleared, no other event starts
                    current.interrupted = true;
                    Thread.interrupted();
                    if (!interrupted) {
                        interrupted = true;
                        deadline = System.nanoTime() + CLOSE_TIMEOUT.toNanos();
                        current.source.wake();
                    }
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void giveUp(Run current) throws SimulationException {
        closed = true;
        executor.shutdown();
        final var event = devi.currentEvent;
        // From here on the event's own thread ends the run. Making the message calls the entity, which may take a while.
        current.givenUp = true;
        throw new SimulationException("[Devi] Interrupted, and the controller was closed because this event is " +
                                      "still running: " + (event == null ? "<unknown>" : event.getSignature()));
    }

    /**
     * Take the next event to run. The caller must have the loop, or be starting a run.
     *
     * @param wait true to wait until an event is due
     * @return the event, or null if this thread no longer has the loop: the run is over, or another thread waits
     */
    private EventImpl take(Run current, boolean wait) {
        final var source = current.source;
        try {
            while (true) {
                share(wait);
                if (current.interrupted && source.endsWhenInterrupted()) {
                    throw devi.interruptedBeforeNext();
                }
                final var next = source.next();
                if (next == null) {
                    if (source.waits() && !wait) {
                        hand(null);
                        return null;
                    }
                    if (!source.waits() || !source.await()) {
                        finish(current, null);
                        return null;
                    }
                    sliceStart = lastLook = System.nanoTime();
                    continue;
                }
                if (!next.start()) {
                    continue;
                }
                final var continuation = next.getContinuation();
                if (continuation != null && !continuation.claim()) {
                    if (continuation.isAbandoned()) {
                        throw new SimulationEnd("The controller was closed");
                    }
                    logger.warn("[Devi] An event that was interrupted while it was blocked cannot resume: {}", next);
                    continue;
                }
                devi.currentTime = next.getTime();
                devi.caller = next.getCaller();
                devi.currentEvent = next;
                if (continuation == null && closed) {
                    throw new SimulationEnd("The controller was closed");
                }
                if (continuation != null) {
                    devi.reporter.resumed(next);
                }
                return next;
            }
        } catch (Throwable e) {
            finish(current, e);
            return null;
        }
    }

    /**
     * A virtual thread keeps its CPU until it parks, and events that do not block never do. So park for a moment now and
     * then, or simulations could keep all other virtual threads from running, also one that wants to stop them.
     * {@link Thread#yield()} is not enough: it can go on with the same thread.
     *
     * @param clear true if an interrupt now is a leftover, false if it may be for the event that is about to park
     */
    private void share(boolean clear) {
        if (--toLook > 0) {
            return;
        }
        final var now = System.nanoTime();
        // Look before every event if they take long
        unchecked = now - lastLook > SLICE_NANOS / 8 ? 1 : Math.min(MAX_UNCHECKED, 2 * unchecked);
        toLook = unchecked;
        lastLook = now;
        if (now - sliceStart < SLICE_NANOS) {
            return;
        }
        if (Thread.currentThread().isVirtual()) {
            LockSupport.parkNanos(this, 1);
            if (clear) {
                Thread.interrupted();
            }
        }
        sliceStart = lastLook = System.nanoTime();
    }

    /**
     * Give the loop to the thread of the blocked event, or for a new event, to a spare thread.
     *
     * @param next the event to run next, or null to let the other thread wait for it
     */
    private void hand(EventImpl next) {
        if (next != null && next.isContinuation()) {
            next.proceed();
            return;
        }
        final var spare = spares.pollLast();
        if (spare != null) {
            spare.give(next, false);
            return;
        }
        try {
            executor.execute(() -> lead(next));
        } catch (RejectedExecutionException e) {
            finish(run, new SimulationEnd("The controller was closed", e));
        }
    }

    /** What a thread of the loop does: run events, until the run is over or the thread is not needed */
    private void lead(EventImpl first) {
        Thread.currentThread().setContextClassLoader(run.loader);
        SCOPE.set(run.scope);
        Framework.setController(devi);
        var next = first;
        while (true) {
            if (next == null) {
                next = take(run, true);
                if (next == null) {
                    return;
                }
            }
            if (next.isContinuation()) {
                if (spares.size() >= MAX_SPARES) {
                    next.proceed();
                    return;
                }
                final var spare = new Spare();
                spares.addLast(spare);
                next.proceed();
                if (!spare.await()) {
                    return;
                }
                SCOPE.set(run.scope);
                next = spare.next;
            } else {
                if (!perform(next)) {
                    return;
                }
                next = null;
            }
        }
    }

    /**
     * Run an event to its end. It may block on the way, and go on in a later run.
     *
     * @return true if this thread still has the loop
     */
    private boolean perform(EventImpl event) {
        Object result = null;
        Throwable failure = null;
        try {
            result = invoke(event);
        } catch (Throwable e) {
            failure = e;
        }
        // The next event on this thread must not see what this one left behind
        Thread.interrupted();
        if (SCOPE.get().apart) {
            blocked.remove(Thread.currentThread());
            if (failure == null) {
                devi.reporter.ended(event);
            } else {
                if (!(failure instanceof SimulationEnd)) {
                    logger.warn("[Devi] Event failed after it was ended while blocked: {}", event.getSignature(),
                                failure);
                }
                devi.reporter.failed(event, failure);
            }
            return false;
        }
        Framework.setController(devi);
        if (Thread.currentThread().getContextClassLoader() != run.loader) {
            Thread.currentThread().setContextClassLoader(run.loader);
        }
        return settle(run, result, failure);
    }

    private Object invoke(EventImpl event) throws Throwable {
        devi.reporter.started(event);
        return event.invoke();
    }

    /**
     * Deal with what the current event returned or threw.
     *
     * @return true if this thread still has the loop
     */
    private boolean settle(Run current, Object result, Throwable failure) {
        final var event = devi.currentEvent;
        if (current.givenUp) {
            logger.warn("[Devi] The controller stopped waiting for: {}", event.getSignature(), failure);
            devi.statistics.count(event);
            devi.reporter.finished(event, failure);
            finish(current, null);
            return false;
        }
        try {
            final var caller = devi.caller;
            final var ends = failure instanceof SimulationEnd;
            if (caller != null && !ends) {
                // The caller is blocked on this event, so a failure is the caller's to handle
                devi.post(caller.resume(devi.currentTime, result, failure));
            }
            devi.currentEvent = null;
            devi.caller = null;
            final var leaves = failure != null && (caller == null || ends);
            if (leaves) {
                devi.statistics.count(event);
            } else {
                devi.recordEvent(event);
            }
            if (failure != null && failure == current.refused) {
                // It did not end the simulation: it wanted to block, after the controller was closed
                devi.reporter.failed(event, failure);
            } else {
                devi.reporter.finished(event, failure);
            }
            if (!leaves) {
                current.source.ran(event);
                return true;
            }
            if (ends) {
                logger.info("[Devi] Simulation ended at time {}", devi.currentTime);
            } else if (!(failure instanceof SimulationException)) {
                final var entity = event.getReference();
                failure = new SimulationException(
                "[Devi] Event evaluation failed for entity " +
                (entity == null ? "unknown" : entity.getClass().getSimpleName()) + " at time " + devi.currentTime +
                ": " + event.getSignature(), failure);
                current.wrapped = true;
            }
            if (current.source.failed(event, failure)) {
                current.wrapped = false;
                return true;
            }
            finish(current, failure);
        } catch (Throwable e) {
            current.wrapped = false;
            finish(current, e);
        }
        return false;
    }

    /** End the run, and release its threads. The thread that calls this no longer has the loop. */
    private void finish(Run current, Throwable failure) {
        devi.currentEvent = null;
        devi.caller = null;
        for (var spare = spares.pollLast(); spare != null; spare = spares.pollLast()) {
            spare.give(null, true);
        }
        run = null;
        current.failure = failure;
        turn.release();
        current.done = true;
        LockSupport.unpark(current.thread);
    }

    /**
     * Post an event and block the current one until it has finished.
     *
     * @return the result of the event
     * @throws Throwable what the event threw, or a {@link SimulationEnd} if the controller is closed
     */
    Object block(EntityReference entity, int event, Object... arguments) throws Throwable {
        final var scope = SCOPE.get();
        if (scope != null && scope.apart && scope.controller == devi) {
            throw new SimulationEnd("The controller was closed");
        }
        final var began = run;
        final var current = devi.currentEvent;
        if (began == null || scope != began.scope || current == null) {
            throw new IllegalStateException(
            "[Devi] A blocking call can only be made from an event, and none is running on this thread: " +
            entity.__signatureFor(event) + ". Post an event that makes the call");
        }
        final var thread = Thread.currentThread();
        final var time = devi.currentTime;
        final var continuing = current.clone(time);
        final var blocking = devi.createEvent(time, entity, event, arguments);
        final var continuation = new Continuation();
        blocked.put(thread, continuation);
        if (closed) {
            blocked.remove(thread);
            began.refused = new SimulationEnd("The controller was closed");
            throw began.refused;
        }
        // An interrupt left over from before would keep the thread from parking, so put it back afterwards
        final var interrupted = Thread.interrupted();
        final var bound = Framework.getCurrentController();
        continuing.setContinuation(continuation);
        continuing.setCaller(devi.caller);
        blocking.setCaller(continuing);
        try {
            passOn(began, current, blocking);
            return continuation.park();
        } finally {
            final var ending = continuation.ending();
            if (ending != null) {
                // Stays in the map until it has ended, for whoever closes the controller
                SCOPE.set(ending);
            } else {
                blocked.remove(thread);
                SCOPE.set(continuation.isInterrupted() ? new EventScope(devi, true) : run.scope);
            }
            Framework.setController(bound);
            if (interrupted) {
                thread.interrupt();
            }
        }
    }

    /**
     * Pass the loop on, as the current event blocks. If a blocked event is next, its thread gets the loop, which costs one
     * switch between threads and not two. A sleep never blocks, so this thread runs those itself.
     */
    private void passOn(Run current, EventImpl event, EventImpl blocking) {
        try {
            devi.post(blocking);
            devi.currentEvent = null;
            devi.caller = null;
            devi.recordEvent(event);
            devi.reporter.blocked(event, blocking);
            current.source.ran(event);
        } catch (Throwable e) {
            finish(current, e);
            return;
        }
        Framework.setController(devi);
        var next = take(current, false);
        while (next != null && next.isSleep()) {
            Throwable failure = null;
            try {
                invoke(next);
            } catch (Throwable e) {
                failure = e;
            }
            if (!settle(current, null, failure)) {
                return;
            }
            next = take(current, false);
        }
        if (next != null) {
            hand(next);
        }
    }

    void close() {
        closed = true;
        final Map<Thread, Continuation> toEnd;
        synchronized (blocked) {
            toEnd = new LinkedHashMap<>(blocked);
        }
        final var deadline = System.nanoTime() + CLOSE_TIMEOUT.toNanos();
        final var closer = SCOPE.get();
        final var self = Thread.currentThread();
        var allEnded = true;
        for (var entry : toEnd.entrySet()) {
            final var thread = entry.getKey();
            final var continuation = entry.getValue();
            final var already = continuation.ending();
            if (thread == self) {
                if (already == null) {
                    // It is about to park, and ends when it does. This is called by a listener.
                    continuation.abandon(devi, null);
                }
                continue;
            }
            if (already != null && closer != null && closer.isAwaitedBy(already)) {
                // It waits for this thread
                continue;
            }
            final var waits = !self.isInterrupted();
            // One that has just been resumed is running, and ends as soon as it blocks again
            final var ending = continuation.abandon(devi, waits ? closer : null);
            if (ending == null) {
                continue;
            }
            if (!waits) {
                allEnded = false;
                continue;
            }
            try {
                if (!thread.join(Duration.ofNanos(Math.max(1, deadline - System.nanoTime())))) {
                    logger.warn("[Devi] An event did not end when the controller was closed: {}", thread);
                    allEnded = false;
                }
            } catch (InterruptedException e) {
                self.interrupt();
                allEnded = false;
            } finally {
                ending.removeWaiting(closer);
            }
        }
        executor.shutdown();
        if (allEnded && !isCalledFromEvent(devi)) {
            // The running event may be waiting for this thread, so do not wait for ever
            final var left = Math.max(1, deadline - System.nanoTime());
            try {
                if (!executor.awaitTermination(left, TimeUnit.NANOSECONDS)) {
                    logger.warn("[Devi] An event is still running after the controller was closed: {}",
                                devi.currentEvent);
                }
            } catch (InterruptedException e) {
                self.interrupt();
            }
        }
    }

    /** One call of the loop, by the thread that waits for it to end */
    private static final class Run {
        private final EventSource source;
        private final EventScope  scope;
        private final Thread      thread;
        private final ClassLoader loader;
        /** True once the waiting thread has been interrupted: the run ends before its next event */
        private volatile boolean  interrupted;
        /** True once the waiting thread has left, because an event did not finish */
        private volatile boolean  givenUp;
        /** Why the run ended early, or null. Read after done. */
        private Throwable         failure;
        /** What the last event got that tried to block after the controller was closed */
        private SimulationEnd     refused;
        /** True if the failure is an exception that this class made for what an event threw */
        private boolean           wrapped;
        private volatile boolean  done;

        private Run(EventSource source, EventScope scope, Thread thread) {
            this.source = source;
            this.scope = scope;
            this.thread = thread;
            this.loader = thread.getContextClassLoader();
        }
    }

    /** An idle thread of the loop */
    private static final class Spare {
        private final Thread     thread = Thread.currentThread();
        private EventImpl        next;
        private boolean          over;
        private volatile boolean given;

        private void give(EventImpl next, boolean over) {
            this.next = next;
            this.over = over;
            given = true;
            LockSupport.unpark(thread);
        }

        /**
         * @return true if this thread has the loop again, with {@link #next} to run
         */
        private boolean await() {
            while (!given) {
                LockSupport.park(this);
                // Meant for an event that this thread ran before
                Thread.interrupted();
            }
            return !over;
        }
    }
}
