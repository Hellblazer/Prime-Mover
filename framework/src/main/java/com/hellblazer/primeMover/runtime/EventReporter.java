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

import java.util.Objects;

import com.hellblazer.primeMover.api.EventListener;

/**
 * Tells the event listeners of a controller what happens to its events. An event that was resumed is reported as the one
 * that was posted. The listeners hear once that an event has finished, and nothing about it after that.
 */
final class EventReporter {
    private final    Devi           controller;
    /** Null if there are none, so that events then cost only a check */
    private volatile EventListeners listeners;

    EventReporter(Devi controller) {
        this.controller = controller;
    }

    synchronized void add(EventListener listener) {
        listeners = EventListeners.with(listeners, Objects.requireNonNull(listener, "listener cannot be null"));
    }

    synchronized void remove(EventListener listener) {
        listeners = EventListeners.without(listeners, listener);
    }

    /**
     * The event is in the queue
     */
    void posted(EventImpl event) {
        final var told = listeners;
        if (told != null && !event.isContinuation()) {
            told.posted(event, controller.currentTime);
        }
    }

    /**
     * The event is about to run
     */
    void started(EventImpl event) {
        final var told = listeners;
        if (told != null) {
            told.started(event, controller.currentTime);
        }
    }

    /**
     * The event waits for the blocking call, which has been posted
     */
    void blocked(EventImpl event, EventImpl blockingCall) {
        final var told = listeners;
        if (told != null) {
            final var origin = event.origin();
            // close() may be ending the event at this moment, which its own thread reports
            synchronized (origin) {
                if (!origin.isReported()) {
                    told.blocked(origin, blockingCall, controller.currentTime);
                }
            }
        }
    }

    /**
     * The event is about to carry on
     */
    void resumed(EventImpl event) {
        final var told = listeners;
        if (told != null) {
            final var origin = event.origin();
            synchronized (origin) {
                if (!origin.isReported()) {
                    told.resumed(origin, controller.currentTime);
                }
            }
        }
    }

    /**
     * The event has finished. What it leads to has been posted, and the event is counted.
     */
    void ended(EventImpl event) {
        final var told = listeners;
        if (told != null) {
            final var origin = event.origin();
            synchronized (origin) {
                if (!origin.isReported()) {
                    origin.setReported();
                    told.ended(origin, controller.currentTime);
                }
            }
        }
    }

    /**
     * As {@link #ended(EventImpl)}, for an event that threw an exception. One that ended the simulation with a
     * {@link SimulationEnd} has ended instead, unless it was blocked when the controller was closed.
     */
    void failed(EventImpl event, Throwable failure) {
        final var told = listeners;
        if (told != null) {
            final var origin = event.origin();
            synchronized (origin) {
                if (!origin.isReported()) {
                    origin.setReported();
                    told.failed(origin, failure, controller.currentTime);
                }
            }
        }
    }

    /**
     * The event has finished, by throwing this if it is not null
     */
    void finished(EventImpl event, Throwable thrown) {
        if (thrown == null || thrown instanceof SimulationEnd) {
            ended(event);
        } else {
            failed(event, thrown);
        }
    }

    /**
     * The event was cancelled, by any thread
     */
    void cancelled(EventImpl event) {
        final var told = listeners;
        if (told != null) {
            told.cancelled(event, controller.currentTime);
        }
    }
}
