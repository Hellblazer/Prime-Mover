# Prime Mover Transform Module

## Overview

The transform module implements the bytecode transformation engine for Prime Mover. It uses Java 25's ClassFile API (JEP 484) to transform `@Entity` classes into discrete event simulation entities at compile or runtime.

**Artifact**: `com.hellblazer.primeMover:transform`

## Purpose

This module:
1. **Scans** compiled classes for `@Entity` annotations
2. **Analyzes** entity structure and identifies event methods
3. **Transforms** bytecode to convert method calls into event scheduling
4. **Generates** the methods of `EntityReference`, which run an event by its number
5. **Rewrites** `Kronos` calls to `Kairos` runtime implementation

## Architecture

### Transformation Pipeline

```
Raw Bytecode
    |
    v
SimulationTransform - Main orchestrator
    |
    v
ClassScanner - Scans directories/JARs for @Entity classes
    |
    v
ClassMetadata - Analyzes class structure and annotations
    |
    v
EventSelector - Decides which methods are events
    |
    v
EntityGenerator - Transforms entity class bytecode
                - Generates __invoke() and __signatureFor() methods
                - Rewrites Kronos → Kairos calls
                - Renames event methods to *$event pattern
    |
    v
Transformed Bytecode
```

### Key Components

#### `ClassScanner`
Scans compiled class directories or JAR files for `@Entity` classes and builds metadata about them.

**Responsibilities:**
- Directory and JAR traversal
- Class file identification using ClassFile API
- Annotation scanning (`@Entity`, `@Blocking`, `@Event`, `@NonEvent`)
- Metadata extraction and building
- Batch processing coordination

**Key Methods:**
```java
ClassScanner addClasspathEntry(Path entry)      // Add directory or JAR to scan
ClassScanner addDependency(Path entry)           // Add a place to look for superclasses and interfaces
ClassScanner scan()                              // Perform scanning
Collection<ClassMetadata> getAllClasses()        // Get what was scanned
List<ClassMetadata> getClassesWithAnnotation(String annotationName) // For example, the entities
ClassMetadata getClass(String className)         // Get a scanned class, by its binary name
ClassMetadata findClass(String className)        // The same, or a class of the dependencies
```

#### `ClassMetadata`
Represents the structure of an entity class - what will be transformed.

**Captured Information:**
```java
String getName()                             // Binary name
ClassMetadata getSuperclass()                // And getSuperclasses(), getInterfaces()
List<MethodMetadata> getDeclaredMethods()    // Methods of the class
Collection<AnnotationMetadata> getAnnotations() // Class-level annotations
byte[] getOriginalBytes()                    // The class file
```

#### `MethodMetadata`
Represents a single method in an entity class.

**Captured Information:**
```java
String getName()                             // Method name
MethodTypeDesc getMethodTypeDesc()           // Return type and parameters
int getAccessFlags()                         // public, static, etc.
boolean hasAnnotation(Class<?> annotation)   // For example, Blocking.class
Collection<AnnotationMetadata> getAnnotations() // Method-level annotations
```

#### `AnnotationMetadata`
Represents an annotation on a class or method.

**Used For:**
- `@Entity` - Identifies simulation entities
- `@Blocking` - Marks blocking event methods
- `@Event` - Explicitly includes methods as events
- `@NonEvent` - Explicitly excludes methods from events

#### `TypeMetadata`
Represents type information (classes, interfaces, primitives).

**Usage:**
- Type hierarchy analysis
- Parameter type information
- Return type validation

#### `ParameterMetadata`
Represents a method parameter.

**Contains:**
```java
int getIndex()                  // Position in signature
TypeMetadata getType()          // Parameter type
```

#### `EntityGenerator`
Transforms entity class bytecode to implement simulation event semantics using Java 25 ClassFile API.

**Transformation Process:**
1. Checks for `@Transformed` annotation - skips if already transformed (prevents double transformation)
2. Numbers the event methods it is given, which `EventSelector` chose
3. Generates `__invoke(int event, Object[] arguments) throws Throwable` method with switch-based dispatch
4. Generates `__signatureFor(int event)` method for debugging
5. Renames original event methods to `<originalName>$event`, and generates methods with the original names that post the events
6. Rewrites all `Kronos.*` calls to `Kairos.*` using ClassRemapper
7. Adds `@Transformed` annotation (allows multiple tools to coexist safely)
8. Handles primitive type boxing/unboxing for event parameters

**Note**: The `@Transformed` annotation guard allows Maven plugin, sim-agent, and IntelliJ JPS plugin to be used together. Whichever tool transforms first marks the class; subsequent tools skip it.

**Generated Code Pattern (conceptual):**
```java
// In transformed entity class (implements EntityReference):
public Object __invoke(int event, Object[] arguments) throws Throwable {
    return switch (event) {
        case 0 -> { closeAccount$event((String) arguments[0]); yield null; }
        case 1 -> { openAccount$event((String) arguments[0]); yield null; }
        default -> throw new IllegalArgumentException("Unknown event: " + event);
    };
}

public String __signatureFor(int event) {
    return switch (event) {
        case 0 -> "<Bank: void closeAccount(java.lang.String)>";
        case 1 -> "<Bank: void openAccount(java.lang.String)>";
        default -> throw new IllegalArgumentException("Unknown event: " + event);
    };
}

// Original method renamed:
protected void openAccount$event(String name) {
    // Original method body with Kronos → Kairos rewritten
}
```

**Key Methods:**
```java
byte[] generate()   // The finished class
```

#### `SimulationTransform`
The main transformation orchestrator that coordinates the entire transformation process.

**Responsibilities:**
- Manages ClassScanner for discovering `@Entity` classes
- Coordinates transformation of multiple entity classes
- Provides filtering (e.g., exclude already transformed classes)
- Delegates actual bytecode transformation to EntityGenerator
- Manages API remapping (Kronos → Kairos)

**Transformation Workflow:**
1. **Scan Phase**: ClassScanner finds all `@Entity` classes in classpath
2. **Filter Phase**: `EXCLUDE_TRANSFORMED_FILTER` skips classes with `@Transformed` annotation
3. **Transform Phase**: For each entity class:
   - EntityGenerator analyzes metadata
   - Generates `__invoke()` and `__signatureFor()` methods
   - Renames event methods to `*$event` pattern
   - Rewrites Kronos → Kairos calls
   - Adds `@Transformed` annotation (marks class to prevent re-transformation)
4. **Dependent Classes**: Non-entity classes that reference `Kronos` get Kronos→Kairos remapping only
5. **Output Phase**: Answer the transformed bytecode. The plugins write it to the class files

**Key Methods:**
```java
SimulationTransform(Path classpathEntry)                        // Create from path
SimulationTransform(ClassScanner scanner)                       // Create from scanner
Map<ClassMetadata, byte[]> transformed()                        // The classes that change, transformed
Map<ClassMetadata, byte[]> transformed(Predicate<ClassMetadata> selector) // The same, for selected classes
EntityGenerator generatorOf(String classname)                   // For a single entity
List<String> warnings()                                         // Overrides that would run without an event
```

#### `ClassRemapper`
Handles bytecode-level class name remapping during transformation.

**Purpose:**
- Implements dynamic class name remapping
- Used for API class substitution
- Enables version compatibility

#### `ClassTransformer`
Transforms single classes. `SimulationTransform` and the agent both use it, so a class comes out the same from either.

**Purpose:**
- Creates the `EntityGenerator` of an entity, with its events
- Changes references to Kronos into Kairos in other classes

#### `EventSelector`
The rules for which methods of an entity are events: see [What Becomes an Event?](#what-becomes-an-event)

#### `ClassResolver`
Reads the metadata of single classes through a class loader, without loading them. The agent uses it in place of a `ClassScanner`.

## Usage Patterns

### Build-Time Transformation (Maven)

The `primemover-maven-plugin` uses this module:

```xml
<plugin>
    <groupId>com.hellblazer.primeMover</groupId>
    <artifactId>primemover-maven-plugin</artifactId>
    <version>1.3.0</version>
    <executions>
        <execution>
            <goals>
                <goal>transform</goal>
                <goal>transform-test</goal>
            </goals>
        </execution>
    </executions>
</plugin>
```

The goals bind themselves to `process-classes` and `process-test-classes`. A `<phase>` in an execution would bind both goals to it, and `transform-test` would run before the test classes are compiled.

The plugin:
1. Runs after javac compilation
2. Scans target/classes directory
3. Transforms each `@Entity` class
4. Overwrites class files with transformed versions

### Runtime Transformation (Java Agent)

The `sim-agent` module uses this for runtime transformation:

```bash
java -javaagent:sim-agent.jar MySimulation
```

The agent:
1. Intercepts class loading
2. Identifies `@Entity` classes
3. Transforms before class definition
4. Zero bytecode caching overhead

## Transformation Example

### Original Code
```java
@Entity
public class Bank {
    private Queue<String> queue = new LinkedList<>();

    public void openAccount(String name) {
        System.out.println("Opening: " + name);
        Kronos.sleep(50);
        System.out.println("Opened: " + name);
    }

    public void printQueue() {
        System.out.println("Queue: " + queue);
    }
}
```

### Conceptual Transformed Code
```java
@Transformed
@Entity
public class Bank implements EntityReference {
    private Queue<String> queue = new LinkedList<>();

    // Generated dispatch method - invoked by Controller
    public Object __invoke(int event, Object[] arguments) throws Throwable {
        return switch (event) {
            case 0 -> { openAccount$event((String) arguments[0]); yield null; }
            case 1 -> { printQueue$event(); yield null; }
            default -> throw new IllegalArgumentException("Unknown event: " + event);
        };
    }

    // Generated signature method - for debugging
    public String __signatureFor(int event) {
        return switch (event) {
            case 0 -> "<Bank: void openAccount(java.lang.String)>";
            case 1 -> "<Bank: void printQueue()>";
            default -> throw new IllegalArgumentException("Unknown event: " + event);
        };
    }

    // Original public methods now schedule events
    public void openAccount(String name) {
        Kairos.getController().postEvent(this, 0, name);
    }

    public void printQueue() {
        Kairos.getController().postEvent(this, 1);
    }

    // Original implementations renamed - executed by framework
    protected void openAccount$event(String name) {
        System.out.println("Opening: " + name);
        Kairos.sleep(50);  // Kronos rewritten to Kairos
        System.out.println("Opened: " + name);
    }

    protected void printQueue$event() {
        System.out.println("Queue: " + queue);
    }
}
```

**Note**: Transformed entities implement `EntityReference` directly - there is no separate generated class. The entity class becomes its own EntityReference implementation with `__invoke()` and `__signatureFor()` methods.

Events that their caller waits for are posted with `postContinuingEvent` instead: see [Blocking Behavior](#blocking-behavior).

## Inheritance

An entity can extend another entity:

- Its events are numbered after those of its superclass, and `__invoke()` and `__signatureFor()` pass the superclass's numbers on. A generated static method, `__eventCount()`, answers how many events a class has with those it inherits, so a superclass can gain an event without its subclasses being transformed again.
- Calling an event method always posts an event, and that includes `super.method()`. It posts an event that runs the superclass's version, so for a void method the superclass's version runs after the current event, not in the middle of it. If the method is `@Blocking` or returns a value, the caller waits for it.
- An abstract method is not an event itself. The method that implements it is, if its class is an entity.
- `@Entity` does not carry over to a subclass, although the annotation is `@Inherited`. If a subclass without it overrides an event method, a call runs the override directly and posts no event. The Maven and IntelliJ plugins and the agent warn about this. Mark the subclass with `@Entity`, or the method with `@NonEvent` if this is meant.
- An override that narrows a generic parameter is one event, whether it is called through the subclass or through the generic type.
- A superclass transformed by a version before 1.1.0 has to be transformed again first. The transform reports this as an error.

`ClassScanner.addDependency()` adds places to look for superclasses, entity interfaces and the other classes that methods refer to, without transforming what is there. The Maven and IntelliJ plugins add the module's classpath.

## Decision Points in Transformation

### What Becomes an Event?

By default (no interface specified):
- All public methods (except constructors, synthetic, etc.)
- Can exclude with `@NonEvent`
- Can explicitly include non-public with `@Event` or `@Blocking` (keeps its visibility)

With interface specified:
- Only methods declared in interface
- Interface must be accessible to entity class. It can be one of the JDK, such as `Runnable`
- Methods marked with `@Event` or `@Blocking` as well

In both cases, `toString()`, `hashCode()` and `equals(Object)` are events only with `@Event` or `@Blocking`. Collections, string conversion and debuggers call them outside events.

### Blocking Behavior

Methods marked `@Blocking`, and methods that return a value:
1. The call posts the event with `postContinuingEvent`
2. The caller's virtual thread parks, and other events run
3. When the event has finished, the caller goes on, with the value or the exception of the event

Other methods:
1. The call posts the event with `postEvent`, and returns at once
2. The event runs later, at the time it was posted for

Both kinds may call `Kronos.blockingSleep()` and use channels.

A `synchronized` event method, blocking or not, runs without the monitor. Events run one at a time, and one that waited with the monitor held would stop the event loop at the next caller.

## ClassFile API Integration

The transform module uses Java 25's ClassFile API (JEP 484):

**Benefits:**
- Type-safe bytecode manipulation
- No external ASM dependency
- Modern, lambda-based transformations
- Better error handling and debugging

**Key Classes Used:**
- `ClassFile` - Main API entry point
- `ClassModel` - Parsed bytecode representation
- `ClassTransform` - For composing transformations
- `CodeTransform` - For bytecode instruction transformation
- `ClassDesc`, `MethodTypeDesc` - Type metadata

## Event Ordering Guarantee

Transformed simulation maintains important ordering properties:

1. **Time ordering** - Events run in the order of their times
2. **Same time** - Events at the same time run in the order they were posted, whichever entity they are for
3. **Deterministic execution** - Same input produces same event sequence
4. **No implicit parallelism** - A controller runs one event at a time

## Thread Safety

Transform output is thread-safe for:
- Reading entity fields from event code
- Writing entity fields from event code (if careful)
- Calling other events

NOT thread-safe for:
- Concurrent modification from non-event code
- External synchronization typically still needed

## Dependencies

The transform module depends on:
- `com.hellblazer.primeMover:api` - Annotations and contracts
- JDK 25+ ClassFile API (`java.lang.classfile.*`) - Built-in to JDK

**No external dependencies**: This module uses only JDK built-in APIs. No ASM, ByteBuddy, ClassGraph, or other third-party bytecode libraries required.

## Performance Implications

**Transformation Cost:**
- One-time cost at build or class-load time
- Typical: <1ms per class on modern hardware
- Minimal impact on startup time

**Runtime Cost:**
- Minimal: Event dispatch is efficient
- EntityReference switch statement is jitted
- Virtual thread overhead is negligible for most simulations

## Debugging Transformed Code

When debugging transformed code:
1. Original methods are renamed (`*$event`)
2. Stack traces show actual execution flow
3. Source line mapping preserved for debugging
4. Use IDE with source/bytecode mapping support

## Limitations and Future Work

**Current Limitations:**
- Generic method parameters need explicit types
- Complex initialization in constructors may not work as expected

**Planned Improvements:**
- Generic method support improvements
- Reflection API enhancements

## See Also

- **api module**: Annotations and contracts
- **primemover-maven-plugin**: Build-time transformation integration
- **sim-agent**: Runtime transformation integration
- **framework module**: Runtime that transformed code executes on
- [JEP 484](https://openjdk.org/jeps/484): the ClassFile API
