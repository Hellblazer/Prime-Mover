# Performance Characteristics

This document provides validated performance measurements for Prime Mover's event-driven simulation framework.

## Executive Summary

**"Zero-Overhead" Clarification**: Prime Mover uses build-time bytecode transformation, which means there is **zero transformation overhead at runtime**. The classes are transformed during the build process, so no transformation happens when your application runs. However, the simulation framework itself has inherent costs (event scheduling, priority queue management, virtual thread coordination) which are necessary for discrete event simulation.

**Measured Performance** (Java 25 on a four core 2.8 GHz virtual machine, see [Events per Second](#events-per-second)):
- **Event Throughput**: about 4 million events per second if the events do nothing
- **Blocking Event Throughput**: about 300,000 blocking sleeps per second
- **Build-Time Transformation**: <0.5 seconds for 7 classes
- **Memory Overhead**: Modest - transformed classes add ~1-2KB per class for dispatch infrastructure

## What "Zero-Overhead" Means

### Runtime Transformation Overhead: Zero

Prime Mover offers two transformation approaches:

1. **Build-Time Transformation** (Maven or IntelliJ Plugin)
   - Classes are transformed after compilation
   - Transformed bytecode is written to disk
   - **Zero runtime transformation overhead**
   - Recommended for production use

2. **Runtime Transformation** (Java Agent)
   - Classes are transformed as they are loaded by the JVM
   - Slight startup overhead from on-the-fly transformation
   - Useful for prototyping and debugging

The "zero-overhead" claim specifically refers to build-time transformation having no transformation cost at runtime.

### Simulation Framework Overhead: Necessary and Efficient

The simulation framework itself has inherent costs that are necessary for discrete event simulation:

1. **Event Scheduling**: Method calls are converted to scheduled events in a priority queue
2. **Time Management**: Simulation time is managed by the controller
3. **Virtual Thread Coordination**: An event that blocks passes the event loop on to another virtual thread
4. **Event Dispatch**: Events are dispatched through generated `__invoke()` methods

These costs are **not** "overhead" in the traditional sense - they are the core functionality of discrete event simulation. Prime Mover makes these operations as efficient as possible using:
- Index-based event dispatch (no reflection)
- Native Java priority queue for event ordering
- Virtual threads (Project Loom) for efficient blocking
- Minimal object allocation per event

## Benchmark Methodology

The event rates come from small simulations that run a fixed number of events. The `benchmarks` module has JMH benchmarks to run yourself.

### Events per Second

Measured on 2026-12-30 with OpenJDK 25 on a four core 2.8 GHz virtual machine. Each figure is the median of five runs, with the default settings of the controllers. Runs differ by 10% to 20%, those with blocking events by more.

| Simulation | 1.1.0 | 1.2.0 | Times faster |
|---|---|---|---|
| Events that do nothing, 2,000 entities | 55,900 | 4,160,000 | 74 |
| Events that do nothing, 10 entities | 57,800 | 6,920,000 | 120 |
| Events with 1 µs of work | 53,900 | 813,000 | 15 |
| Events with 10 µs of work | 35,700 | 97,100 | 2.7 |
| Events with 100 µs of work | 8,680 | 9,890 | 1.1 |
| Blocking sleeps, 2,000 entities | 33,600 | 302,000 | 9 |
| Blocking sleeps, 1 entity | 35,400 | 2,580,000 | 73 |
| Blocking sleeps with 10 µs of work | 25,900 | 50,100 | 1.9 |
| Mix of events, calls that return a value, and sleeps | 45,700 | 377,000 | 8 |
| `RealTimeController`, events that do nothing | 241,000 | 3,480,000 | 14 |
| `RealTimeController`, blocking sleeps | 122,000 | 289,000 | 2.4 |

Up to 1.1.0 each event had a thread of its own, and most of the time went into switching between threads. Since 1.2.0, events run on one thread until one blocks. An event that does nothing costs about 0.2 µs, so what the events do decides how fast a simulation runs.

A simulation gives up its CPU for a moment every 5 ms, so that the other virtual threads of the JVM are not held up.

Measure your own simulation before you count on a figure from this table.

### Build-Time Transformation

**Measurement**: Maven plugin output during `process-classes` phase.

**Results**:
- 7 classes transformed in <0.5 seconds total
- Transformation is fast and happens automatically during build
- No impact on application startup or runtime

**Class Size Impact**:
- Original classes: ~3-4 KB each
- Transformed classes: ~4-6 KB each (adds 1-2 KB for dispatch infrastructure)
- Added code: `__invoke()` method, `__signatureFor()` method, `EntityReference` implementation

## Performance Comparison

### Blocking vs Non-Blocking Events

A blocking event costs one switch between virtual threads when the loop goes on with another entity, about 2 to 3 µs. If the entity that blocked is itself the next to run, there is no switch.

So use `Kronos.sleep()` where it does the job, and `@Blocking` and `Kronos.blockingSleep()` where the code has to wait.

The JMH methods `ContinuationThroughputBenchmark.sleep` and `ContinuationThroughputBenchmark.blockingSleep` each run 1,000 one-tick calls in a single event with no competing entities. Scores count completed calls per second. Both throughput demos use `sleep(1)`. The continuation demo waits for an `@Blocking` method, so its rate cannot tell you how much a direct `blockingSleep(1)` costs.

### Comparison to Direct Method Calls

Comparing simulation events to direct Java method calls is not meaningful because:
1. Direct calls execute immediately with no time semantics
2. Simulation events must be scheduled in time order
3. The priority queue and event management are necessary for DES

However, we can note that **transformed code does not add extra overhead beyond the necessary simulation mechanics**. The transformation generates efficient index-based dispatch without reflection.

## Performance Characteristics by Controller

Different controller implementations have different performance trade-offs:

| Controller | Event Throughput | Thread Safety | Overhead | Use Case |
|------------|------------------|---------------|----------|----------|
| `SimulationController` | Highest | Single-threaded | Lowest | Standard DES |
| `SteppingController` | Controlled | Single-threaded | Minimal | Debugging |
| `RealTimeController` | Up to that of `SimulationController`, if events are due | Multi-threaded | Locking overhead | Real-time simulation |

## Memory Characteristics

### Transformed Class Size

Transformation adds minimal bytecode:
- Typical increase: 1-2 KB per @Entity class
- Added methods: `__invoke()`, `__signatureFor()`
- Added interface: `EntityReference` implementation

### Runtime Memory

Per-event memory overhead is modest:
- `EventImpl` object: ~80 bytes
- Arguments array: variable (depends on method signature)
- Priority queue entry: ~40 bytes
- Total: ~120 bytes + arguments per scheduled event

For 100,000 events: ~12 MB heap usage (excluding arguments)

Virtual threads have minimal memory footprint compared to platform threads:
- Virtual thread: ~1 KB stack (grows as needed)
- Platform thread: ~1 MB stack (pre-allocated)

## Optimization Guidelines

### For Maximum Event Throughput

1. **Prefer non-blocking operations**: Use `Kronos.sleep()` instead of `Kronos.blockingSleep()` when possible
2. **Minimize event arguments**: Pass primitive types instead of objects when feasible
3. **Batch operations**: Schedule multiple state changes in a single event rather than many tiny events
4. **Use appropriate end time**: Set realistic `controller.setEndTime()` to avoid unnecessary event processing

### For Blocking Operations

1. **Mark methods `@Blocking` only if the caller has to wait**: The call then costs a blocking event. `blockingSleep()` and channels do not need it
2. **Use `blockingSleep()` for waits**: Properly suspends virtual thread without blocking OS thread
3. **Leverage channels**: Use `SynchronousQueue` for inter-entity communication
4. **Understand continuation cost**: Blocking takes a few microseconds, which matters only if the events do little

### For Large Simulations

1. **Monitor heap usage**: Large event queues can consume memory
2. **Consider event pruning**: Remove obsolete events if simulation logic allows
3. **Use appropriate data structures**: ConcurrentHashMap for shared state (if using RealTimeController)
4. **Profile with JFR**: Use Java Flight Recorder to identify hotspots

## Measurement Environment

The event rates come from the machine named above. The build-time figures come from Java 25 (GraalVM) on macOS, Apple Silicon M1.

Results may vary on different hardware and JVM implementations.

## Validation

To run benchmarks yourself:

```bash
./mvnw clean install -pl benchmarks -am -DskipTests
java -jar benchmarks/target/benchmarks.jar EventThroughputBenchmark
java -jar benchmarks/target/benchmarks.jar ContinuationThroughputBenchmark
```

See [benchmarks/README.md](./benchmarks/README.md) for the others and the options.

## Conclusion

Prime Mover provides efficient discrete event simulation with:

1. **True zero-overhead transformation**: Build-time transformation has no runtime cost
2. **Efficient event processing**: millions of events per second for events that do little
3. **Effective blocking support**: hundreds of thousands of blocking events per second
4. **Minimal memory footprint**: Virtual threads and compact event objects
5. **Scalable architecture**: Single-threaded determinism with multi-threaded option

The "zero-overhead" claim is accurate when properly understood: the bytecode transformation itself adds no runtime cost because it happens at build time. The simulation framework has necessary costs for event management, which are efficiently implemented using modern Java features (virtual threads, native ClassFile API, efficient data structures).
