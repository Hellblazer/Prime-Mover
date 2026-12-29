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

import com.hellblazer.primeMover.desmoj.report.Json;
import com.hellblazer.primeMover.desmoj.report.SimulationReport;
import com.hellblazer.primeMover.desmoj.stats.Tally;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.NoSuchElementException;

/**
 * What the replications of an {@link Experiment} observed.
 *
 * @param name    of the experiment
 * @param seed    that gives the same result again
 * @param reports one for each replication
 */
public record ExperimentResult(String name, long seed, List<SimulationReport> reports) {
    private static final double LEVEL = 0.95;

    public ExperimentResult {
        reports = List.copyOf(reports);
    }

    /**
     * A statistic over the replications, with one observation for each that has it. As these are
     * independent, {@link Tally#halfWidth} applies.
     *
     * @throws NoSuchElementException if no replication has such a component with such a statistic
     */
    public Tally across(String component, String statistic) {
        final var tally = new Tally(component + " " + statistic);
        var found = false;
        for (var report : reports) {
            for (var each : report.components()) {
                final var value = each.name().equals(component) ? each.statistics().get(statistic) : null;
                if (value != null) {
                    found = true;
                    if (Double.isFinite(value.doubleValue())) {
                        tally.add(value.doubleValue());
                    }
                }
            }
        }
        if (!found) {
            throw new NoSuchElementException("No statistic " + statistic + " of " + component);
        }
        return tally;
    }

    /**
     * The mean of each statistic over the replications, and with more than one of these also half the width of its 95%
     * confidence interval.
     */
    public String toText() {
        final var text = new StringBuilder();
        text.append("%s: %d replications, seed %d%n".formatted(name, reports.size(), seed));
        final var components = new LinkedHashMap<String, SimulationReport.Component>();
        for (var report : reports) {
            report.components().forEach(component -> components.putIfAbsent(component.name(), component));
        }
        for (var component : components.values()) {
            text.append("%n%s (%s)%n".formatted(component.name(), component.type()));
            for (var statistic : component.statistics().keySet()) {
                final var tally = across(component.name(), statistic);
                text.append("  %-26s %s".formatted(statistic, SimulationReport.format(tally.mean())));
                if (tally.count() > 1) {
                    text.append(" ± ").append(SimulationReport.format(tally.halfWidth(LEVEL)));
                }
                text.append(System.lineSeparator());
            }
        }
        return text.toString();
    }

    public String toJson() {
        final var result = new LinkedHashMap<String, Object>();
        result.put("name", name);
        result.put("seed", seed);
        result.put("replications", reports.stream().map(SimulationReport::toMap).toList());
        return Json.write(result);
    }
}
