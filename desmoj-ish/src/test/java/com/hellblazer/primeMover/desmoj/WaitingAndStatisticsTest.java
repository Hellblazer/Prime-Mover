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

import com.hellblazer.primeMover.controllers.SimulationController;
import com.hellblazer.primeMover.runtime.Kairos;
import com.hellblazer.primeMover.runtime.SimulationEnd;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Who is served, and when, if calls meet at the same time or wait for each other, and what the statistics then say.
 */
public class WaitingAndStatisticsTest {
    private final List<Object>   seen = new ArrayList<>();
    private SimulationController controller;

    @BeforeEach
    public void before() {
        controller = new SimulationController();
        Kairos.setController(controller);
    }

    @AfterEach
    public void after() throws Exception {
        Kairos.setController(null);
        controller.close();
    }

    /** Run the call as an event at the given time, and note what it returned and when. */
    private void at(long time, String name, Supplier<Object> call) {
        Kairos.runAt(() -> {
            final var result = call.get();
            seen.add(name + (result == null ? "" : " " + result) + " @ " + Kairos.queryController().getCurrentTime());
        }, time);
    }

    private void use(Resource resource, long time, String name, int count, long duration) {
        Kairos.runAt(() -> {
            final var token = resource.acquire(count);
            seen.add(name + " @ " + controller.getCurrentTime());
            Kairos.blockingSleep(duration);
            resource.release(token);
        }, time);
    }

    private void put(Bin<String> bin, long time, String item) {
        at(time, "put " + item, () -> {
            bin.put(item);
            return null;
        });
    }

    private void deposit(Stock stock, long time, int quantity) {
        at(time, "deposit " + quantity, () -> {
            stock.deposit(quantity);
            return null;
        });
    }

    @Test
    public void aBinServesATakeAndAPutAtTheSameTime() throws Exception {
        var bin = new Bin.entity<String>(controller, 1);
        at(0, "take", bin::take);
        put(bin, 0, "a");
        put(bin, 1, "b");
        put(bin, 1, "c");
        put(bin, 1, "d");
        at(1, "take", bin::take);
        at(2, "take", bin::take);
        at(3, "take", bin::take);
        controller.eventLoop();
        assertEquals(8, seen.size(), seen::toString);
        assertEquals(List.of("take a @ 0", "take b @ 1", "take c @ 2", "take d @ 3"),
                     seen.stream().filter(s -> s.toString().startsWith("take")).toList());
        assertTrue(bin.isEmpty());
    }

    @Test
    public void nobodyIsLeftWaitingForWhatIsThere() throws Exception {
        for (int seed = 0; seed < 300; seed++) {
            before();
            seen.clear();
            var random = new Random(seed);
            var bin = new Bin.entity<String>(controller, 1 + random.nextInt(2));
            var stock = new Stock.entity(controller, 10, random.nextInt(11));
            var level = stock.level();
            var resource = new Resource.entity(controller, 3);
            for (int i = 0; i < 6; i++) {
                put(bin, random.nextInt(3), "" + i);
                at(random.nextInt(3), "take", bin::take);
                deposit(stock, random.nextInt(3), 5);
                at(random.nextInt(3), "withdraw", () -> stock.withdraw(5));
                use(resource, random.nextInt(3), "use", 1 + random.nextInt(3), random.nextInt(3));
            }
            controller.eventLoop();
            assertEquals(30, seen.size(), "seed " + seed + ": " + seen);
            assertTrue(bin.isEmpty());
            assertEquals(level, stock.level());
            assertEquals(3, resource.available());
            assertEquals(0, resource.statistics().getCurrentInUse());
            controller.close();
        }
    }

    @Test
    public void aStockPassesOverWhatDoesNotFit() throws Exception {
        var stock = new Stock.entity(controller, 10, 5);
        at(0, "withdraw", () -> stock.withdraw(8));
        deposit(stock, 1, 6);
        at(2, "withdraw", () -> stock.withdraw(2));
        controller.eventLoop();
        assertEquals(List.of("deposit 6 @ 2", "withdraw 2 @ 2", "withdraw 8 @ 2"),
                     seen.stream().map(Object::toString).sorted().toList());
        assertEquals(1, stock.level());
    }

    @Test
    public void aResourceServesInTheOrderOfTheRequests() throws Exception {
        var resource = new Resource.entity(controller, 2);
        use(resource, 0, "all", 2, 10);
        use(resource, 1, "one", 1, 100);
        use(resource, 2, "two", 2, 10);
        use(resource, 3, "late", 1, 100);
        // There is one free, but others were first
        use(resource, 50, "later", 1, 10);
        controller.eventLoop();
        assertEquals(List.of("all @ 0", "one @ 10", "two @ 110", "late @ 120", "later @ 120"), seen);
        assertEquals(0, resource.waiterCount());
    }

    @Test
    public void exceptionsArriveAsTheyWereThrown() throws Exception {
        var resource = new Resource.entity(controller, 1);
        var signal = new SimSignal.entity(controller);
        Kairos.runAt(() -> {
            seen.add(assertThrows(RuntimeException.class, () -> resource.acquire(0)).getClass());
            seen.add(assertThrows(Throwable.class, signal::await).getClass());
        }, 0);
        controller.eventLoop();
        controller.close();
        assertEquals(List.of(IllegalArgumentException.class, SimulationEnd.class), seen);
    }

    @Test
    public void aNullCanBeSignalledBeforeTheWait() throws Exception {
        var condition = new SimCondition.entity<String>(controller);
        condition.signal(null);
        condition.signal("next");
        at(0, "first", condition::await);
        at(0, "second", condition::await);
        controller.eventLoop();
        assertEquals(List.of("first @ 0", "second next @ 0"), seen);
    }

    @Test
    public void resourceStatisticsCoverTheTimeObserved() throws Exception {
        controller.setStartTime(1000);
        var resource = new Resource.entity(controller, 1);
        use(resource, 1000, "first", 1, 50);
        Kairos.runAt(() -> {
            assertEquals(0.5, resource.statistics().getUtilization(1100));
            resource.statistics().reset();
        }, 1100);
        use(resource, 1125, "second", 1, 200);
        Kairos.runAt(() -> {
            assertEquals(0.75, resource.statistics().getUtilization(1200));
            // One is in use, and stays so
            resource.statistics().reset();
            assertEquals(1, resource.statistics().getCurrentInUse());
            seen.add("reset");
        }, 1200);
        controller.eventLoop();
        assertEquals(List.of("first @ 1000", "second @ 1125", "reset"), seen);
        assertEquals(1, resource.available());
        assertEquals(1.0, resource.statistics().getUtilization(1325));

        var alone = new ResourceStatistics(1);
        alone.recordAcquire(1, 1000, 0);
        assertEquals(1.0, alone.getUtilization(2000));
    }

    @Test
    public void queueStatisticsCoverTheTimeObserved() {
        controller.setCurrentTime(1000);
        var queue = new ProcessQueue<String>(controller);
        queue.enqueue("a");
        controller.setCurrentTime(2000);
        assertEquals(1.0, queue.getAvgLength(2000));
        queue.resetStatistics();
        assertEquals(1, queue.getMaxLength());
        assertEquals("a", queue.dequeue());
        assertEquals(0, queue.getCurrentLength());
        controller.setCurrentTime(3000);
        assertEquals(0.0, queue.getAvgLength(3000));
    }

    @Test
    public void removingCountsAsLeaving() {
        var queue = new ProcessQueue<String>(controller);
        for (var element : List.of("a", "b", "a", "c")) {
            queue.enqueue(element);
        }
        controller.setCurrentTime(10);
        assertTrue(queue.remove("a"));
        assertFalse(queue.remove("x"));
        assertEquals("b", queue.peek());
        assertEquals(3, queue.size());
        assertEquals(1, queue.getTotalExits());
        queue.clear();
        assertEquals(4, queue.getTotalExits());
        assertEquals(0, queue.getCurrentLength());
        assertEquals(10.0, queue.getAvgWaitTime());
    }
}
