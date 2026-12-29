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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static com.hellblazer.primemover.intellij.jps.TestUtils.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Events are dispatched by ordinal, so classes that are built at different times must agree on them. Ordinals follow the
 * alphabetical order of the event methods.
 */
public class OrdinalStabilityJpsTest {

    private static final int    BUILDS     = 5;
    private static final String TEST_CLASS = "com.hellblazer.primeMover.classfile.testClasses.MyTest";

    @Test
    void ordinalsFollowTheNamesOfTheMethods(@TempDir Path tempDir) throws Exception {
        var events = buildAndExtractOrdinals(tempDir)
                         .entrySet()
                         .stream()
                         .sorted(Map.Entry.comparingByValue())
                         .map(entry -> entry.getValue() + entry.getKey().replaceAll(".*\\b(\\w+)\\(.*", " $1"))
                         .toList();
        assertEquals(List.of("0 bar", "1 myMy", "2 someArgs"), events);
    }

    /**
     * Each build starts from the class as the compiler writes it, over the transformed one of the build before
     */
    @Test
    void ordinalsAreTheSameInEveryBuild(@TempDir Path tempDir) throws Exception {
        var first = buildAndExtractOrdinals(tempDir);
        for (int i = 1; i < BUILDS; i++) {
            assertEquals(first, buildAndExtractOrdinals(tempDir), "Build " + i);
        }
    }

    private static Map<String, Integer> buildAndExtractOrdinals(Path tempDir) throws Exception {
        copyTestClass(tempDir, "MyTest");
        copyTestClass(tempDir, "Foo");
        return extractMethodOrdinals(loadTransformedClass(tempDir, TEST_CLASS));
    }
}
