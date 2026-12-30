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
import com.hellblazer.primeMover.annotations.Blocking;
import com.hellblazer.primeMover.annotations.Entity;
import com.hellblazer.primeMover.api.Kronos;
import com.hellblazer.primeMover.api.SimulationException;

/**
 * The three kinds of event method, and what each means for the caller. The architecture page of the documentation shows
 * what the transform makes of them.
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
public class TicketOffice {
    @Entity
    public static class Clerk {
        public void greet(String name) {
            say("clerk: hello, " + name);
        }

        public int price(String to) {
            Kronos.blockingSleep(2);
            return to.length() * 3;
        }

        @Blocking
        public void print(String to) {
            Kronos.blockingSleep(1);
            say("clerk: one ticket to " + to);
        }
    }

    @Entity
    public static class Traveller {
        private final Clerk clerk;

        public Traveller(Clerk clerk) {
            this.clerk = clerk;
        }

        public void buy(String to) {
            clerk.greet("Ada");
            say("Ada: to " + to + ", please");
            int price = clerk.price(to);
            say("Ada: here is " + price);
            clerk.print(to);
            say("Ada: thanks");
        }
    }

    static void say(String what) {
        System.out.printf("%d  %s%n", Kronos.currentTime(), what);
    }

    public static void main(String[] argv) throws SimulationException {
        Simulation.run(() -> new Traveller(new Clerk()).buy("Summit"));
    }
}
