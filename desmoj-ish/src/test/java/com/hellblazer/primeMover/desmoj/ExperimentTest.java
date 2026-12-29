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

import com.hellblazer.primeMover.annotations.Entity;
import com.hellblazer.primeMover.api.Kronos;
import com.hellblazer.primeMover.api.SimulationException;
import com.hellblazer.primeMover.desmoj.random.ContinuousDistribution;
import com.hellblazer.primeMover.desmoj.random.Erlang;
import com.hellblazer.primeMover.desmoj.random.Exponential;
import com.hellblazer.primeMover.desmoj.stats.Tally;
import com.hellblazer.primeMover.runtime.Kairos;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.NoSuchElementException;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Runs models as a user writes them, transformed by the Maven plugin, and compares them with queueing theory.
 */
public class ExperimentTest {

    @Entity
    public static class Customer {
        private final Resource               servers;
        private final ContinuousDistribution service;
        private final Tally                  stays;

        public Customer(Resource servers, ContinuousDistribution service, Tally stays) {
            this.servers = servers;
            this.service = service;
            this.stays = stays;
        }

        public void visit() {
            var arrival = Kronos.currentTime();
            try (var token = servers.acquire()) {
                Kronos.blockingSleep(service.sampleDuration());
            }
            stays.add(Kronos.currentTime() - arrival);
        }
    }

    @Entity
    public static class Door {
        private final Resource               servers;
        private final ContinuousDistribution between;
        private final ContinuousDistribution service;
        private final Tally                  stays;

        public Door(Resource servers, ContinuousDistribution between, ContinuousDistribution service, Tally stays) {
            this.servers = servers;
            this.between = between;
            this.service = service;
            this.stays = stays;
        }

        public void open() {
            while (true) {
                Kronos.blockingSleep(between.sampleDuration());
                new Customer(servers, service, stays).visit();
            }
        }
    }

    /** Time for 4,000 customers */
    private static final long LONG = 4_000_000;

    /** One customer comes every 1000 on average */
    private static ExperimentResult queue(int servers, double service, int phases, long until) throws Exception {
        return Experiment.newBuilder()
                         .name("queue")
                         .seed(4711)
                         .warmUp(LONG / 10)
                         .until(until)
                         .replications(10)
                         .build()
                         .run(run -> new Door(run.observe(new Resource("servers", servers)),
                                              new Exponential(1000, run.seed("arrivals")),
                                              new Erlang(phases, service, run.seed("service")),
                                              run.observe(new Tally("stays"))).open());
    }

    /** The 99.9% interval has to hold the value, and to be narrow enough to mean something */
    private static void assertAgrees(double expected, Tally actual) {
        var halfWidth = actual.halfWidth(0.999);
        assertEquals(10, actual.count());
        assertEquals(expected, actual.mean(), halfWidth, actual.name());
        assertTrue(halfWidth < 0.25 * expected, actual.name() + " ± " + halfWidth);
    }

    @Test
    public void aSingleServerAgreesWithTheory() throws Exception {
        // M/M/1 with a load of 0.6: 0.9 wait on average, for 1.5 service times
        var result = queue(1, 600, 1, LONG);
        assertAgrees(0.6, result.across("servers", "utilization"));
        assertAgrees(0.9, result.across("servers", "averageWaiting"));
        assertAgrees(900, result.across("servers", "averageWait"));
        assertAgrees(1500, result.across("stays", "mean"));
    }

    @Test
    public void severalServersAgreeWithTheory() throws Exception {
        // M/M/2 with a load of 0.6, by the Erlang C formula
        var a = 1.2;
        var last = a * a / 2 / (1 - 0.6);
        var waits = last / (1 + a + last);
        var result = queue(2, 1200, 1, LONG);
        assertAgrees(0.6, result.across("servers", "utilization"));
        assertAgrees(waits * 1200 / (2 * (1 - 0.6)), result.across("servers", "averageWait"));
    }

    @Test
    public void steadierServiceAgreesWithTheory() throws Exception {
        // M/E4/1 with a load of 0.6, by the Pollaczek-Khinchine formula
        assertAgrees(900 * (1 + 0.25) / 2, queue(1, 600, 4, LONG).across("servers", "averageWait"));
    }

    @Test
    public void theSameSeedGivesTheSameResult() throws Exception {
        var until = LONG / 10 + 50_000;
        var once = queue(1, 600, 1, until);
        assertEquals(once.toJson(), queue(1, 600, 1, until).toJson());
        assertNotEquals(once.reports().get(0).get("stays", "mean"), once.reports().get(1).get("stays", "mean"));
        assertEquals(LONG / 10, once.reports().getFirst().start());
        assertEquals(until, once.reports().getFirst().end());
        assertTrue(once.toText().contains("±"));
        assertThrows(NoSuchElementException.class, () -> once.across("servers", "nothing"));
    }

    @Test
    public void theEndCountsAndClosingDoesNot() throws Exception {
        var released = new ArrayList<Long>();
        var result = Experiment.newBuilder().until(100).build().run(run -> {
            var resource = run.observe(new Resource("r", 1));
            Kairos.runAt(() -> {
                try (var token = resource.acquire()) {
                    Kairos.blockingSleep(1000);
                } finally {
                    released.add(Kairos.currentTime());
                }
            }, 50);
        });
        assertEquals(0.5, result.across("r", "utilization").mean());
        assertEquals(1.0, result.across("r", "inUse").mean());
        assertEquals(100, result.reports().getFirst().end());
        assertEquals(1, released.size());
    }

    @Test
    public void aModelCanEndItself() throws Exception {
        var result = Experiment.newBuilder().until(100).build().run(run -> {
            run.observe(new Resource("r", 1));
            Kairos.endSimulationAt(30);
        });
        assertEquals(30, result.reports().getFirst().end());
    }

    @Test
    public void theThreadGetsItsControllerBack() throws Exception {
        Experiment.newBuilder().build().run(run -> assertSame(run.controller(), Kairos.queryController()));
        assertNull(Kairos.queryController());
        assertThrows(SimulationException.class, () -> Experiment.newBuilder().build().run(run -> Kairos.run(() -> {
            throw new IllegalArgumentException("wrong");
        })));
        assertNull(Kairos.queryController());
    }

    @Test
    public void mistakesAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> Experiment.newBuilder().warmUp(10).until(10).build());
        assertThrows(IllegalArgumentException.class, () -> Experiment.newBuilder().replications(0));
        assertThrows(IllegalArgumentException.class, () -> Experiment.newBuilder().build().run(run -> {
            run.observe(new Tally("same"));
            run.observe(new Tally("same"));
        }));
    }

    @Test
    public void aPartCanBeInSomeReplicationsOnly() throws Exception {
        var result = Experiment.newBuilder().until(100).replications(3).build().run(run -> {
            if (run.replication() > 0) {
                run.observe(new Resource("r", 1));
            }
        });
        assertEquals(2, result.across("r", "utilization").count());
        assertTrue(result.toText().contains("utilization"));
    }
}
