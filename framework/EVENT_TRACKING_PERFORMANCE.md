# Event Tracking Performance

A controller can record three kinds of information about its events. This is what they cost.

| Feature | Setter | Default | Allocated per event | Throughput |
|---------|--------|---------|---------------------|------------|
| Spectrum: a count per event signature | `setTrackSpectrum` | on in `SimulationController`, off in `RealTimeController` | +17 bytes | no measurable difference |
| Sources: which event raised this one | `setTrackEventSources` | off | +32 bytes | no measurable difference |
| Debug: the line of code that raised the event | `setDebugEvents` | off | +1.3 KB, nearly all garbage at once | 10% to 20% lower |

The events measured do almost nothing, so in a simulation whose events do real work the share is smaller. Debug mode walks
the stack for every event raised.

## Measurements

`TrackingOverheadBenchmark`, 2026-12-29, JDK 25 on a four core 2.8 GHz Xeon virtual machine, 2 forks of 2 warmup and 3
measurement iterations of 1 second. Throughput varied by 10% to 30% between iterations; allocation by less than 1%.

| Spectrum | Sources | Debug | Events/s | Bytes/event | Blocking events/s | Bytes/blocking event |
|----------|---------|-------|----------|-------------|-------------------|----------------------|
| off | off | off | 32,500 ± 6,600 | 713 | 16,400 ± 3,500 | 993 |
| on | off | off | 31,300 ± 4,900 | 730 | 16,800 ± 2,400 | 1,009 |
| on | on | off | 30,300 ± 3,000 | 762 | 17,200 ± 3,200 | 1,041 |
| on | off | on | 27,900 ± 6,100 | 2,044 | 13,900 ± 4,500 | 2,326 |

To measure on your machine:

```bash
./mvnw clean install -DskipTests
java -jar benchmarks/target/benchmarks.jar TrackingOverheadBenchmark -prof gc
```

`gc.alloc.rate.norm` is the number of bytes allocated per event.

## Which to use

- **Spectrum**: leave it on. The map has one entry per event signature, however many events there are.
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
