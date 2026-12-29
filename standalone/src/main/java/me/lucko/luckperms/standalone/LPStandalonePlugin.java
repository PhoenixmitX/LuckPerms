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

import me.lucko.luckperms.common.dependencies.Dependency;
import me.lucko.luckperms.common.dependencies.DependencyManager;
import me.lucko.luckperms.common.dependencies.DependencyManagerImpl;
import me.lucko.luckperms.common.dependencies.DependencyRepository;
import me.lucko.luckperms.common.storage.StorageFactory;
import me.lucko.luckperms.library.LPLibraryPlugin;
import me.lucko.luckperms.library.LibrarySender;
import me.lucko.luckperms.standalone.app.LuckPermsApplication;
import me.lucko.luckperms.standalone.app.integration.StandaloneSender;
import me.lucko.luckperms.standalone.app.integration.StandaloneUser;
import net.luckperms.api.LuckPerms;

import java.util.Set;

/**
 * LuckPerms implementation for the standalone app.
 */
public class LPStandalonePlugin extends LPLibraryPlugin<StandaloneSender> {
    private final LPStandaloneBootstrap bootstrap;

    public LPStandalonePlugin(LPStandaloneBootstrap bootstrap) {
        super(bootstrap);
        this.bootstrap = bootstrap;
    }

    @Override
    public LPStandaloneBootstrap getBootstrap() {
        return this.bootstrap;
    }

    public LuckPermsApplication getLoader() {
        return this.bootstrap.getLoader();
    }

    @Override
    protected DependencyManager createDependencyManager() {
        return new DependencyManagerImpl(this, DependencyRepository.REMOTE_MAVEN_REPOSITORIES);
    }

    @Override
    protected StorageFactory createStorageFactory() {
        return new StorageFactory(this);
    }

    @Override
    protected Set<Dependency> getGlobalDependencies() {
        Set<Dependency> dependencies = super.getGlobalDependencies();
        dependencies.remove(Dependency.ADVENTURE);
        dependencies.add(Dependency.CONFIGURATE_CORE);
        dependencies.add(Dependency.CONFIGURATE_YAML);
        dependencies.add(Dependency.SNAKEYAML);
        return dependencies;
    }

    @Override
    protected void registerCommands() {
        super.registerCommands();
        getLoader().setCommandExecutor(new StandaloneCommandExecutor(this));
    }

    @Override
    protected void registerApiOnPlatform(LuckPerms api) {
        getLoader().setApi(api);
    }

    @Override
    protected LibrarySender createConsoleSender() {
        return new StandaloneLibrarySender(StandaloneUser.INSTANCE);
    }

}
