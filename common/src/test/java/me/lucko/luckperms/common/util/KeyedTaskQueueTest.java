/*
 * This file is part of LuckPerms, licensed under the MIT License.
 *
 *  Copyright (c) lucko (Luck) <luck@lucko.me>
 *  Copyright (c) contributors
 *
 *  Permission is hereby granted, free of charge, to any person obtaining a copy
 *  of this software and associated documentation files (the "Software"), to deal
 *  in the Software without restriction, including without limitation the rights
 *  to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 *  copies of the Software, and to permit persons to whom the Software is
 *  furnished to do so, subject to the following conditions:
 *
 *  The above copyright notice and this permission notice shall be included in all
 *  copies or substantial portions of the Software.
 *
 *  THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 *  IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 *  FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 *  AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 *  LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 *  OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 *  SOFTWARE.
 */

package me.lucko.luckperms.common.util;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class KeyedTaskQueueTest {

    private final KeyedTaskQueue<String> queue = new KeyedTaskQueue<>();
    private final List<String> started = new ArrayList<>();

    private CompletableFuture<Void> submit(String key, String name, CompletableFuture<Void> task) {
        return this.queue.submit(key, () -> {
            this.started.add(name);
            return task;
        });
    }

    @Test
    public void testOrder() {
        CompletableFuture<Void> a1 = new CompletableFuture<>();
        CompletableFuture<Void> a2 = new CompletableFuture<>();

        submit("a", "a1", a1);
        CompletableFuture<Void> result = submit("a", "a2", a2);
        submit("b", "b1", new CompletableFuture<>());
        assertEquals(List.of("a1", "b1"), this.started); // other keys don't have to wait

        a1.complete(null);
        assertEquals(List.of("a1", "b1", "a2"), this.started);
        assertFalse(result.isDone());

        a2.complete(null);
        assertTrue(result.isDone());
    }

    @Test
    public void testFailedTaskDoesNotAffectOthers() {
        CompletableFuture<Void> a1 = new CompletableFuture<>();
        CompletableFuture<Void> result1 = submit("a", "a1", a1);
        CompletableFuture<Void> result2 = submit("a", "a2", CompletableFuture.completedFuture(null));

        a1.completeExceptionally(new IllegalStateException());
        assertTrue(result1.isCompletedExceptionally());
        assertTrue(result2.isDone());
        assertFalse(result2.isCompletedExceptionally());

        // the task itself can't be started
        assertThrows(IllegalStateException.class, () -> this.queue.submit("a", () -> {
            throw new IllegalStateException();
        }));
        assertTrue(submit("a", "a3", CompletableFuture.completedFuture(null)).isDone());
    }
}
