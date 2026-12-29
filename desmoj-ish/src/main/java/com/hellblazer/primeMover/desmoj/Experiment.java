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

import com.hellblazer.primeMover.api.SimulationException;
import com.hellblazer.primeMover.controllers.SimulationController;
import com.hellblazer.primeMover.desmoj.random.Streams;
import com.hellblazer.primeMover.desmoj.report.Reportable;
import com.hellblazer.primeMover.desmoj.report.SimulationReport;
import com.hellblazer.primeMover.runtime.Kairos;
import com.hellblazer.primeMover.runtime.SimulationEnd;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

/**
 * Runs a model a number of times with different random values, and reports the statistics of what it observes.
 * <pre>{@code
 * var results = Experiment.newBuilder()
 *                         .name("Bank")
 *                         .seed(42)
 *                         .warmUp(10_000)
 *                         .until(1_000_000)
 *                         .replications(10)
 *                         .build()
 *                         .run(run -> {
 *                             var tellers = run.observe(new Resource("tellers", 2));
 *                             new Bank(tellers, new Exponential(100, run.seed("arrivals"))).open();
 *                         });
 * System.out.println(results.toText());
 * }</pre>
 * The model is built anew for each replication, on a clock that begins at 0.
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
public final class Experiment {
    private final String name;
    private final long   seed;
    private final long   warmUp;
    private final long   until;
    private final int    replications;

    private Experiment(Builder builder) {
        this.name = builder.name;
        this.seed = builder.seed;
        this.warmUp = builder.warmUp;
        this.until = builder.until;
        this.replications = builder.replications;
        if (warmUp >= until) {
            throw new IllegalArgumentException("The warm-up must end before the run does: " + warmUp + ", " + until);
        }
    }

    public static Builder newBuilder() {
        return new Builder();
    }

    /**
     * Run all replications, one after the other.
     *
     * @param model creates the model and posts its first events
     * @throws SimulationException if an event fails
     */
    public ExperimentResult run(Consumer<Run> model) throws SimulationException {
        Objects.requireNonNull(model, "model cannot be null");
        final var streams = new Streams(seed);
        final var reports = new ArrayList<SimulationReport>();
        for (int i = 0; i < replications; i++) {
            reports.add(run(model, i, streams.replication(i)));
        }
        return new ExperimentResult(name, seed, reports);
    }

    private SimulationReport run(Consumer<Run> model, int replication, Streams streams) throws SimulationException {
        final var previous = Kairos.queryController();
        final var controller = new SimulationController();
        try {
            controller.setName(name + " " + replication);
            controller.setEndTime(until);
            Kairos.setController(controller);
            final var run = new Run(replication, streams, controller);
            if (warmUp > 0) {
                // Posted before all else, to run first at its time
                Kairos.runAt(run::reset, warmUp);
            }
            model.accept(run);
            var ended = false;
            try {
                controller.eventLoop();
            } catch (SimulationEnd e) {
                ended = true;
            }
            if (!ended && until < Long.MAX_VALUE) {
                // The time between the last event and the end is observed too. The clock can also be past the end, where
                // a sleep that has not ended left it
                controller.setCurrentTime(until);
            }
            // Closing the controller ends the entities that are blocked, which changes the model, so report first
            return run.report();
        } finally {
            Kairos.setController(previous);
            close(controller);
        }
    }

    private static void close(SimulationController controller) throws SimulationException {
        try {
            controller.close();
        } catch (Exception e) {
            throw new SimulationException("Cannot close the controller", e);
        }
    }

    /**
     * One replication, as the model sees it.
     */
    public static final class Run {
        private final int                     replication;
        private final Streams                 streams;
        private final SimulationController    controller;
        private final Map<String, Reportable> observed = new LinkedHashMap<>();
        private       long                    begin    = 0;

        private Run(int replication, Streams streams, SimulationController controller) {
            this.replication = replication;
            this.streams = streams;
            this.controller = controller;
        }

        /**
         * Include a part of the model in the report, and begin its statistics again when the warm-up is over.
         *
         * @return the part
         * @throws IllegalArgumentException if another part has the same name
         */
        public <T extends Reportable> T observe(T part) {
            final var other = observed.putIfAbsent(part.name(), part);
            if (other != null && other != part) {
                throw new IllegalArgumentException("Another part is named " + part.name());
            }
            return part;
        }

        /**
         * The seed for a distribution. It is another in each replication, and depends on nothing but the seed of the
         * experiment and the name.
         */
        public long seed(String distribution) {
            return streams.seed(distribution);
        }

        /** Counted from 0 */
        public int replication() {
            return replication;
        }

        public SimulationController controller() {
            return controller;
        }

        private void reset() {
            begin = controller.getCurrentTime();
            observed.values().forEach(Reportable::reset);
        }

        private SimulationReport report() {
            return SimulationReport.of(controller.getName(), begin, controller.getCurrentTime(),
                                       controller.getTotalEvents(), observed.values());
        }
    }

    public static final class Builder {
        private String name         = "Experiment";
        private long   seed         = ThreadLocalRandom.current().nextLong();
        private long   warmUp       = 0;
        private long   until        = Long.MAX_VALUE;
        private int    replications = 1;

        private Builder() {
        }

        public Builder name(String name) {
            this.name = Objects.requireNonNull(name, "name cannot be null");
            return this;
        }

        /**
         * All random values follow from this. Without it each run differs; the result tells which seed it had.
         */
        public Builder seed(long seed) {
            this.seed = seed;
            return this;
        }

        /**
         * When to begin the statistics, so that they leave out the time that the model takes to fill up.
         */
        public Builder warmUp(long time) {
            if (time < 0) {
                throw new IllegalArgumentException("Warm-up cannot be negative: " + time);
            }
            this.warmUp = time;
            return this;
        }

        /**
         * When to end each replication. Events at this time or later do not run. Without it a replication goes on until
         * no events are left.
         */
        public Builder until(long time) {
            this.until = time;
            return this;
        }

        public Builder replications(int number) {
            if (number <= 0) {
                throw new IllegalArgumentException("Replications must be positive: " + number);
            }
            this.replications = number;
            return this;
        }

        /**
         * @throws IllegalArgumentException if the warm-up does not end before the replication does
         */
        public Experiment build() {
            return new Experiment(this);
        }
    }
}
