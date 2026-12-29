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

import com.hellblazer.primeMover.runtime.Kairos;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class ConditionQueueTest extends ModelTest {
    private int free;

    private void takeOne(ConditionQueue queue, long time, String name) {
        at(time, () -> {
            queue.waitUntil(() -> free > 0);
            assertTrue(free > 0);
            free--;
            note(name);
        });
    }

    @Test
    public void anEntityCanRelyOnItsCondition() throws Exception {
        var queue = new ConditionQueue();
        // The first two come at the same time as there is one
        free = 1;
        for (var name : List.of("a", "b", "c", "d")) {
            takeOne(queue, 0, name);
        }
        at(5, () -> {
            free = 2;
            queue.changed();
            queue.changed();
        });
        takeOne(queue, 5, "e");
        at(6, () -> {
            free++;
            queue.changed();
        });
        controller.eventLoop();
        assertEquals(List.of("a @ 0", "b @ 5", "c @ 5", "d @ 6"), seen);
        assertEquals(1, queue.waiting());
        assertEquals(0, free);
    }

    @Test
    public void thoseWhoseConditionIsFalseArePassedOver() throws Exception {
        var queue = new ConditionQueue("harbour");
        at(0, "three", () -> queue.waitUntil(() -> free >= 3));
        at(0, "one", () -> queue.waitUntil(() -> free >= 1));
        ask(0, "two", () -> queue.waitUntil(() -> free >= 2, 3));
        for (int i = 1; i <= 3; i++) {
            at(i * 2, () -> {
                free++;
                queue.changed();
            });
        }
        controller.eventLoop();
        assertEquals(List.of("one @ 2", "two false @ 3", "three @ 6"), seen);
        assertEquals(2L, queue.statistics().get("served"));
        assertEquals(1L, queue.statistics().get("timedOut"));
    }

    @Test
    public void aConditionThatIsTrueWhenTheTimeIsOverCounts() throws Exception {
        var queue = new ConditionQueue();
        at(10, () -> {
            free = 1;
            queue.changed();
        });
        ask(0, "a", () -> queue.waitUntil(() -> free > 0, 100));
        ask(0, "b", () -> queue.waitUntil(() -> free > 0, 10));
        ask(0, "c", () -> queue.waitUntil(() -> free > 1, 10));
        controller.eventLoop();
        assertEquals(List.of("a true @ 10", "b true @ 10", "c false @ 10"), seen);
        assertEquals(2L, queue.statistics().get("served"));
        assertEquals(1L, queue.statistics().get("timedOut"));
    }

    @Test
    public void aChangeAfterASleepDoesNotHideEarlierOnes() throws Exception {
        var queue = new ConditionQueue();
        var late = new boolean[1];
        ask(0, "a", () -> queue.waitUntil(() -> late[0], 1000));
        ask(0, "b", () -> queue.waitUntil(() -> free > 0, 50));
        at(1, () -> {
            Kairos.sleep(100);
            late[0] = true;
            queue.changed();
        });
        at(5, () -> {
            free = 1;
            queue.changed();
        });
        controller.eventLoop();
        assertTrue(seen.contains("b true @ 5"), seen.toString());
        assertEquals(2, seen.size());
    }

    @Test
    public void anEventInBetweenCanTakeWhatSomeoneWaitedFor() throws Exception {
        var queue = new ConditionQueue();
        takeOne(queue, 0, "a");
        takeOne(queue, 1, "b");
        at(10, () -> {
            free++;
            queue.changed();
        });
        // Not through the queue
        at(10, () -> free--);
        at(20, () -> {
            free++;
            queue.changed();
        });
        controller.eventLoop();
        // It keeps its place
        assertEquals(List.of("a @ 20"), seen);
        assertEquals(1, queue.waiting());
    }

    @Test
    public void whoDoesNotWaitIsNotCountedAsWaiting() throws Exception {
        var queue = new ConditionQueue();
        ask(0, "a", () -> queue.waitUntil(() -> true, 0));
        controller.eventLoop();
        assertEquals(List.of("a true @ 0"), seen);
        assertEquals(0.0, queue.statistics().get("maximumWaiting"));
        assertEquals(1L, queue.statistics().get("served"));
    }

    @Test
    public void aConditionThatFailsHoldsUpNobody() throws Exception {
        var queue = new ConditionQueue();
        var checks = new int[1];
        at(0, () -> assertThrows(IllegalStateException.class, () -> queue.waitUntil(() -> {
            // True for the queue, and fails when the waiter itself checks
            if (free > 0 && checks[0]++ > 0) {
                throw new IllegalStateException("wrong");
            }
            return free > 0;
        })));
        takeOne(queue, 1, "b");
        at(5, () -> {
            free = 1;
            queue.changed();
        });
        controller.eventLoop();
        assertEquals(List.of("b @ 5"), seen);
        assertEquals(0, queue.waiting());
        assertEquals(0, queue.statistics().get("waiting"));
    }
}
