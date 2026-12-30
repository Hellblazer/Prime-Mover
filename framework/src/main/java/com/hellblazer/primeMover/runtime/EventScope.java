/**
 * Copyright (C) 2008 Hal Hildebrand. All rights reserved.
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

package com.hellblazer.primeMover.runtime;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * What a thread runs events for: one run of a controller's loop, or one blocked event that ends because its controller
 * is closed. While an event of another controller waits for it, it also has that event's rights, such as posting to
 * that controller.
 */
final class EventScope {
    final         Devi             controller;
    /** True if the thread no longer belongs to the loop: its event is ending by itself */
    final         boolean          apart;
    /** The scopes of the events that wait for this one */
    private final List<EventScope> waiting = new CopyOnWriteArrayList<>();

    EventScope(Devi controller, boolean apart) {
        this.controller = controller;
        this.apart = apart;
    }

    void addWaiting(EventScope scope) {
        if (scope != null) {
            waiting.add(scope);
        }
    }

    void removeWaiting(EventScope scope) {
        waiting.remove(scope);
    }

    /**
     * @return true if this runs an event of the controller, or an event of the controller waits for this
     */
    boolean isWithin(Devi other) {
        if (controller == other) {
            return true;
        }
        for (var scope : waiting) {
            if (scope.isWithin(other)) {
                return true;
            }
        }
        return false;
    }

    /**
     * @return true if the other scope waits for this one, directly or through others
     */
    boolean isAwaitedBy(EventScope other) {
        for (var scope : waiting) {
            if (scope == other || scope.isAwaitedBy(other)) {
                return true;
            }
        }
        return false;
    }
}
