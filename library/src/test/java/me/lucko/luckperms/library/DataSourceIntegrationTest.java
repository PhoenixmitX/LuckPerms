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

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import me.lucko.luckperms.common.config.ConfigKeys;
import net.luckperms.api.messaging.MessagingService;
import net.luckperms.api.node.Node;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
@Tag("docker")
public class DataSourceIntegrationTest {

    private static void test(Path dir, String url, String username, String expectedMessagingService) {
        UUID uniqueId = UUID.randomUUID();

        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(url);
        config.setUsername(username);
        config.setPassword("passw0rd");
        try (HikariDataSource dataSource = new HikariDataSource(config)) {
            for (int i = 0; i < 2; i++) {
                try (LuckPermsLibrary luckPerms = LuckPermsLibrary.builder().dataDirectory(dir).setting(ConfigKeys.AUTO_INSTALL_TRANSLATIONS, false).dataSource(dataSource).start()) {
                    assertEquals(expectedMessagingService, luckPerms.getApi().getMessagingService().map(MessagingService::getName).orElse(null));
                    assertEquals(i == 1, luckPerms.loadUser(uniqueId).join().hasPermission("test"));
                    luckPerms.modifyUser(uniqueId, user -> user.data().add(Node.builder("test").build())).join();
                }
                assertTrue(dataSource.isRunning());
            }
        }
    }

    @Nested
    class MariaDb {

        @Container
        private final GenericContainer<?> container = new GenericContainer<>(DockerImageName.parse("mariadb"))
                .withEnv("MARIADB_ROOT_PASSWORD", "passw0rd")
                .withEnv("MARIADB_DATABASE", "minecraft")
                .withExposedPorts(3306);

        @Test
        public void testMariaDb(@TempDir Path dir) {
            test(dir, "jdbc:mariadb://" + this.container.getHost() + ":" + this.container.getFirstMappedPort() + "/minecraft", "root", "Sql");
        }
    }

    @Nested
    class MySql {

        @Container
        private final GenericContainer<?> container = new GenericContainer<>(DockerImageName.parse("mysql:8"))
                .withEnv("MYSQL_ROOT_PASSWORD", "passw0rd")
                .withEnv("MYSQL_DATABASE", "minecraft")
                .withExposedPorts(3306);

        @Test
        public void testMySql(@TempDir Path dir) {
            test(dir, "jdbc:mysql://" + this.container.getHost() + ":" + this.container.getFirstMappedPort() + "/minecraft", "root", "Sql");
        }
    }

    @Nested
    class Postgres {

        @Container
        private final GenericContainer<?> container = new GenericContainer<>(DockerImageName.parse("postgres"))
                .withEnv("POSTGRES_PASSWORD", "passw0rd")
                .withExposedPorts(5432);

        @Test
        public void testPostgres(@TempDir Path dir) {
            test(dir, "jdbc:postgresql://" + this.container.getHost() + ":" + this.container.getFirstMappedPort() + "/", "postgres", "PostgreSQL");
        }
    }
}
