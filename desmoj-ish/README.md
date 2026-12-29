# Prime Mover DESMOJ-ish Module

The parts that most simulation models need: resources and queues that entities wait for, random distributions, statistics, and a runner for experiments. The ideas are those of [DESMO-J](http://desmoj.sourceforge.net/), but not the API: a model consists of ordinary Prime Mover entities.

**Artifact**: `com.hellblazer.primeMover:desmoj-ish`

## Example

How long do customers wait at a single server?

```java
@Entity
public class Customer {
    private final Resource server;
    private final long     service;

    public Customer(Resource server, long service) {
        this.server = server;
        this.service = service;
    }

    public void visit() {
        try (var token = server.acquire()) {
            Kronos.blockingSleep(service);
        }
    }
}

@Entity
public class Entrance {
    private final Resource               server;
    private final ContinuousDistribution between;
    private final ContinuousDistribution service;

    public Entrance(Resource server, ContinuousDistribution between, ContinuousDistribution service) {
        this.server = server;
        this.between = between;
        this.service = service;
    }

    public void open() {
        while (true) {
            Kronos.blockingSleep(between.sampleDuration());
            new Customer(server, service.sampleDuration()).visit();
        }
    }
}

var result = Experiment.newBuilder()
                       .name("one server")
                       .seed(42)
                       .warmUp(100_000)
                       .until(1_100_000)
                       .replications(10)
                       .build()
                       .run(run -> {
                           var server = run.observe(new Resource("server", 1));
                           new Entrance(server, new Exponential(1000, run.seed("arrivals")),
                                        new Exponential(800, run.seed("service"))).open();
                       });
System.out.println(result.toText());
var wait = result.across("server", "averageWait");
System.out.println(wait.mean() + " ± " + wait.halfWidth(0.95));
```

Entities have to be transformed, by the Maven plugin or the agent, as for any Prime Mover model. The classes of this module are already transformed.

A larger example, with customers who lose patience, is `bank.Bank` in the [demo module](../demo/README.md).

## Waiting (`com.hellblazer.primeMover.desmoj`)

| Class | What entities wait for |
|-------|------------------------|
| `Resource` | A number of identical units, which they use and release again |
| `Bin<T>` | An item to take, or room to put one if the bin has a capacity |
| `Stock` | A quantity to withdraw, or room to deposit one |
| `SimSignal` | A signal from another entity |
| `SimCondition<T>` | A signal that carries a value |
| `ConditionQueue` | Something to become true of the model |

`ProcessQueue<E>` is a plain queue with statistics. Nothing in it blocks.

- **Create them inside the model.** Each belongs to the controller of the thread that creates it, which is the current one in an event, in the model of an `Experiment`, or after `Kairos.setController(controller)`.
- **Time limits.** Each blocking call has a form with a time limit, which returns null or false if the time runs out: `tryAcquire(count, timeout)`, `poll(timeout)`, `offer(item, timeout)`, `tryWithdraw(quantity, timeout)`, `tryDeposit(quantity, timeout)`, `await(timeout)` and `waitUntil(condition, timeout)`. A `SimCondition` that is signalled with null cannot be told from one that timed out.
- **Without waiting.** `tryAcquire(count)`, `poll()`, `offer(item)`, `tryWithdraw(quantity)` and `tryDeposit(quantity)` do not block. They and the queries, such as `available()` and `size()`, are plain calls and not events.

### Order of service

- `Resource` serves by priority, the highest first, and in order of arrival within a priority. While a request waits, those behind it wait too, even if there is enough for them. So an entity that holds units and asks for more can wait for a request that needs the units it holds: acquire all that is needed in one call.
- `Bin`, `SimSignal` and `SimCondition` serve in order of arrival.
- `Stock` and `ConditionQueue` go through the waiting entities in order of arrival, but pass over those that cannot be served yet.

### Waiting for a condition

```java
// The one who waits
harbour.waitUntil(() -> tide.isHigh() && tugs > 0);
tugs--;

// Whoever changes what a condition depends on
tugs++;
harbour.changed();
```

Nothing notices a change by itself. Call `changed()` after each change that can make a condition true.

## Distributions (`com.hellblazer.primeMover.desmoj.random`)

- Continuous: `Constant`, `Uniform`, `Exponential`, `Normal`, `LogNormal`, `Triangular`, `Gamma`, `Erlang`, `Weibull`, and `Empirical`, which follows measured values
- Discrete: `UniformInteger`, `Poisson`, `Geometric`, `Bernoulli`, and `Choice`, which picks among any values by weight

Each has a constructor that takes a seed as its last argument, except `Constant`. Without one the seed is random, and `seed()` tells which it was.

A `ContinuousDistribution` gives a time to sleep with `sampleDuration()`, which rounds to a whole number, or `sampleDuration(scale)`, which multiplies first. As a time cannot be negative, a negative sample is refused with an exception. Changing it to 0 would shift the mean unnoticed. For a distribution such as `Normal`, use `truncated(min, max)` to draw again until the value is in the range.

## Statistics (`com.hellblazer.primeMover.desmoj.stats`)

- `Tally`: count, mean, standard deviation, minimum and maximum of single observations, such as how long customers stayed. `halfWidth(level)` gives the confidence interval of the mean if the observations are independent.
- `Histogram`: a tally that also counts the values in cells, and estimates quantiles
- `TimeWeighted`: the average of a value over simulated time, such as the length of a queue

`Resource`, `Bin`, `Stock`, `ConditionQueue` and `ProcessQueue` keep their own. An entity that is served without waiting counts as a wait of 0.

## Experiments

An `Experiment` runs a model a number of times and combines the results.

- **Seeds.** `run.seed("arrivals")` depends only on the seed of the experiment, the name and the replication. Two variants of a model with the same seed and names so get the same arrivals, which makes the difference between them clearer.
- **Warm-up.** At the end of the warm-up the statistics of all observed parts begin again, so that they leave out the time in which the model fills up. What is in use or queued then stays.
- **Replications.** Successive waits in one run depend on each other, so their spread says little about how certain the average is. Replications are independent. `result.across(component, statistic)` is a `Tally` with one observation for each of them, and `toText()` prints each mean with its 95% confidence interval.

`result.toJson()` gives all replications in full. A `Reportable` of your own can be observed too. For a model that is run without an `Experiment`, `SimulationReport.of` makes the same report.

## Not provided

DESMO-J also has these, and this module does not: queues in which processes cooperate as master and slave, interrupting a waiting process, preempting a resource, distributions other than those above, and reports in HTML.

## Changes in 1.1.0

The API is not compatible with 1.0.x.

| Before | Now |
|--------|-----|
| `new Resource.entity(controller, 2)`, and the same for `Bin`, `Stock`, `SimSignal`, `SimCondition` | `new Resource(2)` or `new Resource("tellers", 2)`, with the current controller |
| `new ProcessQueue<>(controller)` | `new ProcessQueue<>("name")` |
| `resource.loan()` and `Loan` | `resource.acquire()`: a `ResourceToken` can be used in try-with-resources |
| `resource.release(count)` | `resource.release(token)` or `token.close()`. Only what was acquired can be released, and only once |
| `waiterCount()`, `hasWaiters()` | `waiting()` |
| `pendingSignalCount()`, `pendingValueCount()` | `pending()` |
| `stock.withdraw(quantity)` returned the quantity | Returns nothing |
| `ResourceStatistics`, `QueueStatistics` | `statistics()` returns a map by name; also `waits()` and `utilization()` |
| Package `dist` | Package `random` |
| `ContinuousDistribution.exponential(10)` and the like | `new Exponential(10)` |
| `sampleDuration()` could return a negative time | It throws instead; see `truncated` |
| `Reporter`, `ReportOutput`, `JsonReportOutput`, `QueueReporter`, `ResourceReporter` | `Reportable.statistics()` and `SimulationReport` |

## Tests

```bash
./mvnw test -pl desmoj-ish -am
```

`ExperimentTest` compares M/M/1, M/M/2 and M/E4/1 queues with queueing theory, and `DistributionTest` compares each distribution with commons-math.

## See also

- [Blocking primitives SPI](../framework/BLOCKING_PRIMITIVES_SPI.md), for writing your own
- [api](../api/README.md), [framework](../framework/README.md)
