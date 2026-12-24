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
 * Service that invokes registered callbacks after periods of browser
 * inactivity and resets their timers on user activity.
 */
angular.module('guacTrigger').factory('idleService', ['$timeout', '$document',
  function idleService($timeout, $document) {
    var callbacks = [];
    var documentElement = angular.element($document);
    var events = ['keydown', 'keyup', 'click', 'mousemove', 'DOMMouseScroll',
      'mousewheel', 'mousedown', 'touchstart', 'touchmove', 'scroll', 'focus'];

    /**
     * Schedules the idle callback for one registration.
     *
     * @param {Object} entry
     *     Timer registration containing the callback and delay.
     */
    function schedule(entry) {
      entry.timer = $timeout(function () {
        entry.timer = null;
        entry.idle = true;
        entry.idleCallback();
      }, entry.time);
    }

    /**
     * Resets all registered timers and invokes active callbacks for entries
     * that were previously idle.
     */
    function resetCountDown() {
      callbacks.forEach(function (entry) {
        if (entry.timer)
          $timeout.cancel(entry.timer);
        if (entry.idle && entry.activeCallback)
          entry.activeCallback();
        entry.idle = false;
        schedule(entry);
      });
    }

    /**
     * Binds activity listeners when the first timer is registered.
     */
    function bind() {
      events.forEach(function (event) {
        documentElement.bind(event, resetCountDown);
      });
    }

    /**
     * Removes activity listeners when no timers remain registered.
     */
    function unbind() {
      events.forEach(function (event) {
        documentElement.unbind(event, resetCountDown);
      });
    }

    return {

      /**
       * Registers an inactivity callback.
       *
       * @param {Number} time
       *     Idle threshold in milliseconds.
       *
       * @param {Function} idleCallback
       *     Callback invoked when the threshold expires.
       *
       * @param {Function} [activeCallback]
       *     Callback invoked when activity resumes after becoming idle.
       *
       * @returns {Function}
       *     Function that cancels the registration.
       */
      idleCallback: function (time, idleCallback, activeCallback) {
        if (!callbacks.length)
          bind();
        var entry = {
          time: time,
          idleCallback: idleCallback,
          activeCallback: activeCallback,
          idle: false,
          timer: null
        };
        callbacks.push(entry);
        schedule(entry);
        return function () {
          var index = callbacks.indexOf(entry);
          if (index === -1)
            return;
          callbacks.splice(index, 1);
          if (entry.timer)
            $timeout.cancel(entry.timer);
          if (!callbacks.length)
            unbind();
        };
      },
      resetCountDown: resetCountDown
    };
  }]);
