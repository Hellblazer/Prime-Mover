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

/**
 * Lets entities wait until another one signals. A signal wakes the one that has waited longest. If nobody waits it is
 * kept, and the next to wait goes straight on.
 * <p>
 * It belongs to the controller of the thread that creates it.
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 * @see SimCondition to pass a value with the signal
 * @see ConditionQueue to wait until something is true
 */
@Entity(Primitive.class)
public class SimSignal {
    private final WaitList<Void> waiters = new WaitList<>(Framework.getController());
    private       int            pending = 0;

    /**
     * Wait for a signal.
     */
    @Blocking
    public void await() {
        await0(WaitList.FOREVER);
    }

    /**
     * Wait for a signal, but give up after the given time.
     *
     * @return false if there was no signal in time
     */
    @Blocking
    public boolean await(long timeout) {
        return await0(timeout);
    }

    private boolean await0(long timeout) {
        WaitList.requireTimeout(timeout);
        if (pending > 0) {
            pending--;
            return true;
        }
        waiters.suspend(null, 0, timeout, false);
        return false;
    }

    /**
     * Wake the first that waits, or keep the signal for the next one to wait.
     */
    public void signal() {
        if (waiters.isEmpty()) {
            pending++;
        } else {
            waiters.resume(waiters.first(), true);
        }
    }

    /**
     * Wake all that wait now. If nobody does, nothing is kept.
     */
    public void signalAll() {
        while (!waiters.isEmpty()) {
            signal();
        }
    }

    /**
     * How many are waiting.
     */
    public int waiting() {
        return waiters.size();
    }

    /**
     * How many signals are kept for those who come to wait.
     */
    public int pending() {
        return pending;
    }
}
