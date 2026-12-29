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

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.Iterator;
import java.util.NoSuchElementException;

import com.hellblazer.primeMover.api.SynchronousQueue;
import com.hellblazer.primeMover.annotations.Blocking;
import com.hellblazer.primeMover.annotations.Entity;
import com.hellblazer.primeMover.annotations.NonEvent;
import com.hellblazer.primeMover.annotations.Transformed;
import com.hellblazer.primeMover.api.EntityReference;

/**
 * The implementation of the CSP channel.
 * 
 * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
 * 
 * @param <E> - the type of the contents
 */
@Entity
@Transformed(comment = "Hand written", date = "yesterday", value = "Hand")
public class SynchronousQueueImpl<E> implements SynchronousQueue<E> {

    /**
     * The simulated entity.
     * 
     * @author <a href="mailto:hal.hildebrand@gmail.com">Hal Hildebrand</a>
     * 
     */
    @Transformed(comment = "Hand written", date = "yesterday", value = "Hand")
    public static class entity<E> extends SynchronousQueueImpl<E> implements EntityReference {
        private final static int OFFER_TIMEOUT = 0;
        private final static int POLL_TIMEOUT  = 1;
        private final static int PUT           = 2;
        private final static int TAKE          = 3;
        private final static int TIMED_OUT     = 4;

        public entity(Devi controller) {
            this.controller = controller;
        }

        @SuppressWarnings("unchecked")
        @Override
        public Object __invoke(int event, Object[] arguments) throws Throwable {
            switch (event) {
            case OFFER_TIMEOUT: {
                return super.offer((E) arguments[0], (long) arguments[1]);
            }
            case POLL_TIMEOUT: {
                return super.poll((long) arguments[0]);
            }
            case PUT: {
                super.put((E) arguments[0]);
                return null;
            }
            case TAKE: {
                return super.take();
            }
            case TIMED_OUT: {
                ((SynchronousQueueImpl<E>) this).timedOut(arguments[0]);
                return null;
            }
            default:
                throw new IllegalArgumentException("Unknown event ordinal: " + event);
            }
        }

        @Override
        @NonEvent
        public String __signatureFor(int event) {
            switch (event) {
            case OFFER_TIMEOUT:
                return "<com.hellblazer.primeMover.runtime.SynchronousQueueImpl: boolean offer(java.lang.Object, long)>";
            case POLL_TIMEOUT:
                return "<com.hellblazer.primeMover.runtime.SynchronousQueueImpl: java.lang.Object poll(long)>";
            case PUT:
                return "<com.hellblazer.primeMover.runtime.SynchronousQueueImpl: void put(java.lang.Object)>";
            case TAKE:
                return "<com.hellblazer.primeMover.runtime.SynchronousQueueImpl: java.lang.Object take()>";
            case TIMED_OUT:
                return "<com.hellblazer.primeMover.runtime.SynchronousQueueImpl: void timedOut()>";
            default:
                throw new IllegalArgumentException("Unknown event ordinal: " + event);
            }
        }

        @Override
        public boolean offer(E e, long timeout) {
            try {
                return (Boolean) controller.postContinuingEvent(this, OFFER_TIMEOUT, e, timeout);
            } catch (SimulationEnd | RuntimeException ex) {
                throw ex;
            } catch (Throwable ex) {
                throw new IllegalStateException("Exception invoking event", ex);
            }
        }

        @SuppressWarnings("unchecked")
        @Override
        public E poll(long timeout) {
            try {
                return (E) controller.postContinuingEvent(this, POLL_TIMEOUT, timeout);
            } catch (SimulationEnd | RuntimeException e) {
                throw e;
            } catch (Throwable e) {
                throw new IllegalStateException("Exception invoking event", e);
            }
        }

        @Override
        public void put(Object data) {
            try {
                controller.postContinuingEvent(this, PUT, data);
            } catch (SimulationEnd | RuntimeException e) {
                throw e;
            } catch (Throwable e) {
                throw new IllegalStateException("Exception invoking event", e);
            }
        }

        @SuppressWarnings("unchecked")
        @Override
        public E take() {
            try {
                return (E) controller.postContinuingEvent(this, TAKE);
            } catch (SimulationEnd | RuntimeException e) {
                throw e;
            } catch (Throwable e) {
                throw new IllegalStateException("Exception invoking event", e);
            }
        }

        @Override
        EventImpl postTimeout(long time, Object node) {
            final var timer = controller.createEvent(time, this, TIMED_OUT, node);
            controller.post(timer);
            return timer;
        }
    }

    static class EmptyIterator<E> implements Iterator<E> {
        @Override
        public boolean hasNext() {
            return false;
        }

        @Override
        public E next() {
            throw new NoSuchElementException();
        }

        @Override
        public void remove() {
            throw new IllegalStateException();
        }
    }

    /** Either a consumer that waits for data, or data whose producer waits for it to be taken */
    private class Node {
        EventImpl consumer;
        E         data;
        EventImpl producer;
        /** Ends the wait if it has a time limit */
        EventImpl timer;

        boolean hasData() {
            return data != null;
        }
    }

    protected Devi controller;

    private final Deque<Node> waitList = new ArrayDeque<SynchronousQueueImpl<E>.Node>();

    /**
     * Inserts the specified element into this queue if it is possible to do so
     * immediately without violating capacity restrictions, returning <tt>true</tt>
     * upon success and throwing an <tt>IllegalStateException</tt> if no space is
     * currently available.
     * 
     * <p>
     * This implementation returns <tt>true</tt> if <tt>offer</tt> succeeds, else
     * throws an <tt>IllegalStateException</tt>.
     * 
     * @param e the element to add
     * @return <tt>true</tt> (as specified by {@link Collection#add})
     * @throws IllegalStateException    if the element cannot be added at this time
     *                                  due to capacity restrictions
     * @throws ClassCastException       if the class of the specified element
     *                                  prevents it from being added to this queue
     * @throws NullPointerException     if the specified element is null and this
     *                                  queue does not permit null elements
     * @throws IllegalArgumentException if some property of this element prevents it
     *                                  from being added to this queue
     */
    @Override
    public boolean add(E e) {
        if (offer(e)) {
            return true;
        } else {
            throw new IllegalStateException("Queue full");
        }
    }

    /**
     * Adds all of the elements in the specified collection to this queue. Attempts
     * to addAll of a queue to itself result in <tt>IllegalArgumentException</tt>.
     * Further, the behavior of this operation is undefined if the specified
     * collection is modified while the operation is in progress.
     * 
     * <p>
     * This implementation iterates over the specified collection, and adds each
     * element returned by the iterator to this queue, in turn. A runtime exception
     * encountered while trying to add an element (including, in particular, a
     * <tt>null</tt> element) may result in only some of the elements having been
     * successfully added when the associated exception is thrown.
     * 
     * @param c collection containing elements to be added to this queue
     * @return <tt>true</tt> if this queue changed as a result of the call
     * @throws ClassCastException       if the class of an element of the specified
     *                                  collection prevents it from being added to
     *                                  this queue
     * @throws NullPointerException     if the specified collection contains a null
     *                                  element and this queue does not permit null
     *                                  elements, or if the specified collection is
     *                                  null
     * @throws IllegalArgumentException if some property of an element of the
     *                                  specified collection prevents it from being
     *                                  added to this queue, or if the specified
     *                                  collection is this queue
     * @throws IllegalStateException    if not all the elements can be added at this
     *                                  time due to insertion restrictions
     * @see #add(Object)
     */
    @Override
    public boolean addAll(Collection<? extends E> c) {
        if (c == null) {
            throw new NullPointerException();
        }
        if (c == this) {
            throw new IllegalArgumentException();
        }
        boolean modified = false;
        Iterator<? extends E> e = c.iterator();
        while (e.hasNext()) {
            if (add(e.next())) {
                modified = true;
            }
        }
        return modified;
    }

    /**
     * Does nothing. A <tt>SynchronousQueue</tt> has no internal capacity.
     */
    @Override
    public void clear() {
    }

    /**
     * Always returns <tt>false</tt>. A <tt>SynchronousQueue</tt> has no internal
     * capacity.
     * 
     * @param o the element
     * @return <tt>false</tt>
     */
    @Override
    public boolean contains(Object o) {
        return false;
    }

    /**
     * Returns <tt>false</tt> unless the given collection is empty. A
     * <tt>SynchronousQueue</tt> has no internal capacity.
     * 
     * @param c the collection
     * @return <tt>false</tt> unless given collection is empty
     */
    @Override
    public boolean containsAll(Collection<?> c) {
        return c.isEmpty();
    }

    /**
     * @throws UnsupportedOperationException {@inheritDoc}
     * @throws ClassCastException            {@inheritDoc}
     * @throws NullPointerException          {@inheritDoc}
     * @throws IllegalArgumentException      {@inheritDoc}
     */
    @Override
    @Blocking
    public int drainTo(Collection<? super E> c) {
        if (c == null) {
            throw new NullPointerException();
        }
        if (c == this) {
            throw new IllegalArgumentException();
        }
        int n = 0;
        E e;
        while ((e = poll()) != null) {
            c.add(e);
            ++n;
        }
        return n;
    }

    /**
     * @throws UnsupportedOperationException {@inheritDoc}
     * @throws ClassCastException            {@inheritDoc}
     * @throws NullPointerException          {@inheritDoc}
     * @throws IllegalArgumentException      {@inheritDoc}
     */
    @Override
    @Blocking
    public int drainTo(Collection<? super E> c, int maxElements) {
        if (c == null) {
            throw new NullPointerException();
        }
        if (c == this) {
            throw new IllegalArgumentException();
        }
        int n = 0;
        E e;
        while (n < maxElements && (e = poll()) != null) {
            c.add(e);
            ++n;
        }
        return n;
    }

    /**
     * Always returns <tt>null</tt>. A <tt>SynchronousQueue</tt> does not return
     * elements unless actively waited on.
     * 
     * @return <tt>null</tt>
     */
    @Override
    public E element() {
        return null;
    }

    /**
     * Always returns <tt>true</tt>. A <tt>SynchronousQueue</tt> has no internal
     * capacity.
     * 
     * @return <tt>true</tt>
     */
    @Override
    public boolean isEmpty() {
        return true;
    }

    /**
     * Returns an empty iterator in which <tt>hasNext</tt> always returns
     * <tt>false</tt>.
     * 
     * @return an empty iterator
     */
    @Override
    public Iterator<E> iterator() {
        return new EmptyIterator<E>();
    }

    /**
     * Inserts the specified element into this queue, if another thread is waiting
     * to receive it.
     * 
     * @param e the element to add
     * @return <tt>true</tt> if the element was added to this queue, else
     *         <tt>false</tt>
     * @throws NullPointerException if the specified element is null
     */
    @Override
    public boolean offer(E e) {
        if (e == null) {
            throw new NullPointerException();
        }
        if (waitList.isEmpty()) {
            return false;
        }
        Node node = waitList.getFirst();
        if (node.hasData()) {
            return false;
        }
        // schedule receive callback with result
        waitList.removeFirst();
        endWait(node);
        resume(node.consumer, e);
        return true;
    }

    @Override
    @Blocking
    public boolean offer(E e, long timeout) {
        if (offer(e)) {
            return true;
        }
        if (timeout > 0) {
            addTimeout(addProducer(e), timeout);
        }
        return false;
    }

    /**
     * Always returns <tt>null</tt>. A <tt>SynchronousQueue</tt> does not return
     * elements unless actively waited on.
     * 
     * @return <tt>null</tt>
     */
    @Override
    public E peek() {
        return null;
    }

    /**
     * Retrieves and removes the head of this queue, if another thread is currently
     * making an element available.
     * 
     * @return the head of this queue, or <tt>null</tt> if no element is available.
     */
    @Override
    public E poll() {
        if (waitList.isEmpty()) {
            return null;
        }
        Node node = waitList.getFirst();
        if (node.hasData()) {
            // schedule send callback
            waitList.removeFirst();
            endWait(node);
            resume(node.producer, true);
            return node.data;
        }
        return null;
    }

    @Override
    @Blocking
    public E poll(long timeout) {
        E data = poll();
        if (data == null && timeout > 0) {
            addTimeout(addConsumer(), timeout);
        }
        return data;
    }

    /**
     * Adds the specified element to this queue, waiting if necessary for another
     * thread to receive it.
     * 
     * @throws InterruptedException {@inheritDoc}
     * @throws NullPointerException {@inheritDoc}
     */
    @Override
    @Blocking
    public void put(E data) {
        if (!offer(data)) {
            addProducer(data);
        }
    }

    /**
     * Always returns zero. A <tt>SynchronousQueue</tt> has no internal capacity.
     * 
     * @return zero.
     */
    @Override
    public int remainingCapacity() {
        return 0;
    }

    /**
     * Retrieves and removes the head of this queue. This method differs from
     * {@link #poll poll} only in that it throws an exception if this queue is
     * empty.
     * 
     * <p>
     * This implementation returns the result of <tt>poll</tt> unless the queue is
     * empty.
     * 
     * @return the head of this queue
     * @throws NoSuchElementException if this queue is empty
     */
    @Override
    @Blocking
    public E remove() {
        E x = poll();
        if (x != null) {
            return x;
        } else {
            throw new NoSuchElementException();
        }
    }

    /**
     * Always returns <tt>false</tt>. A <tt>SynchronousQueue</tt> has no internal
     * capacity.
     * 
     * @param o the element to remove
     * @return <tt>false</tt>
     */
    @Override
    public boolean remove(Object o) {
        return false;
    }

    /**
     * Always returns <tt>false</tt>. A <tt>SynchronousQueue</tt> has no internal
     * capacity.
     * 
     * @param c the collection
     * @return <tt>false</tt>
     */
    @Override
    public boolean removeAll(Collection<?> c) {
        return false;
    }

    /**
     * Always returns <tt>false</tt>. A <tt>SynchronousQueue</tt> has no internal
     * capacity.
     * 
     * @param c the collection
     * @return <tt>false</tt>
     */
    @Override
    public boolean retainAll(Collection<?> c) {
        return false;
    }

    /**
     * Always returns zero. A <tt>SynchronousQueue</tt> has no internal capacity.
     * 
     * @return zero.
     */
    @Override
    public int size() {
        return 0;
    }

    /**
     * Retrieves and removes the head of this queue, waiting if necessary for
     * another thread to insert it.
     * 
     * @return the head of this queue
     */
    @Override
    @Blocking
    public E take() {
        E data = poll();
        if (data == null) {
            addConsumer();
        }
        return data;
    }

    /**
     * Returns a zero-length array.
     * 
     * @return a zero-length array
     */
    @Override
    public Object[] toArray() {
        return new Object[0];
    }

    /**
     * Sets the zeroeth element of the specified array to <tt>null</tt> (if the
     * array has non-zero length) and returns it.
     * 
     * @param a the array
     * @return the specified array
     * @throws NullPointerException if the specified array is null
     */
    @Override
    public <T> T[] toArray(T[] a) {
        if (a.length > 0) {
            a[0] = null;
        }
        return a;
    }

    /**
     * Post the event that calls {@link #timedOut(Object)} for the node. Only the entity can post events.
     */
    EventImpl postTimeout(long time, Object node) {
        throw new UnsupportedOperationException();
    }

    private Node addConsumer() {
        var node = new Node();
        node.consumer = controller.swapCaller(null);
        waitList.add(node);
        return node;
    }

    private Node addProducer(E data) {
        var node = new Node();
        node.data = data;
        node.producer = controller.swapCaller(null);
        waitList.add(node);
        return node;
    }

    private void addTimeout(Node node, long timeout) {
        final var now = controller.getCurrentTime();
        if (timeout <= Long.MAX_VALUE - now) {
            node.timer = postTimeout(now + timeout, node);
        }
    }

    private void endWait(Node node) {
        if (node.timer != null) {
            node.timer.cancel();
        }
    }

    private void resume(EventImpl waiter, Object result) {
        waiter.setTime(controller.getCurrentTime());
        waiter.getContinuation().setReturnValue(result);
        controller.post(waiter);
    }

    /**
     * The time limit of the node has passed. Matching the node cancels this event, so it is still waiting.
     */
    @SuppressWarnings("unchecked")
    private void timedOut(Object timedOut) {
        final var node = (Node) timedOut;
        if (waitList.remove(node)) {
            if (node.hasData()) {
                resume(node.producer, false);
            } else {
                resume(node.consumer, null);
            }
        }
    }
}
