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

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class ProcessQueueTest extends ModelTest {

    @Test
    public void elementsLeaveInOrder() {
        var queue = new ProcessQueue<String>();
        assertNull(queue.dequeue());
        assertNull(queue.peek());
        for (var element : List.of("a", "b", "a", "c")) {
            queue.enqueue(element);
        }
        controller.setCurrentTime(10);
        assertTrue(queue.contains("b"));
        assertTrue(queue.remove("a"));
        assertFalse(queue.remove("x"));
        var left = new ArrayList<String>();
        queue.forEach(left::add);
        assertEquals(List.of("b", "a", "c"), left);
        assertEquals("b", queue.dequeue());
        assertEquals("a", queue.peek());
        queue.clear();
        assertTrue(queue.isEmpty());
        assertEquals(4, queue.waits().count());
        assertEquals(10.0, queue.waits().mean());
    }

    @Test
    public void statisticsCoverTheTimeObserved() {
        controller.setCurrentTime(1000);
        var queue = new ProcessQueue<String>("line");
        assertEquals(0.0, queue.length().mean());
        queue.enqueue("a");
        controller.setCurrentTime(2000);
        assertEquals(1.0, queue.length().mean());
        queue.reset();
        assertEquals(1.0, queue.length().max());
        assertEquals("a", queue.dequeue());
        controller.setCurrentTime(3000);
        assertEquals(0.0, queue.length().mean());
        assertEquals(0, queue.size());
        // The wait began before the reset
        assertEquals(1000.0, queue.waits().mean());
    }
}
