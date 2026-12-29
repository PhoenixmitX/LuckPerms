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
import com.google.common.collect.Iterables;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import me.lucko.luckperms.common.config.ConfigKeys;
import me.lucko.luckperms.common.config.generic.key.ConfigKey;
import me.lucko.luckperms.common.storage.StorageType;
import me.lucko.luckperms.common.storage.implementation.sql.connection.ConnectionFactory;
import me.lucko.luckperms.common.storage.misc.StorageCredentials;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.translation.GlobalTranslator;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.context.ContextCalculator;
import net.luckperms.api.extension.Extension;
import net.luckperms.api.node.Node;
import net.luckperms.api.node.types.InheritanceNode;
import net.luckperms.api.node.types.MetaNode;
import net.luckperms.api.node.types.PrefixNode;
import net.luckperms.api.platform.Platform;
import net.luckperms.api.util.Tristate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

import javax.sql.DataSource;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class LuckPermsLibraryTest {

    private static final UUID UNIQUE_ID = UUID.fromString("c1d60c50-70b5-4722-8057-87767557e50d");

    /** An example player type, as an application would have it */
    private static final class TestPlayer {
        private final UUID uniqueId;
        private final String name;
        private volatile String world;
        private final List<String> messages = new CopyOnWriteArrayList<>();

        private TestPlayer(UUID uniqueId, String name, String world) {
            this.uniqueId = uniqueId;
            this.name = name;
            this.world = world;
        }
    }

    private static final class TestPlatform implements PlayerPlatform<TestPlayer> {
        @Override
        public Class<TestPlayer> getPlayerClass() {
            return TestPlayer.class;
        }

        @Override
        public UUID getUniqueId(TestPlayer player) {
            return player.uniqueId;
        }

        @Override
        public String getUsername(TestPlayer player) {
            return player.name;
        }

        @Override
        public void sendMessage(TestPlayer player, Component message) {
            player.messages.add(PlainTextComponentSerializer.plainText().serialize(message));
        }
    }

    private static LuckPermsLibraryBuilder builder(Path dir) {
        return LuckPermsLibrary.builder().dataDirectory(dir).setting(ConfigKeys.AUTO_INSTALL_TRANSLATIONS, false);
    }

    private static void addNodes(LuckPermsLibrary luckPerms, Node... nodes) {
        luckPerms.modifyUser(UNIQUE_ID, user -> {
            for (Node node : nodes) {
                user.data().add(node);
            }
        }).join();
    }

    private static boolean isOnline(LuckPermsLibrary luckPerms) {
        return luckPerms.getBootstrap().isPlayerOnline(UNIQUE_ID);
    }

    @Test
    public void testLoadUser(@TempDir Path dir) {
        try (LuckPermsLibrary luckPerms = builder(dir).start()) {
            luckPerms.getApi().getGroupManager().createAndLoadGroup("staff").join();
            addNodes(luckPerms,
                    Node.builder("test.yes").build(),
                    Node.builder("test.no").value(false).build(),
                    MetaNode.builder("homes", "5").build(),
                    MetaNode.builder("invalid", "abc").build(),
                    PrefixNode.builder("[Staff] ", 10).build(),
                    InheritanceNode.builder("staff").build()
            );

            LibraryUser user = luckPerms.loadUser(UNIQUE_ID).join();
            assertEquals(UNIQUE_ID, user.getUniqueId());

            assertTrue(user.hasPermission("test.yes"));
            assertFalse(user.hasPermission("test.no"));
            assertFalse(user.hasPermission("test.unset"));
            assertEquals(Tristate.FALSE, user.checkPermission("test.no"));
            assertEquals(Tristate.UNDEFINED, user.checkPermission("test.unset"));

            assertEquals(Optional.of("5"), user.getMetaValue("homes"));
            assertEquals(Optional.of(5), user.getMetaValue("homes", Integer::parseInt));
            assertEquals(Optional.empty(), user.getMetaValue("invalid", Integer::parseInt));
            assertEquals(Optional.empty(), user.getMetaValue("unset"));

            assertEquals(Optional.of("[Staff] "), user.getPrefix());
            assertEquals(Optional.empty(), user.getSuffix());

            assertEquals("default", user.getPrimaryGroup());
            assertTrue(user.isInGroup("staff"));
            assertFalse(user.isInGroup("admin"));

            assertFalse(isOnline(luckPerms));
        }
    }

    @Test
    public void testUserStaysLoadedUntilLastSessionIsClosed(@TempDir Path dir) throws Exception {
        try (PlayerLuckPermsLibrary<TestPlayer> luckPerms = builder(dir).start(new TestPlatform())) {
            TestPlayer first = new TestPlayer(UNIQUE_ID, "Test", "a");
            TestPlayer second = new TestPlayer(UNIQUE_ID, "Test", "b");

            UserSession session1 = luckPerms.openPlayerSession(first).join();
            UserSession session2 = luckPerms.openPlayerSession(second).join();
            UserSession session3 = luckPerms.openSession(UNIQUE_ID).join();
            assertSame(session1.getUser(), session2.getUser());
            assertEquals(1, luckPerms.getBootstrap().getPlayerCount());

            // transient nodes are removed when a user goes offline
            session1.getUser().transientData().add(Node.builder("test.transient").build());

            // closing a session more than once doesn't affect the others
            session1.close();
            session1.close();
            session1.close();
            assertTrue(isOnline(luckPerms));
            assertSame(second, luckPerms.getBootstrap().getPlayer(UNIQUE_ID).orElse(null));

            session2.close();
            assertTrue(isOnline(luckPerms));
            assertEquals(Optional.empty(), luckPerms.getBootstrap().getPlayer(UNIQUE_ID));
            Thread.sleep(200);
            assertTrue(session3.hasPermission("test.transient"));

            session3.close();
            assertFalse(isOnline(luckPerms));
            for (int i = 0; i < 100 && session3.hasPermission("test.transient"); i++) {
                Thread.sleep(50);
            }
            assertFalse(session3.hasPermission("test.transient"));

            // the user can come back
            try (UserSession session4 = luckPerms.openPlayerSession(first).join()) {
                assertTrue(isOnline(luckPerms));
                assertSame(first, luckPerms.getBootstrap().getPlayer(UNIQUE_ID).orElse(null));
            }
            assertFalse(isOnline(luckPerms));
        }
    }

    @Test
    public void testConcurrentSessions(@TempDir Path dir) {
        try (LuckPermsLibrary luckPerms = builder(dir).start()) {
            CompletableFuture<?>[] futures = new CompletableFuture<?>[200];
            for (int i = 0; i < futures.length; i++) {
                futures[i] = luckPerms.openSession(UNIQUE_ID, "Test").thenAcceptAsync(session -> {
                    assertTrue(isOnline(luckPerms));
                    session.close();
                });
            }
            CompletableFuture.allOf(futures).join();
            assertFalse(isOnline(luckPerms));
        }
    }

    @Test
    public void testCancelledSessionIsClosed(@TempDir Path dir) {
        try (LuckPermsLibrary luckPerms = builder(dir).start()) {
            luckPerms.openSession(UNIQUE_ID).cancel(true);
            assertFalse(isOnline(luckPerms));
        }
    }

    @Test
    public void testSessionSeesChanges(@TempDir Path dir) {
        try (LuckPermsLibrary luckPerms = builder(dir).start(); UserSession session = luckPerms.openSession(UNIQUE_ID, "Test").join()) {
            assertFalse(session.hasPermission("test.new"));
            addNodes(luckPerms, Node.builder("test.new").build());
            assertTrue(session.hasPermission("test.new"));

            assertEquals(UNIQUE_ID, luckPerms.getApi().getUserManager().lookupUniqueId("Test").join());
        }
    }

    @Test
    public void testPlayerContexts(@TempDir Path dir) throws Exception {
        try (PlayerLuckPermsLibrary<TestPlayer> luckPerms = builder(dir).start(new TestPlatform())) {
            luckPerms.registerContextCalculator(ContextCalculator.forSingleContext("world", (TestPlayer player) -> player.world));
            addNodes(luckPerms, Node.builder("test.world").withContext("world", "a").build());

            TestPlayer first = new TestPlayer(UNIQUE_ID, "Test", "a");
            TestPlayer second = new TestPlayer(UNIQUE_ID, "Test", "b");
            assertThrows(IllegalStateException.class, () -> luckPerms.getUser(new TestPlayer(UUID.randomUUID(), "Offline", "a")));

            UserSession session1 = luckPerms.openPlayerSession(first).join();
            UserSession session2 = luckPerms.openPlayerSession(second).join();

            // each session uses the contexts of its own player
            assertTrue(session1.hasPermission("test.world"));
            assertFalse(session2.hasPermission("test.world"));
            assertTrue(luckPerms.getUser(first).hasPermission("test.world"));
            assertFalse(luckPerms.getUser(second).hasPermission("test.world"));
            assertTrue(luckPerms.getApi().getPlayerAdapter(TestPlayer.class).getPermissionData(first).checkPermission("test.world").asBoolean());

            // changes are picked up without having to signal them
            second.world = "a";
            Thread.sleep(200);
            assertTrue(session2.hasPermission("test.world"));
        }
    }

    @Test
    public void testCommands(@TempDir Path dir) {
        try (PlayerLuckPermsLibrary<TestPlayer> luckPerms = builder(dir).setting(ConfigKeys.COMMANDS_RATE_LIMIT, false).commandLabel("test").start(new TestPlatform())) {
            TestPlayer player = new TestPlayer(UNIQUE_ID, "Test", "a");
            try (UserSession session = luckPerms.openPlayerSession(player).join()) {
                // no permission
                luckPerms.executePlayerCommand(player, "creategroup staff").join();
                assertFalse(luckPerms.getApi().getGroupManager().isLoaded("staff"));
                assertFalse(player.messages.isEmpty());

                List<String> output = new CopyOnWriteArrayList<>();
                luckPerms.executeConsoleCommand("user Test permission set luckperms.creategroup", message ->
                        output.add(PlainTextComponentSerializer.plainText().serialize(message))).join();
                assertTrue(output.get(0).contains("Set luckperms.creategroup to true"), output.toString());
                assertTrue(session.hasPermission("luckperms.creategroup"));

                output.clear();
                luckPerms.executeConsoleCommand("user", message -> output.add(PlainTextComponentSerializer.plainText().serialize(message))).join();
                assertTrue(output.toString().contains("/test user"), output.toString());

                player.messages.clear();
                luckPerms.executePlayerCommand(player, "creategroup staff").join();
                assertTrue(luckPerms.getApi().getGroupManager().isLoaded("staff"), player.messages.toString());

                assertEquals(List.of("creategroup"), luckPerms.tabCompletePlayerCommand(player, "createg"));
                assertEquals(List.of("Test"), luckPerms.tabCompleteCommand(LibrarySender.console(message -> {}), "user Te"));
            }
        }
    }

    private static <T> T getSetting(LuckPermsLibraryBuilder builder, ConfigKey<T> key) {
        try (LuckPermsLibrary luckPerms = builder.start()) {
            return luckPerms.getBootstrap().getPlugin().getConfiguration().get(key);
        }
    }

    @Test
    public void testSettings(@TempDir Path dir) throws Exception {
        assertEquals("global", getSetting(builder(dir), ConfigKeys.SERVER));
        assertFalse(Files.exists(dir.resolve("config.yml")));

        // the default file is created
        assertEquals("global", getSetting(builder(dir).useConfigFile(true), ConfigKeys.SERVER));
        assertTrue(Files.exists(dir.resolve("config.yml")));

        // file < text < typed < system property
        Files.write(dir.resolve("config.yml"), "server: file\nsync-minutes: 7\n".getBytes(StandardCharsets.UTF_8));
        LuckPermsLibraryBuilder builder = builder(dir).useConfigFile(true);
        assertEquals("file", getSetting(builder, ConfigKeys.SERVER));
        builder.settings(ImmutableMap.of("server", "text"));
        assertEquals("text", getSetting(builder, ConfigKeys.SERVER));
        assertEquals(7, getSetting(builder, ConfigKeys.SYNC_TIME));
        builder.setting(ConfigKeys.SERVER, "typed");
        assertEquals("typed", getSetting(builder, ConfigKeys.SERVER));

        System.setProperty("luckperms.server", "property");
        try {
            assertEquals("property", getSetting(builder, ConfigKeys.SERVER));
        } finally {
            System.clearProperty("luckperms.server");
        }
    }

    @Test
    public void testInvalidStorageSettings(@TempDir Path dir) {
        Exception e = assertThrows(IllegalStateException.class, () -> builder(dir).settings(ImmutableMap.of("storage-method", "mariadbb")).start());
        assertTrue(e.getMessage().contains("mariadbb"), e.getMessage());

        e = assertThrows(IllegalStateException.class, () -> builder(dir)
                .settings(ImmutableMap.of("storage-method", "mariadb", "data.address", "localhost", "data.username", "luckperms"))
                .start());
        assertTrue(e.getMessage().contains("data.database, data.password (as environment variables: LUCKPERMS_DATA_DATABASE, LUCKPERMS_DATA_PASSWORD)"), e.getMessage());

        // empty values, but the password is allowed to be empty
        e = assertThrows(IllegalStateException.class, () -> builder(dir)
                .settings(ImmutableMap.of("storage-method", "mariadb", "data.address", "", "data.database", " ", "data.username", "luckperms", "data.password", ""))
                .start());
        assertTrue(e.getMessage().contains("data.address, data.database ("), e.getMessage());
        e = assertThrows(IllegalStateException.class, () -> builder(dir).settings(ImmutableMap.of("storage-method", "")).start());
        assertTrue(e.getMessage().contains("Unknown storage method"), e.getMessage());

        // credentials are not combined from different sources
        System.setProperty("luckperms.data.address", "localhost");
        try {
            e = assertThrows(IllegalStateException.class, () -> builder(dir)
                    .setting(ConfigKeys.STORAGE_METHOD, StorageType.MARIADB)
                    .setting(ConfigKeys.DATABASE_VALUES, new StorageCredentials("typed", "typed", "typed", "typed"))
                    .start());
            assertTrue(e.getMessage().contains("data.database, data.username, data.password"), e.getMessage());
        } finally {
            System.clearProperty("luckperms.data.address");
        }
    }

    @Test
    public void testApplicationInfo(@TempDir Path dir) {
        try (LuckPermsLibrary luckPerms = builder(dir).start()) {
            assertEquals(Platform.Type.LIBRARY, luckPerms.getApi().getPlatform().getType());
            assertEquals("Library", luckPerms.getBootstrap().getServerBrand());
            assertEquals("n/a", luckPerms.getBootstrap().getServerVersion());
        }
        try (LuckPermsLibrary luckPerms = builder(dir).application("test", "1.0").start()) {
            assertEquals("test", luckPerms.getBootstrap().getServerBrand());
            assertEquals("1.0", luckPerms.getBootstrap().getServerVersion());
        }
    }

    @Test
    public void testDataSource(@TempDir Path dir) throws Exception {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl("jdbc:h2:" + dir.resolve("application").toAbsolutePath());
        config.setAutoCommit(false); // LuckPerms needs to handle this
        config.setMaximumPoolSize(2);

        try (HikariDataSource dataSource = new HikariDataSource(config)) {
            try (LuckPermsLibrary luckPerms = builder(dir).dataSource(dataSource).start()) {
                addNodes(luckPerms, Node.builder("test.saved").build());
            }

            // still open, and the settings of the application are unchanged
            try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
                assertFalse(connection.getAutoCommit());
                try (ResultSet rs = statement.executeQuery("SELECT permission FROM `luckperms_user_permissions` WHERE permission = 'test.saved'")) {
                    assertTrue(rs.next());
                    assertEquals("test.saved", rs.getString(1));
                }
            }

            try (LuckPermsLibrary luckPerms = builder(dir).dataSource(dataSource).start()) {
                assertTrue(luckPerms.loadUser(UNIQUE_ID).join().hasPermission("test.saved"));
            }
        }

        // no database files other than the one of the application
        assertFalse(Files.exists(dir.resolve("luckperms-h2-v2.mv.db")));
    }

    @Test
    public void testOnlyOneInstance(@TempDir Path dir) {
        assertThrows(IllegalStateException.class, () -> LuckPermsLibrary.builder().start());

        LuckPermsLibrary luckPerms = builder(dir).start();
        assertThrows(IllegalStateException.class, () -> builder(dir).start());
        assertSame(luckPerms.getApi(), LuckPermsProvider.get());

        luckPerms.close();
        luckPerms.close();
        assertFails(IllegalStateException.class, () -> luckPerms.openSession(UNIQUE_ID));
        assertDoesNotThrow(() -> builder(dir).start().close());
    }

    @Test
    public void testFailedStart(@TempDir Path dir) {
        // unreachable database
        Exception e = assertThrows(IllegalStateException.class, () -> builder(dir)
                .setting(ConfigKeys.STORAGE_METHOD, StorageType.MARIADB)
                .setting(ConfigKeys.DATABASE_VALUES, new StorageCredentials("127.0.0.1:1", "luckperms", "luckperms", "luckperms", 10, 10, 1800000, 0, 250, ImmutableMap.of()))
                .start());
        assertTrue(e.getMessage().contains("Connection refused"), Throwables.getStackTraceAsString(e));

        // the application can still use the same database driver
        assertDoesNotThrow(() -> DriverManager.getDriver("jdbc:mariadb://localhost/test"));

        // missing driver
        e = assertThrows(IllegalStateException.class, () -> builder(dir)
                .setting(ConfigKeys.STORAGE_METHOD, StorageType.SQLITE)
                .setting(ConfigKeys.REDIS_ENABLED, true)
                .start());
        assertTrue(e.getMessage().contains("org.xerial:sqlite-jdbc:"), e.getMessage());
        assertTrue(e.getMessage().contains("redis.clients:jedis:"), e.getMessage());

        // nothing is left behind
        assertThrows(IllegalStateException.class, LuckPermsProvider::get);
        assertFalse(isTranslatorRegistered());
        assertDoesNotThrow(() -> builder(dir).start().close());
        assertFalse(Thread.getAllStackTraces().keySet().stream().anyMatch(thread -> thread.getName().startsWith("luckperms-")));
    }

    private static boolean isTranslatorRegistered() {
        return Iterables.any(GlobalTranslator.translator().sources(), translator -> translator.name().asString().equals("luckperms:main"));
    }

    @Test
    public void testNothingIsLeftBehindAfterClose(@TempDir Path dir) throws Exception {
        for (int i = 0; i < 3; i++) {
            try (LuckPermsLibrary luckPerms = builder(dir).start()) {
                luckPerms.executeConsoleCommand("info", message -> {}).join();
                assertTrue(isTranslatorRegistered());
            }
            assertFalse(isTranslatorRegistered());
        }

        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if (thread.getName().startsWith("luckperms-")) {
                thread.join(5000);
                assertFalse(thread.isAlive(), thread.getName());
            }
        }
    }

    @Test
    public void testUseAfterClose(@TempDir Path dir) {
        PlayerLuckPermsLibrary<TestPlayer> luckPerms = builder(dir).start(new TestPlatform());
        TestPlayer player = new TestPlayer(UNIQUE_ID, "Test", "a");
        luckPerms.openPlayerSession(player).join();
        luckPerms.close();

        List<Executable> calls = List.of(
                luckPerms::getApi,
                luckPerms::getStorageName,
                () -> luckPerms.getUser(player),
                luckPerms::getPlayerAdapter,
                () -> luckPerms.registerContextCalculator((target, consumer) -> {}),
                () -> luckPerms.tabCompletePlayerCommand(player, "")
        );
        for (Executable call : calls) {
            assertEquals("LuckPerms is not running", assertThrows(IllegalStateException.class, call).getMessage());
        }

        List<Supplier<CompletableFuture<?>>> futures = List.of(
                () -> luckPerms.loadUser(UNIQUE_ID),
                () -> luckPerms.modifyUser(UNIQUE_ID, user -> {}),
                () -> luckPerms.openSession(UNIQUE_ID),
                () -> luckPerms.openSession(UNIQUE_ID, "Test"),
                () -> luckPerms.openPlayerSession(player),
                () -> luckPerms.executeConsoleCommand("info", message -> {}),
                () -> luckPerms.executePlayerCommand(player, "info")
        );
        for (Supplier<CompletableFuture<?>> future : futures) {
            assertEquals("LuckPerms is not running", assertFails(IllegalStateException.class, future).getMessage());
        }
    }

    /** Asserts that the future fails, instead of the method throwing the exception */
    private static <T extends Throwable> T assertFails(Class<T> type, Supplier<CompletableFuture<?>> supplier) {
        CompletableFuture<?> future = supplier.get();
        return assertInstanceOf(type, assertThrows(CompletionException.class, future::join).getCause());
    }

    @Test
    public void testConcurrentClose(@TempDir Path dir) {
        LuckPermsLibrary luckPerms = builder(dir).start();
        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            futures.add(CompletableFuture.runAsync(() -> {
                luckPerms.close();
                // the api is unregistered near the end
                assertThrows(IllegalStateException.class, LuckPermsProvider::get);
            }));
        }
        CompletableFuture.allOf(futures.toArray(new CompletableFuture<?>[0])).join();
    }

    @Test
    public void testCloseWhileLoading(@TempDir Path dir) {
        // a separate directory each time, because it can take a moment until H2 has closed its files
        for (int i = 0; i < 5; i++) {
            List<CompletableFuture<UserSession>> futures = new ArrayList<>();
            try (LuckPermsLibrary luckPerms = builder(dir.resolve(String.valueOf(i))).start()) {
                for (int j = 0; j < 100; j++) {
                    futures.add(luckPerms.openSession(UUID.randomUUID()));
                }
            }

            // it doesn't matter if they were loaded or not, but nothing should wait forever
            for (CompletableFuture<UserSession> future : futures) {
                assertTimeoutPreemptively(Duration.ofSeconds(5), () -> future.handle((session, e) -> null).join());
            }
        }
    }

    @Test
    public void testUsernames(@TempDir Path dir) {
        try (LuckPermsLibrary luckPerms = builder(dir).start()) {
            assertFails(IllegalArgumentException.class, () -> luckPerms.openSession(UNIQUE_ID, ""));
            assertFails(IllegalArgumentException.class, () -> luckPerms.openSession(UNIQUE_ID, "a".repeat(17)));
            assertFalse(isOnline(luckPerms));

            luckPerms.openSession(UNIQUE_ID, "a".repeat(16)).join().close();
            luckPerms.openSession(UNIQUE_ID, ".Bedrock Name").join().close();
        }
    }

    /** A player type where multiple connections of the same user are equal */
    private static final class EqualPlayer {
        private final UUID uniqueId;
        private final String world;

        private EqualPlayer(UUID uniqueId, String world) {
            this.uniqueId = uniqueId;
            this.world = world;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof EqualPlayer && ((EqualPlayer) o).uniqueId.equals(this.uniqueId);
        }

        @Override
        public int hashCode() {
            return this.uniqueId.hashCode();
        }
    }

    @Test
    public void testContextsOfEqualPlayers(@TempDir Path dir) {
        PlayerPlatform<EqualPlayer> platform = PlayerPlatform.of(EqualPlayer.class, player -> player.uniqueId, player -> "Test");
        try (PlayerLuckPermsLibrary<EqualPlayer> luckPerms = builder(dir).start(platform)) {
            luckPerms.registerContextCalculator(ContextCalculator.forSingleContext("world", (EqualPlayer player) -> player.world));
            addNodes(luckPerms, Node.builder("test.world").withContext("world", "a").build());

            UserSession session1 = luckPerms.openPlayerSession(new EqualPlayer(UNIQUE_ID, "a")).join();
            UserSession session2 = luckPerms.openPlayerSession(new EqualPlayer(UNIQUE_ID, "b")).join();
            for (int i = 0; i < 100; i++) {
                assertTrue(session1.hasPermission("test.world"));
                assertFalse(session2.hasPermission("test.world"));
            }
        }
    }

    @Test
    public void testPlayersWithoutUsernames(@TempDir Path dir) {
        // the storage is shared with an application where the usernames mean something else
        UUID other = UUID.randomUUID();

        List<String> messages = new CopyOnWriteArrayList<>();
        PlayerPlatform<TestPlayer> platform = new PlayerPlatform<TestPlayer>() {
            @Override
            public Class<TestPlayer> getPlayerClass() {
                return TestPlayer.class;
            }

            @Override
            public UUID getUniqueId(TestPlayer player) {
                return player.uniqueId;
            }

            @Override
            public String getUsername(TestPlayer player) {
                return null;
            }

            @Override
            public void sendMessage(TestPlayer player, Component message) {
                messages.add(PlainTextComponentSerializer.plainText().serialize(message));
            }
        };

        try (PlayerLuckPermsLibrary<TestPlayer> luckPerms = builder(dir).setting(ConfigKeys.COMMANDS_RATE_LIMIT, false).start(platform)) {
            luckPerms.registerContextCalculator(ContextCalculator.forSingleContext("world", (TestPlayer player) -> player.world));
            luckPerms.openSession(other, "Notch").join().close();
            addNodes(luckPerms, Node.builder("test.world").withContext("world", "a").build(), Node.builder("luckperms.*").build());

            TestPlayer player = new TestPlayer(UNIQUE_ID, "Notch", "a");
            try (UserSession session = luckPerms.openPlayerSession(player).join()) {
                assertEquals(other, luckPerms.getApi().getUserManager().lookupUniqueId("Notch").join());
                assertEquals("notch", luckPerms.getApi().getUserManager().lookupUsername(other).join());

                // everything else works as usual
                assertTrue(isOnline(luckPerms));
                assertSame(player, luckPerms.getBootstrap().getPlayer(UNIQUE_ID).orElse(null));
                assertTrue(session.hasPermission("test.world"));
                assertTrue(session.getUser().getCachedData().getPermissionData().checkPermission("test.world").asBoolean());

                luckPerms.executePlayerCommand(player, "creategroup staff").join();
                assertTrue(luckPerms.getApi().getGroupManager().isLoaded("staff"), messages.toString());
                messages.clear();
                luckPerms.executePlayerCommand(player, "log recent").join();
                assertTrue(messages.toString().contains(UNIQUE_ID.toString()), messages.toString());
            }
        }

        assertNull(PlayerPlatform.of(TestPlayer.class, player -> player.uniqueId).getUsername(new TestPlayer(UNIQUE_ID, "Notch", "a")));
    }

    @Test
    public void testApplicationIsAbleToExit(@TempDir Path dir) {
        Set<Thread> before = Thread.getAllStackTraces().keySet();
        try (LuckPermsLibrary luckPerms = builder(dir).start()) {
            luckPerms.executeConsoleCommand("info", message -> {}).join();
            luckPerms.openSession(UNIQUE_ID).join().close();

            for (Thread thread : Thread.getAllStackTraces().keySet()) {
                assertTrue(thread.isDaemon() || before.contains(thread), thread.getName());
            }
        }
    }

    @Test
    public void testCloseWithTimeout(@TempDir Path dir) throws Exception {
        LuckPermsLibrary luckPerms = builder(dir).start();
        assertTrue(luckPerms.close(Duration.ofSeconds(30)));
        assertTrue(luckPerms.close(Duration.ZERO));

        // something is blocking a thread of LuckPerms
        LuckPermsLibrary blocked = builder(dir).start();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        blocked.modifyUser(UNIQUE_ID, user -> {
            started.countDown();
            try {
                finish.await();
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        });
        assertTrue(started.await(5, TimeUnit.SECONDS));

        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> assertFalse(blocked.close(Duration.ofMillis(200))));
        assertFails(IllegalStateException.class, () -> blocked.loadUser(UNIQUE_ID));

        // it continues in the background
        finish.countDown();
        assertTrue(blocked.close(Duration.ofSeconds(30)));
        assertThrows(IllegalStateException.class, LuckPermsProvider::get);
        blocked.close();
    }

    @Test
    public void testCloseInCallback(@TempDir Path dir) {
        LuckPermsLibrary luckPerms1 = builder(dir).start();
        assertFalse(luckPerms1.isWorkerThread());
        CompletableFuture<Boolean> closed = new CompletableFuture<>();
        luckPerms1.modifyUser(UNIQUE_ID, user -> {
            luckPerms1.close();
            closed.complete(luckPerms1.isWorkerThread());
        });
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> assertTrue(closed.join()));
        assertTimeoutPreemptively(Duration.ofSeconds(30), () -> luckPerms1.close());

        LuckPermsLibrary luckPerms2 = builder(dir).start();
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        luckPerms2.modifyUser(UNIQUE_ID, user -> result.complete(luckPerms2.close(Duration.ofSeconds(30))));
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> assertFalse(result.join()));
        assertTrue(luckPerms2.close(Duration.ofSeconds(30)));

        // in a command, which is not executed by one of the worker threads
        LuckPermsLibrary luckPerms3 = builder(dir).start();
        assertTimeoutPreemptively(Duration.ofSeconds(30), () -> {
            luckPerms3.executeConsoleCommand("info", message -> luckPerms3.close()).handle((r, e) -> null).join();
            luckPerms3.close();
        });

        // by something which is called while LuckPerms is stopping
        LuckPermsLibrary luckPerms4 = builder(dir).start();
        AtomicInteger calls = new AtomicInteger();
        luckPerms4.getBootstrap().getPlugin().getExtensionManager().loadExtension(new Extension() {
            @Override
            public void load() {

            }

            @Override
            public void unload() {
                assertTrue(luckPerms4.isWorkerThread());
                luckPerms4.close();
                assertFalse(luckPerms4.close(Duration.ofSeconds(30)));
                calls.incrementAndGet();
            }
        });
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> luckPerms4.close());
        assertEquals(1, calls.get());
    }

    @Test
    public void testPendingChangesAreSavedBeforeClose(@TempDir Path dir) {
        List<UUID> uniqueIds = new ArrayList<>();
        List<CompletableFuture<Void>> futures = new ArrayList<>();
        try (LuckPermsLibrary luckPerms = builder(dir).start()) {
            for (int i = 0; i < 200; i++) {
                UUID uniqueId = UUID.randomUUID();
                uniqueIds.add(uniqueId);
                futures.add(luckPerms.modifyUser(uniqueId, user -> user.data().add(Node.builder("test.saved").build())));
            }
        }

        try (LuckPermsLibrary luckPerms = builder(dir).start()) {
            for (int i = 0; i < 200; i++) {
                assertTrue(futures.get(i).isDone());
                futures.get(i).join();
                assertTrue(luckPerms.loadUser(uniqueIds.get(i)).join().hasPermission("test.saved"));
            }
        }
    }

    @Test
    public void testFailuresCausedByClose(@TempDir Path dir) {
        int failures = 0;
        // a separate directory each time, because it can take a moment until H2 has closed its files
        for (int i = 0; i < 5; i++) {
            List<CompletableFuture<?>> futures = new ArrayList<>();
            try (LuckPermsLibrary luckPerms = builder(dir.resolve(String.valueOf(i))).start()) {
                for (int j = 0; j < 100; j++) {
                    futures.add(luckPerms.loadUser(UUID.randomUUID()).thenApply(user -> Node.builder("test").build()));
                    futures.add(luckPerms.loadUser(UUID.randomUUID()));
                    futures.add(luckPerms.openSession(UUID.randomUUID()));
                    futures.add(luckPerms.openSession(UUID.randomUUID(), "Test" + j));
                }
            }
            for (int j = 0; j < futures.size(); j++) {
                if (j % 4 == 0) {
                    continue; // the callback of the application
                }
                Throwable e = futures.get(j).handle((r, ex) -> ex).orTimeout(5, TimeUnit.SECONDS).join();
                if (e != null) {
                    failures++;
                    Throwable cause = e instanceof CompletionException ? e.getCause() : e;
                    assertEquals(IllegalStateException.class, cause.getClass(), Throwables.getStackTraceAsString(e));
                    assertEquals("LuckPerms is not running", cause.getMessage());
                }
            }
        }
        assertTrue(failures > 0);

        // failures which have nothing to do with it are not changed
        try (LuckPermsLibrary luckPerms = builder(dir).start()) {
            assertFails(UnsupportedOperationException.class, () -> luckPerms.modifyUser(UNIQUE_ID, user -> {
                throw new UnsupportedOperationException();
            }));
        }
    }

    @Test
    public void testStorageName(@TempDir Path dir) {
        try (LuckPermsLibrary luckPerms = builder(dir).start()) {
            assertEquals("H2", luckPerms.getStorageName());
        }
    }

    @Test
    public void testConnectionsOfApplicationAreRestored(@TempDir Path dir) throws Exception {
        AtomicInteger networkTimeout = new AtomicInteger(900_000);
        Set<Integer> usedNetworkTimeouts = ConcurrentHashMap.newKeySet();

        // always the same connection, without a pool which resets it
        try (Connection connection = DriverManager.getConnection("jdbc:h2:" + dir.resolve("application").toAbsolutePath())) {
            connection.setAutoCommit(false);

            Connection shared = (Connection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Connection.class}, (proxy, method, args) -> {
                switch (method.getName()) {
                    case "close":
                        return null;
                    case "getNetworkTimeout": // not supported by H2
                        return networkTimeout.get();
                    case "setNetworkTimeout":
                        networkTimeout.set((int) args[1]);
                        return null;
                    default:
                        if (method.getName().startsWith("prepareStatement") || method.getName().equals("createStatement")) {
                            usedNetworkTimeouts.add(networkTimeout.get());
                            assertTrue(connection.getAutoCommit());
                        }
                        return method.invoke(connection, args);
                }
            });
            DataSource dataSource = mock(DataSource.class);
            when(dataSource.getConnection()).thenReturn(shared);

            ConnectionFactory connectionFactory = LibraryStorageFactory.createConnectionFactory(dataSource);
            for (int hostNetworkTimeout : new int[]{900_000, 0, 5_000}) {
                networkTimeout.set(hostNetworkTimeout);
                usedNetworkTimeouts.clear();

                Connection lent = connectionFactory.getConnection();
                try (Statement statement = lent.createStatement()) {
                    statement.execute("SELECT 1");
                }
                lent.close();
                lent.close();

                // the shorter one is used
                assertEquals(Set.of(hostNetworkTimeout == 5_000 ? 5_000 : 30_000), usedNetworkTimeouts);
                assertEquals(hostNetworkTimeout, networkTimeout.get());
                assertFalse(connection.getAutoCommit());
            }
        }
    }
}
