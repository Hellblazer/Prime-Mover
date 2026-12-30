/**
 * Copyright (C) 2008 Hal Hildebrand. All rights reserved.
 *
 * This file is part of the Prime Mover Event Driven Simulation Framework.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General
 * Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any
 * later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied
 * warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more
 * details.
 *
 * You should have received a copy of the GNU Affero General Public License along with this program. If not, see
 * <http://www.gnu.org/licenses/>.
 */

package com.hellblazer.primeMover.runtime;

import com.hellblazer.primeMover.api.Event;

/**
 * Finds the event that a call posts, for {@link Devi#eventOf(long, Runnable)}.
 */
final class EventCapture {
    /**
     * What the current thread captures. Not a scoped value: on GraalVM 25 a virtual thread that has none bound can see
     * those of other threads.
     */
    private static final ThreadLocal<EventCapture> CURRENT = new ThreadLocal<>();

    private final Devi  controller;
    private final long  delay;
    private       int   count;
    private       Event event;

    private EventCapture(Devi controller, long delay) {
        this.controller = controller;
        this.delay = delay;
    }

    /**
     * Run the call and answer the one event it posts to the controller
     *
     * @throws IllegalStateException if it posted none, or more than one
     */
    static Event of(Devi controller, long delay, Runnable call) {
        final var capture = new EventCapture(controller, delay);
        final var enclosing = CURRENT.get();
        CURRENT.set(capture);
        try {
            call.run();
        } finally {
            if (enclosing == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(enclosing);
            }
        }
        if (capture.count != 1) {
            throw new IllegalStateException("[Devi] Expected the call to post one event, but it posted " + capture.count);
        }
        return capture.event;
    }

    /**
     * @return true if the current thread is inside {@link #of}, for any controller
     */
    static boolean isActive() {
        return CURRENT.get() != null;
    }

    /**
     * @return how much later than now an event that names no time of its own is to run
     */
    static long delay(Devi controller) {
        final var capture = CURRENT.get();
        return capture != null && capture.controller == controller ? capture.delay : 0;
    }

    /**
     * The current thread has posted the event to the controller
     */
    static void posted(Devi controller, EventImpl event) {
        final var capture = CURRENT.get();
        if (capture != null && capture.controller == controller) {
            capture.count++;
            capture.event = event;
        }
    }
}
