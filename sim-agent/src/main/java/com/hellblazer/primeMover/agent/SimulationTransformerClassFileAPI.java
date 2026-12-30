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

import com.hellblazer.primeMover.api.Kronos;
import com.hellblazer.primeMover.classfile.*;
import com.hellblazer.primeMover.runtime.Kairos;

import java.lang.classfile.ClassFile;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.PoolEntry;
import java.lang.classfile.constantpool.Utf8Entry;
import java.lang.constant.ClassDesc;
import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import java.util.Arrays;
import java.util.logging.Level;

/**
 * Java agent transformer that performs runtime transformation of simulation classes.
 * <p>
 * Handles two types of transformations:
 * <ul>
 *   <li>Entity classes (@Entity annotated) - full transformation via EntityGenerator</li>
 *   <li>Classes using Kronos API - simple remapping of Kronos references to Kairos</li>
 * </ul>
 * <p>
 * Thread-safe for use with multiple class loaders.
 *
 * @author hal.hildebrand
 */
public class SimulationTransformerClassFileAPI implements ClassFileTransformer {
    private static final java.util.logging.Logger log = java.util.logging.Logger.getLogger(
            SimulationTransformerClassFileAPI.class.getName());

    private static final ClassFile CLASS_FILE = ClassFile.of();

    // Internal name format for Kronos (used in constant pool)
    private static final String KRONOS_INTERNAL_NAME = Kronos.class.getName().replace('.', '/');

    // ClassRemapper for Kronos -> Kairos transformation
    private static final ClassRemapper API_REMAPPER = new ClassRemapper(classDesc -> {
        var pkg = classDesc.packageName();
        var className = pkg.isEmpty() ? classDesc.displayName() : pkg + "." + classDesc.displayName();
        if (className.equals(Kronos.class.getCanonicalName())) {
            return ClassDesc.of(Kairos.class.getCanonicalName());
        }
        return classDesc;
    });

    // Packages to skip (framework internals, etc.)
    private static final String[] SKIP_PACKAGES = {
            "com/hellblazer/primeMover/runtime/",
            "com/hellblazer/primeMover/api/",
            "com/hellblazer/primeMover/annotations/",
            "com/hellblazer/primeMover/classfile/",
            "com/hellblazer/primeMover/agent/",
            "java/",
            "javax/",
            "jdk/",
            "sun/",
            "com/sun/",
            "io/github/classgraph/"
    };

    @Override
    public byte[] transform(ClassLoader loader, String className, Class<?> classBeingRedefined,
                            ProtectionDomain protectionDomain, byte[] classfileBuffer) {
        // Skip null loader (bootstrap classes)
        if (loader == null || className == null) {
            return null;
        }

        // Skip framework internals and JDK classes
        if (shouldSkip(className)) {
            return null;
        }

        try {
            return doTransform(loader, className, classfileBuffer);
        } catch (Throwable t) {
            log.warning("Failed to transform " + className + ": " + t.getMessage());
            return null;
        }
    }

    private byte[] doTransform(ClassLoader loader, String className, byte[] classfileBuffer) {
        var classModel = CLASS_FILE.parse(classfileBuffer);
        var scanner = new AnnotationScanner();
        scanner.scan(classModel);

        // Skip already transformed classes
        if (scanner.isPreviouslyTransformed()) {
            log.fine("Skipping previously transformed: " + className);
            return null;
        }

        // Check if class references Kronos in constant pool
        boolean referencesKronos = referencesKronos(classModel);

        var resolver = new ClassResolver(loader);
        if (scanner.isEntity()) {
            // Entity class - needs full transformation
            return transformEntity(resolver, className, classfileBuffer);
        }
        warnOfOverrides(resolver, className, classModel, classfileBuffer);
        if (referencesKronos) {
            // Non-entity class that uses Kronos API - just remap
            return remapKronosReferences(resolver.classFile(), classModel, classfileBuffer);
        }

        // No transformation needed
        return null;
    }

    /**
     * Warn if the class overrides events of an entity, but is not an entity itself
     */
    private void warnOfOverrides(ClassResolver resolver, String className, java.lang.classfile.ClassModel classModel,
                                 byte[] originalBytes) {
        try {
            var superclass = classModel.superclass().map(ClassEntry::asInternalName).orElse(null);
            if (superclass == null || resolver.resolve(superclass.replace('/', '.')) == null) {
                return;
            }
            var metadata = new ClassMetadata(className.replace('/', '.'), classModel, originalBytes);
            resolver.link(metadata);
            var warning = new EventSelector(resolver::resolveInterface).overrideWarning(metadata);
            if (warning != null) {
                log.warning(warning);
            }
        } catch (RuntimeException e) {
            // The class itself does not need this, so it must not fail
            log.fine("Could not look for overridden events in " + className + ": " + e.getMessage());
        }
    }

    /**
     * Check if the class references Kronos in its constant pool
     */
    private boolean referencesKronos(java.lang.classfile.ClassModel classModel) {
        for (PoolEntry entry : classModel.constantPool()) {
            if (entry instanceof ClassEntry ce) {
                if (ce.asInternalName().equals(KRONOS_INTERNAL_NAME)) {
                    return true;
                }
            } else if (entry instanceof Utf8Entry ue) {
                // Check for Kronos in method/field descriptors
                if (ue.stringValue().contains(KRONOS_INTERNAL_NAME)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Transform an entity class using EntityGenerator directly from bytecode.
     * No ClassGraph needed - we already have the bytecode.
     *
     * @return the transformed class, or a truncated class file if that failed, which keeps the class from loading
     */
    private byte[] transformEntity(ClassResolver resolver, String className, byte[] originalBytes) {
        var classFile = resolver.classFile();
        // Convert internal name to canonical name
        var canonicalName = className.replace('/', '.');

        log.info("Transforming entity: " + canonicalName);

        try {
            // Create ClassMetadata directly from the bytecode we already have
            var classModel = CLASS_FILE.parse(originalBytes);
            var classMetadata = new ClassMetadata(canonicalName, classModel, originalBytes);
            resolver.link(classMetadata);

            // Determine event methods for this entity
            var eventMethods = new EventSelector(resolver::resolveInterface).eventMethods(classMetadata);

            // Create EntityGenerator and generate transformed bytecode
            var generator = new EntityGenerator(classMetadata, eventMethods,
                "", classFile);
            var generatedBytes = generator.generate();

            // Apply Kronos -> Kairos remapping
            var generatedModel = CLASS_FILE.parse(generatedBytes);
            var remappedBytes = classFile.build(
                    generatedModel.thisClass().asSymbol(),
                    classBuilder -> classBuilder.transform(generatedModel, API_REMAPPER)
            );

            log.info("Successfully transformed entity: " + canonicalName);
            return remappedBytes;
        } catch (Throwable e) {
            // The JVM ignores what a transformer throws and would load the class as it is, whose event methods then run
            // as plain calls and give wrong results. A truncated class file makes loading it fail instead. An empty
            // one would not: the JVM takes it for no change.
            log.log(Level.SEVERE, "Entity transformation failed, so " + canonicalName + " will not load: " +
                                  e.getMessage(), e);
            return new byte[1];
        }
    }

    /**
     * Remap Kronos references to Kairos for non-entity classes
     */
    private byte[] remapKronosReferences(ClassFile classFile, java.lang.classfile.ClassModel classModel, byte[] originalBytes) {
        var remappedBytes = classFile.build(
                classModel.thisClass().asSymbol(),
                classBuilder -> classBuilder.transform(classModel, API_REMAPPER)
        );

        // Only return if actually changed
        if (Arrays.equals(originalBytes, remappedBytes)) {
            return null;
        }

        log.fine("Remapped Kronos references in: " + classModel.thisClass().asInternalName());
        return remappedBytes;
    }

    /**
     * Check if class should be skipped (framework internals, JDK, etc.)
     */
    private boolean shouldSkip(String className) {
        for (var prefix : SKIP_PACKAGES) {
            if (className.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }
}
