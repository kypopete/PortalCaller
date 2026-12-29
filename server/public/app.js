import { Link, randomId } from './link.js';
import { Call } from './call.js';
import qrcode from './qrcode.mjs';

const $ = (id) => document.getElementById(id);
const main = $('main');

// --- What this phone remembers ------------------------------------------------------------------
const saved = JSON.parse(localStorage.getItem('portcall') || 'null') || { me: { id: randomId(), name: '' }, contacts: [] };
const save = () => localStorage.setItem('portcall', JSON.stringify(saved));
save();
const links = new Map();

function connect(contact) {
  links.set(contact.key, new Link(contact, saved.me, {
    online: (online) => { if (!online && call?.link.contact === contact) call.lostThem(); refresh(); },
    gone: () => { forget(contact); refresh(); },
    message: (message) => received(contact, message),
  }));
}
function forget(contact) {
  links.get(contact.key)?.close();
  links.delete(contact.key);
  saved.contacts = saved.contacts.filter((c) => c.key !== contact.key);
  save();
}

// --- Small page helpers -------------------------------------------------------------------------
function el(tag, props = {}, ...children) {
  const node = Object.assign(document.createElement(tag), props);
  node.append(...children);
  return node;
}
const show = (...nodes) => main.replaceChildren(...nodes);
let current = () => {};
const refresh = () => current();

async function api(path, method = 'GET', body) {
  const response = await fetch(`/api/${path}`, { method, body: body && JSON.stringify(body) }).catch(() => null);
  if (!response) throw new Error('You’re offline. Check your connection and try again.');
  const result = await response.json();
  if (!response.ok) throw new Error(result.error);
  return result;
}

// --- Screens ------------------------------------------------------------------------------------
function home() {
  current = home;
  history.replaceState(null, '', '/');
  if (!saved.me.name) return askName(home);
  const list = saved.contacts.map((contact) => {
    const online = links.get(contact.key)?.online;
    return el('div', { className: `contact${online ? ' on' : ''}` },
      el('div', {}, el('b', { textContent: contact.name }), el('small', { textContent: online ? 'Ready to talk' : 'Not online' })),
      el('button', { className: 'x', textContent: 'Remove', onclick: () => {
        if (!confirm(`Remove ${contact.name}? You’ll both need to link up again to call.`)) return;
        links.get(contact.key)?.forget(); forget(contact); home();
      } }),
      el('button', { className: 'go', textContent: 'Call', disabled: !online, onclick: () => startCall(contact) }));
  });
  show(
    el('h1', { textContent: saved.contacts.length ? 'Who shall we call?' : 'Link up with someone' }),
    el('p', { textContent: saved.contacts.length ? 'Keep this page open to receive calls.' : 'You do this once. After that they’re one tap away.' }),
    ...list,
    el('button', { className: list.length ? 'plain' : '', textContent: 'Invite someone', onclick: makeInvite }),
    el('button', { className: 'plain', textContent: 'I have a code', onclick: typeCode }),
  );
}

function askName(then) {
  current = () => {};
  const input = el('input', { id: 'name', maxLength: 30, autocomplete: 'given-name', value: saved.me.name });
  show(el('form', { onsubmit: (e) => {
    e.preventDefault();
    if (!input.value.trim()) return input.focus();
    saved.me.name = input.value.trim(); save(); then();
  } }, el('h1', { textContent: 'What’s your name?' }), el('p', { textContent: 'It’s shown when you call.' }),
  el('label', { htmlFor: 'name', textContent: 'Your name' }), input, el('button', { textContent: 'Carry on' })));
  input.focus();
}

function typeCode() {
  current = () => {};
  const input = el('input', { id: 'code', maxLength: 6, autocapitalize: 'characters', autocomplete: 'off', spellcheck: false });
  show(el('form', { onsubmit: (e) => { e.preventDefault(); invited(input.value.trim().toUpperCase()); } },
    el('h1', { textContent: 'Type the code' }), el('label', { htmlFor: 'code', textContent: '6 letters and numbers' }), input,
    el('button', { textContent: 'Next' }), el('button', { type: 'button', className: 'plain', textContent: 'Back', onclick: home })));
  input.focus();
}

function picture(value) {
  const qr = qrcode(0, 'M');
  qr.addData(value); qr.make();
  const box = el('div', { className: 'qr', role: 'img', ariaLabel: 'QR code' });
  box.innerHTML = qr.createSvgTag({ scalable: true, margin: 0 });
  return box;
}

async function makeInvite() {
  current = () => {};
  const key = randomId(32);
  let invite;
  try { invite = await api('invite', 'POST', { key, name: saved.me.name }); } catch (error) { return problem(error); }
  const contact = { key, name: 'Someone new' };
  saved.contacts.push(contact); save(); connect(contact);
  const link = `${location.origin}/j/${invite.code}`;
  const words = `Let’s video call! Tap this to link up with me on PortCall: ${link}`;
  current = () => { if (contact.name !== 'Someone new') home(); };
  show(el('h1', { textContent: 'Send this to them' }), el('p', { textContent: 'It works once, within a day.' }),
    el('a', { className: 'button', href: `https://wa.me/?text=${encodeURIComponent(words)}`, target: '_blank', rel: 'noopener', textContent: 'Share on WhatsApp' }),
    el('h2', { textContent: 'Or tell them the code' }), el('div', { className: 'code', textContent: invite.code }),
    el('button', { className: 'plain', textContent: 'Done', onclick: home }));
}

async function invited(code) {
  current = () => {};
  let from;
  try { from = (await api(`invite/${encodeURIComponent(code)}`)).name; } catch (error) { return problem(error); }
  history.replaceState(null, '', `/j/${code}`);
  show(
    el('h1', { textContent: `${from} wants to video call you` }),
    el('p', { textContent: 'Choose where you’d like to take calls. The invite works once.' }),
    el('h2', { textContent: 'On your Portal' }),
    el('p', { textContent: 'Open PortCall, choose Enter a code, then show this to the camera or type the letters.' }),
    picture(`${location.origin}/j/${code}`),
    el('div', { className: 'code', textContent: code }),
    el('h2', { textContent: 'On this phone' }),
    el('p', { textContent: 'No app needed. Keep the page open to receive calls.' }),
    el('button', { className: 'plain', textContent: 'Use this phone', onclick: () => (saved.me.name ? claim(code) : askName(() => claim(code))) }),
  );
}

async function claim(code) {
  try {
    const { key, name } = await api(`invite/${code}/claim`, 'POST');
    const contact = { key, name };
    saved.contacts.push(contact); save(); connect(contact);
    home();
  } catch (error) { problem(error); }
}

function problem(error) {
  current = () => {};
  show(el('h1', { textContent: 'That didn’t work' }), el('p', { className: 'error', textContent: error.message }), el('button', { textContent: 'Back', onclick: home }));
}

// --- Calls --------------------------------------------------------------------------------------
let call = null;

function received(contact, message) {
  if (message.k === 'hello') {
    if (message.name && message.name !== contact.name) { contact.name = message.name; save(); refresh(); }
  } else if (message.k === 'ring') {
    if (call && call.link.contact === contact && call.state === 'calling') {
      // Both rang at once. Both sides keep the call from the lower ID.
      if (saved.me.id < message.from) return;
      call.end('');
      begin(contact, message.call).answer();
    } else if (call) links.get(contact.key).send({ k: 'busy', call: message.call });
    else { begin(contact, message.call).incoming(); ringTone(true); }
  } else if (call?.link.contact === contact) call.receive(message);
}
function startCall(contact) {
  if (!call) begin(contact).ring();
  // Their ring arrived just before the press, so both want the same call.
  else if (call.link.contact === contact && call.state === 'ringing') call.answer();
}

function begin(contact, id) {
  const mine = (call = new Call(links.get(contact.key), {
    state: (state, reason) => showCall(mine, contact, state, reason),
    local: (stream) => { $('local').srcObject = stream; },
    remote: (stream) => { $('remote').srcObject = stream; },
    note: (text) => { $('note').textContent = text; },
    play: (message) => played(mine, message),
  }, id));
  $('mute').textContent = 'Mute'; $('mute').ariaPressed = 'false';
  return mine;
}
const WORDS = { calling: 'Calling…', ringing: 'is calling', connecting: 'Connecting…', live: '' };
function showCall(which, contact, state, reason) {
  if (which !== call && call) return;
  $('call').hidden = false;
  $('call').className = state;
  if (state !== 'live') { showGame(false); $('note').textContent = ''; } else if (!$('game').hidden) $('call').classList.add('playing');
  $('caller').textContent = contact.name;
  $('state').textContent = state === 'ended' ? reason : WORDS[state];
  $('answer').hidden = state !== 'ringing';
  $('mute').hidden = state !== 'live';
  $('play').hidden = !(state === 'live' && which.canPlay);
  $('end').hidden = state === 'ended';
  $('end').textContent = state === 'ringing' ? 'Decline' : 'End';
  if (state !== 'ringing') ringTone(false);
  if (state === 'ended') {
    call = null;
    $('local').srcObject = $('remote').srcObject = null;
    setTimeout(() => { if (!call) $('call').hidden = true; }, reason ? 2200 : 0);
  }
}

// --- Playing together ---------------------------------------------------------------------------
// The game runs in its own frame. It only talks to its twin on the other device, through here.
const GAME = 'pair-up';
function played(which, message) {
  if (which !== call) return;
  $('play').hidden = !(call.state === 'live' && call.canPlay);
  if (message?.t === 'open') showGame(message.game === GAME);
  else if (message?.t === 'close') showGame(false);
  else if (message?.t === 'game') $('game').contentWindow?.postMessage(message.d, location.origin);
}
function showGame(on) {
  if (on === !$('game').hidden) return;
  $('game').hidden = !on;
  $('call').classList.toggle('playing', on);
  $('play').textContent = on ? 'Stop game' : 'Play';
  const about = on && new URLSearchParams({ host: call.outgoing ? '1' : '0', me: saved.me.name, them: call.link.contact.name });
  $('game').src = on ? `/together/${GAME}/index.html?${about}` : 'about:blank';
}
addEventListener('message', (e) => {
  if (e.source === $('game').contentWindow && e.origin === location.origin) call?.play({ t: 'game', d: e.data });
});
$('play').onclick = () => {
  const on = $('game').hidden;
  call?.play(on ? { t: 'open', game: GAME } : { t: 'close' });
  showGame(on);
};

$('answer').onclick = () => call?.answer();
$('end').onclick = () => (call?.state === 'ringing' ? call.decline() : call?.hangUp());
$('mute').onclick = () => {
  const track = call?.media?.getAudioTracks()[0];
  if (!track) return;
  track.enabled = !track.enabled;
  $('mute').textContent = track.enabled ? 'Mute' : 'Unmute';
  $('mute').ariaPressed = String(!track.enabled);
};
addEventListener('pagehide', () => call?.hangUp());

let ringing = null;
function ringTone(on) {
  clearInterval(ringing);
  if (!on) return;
  const chime = () => {
    try {
      const audio = new AudioContext();
      [659, 784, 988].forEach((f, i) => {
        const o = audio.createOscillator(), v = audio.createGain(), t = audio.currentTime + i * 0.18;
        o.frequency.value = f; v.gain.setValueAtTime(0.18, t); v.gain.exponentialRampToValueAtTime(0.001, t + 0.7);
        o.connect(v).connect(audio.destination); o.start(t); o.stop(t + 0.7);
      });
      setTimeout(() => audio.close(), 1500);
    } catch { /* Sound needs a tap on the page first. */ }
    navigator.vibrate?.(300);
  };
  chime(); ringing = setInterval(chime, 2400);
}

const wake = () => { if (!document.hidden) links.forEach((link) => link.wake()); };
document.addEventListener('visibilitychange', wake);
addEventListener('online', wake);

saved.contacts.forEach(connect);
const code = location.pathname.match(/^\/j\/([A-Za-z0-9]{6})$/);
if (code) invited(code[1].toUpperCase()); else home();
