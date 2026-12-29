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
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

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
    /** How long to wait for changes to be saved before LuckPerms is stopped */
    private static final long PENDING_CHANGES_TIMEOUT_SECONDS = 10;

    private final LPLibraryBootstrap<?> bootstrap;

    /** Completes when LuckPerms has stopped, null if it is running. */
    private volatile @Nullable CompletableFuture<Void> closeFuture = null;
    /** The thread which is stopping LuckPerms */
    private volatile @Nullable Thread closeThread = null;

    /** Completed when the change is saved */
    private final Set<CompletableFuture<Void>> pendingChanges = ConcurrentHashMap.newKeySet();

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
        if (this.closeFuture != null) {
            throw new IllegalStateException("LuckPerms is not running");
        }
    }

    /**
     * Starts an asynchronous action. If this is not possible, then the future fails instead of throwing an exception.
     */
    <T> CompletableFuture<T> submit(Supplier<CompletableFuture<T>> action) {
        try {
            ensureRunning();
            return action.get();
        } catch (RejectedExecutionException e) {
            return CompletableFuture.failedFuture(new IllegalStateException("LuckPerms is not running", e));
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    /**
     * Makes failures caused by stopping LuckPerms recognisable.
     */
    private <T> CompletableFuture<T> explainFailure(CompletableFuture<T> future) {
        return future.handle((result, e) -> {
            if (e == null) {
                return result;
            }
            Throwable cause = e instanceof CompletionException && e.getCause() != null ? e.getCause() : e;
            if (this.closeFuture != null && cause.getClass() != IllegalStateException.class) {
                cause = new IllegalStateException("LuckPerms is not running", cause);
            }
            throw new CompletionException(cause);
        });
    }

    /**
     * Gets if the current thread is one of the threads LuckPerms uses to execute asynchronous tasks. Among others, this is
     * the case for actions passed to {@link #modifyUser(UUID, Consumer)}, and for callbacks of futures and events which don't
     * use an executor of the application.
     *
     * <p>It is not possible to wait until LuckPerms has stopped on such a thread, see {@link #close()}.</p>
     *
     * @return true if this is a thread of LuckPerms
     */
    public boolean isWorkerThread() {
        return this.bootstrap.isWorkerThread() || Thread.currentThread() == this.closeThread;
    }

    /**
     * Gets the LuckPerms API.
     *
     * @return the api
     * @throws IllegalStateException if LuckPerms is not running anymore
     */
    public LuckPerms getApi() {
        ensureRunning();
        return this.bootstrap.getPlugin().getApiProvider();
    }

    /**
     * Gets the name of the storage which is being used, for example "MariaDB".
     *
     * @return the name of the storage
     */
    public String getStorageName() {
        ensureRunning();
        return this.bootstrap.getPlugin().getStorage().getName();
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
        Objects.requireNonNull(uniqueId, "uniqueId");
        return submit(() -> explainFailure(getApi().getUserManager().loadUser(uniqueId).thenApply(user -> new LibraryUser(user, user::getQueryOptions))));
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
        Objects.requireNonNull(uniqueId, "uniqueId");
        Objects.requireNonNull(action, "action");

        // added before checking if LuckPerms is running, because close() could be called at the same time
        CompletableFuture<Void> pending = new CompletableFuture<>();
        this.pendingChanges.add(pending);

        CompletableFuture<Void> future = submit(() -> {
            LuckPerms api = getApi();
            AtomicReference<User> modified = new AtomicReference<>();
            return explainFailure(api.getUserManager().modifyUser(uniqueId, user -> {
                action.accept(user);
                modified.set(user);
            }).thenRun(() -> api.getMessagingService().ifPresent(service -> service.pushUserUpdate(modified.get()))));
        });
        future.whenComplete((result, e) -> {
            this.pendingChanges.remove(pending);
            pending.complete(null);
        });
        return future;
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
        Objects.requireNonNull(uniqueId, "uniqueId");
        return submit(() -> this.bootstrap.getSessionManager().openSession(uniqueId, null, null));
    }

    /**
     * Opens a session for a user, and saves their username.
     *
     * <p>LuckPerms uses the saved username to find users by name, for example in commands. A username can only belong to one
     * user in the storage. If another user has the same one, then it is taken away from them. Use {@link #openSession(UUID)}
     * if this is not wanted, for example because the storage is shared with a Minecraft server, and the usernames of this
     * application are not the ones of Minecraft accounts.</p>
     *
     * @param uniqueId the unique id of the user
     * @param username the current username of the user, with a length of up to 16 characters
     * @return the session, once the data is loaded. Fails with an {@link IllegalArgumentException} if the username is not
     *         valid
     * @see #openSession(UUID)
     */
    public CompletableFuture<UserSession> openSession(UUID uniqueId, String username) {
        Objects.requireNonNull(uniqueId, "uniqueId");
        Objects.requireNonNull(username, "username");
        return submit(() -> this.bootstrap.getSessionManager().openSession(uniqueId, username, null));
    }

    /**
     * Executes a LuckPerms command.
     *
     * @param sender the sender of the command
     * @param command the command, without the name of the LuckPerms command
     * @return a future which completes when the command has been executed
     */
    public CompletableFuture<Void> executeCommand(LibrarySender sender, String command) {
        Objects.requireNonNull(sender, "sender");
        Objects.requireNonNull(command, "command");
        return submit(() -> {
            LPLibraryPlugin<?> plugin = this.bootstrap.getPlugin();
            CommandManager commandManager = plugin.getCommandManager();
            return explainFailure(commandManager.executeCommand(plugin.getSenderFactory().wrap(sender), this.bootstrap.getCommandLabel(), ArgumentTokenizer.EXECUTE.tokenizeInput(command)));
        });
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
     * Stops LuckPerms, and waits until this is done. All open sessions are closed.
     *
     * <p>Changes which were started using {@link #modifyUser(UUID, Consumer)} before are still saved, if this is possible
     * within a few seconds.</p>
     *
     * <p>This usually doesn't take long, but it can take more than two minutes if something is blocking LuckPerms. Use
     * {@link #close(Duration)} to limit the time.</p>
     *
     * <p>If this is called by a {@link #isWorkerThread() thread of LuckPerms}, then it only starts to stop LuckPerms, because
     * it is not possible to wait until this thread is finished.</p>
     */
    @Override
    public void close() {
        CompletableFuture<Void> future = new CompletableFuture<>();
        if (!startClosing(future)) {
            future = Objects.requireNonNull(this.closeFuture);
            if (!isWorkerThread()) {
                await(future, null);
            }
            return;
        }

        if (isWorkerThread()) {
            closeInBackground(future);
        } else {
            close(future);
            await(future, null);
        }
    }

    /**
     * Stops LuckPerms, and waits up to the given time until this is done. All open sessions are closed.
     *
     * <p>If the time is not sufficient, then LuckPerms continues to stop in the background, which doesn't prevent the
     * application from exiting.</p>
     *
     * @param timeout the maximum time to wait
     * @return true if LuckPerms has stopped, false if it is still stopping. If the method is called by a
     *         {@link #isWorkerThread() thread of LuckPerms}, then it doesn't wait and always returns false.
     * @see #close()
     */
    public boolean close(Duration timeout) {
        Objects.requireNonNull(timeout, "timeout");
        CompletableFuture<Void> future = new CompletableFuture<>();
        if (startClosing(future)) {
            closeInBackground(future);
        } else {
            future = Objects.requireNonNull(this.closeFuture);
        }
        return !isWorkerThread() && await(future, timeout);
    }

    private synchronized boolean startClosing(CompletableFuture<Void> future) {
        if (this.closeFuture != null) {
            return false;
        }
        this.closeFuture = future;
        return true;
    }

    private void closeInBackground(CompletableFuture<Void> future) {
        Thread thread = new Thread(() -> close(future), "luckperms-shutdown");
        thread.setDaemon(true);
        thread.start();
    }

    private void close(CompletableFuture<Void> future) {
        this.closeThread = Thread.currentThread();
        try {
            awaitPendingChanges();
            this.bootstrap.onDisable();
            this.closeThread = null;
            future.complete(null);
        } catch (Throwable e) {
            this.closeThread = null;
            future.completeExceptionally(e);
        }
    }

    private void awaitPendingChanges() {
        CompletableFuture<?>[] pending = this.pendingChanges.toArray(new CompletableFuture<?>[0]);
        try {
            CompletableFuture.allOf(pending).get(PENDING_CHANGES_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            this.bootstrap.getPluginLogger().warn("Unable to wait any longer for changes of users to be saved. " + this.pendingChanges.size() + " of them might be lost.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException e) {
            throw new AssertionError(e); // always completed normally
        }
    }

    private static boolean await(CompletableFuture<Void> future, @Nullable Duration timeout) {
        try {
            if (timeout == null) {
                future.join();
            } else {
                future.get(timeout.toNanos(), TimeUnit.NANOSECONDS);
            }
            return true;
        } catch (TimeoutException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException | CompletionException e) {
            throw new IllegalStateException("Error whilst stopping LuckPerms", e.getCause());
        }
    }
}
