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

import com.hellblazer.primeMover.annotations.Blocking;
import com.hellblazer.primeMover.annotations.Entity;
import com.hellblazer.primeMover.annotations.Transformed;

import java.io.IOException;
import java.lang.classfile.*;
import java.lang.classfile.attribute.*;
import java.lang.classfile.instruction.SwitchCase;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Transforms Entity classes into PrimeMover entities using the Java 25 ClassFile API (JEP 484).
 * <p>
 * This class generates bytecode to transform method calls into simulation events using native
 * Java ClassFile API without external dependencies.
 * <p>
 * Key responsibilities:
 * - Transform method calls into simulation events
 * - Generate EntityReference implementation methods (__invoke, __signatureFor)
 * - Handle method remapping for event processing
 * - Manage primitive type boxing/unboxing for event parameters
 *
 * @author hal.hildebrand
 */
public class EntityGenerator {

    // === Method Names ===
    private static final String INVOKE        = "__invoke";
    private static final String SIGNATURE_FOR = "__signatureFor";
    private static final String EVENT_COUNT   = "__eventCount";
    /** Recorded in @Transformed. Raise it when classes transformed before cannot work with those transformed after. */
    private static final int    FORMAT_VERSION = 1;

    // === Templates ===
    static final String REMAPPED_TEMPLATE = "%s$event";

    // === Method Ordering ===
    private static final Comparator<MethodMetadata> METHOD_ORDER = Comparator.comparing(MethodMetadata::getName)
                                                                             .thenComparing(MethodMetadata::getDescriptor);

    // === Size Limits ===
    private static final long MAX_CLASS_SIZE = 10 * 1024 * 1024; // 10 MB

    // === ClassFile API Constants ===
    private static final ClassDesc OBJECT_CLASS           = ConstantDescs.CD_Object;
    private static final ClassDesc STRING_CLASS           = ConstantDescs.CD_String;
    private static final ClassDesc OBJECT_ARRAY_CLASS     = ClassDesc.of(Object.class.getCanonicalName()).arrayType();
    private static final ClassDesc ENTITY_REFERENCE_CLASS = ClassDesc.of(
        "com.hellblazer.primeMover.api.EntityReference");
    private static final ClassDesc FRAMEWORK_CLASS        = ClassDesc.of("com.hellblazer.primeMover.runtime.Framework");
    private static final ClassDesc DEVI_CLASS             = ClassDesc.of("com.hellblazer.primeMover.runtime.Devi");
    private static final ClassDesc TRANSFORMED_CLASS      = ClassDesc.of(
        "com.hellblazer.primeMover.annotations.Transformed");

    // === Method Type Descriptors ===
    private static final MethodTypeDesc INVOKE_METHOD_TYPE                = MethodTypeDesc.of(OBJECT_CLASS,
                                                                                              ConstantDescs.CD_int,
                                                                                              OBJECT_ARRAY_CLASS);
    private static final MethodTypeDesc SIGNATURE_FOR_METHOD_TYPE         = MethodTypeDesc.of(STRING_CLASS,
                                                                                              ConstantDescs.CD_int);
    private static final MethodTypeDesc GET_CONTROLLER_METHOD_TYPE        = MethodTypeDesc.of(DEVI_CLASS);
    private static final MethodTypeDesc POST_EVENT_METHOD_TYPE            = MethodTypeDesc.of(ConstantDescs.CD_void,
                                                                                              ENTITY_REFERENCE_CLASS,
                                                                                              ConstantDescs.CD_int,
                                                                                              OBJECT_ARRAY_CLASS);
    private static final MethodTypeDesc POST_CONTINUING_EVENT_METHOD_TYPE = MethodTypeDesc.of(OBJECT_CLASS,
                                                                                              ENTITY_REFERENCE_CLASS,
                                                                                              ConstantDescs.CD_int,
                                                                                              OBJECT_ARRAY_CLASS);

    private static final MethodTypeDesc EVENT_COUNT_METHOD_TYPE           = MethodTypeDesc.of(ConstantDescs.CD_int);

    // === Boxing, by primitive type descriptor ===
    private static final Map<String, Boxing> BOXING = Stream.of(
        new Boxing(ConstantDescs.CD_int, ConstantDescs.CD_Integer, "intValue"),
        new Boxing(ConstantDescs.CD_long, ConstantDescs.CD_Long, "longValue"),
        new Boxing(ConstantDescs.CD_double, ConstantDescs.CD_Double, "doubleValue"),
        new Boxing(ConstantDescs.CD_float, ConstantDescs.CD_Float, "floatValue"),
        new Boxing(ConstantDescs.CD_boolean, ConstantDescs.CD_Boolean, "booleanValue"),
        new Boxing(ConstantDescs.CD_byte, ConstantDescs.CD_Byte, "byteValue"),
        new Boxing(ConstantDescs.CD_short, ConstantDescs.CD_Short, "shortValue"),
        new Boxing(ConstantDescs.CD_char, ConstantDescs.CD_Character, "charValue")
    ).collect(Collectors.toUnmodifiableMap(boxing -> boxing.primitive().descriptorString(), boxing -> boxing));

    /** How to turn a primitive type into its wrapper and back */
    private record Boxing(ClassDesc primitive, ClassDesc wrapper, String unboxMethod) {
        void box(CodeBuilder codeBuilder) {
            codeBuilder.invokestatic(wrapper, "valueOf", MethodTypeDesc.of(wrapper, primitive));
        }

        void unbox(CodeBuilder codeBuilder) {
            codeBuilder.checkcast(wrapper);
            codeBuilder.invokevirtual(wrapper, unboxMethod, MethodTypeDesc.of(primitive));
        }
    }

    // === Instance State ===
    private final ClassMetadata clazz;
    private final String        className;
    private final ClassDesc     classDesc;
    private final String        timestamp;
    private final ClassFile     classFile;
    /** The nearest superclass that is an entity, or null */
    private final ClassDesc     parentEntity;

    // Event Processing State
    private final Set<MethodMetadata>          blockingMethods;
    private final Map<Integer, MethodMetadata> indexToMethod;
    private final Map<MethodMetadata, Integer> methodToIndex;
    private final Map<String, MethodMetadata>  methodIndex;

    /**
     * Creates a new EntityGenerator for the specified class and events, which records no timestamp.
     *
     * @param clazz  The class to transform
     * @param events The set of methods to transform into events
     */
    public EntityGenerator(ClassMetadata clazz, Set<MethodMetadata> events) {
        this(clazz, events, "");
    }

    /**
     * Creates a new EntityGenerator for the specified class and events with a specific timestamp.
     *
     * @param clazz     The class to transform
     * @param events    The set of methods to transform into events
     * @param timestamp The date to record in the @Transformed annotation, or empty for none
     */
    public EntityGenerator(ClassMetadata clazz, Set<MethodMetadata> events, String timestamp) {
        this(clazz, events, timestamp, ClassFile.of());
    }

    /**
     * Creates a new EntityGenerator that builds with the given ClassFile.
     *
     * @param clazz     The class to transform, linked to its superclasses
     * @param events    The set of methods to transform into events. Those that the class does not declare are
     *                  overridden. Abstract methods are left to the class that implements them.
     * @param timestamp The date to record in the @Transformed annotation, or empty for none
     * @param classFile Must be able to resolve the classes that the methods refer to
     */
    public EntityGenerator(ClassMetadata clazz, Set<MethodMetadata> events, String timestamp, ClassFile classFile) {
        this.clazz = Objects.requireNonNull(clazz, "clazz cannot be null");
        this.className = clazz.getName();
        this.classDesc = ClassDesc.of(className);
        this.timestamp = Objects.requireNonNull(timestamp, "timestamp cannot be null");

        this.classFile = Objects.requireNonNull(classFile, "classFile cannot be null");
        this.parentEntity = findParentEntity(clazz);

        // Initialize collections
        this.indexToMethod = new HashMap<>();
        this.methodToIndex = new HashMap<>();
        this.methodIndex = new HashMap<>();
        this.blockingMethods = new HashSet<>();

        initializeEventMappings(Objects.requireNonNull(events, "events cannot be null"));
        requireFreeNames();
    }

    /**
     * The class file would have the same method twice, and the JVM would refuse to load it
     */
    private void requireFreeNames() {
        for (var event : indexToMethod.values()) {
            var name = REMAPPED_TEMPLATE.formatted(event.getName());
            for (var method : clazz.getDeclaredMethods(name)) {
                if (method.getDescriptor().equals(event.getDescriptor())) {
                    throw new IllegalStateException(
                        "[EntityGenerator] " + className + " declares " + name + event.getDescriptor() +
                        ", the name that the transform needs for the event " + event.getName() + ". Rename the method");
                }
            }
        }
    }

    /**
     * Generates the transformed bytecode for the entity class using ClassFile API, with its references to Kronos changed
     * to Kairos.
     *
     * @return byte array containing the generated bytecode
     * @throws IOException if there's an error reading the class resource
     */
    public byte[] generate() throws IOException {
        byte[] originalBytes = clazz.getOriginalBytes();
        if (originalBytes.length > MAX_CLASS_SIZE) {
            throw new IllegalStateException(
                "[EntityGenerator] Class file exceeds maximum size: " +
                originalBytes.length + " bytes for class " + clazz.getName() +
                " (maximum: " + MAX_CLASS_SIZE + " bytes)");
        }
        ClassModel originalClass = classFile.parse(originalBytes);

        // Rebuild the class completely with correct method ordering
        var generated = classFile.build(originalClass.thisClass().asSymbol(), classBuilder -> {
            // Copy class-level attributes but build methods in correct order
            buildTransformedClass(classBuilder, originalClass);
        });
        return ClassTransformer.remapApi(classFile, classFile.parse(generated));
    }

    /**
     * Turn the value on the stack into an object, if its type is primitive
     */
    private static void boxIfPrimitive(CodeBuilder codeBuilder, TypeMetadata type) {
        if (type.isPrimitive()) {
            BOXING.get(type.getDescriptor()).box(codeBuilder);
        }
    }

    /**
     * Build a human-readable method signature string
     */
    private String buildMethodSignature(MethodMetadata methodMetadata) {
        var signature = new StringBuilder();
        signature.append('<')
                 .append(className)
                 .append(": ")
                 .append(methodMetadata.getReturnType())
                 .append(" ")
                 .append(methodMetadata.getName())
                 .append('(');

        boolean first = true;
        for (var param : methodMetadata.getParameters()) {
            if (!first) {
                signature.append(", ");
            }
            signature.append(param.getType());
            first = false;
        }

        signature.append(")>");
        return signature.toString();
    }

    /**
     * Build the transformed class with correct method ordering
     */
    private void buildTransformedClass(ClassBuilder classBuilder, ClassModel originalClass) {
        setClassMetadata(classBuilder, originalClass);
        copyNonMethodElements(classBuilder, originalClass);
        configureInterfaces(classBuilder);
        addTransformedAnnotation(classBuilder, originalClass);
        copyConstructors(classBuilder, originalClass);
        generateEventMethodPairs(classBuilder, originalClass);
        generateInheritedEvents(classBuilder);
        copyRegularMethods(classBuilder, originalClass);
        generateEntityReferenceMethods(classBuilder);
    }

    /**
     * Set basic class metadata (flags and superclass)
     */
    private void setClassMetadata(ClassBuilder classBuilder, ClassModel originalClass) {
        classBuilder.withFlags(originalClass.flags().flagsMask());
        if (originalClass.superclass().isPresent()) {
            classBuilder.withSuperclass(originalClass.superclass().get().asSymbol());
        }
    }

    /**
     * Copy non-method elements from the original class (fields, etc.)
     */
    private void copyNonMethodElements(ClassBuilder classBuilder, ClassModel originalClass) {
        for (ClassElement element : originalClass) {
            if (!(element instanceof MethodModel) && !(element instanceof Interfaces)) {
                classBuilder.with(element);
            }
        }
    }

    /**
     * Configure class interfaces (original interfaces + EntityReference)
     */
    private void configureInterfaces(ClassBuilder classBuilder) {
        var originalInterfaces = clazz.getInterfaceNames().stream()
                                      .map(ClassDesc::of)
                                      .toArray(ClassDesc[]::new);

        var allInterfaces = new ClassDesc[originalInterfaces.length + 1];
        System.arraycopy(originalInterfaces, 0, allInterfaces, 0, originalInterfaces.length);
        allInterfaces[originalInterfaces.length] = ENTITY_REFERENCE_CLASS;

        classBuilder.withInterfaceSymbols(allInterfaces);
    }

    /**
     * Add @Transformed annotation to the class
     */
    private void addTransformedAnnotation(ClassBuilder classBuilder, ClassModel originalClass) {
        // The builder keeps one such attribute, so this has to carry the original annotations too
        var annotations = new ArrayList<Annotation>();
        originalClass.findAttribute(Attributes.runtimeVisibleAnnotations())
                     .ifPresent(original -> original.annotations()
                                                    .stream()
                                                    .filter(a -> !a.classSymbol().equals(TRANSFORMED_CLASS))
                                                    .forEach(annotations::add));
        var elements = new ArrayList<AnnotationElement>();
        elements.add(AnnotationElement.ofString("value", EntityGenerator.class.getName()));
        elements.add(AnnotationElement.ofInt("version", FORMAT_VERSION));
        if (!timestamp.isEmpty()) {
            elements.add(AnnotationElement.ofString("date", timestamp));
        }
        annotations.add(Annotation.of(TRANSFORMED_CLASS, elements));
        classBuilder.with(RuntimeVisibleAnnotationsAttribute.of(annotations));
    }

    /**
     * Copy constructors from the original class
     */
    private void copyConstructors(ClassBuilder classBuilder, ClassModel originalClass) {
        for (MethodModel methodModel : originalClass.methods()) {
            if (methodModel.methodName().stringValue().equals("<init>")) {
                classBuilder.with(methodModel);
            }
        }
    }

    /**
     * Generate event wrapper methods and their corresponding $event methods in pairs
     */
    private void generateEventMethodPairs(ClassBuilder classBuilder, ClassModel originalClass) {
        for (MethodModel methodModel : originalClass.methods()) {
            var methodName = methodModel.methodName().stringValue();
            if (!methodName.equals("<init>")) {
                var methodMetadata = findMethodMetadata(methodModel);
                if (methodMetadata != null) {
                    generateEventWrapperMethod(classBuilder, methodMetadata, methodModel);
                    generateRemappedEventMethod(classBuilder, methodModel, methodName);
                }
            }
        }
    }

    /**
     * Override the methods of superclasses that are events only in this class. The $event method calls the superclass.
     */
    private void generateInheritedEvents(ClassBuilder classBuilder) {
        for (int index : getSortedMethodKeys()) {
            var method = indexToMethod.get(index);
            if (method.getDeclaringClass().getName().equals(className)) {
                continue;
            }
            var methodType = method.getMethodTypeDesc();
            generateEventWrapperMethod(classBuilder, method, method.getMethodModel());
            classBuilder.withMethodBody(REMAPPED_TEMPLATE.formatted(method.getName()), methodType,
                                        ClassFile.ACC_PROTECTED, codeBuilder -> {
                                            codeBuilder.aload(0);
                                            for (int i = 0; i < methodType.parameterCount(); i++) {
                                                codeBuilder.loadLocal(TypeKind.from(methodType.parameterType(i)),
                                                                      codeBuilder.parameterSlot(i));
                                            }
                                            codeBuilder.invokespecial(ClassDesc.of(clazz.getSuperclassName()),
                                                                      method.getName(), methodType);
                                            codeBuilder.return_(TypeKind.from(methodType.returnType()));
                                        });
        }
    }

    /**
     * Generate the $event method, which has the original code
     */
    private void generateRemappedEventMethod(ClassBuilder classBuilder, MethodModel methodModel, String methodName) {
        var eventMethodName = REMAPPED_TEMPLATE.formatted(methodName);
        var eventMethodFlags = ClassFile.ACC_PROTECTED;

        classBuilder.withMethod(eventMethodName, methodModel.methodTypeSymbol(), eventMethodFlags,
                                methodBuilder -> {
                                    MethodTransform methodTransform = (mb, me) -> {
                                        // The wrapper has the flags and the annotations
                                        if (!(me instanceof AccessFlags) && !isAnnotations(me)) {
                                            mb.with(me);
                                        }
                                    };

                                    methodBuilder.transform(methodModel, methodTransform);
                                });
    }

    /**
     * Copy regular non-event methods from the original class
     */
    private void copyRegularMethods(ClassBuilder classBuilder, ClassModel originalClass) {
        for (MethodModel methodModel : originalClass.methods()) {
            var methodName = methodModel.methodName().stringValue();
            if (!methodName.equals("<init>")) {
                var methodMetadata = findMethodMetadata(methodModel);
                if (methodMetadata == null) {
                    classBuilder.with(methodModel);
                }
            }
        }
    }

    /**
     * Generate EntityReference interface methods (__invoke and __signatureFor)
     */
    private void generateEntityReferenceMethods(ClassBuilder classBuilder) {
        generateInvokeMethod(classBuilder);
        generateSignatureForMethod(classBuilder);
        generateEventCountMethod(classBuilder);
    }

    /**
     * Generate the static method that answers how many events the class has, with those it inherits. The events of a
     * subclass are numbered from there, so that a number means the same event throughout a hierarchy. It is worked out
     * at run time, so a superclass can change without its subclasses being transformed again.
     */
    private void generateEventCountMethod(ClassBuilder classBuilder) {
        classBuilder.withMethodBody(EVENT_COUNT, EVENT_COUNT_METHOD_TYPE,
                                    ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC | ClassFile.ACC_SYNTHETIC,
                                    codeBuilder -> {
                                        codeBuilder.ldc(indexToMethod.size());
                                        addInheritedEventCount(codeBuilder);
                                        codeBuilder.ireturn();
                                    });
    }

    /**
     * Turn the index of an event of this class, which is on the stack, into its number in the hierarchy
     */
    private void addInheritedEventCount(CodeBuilder codeBuilder) {
        if (parentEntity != null) {
            codeBuilder.invokestatic(parentEntity, EVENT_COUNT, EVENT_COUNT_METHOD_TYPE);
            codeBuilder.iadd();
        }
    }

    /**
     * Generate a switch on the event number in the first parameter. The superclass handles the numbers that are not
     * this class's own.
     */
    private void generateEventSwitch(CodeBuilder codeBuilder, String methodName, MethodTypeDesc methodType,
                                     BiConsumer<CodeBuilder, Integer> generateCase) {
        int[] keys = getSortedMethodKeys();
        Label defaultLabel = codeBuilder.newLabel();

        if (keys.length > 0) {
            codeBuilder.iload(1);
            if (parentEntity != null) {
                codeBuilder.invokestatic(parentEntity, EVENT_COUNT, EVENT_COUNT_METHOD_TYPE);
                codeBuilder.isub();
            }

            var cases = new ArrayList<SwitchCase>();
            for (int key : keys) {
                cases.add(SwitchCase.of(key, codeBuilder.newLabel()));
            }
            codeBuilder.tableswitch(keys[0], keys[keys.length - 1], defaultLabel, cases);

            for (int i = 0; i < keys.length; i++) {
                codeBuilder.labelBinding(cases.get(i).target());
                generateCase.accept(codeBuilder, keys[i]);
            }
        }

        codeBuilder.labelBinding(defaultLabel);
        if (parentEntity != null) {
            codeBuilder.aload(0);
            codeBuilder.iload(1);
            if (methodType.parameterCount() > 1) {
                codeBuilder.aload(2);
            }
            codeBuilder.invokespecial(parentEntity, methodName, methodType);
            codeBuilder.areturn();
        } else {
            codeBuilder.new_(ClassDesc.of("java.lang.IllegalArgumentException"))
                       .dup()
                       .ldc("[EntityGenerator] Unknown event index for class " + className)
                       .invokespecial(ClassDesc.of("java.lang.IllegalArgumentException"), "<init>",
                                      MethodTypeDesc.of(ConstantDescs.CD_void, STRING_CLASS))
                       .athrow();
        }
    }

    /**
     * Find the nearest superclass that is an entity, whose events this class inherits.
     */
    private static ClassDesc findParentEntity(ClassMetadata clazz) {
        for (var superClass : clazz.getSuperclasses()) {
            if (superClass.hasAnnotation(Transformed.class)) {
                if (!superClass.getDeclaredMethods(EVENT_COUNT).isEmpty()) {
                    return ClassDesc.of(superClass.getName());
                }
                if (!superClass.getDeclaredMethods(INVOKE).isEmpty()) {
                    throw new IllegalStateException(
                        "[EntityGenerator] " + clazz.getName() + " extends " + superClass.getName() +
                        ", which was written by hand or transformed by a version of Prime Mover before 1.1.0. " +
                        "Transform the superclass again with this version");
                }
                // Hand written, and not itself an entity reference
            } else if (superClass.hasAnnotation(Entity.class)) {
                return ClassDesc.of(superClass.getName());
            }
        }
        return null;
    }

    private static boolean isAnnotations(MethodElement element) {
        return switch (element) {
            case RuntimeVisibleAnnotationsAttribute _, RuntimeInvisibleAnnotationsAttribute _,
                 RuntimeVisibleParameterAnnotationsAttribute _, RuntimeInvisibleParameterAnnotationsAttribute _,
                 RuntimeVisibleTypeAnnotationsAttribute _, RuntimeInvisibleTypeAnnotationsAttribute _ -> true;
            default -> false;
        };
    }

    /**
     * Find MethodMetadata that matches a MethodModel using O(1) HashMap lookup
     */
    private MethodMetadata findMethodMetadata(MethodModel methodModel) {
        var name = methodModel.methodName().stringValue();
        var descriptor = methodModel.methodTypeSymbol().descriptorString();
        return methodIndex.get(name + ":" + descriptor);
    }

    /**
     * Generate an event wrapper method with the original method name
     */
    private void generateEventWrapperMethod(ClassBuilder classBuilder, MethodMetadata originalMethod,
                                            MethodModel methodModel) {
        // Use the original method name for the event wrapper
        String wrapperMethodName = originalMethod.getName();

        // The wrapper only posts the event. If it were synchronized, a blocking event would hold the monitor while its
        // caller waits, and the event loop would hang on the next caller.
        int accessFlags = methodModel.flags().flagsMask() & ~(ClassFile.ACC_NATIVE | ClassFile.ACC_SYNCHRONIZED);

        classBuilder.withMethod(wrapperMethodName,
                                MethodTypeDesc.ofDescriptor(originalMethod.getDescriptor()), accessFlags,
                                methodBuilder -> {
                                    // Generic types, exceptions, parameter names and annotations, for the compiler
                                    // and for reflection
                                    for (var element : methodModel) {
                                        if (!(element instanceof AccessFlags) && !(element instanceof CodeModel)) {
                                            methodBuilder.with(element);
                                        }
                                    }
                                    methodBuilder.withCode(codeBuilder -> {
                                        // Get method index
                                        Integer methodIdx = methodToIndex.get(originalMethod);
                                        if (methodIdx == null) {
                                            throw new IllegalStateException(
                                                "[EntityGenerator] No event index found for method: " +
                                                originalMethod.getName() + originalMethod.getDescriptor() +
                                                " in class " + className);
                                        }

                                        // Call Framework.getController()
                                        codeBuilder.invokestatic(FRAMEWORK_CLASS, "getController",
                                                                 GET_CONTROLLER_METHOD_TYPE);

                                        // Load 'this' for posting the event
                                        codeBuilder.aload(0);

                                        // Load method index
                                        codeBuilder.ldc(methodIdx);
                                        addInheritedEventCount(codeBuilder);

                                        // Create and populate arguments array
                                        int paramCount = originalMethod.getParameterCount();
                                        codeBuilder.ldc(paramCount);
                                        codeBuilder.anewarray(OBJECT_CLASS);

                                        // Store each parameter in the array
                                        var paramTypes = originalMethod.getParameters();
                                        for (int i = 0; i < paramTypes.size(); i++) {
                                            var type = paramTypes.get(i).getType();
                                            codeBuilder.dup();
                                            codeBuilder.ldc(i);
                                            // long and double take two local slots, so the slot is not i + 1
                                            codeBuilder.loadLocal(TypeKind.fromDescriptor(type.getDescriptor()),
                                                                  codeBuilder.parameterSlot(i));
                                            boxIfPrimitive(codeBuilder, type);
                                            codeBuilder.aastore();
                                        }

                                        // Determine which post method to call based on blocking status
                                        if (blockingMethods.contains(originalMethod)) {
                                            codeBuilder.invokevirtual(DEVI_CLASS, "postContinuingEvent",
                                                                      POST_CONTINUING_EVENT_METHOD_TYPE);
                                            // The caller resumes here with the value the event returned
                                            returnContinuationResult(codeBuilder, originalMethod);
                                        } else {
                                            codeBuilder.invokevirtual(DEVI_CLASS, "postEvent", POST_EVENT_METHOD_TYPE);
                                            // Only void methods are non-blocking
                                            codeBuilder.return_();
                                        }
                                    });
                                });
    }

    /**
     * Generate a single case in the __invoke switch statement
     */
    private void generateInvokeCase(CodeBuilder codeBuilder, int methodIdx) {
        MethodMetadata methodMetadata = indexToMethod.get(methodIdx);
        if (methodMetadata == null) {
            throw new IllegalArgumentException(
                "[EntityGenerator] No method found for event index " + methodIdx +
                " in class " + className);
        }

        // Load 'this'
        codeBuilder.aload(0);

        // Load and unbox parameters from Object array
        var paramTypes = methodMetadata.getParameters();
        for (int i = 0; i < paramTypes.size(); i++) {
            codeBuilder.aload(2); // Load args array
            codeBuilder.ldc(i);   // Load index
            codeBuilder.aaload(); // Get args[i]
            castOrUnbox(codeBuilder, paramTypes.get(i).getType());
        }

        // Call this class's own version, even if a subclass has overridden the event. A subclass that is an entity has a
        // number of its own for that, so this number means that the subclass called super.
        codeBuilder.invokespecial(classDesc, REMAPPED_TEMPLATE.formatted(methodMetadata.getName()),
                                  MethodTypeDesc.ofDescriptor(methodMetadata.getDescriptor()));

        // Handle return value
        var returnType = methodMetadata.getReturnType();
        if (returnType.isVoid()) {
            codeBuilder.aload(0); // Return 'this' for void methods
        } else {
            boxIfPrimitive(codeBuilder, returnType);
        }
        codeBuilder.areturn();
    }

    /**
     * Get sorted array of method indices for switch table generation
     */
    private int[] getSortedMethodKeys() {
        return indexToMethod.keySet().stream().mapToInt(Integer::intValue).sorted().toArray();
    }

    /**
     * Generate the __invoke method for EntityReference interface using ClassFile API
     */
    private void generateInvokeMethod(ClassBuilder classBuilder) {
        classBuilder.withMethodBody(INVOKE, INVOKE_METHOD_TYPE, ClassFile.ACC_PUBLIC,
                                    codeBuilder -> generateEventSwitch(codeBuilder, INVOKE, INVOKE_METHOD_TYPE,
                                                                       this::generateInvokeCase));
    }

    /**
     * Generate a single case in the __signatureFor switch statement
     */
    private void generateSignatureCase(CodeBuilder codeBuilder, int methodIdx) {
        MethodMetadata methodMetadata = indexToMethod.get(methodIdx);
        if (methodMetadata == null) {
            codeBuilder.ldc("");
        } else {
            String signature = buildMethodSignature(methodMetadata);
            codeBuilder.ldc(signature);
        }
        codeBuilder.areturn();
    }

    /**
     * Generate the __signatureFor method for EntityReference interface using ClassFile API
     */
    private void generateSignatureForMethod(ClassBuilder classBuilder) {
        classBuilder.withMethodBody(SIGNATURE_FOR, SIGNATURE_FOR_METHOD_TYPE, ClassFile.ACC_PUBLIC,
                                    codeBuilder -> generateEventSwitch(codeBuilder, SIGNATURE_FOR,
                                                                       SIGNATURE_FOR_METHOD_TYPE,
                                                                       this::generateSignatureCase));
    }

    /**
     * Initialize event mappings and determine which methods are blocking.
     * Uses sequential ordinals based on alphabetical ordering for stability.
     * Ordinals are deterministic and stable across JVM restarts as long as the
     * method set remains unchanged, which is sufficient for semantic versioning.
     */
    private void initializeEventMappings(Set<MethodMetadata> eventMethods) {
        var sortedMethods = eventMethods.stream()
                                        .filter(m -> !m.isAbstract())
                                        .sorted(METHOD_ORDER)
                                        .toList();

        for (int ordinal = 0; ordinal < sortedMethods.size(); ordinal++) {
            var mi = sortedMethods.get(ordinal);

            indexToMethod.put(ordinal, mi);
            methodToIndex.put(mi, ordinal);

            // Build O(1) lookup index: "name:descriptor" -> MethodMetadata
            var methodKey = mi.getName() + ":" + mi.getDescriptor();
            methodIndex.put(methodKey, mi);

            // Determine if this is a blocking event
            if (isBlockingEvent(mi)) {
                blockingMethods.add(mi);
            }
        }
    }

    private boolean isBlockingEvent(MethodMetadata mi) {
        return !mi.isVoid() || mi.hasAnnotation(Blocking.class);
    }

    /**
     * Return the Object on the stack, which is what the blocking event returned, as the method's return type. A null
     * for a primitive type, which a blocking primitive may resume its caller with, returns that type's zero.
     */
    private void returnContinuationResult(CodeBuilder codeBuilder, MethodMetadata method) {
        var returnType = method.getReturnType();

        if (returnType.isVoid()) {
            codeBuilder.pop();
            codeBuilder.return_();
        } else if (returnType.isPrimitive()) {
            var kind = TypeKind.fromDescriptor(returnType.getDescriptor());
            var noValue = codeBuilder.newLabel();
            codeBuilder.dup();
            codeBuilder.ifnull(noValue);
            castOrUnbox(codeBuilder, returnType);
            codeBuilder.return_(kind);
            codeBuilder.labelBinding(noValue);
            codeBuilder.pop();
            loadZero(codeBuilder, kind);
            codeBuilder.return_(kind);
        } else {
            castOrUnbox(codeBuilder, returnType);
            codeBuilder.areturn();
        }
    }

    /**
     * Load the default value of a primitive type
     */
    private static void loadZero(CodeBuilder codeBuilder, TypeKind kind) {
        switch (kind.asLoadable()) {
            case INT -> codeBuilder.iconst_0();
            case LONG -> codeBuilder.lconst_0();
            case FLOAT -> codeBuilder.fconst_0();
            case DOUBLE -> codeBuilder.dconst_0();
            default -> throw new IllegalArgumentException("[EntityGenerator] Not a primitive type: " + kind);
        }
    }

    /**
     * Turn the Object on the stack into a value of the given type
     */
    private static void castOrUnbox(CodeBuilder codeBuilder, TypeMetadata type) {
        if (type.isPrimitive()) {
            BOXING.get(type.getDescriptor()).unbox(codeBuilder);
        } else {
            codeBuilder.checkcast(ClassDesc.ofDescriptor(type.getDescriptor()));
        }
    }
}
