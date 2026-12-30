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

import java.util.Comparator;
import java.util.PriorityQueue;

/**
 * Clients that try again until a server accepts their order, written with Prime Mover and, for comparison, with a class
 * for each kind of event. Both print the same.
 * <p>
 * One unit of time is a millisecond.
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
public class Retries {
    @Entity
    public static class Client {
        private final Server server;

        public Client(Server server) {
            this.server = server;
        }

        public void send(String order) {
            var pause = 100;
            while (!server.accept(order)) {
                log(order + " refused");
                Kronos.blockingSleep(pause);
                pause *= 2;
            }
            log(order + " accepted");
        }

        private void log(String what) {
            System.out.printf("%4d  %s%n", Kronos.currentTime(), what);
        }
    }

    @Entity
    public static class Server {
        public boolean accept(String order) {
            Kronos.blockingSleep(40);
            return Kronos.currentTime() > 500;
        }
    }

    public static void main(String[] argv) throws SimulationException {
        Simulation.run(() -> {
            var client = new Client(new Server());
            client.send("Tea");
            Kronos.sleep(60);
            client.send("Coffee");
        });
    }

    /** The same model without Prime Mover, on an event list as small as can be */
    public static class WithEventClasses {
        interface Event {
            void actions();

            default void schedule(long delay) {
                events.add(new Entry(now + delay, posted++, this));
            }
        }

        private record Entry(long time, long number, Event event) {
        }

        private static final PriorityQueue<Entry> events = new PriorityQueue<>(
        Comparator.comparingLong(Entry::time).thenComparingLong(Entry::number));
        private static       long                 now;
        private static       long                 posted;

        record Request(String order, int pause) implements Event {
            public void actions() {
                new Reply(order, pause).schedule(40);
            }
        }

        record Reply(String order, int pause) implements Event {
            public void actions() {
                if (now > 500) {
                    log(order + " accepted");
                } else {
                    log(order + " refused");
                    new Request(order, pause * 2).schedule(pause);
                }
            }
        }

        private static void log(String what) {
            System.out.printf("%4d  %s%n", now, what);
        }

        public static void main(String[] argv) {
            now = 0;
            new Request("Tea", 100).schedule(0);
            new Request("Coffee", 100).schedule(60);
            while (!events.isEmpty()) {
                var next = events.poll();
                now = next.time();
                next.event().actions();
            }
        }
    }
}
