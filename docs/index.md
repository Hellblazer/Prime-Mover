---
layout: default
permalink: /
---
<main id="main">
<section class="band hero">
<div class="say">
<h1>Simulated time in ordinary Java</h1>
<p class="lead">Prime Mover is a library for discrete event simulation. The clock goes from one event to the next, and nothing runs in between.</p>
<p>In most simulators you take a model apart into events, or write it in a special kind of function. Here you write methods. A call to another part of the model can take simulated time and return a value, and the code around it is a plain loop.</p>
<p>In this one, a client sends orders to a server that refuses them for the first half second. Both are classes marked <code>@Entity</code>.</p>
</div>
<div class="shown" markdown="1">

<!-- from examples/Retries.java -->
```java
public void send(String order) {
    var pause = 100;
    while (!server.accept(order)) {
        log(order + " refused");
        Kronos.blockingSleep(pause);
        pause *= 2;
    }
    log(order + " accepted");
}
```

<!-- from examples/Retries.java -->
```java
public boolean accept(String order) {
    Kronos.blockingSleep(40);
    return Kronos.currentTime() > 500;
}
```

Two orders, sent 60 ms apart, print this. The first column is the simulated time.

<!-- output of examples.Retries -->
```text
  40  Tea refused
 100  Coffee refused
 180  Tea refused
 240  Coffee refused
 420  Tea refused
 480  Coffee refused
 860  Tea accepted
 920  Coffee accepted
```

</div>
</section>

<section class="shade">
<div class="band">
<h2>The same model elsewhere</h2>
<p class="intro">Both of these print the same eight lines.</p>
<div class="pair">
<div markdown="1">

### As events

Each kind of event is a class, as in [SSJ](https://pierrelecuyer.github.io/ssj/docs/master/classumontreal_1_1ssj_1_1simevents_1_1Event.html), and schedules the next one.

<!-- from examples/Retries.java -->
```java
record Request(String order, int pause) implements Event {
    public void actions() {
        new Reply(order, pause).schedule(40);
    }
}

record Reply(String order, int pause) implements Event {
    public void actions() {
        if (now > 500) {
            log(order + " accepted");
        } else {
            log(order + " refused");
            new Request(order, pause * 2).schedule(pause);
        }
    }
}
```

It is simple to run and fast. But the loop is gone: it is now two classes that schedule each other, and `pause` has to travel with them. Each further wait splits the code again.

</div>
<div markdown="1">

### As a generator

A process is a Python generator, as in [SimPy](https://simpy.readthedocs.io/en/4.1.2/topical_guides/simpy_basics.html), and yields when it waits.

```python
def send(env, order):
    pause = 100
    while not (yield from accept(env)):
        log(env, order + " refused")
        yield env.timeout(pause)
        pause *= 2
    log(env, order + " accepted")

def accept(env):
    yield env.timeout(40)
    return env.now > 500
```

The loop is back. But a function that waits is a different kind of function, and so is every function that calls it. Leave out a `yield` and there is no wait, and no error.

</div>
</div>
<p class="aside">Some Java libraries have processes too. In <a href="https://desmoj.sourceforge.net/tutorial/processes/impl20.html">DESMO-J</a> each is a class with a <code>lifeCycle</code> method, which calls <code>hold</code> to wait.</p>
</div>
</section>

<section class="band why">
<h2>What Prime Mover does instead</h2>
<div class="pair">
<div markdown="1">

### How

- After `javac`, the classes marked `@Entity` are rewritten so that a call to a public method is an event.
- A call to a `void` method posts the event, and the caller goes on.
- A call that returns a value waits for it. The caller is suspended with its stack, and other events run.
- Events run one at a time, by time and then in the order posted. The same model and seeds give the same run.

[More on how it works]({{ '/architecture/' | relative_url }})

</div>
<div markdown="1">

### Why

- The model reads in the order things happen. What it has to remember is in local variables.
- Loops, `try` and `finally`, return values and exceptions work across simulated time.
- The compiler checks the arguments of an event, and an IDE finds what posts it.
- A method that waits is called like any other, so adding a wait doesn't change its callers.

</div>
</div>
<p class="aside">What it costs: a build step or a Java agent, Java 25, and more time for each wait than a plain event takes. One simulation runs on one CPU at a time.</p>
</section>

<section class="shade" id="get-it">
<div class="band get" markdown="1">
<h2>Get it</h2>
<div markdown="1">

Requires Java 25. {% if site.unreleased %}Version {{ site.version_described | remove: "-SNAPSHOT" }} is not released yet, so build it:

```bash
git clone https://github.com/{{ site.repository }}.git
cd Prime-Mover
./mvnw install -DskipTests -pl '!primemover-intellij-plugin'
```

{% else %}It is in GitHub Packages, which needs a repository entry and a token: see the [README]({{ site.source_url }}/README.md#1-add-dependencies).

{% endif %}Run a model:

<!-- from examples/Embedded.java -->
```java
var press = new Press();
Simulation.run(() -> press.produce(1_000), minutes * 60L);
return press.made();
```

There is also a Java agent and an IntelliJ plugin. See [Adding Prime Mover to a build]({{ site.baseurl }}{% post_url 2026-12-29-adding-prime-mover-to-a-build %}).

</div>
<div markdown="1">

Add to the `pom.xml`:

```xml
<dependency>
  <groupId>com.hellblazer.primeMover</groupId>
  <artifactId>runtime</artifactId>
  <version>{{ site.version_described }}</version>
</dependency>

<plugin>
  <groupId>com.hellblazer.primeMover</groupId>
  <artifactId>primemover-maven-plugin</artifactId>
  <version>{{ site.version_described }}</version>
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

</div>
</div>
</section>

<section class="band read">
<div>
<h2>Posts</h2>
{% include posts.html posts=site.posts %}
</div>
<div markdown="1">
<h2>Reference</h2>

- [Architecture]({{ '/architecture/' | relative_url }})
- [Concepts]({{ site.source_url }}/CONCEPTS.md)
- [API and annotations]({{ site.source_url }}/api/README.md)
- [Controllers and runtime]({{ site.source_url }}/framework/README.md)
- [More demos]({{ site.source_url }}/demo/README.md)
- Optional add-on: [desmoj-ish]({{ '/desmoj-ish/' | relative_url }}), with resources, buffers and statistics

</div>
</section>
</main>
