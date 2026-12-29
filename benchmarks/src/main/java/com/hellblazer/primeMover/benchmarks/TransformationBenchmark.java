/**
 * Copyright (C) 2025 Hal Hildebrand. All rights reserved.
 *
 * This file is part of the Prime Mover Event Driven Simulation Framework.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General
 * Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any
 * later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied
 * warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU Affero General Public License for more
 * details.
 *
 * You should have received a copy of the GNU Affero General Public License along with this program.  If not, see
 * <http://www.gnu.org/licenses/>.
 */

package com.hellblazer.primeMover.benchmarks;

import com.hellblazer.primeMover.classfile.ClassScanner;
import com.hellblazer.primeMover.classfile.SimulationTransform;
import org.openjdk.jmh.annotations.*;

import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * JMH benchmark for Prime Mover bytecode transformation performance.
 * Measures ClassFile API transformation latency, entity bytecode generation time,
 * and multi-module transformation overhead.
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 2)
@Fork(1)
public class TransformationBenchmark {

    private static final String IMPORTS = """
            package samples;

            import com.hellblazer.primeMover.annotations.Blocking;
            import com.hellblazer.primeMover.annotations.Entity;
            import com.hellblazer.primeMover.api.Kronos;

            """;

    private static final Map<String, String> SAMPLES = Map.of("SimpleEntity", """
            @Entity
            public class SimpleEntity {
                private int counter;

                public void increment() {
                    counter++;
                    Kronos.sleep(1);
                }

                public int getCounter() {
                    return counter;
                }
            }
            """, "ComplexEntity", """
            @Entity
            public class ComplexEntity {
                private int    intValue;
                private double doubleValue;
                private String stringValue;

                public void intMethod(int value) {
                    this.intValue = value;
                    Kronos.sleep(1);
                }

                public void doubleMethod(double value) {
                    this.doubleValue = value;
                    Kronos.sleep(1);
                }

                public void stringMethod(String value) {
                    this.stringValue = value;
                    Kronos.sleep(1);
                }

                @Blocking
                public int blockingMethod(int input) {
                    Kronos.sleep(10);
                    return input * 2;
                }

                @Blocking
                public String blockingStringMethod(String input) {
                    Kronos.sleep(10);
                    return input.toUpperCase();
                }
            }
            """, "ManyMethodsEntity", """
            @Entity
            public class ManyMethodsEntity {
                public void method01() { Kronos.sleep(1); }
                public void method02() { Kronos.sleep(1); }
                public void method03() { Kronos.sleep(1); }
                public void method04() { Kronos.sleep(1); }
                public void method05() { Kronos.sleep(1); }
                public void method06() { Kronos.sleep(1); }
                public void method07() { Kronos.sleep(1); }
                public void method08() { Kronos.sleep(1); }
                public void method09() { Kronos.sleep(1); }
                public void method10() { Kronos.sleep(1); }
                public void method11() { Kronos.sleep(1); }
                public void method12() { Kronos.sleep(1); }
                public void method13() { Kronos.sleep(1); }
                public void method14() { Kronos.sleep(1); }
                public void method15() { Kronos.sleep(1); }
                public void method16() { Kronos.sleep(1); }
                public void method17() { Kronos.sleep(1); }
                public void method18() { Kronos.sleep(1); }
                public void method19() { Kronos.sleep(1); }
                public void method20() { Kronos.sleep(1); }
            }
            """);

    private Path tempDir;
    private Path classesDir;

    @Setup(Level.Trial)
    public void setup() throws IOException {
        tempDir = Files.createTempDirectory("benchmark-transform");
        classesDir = tempDir.resolve("classes");
        Files.createDirectories(classesDir);

        // Write sample entity classes to disk for transformation
        writeSampleClasses();
    }

    @TearDown(Level.Trial)
    public void teardown() throws IOException {
        if (tempDir != null) {
            deleteDirectory(tempDir);
        }
    }

    @Benchmark
    public int fullTransformPipeline() throws IOException {
        var scanner = new ClassScanner().addClasspathEntry(classesDir).scan();
        try (var transform = new SimulationTransform(scanner)) {
            var transformed = transform.transformed(SimulationTransform.EXCLUDE_TRANSFORMED_FILTER).size();
            if (transformed != SAMPLES.size()) {
                throw new IllegalStateException(transformed + " classes were transformed, not " + SAMPLES.size());
            }
            return transformed;
        }
    }

    @Benchmark
    public void classpathScan() throws IOException {
        try (var scanner = new ClassScanner().addClasspathEntry(classesDir)) {
            scanner.scan();
        }
    }

    @Benchmark
    public void generatorCreation() throws IOException {
        var scanner = new ClassScanner().addClasspathEntry(classesDir).scan();
        try (var transform = new SimulationTransform(scanner)) {
            transform.generators(SimulationTransform.EXCLUDE_TRANSFORMED_FILTER);
        }
    }

    /**
     * Compile the samples here: the entities in this module are already transformed when it runs
     */
    private void writeSampleClasses() throws IOException {
        var compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new IllegalStateException("The transformation benchmarks need a JDK, for its Java compiler");
        }
        var sourceDir = Files.createDirectories(tempDir.resolve("sources"));
        var arguments = new ArrayList<>(List.of("-proc:none", "-cp", System.getProperty("java.class.path"), "-d",
                                                classesDir.toString()));
        for (var sample : SAMPLES.entrySet()) {
            var file = sourceDir.resolve(sample.getKey() + ".java");
            Files.writeString(file, IMPORTS + sample.getValue());
            arguments.add(file.toString());
        }
        var output = new ByteArrayOutputStream();
        if (compiler.run(null, output, output, arguments.toArray(String[]::new)) != 0) {
            throw new IllegalStateException("The sample entities do not compile: " + output);
        }
    }

    private void deleteDirectory(Path path) throws IOException {
        if (Files.isDirectory(path)) {
            try (var walk = Files.walk(path)) {
                walk.sorted(java.util.Comparator.reverseOrder())
                    .forEach(p -> {
                        try {
                            Files.delete(p);
                        } catch (IOException e) {
                            // Ignore
                        }
                    });
            }
        }
    }
}
