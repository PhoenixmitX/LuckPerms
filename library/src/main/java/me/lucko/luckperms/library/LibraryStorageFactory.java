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

import com.google.common.collect.ImmutableSet;
import me.lucko.luckperms.common.config.ConfigKeys;
import me.lucko.luckperms.common.plugin.LuckPermsPlugin;
import me.lucko.luckperms.common.sender.Sender;
import me.lucko.luckperms.common.storage.Storage;
import me.lucko.luckperms.common.storage.StorageFactory;
import me.lucko.luckperms.common.storage.StorageMetadata;
import me.lucko.luckperms.common.storage.StorageType;
import me.lucko.luckperms.common.storage.implementation.sql.SqlStorage;
import me.lucko.luckperms.common.storage.implementation.sql.StatementProcessor;
import me.lucko.luckperms.common.storage.implementation.sql.connection.ConnectionFactory;
import me.lucko.luckperms.common.storage.implementation.sql.connection.file.H2ConnectionFactory;
import me.lucko.luckperms.common.storage.implementation.sql.connection.hikari.MariaDbConnectionFactory;
import me.lucko.luckperms.common.storage.implementation.sql.connection.hikari.MySqlConnectionFactory;
import me.lucko.luckperms.common.storage.implementation.sql.connection.hikari.PostgresConnectionFactory;
import me.lucko.luckperms.common.storage.misc.StorageCredentials;
import org.jspecify.annotations.Nullable;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Set;

/**
 * A {@link StorageFactory} which fails if the storage is not usable, and is able to use a {@link DataSource} provided by
 * the application.
 */
public class LibraryStorageFactory extends StorageFactory {
    private static final StorageCredentials NO_CREDENTIALS = new StorageCredentials(null, null, null, null);

    private final LuckPermsPlugin plugin;
    private final @Nullable DataSource dataSource;

    public LibraryStorageFactory(LuckPermsPlugin plugin, @Nullable DataSource dataSource) {
        super(plugin);
        this.plugin = plugin;
        this.dataSource = dataSource;
    }

    @Override
    public Set<StorageType> getRequiredTypes() {
        if (this.dataSource != null) {
            return ImmutableSet.of(); // the application already has everything needed by its data source
        }
        return super.getRequiredTypes();
    }

    @Override
    public Storage getInstance() {
        Storage storage = this.dataSource != null ? createStorage(this.dataSource) : super.getInstance();
        try {
            // errors are only logged when the storage is initialised, so check if it can be used
            storage.getPlayerName(Sender.CONSOLE_UUID).join();
        } catch (RuntimeException e) {
            storage.shutdown();
            throw e;
        }
        return storage;
    }

    private Storage createStorage(DataSource dataSource) {
        ConnectionFactory connectionFactory = createConnectionFactory(dataSource);
        this.plugin.getLogger().info("Loading storage provider... [" + connectionFactory.getImplementationName() + ", using the data source of the application]");

        Storage storage = new Storage(this.plugin, new SqlStorage(this.plugin, connectionFactory, this.plugin.getConfiguration().get(ConfigKeys.SQL_TABLE_PREFIX)));
        storage.init();
        return storage;
    }

    private static Connection getConnection(DataSource dataSource) throws SQLException {
        Connection connection = dataSource.getConnection();
        try {
            // changes are never committed explicitly
            if (!connection.getAutoCommit()) {
                connection.setAutoCommit(true);
            }
        } catch (SQLException e) {
            connection.close();
            throw e;
        }
        return connection;
    }

    static ConnectionFactory createConnectionFactory(DataSource dataSource) {
        String database;
        try (Connection connection = dataSource.getConnection()) {
            database = connection.getMetaData().getDatabaseProductName();
        } catch (SQLException e) {
            throw new IllegalStateException("Unable to connect to the database", e);
        }

        // the messaging service depends on the type of the connection factory
        switch (database) {
            case "MariaDB":
                return new MariaDbConnectionFactory(NO_CREDENTIALS) {
                    @Override
                    public void init(LuckPermsPlugin plugin) {

                    }

                    @Override
                    public Connection getConnection() throws SQLException {
                        return LibraryStorageFactory.getConnection(dataSource);
                    }
                };
            case "MySQL":
                return new MySqlConnectionFactory(NO_CREDENTIALS) {
                    @Override
                    public void init(LuckPermsPlugin plugin) {

                    }

                    @Override
                    public Connection getConnection() throws SQLException {
                        return LibraryStorageFactory.getConnection(dataSource);
                    }
                };
            case "PostgreSQL":
                return new PostgresConnectionFactory(NO_CREDENTIALS) {
                    @Override
                    public void init(LuckPermsPlugin plugin) {

                    }

                    @Override
                    public Connection getConnection() throws SQLException {
                        return LibraryStorageFactory.getConnection(dataSource);
                    }
                };
            case "H2":
                return new H2DataSourceConnectionFactory(dataSource);
            default:
                throw new IllegalStateException("Unsupported database: " + database);
        }
    }

    private static final class H2DataSourceConnectionFactory implements ConnectionFactory {
        private final DataSource dataSource;

        private H2DataSourceConnectionFactory(DataSource dataSource) {
            this.dataSource = dataSource;
        }

        @Override
        public String getImplementationName() {
            return "H2";
        }

        @Override
        public void init(LuckPermsPlugin plugin) {

        }

        @Override
        public void shutdown() {

        }

        @Override
        public StorageMetadata getMeta() {
            return new StorageMetadata();
        }

        @Override
        public StatementProcessor getStatementProcessor() {
            return H2ConnectionFactory.STATEMENT_PROCESSOR;
        }

        @Override
        public Connection getConnection() throws SQLException {
            return LibraryStorageFactory.getConnection(this.dataSource);
        }
    }
}
