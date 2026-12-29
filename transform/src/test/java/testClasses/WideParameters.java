/*
 * Copyright (C) 2023 Hal Hildebrand. All rights reserved.
 *
 * This file is part of the Prime Mover Event Driven Simulation Framework.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package testClasses;

import com.hellblazer.primeMover.annotations.Blocking;
import com.hellblazer.primeMover.annotations.Entity;

import java.util.ArrayList;
import java.util.List;

/**
 * Event methods whose long and double parameters, which take two local variable slots, are followed by others.
 */
@Entity
public class WideParameters implements Runnable {
    public static final List<Object> SEEN = new ArrayList<>();

    public void longFirst(long a, int b) {
        SEEN.add(List.of(a, b));
    }

    public void mixed(double a, String b, long c, float d, long[] e, boolean f, double g) {
        SEEN.add(List.of(a, b, c, d, e[0], f, g));
    }

    @Override
    public void run() {
        longFirst(1L << 40, 7);
        mixed(1.5, "b", -3L, 2.5f, new long[] { 9L }, true, 4.25);
        blocking(5L, 6.0, 8);
    }

    @Blocking
    public void blocking(long a, double b, int c) {
        SEEN.add(List.of(a, b, c));
    }
}
