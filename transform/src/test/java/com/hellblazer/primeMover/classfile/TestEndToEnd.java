/**
 * Copyright (C) 2010 Hal Hildebrand. All rights reserved.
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

package com.hellblazer.primeMover.classfile;

import com.hellblazer.primeMover.TrackingController;
import com.hellblazer.primeMover.runtime.Kairos;
import org.junit.jupiter.api.Test;
import testClasses.LocalLoader;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Test the end to end behavior of simulation transform.
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
public class TestEndToEnd {

    @Test
    public void testTransform() throws Exception {
        ClassLoader loader = new LocalLoader(getTransformed());
        TrackingController controller = new TrackingController();
        // controller.setDebugEvents(true);
        // controller.setEventLogger(Logger.getLogger("Event Logger"));
        Kairos.setController(controller);
        Class<?> entity1Clazz = loader.loadClass("testClasses.Entity1Impl");

        Object entity;
        entity = entity1Clazz.getConstructor().newInstance();
        Method event = entity1Clazz.getMethod("event1");
        controller.setCurrentTime(0);
        event.invoke(entity);

        while (controller.send()) {

        }

        assertEquals(6, controller.events.size());
        assertEquals(2, controller.blockingEvents.size());
        assertEquals(8, controller.references.size());

        int i = 0;

        assertEquals("<testClasses.Entity1Impl: void event1()>", controller.events.get(i++));
        assertEquals("<testClasses.Entity1Impl: void event2(testClasses.Entity2)>", controller.events.get(i++));
        assertEquals("<testClasses.Entity1Impl: void event1()>", controller.events.get(i++));
        assertEquals("<testClasses.Entity2Impl: void myEvent()>", controller.events.get(i++));
        assertEquals("<com.hellblazer.primeMover.runtime.BlockingSleep: void sleep(long)>",
                     controller.events.get(i++));
        assertEquals("<testClasses.Entity1Impl: void event1()>", controller.events.get(i++));
    }

    @Test
    public void testParametersAfterLongAndDouble() throws Exception {
        var loader = new LocalLoader(getTransformed());
        var controller = new TrackingController();
        Kairos.setController(controller);
        var clazz = loader.loadClass("testClasses.WideParameters");
        controller.setCurrentTime(0);
        ((Runnable) clazz.getConstructor().newInstance()).run();
        while (controller.send()) {
        }

        assertEquals(Set.of(List.of(1L << 40, 7), List.of(1.5, "b", -3L, 2.5f, 9L, true, 4.25), List.of(5L, 6.0, 8)),
                     Set.copyOf((List<?>) clazz.getField("SEEN").get(null)));
    }

    private Map<String, byte[]> getTransformed() throws Exception {
        var scanner = new ClassScanner()
            .addClasspathEntry(Path.of("target/test-classes"))
            .addClasspathEntry(Path.of("target/classes"))
            .scan();
        try (var transform = new SimulationTransform(scanner)) {
            return transform.generators().entrySet().stream().collect(
            Collectors.toMap(e -> e.getKey().getName().replace('.', '/'), e -> {
                try {
                    final var bytes = e.getValue().generate();
                    //                                    dump(bytes);
                    return bytes;
                } catch (IOException e1) {
                    throw new IllegalStateException(e1);
                }
            }));
        }
    }
}
