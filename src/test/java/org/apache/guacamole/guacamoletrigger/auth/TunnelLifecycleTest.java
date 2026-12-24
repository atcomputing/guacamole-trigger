/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.apache.guacamole.guacamoletrigger.auth;

import java.io.File;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.apache.guacamole.GuacamoleException;
import org.apache.guacamole.io.GuacamoleReader;
import org.apache.guacamole.io.GuacamoleWriter;
import org.apache.guacamole.io.ReaderGuacamoleReader;
import org.apache.guacamole.io.WriterGuacamoleWriter;
import org.apache.guacamole.net.GuacamoleSocket;
import org.apache.guacamole.net.GuacamoleTunnel;
import org.apache.guacamole.net.SimpleGuacamoleTunnel;
import org.apache.guacamole.net.auth.AbstractAuthenticatedUser;
import org.apache.guacamole.net.auth.AbstractAuthenticationProvider;
import org.apache.guacamole.net.auth.AuthenticatedUser;
import org.apache.guacamole.net.auth.AuthenticationProvider;
import org.apache.guacamole.net.auth.Credentials;
import org.apache.guacamole.protocol.ConfiguredGuacamoleSocket;
import org.apache.guacamole.protocol.GuacamoleConfiguration;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.Assume;

import static org.junit.Assert.*;

/**
 * Tests tunnel registration, command ordering, and owner isolation.
 */
public class TunnelLifecycleTest {

    /**
     * Directory containing the test command log.
     */
    private Path directory;

    /**
     * File to which test commands append event names.
     */
    private Path events;

    /**
     * Lifecycle under test.
     */
    private TunnelLifecycle lifecycle;

    /**
     * Default authenticated test user.
     */
    private AuthenticatedUser user;

    /**
     * Command used by the default test configuration.
     */
    private String startCommand;

    /**
     * Creates a temporary command log and lifecycle for Unix shell tests.
     *
     * @throws Exception
     *     If the temporary directory cannot be created.
     */
    @Before
    public void setUp() throws Exception {
        Assume.assumeFalse(System.getProperty("os.name").toLowerCase().contains("win"));
        directory = Files.createTempDirectory("guacamole-trigger-test");
        events = directory.resolve("events");
        startCommand = "echo started; echo start >> \"$eventlog\"";
        lifecycle = new TunnelLifecycle(new ConfigurationService() {
            @Override public int getPollTimeout() { return 0; }
            @Override public int getShutdownDelay() { return 1; }
            @Override public int getCommandTimeout() { return 5; }
            @Override public File getGuacamoleHome() { return directory.toFile(); }
            @Override public String getStartCommand() { return startCommand; }
            @Override public String getStopCommand() { return "echo stop >> \"$eventlog\""; }
            @Override public String getConsoleTitle() { return "Starting $hostname"; }
        });
        user = user("openid", "alice");
    }

    /**
     * Stops the lifecycle and removes temporary test files.
     *
     * @throws Exception
     *     If a temporary file cannot be removed.
     */
    @After
    public void tearDown() throws Exception {
        if (lifecycle != null)
            lifecycle.shutdown();
        if (events != null)
            Files.deleteIfExists(events);
        if (directory != null)
            Files.deleteIfExists(directory);
    }

    /**
     * Creates a user backed by an authentication-only provider.
     *
     * @param providerId
     *     Provider identifier.
     *
     * @param name
     *     User identifier.
     *
     * @return
     *     The test user.
     */
    private AuthenticatedUser user(String providerId, String name) {
        AuthenticationProvider provider = new AbstractAuthenticationProvider() {
            @Override public String getIdentifier() { return providerId; }
        };
        return new AbstractAuthenticatedUser(true) {
            @Override public String getIdentifier() { return name; }
            @Override public AuthenticationProvider getAuthenticationProvider() { return provider; }
            @Override public Credentials getCredentials() { return null; }
        };
    }

    /**
     * Creates a tunnel with an in-memory handshake and configurable hostname.
     *
     * @param hostname
     *     Configured host name.
     *
     * @return
     *     The connected test tunnel.
     *
     * @throws GuacamoleException
     *     If the test handshake fails.
     */
    private GuacamoleTunnel tunnel(String hostname) throws GuacamoleException {
        GuacamoleConfiguration configuration = new GuacamoleConfiguration();
        configuration.setProtocol("vnc");
        configuration.setParameter("hostname", hostname);
        configuration.setParameter("eventlog", events.toString());
        configuration.setParameter("trigger_secret", "sensitive");
        if (hostname.startsWith("blocker"))
            configuration.setParameter("trigger_block", "1");
        GuacamoleSocket socket = new GuacamoleSocket() {
            private volatile boolean open = true;
            private final GuacamoleReader reader = new ReaderGuacamoleReader(
                    new StringReader("4.args;5.ready,2.id;"));
            private final GuacamoleWriter writer = new WriterGuacamoleWriter(new StringWriter());
            @Override public GuacamoleReader getReader() { return reader; }
            @Override public GuacamoleWriter getWriter() { return writer; }
            @Override public void close() { open = false; }
            @Override public boolean isOpen() { return open; }
        };
        return new SimpleGuacamoleTunnel(new ConfiguredGuacamoleSocket(socket, configuration));
    }

    /**
     * Counts matching lines in the command event log.
     *
     * @param event
     *     Event name to count.
     *
     * @return
     *     Number of matching lines.
     */
    private long count(String event) {
        try {
            return Files.exists(events) ? Files.readAllLines(events).stream().filter(event::equals).count() : 0;
        }
        catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    /**
     * Waits for an asynchronous test condition and fails if it does not occur.
     *
     * @param condition
     *     Condition to await.
     *
     * @throws Exception
     *     If the wait is interrupted.
     */
    private void await(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline)
            Thread.sleep(20);
        assertTrue("Timed out waiting for expected state", condition.getAsBoolean());
    }

    /**
     * Verifies that concurrent tunnels share a host and stop only after the
     * final tunnel closes.
     *
     * @throws Exception
     *     If setup or an asynchronous operation fails.
     */
    @Test
    public void concurrentConnectionsShareOneHostAndStopOnlyAfterLastClose() throws Exception {
        startCommand += "; sleep 1";
        List<GuacamoleTunnel> all = new ArrayList<>();
        for (int i = 0; i < 12; i++)
            all.add(tunnel("lab"));
        ExecutorService callers = Executors.newFixedThreadPool(all.size());
        CountDownLatch ready = new CountDownLatch(all.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<java.util.concurrent.Future<?>> calls = new ArrayList<>();
            for (GuacamoleTunnel tunnel : all)
                calls.add(callers.submit(() -> {
                    ready.countDown();
                    start.await();
                    lifecycle.connected(user, tunnel);
                    return null;
                }));
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            for (java.util.concurrent.Future<?> call : calls)
                call.get(5, TimeUnit.SECONDS);
        }
        finally {
            callers.shutdownNow();
        }
        await(() -> count("start") == 1);
        for (int i = 0; i < all.size() - 1; i++) {
            lifecycle.closing(all.get(i));
            all.get(i).close();
        }
        Thread.sleep(1500);
        assertEquals(0, count("stop"));
        GuacamoleTunnel last = all.get(all.size() - 1);
        lifecycle.closing(last);
        last.close();
        await(() -> count("stop") == 1);
        assertEquals(1, count("start"));
    }

    /**
     * Verifies that vetoed closes and reconnects do not stop an active host.
     *
     * @throws Exception
     *     If setup or an asynchronous operation fails.
     */
    @Test
    public void closeVetoAndReconnectDoNotStopAnActiveHost() throws Exception {
        GuacamoleTunnel first = tunnel("lab");
        lifecycle.connected(user, first);
        await(() -> count("start") == 1);
        lifecycle.closing(first);
        Thread.sleep(1500);
        assertEquals(0, count("stop"));
        first.close();
        Thread.sleep(400);
        GuacamoleTunnel second = tunnel("lab");
        lifecycle.connected(user, second);
        Thread.sleep(1500);
        assertEquals(0, count("stop"));
        lifecycle.closing(second);
        second.close();
        await(() -> count("stop") == 1);
    }

    /**
     * Verifies owner-scoped history with an authentication-only provider.
     *
     * @throws Exception
     *     If setup or an asynchronous operation fails.
     */
    @Test
    public void openIdAndTunnelHistoryUseOwnerWithoutProviderUserContext() throws Exception {
        GuacamoleTunnel tunnel = tunnel("lab");
        lifecycle.connected(user, tunnel);
        assertEquals("lab", lifecycle.hostInfo(user, tunnel.getUUID().toString()).get("hostname"));
        assertNull(lifecycle.hostInfo(user("openid", "bob"), tunnel.getUUID().toString()));
        assertNull(lifecycle.hostInfo(user("other", "alice"), tunnel.getUUID().toString()));
        lifecycle.closing(tunnel);
        tunnel.close();
        await(() -> count("stop") == 1);
        assertNotNull(lifecycle.hostInfo(user, tunnel.getUUID().toString()));
    }

    /**
     * Verifies that shared-host output is visible only to the command owner.
     *
     * @throws Exception
     *     If setup or an asynchronous operation fails.
     */
    @Test
    public void sharedHostConsoleIsOnlyVisibleToTheCommandOwner() throws Exception {
        AuthenticatedUser bob = user("openid", "bob");
        GuacamoleTunnel aliceTunnel = tunnel("lab");
        GuacamoleTunnel bobTunnel = tunnel("lab");
        lifecycle.connected(user, aliceTunnel);
        lifecycle.connected(bob, bobTunnel);
        await(() -> lifecycleInfoContains(user, aliceTunnel, "started"));
        assertEquals("", lifecycle.hostInfo(bob, bobTunnel.getUUID().toString()).get("console"));
        GuacamoleConfiguration configuration = ((ConfiguredGuacamoleSocket)
                aliceTunnel.getSocket()).getConfiguration();
        assertNull(configuration.getParameter("guacamoleUsername"));
        assertNull(configuration.getParameter("protocol"));
    }

    /**
     * Verifies filtering of connection-derived command environment variables.
     *
     * @throws Exception
     *     If setup or an asynchronous operation fails.
     */
    @Test
    public void commandEnvironmentAllowlistFiltersConnectionParameters() throws Exception {
        lifecycle.shutdown();
        lifecycle = new TunnelLifecycle(new ConfigurationService() {
            @Override public int getPollTimeout() { return 0; }
            @Override public int getCommandTimeout() { return 5; }
            @Override public File getGuacamoleHome() { return directory.toFile(); }
            @Override public String getCommandEnvironmentAllowlist() { return "hostname, eventlog"; }
            @Override public String getStartCommand() {
                return "if [ -z \"${trigger_secret+x}\" ]; then echo filtered >> \"$eventlog\"; fi";
            }
        });
        lifecycle.connected(user, tunnel("lab"));
        await(() -> count("filtered") == 1);
    }

    /**
     * Verifies that a tunnel with no hostname is not registered.
     *
     * @throws Exception
     *     If setup or an asynchronous operation fails.
     */
    @Test
    public void missingHostnameDoesNotRegisterTunnel() throws Exception {
        GuacamoleTunnel tunnel = tunnel("");
        lifecycle.connected(user, tunnel);
        assertNull(lifecycle.hostInfo(user, tunnel.getUUID().toString()));
        Thread.sleep(300);
        assertEquals(0, count("start"));
    }

    /**
     * Verifies that reconnecting invalidates an already queued stop.
     *
     * @throws Exception
     *     If setup or an asynchronous operation fails.
     */
    @Test
    public void queuedStopIsDiscardedAfterReconnectAndSecondClose() throws Exception {
        lifecycle.shutdown();
        lifecycle = new TunnelLifecycle(new ConfigurationService() {
            @Override public int getPollTimeout() { return 0; }
            @Override public int getShutdownDelay() { return 0; }
            @Override public int getCommandTimeout() { return 10; }
            @Override public File getGuacamoleHome() { return directory.toFile(); }
            @Override public String getStartCommand() {
                return "if [ \"$trigger_block\" = 1 ]; then echo blocker >> \"$eventlog\"; sleep 4; "
                        + "else echo start >> \"$eventlog\"; fi";
            }
            @Override public String getStopCommand() { return "echo stop >> \"$eventlog\""; }
        });
        GuacamoleTunnel first = tunnel("lab");
        lifecycle.connected(user, first);
        await(() -> count("start") == 1);
        for (int i = 0; i < 4; i++)
            lifecycle.connected(user, tunnel("blocker" + i));
        await(() -> count("blocker") == 4);
        lifecycle.closing(first);
        first.close();
        Thread.sleep(500);
        GuacamoleTunnel second = tunnel("lab");
        lifecycle.connected(user, second);
        lifecycle.closing(second);
        second.close();
        await(() -> count("stop") == 1);
        List<String> result = Files.readAllLines(events);
        assertEquals(2, count("start"));
        assertTrue("the new start must run before the new stop",
                result.lastIndexOf("start") < result.indexOf("stop"));
    }

    /**
     * Checks whether a tunnel's authorized console contains the given text.
     *
     * @param owner
     *     User requesting console output.
     *
     * @param tunnel
     *     Tunnel whose console is queried.
     *
     * @param text
     *     Text to find.
     *
     * @return
     *     true if the console contains the text.
     */
    private boolean lifecycleInfoContains(AuthenticatedUser owner, GuacamoleTunnel tunnel, String text) {
        try {
            return lifecycle.hostInfo(owner, tunnel.getUUID().toString()).get("console").contains(text);
        }
        catch (GuacamoleException e) {
            throw new AssertionError(e);
        }
    }
}
