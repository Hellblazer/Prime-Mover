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

import com.hellblazer.primeMover.api.EntityReference;
import com.hellblazer.primeMover.runtime.Kairos;
import com.hellblazer.primeMover.runtime.SimulationEnd;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class ResourceTest extends ModelTest {

    @Test
    public void theBuildTransformsIt() {
        assertInstanceOf(EntityReference.class, new Resource(1));
        assertInstanceOf(EntityReference.class, new Bin<String>());
        assertInstanceOf(EntityReference.class, new Stock(1, 0));
        assertInstanceOf(EntityReference.class, new SimSignal());
        assertInstanceOf(EntityReference.class, new SimCondition<String>());
        assertInstanceOf(EntityReference.class, new ConditionQueue());
    }

    @Test
    public void itServesInTheOrderOfTheRequests() throws Exception {
        var resource = new Resource(2);
        use(resource, 0, "all", 2, 0, 10);
        use(resource, 1, "one", 1, 0, 100);
        use(resource, 2, "two", 2, 0, 10);
        use(resource, 3, "late", 1, 0, 100);
        // There is one free, but others were first
        use(resource, 50, "later", 1, 0, 10);
        controller.eventLoop();
        assertEquals(List.of("all @ 0", "one @ 10", "two @ 110", "late @ 120", "later @ 120"), seen);
        assertEquals(0, resource.waiting());
        assertEquals(2, resource.available());
    }

    @Test
    public void aHigherPriorityGoesFirst() throws Exception {
        var resource = new Resource(1);
        use(resource, 0, "first", 1, 0, 10);
        use(resource, 1, "low", 1, -1, 10);
        use(resource, 2, "normal", 1, 0, 10);
        use(resource, 3, "high", 1, 5, 10);
        use(resource, 4, "normal too", 1, 0, 10);
        use(resource, 5, "high too", 1, 5, 10);
        controller.eventLoop();
        assertEquals(List.of("first @ 0", "high @ 10", "high too @ 20", "normal @ 30", "normal too @ 40", "low @ 50"),
                     seen);
    }

    @Test
    public void aHigherPriorityPassesOneThatWaitsForMore() throws Exception {
        var resource = new Resource(3);
        use(resource, 0, "two", 2, 0, 10);
        use(resource, 1, "all", 3, 0, 10);
        use(resource, 2, "urgent", 1, 1, 1);
        controller.eventLoop();
        assertEquals(List.of("two @ 0", "urgent @ 2", "all @ 10"), seen);
    }

    @Test
    public void aRequestCanGiveUp() throws Exception {
        var resource = new Resource(2);
        use(resource, 0, "one", 1, 0, 100);
        // This one holds up the next, until it gives up
        ask(1, "both", () -> resource.tryAcquire(2, 20));
        use(resource, 2, "next", 1, 0, 10);
        ask(3, "in time", () -> resource.tryAcquire(1, 50).count());
        controller.eventLoop();
        assertEquals(List.of("one @ 0", "both null @ 21", "next @ 21", "in time 1 @ 31"), seen);
        assertEquals(1L, resource.statistics().get("timedOut"));
        assertEquals(1, resource.available());
        // The timer of the request that was served is gone
        assertEquals(100, controller.getSimulationEnd());
    }

    @Test
    public void aTimeoutOfZeroDoesNotWait() throws Exception {
        var resource = new Resource(1);
        ask(0, "free", () -> resource.tryAcquire(1, 0).count());
        ask(1, "busy", () -> resource.tryAcquire(1, 0));
        ask(1, "now", () -> resource.tryAcquire(1));
        ask(2, "forever", () -> resource.tryAcquire(1, Long.MAX_VALUE));
        controller.eventLoop();
        assertEquals(List.of("free 1 @ 0", "now null @ 1", "busy null @ 1"), seen);
        assertEquals(1, resource.waiting());
    }

    @Test
    public void unitsAreReleasedOnce() throws Exception {
        var resource = new Resource("printer", 2);
        var other = new Resource(1);
        at(0, () -> {
            var first = resource.acquire();
            var second = resource.acquire();
            resource.release(first);
            assertThrows(IllegalStateException.class, () -> resource.release(first));
            first.close();
            assertEquals(1, resource.available());
            assertThrows(IllegalArgumentException.class, () -> other.release(second));
            second.close();
            assertTrue(second.isReleased());
            note(resource.available());
        });
        controller.eventLoop();
        assertEquals(List.of("2 @ 0"), seen);
    }

    @Test
    public void badArgumentsChangeNothing() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> new Resource(0));
        var resource = new Resource(1);
        at(0, () -> {
            assertThrows(IllegalArgumentException.class, () -> resource.acquire(0));
            assertThrows(IllegalArgumentException.class, () -> resource.acquire(2));
            assertThrows(IllegalArgumentException.class, () -> resource.tryAcquire(2));
            assertThrows(IllegalArgumentException.class, () -> resource.tryAcquire(1, -1));
            note(resource.available());
        });
        controller.eventLoop();
        assertEquals(List.of("1 @ 0"), seen);
    }

    @Test
    public void itNeedsAController() {
        Kairos.setController(null);
        assertThrows(IllegalStateException.class, () -> new Resource(1));
    }

    @Test
    public void closingTheControllerEndsThoseWaiting() throws Exception {
        var resource = new Resource(1);
        at(0, () -> {
            resource.acquire();
            assertThrows(SimulationEnd.class, resource::acquire);
            note("ended");
        });
        controller.eventLoop();
        assertEquals(List.of(), seen);
        controller.close();
        assertEquals(List.of("ended @ 0"), seen);
    }

    @Test
    public void statisticsCoverTheTimeObserved() throws Exception {
        controller.setStartTime(1000);
        var resource = new Resource(2);
        use(resource, 1000, "a", 2, 0, 50);
        use(resource, 1010, "b", 1, 0, 40);
        at(1100, () -> {
            var statistics = resource.statistics();
            // 2 units for 50, then 1 for 40, then none for 10
            assertEquals(140.0 / 200, resource.utilization(), 1e-12);
            assertEquals(2L, statistics.get("served"));
            assertEquals(20.0, statistics.get("averageWait"));
            assertEquals(40.0, statistics.get("maximumWait"));
            assertEquals(0.4, statistics.get("averageWaiting"));
            assertEquals(1.0, statistics.get("maximumWaiting"));
        });
        use(resource, 1150, "c", 1, 0, 100);
        at(1200, () -> {
            // The unit in use stays so
            resource.reset();
            assertEquals(1, resource.available());
            assertEquals(0, resource.waits().count());
        });
        controller.eventLoop();
        assertEquals(List.of("a @ 1000", "b @ 1050", "c @ 1150"), seen);
        assertEquals(2, resource.available());
        assertEquals(0.5, resource.utilization());
    }
}
