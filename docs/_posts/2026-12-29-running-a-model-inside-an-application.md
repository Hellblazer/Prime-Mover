---
title: Running a model inside an application
summary: Running to the end, stepping, and real time.
---
In [Embedded.java]({{ site.source_url }}/demo/src/main/java/examples/Embedded.java), a press makes one part every 95 simulated seconds. The model uses one second per clock tick.

<!-- from examples/Embedded.java -->
```java
@Entity
public static class Press {
    private int made = 0;

    public void produce(int parts) {
        for (int i = 0; i < parts; i++) {
            Kronos.blockingSleep(95);
            made++;
        }
    }

    // Read by the application, so not an event
    @NonEvent
    public int made() {
        return made;
    }
}
```

Public methods of an entity are events unless marked `@NonEvent`. Mark those that the application calls to read a result.

## Run to the end

`Simulation.run` takes the first calls and an end time. The shift starts at zero, so `minutes * 60L` converts its length to an end time in seconds.

<!-- from examples/Embedded.java -->
```java
public static int partsPerShift(int minutes) throws SimulationException {
    var press = new Press();
    Simulation.run(() -> press.produce(1_000), minutes * 60L);
    return press.made();
}
```

Events at or after the end time do not run. Entities that are still blocked are ended, and the thread gets its earlier controller back.

## Step

`stepOne()` runs one event. The application reads the count after each step. The `try` block closes the controller even if a step fails.

<!-- from examples/Embedded.java -->
```java
public static void watch() throws Exception {
    var press = new Press();
    try (var controller = new SteppingController()) {
        controller.run(() -> press.produce(2));
        while (controller.stepOne()) {
            System.out.printf("%3d  %d made%n",
                              controller.getCurrentTime(), press.made());
        }
    }
}
```

<div class="annotated" markdown="1">

<!-- in the output of examples.Embedded -->
```text
  0  0 made
 95  0 made
 95  1 made
190  1 made
190  2 made
```

At 95 seconds the sleep ends. The next step resumes `produce` at the same time and increments `made`.
{:.note}

</div>

## Real time

`RealTimeController` runs on its own thread, by the wall clock. Times are in nanoseconds.

<!-- from examples/Embedded.java -->
```java
try (var controller = new RealTimeController("gate")) {
    controller.start();
    var gate = new Gate();
    var opened = new CompletableFuture<String>();
    controller.submit(() -> gate.open(opened));
    return opened.get(10, TimeUnit.SECONDS);
}
```

`submit` runs a call as an event, from any thread. The gate answers through the future:

<!-- from examples/Embedded.java -->
```java
public void open(CompletableFuture<String> opened) {
    Kronos.blockingSleep(TimeUnit.MILLISECONDS.toNanos(50));
    opened.complete("open");
}
```

## Threads

- Use `submit` to call a running model from another thread. `SimulationController` has it too, and refuses events that another thread posts directly while it runs.
- Do not wait for anything outside the simulation in an event. All other events wait with it.
- Close the controllers that you create. This ends entities that are still blocked. `Simulation.run` does it itself.
- With `submit`, a run depends on when the calls arrive and is not repeatable.
