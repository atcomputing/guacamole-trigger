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

import java.util.Collections;

import org.apache.guacamole.GuacamoleException;
import org.apache.guacamole.net.auth.AbstractUserContext;
import org.apache.guacamole.net.auth.AuthenticatedUser;
import org.apache.guacamole.net.auth.AuthenticationProvider;
import org.apache.guacamole.net.auth.User;
import org.apache.guacamole.net.auth.permission.ObjectPermissionSet;
import org.apache.guacamole.net.auth.simple.SimpleObjectPermissionSet;
import org.apache.guacamole.net.auth.simple.SimpleUser;

/**
 * User context that exposes trigger resources without providing connections
 * or performing authentication itself.
 */
public class TriggerUserContext extends AbstractUserContext {

    /**
     * Provider that created this context.
     */
    private final AuthenticationProvider authProvider;

    /**
     * User represented by this context.
     */
    private final User self;

    /**
     * Current authenticated user, refreshed when the session is updated.
     */
    private volatile AuthenticatedUser authenticatedUser;

    /**
     * Creates a context for an authenticated user.
     *
     * @param authProvider
     *     Provider creating this context.
     *
     * @param authenticatedUser
     *     User associated with this context.
     */
    public TriggerUserContext(AuthenticationProvider authProvider,
            AuthenticatedUser authenticatedUser) {
        this.authProvider = authProvider;
        this.authenticatedUser = authenticatedUser;
        this.self = new SimpleUser(authenticatedUser.getIdentifier()) {

            /**
             * {@inheritDoc}
             */
            @Override
            public ObjectPermissionSet getConnectionPermissions() throws GuacamoleException {
                return new SimpleObjectPermissionSet(getConnectionGroupDirectory().getIdentifiers());
            }

            /**
             * {@inheritDoc}
             */
            @Override
            public ObjectPermissionSet getConnectionGroupPermissions() throws GuacamoleException {
                return new SimpleObjectPermissionSet(Collections.singleton(DEFAULT_ROOT_CONNECTION_GROUP));
            }
        };
    }

    /**
     * Updates the authenticated user associated with this context.
     *
     * @param authenticatedUser
     *     Current authenticated user.
     */
    void setAuthenticatedUser(AuthenticatedUser authenticatedUser) {
        this.authenticatedUser = authenticatedUser;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public User self() {
        return self;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Object getResource() {
        return new TriggerREST(authenticatedUser);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public AuthenticationProvider getAuthenticationProvider() {
        return authProvider;
    }
}
