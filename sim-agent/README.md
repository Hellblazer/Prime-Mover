# Prime Mover Simulation Agent

## Overview

The sim-agent module provides a Java agent for runtime transformation of `@Entity` classes. Instead of transforming classes during the build, the agent transforms them as they are loaded by the JVM.

**Artifact**: `com.hellblazer.primeMover:sim-agent`

**Type**: Java Agent JAR (javaagent)

## Purpose

This module:
1. **Intercepts** class loading in the JVM
2. **Identifies** `@Entity` classes
3. **Transforms** them on-the-fly
4. **Enables** dynamic simulation code without build-time plugin
5. **Supports** exploration and rapid prototyping

## When to Use

### Use the Maven Plugin (Recommended)
- Building production applications
- Running test suites
- Performance-critical code
- CI/CD pipelines
- Pre-validation of transformations

### Use the Java Agent
- Rapid prototyping
- Exploration and experimentation
- Dynamic class loading scenarios
- Learning the framework
- Running third-party code with simulation
- Development and debugging
- IntelliJ IDEA run configurations (via Prime Mover plugin)

## Installation

### Build the Agent

```bash
cd <prime-mover-root>
./mvnw clean package -DskipTests -pl sim-agent -am
```

This creates `sim-agent/target/sim-agent-<version>.jar`, written `sim-agent.jar` below.

### Use the Agent

To use the agent with your simulation:

```bash
java -javaagent:/path/to/sim-agent.jar -cp ... MySimulationClass
```

The agent takes no arguments, and ignores any that it is given. It transforms every `@Entity` class, and every class that uses `Kronos`. It leaves out the JDK, Prime Mover itself, and classes that were transformed at build time.

## Architecture

### Component Overview

The sim-agent module consists of three main components:

```
┌─────────────────────────────────────────────────────────────┐
│                        SimAgent                             │
│  Entry point: premain() / agentmain()                       │
│  Installs SimulationTransformerClassFileAPI                 │
└──────────────────────────┬──────────────────────────────────┘
                           │
                           ▼
┌─────────────────────────────────────────────────────────────┐
│           SimulationTransformerClassFileAPI                 │
│  ClassFileTransformer implementation                        │
│  - Scans classes for @Entity, @Event, @Blocking            │
│  - Delegates to EntityGenerator for full transformation     │
│  - Remaps Kronos API calls to Kairos runtime               │
└──────────────────────────┬──────────────────────────────────┘
                           │
                           ▼
┌─────────────────────────────────────────────────────────────┐
│                   AnnotationScanner                         │
│  Detects transformation annotations                         │
│  - @Entity: Full entity transformation required            │
│  - @Transformed: Skip (already processed)                  │
│  - @Event/@Blocking: Method-level markers                  │
└─────────────────────────────────────────────────────────────┘
```

### ClassFile API Integration

The agent uses Java 25's native ClassFile API (JEP 484) for bytecode manipulation:

- **No external dependencies**: Unlike ASM or ByteBuddy, ClassFile API is part of the JDK
- **Type-safe generation**: Compile-time checked bytecode construction
- **Modern API**: Functional builders, immutable models, pattern matching support

Key classes from `java.lang.classfile`:
- `ClassFile.of()` - Entry point for parsing and building
- `ClassModel` - Parsed representation of a class file
- `ClassBuilder` - Fluent API for constructing classes
- `ClassRemapper` - Transform class references (used for Kronos→Kairos)

### Module Dependencies

```
sim-agent
    └─> transform (EntityGenerator, ClassRemapper, ClassMetadata)
            └─> runtime (Kairos, Devi, Controller interfaces)
                    └─> api (Kronos, annotations)
```

The shaded JAR bundles all dependencies, making deployment a single-file operation.

## How It Works

### Class Loading Interception

```
1. JVM starts with -javaagent flag
2. Agent's premain() called before user code
3. ClassFileTransformer registered with ClassLoader
4. User code starts loading classes
5. Agent intercepts each class load
6. Checks if class has @Entity
7. If yes, transforms bytecode before class definition
8. Class defined in JVM with transformed bytecode
```

### Transformation Process

```
Original Class Bytecode
    |
    v
Agent.transform() called
    |
    v
Has @Transformed annotation?
    |
    +--Yes--> Return bytecode unchanged (already transformed)
    |
    +--No--> Continue checking
                |
                v
            Is this an @Entity class?
                |
                +--Yes--> Full entity transformation
                |         (EntityGenerator adds @Transformed)
                |
                +--No--> Does it reference Kronos?
                            |
                            +--Yes--> Remap Kronos→Kairos
                            |
                            +--No--> Return unchanged
    |
    v
Class defined in JVM with transformed code
```

Only `@Entity` on the class itself makes it an entity. The events of an entity are chosen by the same rules as in the Maven plugin, including those of `@Entity(SomeInterface.class)`.

**Note**: The `@Transformed` check allows sim-agent to work alongside Maven plugin or IntelliJ JPS plugin. If a class was already transformed at build time, sim-agent will skip it.

## Integration Examples

### Basic Maven Project

`exec:exec` starts a JVM of its own, which can load the agent. `exec:java` runs in Maven's JVM, which can't.

```xml
<dependencies>
    <dependency>
        <groupId>com.hellblazer.primeMover</groupId>
        <artifactId>api</artifactId>
        <version>1.1.0</version>
    </dependency>
    <dependency>
        <groupId>com.hellblazer.primeMover</groupId>
        <artifactId>runtime</artifactId>
        <version>1.1.0</version>
    </dependency>
    <dependency>
        <groupId>com.hellblazer.primeMover</groupId>
        <artifactId>sim-agent</artifactId>
        <version>1.1.0</version>
        <scope>provided</scope>
    </dependency>
</dependencies>

<build>
    <plugins>
        <!-- No primemover-maven-plugin needed -->
        <plugin>
            <groupId>org.codehaus.mojo</groupId>
            <artifactId>exec-maven-plugin</artifactId>
            <version>3.5.0</version>
            <configuration>
                <executable>java</executable>
                <arguments>
                    <argument>-javaagent:${settings.localRepository}/com/hellblazer/primeMover/sim-agent/1.1.0/sim-agent-1.1.0.jar</argument>
                    <argument>-classpath</argument>
                    <classpath/>
                    <argument>MySimulationClass</argument>
                </arguments>
            </configuration>
        </plugin>
    </plugins>
</build>
```

```bash
mvn compile exec:exec
```

### JUnit Tests

```xml
<plugin>
    <groupId>org.apache.maven.plugins</groupId>
    <artifactId>maven-surefire-plugin</artifactId>
    <version>3.5.2</version>
    <configuration>
        <argLine>-javaagent:${settings.localRepository}/com/hellblazer/primeMover/sim-agent/1.1.0/sim-agent-1.1.0.jar</argLine>
    </configuration>
</plugin>
```

### Gradle

```gradle
configurations {
    simAgent {
        transitive = false
    }
}

dependencies {
    simAgent 'com.hellblazer.primeMover:sim-agent:1.1.0'
}

test {
    jvmArgs "-javaagent:${configurations.simAgent.singleFile}"
}
```

## Performance Characteristics

### Startup Time

Startup takes longer, as the agent looks at every class of the application that is loaded, and transforms the entities. How much longer depends on their number; measure it with your own application.

### Runtime Performance

**No Performance Penalty**: After class loading completes, transformed code runs identically to build-time transformed code.

## Debugging Transformed Code

When using the agent, you can debug with:

```bash
# With remote debugging
java -agentlib:jdwp=transport=dt_socket,server=y,suspend=y,address=5005 \
     -javaagent:/path/to/sim-agent.jar \
     MyClass
```

Then connect your IDE debugger to localhost:5005.

**Debug Support**:
- Original source lines preserved
- Stack traces show actual execution
- Method names visible (with a `$event` suffix for event methods)
- Breakpoints work normally

## Troubleshooting

### Classes Not Transformed

**Problem**: `@Entity` classes throw `UnsupportedOperationException` from `Kronos.sleep()`.

**Causes**:
- No `-javaagent` flag, or it comes after the main class
- The class was loaded before the agent was attached
- The class is not an entity, and remapping its use of `Kronos` failed: the agent logs a warning that starts with "Failed to transform"

If an entity itself cannot be transformed, the agent logs an error that starts with "Entity transformation failed", and the class fails to load with a `ClassFormatError`.

**Solution**:
```bash
# Verify agent JAR exists
ls -l /path/to/sim-agent.jar

# Ensure full path
java -javaagent:/path/to/sim-agent.jar -cp ... MyClass

# Check the agent is loaded (look for transformation log messages)
```

### Agent Load Failure

**Problem**: `Error opening zip file or JAR manifest missing`, or `UnsupportedClassVersionError`.

**Causes**:
- Wrong path to the agent JAR
- A JVM older than Java 25

**Solution**:
```bash
java -version  # Should show 25 or later

# Should name com.hellblazer.primeMover.agent.SimAgent as Premain-Class
unzip -p /path/to/sim-agent.jar META-INF/MANIFEST.MF
```

### Slow Start

**Problem**: The application starts slowly, with many entities to transform.

**Solution**: Transform them at build time, with the Maven plugin.

## Advanced Configuration

### Class Loaders

The agent transforms the classes of every class loader but the bootstrap loader.

### Multiple Agents

Multiple agents can be specified:

```bash
java -javaagent:agent1.jar \
     -javaagent:agent2.jar \
     MyClass
```

They run in the order in which they are given.

## Limitations

1. **No selective transformation**: Transforms all `@Entity` classes found
2. **Cannot untransform**: No way to disable after JVM startup
3. **Type inspection**: Tools using reflection may see transformed bytecode
4. **Debugging tools**: Some bytecode analyzers may show unexpected structure
5. **Dynamic proxies**: May interact with dynamic proxy generation

## Development Notes

### Implementation

The agent is implemented using the Java instrumentation API:

```java
public class SimAgent {
    public static void premain(String agentArgs, Instrumentation inst) {
        inst.addTransformer(new SimulationTransformerClassFileAPI(), true);
    }
}
```

The transformer:
1. Checks class annotations
2. Uses transform module to analyze and transform
3. Returns transformed bytecode or original

### Building Custom Agents

To create a derivative agent:

1. Extend `ClassFileTransformer`
2. Use transform module API
3. Add custom filtering logic
4. Package as agent jar with proper manifest

```java
public class MyTransformer implements ClassFileTransformer {
    public byte[] transform(ClassLoader loader, String className,
                          Class<?> classBeingRedefined,
                          ProtectionDomain protectionDomain,
                          byte[] classfileBuffer) {
        // Custom logic
    }
}
```

## IntelliJ IDEA Integration

The **primemover-intellij-plugin** can automatically add the sim-agent to your run configurations:

1. Install the Prime Mover IntelliJ plugin
2. The plugin detects Prime Mover projects automatically
3. Run configurations are patched to include `-javaagent` flag
4. No manual configuration needed

## See Also

- **transform module**: Contains transformation logic
- **primemover-maven-plugin**: Build-time alternative
- **api module**: Annotations and contracts
- **framework module**: Runtime implementation
- **demo module**: Example usage patterns
- **primemover-intellij-plugin**: IntelliJ IDEA integration

## Comparison: Maven Plugin vs Java Agent

| Feature | Maven Plugin | Java Agent |
|---------|--------------|-----------|
| **When** | Build time | Runtime |
| **Speed** | Once per build | Every startup |
| **Rebuild Needed** | Yes, after code change | No, run immediately |
| **IDE Support** | Good | Fair |
| **Production** | Recommended | Not recommended |
| **Prototyping** | OK | Excellent |
| **Third-party Code** | No | Yes |
| **Debugging** | IDE breakpoints | Yes, requires setup |
| **Error Messages** | At build time | At runtime |

### Recommendation

**Use Maven Plugin for:**
- Production deployments
- CI/CD pipelines
- Performance-critical applications
- Team projects with build standards

**Use Java Agent for:**
- Learning the framework
- Rapid prototyping
- Research and experimentation
- Ad-hoc testing
- Running third-party code
