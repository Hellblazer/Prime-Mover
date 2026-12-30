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

import com.hellblazer.primeMover.annotations.AllMethodsMarker;
import com.hellblazer.primeMover.annotations.Blocking;
import com.hellblazer.primeMover.annotations.Entity;
import com.hellblazer.primeMover.annotations.Event;
import com.hellblazer.primeMover.annotations.NonEvent;
import com.hellblazer.primeMover.annotations.Transformed;

import java.lang.classfile.ClassFile;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.InvokeInstruction;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/**
 * The rules for which methods of an entity are events. The build time transform and the agent both use them, so that an
 * entity behaves the same however it was transformed.
 */
public class EventSelector {
    /** Marker that indicates all public methods should be treated as events */
    private static final String ALL_METHODS_MARKER = AllMethodsMarker.class.getCanonicalName();

    /** What collections, string conversion and debuggers call, outside events as well as in them */
    private static final Set<String> OBJECT_METHODS = Set.of("toString()Ljava/lang/String;", "hashCode()I",
                                                             "equals(Ljava/lang/Object;)Z");

    private static final Logger log = Logger.getLogger(EventSelector.class.getName());

    private final Function<String, ClassMetadata> lookup;

    /**
     * @param lookup finds an interface by its binary name, also one of the JDK, or answers null
     */
    public EventSelector(Function<String, ClassMetadata> lookup) {
        this.lookup = lookup;
    }

    /**
     * The interfaces named by the class's own @Entity annotation, or AllMethodsMarker if it names none.
     */
    public static Set<String> entityInterfaceNames(ClassMetadata entityClass) {
        var entityAnnotation = entityClass.getAnnotation(Entity.class);
        if (entityAnnotation == null) {
            return Set.of();
        }

        var classValues = entityAnnotation.getClassValues();
        // When @Entity has no explicit value, the default is AllMethodsMarker.class
        // The bytecode doesn't store default values, so an empty list means use default
        if (classValues.isEmpty()) {
            return Set.of(ALL_METHODS_MARKER);
        }
        return new HashSet<>(classValues);
    }

    /**
     * The entity interfaces of the class and its superclasses that can be found.
     */
    public Set<ClassMetadata> entityInterfaces(ClassMetadata entityClass) {
        var result = new HashSet<ClassMetadata>();
        addInterfaces(entityClass, result);
        for (var superClass : entityClass.getSuperclasses()) {
            addInterfaces(superClass, result);
        }
        return result;
    }

    /**
     * The event methods of an entity class. An entity interface contributes only the public instance methods it
     * declares. Those that a superclass implements are included if that superclass has not made them events.
     * Methods marked with @Event or @Blocking are events whatever their visibility.
     * The methods toString, hashCode and equals of Object are events only if they are marked with @Event or @Blocking.
     *
     * @throws IllegalStateException if the class names an entity interface that cannot be found
     */
    public Set<MethodMetadata> eventMethods(ClassMetadata entityClass) {
        return eventMethods(entityClass, log::warning);
    }

    private Set<MethodMetadata> eventMethods(ClassMetadata entityClass, Consumer<String> warnings) {
        var hasAllMethodsMarker = entityInterfaceNames(entityClass).contains(ALL_METHODS_MARKER);
        var entityInterfaces = entityInterfaces(entityClass);

        for (var name : entityInterfaceNames(entityClass)) {
            if (!name.equals(ALL_METHODS_MARKER) && lookup.apply(name) == null) {
                throw new IllegalStateException("The entity interface " + name + " of " + entityClass.getName() +
                                                " cannot be found on the class path");
            }
        }

        var eventMethods = new HashSet<MethodMetadata>();

        // Add methods from implemented entity interfaces
        for (var intf : implemented(entityClass, entityInterfaces)) {
            for (var interfaceMethod : intf.getDeclaredMethods()) {
                if (interfaceMethod.isStatic() || !interfaceMethod.isPublic()) {
                    continue;
                }
                var classMethod = findMatchingMethod(entityClass, interfaceMethod);
                if (classMethod != null && !isPlain(classMethod)) {
                    eventMethods.add(classMethod);
                }
            }
        }

        // Add methods from the class itself
        for (var method : entityClass.getDeclaredMethods()) {
            if (!method.isStatic() && !isPlain(method)) {
                if (isMarked(method) || hasAllMethodsMarker && method.isPublic()) {
                    eventMethods.add(method);
                }
            }
        }

        var result = new HashSet<MethodMetadata>();
        for (var method : replaceBridges(entityClass, eventMethods)) {
            if (method.getDeclaringClass() == entityClass || needsOverride(entityClass, method, warnings)) {
                result.add(method);
            }
        }
        return result;
    }

    /**
     * Describes the event methods of superclasses that a class overrides without being an entity. Such an override runs
     * directly when it is called, and posts no event. One that is marked with @NonEvent is meant, and is left out.
     *
     * @return the warning, or null if there is nothing to warn of
     */
    public String overrideWarning(ClassMetadata type) {
        if (type.isInterface() || isEntity(type)) {
            return null;
        }
        var nearest = type.getSuperclasses().stream().filter(EventSelector::isEntity).findFirst().orElse(null);
        if (nearest == null) {
            return null;
        }
        var events = new HashMap<ClassMetadata, Set<String>>();
        for (var superClass : type.getSuperclasses()) {
            events.put(superClass, isEntity(superClass) ? eventSignatures(superClass) : Set.of());
        }
        var overrides = new ArrayList<MethodMetadata>();
        for (var method : type.getDeclaredMethods()) {
            var written = method;
            if ((method.getAccessFlags() & ClassFile.ACC_BRIDGE) != 0) {
                written = bridgeTarget(type, method);
            }
            if (written != null && !overrides.contains(written) && !method.isStatic() && !method.isPrivate() &&
                !written.hasAnnotation(NonEvent.class) && overridesEvent(type, method, events)) {
                overrides.add(written);
            }
        }
        if (overrides.isEmpty()) {
            return null;
        }
        return "%s is not marked with @Entity, but overrides events of the entity %s: %s. Calls to them run directly and post no event. Mark the class with @Entity, or the methods with @NonEvent if this is meant".formatted(
        type.getName(), nearest.getName(),
        overrides.stream().map(EventSelector::signature).sorted().collect(Collectors.joining(", ")));
    }

    private static boolean isEntity(ClassMetadata type) {
        return type.hasAnnotation(Entity.class) || type.hasAnnotation(Transformed.class);
    }

    /**
     * Whether the method overrides an event. The nearest superclass that says whether it is one decides.
     *
     * @param events the signatures of each superclass's events
     */
    private static boolean overridesEvent(ClassMetadata type, MethodMetadata method,
                                          Map<ClassMetadata, Set<String>> events) {
        for (var superClass : type.getSuperclasses()) {
            var overridden = superClass.getDeclaredMethods(method.getName())
                                       .stream()
                                       .filter(m -> sameSignature(m, method))
                                       .findFirst()
                                       .orElse(null);
            if (overridden != null && !overridden.isPublic() && !overridden.isProtected() &&
                (overridden.isPrivate() || !superClass.getPackageName().equals(type.getPackageName()))) {
                // Not the same method, as the class cannot see it
                continue;
            }
            if (events.get(superClass).contains(signature(method))) {
                return true;
            }
            if (overridden != null && (isEntity(superClass) || overridden.hasAnnotation(NonEvent.class))) {
                return false;
            }
        }
        return false;
    }

    /**
     * The events of an entity, and the abstract methods that are events in the entities that implement them
     */
    private Set<String> eventSignatures(ClassMetadata entity) {
        var result = new HashSet<String>();
        for (var method : entity.getDeclaredMethods()) {
            if (entity.hasAnnotation(Transformed.class) && isEvent(entity, method)) {
                result.add(signature(method));
            }
        }
        try {
            for (var method : eventMethods(entity, _ -> {
            })) {
                result.add(signature(method));
            }
        } catch (IllegalStateException e) {
            // An entity interface is missing. If the entity is being transformed too, that says so.
            return result;
        }
        for (var entityInterface : implemented(entity, entityInterfaces(entity))) {
            for (var method : entityInterface.getMethods()) {
                if (method.isAbstract() && !isPlain(method) && findMatchingMethod(entity, method) == null) {
                    result.add(signature(method));
                }
            }
        }
        return result;
    }

    private static String signature(MethodMetadata method) {
        return method.getName() + method.getDescriptor();
    }

    private static boolean sameSignature(MethodMetadata a, MethodMetadata b) {
        return signature(a).equals(signature(b));
    }

    private static boolean isMarked(MethodMetadata method) {
        return method.hasAnnotation(Blocking.class) || method.hasAnnotation(Event.class);
    }

    /**
     * Whether the method is never an event, whatever the entity's annotation says
     */
    private static boolean isPlain(MethodMetadata method) {
        return method.hasAnnotation(NonEvent.class) ||
               OBJECT_METHODS.contains(signature(method)) && !isMarked(method);
    }

    /**
     * Whether the entity has to override an inherited method to make it an event. It does not if a superclass is an
     * entity that has made it one already.
     */
    private boolean needsOverride(ClassMetadata entityClass, MethodMetadata method, Consumer<String> warnings) {
        if (method.isAbstract()) {
            return false;
        }
        for (var superClass : entityClass.getSuperclasses()) {
            if (isEvent(superClass, method)) {
                return false;
            }
            if (superClass == method.getDeclaringClass()) {
                break;
            }
        }
        if (method.isFinal()) {
            warnings.accept(method + " cannot be an event of " + entityClass.getName() + ", because it is final");
            return false;
        }
        return true;
    }

    private boolean isEvent(ClassMetadata type, MethodMetadata method) {
        if (type.hasAnnotation(Transformed.class)) {
            return type.getDeclaredMethods(EntityGenerator.REMAPPED_TEMPLATE.formatted(method.getName()))
                       .stream()
                       .anyMatch(m -> m.getDescriptor().equals(method.getDescriptor()));
        }
        return type.hasAnnotation(Entity.class) &&
               eventMethods(type, _ -> {
               }).stream().anyMatch(m -> sameSignature(m, method));
    }

    private void addInterfaces(ClassMetadata entityClass, Set<ClassMetadata> result) {
        for (var name : entityInterfaceNames(entityClass)) {
            if (name.equals(ALL_METHODS_MARKER)) {
                continue;
            }
            var cm = lookup.apply(name);
            if (cm != null) {
                result.add(cm);
            }
        }
    }

    /**
     * The entity interfaces that the class or one of its superclasses implements.
     */
    private Set<ClassMetadata> implemented(ClassMetadata entityClass, Set<ClassMetadata> entityInterfaces) {
        var allInterfaceNames = new HashSet<String>();
        addInterfaceNames(entityClass, allInterfaceNames);
        for (var superClass : entityClass.getSuperclasses()) {
            addInterfaceNames(superClass, allInterfaceNames);
        }

        var result = new HashSet<ClassMetadata>();
        for (var entityInterface : entityInterfaces) {
            if (allInterfaceNames.contains(entityInterface.getName())) {
                result.add(entityInterface);
            }
        }
        return result;
    }

    private void addInterfaceNames(ClassMetadata type, Set<String> names) {
        for (var name : type.getInterfaceNames()) {
            if (names.add(name)) {
                var superInterface = lookup.apply(name);
                if (superInterface != null) {
                    addInterfaceNames(superInterface, names);
                }
            }
        }
    }

    /**
     * When a method narrows the types of a generic method that it overrides, the compiler adds a bridge with the
     * original types that calls it. The event is the method, however it is called, and the bridge is left alone.
     */
    private static Set<MethodMetadata> replaceBridges(ClassMetadata entityClass, Set<MethodMetadata> eventMethods) {
        var result = new HashSet<MethodMetadata>();
        for (var method : eventMethods) {
            var target = bridgeTarget(entityClass, method);
            result.add(target == null ? method : target);
        }
        return result;
    }

    /**
     * @return the method of the class that the bridge calls, or null if the method is not a bridge to one
     */
    private static MethodMetadata bridgeTarget(ClassMetadata entityClass, MethodMetadata method) {
        if ((method.getAccessFlags() & ClassFile.ACC_BRIDGE) == 0 || method.getDeclaringClass() != entityClass) {
            return null;
        }
        var code = method.getMethodModel().code().orElse(null);
        if (code == null) {
            return null;
        }
        for (var element : code) {
            // Other bridges, which make a method of a superclass accessible, call the superclass
            if (element instanceof InvokeInstruction call && call.opcode() == Opcode.INVOKEVIRTUAL &&
                call.name().equalsString(method.getName())) {
                for (var target : entityClass.getDeclaredMethods(method.getName())) {
                    if (target != method && target.getDescriptor().equals(call.type().stringValue())) {
                        return target;
                    }
                }
            }
        }
        return null;
    }

    /**
     * Finds the method of the class, or else of its nearest superclass, that matches the given interface method.
     */
    private MethodMetadata findMatchingMethod(ClassMetadata entityClass, MethodMetadata interfaceMethod) {
        for (var method : entityClass.getMethods(interfaceMethod.getName())) {
            if (method.getDescriptor().equals(interfaceMethod.getDescriptor())) {
                return method;
            }
        }
        for (var superClass : entityClass.getSuperclasses()) {
            for (var method : superClass.getMethods(interfaceMethod.getName())) {
                if (method.getDescriptor().equals(interfaceMethod.getDescriptor())) {
                    return method;
                }
            }
        }
        return null;
    }
}
