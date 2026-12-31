/**
 * Copyright (C) 2026 Hal Hildebrand. All rights reserved.
 *
 * This file is part of the Prime Mover Event Driven Simulation Framework.
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU Affero General Public License as published by the Free
 * Software Foundation, either version 3 of the License, or (at your option) any
 * later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more
 * details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */

package test;

import com.hellblazer.primeMover.api.EntityReference;
import com.hellblazer.primeMover.controllers.SimulationController;
import com.hellblazer.primeMover.runtime.Kairos;
import examples.Retries;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.spi.ToolProvider;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Checks that the code, the output and the data on the documentation site are those of the examples in this module. See
 * docs/CONTRIBUTING.md.
 */
public class DocsTest {
    private static final Path ROOT    = Path.of("..");
    private static final Path DOCS    = ROOT.resolve("docs");
    private static final Path SOURCES = Path.of("src", "main", "java");

    /** A fenced block, with the comment before it if there is one */
    private static final Pattern BLOCK = Pattern.compile("(?ms)(?:^<!-- (.*?) -->\\n)?^```(\\w+)\\n(.*?)^```$");

    private final Map<String, String> outputs = new HashMap<>();

    @TestFactory
    List<DynamicTest> blocks() throws IOException {
        var tests = new ArrayList<DynamicTest>();
        List<Path> pages;
        try (var files = Files.walk(DOCS)) {
            pages = files.filter(file -> file.toString().endsWith(".md"))
                         .filter(file -> !file.endsWith("CONTRIBUTING.md"))
                         .filter(file -> !file.startsWith(DOCS.resolve("_site")))
                         .sorted().toList();
        }
        for (var page : pages) {
            var blocks = BLOCK.matcher(Files.readString(page));
            while (blocks.find()) {
                var from = blocks.group(1);
                var language = blocks.group(2);
                var text = blocks.group(3);
                if (language.equals("java") || from != null) {
                    tests.add(DynamicTest.dynamicTest(DOCS.relativize(page) + ": " + from, () -> check(from, text)));
                }
            }
        }
        assertFalse(tests.isEmpty());
        return tests;
    }

    private void check(String from, String text) throws Exception {
        assertNotNull(from, "Say where this code is from, as described in docs/CONTRIBUTING.md:\n" + text);
        if (from.startsWith("from ")) {
            var name = from.substring("from ".length());
            var example = SOURCES.resolve(name);
            var source = Files.readString(Files.exists(example) ? example : ROOT.resolve(name));
            assertTrue(unindented(source).contains(unindented(text)), () -> "Not in the source:\n" + text);
        } else if (from.startsWith("output of ")) {
            assertEquals(text, output(from.substring("output of ".length())));
        } else if (from.startsWith("in the output of ")) {
            var output = output(from.substring("in the output of ".length()));
            assertTrue(output.contains(text), () -> "Not in the output:\n" + output);
        } else if (from.startsWith("in javap ")) {
            var arguments = from.substring("in javap ".length()).split(" of ");
            var listing = javap(arguments[0], arguments[1]);
            assertTrue(listing.contains(spacesCollapsed(text)), () -> "Not in the listing:\n" + listing);
        } else {
            assertTrue(from.startsWith("sketch"), () -> "Not understood: " + from);
        }
    }

    /** GitHub's Jekyll leaves the base path out of post_url, so a link without it works only when served from the root */
    @Test
    void linksToPosts() throws Exception {
        try (var files = Files.walk(DOCS)) {
            for (var page : files.filter(file -> file.toString().endsWith(".md"))
                                 .filter(file -> !file.startsWith(DOCS.resolve("_site")))
                                 .toList()) {
                var rest = Files.readString(page).replace("{{ site.baseurl }}{% post_url", "");
                assertFalse(rest.contains("{% post_url"), DOCS.relativize(page) + " links to a post without site.baseurl");
            }
        }
    }

    @Test
    void bothWaysToWriteRetries() throws Exception {
        assertEquals(output("examples.Retries"), output("examples.Retries$WithEventClasses"));
    }

    @Test
    void retryTrace() throws Exception {
        record Attempt(long ask, long reply, boolean accepted) {}
        var attempts = new ArrayList<Attempt>();
        var previous = Kairos.queryController();
        var out = System.out;
        try (var quiet = new PrintStream(OutputStream.nullOutputStream());
             var controller = new SimulationController() {
                 @Override
                 public Object postContinuingEvent(EntityReference entity, int event, Object... args) throws Throwable {
                     // The client's blocking ask returns when the server replies. Ignore the nested sleeps.
                     var ask = getCurrentTime();
                     var result = super.postContinuingEvent(entity, event, args);
                     if (entity instanceof Retries.Server) {
                         attempts.add(new Attempt(ask, getCurrentTime(), (boolean) result));
                     }
                     return result;
                 }
             }) {
            System.setOut(quiet);
            Kairos.setController(controller);
            new Retries.Client().run();
            controller.eventLoop();
        } finally {
            Kairos.setController(previous);
            System.setOut(out);
        }

        var trace = new StringBuilder("ask,reply,result,wait\n");
        assertFalse(attempts.isEmpty());
        assertEquals(0, attempts.getFirst().ask());
        for (int i = 0; i < attempts.size(); i++) {
            var attempt = attempts.get(i);
            boolean last = i == attempts.size() - 1;
            long wait = last ? 0 : attempts.get(i + 1).ask() - attempt.reply();
            assertEquals(attempt.ask() + 40, attempt.reply());
            assertEquals(attempt.reply() > 500, attempt.accepted());
            assertEquals(last, attempt.accepted());
            assertEquals(last ? 0 : 100L << i, wait);
            trace.append(attempt.ask()).append(',').append(attempt.reply()).append(',')
                 .append(attempt.accepted() ? "accepted" : "refused").append(',').append(wait).append('\n');
        }
        assertEquals(860, attempts.getLast().reply());
        assertEquals(Files.readString(DOCS.resolve("_data/retries.csv")), trace.toString());
    }

    @Test
    void waits() throws Exception {
        var waits = examples.Waits.simulate();
        var cells = new StringBuilder("from,customers\n");
        for (int i = 0; i < waits.cells(); i++) {
            cells.append(i * 50).append(',').append(waits.cell(i)).append('\n');
        }
        cells.append(1200).append(',').append(waits.above()).append('\n');
        assertEquals(Files.readString(DOCS.resolve("_data/waits.csv")), cells.toString());
    }

    private static String unindented(String text) {
        return text.lines().map(String::strip).collect(Collectors.joining("\n"));
    }

    private static String spacesCollapsed(String text) {
        return text.lines().map(line -> line.strip().replaceAll("\\s+", " ")).collect(Collectors.joining("\n"));
    }

    /** What javap prints for a class of this module, without offsets, constant pool indexes, descriptors and packages */
    private static String javap(String options, String type) {
        var out = new StringWriter();
        var arguments = Stream.concat(Stream.of(options.split(" ")), Stream.of("-cp", "target/classes", type));
        var printer = new PrintWriter(out);
        assertEquals(0, ToolProvider.findFirst("javap").orElseThrow().run(printer, printer, arguments.toArray(String[]::new)),
                     out::toString);
        return spacesCollapsed(out.toString().replaceAll("(?m)^\\s*\\d+: ", "")
                                  .replaceAll("#\\d+(, +\\d+)? +// \\w+ ", "")
                                  .replaceAll("(?m):\\(.*$", "")
                                  .replaceAll("(\\w+/)+", ""));
    }

    private String output(String program) throws Exception {
        if (!outputs.containsKey(program)) {
            var out = System.out;
            var bytes = new ByteArrayOutputStream();
            System.setOut(new PrintStream(bytes, true, StandardCharsets.UTF_8));
            try {
                Class.forName(program).getMethod("main", String[].class).invoke(null, (Object) new String[0]);
            } finally {
                System.setOut(out);
            }
            outputs.put(program, bytes.toString(StandardCharsets.UTF_8)
                                      .lines()
                                      // The log goes to the same place
                                      .filter(line -> !line.contains("[SimulationController]"))
                                      .collect(Collectors.joining("\n", "", "\n")));
        }
        return outputs.get(program);
    }
}
