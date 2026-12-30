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
 * A client asks a server until it says yes, and waits twice as long after each refusal. Written with Prime Mover and,
 * for comparison, with a class for each kind of event. Both print the same. The numbers mark the same step in both.
 * <p>
 * One unit of time is a millisecond.
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
public class Retries {
    @Entity
    public static class Client {
        Server server = new Server();

        public void run() {
            var pause = 100;
            while (!server.ask()) {             // 1
                log("refused");
                Kronos.blockingSleep(pause);    // 2
                pause *= 2;                     // 2
            }
            log("accepted");                    // 3
        }
    }

    @Entity
    public static class Server {
        public boolean ask() {
            Kronos.blockingSleep(40);           // 1
            return Kronos.currentTime() > 500;  // 1
        }
    }

    private static void log(String what) {
        System.out.printf("%3d  %s%n", Kronos.currentTime(), what);
    }

    public static void main(String[] argv) throws SimulationException {
        Simulation.run(() -> new Client().run());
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

        record Ask(int pause) implements Event {
            public void actions() {
                var answer = new Answer(pause);
                answer.schedule(40);            // 1
            }
        }

        record Answer(int pause) implements Event {
            public void actions() {
                if (now > 500) {                // 1
                    log("accepted");            // 3
                    return;
                }
                log("refused");
                var next = new Ask(pause * 2);  // 2
                next.schedule(pause);           // 2
            }
        }

        private static void log(String what) {
            System.out.printf("%3d  %s%n", now, what);
        }

        public static void main(String[] argv) {
            now = 0;
            new Ask(100).schedule(0);
            while (!events.isEmpty()) {
                var next = events.poll();
                now = next.time();
                next.event().actions();
            }
        }
    }
}
