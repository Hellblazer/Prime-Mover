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

package com.hellblazer.primeMover.desmoj.report;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;

import static org.junit.jupiter.api.Assertions.*;

public class ReportTest {
    private static SimulationReport report() {
        var statistics = new LinkedHashMap<String, Number>();
        statistics.put("capacity", 2);
        statistics.put("utilization", 0.75);
        statistics.put("averageWait", Double.NaN);
        return new SimulationReport("Bank", 10, 100, 42,
                                    List.of(new SimulationReport.Component("te\"ll\ner\u0001s", "Resource", statistics)));
    }

    @Test
    public void jsonIsValidInAnyLocale() {
        var locale = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag("ar-EG"));
        try {
            assertEquals("""
                         {
                           "name": "Bank",
                           "start": 10,
                           "end": 100,
                           "events": 42,
                           "components": [
                             {
                               "name": "te\\"ll\\u000aer\\u0001s",
                               "type": "Resource",
                               "statistics": {
                                 "capacity": 2,
                                 "utilization": 0.75,
                                 "averageWait": null
                               }
                             }
                           ]
                         }
                         """, report().toJson());
        } finally {
            Locale.setDefault(locale);
        }
        assertEquals("[]\n", Json.write(List.of()));
        assertEquals("{\n  \"a\": {}\n}\n", Json.write(Map.of("a", Map.of())));
    }

    @Test
    public void textIsForPeople() {
        var text = report().toText();
        assertTrue(text.startsWith("Bank: time 10 to 100, 42 events"), text);
        assertTrue(text.lines().anyMatch(line -> line.matches("  utilization +0\\.7500")), text);
        assertTrue(text.lines().anyMatch(line -> line.matches("  averageWait +-")), text);
    }

    @Test
    public void statisticsAreFoundByName() {
        assertEquals(2, report().get("te\"ll\ner\u0001s", "capacity"));
        assertThrows(NoSuchElementException.class, () -> report().get("tellers", "capacity"));
    }
}
