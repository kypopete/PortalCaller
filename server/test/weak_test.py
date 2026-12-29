"""Makes a real call through a pretend bad network: slow, then normal, then cut off, then back.

    python3 test/weak_test.py
"""
import asyncio, os, signal, subprocess, time, urllib.request
from pathlib import Path
from playwright.async_api import async_playwright, expect

BASE = "http://localhost:8792"

# Sends the call through Network below, by swapping the other side's address for the relay's.
REROUTE = """(() => {
  const Real = RTCPeerConnection;
  window.RTCPeerConnection = class extends Real {
    constructor(...given) { super(...given); window.pc = this; }
    async setRemoteDescription(d) {
      return super.setRemoteDescription({ type: d.type, sdp: d.sdp.replace(/a=candidate.*\\r\\n/g, '') });
    }
    async addIceCandidate(c) {
      const part = c.candidate.split(' ');
      if (part[2]?.toLowerCase() !== 'udp' || part[7] !== 'host' || part[4].includes(':')) return;
      const port = await relay(part[4], Number(part[5]));
      if (!port) return;
      part[5] = port;
      return super.addIceCandidate({ ...c, candidate: part.join(' ') });
    }
  };
})()"""
STATS = """async () => {
  const seen = { note: document.getElementById('note').textContent, scale: pc.getSenders().find((s) => s.track?.kind === 'video').getParameters().encodings[0].scaleResolutionDownBy };
  (await pc.getStats()).forEach((s) => {
    if (s.type === 'candidate-pair' && s.nominated) seen.kbps = Math.round(s.availableOutgoingBitrate / 1000);
    if (s.type === 'outbound-rtp' && s.kind === 'video') { seen.height = s.frameHeight; seen.fps = s.framesPerSecond; }
    if (s.type === 'inbound-rtp' && s.kind === 'audio') seen.sound = s.packetsReceived;
  });
  return seen;
}"""


class Side(asyncio.DatagramProtocol):
    """One device as the other sees it. What arrives here is passed on to that device, at the network's speed."""

    def __init__(self, network):
        self.network, self.target, self.other, self.free_at = network, None, None, 0

    def connection_made(self, transport):
        self.transport = transport

    def datagram_received(self, data, _):
        if self.network.cut or not self.target:
            return
        loop = asyncio.get_running_loop()
        now = loop.time()
        start = max(now, self.free_at)
        if start - now > 0.4:  # The queue is full, so it's lost, as on a real router.
            return
        self.free_at = start + len(data) * 8 / (self.network.kbps * 1000)
        loop.call_at(self.free_at + 0.02, lambda: self.other.transport.sendto(data, self.target))


class Network:
    def __init__(self):
        self.kbps, self.cut = 20000, False

    async def start(self):
        loop = asyncio.get_running_loop()
        self.sides = [(await loop.create_datagram_endpoint(lambda: Side(self), local_addr=("0.0.0.0", 0)))[1] for _ in "ab"]
        self.sides[0].other, self.sides[1].other = self.sides[1], self.sides[0]

    def relay_to(self, side):
        def relay(address, port):
            if side.target and side.target[1] == port:
                return None
            side.target = (address, port)
            return side.transport.get_extra_info("sockname")[1]
        return relay


async def main():
    server = subprocess.Popen(["npx", "wrangler", "dev", "--port", "8792", "--inspector-port", "9239", "--persist-to", f"/tmp/portcall-{time.time()}"],
                              cwd=Path(__file__).resolve().parent.parent, stdout=subprocess.DEVNULL, stderr=subprocess.STDOUT, start_new_session=True)
    try:
        for _ in range(60):
            try:
                urllib.request.urlopen(BASE); break
            except OSError:
                time.sleep(1)
        network = Network()
        await network.start()
        async with async_playwright() as p:
            browser = await p.chromium.launch(args=["--use-fake-device-for-media-stream", "--use-fake-ui-for-media-stream", "--disable-features=WebRtcHideLocalIpsWithMdns"])
            pages = []
            for name, other in (("Pete", network.sides[1]), ("Mum", network.sides[0])):
                page = await (await browser.new_context()).new_page()
                await page.expose_function("relay", network.relay_to(other))
                await page.add_init_script(REROUTE)
                await page.goto(BASE)
                await page.get_by_label("Your name").fill(name)
                await page.get_by_role("button", name="Carry on").click()
                pages.append(page)
            pete, mum = pages
            await pete.get_by_role("button", name="Invite someone").click()
            code = await pete.locator(".code").inner_text()
            await mum.goto(f"{BASE}/j/{code}")
            await mum.get_by_role("button", name="Use this phone").click()
            await pete.get_by_role("button", name="Call", exact=True).click()
            await mum.get_by_role("button", name="Answer").click()
            await expect(pete.locator("#call")).to_have_class("live", timeout=20000)

            async def until(what, seconds, check):
                began, seen = time.time(), {}
                while time.time() - began < seconds:
                    seen = await pete.evaluate(STATS)
                    if os.environ.get("SHOW"):
                        print("  ", round(time.time() - began), seen)
                    if check(seen):
                        print(f"ok  {what}, after {time.time() - began:.0f}s: {seen}")
                        return seen
                    await asyncio.sleep(1)
                raise AssertionError(f"{what}: {seen}")

            await until("full size on a good network", 60, lambda s: s["scale"] == 1 and s.get("height") == 720)
            network.kbps = 330
            await until("a smaller picture on a slow one", 30, lambda s: s["scale"] >= 2 and s["note"] == "Weak connection")
            before = await until("still moving", 20, lambda s: s.get("fps", 0) >= 8 and s.get("height", 0) >= 240)
            await asyncio.sleep(5)
            after = await pete.evaluate(STATS)
            assert after["sound"] - before["sound"] > 180, f"sound broke up: {before} {after}"  # 50 a second is perfect
            print("ok  sound keeps going")
            network.kbps = 20000
            await until("grows back", 90, lambda s: s["scale"] == 1 and s.get("height") == 720)
            network.cut = True
            await until("notices it's cut off", 20, lambda s: s["note"] == "Reconnecting…")
            await asyncio.sleep(4)
            network.cut = False
            heard = (await pete.evaluate(STATS))["sound"]
            await until("carries on by itself", 25, lambda s: s["note"] != "Reconnecting…" and s["sound"] > heard + 50)
            await expect(mum.locator("#call")).to_have_class("live")
            await browser.close()
    finally:
        os.killpg(server.pid, signal.SIGTERM)


asyncio.run(main())
