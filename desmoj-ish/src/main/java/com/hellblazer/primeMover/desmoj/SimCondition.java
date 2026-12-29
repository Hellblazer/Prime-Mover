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
import com.hellblazer.primeMover.runtime.Framework;

import java.util.Deque;
import java.util.LinkedList;

/**
 * A {@link SimSignal} that passes a value to those it wakes. A value signalled while nobody waits is kept, and the next
 * to wait gets it at once.
 * <p>
 * It belongs to the controller of the thread that creates it.
 *
 * @param <T> the type of the value, which can be null
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
@Entity(Primitive.class)
public class SimCondition<T> {
    private final WaitList<Void> waiters = new WaitList<>(Framework.getController());
    /** Values can be null, which an ArrayDeque does not hold */
    private final Deque<T>       pending = new LinkedList<>();

    /**
     * Wait for a signal.
     *
     * @return the value signalled
     */
    @Blocking
    public T await() {
        return await0(WaitList.FOREVER);
    }

    /**
     * Wait for a signal, but give up after the given time.
     *
     * @return the value signalled, or null if there was no signal in time
     */
    @Blocking
    public T await(long timeout) {
        return await0(timeout);
    }

    private T await0(long timeout) {
        WaitList.requireTimeout(timeout);
        if (!pending.isEmpty()) {
            return pending.removeFirst();
        }
        waiters.suspend(null, 0, timeout, null);
        return null;
    }

    /**
     * Wake the first that waits with the value, or keep it for the next one to wait.
     */
    public void signal(T value) {
        if (waiters.isEmpty()) {
            pending.addLast(value);
        } else {
            waiters.resume(waiters.first(), value);
        }
    }

    /**
     * Wake all that wait now, each with the value. If nobody does, it is not kept.
     */
    public void signalAll(T value) {
        while (!waiters.isEmpty()) {
            signal(value);
        }
    }

    /**
     * How many are waiting.
     */
    public int waiting() {
        return waiters.size();
    }

    /**
     * How many values are kept for those who come to wait.
     */
    public int pending() {
        return pending.size();
    }
}
