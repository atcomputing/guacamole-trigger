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

import java.util.HashMap;
import java.util.Map;

import javax.ws.rs.GET;
import javax.ws.rs.Path;
import javax.ws.rs.PathParam;
import javax.ws.rs.Produces;
import javax.ws.rs.core.MediaType;

import org.apache.guacamole.GuacamoleException;
import org.apache.guacamole.net.auth.AuthenticatedUser;

/**
 * Session-scoped REST resource exposing idle settings and authorized tunnel
 * status to the web client.
 */
@Produces(MediaType.APPLICATION_JSON)
public class TriggerREST {

    /**
     * Authenticated user whose tunnel history can be queried.
     */
    private final AuthenticatedUser user;

    /**
     * Creates a resource for the given authenticated user.
     *
     * @param user
     *     User whose tunnel history can be queried.
     */
    public TriggerREST(AuthenticatedUser user) {
        this.user = user;
    }

    /**
     * Returns the configured browser idle thresholds.
     *
     * @return
     *     A map containing idleTime and disconnectTime in seconds.
     *
     * @throws GuacamoleException
     *     If the settings cannot be read.
     */
    @GET
    @Path("config")
    public Map<String, Integer> getConfig() throws GuacamoleException {
        ConfigurationService settings = new ConfigurationService();
        Map<String, Integer> result = new HashMap<>();
        result.put("disconnectTime", settings.getDisconnectTime());
        result.put("idleTime", settings.getIdleTime());
        return result;
    }

    /**
     * Returns the host status associated with a tunnel owned by this user.
     *
     * @param tunnelID
     *     UUID of the tunnel.
     *
     * @return
     *     Host information, or null if the tunnel is invalid or unavailable.
     *
     * @throws GuacamoleException
     *     If the console title cannot be read.
     */
    @GET
    @Path("host/{tunnelID}")
    public Map<String, String> getHostInfo(@PathParam("tunnelID") String tunnelID)
            throws GuacamoleException {
        return TunnelLifecycle.getInstance().hostInfo(user, tunnelID);
    }
}
