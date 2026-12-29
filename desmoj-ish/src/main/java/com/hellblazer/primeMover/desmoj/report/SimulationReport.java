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

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * The statistics of a simulation at one moment.
 *
 * @param name       of the simulation
 * @param start      the time that the statistics begin
 * @param end        the time that they end
 * @param events     how many events the simulation ran in all
 * @param components the parts of the model
 */
public record SimulationReport(String name, long start, long end, long events, List<Component> components) {

    /**
     * The statistics of one part of the model.
     */
    public record Component(String name, String type, Map<String, Number> statistics) {
        public Component {
            statistics = Collections.unmodifiableMap(new LinkedHashMap<>(statistics));
        }

        public static Component of(Reportable reportable) {
            return new Component(reportable.name(), reportable.type(), reportable.statistics());
        }
    }

    public SimulationReport {
        components = List.copyOf(components);
    }

    public static SimulationReport of(String name, long start, long end, long events,
                                      Collection<? extends Reportable> parts) {
        return new SimulationReport(name, start, end, events, parts.stream().map(Component::of).toList());
    }

    /**
     * @throws NoSuchElementException if there is no such component, or it has no such statistic
     */
    public double get(String component, String statistic) {
        for (var each : components) {
            if (each.name().equals(component) && each.statistics().containsKey(statistic)) {
                return each.statistics().get(statistic).doubleValue();
            }
        }
        throw new NoSuchElementException("No statistic " + statistic + " of " + component);
    }

    public String toText() {
        final var text = new StringBuilder();
        text.append("%s: time %d to %d, %d events%n".formatted(name, start, end, events));
        for (var component : components) {
            text.append("%n%s (%s)%n".formatted(component.name(), component.type()));
            component.statistics()
                     .forEach((statistic, value) -> text.append("  %-26s %s%n".formatted(statistic, format(value))));
        }
        return text.toString();
    }

    public String toJson() {
        return Json.write(toMap());
    }

    /**
     * This report as maps, lists and values, as in its JSON.
     */
    public Map<String, Object> toMap() {
        final var report = new LinkedHashMap<String, Object>();
        report.put("name", name);
        report.put("start", start);
        report.put("end", end);
        report.put("events", events);
        report.put("components", components.stream().map(component -> {
            final var map = new LinkedHashMap<String, Object>();
            map.put("name", component.name());
            map.put("type", component.type());
            map.put("statistics", component.statistics());
            return map;
        }).toList());
        return report;
    }

    /**
     * A number for people to read: "-" if it is not defined, and fractions to four places.
     */
    public static String format(Number value) {
        if (value instanceof Double d) {
            return Double.isNaN(d) ? "-" : String.format(Locale.ROOT, "%.4f", d);
        }
        return value.toString();
    }
}
