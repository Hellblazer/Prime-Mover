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

public class StockTest extends ModelTest {

    @Test
    public void itPassesOverWhatDoesNotFit() throws Exception {
        var stock = new Stock(10, 5);
        at(0, "withdraw 8", () -> stock.withdraw(8));
        at(1, "deposit 6", () -> stock.deposit(6));
        at(2, "withdraw 2", () -> stock.withdraw(2));
        controller.eventLoop();
        assertEquals(List.of("deposit 6 @ 2", "withdraw 2 @ 2", "withdraw 8 @ 2"), seen.stream().sorted().toList());
        assertEquals(1, stock.level());
    }

    @Test
    public void bothSidesCanGiveUp() throws Exception {
        var stock = new Stock(10, 5);
        ask(0, "withdraw 6", () -> stock.tryWithdraw(6, 5));
        ask(6, "deposit 6", () -> stock.tryDeposit(6, 5));
        ask(12, "deposit 6", () -> stock.tryDeposit(6, 5));
        ask(13, "withdraw 1", () -> stock.tryWithdraw(1, 5));
        controller.eventLoop();
        assertEquals(List.of("withdraw 6 false @ 5", "deposit 6 false @ 11", "deposit 6 true @ 13",
                             "withdraw 1 true @ 13"), seen.stream().sorted((a, b) -> time(a) != time(b)
                                                                                    ? time(a) - time(b)
                                                                                    : a.compareTo(b)).toList());
        assertEquals(10, stock.level());
        assertEquals(1L, stock.statistics().get("withdrawersTimedOut"));
    }

    private static int time(String seen) {
        return Integer.parseInt(seen.substring(seen.indexOf('@') + 2));
    }

    @Test
    public void someCallsDoNotBlock() {
        var stock = new Stock(10, 5);
        assertFalse(stock.tryWithdraw(6));
        assertTrue(stock.tryWithdraw(5));
        assertFalse(stock.tryWithdraw(1));
        assertTrue(stock.tryDeposit(10));
        assertEquals(0, stock.freeSpace());
    }

    @Test
    public void theLevelIsAveragedOverTime() throws Exception {
        var stock = new Stock("fuel", 100, 40);
        at(10, () -> stock.withdraw(40));
        at(30, () -> stock.deposit(100));
        at(40, () -> note(stock.statistics().get("averageLevel")));
        controller.eventLoop();
        // 40 for 10, none for 20, 100 for 10
        assertEquals(List.of("35.0 @ 40"), seen);
        assertEquals(0.0, stock.statistics().get("minimumLevel"));
    }

    @Test
    public void badArgumentsAreRefused() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> new Stock(0, 0));
        assertThrows(IllegalArgumentException.class, () -> new Stock(10, 11));
        assertThrows(IllegalArgumentException.class, () -> new Stock(10, -1));
        var stock = new Stock(10, 5);
        at(0, () -> {
            assertThrows(IllegalArgumentException.class, () -> stock.withdraw(11));
            assertThrows(IllegalArgumentException.class, () -> stock.deposit(0));
            note("done");
        });
        controller.eventLoop();
        assertEquals(List.of("done @ 0"), seen);
    }
}
