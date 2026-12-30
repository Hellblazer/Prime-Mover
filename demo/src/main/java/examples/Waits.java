/**
 * Copyright (C) 2026 Hal Hildebrand. All rights reserved.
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

package examples;

import com.hellblazer.primeMover.annotations.Entity;
import com.hellblazer.primeMover.api.Kronos;
import com.hellblazer.primeMover.api.SimulationException;
import com.hellblazer.primeMover.desmoj.Experiment;
import com.hellblazer.primeMover.desmoj.Resource;
import com.hellblazer.primeMover.desmoj.random.ContinuousDistribution;
import com.hellblazer.primeMover.desmoj.random.Exponential;
import com.hellblazer.primeMover.desmoj.stats.Histogram;

/**
 * How are the waits at a counter spread? Shows a {@link Histogram}. The documentation draws what this prints.
 * <p>
 * One unit of time is a second.
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
public class Waits {
    @Entity
    public static class Customer {
        private final Resource  counter;
        private final Histogram waits;

        public Customer(Resource counter, Histogram waits) {
            this.counter = counter;
            this.waits = waits;
        }

        public void visit(long service) {
            var arrival = Kronos.currentTime();
            try (var token = counter.acquire()) {
                waits.add(Kronos.currentTime() - arrival);
                Kronos.blockingSleep(service);
            }
        }
    }

    @Entity
    public static class Entrance {
        private final Resource               counter;
        private final Histogram              waits;
        private final ContinuousDistribution between;
        private final ContinuousDistribution service;

        public Entrance(Resource counter, Histogram waits, ContinuousDistribution between,
                        ContinuousDistribution service) {
            this.counter = counter;
            this.waits = waits;
            this.between = between;
            this.service = service;
        }

        public void open() {
            while (true) {
                Kronos.blockingSleep(between.sampleDuration());
                new Customer(counter, waits).visit(service.sampleDuration());
            }
        }
    }

    /**
     * One long run, after a warm-up. A customer comes every 100 seconds on average, and is served in 80.
     */
    public static Histogram simulate() throws SimulationException {
        var observed = new Histogram[1];
        Experiment.newBuilder().seed(42).warmUp(100_000).until(5_100_000).build().run(run -> {
            var counter = new Resource("counter", 1);
            var waits = run.observe(new Histogram("waits", 0, 1200, 24));
            observed[0] = waits;
            new Entrance(counter, waits, new Exponential(100, run.seed("arrivals")),
                         new Exponential(80, run.seed("service"))).open();
        });
        return observed[0];
    }

    public static void main(String[] argv) throws SimulationException {
        var waits = simulate();
        System.out.printf("%d customers%n", waits.count());
        System.out.printf("mean    %4.0f s%n", waits.mean());
        System.out.printf("median  %4.0f s%n", waits.quantile(0.5));
        System.out.printf("95%%     %4.0f s%n", waits.quantile(0.95));
    }
}
