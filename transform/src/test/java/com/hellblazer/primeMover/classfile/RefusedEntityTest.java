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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.ToolProvider;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Entities that cannot be transformed are refused with the reason.
 */
public class RefusedEntityTest {
    @TempDir
    Path dir;

    private IllegalStateException refusal(String source, String... removed) throws Exception {
        var file = dir.resolve("Refused.java");
        Files.writeString(file, "import com.hellblazer.primeMover.annotations.*;\n" + source);
        assertEquals(0, ToolProvider.getSystemJavaCompiler()
                                    .run(null, null, null, "-cp", System.getProperty("java.class.path"), "-d",
                                         dir.toString(), file.toString()));
        for (var name : removed) {
            Files.delete(dir.resolve(name + ".class"));
        }
        try (var transform = new SimulationTransform(dir)) {
            return assertThrows(IllegalStateException.class, transform::transformed);
        }
    }

    private static String reasons(Throwable e) {
        return e == null ? "" : e.getMessage() + "\n" + reasons(e.getCause());
    }

    @Test
    public void aMethodWithTheNameOfAGeneratedOne() throws Exception {
        var reasons = reasons(refusal("@Entity public class Refused { public void foo() { } void foo$event() { } }"));
        assertTrue(reasons.contains("declares foo$event()V"), reasons);
    }

    @Test
    public void anEntityInterfaceThatIsMissing() throws Exception {
        var reasons = reasons(refusal("""
            interface Gone { void gone(); }
            interface Here { void here(); }
            @Entity({ Here.class, Gone.class }) public class Refused implements Here, Gone {
                public void here() { }
                public void gone() { }
            }""", "Gone"));
        assertTrue(reasons.contains("The entity interface Gone of Refused cannot be found"), reasons);
    }
}
