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

package me.lucko.luckperms.library;

import com.github.benmanes.caffeine.cache.LoadingCache;
import me.lucko.luckperms.common.context.manager.ContextManagerBase;
import me.lucko.luckperms.common.util.CaffeineFactory;
import net.luckperms.api.query.QueryOptions;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

public class LibraryContextManager<P> extends ContextManagerBase<P, P> {
    private final PlayerPlatform<P> platform;

    // weak keys are compared by identity. a user can have multiple sessions with different contexts, but the application
    // might consider their players to be equal
    private final LoadingCache<P, QueryOptions> contextsCache = CaffeineFactory.newBuilder()
            .weakKeys()
            .expireAfterWrite(50, TimeUnit.MILLISECONDS)
            .build(this::calculate);

    public LibraryContextManager(LPLibraryPlugin<P> plugin, PlayerPlatform<P> platform) {
        super(plugin, platform.getPlayerClass(), platform.getPlayerClass());
        this.platform = platform;
    }

    @Override
    public UUID getUniqueId(P player) {
        return this.platform.getUniqueId(player);
    }

    @Override
    public QueryOptions getQueryOptions(P player) {
        return this.contextsCache.get(player);
    }

    @Override
    public void invalidateCache(P player) {
        this.contextsCache.invalidate(player);
    }
}
