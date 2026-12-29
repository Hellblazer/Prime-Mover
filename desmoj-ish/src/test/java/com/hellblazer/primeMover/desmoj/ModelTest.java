/**
 * Copyright (C) 2024 Hal Hildebrand. All rights reserved.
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

package com.hellblazer.primeMover.desmoj;

import com.hellblazer.primeMover.controllers.SimulationController;
import com.hellblazer.primeMover.runtime.Kairos;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Runs calls as events, and notes what they returned and when.
 */
abstract class ModelTest {
    final List<String>   seen = new ArrayList<>();
    SimulationController controller;

    @BeforeEach
    public void begin() {
        seen.clear();
        controller = new SimulationController();
        Kairos.setController(controller);
    }

    @AfterEach
    public void end() throws Exception {
        Kairos.setController(null);
        controller.close();
    }

    void note(Object what) {
        seen.add(what + " @ " + controller.getCurrentTime());
    }

    void at(long time, Runnable call) {
        Kairos.runAt(call, time);
    }

    void at(long time, String name, Runnable call) {
        at(time, () -> {
            call.run();
            note(name);
        });
    }

    void ask(long time, String name, Supplier<?> call) {
        at(time, () -> note(name + " " + call.get()));
    }

    void use(Resource resource, long time, String name, int count, int priority, long duration) {
        at(time, () -> {
            try (var token = resource.acquire(count, priority)) {
                note(name);
                Kairos.blockingSleep(duration);
            }
        });
    }
}
