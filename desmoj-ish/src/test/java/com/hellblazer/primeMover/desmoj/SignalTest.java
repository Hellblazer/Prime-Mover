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

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class SignalTest extends ModelTest {

    @Test
    public void aSignalWakesTheFirst() throws Exception {
        var signal = new SimSignal();
        at(0, "a", signal::await);
        at(1, "b", signal::await);
        at(5, signal::signal);
        at(6, signal::signal);
        at(7, signal::signal);
        at(9, "c", signal::await);
        controller.eventLoop();
        assertEquals(List.of("a @ 5", "b @ 6", "c @ 9"), seen);
        assertEquals(0, signal.pending());
    }

    @Test
    public void signalAllWakesThoseWhoWaitNow() throws Exception {
        var signal = new SimSignal();
        signal.signalAll();
        assertEquals(0, signal.pending());
        at(0, "a", signal::await);
        at(0, "b", signal::await);
        at(5, signal::signalAll);
        at(6, "c", signal::await);
        controller.eventLoop();
        assertEquals(List.of("a @ 5", "b @ 5"), seen);
        assertEquals(1, signal.waiting());
    }

    @Test
    public void aWaitCanEnd() throws Exception {
        var signal = new SimSignal();
        ask(0, "a", () -> signal.await(5));
        ask(1, "b", () -> signal.await(50));
        at(10, signal::signal);
        controller.eventLoop();
        assertEquals(List.of("a false @ 5", "b true @ 10"), seen);
    }

    @Test
    public void aConditionPassesValues() throws Exception {
        var condition = new SimCondition<String>();
        condition.signal(null);
        condition.signal("kept");
        assertEquals(2, condition.pending());
        ask(0, "a", condition::await);
        ask(1, "b", condition::await);
        ask(2, "c", condition::await);
        ask(3, "d", condition::await);
        ask(4, "e", () -> condition.await(5));
        at(5, () -> condition.signalAll("all"));
        ask(6, "f", () -> condition.await(5));
        controller.eventLoop();
        assertEquals(List.of("a null @ 0", "b kept @ 1", "c all @ 5", "d all @ 5", "e all @ 5", "f null @ 11"), seen);
    }
}
