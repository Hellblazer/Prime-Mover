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

import com.hellblazer.primeMover.desmoj.report.Reportable;
import com.hellblazer.primeMover.desmoj.stats.Tally;
import com.hellblazer.primeMover.desmoj.stats.TimeWeighted;
import com.hellblazer.primeMover.runtime.Devi;
import com.hellblazer.primeMover.runtime.Framework;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * A first in, first out queue that keeps statistics of its length and of how long elements stay in it.
 * <p>
 * It is a plain collection, not an entity, and nothing in it blocks. Use a {@link Bin} to wait for elements.
 * <p>
 * It belongs to the controller of the thread that creates it.
 *
 * @param <E> the type of elements
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
public class ProcessQueue<E> implements Iterable<E>, Reportable {
    private record Entry<E>(E element, long time) {
    }

    private final String          name;
    private final Devi            controller;
    private final Deque<Entry<E>> queue = new ArrayDeque<>();
    private final TimeWeighted    length;
    private final Tally           waits = new Tally("wait");
    private       long            entries;

    public ProcessQueue() {
        this("ProcessQueue");
    }

    public ProcessQueue(String name) {
        this.name = Objects.requireNonNull(name, "name cannot be null");
        this.controller = Framework.getController();
        this.length = new TimeWeighted("length", controller, 0);
    }

    /**
     * Add an element at the back.
     */
    public void enqueue(E element) {
        queue.addLast(new Entry<>(element, controller.getCurrentTime()));
        entries++;
        length.add(1);
    }

    /**
     * Remove the element at the front.
     *
     * @return the element, or null if the queue is empty
     */
    public E dequeue() {
        if (queue.isEmpty()) {
            return null;
        }
        final var entry = queue.removeFirst();
        left(entry);
        return entry.element();
    }

    /**
     * @return the element at the front, or null if the queue is empty
     */
    public E peek() {
        return queue.isEmpty() ? null : queue.peekFirst().element();
    }

    /**
     * Remove the first element that equals the given one, wherever it is. It counts as having left the queue.
     *
     * @return false if there is none
     */
    public boolean remove(E element) {
        for (var each = queue.iterator(); each.hasNext(); ) {
            final var entry = each.next();
            if (Objects.equals(entry.element(), element)) {
                each.remove();
                left(entry);
                return true;
            }
        }
        return false;
    }

    /**
     * Remove all elements. They count as having left the queue.
     */
    public void clear() {
        while (!queue.isEmpty()) {
            dequeue();
        }
    }

    private void left(Entry<E> entry) {
        length.add(-1);
        waits.add(Math.max(0, controller.getCurrentTime() - entry.time()));
    }

    public boolean contains(E element) {
        return queue.stream().anyMatch(entry -> Objects.equals(entry.element(), element));
    }

    public boolean isEmpty() {
        return queue.isEmpty();
    }

    public int size() {
        return queue.size();
    }

    /**
     * How long the elements that have left were in the queue.
     */
    public Tally waits() {
        return waits;
    }

    /**
     * The number of elements in the queue over time.
     */
    public TimeWeighted length() {
        return length;
    }

    /**
     * The elements from front to back. The iterator does not support removal.
     */
    @Override
    public Iterator<E> iterator() {
        final var entries = queue.iterator();
        return new Iterator<>() {
            @Override
            public boolean hasNext() {
                return entries.hasNext();
            }

            @Override
            public E next() {
                return entries.next().element();
            }
        };
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public String type() {
        return "Queue";
    }

    @Override
    public Map<String, Number> statistics() {
        final var statistics = new LinkedHashMap<String, Number>();
        statistics.put("length", size());
        statistics.put("averageLength", length.mean());
        statistics.put("maximumLength", length.max());
        statistics.put("entries", entries);
        statistics.put("exits", waits.count());
        statistics.put("averageWait", waits.mean());
        statistics.put("maximumWait", waits.max());
        return statistics;
    }

    @Override
    public void reset() {
        entries = 0;
        length.reset();
        waits.reset();
    }
}
