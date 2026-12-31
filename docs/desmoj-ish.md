---
title: The desmoj-ish add-on
summary: Optional. Resources, buffers, distributions and statistics, after DESMO-J.
permalink: /desmoj-ish/
nav: 3
nav_title: Add-on
---
[DESMO-J](https://desmoj.sourceforge.net) is a free framework for discrete event simulation in Java, from the Department of Computer Science at the University of Hamburg. The name stands for "Discrete-Event Simulation and MOdelling in Java". Its core dates from 1999. It follows the original DESMO, written in Modula-2 in 1989, which was inspired by DEMOS, a Simula package by Graham Birtwistle.

A DESMO-J model is written as processes, or as entities and events, by extending its classes. It comes with queues, distributions, statistics, experiments and reports. There are extensions for production systems, container terminals and animation. It has a [tutorial](https://desmoj.sourceforge.net/tutorial/index.html), and is under the Apache License 2.0.

`desmoj-ish` takes the ideas, not the API. The model is made of ordinary Prime Mover entities, so a DESMO-J model has to be rewritten to run here. It covers less: the [README]({{ site.source_url }}/desmoj-ish/README.md#not-provided) lists what is missing. It is a separate project, not part of DESMO-J.

## Using it

The artifact is `desmoj-ish`, with the same group and version as `runtime`.

| To wait for | Use |
|---|---|
| One of several units, such as tellers | [`Resource`](#resource) |
| An item, or room for one | [`Bin`](#bin) |
| A quantity, such as litres | [`Stock`](#stock) |
| A signal | [`SimSignal`](#simsignal) |
| A signal with a value | [`SimCondition`](#simcondition) |
| A condition to become true | [`ConditionQueue`](#conditionqueue) |

<div class="annotated" markdown="1">

Create them inside the model, since they belong to the current controller. Calls that wait also have a form with a time limit.

The examples are in the [demo module]({{ site.source_url }}/demo/src/main/java/examples). Output lines begin with the simulated time.
{:.note}

</div>

## Resource

`acquire` waits for a unit. Closing the token releases it.

<!-- from examples/Waits.java -->
```java
public void visit(long service) {
    var arrival = Kronos.currentTime();
    try (var token = counter.acquire()) {
        waits.add(Kronos.currentTime() - arrival);
        Kronos.blockingSleep(service);
    }
}
```

Served in order of arrival, or by priority with `acquire(count, priority)`. Acquire all units that are needed in one call. Otherwise entities can deadlock.

## Bin

A buffer of items. `take` waits while it is empty, and `put` while it is full.

<!-- from examples/Bakery.java -->
```java
public void bake() {
    for (var loaf : new String[] { "rye", "wheat", "spelt", "oat" }) {
        Kronos.blockingSleep(5);
        shelf.put(loaf);
        System.out.printf("%3d  %s is on the shelf%n", Kronos.currentTime(), loaf);
    }
}
```

<!-- from examples/Bakery.java -->
```java
public void sell() {
    Kronos.blockingSleep(7);
    while (true) {
        var loaf = shelf.poll(30);
        if (loaf == null) {
            System.out.printf("%3d  closed%n", Kronos.currentTime());
            return;
        }
        System.out.printf("%3d  %s is sold%n", Kronos.currentTime(), loaf);
        Kronos.blockingSleep(20);
    }
}
```

<!-- from examples/Bakery.java -->
```java
var shelf = new Bin<String>("shelf", 2);
new Baker(shelf).bake();
new Shopkeeper(shelf).sell();
```

<!-- output of examples.Bakery -->
```text
  5  rye is on the shelf
  7  rye is sold
 10  wheat is on the shelf
 15  spelt is on the shelf
 27  oat is on the shelf
 27  wheat is sold
 47  spelt is sold
 67  oat is sold
117  closed
```

The oat loaf is ready at 20 and waits for room until 27. The capacity is optional.

## Stock

A quantity with a maximum. `withdraw` waits until there is enough, and `deposit` until there is room.

<!-- from examples/FuelStation.java -->
```java
public void refuel(int litres) {
    tank.withdraw(litres);
    System.out.printf("%3d  %s has %d litres, %d left%n", Kronos.currentTime(), name, litres, tank.level());
}
```

<!-- from examples/FuelStation.java -->
```java
var tank = new Stock("tank", 600, 100);
new Vehicle("lorry", tank).refuel(300);
new Vehicle("car", tank).refuel(40);
new Tanker(tank).deliver();
```

<!-- output of examples.FuelStation -->
```text
  0  car has 40 litres, 60 left
 60  lorry has 300 litres, 260 left
 60  tanker is empty
```

The tanker brings 500 litres at 60. A small request can go ahead of a large one that has to wait. In a `Resource` it cannot.

## SimSignal

`await` waits for a signal. `signal` wakes the first in the queue, and `signalAll` everyone.

<!-- from examples/Crossing.java -->
```java
public void cross(int arrival, int patience) {
    Kronos.blockingSleep(arrival);
    var isGreen = green.await(patience);
    System.out.printf("%3d  %s %s%n", Kronos.currentTime(), name, isGreen ? "crosses" : "walks on");
}
```

<!-- from examples/Crossing.java -->
```java
var green = new SimSignal();
new Pedestrian("Ada", green).cross(0, 30);
new Pedestrian("Ben", green).cross(20, 60);
new Pedestrian("Cleo", green).cross(32, 60);
new Light(green).change();
```

The light calls `green.signalAll()` at 45:

<!-- output of examples.Crossing -->
```text
 30  Ada walks on
 45  Ben crosses
 45  Cleo crosses
```

If nobody waits, a `signal` is kept for the next to come. A `signalAll` is not.

## SimCondition

A signal with a value.

<!-- from examples/Laboratory.java -->
```java
public void treat() {
    var glucose = result.await();
    System.out.printf("%3d  glucose is %.1f%n", Kronos.currentTime(), glucose);
}
```

<!-- from examples/Laboratory.java -->
```java
public void test() {
    Kronos.blockingSleep(25);
    result.signal(5.4);
}
```

<!-- output of examples.Laboratory -->
```text
 25  glucose is 5.4
```

`await(timeout)` returns null when the time runs out.

## ConditionQueue

Waits until a condition holds. A sketch:

<!-- sketch -->
```java
harbour.waitUntil(() -> tide.isHigh() && tugs > 0);
tugs--;

// Wherever the tide or the tugs change
tugs++;
harbour.changed();
```

Call `changed()` after every change that can make a condition true.

## Histogram

Counts values in cells. Here, the waits at a counter with a customer every 100 seconds and 80 seconds of service, on average:

<!-- from examples/Waits.java -->
```java
Experiment.newBuilder().seed(42).warmUp(100_000).until(5_100_000).build().run(run -> {
    var counter = new Resource("counter", 1);
    var waits = run.observe(new Histogram("waits", 0, 1200, 24));
    observed[0] = waits;
    new Entrance(counter, waits, new Exponential(100, run.seed("arrivals")),
                 new Exponential(80, run.seed("service"))).open();
});
```

<!-- output of examples.Waits -->
```text
49812 customers
mean     320 s
median   182 s
95%     1120 s
```

{% assign most = site.data.waits[0].customers | times: 1.0 %}
<figure>
<div class="bars" role="img" aria-label="Customers by how long they waited. 30% waited less than 50 seconds. The numbers fall steadily from there, with 4% beyond 20 minutes.">
{%- for cell in site.data.waits %}<i style="height:{{ cell.customers | times: 100.0 | divided_by: most | round: 1 }}%" title="{{ cell.customers }} customers, from {{ cell.from }} s"></i>{% endfor -%}
</div>
<div class="scale"><span>0 s</span><span>10 min</span><span>20 min or more</span></div>
<figcaption>Customers by wait, in steps of 50 seconds</figcaption>
</figure>

The arguments are a name, the range, and the number of cells. `quantile` is accurate to within a cell. `observe` includes it in the report and resets it after the warm-up.

## More

Distributions, experiments and order of service are in the [README]({{ site.source_url }}/desmoj-ish/README.md). [`bank.Bank`]({{ site.source_url }}/demo/src/main/java/bank/Bank.java) is a larger example.
