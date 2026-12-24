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


import org.apache.guacamole.net.auth.AbstractAuthenticationProvider;
import org.apache.guacamole.net.auth.AuthenticatedUser;
import org.apache.guacamole.net.auth.UserContext;
import org.apache.guacamole.net.auth.Credentials;

import org.apache.guacamole.GuacamoleException;
import org.apache.guacamole.guacamoletrigger.auth.TriggerUserContext;

/**
 * Provides the per-user context exposing trigger REST resources. Authentication
 * itself is provided by another Guacamole authentication provider.
 */
public class TriggerAuthenticationProvider extends AbstractAuthenticationProvider {

    /**
     * Creates the trigger authentication provider.
     */
    public TriggerAuthenticationProvider() {
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getIdentifier() {
        return "trigger";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public UserContext getUserContext(AuthenticatedUser authenticatedUser)
            throws GuacamoleException {

            return new TriggerUserContext(this, authenticatedUser);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public UserContext updateUserContext(UserContext context,
            AuthenticatedUser authenticatedUser, Credentials credentials) {
        ((TriggerUserContext) context).setAuthenticatedUser(authenticatedUser);
        return context;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void shutdown() {
        TunnelLifecycle.getInstance().shutdown();
    }
}

