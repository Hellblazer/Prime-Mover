# Prime Mover Framework Module (Runtime)

## Overview

The framework module provides the simulation runtime implementation for Prime Mover. It contains the controllers, the event loop, and the support for blocking calls with virtual threads.

**Artifact**: `com.hellblazer.primeMover:runtime`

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

// Schedule initial event
controller.run(() -> entity.someMethod());  // Becomes an event

// Run simulation
controller.eventLoop();  // Process all events until done
```

**Key Methods:**
```java
void eventLoop()                      // Main simulation loop
void submit(Runnable call)            // Hand it a call from another thread
long getTotalEvents()                 // Query total events processed
Map<String, Long> getSpectrum()       // Event type distribution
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
controller.setEndTime(endTime);  // Optional

controller.run(() -> entity.someMethod());
while (controller.hasMoreEvents()) {
    controller.stepOne();
}
```

#### `RealTimeController`
Executes events in real time, pacing event execution to match wall-clock time.

**Usage:**
```java
RealTimeController controller = new RealTimeController("My simulation");
controller.submit(() -> entity.someMethod());  // From any thread
controller.setEndTime(60_000_000_000L);  // Optional: stops by itself after a minute
controller.start();  // Executes events in the background; times are nanoseconds since the start
controller.isRunning();  // Until stop(), or until it stops by itself
```

An event that fails is logged, and the controller goes on with the next one.

#### `StatisticalController`
Interface for querying simulation statistics. Implemented by `SimulationController` and other statistical controllers.

**Key Methods:**
```java
long getTotalEvents()                 // Total number of events processed
Map<String, Long> getSpectrum()       // Distribution of event types (signature -> count)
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
public static Event eventOf(Runnable call)
public static Event eventOf(long delay, Runnable call)
public static Controller getController()
public static void setController(Controller c)
// ... (mirrors Kronos API)
```

#### `Devi` Abstract Base Class
Abstract controller that provides virtual thread-based event execution using Java's virtual threads (Project Loom).

**Features:**
- Runs events on virtual threads, one event at a time, with the package-private `EventLoop`
- Leaves the other work to package-private classes too: `EventFactory` creates events, `EventReporter` tells the listeners, `EventStatistics` counts, and `EventCapture` is behind `eventOf`
- Sets the current controller for each event
- Provides foundation for concrete controller implementations
- Tells `EventListener`s what happens to events, and counts them

**Key Methods:**
```java
void postEvent(EntityReference entity, int event, Object... args)
Object postContinuingEvent(EntityReference entity, int event, Object... args)
public void post(EventImpl event)                    // Post an event (public for cross-package use)
public EventImpl swapCaller(EventImpl newCaller)     // Swap caller context (public for cross-package use)
public void run(Runnable call)                       // Run the call now, with this as the thread's controller, to set up
protected final void run(EventSource source)         // For subclasses: run the events that the source supplies
protected final void evaluate(EventImpl event)       // For subclasses: run one event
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
Continuation           // The blocked thread that this event resumes, if any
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
- Maintains time ordering via `EventImpl.compareTo()` method (by time, and at the same time in the order they were posted)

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
- Used by `Kronos.blockingSleep()`, in any event method
- Automatically managed by framework

#### `Continuation` Class
Represents the state of a blocked virtual thread continuation.

**Purpose:**
- Captures suspended execution state
- Enables resumption after blocking operation completes
- Holds the result or the exception of the blocking call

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
- Holding the controller that is bound to each thread
- Answering it to transformed code, which posts its events there

#### `StaticEntityReference` Class
Implementation of `EntityReference` for static methods.

**Purpose:**
- Enables scheduling static method events
- Used by `Kronos.callStatic()`

#### `SimulationEnd` Class
An `Error` that ends the simulation, or an event.

**Purpose:**
- Thrown by the event that `Kronos.endSimulation()` and `endSimulationAt()` post. It ends the run
- Thrown in blocked events when their controller is closed, so that their `finally` blocks run

## Event Execution Flow

```
1. Entity method called:
   bank.openAccount("Alice")

2. Transformation intercepts call and schedules event:
   controller.postEvent(bankRef, 0, "Alice")

3. Event added to priority queue by time

4. SimulationController.eventLoop() runs:
   - Remove the next event from the priority queue, and set the clock to its time
   - Run it, on the virtual thread that has the event loop
   - Event methods run with Kairos.getController()
   - If blocking: the thread parks, and another goes on with the loop
   - Event completes: post the event that waits for it, if there is one

5. Continue until queue empty or end condition

6. Return from eventLoop()
```

## Blocking Operation Flow

When an event blocks:

```
1. Method calls Kronos.blockingSleep(100)
   Transformed to: Kairos.blockingSleep(100)

2. Kairos schedules a BlockingSleep event

3. The current thread passes the event loop on

4. The virtual thread parks, which frees its platform thread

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
controller.setEventLogger(logger);  // Log each event as it starts
controller.addEventListener(new EventTrail(logger)); // Log everything that happens to events
controller.addEventListener(listener); // Tell your own EventListener

// Access statistics
long events = controller.getTotalEvents();
Map<String, Long> spectrum = controller.getSpectrum();  // Count per event signature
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
- **Threads**: One virtual thread for each event that is blocked, and a few for the event loop

### Throughput
- Millions of events per second if the events do little, depending on the machine; see [PERFORMANCE.md](../PERFORMANCE.md)
- A controller runs one event at a time, so one simulation does not run faster on more cores. Independent simulations can run in parallel, each with its own controller
- For the cost of tracking and debugging, see [EVENT_TRACKING_PERFORMANCE.md](EVENT_TRACKING_PERFORMANCE.md)

## Dependencies

The framework module depends on:
- `com.hellblazer.primeMover:api` - Public contracts
- `org.slf4j:slf4j-api` - Logging

Logging goes to SLF4J, so add a binding such as Logback to see it.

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

## Thread Safety

A controller runs one event at a time, so entities need no synchronization among themselves. Events that don't block share one virtual thread, so a `ThreadLocal` that an event sets is still there for a later one.

- **Which controller**: `controller.run(Runnable)` runs a call with the controller bound to the current thread, and `Kronos.setController` binds it until it is changed. Threads and simulations do not share it, and an event always starts with its own controller
- **Calls from other threads**: hand them to the controller with `submit(Runnable)`, on `SimulationController` and `RealTimeController`. The call runs as an event. A running `SimulationController` refuses events raised directly from another thread; on a `SteppingController` this is not safe
- **`RealTimeController`**: any thread may raise events, once it has bound the controller
- **Blocking calls**: only from the event's own thread, not from one that it started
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
2. **Graceful Degradation**: Log, and call `eventLoop()` again to go on with the next event. `RealTimeController` does this by itself
3. **Retry**: Re-schedule failed event with backoff
4. **Abort**: Call `Kronos.endSimulation()` for clean shutdown

### Blocking Operations

If an event that its caller waits for fails, the exception goes to the caller. It ends the run only if the caller does not catch it:

```java
@Entity
public class BlockingEntity {
    public void caller() {
        try {
            work();
        } catch (IllegalStateException e) {
            // What work() threw
            log.error("[BlockingEntity] Operation failed", e);
        }
    }

    @Blocking
    public void work() {
        Kronos.blockingSleep(100);
        performWork();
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
