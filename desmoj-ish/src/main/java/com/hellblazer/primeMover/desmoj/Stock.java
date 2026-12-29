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

import com.hellblazer.primeMover.annotations.Blocking;
import com.hellblazer.primeMover.annotations.Entity;
import com.hellblazer.primeMover.desmoj.report.Reportable;
import com.hellblazer.primeMover.desmoj.stats.TimeWeighted;
import com.hellblazer.primeMover.runtime.Devi;
import com.hellblazer.primeMover.runtime.Framework;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * A quantity of something interchangeable, such as fuel or parts, with a limit to how much there can be. Withdrawers
 * wait while there is too little, and depositors while there is too little room.
 * <p>
 * Whenever the level changes, those waiting are served in the order they came, passing over any whose quantity does not
 * fit yet. A small request can so go ahead of a large one.
 * <p>
 * It belongs to the controller of the thread that creates it.
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
@Entity(Primitive.class)
public class Stock implements Reportable {
    private final String            name;
    private final int               capacity;
    private final TimeWeighted      level;
    private final WaitList<Integer> depositors;
    private final WaitList<Integer> withdrawers;

    public Stock(int capacity, int initialLevel) {
        this("Stock", capacity, initialLevel);
    }

    public Stock(String name, int capacity, int initialLevel) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("Capacity must be positive: " + capacity);
        }
        if (initialLevel < 0 || initialLevel > capacity) {
            throw new IllegalArgumentException("Initial level must be between 0 and capacity: " + initialLevel);
        }
        this.name = Objects.requireNonNull(name, "name cannot be null");
        this.capacity = capacity;
        final Devi controller = Framework.getController();
        this.level = new TimeWeighted("level", controller, initialLevel);
        this.depositors = new WaitList<>(controller);
        this.withdrawers = new WaitList<>(controller);
    }

    /**
     * Add to the stock, waiting until there is room for all of it.
     */
    @Blocking
    public void deposit(int quantity) {
        change(depositors, quantity, quantity, WaitList.FOREVER);
    }

    /**
     * Add to the stock, but give up after waiting for the given time.
     *
     * @return false if there was no room for it in time
     */
    @Blocking
    public boolean tryDeposit(int quantity, long timeout) {
        return change(depositors, quantity, quantity, timeout);
    }

    /**
     * Add to the stock if there is room now. This does not block.
     *
     * @return false if there is no room for it
     */
    public boolean tryDeposit(int quantity) {
        requireQuantity(quantity);
        return changeNow(depositors, quantity);
    }

    /**
     * Take from the stock, waiting until there is enough.
     */
    @Blocking
    public void withdraw(int quantity) {
        change(withdrawers, quantity, -quantity, WaitList.FOREVER);
    }

    /**
     * Take from the stock, but give up after waiting for the given time.
     *
     * @return false if there was not enough in time
     */
    @Blocking
    public boolean tryWithdraw(int quantity, long timeout) {
        return change(withdrawers, quantity, -quantity, timeout);
    }

    /**
     * Take from the stock if there is enough now. This does not block.
     *
     * @return false if there is not enough
     */
    public boolean tryWithdraw(int quantity) {
        requireQuantity(quantity);
        return changeNow(withdrawers, -quantity);
    }

    private boolean change(WaitList<Integer> waiters, int quantity, int difference, long timeout) {
        requireQuantity(quantity);
        WaitList.requireTimeout(timeout);
        if (changeNow(waiters, difference)) {
            return true;
        }
        waiters.suspend(difference, 0, timeout, false);
        return false;
    }

    private void requireQuantity(int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("Quantity must be positive: " + quantity);
        }
        if (quantity > capacity) {
            throw new IllegalArgumentException("Quantity " + quantity + " exceeds the capacity of " + name + ", " + capacity);
        }
    }

    private boolean changeNow(WaitList<Integer> waiters, int difference) {
        if (!fits(difference)) {
            return false;
        }
        waiters.passed();
        level.add(difference);
        while (serve(withdrawers) | serve(depositors)) {
            // Serving one side can make way for the other
        }
        return true;
    }

    private boolean fits(int difference) {
        return difference < 0 ? level() >= -difference : freeSpace() >= difference;
    }

    private boolean serve(WaitList<Integer> waiters) {
        var served = false;
        for (var waiter : waiters) {
            if (fits(waiter.request)) {
                level.add(waiter.request);
                waiters.resume(waiter, true);
                served = true;
            }
        }
        return served;
    }

    public int level() {
        return (int) level.value();
    }

    public int capacity() {
        return capacity;
    }

    public int freeSpace() {
        return capacity - level();
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public String type() {
        return "Stock";
    }

    @Override
    public Map<String, Number> statistics() {
        final var statistics = new LinkedHashMap<String, Number>();
        statistics.put("capacity", capacity);
        statistics.put("level", level());
        statistics.put("averageLevel", level.mean());
        statistics.put("minimumLevel", level.min());
        statistics.put("maximumLevel", level.max());
        depositors.report("depositors", statistics);
        withdrawers.report("withdrawers", statistics);
        return statistics;
    }

    @Override
    public void reset() {
        level.reset();
        depositors.reset();
        withdrawers.reset();
    }
}
