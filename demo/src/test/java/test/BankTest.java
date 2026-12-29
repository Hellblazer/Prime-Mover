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

package test;

import bank.Bank;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class BankTest {

    @Test
    public void moreTellersServeMoreCustomers() throws Exception {
        var few = Bank.simulate(2);
        var many = Bank.simulate(5);
        assertTrue(few.across("left", "mean").mean() > 0.2, few.toText());
        assertTrue(many.across("left", "mean").mean() < 0.02, many.toText());
        assertTrue(few.across("tellers", "averageWait").mean() > many.across("tellers", "averageWait").mean());
        // The same customers come, whatever the number of tellers. A few may still wait at the end
        assertEquals(few.across("left", "count").mean(), many.across("left", "count").mean(), 10);
    }

    @Test
    public void nobodyWaitsLongerThanTheirPatience() throws Exception {
        assertTrue(Bank.simulate(2).across("tellers", "maximumWait").max() <= 300);
    }
}
