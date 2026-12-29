/**
 * Copyright (C) 2008 Hal Hildebrand. All rights reserved.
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

package com.hellblazer.primeMover.runtime;

import java.io.Serializable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.locks.LockSupport;

import com.hellblazer.primeMover.runtime.Devi.EvaluationResult;

/**
 * Represents the continuation of a blocking simulated event processing
 * 
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 * 
 */
public class Continuation implements Serializable {
    private static final long serialVersionUID = -4307033871239385970L;

    private volatile boolean   abandoned;
    private volatile Throwable exception;
    private volatile boolean   resumed;
    private volatile Object    returnValue;
    private volatile Thread    thread;

    public boolean isParked() {
        return thread != null;
    }

    /**
     * SUSPENDS the calling thread until {@link #resume()} is called from another
     * thread. Records the current thread, completes {@code sailorMoon} with
     * {@code result} (this happens strictly BEFORE parking, so callers may treat
     * completion of {@code sailorMoon} as a happens-before gate for observing
     * state written before this call), then calls
     * {@link java.util.concurrent.locks.LockSupport#park()} and blocks until
     * resumed. If the controller is closed, or the thread is interrupted, while it
     * is blocked, it gives up with a {@link SimulationEnd}. Must never be called on a thread with no resumer (e.g. a test's
     * main thread) - the calling thread will park forever.
     */
    public Object park(CompletableFuture<EvaluationResult> sailorMoon, EvaluationResult result) throws Throwable {
        assert thread == null;
        // An interrupt left over from before would keep the thread from parking, so put it back afterwards
        final var wasInterrupted = Thread.interrupted();
        resumed = false;
        thread = Thread.currentThread();
        try {
            sailorMoon.complete(result);
            // park() may return without resume(), on a leftover unpark permit or for no reason
            while (!resumed) {
                if (abandoned) {
                    throw new SimulationEnd("The controller was closed");
                }
                LockSupport.park(this);
                if (!resumed && Thread.interrupted()) {
                    throw new SimulationEnd("Interrupted while blocked");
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
        } finally {
            thread = null;
            if (wasInterrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Give up on ever resuming: the thread gets a {@link SimulationEnd}, now if it is parked, or else as soon as it
     * tries to park. Does nothing if the thread has been resumed.
     *
     * @return true if this is abandoned
     */
    synchronized boolean abandon() {
        if (!resumed) {
            abandoned = true;
            LockSupport.unpark(thread);
        }
        return abandoned;
    }

    boolean isAbandoned() {
        return abandoned;
    }

    public void resume() {
        tryResume();
    }

    /**
     * @return false if this was abandoned, so the thread does not resume
     */
    synchronized boolean tryResume() {
        final var parked = thread;
        if (parked != null && !abandoned) {
            resumed = true;
            LockSupport.unpark(parked);
        }
        return !abandoned;
    }

    public Object returnFrom() throws Throwable {
        if (exception != null) {
            throw exception;
        }
        return returnValue;
    }

    public void setReturnState(Object returnValue, Throwable exception) {
        this.returnValue = returnValue;
        this.exception = exception;
    }

    public void setReturnValue(Object returnValue) {
        this.returnValue = returnValue;
    }
}
