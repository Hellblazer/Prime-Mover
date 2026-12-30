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

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassHierarchyResolver;
import java.lang.classfile.ClassModel;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reads the metadata of single classes through a class loader's resources, without loading the classes. The superclass
 * of each is linked, so that the whole hierarchy can be walked.
 */
public class ClassResolver {
    private final ClassLoader                loader;
    private final ClassHierarchyResolver     hierarchy;
    private final Map<String, ClassMetadata> resolved = new ConcurrentHashMap<>();

    public ClassResolver(ClassLoader loader) {
        this.loader = Objects.requireNonNull(loader, "loader cannot be null");
        hierarchy = ClassHierarchyResolver.ofResourceParsing(loader)
                                          .orElse(ClassHierarchyResolver.defaultResolver())
                                          .cached(ConcurrentHashMap::new);
    }

    /**
     * @return a class file builder that can see the loader's classes when it computes stack maps
     */
    public ClassFile classFile() {
        return ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(hierarchy));
    }

    /**
     * @param className binary name of the class
     * @return the class, or null if it is a JDK class or cannot be found
     */
    public ClassMetadata resolve(String className) {
        return className == null || className.startsWith("java.") ? null : resolveAny(className);
    }

    /**
     * @param className binary name of the interface, which can be one of the JDK
     * @return the interface, or null if it cannot be found
     */
    public ClassMetadata resolveInterface(String className) {
        return resolveAny(className);
    }

    private ClassMetadata resolveAny(String className) {
        var known = resolved.get(className);
        if (known != null) {
            return known;
        }
        try (var in = loader.getResourceAsStream(className.replace('.', '/') + ".class")) {
            if (in == null) {
                return null;
            }
            var bytes = in.readAllBytes();
            var metadata = link(className, ClassFile.of().parse(bytes), bytes);
            var previous = resolved.putIfAbsent(className, metadata);
            return previous != null ? previous : metadata;
        } catch (IOException e) {
            throw new IllegalStateException("Unable to read class: " + className, e);
        }
    }

    /**
     * @return the metadata of a class that has been read already, linked to its superclass if that can be found
     */
    public ClassMetadata link(String className, ClassModel classModel, byte[] bytes) {
        var metadata = new ClassMetadata(className, classModel, bytes);
        metadata.setSuperclass(resolve(metadata.getSuperclassName()));
        return metadata;
    }
}
