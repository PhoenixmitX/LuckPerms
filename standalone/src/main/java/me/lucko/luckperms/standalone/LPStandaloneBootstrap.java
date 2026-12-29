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

package me.lucko.luckperms.standalone;

import me.lucko.luckperms.common.loader.LoaderBootstrap;
import me.lucko.luckperms.common.plugin.bootstrap.BootstrappedWithLoader;
import me.lucko.luckperms.common.plugin.classpath.ClassPathAppender;
import me.lucko.luckperms.common.plugin.classpath.JarInJarClassPathAppender;
import me.lucko.luckperms.common.plugin.logging.Log4jPluginLogger;
import me.lucko.luckperms.common.plugin.scheduler.JavaSchedulerAdapter;
import me.lucko.luckperms.common.plugin.scheduler.SchedulerAdapter;
import me.lucko.luckperms.library.LPLibraryBootstrap;
import me.lucko.luckperms.library.LuckPermsLibrary;
import me.lucko.luckperms.library.PlayerPlatform;
import me.lucko.luckperms.standalone.app.LuckPermsApplication;
import me.lucko.luckperms.standalone.app.integration.StandaloneSender;
import net.luckperms.api.platform.Platform;

import java.nio.file.Paths;

/**
 * Bootstrap plugin for LuckPerms running as a standalone app.
 */
public class LPStandaloneBootstrap extends LPLibraryBootstrap<StandaloneSender> implements LoaderBootstrap, BootstrappedWithLoader {
    private final LuckPermsApplication loader;
    private final ClassPathAppender classPathAppender;

    public LPStandaloneBootstrap(LuckPermsApplication loader) {
        this(loader, new JarInJarClassPathAppender(LPStandaloneBootstrap.class.getClassLoader()));
    }

    // visible for testing
    protected LPStandaloneBootstrap(LuckPermsApplication loader, ClassPathAppender classPathAppender) {
        super(LuckPermsLibrary.builder()
                .dataDirectory(Paths.get("data"))
                .logger(new Log4jPluginLogger(LuckPermsApplication.LOGGER))
                .application("standalone", "n/a")
                .useConfigFile(true), PlayerPlatform.of(StandaloneSender.class, StandaloneSender::getUniqueId, StandaloneSender::getName));
        this.loader = loader;
        this.classPathAppender = classPathAppender;
    }

    @Override
    protected SchedulerAdapter createScheduler() {
        // this is what keeps the app running if there is no terminal, for example in a container
        return new JavaSchedulerAdapter(this);
    }

    @Override
    protected LPStandalonePlugin createPlugin() {
        return new LPStandalonePlugin(this);
    }

    @Override
    public LuckPermsApplication getLoader() {
        return this.loader;
    }

    @Override
    public Platform.Type getType() {
        return Platform.Type.STANDALONE;
    }

    @Override
    public ClassPathAppender getClassPathAppender() {
        return this.classPathAppender;
    }

}
