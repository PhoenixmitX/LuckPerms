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
import com.google.common.collect.ImmutableSet;
import me.lucko.luckperms.common.config.ConfigKeys;
import me.lucko.luckperms.common.config.LuckPermsConfiguration;
import me.lucko.luckperms.common.config.generic.key.ConfigKey;
import net.luckperms.api.metastacking.MetaStackDefinition;
import net.luckperms.api.node.Node;
import net.luckperms.api.node.types.InheritanceNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class LibraryConfigurationTest {

    private static LuckPermsLibraryBuilder builder(Path dir) {
        return LuckPermsLibrary.builder().dataDirectory(dir).setting(ConfigKeys.AUTO_INSTALL_TRANSLATIONS, false);
    }

    private static void withConfiguration(LuckPermsLibraryBuilder builder, Consumer<LuckPermsConfiguration> consumer) {
        LPLibraryBootstrap<Void> bootstrap = new LPLibraryBootstrap<>(builder, LPLibraryBootstrap.NO_PLAYERS);
        try {
            bootstrap.onLoad();
            consumer.accept(bootstrap.getPlugin().getConfiguration());
        } finally {
            bootstrap.abort();
        }
    }

    private static Map<String, ConfigKey<?>> getKeys() throws Exception {
        Map<String, ConfigKey<?>> keys = new LinkedHashMap<>();
        for (Field field : ConfigKeys.class.getFields()) {
            if (field.getType() == ConfigKey.class) {
                keys.put(field.getName(), (ConfigKey<?>) field.get(null));
            }
        }
        assertTrue(keys.size() > 100);
        return keys;
    }

    private static Object comparable(Object value) {
        if (value instanceof MetaStackDefinition) {
            MetaStackDefinition definition = (MetaStackDefinition) value;
            return List.of(definition.getElements(), definition.getDuplicateRemovalFunction(), definition.getStartSpacer(), definition.getMiddleSpacer(), definition.getEndSpacer());
        }
        return value;
    }

    @Test
    public void testDefaultsAreTheSameAsInConfigFile(@TempDir Path dir) throws Exception {
        Set<String> ignored = ImmutableSet.of(
                // connection details, which need to be provided by the application
                "DATABASE_VALUES", "REDIS_ADDRESS", "REDIS_SENTINEL_ADDRESSES", "NATS_ADDRESS", "RABBITMQ_ADDRESS",
                // objects which can't be compared, the first one is covered by PRIMARY_GROUP_CALCULATION_METHOD
                "PRIMARY_GROUP_CALCULATION", "META_VALUE_SELECTOR", "WORLD_REWRITES"
        );

        Map<String, Object> file = new LinkedHashMap<>();
        Map<String, Object> defaults = new LinkedHashMap<>();
        Map<String, ConfigKey<?>> keys = getKeys();
        keys.keySet().removeAll(ignored);
        withConfiguration(builder(dir).useConfigFile(true), config -> keys.forEach((name, key) -> file.put(name, comparable(config.get(key)))));
        withConfiguration(builder(dir), config -> keys.forEach((name, key) -> defaults.put(name, comparable(config.get(key)))));

        List<String> different = new ArrayList<>();
        file.forEach((name, value) -> {
            if (!String.valueOf(value).equals(String.valueOf(defaults.get(name)))) {
                different.add(name + ": " + value + " != " + defaults.get(name));
            }
        });
        assertEquals(List.of(), different);
    }

    @SuppressWarnings("unchecked")
    @Test
    public void testTypedValuesAreUsed(@TempDir Path dir) throws Exception {
        Map<String, ConfigKey<?>> keys = getKeys();
        keys.remove("PRIMARY_GROUP_CALCULATION_METHOD"); // only accepts specific values

        Map<String, Object> values = new LinkedHashMap<>();
        withConfiguration(builder(dir), config -> keys.forEach((name, key) -> {
            Object value = config.get(key);
            if (value instanceof Boolean) {
                values.put(name, !((Boolean) value));
            } else if (value instanceof String) {
                values.put(name, "test");
            } else if (value instanceof Integer) {
                values.put(name, 42);
            }
        }));
        assertTrue(values.size() > 80);

        // one at a time, because some of them affect others
        values.forEach((name, value) -> {
            ConfigKey<Object> key = (ConfigKey<Object>) keys.get(name);
            withConfiguration(builder(dir).useConfigFile(true).setting(key, value), config -> assertEquals(value, config.get(key), name));
        });
    }

    @Test
    public void testTypedValuesAreProcessedLikeText(@TempDir Path dir) {
        UUID uniqueId = UUID.randomUUID();
        LuckPermsLibraryBuilder typed = builder(dir)
                .setting(ConfigKeys.SERVER, "Lobby")
                .setting(ConfigKeys.MESSAGING_SERVICE, "SQL")
                .setting(ConfigKeys.PRIMARY_GROUP_CALCULATION_METHOD, "stored");
        LuckPermsLibraryBuilder text = builder(dir)
                .settings(ImmutableMap.of("server", "Lobby", "messaging-service", "SQL", "primary-group-calculation", "stored"));

        for (LuckPermsLibraryBuilder builder : List.of(typed, text)) {
            withConfiguration(builder, config -> {
                assertEquals("lobby", config.get(ConfigKeys.SERVER));
                assertEquals("sql", config.get(ConfigKeys.MESSAGING_SERVICE));
            });
        }

        // used by another key
        try (LuckPermsLibrary luckPerms = builder(dir).start()) {
            luckPerms.getApi().getGroupManager().createAndLoadGroup("vip").join();
            luckPerms.modifyUser(uniqueId, user -> user.data().add(InheritanceNode.builder("vip").build())).join();
            luckPerms.getApi().getGroupManager().modifyGroup("vip", group -> group.data().add(Node.builder("weight.10").build())).join();
            assertEquals("vip", luckPerms.loadUser(uniqueId).join().getPrimaryGroup());
        }
        for (LuckPermsLibraryBuilder builder : List.of(typed, text)) {
            try (LuckPermsLibrary luckPerms = builder.start()) {
                assertEquals("default", luckPerms.loadUser(uniqueId).join().getPrimaryGroup());
            }
        }
    }
}
