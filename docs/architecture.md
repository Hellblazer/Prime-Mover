---
title: Architecture
summary: A bytecode rewrite turns method calls into events. A controller runs them in time order.
permalink: /architecture/
nav: 1
---
## The rewrite

Entity classes are rewritten after `javac`, in the build or as they are loaded. A method in source:

<!-- from examples/Railway.java -->
```java
public void arrived(String train) {
    log(train, "arrives");
}
```

After the rewrite, `javap -p` shows, among others:

```text
public void arrived(java.lang.String);
protected void arrived$event(java.lang.String);
public java.lang.Object __invoke(int, java.lang.Object[]);
public java.lang.String __signatureFor(int);
```

- `arrived` posts an event.
- `arrived$event` has the original body.
- `__invoke` runs an event by its number, without reflection.
- `__signatureFor` gives its name.

Calls to `Kronos` are replaced with calls to `Kairos`, the implementation. `Kronos` itself only throws exceptions.

The model stays ordinary Java, and the compiler checks the arguments of events. The cost is a build step and extra methods in stack traces.

## The run

A controller has the event queue and the clock. It takes the earliest event, sets the clock to its time, and runs it.

| Call | Effect |
|---|---|
| A `void` method of an entity | Posts an event at the current time. The caller goes on. |
| A method that returns a value, or is marked `@Blocking` | The caller waits for the result or exception. |
| `Kronos.sleep(n)` | Moves the clock of this event forward. What it posts next is that much later. |
| `Kronos.blockingSleep(n)` | Suspends this event for that time. |

## Blocking

Events run on a virtual thread, one after another. When one blocks, the thread parks and keeps the stack, and another thread goes on with the rest.

<figure>
<div class="lanes">
<svg viewBox="0 0 860 238" role="img" aria-labelledby="lanes-title">
<title id="lanes-title">The train's thread runs, then parks and hands over to another thread. That one runs other events. At minute 9 it resumes the train's thread.</title>
<defs><marker id="tip" viewBox="0 0 8 8" refX="7" refY="4" markerWidth="8" markerHeight="8" markerUnits="userSpaceOnUse" orient="auto"><path d="M0 0 8 4 0 8z"/></marker></defs>
<text x="0" y="55">Train's thread</text><text x="0" y="125">Controller</text><text x="0" y="195">Other events</text>
<path class="run" d="M130 50H290"/><path class="parked" d="M300 50H640"/><path class="run" d="M650 50H850"/>
<path class="run" d="M290 120H350M430 120H490M570 120H650"/>
<path class="run" d="M350 190H430M490 190H570"/>
<path class="hand" d="M290 57V112"/>
<path class="hand" d="M350 127V182"/>
<path class="hand" d="M430 183V128"/>
<path class="hand" d="M490 127V182"/>
<path class="hand" d="M570 183V128"/>
<path class="hand" d="M650 113V58"/>
<text class="code" x="130" y="30">blockingSleep(9)</text><text class="quiet" x="430" y="30">parked</text><text x="650" y="30">continues</text>
<text class="quiet" x="130" y="228">minute 0</text><text class="quiet" x="350" y="228">minute 5</text><text class="quiet" x="650" y="228">minute 9</text>
</svg>
</div>
<figcaption>A blocking call. Only one of the three runs at a time.</figcaption>
</figure>

Events do not run in parallel. Their order depends on time, and then on which was posted first, so a run is repeatable.

## Controllers

| Controller | Runs |
|---|---|
| `SimulationController` | All events, as fast as possible, up to an end time if there is one |
| `SteppingController` | One event for each call of `stepOne()` |
| `RealTimeController` | Each event at its wall-clock time, in nanoseconds |

An entity posts to the controller of the calling thread. See [Running a model inside an application]({{ site.baseurl }}{% post_url 2026-12-29-running-a-model-inside-an-application %}).

## Modules

| Module | Contents |
|---|---|
| [`api`]({{ site.source_url }}/api/README.md) | The annotations and `Kronos` |
| [`framework`]({{ site.source_url }}/framework/README.md) | The controllers and `Kairos`. The artifact is `runtime`. |
| [`transform`]({{ site.source_url }}/transform/README.md) | The rewrite, with the JDK's ClassFile API |
| [`primemover-maven-plugin`]({{ site.source_url }}/primemover-maven-plugin/README.md), [`sim-agent`]({{ site.source_url }}/sim-agent/README.md), [`primemover-intellij-plugin`]({{ site.source_url }}/primemover-intellij-plugin/README.md) | Ways to apply it |

More in [Concepts]({{ site.source_url }}/CONCEPTS.md).
