"""Runs the real server and two browsers with pretend cameras, and makes real calls between them.

    npm install && python3 test/call_test.py     (needs: pip install playwright)
"""
import json, subprocess, sys, time, urllib.error, urllib.request
from pathlib import Path
from playwright.sync_api import sync_playwright, expect

HERE = Path(__file__).resolve().parent
BASE = "http://localhost:8791"
SHOTS = Path(sys.argv[1]) if len(sys.argv) > 1 else None


def api(path, method="GET", body=None):
    request = urllib.request.Request(f"{BASE}/api/{path}", method=method, data=json.dumps(body).encode() if body else None)
    try:
        with urllib.request.urlopen(request) as r:
            return r.status, json.load(r)
    except urllib.error.HTTPError as e:
        return e.code, json.load(e)


def main():
    server = subprocess.Popen(["npx", "wrangler", "dev", "--port", "8791", "--persist-to", f"/tmp/portcall-{time.time()}"],
                              cwd=HERE.parent, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, start_new_session=True)
    try:
        for _ in range(60):
            try:
                urllib.request.urlopen(BASE); break
            except OSError:
                time.sleep(1)
        with sync_playwright() as p:
            browser = p.chromium.launch(args=["--use-fake-device-for-media-stream", "--use-fake-ui-for-media-stream"])

            def person(name):
                page = browser.new_context(viewport={"width": 412, "height": 860}).new_page()
                page.on("pageerror", lambda e: print(f"{name} page error:", e))
                return page

            def shot(page, name):
                if SHOTS:
                    page.screenshot(path=SHOTS / f"{name}.png")

            pete, mum = person("Pete"), person("Mum")
            pete.goto(BASE)
            pete.get_by_label("Your name").fill("Pete")
            pete.get_by_role("button", name="Carry on").click()
            pete.get_by_role("button", name="Invite someone").click()
            code = pete.locator(".code").inner_text()
            assert f"%2Fj%2F{code}" in pete.get_by_role("link", name="Share on WhatsApp").get_attribute("href")
            shot(pete, "invite")

            # WhatsApp's preview opens the link first. That mustn't use it up.
            urllib.request.urlopen(f"{BASE}/j/{code}").read()
            mum.goto(f"{BASE}/j/{code}")
            expect(mum.get_by_role("heading", name="Pete wants to video call you")).to_be_visible()
            shot(mum, "invited")
            mum.get_by_role("button", name="Use this phone").click()
            mum.get_by_label("Your name").fill("Mum")
            mum.get_by_role("button", name="Carry on").click()
            expect(mum.get_by_text("Ready to talk")).to_be_visible()
            expect(pete.get_by_text("Mum")).to_be_visible()
            shot(pete, "contacts")
            assert api(f"invite/{code}/claim", "POST")[0] == 404, "a code must only work once"
            print("ok  linked with a one-time code")

            def playing(page):
                for _ in range(100):  # Polled from outside, because the page's own rules forbid eval.
                    if page.evaluate("(({ videoWidth, currentTime }) => videoWidth > 0 && currentTime > 0.5)(document.getElementById('remote'))"):
                        return
                    page.wait_for_timeout(200)
                raise AssertionError("no video arrived: " + page.locator("#state").inner_text())

            pete.get_by_role("button", name="Call", exact=True).click()
            expect(mum.get_by_role("button", name="Answer")).to_be_visible()
            shot(mum, "ringing")
            mum.get_by_role("button", name="Answer").click()
            playing(pete); playing(mum)
            shot(pete, "live")
            print("ok  video and sound both ways")
            # Pair Up: Pete rang, so his side keeps the score. Mum starts the game.
            mum.get_by_role("button", name="Play").click()
            def frame(page):
                for _ in range(50):
                    for f in page.frames:
                        if "pair-up" in f.url and f.evaluate("Boolean(window.pairUp && pairUp.table())"):
                            return f
                    page.wait_for_timeout(100)
                raise AssertionError("the game didn't start")
            his, hers = frame(pete), frame(mum)
            table = lambda f: f.evaluate("pairUp.table()")
            assert table(his)["kinds"] == table(hers)["kinds"], "both should see the same cards"
            kinds = table(his)["kinds"]
            wrong = next(i for i, k in enumerate(kinds) if k != kinds[0])
            his.locator(".card").nth(0).click()
            his.locator(".card").nth(kinds.index(kinds[0], 1)).click()  # One each: this second card mustn't turn.
            mum.wait_for_timeout(300)
            assert table(hers)["picks"] == [0, None], table(hers)
            shot(mum, "game")
            hers.locator(".card").nth(wrong).click()
            expect(his.locator("#say")).to_have_text("Not this time")
            expect(his.locator("#say")).to_have_text("Turn over one card each")
            for kind in set(kinds):
                a = kinds.index(kind); b = kinds.index(kind, a + 1)
                his.locator(".card").nth(a).click(); hers.locator(".card").nth(b).click()
                expect(hers.locator(".card.found")).to_have_count(2 * (list(set(kinds)).index(kind) + 1))
            expect(hers.locator("#say")).to_have_text("You found them all!")
            shot(pete, "game-won")
            expect(hers.locator(".card")).to_have_count(8, timeout=8000)
            mum.set_viewport_size({"width": 860, "height": 412}); mum.wait_for_timeout(300); shot(mum, "game-wide")
            mum.set_viewport_size({"width": 412, "height": 860})
            pete.get_by_role("button", name="Stop game").click()
            expect(mum.locator("#game")).to_be_hidden()
            print("ok  playing Pair Up together")

            mum.get_by_role("button", name="End").click()
            expect(pete.locator("#state")).to_have_text("Call ended")
            expect(pete.locator("#call")).to_be_hidden()

            mum.get_by_role("button", name="Call", exact=True).click()
            pete.get_by_role("button", name="Decline").click()
            expect(mum.locator("#state")).to_have_text("They can’t talk right now")
            expect(mum.locator("#call")).to_be_hidden()
            print("ok  declining")

            # Both press Call at the same moment: one call should come out of it.
            # The gap decides whether the rings cross, or one arrives just before the other press.
            for gap in (0, 5, 40, 150):
                at = time.time() * 1000 + 700
                for page, when in ((pete, at), (mum, at + gap)):
                    page.evaluate("(when) => { setTimeout(() => document.querySelector('.contact .go').click(), when - Date.now()); }", when)
                playing(pete); playing(mum)
                pete.get_by_role("button", name="End").click()
                expect(mum.locator("#call")).to_be_hidden(); expect(pete.locator("#call")).to_be_hidden()
            print("ok  both calling at once")

            # The caller vanishes without a word: ringing has to stop, not go on for a dead call.
            pete.get_by_role("button", name="Call", exact=True).click()
            expect(mum.get_by_role("button", name="Answer")).to_be_visible()
            pete.evaluate("WebSocket.prototype.send = () => {}")
            pete.reload()
            expect(mum.locator("#state")).to_have_text("Missed call")
            expect(mum.locator("#call")).to_be_hidden()
            print("ok  ringing stops when the caller disappears")

            # The caller stays online but never finishes connecting: the call has to give up by itself.
            mum.clock.install()
            mum.reload()
            expect(mum.get_by_text("Ready to talk")).to_be_visible()
            pete.get_by_role("button", name="Call", exact=True).click()
            expect(mum.get_by_role("button", name="Answer")).to_be_visible()
            pete.evaluate("WebSocket.prototype.send = () => {}")
            mum.get_by_role("button", name="Answer").click()
            expect(mum.locator("#state")).to_have_text("Connecting…")
            mum.wait_for_timeout(1000)
            mum.clock.run_for(31000)
            expect(mum.locator("#state")).to_have_text("The two devices couldn’t connect")
            mum.clock.run_for(3000)
            pete.reload()
            print("ok  a call that can't connect gives up")

            mum.reload()
            expect(mum.get_by_text("Ready to talk")).to_be_visible()
            expect(pete.get_by_text("Ready to talk")).to_be_visible()
            print("ok  still linked after a restart")

            # Someone who learns the room's address still can't get in.
            refused = pete.evaluate("""async () => {
                const { roomFor } = await import('/link.js');
                const room = await roomFor(JSON.parse(localStorage.portcall).contacts[0].key);
                return new Promise((done) => { const s = new WebSocket(`ws://${location.host}/api/pair/${room}?m=intruder-intruder`); s.onopen = () => done(false); s.onerror = () => done(true); });
            }""")
            assert refused, "a third device got in"
            print("ok  a third device is refused")

            pete.on("dialog", lambda d: d.accept())
            pete.get_by_role("button", name="Remove").click()
            expect(mum.get_by_role("heading", name="Link up with someone")).to_be_visible()
            print("ok  removing a contact removes it on both sides")
            browser.close()

        codes = [api("invite/AAAAA" + letter)[0] for letter in "ABCDEFGHJKLMNPQRSTUVWXYZ"]
        assert codes[0] == 404 and codes[-1] == 429, codes
        print("ok  guessing codes gets blocked")
    finally:
        import os, signal
        os.killpg(server.pid, signal.SIGTERM)
        if sys.exc_info()[0]:
            print(server.stdout.read()[-3000:])


if __name__ == "__main__":
    main()
