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
 * Frontend timer and polling regression tests for Node.js or Windows Script Host.
 */
var root = typeof WScript !== 'undefined'
  ? new ActiveXObject('Scripting.FileSystemObject').GetParentFolderName(WScript.ScriptFullName)
  : __dirname;
function read(relative) {
  if (typeof WScript !== 'undefined') {
    var fso = new ActiveXObject('Scripting.FileSystemObject');
    var stream = fso.OpenTextFile(fso.BuildPath(root, relative.replace(/\//g, '\\')), 1);
    var text = stream.ReadAll();
    stream.Close();
    return text;
  }
  return require('fs').readFileSync(require('path').join(root, relative), 'utf8');
}
function assert(value, message) {
  if (!value)
    throw new Error(message);
}
if (!Array.prototype.indexOf)
  Array.prototype.indexOf = function (value) {
    for (var i = 0; i < this.length; i++) {
      if (this[i] === value)
        return i;
    }
    return -1;
  };
if (!Array.prototype.forEach)
  Array.prototype.forEach = function (fn) {
    for (var i = 0; i < this.length; i++)
      fn(this[i], i, this);
  };
if (!Array.prototype.includes)
  Array.prototype.includes = function (value) { return this.indexOf(value) !== -1; };

var definitions = {};
var handlers = {};
var element = {
  bind: function (event, fn) { handlers[event] = fn; },
  unbind: function (event) { delete handlers[event]; }
};
var angular = {
  module: function () {
    return {
      factory: function (name, def) { definitions[name] = def[def.length - 1]; },
      controller: function (name, def) { definitions[name] = def[def.length - 1]; }
    };
  },
  element: function () { return element; }
};
var now = 0;
var jobs = [];
function timeout(fn, delay) {
  var job = { fn: fn, due: now + delay, cancelled: false };
  jobs.push(job);
  return job;
}
timeout.cancel = function (job) { job.cancelled = true; };
function advance(milliseconds) {
  var end = now + milliseconds;
  for (;;) {
    var next = null;
    for (var i = 0; i < jobs.length; i++) {
      if (!jobs[i].cancelled && jobs[i].due <= end
          && (!next || jobs[i].due < next.due))
        next = jobs[i];
    }
    if (!next)
      break;
    next.cancelled = true;
    now = next.due;
    next.fn();
  }
  now = end;
}

eval(read('../../main/resources/services/idleService.js'));
var idle = definitions.idleService(timeout, {});
var warned = 0;
var active = 0;
var disconnected = 0;
var cancelWarning = idle.idleCallback(1000, function () { warned++; }, function () { active++; });
var cancelDisconnect = idle.idleCallback(2000, function () { disconnected++; });
advance(1000);
assert(warned === 1 && disconnected === 0, 'warning must run without prior activity');
handlers.mousemove();
assert(active === 1, 'activity should clear warning');
advance(1999);
assert(warned === 2 && disconnected === 0, 'activity must reset disconnect timer');
advance(1);
assert(disconnected === 1, 'disconnect should run after the configured idle time');
cancelWarning();
cancelDisconnect();
assert(!handlers.mousemove, 'the last cancellation must remove event handlers');
advance(3000);
assert(disconnected === 1, 'cancelled timers must not fire');

eval(read('../../main/resources/controllers/idleController.js'));
var idleScopeCallbacks = {};
var idleScope = {
  $on: function (name, fn) { idleScopeCallbacks[name] = fn; },
  $applyAsync: function (fn) { fn(); }
};
var configCallback;
var logoutCount = 0;
var idleInjector = { get: function (name) {
  if (name === 'idleService') return idle;
  if (name === 'authenticationService') return { logout: function () { logoutCount++; } };
  return { getConfig: function () { return { then: function (fn) { configCallback = fn; } }; } };
} };
definitions.idleController(idleScope, idleInjector);
idleScopeCallbacks.$destroy();
configCallback({ idleTime: 1, disconnectTime: 2 });
advance(3000);
assert(logoutCount === 0 && !handlers.mousemove, 'late config must not add timers after destruction');

idleScopeCallbacks = {};
definitions.idleController(idleScope, idleInjector);
configCallback({ idleTime: 1, disconnectTime: 2 });
advance(1000);
assert(idleScope.idle, 'controller must show idle warning');
idleScopeCallbacks.$destroy();
advance(2000);
assert(logoutCount === 0 && !handlers.mousemove, 'destroyed controller must cancel timers');

eval(read('../../main/resources/controllers/hostController.js'));
var callbacks = {};
var scope = { $on: function (name, fn) { callbacks[name] = fn; } };
var rootScope = {};
var route = { id: 'connection' };
var client = { id: route.id, tunnel: { uuid: 'tunnel' }, clientState: { connectionState: 'CONNECTING' } };
var calls = 0;
var manager = { getManagedClients: function () { return { connection: client }; },
  replaceManagedClient: function () {} };
var rest = { getHost: function () {
  calls++;
  return { then: function (success) {
    success({ status: calls === 1 ? 'UNKNOW' : 'BOOTING', console: '' });
  } };
} };
var injector = { get: function (name) { return name === 'hostREST' ? rest : manager; } };
definitions.hostController(scope, rootScope, timeout, route, injector);
assert(calls === 1 && !rootScope.showBootNotification, 'unknown status must not show boot console');
advance(1000);
assert(calls === 2 && rootScope.showBootNotification, 'unknown status must continue polling');
client.clientState.connectionState = 'CONNECTED';
advance(1000);
assert(!rootScope.showBootNotification, 'connected state must hide boot console');
callbacks.$destroy();
advance(2000);
assert(calls === 2, 'destroyed controller must stop polling');

if (typeof WScript !== 'undefined')
  WScript.Echo('Frontend tests passed');
else
  console.log('Frontend tests passed');
