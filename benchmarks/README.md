# Prime Mover JMH Benchmarks

Comprehensive performance benchmarks for the Prime Mover event-driven simulation framework using JMH (Java Microbenchmark Harness).

## Overview

This module provides JMH benchmarks to measure:

1. **Event Throughput** - Events/second with varying payload sizes
2. **Continuation Throughput** - Blocking events/second and return value overhead
3. **Tracking Overhead** - Cost of event source tracking, spectrum tracking, and debug mode
4. **Spectrum Tracking** - Performance impact of event type counting
5. **Memory Overhead** - Per-event memory consumption with different configurations

## Building

```bash
./mvnw clean install -pl benchmarks -am
```

This will:
1. Build the benchmarks module and its dependencies
2. Transform @Entity classes using the PrimeMover Maven plugin
3. Create an uber JAR with JMH runner at `benchmarks/target/benchmarks.jar`

## Running Benchmarks

### Run All Benchmarks

```bash
java -jar benchmarks/target/benchmarks.jar
```

### Run Specific Benchmark

```bash
# Event throughput only
java -jar benchmarks/target/benchmarks.jar EventThroughputBenchmark

# Continuation throughput only
java -jar benchmarks/target/benchmarks.jar ContinuationThroughputBenchmark

# Tracking overhead only
java -jar benchmarks/target/benchmarks.jar TrackingOverheadBenchmark

# Spectrum tracking only
java -jar benchmarks/target/benchmarks.jar SpectrumTrackingBenchmark

# Memory overhead only
java -jar benchmarks/target/benchmarks.jar MemoryOverheadBenchmark
```

### Run Specific Test Method

```bash
java -jar benchmarks/target/benchmarks.jar EventThroughputBenchmark.eventNoPayload
```

### Additional JMH Options

```bash
# List all available benchmarks
java -jar benchmarks/target/benchmarks.jar -l

# Show help
java -jar benchmarks/target/benchmarks.jar -h

# Custom iterations and warmup
java -jar benchmarks/target/benchmarks.jar -wi 5 -i 10 -f 3

# Enable GC profiler for memory analysis
java -jar benchmarks/target/benchmarks.jar MemoryOverheadBenchmark -prof gc

# Enable stack profiler
java -jar benchmarks/target/benchmarks.jar -prof stack

# Export results to JSON
java -jar benchmarks/target/benchmarks.jar -rf json -rff results.json
```

## Benchmark Details

### EventThroughputBenchmark

Measures event processing throughput with different payload sizes:

- **eventNoPayload**: Baseline with no parameters
- **eventWithPrimitive**: Single int parameter
- **eventWithMultiplePrimitives**: int, long, double parameters
- **eventWithTypicalPayload**: 10 objects (5 Strings, 5 Integers)
- **eventWithHeavyPayload**: 300 objects (100 each of String[], Integer[], Double[])

**Configuration**:
- Mode: Throughput (ops/sec)
- Warmup: 10 iterations × 1 second
- Measurement: 10 iterations × 1 second
- Forks: 3
- JVM: -Xms2g -Xmx2g

### ContinuationThroughputBenchmark

Measures blocking event (continuation) throughput:

- **blockingEventNoPayload**: Baseline blocking event
- **blockingEventWithReturn**: Return int value
- **blockingEventWithParamAndReturn**: Parameter + return value
- **blockingEventTypicalPayload**: Typical payload + return value

**Configuration**: Same as EventThroughputBenchmark

### TrackingOverheadBenchmark

Measures overhead of tracking features with parameterized configurations:

- **Parameters**:
  - `trackSources`: false/true (event caller chains)
  - `trackSpectrum`: false/true (event type counts)
  - `debugEvents`: false/true (stack traces)
- **Tests**: Event creation and blocking events with all combinations (2³ = 8 configurations)

For results, see [EVENT_TRACKING_PERFORMANCE.md](../framework/EVENT_TRACKING_PERFORMANCE.md).

### SpectrumTrackingBenchmark

Focused comparison of spectrum tracking overhead:

- **mixedEventTypes**: Five event types in turn
- **singleEventType**: One event type

**Parameters**: `trackSpectrum` false/true

### MemoryOverheadBenchmark

Measures per-event memory allocation:

- **Parameters**:
  - `trackSources`: false/true
  - `trackSpectrum`: false/true
  - `debugEvents`: false/true
- **Tests**: Non-blocking events, blocking events, typical payload events

**Usage**:
```bash
# Run with GC profiler to see allocations
java -jar benchmarks/target/benchmarks.jar MemoryOverheadBenchmark -prof gc
```

### benchmarks package

`com.hellblazer.primeMover.benchmarks` holds three more: `EventThroughputBenchmark` (chains of events),
`ContinuationBenchmark` (chains of blocking events) and `TransformationBenchmark` (scanning and transforming classes,
which it compiles itself).

## Interpreting Results

### Throughput Benchmarks

```
Benchmark                                    Mode  Cnt       Score      Error  Units
EventThroughputBenchmark.eventNoPayload     thrpt   30  500000.123 ± 5000.456  ops/s
```

- **Score**: Operations per second (higher is better)
- **Error**: 95% confidence interval
- **Cnt**: Total iterations (forks × measurement iterations)

Each invocation raises 1000 events and runs the event loop, and scores are per event.

### Memory Benchmarks

With `-prof gc`, `gc.alloc.rate.norm` is the number of bytes allocated per event.

## Regression Detection

To establish baseline for regression detection:

1. Run all benchmarks on clean build:
   ```bash
   java -jar benchmarks/target/benchmarks.jar -rf json -rff baseline.json
   ```

2. Store `baseline.json` in version control

3. Compare future runs:
   ```bash
   java -jar benchmarks/target/benchmarks.jar -rf json -rff current.json
   # Use JMH comparison tools or custom scripts to diff
   ```

4. Alert on regressions >10% from baseline

## JVM Settings

All benchmarks use:
- **Heap**: -Xms2g -Xmx2g (consistent heap size)
- **GC**: Default (G1GC in Java 25)
- **Threads**: Unbounded virtual threads (Project Loom)

For memory benchmarks, explicitly use G1GC for consistent allocation tracking:
```bash
java -XX:+UseG1GC -jar benchmarks/target/benchmarks.jar MemoryOverheadBenchmark -prof gc
```

## Development Notes

### Adding New Benchmarks

1. Add event methods to `BenchmarkEntity`
2. Create a @Benchmark class that extends `EventBenchmark`, and raise the events with its `raise` method
3. Add the class to `BenchmarksRunTest`, which runs every benchmark briefly so that a broken one fails the build

### Benchmark Best Practices

- Use `Blackhole.consume()` to prevent dead code elimination
- Set proper warmup iterations (10+ for JIT)
- Use multiple forks (3+) for statistical confidence
- Avoid I/O in tight benchmark loops
- Use `@State(Scope.Thread)` for thread-local state
- Use `@State(Scope.Benchmark)` for parameterized configs

## Profiling

### GC Profiling
```bash
java -jar benchmarks/target/benchmarks.jar -prof gc
```

### Stack Profiling
```bash
java -jar benchmarks/target/benchmarks.jar -prof stack
```

### Perfasm (Linux only)
```bash
java -jar benchmarks/target/benchmarks.jar -prof perfasm
```

## License

Copyright (c) 2025, Hal Hildebrand. All rights reserved.

This file is part of the Prime Mover Event Driven Simulation Framework.

GNU Affero General Public License V3 - see LICENSE file.
