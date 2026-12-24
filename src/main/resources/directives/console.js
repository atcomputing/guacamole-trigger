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
 * Renders command output with ANSI formatting and scrolls the console when
 * its output changes.
 */
angular.module('guacTrigger').directive('console', function () {
  console.log("trigger: loaded console");
  return {
    scope: {
      output: '=output'
    },
    template: '<div class=console><p ng-bind-html="output | ansi2html"></p></div>' ,
    link: function (scope, element ) {

      scope.$watch('output',function (){

        // TODO Is this angularjs way to do this?
        // TODO Can preserve scroll postion?
        // TODO Can we prevent auto scroll if we are not scrolled to the bottum
        let el = document.getElementsByClassName("console")[0];
        el.scrollTop = 100000;
      });
    }
  };

});
