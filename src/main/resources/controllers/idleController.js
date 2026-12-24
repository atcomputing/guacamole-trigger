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
 * Shows the idle warning and logs out when the configured idle limit expires.
 * Timers belong to this controller and are cancelled when it is destroyed.
 */
angular.module('guacTrigger').controller('idleController', ['$scope', '$injector',
  function idleController($scope, $injector) {

    var idleServices             = $injector.get('idleService');
    // var guacClientManager        = $injector.get('guacClientManager');
    var authenticationService = $injector.get('authenticationService');
    var idleConfigREST           = $injector.get('idleConfigREST');

    // TODO add countdown or mention time when disconect

    $scope.idle = false;
    var destroyed = false;
    var cancelTimers = [];

    /**
     * Registers warning and logout timers using thresholds returned by the
     * trigger REST resource.
     *
     * @param {Object} config
     *     Configuration containing idleTime and disconnectTime in seconds.
     */
    function setTimers(config){
      if (destroyed)
        return;
      if (config.idleTime !== 0 && config.disconnectTime !== 0){
        cancelTimers.push(idleServices.idleCallback(config.idleTime * 1000,
          function (){
            $scope.idle = true;
          },function (){
            $scope.$applyAsync(function () {
              $scope.idle = false;
            });
          }));
      }

      if (config.disconnectTime !== 0){
        cancelTimers.push(idleServices.idleCallback(config.disconnectTime* 1000 ,disconnect));
      }
    }
    idleConfigREST.getConfig().then(setTimers);

    $scope.$on('$destroy', function () {
      destroyed = true;
      cancelTimers.forEach(function (cancel) { cancel(); });
    });

    /**
     * Logs out the current session after the idle timeout.
     */
    function disconnect () {
      console.log("disconnect");
      // guacClientManager.clear(); // this wont work because, guacd will  try to reconnect so disconnect event is never trigger in guacamole
      authenticationService.logout();
      $scope.idle = false;
    }
  }]);
