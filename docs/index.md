---
layout: default
permalink: /
---
<main id="main">
<section class="band hero" aria-label="Example">
<div class="say">
<h1>Discrete event simulation for Java</h1>
<p>A method call is an event. The clock goes from one event to the next.</p>
</div>
<svg id="line" role="img" aria-label="Five trains between Harbour and Summit, drawn as distance over time. The express overtakes the first local train while that waits at Junction."></svg>
<div class="step">
<button id="back" type="button">Back</button>
<button id="next" type="button">Next event</button>
<output id="said" for="back next"></output>
</div>
</section>

<section class="band how" markdown="1">
<h2>A model</h2>
<div markdown="1">

<!-- from examples/Railway.java -->
```java
@Entity
public static class Train {
    private final String    name;
    private final List<Leg> route;

    public Train(String name, List<Leg> route) {
        this.name = name;
        this.route = route;
    }

    public void run(Station from, int departure) {
        Kronos.blockingSleep(departure);
        from.departed(name);
        for (var leg : route) {
            Kronos.blockingSleep(leg.minutes());
            leg.to().arrived(name);
            if (leg.stop() > 0) {
                Kronos.blockingSleep(leg.stop());
                leg.to().departed(name);
            }
        }
    }
}
```

</div>
<dl>
<dt><code>@Entity</code> makes the public methods events</dt>
<dd>The stations are entities too, so <code>arrived</code> is an event.</dd>
<dt><code>blockingSleep</code> takes simulated time</dt>
<dd>Other events run in the meantime.</dd>
<dt>One event runs at a time</dt>
<dd>Those at the same time run in the order they were posted. The same seeds give the same run.</dd>
</dl>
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
<script type="application/json" id="events">{{ site.data.trains | jsonify }}</script>
<script src="{{ '/assets/line.js' | relative_url }}"></script>
