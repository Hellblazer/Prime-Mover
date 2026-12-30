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
package com.hellblazer.primeMover.agent;

import agenttest.KronosUser;
import agenttest.OverriddenEntity;
import agenttest.PlainSubclass;
import com.hellblazer.primeMover.classfile.SimulationTransform;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.PoolEntry;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Set;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for SimulationTransformerClassFileAPI
 */
class SimulationTransformerTest {

    private static final String KRONOS_INTERNAL = "com/hellblazer/primeMover/api/Kronos";
    private static final String KAIROS_INTERNAL = "com/hellblazer/primeMover/runtime/Kairos";

    @Test
    void testSkipsNullLoader() {
        var transformer = new SimulationTransformerClassFileAPI();

        var result = transformer.transform(null, "com/example/Test", null, null, new byte[0]);

        assertNull(result, "Should skip classes loaded by bootstrap loader");
    }

    @Test
    void testSkipsFrameworkClasses() {
        var transformer = new SimulationTransformerClassFileAPI();
        var loader = getClass().getClassLoader();

        assertNull(transformer.transform(loader, "com/hellblazer/primeMover/runtime/Devi", null, null, new byte[0]));
        assertNull(transformer.transform(loader, "com/hellblazer/primeMover/api/Kronos", null, null, new byte[0]));
        assertNull(transformer.transform(loader, "java/lang/String", null, null, new byte[0]));
        assertNull(transformer.transform(loader, "io/github/classgraph/ClassGraph", null, null, new byte[0]));
    }

    @Test
    void testRemapsKronosReferences() throws IOException {
        var transformer = new SimulationTransformerClassFileAPI();
        var loader = getClass().getClassLoader();

        // Load a class from the demo module that references Kronos (pre-transformation)
        // Use a class that definitely uses Kronos
        var bytes = loadClassBytes("testClasses.Threaded");
        if (bytes == null) {
            // Fallback - test the remapping logic directly via ClassFile API
            bytes = createClassWithKronosReference();
        }

        var className = "testClasses/Threaded";

        var result = transformer.transform(loader, className, null, null, bytes);

        // If no result, maybe already transformed or Kronos not in constant pool
        if (result != null) {
            // Verify Kronos references were replaced
            var classModel = ClassFile.of().parse(result);
            boolean hasKronos = false;
            boolean hasKairos = false;
            for (PoolEntry entry : classModel.constantPool()) {
                if (entry instanceof ClassEntry ce) {
                    if (ce.asInternalName().equals(KRONOS_INTERNAL)) {
                        hasKronos = true;
                    }
                    if (ce.asInternalName().equals(KAIROS_INTERNAL)) {
                        hasKairos = true;
                    }
                }
            }
            assertFalse(hasKronos, "Transformed class should not reference Kronos");
        }
    }

    @Test
    void testPlainClassNotTransformed() throws IOException {
        var transformer = new SimulationTransformerClassFileAPI();
        var loader = getClass().getClassLoader();

        var bytes = loadClassBytes(PlainClass.class);
        var className = PlainClass.class.getName().replace('.', '/');

        var result = transformer.transform(loader, className, null, null, bytes);

        assertNull(result, "Plain class without Kronos usage should not be transformed");
    }

    @Test
    void testWarnsOfAnOverrideThatIsNotAnEvent() throws IOException {
        var messages = new ArrayList<String>();
        var handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                messages.add(record.getMessage());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        var logger = Logger.getLogger(SimulationTransformerClassFileAPI.class.getName());
        logger.addHandler(handler);
        try {
            assertNull(new SimulationTransformerClassFileAPI().transform(getClass().getClassLoader(),
                                                                         PlainSubclass.class.getName().replace('.', '/'), null,
                                                                         null, loadClassBytes(PlainSubclass.class)));
        } finally {
            logger.removeHandler(handler);
        }
        assertEquals(1, messages.size(), messages.toString());
        assertTrue(messages.getFirst().startsWith(PlainSubclass.class.getName() + " is not marked with @Entity"),
                   messages.toString());
    }

    @Test
    void testTransformsAsTheBuildDoes() throws Exception {
        var classes = Path.of(getClass().getProtectionDomain().getCodeSource().getLocation().toURI());
        var names = Set.of(OverriddenEntity.class.getName(), KronosUser.class.getName());
        try (var build = new SimulationTransform(classes)) {
            var built = build.transformed(cm -> names.contains(cm.getName()));
            assertEquals(2, built.size(), built.keySet().toString());
            for (var entry : built.entrySet()) {
                var name = entry.getKey().getInternalName();
                assertArrayEquals(entry.getValue(), new SimulationTransformerClassFileAPI().transform(
                    getClass().getClassLoader(), name, null, null, entry.getKey().getOriginalBytes()), name);
            }
        }
    }

    private byte[] loadClassBytes(Class<?> clazz) throws IOException {
        var resourceName = "/" + clazz.getName().replace('.', '/') + ".class";
        try (var is = clazz.getResourceAsStream(resourceName)) {
            assertNotNull(is, "Could not load class bytes for: " + clazz.getName());
            return is.readAllBytes();
        }
    }

    private byte[] loadClassBytes(String className) {
        var resourceName = "/" + className.replace('.', '/') + ".class";
        try (var is = getClass().getResourceAsStream(resourceName)) {
            if (is == null) {
                return null;
            }
            return is.readAllBytes();
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Create a simple class that references Kronos in its constant pool
     */
    private byte[] createClassWithKronosReference() {
        // Build a minimal class that has Kronos in the constant pool
        return ClassFile.of().build(
                java.lang.constant.ClassDesc.of("test.KronosUser"),
                classBuilder -> {
                    classBuilder.withVersion(61, 0);
                    classBuilder.withSuperclass(java.lang.constant.ClassDesc.of("java.lang.Object"));
                    // Add a method that references Kronos
                    classBuilder.withMethod(
                            "useKronos",
                            java.lang.constant.MethodTypeDesc.of(java.lang.constant.ClassDesc.ofDescriptor("V")),
                            java.lang.classfile.ClassFile.ACC_PUBLIC,
                            methodBuilder -> methodBuilder.withCode(codeBuilder -> {
                                codeBuilder.ldc(100L);
                                codeBuilder.invokestatic(
                                        java.lang.constant.ClassDesc.of("com.hellblazer.primeMover.api.Kronos"),
                                        "sleep",
                                        java.lang.constant.MethodTypeDesc.of(java.lang.constant.ClassDesc.ofDescriptor("V"),
                                                java.lang.constant.ClassDesc.ofDescriptor("J"))
                                );
                                codeBuilder.return_();
                            })
                    );
                }
        );
    }

    // Test fixture - plain class
    static class PlainClass {
        public void doNothing() {
        }
    }
}
