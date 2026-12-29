package test;

import com.hellblazer.primeMover.api.Kronos;
import com.hellblazer.primeMover.controllers.SimulationController;
import demo.Demo;
import hello.HelloWorld;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class TestMe {

    @Test
    public void helloWorld() throws Exception {
        SimulationController controller = new SimulationController();
        controller.setEndTime(200);
        Kronos.setController(controller);
        new HelloWorld().event1();
        controller.eventLoop();
    }

    @Test
    public void helloWorldEnds() throws Exception {
        var out = output(() -> HelloWorld.main(new String[0]));
        var greetings = out.lines().filter(line -> line.startsWith("Hello World")).toList();
        assertEquals(10, greetings.size(), out);
        assertEquals("Hello World @ time= 10", greetings.getLast());
    }

    @Test
    public void runThreaded() throws Exception {
        var out = output(Demo::threaded);
        var expected = new ArrayList<String>();
        for (int time = 0; time < 5; time++) {
            for (int id = 1; id <= 3; id++) {
                expected.add(time + ": thread=" + id + ", i=" + (time + 1));
            }
        }
        assertEquals(expected, out.lines().filter(line -> line.contains("thread=")).toList());
    }

    @Test
    public void mainRunsEveryDemo() throws Exception {
        var out = output(() -> Demo.main(new String[0]));
        for (var event : List.of("Threaded: void process(int)", "UseChannel: void test()",
                                 "ContinuationThroughput: void go()", "EventThroughput: void finish()")) {
            assertTrue(out.contains("<demo." + event + ">"), "no " + event + " in the spectra of\n" + out);
        }
    }

    private static String output(Executable demo) throws Exception {
        var previous = System.out;
        var out = new ByteArrayOutputStream();
        System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));
        try {
            demo.run();
        } finally {
            System.setOut(previous);
        }
        return out.toString(StandardCharsets.UTF_8);
    }

    private interface Executable {
        void run() throws Exception;
    }
}
