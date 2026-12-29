// PortCall's server. It introduces two devices to each other and passes sealed notes between them.
// Calls themselves go directly between the devices. See README.md for what is stored.
import { DurableObject } from 'cloudflare:workers';

const CODE_LETTERS = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789'; // No I, O, 0 or 1: they look alike on a TV.
const CODE = /^[A-HJ-NP-Z2-9]{6}$/;
const KEY = /^[A-Za-z0-9_-]{43}$/; // 32 random bytes
const ROOM = /^[0-9a-f]{64}$/;
const MEMBER = /^[A-Za-z0-9_-]{16,43}$/;
const INVITE_LASTS = 24 * 60 * 60 * 1000;
const TRIES_PER_HOUR = 20;
const QUIET_FOR = 130 * 1000; // Phones slow a hidden page's pings to one a minute.
const HOUR = 60 * 60 * 1000;

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const parts = url.pathname.split('/').filter(Boolean);
    if (parts[0] !== 'api') {
      // Invite links are /j/CODE and show the same page. Opening one doesn't use it up,
      // because WhatsApp opens links itself to make its preview.
      return env.ASSETS.fetch(parts[0] === 'j' ? new Request(new URL('/', url), request) : request);
    }
    if (parts[1] === 'pair' && ROOM.test(parts[2] || '')) {
      const member = url.searchParams.get('m') || '';
      if (request.headers.get('Upgrade') !== 'websocket' || !MEMBER.test(member)) return reply(400, { error: 'Bad request' });
      return env.PAIRS.get(env.PAIRS.idFromName(parts[2])).fetch(request);
    }
    if (parts[1] === 'invite') return invite(request, env, parts);
    return reply(404, { error: 'Not found' });
  },
};

async function invite(request, env, parts) {
  const invites = env.INVITES.get(env.INVITES.idFromName('all'));
  const who = request.headers.get('CF-Connecting-IP') || 'local';
  if (request.method === 'POST' && parts.length === 2) {
    const body = await request.json().catch(() => ({}));
    if (!KEY.test(body.key || '')) return reply(400, { error: 'Bad request' });
    return answer(await invites.create(who, body.key, cleanName(body.name)));
  }
  const code = (parts[2] || '').toUpperCase();
  if (!CODE.test(code)) return reply(404, { error: 'That code isn’t right' });
  if (request.method === 'GET' && parts.length === 3) return answer(await invites.look(who, code));
  if (request.method === 'POST' && parts[3] === 'claim') return answer(await invites.claim(who, code));
  return reply(404, { error: 'Not found' });
}

const cleanName = (name) => String(name || '').replace(/[\u0000-\u001f]/g, '').trim().slice(0, 30) || 'Someone';
const answer = ({ status = 200, ...body }) => reply(status, body);
const reply = (status, body) => Response.json(body, { status, headers: { 'Cache-Control': 'no-store' } });

/** Holds invites until they are used or a day old. */
export class Invites extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.sql.exec('CREATE TABLE IF NOT EXISTS invites (code TEXT PRIMARY KEY, key TEXT, name TEXT, expires INTEGER)');
    this.sql.exec('CREATE TABLE IF NOT EXISTS tries (who TEXT PRIMARY KEY, count INTEGER, until INTEGER)');
  }

  create(who, key, name) {
    if (this.tooMany(`new ${who}`)) return TOO_MANY;
    this.count(`new ${who}`);
    const code = Array.from(crypto.getRandomValues(new Uint8Array(6)), (b) => CODE_LETTERS[b % 32]).join('');
    const expires = Date.now() + INVITE_LASTS;
    this.sql.exec('INSERT OR REPLACE INTO invites VALUES (?, ?, ?, ?)', code, key, name, expires);
    this.ctx.storage.setAlarm(expires + 1000);
    return { code, expires };
  }

  look(who, code) {
    const { status, error, name } = this.find(who, code);
    return error ? { status, error } : { name };
  }

  claim(who, code) {
    const found = this.find(who, code);
    if (!found.error) this.sql.exec('DELETE FROM invites WHERE code = ?', code);
    return found;
  }

  find(who, code) {
    if (this.tooMany(who)) return TOO_MANY;
    const [row] = this.sql.exec('SELECT key, name FROM invites WHERE code = ? AND expires > ?', code, Date.now());
    if (row) return { key: row.key, name: row.name };
    this.count(who); // Only wrong guesses count.
    return { status: 404, error: 'That code isn’t right, or it’s been used already' };
  }

  tooMany(who) {
    const [row] = this.sql.exec('SELECT count FROM tries WHERE who = ? AND until > ?', who, Date.now());
    return row !== undefined && row.count >= TRIES_PER_HOUR;
  }

  count(who) {
    this.sql.exec('DELETE FROM tries WHERE until <= ?', Date.now());
    this.sql.exec('INSERT INTO tries VALUES (?, 1, ?) ON CONFLICT (who) DO UPDATE SET count = count + 1', who, Date.now() + HOUR);
    this.ctx.storage.setAlarm(Date.now() + INVITE_LASTS);
  }

  alarm() {
    this.sql.exec('DELETE FROM invites WHERE expires <= ?', Date.now());
    this.sql.exec('DELETE FROM tries WHERE until <= ?', Date.now());
    const [next] = this.sql.exec('SELECT MIN(expires) AS at FROM invites');
    if (next?.at) this.ctx.storage.setAlarm(next.at + 1000);
  }
}
const TOO_MANY = { status: 429, error: 'Too many tries. Wait an hour, then try again.' };

/** One linked pair. The first two devices to arrive own it; nobody else can ever join. */
export class Pair extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair('ping', 'pong'));
  }

  async fetch(request) {
    const member = new URL(request.url).searchParams.get('m');
    const members = (await this.ctx.storage.get('members')) || [];
    if (!members.includes(member)) {
      if (members.length === 2) return reply(403, { error: 'This link already has two devices' });
      members.push(member);
      await this.ctx.storage.put('members', members);
    }
    for (const old of this.ctx.getWebSockets(member)) old.close(4001, 'Opened again elsewhere');
    const { 0: client, 1: server } = new WebSocketPair();
    this.ctx.acceptWebSocket(server, [member]);
    server.serializeAttachment({ member, since: Date.now() });
    const other = this.other(member);
    send(server, { t: 'peer', online: Boolean(other) });
    if (other) send(other, { t: 'peer', online: true });
    return new Response(null, { status: 101, webSocket: client });
  }

  async webSocketMessage(socket, text) {
    if (typeof text !== 'string' || text.length > 64 * 1024) return;
    let message;
    try { message = JSON.parse(text); } catch { return; }
    const other = this.other(socket.deserializeAttachment().member);
    if (message.t === 'm' && typeof message.d === 'string') {
      if (other) send(other, { t: 'm', d: message.d });
      else send(socket, { t: 'peer', online: false });
    } else if (message.t === 'ice') {
      send(socket, { t: 'ice', servers: await this.iceServers() });
    } else if (message.t === 'forget') {
      if (other) { send(other, { t: 'gone' }); other.close(4002, 'Unlinked'); }
      // The members stay on record, so an old key can't be used to open this pair again.
      socket.close(4002, 'Unlinked');
    }
  }

  webSocketClose(socket) {
    const { member } = socket.deserializeAttachment();
    // When a device reconnects, its old socket closes after the new one opens. That isn't leaving.
    if (this.open(member).some((s) => s !== socket)) return;
    const other = this.other(member);
    if (other) send(other, { t: 'peer', online: false });
  }

  webSocketError(socket) { this.webSocketClose(socket); }

  open(member) { return this.ctx.getWebSockets(member).filter((s) => s.readyState === WebSocket.OPEN); }

  other(member) {
    return this.ctx.getWebSockets().find((s) => s.readyState === WebSocket.OPEN && s.deserializeAttachment().member !== member && this.alive(s));
  }

  /** A device that loses its Wi-Fi can't say goodbye, so its socket looks open. Its pings stop, though. */
  alive(socket) {
    const heard = this.ctx.getWebSocketAutoResponseTimestamp(socket)?.getTime() ?? 0;
    if (Date.now() - Math.max(heard, socket.deserializeAttachment().since) < QUIET_FOR) return true;
    socket.close(4000, 'Gone quiet'); // If it does come back, it reconnects.
    return false;
  }

  /** STUN lets devices find a direct path. TURN relays the call when there isn't one, if it's set up. */
  async iceServers() {
    const basic = [{ urls: ['stun:stun.cloudflare.com:3478'] }];
    const members = (await this.ctx.storage.get('members')) || [];
    if (!this.env.TURN_KEY_ID || !this.env.TURN_KEY_API_TOKEN || members.length < 2) return basic;
    try {
      const response = await fetch(`https://rtc.live.cloudflare.com/v1/turn/keys/${this.env.TURN_KEY_ID}/credentials/generate-ice-servers`, {
        method: 'POST',
        headers: { Authorization: `Bearer ${this.env.TURN_KEY_API_TOKEN}`, 'Content-Type': 'application/json' },
        body: JSON.stringify({ ttl: 6 * 60 * 60 }),
      });
      const { iceServers } = await response.json();
      return Array.isArray(iceServers) ? iceServers : basic;
    } catch {
      return basic;
    }
  }
}

function send(socket, message) {
  try { socket.send(JSON.stringify(message)); } catch { /* It closed a moment ago. */ }
}
