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
package agenttest;

import com.hellblazer.primeMover.agent.SimulationTransformerClassFileAPI;
import com.hellblazer.primeMover.annotations.Blocking;
import com.hellblazer.primeMover.annotations.Entity;
import com.hellblazer.primeMover.annotations.Event;
import com.hellblazer.primeMover.annotations.NonEvent;
import com.hellblazer.primeMover.annotations.Transformed;
import com.hellblazer.primeMover.controllers.SimulationController;
import com.hellblazer.primeMover.runtime.Kairos;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Runs entities that the agent's transformer has transformed as they were loaded.
 * The agent skips its own package, so this is in another.
 */
public class AgentEntityTest {
    public static final List<String> SEEN = new CopyOnWriteArrayList<>();

    public interface Ping {
        void ping();
    }

    @Entity({ Ping.class })
    public static class Impl implements Ping {
        @Override
        public void ping() {
            SEEN.add("ping");
        }

        public void notAnEvent() {
            SEEN.add("notAnEvent");
        }

        @Event
        @Override
        public String toString() {
            return "event";
        }
    }

    @Entity({ Ping.class })
    public static class SubImpl extends Impl {
        @Override
        public void ping() {
            SEEN.add("sub");
            super.ping();
        }

        /** Not marked, so not an event */
        @Override
        public String toString() {
            return "SubImpl";
        }

        @NonEvent
        public void plain() {
            SEEN.add("plain");
        }
    }

    public static class NotAnEntity {
        @Blocking
        public void blocking() {
            SEEN.add("called");
        }
    }

    /** Cannot be transformed: the event's body needs the name of the other method */
    @Entity
    public static class Refused {
        public void foo() {
        }

        void foo$event() {
        }
    }

    public static class Scenario implements Runnable {
        @Override
        public void run() {
            var impl = new SubImpl();
            impl.ping();
            impl.notAnEvent();
            impl.plain();
            SEEN.add(impl.toString());
            new NotAnEntity().blocking();
            SEEN.add("end of scenario");
        }
    }

    /** Defines this test's nested classes through the transformer, as the JVM does with an agent */
    private static class AgentLoader extends ClassLoader {
        private final SimulationTransformerClassFileAPI transformer = new SimulationTransformerClassFileAPI();

        AgentLoader() {
            super(AgentEntityTest.class.getClassLoader());
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                if (!name.startsWith(AgentEntityTest.class.getName() + "$")) {
                    return super.loadClass(name, resolve);
                }
                var loaded = findLoadedClass(name);
                if (loaded != null) {
                    return loaded;
                }
                var internalName = name.replace('.', '/');
                try (var in = getResourceAsStream(internalName + ".class")) {
                    var original = in.readAllBytes();
                    var transformed = transformer.transform(this, internalName, null, null, original);
                    var bytes = transformed == null ? original : transformed;
                    return defineClass(name, bytes, 0, bytes.length);
                } catch (java.io.IOException e) {
                    throw new ClassNotFoundException(name, e);
                }
            }
        }
    }

    @Test
    void eventsAreTheSameAsWithTheMavenPlugin() throws Exception {
        SEEN.clear();
        var loader = new AgentLoader();
        var controller = new SimulationController();
        Kairos.setController(controller);

        var scenario = (Runnable) loader.loadClass(Scenario.class.getName()).getConstructor().newInstance();
        scenario.run();
        assertEquals(List.of("notAnEvent", "plain", "SubImpl", "called", "end of scenario"), SEEN);

        SEEN.clear();
        controller.eventLoop();
        assertEquals(List.of("sub", "ping"), SEEN);
    }

    @Test
    void onlyEntitiesBecomeEntities() throws Exception {
        var loader = new AgentLoader();
        assertTrue(loader.loadClass(Impl.class.getName()).isAnnotationPresent(Transformed.class));
        assertFalse(loader.loadClass(NotAnEntity.class.getName()).isAnnotationPresent(Transformed.class));
    }

    @Test
    void anEntityThatCannotBeTransformedDoesNotLoad() {
        assertThrows(ClassFormatError.class, () -> new AgentLoader().loadClass(Refused.class.getName()));
    }
}
