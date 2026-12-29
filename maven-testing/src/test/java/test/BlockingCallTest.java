/*
 * Copyright (C) 2023 Hal Hildebrand. All rights reserved.
 *
 * This file is part of the Prime Mover Event Driven Simulation Framework.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package test;

import com.hellblazer.primeMover.annotations.Blocking;
import com.hellblazer.primeMover.annotations.Entity;
import com.hellblazer.primeMover.api.Kronos;
import com.hellblazer.primeMover.api.SimulationException;
import com.hellblazer.primeMover.controllers.SimulationController;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What the caller of a blocking event gets back, through classes transformed by the plugin.
 */
public class BlockingCallTest {
    static final List<Object> SEEN = new ArrayList<>();

    @Entity
    public static class Callee {
        public int anInt() {
            Kronos.blockingSleep(10);
            return 42;
        }

        public long aLong() {
            return 1L << 40;
        }

        public double aDouble() {
            return 1.5;
        }

        public float aFloat() {
            return 2.5f;
        }

        public boolean aBoolean() {
            return true;
        }

        public char aChar() {
            return 'x';
        }

        public String aString() {
            return "s";
        }

        public int[] anArray() {
            return new int[] { 7 };
        }

        public String aNull() {
            return null;
        }

        @Blocking
        public void fail() throws IOException {
            Kronos.blockingSleep(5);
            throw new IOException("callee");
        }

        @Blocking
        public void relay() throws IOException {
            fail();
        }
    }

    @Entity
    public static class Caller {
        private final Callee callee;

        public Caller(Callee callee) {
            this.callee = callee;
        }

        public void values() {
            SEEN.add(callee.anInt());
            SEEN.add(Kronos.currentTime());
            SEEN.add(callee.aLong());
            SEEN.add(callee.aDouble());
            SEEN.add(callee.aFloat());
            SEEN.add(callee.aBoolean());
            SEEN.add(callee.aChar());
            SEEN.add(callee.aString());
            SEEN.add(callee.anArray()[0]);
            SEEN.add(callee.aNull() == null);
        }

        public void catches() {
            try {
                callee.relay();
                SEEN.add("not thrown");
            } catch (IOException e) {
                SEEN.add(e.getMessage() + " @ " + Kronos.currentTime());
            }
            SEEN.add(callee.anInt());
        }

        public void doesNotCatch() throws IOException {
            callee.relay();
            SEEN.add("not thrown");
        }
    }

    private static SimulationController controller() {
        SEEN.clear();
        var controller = new SimulationController();
        Kronos.setController(controller);
        return controller;
    }

    @Test
    public void callerGetsTheReturnedValue() throws Exception {
        var controller = controller();
        new Caller(new Callee()).values();
        controller.eventLoop();
        assertEquals(List.of(42, 10L, 1L << 40, 1.5, 2.5f, true, 'x', "s", 7, true), SEEN);
    }

    @Test
    public void callerCanCatchWhatTheCalleeThrows() throws Exception {
        var controller = controller();
        new Caller(new Callee()).catches();
        controller.eventLoop();
        assertEquals(List.of("callee @ 5", 42), SEEN);
    }

    @Test
    public void uncaughtExceptionStillEndsTheRun() throws Exception {
        var controller = controller();
        new Caller(new Callee()).doesNotCatch();
        var e = assertThrows(SimulationException.class, controller::eventLoop);
        assertInstanceOf(IOException.class, e.getCause());
        assertEquals(List.of(), SEEN);
    }
}
