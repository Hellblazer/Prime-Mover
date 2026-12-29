/*
 * Copyright (C) 2026 Hal Hildebrand. All rights reserved.
 *
 * This file is part of the Prime Mover IntelliJ Plugin.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 */
package com.hellblazer.primemover.intellij.jps;

import org.jetbrains.jps.ModuleChunk;
import org.jetbrains.jps.builders.java.JavaModuleBuildTargetType;
import org.jetbrains.jps.incremental.CompileContext;
import org.jetbrains.jps.incremental.ModuleBuildTarget;
import org.jetbrains.jps.incremental.ModuleLevelBuilder.ExitCode;
import org.jetbrains.jps.incremental.messages.BuildMessage;
import org.jetbrains.jps.model.JpsElementFactory;
import org.jetbrains.jps.model.JpsModel;
import org.jetbrains.jps.model.java.JpsJavaExtensionService;
import org.jetbrains.jps.model.java.JpsJavaModuleType;
import org.jetbrains.jps.model.module.JpsModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.classfile.ClassFile;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static com.hellblazer.primemover.intellij.jps.TestUtils.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Runs the builder on modules of a JPS project.
 */
class MultiModuleBuilderTest {

    private static final String CLASSES = "com/hellblazer/primeMover/classfile/testClasses/";

    private final JpsModel           model    = JpsElementFactory.getInstance().createModel();
    private final List<BuildMessage> messages = new ArrayList<>();

    @TempDir
    private Path project;

    @Test
    void transformsEveryModuleOfAChunk() throws Exception {
        var first = module("first", "MyTest", "Foo");
        var second = module("second", "MyTest", "Foo");

        assertEquals(ExitCode.OK, build(first, second));

        assertTrue(isTransformed("first"));
        assertTrue(isTransformed("second"));
        assertNoErrors();
    }

    @Test
    void leavesTransformedClassesAsTheyAre() throws Exception {
        var first = module("first", "MyTest", "Foo");
        build(first);
        var transformed = Files.readAllBytes(classFile("first"));

        var second = module("second", "MyTest", "Foo");
        assertEquals(ExitCode.OK, build(first, second));

        assertArrayEquals(transformed, Files.readAllBytes(classFile("first")));
        assertTrue(isTransformed("second"));
        assertNoErrors();
    }

    /**
     * MyTest names its events with Foo, an interface that is compiled in another module
     */
    @Test
    void findsTheEntityInterfaceInAModuleThatIsDependedOn() throws Exception {
        var api = module("api", "Foo");
        var entities = module("entities", "MyTest");
        entities.getDependenciesList().addModuleDependency(api);

        assertEquals(ExitCode.OK, build(entities));

        assertNoErrors();
        assertTrue(isTransformed("entities"));
        assertEquals(3, extractMethodOrdinals(ClassFile.of().parse(classFile("entities"))).size());
    }

    @Test
    void acceptsAModuleWithoutClasses() throws Exception {
        var empty = module("empty");
        var missing = module("missing");
        Files.delete(project.resolve("missing"));

        assertEquals(ExitCode.OK, build(empty, missing));

        assertEquals(List.of(), messages);
    }

    private JpsModule module(String name, String... classes) throws Exception {
        var output = Files.createDirectories(project.resolve(name));
        for (var testClass : classes) {
            copyTestClass(output, testClass);
        }
        var module = model.getProject().addModule(name, JpsJavaModuleType.INSTANCE);
        JpsJavaExtensionService.getInstance()
                               .getOrCreateModuleExtension(module)
                               .setOutputUrl("file://" + output.toString().replace('\\', '/'));
        return module;
    }

    private ExitCode build(JpsModule... modules) throws Exception {
        Set<ModuleBuildTarget> targets = new LinkedHashSet<>();
        for (var module : modules) {
            targets.add(new ModuleBuildTarget(module, JavaModuleBuildTargetType.PRODUCTION));
        }
        // The builder only sends messages to the context, and uses neither the dirty files nor the output consumer
        var context = (CompileContext) Proxy.newProxyInstance(getClass().getClassLoader(),
                                                              new Class<?>[] { CompileContext.class },
                                                              (proxy, method, arguments) -> {
            if (!method.getName().equals("processMessage")) {
                throw new UnsupportedOperationException(method.toString());
            }
            messages.add((BuildMessage) arguments[0]);
            return null;
        });
        return new PrimeMoverClassInstrumenter().build(context, new ModuleChunk(targets), null, null);
    }

    private Path classFile(String module) {
        return project.resolve(module).resolve(CLASSES + "MyTest.class");
    }

    private boolean isTransformed(String module) throws Exception {
        return hasTransformedAnnotation(ClassFile.of().parse(classFile(module)));
    }

    private void assertNoErrors() {
        assertEquals(List.of(), messages.stream()
                                        .filter(message -> message.getKind() != BuildMessage.Kind.INFO)
                                        .map(BuildMessage::getMessageText)
                                        .toList());
    }
}
