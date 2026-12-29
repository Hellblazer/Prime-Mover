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

package bank;

import com.hellblazer.primeMover.annotations.Entity;
import com.hellblazer.primeMover.api.Kronos;
import com.hellblazer.primeMover.api.SimulationException;
import com.hellblazer.primeMover.desmoj.Experiment;
import com.hellblazer.primeMover.desmoj.ExperimentResult;
import com.hellblazer.primeMover.desmoj.Resource;
import com.hellblazer.primeMover.desmoj.random.ContinuousDistribution;
import com.hellblazer.primeMover.desmoj.random.Exponential;
import com.hellblazer.primeMover.desmoj.random.Triangular;
import com.hellblazer.primeMover.desmoj.stats.Tally;

/**
 * How many tellers does a bank need? Customers come at random, wait for a teller, and leave if that takes too long.
 * Shows how to use a resource, distributions, statistics and the experiment runner of the desmoj-ish module.
 * <p>
 * One unit of time is a second.
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
public class Bank {
    static final long MINUTE = 60;
    static final long HOUR   = 60 * MINUTE;

    /** Someone who wants to be served, but has only so much patience */
    @Entity
    public static class Customer {
        private final Resource tellers;
        private final long     service;
        private final long     patience;
        private final Tally    left;

        public Customer(Resource tellers, long service, long patience, Tally left) {
            this.tellers = tellers;
            this.service = service;
            this.patience = patience;
            this.left = left;
        }

        public void visit() {
            var teller = tellers.tryAcquire(1, patience);
            // The mean of ones and zeros is the fraction of customers that left
            left.add(teller == null ? 1 : 0);
            if (teller == null) {
                return;
            }
            try (teller) {
                Kronos.blockingSleep(service);
            }
        }
    }

    /** Lets the customers in */
    @Entity
    public static class Entrance {
        private final Resource               tellers;
        private final ContinuousDistribution between;
        private final ContinuousDistribution service;
        private final Tally                  left;

        public Entrance(Resource tellers, ContinuousDistribution between, ContinuousDistribution service, Tally left) {
            this.tellers = tellers;
            this.between = between;
            this.service = service;
            this.left = left;
        }

        public void open() {
            while (true) {
                Kronos.blockingSleep(between.sampleDuration());
                new Customer(tellers, service.sampleDuration(), 5 * MINUTE, left).visit();
            }
        }
    }

    /**
     * Ten days of eight hours, after half an hour for the queue to build up. The seed is the same for each number of
     * tellers, so that they all get the same customers at the same times.
     */
    public static ExperimentResult simulate(int tellers) throws SimulationException {
        return Experiment.newBuilder()
                         .name(tellers + " tellers")
                         .seed(42)
                         .warmUp(HOUR / 2)
                         .until(HOUR / 2 + 8 * HOUR)
                         .replications(10)
                         .build()
                         .run(run -> {
                             var pool = run.observe(new Resource("tellers", tellers));
                             var left = run.observe(new Tally("left"));
                             new Entrance(pool, new Exponential(MINUTE, run.seed("arrivals")),
                                          new Triangular(MINUTE, 2 * MINUTE, 6 * MINUTE, run.seed("service")),
                                          left).open();
                         });
    }

    public static void main(String[] argv) throws SimulationException {
        System.out.println("tellers   busy   average wait   left unserved");
        for (int tellers = 2; tellers <= 5; tellers++) {
            var result = simulate(tellers);
            System.out.printf("%7d %5.0f%% %7.0f s ± %-3.0f %7.1f%% ± %.1f%n", tellers,
                              100 * result.across("tellers", "utilization").mean(),
                              result.across("tellers", "averageWait").mean(),
                              result.across("tellers", "averageWait").halfWidth(0.95),
                              100 * result.across("left", "mean").mean(),
                              100 * result.across("left", "mean").halfWidth(0.95));
        }
        System.out.println();
        System.out.println(simulate(3).toText());
    }
}
