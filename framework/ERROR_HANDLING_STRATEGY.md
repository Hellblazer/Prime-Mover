# Prime Mover Error Handling Strategy

**Effective Date**: 2026-01-19
**Applies to**: Prime-Mover 1.0.5+

## Overview

This document defines the comprehensive error handling and recovery strategy for the Prime Mover discrete event simulation framework. It covers the exception taxonomy, recovery patterns, continuation safety, and best practices for handling errors in simulation code.

**Related Documentation:**
- [ERROR_MESSAGE_STANDARD.md](ERROR_MESSAGE_STANDARD.md) - Error message formatting standards
- [EVENT_TRACKING_PERFORMANCE.md](EVENT_TRACKING_PERFORMANCE.md) - Performance impact of debugging features

## Exception Taxonomy

Prime Mover uses a layered exception model that distinguishes between simulation control flow, simulation errors, and system errors.

### Exception Hierarchy

```
Throwable
├── Error
│   └── SimulationEnd             // Simulation control flow (normal termination)
└── Exception
    └── SimulationException       // What fails a run. Its cause is what the event threw
```

### SimulationEnd (Control Flow)

**Type:** `com.hellblazer.primeMover.runtime.SimulationEnd extends Error`

**Purpose:** Signals normal simulation termination. This is NOT an error - it's a control flow mechanism used to cleanly stop the event loop.

**When Thrown:**
- `Kronos.endSimulation()` is called
- Scheduled end-simulation event fires at specified time
- User code explicitly throws `new SimulationEnd()`
- The controller is closed while an event is blocked: the event gets a `SimulationEnd` from its blocking call, so its `finally` blocks run
- The thread of a blocked event is interrupted. In both cases, every later blocking call of the event throws a `SimulationEnd` too

**Handling:**
```java
try {
    controller.eventLoop();
} catch (SimulationEnd e) {
    // An event ended the simulation. This is not an error
}
```

**User Code Pattern:**
```java
@Entity
public class MyEntity {
    public void checkTermination() {
        if (shouldStop()) {
            Kronos.endSimulation();  // Cleanly terminates simulation
        }
    }
}
```

**Why Error, Not Exception?**
SimulationEnd extends `Error` rather than `Exception` to:
1. Bypass catch blocks that catch `Exception`
2. Ensure it propagates through user code that doesn't expect it
3. Clearly distinguish simulation control flow from error handling

### SimulationException (Simulation Errors)

**Type:** `com.hellblazer.primeMover.api.SimulationException extends Exception`

**Purpose:** Wraps exceptions that occur during event processing, providing simulation context (time, event signature, entity).

**When Thrown:**
- User code throws any exception during event processing, and no other event waits for the one that failed
- Framework detects invalid simulation state
- The thread that called `eventLoop()` is interrupted

**Constructors:**
```java
SimulationException()
SimulationException(String message)
SimulationException(String message, Throwable cause)
SimulationException(Throwable cause)
```

**Handling:**
```java
// Framework wraps user exceptions with context
throw new SimulationException(
    "[Devi] Event evaluation failed for entity " + entityName +
    " at time " + currentTime + ": " + event.getSignature(),
    userException);
```

**User Code Pattern:**
```java
try {
    controller.eventLoop();
} catch (SimulationException e) {
    // Extract root cause for diagnosis
    Throwable cause = e.getCause();
    if (cause instanceof MyBusinessException) {
        // Handle known business error
    }
    // Log simulation context from message
    log.error("Simulation failed: {}", e.getMessage(), e);
}
```

### User Exceptions (Wrapped)

**Types:** Any `Throwable` thrown by user code during event processing

**Handling:**
- If another event waits for the one that failed, because the method is `@Blocking` or returns a value, the caller gets the exception as it was thrown. The run goes on if the caller catches it
- Otherwise the exception ends the run. `eventLoop()` throws a `SimulationException` with the exception as its cause
- A `SimulationException` that an event throws is not wrapped again
- `SimulationEnd` always ends the run, also if another event waits

`RealTimeController` is different: it logs a failed event and goes on with the next one.

The event that failed is counted in `getTotalEvents()` and the spectrum.

### Error (JVM-Level Problems)

**Types:** `OutOfMemoryError`, `StackOverflowError`, `NoClassDefFoundError`, etc.

**Handling:** The same as for exceptions. An `Error` that ends the run is the cause of the `SimulationException`. Do not try to go on after one, because it usually means that the JVM or the installation has a problem.

## Recovery Patterns

Prime Mover supports four recovery patterns, chosen based on simulation requirements.

### Pattern Selection Guide

Use this decision tree to select the appropriate recovery pattern:

```
                         Error Occurs
                              |
                              v
                   Is data integrity critical?
                         /           \
                       Yes            No
                        |              |
                        v              v
                  Fail-Fast      Is failure transient?
                              /               \
                            Yes               No
                             |                 |
                             v                 v
                          Retry         Is partial data useful?
                                       /               \
                                     Yes               No
                                      |                 |
                                      v                 v
                            Graceful Degradation   Fail-Fast
```

**Decision Factors:**
- **Data integrity critical**: Simulations with strict accuracy requirements (financial, safety-critical)
- **Failure transient**: Temporary issues like network timeouts, resource availability
- **Partial data useful**: Simulations where progress up to failure has value (analytics, trend analysis)

### 1. Fail-Fast (Default)

**Description:** Let exceptions propagate immediately. The simulation stops on first error.

**When to Use:**
- Development and debugging
- Simulations where partial results are meaningless
- When data integrity is critical

**Implementation:**
```java
// Default behavior - no special handling
controller.eventLoop();  // Throws SimulationException on any error
```

**Advantages:**
- Immediate error detection
- Clean stack traces
- Preserves simulation state at error point

### 2. Graceful Degradation

**Description:** Catch, log, and continue with next event. Failed entities are effectively removed from simulation.

**When to Use:**
- Large-scale simulations where some entity failures are acceptable
- When studying system robustness
- Production simulations with partial result value

**Implementation:**
```java
void runWithRecovery(SimulationController controller) {
    while (true) {
        try {
            controller.eventLoop();  // Goes on after the event that failed
            return;
        } catch (SimulationException e) {
            if (Thread.currentThread().isInterrupted()) {
                return;  // The run was interrupted, no event failed
            }
            log.warn("Event failed, continuing: {}", e.getMessage(), e);
        }
    }
}
```

The events that have not run stay queued when `eventLoop()` throws, and the next call carries on with them.

`RealTimeController` works this way by itself. To count or collect failures, add an `EventListener` to the controller. Its `failed` method gets the event and what it threw, also for events whose caller handles the exception.

**Risks:**
- Simulation may produce inconsistent results
- Failed entities may leave system in unexpected state
- Downstream events may fail due to missing dependencies

### 3. Retry Pattern

**Description:** Re-schedule failed event after delay for transient failures.

**When to Use:**
- Transient resource contention
- Network timeouts (in real-time simulations)
- Rate-limited operations

**Implementation:**
```java
@Entity
public class RetryableEntity {
    private int retryCount = 0;
    private static final int MAX_RETRIES = 3;

    public void processWithRetry() {
        try {
            doWork();
        } catch (TransientException e) {
            if (retryCount < MAX_RETRIES) {
                retryCount++;
                Kronos.sleep(backoffTime());  // Schedule retry
                processWithRetry();
            } else {
                throw new IllegalStateException("Max retries exceeded", e);
            }
        }
    }

    private long backoffTime() {
        return (long) Math.pow(2, retryCount) * 100;  // Exponential backoff
    }
}
```

**Considerations:**
- Must limit retry attempts to prevent infinite loops
- Backoff strategy prevents thundering herd
- Track retry metrics for analysis

### 4. Abort Pattern

**Description:** Immediately halt simulation and return error to user.

**When to Use:**
- Critical invariant violations
- Unrecoverable resource failures
- When continuing would corrupt results

**Implementation:**
```java
@Entity
public class CriticalEntity {
    public void criticalOperation() {
        if (detectInvariantViolation()) {
            log.error("[CriticalEntity] Invariant violated at time {}",
                      Kronos.currentTime());
            Kronos.endSimulation();  // Clean shutdown
            // Or throw for immediate abort:
            // throw new IllegalStateException("Critical invariant violated");
        }
    }
}
```

## Continuation Safety

A method that is `@Blocking` or returns a value makes its caller wait. `Kronos.blockingSleep()` and channels block the event that calls them. They work in any event method.

### Blocking Event Lifecycle

```
1. An event makes a blocking call
2. The event to wait for is posted
3. The caller's thread passes the event loop on and parks
4. The loop goes on with other events, and time advances
5. The event that was waited for completes, or fails
6. The caller is posted again, with the result or the exception
7. The call returns or throws, and the caller goes on
```

### Exception During Blocking

If the event that a caller waits for throws, the call throws the same exception:

```java
@Entity
public class Client {
    private final Server server = new Server();

    public void request() {
        try {
            server.handle();
        } catch (ResourceException e) {
            // What handle() threw, after 100 time units
            handleFailure(e);
        }
    }
}

@Entity
public class Server {
    @Blocking
    public void handle() {
        Kronos.blockingSleep(100);
        throw new ResourceException();
    }
}
```

If the caller does not catch it, the caller's event fails in turn.

### When the Controller Is Closed

`close()` ends the events that are still blocked. Their blocking calls throw a `SimulationEnd`, so `finally` blocks run. Do not catch it, and make no blocking calls in those blocks: they would throw a `SimulationEnd` too.

After `eventLoop()` has ended without `close()`, blocked events keep their threads. Close the controller when you are done with it.

### Best Practices for Blocking Operations

1. **Always handle exceptions in blocking methods:**
```java
@Blocking
public void robustBlockingMethod() {
    try {
        performBlockingOperation();
    } catch (Exception e) {
        // Log and handle - don't let exceptions escape unlogged
        log.error("[MyEntity] Blocking operation failed at time {}",
                  Kronos.currentTime(), e);
        throw e;  // Re-throw if needed
    }
}
```

2. **Use timeouts for blocking primitives:**
```java
@Blocking
public void waitWithTimeout() {
    var resource = queue.poll(1000);  // Timeout prevents deadlock
    if (resource == null) {
        handleTimeout();
    }
}
```

3. **Clean up resources on failure:**
```java
@Blocking
public void acquireAndProcess() {
    Resource resource = null;
    try {
        resource = acquire();
        process(resource);
    } finally {
        if (resource != null) {
            release(resource);
        }
    }
}
```

## When to Catch vs. Propagate

### Always Propagate

| Exception Type | Reason |
|---------------|--------|
| `SimulationEnd` | Control flow signal - never catch in user code |
| `Error` (non-SimulationEnd) | Usually a problem of the JVM or the installation |
| `SimulationException` (unknown cause) | Preserves simulation context |

### Safe to Catch

| Exception Type | When to Catch |
|---------------|---------------|
| Known business exceptions | When recovery is possible |
| `IOException` | In I/O-heavy entities, with fallback |
| `InterruptedException` | Must restore interrupt flag |

### Catch-and-Rethrow Pattern

When you need to log or transform an exception:

```java
@Entity
public class LoggingEntity {
    public void processEvent() {
        try {
            doWork();
        } catch (BusinessException e) {
            log.error("[LoggingEntity] Business error at time {}: {}",
                      Kronos.currentTime(), e.getMessage());
            throw e;  // Preserve original type
        }
    }
}
```

## Resource Cleanup on Errors

### Using try-with-resources

```java
@Entity
public class ResourceEntity {
    public void processWithResources() {
        try (var connection = openConnection();
             var stream = openStream(connection)) {
            processData(stream);
        }  // Resources closed even on exception
    }
}
```

### Entity-Level Cleanup

For simulation-wide resources, implement cleanup in entity:

```java
@Entity
public class StatefulEntity implements AutoCloseable {
    private final List<Resource> resources = new ArrayList<>();

    public void allocate() {
        resources.add(acquireResource());
    }

    @NonEvent  // Or a call to it would post an event
    @Override
    public void close() {
        for (var resource : resources) {
            try {
                resource.release();
            } catch (Exception e) {
                log.warn("[StatefulEntity] Resource cleanup failed", e);
            }
        }
        resources.clear();
    }
}

// In simulation setup
try (var entity = new StatefulEntity()) {
    controller.eventLoop();
}  // Entity cleaned up even on simulation failure
```

### Controller Cleanup

`SimulationController` is `AutoCloseable`:

```java
try (var controller = new SimulationController()) {
    Kronos.setController(controller);
    // Setup and run
    controller.eventLoop();
}  // Blocked events are ended, and their threads released
```

## Error Context Preservation

### Include Simulation Context

Always include simulation-relevant context in error messages:

```java
throw new IllegalStateException(
    "[MyEntity] Operation failed at time " + Kronos.currentTime() +
    " in state " + currentState +
    " processing " + currentItem,
    cause);
```

### Event Source Tracking

Enable event source tracking for debugging, and print the chain of an event that fails:

```java
controller.setTrackEventSources(true);
controller.addEventListener(new EventListener() {
    @Override
    public void failed(Event event, Throwable failure, long time) {
        event.printTrace(System.err);
    }
});
```

Once `eventLoop()` has thrown, `getCurrentEvent()` answers null.

An event holds its source by a weak reference, so tracking does not keep completed events in memory. A chain ends where its earlier events have been garbage collected.

### Debug Events

Enable debug events for source location tracking:

```java
controller.setDebugEvents(true);

// Events now include source location
// Example output: "100 : <com.example.MyEntity: void process(java.lang.String)> @ com.example.Main.main(Main.java:42)"
```

## Thread Safety Implications

A controller runs one event at a time:

### Guarantees

- Only one event executes at a time
- Entity state access is serialized
- No synchronization needed in entity code

### Non-Guarantees

- State shared outside events is NOT protected
- External resources may have concurrent access
- Statistics access during simulation requires care

### Safe Exception Handling Pattern

```java
// Safe - within event processing
@Entity
public class SafeEntity {
    private int state;  // Safe - accessed only from events

    public void processEvent() {
        try {
            state = compute();  // Safe modification
        } catch (Exception e) {
            state = DEFAULT;    // Safe recovery
            throw e;
        }
    }
}
```

## Checklist: Implementing Error Handling

When implementing error handling in simulation code:

- [ ] Use appropriate exception types (see taxonomy)
- [ ] Include simulation context in error messages
- [ ] Handle blocking operation exceptions explicitly
- [ ] Implement resource cleanup via try-with-resources
- [ ] Choose appropriate recovery pattern for simulation requirements
- [ ] Never catch `SimulationEnd` in user code
- [ ] Test error scenarios (see ErrorRecoveryTest)
- [ ] Enable debug features during development

## Example: Complete Error Handling

```java
@Entity
public class RobustEntity implements AutoCloseable {
    private final Logger log = LoggerFactory.getLogger(RobustEntity.class);
    private Resource resource;

    public void initialize() {
        try {
            resource = acquireResource();
        } catch (ResourceException e) {
            log.error("[RobustEntity] Resource acquisition failed at time {}",
                      Kronos.currentTime());
            throw new IllegalStateException("Initialization failed", e);
        }
    }

    @Blocking
    public void processWithBlocking() {
        try {
            Kronos.blockingSleep(100);
            performWork();
        } catch (TransientException e) {
            // Retry pattern
            log.warn("[RobustEntity] Transient failure, retrying", e);
            Kronos.sleep(50);
            processWithBlocking();
        } catch (FatalException e) {
            // Abort pattern
            log.error("[RobustEntity] Fatal error, ending simulation", e);
            Kronos.endSimulation();
        }
    }

    @NonEvent
    @Override
    public void close() {
        if (resource != null) {
            try {
                resource.release();
            } catch (Exception e) {
                log.warn("[RobustEntity] Cleanup failed", e);
            }
        }
    }
}
```

## Testing Error Scenarios

See `ErrorRecoveryTest.java` for comprehensive tests covering:
- Exceptions of events, and the context in the message
- `SimulationException` and `SimulationEnd` propagation
- The controller after a failure: its state, its counts, and using it again
- Closing the controller after a failure
