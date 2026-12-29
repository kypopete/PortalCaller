// Joins a game to the call it's played in, on a Portal or in the web page. The game gets:
//   together.host        true on the one device that keeps the score
//   together.me, .them   the two names
//   together.send(object), and together.onmessage = function (object) {}
// Plain older JavaScript, because Portals can have old web engines.
(function () {
  'use strict';
  var given = new URLSearchParams(location.search);
  var together = (window.together = { host: given.get('host') === '1', me: given.get('me'), them: given.get('them'), onmessage: function () {} });
  var portal = window.PortBridge;
  together.send = function (message) {
    var text = JSON.stringify(message);
    if (portal) portal.send(text); else parent.postMessage(text, location.origin);
  };
  // The Portal app calls this one itself.
  window.received = function (text) { together.onmessage(JSON.parse(text)); };
  addEventListener('message', function (e) {
    if (e.source === parent && e.origin === location.origin && parent !== window) window.received(e.data);
  });
})();
