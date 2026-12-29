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

/**
 * Suspends and resumes the callers of blocking events.
 * <p>
 * A primitive checks its state and, if the caller must wait, calls {@link #suspend} in the same event. Waiting on a
 * {@link SimSignal} instead would take a second event, and a change of state between the two would wake nobody.
 */
final class Waiters {

    private Waiters() {
    }

    /**
     * Keep the caller of the running blocking event waiting after the event ends, until {@link #resume}.
     */
    static EventImpl suspend(Devi controller) {
        return controller.swapCaller(null);
    }

    /**
     * Return the value from the call that the waiter is blocked in, at the current time.
     */
    static void resume(Devi controller, EventImpl waiter, Object value) {
        waiter.setTime(controller.getCurrentTime());
        waiter.getContinuation().setReturnValue(value);
        controller.post(waiter);
    }
}
