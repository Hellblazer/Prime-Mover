---
layout: default
permalink: /
---
<main id="main">
<section class="band hero">
<div>
<h1>Simulated time in <em>ordinary Java</em></h1>
<p class="lead">Prime Mover is a discrete event simulation library. A method call can take simulated time. The clock jumps from one event to the next.</p>
</div>
<aside>
<a href="#get-it">Get Prime Mover ↓</a>
<span>Java 25 · v{{ site.version_described }}{% if site.unreleased %} (unreleased){% endif %}</span>
</aside>
</section>

<section class="band model">
<h2><span class="label">01</span> Retrying a request</h2>
<p>What happens while the client waits for <code>server.ask()</code> to return? Each call takes 40 ms. The server accepts requests only after 500 ms. The client waits 100 ms after the first refusal and doubles that delay each time it wakes.</p>
<div class="ways">
<div markdown="1">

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
{% include trace.html %}
</div>
<ol class="steps">
<li class="step1"><b>Ask.</b> The client waits for the boolean result. If two clients share a server, the second can call it during those 40 ms.</li>
<li class="step2"><b>Wait.</b> Other events can run while the client sleeps. Its local variable <code>pause</code> survives each wait.</li>
<li class="step3"><b>Stop.</b> The fourth call returns true. The client leaves the loop and logs the time.</li>
</ol>
</section>

<section class="band same">
<div class="top-row">
<div>
<h2><span class="label">02</span> Two other ways to write the loop</h2>
<p>All three programs print the same four lines. The numbers in the margin mark the same steps in each implementation.</p>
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
<h2><span class="label">03</span> How Prime Mover works</h2>
<div class="pair">
<div markdown="1">

### How

- After `javac`, a transform turns eligible methods of an `@Entity` class into events.
- A plain `void` event posts and the caller continues. With `@Blocking`, the caller waits for completion.
- A value-returning event suspends the caller even if the method never sleeps. Other events at that same instant may run first.
- Mark a getter `@NonEvent` to read it directly from the application. Calling a blocking event from `main` outside a running simulation throws `IllegalStateException`.
- Events run one at a time, by time and then in the order posted. The same model and seeds give the same run.

[More on how it works]({{ '/architecture/' | relative_url }})

</div>
<div markdown="1">

### Why

- The model reads in the order things happen. What it has to remember is in local variables.
- Loops, `try` and `finally`, return values and exceptions work across simulated time.
- The compiler checks the arguments of an event, and an IDE finds what posts it.
- Adding a wait leaves the caller’s source unchanged. It can change when the caller resumes and what state it sees.

</div>
</div>
<p class="aside">What it costs: a build step or a Java agent, Java 25, and extra work to suspend and resume callers, even when the clock stays still. One simulation runs on one CPU at a time.</p>
<div class="credit">
<h3>Where the idea comes from</h3>
<p>From <a href="https://doi.org/10.1002/spe.647">JiST</a>, Java in Simulation Time, by Rimon Barr, Zygmunt Haas and Robbert van Renesse at Cornell. There, calls between entities are the events, a bytecode rewrite makes them so, and a method can block in simulated time. Prime Mover is its own implementation of that idea, developed further.</p>
</div>
</div>
</section>

<section class="band get" id="get-it" markdown="1">
<h2><span class="label">04</span> Get it</h2>
<div markdown="1">

### Run the example

With JDK 25, run [Retries.java]({{ site.source_url }}/demo/src/main/java/examples/Retries.java) from the repository. The Maven wrapper builds the model and the plugin locally.

```bash
git clone https://github.com/{{ site.repository }}.git
cd Prime-Mover
./mvnw -pl demo -am install -DskipTests
./mvnw -pl demo exec:java \
  -Dexec.mainClass=examples.Retries
```

Look for `860  accepted` after three refusals. The file includes the imports and both entities. Here is how it prints the simulated time and starts the client.

<!-- from examples/Retries.java -->
```java
private static void log(String what) {
    System.out.printf("%3d  %s%n", Kronos.currentTime(), what);
}

public static void main(String[] argv) throws SimulationException {
    Simulation.run(() -> new Client().run());
}
```

`Simulation.run` can throw a checked `SimulationException`. Here `main` lets it propagate.

</div>
<div markdown="1">

### Start a Maven project

{% if site.unreleased %}Build the example first to install {{ site.version_described }} locally. It has yet to ship.
{% else %}For GitHub Packages, [configure Maven]({{ site.source_url }}/README.md#1-add-dependencies) with server ID `github`, your GitHub username and a token with `read:packages` in `~/.m2/settings.xml`.
{% endif %}

In an empty directory, save the full [Retries.java]({{ site.source_url }}/demo/src/main/java/examples/Retries.java) as `src/main/java/examples/Retries.java`. Keep the `package examples;` declaration.

<details markdown="1">
<summary>Copy this pom.xml into the project root</summary>

```xml
<project>
  <modelVersion>4.0.0</modelVersion>
  <groupId>examples</groupId>
  <artifactId>retries</artifactId>
  <version>1.0</version>
  <properties>
    <maven.compiler.release>25</maven.compiler.release>
  </properties>
{% unless site.unreleased %}
  <repositories>
    <repository>
      <id>github</id>
      <url>https://maven.pkg.github.com/{{ site.repository }}</url>
    </repository>
  </repositories>
  <pluginRepositories>
    <pluginRepository>
      <id>github</id>
      <url>https://maven.pkg.github.com/{{ site.repository }}</url>
    </pluginRepository>
  </pluginRepositories>
{% endunless %}
  <dependencies>
    <dependency>
      <groupId>com.hellblazer.primeMover</groupId>
      <artifactId>api</artifactId>
      <version>{{ site.version_described }}</version>
    </dependency>
    <dependency>
      <groupId>com.hellblazer.primeMover</groupId>
      <artifactId>runtime</artifactId>
      <version>{{ site.version_described }}</version>
    </dependency>
  </dependencies>
  <build>
    <plugins>
      <plugin>
        <artifactId>maven-compiler-plugin</artifactId>
        <version>3.13.0</version>
      </plugin>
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
    </plugins>
  </build>
</project>
```

</details>

Run through `process-classes` so the plugin rewrites the entities before `main` starts.

```bash
mvn process-classes exec:java \
  -Dexec.mainClass=examples.Retries
```

For the Java agent and IntelliJ plugin, see [Adding Prime Mover to a build]({{ site.baseurl }}{% post_url 2026-12-29-adding-prime-mover-to-a-build %}).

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
<script src="{{ '/assets/trace.js' | relative_url }}"></script>
