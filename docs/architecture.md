---
title: Architecture
summary: A bytecode transform turns method calls into events. A controller runs them in time order, on virtual threads.
permalink: /architecture/
nav: 1
---
In Prime Mover, **the call is the event**. Calling an event method puts it in the controller's queue. For a plain `void` method the caller goes straight on. If the method returns a value or is marked `@Blocking` (even on a `void` method), the caller waits for it to finish.

To schedule a greeting `n` minutes from now, advance the time of the current event and call the clerk's plain `void` method.

<!-- sketch -->
```java
Kronos.sleep(n);
clerk.greet("Ada");
```

At minute 0 with `n = 5`, the caller posts the greeting for minute 5 without giving up its turn. To let other events run during those five minutes before calling the clerk, use `Kronos.blockingSleep(n)` instead.

<nav class="architecture-contents" aria-label="On this page">
<a href="#why-it-works-this-way">Design</a>
<a href="#the-ticket-office">Ticket office</a>
<a href="#the-transform">Transform</a>
<a href="#void-or-a-value">When callers wait</a>
<a href="#the-run">Time and queues</a>
<a href="#virtual-threads">Virtual threads</a>
<a href="#controllers">Controllers</a>
<a href="#modules">Modules</a>
<a href="#the-class-file-api">Class-File API</a>
</nav>

## Why it works this way

A discrete event simulator is a queue and a clock. Frameworks differ in what the modeller writes, and that comes down to one question: when something in the model has to wait, who keeps its place?

| Approach | Who keeps the place | What it costs |
|---|---|---|
| Event scheduling: a handler for each event | The modeller, in fields | A process is spread over handlers. A loop with a wait in it becomes a state machine. |
| Generators, as in [SimPy](https://simpy.readthedocs.io/en/4.1.2/topical_guides/simpy_basics.html) | The generator, at each `yield` | Every function that waits has to be a generator, and so does every caller between it and the process. |
| A thread for each process, as in [many Java simulators](https://www.scitepress.org/PublishedPapers/2012/40145/pdf/index.html) | An operating system thread | Memory for each thread, a limit on how many, and a switch by the operating system for every wait. |
| A continuation library, such as Quasar in [DESMO-J 2.5](https://desmoj.sourceforge.net/version_history.html) | The library | An agent to load, and methods that wait have to declare it. |
| Rewritten bytecode, as in [JiST](https://doi.org/10.1002/spe.647) | Frames on the heap, which the rewritten code fills | Every method on the way to a wait is rewritten to save and restore its own state. |
| Prime Mover | A virtual thread, if there is something to keep | A build step, and Java 25. |

<div class="annotated" markdown="1">

Like JiST, Prime Mover rewrites the compiled class. You can schedule events and wait for results in the same method, and only a wait needs a suspended stack. The compiler still checks the arguments, and an IDE still finds the callers.

Stack traces have extra methods. An entity that missed the transform is a plain object, whose calls run at once.
{:.note}

</div>

### What comes from JiST

The idea is from [JiST](https://doi.org/10.1002/spe.647), Java in Simulation Time, by Rimon Barr, Zygmunt Haas and Robbert van Renesse at Cornell (2005). From there come:

- Entities, whose method calls are events in simulation time, made so by rewriting the bytecode that an ordinary compiler wrote.
- Calls that do not block unless the method says so, and the two ways to let time pass. `sleep` and `blockingSleep` are JiST's [`sleep` and `sleepBlock`](https://users.eecs.northwestern.edu/~ocg474/SIDnet/javadoc/jist/runtime/JistAPI.html).
- Channels between entities.

The implementation is Prime Mover's own, and differs in this:

| | JiST | Prime Mover |
|---|---|---|
| An entity | Implements `JistAPI.Entity` | Is marked `@Entity` |
| A blocking method | Declares `throws JistAPI.Continuation` | Returns a value, or is marked `@Blocking` |
| A suspended caller | Its methods are rewritten in continuation-passing style | Its virtual thread is parked. Callers are not rewritten for it. |
| A reference to an entity | Is replaced with a stand-in, the separator | Is the object itself |
| Arguments | Are copied, unless immutable or marked `Timeless` | Are passed as they are |
| The rewrite | As classes are loaded, with the BCEL library | In the build or as classes are loaded, with the JDK's Class-File API |

## The ticket office

A traveller calls three event methods on the same clerk. She can go on as soon as she posts `greet`. She waits for `price` to return a number and for `print` to finish printing the ticket.

<!-- from examples/TicketOffice.java -->
```java
@Entity
public static class Clerk {
    public void greet(String name) {
        say("clerk: hello, " + name);
    }

    public int price(String to) {
        Kronos.blockingSleep(2);
        return to.length() * 3;
    }

    @Blocking
    public void print(String to) {
        Kronos.blockingSleep(1);
        say("clerk: one ticket to " + to);
    }
}
```

## The transform

It works on what `javac` has written, not on the source. The class keeps its name, its fields and the signatures of its methods, so code that calls it needs no change.

<figure id="transform-class">
<div class="compact-flow">
<ol>
<li>The constructor <code>Clerk()</code> stays as it was.</li>
<li><code>greet</code> posts and returns. <code>price</code> and <code>print</code> post and wait.</li>
<li>The bodies move to <code>greet$event</code>, <code>price$event</code> and <code>print$event</code>.</li>
<li>The transform adds <code>__invoke</code>, <code>__signatureFor</code> and <code>__eventCount</code>.</li>
</ol>
<a href="#transform-class-diagram">Show full diagram</a>
</div>
<div class="full-flow" id="transform-class-diagram">
<div class="lanes" tabindex="0" role="region" aria-label="Clerk before and after transformation">
{% include transform-class.svg %}
</div>
<a href="#transform-class">Hide full diagram</a>
</div>
<figcaption>Each event method becomes two. The code moves to the one named <code>$event</code>.</figcaption>
</figure>

Written as Java, the entity is now this:

<!-- sketch -->
```java
public class Clerk implements EntityReference {
    public void greet(String name) {
        Framework.getController()
            .postEvent(this, 0, name);
    }

    public int price(String to) {
        return (int) Framework.getController()
            .postContinuingEvent(this, 1, to);
    }

    public void print(String to) {
        Framework.getController()
            .postContinuingEvent(this, 2, to);
    }

    public Object __invoke(int event, Object[] arguments) {
        switch (event) {
            case 0:
                greet$event((String) arguments[0]);
                return this;
            case 1:
                return price$event((String) arguments[0]);
            case 2:
                print$event((String) arguments[0]);
                return this;
            default:
                throw new IllegalArgumentException();
        }
    }

    // greet$event, price$event and print$event have the original code
}
```

An event is the entity, a number and the arguments. The controller runs it by calling `__invoke`, which is a switch, so there is no reflection. `__signatureFor` gives the name that belongs to a number, for logs and statistics.

### Which methods are events

- All public methods that the class itself declares, except static ones. One inherited from a class that is not an entity runs at once.
- With `@Entity(SomeInterface.class)`, the methods declared by that interface select the events instead. The entity may inherit their implementations.
- Any other instance method of the class that is marked `@Event` or `@Blocking`.
- Not those marked `@NonEvent`, and not `toString`, `hashCode` and `equals` unless they are marked.

In 1.3.0, a class method can become an event just because it matches a private or static interface helper. [The change after 1.3.0](https://github.com/Hellblazer/Prime-Mover/pull/76) limits selection to public instance methods of the interface. To keep a matching class method as an event, mark it `@Event` and rebuild.

### Kronos and Kairos

Models call `Kronos`, whose methods only throw an exception. The transform replaces it with `Kairos`, which does the work, in every class that uses it and not only in entities. A class that missed the transform fails at its first such call.

### When it runs

The [Maven plugin]({{ site.source_url }}/primemover-maven-plugin/README.md) does it after compiling, the [agent]({{ site.source_url }}/sim-agent/README.md) as classes are loaded, and the [IntelliJ plugin]({{ site.source_url }}/primemover-intellij-plugin/README.md) in the IDE's build. All use the same code. It marks what it has done with `@Transformed`, and leaves classes with that mark alone.

## Void, or a value

A `void` call without `@Blocking` uses `postEvent` and returns at once. The event runs after the caller has ended or blocked, even if both events are due at the same time.

By then nobody is there to catch an exception. A `SimulationController` ends the run with it. A `RealTimeController` logs it and goes on.

<figure id="call-void">
<div class="compact-flow">
<ol>
<li>At minute 0, <code>buy</code> queues <code>greet</code> and continues.</li>
<li>When <code>buy</code> waits for the price, the controller runs <code>greet</code>.</li>
<li>The clerk greets Ada. Nothing goes back to <code>buy</code>.</li>
</ol>
<a href="#call-void-diagram">Show full diagram</a>
</div>
<div class="full-flow" id="call-void-diagram">
<div class="lanes" tabindex="0" role="region" aria-label="Greeting">
{% include call-void.svg %}
</div>
<a href="#call-void">Hide full diagram</a>
</div>
<figcaption>A plain <code>void</code> call.</figcaption>
</figure>

This is all that is left in `greet`, as `javap` shows it, without offsets and package names:

<!-- in javap -c -p of examples.TicketOffice$Clerk -->
```text
public void greet(java.lang.String);
  Code:
    invokestatic   Framework.getController
    aload_0
    ldc            0
    ldc            1
    anewarray      Object
    dup
    ldc            0
    aload_1
    aastore
    invokevirtual  Devi.postEvent
    return
```

`Devi` is the base class of the controllers. The first `0` is the number of the event, and the rest puts the arguments in an array. Primitive ones are boxed.

For a method that returns a value, `postContinuingEvent` posts the event and suspends the caller. When the event ends, the controller puts the caller back in the queue with the result. If the event throws an exception, the caller can catch it at the call site.

<figure id="call-value">
<div class="compact-flow">
<ol>
<li>At minute 0, <code>buy</code> queues <code>price</code> and waits.</li>
<li>The controller runs <code>price</code>. The clerk takes two minutes.</li>
<li>At minute 2, the controller queues <code>buy</code> with the result. Ada resumes with a price of 18.</li>
</ol>
<a href="#call-value-diagram">Show full diagram</a>
</div>
<div class="full-flow" id="call-value-diagram">
<div class="lanes" tabindex="0" role="region" aria-label="Price">
{% include call-value.svg %}
</div>
<a href="#call-value">Hide full diagram</a>
</div>
<figcaption>A call that returns a value. The caller goes on two minutes later.</figcaption>
</figure>

In `price`, only the end differs. The result comes back as an object and is unboxed. Should there be none, the jump at `ifnull` returns 0:

<!-- in javap -c -p of examples.TicketOffice$Clerk -->
```text
    invokevirtual  Devi.postContinuingEvent
    dup
    ifnull         30
    checkcast      Integer
    invokevirtual  Integer.intValue
    ireturn
```

A `void` method marked `@Blocking` also uses `postContinuingEvent`. The caller waits for completion and can catch an exception even though there is no return value. The traveller uses all three:

<!-- from examples/TicketOffice.java -->
```java
public void buy(String to) {
    clerk.greet("Ada");
    say("Ada: to " + to + ", please");
    int price = clerk.price(to);
    say("Ada: here is " + price);
    clerk.print(to);
    say("Ada: thanks");
}
```

<!-- output of examples.TicketOffice -->
```text
0  Ada: to Summit, please
0  clerk: hello, Ada
2  Ada: here is 18
3  clerk: one ticket to Summit
3  Ada: thanks
```

The clerk's greeting comes after Ada's request: `greet` was only posted, and ran once `buy` waited for the price.

## The run

A controller has the event queue and the clock. It takes the earliest event, sets the clock to its time, and runs it. Events for the same time run in the order they were posted, so a run is repeatable.

An event has two ways to let time pass.

- `Kronos.sleep(n)` adds `n` to the clock for this event. The event goes straight on, and what it posts next is due that much later.
- `Kronos.blockingSleep(n)` posts a sleep event and suspends the caller for `n` ticks. Other events can run in between.

### Two calls to one clerk

The controller runs only one event at a time, so two events on it cannot write the same field simultaneously. But while one call waits, another call on the same entity can change that field. Check mutable state again when you resume.

Suppose two travellers ask the same clerk for service at time 0. If each service call simply waits with `Kronos.blockingSleep(40)`, both can finish at time 40. The second call can start as soon as the first suspends. To make the second traveller wait until time 80 for a ticket, give the clerk a queue and start the next job only when the previous one finishes.

## Virtual threads

To suspend an event, something has to keep its stack: its local variables, and where it was. A thread does that. The event's code can then block anywhere, in a loop or some calls down, and is not cut into callbacks.

With platform threads, a model with 100,000 waiting customers would need as many threads of the operating system. A parked virtual thread is an object on the heap, with a stack as large as what is on it.

Events do not each get a thread. One virtual thread *has the loop*: it takes an event, runs it, and takes the next. Only when an event blocks does another thread come in, because the first has to keep that event's stack.

<figure id="threads">
<div class="compact-flow">
<ol>
<li><b>Thread 1</b> runs <code>buy</code> at minute 0. It queues <code>greet</code> and <code>price</code>, hands off the loop with <code>greet</code> and parks with the stack of <code>buy</code>.</li>
<li><b>Thread 2</b> runs <code>greet</code>, then <code>price</code>. Nothing else is due, so it handles <code>blockingSleep(2)</code> itself.</li>
<li>At minute 2, <b>Thread 2</b> queues <code>buy</code> with 18, hands the loop back and becomes a spare.</li>
<li><b>Thread 1</b> resumes <code>buy</code> with 18.</li>
</ol>
<a href="#threads-diagram">Show full diagram</a>
</div>
<div class="full-flow" id="threads-diagram">
<div class="lanes" tabindex="0" role="region" aria-label="Thread handoff">
{% include threads.svg %}
</div>
<a href="#threads">Hide full diagram</a>
</div>
<figcaption>Only one thread runs at a time. <span class="diagram-key">A solid line means running, a dotted line parked.</span></figcaption>
</figure>

- **One event at a time.** A parked thread holds the stack of a waiting event. The thread with the loop runs the next event.
- **A switch only when needed.** If the event that blocks is also the next to go on, its thread carries on. A run keeps up to four spare threads for the next event that blocks.
- **Calls that never block cost less.** Events that never block all run on one thread, at about 4 million a second if they do nothing. With blocking sleeps it is about 300,000. See [Performance]({{ site.source_url }}/PERFORMANCE.md).
- **Sharing the CPU.** A virtual thread keeps its CPU until it parks. The loop parks for a moment about every 5 ms, so that other virtual threads get a turn.

What this means for a model:

- A `ThreadLocal` that an event sets is still there for later events on that thread.
- `synchronized` is removed from event methods. An event that waits would keep the lock, and the simulation would hang.
- Only an event can make a blocking call. From any other thread it throws an `IllegalStateException`.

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
| [`transform`]({{ site.source_url }}/transform/README.md) | The transform, with the JDK's Class-File API |
| [`primemover-maven-plugin`]({{ site.source_url }}/primemover-maven-plugin/README.md), [`sim-agent`]({{ site.source_url }}/sim-agent/README.md), [`primemover-intellij-plugin`]({{ site.source_url }}/primemover-intellij-plugin/README.md) | Ways to apply it |

More in [Concepts]({{ site.source_url }}/CONCEPTS.md).

## The Class-File API

The transform reads and writes class files with `java.lang.classfile`, which is part of the JDK since [Java 24](https://openjdk.org/jeps/484). There is no bytecode library to keep in step with the JDK: the one that comes with a JDK reads what that JDK's compiler writes.

A class file is parsed into a model: a class of fields, methods and attributes, a method of code, and code of instructions. A new class is made by a builder, which is given elements of the old one or new ones. The transform does this twice.

**First, the entity.** Constructors, fields and other methods are passed on as they are. For each event method the builder gets two. This is where the kinds of call part:

<!-- from transform/src/main/java/com/hellblazer/primeMover/classfile/EntityGenerator.java -->
```java
if (blockingMethods.contains(originalMethod)) {
    codeBuilder.invokevirtual(DEVI_CLASS, "postContinuingEvent",
                              POST_CONTINUING_EVENT_METHOD_TYPE);
    // The caller resumes here with the value the event returned
    returnContinuationResult(codeBuilder, originalMethod);
} else {
    codeBuilder.invokevirtual(DEVI_CLASS, "postEvent", POST_EVENT_METHOD_TYPE);
    // Only void methods are non-blocking
    codeBuilder.return_();
}
```

**Then, `Kronos`.** A `ClassTransform` goes over every element and replaces one class name with another:

<!-- from transform/src/main/java/com/hellblazer/primeMover/classfile/ClassTransformer.java -->
```java
private static final ClassRemapper KRONOS_TO_KAIROS = new ClassRemapper(
    classDesc -> classDesc.equals(KRONOS) ? KAIROS : classDesc);
```

The name can be in calls, field types, signatures, annotations and the bootstrap arguments of lambdas, and `ClassRemapper` has a case for each. The kinds of element are sealed types, so these are `switch` expressions with patterns.

The API also works out the constant pool, the jump offsets and the stack maps that the verifier needs. For stack maps it has to know how classes are related. The transform looks that up in the class files, and does not load the classes.
