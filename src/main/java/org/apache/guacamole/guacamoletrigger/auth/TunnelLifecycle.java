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

import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.apache.guacamole.GuacamoleException;
import org.apache.guacamole.net.GuacamoleSocket;
import org.apache.guacamole.net.GuacamoleTunnel;
import org.apache.guacamole.net.auth.AuthenticatedUser;
import org.apache.guacamole.protocol.ConfiguredGuacamoleSocket;
import org.apache.guacamole.protocol.GuacamoleConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Coordinates tunnel registration and per-host command transitions. Mutable
 * lifecycle state is guarded by this instance's monitor. Commands run outside
 * that monitor, while timers and completion handlers synchronize on it.
 */
public class TunnelLifecycle {

    /**
     * Logger for lifecycle and command failures.
     */
    private static final Logger logger = LoggerFactory.getLogger(TunnelLifecycle.class);

    /**
     * Maximum number of recent tunnel records retained per owner.
     */
    private static final int HISTORY_LIMIT = 100;

    /**
     * Minimum age at which a closed tunnel's history can be expired.
     */
    private static final long HISTORY_MILLIS = TimeUnit.MINUTES.toMillis(15);

    /**
     * Delay between tunnel state checks, in milliseconds.
     */
    private static final long POLL_MILLIS = 200;

    /**
     * Lifecycle shared by the authentication provider and event listener.
     */
    private static final TunnelLifecycle INSTANCE = new TunnelLifecycle(new ConfigurationService());

    /**
     * Source of trigger settings.
     */
    private final ConfigurationService settings;

    /**
     * Executor used for polling, delayed stops, and history expiry.
     */
    private final ScheduledExecutorService scheduler;

    /**
     * Executor used for potentially blocking shell commands.
     */
    private final ExecutorService commands;

    /**
     * Managed hosts keyed by configured hostname.
     */
    private final Map<String, HostState> hosts = new HashMap<>();

    /**
     * Registered tunnels keyed by tunnel UUID.
     */
    private final Map<UUID, Registration> tunnels = new HashMap<>();

    /**
     * Bounded recent tunnel history, keyed by owner and tunnel UUID.
     */
    private final Map<String, LinkedHashMap<UUID, History>> history = new HashMap<>();

    /**
     * Whether shutdown has begun and new events should be ignored.
     */
    private boolean shuttingDown;

    /**
     * Returns the lifecycle shared by extension components.
     *
     * @return
     *     The shared lifecycle.
     */
    public static TunnelLifecycle getInstance() {
        return INSTANCE;
    }

    /**
     * Creates a lifecycle with its own scheduler and command executor.
     *
     * @param settings
     *     Source of trigger settings.
     */
    TunnelLifecycle(ConfigurationService settings) {
        this.settings = settings;
        ThreadFactory threads = task -> {
            Thread thread = new Thread(task, "guacamole-trigger");
            thread.setDaemon(true);
            return thread;
        };
        scheduler = Executors.newScheduledThreadPool(2, threads);
        commands = Executors.newFixedThreadPool(4, threads);
        scheduler.scheduleWithFixedDelay(this::expireHistory, 1, 1, TimeUnit.MINUTES);
    }

    /**
     * Builds an owner key from the authentication provider and user identifier.
     *
     * @param user
     *     Authenticated user, possibly null.
     *
     * @return
     *     The owner key, or null if the user lacks the required identity.
     */
    private static String owner(AuthenticatedUser user) {
        if (user == null || user.getIdentifier() == null
                || user.getAuthenticationProvider() == null)
            return null;
        return user.getAuthenticationProvider().getIdentifier() + "\0" + user.getIdentifier();
    }

    /**
     * Registers a supported tunnel, cancels a pending stop and schedules a
     * start unless a start is already pending or running for the host.
     * Unsupported or duplicate tunnels are logged and ignored.
     *
     * @param user
     *     User that created the tunnel.
     *
     * @param tunnel
     *     Connected tunnel.
     *
     * @throws GuacamoleException
     *     If required settings are invalid or cannot be read.
     */
    public synchronized void connected(AuthenticatedUser user, GuacamoleTunnel tunnel)
            throws GuacamoleException {
        if (shuttingDown)
            return;
        String owner = owner(user);
        if (owner == null || tunnel == null || tunnel.getUUID() == null) {
            logger.warn("Cannot register a tunnel without an authenticated user and tunnel ID.");
            return;
        }
        GuacamoleSocket socket = tunnel.getSocket();
        if (!(socket instanceof ConfiguredGuacamoleSocket)) {
            logger.warn("Skipping tunnel {}: its socket does not expose a configuration.", tunnel.getUUID());
            return;
        }
        GuacamoleConfiguration configuration = ((ConfiguredGuacamoleSocket) socket).getConfiguration();
        String hostname = configuration.getParameter("hostname");
        if (hostname == null || hostname.trim().isEmpty()) {
            logger.warn("Skipping tunnel {}: no hostname is configured.", tunnel.getUUID());
            return;
        }
        if (tunnels.containsKey(tunnel.getUUID())) {
            logger.warn("Tunnel {} is already registered.", tunnel.getUUID());
            return;
        }

        int pollTimeout = settings.getPollTimeout();
        int commandTimeout = settings.getCommandTimeout();
        if (pollTimeout < 0 || commandTimeout <= 0)
            throw new GuacamoleException("poll-timeout must be non-negative and command-timeout must be positive");
        Map<String, String> environment = new HashMap<>(configuration.getParameters());
        if (configuration.getProtocol() != null)
            environment.put("protocol", configuration.getProtocol());
        environment.put("guacamoleUsername", user.getIdentifier());
        String allowlist = settings.getCommandEnvironmentAllowlist();
        if (allowlist != null) {
            Set<String> allowed = Arrays.stream(allowlist.split(","))
                    .map(String::trim).filter(name -> !name.isEmpty())
                    .collect(Collectors.toSet());
            environment.keySet().retainAll(allowed);
        }

        HostState host = hosts.get(hostname);
        if (host == null) {
            host = new HostState(hostname, new Console(
                    line -> logger.debug("stdout: {}", line),
                    line -> logger.info("stderr: {}", line),
                    settings.getGuacamoleHome(), commandTimeout));
            hosts.put(hostname, host);
        }

        Registration registration = new Registration(owner, tunnel, host, environment);
        tunnels.put(tunnel.getUUID(), registration);
        host.connections.put(tunnel.getUUID(), registration);
        host.stopGeneration++;
        if (host.stopTimer != null) {
            host.stopTimer.cancel(false);
            host.stopTimer = null;
        }
        host.stopReady = false;
        host.stopEnvironment = null;
        host.stopOwner = null;
        if (host.stopRunning)
            logger.warn("Tunnel {} connected while the stop command for {} is running.",
                    tunnel.getUUID(), hostname);
        LinkedHashMap<UUID, History> entries = history.computeIfAbsent(owner, key -> new LinkedHashMap<>());
        entries.put(tunnel.getUUID(), new History(host));
        while (entries.size() > HISTORY_LIMIT)
            entries.remove(entries.keySet().iterator().next());

        if (!host.startPending && !host.startRunning) {
            host.startPending = true;
            host.startEnvironment = environment;
            host.startUser = user.getIdentifier();
            host.startOwner = owner;
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(pollTimeout);
            scheduleStartPoll(host, tunnel, deadline);
        }
    }

    /**
     * Schedules a check that makes a start eligible when the tunnel closes or
     * the polling deadline is reached. The caller must hold this monitor.
     *
     * @param host
     *     Host awaiting a start.
     *
     * @param tunnel
     *     Tunnel whose state is being checked.
     *
     * @param deadline
     *     Deadline in {@link System#nanoTime()} units.
     */
    private void scheduleStartPoll(HostState host, GuacamoleTunnel tunnel, long deadline) {
        scheduler.schedule(() -> {
            synchronized (TunnelLifecycle.this) {
                if (tunnel.isOpen() && System.nanoTime() < deadline) {
                    scheduleStartPoll(host, tunnel, deadline);
                    return;
                }
                host.startReady = true;
                startIfReady(host);
            }
        }, POLL_MILLIS, TimeUnit.MILLISECONDS);
    }

    /**
     * Submits an eligible start unless a stop is still running. The caller
     * must hold this monitor.
     *
     * @param host
     *     Host whose start state should be checked.
     */
    private void startIfReady(HostState host) {
        if (!host.startReady || host.stopRunning)
            return;
        host.startReady = false;
        host.startPending = false;
        host.startRunning = true;
        Map<String, String> environment = host.startEnvironment;
        String user = host.startUser;
        String owner = host.startOwner;
        host.startEnvironment = null;
        host.startUser = null;
        host.startOwner = null;
        commands.execute(() -> {
            try {
                String command = settings.getStartCommand();
                if (command != null && !command.trim().isEmpty()) {
                    synchronized (TunnelLifecycle.this) {
                        host.consoleOwner = owner;
                        host.console.clear();
                    }
                    logger.info("Running start command for {}@{}.", user, host.hostname);
                    int result = host.console.run(command, environment);
                    if (result != 0)
                        logger.error("Start command for {} failed with exit code {}.", host.hostname, result);
                }
                else
                    logger.info("No start command configured for {}.", host.hostname);
            }
            catch (GuacamoleException e) {
                logger.error("Cannot read start command for {}.", host.hostname, e);
            }
            finally {
                synchronized (TunnelLifecycle.this) {
                    host.startRunning = false;
                    if (!shuttingDown)
                        stopIfReady(host);
                    removeIdleHost(host);
                }
            }
        });
    }

    /**
     * Begins verifying a tunnel close. The close event precedes the actual
     * close and may be vetoed, so registration is retained until the tunnel
     * reports that it is no longer open.
     *
     * @param tunnel
     *     Tunnel being closed, or null.
     */
    public synchronized void closing(GuacamoleTunnel tunnel) {
        if (shuttingDown || tunnel == null)
            return;
        Registration registration = tunnels.get(tunnel.getUUID());
        if (registration == null || registration.closeCheckScheduled)
            return;
        registration.closeCheckScheduled = true;
        checkClosed(registration);
    }

    /**
     * Schedules a close-state check, repeating until the tunnel closes. The
     * caller must hold this monitor.
     *
     * @param registration
     *     Registration whose tunnel should be checked.
     */
    private void checkClosed(Registration registration) {
        scheduler.schedule(() -> {
            synchronized (TunnelLifecycle.this) {
                if (tunnels.get(registration.tunnel.getUUID()) != registration)
                    return;
                if (registration.tunnel.isOpen()) {
                    checkClosed(registration);
                    return;
                }
                tunnels.remove(registration.tunnel.getUUID());
                HostState host = registration.host;
                host.connections.remove(registration.tunnel.getUUID());
                LinkedHashMap<UUID, History> entries = history.get(registration.owner);
                if (entries != null) {
                    History entry = entries.get(registration.tunnel.getUUID());
                    if (entry != null)
                        entry.closedAt = System.currentTimeMillis();
                }
                if (host.connections.isEmpty())
                    scheduleStop(host, registration.environment, registration.owner);
            }
        }, POLL_MILLIS, TimeUnit.MILLISECONDS);
    }

    /**
     * Schedules a stop after the configured shutdown delay. The caller must
     * hold this monitor.
     *
     * @param host
     *     Host to stop if no new connection arrives.
     *
     * @param environment
     *     Environment captured from the last closed tunnel.
     *
     * @param owner
     *     Owner of the last closed tunnel.
     */
    private void scheduleStop(HostState host, Map<String, String> environment, String owner) {
        try {
            int delay = settings.getShutdownDelay();
            if (delay < 0)
                throw new GuacamoleException("shutdown-delay must be non-negative");
            host.stopEnvironment = environment;
            host.stopOwner = owner;
            long generation = ++host.stopGeneration;
            host.stopTimer = scheduler.schedule(() -> {
                synchronized (TunnelLifecycle.this) {
                    if (generation != host.stopGeneration)
                        return;
                    host.stopTimer = null;
                    if (host.connections.isEmpty()) {
                        host.stopReady = true;
                        stopIfReady(host);
                    }
                }
            }, delay, TimeUnit.SECONDS);
        }
        catch (GuacamoleException e) {
            logger.error("Cannot schedule stop for {}.", host.hostname, e);
            removeIdleHost(host);
        }
    }

    /**
     * Submits an eligible stop after pending starts finish. A generation check
     * rejects stale stops following a reconnect. The caller must hold this
     * monitor.
     *
     * @param host
     *     Host whose stop state should be checked.
     */
    private void stopIfReady(HostState host) {
        if (!host.stopReady || !host.connections.isEmpty()
                || host.startPending || host.startRunning || host.stopRunning)
            return;
        host.stopReady = false;
        host.stopRunning = true;
        Map<String, String> environment = host.stopEnvironment;
        String owner = host.stopOwner;
        long generation = host.stopGeneration;
        host.stopEnvironment = null;
        host.stopOwner = null;
        commands.execute(() -> {
            try {
                synchronized (TunnelLifecycle.this) {
                    if (shuttingDown || generation != host.stopGeneration
                            || !host.connections.isEmpty()) {
                        logger.info("Skipping stop for {} because it has a new connection.", host.hostname);
                        return;
                    }
                }
                String command = settings.getStopCommand();
                if (command != null && !command.trim().isEmpty()) {
                    synchronized (TunnelLifecycle.this) {
                        host.consoleOwner = owner;
                        host.console.clear();
                    }
                    logger.info("Running stop command for {}.", host.hostname);
                    int result = host.console.run(command, environment);
                    if (result != 0)
                        logger.error("Stop command for {} failed with exit code {}.", host.hostname, result);
                }
                else
                    logger.info("No stop command configured for {}.", host.hostname);
            }
            catch (GuacamoleException e) {
                logger.error("Cannot read stop command for {}.", host.hostname, e);
            }
            finally {
                synchronized (TunnelLifecycle.this) {
                    host.stopRunning = false;
                    if (!shuttingDown) {
                        startIfReady(host);
                        stopIfReady(host);
                    }
                    removeIdleHost(host);
                }
            }
        });
    }

    /**
     * Removes a host from the active registry when it has no connections or
     * outstanding work. Recent history may still refer to it. The caller must
     * hold this monitor.
     *
     * @param host
     *     Host to remove if idle.
     */
    private void removeIdleHost(HostState host) {
        if (host.connections.isEmpty() && host.stopTimer == null && !host.stopReady
                && !host.stopRunning && !host.startPending && !host.startRunning)
            hosts.remove(host.hostname, host);
    }

    /**
     * Returns a host snapshot for a tunnel belonging to the given owner.
     * Console output is returned only to the owner of the last command.
     *
     * @param user
     *     User requesting the snapshot.
     *
     * @param tunnelId
     *     UUID of the tunnel.
     *
     * @return
     *     Hostname, status, console, and console title, or null if unavailable.
     *
     * @throws GuacamoleException
     *     If the console title cannot be read.
     */
    public synchronized Map<String, String> hostInfo(AuthenticatedUser user, String tunnelId)
            throws GuacamoleException {
        String owner = owner(user);
        LinkedHashMap<UUID, History> entries = history.get(owner);
        UUID id;
        try {
            id = UUID.fromString(tunnelId);
        }
        catch (IllegalArgumentException e) {
            return null;
        }
        History entry = entries == null ? null : entries.get(id);
        if (entry == null)
            return null;
        HostState host = entry.host;
        Map<String, String> result = new HashMap<>();
        result.put("hostname", host.hostname);
        result.put("status", host.startPending || host.startRunning ? "BOOTING"
                : host.stopRunning || host.stopTimer != null || host.stopReady ? "TERMINATING" : "UNKNOW");
        result.put("console", owner != null && owner.equals(host.consoleOwner)
                ? host.console.getBufferOutput() : "");
        result.put("consoleTitle", settings.getConsoleTitle().replace("$hostname", host.hostname));
        return result;
    }

    /**
     * Expires old closed-tunnel history and removes empty owner maps.
     */
    private synchronized void expireHistory() {
        long cutoff = System.currentTimeMillis() - HISTORY_MILLIS;
        Iterator<LinkedHashMap<UUID, History>> users = history.values().iterator();
        while (users.hasNext()) {
            LinkedHashMap<UUID, History> entries = users.next();
            entries.values().removeIf(entry -> entry.closedAt != 0 && entry.closedAt < cutoff);
            if (entries.isEmpty())
                users.remove();
        }
    }

    /**
     * Stops background executors and discards all lifecycle state.
     */
    public synchronized void shutdown() {
        shuttingDown = true;
        scheduler.shutdownNow();
        commands.shutdownNow();
        hosts.clear();
        tunnels.clear();
        history.clear();
    }

    /**
     * Mutable lifecycle state for one configured hostname. Access to this
     * state is guarded by the enclosing lifecycle's monitor.
     */
    private static class HostState {

        /**
         * Hostname used as the registry key.
         */
        final String hostname;

        /**
         * Console used by this host's commands.
         */
        final Console console;

        /**
         * Currently registered tunnels for this host.
         */
        final Map<UUID, Registration> connections = new HashMap<>();

        /**
         * Scheduled shutdown delay, or null if none is pending.
         */
        ScheduledFuture<?> stopTimer;

        /**
         * Whether the shutdown delay has elapsed.
         */
        boolean stopReady;

        /**
         * Whether a stop has been submitted or is running.
         */
        boolean stopRunning;

        /**
         * Whether a start is polling or waiting for a stop.
         */
        boolean startPending;

        /**
         * Whether the pending start can be submitted.
         */
        boolean startReady;

        /**
         * Whether a start has been submitted or is running.
         */
        boolean startRunning;

        /**
         * Environment captured for a pending start.
         */
        Map<String, String> startEnvironment;

        /**
         * Environment captured for a pending stop.
         */
        Map<String, String> stopEnvironment;

        /**
         * Username associated with a pending start.
         */
        String startUser;

        /**
         * Owner associated with a pending start.
         */
        String startOwner;

        /**
         * Owner associated with a pending stop.
         */
        String stopOwner;

        /**
         * Owner allowed to view the current console output.
         */
        String consoleOwner;

        /**
         * Generation used to invalidate stops after a reconnect.
         */
        long stopGeneration;

        /**
         * Creates state for a host.
         *
         * @param hostname
         *     Configured hostname.
         *
         * @param console
         *     Console used for commands.
         */
        HostState(String hostname, Console console) {
            this.hostname = hostname;
            this.console = console;
        }
    }

    /**
     * A registered tunnel and the data captured when it connected.
     */
    private static class Registration {

        /**
         * Owner key for the authenticated user.
         */
        final String owner;

        /**
         * Registered tunnel, used to confirm closure.
         */
        final GuacamoleTunnel tunnel;

        /**
         * Host associated with the tunnel.
         */
        final HostState host;

        /**
         * Connection-derived command environment.
         */
        final Map<String, String> environment;

        /**
         * Whether a close verification task has been scheduled.
         */
        boolean closeCheckScheduled;

        /**
         * Creates a tunnel registration.
         *
         * @param owner
         *     Owner key for the tunnel.
         *
         * @param tunnel
         *     Connected tunnel.
         *
         * @param host
         *     Host associated with the tunnel.
         *
         * @param environment
         *     Connection-derived command environment.
         */
        Registration(String owner, GuacamoleTunnel tunnel, HostState host,
                Map<String, String> environment) {
            this.owner = owner;
            this.tunnel = tunnel;
            this.host = host;
            this.environment = environment;
        }
    }

    /**
     * Recent host information retained for a tunnel owner.
     */
    private static class History {

        /**
         * Host whose status and console are exposed through this entry.
         */
        final HostState host;

        /**
         * Close time in epoch milliseconds, or zero while still registered.
         */
        long closedAt;

        /**
         * Creates a history entry for an open tunnel.
         *
         * @param host
         *     Host associated with the tunnel.
         */
        History(HostState host) {
            this.host = host;
        }
    }
}
