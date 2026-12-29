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

import com.google.common.collect.Maps;
import me.lucko.luckperms.common.config.generic.adapter.ConfigurationAdapter;
import me.lucko.luckperms.common.config.generic.key.ConfigKey;
import me.lucko.luckperms.common.plugin.LuckPermsPlugin;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The typed settings provided by the application.
 *
 * <p>Whenever possible, they are provided in the same way as options from a configuration file. This ensures that they
 * are processed in the same way too, and that other keys which use the same option are aware of them.</p>
 */
final class LibraryTypedSettings {

    /** The values by their path in the configuration */
    private final Map<String, Object> options = new HashMap<>();

    /** The values which don't have an equivalent in the configuration */
    private final Map<ConfigKey<?>, Object> values = new HashMap<>();

    private final LuckPermsPlugin plugin;

    LibraryTypedSettings(LuckPermsPlugin plugin, Map<ConfigKey<?>, Object> settings) {
        this.plugin = plugin;
        settings.forEach(this::add);
    }

    private void add(ConfigKey<?> key, Object value) {
        if (isOption(value)) {
            // find out which options are used by the key
            OptionsAdapter usedOptions = new OptionsAdapter(this.plugin, Collections.emptyMap());
            key.get(usedOptions);
            Map<String, Object> options = Maps.asMap(usedOptions.requested, path -> value);

            // the value of some keys is not the same as the one of the option, for example if it is based on multiple options
            if (value instanceof String || value.equals(key.get(new OptionsAdapter(this.plugin, options)))) {
                this.options.putAll(options);
                return;
            }
        }
        this.values.put(key, value);
    }

    private static boolean isOption(Object value) {
        if (value instanceof List) {
            return isStrings((List<?>) value);
        }
        if (value instanceof Map) {
            return isStrings(((Map<?, ?>) value).keySet()) && isStrings(((Map<?, ?>) value).values());
        }
        return value instanceof String || value instanceof Boolean || value instanceof Integer;
    }

    private static boolean isStrings(Collection<?> values) {
        return values.stream().allMatch(e -> e instanceof String);
    }

    ConfigurationAdapter getOptions() {
        return new OptionsAdapter(this.plugin, this.options);
    }

    Map<ConfigKey<?>, Object> getValues() {
        return this.values;
    }

    private static final class OptionsAdapter implements ConfigurationAdapter {
        private final LuckPermsPlugin plugin;
        private final Map<String, Object> options;
        private final Set<String> requested = new HashSet<>();

        private OptionsAdapter(LuckPermsPlugin plugin, Map<String, Object> options) {
            this.plugin = plugin;
            this.options = options;
        }

        private @Nullable Object get(String path) {
            this.requested.add(path);
            return this.options.get(path);
        }

        @Override
        public LuckPermsPlugin getPlugin() {
            return this.plugin;
        }

        @Override
        public void reload() {
            // no-op
        }

        @Override
        public String getString(String path, String def) {
            Object value = get(path);
            return value instanceof String ? (String) value : def;
        }

        @Override
        public int getInteger(String path, int def) {
            Object value = get(path);
            return value instanceof Integer ? (Integer) value : def;
        }

        @Override
        public boolean getBoolean(String path, boolean def) {
            Object value = get(path);
            return value instanceof Boolean ? (Boolean) value : def;
        }

        @SuppressWarnings("unchecked")
        @Override
        public List<String> getStringList(String path, List<String> def) {
            Object value = get(path);
            return value instanceof List ? (List<String>) value : def;
        }

        @SuppressWarnings("unchecked")
        @Override
        public Map<String, String> getStringMap(String path, Map<String, String> def) {
            Object value = get(path);
            return value instanceof Map ? (Map<String, String>) value : def;
        }
    }
}
