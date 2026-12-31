// SPDX-License-Identifier: AGPL-3.0-or-later
package agenttest;

import com.hellblazer.primeMover.agent.SimulationTransformerClassFileAPI;
import com.hellblazer.primeMover.annotations.Entity;
import com.hellblazer.primeMover.annotations.NonEvent;
import com.hellblazer.primeMover.classfile.SimulationTransform;
import com.hellblazer.primeMover.controllers.SimulationController;
import com.hellblazer.primeMover.runtime.Kairos;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class AgentEventParityTest {
    public interface Role {
        void submit(List<String> calls);
        void cancel(List<String> calls);

        static void utility(List<String> calls) {}
        private void helper(List<String> calls) {}
    }

    public interface ExtendedRole extends Role {}

    public abstract static class Base implements ExtendedRole {}

    @Entity(Role.class)
    public static class Worker extends Base {
        @Override
        public void submit(List<String> calls) {
            calls.add("submit");
        }

        @Override
        @NonEvent
        public void cancel(List<String> calls) {
            calls.add("cancel");
        }

        public void submit(ArrayList<String> calls) {
            calls.add("overload");
        }

        public void utility(List<String> calls) {
            calls.add("utility");
        }

        public void helper(List<String> calls) {
            calls.add("helper");
        }
    }

    @Test
    void inheritedRoleContractMatchesAtBuildAndLoadTime() throws Exception {
        var name = Worker.class.getName();
        var internal = name.replace('.', '/');
        var classes = Path.of(Worker.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        try (var build = new SimulationTransform(classes)) {
            var bytes = build.transformed(cm -> cm.getName().equals(name)).get(build.getScanner().getClass(name));
            assertNotNull(bytes);
            checkDispatch(new FixtureLoader().define(bytes));
        }

        var agent = new SimulationTransformerClassFileAPI();
        try (var stream = Worker.class.getResourceAsStream("/" + internal + ".class")) {
            assertNotNull(stream);
            var original = stream.readAllBytes();
            // A second defining loader must resolve its own copy of the role.
            for (int i = 0; i < 2; i++) {
                var loader = new FixtureLoader();
                var bytes = agent.transform(loader, internal, null, null, original);
                assertNotNull(bytes);
                checkDispatch(loader.define(bytes));
                assertTrue(loader.readRole);
            }
        }
    }

    private void checkDispatch(Class<?> type) throws Exception {
        try (var controller = new SimulationController()) {
            Kairos.setController(controller);
            var worker = (Role) type.getConstructor().newInstance();
            var calls = new ArrayList<String>();
            worker.submit(calls);
            assertTrue(calls.isEmpty(), "submit must wait for the event loop");
            worker.cancel(calls);
            type.getMethod("submit", ArrayList.class).invoke(worker, calls);
            type.getMethod("utility", List.class).invoke(worker, calls);
            type.getMethod("helper", List.class).invoke(worker, calls);
            assertEquals(List.of("cancel", "overload", "utility", "helper"), calls);
            controller.eventLoop();
            assertEquals(1, controller.getTotalEvents());
            assertEquals(List.of("cancel", "overload", "utility", "helper", "submit"), calls);
        } finally {
            Kairos.setController(null);
        }
    }

    private static class FixtureLoader extends ClassLoader {
        boolean readRole;

        FixtureLoader() {
            super(AgentEventParityTest.class.getClassLoader());
        }

        @Override
        public InputStream getResourceAsStream(String name) {
            if (name.equals(Role.class.getName().replace('.', '/') + ".class")) {
                readRole = true;
            }
            return super.getResourceAsStream(name);
        }

        Class<?> define(byte[] bytes) {
            return defineClass(null, bytes, 0, bytes.length);
        }
    }
}
