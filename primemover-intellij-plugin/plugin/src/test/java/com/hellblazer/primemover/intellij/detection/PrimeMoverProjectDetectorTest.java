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
package com.hellblazer.primemover.intellij.detection;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static com.hellblazer.primemover.intellij.detection.PrimeMoverProjectDetector.namesPrimeMover;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests what counts as a build file that uses Prime Mover. The rest of the detection needs an IDE.
 */
class PrimeMoverProjectDetectorTest {

    @ParameterizedTest
    @ValueSource(strings = {
        "<dependency><groupId>com.hellblazer.primeMover</groupId><artifactId>api</artifactId></dependency>",
        "<plugin><groupId>com.hellblazer.primeMover</groupId><artifactId>primemover-maven-plugin</artifactId></plugin>",
        "implementation 'com.hellblazer.primeMover:runtime:1.1.0'",
        "implementation(\"com.hellblazer.primeMover:api:1.1.0\")" })
    void recognisesBuildFilesThatNamePrimeMover(String buildFile) {
        assertTrue(namesPrimeMover(buildFile));
    }

    @Test
    void ignoresOtherBuildFiles() {
        assertFalse(namesPrimeMover("<dependency><groupId>org.example</groupId><artifactId>api</artifactId></dependency>"));
        assertFalse(namesPrimeMover("api 'org.example:runtime:1.0'"));
    }
}
