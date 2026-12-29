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

import net.luckperms.api.cacheddata.CachedMetaData;
import net.luckperms.api.cacheddata.CachedPermissionData;
import net.luckperms.api.model.user.User;
import net.luckperms.api.query.QueryOptions;
import net.luckperms.api.util.Tristate;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * A user, with shortcuts for the most common lookups.
 *
 * <p>All lookups use the current contexts of the user and account for inheritance. They are cached and therefore
 * fast.</p>
 *
 * <p>Use {@link #getUser()} for everything else.</p>
 */
public class LibraryUser {
    private final User user;
    private final Supplier<QueryOptions> queryOptions;

    LibraryUser(User user, Supplier<QueryOptions> queryOptions) {
        this.user = user;
        this.queryOptions = queryOptions;
    }

    /**
     * Gets the LuckPerms API user.
     *
     * @return the user
     */
    public User getUser() {
        return this.user;
    }

    /**
     * Gets the unique id of the user.
     *
     * @return the unique id
     */
    public UUID getUniqueId() {
        return this.user.getUniqueId();
    }

    /**
     * Gets the current query options of the user, which include their contexts.
     *
     * @return the query options
     */
    public QueryOptions getQueryOptions() {
        return this.queryOptions.get();
    }

    /**
     * Gets the permission data of the user.
     *
     * @return the permission data
     */
    public CachedPermissionData getPermissionData() {
        return this.user.getCachedData().getPermissionData(getQueryOptions());
    }

    /**
     * Gets the meta data of the user.
     *
     * @return the meta data
     */
    public CachedMetaData getMetaData() {
        return this.user.getCachedData().getMetaData(getQueryOptions());
    }

    /**
     * Gets whether the user has a permission.
     *
     * @param permission the permission
     * @return true if the user has the permission, false if it is negated or not set
     */
    public boolean hasPermission(String permission) {
        return checkPermission(permission).asBoolean();
    }

    /**
     * Checks a permission, where it matters whether it is negated or not set at all.
     *
     * @param permission the permission
     * @return the result
     */
    public Tristate checkPermission(String permission) {
        return getPermissionData().checkPermission(permission);
    }

    /**
     * Gets a meta value.
     *
     * @param key the key
     * @return the value, if there is one
     */
    public Optional<String> getMetaValue(String key) {
        return Optional.ofNullable(getMetaData().getMetaValue(key));
    }

    /**
     * Gets a meta value, and transforms it to another type.
     *
     * <p>For example, to get an integer:</p>
     * <blockquote><pre>
     *     getMetaValue("max-homes", Integer::parseInt).orElse(1);
     * </pre></blockquote>
     *
     * @param key the key
     * @param valueTransformer the transformer, which can throw {@link IllegalArgumentException} for invalid values
     * @param <T> the type of the transformed result
     * @return the value, if there is a valid one
     */
    public <T> Optional<T> getMetaValue(String key, Function<String, ? extends T> valueTransformer) {
        return getMetaData().getMetaValue(key, valueTransformer);
    }

    /**
     * Gets the prefix.
     *
     * @return the prefix, if there is one
     */
    public Optional<String> getPrefix() {
        return Optional.ofNullable(getMetaData().getPrefix());
    }

    /**
     * Gets the suffix.
     *
     * @return the suffix, if there is one
     */
    public Optional<String> getSuffix() {
        return Optional.ofNullable(getMetaData().getSuffix());
    }

    /**
     * Gets the name of the primary group.
     *
     * @return the name of the group
     */
    public String getPrimaryGroup() {
        return this.user.getPrimaryGroup();
    }

    /**
     * Gets whether the user is in a group, either directly or because another group inherits from it.
     *
     * @param groupName the name of the group
     * @return true if the user is in the group
     */
    public boolean isInGroup(String groupName) {
        return this.user.getInheritedGroups(getQueryOptions()).stream().anyMatch(group -> group.getName().equalsIgnoreCase(groupName));
    }
}
