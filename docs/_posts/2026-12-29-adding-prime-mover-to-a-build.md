---
title: Adding Prime Mover to a build
summary: The Maven plugin, the agent and the IntelliJ plugin.
---
<div class="annotated" markdown="1">

Entity classes have to be rewritten after `javac`, so that their method calls post events. There are three ways to do it.

They can be combined. A rewritten class is marked `@Transformed`, and the others leave it alone.
{:.note}

</div>

| | Rewrites | Use for |
|---|---|---|
| Maven plugin | Class files, in the build | Builds and tests |
| Java agent | Classes as they are loaded | Experiments, and builds without Maven |
| IntelliJ plugin | Class files, when the IDE compiles them | Work in the IDE |

## Maven

```xml
<dependencies>
  <dependency>
    <groupId>com.hellblazer.primeMover</groupId>
    <artifactId>runtime</artifactId>
    <version>{{ site.version_described }}</version>
  </dependency>
</dependencies>

<build>
  <plugins>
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
```

{% unless site.unreleased %}The artifacts are in GitHub Packages, which needs a repository entry and a token: see the [README]({{ site.source_url }}/README.md#1-add-dependencies).

{% endunless %}`transform` is for main classes and `transform-test` for test classes. Leave out `<phase>`, since each goal has its own default. With `process-classes` for both, the test classes are missed, because they are not compiled yet.

`runtime` includes `api`. A library that only defines entities can compile against `api` alone.

## The agent

```bash
java -javaagent:sim-agent-{{ site.version_described }}.jar -cp target/classes:runtime.jar my.Model
```

## IntelliJ

Needs IntelliJ 2025.3 or later. To install it, see its [README]({{ site.source_url }}/primemover-intellij-plugin/README.md).

## Checking

A rewritten entity has an `__invoke` method:

```bash
javap -p -cp target/classes my.Train | grep __invoke
```

An entity that was not rewritten still loads, but its methods run directly and post nothing. If it calls `Kronos`, it fails:

```text
java.lang.UnsupportedOperationException: This event should have been rewritten to call the simulation API
```

Usual causes: `@Entity` imported from a persistence library, or a Maven run that stopped before `process-classes`.
