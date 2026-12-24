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

/**
 * Service for retrieving host status associated with a tunnel.
 */
angular.module('guacTrigger').factory('hostREST', ['$injector','$routeParams',
  function HostREST($injector) {

    // Required services
    var authenticationService = $injector.get('authenticationService');
    var requestService        = $injector.get('requestService');

    var service = {};

    /**
     * Requests the host snapshot for a tunnel belonging to the current user.
     *
     * @param {String} tunnelID
     *     UUID of the tunnel.
     *
     * @returns {Promise}
     *     Promise resolving to the host snapshot, if available.
     */
    service.getHost = function getHost(tunnelID){

      // Build HTTP parameters set
      var httpParameters = {
        token : authenticationService.getCurrentToken()
      };

      // Retrieve active connection
      return requestService({
        method  : 'GET',
        url     : 'api/session/ext/trigger/host/' + encodeURIComponent(tunnelID),
        params  : httpParameters
      });

    };

    return service;
  }]);
