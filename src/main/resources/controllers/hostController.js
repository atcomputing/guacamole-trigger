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
 * Displays command output while a managed client's host is starting or
 * stopping, and polls for the host and client state.
 */
angular.module('guacTrigger').controller('hostController', ['$scope', '$rootScope', '$timeout', '$routeParams', '$injector',
  function hostController($scope, $rootScope, $timeout, $routeParams, $injector) {
    var hostREST = $injector.get('hostREST');
    var guacClientManager = $injector.get('guacClientManager');
    var defaultHost = {
      hostname: 'Host',
      console: '',
      status: 'UNSET',
      consoleTitle: 'Your Lab is being deployed:'
    };
    var timer = null;
    var destroyed = false;
    var waitCount = 0;
    var pollCount = 0;
    var routeId = $routeParams.id;

    $rootScope.showBootNotification = false;
    $rootScope.host = defaultHost;

    /**
     * Schedules a polling callback unless this controller is destroyed.
     *
     * @param {Function} callback
     *     Callback to invoke after one second.
     */
    function schedule(callback) {
      if (!destroyed)
        timer = $timeout(callback, 1000);
    }

    /**
     * Waits for the managed tunnel, then polls host status until the client
     * connects, the retry limit is reached, or the controller is destroyed.
     */
    function poll() {
      if (destroyed || routeId !== $routeParams.id)
        return;
      var client = guacClientManager.getManagedClients()[routeId];
      if (!client || !client.id || !client.tunnel || !client.tunnel.uuid) {
        if (++waitCount < 100)
          schedule(poll);
        else
          $rootScope.showBootNotification = false;
        return;
      }

      waitCount = 0;
      if (client.clientState.connectionState === 'CONNECTED') {
        $rootScope.showBootNotification = false;
        return;
      }
      if (++pollCount > 600) {
        $rootScope.showBootNotification = false;
        return;
      }
      if (['DISCONNECTED', 'CLIENT_ERROR'].includes(client.clientState.connectionState)
          && pollCount > 10) {
        guacClientManager.replaceManagedClient(client.id);
        return;
      }

      hostREST.getHost(client.tunnel.uuid).then(function (host) {
        if (destroyed || routeId !== $routeParams.id)
          return;
        if (host) {
          $rootScope.host = host;
          $rootScope.showBootNotification = ['BOOTING', 'TERMINATING'].includes(host.status);
        }
        else
          $rootScope.showBootNotification = false;
        schedule(poll);
      }, function () {
        if (destroyed || routeId !== $routeParams.id)
          return;
        $rootScope.host = defaultHost;
        $rootScope.showBootNotification = false;
        schedule(poll);
      });
    }

    $scope.$on('$destroy', function () {
      destroyed = true;
      if (timer)
        $timeout.cancel(timer);
      $rootScope.showBootNotification = false;
    });
    poll();
  }]);
