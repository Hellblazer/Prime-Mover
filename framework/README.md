# Prime Mover Framework Module (Runtime)

## Overview

The framework module provides the simulation runtime implementation for Prime Mover. It contains the core controllers, event execution engine, and virtual thread-based continuation support.

**Artifact**: `com.hellblazer.primeMover:runtime`
**Version**: 1.0.5-SNAPSHOT

## Purpose

This module implements the **core simulation runtime** that all Prime Mover applications depend on:
1. **Controller Implementations** - Time-driven simulation engines
2. **Event Execution** - Time-ordered event processing via priority queue
3. **Continuation Support** - Virtual thread-based blocking operation handling
4. **Channel Implementation** - Synchronous inter-entity communication
5. **Runtime API** - `Kairos`, the actual implementation of the public `Kronos` API

## Module Scope

The framework module provides the **minimal essential runtime** for discrete event simulation. Optional simulation features (resources and other blocking primitives, distributions, statistics, and experiments) are provided by the `desmoj-ish` module, which depends on this core runtime. This separation allows:

- **Lean core**: Applications using only basic Prime Mover features have minimal dependencies
- **Composability**: The `desmoj-ish` module extends the core with primitives in the style of DESMO-J
- **Clear separation of concerns**: Core event execution vs. optional simulation constructs
- **Cross-package integration**: Core runtime exports necessary methods for desmoj-ish blocking primitives

## Key Components

### Controllers (`com.hellblazer.primeMover.controllers`)

Controllers are the heart of the simulation engine. They manage simulation time, process events in time order, and provide statistics.

#### `SimulationController`
The primary implementation for discrete event simulation.

**Features:**
- Time-ordered event processing using a priority queue
- Event statistics tracking (count, timing, dependencies)
- Optional event source tracking (for debugging)
- Optional event logging
- Virtual thread-based event execution

**Usage:**
```java
SimulationController controller = new SimulationController();
Kronos.setController(controller);

// Schedule initial event
entity.someMethod();  // Becomes an event

// Run simulation
controller.eventLoop();  // Process all events until done
```

**Key Methods:**
```java
void eventLoop()                      // Main simulation loop
void submit(Runnable call)            // Hand it a call from another thread
int getTotalEvents()                  // Query total events processed
Map<String, Integer> getSpectrum()    // Event type distribution
long getSimulationStart()             // Start time
long getSimulationEnd()               // End time
long getEndTime()                     // Scheduled end time
void setEndTime(long time)            // Set end time
String getName()                      // Simulation name
void setName(String name)             // Set simulation name
```

#### `SteppingController`
A variant that processes one event at a time, useful for debugging and visualization.

**Usage:**
```java
SteppingController controller = new SteppingController();
Kronos.setController(controller);

controller.setEndTime(endTime);  // Optional
while (controller.hasMoreEvents()) {
    controller.stepOne();
}
```

#### `RealTimeController`
Executes events in real time, pacing event execution to match wall-clock time.

**Usage:**
```java
RealTimeController controller = new RealTimeController("My simulation");
Kronos.setController(controller);
controller.submit(() -> entity.someMethod());  // From any thread
controller.setEndTime(60_000_000_000L);  // Optional: stops by itself after a minute
controller.start();  // Executes events in the background; times are nanoseconds since the start
```

#### `StatisticalController`
Interface for querying simulation statistics. Implemented by `SimulationController` and other statistical controllers.

**Key Methods:**
```java
int getTotalEvents()                  // Total number of events processed
Map<String, Integer> getSpectrum()    // Distribution of event types (signature -> count)
long getSimulationStart()             // Simulation start time
long getSimulationEnd()               // Simulation end time
```

### Runtime API (`com.hellblazer.primeMover.runtime`)

#### `Kairos` Class
The actual runtime implementation of the public `Kronos` static API. When bytecode is transformed, all `Kronos.X()` calls are rewritten to `Kairos.X()`.

**Implementation Highlights:**
- Thread-local controller access for virtual thread safety
- Blocking sleep via virtual thread continuations
- Channel creation and management
- Static event invocation

**Key Methods:**
```java
public static void sleep(long duration)
public static void blockingSleep(long duration)
public static <T> SynchronousQueue<T> createChannel(Class<T> type)
public static Controller getController()
public static void setController(Controller c)
// ... (mirrors Kronos API)
```

#### `Devi` Abstract Base Class
Abstract controller that provides virtual thread-based event execution using Java's virtual threads (Project Loom).

**Features:**
- Creates virtual thread executor via `Executors.newVirtualThreadPerTaskExecutor()`
- Handles thread-local controller propagation across virtual threads
- Provides foundation for concrete controller implementations
- Manages event evaluation and continuation state

**Key Methods:**
```java
void postEvent(EntityReference entity, int event, Object... args)
Object postContinuingEvent(EntityReference entity, int event, Object... args)
public void post(EventImpl event)                    // Post an event (public for cross-package use)
public EventImpl swapCaller(EventImpl newCaller)     // Swap caller context (public for cross-package use)
```

**Visibility Notes:**
The `post()` and `swapCaller()` methods are public to allow the `desmoj-ish` module to manage blocking event state across package boundaries. This is intentional and supports the architecture where blocking primitives reside in the separate `desmoj-ish` module.

#### `EventImpl` Class
Concrete implementation of the `Event` interface representing a scheduled simulation event.

**Attributes:**
```java
long time              // Simulation time of event
EntityReference entity // Target entity
int event              // Event method identifier
Object[] arguments     // Method arguments
Event source           // Chain to preceding event (optional)
CompletableFuture<?>   // Continuation state for blocking
```

**Key Methods:**
```java
long getTime()                              // Get event time
String getSignature()                       // Get event method signature
Event getSource()                           // Get source event (for chain tracking)
void printTrace()                           // Print event source chain
void printTrace(PrintStream s)              // Print to specific stream
public Continuation getContinuation()       // Get continuation state (public for cross-package use)
public void setTime(long time)              // Set event time (public for cross-package use)
```

**Visibility Notes:**
The `getContinuation()` and `setTime()` methods are public to allow the `desmoj-ish` module to properly manage blocking event continuations. This is intentional and supports the architecture where blocking primitives reside in the separate `desmoj-ish` module while maintaining tight integration with the core runtime.

#### Event Queue Implementation
Standard Java `PriorityQueue` for efficient time-ordered event queue management.

**Characteristics:**
- Uses heap-based priority queue structure (`java.util.PriorityQueue`)
- O(log n) insertion and extraction
- Standard Java library implementation - well-tested and reliable
- Maintains time ordering via `EventImpl.compareTo()` method (events ordered by time)

**Key Operations:**
```java
queue.add(event)              // Add event to queue - O(log n)
EventImpl next = queue.poll() // Get next event (by time) - O(log n)
queue.size()                  // Number of pending events - O(1)
queue.isEmpty()               // Check if empty - O(1)
queue.clear()                 // Remove all events - O(n)
```

#### `BlockingSleep` Class
Special entity used internally for blocking sleep operations.

**Purpose:**
- Represents the blocking sleep pseudo-entity
- Used for continuation-based blocking in `@Blocking` methods
- Automatically managed by framework

#### `Continuation` Class
Represents the state of a blocked virtual thread continuation.

**Purpose:**
- Captures suspended execution state
- Enables resumption after blocking operation completes
- Works with `CompletableFuture` for synchronization

### Inter-Entity Communication

#### `SynchronousQueue<T>` Implementation
Bounded, synchronous queue for safe communication between entities.

**Characteristics:**
- Both `put()` and `take()` block until operation completes
- No buffering - producer and consumer must synchronize
- Safe for virtual thread blocking

**Usage:**
```java
@Entity
public class Producer {
    void produce() {
        SynchronousQueue<String> channel = Kronos.createChannel(String.class);
        // ... use channel
    }
}
```

### Supporting Classes

#### `Framework` Utility Class
Static utilities for the runtime system.

**Key Responsibilities:**
- Managing controller thread-local state
- Dispatching events to entities
- Handling blocking continuations

#### `UnsafeExecutors` Class
Creates virtual thread executors with proper configuration.

**Purpose:**
- Provides factory for virtual thread `ExecutorService`
- Handles thread naming and configuration
- Ensures proper thread-local propagation

#### `StaticEntityReference` Class
Implementation of `EntityReference` for static methods.

**Purpose:**
- Enables scheduling static method events
- Used by `Kronos.callStatic()`

#### `SimulationEnd` Class
Special pseudo-entity for simulation termination.

**Purpose:**
- Represents the special "end simulation" event
- Triggers controller shutdown at specified time

## Event Execution Flow

```
1. Entity method called:
   bank.openAccount("Alice")

2. Transformation intercepts call and schedules event:
   controller.postEvent(bankRef, 0, "Alice")

3. Event added to priority queue by time

4. SimulationController.eventLoop() runs:
   - Extract next event from priority queue
   - Execute in virtual thread via Devi executor
   - Event methods run with Kairos.getController()
   - If blocking: pause via CompletableFuture
   - Event completes: remove from queue

5. Continue until queue empty or end condition

6. Return from eventLoop()
```

## Blocking Operation Flow

For methods marked with `@Blocking`:

```
1. Method calls Kronos.blockingSleep(100)
   Transformed to: Kairos.blockingSleep(100)

2. Kairos schedules a BlockingSleep event

3. Current event's CompletableFuture suspends execution

4. Virtual thread parks, freeing OS resources

5. Simulation time advances

6. BlockingSleep event completes

7. Continuation resumes the original event

8. Original method continues

9. Method completes normally
```

## Statistics and Debugging

### Event Statistics
```java
controller.setDebugEvents(true);    // Record where each event is raised
controller.setTrackEventSources(true); // Track event chains
controller.setEventLogger(logger);  // Log all events

// Access statistics
int events = controller.getTotalEvents();
Map<String, Integer> spectrum = controller.getSpectrum();  // Count per event signature
```

### Event Source Tracking
When enabled, each event maintains a reference to the event that triggered it. This creates chains useful for debugging:
```
Event5 <- Event4 <- Event3 <- Initial Event
```

An event holds its source by a weak reference, so tracking does not keep completed events in memory. A chain ends where its earlier events have been garbage collected.

## Performance Characteristics

### Time Complexity
- **Event scheduling**: O(log n) via priority queue
- **Event execution**: O(1) per event in queue
- **Total simulation**: O(m log n) where m = event count, n = queue size

### Space Complexity
- **Event queue**: O(n) where n = concurrent pending events
- **Cancelled events**: Removed from the queue as it grows, at the latest when their time comes
- **Continuations**: Only active for blocking events

### Throughput
- Tens of thousands of events per second or more, depending on the machine; see [PERFORMANCE.md](../PERFORMANCE.md)
- A controller runs one event at a time, so one simulation does not run faster on more cores. Independent simulations can run in parallel, each with its own controller
- For the cost of tracking and debugging, see [EVENT_TRACKING_PERFORMANCE.md](EVENT_TRACKING_PERFORMANCE.md)

## Dependencies

The framework module depends on:
- `com.hellblazer.primeMover:api` - Public contracts
- `org.slf4j:slf4j-api` - Logging
- `ch.qos.logback:logback-classic` - Default logging (optional)

## Virtual Threads Integration

The framework is built on Java virtual threads (Project Loom, introduced in Java 21):

**Benefits:**
- Efficient blocking: Virtual threads are lightweight
- High concurrency: Can create millions without resource exhaustion
- Compatibility: Works with existing blocking Java APIs
- Transparency: No code changes needed from user perspective

**Requirements:**
- Java 25 or later (required for ClassFile API used by transformation)
- Virtual threads were introduced in Java 21, but Prime Mover requires Java 25
- No special VM flags needed
- Compatible with `CompletableFuture` for continuations

## Thread Safety

A controller runs one event at a time, each in a virtual thread, so entities need no synchronization among themselves.

- **Which controller**: `Kronos.setController` binds a controller to the current thread. Threads and simulations do not share it, and `SimulationController.eventLoop()` binds itself while it runs, and then restores the controller that the thread had before
- **Calls from other threads**: hand them to the controller with `submit(Runnable)`, on `SimulationController` and `RealTimeController`. The call runs as an event. Raising events on a `SimulationController` or `SteppingController` directly from another thread is not safe
- **`RealTimeController`**: any thread may raise events, once it has bound the controller
- **Cancelling**: `Event.cancel()` is safe from any thread
- **Configuration**: set times, tracking and logging before the simulation runs, or from its events
- **State shared outside events** is yours to protect

## Error Handling

Prime Mover uses a layered exception model for clean error handling in simulations.

### Exception Types

| Exception | Type | Purpose |
|-----------|------|---------|
| `SimulationEnd` | `Error` | Control flow signal for normal termination |
| `SimulationException` | `Exception` | Wraps user exceptions with simulation context |
| User exceptions | Any | Automatically wrapped in `SimulationException` |

### Basic Error Handling

```java
try {
    controller.eventLoop();
} catch (SimulationEnd e) {
    // Normal termination - not an error
    log.info("Simulation completed normally");
} catch (SimulationException e) {
    // Simulation error - includes context
    log.error("Simulation failed: {}", e.getMessage(), e);
    Throwable cause = e.getCause();  // Original exception
}
```

### Recovery Patterns

1. **Fail-Fast** (default): Stop on first error
2. **Graceful Degradation**: Log and continue with next event
3. **Retry**: Re-schedule failed event with backoff
4. **Abort**: Call `Kronos.endSimulation()` for clean shutdown

### Blocking Operations

Methods marked `@Blocking` require special consideration:

```java
@Entity
public class BlockingEntity {
    @Blocking
    public void safeBlockingCall() {
        try {
            Kronos.blockingSleep(100);
            performWork();
        } catch (Exception e) {
            // Handle and optionally re-throw
            log.error("[BlockingEntity] Operation failed", e);
            throw e;
        }
    }
}
```

### Best Practices

- **Never catch `SimulationEnd`** - it's control flow, not an error
- **Include simulation context** in error messages (time, entity, state)
- **Use try-with-resources** for automatic cleanup
- **Enable debug features** during development:
  ```java
  controller.setDebugEvents(true);
  controller.setTrackEventSources(true);
  ```

For comprehensive error handling guidance, see [ERROR_HANDLING_STRATEGY.md](ERROR_HANDLING_STRATEGY.md).

## Documentation

- **[BLOCKING_PRIMITIVES_SPI.md](BLOCKING_PRIMITIVES_SPI.md)** - Service Provider Interface for blocking primitive implementations
- **[SPI_STABILITY_CONTRACT.md](SPI_STABILITY_CONTRACT.md)** - Versioning and stability guarantees for the SPI
- **[ERROR_HANDLING_STRATEGY.md](ERROR_HANDLING_STRATEGY.md)** - Comprehensive error handling and recovery guide
- **[EVENT_TRACKING_PERFORMANCE.md](EVENT_TRACKING_PERFORMANCE.md)** - Performance impact and recommendations for event tracking features
- **[ERROR_MESSAGE_STANDARD.md](ERROR_MESSAGE_STANDARD.md)** - Error message formatting standards

## See Also

- **api module**: Public API contracts
- **transform module**: Bytecode transformation that creates events
- **demo module**: Usage examples
- **benchmarks module**: JMH performance benchmarks and measurement tools
