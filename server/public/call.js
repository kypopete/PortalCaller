// One call. The caller rings, the other side accepts, and only then does the caller send an offer.
import { randomId } from './link.js';
import { Quality, STEPS } from './quality.js';

export class Call {
  /** events: state('calling'|'ringing'|'connecting'|'live'|'ended', reason), local(stream), remote(stream), note(text), play(message or null) */
  constructor(link, events, id = randomId()) {
    Object.assign(this, { link, events, id, state: 'new', early: [] });
  }

  to(state, reason) {
    if (this.state === 'ended') return;
    this.state = state;
    this.events.state(state, reason);
  }
  say(k, more = {}) { this.link.send({ k, call: this.id, ...more }); }

  ring() {
    this.outgoing = true;
    this.to('calling');
    this.say('ring', { from: this.link.me.id });
    this.timer = setTimeout(() => this.hangUp('No answer'), 45000);
  }
  incoming() {
    this.to('ringing');
    this.timer = setTimeout(() => this.end('Missed call'), 50000);
  }
  /** Every call has to connect or give up, so nobody is left looking at "Connecting…". */
  connecting() {
    clearTimeout(this.timer);
    this.to('connecting');
    this.timer = setTimeout(() => this.hangUp('The two devices couldn’t connect'), 30000);
  }
  /** The other device left before the call began. Once it's live, the call no longer needs the server. */
  lostThem() {
    if (this.state === 'calling') this.end('They’re not online any more');
    if (this.state === 'ringing') this.end('Missed call');
  }
  async answer() {
    this.connecting();
    if (await this.prepare()) this.say('accept');
  }

  async prepare() {
    try {
      this.media = await navigator.mediaDevices.getUserMedia({
        video: { width: { ideal: 1280 }, height: { ideal: 720 }, facingMode: 'user' },
        audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true },
      });
    } catch {
      this.hangUp('The camera and microphone aren’t allowed');
      return false;
    }
    const iceServers = await this.link.iceServers();
    if (this.state === 'ended') { this.stopMedia(); return false; }
    this.events.local(this.media);
    const peer = (this.peer = new RTCPeerConnection({ iceServers, bundlePolicy: 'max-bundle' }));
    this.media.getTracks().forEach((track) => peer.addTrack(track, this.media));
    // Both sides open the same channel, for games played during the call.
    const channel = (this.channel = peer.createDataChannel('play', { negotiated: true, id: 1 }));
    channel.onopen = channel.onclose = () => this.events.play(null);
    channel.onmessage = ({ data }) => this.events.play(JSON.parse(data));
    peer.ontrack = ({ streams }) => this.events.remote(streams[0]);
    peer.onicecandidate = ({ candidate }) => candidate && this.say('ice', { candidate: candidate.candidate, mid: candidate.sdpMid, line: candidate.sdpMLineIndex });
    peer.onconnectionstatechange = () => {
      const now = peer.connectionState;
      if (now === 'connected') this.connected();
      else if (now === 'failed' && this.state !== 'live') this.hangUp('The two devices couldn’t connect');
      else if (now === 'failed' || now === 'disconnected') this.dropped();
    };
    return true;
  }

  connected() {
    clearTimeout(this.timer); clearTimeout(this.lost); clearInterval(this.mending);
    this.lost = null;
    this.to('live');
    this.note();
    if (!this.watching) {
      this.quality = new Quality();
      this.apply();
      // The first few seconds always look slow, while the connection finds its speed.
      this.watching = setTimeout(() => { this.watching = setInterval(() => this.measure(), 2000); }, 6000);
    }
  }
  /** The network went away mid-call. Keep the call open and look for a new way through. */
  dropped() {
    if (this.lost) return;
    this.lost = setTimeout(() => this.hangUp('The connection dropped'), 30000);
    this.note();
    if (this.outgoing) this.mending = setInterval(() => this.mend(), 4000);
  }
  async mend() {
    await this.peer.setLocalDescription(await this.peer.createOffer({ iceRestart: true }));
    this.say('sdp', { type: 'offer', sdp: this.peer.localDescription.sdp });
  }
  note() { this.events.note(this.lost ? 'Reconnecting…' : this.quality?.weak ? 'Weak connection' : ''); }

  async measure() {
    if (this.lost || this.state !== 'live') return;
    let kbps = Infinity, loss = 0, struggling = false;
    (await this.peer.getStats()).forEach((s) => {
      if (s.type === 'candidate-pair' && s.nominated && s.availableOutgoingBitrate) kbps = s.availableOutgoingBitrate / 1000;
      if (s.type === 'remote-inbound-rtp' && s.kind === 'video') loss = s.fractionLost || 0;
      if (s.type === 'outbound-rtp' && s.kind === 'video') struggling = s.qualityLimitationReason === 'cpu';
    });
    if (this.quality.reading({ kbps, loss, struggling })) { this.apply(); this.note(); }
  }
  /** Sets the picture size, and lets sound go first when there isn't room for both. */
  async apply() {
    const step = STEPS[this.quality.step];
    for (const sender of this.peer.getSenders()) {
      const settings = sender.getParameters();
      if (!sender.track || !settings.encodings?.length) continue;
      const [encoding] = settings.encodings;
      if (sender.track.kind === 'video') {
        // Our steps choose the size, so when it's tight drop a few frames rather than blur the picture.
        settings.degradationPreference = 'maintain-resolution';
        Object.assign(encoding, { scaleResolutionDownBy: step.scale, maxFramerate: step.fps, maxBitrate: step.kbps * 1000 });
      } else Object.assign(encoding, { priority: 'high', networkPriority: 'high' });
      await sender.setParameters(settings).catch(() => {});
    }
  }

  get canPlay() { return this.channel?.readyState === 'open'; }
  play(message) { if (this.canPlay) this.channel.send(JSON.stringify(message)); }

  async receive(message) {
    if (message.call !== this.id || this.state === 'ended') return;
    if (message.k === 'accept' && this.outgoing && this.state === 'calling') {
      this.connecting();
      if (!(await this.prepare())) return;
      await this.peer.setLocalDescription(await this.peer.createOffer());
      this.say('sdp', { type: 'offer', sdp: this.peer.localDescription.sdp });
    } else if (message.k === 'sdp' && this.peer) {
      await this.peer.setRemoteDescription({ type: message.type, sdp: message.sdp });
      for (const ice of this.early.splice(0)) await this.addIce(ice);
      if (message.type === 'offer') {
        await this.peer.setLocalDescription(await this.peer.createAnswer());
        this.say('sdp', { type: 'answer', sdp: this.peer.localDescription.sdp });
      }
    } else if (message.k === 'ice') {
      if (this.peer?.remoteDescription) await this.addIce(message);
      else this.early.push(message);
    } else if (message.k === 'decline') this.end('They can’t talk right now');
    else if (message.k === 'busy') this.end('They’re on another call');
    else if (message.k === 'hangup') this.end(this.state === 'ringing' ? 'Missed call' : 'Call ended');
  }
  addIce({ candidate, mid, line }) {
    return this.peer.addIceCandidate({ candidate, sdpMid: mid, sdpMLineIndex: line }).catch(() => {});
  }

  decline() { this.say('decline'); this.end('Declined'); }
  hangUp(reason = 'Call ended') { this.say('hangup'); this.end(reason); }
  end(reason) {
    clearTimeout(this.timer); clearTimeout(this.lost); clearInterval(this.mending); clearInterval(this.watching);
    this.peer?.close();
    this.stopMedia();
    this.to('ended', reason);
  }
  stopMedia() { this.media?.getTracks().forEach((track) => track.stop()); }
}
