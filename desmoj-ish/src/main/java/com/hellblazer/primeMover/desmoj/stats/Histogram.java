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

package com.hellblazer.primeMover.desmoj.stats;

import java.util.Arrays;
import java.util.Map;
import java.util.Objects;

/**
 * A {@link Tally} that also counts the observations in cells of equal width, to answer how they are spread.
 */
public class Histogram extends Tally {
    private final double low;
    private final double high;
    /** The first is for all below the cells, and the last for all above */
    private final long[] cells;

    /**
     * @param low   where the first cell begins
     * @param high  where the last cell ends. Values below low, or at or above high, are counted apart.
     * @param cells how many cells there are
     */
    public Histogram(String name, double low, double high, int cells) {
        super(name);
        if (!(low < high) || !Double.isFinite((high - low) * Math.max(1, cells))) {
            throw new IllegalArgumentException("Low must be less than high: " + low + ", " + high);
        }
        if (cells <= 0) {
            throw new IllegalArgumentException("Cells must be positive: " + cells);
        }
        this.low = low;
        this.high = high;
        this.cells = new long[cells + 2];
    }

    @Override
    public void add(double value) {
        super.add(value);
        cells[index(value)]++;
    }

    private int index(double value) {
        if (value < low) {
            return 0;
        }
        if (value >= high) {
            return cells.length - 1;
        }
        // The division can be off by one cell where a value is at a bound, so compare with the bounds themselves
        var cell = (int) Math.min((value - low) / (high - low) * cells(), cells() - 1);
        while (value < begin(cell)) {
            cell--;
        }
        while (cell < cells() - 1 && value >= begin(cell + 1)) {
            cell++;
        }
        return cell + 1;
    }

    /** Where the cell begins, and the one before it ends */
    private double begin(int cell) {
        return cell == cells() ? high : low + (high - low) * cell / cells();
    }

    public int cells() {
        return cells.length - 2;
    }

    /**
     * How many observations are in the cell, counting from 0.
     */
    public long cell(int cell) {
        return cells[1 + Objects.checkIndex(cell, cells())];
    }

    /** How many observations are below the first cell */
    public long below() {
        return cells[0];
    }

    /** How many observations are above the last cell */
    public long above() {
        return cells[cells.length - 1];
    }

    /**
     * The value that the given fraction of the observations is below, to within the width of a cell.
     *
     * @param fraction such as 0.95
     * @return NaN if there are no observations
     */
    public double quantile(double fraction) {
        if (!(fraction >= 0 && fraction <= 1)) {
            throw new IllegalArgumentException("Fraction must be from 0 to 1: " + fraction);
        }
        if (count() == 0) {
            return Double.NaN;
        }
        final var rank = fraction * count();
        long before = 0;
        for (int i = 0; i < cells.length; i++) {
            if (cells[i] > 0 && before + cells[i] >= rank) {
                // Take the values to be spread evenly over the cell, as far as it is known where they are
                final var from = i == 0 ? min() : Math.max(min(), begin(i - 1));
                final var to = i == cells.length - 1 ? max() : Math.min(max(), begin(i));
                return from + (to - from) * (rank - before) / cells[i];
            }
            before += cells[i];
        }
        return max();
    }

    @Override
    public String type() {
        return "Histogram";
    }

    @Override
    public Map<String, Number> statistics() {
        final var statistics = super.statistics();
        statistics.put("median", quantile(0.5));
        statistics.put("quantile90", quantile(0.9));
        statistics.put("quantile95", quantile(0.95));
        statistics.put("quantile99", quantile(0.99));
        return statistics;
    }

    @Override
    public void reset() {
        super.reset();
        Arrays.fill(cells, 0);
    }
}
