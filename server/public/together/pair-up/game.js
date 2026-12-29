// Pair Up: find every pair together. Each player turns over one card, and the two have to match, so it
// takes both of you. The host (whoever rang) keeps the score and sends the whole table after each change.
(function () {
  'use strict';
  var ROUNDS = [[3, 2], [4, 2], [4, 3], [4, 4], [5, 4]]; // Columns and rows
  var HOST = 0, GUEST = 1, me = together.host ? HOST : GUEST, you = 1 - me;
  var table = null; // { round, kinds, found, picks: [host, guest], at: [host, guest], result }
  var byId = function (id) { return document.getElementById(id); };
  var board = byId('table'), cards = [], rings = [], shown = -1, timer = null, lastFound = 0;

  // --- Pictures --------------------------------------------------------------------------------
  function eyes(x, y, gap, r) { return '<g fill="#2a1f3d"><circle cx="' + (x - gap) + '" cy="' + y + '" r="' + r + '"/><circle cx="' + (x + gap) + '" cy="' + y + '" r="' + r + '"/></g>'; }
  function smile(x, y, w) { return '<path d="M' + (x - w) + ' ' + y + 'q' + w + ' ' + w * 1.1 + ' ' + 2 * w + ' 0" fill="none" stroke="#2a1f3d" stroke-width="3" stroke-linecap="round"/>'; }
  var PICTURES = [
    // cat
    '<path d="M25 24l17 14h16l17-14v36a25 24 0 0 1-50 0z" fill="#f4a340"/><path d="M46 57h8l-4 5z" fill="#d9556b"/><path d="M16 56l12 2M16 67l12-3M84 56l-12 2M84 67l-12-3" stroke="#2a1f3d" stroke-width="2"/>' + eyes(50, 50, 11, 4) + smile(50, 65, 6),
    // fish
    '<path d="M70 50l20-17v34z" fill="#2f7fb5"/><ellipse cx="46" cy="50" rx="32" ry="22" fill="#4aa8e0"/><path d="M46 28q14 22 0 44" fill="none" stroke="#fbf6ec" stroke-width="6"/><circle cx="29" cy="45" r="5" fill="#2a1f3d"/><path d="M17 57q6 4 11 0" fill="none" stroke="#2a1f3d" stroke-width="3"/>',
    // snail
    '<path d="M14 76q-2-28 10-32M24 44l-8-13M28 44l3-15" fill="none" stroke="#9bc53d" stroke-width="7" stroke-linecap="round"/><path d="M14 70h70q6 0 6 8H20q-6 0-6-8z" fill="#9bc53d"/><circle cx="57" cy="50" r="25" fill="#c9764a"/><path d="M57 50a7 7 0 1 1 8 7a15 15 0 1 1 8-16" fill="none" stroke="#7d3f22" stroke-width="5" stroke-linecap="round"/>',
    // duck
    '<path d="M22 58h60q2 24-26 24T22 58z" fill="#ffd23f"/><circle cx="36" cy="38" r="19" fill="#ffd23f"/><path d="M20 38L4 44l16 5z" fill="#f2762e"/><circle cx="32" cy="34" r="4" fill="#2a1f3d"/><path d="M48 64q14 10 24-2" fill="none" stroke="#e0a800" stroke-width="5" stroke-linecap="round"/>',
    // ladybird
    '<circle cx="50" cy="32" r="14" fill="#2a1f3d"/><circle cx="50" cy="56" r="28" fill="#e23c4b"/><path d="M50 28v56" stroke="#2a1f3d" stroke-width="4"/><g fill="#2a1f3d"><circle cx="37" cy="48" r="5"/><circle cx="63" cy="48" r="5"/><circle cx="36" cy="66" r="5"/><circle cx="64" cy="66" r="5"/></g><g fill="#fff"><circle cx="44" cy="26" r="3"/><circle cx="56" cy="26" r="3"/></g>',
    // whale
    '<path d="M10 58q0-24 32-24 28 0 34 22 10-2 12-16 8 20-8 30-8 10-34 10-36 0-36-22z" fill="#6a7fdb"/><path d="M12 64q20 10 42 4-6 12-22 12-16-2-20-16z" fill="#dfe5ff"/><circle cx="28" cy="54" r="4" fill="#2a1f3d"/><path d="M42 30q0-10-9-12M42 30q0-10 9-12" fill="none" stroke="#4aa8e0" stroke-width="5" stroke-linecap="round"/>',
    // mushroom
    '<path d="M38 50h24l4 32q-16 6-32 0z" fill="#f3dfc1"/><path d="M12 54q2-36 38-36t38 36q-38 10-76 0z" fill="#d6455d"/><g fill="#fff"><circle cx="34" cy="36" r="6"/><circle cx="56" cy="29" r="5"/><circle cx="70" cy="44" r="6"/><circle cx="50" cy="47" r="4"/></g>' + eyes(50, 66, 6, 3) + smile(50, 72, 4),
    // cactus
    '<path d="M50 72V26M50 56H30V42M50 50h20V34" fill="none" stroke="#3a9d5d" stroke-width="17" stroke-linecap="round" stroke-linejoin="round"/><path d="M32 70h36l-5 18H37z" fill="#c9764a"/><circle cx="50" cy="15" r="6" fill="#f26ca7"/>' + eyes(50, 38, 4, 2.5) + smile(50, 44, 3),
    // bee
    '<g fill="#bfe3ff"><ellipse cx="42" cy="28" rx="11" ry="16" transform="rotate(-20 42 28)"/><ellipse cx="62" cy="28" rx="11" ry="16" transform="rotate(20 62 28)"/></g><ellipse cx="52" cy="56" rx="32" ry="22" fill="#ffc72e"/><path d="M50 34v44M66 37v38" stroke="#2a1f3d" stroke-width="8"/><circle cx="31" cy="52" r="4" fill="#2a1f3d"/><path d="M24 62q6 5 11 1" fill="none" stroke="#2a1f3d" stroke-width="3"/>',
    // strawberry
    '<path d="M50 88Q16 64 22 42q28-14 56 0 6 22-28 46z" fill="#ec3f58"/><path d="M50 38L28 28l14-2 8-14 8 14 14 2z" fill="#3a9d5d"/><g fill="#ffe08a"><circle cx="34" cy="50" r="2.4"/><circle cx="66" cy="50" r="2.4"/><circle cx="42" cy="74" r="2.4"/><circle cx="58" cy="74" r="2.4"/></g>' + eyes(50, 56, 9, 3.4) + smile(50, 63, 5)
  ];
  var svg = function (inside) { return '<svg viewBox="0 0 100 100" aria-hidden="true">' + inside + '</svg>'; };
  var BACK = svg('<g fill="none" stroke="#ffd9cc" stroke-width="6" stroke-linecap="round"><circle cx="40" cy="50" r="16"/><circle cx="60" cy="50" r="16"/></g>');

  // --- Rules, on the host only -----------------------------------------------------------------
  function shuffled(list) {
    for (var i = list.length - 1; i > 0; i--) { var j = Math.floor(Math.random() * (i + 1)), x = list[i]; list[i] = list[j]; list[j] = x; }
    return list;
  }
  function deal(round) {
    var size = ROUNDS[round % ROUNDS.length], count = size[0] * size[1];
    var kinds = shuffled(PICTURES.map(function (_, i) { return i; })).slice(0, count / 2);
    table = { round: round, kinds: shuffled(kinds.concat(kinds)), found: [], picks: [null, null], at: [0, count - 1], result: '' };
    share();
  }
  function pick(who, card) {
    if (table.result || table.picks[who] !== null || table.picks[1 - who] === card || table.found.indexOf(card) >= 0) return;
    table.picks[who] = card;
    var a = table.picks[0], b = table.picks[1];
    if (a !== null && b !== null) {
      table.result = table.kinds[a] === table.kinds[b] ? 'match' : 'miss';
      clearTimeout(timer);
      timer = setTimeout(settle, table.result === 'match' ? 900 : 1700);
    }
    share();
  }
  function settle() {
    if (table.result === 'match') table.found = table.found.concat(table.picks);
    table.picks = [null, null];
    table.result = table.found.length === table.kinds.length ? 'done' : '';
    if (table.result) timer = setTimeout(function () { deal(table.round + 1); }, 5000);
    share();
  }
  function share() { together.send({ table: table }); draw(); }

  // --- Between the two devices -----------------------------------------------------------------
  together.onmessage = function (m) {
    if (together.host) {
      if (m.ready) { if (table) share(); else deal(0); }
      if (!table) return;
      if (typeof m.at === 'number') { table.at[GUEST] = m.at; draw(); }
      if (typeof m.pick === 'number' && m.pick >= 0 && m.pick < table.kinds.length) pick(GUEST, m.pick);
    } else if (m.table) {
      // My own ring moves at once, so ignore the host's slightly older idea of where it is.
      if (table && table.round === m.table.round) m.table.at[me] = table.at[me];
      table = m.table; draw();
    } else if (typeof m.at === 'number' && table) { table.at[HOST] = m.at; draw(); }
  };
  function goTo(card) { table.at[me] = card; together.send({ at: card }); draw(); }
  function choose(card) {
    if (together.host) pick(HOST, card); else together.send({ pick: card });
  }

  addEventListener('keydown', function (e) {
    if (!table) return;
    var columns = ROUNDS[table.round % ROUNDS.length][0], at = table.at[me], x = at % columns, next = at;
    if (e.key === 'ArrowLeft' && x > 0) next = at - 1;
    else if (e.key === 'ArrowRight' && x < columns - 1) next = at + 1;
    else if (e.key === 'ArrowUp') next = at - columns;
    else if (e.key === 'ArrowDown') next = at + columns;
    else if ((e.key === 'Enter' || e.key === ' ') && !e.repeat) choose(at);
    if (/^(Arrow|Enter$| $)/.test(e.key)) e.preventDefault();
    if (next !== at && next >= 0 && next < table.kinds.length) goTo(next);
  });

  // --- Drawing ---------------------------------------------------------------------------------
  function build() {
    board.innerHTML = ''; cards = [];
    table.kinds.forEach(function (kind, i) {
      var card = document.createElement('button');
      card.className = 'card'; card.tabIndex = -1;
      card.innerHTML = '<div class="inner"><div class="back">' + BACK + '</div><div class="face">' + svg(PICTURES[kind]) + '</div></div>';
      card.addEventListener('click', function () { goTo(i); choose(i); });
      board.appendChild(card); cards.push(card);
    });
    rings = [me, you].map(function (who, i) {
      var ring = document.createElement('div'), tag = document.createElement('span');
      ring.className = 'ring'; ring.id = i ? 'theirs' : 'mine';
      tag.textContent = i ? together.them : 'You'; ring.appendChild(tag); board.appendChild(ring);
      return ring;
    });
    shown = table.round; lastFound = table.found.length;
    layout();
  }
  function layout() {
    if (!table) return;
    var size = ROUNDS[table.round % ROUNDS.length], w = board.clientWidth, h = board.clientHeight;
    // Phones held upright get the table turned on its side by keeping cards square and centred.
    var cell = Math.min(w / (size[0] + 0.3), h / (size[1] + 0.35)), left = (w - cell * size[0]) / 2, top = (h - cell * size[1]) / 2;
    cards.forEach(function (card, i) { place(card, left + (i % size[0]) * cell, top + Math.floor(i / size[0]) * cell, cell, cell * 0.06); });
    rings.forEach(function (ring, i) {
      var at = table.at[i ? you : me];
      place(ring, left + (at % size[0]) * cell, top + Math.floor(at / size[0]) * cell, cell, cell * (i ? 0.035 : 0.01));
    });
  }
  function place(node, x, y, cell, gap) {
    node.style.left = x + gap + 'px'; node.style.top = y + gap + 'px';
    node.style.width = node.style.height = cell - 2 * gap + 'px';
  }
  function words() {
    if (table.result === 'match') return 'A pair!';
    if (table.result === 'miss') return 'Not this time';
    if (table.result === 'done') return 'You found them all!';
    if (table.picks[me] !== null) return 'Now it’s ' + together.them + '’s turn to find its pair';
    if (table.picks[you] !== null) return 'Find the one that matches ' + together.them + '’s card';
    return 'Turn over one card each';
  }
  function draw() {
    if (shown !== table.round || cards.length !== table.kinds.length) build();
    cards.forEach(function (card, i) {
      var found = table.found.indexOf(i) >= 0, up = found || table.picks.indexOf(i) >= 0;
      var look = 'card' + (up ? ' up' : '') + (found ? ' found' : '');
      if (card.className !== look) { if (up && !found) note(440 + table.kinds[i] * 40, 0, 0.18); card.className = look; }
      card.setAttribute('aria-label', 'Card ' + (i + 1) + (up ? ', turned over' : ''));
    });
    layout();
    var text = words();
    if (byId('say').textContent !== text) byId('say').textContent = text;
    if (table.found.length > lastFound) {
      lastFound = table.found.length;
      var last = table.result === 'done';
      (last ? [523, 659, 784, 1047, 1319] : [659, 988]).forEach(function (f, i) { note(f, i * 0.11, 0.4); });
      confetti(last ? 160 : 30);
    }
  }

  var audio = null;
  function note(freq, delay, length) {
    try {
      audio = audio || new (window.AudioContext || window.webkitAudioContext)();
      var o = audio.createOscillator(), v = audio.createGain(), t = audio.currentTime + delay;
      o.type = 'triangle'; o.frequency.value = freq; v.gain.setValueAtTime(0.09, t); v.gain.exponentialRampToValueAtTime(0.0001, t + length);
      o.connect(v); v.connect(audio.destination); o.start(t); o.stop(t + length);
    } catch (e) { /* It plays fine without sound. */ }
  }

  var canvas = byId('party'), g = canvas.getContext('2d'), bits = [], running = false;
  function confetti(n) {
    if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) return;
    canvas.width = innerWidth; canvas.height = innerHeight;
    for (var i = 0; i < n; i++) bits.push({ x: Math.random() * innerWidth, y: -20 - Math.random() * innerHeight * 0.4, v: 0.25 + Math.random() * 0.3, spin: Math.random() * 6, c: ['#ffc857', '#ff7a59', '#7be0d6', '#f26ca7'][i % 4] });
    if (!running) { running = true; requestAnimationFrame(fall); }
  }
  var before = 0;
  function fall(now) {
    var dt = Math.min(50, now - before || 16), s = innerHeight / 45; before = now;
    g.clearRect(0, 0, canvas.width, canvas.height);
    bits = bits.filter(function (b) {
      b.y += b.v * dt * innerHeight / 700; b.spin += dt / 200;
      g.fillStyle = b.c; g.fillRect(b.x + Math.sin(b.spin) * s, b.y, s * Math.abs(Math.cos(b.spin)) + 2, s);
      return b.y < innerHeight;
    });
    running = bits.length > 0;
    if (running) requestAnimationFrame(fall); else g.clearRect(0, 0, canvas.width, canvas.height);
  }

  addEventListener('resize', layout);
  together.send({ ready: true });
  if (together.host) deal(0);
  window.pairUp = { table: function () { return table; } };
})();
