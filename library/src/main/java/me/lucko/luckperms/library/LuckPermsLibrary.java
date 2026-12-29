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

import me.lucko.luckperms.common.command.CommandManager;
import me.lucko.luckperms.common.command.utils.ArgumentTokenizer;
import net.kyori.adventure.text.Component;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.model.user.User;
import net.luckperms.api.model.user.UserManager;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * An instance of LuckPerms running inside of another application.
 *
 * <p>For an application which only needs to look up or modify permissions data:</p>
 * <blockquote><pre>
 *     LuckPermsLibrary luckPerms = LuckPermsLibrary.builder()
 *             .dataDirectory(Paths.get("luckperms"))
 *             .setting(ConfigKeys.STORAGE_METHOD, StorageType.MARIADB)
 *             .setting(ConfigKeys.DATABASE_VALUES, new StorageCredentials(address, database, username, password))
 *             .start();
 *
 *     luckPerms.loadUser(uniqueId).thenAccept(user -&gt; {
 *         if (user.hasPermission("some.permission")) {
 *             // ...
 *         }
 *     });
 * </pre></blockquote>
 *
 * <p>For an application which has its own players, see {@link LuckPermsLibraryBuilder#start(PlayerPlatform)}.</p>
 *
 * <p>Only one instance can be running at a time.</p>
 *
 * <p>LuckPerms does not download any dependencies when it is used as a library, only translations. The optional ones, for
 * example the database driver and HikariCP, need to be added to the application. If one is missing, then the exception
 * thrown on start contains its name. An application which already has a connection pool can use it for LuckPerms too, see
 * {@link LuckPermsLibraryBuilder#dataSource(javax.sql.DataSource)}.</p>
 */
public class LuckPermsLibrary implements AutoCloseable {
    private final LPLibraryBootstrap<?> bootstrap;
    private volatile boolean closed = false;

    LuckPermsLibrary(LPLibraryBootstrap<?> bootstrap) {
        this.bootstrap = bootstrap;
    }

    /**
     * Creates a new builder.
     *
     * @return a builder
     */
    public static LuckPermsLibraryBuilder builder() {
        return new LuckPermsLibraryBuilder();
    }

    LPLibraryBootstrap<?> getBootstrap() {
        return this.bootstrap;
    }

    void ensureRunning() {
        if (this.closed) {
            throw new IllegalStateException("LuckPerms is not running");
        }
    }

    /**
     * Gets the LuckPerms API.
     *
     * @return the api
     */
    public LuckPerms getApi() {
        ensureRunning();
        return this.bootstrap.getPlugin().getApiProvider();
    }

    /**
     * Loads a user, for a one-off lookup.
     *
     * <p>The data is unloaded again after a short time. Use {@link #openSession(UUID)} for users who are active for
     * longer.</p>
     *
     * @param uniqueId the unique id of the user
     * @return the user
     */
    public CompletableFuture<LibraryUser> loadUser(UUID uniqueId) {
        return getApi().getUserManager().loadUser(uniqueId).thenApply(user -> new LibraryUser(user, user::getQueryOptions));
    }

    /**
     * Changes the data of a user, saves it, and informs other servers which use the same storage about the change.
     *
     * <p>For example, to add a user to a group:</p>
     * <blockquote><pre>
     *     modifyUser(uniqueId, user -&gt; user.data().add(InheritanceNode.builder("vip").build()));
     * </pre></blockquote>
     *
     * <p>In contrast, {@link UserManager#modifyUser(UUID, Consumer)} does not inform other servers.</p>
     *
     * @param uniqueId the unique id of the user
     * @param action the action to apply to the user
     * @return a future which completes when the changes are saved
     */
    public CompletableFuture<Void> modifyUser(UUID uniqueId, Consumer<? super User> action) {
        LuckPerms api = getApi();
        AtomicReference<User> modified = new AtomicReference<>();
        return api.getUserManager().modifyUser(uniqueId, user -> {
            action.accept(user);
            modified.set(user);
        }).thenRun(() -> api.getMessagingService().ifPresent(service -> service.pushUserUpdate(modified.get())));
    }

    /**
     * Opens a session for a user, which keeps their data loaded and up-to-date until the session is closed.
     *
     * <p>Any number of sessions can be open for the same user, the data stays loaded until all of them are closed.</p>
     *
     * @param uniqueId the unique id of the user
     * @return the session, once the data is loaded
     */
    public CompletableFuture<UserSession> openSession(UUID uniqueId) {
        ensureRunning();
        return this.bootstrap.getSessionManager().openSession(uniqueId, null, null);
    }

    /**
     * Opens a session for a user, and saves their username.
     *
     * <p>LuckPerms uses the saved username to find users by name, for example in commands.</p>
     *
     * @param uniqueId the unique id of the user
     * @param username the current username of the user
     * @return the session, once the data is loaded
     * @see #openSession(UUID)
     */
    public CompletableFuture<UserSession> openSession(UUID uniqueId, String username) {
        ensureRunning();
        return this.bootstrap.getSessionManager().openSession(uniqueId, username, null);
    }

    /**
     * Executes a LuckPerms command.
     *
     * @param sender the sender of the command
     * @param command the command, without the name of the LuckPerms command
     * @return a future which completes when the command has been executed
     */
    public CompletableFuture<Void> executeCommand(LibrarySender sender, String command) {
        ensureRunning();
        LPLibraryPlugin<?> plugin = this.bootstrap.getPlugin();
        CommandManager commandManager = plugin.getCommandManager();
        return commandManager.executeCommand(plugin.getSenderFactory().wrap(sender), this.bootstrap.getCommandLabel(), ArgumentTokenizer.EXECUTE.tokenizeInput(command));
    }

    /**
     * Executes a LuckPerms command with all permissions.
     *
     * @param command the command, without the name of the LuckPerms command
     * @param output accepts the messages sent in response to the command
     * @return a future which completes when the command has been executed
     */
    public CompletableFuture<Void> executeConsoleCommand(String command, Consumer<Component> output) {
        return executeCommand(LibrarySender.console(output), command);
    }

    /**
     * Gets the suggestions for a partial LuckPerms command.
     *
     * @param sender the sender of the command
     * @param command the partial command, without the name of the LuckPerms command
     * @return the suggestions
     */
    public List<String> tabCompleteCommand(LibrarySender sender, String command) {
        ensureRunning();
        LPLibraryPlugin<?> plugin = this.bootstrap.getPlugin();
        CommandManager commandManager = plugin.getCommandManager();
        return commandManager.tabCompleteCommand(plugin.getSenderFactory().wrap(sender), ArgumentTokenizer.TAB_COMPLETE.tokenizeInput(command));
    }

    /**
     * Stops LuckPerms. All open sessions are closed.
     */
    @Override
    public synchronized void close() {
        if (!this.closed) {
            this.closed = true;
            this.bootstrap.onDisable();
        }
    }
}
