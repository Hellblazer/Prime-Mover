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

import org.slf4j.Logger;

import com.hellblazer.primeMover.api.Event;
import com.hellblazer.primeMover.api.EventListener;

/**
 * Logs everything that happens to the events of a controller, at info level, for a complete record of a run:
 * <pre>{@code
 * controller.addEventListener(new EventTrail(LoggerFactory.getLogger("audit")));
 * }</pre>
 * Each line has the controller's time, what happened, and the event's number and signature:
 * <pre>
 * 0 posted #3 Clerk.serve(Customer) for 10
 * 10 started #3 Clerk.serve(Customer)
 * 10 posted #7 Kairos.blockingSleep(long) for 10
 * 10 blocked #3 Clerk.serve(Customer) on #7 Kairos.blockingSleep(long)
 * 15 resumed #3 Clerk.serve(Customer)
 * 15 failed #3 Clerk.serve(Customer): java.lang.IllegalStateException: closed
 * </pre>
 * Events are numbered in the order of posting. The numbers have gaps, because resumptions take one too.
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
public class EventTrail implements EventListener {
    private final Logger log;

    public EventTrail(Logger log) {
        this.log = Objects.requireNonNull(log, "log cannot be null");
    }

    @Override
    public void posted(Event event, long time) {
        if (log.isInfoEnabled()) {
            final var source = event.getSource();
            log.info("{} posted {} for {}{}", time, name(event), event.getTime(),
                     source == null ? "" : " by " + name(source));
        }
    }

    @Override
    public void started(Event event, long time) {
        log("started", event, time);
    }

    @Override
    public void blocked(Event event, Event on, long time) {
        if (log.isInfoEnabled()) {
            log.info("{} blocked {} on {}", time, name(event), name(on));
        }
    }

    @Override
    public void resumed(Event event, long time) {
        log("resumed", event, time);
    }

    @Override
    public void ended(Event event, long time) {
        log("ended", event, time);
    }

    @Override
    public void failed(Event event, Throwable failure, long time) {
        if (log.isInfoEnabled()) {
            log.info("{} failed {}: {}", time, name(event), String.valueOf(failure));
        }
    }

    @Override
    public void cancelled(Event event, long time) {
        log("cancelled", event, time);
    }

    private void log(String what, Event event, long time) {
        if (log.isInfoEnabled()) {
            log.info("{} {} {}", time, what, name(event));
        }
    }

    private static String name(Event event) {
        return event instanceof EventImpl e ? "#" + e.getSequence() + " " + e.getSignature() : event.getSignature();
    }
}
