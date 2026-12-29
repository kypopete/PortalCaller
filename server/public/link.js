// One link to one contact: a socket to the server, with everything sealed by the pair's shared key.
// The server can see that two devices are talking, but can't read or alter what they say.
const text = new TextEncoder();
const hash = (s) => crypto.subtle.digest('SHA-256', text.encode(s));
const hex = (buffer) => Array.from(new Uint8Array(buffer), (b) => b.toString(16).padStart(2, '0')).join('');
const toBase64 = (bytes) => btoa(Array.from(bytes, (b) => String.fromCharCode(b)).join(''));
const fromBase64 = (s) => Uint8Array.from(atob(s), (c) => c.charCodeAt(0));

export const randomId = (bytes = 16) =>
  toBase64(crypto.getRandomValues(new Uint8Array(bytes))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=/g, '');

export const roomFor = async (key) => hex(await hash(`portcall room ${key}`));
const sealKey = async (key) =>
  crypto.subtle.importKey('raw', await hash(`portcall seal ${key}`), 'AES-GCM', false, ['encrypt', 'decrypt']);

export async function seal(key, message) {
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const box = await crypto.subtle.encrypt({ name: 'AES-GCM', iv }, await sealKey(key), text.encode(JSON.stringify(message)));
  return toBase64(new Uint8Array([...iv, ...new Uint8Array(box)]));
}
export async function unseal(key, sealed) {
  const bytes = fromBase64(sealed);
  const plain = await crypto.subtle.decrypt({ name: 'AES-GCM', iv: bytes.slice(0, 12) }, await sealKey(key), bytes.slice(12));
  return JSON.parse(new TextDecoder().decode(plain));
}

export class Link {
  /** events: online(bool), message(object), gone() */
  constructor(contact, me, events) {
    Object.assign(this, { contact, me, events, online: false, closed: false, wait: 1000, inbox: Promise.resolve(), outbox: Promise.resolve() });
    this.open();
  }

  async open() {
    const room = await roomFor(this.contact.key);
    if (this.closed) return;
    const socket = new WebSocket(`${location.origin.replace('http', 'ws')}/api/pair/${room}?m=${this.me.id}`);
    this.socket = socket;
    socket.onopen = () => {
      this.wait = 1000;
      this.heard = Date.now();
      this.beat = setInterval(() => (Date.now() - this.heard > 100000 ? this.reopen() : socket.send('ping')), 25000);
    };
    // Opening a sealed note takes a moment, so they queue up to stay in order.
    socket.onmessage = ({ data }) => { this.heard = Date.now(); this.inbox = this.inbox.then(() => this.receive(data)).catch(() => {}); };
    socket.onclose = ({ code }) => {
      clearInterval(this.beat);
      this.setOnline(false);
      if (this.closed || code === 4001 || code === 4002) return;
      this.retry = setTimeout(() => this.open(), this.wait);
      this.wait = Math.min(this.wait * 2, 30000);
    };
  }

  /** Drops a connection that has gone quiet and starts again, without waiting for the browser to notice. */
  reopen() {
    if (this.closed) return;
    clearInterval(this.beat); clearTimeout(this.retry);
    if (this.socket) { this.socket.onclose = this.socket.onmessage = null; this.socket.close(); }
    this.setOnline(false);
    this.wait = 1000;
    this.open();
  }
  /** For when the phone wakes up or gets its signal back. */
  wake() {
    if (this.socket?.readyState === WebSocket.CONNECTING) return;
    if (this.socket?.readyState !== WebSocket.OPEN || Date.now() - this.heard > 40000) this.reopen();
  }

  async receive(data) {
    if (data === 'pong') return;
    const note = JSON.parse(data);
    if (note.t === 'peer') this.setOnline(note.online);
    else if (note.t === 'gone') this.events.gone();
    else if (note.t === 'ice') this.gotIce?.(note.servers);
    else if (note.t === 'm') this.events.message(await unseal(this.contact.key, note.d));
  }

  setOnline(online) {
    this.online = online;
    if (online) this.send({ k: 'hello', name: this.me.name });
    this.events.online(online);
  }

  send(message) {
    this.outbox = this.outbox.then(async () => {
      const d = await seal(this.contact.key, message);
      if (this.socket.readyState === WebSocket.OPEN) this.socket.send(JSON.stringify({ t: 'm', d }));
    }).catch(() => {});
  }

  iceServers() {
    return new Promise((resolve) => {
      this.gotIce = resolve;
      if (this.socket.readyState === WebSocket.OPEN) this.socket.send(JSON.stringify({ t: 'ice' }));
      setTimeout(() => resolve([{ urls: 'stun:stun.cloudflare.com:3478' }]), 4000);
    });
  }

  forget() { if (this.socket.readyState === WebSocket.OPEN) this.socket.send(JSON.stringify({ t: 'forget' })); this.close(); }
  close() { this.closed = true; clearInterval(this.beat); clearTimeout(this.retry); this.socket?.close(); }
}
