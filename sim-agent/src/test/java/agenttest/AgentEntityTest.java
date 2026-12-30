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

import com.hellblazer.primeMover.agent.SimAgent;
import com.hellblazer.primeMover.agent.SimulationTransformerClassFileAPI;
import com.hellblazer.primeMover.annotations.Blocking;
import com.hellblazer.primeMover.annotations.Entity;
import com.hellblazer.primeMover.annotations.Event;
import com.hellblazer.primeMover.annotations.NonEvent;
import com.hellblazer.primeMover.annotations.Transformed;
import com.hellblazer.primeMover.controllers.SimulationController;
import com.hellblazer.primeMover.runtime.Kairos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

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

    /** Run in a JVM with the agent, which must refuse the entity */
    public static class LoadRefused {
        public static void main(String[] args) {
            try {
                new Refused().foo();
                System.out.println("The entity ran");
            } catch (ClassFormatError e) {
                System.out.println("The entity did not load");
            }
        }
    }

    /** With a real agent, because the JVM decides what to do with what a transformer returns */
    @Test
    void anEntityThatCannotBeTransformedDoesNotLoad(@TempDir Path dir) throws Exception {
        var manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().putValue("Premain-Class", SimAgent.class.getName());
        manifest.getMainAttributes().putValue("Can-Retransform-Classes", "true");
        var agent = dir.resolve("agent.jar");
        new JarOutputStream(Files.newOutputStream(agent), manifest).close();
        var output = dir.resolve("output").toFile();
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                                         "-javaagent:" + agent, "-cp", System.getProperty("java.class.path"),
                                         LoadRefused.class.getName())
        .redirectErrorStream(true).redirectOutput(output).start();
        try {
            assertTrue(process.waitFor(60, TimeUnit.SECONDS), "still running");
        } finally {
            process.destroyForcibly();
        }
        var text = Files.readString(output.toPath());
        assertTrue(text.contains("The entity did not load"), text);
        assertFalse(text.contains("The entity ran"), text);
        assertTrue(text.contains("Entity transformation failed"), text);
    }
}
