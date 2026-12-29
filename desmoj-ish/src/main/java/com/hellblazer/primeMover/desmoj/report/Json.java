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
import java.util.Map;

/**
 * Writes maps, collections, strings and numbers as indented JSON.
 */
public final class Json {
    private Json() {
    }

    public static String write(Object value) {
        final var json = new StringBuilder();
        write(value, "\n", json);
        return json.append('\n').toString();
    }

    private static void write(Object value, String newline, StringBuilder json) {
        final var inner = newline + "  ";
        var separator = inner;
        switch (value) {
            case null -> json.append("null");
            // JSON has no NaN and no infinity
            case Number number when !Double.isFinite(number.doubleValue()) -> json.append("null");
            case Number number -> json.append(number);
            case Map<?, ?> map when map.isEmpty() -> json.append("{}");
            case Map<?, ?> map -> {
                json.append('{');
                for (var entry : map.entrySet()) {
                    json.append(separator);
                    quote(entry.getKey().toString(), json);
                    json.append(": ");
                    write(entry.getValue(), inner, json);
                    separator = "," + inner;
                }
                json.append(newline).append('}');
            }
            case Collection<?> all when all.isEmpty() -> json.append("[]");
            case Collection<?> all -> {
                json.append('[');
                for (var each : all) {
                    json.append(separator);
                    write(each, inner, json);
                    separator = "," + inner;
                }
                json.append(newline).append(']');
            }
            default -> quote(value.toString(), json);
        }
    }

    private static void quote(String string, StringBuilder json) {
        json.append('"');
        for (var c : string.toCharArray()) {
            if (c == '"' || c == '\\') {
                json.append('\\').append(c);
            } else if (c < ' ') {
                json.append("\\u00").append(Character.forDigit(c >> 4, 16)).append(Character.forDigit(c & 15, 16));
            } else {
                json.append(c);
            }
        }
        json.append('"');
    }
}
