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
package com.hellblazer.primemover.intellij.agent;

import com.intellij.openapi.module.Module;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.roots.OrderEnumerator;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.regex.Pattern;

/**
 * Detects the sim-agent.jar in project dependencies.
 * The sim-agent provides runtime bytecode transformation for @Entity classes
 * when build-time transformation hasn't been applied.
 */
public final class SimAgentDetector {

    /** sim-agent-VERSION.jar as the last part of a path, where the version begins with a digit */
    private static final Pattern SIM_AGENT_JAR = Pattern.compile("(?:^|[/\\\\])sim-agent-(\\d[^/\\\\]*)\\.jar$",
                                                                 Pattern.CASE_INSENSITIVE);

    /**
     * Result of sim-agent detection.
     */
    public record DetectionResult(
        boolean found,
        @Nullable String jarPath,
        @Nullable String version
    ) {
        public static DetectionResult notFound() {
            return new DetectionResult(false, null, null);
        }

        public static DetectionResult found(String jarPath, String version) {
            return new DetectionResult(true, jarPath, version);
        }
    }

    /**
     * Detect sim-agent.jar in the given project's dependencies.
     */
    public static DetectionResult detect(@NotNull Project project) {
        var roots = ProjectRootManager.getInstance(project)
            .orderEntries()
            .librariesOnly()
            .classes()
            .getRoots();

        return findSimAgentInRoots(roots);
    }

    /**
     * Detect sim-agent.jar in the given module's dependencies.
     */
    public static DetectionResult detect(@NotNull Module module) {
        var roots = OrderEnumerator.orderEntries(module)
            .librariesOnly()
            .classes()
            .getRoots();

        return findSimAgentInRoots(roots);
    }

    /**
     * Search through library roots to find sim-agent JAR.
     */
    private static DetectionResult findSimAgentInRoots(VirtualFile[] roots) {
        for (var root : roots) {
            var path = root.getPath();

            // Check if this is a sim-agent JAR
            // Paths look like: ~/.m2/repository/com/hellblazer/primeMover/sim-agent/1.0.5/sim-agent-1.0.5.jar
            // Or in Gradle cache: ~/.gradle/caches/.../sim-agent-1.0.5.jar
            if (isSimAgentJar(path)) {
                var version = extractVersion(path);
                return DetectionResult.found(withoutJarSuffix(path), version);
            }
        }

        return DetectionResult.notFound();
    }

    /**
     * Check if a path represents a sim-agent JAR.
     * Package-private for testing.
     */
    static boolean isSimAgentJar(String path) {
        // com/hellblazer/primeMover/sim-agent/VERSION/sim-agent-VERSION.jar in a Maven repository
        return path.replace('\\', '/').toLowerCase().contains("/com/hellblazer/primemover/sim-agent/")
               || extractVersion(path) != null;  // The file name also identifies it in a Gradle cache
    }

    /**
     * Extract version from sim-agent JAR path.
     * Package-private for testing.
     * Examples:
     * - sim-agent-1.0.5.jar -> 1.0.5
     * - sim-agent-1.0.5-SNAPSHOT.jar -> 1.0.5-SNAPSHOT
     */
    @Nullable
    static String extractVersion(String path) {
        var matcher = SIM_AGENT_JAR.matcher(withoutJarSuffix(path));
        return matcher.find() ? matcher.group(1) : null;
    }

    /**
     * The path of a JAR's root in the virtual file system ends with !/, which is not part of the file's path.
     */
    private static String withoutJarSuffix(String path) {
        return path.endsWith("!/") ? path.substring(0, path.length() - 2) : path;
    }

    /**
     * Construct the -javaagent argument for the given JAR path. It is one argument of the command line, not text for a
     * shell, so a path with spaces needs no quotes: the JVM would take them for a part of the path.
     */
    public static String buildJavaAgentArg(String jarPath) {
        return "-javaagent:" + withoutJarSuffix(jarPath);
    }
}
