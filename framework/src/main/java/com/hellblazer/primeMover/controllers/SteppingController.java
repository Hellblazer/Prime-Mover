/**
 * Copyright (C) 2008 Hal Hildebrand. All rights reserved.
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

package com.hellblazer.primeMover.controllers;

import java.util.HashMap;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Queue;

import com.hellblazer.primeMover.api.SimulationException;
import com.hellblazer.primeMover.runtime.Devi;
import com.hellblazer.primeMover.runtime.EventImpl;
import com.hellblazer.primeMover.runtime.Framework;
import com.hellblazer.primeMover.runtime.Kairos;
import com.hellblazer.primeMover.runtime.SimulationEnd;

/**
 * Single-threaded simulation controller that allows stepping through events
 * one at a time for debugging and testing.
 * <p>
 * Thread safety model:
 * <ul>
 *   <li>Not thread-safe - designed for single-threaded use</li>
 *   <li>The {@link #step()} method processes events sequentially</li>
 *   <li>Event posting via {@link #post(EventImpl)} is not thread-safe</li>
 * </ul>
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
public class SteppingController extends Devi implements StatisticalController {
    protected Queue<EventImpl> eventQueue;
    private   long             endTime = Long.MAX_VALUE;
    private   boolean          started = false;

    public SteppingController() {
        this(new PriorityQueue<>());
    }

    public SteppingController(Queue<EventImpl> eventQueue) {
        this.eventQueue = eventQueue;
        this.name = "Stepping Controller";
    }

    @Override
    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    @Override
    public long getSimulationStart() {
        return simulationStart;
    }

    @Override
    public long getSimulationEnd() {
        return simulationEnd;
    }

    @Override
    public Map<String, Integer> getSpectrum() {
        return spectrum;
    }

    @Override
    public int getTotalEvents() {
        return totalEvents;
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
     * Set the time at which stepping ends. Events at or after it stay queued.
     *
     * @throws IllegalArgumentException if the time is negative
     */
    public void setEndTime(long endTime) {
        if (endTime < 0) {
            throw new IllegalArgumentException("End time cannot be negative: " + endTime);
        }
        this.endTime = endTime;
    }

    private void begin() {
        if (getCurrentTime() < 0) {
            setCurrentTime(0);
        }
        if (!started) {
            simulationStart = getCurrentTime();
            started = true;
        }
    }

    /**
     * Process the queued events, until there are none before the end time or one of them ends the simulation.
     *
     * @throws SimulationException if an event fails, or the current thread is interrupted. The events that have not run stay
     *                             queued.
     */
    public boolean step() throws SimulationException {
        begin();
        Devi current = Framework.queryController();
        try {
            Kairos.setController(this);
            while (hasMoreEvents()) {
                requireNotInterrupted();
                var event = eventQueue.remove();
                evaluate(event);
                if (!event.isCancelled()) {
                    recordEvent(event);
                }
            }
        } catch (SimulationEnd e) {
            // An event ended the simulation
        } finally {
            simulationEnd = getCurrentTime();
            Kairos.setController(current);
        }
        return true;
    }

    /**
     * Process a single event from the queue. Useful for debugging and stepping
     * through simulations one event at a time.
     *
     * @return true if an event was processed, false if there was none before the end time
     * @throws SimulationException if an error occurs during event processing, or the current thread is interrupted
     */
    public boolean stepOne() throws SimulationException {
        begin();
        Devi current = Framework.queryController();
        try {
            Kairos.setController(this);
            while (hasMoreEvents()) {
                requireNotInterrupted();
                var event = eventQueue.remove();
                evaluate(event);
                if (event.isCancelled()) {
                    // Cancelled before it could start, maybe just now by another thread
                    continue;
                }
                recordEvent(event);
                simulationEnd = getCurrentTime();
                return true;
            }
            return false;
        } catch (SimulationEnd e) {
            simulationEnd = getCurrentTime();
            return true;
        } finally {
            Kairos.setController(current);
        }
    }

    /**
     * Check if there are pending events in the queue, before the end time.
     *
     * @return true if there are events waiting to be processed
     */
    public boolean hasMoreEvents() {
        final var next = peekNextEvent();
        return next != null && next.getTime() < endTime;
    }

    /**
     * Peek at the next event without removing it from the queue. Cancelled events are dropped.
     *
     * @return the next event, or null if the queue is empty
     */
    public EventImpl peekNextEvent() {
        return peekPending(eventQueue);
    }

    /**
     * Drop all queued events, and reset the clock and the statistics.
     */
    @Override
    public void clear() {
        super.clear();
        eventQueue.clear();
        spectrum.clear();
        totalEvents = 0;
        simulationStart = 0;
        simulationEnd = 0;
        started = false;
    }

    /**
     * The same as {@link #clear()}.
     */
    public void reset() {
        clear();
    }

    @Override
    public void post(EventImpl event) {
        requireNotPast(event);
        enqueue(eventQueue, event);
    }
}
