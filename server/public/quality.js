// Picks a picture size the connection can carry well: a sharp small picture beats a blocky big one.
// The same rules as portcall's Quality.kt.
export const STEPS = [
  { scale: 1, fps: 30, kbps: 2200, up: 1200, down: 900 }, // 720p
  { scale: 4 / 3, fps: 25, kbps: 1000, up: 600, down: 450 }, // 540p
  { scale: 2, fps: 20, kbps: 450, up: 250, down: 180 }, // 360p
  { scale: 3, fps: 15, kbps: 200, up: 0, down: 0 }, // 240p
];

export class Quality {
  step = 0;
  best = 0; // The largest picture this device can keep up with
  good = 0;
  bad = 0;

  /** Give it a reading every 2 seconds. True if the step changed. */
  reading({ kbps, loss, struggling }) {
    const now = STEPS[this.step];
    const poor = kbps < now.down || loss > 0.1 || struggling;
    const roomy = this.step > this.best && kbps >= STEPS[this.step - 1].up && loss < 0.03;
    this.bad = poor ? this.bad + 1 : 0;
    this.good = roomy && !poor ? this.good + 1 : 0;
    // Quick to protect the call, slow to risk it again.
    if (this.bad >= 2 && this.step < STEPS.length - 1) {
      // Go straight to a size that fits, rather than one at a time.
      do this.step += 1; while (!struggling && kbps < STEPS[this.step].down);
      if (struggling) this.best = this.step;
    } else if (this.good >= 4) this.step -= 1;
    else return false;
    this.good = this.bad = 0;
    return true;
  }
  get weak() { return this.step >= 2; }
}
