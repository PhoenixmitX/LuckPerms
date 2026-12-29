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

import com.google.common.base.Throwables;
import com.google.common.collect.ImmutableMap;
import me.lucko.luckperms.common.config.ConfigKeys;
import me.lucko.luckperms.common.config.generic.key.ConfigKey;
import me.lucko.luckperms.common.plugin.logging.JavaPluginLogger;
import me.lucko.luckperms.common.plugin.logging.PluginLogger;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.platform.Platform;
import org.jspecify.annotations.Nullable;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Logger;

/**
 * Builder for {@link LuckPermsLibrary}.
 *
 * <p>LuckPerms downloads translations of its messages shortly after it was started, and updates them once per week. This
 * can be disabled if the application doesn't show any messages of LuckPerms:</p>
 * <blockquote><pre>
 *     builder.setting(ConfigKeys.AUTO_INSTALL_TRANSLATIONS, false);
 * </pre></blockquote>
 */
public final class LuckPermsLibraryBuilder {
    private @Nullable Path dataDirectory;
    private @Nullable PluginLogger logger;
    private @Nullable DataSource dataSource;
    private String applicationName = Platform.Type.LIBRARY.getFriendlyName();
    private String applicationVersion = "n/a";
    private boolean useConfigFile = false;
    private String commandLabel = "lp";
    private final Map<String, String> settings = new HashMap<>();
    private final Map<ConfigKey<?>, Object> typedSettings = new HashMap<>();

    LuckPermsLibraryBuilder() {

    }

    /**
     * Sets the directory used to store data. This is required.
     *
     * @param dataDirectory the directory, which is created if it does not exist
     * @return this builder
     */
    public LuckPermsLibraryBuilder dataDirectory(Path dataDirectory) {
        this.dataDirectory = Objects.requireNonNull(dataDirectory, "dataDirectory").toAbsolutePath();
        return this;
    }

    /**
     * Sets the logger. The default is a {@link java.util.logging.Logger} called "LuckPerms".
     *
     * @param logger the logger
     * @return this builder
     * @see me.lucko.luckperms.common.plugin.logging.Slf4jPluginLogger
     * @see me.lucko.luckperms.common.plugin.logging.Log4jPluginLogger
     * @see JavaPluginLogger
     */
    public LuckPermsLibraryBuilder logger(PluginLogger logger) {
        this.logger = Objects.requireNonNull(logger, "logger");
        return this;
    }

    /**
     * Describes the application which LuckPerms is running in. This is shown when LuckPerms starts and by the info
     * command.
     *
     * @param name the name of the application
     * @param version the version of the application, not the one of LuckPerms
     * @return this builder
     */
    public LuckPermsLibraryBuilder application(String name, String version) {
        this.applicationName = Objects.requireNonNull(name, "name");
        this.applicationVersion = Objects.requireNonNull(version, "version");
        return this;
    }

    /**
     * Sets the data source used to connect to the database, instead of letting LuckPerms create its own connection pool.
     *
     * <p>Supports MariaDB, MySQL, PostgreSQL and H2. The storage method and the connection details in the configuration
     * are ignored.</p>
     *
     * <p>The data source should be a connection pool. It is not closed by LuckPerms, and needs to stay open until
     * {@link LuckPermsLibrary#close()} returns. LuckPerms permanently uses one of the connections if the database is
     * PostgreSQL.</p>
     *
     * <p>If the database does not respond, then the time until LuckPerms notices this mostly depends on how long the data
     * source waits for a connection, which is not limited by LuckPerms. In addition, statements fail after 30 seconds, like
     * they do without a data source.</p>
     *
     * @param dataSource the data source
     * @return this builder
     */
    public LuckPermsLibraryBuilder dataSource(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
        return this;
    }

    /**
     * Sets a configuration option.
     *
     * <p>For example, to use a database:</p>
     * <blockquote><pre>
     *     builder.setting(ConfigKeys.STORAGE_METHOD, StorageType.MARIADB)
     *             .setting(ConfigKeys.DATABASE_VALUES, new StorageCredentials(address, database, username, password));
     * </pre></blockquote>
     *
     * <p>Options set using system properties or environment variables have priority over options set here. If an option
     * consists of multiple values, like the database credentials, then none of the values set here are used if at least
     * one of them is set there. An empty environment variable is not the same as one which is not set, and replaces the
     * option with an empty value.</p>
     *
     * <p>There are no default values for the database credentials, unless the {@link #useConfigFile(boolean) configuration
     * file} is used.</p>
     *
     * @param key the key, see {@link ConfigKeys}
     * @param value the value
     * @param <T> the value type
     * @return this builder
     */
    public <T> LuckPermsLibraryBuilder setting(ConfigKey<T> key, T value) {
        this.typedSettings.put(Objects.requireNonNull(key, "key"), Objects.requireNonNull(value, "value"));
        return this;
    }

    /**
     * Sets configuration options which are only available as text, for example because the application has read them from
     * a configuration file of its own.
     *
     * <p>The keys are the same as in the LuckPerms configuration file. Nested keys are separated with a dot, for example
     * "data.address". List entries are separated with a comma, and map entries are written as "key=value".</p>
     *
     * <p>{@link #setting(ConfigKey, Object) Typed options} have priority over options set here, and options set here have
     * priority over the {@link #useConfigFile(boolean) configuration file}.</p>
     *
     * @param settings the options
     * @return this builder
     */
    public LuckPermsLibraryBuilder settings(Map<String, String> settings) {
        this.settings.putAll(settings);
        return this;
    }

    /**
     * Sets the command which is shown in messages, for example in the usage of a command. The default is "lp".
     *
     * @param commandLabel the name of the command, without the leading "/"
     * @return this builder
     */
    public LuckPermsLibraryBuilder commandLabel(String commandLabel) {
        this.commandLabel = Objects.requireNonNull(commandLabel, "commandLabel");
        return this;
    }

    /**
     * Sets whether to read options from a "config.yml" file in the data directory. The file is created if it does
     * not exist. The default is false.
     *
     * @param useConfigFile whether to use a configuration file
     * @return this builder
     */
    public LuckPermsLibraryBuilder useConfigFile(boolean useConfigFile) {
        this.useConfigFile = useConfigFile;
        return this;
    }

    /**
     * Starts LuckPerms, for an application which doesn't have its own players.
     *
     * <p>Waits until LuckPerms is ready to be used.</p>
     *
     * @return the running instance
     * @throws IllegalStateException if LuckPerms is already running, or if it was not able to start - for example
     *                               because it could not connect to the database, or a database driver is missing. The
     *                               message can contain connection details like the address and the username
     */
    public LuckPermsLibrary start() {
        return new LuckPermsLibrary(start(new LPLibraryBootstrap<>(this, LPLibraryBootstrap.NO_PLAYERS)));
    }

    /**
     * Starts LuckPerms, for an application which has its own players.
     *
     * @param platform describes the players
     * @param <P> the player type
     * @return the running instance
     * @throws IllegalStateException if LuckPerms is already running, or if it was not able to start - for example
     *                               because it could not connect to the database, or a database driver is missing. The
     *                               message can contain connection details like the address and the username
     */
    public <P> PlayerLuckPermsLibrary<P> start(PlayerPlatform<P> platform) {
        Objects.requireNonNull(platform, "platform");
        return new PlayerLuckPermsLibrary<>(start(new LPLibraryBootstrap<>(this, platform)));
    }

    private static <P> LPLibraryBootstrap<P> start(LPLibraryBootstrap<P> bootstrap) {
        // the api instance is static, so there can only be one
        synchronized (LuckPermsLibraryBuilder.class) {
            if (isRunning()) {
                bootstrap.abort();
                throw new IllegalStateException("LuckPerms is already running");
            }

            try {
                Files.createDirectories(bootstrap.getDataDirectory());
                bootstrap.onLoad();
                bootstrap.getPlugin().validateStorageSettings();
                bootstrap.onEnable();

                // errors are only logged by the plugin
                bootstrap.getPlugin().getStorage().loadAllGroups().join();
            } catch (IOException | RuntimeException | LinkageError e) {
                bootstrap.abort();
                Throwable cause = Throwables.getRootCause(e);
                throw new IllegalStateException("Unable to start LuckPerms: " + (cause == e ? e.getMessage() : cause), e);
            }
            return bootstrap;
        }
    }

    private static boolean isRunning() {
        try {
            LuckPermsProvider.get();
            return true;
        } catch (IllegalStateException e) {
            return false;
        }
    }

    Path getDataDirectory() {
        if (this.dataDirectory == null) {
            throw new IllegalStateException("dataDirectory is not set");
        }
        return this.dataDirectory;
    }

    @Nullable DataSource getDataSource() {
        return this.dataSource;
    }

    PluginLogger getLogger() {
        return this.logger != null ? this.logger : new JavaPluginLogger(Logger.getLogger("LuckPerms"));
    }

    String getApplicationName() {
        return this.applicationName;
    }

    String getApplicationVersion() {
        return this.applicationVersion;
    }

    boolean isUseConfigFile() {
        return this.useConfigFile;
    }

    String getCommandLabel() {
        return this.commandLabel;
    }

    ImmutableMap<String, String> getSettings() {
        return ImmutableMap.copyOf(this.settings);
    }

    ImmutableMap<ConfigKey<?>, Object> getTypedSettings() {
        return ImmutableMap.copyOf(this.typedSettings);
    }
}
