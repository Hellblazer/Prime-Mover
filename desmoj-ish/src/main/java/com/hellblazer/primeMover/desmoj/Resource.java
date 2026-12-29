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
import com.hellblazer.primeMover.desmoj.stats.Tally;
import com.hellblazer.primeMover.desmoj.stats.TimeWeighted;
import com.hellblazer.primeMover.runtime.Devi;
import com.hellblazer.primeMover.runtime.Framework;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * A pool of identical units, such as servers or machines, that are acquired, used and released again.
 * <pre>{@code
 * try (var token = tellers.acquire()) {
 *     Kronos.blockingSleep(serviceTime);
 * }
 * }</pre>
 * Requests are served by priority, the highest first, and in the order they were made within a priority. While one
 * waits, those after it wait too, even if there is enough for them. An entity that holds units and asks for more can
 * therefore wait behind a request that needs what it holds, so acquire all that is needed at once.
 * <p>
 * It belongs to the controller of the thread that creates it.
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
@Entity(Primitive.class)
public class Resource implements Reportable {
    private final String            name;
    private final int               capacity;
    private final TimeWeighted      inUse;
    private final WaitList<Integer> waiting;

    public Resource(int capacity) {
        this("Resource", capacity);
    }

    public Resource(String name, int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("Capacity must be positive: " + capacity);
        }
        this.name = Objects.requireNonNull(name, "name cannot be null");
        this.capacity = capacity;
        final Devi controller = Framework.getController();
        this.inUse = new TimeWeighted("inUse", controller, 0);
        this.waiting = new WaitList<>(controller, this::serve);
    }

    /**
     * Acquire one unit, waiting until it is available.
     */
    @Blocking
    public ResourceToken acquire() {
        return request(1, 0, WaitList.FOREVER);
    }

    /**
     * Acquire a number of units, waiting until all are available.
     */
    @Blocking
    public ResourceToken acquire(int count) {
        return request(count, 0, WaitList.FOREVER);
    }

    /**
     * Acquire a number of units, ahead of all requests with a lower priority. The other methods use priority 0.
     */
    @Blocking
    public ResourceToken acquire(int count, int priority) {
        return request(count, priority, WaitList.FOREVER);
    }

    /**
     * Acquire a number of units, but give up after waiting for the given time.
     *
     * @return the units, or null if they were not available in time
     */
    @Blocking
    public ResourceToken tryAcquire(int count, long timeout) {
        return request(count, 0, timeout);
    }

    /**
     * Acquire a number of units with a priority, but give up after waiting for the given time.
     *
     * @return the units, or null if they were not available in time
     */
    @Blocking
    public ResourceToken tryAcquire(int count, int priority, long timeout) {
        return request(count, priority, timeout);
    }

    /**
     * Acquire a number of units if they are available now and nobody is waiting. This does not block.
     *
     * @return the units, or null
     */
    public ResourceToken tryAcquire(int count) {
        requireCount(count);
        return isNext(0) && available() >= count ? grantNow(count) : null;
    }

    /**
     * Return the units. Same as {@link ResourceToken#close()}, except that units can be released only once.
     *
     * @throws IllegalStateException if they have been released already
     */
    public void release(ResourceToken token) {
        if (token.resource() != this) {
            throw new IllegalArgumentException("Token is from a different resource: " + token.resource().name());
        }
        if (token.isReleased()) {
            throw new IllegalStateException("Token has been released already");
        }
        token.close();
    }

    void returned(int count) {
        inUse.add(-count);
        serve();
    }

    private ResourceToken request(int count, int priority, long timeout) {
        requireCount(count);
        WaitList.requireTimeout(timeout);
        if (isNext(priority) && available() >= count) {
            return grantNow(count);
        }
        waiting.suspend(count, priority, timeout, null);
        return null;
    }

    private void requireCount(int count) {
        if (count <= 0) {
            throw new IllegalArgumentException("Count must be positive: " + count);
        }
        if (count > capacity) {
            throw new IllegalArgumentException("Cannot acquire " + count + " from " + name + ", which has " + capacity);
        }
    }

    private boolean isNext(int priority) {
        return waiting.isEmpty() || waiting.first().priority < priority;
    }

    private ResourceToken grantNow(int count) {
        waiting.passed();
        return grant(count);
    }

    private ResourceToken grant(int count) {
        inUse.add(count);
        return new ResourceToken(this, count);
    }

    private void serve() {
        while (!waiting.isEmpty() && waiting.first().request <= available()) {
            final var next = waiting.first();
            waiting.resume(next, grant(next.request));
        }
    }

    public int capacity() {
        return capacity;
    }

    public int available() {
        return capacity - (int) inUse.value();
    }

    /**
     * How many requests are waiting.
     */
    public int waiting() {
        return waiting.size();
    }

    /**
     * How long the requests that were served had waited.
     */
    public Tally waits() {
        return waiting.waits();
    }

    /**
     * The average fraction of the units in use, from 0 to 1.
     */
    public double utilization() {
        return inUse.mean() / capacity;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public String type() {
        return "Resource";
    }

    @Override
    public Map<String, Number> statistics() {
        final var statistics = new LinkedHashMap<String, Number>();
        statistics.put("capacity", capacity);
        statistics.put("inUse", (int) inUse.value());
        statistics.put("utilization", utilization());
        waiting.report("", statistics);
        return statistics;
    }

    @Override
    public void reset() {
        inUse.reset();
        waiting.reset();
    }
}
