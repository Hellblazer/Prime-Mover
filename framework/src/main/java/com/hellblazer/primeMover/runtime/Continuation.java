/**
 * Copyright (C) 2008 Hal Hildebrand. All rights reserved.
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

package com.hellblazer.primeMover.runtime;

import java.util.concurrent.locks.LockSupport;

/**
 * The continuation of a blocked event: the thread that waits, and what its blocking call will return.
 *
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 */
public class Continuation {
    private enum State {
        /** The thread waits, or is about to */
        BLOCKED,
        /** The loop is going to resume it, so nothing else can end it */
        CLAIMED,
        /** The thread goes on */
        RESUMED,
        /** The controller was closed, and the thread ends its event */
        ABANDONED,
        /** The thread was interrupted, and ends its event */
        INTERRUPTED
    }

    private final    Thread     thread = Thread.currentThread();
    private volatile State      state  = State.BLOCKED;
    private          EventScope ending;
    private volatile Throwable  exception;
    private volatile Object     returnValue;

    public boolean isParked() {
        final var current = state;
        return current == State.BLOCKED || current == State.CLAIMED;
    }

    /**
     * SUSPENDS the calling thread, which must be the one that made this, until {@link #resume()} is called from another
     * thread. If the controller is closed, or the thread is interrupted, while it is blocked, it gives up with a
     * {@link SimulationEnd}.
     *
     * @return the value of the blocking call
     * @throws Throwable the exception of the blocking call
     */
    Object park() throws Throwable {
        var interrupted = false;
        try {
            // park() may return without resume(), on a leftover unpark permit or for no reason
            while (state != State.RESUMED) {
                if (state == State.ABANDONED) {
                    throw new SimulationEnd("The controller was closed");
                }
                LockSupport.park(this);
                if (state != State.RESUMED && Thread.interrupted()) {
                    if (move(State.BLOCKED, State.INTERRUPTED)) {
                        throw new SimulationEnd("Interrupted while blocked");
                    }
                    interrupted = true;
                }
            }
        } finally {
            if (interrupted) {
                thread.interrupt();
            }
        }
        final var ex = exception;
        if (ex != null) {
            exception = null;
            throw ex;
        }
        final var value = returnValue;
        returnValue = null;
        return value;
    }

    private synchronized boolean move(State from, State to) {
        if (state != from) {
            return false;
        }
        state = to;
        return true;
    }

    /**
     * Give up on ever resuming: the thread gets a {@link SimulationEnd}, now if it is parked, or else as soon as it
     * tries to park. Does nothing if the thread has been resumed.
     *
     * @param controller the controller that is closed
     * @param closer     the event that closes it and waits for this one, or null
     * @return the scope that the event ends in, or null if it goes on or was interrupted
     */
    synchronized EventScope abandon(Devi controller, EventScope closer) {
        if (state == State.BLOCKED) {
            ending = new EventScope(controller, true);
            ending.addWaiting(closer);
            state = State.ABANDONED;
            LockSupport.unpark(thread);
        } else if (state == State.ABANDONED) {
            ending.addWaiting(closer);
        }
        return ending;
    }

    /**
     * @return the scope that the event ends in, or null if it was not abandoned
     */
    synchronized EventScope ending() {
        return ending;
    }

    boolean isAbandoned() {
        return state == State.ABANDONED;
    }

    boolean isInterrupted() {
        return state == State.INTERRUPTED;
    }

    /**
     * Make sure that the thread can be resumed. It goes on when {@link #resume()} is called.
     *
     * @return false if it was abandoned or interrupted, so that it never resumes
     */
    boolean claim() {
        return move(State.BLOCKED, State.CLAIMED) || state == State.CLAIMED;
    }

    /**
     * Let the thread go on. Does nothing if it was abandoned or interrupted.
     */
    public void resume() {
        if (claim()) {
            // This thread must not touch the loop from here on: the resumed one has it
            state = State.RESUMED;
            LockSupport.unpark(thread);
        }
    }

    public void setReturnState(Object returnValue, Throwable exception) {
        this.returnValue = returnValue;
        this.exception = exception;
    }

    public void setReturnValue(Object returnValue) {
        this.returnValue = returnValue;
    }
}
