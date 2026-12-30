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

import java.util.Arrays;
import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.hellblazer.primeMover.api.Event;
import com.hellblazer.primeMover.api.EventListener;

/**
 * The listeners of a controller. Immutable, so that they can change while events run. A listener that throws is logged.
 */
final class EventListeners implements EventListener {
    private static final Logger logger = LoggerFactory.getLogger(EventListeners.class);

    private final EventListener[] listeners;

    private EventListeners(EventListener... listeners) {
        this.listeners = listeners;
    }

    /**
     * @param current the listeners there are, or null
     */
    static EventListeners with(EventListeners current, EventListener added) {
        if (current == null) {
            return new EventListeners(added);
        }
        for (var listener : current.listeners) {
            if (listener == added) {
                return current;
            }
        }
        final var length = current.listeners.length;
        final var all = Arrays.copyOf(current.listeners, length + 1);
        all[length] = added;
        return new EventListeners(all);
    }

    /**
     * @param current the listeners there are, or null
     * @return null if none are left
     */
    static EventListeners without(EventListeners current, EventListener removed) {
        if (current == null) {
            return null;
        }
        final var left = Arrays.stream(current.listeners)
                                         .filter(listener -> listener != removed)
                                         .toArray(EventListener[]::new);
        return left.length == 0 ? null : new EventListeners(left);
    }

    @Override
    public void posted(Event event, long time) {
        tell(listener -> listener.posted(event, time));
    }

    @Override
    public void started(Event event, long time) {
        tell(listener -> listener.started(event, time));
    }

    @Override
    public void blocked(Event event, Event on, long time) {
        tell(listener -> listener.blocked(event, on, time));
    }

    @Override
    public void resumed(Event event, long time) {
        tell(listener -> listener.resumed(event, time));
    }

    @Override
    public void ended(Event event, long time) {
        tell(listener -> listener.ended(event, time));
    }

    @Override
    public void failed(Event event, Throwable failure, long time) {
        tell(listener -> listener.failed(event, failure, time));
    }

    @Override
    public void cancelled(Event event, long time) {
        tell(listener -> listener.cancelled(event, time));
    }

    private void tell(Consumer<EventListener> call) {
        for (var listener : listeners) {
            try {
                call.accept(listener);
            } catch (Throwable e) {
                // Any throwable: a listener can throw a checked exception without declaring it
                logger.error("[EventListeners] The event listener failed: {}", listener, e);
            }
        }
    }
}
