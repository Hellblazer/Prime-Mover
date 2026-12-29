/**
 * Copyright (C) 2025 Hal Hildebrand. All rights reserved.
 *
 * This file is part of the Prime Mover Event Driven Simulation Framework.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General
 * Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any
 * later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied
 * warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU Affero General Public License for more
 * details.
 *
 * You should have received a copy of the GNU Affero General Public License along with this program.  If not, see
 * <http://www.gnu.org/licenses/>.
 */

package com.hellblazer.primeMover.runtime;

import com.hellblazer.primeMover.controllers.SimulationController;
import com.hellblazer.primeMover.runtime.entities.BenchmarkEntity;

/**
 * Runs the events of a benchmark. One invocation raises {@link #EVENTS} events from within an event, which is where a
 * simulation raises most of its events and the only place where a blocking event can be raised, and then runs the event
 * loop. Benchmarks declare {@code @OperationsPerInvocation(EVENTS)}, so scores are per event.
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
public abstract class EventBenchmark {
    static final int EVENTS = 1000;

    protected SimulationController controller;
    protected BenchmarkEntity      entity;

    protected void start(boolean trackSources, boolean trackSpectrum, boolean debugEvents) {
        controller = new SimulationController();
        controller.setTrackEventSources(trackSources);
        controller.setTrackSpectrum(trackSpectrum);
        controller.setDebugEvents(debugEvents);
        Framework.setController(controller);
        entity = new BenchmarkEntity();
    }

    protected void stop() throws Exception {
        if (controller != null) {
            controller.close();
        }
        Framework.setController(null);
    }

    /**
     * Raise the event {@link #EVENTS} times and process them all.
     */
    protected void raise(Runnable event) throws Exception {
        // The event loop unbinds the controller from the thread when it ends
        Framework.setController(controller);
        var before = controller.getTotalEvents();
        Kairos.run(() -> {
            for (var i = 0; i < EVENTS; i++) {
                event.run();
            }
        });
        controller.eventLoop();
        var processed = controller.getTotalEvents() - before;
        if (processed < EVENTS) {
            throw new IllegalStateException("Only " + processed + " events were processed, not " + EVENTS);
        }
    }
}
