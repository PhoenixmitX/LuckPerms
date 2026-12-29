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

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import me.lucko.luckperms.common.storage.misc.DataConstraints;
import me.lucko.luckperms.common.util.ImmutableCollectors;
import net.luckperms.api.model.user.User;
import net.luckperms.api.query.QueryOptions;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Keeps track of the open {@link UserSession}s.
 *
 * <p>A user is regarded as being online for as long as they have at least one open session.</p>
 *
 * @param <P> the player type
 */
final class UserSessionManager<P> {
    private final LPLibraryPlugin<P> plugin;

    /** The open sessions of each user, in the order they were opened. The lists are never empty. */
    private final Map<UUID, ImmutableList<Entry<P>>> sessions = new ConcurrentHashMap<>();
    private volatile boolean closed = false;

    UserSessionManager(LPLibraryPlugin<P> plugin) {
        this.plugin = plugin;
    }

    CompletableFuture<UserSession> openSession(UUID uniqueId, @Nullable String username, @Nullable P player) {
        Objects.requireNonNull(uniqueId, "uniqueId");
        if (username != null && !DataConstraints.PLAYER_USERNAME_TEST_LENIENT.test(username)) {
            throw new IllegalArgumentException("Invalid username, it needs to have between 1 and " + DataConstraints.MAX_PLAYER_USERNAME_LENGTH + " characters: '" + username + "'");
        }

        // add the entry before loading the data, so it can't be unloaded in the meantime
        Entry<P> entry = new Entry<>(username, player);
        this.sessions.merge(uniqueId, ImmutableList.of(entry), (a, b) -> ImmutableList.<Entry<P>>builder().addAll(a).addAll(b).build());

        // checked after adding it, because close() could be called at the same time
        if (this.closed) {
            this.sessions.remove(uniqueId);
            throw new IllegalStateException("LuckPerms is not running");
        }

        CompletableFuture<UserSession> future = CompletableFuture.supplyAsync(() -> {
            try {
                User user = this.plugin.getConnectionListener().handleOpen(uniqueId, username).getApiProxy();
                Supplier<QueryOptions> queryOptions = player == null
                        ? user::getQueryOptions
                        : () -> this.plugin.getContextManager().getQueryOptions(player);
                return new UserSession(user, queryOptions, () -> closeSession(uniqueId, entry));
            } catch (Throwable e) {
                closeSession(uniqueId, entry);
                if (this.closed) {
                    throw new IllegalStateException("LuckPerms is not running", e);
                }
                throw e;
            }
        }, this.plugin.getBootstrap().getScheduler().async());

        // if the future is cancelled, then there is no session which could be closed
        future.whenComplete((session, e) -> {
            if (e != null) {
                closeSession(uniqueId, entry);
            }
        });
        return future;
    }

    private void closeSession(UUID uniqueId, Entry<P> entry) {
        this.sessions.computeIfPresent(uniqueId, (id, entries) -> {
            if (!entries.contains(entry)) {
                return entries; // already closed
            }

            ImmutableList<Entry<P>> remaining = entries.stream().filter(e -> e != entry).collect(ImmutableCollectors.toList());
            if (!remaining.isEmpty()) {
                return remaining;
            }

            this.plugin.getConnectionListener().handleDisconnect(id);
            return null;
        });
    }

    void close() {
        this.closed = true;
        this.sessions.clear();
    }

    boolean hasSession(UUID uniqueId) {
        return this.sessions.containsKey(uniqueId);
    }

    Set<UUID> getUniqueIds() {
        return ImmutableSet.copyOf(this.sessions.keySet());
    }

    /**
     * Gets the most recent player instance of each user.
     *
     * @return the players
     */
    Stream<P> getPlayers() {
        return this.sessions.values().stream().map(UserSessionManager::latestPlayer).filter(Objects::nonNull);
    }

    Optional<P> getPlayer(UUID uniqueId) {
        List<Entry<P>> entries = this.sessions.get(uniqueId);
        return entries == null ? Optional.empty() : Optional.ofNullable(latestPlayer(entries));
    }

    Set<String> getUsernames() {
        return this.sessions.values().stream().map(UserSessionManager::latestUsername).filter(Objects::nonNull).collect(Collectors.toSet());
    }

    Optional<String> lookupUsername(UUID uniqueId) {
        List<Entry<P>> entries = this.sessions.get(uniqueId);
        return entries == null ? Optional.empty() : Optional.ofNullable(latestUsername(entries));
    }

    Optional<UUID> lookupUniqueId(String username) {
        return this.sessions.entrySet().stream()
                .filter(e -> username.equalsIgnoreCase(latestUsername(e.getValue())))
                .map(Map.Entry::getKey)
                .findFirst();
    }

    private static <P> @Nullable P latestPlayer(List<Entry<P>> entries) {
        return entries.stream().map(e -> e.player).filter(Objects::nonNull).reduce((a, b) -> b).orElse(null);
    }

    private static <P> @Nullable String latestUsername(List<Entry<P>> entries) {
        return entries.stream().map(e -> e.username).filter(Objects::nonNull).reduce((a, b) -> b).orElse(null);
    }

    private static final class Entry<P> {
        private final @Nullable String username;
        private final @Nullable P player;

        private Entry(@Nullable String username, @Nullable P player) {
            this.username = username;
            this.player = player;
        }
    }
}
