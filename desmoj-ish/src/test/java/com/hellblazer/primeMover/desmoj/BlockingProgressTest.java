// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hellblazer.primeMover.desmoj;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BlockingProgressTest extends ModelTest {
    // All orders of one or two pairs, starting both empty and full.
    @ParameterizedTest
    @ValueSource(strings = {"PT", "TP", "PPTT", "PTPT", "PTTP", "TPPT", "TPTP", "TTPP"})
    void aBinCompletesEveryBalancedOrderAtTimeZero(String order) throws Exception {
        var empty = new Bin<Integer>(1);
        var full = new Bin<Integer>(1);
        assertTrue(full.offer(-1));
        var fromEmpty = transfers(empty, order);
        var fromFull = transfers(full, order);
        controller.eventLoop();

        assertEquals(2 * order.length(), seen.size(), seen::toString);
        assertEquals(0, controller.getSimulationEnd());
        assertTrue(empty.isEmpty());
        assertTrue(full.isFull());
        var expected = order.length() == 2 ? List.of(0) : List.of(0, 1);
        assertEquals(expected, fromEmpty);
        fromFull.add(full.poll());
        assertEquals(-1, fromFull.removeFirst());
        assertEquals(expected, fromFull);
    }

    private List<Integer> transfers(Bin<Integer> bin, String order) {
        var taken = new ArrayList<Integer>();
        int next = 0;
        for (char operation : order.toCharArray()) {
            if (operation == 'P') {
                int item = next++;
                at(0, "put " + item, () -> bin.put(item));
            } else {
                at(0, "take", () -> taken.add(bin.take()));
            }
        }
        return taken;
    }

    @ParameterizedTest
    @ValueSource(strings = {"1 -1", "-1 1", "2 -1 -1", "-1 2 -1", "-1 -1 2", "-2 1 1", "1 -2 1", "1 1 -2"})
    void stockCompletesBothSingleAndSplitTransfersAtTimeZero(String order) throws Exception {
        var changes = order.split(" ");
        int capacity = changes.length - 1;
        var empty = new Stock(capacity, 0);
        var full = new Stock(capacity, capacity);
        for (var stock : List.of(empty, full)) {
            for (String change : changes) {
                int quantity = Integer.parseInt(change);
                if (quantity > 0) {
                    at(0, change, () -> stock.deposit(quantity));
                } else {
                    at(0, change, () -> stock.withdraw(-quantity));
                }
            }
        }
        controller.eventLoop();

        assertEquals(2 * changes.length, seen.size(), seen::toString);
        assertEquals(0, controller.getSimulationEnd());
        assertEquals(0, empty.level());
        assertEquals(capacity, full.level());
    }

    @Test
    void resetPreservesHeldUnitsAndPendingRequests() throws Exception {
        var resource = new Resource(2);
        use(resource, 0, "both", 2, 0, 15);
        use(resource, 5, "one", 1, 0, 5);
        at(10, () -> {
            resource.reset();
            assertEquals(0, resource.available());
            assertEquals(1, resource.waiting());
            assertEquals(0, resource.waits().count());
        });
        controller.eventLoop();

        assertEquals(List.of("both @ 0", "one @ 15"), seen);
        assertEquals(2, resource.available());
        assertEquals(1, resource.waits().count());
        assertEquals(10.0, resource.waits().mean());
        assertEquals(0.75, resource.utilization());
        assertEquals(0.5, resource.statistics().get("averageWaiting"));
    }

    @Test
    void resetStartsANewLengthAverageWhileEntriesStayInTheQueue() {
        var queue = new ProcessQueue<String>();
        queue.enqueue("first");
        queue.enqueue("second");
        controller.setCurrentTime(10);
        queue.reset();
        assertEquals(2.0, queue.length().max());
        controller.setCurrentTime(15);
        assertEquals("first", queue.dequeue());
        controller.setCurrentTime(20);
        assertEquals("second", queue.dequeue());
        assertEquals(0.0, queue.length().value());
        assertEquals(1.5, queue.length().mean());
        assertEquals(17.5, queue.waits().mean());
    }
}
