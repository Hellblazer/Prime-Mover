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
import com.hellblazer.primeMover.annotations.Event;
import com.hellblazer.primeMover.api.Kronos;
import com.hellblazer.primeMover.controllers.SimulationController;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Event methods that are synchronized, or that use the inner classes of generic classes, and the methods of Object.
 */
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
public class EventMethodFormsTest {
    static final List<Object> SEEN = new CopyOnWriteArrayList<>();

    public static class Outer<T> {
        public T value;

        public class Inner<Q> {
            public T outer() {
                return value;
            }

            public class Innermost {
            }
        }
    }

    @Entity
    public static class Locked {
        public synchronized int slow() {
            Kronos.blockingSleep(5);
            return 1;
        }

        public synchronized void quick() {
            SEEN.add("quick " + Thread.holdsLock(this));
        }

        public void call(Locked other) {
            SEEN.add(other.slow() + " @ " + Kronos.currentTime());
        }
    }

    @Entity
    public static class Generic {
        public Outer<String>.Inner<Integer>             field;
        public List<Outer<String>.Inner<?>.Innermost[]> nested;

        public void event(Outer<String>.Inner<? extends List<Integer>> argument) {
            Outer<String>.Inner<? extends List<Integer>> local = argument;
            SEEN.add(local.outer());
        }

        public Outer<String>.Inner<Integer> inner() {
            return field;
        }
    }

    @Entity
    public static class Marked {
        public void go() {
            packagePrivate();
            isPrivate(7);
            isProtected();
            unmarked();
            SEEN.add("blocking " + blocking() + " @ " + Kronos.currentTime());
        }

        @Event
        void packagePrivate() {
            SEEN.add("package");
        }

        @Event
        private void isPrivate(long argument) {
            SEEN.add("private " + argument);
        }

        @Event
        protected void isProtected() {
            SEEN.add("protected");
        }

        @Blocking
        private int blocking() {
            Kronos.sleep(3);
            return 3;
        }

        void unmarked() {
            SEEN.add("plain");
        }
    }

    public interface Other {
        void other();
    }

    @Entity(Runnable.class)
    public static class Runner implements Runnable, Other {
        @Override
        public void run() {
            SEEN.add("run");
        }

        @Override
        public void other() {
            SEEN.add("other");
        }
    }

    @Entity
    public static class Named {
        final String name;

        public Named(String name) {
            this.name = name;
        }

        @Override
        public String toString() {
            return "Named " + name;
        }

        @Override
        public int hashCode() {
            return name.hashCode();
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Named named && named.name.equals(name);
        }

        /** An overload, not the method of Object */
        public void equals(Named other) {
            SEEN.add(this + (equals((Object) other) ? " is " : " is not ") + other);
        }
    }

    @Entity
    public static class Slow {
        @Blocking
        @Override
        public String toString() {
            Kronos.blockingSleep(5);
            return "slow";
        }

        public void print() {
            SEEN.add(toString() + " @ " + Kronos.currentTime());
        }
    }

    public interface Printable {
        String toString();

        void print();
    }

    @Entity({ Printable.class })
    public static class Page implements Printable {
        @Override
        public String toString() {
            return "page";
        }

        @Override
        public void print() {
            SEEN.add(this + " printed");
        }
    }

    @AfterEach
    public void after() {
        Kronos.setController(null);
        SEEN.clear();
    }

    @Test
    public void synchronizedEventsDoNotHoldEachOtherUp() throws Exception {
        try (var controller = new SimulationController()) {
            Kronos.setController(controller);
            var locked = new Locked();
            locked.call(locked);
            locked.call(locked);
            locked.quick();
            controller.eventLoop();
        }
        assertEquals(List.of("quick false", "1 @ 5", "1 @ 5"), SEEN);
    }

    @Test
    public void theMethodsOfObjectAreNotEvents() throws Exception {
        // No controller is needed
        var named = new Named("a");
        assertEquals("Named a", named.toString());
        assertEquals(Set.of(named), new HashSet<>(List.of(named, new Named("a"))));
        assertEquals("page", new Page().toString());

        try (var controller = new SimulationController()) {
            Kronos.setController(controller);
            named.equals(new Named("b"));
            new Slow().print();
            new Page().print();
            assertEquals(List.of(), SEEN);
            controller.eventLoop();
        }
        assertEquals(List.of("Named a is not Named b", "page printed", "slow @ 5"), SEEN);
    }

    @Test
    public void innerClassesOfGenericClassesKeepTheirTypes() throws Exception {
        var outer = Outer.class.getName();
        assertEquals(outer + "<java.lang.String>$Inner<java.lang.Integer>",
                     Generic.class.getField("field").getGenericType().toString());
        assertEquals("java.util.List<" + outer + "<java.lang.String>$Inner<?>$Innermost[]>",
                     Generic.class.getField("nested").getGenericType().toString());
        for (var name : List.of("event", "event$event")) {
            assertEquals(outer + "<java.lang.String>$Inner<? extends java.util.List<java.lang.Integer>>",
                         Generic.class.getDeclaredMethod(name, Outer.Inner.class)
                                      .getGenericParameterTypes()[0].toString());
        }
        assertEquals(outer + "<java.lang.String>$Inner<java.lang.Integer>",
                     Generic.class.getMethod("inner").getGenericReturnType().toString());

        try (var controller = new SimulationController()) {
            Kronos.setController(controller);
            var strings = new Outer<String>();
            strings.value = "x";
            new Generic().event(strings.new Inner<>());
            controller.eventLoop();
        }
        assertEquals(List.of("x"), SEEN);
    }

    @Test
    public void markedMethodsAreEventsWhateverTheirVisibility() throws Exception {
        SEEN.clear();
        try (var controller = new SimulationController()) {
            Kronos.setController(controller);
            new Marked().go();
            controller.eventLoop();
        }
        assertEquals("plain", SEEN.getFirst());
        assertEquals(Set.of("plain", "package", "private 7", "protected", "blocking 3 @ 3"), Set.copyOf(SEEN));
        assertTrue(java.lang.reflect.Modifier.isPrivate(
        Marked.class.getDeclaredMethod("isPrivate", long.class).getModifiers()));
    }

    @Test
    public void anInterfaceOfTheJdkCanBeAnEntityInterface() throws Exception {
        SEEN.clear();
        try (var controller = new SimulationController()) {
            Kronos.setController(controller);
            var runner = new Runner();
            runner.run();
            runner.other();
            assertEquals(List.of("other"), SEEN);
            controller.eventLoop();
        }
        assertEquals(List.of("other", "run"), SEEN);
    }

    @Test
    public void mainClassesAreNotCopiedToTheTestClasses() {
        assertEquals("classes", java.nio.file.Path.of(testClasses.Driver.class.getProtectionDomain()
                                                                              .getCodeSource()
                                                                              .getLocation()
                                                                              .getPath()).getFileName().toString());
    }
}
