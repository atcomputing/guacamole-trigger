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

import org.apache.guacamole.environment.Environment;
import org.apache.guacamole.environment.LocalEnvironment;
import org.apache.guacamole.properties.IntegerGuacamoleProperty;
import org.apache.guacamole.properties.StringGuacamoleProperty;

import org.apache.guacamole.GuacamoleException;

/**
 * Reads trigger properties from the local Guacamole environment. Optional
 * properties use the defaults documented by their respective getters.
 */
public class ConfigurationService{

    /**
     * The environment from which properties are read.
     */
    private Environment environment;

    /**
     * Creates a configuration service backed by the local environment.
     */
    public ConfigurationService () {
        environment = LocalEnvironment.getInstance();
    }

    /**
     * Shell command to run when starting a host.
     */
    public static final StringGuacamoleProperty START_COMMAND =
        new StringGuacamoleProperty() {

        @Override
        public String getName() { return "start-command"; }

    };

    /**
     * Shell command to run when stopping a host.
     */
    public static final StringGuacamoleProperty STOP_COMMAND =
        new StringGuacamoleProperty() {

        @Override
        public String getName() { return "stop-command"; }

    };

    /**
     * Delay, in seconds, between the last confirmed close and stopping.
     */
    public static final IntegerGuacamoleProperty SHUTDOWN_DELAY =
        new IntegerGuacamoleProperty () {

        @Override
        public String getName() { return "shutdown-delay"; }

    };

    /**
     * Idle time, in seconds, before displaying the warning.
     */
    public static final IntegerGuacamoleProperty IDLE_TIME =
        new IntegerGuacamoleProperty () {

        @Override
        public String getName() { return "idle-time"; }

    };

    /**
     * Idle time, in seconds, before logging out.
     */
    public static final IntegerGuacamoleProperty DISCONNECT_TIME =
        new IntegerGuacamoleProperty () {

        @Override
        public String getName() { return "disconnect-time"; }

    };

    /**
     * Maximum command runtime, in seconds.
     */
    public static final IntegerGuacamoleProperty COMMAND_TIMEOUT=
        new IntegerGuacamoleProperty () {

        @Override
        public String getName() { return "command-timeout"; }

    };

    /**
     * Maximum time, in seconds, to wait before starting an open tunnel.
     */
    public static final IntegerGuacamoleProperty POLL_TIMEOUT=
        new IntegerGuacamoleProperty () {

        @Override
        public String getName() { return "poll-timeout"; }

    };    

    /**
     * Title displayed above the command output.
     */
    public static final StringGuacamoleProperty CONSOLE_TITLE =
        new StringGuacamoleProperty () {

        @Override
        public String getName() { return "console-title"; }

    };

    /**
     * Comma-separated connection parameters permitted in the command environment.
     */
    public static final StringGuacamoleProperty COMMAND_ENVIRONMENT_ALLOWLIST =
        new StringGuacamoleProperty() {
        @Override
        public String getName() { return "command-environment-allowlist"; }
    };

    /**
     * Returns the configured start command.
     *
     * @return
     *     The command, or null if not configured.
     *
     * @throws GuacamoleException
     *     If the property cannot be read.
     */
    public String getStartCommand () throws GuacamoleException {
        return environment.getProperty(START_COMMAND);
    }

    /**
     * Returns the configured stop command.
     *
     * @return
     *     The command, or null if not configured.
     *
     * @throws GuacamoleException
     *     If the property cannot be read.
     */
    public String getStopCommand () throws GuacamoleException {
        return environment.getProperty(STOP_COMMAND);
    }

    /**
     * Returns the shutdown delay.
     *
     * @return
     *     The delay in seconds, defaulting to 300.
     *
     * @throws GuacamoleException
     *     If the property cannot be read or parsed.
     */
    public int getShutdownDelay() throws GuacamoleException {
        return environment.getProperty(SHUTDOWN_DELAY,300);
    }

    /**
     * Returns the idle warning threshold.
     *
     * @return
     *     The threshold in seconds, defaulting to half the disconnect time.
     *
     * @throws GuacamoleException
     *     If a property cannot be read or parsed.
     */
    public int getIdleTime() throws GuacamoleException {
        return environment.getProperty(IDLE_TIME,getDisconnectTime()/2);
    }

    /**
     * Returns the idle logout threshold.
     *
     * @return
     *     The threshold in seconds, or zero to disable idle logout.
     *
     * @throws GuacamoleException
     *     If the property cannot be read or parsed.
     */
    public int getDisconnectTime() throws GuacamoleException {
        return environment.getProperty(DISCONNECT_TIME,0);
    }

    /**
     * Returns the command timeout.
     *
     * @return
     *     The timeout in seconds, defaulting to 300.
     *
     * @throws GuacamoleException
     *     If the property cannot be read or parsed.
     */
    public int getCommandTimeout() throws GuacamoleException {
        return environment.getProperty(COMMAND_TIMEOUT,300);
    }

    /**
     * Returns the initial open-tunnel polling timeout.
     *
     * @return
     *     The timeout in seconds, defaulting to five.
     *
     * @throws GuacamoleException
     *     If the property cannot be read or parsed.
     */
    public int getPollTimeout() throws GuacamoleException {
        return environment.getProperty(POLL_TIMEOUT,5);
    }
    
    /**
     * Returns the command working directory.
     *
     * @return
     *     Guacamole home, or null if the environment does not define it.
     *
     * @throws GuacamoleException
     *     If the environment cannot be accessed.
     */
    public File getGuacamoleHome() throws GuacamoleException {
        return environment.getGuacamoleHome();
    }

    /**
     * Returns the console title template.
     *
     * @return
     *     The configured title or the default title.
     *
     * @throws GuacamoleException
     *     If the property cannot be read.
     */
    public String getConsoleTitle () throws GuacamoleException {
        return environment.getProperty(CONSOLE_TITLE, "Your Lab is being deployed:");
    }

    /**
     * Returns the allowlist of connection-derived environment variables.
     *
     * @return
     *     A comma-separated allowlist, or null if no filtering is configured.
     *
     * @throws GuacamoleException
     *     If the property cannot be read.
     */
    public String getCommandEnvironmentAllowlist() throws GuacamoleException {
        return environment.getProperty(COMMAND_ENVIRONMENT_ALLOWLIST);
    }
}
