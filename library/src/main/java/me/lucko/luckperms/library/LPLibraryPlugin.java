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
import me.lucko.luckperms.common.api.LuckPermsApiProvider;
import me.lucko.luckperms.common.calculator.CalculatorFactory;
import me.lucko.luckperms.common.command.CommandManager;
import me.lucko.luckperms.common.config.ConfigKeys;
import me.lucko.luckperms.common.config.LuckPermsConfiguration;
import me.lucko.luckperms.common.config.generic.adapter.ConfigurationAdapter;
import me.lucko.luckperms.common.config.generic.adapter.EnvironmentVariableConfigAdapter;
import me.lucko.luckperms.common.config.generic.adapter.MultiConfigurationAdapter;
import me.lucko.luckperms.common.dependencies.DependencyManager;
import me.lucko.luckperms.common.event.AbstractEventBus;
import me.lucko.luckperms.common.messaging.MessagingFactory;
import me.lucko.luckperms.common.model.User;
import me.lucko.luckperms.common.model.manager.group.StandardGroupManager;
import me.lucko.luckperms.common.model.manager.track.StandardTrackManager;
import me.lucko.luckperms.common.model.manager.user.StandardUserManager;
import me.lucko.luckperms.common.plugin.AbstractLuckPermsPlugin;
import me.lucko.luckperms.common.sender.Sender;
import me.lucko.luckperms.common.storage.StorageFactory;
import me.lucko.luckperms.common.storage.StorageType;
import me.lucko.luckperms.common.storage.misc.StorageCredentials;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.query.QueryOptions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * LuckPerms implementation for running inside of another application.
 *
 * <p>Internal, use {@link LuckPermsLibrary} instead.</p>
 *
 * @param <P> the player type
 */
public class LPLibraryPlugin<P> extends AbstractLuckPermsPlugin {

    /** The options where the value in the default configuration file is not the same as the default value of the key */
    private static final ImmutableMap<String, String> DEFAULT_SETTINGS = ImmutableMap.of(
            "primary-group-calculation", "parents-by-weight",
            "prevent-primary-group-removal", "false",
            "meta-formatting.prefix.duplicates", "first-only",
            "meta-formatting.suffix.duplicates", "first-only",
            "broadcast-received-log-entries", "true"
    );

    private final LPLibraryBootstrap<P> bootstrap;

    private LibraryTypedSettings typedSettings;
    private ConfigurationAdapter configurationAdapter;
    private LibrarySenderFactory senderFactory;
    private LibraryConnectionListener connectionListener;
    private CommandManager commandManager;
    private StandardUserManager userManager;
    private StandardGroupManager groupManager;
    private StandardTrackManager trackManager;
    private LibraryContextManager<P> contextManager;

    protected LPLibraryPlugin(LPLibraryBootstrap<P> bootstrap) {
        this.bootstrap = bootstrap;
    }

    @Override
    public LPLibraryBootstrap<P> getBootstrap() {
        return this.bootstrap;
    }

    @Override
    protected DependencyManager createDependencyManager() {
        return new LibraryDependencyManager();
    }

    @Override
    protected StorageFactory createStorageFactory() {
        return new LibraryStorageFactory(this, this.bootstrap.getDataSource());
    }

    @Override
    protected void setupSenderFactory() {
        this.senderFactory = new LibrarySenderFactory(this);
    }

    @Override
    protected ConfigurationAdapter provideConfigurationAdapter() {
        this.typedSettings = new LibraryTypedSettings(this, this.bootstrap.getTypedSettings());

        List<ConfigurationAdapter> adapters = new ArrayList<>();
        adapters.add(this.typedSettings.getOptions());
        adapters.add(new LibrarySettingsConfigAdapter(this, this.bootstrap.getSettings()));
        if (this.bootstrap.isUseConfigFile()) {
            adapters.add(new LibraryConfigAdapter(this, resolveConfig("config.yml")));
        } else {
            adapters.add(new LibrarySettingsConfigAdapter(this, DEFAULT_SETTINGS));
        }
        return new MultiConfigurationAdapter(this, adapters);
    }

    @Override
    protected LuckPermsConfiguration createConfiguration(ConfigurationAdapter adapter) {
        this.configurationAdapter = adapter;
        return new LibraryConfiguration(this, adapter);
    }

    LibraryTypedSettings getTypedSettings() {
        return this.typedSettings;
    }

    /**
     * Checks the storage settings, to be able to report mistakes to the application.
     *
     * @throws IllegalStateException if the settings are not valid
     */
    void validateStorageSettings() throws IllegalStateException {
        if (this.bootstrap.getDataSource() != null) {
            return;
        }

        // H2 is also used as a fallback for unknown storage methods, which would hide typos
        if (getConfiguration().get(ConfigKeys.STORAGE_METHOD) == StorageType.H2) {
            String name = this.configurationAdapter.getString("storage-method", StorageType.H2.getIdentifiers().get(0));
            if (StorageType.parse(name, null) == null) {
                throw new IllegalStateException("Unknown storage method: '" + name + "'");
            }
        }

        if (Collections.disjoint(createStorageFactory().getRequiredTypes(), EnumSet.of(StorageType.MARIADB, StorageType.MYSQL, StorageType.POSTGRESQL))) {
            return;
        }

        StorageCredentials credentials = getConfiguration().get(ConfigKeys.DATABASE_VALUES);
        Map<String, Supplier<String>> required = ImmutableMap.of(
                "data.address", credentials::getAddress,
                "data.database", credentials::getDatabase,
                "data.username", credentials::getUsername,
                "data.password", credentials::getPassword
        );

        List<String> missing = new ArrayList<>();
        required.forEach((key, getter) -> {
            String value;
            try {
                value = getter.get();
            } catch (NullPointerException e) {
                value = null;
            }

            // an environment variable could be set to an empty value, which is only valid for the password
            if (value == null || value.trim().isEmpty() && !key.equals("data.password")) {
                missing.add(key);
            }
        });
        if (!missing.isEmpty()) {
            throw new IllegalStateException("Missing settings for the database: " + String.join(", ", missing) + " (as environment variables: " +
                    missing.stream().map(EnvironmentVariableConfigAdapter::getVariableName).collect(Collectors.joining(", ")) + ")");
        }
    }

    @Override
    protected void registerPlatformListeners() {
        this.connectionListener = new LibraryConnectionListener(this);
    }

    @Override
    protected MessagingFactory<?> provideMessagingFactory() {
        return new MessagingFactory<>(this);
    }

    @Override
    protected boolean skipCommandRegistration() {
        return false; // nothing is registered, the command manager checks if commands are disabled
    }

    @Override
    protected void registerCommands() {
        this.commandManager = new CommandManager(this);
    }

    @Override
    protected void setupManagers() {
        this.userManager = new StandardUserManager(this);
        this.groupManager = new StandardGroupManager(this);
        this.trackManager = new StandardTrackManager(this);
    }

    @Override
    protected CalculatorFactory provideCalculatorFactory() {
        return new LibraryCalculatorFactory(this);
    }

    @Override
    protected void setupContextManager() {
        this.contextManager = new LibraryContextManager<>(this, this.bootstrap.getPlatform());
    }

    @Override
    protected void setupPlatformHooks() {

    }

    @Override
    protected AbstractEventBus<?> provideEventBus(LuckPermsApiProvider apiProvider) {
        return new LibraryEventBus(this, apiProvider);
    }

    @Override
    protected void registerApiOnPlatform(LuckPerms api) {

    }

    @Override
    protected void performFinalSetup() {

    }

    @Override
    public Optional<QueryOptions> getQueryOptionsForUser(User user) {
        return this.bootstrap.getPlayer(user.getUniqueId()).map(player -> this.contextManager.getQueryOptions(player));
    }

    @Override
    public Stream<Sender> getOnlineSenders() {
        return Stream.concat(
                Stream.of(getConsoleSender()),
                this.bootstrap.getSessionManager().getPlayers().map(player -> this.senderFactory.wrap(createPlayerSender(player)))
        );
    }

    @Override
    public Sender getConsoleSender() {
        return this.senderFactory.wrap(createConsoleSender());
    }

    protected LibrarySender createConsoleSender() {
        return LibrarySender.console(message -> getLogger().info(PlainTextComponentSerializer.plainText().serialize(message)));
    }

    LibrarySender createPlayerSender(P player) {
        return new LibraryPlayerSender<>(this, this.bootstrap.getPlatform(), player);
    }

    public LibrarySenderFactory getSenderFactory() {
        return this.senderFactory;
    }

    @Override
    public LibraryConnectionListener getConnectionListener() {
        return this.connectionListener;
    }

    @Override
    public CommandManager getCommandManager() {
        return this.commandManager;
    }

    @Override
    public StandardUserManager getUserManager() {
        return this.userManager;
    }

    @Override
    public StandardGroupManager getGroupManager() {
        return this.groupManager;
    }

    @Override
    public StandardTrackManager getTrackManager() {
        return this.trackManager;
    }

    @Override
    public LibraryContextManager<P> getContextManager() {
        return this.contextManager;
    }

}
