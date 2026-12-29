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

import net.luckperms.api.context.ContextCalculator;
import net.luckperms.api.platform.PlayerAdapter;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * An instance of LuckPerms running inside of an application which has its own players.
 *
 * <blockquote><pre>
 *     PlayerLuckPermsLibrary&lt;MyPlayer&gt; luckPerms = LuckPermsLibrary.builder()
 *             .dataDirectory(Paths.get("luckperms"))
 *             .start(PlayerPlatform.of(MyPlayer.class, MyPlayer::getUniqueId, MyPlayer::getName));
 *
 *     luckPerms.registerContextCalculator(ContextCalculator.forSingleContext("world", MyPlayer::getWorldName));
 *
 *     // when a player connects
 *     UserSession session = luckPerms.openPlayerSession(player).join();
 *
 *     // while the player is connected
 *     session.hasPermission("some.permission");
 *     session.getMetaValue("max-homes", Integer::parseInt).orElse(1);
 *
 *     // when the player disconnects
 *     session.close();
 * </pre></blockquote>
 *
 * <p>If the player type has a hasPermission method of its own, then it can be implemented by keeping the session in the
 * player and calling {@link UserSession#hasPermission(String)}.</p>
 *
 * @param <P> the player type
 */
public final class PlayerLuckPermsLibrary<P> extends LuckPermsLibrary {
    private final LPLibraryBootstrap<P> bootstrap;

    PlayerLuckPermsLibrary(LPLibraryBootstrap<P> bootstrap) {
        super(bootstrap);
        this.bootstrap = bootstrap;
    }

    /**
     * Opens a session for a player, which keeps their data loaded and up-to-date until the session is closed.
     *
     * <p>Any number of sessions can be open for the same player, the data stays loaded until all of them are closed.
     * If the sessions were opened with different player instances, then each session uses the contexts of its own.
     * The most recent one is used where LuckPerms only knows the unique id.</p>
     *
     * <p>The username is saved if the {@link PlayerPlatform#getUsername(Object) platform} provides one.</p>
     *
     * @param player the player
     * @return the session, once the data is loaded. Fails with an {@link IllegalArgumentException} if the username is not
     *         valid
     */
    public CompletableFuture<UserSession> openPlayerSession(P player) {
        Objects.requireNonNull(player, "player");
        return submit(() -> {
            PlayerPlatform<P> platform = this.bootstrap.getPlatform();
            return this.bootstrap.getSessionManager().openSession(platform.getUniqueId(player), platform.getUsername(player), player);
        });
    }

    /**
     * Gets the user for a player who has an open session, using the current contexts of the player.
     *
     * @param player the player
     * @return the user
     * @throws IllegalStateException if the data of the player is not loaded
     */
    public LibraryUser getUser(P player) {
        PlayerAdapter<P> adapter = getPlayerAdapter();
        return new LibraryUser(adapter.getUser(player), () -> adapter.getQueryOptions(player));
    }

    /**
     * Gets the {@link PlayerAdapter} for the player type.
     *
     * @return the player adapter
     */
    public PlayerAdapter<P> getPlayerAdapter() {
        return getApi().getPlayerAdapter(this.bootstrap.getPlatform().getPlayerClass());
    }

    /**
     * Registers a context calculator for players.
     *
     * @param calculator the calculator
     */
    public void registerContextCalculator(ContextCalculator<? super P> calculator) {
        getApi().getContextManager().registerCalculator(calculator);
    }

    /**
     * Executes a LuckPerms command as a player.
     *
     * @param player the player, who needs to have an open session
     * @param command the command, without the name of the LuckPerms command
     * @return a future which completes when the command has been executed
     */
    public CompletableFuture<Void> executePlayerCommand(P player, String command) {
        return executeCommand(this.bootstrap.getPlugin().createPlayerSender(player), command);
    }

    /**
     * Gets the suggestions for a partial LuckPerms command, for a player.
     *
     * @param player the player, who needs to have an open session
     * @param command the partial command, without the name of the LuckPerms command
     * @return the suggestions
     */
    public List<String> tabCompletePlayerCommand(P player, String command) {
        return tabCompleteCommand(this.bootstrap.getPlugin().createPlayerSender(player), command);
    }
}
