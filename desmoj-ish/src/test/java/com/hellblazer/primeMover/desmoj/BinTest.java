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
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

public class BinTest extends ModelTest {

    @Test
    public void aTakeAndAPutAtTheSameTimeMeet() throws Exception {
        var bin = new Bin<String>(1);
        ask(0, "take", bin::take);
        at(0, "put a", () -> bin.put("a"));
        controller.eventLoop();
        assertEquals(List.of("take a @ 0", "put a @ 0"), seen.stream().sorted((a, b) -> b.compareTo(a)).toList());
        assertTrue(bin.isEmpty());
    }

    @Test
    public void bothSidesWaitInOrder() throws Exception {
        var bin = new Bin<String>(1);
        for (var item : List.of("a", "b", "c")) {
            at(0, "put " + item, () -> bin.put(item));
        }
        for (int i = 1; i <= 5; i++) {
            ask(i * 10, "take" + i, bin::take);
        }
        at(60, "put d", () -> bin.put("d"));
        at(70, "put e", () -> bin.put("e"));
        controller.eventLoop();
        assertEquals(List.of("put a @ 0", "put b @ 10", "take1 a @ 10", "put c @ 20", "take2 b @ 20", "take3 c @ 30",
                             "take4 d @ 60", "put d @ 60", "take5 e @ 70", "put e @ 70"), seen);
        var statistics = bin.statistics();
        assertEquals(1, statistics.get("capacity"));
        assertEquals(5L, statistics.get("producersServed"));
        assertEquals(6.0, statistics.get("producersAverageWait"));
        assertEquals(20.0, statistics.get("consumersMaximumWait"));
    }

    @Test
    public void bothSidesCanGiveUp() throws Exception {
        var bin = new Bin<String>(1);
        ask(0, "poll", () -> bin.poll(5));
        ask(6, "offer a", () -> bin.offer("a", 5));
        ask(7, "offer b", () -> bin.offer("b", 5));
        ask(8, "offer c", () -> bin.offer("c", 50));
        ask(20, "poll", () -> bin.poll(5));
        ask(21, "poll", () -> bin.poll(5));
        controller.eventLoop();
        assertEquals(List.of("poll null @ 5", "offer a true @ 6", "offer b false @ 12",
                             "offer c true @ 20", "poll a @ 20", "poll c @ 21"), seen);
    }

    @Test
    public void someCallsDoNotBlock() {
        // So they need no event
        var bin = new Bin<String>(1);
        assertNull(bin.poll());
        assertTrue(bin.offer("a"));
        assertFalse(bin.offer("b"));
        assertTrue(bin.isFull());
        assertEquals("a", bin.poll());
        assertThrows(IllegalArgumentException.class, () -> bin.offer(null));
        assertThrows(IllegalArgumentException.class, () -> new Bin<String>(0));
    }

    @Test
    public void aBinWithoutACapacityIsNeverFull() throws Exception {
        var bin = new Bin<Integer>("orders");
        at(0, () -> {
            for (int i = 0; i < 1000; i++) {
                bin.put(i);
            }
            note(bin.size());
        });
        controller.eventLoop();
        assertEquals(List.of("1000 @ 0"), seen);
        assertFalse(bin.statistics().containsKey("capacity"));
    }

    @Test
    public void nobodyIsLeftWaitingForWhatIsThere() throws Exception {
        for (int seed = 0; seed < 300; seed++) {
            begin();
            var random = new Random(seed);
            var bin = new Bin<String>(1 + random.nextInt(2));
            var stock = new Stock(10, random.nextInt(11));
            var level = stock.level();
            var resource = new Resource(3);
            for (int i = 0; i < 6; i++) {
                var item = "" + i;
                at(random.nextInt(3), "put", () -> bin.put(item));
                ask(random.nextInt(3), "take", bin::take);
                at(random.nextInt(3), "deposit", () -> stock.deposit(5));
                at(random.nextInt(3), "withdraw", () -> stock.withdraw(5));
                use(resource, random.nextInt(3), "use", 1 + random.nextInt(3), random.nextInt(2), random.nextInt(3));
            }
            controller.eventLoop();
            assertEquals(30, seen.size(), "seed " + seed + ": " + seen);
            assertTrue(bin.isEmpty());
            assertEquals(level, stock.level());
            assertEquals(3, resource.available());
            controller.close();
        }
    }
}
