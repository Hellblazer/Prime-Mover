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
import com.hellblazer.primeMover.annotations.NonEvent;
import com.hellblazer.primeMover.api.Kronos;
import com.hellblazer.primeMover.api.SimulationException;
import com.hellblazer.primeMover.controllers.RealTimeController;
import com.hellblazer.primeMover.controllers.SteppingController;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Three ways for an application to run a model: at once, event by event, and against the wall clock.
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
public class Embedded {
    /** A machine that makes one part every 95 simulated seconds */
    @Entity
    public static class Press {
        private int made = 0;

        public void produce(int parts) {
            for (int i = 0; i < parts; i++) {
                Kronos.blockingSleep(95);
                made++;
            }
        }

        // Read by the application, so not an event
        @NonEvent
        public int made() {
            return made;
        }
    }

    /** Answers a caller outside the simulation */
    @Entity
    public static class Gate {
        public void open(CompletableFuture<String> opened) {
            Kronos.blockingSleep(TimeUnit.MILLISECONDS.toNanos(50));
            opened.complete("open");
        }
    }

    /** At once: how much is made in a shift? */
    public static int partsPerShift(int minutes) throws SimulationException {
        var press = new Press();
        Simulation.run(() -> press.produce(1_000), minutes * 60L);
        return press.made();
    }

    /** Event by event, with the application in between */
    public static void watch() throws Exception {
        var press = new Press();
        try (var controller = new SteppingController()) {
            controller.run(() -> press.produce(2));
            while (controller.stepOne()) {
                System.out.printf("%3d  %d made%n",
                                  controller.getCurrentTime(), press.made());
            }
        }
    }

    /** Against the wall clock, with calls from other threads. Times are nanoseconds. */
    public static String openGate() throws Exception {
        try (var controller = new RealTimeController("gate")) {
            controller.start();
            var gate = new Gate();
            var opened = new CompletableFuture<String>();
            controller.submit(() -> gate.open(opened));
            return opened.get(10, TimeUnit.SECONDS);
        }
    }

    public static void main(String[] argv) throws Exception {
        System.out.printf("%d parts in eight hours%n", partsPerShift(480));
        watch();
        System.out.println("The gate is " + openGate());
    }
}
