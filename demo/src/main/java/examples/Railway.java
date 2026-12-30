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

import com.hellblazer.primeMover.Simulation;
import com.hellblazer.primeMover.annotations.Entity;
import com.hellblazer.primeMover.api.Kronos;
import com.hellblazer.primeMover.api.SimulationException;

import java.util.List;

/**
 * Five trains on one line. Each is written as if it had the clock to itself. The home page of the documentation draws
 * what this prints.
 * <p>
 * One unit of time is a minute.
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
public class Railway {
    /** A run from the station before to this one, and the stop there */
    public record Leg(Station to, int minutes, int stop) {
    }

    @Entity
    public static class Train {
        private final String    name;
        private final List<Leg> route;

        public Train(String name, List<Leg> route) {
            this.name = name;
            this.route = route;
        }

        public void run(Station from, int departure) {
            Kronos.blockingSleep(departure);
            from.departed(name);
            for (var leg : route) {
                Kronos.blockingSleep(leg.minutes());
                leg.to().arrived(name);
                if (leg.stop() > 0) {
                    Kronos.blockingSleep(leg.stop());
                    leg.to().departed(name);
                }
            }
        }
    }

    @Entity
    public static class Station {
        private final String name;

        public Station(String name) {
            this.name = name;
        }

        public void arrived(String train) {
            log(train, "arrives");
        }

        public void departed(String train) {
            log(train, "departs");
        }

        private void log(String train, String what) {
            System.out.printf("%d,%s,%s,%s%n", Kronos.currentTime(), train, what, name);
        }
    }

    public static void main(String[] argv) throws SimulationException {
        System.out.println("time,train,event,station");
        Simulation.run(() -> {
            var harbour = new Station("Harbour");
            var market = new Station("Market");
            var junction = new Station("Junction");
            var mill = new Station("Mill");
            var summit = new Station("Summit");

            // The slow train waits at Junction, where the fast one overtakes it
            var slowUp = List.of(new Leg(market, 9, 2), new Leg(junction, 14, 12), new Leg(mill, 11, 2),
                                 new Leg(summit, 12, 0));
            var slowDown = List.of(new Leg(mill, 11, 2), new Leg(junction, 11, 3), new Leg(market, 13, 2),
                                   new Leg(harbour, 9, 0));
            new Train("Local 1", slowUp).run(harbour, 0);
            new Train("Express", List.of(new Leg(junction, 13, 1), new Leg(summit, 14, 0))).run(harbour, 15);
            new Train("Local 2", slowDown).run(summit, 5);
            new Train("Mail", List.of(new Leg(junction, 15, 4), new Leg(harbour, 15, 0))).run(summit, 34);
            new Train("Local 3", slowUp).run(harbour, 38);
        });
    }
}
