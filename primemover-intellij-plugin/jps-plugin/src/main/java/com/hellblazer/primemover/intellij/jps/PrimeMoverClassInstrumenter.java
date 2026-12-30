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

import com.hellblazer.primeMover.classfile.ClassMetadata;
import com.hellblazer.primeMover.classfile.ClassScanner;
import com.hellblazer.primeMover.classfile.SimulationTransform;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.jps.ModuleChunk;
import org.jetbrains.jps.ProjectPaths;
import org.jetbrains.jps.builders.DirtyFilesHolder;
import org.jetbrains.jps.builders.java.JavaSourceRootDescriptor;
import org.jetbrains.jps.incremental.BinaryContent;
import org.jetbrains.jps.incremental.BuilderCategory;
import org.jetbrains.jps.incremental.CompileContext;
import org.jetbrains.jps.incremental.CompiledClass;
import org.jetbrains.jps.incremental.ModuleBuildTarget;
import org.jetbrains.jps.incremental.ModuleLevelBuilder;
import org.jetbrains.jps.incremental.messages.BuildMessage;
import org.jetbrains.jps.incremental.messages.CompilerMessage;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * JPS ModuleLevelBuilder that transforms Prime Mover @Entity classes
 * using the Java ClassFile API.
 * <p>
 * This builder runs in the CLASS_INSTRUMENTER category, which executes
 * after Java compilation but before packaging.
 * <p>
 * The transformation:
 * 1. Scans compiled classes for @Entity annotation
 * 2. Skips classes already marked with @Transformed
 * 3. Uses EntityGenerator to transform entity classes
 * 4. Remaps Kronos API calls to Kairos runtime
 * 5. Writes transformed bytecode back to output directory
 */
public class PrimeMoverClassInstrumenter extends ModuleLevelBuilder {

    private static final String BUILDER_NAME = "Prime Mover Instrumenter";

    public PrimeMoverClassInstrumenter() {
        super(BuilderCategory.CLASS_INSTRUMENTER);
    }

    @Override
    public @NotNull String getPresentableName() {
        return BUILDER_NAME;
    }

    @Override
    public @NotNull List<String> getCompilableFileExtensions() {
        // CLASS_INSTRUMENTER doesn't compile source files, just transforms .class files
        return Collections.emptyList();
    }

    @Override
    public ExitCode build(
            @NotNull CompileContext context,
            @NotNull ModuleChunk chunk,
            @NotNull DirtyFilesHolder<JavaSourceRootDescriptor, ModuleBuildTarget> dirtyFilesHolder,
            @NotNull OutputConsumer outputConsumer
    ) throws IOException {

        if (!PrimeMoverSettingsSerializer.isEnabled(chunk.representativeTarget().getModule().getProject())) {
            return ExitCode.NOTHING_DONE;
        }

        // Other instrumenters, such as the one for @NotNull, change these classes in memory, and the build writes them
        // to the output directory when all instrumenters are done. Take in what they have changed so far.
        var compiledClasses = outputConsumer.getCompiledClasses();
        for (var compiled : compiledClasses.values()) {
            if (compiled.isDirty()) {
                compiled.save();
            }
        }

        var totalTransformed = 0;

        // Superclasses and entity interfaces can be in other modules and in libraries
        var dependencies = ProjectPaths.getCompilationClasspathFiles(chunk, chunk.containsTests(), false, false);

        for (var target : chunk.getTargets()) {
            var outputDir = target.getOutputDir();
            if (outputDir == null || !outputDir.exists()) {
                continue;
            }

            totalTransformed += transformOutputDirectory(outputDir, dependencies, compiledClasses, context);
        }

        if (totalTransformed > 0) {
            context.processMessage(new CompilerMessage(
                    BUILDER_NAME,
                    BuildMessage.Kind.INFO,
                    "Prime Mover: " + totalTransformed + " classes transformed"
            ));
        }

        return ExitCode.OK;
    }

    /**
     * Transform all entity classes in the given output directory, and return their number.
     */
    private int transformOutputDirectory(File outputDir, Collection<File> dependencies,
                                                     Map<String, CompiledClass> compiledClasses,
                                                     CompileContext context) {
        var outputPath = outputDir.toPath();
        var transformed = 0;

        try (var simulationTransform = new SimulationTransform(scan(outputPath, dependencies))) {
            // Get all classes that need transformation (excludes @Transformed)
            Map<ClassMetadata, byte[]> transformedClasses = simulationTransform.transformed();

            for (var warning : simulationTransform.warnings()) {
                context.processMessage(new CompilerMessage(BUILDER_NAME, BuildMessage.Kind.WARNING, warning));
            }

            if (transformedClasses.isEmpty()) {
                return 0;
            }

            for (var entry : transformedClasses.entrySet()) {
                var classMetadata = entry.getKey();
                var transformedBytes = entry.getValue();

                // Compute output path for this class
                var classFilePath = getClassFilePath(outputPath, classMetadata.getName());

                try {
                    // Write transformed bytecode
                    Files.write(classFilePath, transformedBytes);
                    // The instrumenters that come later start from this content
                    var compiled = compiledClasses.get(classMetadata.getName());
                    if (compiled != null && compiled.getOutputFile().toPath().equals(classFilePath)) {
                        compiled.setContent(new BinaryContent(transformedBytes));
                    }
                    transformed++;

                    context.processMessage(new CompilerMessage(
                            BUILDER_NAME,
                            BuildMessage.Kind.INFO,
                            "Transformed: " + classMetadata.getName()
                    ));
                } catch (IOException e) {
                    context.processMessage(new CompilerMessage(
                            BUILDER_NAME,
                            BuildMessage.Kind.ERROR,
                            "Failed to write transformed class " + classMetadata.getName() + ": " + e.getMessage()
                    ));
                }
            }

        } catch (IOException e) {
            context.processMessage(new CompilerMessage(
                    BUILDER_NAME,
                    BuildMessage.Kind.WARNING,
                    "Failed to scan output directory " + outputDir + ": " + e.getMessage()
            ));
        } catch (Exception e) {
            context.processMessage(new CompilerMessage(
                    BUILDER_NAME,
                    BuildMessage.Kind.ERROR,
                    "Transformation failed: " + e.getClass().getSimpleName() + ": " + e.getMessage()
            ));
        }

        return transformed;
    }

    /**
     * Scan the classes in the output directory. The dependencies are only there to be looked up.
     */
    private static ClassScanner scan(Path outputPath, Collection<File> dependencies) throws IOException {
        var scanner = new ClassScanner().addClasspathEntry(outputPath);
        for (var dependency : dependencies) {
            scanner.addDependency(dependency.toPath());
        }
        return scanner.scan();
    }

    /**
     * Convert a fully qualified class name to its .class file path.
     */
    private Path getClassFilePath(Path outputDir, String className) {
        var relativePath = className.replace('.', File.separatorChar) + ".class";
        return outputDir.resolve(relativePath);
    }
}
