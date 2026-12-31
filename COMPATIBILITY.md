# Prime Mover Compatibility Matrix

This document provides version compatibility information for the Prime Mover event-driven simulation framework.

## Quick Reference

| Prime-Mover | Java | IntelliJ IDEA | Maven | Gradle |
|-------------|------|---------------|-------|--------|
| 1.3.0 | 25+ | 2025.3+ | 3.8.3+ | 9.1+ |
| 1.2.0 | 25+ | 2025.3+ | 3.8.3+ | 9.1+ |
| 1.1.0 | 25+ | 2025.3+ | 3.8.3+ | 9.1+ |
| 1.0.6 | 25+ | 2025.3+ | 3.8.3+ | 9.1+ |
| 1.0.5 | 25+ | 2025.3+ | 3.8.3+ | 9.1+ |
| 1.0.4 | 24+ | N/A | 3.8.3+ | N/A |
| 1.0.3 | 24+ | N/A | 3.8.3+ | N/A |
| 1.0.0-1.0.2 | 24+ | N/A | 3.8.3+ | N/A |

## JDK Version Support

### Requirements

- **Minimum**: Java 25 (for v1.0.5+) - ClassFile API requirement
- **Recommended**: GraalVM 25 for optimal performance
- **Previous**: Java 24 (for v1.0.0-1.0.4)

### Why Java 25?

Prime Mover v1.0.5+ uses the Java ClassFile API (`jdk.classfile`) for bytecode transformation. This API:

- Was preview in Java 22-24
- Became stable/final in Java 25
- Replaces external dependencies (ASM, Javassist) with native JDK functionality
- Provides better forward compatibility with future Java versions

### Testing Status

| JDK Distribution | Version | Status |
|------------------|---------|--------|
| Oracle GraalVM | 25 | Fully tested |
| Oracle OpenJDK | 25 | Fully tested |
| Eclipse Temurin | 25 | Expected compatible |
| Amazon Corretto | 25 | Expected compatible |

### Future Compatibility

- **Java 26+**: Expected forward compatible (ClassFile API is stable)
- No breaking changes anticipated for minor Java versions

## IDE Integration

### IntelliJ IDEA

| IDE Version | Plugin Support | Notes |
|-------------|----------------|-------|
| 2025.3+ (build 253+) | Full support | JPS ModuleLevelBuilder |
| 2024.x and earlier | Not supported | Use Maven plugin fallback |

**Plugin Features**:
- Automatic post-compile transformation
- Auto-detection of Prime Mover projects
- Run configuration enhancement (-javaagent injection)
- Incremental compilation support

**Installation**: See [primemover-intellij-plugin/README.md](./primemover-intellij-plugin/README.md)

### Other IDEs

| IDE | Support Level | Approach |
|-----|---------------|----------|
| Eclipse | Via Maven | Use Maven plugin for transformation |
| VS Code | Via Maven | Use Maven plugin for transformation |
| NetBeans | Via Maven | Use Maven plugin for transformation |

For IDEs without native plugin support, the Maven plugin provides build-time transformation.

## Build Tool Support

### Maven

| Maven Version | Status |
|---------------|--------|
| 3.9.x | Fully supported |
| 3.8.3+ | Minimum required |
| 3.8.0-3.8.2 | May work, not tested |
| < 3.8 | Not supported |

**Configuration**:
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

### Gradle

| Gradle Version | Status | Notes |
|----------------|--------|-------|
| 9.1+ | Supported | IntelliJ plugin build |
| 8.x | Not tested | May work for consuming artifacts |

Gradle is used to build the IntelliJ plugin. For simulation projects, Maven is the primary supported build tool.

## Runtime Dependencies

### Core Dependencies

| Dependency | Version | Module |
|------------|---------|--------|
| SLF4J API | 2.0.16 | api, framework |
| JUnit Jupiter | 5.13.0-M2 | test |
| Logback | 1.5.18 | test |
| Commons Math3 | 3.6.1 | desmoj-ish |
| Commons Collections4 | 4.4 | space-ghost |
| Mockito | 5.16.1 | test |

### JDK Modules (Required)

```
jdk.classfile    # Bytecode transformation
java.base        # Core functionality
```

No external bytecode manipulation libraries required (ASM, Javassist, etc.).

## Version History

### Unreleased changes since 1.3.0

- All controllers now reject a negative time in `setCurrentTime` with
  `IllegalArgumentException`. `SimulationController` and `SteppingController`
  also throw that exception when an event is posted at a negative time, even
  before the first event runs. `RealTimeController` still accepts negative event times.
- With `@Entity(SomeInterface.class)`, only public instance methods of the
  interface select events. A method that matched only a static or private
  interface helper now runs directly, without a warning. To keep scheduling
  it as an event, mark the implementation with `@Event` and rebuild the class.

### v1.3.0 (Current Stable)

The [release notes](./release-notes/1.3.0.md) have the upgrade steps.

**Breaking Changes**:
- A running `SimulationController` refuses `Kronos.sleep` and `advance` from a thread that does not run one of its events, with an `IllegalStateException`. This includes a thread that an event starts. The clock used to move without an error. Hand the call to `submit(Runnable)`
- A subclass of a controller that has its own `run(Runnable)` now overrides the new public one. It does not compile unless its method is public and returns nothing
- A class that implements `Controller` without extending `Devi`, and has its own `isCalledFromEvent()`, does not compile unless that method is public and returns `boolean`

**Changes**:
- `run(Runnable)` on every controller of Prime Mover runs a call with that controller as the current one, and then gives the thread back the controller it had
- `Controller.isCalledFromEvent()` tells whether the calling thread is running an event of that controller. It was a protected method of `Devi`
- The Extension SPI for blocking primitives is stable within a major version. See [SPI_STABILITY_CONTRACT.md](./framework/SPI_STABILITY_CONTRACT.md)

### v1.2.0

The [release notes](./release-notes/1.2.0.md) have the upgrade steps.

**Breaking Changes**:
- Events that fail, and the event of `Kronos.endSimulation()`, are counted in `getTotalEvents()` and the spectrum, before their exception is logged or leaves the event loop. Code that adds failed events to the total itself must stop doing so
- Controller subclasses: `Devi.evaluate` calls `recordEvent`. A controller with its own event loop must not call it as well. It is still not called for an event whose exception leaves `evaluate`
- Events share threads. All events run on one virtual thread until one blocks, and then on another. So:
  - An event's thread does not end when the event does. Code that waits for the thread to end, for example with `Thread.join` or `isAlive`, gets no error: it waits on until the controller stops, or for ever if it is what would stop it. Use an `EventListener` instead: `ended` and `failed` say that the event is over
  - A `ThreadLocal` that an event sets, or a lock it does not release, is still there for later events on the same thread. The current controller, the context class loader and the interrupt status are set back after each event
  - Interrupting a thread that an event has kept a reference to can hit another event, once the first is over
- Only an event can make a blocking call, on its own thread. From a thread that the event started, it fails with an `IllegalStateException`
- An event that runs its own controller again, for example with `eventLoop()`, gets an `IllegalStateException`. It used to wait for itself for ever, or return if nothing was due
- `clear()` and `reset()` throw an `IllegalStateException` when an event calls them on its own controller
- An event that is interrupted while blocked, and carries on, cannot block again: its next blocking call throws a `SimulationEnd`. The run does not wait for it to finish
- Controller subclasses: the threads for events are no longer theirs to manage. `run(EventSource)` runs events until the source has no more; `evaluate(EventImpl)` still runs one. A subclass that evaluates events in a loop works, but gains little speed until it uses `run`
- `EventImpl.park` and `Continuation.park` are removed. Blocking primitives use `swapCaller` and `post` as before
- `RealTimeController` has a public `isRunning()`. A subclass that declares its own must make it public with a `boolean` result, or remove it
- `OpenAddressingSet` and `IdentitySet` are removed from the transform module. Use `HashSet`, or `Collections.newSetFromMap(new IdentityHashMap<>())`
- `ClassResolver.link` takes the class's name, model and bytes, and returns its metadata

**Changes**:
- Simulations run much faster, the more so the less each event does. See [PERFORMANCE.md](./PERFORMANCE.md)
- `close()` ends events that close their controller through one another, or through an event of another controller, without waiting for the timeout. Two threads that close two such controllers at the same moment can still wait for it
- An event that was interrupted while blocked, and carries on afterwards, no longer hangs the simulation when its blocking call returns
- `Controller.addEventListener` tells an `EventListener` when events are posted, started, blocked, resumed, ended, failed and cancelled. `EventTrail` is one that logs them all
- `setEventLogger` logs each event as it starts
- `Event.getSource()` answers the event as it was posted, also when that event had been resumed after a blocking call. Its time is the one at which it was scheduled
- An event keeps its signature after it has run
- After many events are cancelled, the next post removes them from the queue
- `EntityGenerator.generate()` returns the finished class, with all references to `Kronos` changed to `Kairos`

### v1.1.0

The [release notes](./release-notes/1.1.0.md) have the full list and the upgrade steps.

**Breaking Changes**:
- Entity superclasses that were built with an older version must be rebuilt
- `toString`, `hashCode` and `equals` of an entity are events only if they are annotated with `@Event` or `@Blocking`
- `super.method()` in an entity posts the parent's event
- Events at the same time run in the order in which they were posted
- The desmoj-ish API changes
- Event counts are `long`: `getTotalEvents()`, the values of `getSpectrum()`, and the same in `ControllerReport` and `Simulation.SimulationResult`. Code that keeps them in an `int`, an `Integer` or an `IntSupplier` must change
- A running `SimulationController` refuses an event posted directly from another thread with an `IllegalStateException`. Hand the call to `submit(Runnable)` instead
- A class file that cannot be read stops the Maven and IntelliJ builds. With the agent, an entity that cannot be transformed fails to load
- `EventImpl` and `Continuation` are no longer `Serializable`; a deserialized event could not run
- `UnsafeExecutors` and `Continuation.returnFrom()` are removed
- Controller subclasses: the protected statistics fields of `Devi` and `RealTimeController` are replaced by methods, such as `getName()`, `setSimulationEnd(long)` and `resetStatistics()`

**Changes**:
- `SteppingController` and `RealTimeController` have an end time
- Cancelled events are removed from the queue
- `@Transformed` can be read at run time. It records the transformer and a version, and a date only if one is set, so building the same source twice gives the same classes
- The IntelliJ plugin loads in IntelliJ IDEA 2025.3 and later

### v1.0.6

**Released**: January 2026

**Changes**:
- JPS IDE integration improvements
- Enhanced memory management
- Ordinal stability enhancements

### v1.0.5

**Released**: January 2026

**Changes**:
- IntelliJ IDEA plugin (JPS builder)
- Simulation controller enhancements
- @Transformed annotation clarifications
- Migrated to Java 25 ClassFile API (stable)

**Breaking Changes**:
- Minimum Java version increased from 24 to 25

### v1.0.4

**Changes**:
- Fix inherited interface detection in entity transform

### v1.0.3

**Changes**:
- Classpath scanning improvements

### v1.0.0-1.0.2

**Initial Stable Releases**:
- Core DES functionality
- Virtual thread continuations
- Maven plugin
- Runtime agent (sim-agent)

## Simulation Features by Version

| Feature | v1.0.0 | v1.0.5 | v1.0.6 and later |
|---------|--------|--------|------------------|
| Core DES engine | Yes | Yes | Yes |
| Virtual thread continuations | Yes | Yes | Yes |
| @Entity transformation | Yes | Yes | Yes |
| @Blocking support | Yes | Yes | Yes |
| Kronos/Kairos API | Yes | Yes | Yes |
| Maven plugin | Yes | Yes | Yes |
| Runtime agent (sim-agent) | Yes | Yes | Yes |
| Resources, statistics and experiments (desmoj-ish) | Yes | Yes | Yes |
| Janus composite/mixin | Yes | Yes | Yes |
| IntelliJ IDEA plugin | No | Yes | Yes |
| Real-time simulation modes | Partial | Partial | Enhanced |

## Transformation Tool Compatibility

Multiple transformation tools can be safely combined. The `@Transformed` annotation prevents double transformation.

| Combination | Compatible | Notes |
|-------------|------------|-------|
| Maven + IntelliJ | Yes | First transforms, second skips |
| Maven + sim-agent | Yes | Maven at build, agent for dynamic classes |
| IntelliJ + sim-agent | Yes | JPS at compile, agent as fallback |
| All three | Yes | Recommended for comprehensive coverage |

## Known Issues

### General

- **Large simulations**: Memory use grows with the number of queued events, and with the number of blocked ones, each of which keeps a virtual thread. Monitor the heap size
- **Debugging**: Use `SteppingController` for step-through debugging

### IntelliJ Plugin

- **Minimum version**: Requires IntelliJ IDEA 2025.3 (build 253)
- **Gradle projects**: May need explicit dependency sync

### Java Agent

- **Hot reload**: Agent handles classes compiled outside IDE
- **Performance**: Slight overhead vs build-time transformation

## Migration Guides

### From v1.0.4 to v1.0.5+

1. **Update Java**: Install Java 25 or later
2. **Update dependencies**: Change version to 1.0.6
3. **Optional**: Install IntelliJ plugin for IDE integration

```xml
<!-- Update version -->
<dependency>
    <groupId>com.hellblazer.primeMover</groupId>
    <artifactId>api</artifactId>
    <version>1.0.6</version>
</dependency>
```

### From Pre-1.0 to 1.0.x

1. **Package changes**: Verify import statements
2. **API changes**: Review Kronos method signatures
3. **Build**: Update Maven plugin configuration

## Support Matrix

| Version | Status | Support |
|---------|--------|---------|
| 1.3.0 | Current Stable | Full support |
| 1.2.0 | Previous | Critical fixes only |
| 1.0.0-1.1.0 | Legacy | No active support |
| 0.x | Deprecated | Upgrade recommended |

## Verifying Compatibility

### Check Java Version

```bash
java -version
# Should show: openjdk version "25" or later
```

### Check Maven Version

```bash
mvn -version
# Should show: Apache Maven 3.8.3 or later
```

### Verify Transformation

```bash
# After building, check for @Transformed annotation
javap -v target/classes/com/example/MyEntity.class | grep Transformed
```

### Test Runtime

```java
// Verify Kronos methods are transformed
@Entity
public class CompatibilityTest {
    public static void main(String[] args) {
        SimulationController controller = new SimulationController();
        Kronos.setController(controller);
        // If this runs without UnsupportedOperationException,
        // transformation is working
        System.out.println("Time: " + Kronos.currentTime());
    }
}
```

## Getting Help

- **GitHub Issues**: [Prime-Mover Issues](https://github.com/Hellblazer/Prime-Mover/issues)
- **Documentation**: Module-specific READMEs in each subdirectory
- **Examples**: See `demo/` module for working examples

## Related Documentation

- [README.md](./README.md) - Project overview and quick start
- [CONCEPTS.md](./CONCEPTS.md) - Conceptual foundations
- [PERFORMANCE.md](./PERFORMANCE.md) - Performance benchmarks
- [transform/README.md](./transform/README.md) - Bytecode transformation details
- [primemover-intellij-plugin/README.md](./primemover-intellij-plugin/README.md) - IDE plugin documentation
- [primemover-maven-plugin/README.md](./primemover-maven-plugin/README.md) - Maven plugin documentation
