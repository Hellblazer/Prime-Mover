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
package com.hellblazer.primeMover.classfile;

import com.hellblazer.primeMover.annotations.Transformed;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.ToolProvider;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What the transform records in the classes it generates, and what it does with classes it cannot read.
 */
public class TransformedClassTest {
    @TempDir
    Path dir;

    @BeforeEach
    public void compile() throws Exception {
        var file = dir.resolve("Sample.java");
        Files.writeString(file, """
            @com.hellblazer.primeMover.annotations.Entity public class Sample {
                public void foo() { }
                public void bar(int i) { }
            }""");
        assertEquals(0, ToolProvider.getSystemJavaCompiler()
                                    .run(null, null, null, "-cp", System.getProperty("java.class.path"), "-d",
                                         dir.toString(), file.toString()));
    }

    private byte[] transformed(String timestamp) throws IOException {
        try (var transform = new SimulationTransform(dir)) {
            if (timestamp != null) {
                transform.setTransformTimestamp(timestamp);
            }
            var classes = transform.transformed();
            assertEquals(1, classes.size());
            return classes.values().iterator().next();
        }
    }

    private static Transformed annotation(byte[] bytes) {
        var loader = new ClassLoader(TransformedClassTest.class.getClassLoader()) {
            Class<?> define() {
                return defineClass("Sample", bytes, 0, bytes.length);
            }
        };
        return loader.define().getAnnotation(Transformed.class);
    }

    @Test
    public void theAnnotationCanBeRead() throws Exception {
        var annotation = annotation(transformed(null));
        assertEquals(EntityGenerator.class.getName(), annotation.value());
        assertEquals(1, annotation.version());
        assertEquals("", annotation.date());
        assertEquals("", annotation.comment());
    }

    @Test
    public void aDateIsRecordedIfSet() throws Exception {
        assertEquals("2026-12-30T00:00:00Z", annotation(transformed("2026-12-30T00:00:00Z")).date());
    }

    @Test
    public void theSameClassGivesTheSameBytes() throws Exception {
        assertArrayEquals(transformed(null), transformed(null));
    }

    @Test
    public void aClassFileThatCannotBeReadStopsTheScan() throws Exception {
        var bytes = Files.readAllBytes(dir.resolve("Sample.class"));
        Files.write(dir.resolve("Broken.class"), Arrays.copyOf(bytes, 20));
        var e = assertThrows(IOException.class, () -> new SimulationTransform(dir));
        assertTrue(e.getMessage().contains("Broken.class"), e::getMessage);
    }

    @Test
    public void aClassFileInAJarThatCannotBeReadStopsTheScan() throws Exception {
        var jar = dir.resolve("broken.jar");
        try (var out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new JarEntry("Broken.class"));
            out.write(Arrays.copyOf(Files.readAllBytes(dir.resolve("Sample.class")), 20));
            out.closeEntry();
        }
        var e = assertThrows(IOException.class, () -> new SimulationTransform(jar));
        assertTrue(e.getMessage().contains("Broken.class in " + jar), e::getMessage);
    }
}
