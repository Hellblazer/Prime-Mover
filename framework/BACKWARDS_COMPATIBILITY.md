# Backwards Compatibility Policy

This document defines Prime-Mover's commitment to API stability and backwards compatibility.

## Semantic Versioning

Prime-Mover follows [Semantic Versioning 2.0.0](https://semver.org/) (MAJOR.MINOR.PATCH):

- **MAJOR version** increments indicate breaking API changes
  - Requires minimum 6-month deprecation notice
  - Migration guide provided
  - Rare occurrences, planned well in advance

- **MINOR version** increments add functionality in a backwards-compatible manner
  - New features and capabilities
  - Deprecations may be introduced
  - No breaking changes to existing code

- **PATCH version** increments are backwards-compatible bug fixes
  - Internal improvements
  - Performance enhancements
  - Security fixes

## API Stability Tiers

Prime-Mover classifies its APIs into stability tiers with different guarantees:

### Tier 1: Public API (Stable)

**Scope**: Classes and methods intended for simulation application code.

**Components**:
- `Kronos` static API (api module)
- `Controller` interface (api module)
- `Event` interface (api module)
- `@Entity`, `@Blocking`, `@Event`, `@NonEvent` annotations (api module)

**Guarantees**:
- Backwards compatible across all MINOR versions within a MAJOR version
- Minimum 2-release deprecation period before removal
- Deprecation warnings in javadoc and compilation output
- Migration path documented in release notes

**Example**:
```java
// This code written against v1.0.5 will work unchanged in v1.0.6
@Entity
public class SimulationEntity {
    public void process() {
        Kronos.sleep(1000);
    }
}
```

### Tier 2: Simulation SPI (Stable)

**Scope**: Interfaces and classes used by bytecode transformation and entity lifecycle.

**Components**:
- `EntityReference` interface (api module)
- `@Transformed` annotation (api module)
- Transformed class contract (method ordinals, `__invoke`, `__signatureFor`)

**Guarantees**:
- Method ordinal numbers are deterministic and stable
- `EntityReference` interface contract maintained across MINOR versions
- Transformed bytecode format remains compatible
- Generated code structure backwards compatible

**Stability Details**:
- Ordinals number the events of a class from zero, in the order of their names and descriptors
- Adding or removing an event renumbers those after it, so ordinals are only stable for the same set of events
- `__invoke(int ordinal, Object[] args)` signature stable
- `__signatureFor(int ordinal)` signature stable
- An entity that extends another entity numbers its events after its superclass's (since 1.1.0). Superclasses transformed by earlier versions have to be transformed again

### Tier 3: Extension SPI (Stable)

**Scope**: Interfaces for extending simulation runtime with blocking primitives.

**Components**:
- `Devi.post(EventImpl)` (runtime module)
- `Devi.swapCaller(EventImpl)` (runtime module)
- `EventImpl.getContinuation()` (runtime module)
- `EventImpl.setTime(long)` (runtime module)
- `Continuation.setReturnValue(Object)` (runtime module)

**Guarantees**:
- Source and binary compatible across all MINOR versions within a MAJOR version
- Deprecated before they are removed

[SPI_STABILITY_CONTRACT.md](SPI_STABILITY_CONTRACT.md) has the details, and the supporting methods.

### Tier 4: Internal API (Unstable)

**Scope**: Implementation details not intended for external use.

**Components**:
- `Devi` protected methods (runtime module)
- `EventImpl` package-private methods (runtime module)
- `SimulationController` internal state (runtime module)
- Transformation internals (transform module)

**Guarantees**:
- **No stability guarantees**
- May change in any release (MAJOR, MINOR, or PATCH)
- Changes documented in release notes for debugging purposes
- Use at your own risk

## Bytecode Compatibility

### Transformation Contract

The bytecode transformation process maintains these guarantees:

1. **Transformed Class Format**: Stable across MINOR versions
   - `@Transformed` annotation applied consistently
   - `EntityReference` interface implemented
   - `__invoke` and `__signatureFor` methods present

2. **Method Ordinal Stability**: Deterministic computation
   - Based on the order of the events by name and descriptor
   - Adding or removing an event renumbers those after it

3. **Event Method Rewriting**: Stable pattern
   - `Kronos.*` calls rewritten to `Kairos.*` calls
   - Controller thread-local access pattern unchanged
   - Blocking event continuation mechanism stable

### Build Tool Compatibility

- **Maven Plugin**: Follows project versioning, compatible within MAJOR version
- **IntelliJ IDEA Plugin**: Requires IntelliJ 2025.3+ for JPS integration
- **Java Agent**: Runtime transformation compatible with build-time transformation

## Migration Paths

### v1.0.5 → v1.0.6

**Status**: Fully backwards compatible, no code changes required.

**Changes**:
- Internal refactoring of blocking primitives to desmoj-ish module
- Visibility changes to Extension SPI (Tier 3), which was experimental then
- No changes to Public API (Tier 1) or Simulation SPI (Tier 2)

**Action Required**: None. Recompile and redeploy.

### v1.0.6 → v1.1.0

**Status**: Some changes in behavior. Rebuild simulations, and the libraries that contain their entity superclasses.

**Changes**: see [COMPATIBILITY.md](../COMPATIBILITY.md#version-history). The `desmoj-ish` module has a new API: see [its table of changes](../desmoj-ish/README.md#changes-in-110).

### v1.1.0 → v1.2.0

**Status**: Some changes in behavior, because events share threads. Entities built with v1.1.0 need no rebuild. Compile controller subclasses again.

**Changes**: see the [release notes](../release-notes/1.2.0.md) and [COMPATIBILITY.md](../COMPATIBILITY.md#version-history).

### v1.2.0 → v1.3.0

**Status**: Compatible, except that a running `SimulationController` refuses clock changes from other threads. Entities built with v1.1.0 or v1.2.0 need no rebuild.

**Changes**: see the [release notes](../release-notes/1.3.0.md) and [COMPATIBILITY.md](../COMPATIBILITY.md#version-history).

## Platform Requirements

### Java Version Requirements

- **Runtime and build**: Java 25 or later. All modules are compiled for Java 25

**Compatibility Notes**:
- Virtual Threads are core to event continuation mechanism
- ClassFile API eliminates ASM dependency (Java 25+ required for transformation)
- No backport to Java 17 or earlier planned (fundamental Loom dependency)

### IntelliJ IDEA Requirements

- **Minimum Version**: IntelliJ IDEA 2025.3
- **Reason**: JPS (IntelliJ build system) integration for bytecode transformation
- **Alternative**: Use Maven plugin for transformation outside IntelliJ

## Testing and Validation

### Compatibility Testing

The Prime-Mover CI pipeline builds and tests with Java 25.

### Release Validation Checklist

Before each release:
- [ ] All Tier 1 (Public API) tests pass on Java 25
- [ ] Method ordinal stability verified across releases
- [ ] Transformed bytecode decompiles cleanly
- [ ] Maven plugin transformation matches agent transformation
- [ ] IntelliJ plugin integration tests pass
- [ ] Demo and desmoj-ish modules run without modification

## Support Window

### Active Support

- **Current Version** (v1.3.0): Full support including bug fixes, security patches, and feature development
- **Previous Version** (v1.2.0): Critical bug fixes and security patches only
- **Older Versions**: Community support only (GitHub issues, Stack Overflow)

### Long-Term Support (LTS)

Currently under evaluation. Potential LTS versions will be announced with:
- Extended support window (24+ months)
- Backported security fixes
- Enterprise support options

## Deprecation Process

When deprecating APIs:

1. **Announcement**: Minimum 2 MINOR releases before removal
2. **Deprecation Markers**: `@Deprecated` annotation with javadoc explaining alternative
3. **Migration Guide**: Published in release notes and project wiki
4. **Compatibility Period**: Deprecated API remains functional during deprecation window
5. **Removal**: Only in next MAJOR version

**Example Deprecation Notice**:
```java
/**
 * @deprecated Use {@link #newMethod(long)} instead.
 * Scheduled for removal in v2.0.0.
 */
@Deprecated(since = "1.1.0", forRemoval = true)
public static void oldMethod(long duration) {
    // Legacy implementation
}
```

## Known Limitations

### ClassFile API Dependency

- **Constraint**: Java 25+ required for bytecode transformation
- **Impact**: Build environment must use Java 25+
- **Workaround**: None planned (fundamental design choice to eliminate ASM dependency)

### Virtual Threads Requirement

- **Constraint**: Java 25+ required for runtime execution
- **Impact**: Cannot run simulations on Java 17 or earlier
- **Workaround**: None planned (Virtual Threads core to continuation mechanism)

### IntelliJ Plugin JPS Integration

- **Constraint**: IntelliJ IDEA 2025.3+ required for IDE-integrated transformation
- **Impact**: Older IntelliJ versions must use Maven plugin
- **Workaround**: Use Maven CLI for transformation, then refresh IntelliJ project

## Contact and Feedback

For backwards compatibility questions or concerns:
- GitHub Issues: [Prime-Mover Issues](https://github.com/Hellblazer/Prime-Mover/issues)
- Discussions: [Prime-Mover Discussions](https://github.com/Hellblazer/Prime-Mover/discussions)
- Security: Report [privately on GitHub](https://github.com/Hellblazer/Prime-Mover/security/advisories/new)

## References

- [Semantic Versioning 2.0.0](https://semver.org/) - Versioning specification
- [Java Platform Evolution](https://openjdk.org/jeps/0) - JDK enhancement proposals
