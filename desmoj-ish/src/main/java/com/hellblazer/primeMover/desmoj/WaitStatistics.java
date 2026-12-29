/**
 * Copyright (C) 2024 Hal Hildebrand. All rights reserved.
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

package com.hellblazer.primeMover.desmoj;

import com.hellblazer.primeMover.desmoj.stats.Tally;
import com.hellblazer.primeMover.desmoj.stats.TimeWeighted;
import com.hellblazer.primeMover.runtime.Devi;

import java.util.Map;

/**
 * How many callers wait, and for how long.
 */
final class WaitStatistics {
    private final Devi         controller;
    private final TimeWeighted length;
    private final Tally        waits = new Tally("wait");
    private       long         timedOut;

    WaitStatistics(Devi controller) {
        this.controller = controller;
        this.length = new TimeWeighted("length", controller, 0);
    }

    /** Count a caller that did not have to wait */
    void passed() {
        waits.add(0);
    }

    void began() {
        length.add(1);
    }

    void served(long since) {
        length.add(-1);
        waits.add(Math.max(0, controller.getCurrentTime() - since));
    }

    void gaveUp() {
        length.add(-1);
        timedOut++;
    }

    /** Neither served nor timed out */
    void failed() {
        length.add(-1);
    }

    /** How long those who were served had waited, with 0 for those who did not have to */
    Tally waits() {
        return waits;
    }

    /**
     * Add the statistics under names that begin with the prefix, or as they are if it is empty.
     */
    void report(String prefix, Map<String, Number> statistics) {
        statistics.put(named(prefix, "served"), waits.count());
        statistics.put(named(prefix, "timedOut"), timedOut);
        statistics.put(named(prefix, "waiting"), (int) length.value());
        statistics.put(named(prefix, "averageWait"), waits.mean());
        statistics.put(named(prefix, "maximumWait"), waits.max());
        statistics.put(named(prefix, "averageWaiting"), length.mean());
        statistics.put(named(prefix, "maximumWaiting"), length.max());
    }

    private static String named(String prefix, String name) {
        return prefix.isEmpty() ? name : prefix + Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    void reset() {
        waits.reset();
        length.reset();
        timedOut = 0;
    }
}
