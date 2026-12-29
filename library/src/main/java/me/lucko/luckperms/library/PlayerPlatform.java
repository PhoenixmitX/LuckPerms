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

import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;

/**
 * Describes the players of the application to LuckPerms.
 *
 * @param <P> the player type
 */
public interface PlayerPlatform<P> {

    /**
     * Creates a {@link PlayerPlatform} for an application which doesn't let players execute LuckPerms commands.
     *
     * @param playerClass the class used to represent players
     * @param uniqueIdFunction gets the unique id of a player
     * @param usernameFunction gets the username of a player, see {@link #getUsername(Object)}
     * @param <P> the player type
     * @return the platform
     */
    static <P> PlayerPlatform<P> of(Class<P> playerClass, Function<? super P, UUID> uniqueIdFunction, Function<? super P, ? extends @Nullable String> usernameFunction) {
        Objects.requireNonNull(playerClass, "playerClass");
        Objects.requireNonNull(uniqueIdFunction, "uniqueIdFunction");
        Objects.requireNonNull(usernameFunction, "usernameFunction");
        return new PlayerPlatform<P>() {
            @Override
            public Class<P> getPlayerClass() {
                return playerClass;
            }

            @Override
            public UUID getUniqueId(P player) {
                return uniqueIdFunction.apply(player);
            }

            @Override
            public @Nullable String getUsername(P player) {
                return usernameFunction.apply(player);
            }
        };
    }

    /**
     * Creates a {@link PlayerPlatform} for an application which doesn't let players execute LuckPerms commands, and
     * doesn't want LuckPerms to save their usernames.
     *
     * @param playerClass the class used to represent players
     * @param uniqueIdFunction gets the unique id of a player
     * @param <P> the player type
     * @return the platform
     * @see #getUsername(Object)
     */
    static <P> PlayerPlatform<P> of(Class<P> playerClass, Function<? super P, UUID> uniqueIdFunction) {
        return of(playerClass, uniqueIdFunction, player -> null);
    }

    /**
     * Gets the class used to represent players.
     *
     * @return the player class
     */
    Class<P> getPlayerClass();

    /**
     * Gets the unique id of a player.
     *
     * @param player the player
     * @return the unique id
     */
    UUID getUniqueId(P player);

    /**
     * Gets the username of a player.
     *
     * <p>The username is saved when a session is opened for the player, and is used to find users by name. A username can
     * only belong to one user in the storage. If another user has the same one, then it is taken away from them.</p>
     *
     * <p>Return null if this is not wanted, for example because the storage is shared with a Minecraft server, and the
     * usernames of this application are not the ones of Minecraft accounts.</p>
     *
     * @param player the player
     * @return the username with a length of up to 16 characters, or null if LuckPerms should not save it
     */
    @Nullable String getUsername(P player);

    /**
     * Gets the locale messages to a player are translated to.
     *
     * @param player the player
     * @return the locale
     */
    default Locale getLocale(P player) {
        return Locale.getDefault();
    }

    /**
     * Sends a message to a player.
     *
     * <p>Used to respond to commands, and for the notifications which are sent to players with permission to receive
     * them. Messages are ignored by default.</p>
     *
     * @param player the player
     * @param message the message
     */
    default void sendMessage(P player, Component message) {

    }

    /**
     * Makes a player execute a command of the application.
     *
     * <p>Used by the "/lp verbose command" command. Ignored by default.</p>
     *
     * @param player the player
     * @param command the command
     */
    default void performCommand(P player, String command) {

    }
}
