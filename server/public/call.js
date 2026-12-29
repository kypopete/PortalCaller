// One call. The caller rings, the other side accepts, and only then does the caller send an offer.
import { randomId } from './link.js';

export class Call {
  /** events: state('calling'|'ringing'|'connecting'|'live'|'ended', reason), local(stream), remote(stream) */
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
    const peer = (this.peer = new RTCPeerConnection({ iceServers }));
    this.media.getTracks().forEach((track) => peer.addTrack(track, this.media));
    peer.ontrack = ({ streams }) => this.events.remote(streams[0]);
    peer.onicecandidate = ({ candidate }) => candidate && this.say('ice', { candidate: candidate.candidate, mid: candidate.sdpMid, line: candidate.sdpMLineIndex });
    peer.onconnectionstatechange = () => {
      const now = peer.connectionState;
      if (now === 'connected') { clearTimeout(this.lost); clearTimeout(this.timer); this.to('live'); }
      if (now === 'disconnected') this.lost = setTimeout(() => this.hangUp('The connection dropped'), 15000);
      if (now === 'failed') this.hangUp('The two devices couldn’t connect');
    };
    return true;
  }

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
    clearTimeout(this.timer); clearTimeout(this.lost);
    this.peer?.close();
    this.stopMedia();
    this.to('ended', reason);
  }
  stopMedia() { this.media?.getTracks().forEach((track) => track.stop()); }
}
