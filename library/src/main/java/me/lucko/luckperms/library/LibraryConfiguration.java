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
import me.lucko.luckperms.common.config.LuckPermsConfiguration;
import me.lucko.luckperms.common.config.generic.adapter.ConfigurationAdapter;
import me.lucko.luckperms.common.config.generic.adapter.EnvironmentVariableConfigAdapter;
import me.lucko.luckperms.common.config.generic.adapter.FileSecretConfigAdapter;
import me.lucko.luckperms.common.config.generic.adapter.MultiConfigurationAdapter;
import me.lucko.luckperms.common.config.generic.adapter.StringBasedConfigurationAdapter;
import me.lucko.luckperms.common.config.generic.adapter.SystemPropertyConfigAdapter;
import me.lucko.luckperms.common.config.generic.key.ConfigKey;
import me.lucko.luckperms.common.plugin.LuckPermsPlugin;
import org.jspecify.annotations.Nullable;

/**
 * A {@link LuckPermsConfiguration} which uses the typed settings provided by the application.
 */
public class LibraryConfiguration extends LuckPermsConfiguration {

    public LibraryConfiguration(LPLibraryPlugin<?> plugin, ConfigurationAdapter adapter) {
        super(plugin, adapter);
    }

    // called by the super constructor, so this class can't have any fields
    @Override
    protected <T> T resolve(ConfigKey<T> key, ConfigurationAdapter adapter) {
        ImmutableMap<ConfigKey<?>, Object> settings = ((LPLibraryPlugin<?>) getPlugin()).getBootstrap().getTypedSettings();
        if (!settings.containsKey(key)) {
            return super.resolve(key, adapter);
        }

        // system properties and environment variables have priority
        OverridesAdapter overrides = new OverridesAdapter(getPlugin());
        T override = key.get(overrides);
        if (overrides.used) {
            return override;
        }

        @SuppressWarnings("unchecked") // checked by the signature of LuckPermsLibraryBuilder#setting
        T value = (T) settings.get(key);
        return value;
    }

    /**
     * Provides the options set outside of the application, and remembers if there were any.
     */
    private static final class OverridesAdapter extends StringBasedConfigurationAdapter {
        private final ConfigurationAdapter delegate;
        private boolean used = false;

        private OverridesAdapter(LuckPermsPlugin plugin) {
            this.delegate = new MultiConfigurationAdapter(plugin,
                    new FileSecretConfigAdapter(plugin),
                    new SystemPropertyConfigAdapter(plugin),
                    new EnvironmentVariableConfigAdapter(plugin)
            );
        }

        @Override
        protected @Nullable String resolveValue(String path) {
            String value = this.delegate.getString(path, null);
            if (value != null) {
                this.used = true;
            }
            return value;
        }

        @Override
        public LuckPermsPlugin getPlugin() {
            return this.delegate.getPlugin();
        }

        @Override
        public void reload() {
            this.delegate.reload();
        }
    }
}
