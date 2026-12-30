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
import com.hellblazer.primeMover.desmoj.Stock;

/**
 * Vehicles draw fuel from a tank, and a tanker fills it up. Shows a {@link Stock}, in which a small request can go ahead
 * of a large one.
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
public class FuelStation {
    @Entity
    public static class Vehicle {
        private final String name;
        private final Stock  tank;

        public Vehicle(String name, Stock tank) {
            this.name = name;
            this.tank = tank;
        }

        public void refuel(int litres) {
            tank.withdraw(litres);
            System.out.printf("%3d  %s has %d litres, %d left%n", Kronos.currentTime(), name, litres, tank.level());
        }
    }

    @Entity
    public static class Tanker {
        private final Stock tank;

        public Tanker(Stock tank) {
            this.tank = tank;
        }

        public void deliver() {
            Kronos.blockingSleep(60);
            tank.deposit(500);
            System.out.printf("%3d  tanker is empty%n", Kronos.currentTime());
        }
    }

    public static void main(String[] argv) throws SimulationException {
        Simulation.run(() -> {
            var tank = new Stock("tank", 600, 100);
            new Vehicle("lorry", tank).refuel(300);
            new Vehicle("car", tank).refuel(40);
            new Tanker(tank).deliver();
        });
    }
}
