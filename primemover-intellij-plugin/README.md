# Prime Mover IntelliJ Plugin

Seamless bytecode transformation for the [Prime Mover](https://github.com/Hellblazer/Prime-Mover) discrete event simulation framework.

## Features

- **Automatic Post-Compile Transformation**: Classes annotated with `@Entity` are automatically transformed after Java compilation
- **Auto-Detection**: Automatically detects Prime Mover projects by their libraries, and by scanning `pom.xml` or `build.gradle`
- **Run Configuration Enhancement**: Automatically adds `-javaagent:sim-agent.jar` to Java run configurations
- **Incremental Compilation Support**: Only transforms modified classes for faster builds
- **Works Next to the Maven Plugin**: Classes that one of them has transformed are left alone by the other

## Requirements

- IntelliJ IDEA 2025.3 or later
- Java 25 or later (uses ClassFile API for bytecode transformation)
- Prime Mover framework in project dependencies

## Installation

### From JetBrains Marketplace

1. Open IntelliJ IDEA
2. Go to **Settings** > **Plugins** > **Marketplace**
3. Search for "Prime Mover"
4. Click **Install**

### Manual Installation

1. Download the plugin `.zip` from [GitHub Releases](https://github.com/Hellblazer/Prime-Mover/releases) or build from source (see below)
2. Go to **Settings** > **Plugins** > **⚙️** > **Install Plugin from Disk...**
3. Select the `.zip` file from `plugin/build/distributions/` (if built from source) or the downloaded file

## Usage

### Basic Setup

1. Add Prime Mover dependencies to your project:

**Maven:**
```xml
<dependency>
    <groupId>com.hellblazer.primeMover</groupId>
    <artifactId>api</artifactId>
    <version>1.3.0</version>  <!-- Use latest released version -->
</dependency>
<dependency>
    <groupId>com.hellblazer.primeMover</groupId>
    <artifactId>runtime</artifactId>
    <version>1.3.0</version>  <!-- Use latest released version -->
</dependency>
```

**Gradle:**
```groovy
implementation 'com.hellblazer.primeMover:api:1.3.0'  // Use latest released version
implementation 'com.hellblazer.primeMover:runtime:1.3.0'  // Use latest released version
```

2. The plugin automatically detects Prime Mover and transforms `@Entity` classes on build

### Configuration

Access settings via **Settings** > **Build, Execution, Deployment** > **Prime Mover**:

| Setting | Description | Default |
|---------|-------------|---------|
| Enable transformation | Enable/disable bytecode transformation. Rebuild the project after a change | ✓ |
| Show notifications | Show notifications on project open | ✓ |
| Auto-add agent | Automatically add `-javaagent` to run configurations | ✓ |

### How It Works

1. **Detection**: On project open, the plugin looks for Prime Mover among the libraries, and in the `pom.xml` or `build.gradle` of the project and its modules
2. **Transformation**: After Java compilation, `@Entity` classes are transformed using the ClassFile API
3. **Run Enhancement**: When running Java applications, `-javaagent:sim-agent.jar` is automatically added

### Transformation Details

The plugin transforms `@Entity` classes to:
- Rewrite `Kronos` static method calls to `Kairos` thread-local calls
- Convert method invocations into scheduled events
- Add continuation support for `@Blocking` methods
- Mark classes with `@Transformed` to prevent double transformation

### sim-agent Runtime

The `sim-agent.jar` provides runtime transformation for scenarios where build-time transformation hasn't been applied:

- **Hot-reload**: Classes compiled outside IDE
- **Fallback**: JPS transformation failures
- **Debugging**: Runtime transformation with source mapping
- **Hybrid builds**: Mix of Maven and IDE compilation

To use sim-agent, add it to your dependencies:

```xml
<dependency>
    <groupId>com.hellblazer.primeMover</groupId>
    <artifactId>sim-agent</artifactId>
    <version>1.3.0</version>  <!-- Use latest released version -->
    <scope>runtime</scope>
</dependency>
```

## Multiple Transformation Tools

You can safely use multiple transformation tools together (Maven plugin, IntelliJ JPS plugin, sim-agent). The `@Transformed` annotation prevents double transformation:

1. When any tool transforms an `@Entity` class, it adds the `@Transformed` annotation
2. All transformation tools check for `@Transformed` and skip classes that have it
3. For non-entity classes (just Kronos→Kairos remapping), the remapping is idempotent

**Common configurations:**

1. **IDE + Maven**: Maven transforms for CI/CD, IDE transforms during development - whichever runs first marks the class, the other skips it
2. **IDE + sim-agent**: JPS transforms at compile time, sim-agent provides fallback for dynamically loaded classes
3. **Maven + sim-agent**: Maven transforms at build time, sim-agent handles any classes missed or loaded dynamically

## Troubleshooting

### Classes not being transformed

1. Check that `@Entity` annotation is from `com.hellblazer.primeMover.annotations`
2. Verify Prime Mover dependencies are in the classpath
3. Check **Settings** > **Prime Mover** > "Enable transformation" is checked
4. Rebuild the project (**Build** > **Rebuild Project**)

### Verifying transformation occurred

1. Look for `@Transformed` annotation on compiled classes (use `javap -v`)
2. Check build output for "Prime Mover: X classes transformed" messages
3. Transformed classes will have `__invoke()` and `__signatureFor()` methods

### sim-agent not found

1. Ensure `sim-agent` is in your project dependencies
2. Check Maven/Gradle sync completed successfully

## Building from Source

```bash
# Clone the repository
git clone https://github.com/Hellblazer/Prime-Mover.git
cd Prime-Mover/primemover-intellij-plugin

# Install the Prime Mover modules that the plugin uses
(cd .. && ./mvnw install -DskipTests)

# Build the plugin, and check that an IDE can load it
./gradlew :plugin:buildPlugin :plugin:checkDistribution

# Run the tests (the standard `test` tasks are disabled)
./gradlew :jps-plugin:unitTest :plugin:unitTest

# Plugin ZIP will be in plugin/build/distributions/
```

## Architecture

The plugin consists of two modules:

- **plugin**: Main IDE plugin with settings, detection, and run configuration. The IDE loads it, so it is compiled for the IDE's own Java, 21
- **jps-plugin**: JPS builder for post-compile transformation. It runs in the build process, on the project's JDK, and needs Java 25

### Key Components

| Component | Purpose |
|-----------|---------|
| `PrimeMoverBuilderService` | Registers JPS builder |
| `PrimeMoverClassInstrumenter` | ModuleLevelBuilder for transformation |
| `PrimeMoverProjectDetector` | Detects Prime Mover in libraries and build files |
| `PrimeMoverSettings` | Project-level settings persistence |
| `PrimeMoverJavaProgramPatcher` | Auto-adds -javaagent to run configs |
| `SimAgentDetector` | Finds sim-agent.jar in dependencies |

## License

This project is licensed under the GNU Affero General Public License v3.0 (AGPL-3.0).

See [LICENSE](../LICENSE) for the full license text.

### AGPL Compliance

- Source code must be made available to users who interact with the software
- Modifications must be released under AGPL-3.0
- The Prime Mover framework itself is also AGPL-3.0 licensed

## Contributing

Contributions are welcome! Please:

1. Fork the repository
2. Create a feature branch
3. Make your changes
4. Run tests: `./gradlew :jps-plugin:unitTest :plugin:unitTest`
5. Submit a pull request

## Support

- **Issues**: [GitHub Issues](https://github.com/Hellblazer/Prime-Mover/issues)
- **Documentation**: [Prime Mover Wiki](https://github.com/Hellblazer/Prime-Mover/wiki)
