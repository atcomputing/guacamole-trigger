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

package org.apache.guacamole.guacamoletrigger.event;

import org.apache.guacamole.GuacamoleException;
import org.apache.guacamole.net.event.TunnelConnectEvent;
import org.apache.guacamole.net.event.TunnelCloseEvent;
import org.apache.guacamole.net.event.listener.Listener;
import org.apache.guacamole.guacamoletrigger.auth.TunnelLifecycle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Listener that forwards tunnel connect and close events to the lifecycle.
 */
public class GuacamoleTrigger implements Listener {

    /**
     * Logger for tunnel registration failures.
     */
    private static final Logger logger = LoggerFactory.getLogger(GuacamoleTrigger.class);

    /**
     * Creates a tunnel event listener.
     *
     * @throws GuacamoleException
     *     If listener initialization fails.
     */
    public GuacamoleTrigger() throws GuacamoleException{}

    /**
     * {@inheritDoc}
     */
    @Override
    public void handleEvent(Object event) throws GuacamoleException{

        if (event instanceof TunnelConnectEvent) {
            TunnelConnectEvent tcEvent = (TunnelConnectEvent) event;
            try {
                TunnelLifecycle.getInstance().connected(tcEvent.getAuthenticatedUser(), tcEvent.getTunnel());
            }
            catch (GuacamoleException e) {
                logger.error("Could not register tunnel with guacamole-trigger.", e);
            }

        }else if(event instanceof TunnelCloseEvent) {

            TunnelCloseEvent tcEvent = (TunnelCloseEvent) event;
            TunnelLifecycle.getInstance().closing(tcEvent.getTunnel());
        }
    }

}
