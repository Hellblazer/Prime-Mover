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

/**
 * Units acquired from a {@link Resource}. Closing it returns them.
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
public final class ResourceToken implements AutoCloseable {
    private final Resource resource;
    private final int      count;
    private       boolean  released;

    ResourceToken(Resource resource, int count) {
        this.resource = resource;
        this.count = count;
    }

    public Resource resource() {
        return resource;
    }

    public int count() {
        return count;
    }

    public boolean isReleased() {
        return released;
    }

    /**
     * Return the units to the resource. Does nothing if that has been done.
     */
    @Override
    public void close() {
        if (!released) {
            released = true;
            resource.returned(count);
        }
    }
}
