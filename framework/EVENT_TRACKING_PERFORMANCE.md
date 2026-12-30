# Event Tracking Performance

A controller can record three kinds of information about its events. This is what they cost.

| Feature | Setter | Default | Allocated per event | Throughput |
|---------|--------|---------|---------------------|------------|
| Spectrum: a count per event signature | `setTrackSpectrum` | on in `SimulationController`, off in `RealTimeController` | +24 bytes | about 25% lower, or 0.05 µs per event |
| Sources: which event raised this one | `setTrackEventSources` | off | +32 bytes | no measurable difference |
| Debug: the line of code that raised the event | `setDebugEvents` | off | +1.5 KB, nearly all garbage at once | about 90% lower, or 2 µs per event |

The events measured do almost nothing, so in a simulation whose events do real work the share is smaller. If an event
takes 10 µs, debug mode costs about 20% and the spectrum less than 1%. Debug mode walks the stack for every event raised.

## Measurements

`TrackingOverheadBenchmark`, 2026-12-30, JDK 25 on a four core 2.8 GHz Xeon virtual machine, 1 fork of 4 warmup and 5
measurement iterations of 1 second. Throughput varied much between iterations, most for blocking events; allocation by
3% at most.

| Spectrum | Sources | Debug | Events/s | Bytes/event | Blocking events/s | Bytes/blocking event |
|----------|---------|-------|----------|-------------|-------------------|----------------------|
| off | off | off | 5,130,000 ± 1,700,000 | 97 | 289,000 ± 179,000 | 336 |
| on | off | off | 3,980,000 ± 1,860,000 | 121 | 288,000 ± 195,000 | 360 |
| on | on | off | 3,630,000 ± 620,000 | 153 | 212,000 ± 13,000 | 393 |
| on | off | on | 411,000 ± 170,000 | 1,611 | 83,600 ± 21,300 | 1,844 |

To measure on your machine:

```bash
./mvnw clean install -DskipTests
java -jar benchmarks/target/benchmarks.jar TrackingOverheadBenchmark -prof gc
```

`gc.alloc.rate.norm` is the number of bytes allocated per event.

## Which to use

- **Spectrum**: leave it on, unless the simulation has very many events that do next to nothing. The map has one entry per event signature, however many events there are.
- **Sources**: turn it on to debug. It does not keep processed events in memory, so long simulations are safe.
- **Debug**: turn it on to find where an event is raised.

```java
var controller = SimulationBuilder.builder()
                                  .trackSpectrum(true)
                                  .trackEventSources(false)
                                  .debugEvents(false)
                                  .build();
```

Each can be changed while the simulation runs. It then applies to the events raised or processed from that point on.

## Gaps in event traces

An event holds its source by a `WeakReference`. Once a processed event has been garbage collected, `getSource()` of the
events it raised answers `null`, and `printTrace()` ends there. For a complete record of a long simulation, add an
`EventTrail` with `addEventListener`, or keep your own references to the events that matter.
