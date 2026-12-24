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
 * Service for retrieving the idle thresholds configured by the extension.
 */
angular.module('guacTrigger').factory('idleConfigREST', ['$injector',
  function idleConfigREST($injector) {

    // Required services
    var authenticationService = $injector.get('authenticationService');
    var requestService        = $injector.get('requestService');

    var service = {};

    /**
     * Requests the idle warning and disconnect thresholds.
     *
     * @returns {Promise}
     *     Promise resolving to the configured thresholds in seconds.
     */
    service.getConfig = function getConfig(){

      // Build HTTP parameters set
      var httpParameters = {
        token : authenticationService.getCurrentToken()
      };

      // Retrieve active connection
      return requestService({
        method  : 'GET',
        url     : 'api/session/ext/trigger/config/',
        params  : httpParameters
      });

    };

    return service;
  }]);
