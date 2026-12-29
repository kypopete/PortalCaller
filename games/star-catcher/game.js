// Star Catcher: hold left or right to sail, OK to hop. Ten stars light up a constellation.
// Drawn in a fixed 1600x900 space. Plain older JavaScript, because Portals can have old web engines.
(function () {
  'use strict';
  var W = 1600, H = 900, SEA = 740;
  var canvas = document.getElementById('c'), g = canvas.getContext('2d');
  var SKIES = [['#0d1238', '#3b3f8f'], ['#1d0f3a', '#8a3f86'], ['#062a3a', '#1f7a80'], ['#2a1030', '#c2563f']];
  var CONSTELLATIONS = [
    [[180, 170], [260, 120], [350, 150], [430, 110], [520, 160], [560, 240], [650, 260], [660, 170], [740, 130], [820, 190]], // a kite and tail
    [[300, 260], [380, 160], [480, 110], [580, 160], [660, 260], [580, 300], [520, 230], [440, 230], [380, 300], [300, 260]], // a crown
    [[220, 200], [300, 140], [400, 130], [500, 160], [590, 210], [680, 160], [700, 260], [590, 210], [480, 270], [340, 270]]  // a fish
  ];
  var held = { left: false, right: false };
  var boat, stars, sparks, caught, sky, party, time, nextStar;

  function reset() {
    boat = { x: W / 2, v: 0, y: 0, vy: 0 };
    stars = []; sparks = []; caught = 0; sky = 0; party = 0; time = 0; nextStar = 0.4;
  }

  // --- Sound -----------------------------------------------------------------------------------
  var audio = null;
  function note(freq, delay, length, volume) {
    try {
      audio = audio || new (window.AudioContext || window.webkitAudioContext)();
      if (audio.state === 'suspended') audio.resume();
      var t = audio.currentTime + delay, o = audio.createOscillator(), v = audio.createGain();
      o.type = 'triangle'; o.frequency.value = freq;
      v.gain.setValueAtTime(0, t);
      v.gain.linearRampToValueAtTime(volume, t + 0.015);
      v.gain.exponentialRampToValueAtTime(0.0001, t + length);
      o.connect(v); v.connect(audio.destination); o.start(t); o.stop(t + length);
    } catch (e) { /* The game plays fine without sound. */ }
  }
  var SCALE = [523, 587, 659, 784, 880, 1047, 1175, 1319, 1568, 1760];

  // --- Input -----------------------------------------------------------------------------------
  function press(key, down) {
    if (key === 'ArrowLeft') held.left = down;
    else if (key === 'ArrowRight') held.right = down;
    else if ((key === 'Enter' || key === ' ' || key === 'ArrowUp') && down && boat.y === 0) {
      boat.vy = 760; note(330, 0, 0.18, 0.12);
    }
  }
  addEventListener('keydown', function (e) { press(e.key, true); });
  addEventListener('keyup', function (e) { press(e.key, false); });
  addEventListener('blur', function () { held.left = held.right = false; });
  canvas.addEventListener('pointerdown', function (e) { point(e); });
  canvas.addEventListener('pointermove', function (e) { if (e.buttons) point(e); });
  addEventListener('pointerup', function () { held.left = held.right = false; });
  function point(e) {
    var x = e.clientX / innerWidth * W;
    held.left = x < boat.x - 40; held.right = x > boat.x + 40;
  }

  // --- Rules -----------------------------------------------------------------------------------
  function step(dt) {
    time += dt;
    var want = (held.right ? 1 : 0) - (held.left ? 1 : 0);
    boat.v += (want * 820 - boat.v) * Math.min(1, dt * 7);
    boat.x += boat.v * dt;
    if (boat.x < 120) { boat.x = 120; boat.v = 0; }
    if (boat.x > W - 120) { boat.x = W - 120; boat.v = 0; }
    boat.vy -= 2200 * dt; boat.y += boat.vy * dt;
    if (boat.y <= 0) { boat.y = 0; boat.vy = 0; }

    if (party > 0) {
      party -= dt;
      if (Math.random() < dt * 9) burst(200 + Math.random() * 1200, 120 + Math.random() * 340, 26);
      if (party <= 0) { caught = 0; sky += 1; }
    } else if ((nextStar -= dt) <= 0 && stars.length < 5) {
      // Stars fall within reach of the boat, so small hands can get to them.
      var x = boat.x + (Math.random() * 2 - 1) * 560;
      stars.push({ x: Math.max(140, Math.min(W - 140, x)), y: -50, v: 170 + Math.random() * 80, turn: Math.random() * 6, hue: 42 + Math.random() * 14 });
      nextStar = 0.9 + Math.random() * 0.7;
    }

    stars = stars.filter(function (s) {
      s.y += s.v * dt; s.turn += dt;
      s.x += Math.sin(time * 1.5 + s.turn) * 24 * dt;
      var deck = SEA - 70 - boat.y;
      if (party <= 0 && Math.abs(s.x - boat.x) < 125 && Math.abs(s.y - deck) < 62) { take(s); return false; }
      if (s.y > SEA + 10) { splash(s.x); return false; }
      return true;
    });
    sparks = sparks.filter(function (p) {
      p.life -= dt; p.x += p.vx * dt; p.y += p.vy * dt; p.vy += 420 * dt;
      return p.life > 0;
    });
  }
  function take(s) {
    note(SCALE[caught], 0, 0.5, 0.2); note(SCALE[caught] * 1.5, 0.06, 0.4, 0.09);
    burst(s.x, s.y, 16);
    caught += 1;
    if (caught === 10) {
      party = 5; stars = [];
      [523, 659, 784, 1047, 784, 1047, 1319].forEach(function (f, i) { note(f, 0.25 + i * 0.14, 0.6, 0.18); });
    }
  }
  function burst(x, y, n) {
    for (var i = 0; i < n; i++) {
      var a = Math.random() * 6.283, v = 90 + Math.random() * 330;
      sparks.push({ x: x, y: y, vx: Math.cos(a) * v, vy: Math.sin(a) * v - 90, life: 0.5 + Math.random() * 0.6, c: 'hsl(' + (20 + Math.random() * 50) + ',100%,' + (65 + Math.random() * 25) + '%)' });
    }
  }
  function splash(x) {
    for (var i = 0; i < 7; i++) sparks.push({ x: x, y: SEA, vx: (Math.random() - 0.5) * 220, vy: -140 - Math.random() * 190, life: 0.5, c: '#bfe3ff' });
  }

  // --- Drawing ---------------------------------------------------------------------------------
  function starPath(x, y, r, turn) {
    g.beginPath();
    for (var i = 0; i < 10; i++) {
      var a = turn + i * Math.PI / 5 - Math.PI / 2, q = i % 2 ? r * 0.52 : r;
      g.lineTo(x + Math.cos(a) * q, y + Math.sin(a) * q);
    }
    g.closePath();
  }
  function wave(y, size, speed, colour) {
    g.fillStyle = colour; g.beginPath(); g.moveTo(0, H);
    for (var x = 0; x <= W; x += 40) g.lineTo(x, y + Math.sin(x / 130 + time * speed) * size);
    g.lineTo(W, H); g.fill();
  }
  function draw() {
    var c = SKIES[sky % SKIES.length], fill = g.createLinearGradient(0, 0, 0, SEA);
    fill.addColorStop(0, c[0]); fill.addColorStop(1, c[1]);
    g.fillStyle = fill; g.fillRect(0, 0, W, H);

    for (var i = 0; i < 60; i++) {
      g.globalAlpha = 0.25 + 0.3 * Math.abs(Math.sin(time * 0.7 + i));
      g.fillStyle = '#fff'; g.fillRect((i * 397) % W, (i * 211) % 560, 3, 3);
    }
    g.globalAlpha = 1;

    // The moon, with a bite of sky across it.
    g.fillStyle = '#fff3cf'; g.beginPath(); g.arc(1330, 170, 84, 0, 7); g.fill();
    g.fillStyle = c[0]; g.globalAlpha = 0.92; g.beginPath(); g.arc(1296, 148, 74, 0, 7); g.fill(); g.globalAlpha = 1;

    var shape = CONSTELLATIONS[sky % CONSTELLATIONS.length];
    g.strokeStyle = 'rgba(255,243,207,.75)'; g.lineWidth = 5; g.lineJoin = 'round'; g.beginPath();
    for (i = 0; i < caught; i++) g.lineTo(shape[i][0], shape[i][1]);
    g.stroke();
    for (i = 0; i < 10; i++) {
      g.beginPath(); g.arc(shape[i][0], shape[i][1], i < caught ? 13 + Math.sin(time * 4 + i) * 3 : 6, 0, 7);
      g.fillStyle = i < caught ? '#ffd45e' : 'rgba(255,255,255,.3)'; g.fill();
    }

    wave(SEA - 14, 12, 1.1, 'rgba(255,255,255,.14)');
    drawBoat();
    stars.forEach(function (s) {
      g.fillStyle = 'hsla(' + s.hue + ',100%,70%,.22)'; g.beginPath(); g.arc(s.x, s.y, 62, 0, 7); g.fill();
      starPath(s.x, s.y, 40, Math.sin(s.turn * 2) * 0.3);
      g.fillStyle = 'hsl(' + s.hue + ',100%,68%)'; g.strokeStyle = g.fillStyle; g.lineWidth = 12; g.stroke(); g.fill();
      g.fillStyle = '#4a2f12';
      g.beginPath(); g.arc(s.x - 11, s.y - 2, 4.5, 0, 7); g.arc(s.x + 11, s.y - 2, 4.5, 0, 7); g.fill();
      g.strokeStyle = '#4a2f12'; g.lineWidth = 4; g.lineCap = 'round'; g.beginPath(); g.arc(s.x, s.y + 4, 8, 0.3, 2.84); g.stroke();
    });
    wave(SEA + 34, 14, -0.9, '#1b2a6b');
    wave(SEA + 84, 12, 0.7, '#131f55');

    sparks.forEach(function (p) {
      g.globalAlpha = Math.min(1, p.life * 2.2); g.fillStyle = p.c;
      g.beginPath(); g.arc(p.x, p.y, 8, 0, 7); g.fill();
    });
    g.globalAlpha = 1;
  }
  function drawBoat() {
    g.save();
    g.translate(boat.x, SEA - boat.y + Math.sin(time * 1.6) * 7);
    g.rotate(boat.v / 9000 + Math.sin(time * 1.3) * 0.03);
    g.fillStyle = '#8b5e3c'; g.fillRect(-5, -190, 10, 150);
    g.fillStyle = '#ff7a59'; g.beginPath(); g.moveTo(9, -188); g.quadraticCurveTo(108, -130, 92, -66); g.lineTo(9, -66); g.fill();
    g.fillStyle = '#fff3cf'; g.beginPath(); g.moveTo(-9, -172); g.quadraticCurveTo(-82, -120, -74, -66); g.lineTo(-9, -66); g.fill();
    g.fillStyle = '#e94f64'; g.beginPath(); g.moveTo(-138, -52); g.lineTo(138, -52);
    g.quadraticCurveTo(116, 40, 58, 44); g.lineTo(-58, 44); g.quadraticCurveTo(-116, 40, -138, -52); g.fill();
    g.fillStyle = '#fff3cf'; g.fillRect(-133, -40, 266, 13);
    g.fillStyle = '#2a1030'; g.beginPath(); g.arc(-34, 0, 8, 0, 7); g.arc(34, 0, 8, 0, 7); g.fill();
    g.strokeStyle = '#2a1030'; g.lineWidth = 6; g.lineCap = 'round'; g.beginPath(); g.arc(0, 4, 15, 0.35, 2.79); g.stroke();
    g.restore();
  }

  function resize() {
    // Cap the resolution so slower Portals keep a smooth frame rate.
    var scale = Math.min(1280, innerWidth * (window.devicePixelRatio || 1)) / innerWidth;
    canvas.width = Math.round(innerWidth * scale); canvas.height = Math.round(innerHeight * scale);
    g.setTransform(canvas.width / W, 0, 0, canvas.height / H, 0, 0);
  }
  addEventListener('resize', resize);
  var last = 0;
  function frame(now) {
    var dt = Math.min(0.05, (now - last) / 1000 || 0); last = now;
    step(dt); draw(); requestAnimationFrame(frame);
  }
  reset(); resize(); requestAnimationFrame(frame);
  window.starCatcher = { state: function () { return { caught: caught, sky: sky, x: boat.x, party: party, stars: stars }; } };
})();
