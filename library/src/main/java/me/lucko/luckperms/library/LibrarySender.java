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

import me.lucko.luckperms.common.sender.Sender;
import net.kyori.adventure.text.Component;
import net.luckperms.api.util.Tristate;

import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Represents something which is able to execute LuckPerms commands.
 */
public interface LibrarySender {

    /**
     * Creates a sender which has all permissions.
     *
     * @param output accepts the messages sent to the sender
     * @return the sender
     */
    static LibrarySender console(Consumer<Component> output) {
        Objects.requireNonNull(output, "output");
        return new LibrarySender() {
            @Override
            public UUID getUniqueId() {
                return Sender.CONSOLE_UUID;
            }

            @Override
            public String getName() {
                return Sender.CONSOLE_NAME;
            }

            @Override
            public void sendMessage(Component message) {
                output.accept(message);
            }

            @Override
            public Tristate getPermissionValue(String permission) {
                return Tristate.TRUE;
            }

            @Override
            public boolean isConsole() {
                return true;
            }
        };
    }

    /**
     * Gets the unique id of the sender.
     *
     * @return the unique id
     */
    UUID getUniqueId();

    /**
     * Gets the name of the sender, which is shown in the action log.
     *
     * @return the name
     */
    String getName();

    /**
     * Sends a message to the sender. Called once for each line.
     *
     * @param message the message
     */
    void sendMessage(Component message);

    /**
     * Gets the value of a permission for the sender.
     *
     * @param permission the permission
     * @return the value
     */
    Tristate getPermissionValue(String permission);

    /**
     * Gets whether the sender is the console. The console has all permissions.
     *
     * @return if the sender is the console
     */
    default boolean isConsole() {
        return false;
    }

    /**
     * Gets the locale messages to the sender are translated to.
     *
     * @return the locale
     */
    default Locale getLocale() {
        return Locale.getDefault();
    }

    /**
     * Makes the sender execute a command of the application. Ignored by default.
     *
     * @param command the command
     */
    default void performCommand(String command) {

    }
}
