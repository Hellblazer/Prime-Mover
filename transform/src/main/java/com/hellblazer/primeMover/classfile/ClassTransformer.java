/*
 * Copyright (C) 2026 Hal Hildebrand. All rights reserved.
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

import com.hellblazer.primeMover.api.Kronos;
import com.hellblazer.primeMover.runtime.Kairos;

import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.constant.ClassDesc;
import java.util.Arrays;
import java.util.Objects;
import java.util.function.Function;

/**
 * Transforms single classes. The build time transform and the agent both use it, and differ only in how they find the
 * classes, so that a class comes out the same from either.
 */
public class ClassTransformer {
    private static final ClassDesc     KRONOS           = Kronos.class.describeConstable().orElseThrow();
    private static final ClassDesc     KAIROS           = Kairos.class.describeConstable().orElseThrow();
    private static final ClassRemapper KRONOS_TO_KAIROS = new ClassRemapper(
        classDesc -> classDesc.equals(KRONOS) ? KAIROS : classDesc);

    private final ClassFile     classFile;
    private final EventSelector eventSelector;

    /**
     * @param classFile Must be able to resolve the classes that the transformed classes refer to
     * @param lookup    finds an interface by its binary name, also one of the JDK, or answers null
     */
    public ClassTransformer(ClassFile classFile, Function<String, ClassMetadata> lookup) {
        this.classFile = Objects.requireNonNull(classFile, "classFile cannot be null");
        this.eventSelector = new EventSelector(lookup);
    }

    public ClassTransformer(ClassResolver resolver) {
        this(resolver.classFile(), resolver::resolveInterface);
    }

    /**
     * Build the class again, with its references to Kronos changed to Kairos
     */
    static byte[] remapApi(ClassFile classFile, ClassModel classModel) {
        return classFile.build(classModel.thisClass().asSymbol(),
                               classBuilder -> classBuilder.transform(classModel, KRONOS_TO_KAIROS));
    }

    /**
     * @param entity    linked to its superclasses
     * @param timestamp The date to record in the @Transformed annotation, or empty for none
     * @return the generator of the transformed class
     */
    public EntityGenerator generatorOf(ClassMetadata entity, String timestamp) {
        return new EntityGenerator(entity, eventSelector.eventMethods(entity), timestamp, classFile);
    }

    /**
     * Transform a class that is not an entity, but may use Kronos.
     *
     * @return the transformed class, or null if nothing in it changes
     */
    public byte[] remapApi(ClassModel classModel, byte[] originalBytes) {
        var remapped = remapApi(classFile, classModel);
        return Arrays.equals(originalBytes, remapped) ? null : remapped;
    }

    EventSelector eventSelector() {
        return eventSelector;
    }

    /**
     * @return what {@link EventSelector#overrideWarning} says of the class
     */
    public String overrideWarning(ClassMetadata type) {
        return eventSelector.overrideWarning(type);
    }
}
