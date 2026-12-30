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
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A class that overrides events of an entity without being one is reported.
 */
public class OverrideWarningTest {
    @TempDir
    Path dir;

    private void compile(Path output, String name, String source) throws Exception {
        var file = dir.resolve("src").resolve(name + ".java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, source);
        Files.createDirectories(output);
        assertEquals(0, ToolProvider.getSystemJavaCompiler()
                                    .run(null, null, null, "-cp",
                                         System.getProperty("java.class.path") + System.getProperty("path.separator") +
                                         dir.resolve("library"), "-d", output.toString(), file.toString()));
    }

    /**
     * @return what comes before the explanation, for each warning
     */
    private static List<String> warnings(ClassScanner scanner) throws Exception {
        try (var transform = new SimulationTransform(scanner.scan())) {
            var result = new ArrayList<String>();
            for (var warning : transform.warnings()) {
                var explanation = warning.indexOf(". Calls to them");
                assertTrue(explanation > 0, warning);
                result.add(warning.substring(0, explanation));
            }
            return result;
        }
    }

    private List<String> warnings(String source) throws Exception {
        var output = dir.resolve("classes");
        compile(output, "Test", "import com.hellblazer.primeMover.annotations.*;\n" + source);
        return warnings(new ClassScanner().addClasspathEntry(output));
    }

    private static String warning(String type, String entity, String methods) {
        return type + " is not marked with @Entity, but overrides events of the entity " + entity + ": " + methods;
    }

    @Test
    public void overriddenEventsAreNamed() throws Exception {
        assertEquals(List.of(warning("Further", "Base", "a()V"), warning("Plain", "Base", "a()V, b(I)I")), warnings("""
            @Entity class Base { public void a() { } @Blocking protected int b(int i) { return i; } public void c() { } }
            class Plain extends Base { public void a() { } protected int b(int i) { return 0; } public void own() { } }
            class Further extends Plain { public void a() { } }
            """));
    }

    @Test
    public void whatIsMeantOrRightIsNot() throws Exception {
        assertEquals(List.of(), warnings("""
            interface Events { void event(); }
            @Entity class Base { public void a() { } @NonEvent public void plain() { } void hidden() { } }
            @Entity(Events.class) class Some implements Events { public void event() { } public void other() { } }
            @Entity class Marked extends Base { public void a() { } }
            class Meant extends Base { @NonEvent public void a() { } }
            class Unrelated extends Base {
                public void plain() { }
                void hidden() { }
                public void a(int i) { }
                public String toString() { return ""; }
            }
            class Other extends Some { public void other() { } }
            """));
    }

    @Test
    public void aGenericOverrideIsNamedAsWritten() throws Exception {
        assertEquals(List.of(warning("Narrow", "Base", "put(Ljava/lang/String;)V")), warnings("""
            @Entity class Base<T> { public void put(T t) { } }
            class Narrow extends Base<String> { public void put(String s) { } }
            class Meant extends Base<String> { @NonEvent public void put(String s) { } }
            """));
    }

    @Test
    public void aBridgeForAccessIsLeftAlone() throws Exception {
        // The compiler adds Test.a(), which calls Base.a() and so posts the event
        assertEquals(List.of(), warnings("""
            @Entity class Base { public void a() { } }
            public class Test extends Base { }
            """));
    }

    @Test
    public void implementationsOfAbstractEventsCount() throws Exception {
        assertEquals(List.of(warning("Plain", "Base", "a()V")), warnings("""
            @Entity abstract class Base { public abstract void a(); @NonEvent public abstract void hook(); }
            class Plain extends Base { public void a() { } public void hook() { } }
            """));
    }

    @Test
    public void implementationsOfAnEntityInterfaceCount() throws Exception {
        assertEquals(List.of(warning("Plain", "Base", "event()V")), warnings("""
            interface Events { void event(); @NonEvent void hook(); default void given() { } }
            @Entity(Events.class) abstract class Base implements Events { }
            class Plain extends Base { public void event() { } public void hook() { } public void given() { } }
            """));
    }

    @Test
    public void theNearestDeclarationDecides() throws Exception {
        assertEquals(List.of(warning("Again", "Later", "a()V")), warnings("""
            @Entity class Base { public void a() { } }
            @Entity class Entity1 extends Base { @NonEvent public void a() { } }
            class BelowEntity extends Entity1 { public void a() { } }
            class Unmarked extends Base { @NonEvent public void a() { } }
            class BelowUnmarked extends Unmarked { public void a() { } }
            @Entity class Later extends Entity1 { public void a() { } }
            class Again extends Later { public void a() { } }
            """));
    }

    @Test
    public void theEntitysOwnWarningsAreNotRepeated() throws Exception {
        var logger = Logger.getLogger(EventSelector.class.getName());
        var messages = new ArrayList<String>();
        logger.setFilter(record -> {
            messages.add(record.getMessage());
            return false;
        });
        try {
            warnings("""
                interface Events { void event(); }
                class Bottom { public final void event() { } }
                @Entity(Events.class) class Base extends Bottom implements Events { @Event public void a() { } }
                class Plain extends Base { public void a() { } public void b() { } public void c() { } }
                """);
        } finally {
            logger.setFilter(null);
        }
        assertEquals(List.of(), messages);
    }

    @Test
    public void anEventThatTheEntityInheritsCounts() throws Exception {
        assertEquals(List.of(warning("Plain", "Middle", "event()V")), warnings("""
            interface Events { void event(); }
            class Bottom { public void event() { } }
            @Entity(Events.class) class Middle extends Bottom implements Events { }
            class Plain extends Middle { public void event() { } }
            """));
    }

    @Test
    public void theEntityCanBeATransformedClassOfAnotherModule() throws Exception {
        var library = dir.resolve("library");
        compile(library, "Base", """
            package lib;
            import com.hellblazer.primeMover.annotations.*;
            @Entity public abstract class Base {
                public void a() { }
                @Event void hidden() { }
                public abstract void todo();
                public void c() { }
            }
            """);
        try (var transform = new SimulationTransform(library)) {
            for (var entry : transform.transformed().entrySet()) {
                Files.write(library.resolve(entry.getKey().getInternalName() + ".class"), entry.getValue());
            }
        }
        var output = dir.resolve("classes");
        compile(output, "Plain", """
            public class Plain extends lib.Base {
                public void a() { }
                void hidden() { }
                public void todo() { }
            }
            """);
        assertEquals(List.of(warning("Plain", "lib.Base", "a()V, todo()V")),
                     warnings(new ClassScanner().addClasspathEntry(output).addDependency(library)));
    }
}
