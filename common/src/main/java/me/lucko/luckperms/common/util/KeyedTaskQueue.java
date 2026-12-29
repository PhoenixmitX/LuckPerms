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

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Executes asynchronous tasks with the same key one after another, in the order they were submitted.
 *
 * @param <K> the key type
 */
public final class KeyedTaskQueue<K> {

    /** Completed when the last task submitted for the key has finished */
    private final Map<K, CompletableFuture<Void>> tails = new ConcurrentHashMap<>();

    /**
     * Submits a task.
     *
     * @param key the key
     * @param task starts the task
     * @param <T> the result type
     * @return the result of the task
     */
    public <T> CompletableFuture<T> submit(K key, Supplier<CompletableFuture<T>> task) {
        CompletableFuture<Void> finished = new CompletableFuture<>();
        CompletableFuture<Void> previous = this.tails.put(key, finished);

        CompletableFuture<T> result;
        try {
            result = previous == null ? task.get() : previous.thenCompose(v -> task.get());
        } catch (Throwable e) {
            finish(key, finished);
            throw e;
        }
        return result.whenComplete((r, e) -> finish(key, finished));
    }

    private void finish(K key, CompletableFuture<Void> finished) {
        this.tails.remove(key, finished);
        finished.complete(null);
    }

}
