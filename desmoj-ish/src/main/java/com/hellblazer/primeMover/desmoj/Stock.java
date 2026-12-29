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

import com.hellblazer.primeMover.runtime.Devi;
import com.hellblazer.primeMover.runtime.EventImpl;

import java.util.ArrayList;
import java.util.List;

import com.hellblazer.primeMover.annotations.Blocking;
import com.hellblazer.primeMover.annotations.Entity;
import com.hellblazer.primeMover.annotations.Transformed;
import com.hellblazer.primeMover.api.EntityReference;

/**
 * A countable inventory primitive with blocking semantics.
 * Depositors block when the stock is full, withdrawers block when insufficient stock available.
 * 
 * <p>This is like Bin but for quantities rather than discrete items.
 * Whenever the level changes, those waiting are served in the order they came, passing over any
 * whose quantity does not fit yet. A small request can so go ahead of a large one.</p>
 * 
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
@Entity
@Transformed(comment = "Hand written", date = "2024", value = "Hand")
public class Stock {
    
    /**
     * The simulated entity implementation.
     */
    @Transformed(comment = "Hand written", date = "2024", value = "Hand")
    public static class entity extends Stock implements EntityReference {
        private static final int DEPOSIT = 0;
        private static final int WITHDRAW = 1;
        
        public entity(Devi controller, int capacity, int initialLevel) {
            if (initialLevel < 0 || initialLevel > capacity) {
                throw new IllegalArgumentException("Initial level must be between 0 and capacity");
            }
            this.controller = controller;
            this.capacity = capacity;
            this.level = initialLevel;
        }
        
        @Override
        public Object __invoke(int event, Object[] arguments) throws Throwable {
            return switch (event) {
                case DEPOSIT -> {
                    super.deposit((Integer) arguments[0]);
                    yield null;
                }
                case WITHDRAW -> super.withdraw((Integer) arguments[0]);
                default -> throw new IllegalArgumentException("Unknown event: " + event);
            };
        }
        
        @Override
        public String __signatureFor(int event) {
            return switch (event) {
                case DEPOSIT -> "<Stock: void deposit(int)>";
                case WITHDRAW -> "<Stock: int withdraw(int)>";
                default -> throw new IllegalArgumentException("Unknown event: " + event);
            };
        }
        
        @Override
        public void deposit(int quantity) {
            try {
                controller.postContinuingEvent(this, DEPOSIT, quantity);
            } catch (RuntimeException | Error e) {
                throw e;
            } catch (Throwable e) {
                throw new IllegalStateException("Exception in deposit", e);
            }
        }
        
        @Override
        public int withdraw(int quantity) {
            try {
                return (Integer) controller.postContinuingEvent(this, WITHDRAW, quantity);
            } catch (RuntimeException | Error e) {
                throw e;
            } catch (Throwable e) {
                throw new IllegalStateException("Exception in withdraw", e);
            }
        }
    }
    
    protected Devi controller;
    protected int capacity;
    protected int level;
    
    private record Waiter(EventImpl event, int quantity) {}
    
    private final List<Waiter> depositors = new ArrayList<>();
    private final List<Waiter> withdrawers = new ArrayList<>();
    
    /**
     * Protected constructor for entity inner class to use
     */
    protected Stock() {}
    
    /**
     * Deposit quantity into the stock. Blocks if insufficient space available.
     * 
     * @param quantity the amount to deposit
     */
    @Blocking
    public void deposit(int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("Quantity must be positive");
        }
        if (quantity > capacity) {
            throw new IllegalArgumentException("Quantity " + quantity + " exceeds capacity " + capacity);
        }

        if (freeSpace() < quantity) {
            depositors.add(new Waiter(Waiters.suspend(controller), quantity));
        } else {
            level += quantity;
            serveWaiters();
        }
    }
    
    /**
     * Withdraw quantity from the stock. Blocks if insufficient stock available.
     * 
     * @param quantity the amount to withdraw
     * @return the amount withdrawn (always equals quantity)
     */
    @Blocking
    public int withdraw(int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("Quantity must be positive");
        }
        if (quantity > capacity) {
            throw new IllegalArgumentException("Quantity " + quantity + " exceeds capacity " + capacity);
        }

        if (level < quantity) {
            withdrawers.add(new Waiter(Waiters.suspend(controller), quantity));
        } else {
            level -= quantity;
            serveWaiters();
        }
        return quantity;
    }
    
    /**
     * Serve all that the level allows, as serving one side can make way for the other
     */
    private void serveWaiters() {
        boolean served;
        do {
            served = withdrawers.removeIf(waiter -> {
                if (waiter.quantity() > level) {
                    return false;
                }
                level -= waiter.quantity();
                Waiters.resume(controller, waiter.event(), waiter.quantity());
                return true;
            });
            served |= depositors.removeIf(waiter -> {
                if (waiter.quantity() > freeSpace()) {
                    return false;
                }
                level += waiter.quantity();
                Waiters.resume(controller, waiter.event(), null);
                return true;
            });
        } while (served);
    }
    
    /**
     * Get the current level of stock.
     * 
     * @return current quantity in stock
     */
    public int level() {
        return level;
    }
    
    /**
     * Get the capacity of the stock.
     * 
     * @return maximum capacity
     */
    public int capacity() {
        return capacity;
    }
    
    /**
     * Get the amount of free space available.
     * 
     * @return capacity - level
     */
    public int freeSpace() {
        return capacity - level;
    }
}
