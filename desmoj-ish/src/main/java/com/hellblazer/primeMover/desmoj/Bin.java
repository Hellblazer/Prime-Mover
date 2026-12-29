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

import com.hellblazer.primeMover.annotations.Blocking;
import com.hellblazer.primeMover.annotations.Entity;
import com.hellblazer.primeMover.desmoj.report.Reportable;
import com.hellblazer.primeMover.desmoj.stats.TimeWeighted;
import com.hellblazer.primeMover.runtime.Devi;
import com.hellblazer.primeMover.runtime.Framework;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * A buffer of items between producers and consumers. Producers wait while it is full, and consumers while it is empty.
 * <p>
 * Items are taken in the order they were put. Producers are served in the order they came, and so are consumers.
 * <p>
 * It belongs to the controller of the thread that creates it.
 *
 * @param <T> the type of items
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
@Entity(Primitive.class)
public class Bin<T> implements Reportable {
    private final String       name;
    private final int          capacity;
    private final Deque<T>     items = new ArrayDeque<>();
    private final TimeWeighted size;
    // At most one of these has waiters: consumers wait only while the bin is empty, producers only while it is full
    private final WaitList<T>  producers;
    private final WaitList<T>  consumers;

    /**
     * A bin that is never full.
     */
    public Bin() {
        this("Bin");
    }

    public Bin(int capacity) {
        this("Bin", capacity);
    }

    /**
     * A bin that is never full.
     */
    public Bin(String name) {
        this(name, Integer.MAX_VALUE);
    }

    public Bin(String name, int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("Capacity must be positive: " + capacity);
        }
        this.name = Objects.requireNonNull(name, "name cannot be null");
        this.capacity = capacity;
        final Devi controller = Framework.getController();
        this.size = new TimeWeighted("size", controller, 0);
        this.producers = new WaitList<>(controller);
        this.consumers = new WaitList<>(controller);
    }

    /**
     * Put an item in, waiting while the bin is full.
     */
    @Blocking
    public void put(T item) {
        insert(item, WaitList.FOREVER);
    }

    /**
     * Put an item in, but give up after waiting for the given time.
     *
     * @return false if the bin was full all that time
     */
    @Blocking
    public boolean offer(T item, long timeout) {
        return insert(item, timeout);
    }

    /**
     * Put an item in if there is room now. This does not block.
     *
     * @return false if the bin is full
     */
    public boolean offer(T item) {
        requireItem(item);
        return !isFull() && add(item);
    }

    /**
     * Take the oldest item, waiting while the bin is empty.
     */
    @Blocking
    public T take() {
        return remove(WaitList.FOREVER);
    }

    /**
     * Take the oldest item, but give up after waiting for the given time.
     *
     * @return the item, or null if the bin was empty all that time
     */
    @Blocking
    public T poll(long timeout) {
        return remove(timeout);
    }

    /**
     * Take the oldest item if there is one now. This does not block.
     *
     * @return the item, or null if the bin is empty
     */
    public T poll() {
        return items.isEmpty() ? null : removeOldest();
    }

    private boolean insert(T item, long timeout) {
        requireItem(item);
        WaitList.requireTimeout(timeout);
        if (isFull()) {
            producers.suspend(item, 0, timeout, false);
            return false;
        }
        return add(item);
    }

    private static void requireItem(Object item) {
        if (item == null) {
            throw new IllegalArgumentException("Cannot put null item");
        }
    }

    private boolean add(T item) {
        producers.passed();
        if (consumers.isEmpty()) {
            store(item);
        } else {
            consumers.resume(consumers.first(), item);
        }
        return true;
    }

    private void store(T item) {
        items.addLast(item);
        size.add(1);
    }

    private T remove(long timeout) {
        WaitList.requireTimeout(timeout);
        if (items.isEmpty()) {
            consumers.suspend(null, 0, timeout, null);
            return null;
        }
        return removeOldest();
    }

    private T removeOldest() {
        final var item = items.removeFirst();
        size.add(-1);
        consumers.passed();
        if (!producers.isEmpty()) {
            final var producer = producers.first();
            store(producer.request);
            producers.resume(producer, true);
        }
        return item;
    }

    public int size() {
        return items.size();
    }

    public int capacity() {
        return capacity;
    }

    public boolean isEmpty() {
        return items.isEmpty();
    }

    public boolean isFull() {
        return items.size() >= capacity;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public String type() {
        return "Bin";
    }

    @Override
    public Map<String, Number> statistics() {
        final var statistics = new LinkedHashMap<String, Number>();
        if (capacity < Integer.MAX_VALUE) {
            statistics.put("capacity", capacity);
        }
        statistics.put("size", size());
        statistics.put("averageSize", size.mean());
        statistics.put("maximumSize", size.max());
        producers.report("producers", statistics);
        consumers.report("consumers", statistics);
        return statistics;
    }

    @Override
    public void reset() {
        size.reset();
        producers.reset();
        consumers.reset();
    }
}
