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
 * warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more
 * details.
 *
 * You should have received a copy of the GNU Affero General Public License along with this program. If not, see
 * <http://www.gnu.org/licenses/>.
 */

package com.hellblazer.primeMover.runtime;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * What a controller counts and times. Any thread may read this while events run.
 */
final class EventStatistics {
    private final    AtomicLong        totalEvents = new AtomicLong();
    private final    Map<String, Long> spectrum    = new ConcurrentHashMap<>();
    private volatile boolean           trackSpectrum;
    private volatile long              start;
    private volatile long              end;

    /**
     * Count an event that has run, unless it only resumed one that was blocked
     */
    void count(EventImpl event) {
        if (event.isResumption()) {
            return;
        }
        totalEvents.incrementAndGet();
        if (trackSpectrum) {
            spectrum.merge(event.getSignature(), 1L, Long::sum);
        }
    }

    /**
     * Set the event count and the end to zero, and empty the spectrum
     */
    void reset() {
        totalEvents.set(0);
        spectrum.clear();
        end = 0;
    }

    long getTotalEvents() {
        return totalEvents.get();
    }

    /**
     * @return how often each event ran, by signature. This is the map itself, not a copy.
     */
    Map<String, Long> getSpectrum() {
        return spectrum;
    }

    boolean isTrackSpectrum() {
        return trackSpectrum;
    }

    void setTrackSpectrum(boolean track) {
        trackSpectrum = track;
    }

    long getStart() {
        return start;
    }

    void setStart(long start) {
        this.start = start;
    }

    long getEnd() {
        return end;
    }

    void setEnd(long end) {
        this.end = end;
    }
}
