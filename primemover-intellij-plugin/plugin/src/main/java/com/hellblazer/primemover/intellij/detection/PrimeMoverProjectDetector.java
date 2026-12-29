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

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.stream.Stream;

/**
 * Detects Prime Mover usage in a project by its libraries, and by the build files of the project and its modules.
 * The build files matter when a project is opened for the first time, and its libraries are not imported yet.
 */
public final class PrimeMoverProjectDetector {

    private static final String ENTITY_CLASS         = "com/hellblazer/primeMover/annotations/Entity.class";
    private static final String PRIME_MOVER_GROUP_ID = "com.hellblazer.primeMover";

    /**
     * Whether the given project uses Prime Mover
     */
    public static boolean isPrimeMoverProject(@NotNull Project project) {
        return ReadAction.compute(() -> {
            var roots = ProjectRootManager.getInstance(project);
            return hasPrimeMoverLibrary(roots.orderEntries().librariesOnly().classes().getRoots())
                   || Stream.concat(Stream.ofNullable(project.getBaseDir()), Arrays.stream(roots.getContentRoots()))
                            .distinct()
                            .anyMatch(PrimeMoverProjectDetector::hasPrimeMoverBuildFile);
        });
    }

    /**
     * Whether the API is among the libraries
     */
    private static boolean hasPrimeMoverLibrary(VirtualFile[] libraries) {
        return Arrays.stream(libraries).anyMatch(library -> library.findFileByRelativePath(ENTITY_CLASS) != null);
    }

    private static boolean hasPrimeMoverBuildFile(VirtualFile directory) {
        return Stream.of("pom.xml", "build.gradle", "build.gradle.kts")
                     .map(directory::findChild)
                     .anyMatch(file -> file != null && namesPrimeMover(file));
    }

    private static boolean namesPrimeMover(VirtualFile buildFile) {
        try {
            return namesPrimeMover(new String(buildFile.contentsToByteArray(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Whether the text of a Maven or Gradle build file names Prime Mover's group.
     * Package-private for testing.
     */
    static boolean namesPrimeMover(String buildFile) {
        return buildFile.contains(PRIME_MOVER_GROUP_ID);
    }

    private PrimeMoverProjectDetector() {
    }
}
