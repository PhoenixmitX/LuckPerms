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

package me.lucko.luckperms.common.messaging;

import me.lucko.luckperms.common.messaging.sql.AbstractSqlMessenger;
import me.lucko.luckperms.common.plugin.logging.PluginLogger;
import net.luckperms.api.messenger.IncomingMessageConsumer;
import net.luckperms.api.messenger.message.OutgoingMessage;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

public class SqlMessengerTest {

    private interface ConnectionSupplier {
        Connection getConnection() throws SQLException;
    }

    private static final class TestMessenger extends AbstractSqlMessenger {
        private volatile ConnectionSupplier connectionSupplier;

        private TestMessenger(PluginLogger logger, ConnectionSupplier connectionSupplier) {
            super(logger, mock(IncomingMessageConsumer.class));
            this.connectionSupplier = connectionSupplier;
        }

        @Override
        protected Connection getConnection() throws SQLException {
            return this.connectionSupplier.getConnection();
        }

        @Override
        protected String getTableName() {
            return "test";
        }
    }

    @Test
    public void testErrorsAreLoggedOncePerOutage() {
        ConnectionSupplier working = () -> mock(Connection.class, RETURNS_DEEP_STUBS);
        ConnectionSupplier broken = () -> {
            throw new SQLException("test");
        };

        PluginLogger logger = mock(PluginLogger.class);
        TestMessenger messenger = new TestMessenger(logger, working);
        messenger.pollMessages();
        verifyNoMoreInteractions(logger);

        for (int outage = 1; outage <= 2; outage++) {
            messenger.connectionSupplier = broken;
            for (int i = 0; i < 10; i++) {
                messenger.pollMessages();
                messenger.runHousekeeping();
            }
            verify(logger, times(outage)).warn(anyString(), any(SQLException.class));

            messenger.connectionSupplier = working;
            messenger.pollMessages();
            messenger.pollMessages();
            verify(logger, times(outage)).info(anyString());
        }

        // a message which wasn't sent is always reported
        messenger.connectionSupplier = broken;
        messenger.sendOutgoingMessage(mock(OutgoingMessage.class));
        messenger.sendOutgoingMessage(mock(OutgoingMessage.class));
        verify(logger, times(3)).warn(anyString(), any(SQLException.class));
        verify(logger, times(1)).warn(anyString());
        verifyNoMoreInteractions(logger);
    }

    @Test
    public void testLateErrorsAreNotANewOutage() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch fail = new CountDownLatch(1);

        PluginLogger logger = mock(PluginLogger.class);
        TestMessenger messenger = new TestMessenger(logger, () -> {
            started.countDown();
            try {
                fail.await();
            } catch (InterruptedException e) {
                // ignore
            }
            throw new SQLException("test");
        });

        // starts during the outage, and is still waiting when it is over
        CompletableFuture<Void> housekeeping = CompletableFuture.runAsync(messenger::runHousekeeping);
        assertTrue(started.await(5, TimeUnit.SECONDS));
        messenger.connectionSupplier = () -> mock(Connection.class, RETURNS_DEEP_STUBS);
        messenger.pollMessages();

        fail.countDown();
        housekeeping.get(5, TimeUnit.SECONDS);
        verifyNoMoreInteractions(logger);
    }

    @Test
    public void testPollsDoNotPileUp() throws Exception {
        AtomicInteger connections = new AtomicInteger();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch respond = new CountDownLatch(1);

        TestMessenger messenger = new TestMessenger(mock(PluginLogger.class), () -> {
            connections.incrementAndGet();
            started.countDown();
            try {
                respond.await();
            } catch (InterruptedException e) {
                throw new SQLException(e);
            }
            return mock(Connection.class, RETURNS_DEEP_STUBS);
        });

        CompletableFuture<Void> first = CompletableFuture.runAsync(messenger::pollMessages);
        assertTrue(started.await(5, TimeUnit.SECONDS));
        for (int i = 0; i < 5; i++) {
            CompletableFuture.runAsync(messenger::pollMessages).get(5, TimeUnit.SECONDS);
        }
        assertEquals(1, connections.get());

        respond.countDown();
        first.get(5, TimeUnit.SECONDS);
        messenger.pollMessages();
        assertEquals(2, connections.get());
    }
}
