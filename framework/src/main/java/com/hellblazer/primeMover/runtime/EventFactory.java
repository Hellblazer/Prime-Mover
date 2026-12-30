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

import java.util.HashSet;

import com.hellblazer.primeMover.api.EntityReference;
import com.hellblazer.primeMover.api.Event;

/**
 * Creates the events of a controller, with where they were raised and by which event, if that is wanted.
 */
final class EventFactory {
    private boolean debugEvents;
    private boolean trackEventSources;

    /**
     * @param running the event that raises this one, or null
     */
    EventImpl create(EventImpl running, long time, EntityReference entity, int event, Object... arguments) {
        final Event source = trackEventSources && running != null ? running.origin() : null;
        return new EventImpl(debugEvents ? raisedAt(entity) : null, time, source, entity, event, arguments);
    }

    boolean isDebugEvents() {
        return debugEvents;
    }

    void setDebugEvents(boolean debug) {
        debugEvents = debug;
    }

    boolean isTrackEventSources() {
        return trackEventSources;
    }

    void setTrackEventSources(boolean track) {
        trackEventSources = track;
    }

    /**
     * @return the line that called the entity, or null if it is not known
     */
    private static String raisedAt(EntityReference entity) {
        // Use getName() instead of getCanonicalName() for reliable matching
        // getCanonicalName() can return null for anonymous/local classes
        // An inherited event method is a method of a superclass
        final var entityClassNames = new HashSet<String>();
        for (Class<?> c = entity.getClass(); c != Object.class && c != null; c = c.getSuperclass()) {
            entityClassNames.add(c.getName());
        }
        return StackWalker.getInstance()
                          .walk(stream -> stream.dropWhile(f -> !entityClassNames.contains(f.getClassName()))
                                                .skip(1)
                                                .findFirst()
                                                .map(f -> f.toStackTraceElement().toString())
                                                .orElse(null));
    }
}
