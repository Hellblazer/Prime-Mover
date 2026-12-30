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
import com.hellblazer.primeMover.desmoj.SimSignal;

/**
 * Pedestrians wait for a green light. Shows a {@link SimSignal}.
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
public class Crossing {
    @Entity
    public static class Pedestrian {
        private final String    name;
        private final SimSignal green;

        public Pedestrian(String name, SimSignal green) {
            this.name = name;
            this.green = green;
        }

        public void cross(int arrival, int patience) {
            Kronos.blockingSleep(arrival);
            var isGreen = green.await(patience);
            System.out.printf("%3d  %s %s%n", Kronos.currentTime(), name, isGreen ? "crosses" : "walks on");
        }
    }

    @Entity
    public static class Light {
        private final SimSignal green;

        public Light(SimSignal green) {
            this.green = green;
        }

        public void change() {
            Kronos.blockingSleep(45);
            green.signalAll();
        }
    }

    public static void main(String[] argv) throws SimulationException {
        Simulation.run(() -> {
            var green = new SimSignal();
            new Pedestrian("Ada", green).cross(0, 30);
            new Pedestrian("Ben", green).cross(20, 60);
            new Pedestrian("Cleo", green).cross(32, 60);
            new Light(green).change();
        });
    }
}
