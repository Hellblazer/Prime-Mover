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
import com.hellblazer.primeMover.desmoj.SimCondition;

/**
 * A doctor waits for the result of a test. Shows a {@link SimCondition}, which is a signal with a value.
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
public class Laboratory {
    @Entity
    public static class Doctor {
        private final SimCondition<Double> result;

        public Doctor(SimCondition<Double> result) {
            this.result = result;
        }

        public void treat() {
            var glucose = result.await();
            System.out.printf("%3d  glucose is %.1f%n", Kronos.currentTime(), glucose);
        }
    }

    @Entity
    public static class Technician {
        private final SimCondition<Double> result;

        public Technician(SimCondition<Double> result) {
            this.result = result;
        }

        public void test() {
            Kronos.blockingSleep(25);
            result.signal(5.4);
        }
    }

    public static void main(String[] argv) throws SimulationException {
        Simulation.run(() -> {
            var result = new SimCondition<Double>();
            new Doctor(result).treat();
            new Technician(result).test();
        });
    }
}
