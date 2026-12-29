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
import me.lucko.luckperms.common.dependencies.Dependency;
import me.lucko.luckperms.common.dependencies.DependencyManager;
import me.lucko.luckperms.common.dependencies.DependencyRegistry;
import me.lucko.luckperms.common.storage.StorageType;
import net.luckperms.api.platform.Platform;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A {@link DependencyManager} for when all of the dependencies are already on the class path.
 *
 * <p>Instead of downloading missing dependencies, it reports which ones need to be added to the application.</p>
 */
public class LibraryDependencyManager implements DependencyManager {

    /** The optional dependencies, and a class which exists if the dependency is present */
    private static final Map<Dependency, String> OPTIONAL_DEPENDENCIES = ImmutableMap.<Dependency, String>builder()
            .put(Dependency.HIKARI, "com.zaxxer.hikari.HikariDataSource")
            .put(Dependency.MARIADB_DRIVER, "org.mariadb.jdbc.Driver")
            .put(Dependency.MYSQL_DRIVER, "com.mysql.cj.jdbc.Driver")
            .put(Dependency.POSTGRESQL_DRIVER, "org.postgresql.Driver")
            .put(Dependency.H2_DRIVER, "org.h2.Driver")
            .put(Dependency.SQLITE_DRIVER, "org.sqlite.JDBC")
            .put(Dependency.MONGODB_DRIVER_CORE, "com.mongodb.ConnectionString")
            .put(Dependency.MONGODB_DRIVER_LEGACY, "com.mongodb.MongoClient")
            .put(Dependency.MONGODB_DRIVER_SYNC, "com.mongodb.client.MongoDatabase")
            .put(Dependency.MONGODB_DRIVER_BSON, "org.bson.Document")
            .put(Dependency.HOCON_CONFIG, "com.typesafe.config.Config")
            .put(Dependency.TOML4J, "com.moandjiezana.toml.Toml")
            .put(Dependency.JEDIS, "redis.clients.jedis.Jedis")
            .put(Dependency.COMMONS_POOL_2, "org.apache.commons.pool2.ObjectPool")
            .put(Dependency.NATS, "io.nats.client.Connection")
            .put(Dependency.RABBITMQ, "com.rabbitmq.client.Connection")
            .build();

    @Override
    public void loadDependencies(Set<Dependency> dependencies) {

    }

    @Override
    public void loadStorageDependencies(Set<StorageType> storageTypes, boolean redis, boolean rabbitmq, boolean nats) {
        List<String> missing = new DependencyRegistry(Platform.Type.LIBRARY).resolveStorageDependencies(storageTypes, redis, rabbitmq, nats).stream()
                .filter(dependency -> !isPresent(dependency))
                .map(Dependency::getMavenCoordinates)
                .collect(Collectors.toList());

        if (!missing.isEmpty()) {
            throw new IllegalStateException("The configuration of LuckPerms requires dependencies which are missing from the class path: " + String.join(", ", missing));
        }
    }

    private boolean isPresent(Dependency dependency) {
        String className = OPTIONAL_DEPENDENCIES.get(dependency);
        if (className == null) {
            return true;
        }

        try {
            Class.forName(className, false, getClass().getClassLoader());
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    @Override
    public ClassLoader obtainClassLoaderWith(Set<Dependency> dependencies) {
        return getClass().getClassLoader();
    }

    @Override
    public void close() {

    }
}
