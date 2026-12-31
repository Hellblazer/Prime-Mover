---
title: Architecture
summary: A bytecode transform turns method calls into events. A controller runs them in time order, on virtual threads.
permalink: /architecture/
nav: 1
---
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

In Prime Mover, as in JiST, **the call is the event**. There is no event class, no `schedule(...)` and no process class to extend. A transform of the compiled class makes a call to an entity post an event. The compiler still checks its arguments, and an IDE still finds its callers.

**The return type says whether to wait.** A `void` call is event scheduling: post it and go on. A call with a result is process interaction: wait for it. A model can use both, and pays for a suspended stack only in the second case.

The price is that the class that runs is not quite the one in the source. Stack traces have extra methods, and an entity that missed the transform is a plain object, whose calls run at once.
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

The rest of this page shows how it works, with this example:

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

<figure>
<div class="lanes">
{% include transform-class.svg %}
</div>
<figcaption>Each event method becomes two. The code moves to the one named <code>$event</code>.</figcaption>
</figure>

Written as Java, the entity is now this:

<!-- sketch -->
```java
public class Clerk implements EntityReference {
    public void greet(String name) {
        Framework.getController().postEvent(this, 0, name);
    }

    public int price(String to) {
        return (int) Framework.getController().postContinuingEvent(this, 1, to);
    }

    public void print(String to) {
        Framework.getController().postContinuingEvent(this, 2, to);
    }

    public Object __invoke(int event, Object[] arguments) {
        switch (event) {
            case 0: greet$event((String) arguments[0]); return this;
            case 1: return price$event((String) arguments[0]);
            case 2: print$event((String) arguments[0]); return this;
            default: throw new IllegalArgumentException();
        }
    }

    // greet$event, price$event and print$event have the original code
}
```

An event is the entity, a number and the arguments. The controller runs it by calling `__invoke`, which is a switch, so there is no reflection. `__signatureFor` gives the name that belongs to a number, for logs and statistics.

### Which methods are events

- All public methods that the class itself declares, except static ones. One inherited from a class that is not an entity runs at once.
- With `@Entity(SomeInterface.class)`, the public instance methods of that interface instead. The entity may inherit their implementations.
- Any other instance method of the class that is marked `@Event` or `@Blocking`.
- Not those marked `@NonEvent`, and not `toString`, `hashCode` and `equals` unless they are marked.

### Kronos and Kairos

Models call `Kronos`, whose methods only throw an exception. The transform replaces it with `Kairos`, which does the work, in every class that uses it and not only in entities. A class that missed the transform fails at its first such call.

### When it runs

The [Maven plugin]({{ site.source_url }}/primemover-maven-plugin/README.md) does it after compiling, the [agent]({{ site.source_url }}/sim-agent/README.md) as classes are loaded, and the [IntelliJ plugin]({{ site.source_url }}/primemover-intellij-plugin/README.md) in the IDE's build. All use the same code. It marks what it has done with `@Transformed`, and leaves classes with that mark alone.

## Void, or a value

The return type decides whether the caller waits.

| Method | Transformed to | The caller | An exception goes to |
|---|---|---|---|
| `void` | `postEvent` | Goes on at once | The controller |
| Returns a value | `postContinuingEvent` | Waits for the value | The caller |
| `void` with `@Blocking` | `postContinuingEvent` | Waits for the end | The caller |

A `void` method has nothing to give back, so the caller has no reason to wait. The call puts the event in the queue and returns. The event runs after the caller has ended or blocked, even though it is for the same time.

By then nobody is there to catch an exception. A `SimulationController` ends the run with it. A `RealTimeController` logs it and goes on.

<figure>
<div class="lanes">
{% include call-void.svg %}
</div>
<figcaption>A <code>void</code> call.</figcaption>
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

With a return type, the caller needs the value before its next line can run. So the call posts the event and suspends the caller. When the event has ended, the caller is posted in turn, with the result:

<figure>
<div class="lanes">
{% include call-value.svg %}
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

`@Blocking` gives a `void` method the same treatment, with the result thrown away. The traveller uses all three:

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

## The run

A controller has the event queue and the clock. It takes the earliest event, sets the clock to its time, and runs it. Events for the same time run in the order they were posted, so a run is repeatable.

An event has two ways to let time pass:

| Call | Effect |
|---|---|
| `Kronos.sleep(n)` | Moves the clock of this event forward. The event goes on at once, and what it posts next is that much later. |
| `Kronos.blockingSleep(n)` | Suspends this event for that time. Others run in between. |

`sleep` is only an addition. `blockingSleep` is a blocking call to an event of its own.

## Virtual threads

To suspend an event, something has to keep its stack: its local variables, and where it was. A thread does that. The event's code can then block anywhere, in a loop or some calls down, and is not cut into callbacks.

With platform threads, a model with 100,000 waiting customers would need as many threads of the operating system. A parked virtual thread is an object on the heap, with a stack as large as what is on it.

Events do not each get a thread. One virtual thread *has the loop*: it takes an event, runs it, and takes the next. Only when an event blocks does another thread come in, because the first has to keep that event's stack.

<figure>
<div class="lanes">
{% include threads.svg %}
</div>
<figcaption>The first part of the ticket office. Solid is running, dotted is parked. Only one thread runs at a time.</figcaption>
</figure>

- **No events in parallel.** The loop is with one thread at a time, so entities need no locks among themselves. The threads are there to hold stacks, not to use more CPUs.
- **A switch only when needed.** If the event that blocks is also the next to go on, its thread carries on. A run keeps up to four spare threads for the next event that blocks.
- **`void` costs less.** Events that never block all run on one thread, at about 4 million a second if they do nothing. With blocking sleeps it is about 300,000. See [Performance]({{ site.source_url }}/PERFORMANCE.md).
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
