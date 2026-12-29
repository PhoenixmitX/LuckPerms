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

import com.google.common.collect.ImmutableMap;
import me.lucko.luckperms.common.config.generic.key.ConfigKey;
import me.lucko.luckperms.common.messaging.InternalMessagingService;
import me.lucko.luckperms.common.plugin.bootstrap.LuckPermsBootstrap;
import me.lucko.luckperms.common.plugin.classpath.ClassPathAppender;
import me.lucko.luckperms.common.plugin.logging.PluginLogger;
import me.lucko.luckperms.common.plugin.scheduler.JavaSchedulerAdapter;
import me.lucko.luckperms.common.plugin.scheduler.SchedulerAdapter;
import me.lucko.luckperms.common.sender.Sender;
import me.lucko.luckperms.common.storage.implementation.file.watcher.FileWatcher;
import me.lucko.luckperms.common.util.BuildInfo;
import net.luckperms.api.platform.Platform;
import org.jspecify.annotations.Nullable;

import javax.sql.DataSource;
import java.io.InputStream;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;

/**
 * Bootstrap for LuckPerms running inside of another application.
 *
 * <p>Internal, use {@link LuckPermsLibrary} instead.</p>
 *
 * @param <P> the player type
 */
public class LPLibraryBootstrap<P> implements LuckPermsBootstrap {

    /** The platform used by applications without players */
    protected static final PlayerPlatform<Void> NO_PLAYERS = PlayerPlatform.of(Void.class, player -> Sender.CONSOLE_UUID, player -> Sender.CONSOLE_NAME);

    private static final String CONFIG_FILE_NAME = "config.yml";

    private final Path dataDirectory;
    private final PluginLogger logger;
    private final String serverBrand;
    private final String serverVersion;
    private final boolean useConfigFile;
    private final ImmutableMap<String, String> settings;
    private final ImmutableMap<ConfigKey<?>, Object> typedSettings;
    private final String commandLabel;
    private final @Nullable DataSource dataSource;
    private final PlayerPlatform<P> platform;

    private final SchedulerAdapter schedulerAdapter;
    private final UserSessionManager<P> sessionManager;
    private final LPLibraryPlugin<P> plugin;

    private Instant startTime;
    private boolean enabled = false;
    private final CountDownLatch loadLatch = new CountDownLatch(1);
    private final CountDownLatch enableLatch = new CountDownLatch(1);

    protected LPLibraryBootstrap(LuckPermsLibraryBuilder builder, PlayerPlatform<P> platform) {
        this.dataDirectory = builder.getDataDirectory();
        this.logger = builder.getLogger();
        this.serverBrand = builder.getApplicationName();
        this.serverVersion = builder.getApplicationVersion();
        this.useConfigFile = builder.isUseConfigFile();
        this.settings = builder.getSettings();
        this.typedSettings = builder.getTypedSettings();
        this.commandLabel = builder.getCommandLabel();
        this.dataSource = builder.getDataSource();
        this.platform = platform;

        this.schedulerAdapter = createScheduler();
        this.plugin = createPlugin();
        this.sessionManager = new UserSessionManager<>(this.plugin);
    }

    // called by the constructor
    protected SchedulerAdapter createScheduler() {
        // the application decides how long it is running, so don't prevent it from exiting
        return new JavaSchedulerAdapter(this, true);
    }

    // called by the constructor
    protected LPLibraryPlugin<P> createPlugin() {
        return new LPLibraryPlugin<>(this);
    }

    public LPLibraryPlugin<P> getPlugin() {
        return this.plugin;
    }

    /**
     * Gets if the current thread is one of the threads used to execute asynchronous tasks.
     *
     * @return if this is a worker thread
     */
    boolean isWorkerThread() {
        ForkJoinPool pool = ForkJoinTask.getPool();
        return pool != null && pool == this.schedulerAdapter.async();
    }

    PlayerPlatform<P> getPlatform() {
        return this.platform;
    }

    UserSessionManager<P> getSessionManager() {
        return this.sessionManager;
    }

    boolean isUseConfigFile() {
        return this.useConfigFile;
    }

    @Nullable DataSource getDataSource() {
        return this.dataSource;
    }

    ImmutableMap<String, String> getSettings() {
        return this.settings;
    }

    ImmutableMap<ConfigKey<?>, Object> getTypedSettings() {
        return this.typedSettings;
    }

    String getCommandLabel() {
        return this.commandLabel;
    }

    // provide adapters

    @Override
    public PluginLogger getPluginLogger() {
        return this.logger;
    }

    @Override
    public SchedulerAdapter getScheduler() {
        return this.schedulerAdapter;
    }

    @Override
    public ClassPathAppender getClassPathAppender() {
        return file -> {
            throw new UnsupportedOperationException("Jar files can't be loaded at runtime when LuckPerms is used as a library. " +
                    "Extensions can be registered using the API instead.");
        };
    }

    // lifecycle

    public void onLoad() {
        try {
            this.plugin.load();
        } finally {
            this.loadLatch.countDown();
        }
    }

    public void onEnable() {
        this.startTime = Instant.now();
        try {
            this.plugin.enable();
            this.enabled = true;
        } finally {
            this.enableLatch.countDown();
        }
    }

    public void onDisable() {
        this.sessionManager.close();
        this.plugin.disable();
    }

    /**
     * Cleans up after a failed start, where only a part of the plugin might have been enabled.
     */
    void abort() {
        if (this.enabled) {
            onDisable();
            return;
        }

        this.schedulerAdapter.shutdownScheduler();
        this.plugin.getMessagingService().ifPresent(InternalMessagingService::close);
        if (this.plugin.getStorage() != null) {
            this.plugin.getStorage().shutdown();
        }
        this.plugin.getFileWatcher().ifPresent(FileWatcher::close);
        this.schedulerAdapter.shutdownExecutor();
        if (this.plugin.getCommandManager() != null) {
            this.plugin.getCommandManager().close();
        }
        if (this.plugin.getTranslationManager() != null) {
            this.plugin.getTranslationManager().close();
        }
        if (this.plugin.getHttpClient() != null) {
            // open connections would prevent the application from exiting
            this.plugin.getHttpClient().dispatcher().executorService().shutdown();
            this.plugin.getHttpClient().connectionPool().evictAll();
        }
    }

    @Override
    public CountDownLatch getEnableLatch() {
        return this.enableLatch;
    }

    @Override
    public CountDownLatch getLoadLatch() {
        return this.loadLatch;
    }

    // provide information about the plugin

    @Override
    public String getVersion() {
        return BuildInfo.VERSION;
    }

    @Override
    public Instant getStartupTime() {
        return this.startTime;
    }

    // provide information about the platform

    @Override
    public Platform.Type getType() {
        return Platform.Type.LIBRARY;
    }

    @Override
    public String getServerBrand() {
        return this.serverBrand;
    }

    @Override
    public String getServerVersion() {
        return this.serverVersion;
    }

    @Override
    public Path getDataDirectory() {
        return this.dataDirectory;
    }

    @Override
    public InputStream getResourceStream(String path) {
        if (path.equals(CONFIG_FILE_NAME)) {
            // not in the root of the jar, because the application could have a file with the same name
            return LPLibraryBootstrap.class.getResourceAsStream(CONFIG_FILE_NAME);
        }
        return LPLibraryBootstrap.class.getClassLoader().getResourceAsStream(path);
    }

    @Override
    public Optional<P> getPlayer(UUID uniqueId) {
        return this.sessionManager.getPlayer(uniqueId);
    }

    @Override
    public Optional<UUID> lookupUniqueId(String username) {
        return this.sessionManager.lookupUniqueId(username);
    }

    @Override
    public Optional<String> lookupUsername(UUID uniqueId) {
        return this.sessionManager.lookupUsername(uniqueId);
    }

    @Override
    public int getPlayerCount() {
        return this.sessionManager.getUniqueIds().size();
    }

    @Override
    public Collection<String> getPlayerList() {
        return this.sessionManager.getUsernames();
    }

    @Override
    public Collection<UUID> getOnlinePlayers() {
        return this.sessionManager.getUniqueIds();
    }

    @Override
    public boolean isPlayerOnline(UUID uniqueId) {
        return this.sessionManager.hasSession(uniqueId);
    }
}
