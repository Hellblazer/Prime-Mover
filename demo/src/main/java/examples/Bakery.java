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
import com.hellblazer.primeMover.desmoj.Bin;

/**
 * A baker puts loaves on a shelf that holds two, and a shopkeeper takes them off. Shows a {@link Bin}, which makes the
 * baker wait while it is full, and the shopkeeper while it is empty.
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
public class Bakery {
    @Entity
    public static class Baker {
        private final Bin<String> shelf;

        public Baker(Bin<String> shelf) {
            this.shelf = shelf;
        }

        public void bake() {
            for (var loaf : new String[] { "rye", "wheat", "spelt", "oat" }) {
                Kronos.blockingSleep(5);
                shelf.put(loaf);
                System.out.printf("%3d  %s is on the shelf%n", Kronos.currentTime(), loaf);
            }
        }
    }

    @Entity
    public static class Shopkeeper {
        private final Bin<String> shelf;

        public Shopkeeper(Bin<String> shelf) {
            this.shelf = shelf;
        }

        public void sell() {
            Kronos.blockingSleep(7);
            while (true) {
                var loaf = shelf.poll(30);
                if (loaf == null) {
                    System.out.printf("%3d  closed%n", Kronos.currentTime());
                    return;
                }
                System.out.printf("%3d  %s is sold%n", Kronos.currentTime(), loaf);
                Kronos.blockingSleep(20);
            }
        }
    }

    public static void main(String[] argv) throws SimulationException {
        Simulation.run(() -> {
            var shelf = new Bin<String>("shelf", 2);
            new Baker(shelf).bake();
            new Shopkeeper(shelf).sell();
        });
    }
}
