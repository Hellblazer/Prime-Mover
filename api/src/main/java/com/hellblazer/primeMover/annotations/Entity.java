/**
 * Copyright (C) 2008 Hal Hildebrand. All rights reserved.
 *
 * This file is part of the Prime Mover Event Driven Simulation Framework.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General
 * Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any
 * later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied
 * warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more
 * details.
 *
 * You should have received a copy of the GNU Affero General Public License along with this program. If not, see
 * <http://www.gnu.org/licenses/>.
 */

package com.hellblazer.primeMover.annotations;

import java.lang.annotation.*;

/**
 *
 * Marks a class as a simulation Entity. A simulation entity's events are
 * defined by the interface classes that compose the Entity annotation's value.
 * If no interface classes are provided, the default of all public methods of
 * the class are considered to be simulation events.
 * <p>
 * A subclass of an entity needs its own annotation. Without it, an event method that it overrides runs directly when it
 * is called, and posts no event.
 * <p>
 * An interface contributes the methods that it declares itself. Those of the interfaces it extends are not events, unless
 * these are listed too, and neither is a default method that the entity does not override.
 * <p>
 * {@code toString()}, {@code hashCode()} and {@code equals(Object)} are events only if they are marked with {@link Event}
 * or {@link Blocking}, so that an entity can be printed and put in collections anywhere.
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Inherited
public @interface Entity {
    /**
     * The interface classes which determine which methods on the simulation entity
     * represent simulation events.
     *
     * @return an array of interface classes defining events, or AllMethodsMarker if all public methods should be events
     */
    Class<?>[] value() default AllMethodsMarker.class;
}
