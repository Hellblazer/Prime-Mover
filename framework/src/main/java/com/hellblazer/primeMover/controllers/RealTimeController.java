/**
 * Copyright (C) 2008 Hal Hildebrand. All rights reserved.
 *
 * This file is part of the Prime Mover Event Driven Simulation Framework.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General
 * Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any
 * later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied
 * warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU Affero General Public License for more
 * details.
 *
 * You should have received a copy of the GNU Affero General Public License along with this program.  If not, see
 * <http://www.gnu.org/licenses/>.
 */

package com.hellblazer.primeMover.controllers;

import com.hellblazer.primeMover.api.SimulationException;
import com.hellblazer.primeMover.runtime.Devi;
import com.hellblazer.primeMover.runtime.EventImpl;
import com.hellblazer.primeMover.runtime.SimulationEnd;

import java.util.ArrayDeque;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Multi-threaded real-time simulation controller that evaluates events using the wall clock
 * as the simulation time.
 * <p>
 * Thread safety model:
 * <ul>
 *   <li>Event posting can occur from any thread while the animator runs</li>
 *   <li>Uses internal locking via {@code queueLock} for event queue synchronization</li>
 *   <li>The {@code notEmpty} condition is used to signal when events are available</li>
 *   <li>Lock ordering: always acquire {@code queueLock} before accessing {@code eventQueue}</li>
 *   <li>Statistics use atomic types and ConcurrentHashMap for thread-safe access</li>
 * </ul>
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
public class RealTimeController extends Devi implements StatisticalController {
    private static final Logger log = LoggerFactory.getLogger(RealTimeController.class);

    protected final Queue<EventImpl>       eventQueue      = new PriorityQueue<>();
    protected final String                 name;
    protected final AtomicBoolean          running         = new AtomicBoolean(false);
    protected final Lock                   queueLock       = new ReentrantLock();
    protected final Condition              notEmpty        = queueLock.newCondition();
    protected final Map<String, Integer>   spectrum        = new ConcurrentHashMap<>();
    protected final AtomicInteger          totalEvents     = new AtomicInteger(0);
    protected final AtomicLong             simulationStart = new AtomicLong(0);
    protected final AtomicLong             simulationEnd   = new AtomicLong(0);
    protected volatile boolean             trackSpectrum   = false;
    protected volatile Thread              animator;
    private volatile long                  offset;
    private volatile long                  endTime         = Long.MAX_VALUE;
    /** Calls submitted while the controller is stopped. Guarded by queueLock, as are the next two. */
    private final Queue<Runnable>          waiting         = new ArrayDeque<>();
    private boolean                        accepting       = false;
    private long                           lastCallTime    = 0;

    public RealTimeController(String name) {
        this.name = name;
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public long getSimulationStart() {
        return simulationStart.get();
    }

    @Override
    public long getSimulationEnd() {
        return simulationEnd.get();
    }

    @Override
    public Map<String, Integer> getSpectrum() {
        return spectrum;
    }

    @Override
    public int getTotalEvents() {
        return totalEvents.get();
    }

    public boolean isTrackSpectrum() {
        return trackSpectrum;
    }

    public void setTrackSpectrum(boolean track) {
        this.trackSpectrum = track;
    }

    public long getEndTime() {
        return endTime;
    }

    /**
     * Set the time, in nanoseconds on this controller's clock, at which it stops by itself. Events before that time run
     * first, and later ones are dropped, as with {@link #stop()}.
     *
     * @throws IllegalArgumentException if the time is negative
     */
    public void setEndTime(long endTime) {
        if (endTime < 0) {
            throw new IllegalArgumentException("End time cannot be negative: " + endTime);
        }
        queueLock.lock();
        try {
            this.endTime = endTime;
            // The event loop may be waiting for a later time
            notEmpty.signalAll();
        } finally {
            queueLock.unlock();
        }
    }

    /**
     * Start the controller
     */
    public void start() {
        start(System.nanoTime());
    }

    /**
     * Start the controller, with the {@link System#nanoTime()} at which its clock was at zero. To carry on from an
     * earlier run, start with {@code System.nanoTime() - getCurrentTime()}.
     * <p>
     * Events posted since the last {@link #stop()} keep their times, which come from the clock of the earlier run. If
     * the clock begins again at zero, they wait until it reaches those times.
     */
    public void start(long offset) {
        // The state changes under the lock, here and in stop(), so that a racing start and stop take turns
        queueLock.lock();
        try {
            if (running.getAndSet(true)) {
                return;
            }
            this.offset = offset;
            simulationStart.set(0);
            accepting = true;
            lastCallTime = Math.max(0, advance());
            while (!waiting.isEmpty()) {
                postCall(lastCallTime, waiting.remove());
            }
            animator = Thread.ofVirtual()
                             .name("Event Animation Thread [" + name + "]")
                             .unstarted(eventLoop());
            animator.start();
        } finally {
            queueLock.unlock();
        }
    }

    /**
     * Stop the simulation. Events that are queued are dropped. An event that is running finishes, and what it posts
     * after this stays queued until the next start. Does not wait, and may be called from an event.
     */
    public void stop() {
        queueLock.lock();
        try {
            if (!running.getAndSet(false)) {
                return;
            }
            simulationEnd.set(advance());
            animator = null;
            eventQueue.clear();
            accepting = false;
            // Signal the condition to wake up the animator thread
            notEmpty.signalAll();
        } finally {
            queueLock.unlock();
        }
    }

    /**
     * Stop the simulation, if it is running, and end the events that are blocked.
     */
    @Override
    public void close() throws Exception {
        stop();
        super.close();
    }

    /**
     * Stop when an event has ended the simulation, unless the controller has been stopped already
     */
    private void end() {
        queueLock.lock();
        try {
            if (isAnimating()) {
                stop();
            }
        } finally {
            queueLock.unlock();
        }
    }

    /**
     * Drop all queued events and submitted calls, and reset the clock and the statistics.
     * <p>
     * An event that was about to start when the controller was stopped may still run just after this, and what it posts
     * is then queued.
     *
     * @throws IllegalStateException if the controller has not been stopped, or its last event is still running
     */
    @Override
    public void clear() {
        queueLock.lock();
        try {
            if (running.get() || getCurrentEvent() != null) {
                throw new IllegalStateException("Cannot clear the controller while it is running");
            }
            // Not super.clear(): the loop may have just taken an event, and must find what it is about to set up
            setCurrentTime(0);
            eventQueue.clear();
            waiting.clear();
            spectrum.clear();
            totalEvents.set(0);
            simulationStart.set(0);
            simulationEnd.set(0);
        } finally {
            queueLock.unlock();
        }
    }

    /**
     * @return false once the controller is stopped, also if it has since been started again with another thread
     */
    private boolean isAnimating() {
        return running.get() && animator == Thread.currentThread();
    }

    private boolean isAtEnd() {
        return advance() >= endTime;
    }

    protected long advance() {
        return System.nanoTime() - offset;
    }

    /**
     * The event loop of the simulation controller.
     * <p>
     * Uses condition-based waiting for thread-safe queue access:
     * <ul>
     *   <li>Waits on {@code notEmpty} condition when queue is empty</li>
     *   <li>All queue operations are performed under {@code queueLock}</li>
     *   <li>Uses {@code awaitNanos} for timed waiting until next event</li>
     * </ul>
     */
    protected Runnable eventLoop() {
        return () -> {
            EventImpl event = null;
            boolean eventFired;
            while (isAnimating()) {
                queueLock.lock();
                try {
                    // Wait for queue to become non-empty
                    while (eventQueue.isEmpty() && isAnimating() && !isAtEnd()) {
                        try {
                            if (endTime == Long.MAX_VALUE) {
                                notEmpty.await();
                            } else {
                                notEmpty.awaitNanos(endTime - advance());
                            }
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            end();
                            return;
                        }
                    }
                    if (!isAnimating()) {
                        return;
                    }
                    event = eventQueue.peek();
                    if (event != null && event.isCancelled()) {
                        eventQueue.poll();
                        continue;
                    }
                    // Read the clock once: it may pass the end time at any moment
                    final var currentTime = advance();
                    final var end = endTime;
                    final var beforeEnd = event != null && event.getTime() < end;
                    if (currentTime >= end && !beforeEnd) {
                        stop();
                        return;
                    }
                    if (event == null) {
                        // The end time has just been moved
                        continue;
                    }
                    eventFired = beforeEnd && event.getTime() <= currentTime;
                    if (eventFired) {
                        eventQueue.poll();
                    }
                } finally {
                    queueLock.unlock();
                }

                if (eventFired) {
                    try {
                        evaluate(event);
                        if (!event.isCancelled()) {
                            recordEvent(event);
                        }
                    } catch (SimulationEnd e) {
                        end();
                    } catch (SimulationException e) {
                        log.error("[RealTimeController] Event evaluation failed at time {}: {}",
                                 event.getTime(), event.getSignature(), e.getCause());
                    }
                } else {
                    // Wait outside the lock until the next event time
                    queueLock.lock();
                    try {
                        // Re-check if a new earlier event was added
                        var head = eventQueue.peek();
                        if (head != null && head == event) {
                            try {
                                notEmpty.awaitNanos(Math.min(event.getTime(), endTime) - advance());
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                end();
                                return;
                            }
                        }
                    } finally {
                        queueLock.unlock();
                    }
                }
            }
        };
    }

    /**
     * Hand this controller a call from any thread. It runs as an event, timed at the moment it was submitted, and event
     * methods that it invokes are posted to this controller.
     * <p>
     * Calls from one thread run in the order they were submitted. A call never runs at an earlier time than the event
     * before it. A call submitted while the controller is stopped waits for the next start, and runs as soon as the
     * clock begins. {@link #stop()} and {@link #clear()} drop calls that have not run.
     *
     * @param call the call to run in the simulation
     */
    public void submit(Runnable call) {
        Objects.requireNonNull(call, "call cannot be null");
        queueLock.lock();
        try {
            // Read the clock under the lock: every event already taken from the queue is then no later than this
            if (accepting) {
                lastCallTime = Math.max(lastCallTime, advance());
                postCall(lastCallTime, call);
            } else {
                waiting.add(call);
            }
        } finally {
            queueLock.unlock();
        }
    }

    @Override
    protected void recordEvent(EventImpl event) {
        if (event.isResumption()) {
            return;
        }
        totalEvents.incrementAndGet();
        if (trackSpectrum) {
            spectrum.merge(event.getSignature(), 1, Integer::sum);
        }
    }

    @Override
    public void post(EventImpl event) {
        queueLock.lock();
        try {
            enqueue(eventQueue, event);
            // Signal if this event is now at the head (earliest) or queue was empty
            if (eventQueue.peek() == event) {
                notEmpty.signal();
            }
        } finally {
            queueLock.unlock();
        }
    }
}
