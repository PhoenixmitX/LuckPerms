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

import me.lucko.luckperms.common.model.User;
import me.lucko.luckperms.common.verbose.event.CheckOrigin;
import net.kyori.adventure.text.Component;
import net.luckperms.api.query.QueryOptions;
import net.luckperms.api.util.Tristate;

import java.util.Locale;
import java.util.UUID;

/**
 * A player of the application, as a {@link LibrarySender}.
 *
 * @param <P> the player type
 */
final class LibraryPlayerSender<P> implements LibrarySender {
    private final LPLibraryPlugin<P> plugin;
    private final PlayerPlatform<P> platform;
    private final P player;

    LibraryPlayerSender(LPLibraryPlugin<P> plugin, PlayerPlatform<P> platform, P player) {
        this.plugin = plugin;
        this.platform = platform;
        this.player = player;
    }

    @Override
    public UUID getUniqueId() {
        return this.platform.getUniqueId(this.player);
    }

    @Override
    public String getName() {
        String username = this.platform.getUsername(this.player);
        return username != null ? username : getUniqueId().toString();
    }

    @Override
    public void sendMessage(Component message) {
        this.platform.sendMessage(this.player, message);
    }

    @Override
    public Tristate getPermissionValue(String permission) {
        User user = this.plugin.getUserManager().getIfLoaded(getUniqueId());
        if (user == null) {
            return Tristate.UNDEFINED;
        }

        QueryOptions queryOptions = this.plugin.getContextManager().getQueryOptions(this.player);
        return user.getCachedData().getPermissionData(queryOptions).checkPermission(permission, CheckOrigin.PLATFORM_API_HAS_PERMISSION).result();
    }

    @Override
    public Locale getLocale() {
        return this.platform.getLocale(this.player);
    }

    @Override
    public void performCommand(String command) {
        this.platform.performCommand(this.player, command);
    }
}
