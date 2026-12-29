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

package com.hellblazer.primeMover.desmoj.stats;

import com.hellblazer.primeMover.controllers.SimulationController;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class StatisticsTest {

    @Test
    public void aTallyDescribesItsObservations() {
        var tally = new Tally("t");
        assertTrue(Double.isNaN(tally.mean()));
        for (var value : new double[] { 2, 4, 4, 4, 5, 5, 7, 9 }) {
            tally.add(value);
        }
        assertEquals(5, tally.mean(), 1e-12);
        assertEquals(Math.sqrt(32.0 / 7), tally.standardDeviation(), 1e-12);
        assertEquals(2, tally.min());
        assertEquals(9, tally.max());
        // Student's t for 7 degrees of freedom is 2.3646
        assertEquals(2.3646 * tally.standardDeviation() / Math.sqrt(8), tally.halfWidth(0.95), 1e-4);
        assertThrows(IllegalArgumentException.class, () -> tally.add(Double.NaN));
        tally.reset();
        assertEquals(0, tally.count());
        assertTrue(Double.isNaN(tally.max()));
        assertTrue(Double.isNaN(tally.halfWidth(0.95)));
    }

    @Test
    public void aTallyKeepsSmallDifferencesOfLargeValues() {
        var tally = new Tally("t");
        for (var value : new double[] { 4, 7, 13, 16 }) {
            tally.add(1e9 + value);
        }
        assertEquals(Math.sqrt(30), tally.standardDeviation(), 1e-6);
    }

    @Test
    public void aHistogramCountsAndRanks() {
        var histogram = new Histogram("h", 0, 100, 10);
        assertTrue(Double.isNaN(histogram.quantile(0.5)));
        for (int i = -5; i < 105; i++) {
            histogram.add(i);
        }
        assertEquals(10, histogram.cell(0));
        assertEquals(10, histogram.cell(9));
        assertEquals(5, histogram.below());
        assertEquals(5, histogram.above());
        assertEquals(-5, histogram.quantile(0));
        assertEquals(50, histogram.quantile(0.5), 1);
        assertEquals(94, histogram.quantile(0.9), 1);
        assertEquals(104, histogram.quantile(1));
        assertThrows(IndexOutOfBoundsException.class, () -> histogram.cell(10));
        histogram.reset();
        assertEquals(0, histogram.cell(0));
        assertThrows(IllegalArgumentException.class, () -> new Histogram("h", 1, 1, 10));
    }

    @Test
    public void aValueCountsForAsLongAsItHolds() {
        var controller = new SimulationController();
        var value = new TimeWeighted("v", controller, 3);
        assertEquals(3, value.mean());
        controller.setCurrentTime(10);
        value.set(1);
        controller.setCurrentTime(40);
        // 3 for 10, then 1 for 30
        assertEquals(1.5, value.mean());
        assertEquals(1.5, value.mean());
        assertEquals(3, value.max());
        value.reset();
        assertEquals(1, value.max());
        value.add(1);
        controller.setCurrentTime(50);
        assertEquals(2, value.mean());
    }

    @Test
    public void timeThatRunsBackCountsOnce() {
        var controller = new SimulationController();
        var busy = new TimeWeighted("busy", controller, 1);
        controller.setCurrentTime(10);
        busy.set(0);
        controller.setCurrentTime(1);
        busy.set(1);
        assertEquals(1, busy.mean());
        controller.setCurrentTime(11);
        busy.set(0);
        controller.setCurrentTime(22);
        assertEquals(0.5, busy.mean());
    }

    @Test
    public void aValueAtABoundIsInTheCellThatBeginsThere() {
        var histogram = new Histogram("h", 0, 1, 10);
        for (int i = 0; i <= 10; i++) {
            histogram.add(i / 10.0);
        }
        histogram.add(Math.nextDown(1.0));
        for (int i = 0; i < 9; i++) {
            assertEquals(1, histogram.cell(i), "cell " + i);
        }
        assertEquals(2, histogram.cell(9));
        assertEquals(1, histogram.above());
    }
}
