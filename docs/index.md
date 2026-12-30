---
layout: default
permalink: /
---
<main id="main">
<section class="band hero">
<h1>Simulated time in ordinary Java</h1>
<div>
<p class="lead">Prime Mover is a library for discrete event simulation. The clock goes from one event to the next, and nothing runs in between.</p>
<p>Most simulators have you split a model into events, or write it in a special kind of function. With Prime Mover you write plain methods, and calling one can take simulated time. Here is one small model in all three styles.</p>
</div>
</section>

<section class="shade">
<div class="band">
<h2>The model</h2>
<p class="intro">A client needs a yes from a server. The server is busy, and refuses everyone for the first half second.</p>
<ol class="steps">
<li class="step1"><b>Ask.</b> The answer comes 40 ms later.</li>
<li class="step2"><b>If refused, wait,</b> then go back to 1. The first wait is 100 ms, and each one after is twice as long.</li>
<li class="step3"><b>If accepted, stop.</b></li>
</ol>
<div class="times" role="img" aria-label="One run on a time line. Refused at 40, 180 and 420 ms, with waits of 100, 200 and 400 ms after them. Accepted at 860 ms.">
<div class="step1" style="flex-grow:40"><b>1</b></div><div class="step2" style="flex-grow:100"><b>2</b><span>refused at 40 ms</span></div>
<div class="step1" style="flex-grow:40"><b>1</b></div><div class="step2" style="flex-grow:200"><b>2</b><span>refused at 180 ms</span></div>
<div class="step1" style="flex-grow:40"><b>1</b></div><div class="step2" style="flex-grow:400"><b>2</b><span>refused at 420 ms</span></div>
<div class="step1" style="flex-grow:40"><b>1</b></div><div class="step3" style="flex-grow:90"><b>3</b><span>accepted at 860 ms</span></div>
</div>
</div>
</section>

<section class="band same">
<div class="top-row">
<div>
<h2>The same model, three ways</h2>
<p class="intro">The numbers and colours are the steps above. All three print the same lines, with the simulated time in front.</p>
</div>
<div markdown="1">

<!-- output of examples.Retries -->
```text
 40  refused
180  refused
420  refused
860  accepted
```

</div>
</div>
<div class="ways">
<div markdown="1">

### Prime Mover

One loop, in the order things happen. The call to `ask` takes 40 ms of simulated time and returns the answer.

<!-- from examples/Retries.java -->
```java
@Entity
public static class Client {
    Server server = new Server();

    public void run() {
        var pause = 100;
        while (!server.ask()) {             // 1
            log("refused");
            Kronos.blockingSleep(pause);    // 2
            pause *= 2;                     // 2
        }
        log("accepted");                    // 3
    }
}

@Entity
public static class Server {
    public boolean ask() {
        Kronos.blockingSleep(40);           // 1
        return Kronos.currentTime() > 500;  // 1
    }
}
```

</div>
<div markdown="1">

### Event classes

In the style of [SSJ](https://pierrelecuyer.github.io/ssj/docs/master/classumontreal_1_1ssj_1_1simevents_1_1Event.html). There is no loop to see: the two classes create each other, and hand `pause` back and forth.

<!-- from examples/Retries.java -->
```java
record Ask(int pause) implements Event {
    public void actions() {
        var answer = new Answer(pause);
        answer.schedule(40);            // 1
    }
}

record Answer(int pause) implements Event {
    public void actions() {
        if (now > 500) {                // 1
            log("accepted");            // 3
            return;
        }
        log("refused");
        var next = new Ask(pause * 2);  // 2
        next.schedule(pause);           // 2
    }
}
```

</div>
<div markdown="1">

### Generators

As in [SimPy](https://simpy.readthedocs.io/en/4.1.2/topical_guides/simpy_basics.html), in Python. The loop is there, but each wait needs a `yield`, and so does each call to a function that waits. Forget one, and the wait can be skipped without an error.

```python
def client(env):
    pause = 100
    while not (yield from ask(env)):  # 1
        log(env, "refused")
        yield env.timeout(pause)      # 2
        pause *= 2                    # 2
    log(env, "accepted")              # 3

def ask(env):
    yield env.timeout(40)             # 1
    return env.now > 500              # 1
```

</div>
</div>
<p class="aside">Some Java libraries have processes too. In <a href="https://desmoj.sourceforge.net/tutorial/processes/impl20.html">DESMO-J</a> each is a class with a <code>lifeCycle</code> method, which calls <code>hold</code> to wait.</p>
</section>

<section class="shade">
<div class="band why">
<h2>How Prime Mover does it, and why</h2>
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
<div class="credit">
<h3>Where the idea comes from</h3>
<p>From <a href="https://doi.org/10.1002/spe.647">JiST</a>, Java in Simulation Time, by Rimon Barr, Zygmunt Haas and Robbert van Renesse at Cornell. There, calls between entities are the events, a bytecode rewrite makes them so, and a method can block in simulated time. Prime Mover is its own implementation of that idea, developed further.</p>
</div>
</div>
</section>

<section class="band get" id="get-it" markdown="1">
<h2>Get it</h2>
<div markdown="1">

Requires Java 25. {% if site.unreleased %}Version {{ site.version_described | remove: "-SNAPSHOT" }} is not released yet, so build it:

```bash
git clone https://github.com/{{ site.repository }}.git
cd Prime-Mover
./mvnw install -DskipTests -pl '!primemover-intellij-plugin'
```

{% else %}It is in GitHub Packages, which needs a repository entry and a token: see the [README]({{ site.source_url }}/README.md#1-add-dependencies).

{% endif %}Run the model above:

<!-- from examples/Retries.java -->
```java
Simulation.run(() -> new Client().run());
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
</section>

<section class="band read shade">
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
<script src="{{ '/assets/steps.js' | relative_url }}"></script>
