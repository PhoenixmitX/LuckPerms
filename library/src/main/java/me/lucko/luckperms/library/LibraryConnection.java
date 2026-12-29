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

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.TimeUnit;

/**
 * A {@link Connection} of the application, which is configured in the way LuckPerms needs it until it is closed.
 *
 * <p>The previous configuration is restored before the connection is returned to the application, because not all
 * connection pools do this on their own.</p>
 */
final class LibraryConnection implements InvocationHandler {

    /** The same value as for the connections which are created by LuckPerms */
    private static final int NETWORK_TIMEOUT = (int) TimeUnit.SECONDS.toMillis(30);

    private final Connection delegate;
    private boolean restoreAutoCommit = false;
    private int restoreNetworkTimeout = -1;

    private LibraryConnection(Connection delegate) {
        this.delegate = delegate;
    }

    static Connection wrap(Connection delegate) throws SQLException {
        LibraryConnection connection = new LibraryConnection(delegate);
        try {
            connection.configure();
        } catch (SQLException | RuntimeException e) {
            connection.close();
            throw e;
        }
        return (Connection) Proxy.newProxyInstance(LibraryConnection.class.getClassLoader(), new Class<?>[]{Connection.class}, connection);
    }

    private void configure() throws SQLException {
        // changes are never committed explicitly
        if (!this.delegate.getAutoCommit()) {
            this.delegate.setAutoCommit(true);
            this.restoreAutoCommit = true;
        }

        try {
            int networkTimeout = this.delegate.getNetworkTimeout();
            if (networkTimeout == 0 || networkTimeout > NETWORK_TIMEOUT) {
                this.delegate.setNetworkTimeout(Runnable::run, NETWORK_TIMEOUT);
                this.restoreNetworkTimeout = networkTimeout;
            }
        } catch (SQLException | AbstractMethodError e) {
            // not supported by all drivers
        }
    }

    private void close() throws SQLException {
        try {
            if (this.restoreNetworkTimeout != -1) {
                this.delegate.setNetworkTimeout(Runnable::run, this.restoreNetworkTimeout);
            }
            if (this.restoreAutoCommit) {
                this.delegate.setAutoCommit(false);
            }
        } catch (SQLException e) {
            // the connection is broken
        } finally {
            this.restoreNetworkTimeout = -1;
            this.restoreAutoCommit = false;
            this.delegate.close();
        }
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        if (method.getName().equals("close")) {
            close();
            return null;
        }

        try {
            return method.invoke(this.delegate, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }
}
