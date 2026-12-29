#!/usr/bin/env python3
"""Draws the launcher icon and TV banner of each app, and Star Catcher's tile. Needs: pip install playwright."""
import asyncio
from pathlib import Path
from playwright.async_api import async_playwright

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "hub/src/main/res"
FONT = (ROOT / "common/src/main/res/font/bricolage_bold.ttf")
# Portal Hub's mark: a doorway standing open, with light spilling out.
MARK = """<svg viewBox="0 0 100 100" width="{s}" height="{s}">
<path d="M22 88V44a28 28 0 0 1 56 0v44z" fill="#FFC857"/>
<path d="M22 88V44a28 28 0 0 1 28-28v72z" fill="#FF7A59"/>
<path d="M34 88V46a16 16 0 0 1 16-16v58z" fill="#120F1E" opacity=".25"/>
<circle cx="43" cy="60" r="3.4" fill="#FBF6EC"/></svg>"""


async def main():
    async with async_playwright() as p:
        browser = await p.chromium.launch()

        async def shot(html, w, h, path, scale=1):
            page = await browser.new_page(viewport={"width": w, "height": h}, device_scale_factor=scale)
            await page.set_content(html)
            await page.wait_for_timeout(200)
            await page.screenshot(path=path, omit_background=True)
            await page.close()

        import base64
        font = base64.b64encode(FONT.read_bytes()).decode()
        css = f"<style>@font-face{{font-family:B;src:url(data:font/ttf;base64,{font})}}body{{margin:0;display:flex;align-items:center;justify-content:center;height:100vh}}</style>"
        await shot(css + f"<div style='width:176px;height:176px;border-radius:44px;background:#2B2147;display:flex;align-items:center;justify-content:center'>{MARK.format(s=132)}</div>", 192, 192, RES / "mipmap-xxxhdpi/ic_launcher.png")
        await shot(css + f"<div style='width:320px;height:180px;background:radial-gradient(circle at 85% 0,#6C5CE7,#2B2147 55%,#120F1E);display:flex;align-items:center;justify-content:center;gap:10px;color:#FBF6EC;font:36px/1 B'>{MARK.format(s=84)}<span>Portal<br>Hub</span></div>", 320, 180, RES / "drawable-xhdpi/banner.png", 1)

        call = ROOT / "portcall/src/main/res"
        ring = (ROOT / "server/public/icon.svg").read_text()
        await shot(css + f"<div style='width:176px;height:176px'>{ring}</div>", 192, 192, call / "mipmap-xxxhdpi/ic_launcher.png")
        sea = "radial-gradient(circle at 85% 0,#C4476B,#4a1f45 55%,#120F1E)"
        await shot(css + f"<div style='width:320px;height:180px;background:{sea};display:flex;align-items:center;justify-content:center;gap:16px;color:#FBF6EC;font:40px/1 B'><div style='width:84px'>{ring}</div>PortCall</div>", 320, 180, call / "drawable-xhdpi/banner.png")
        await shot(css + f"<div style='width:640px;height:360px;background:{sea};display:flex;align-items:center;justify-content:center'><div style='width:210px;margin-right:-34px'>{ring}</div><div style='width:210px;transform:scaleX(-1)'>{ring}</div></div>", 640, 360, ROOT / "portcall/art.png")

        page = await browser.new_page(viewport={"width": 640, "height": 360})
        await page.goto((ROOT / "games/star-catcher/index.html").as_uri())
        for _ in range(200):  # Play for a little, so the picture shows a constellation being drawn.
            state = await page.evaluate("starCatcher.state()")
            if state["caught"] >= 6:
                break
            near = max(state["stars"], key=lambda s: s["y"], default=None)
            for key, down in (("ArrowLeft", bool(near and near["x"] < state["x"] - 30)), ("ArrowRight", bool(near and near["x"] > state["x"] + 30))):
                await (page.keyboard.down(key) if down else page.keyboard.up(key))
            await page.wait_for_timeout(100)
        await page.screenshot(path=ROOT / "games/star-catcher/art.png")
        print("caught", (await page.evaluate("starCatcher.state()"))["caught"])
        await browser.close()

asyncio.run(main())
