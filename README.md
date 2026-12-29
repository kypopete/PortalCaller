# Portal Caller

Turn a Meta Portal into a device you own again: a home-screen **hub** that installs and updates
your own apps and games over Wi-Fi, a video calling app (**PortCall**), and a growing shelf
of games — all driven by the Portal TV remote, with no root and no changes to Meta's system software.

Meta discontinued the Portal and switched off most of its features, but the hardware is ordinary
Android 9/10 and Meta left a developer door open (`Settings > Debug > ADB Enabled`). This project
walks through that door.

## What's here

| Part | What it is |
| --- | --- |
| **Portal Hub** (`hub/`) | The one app you install from a PC. It reads an app list from this repo's releases and installs or updates everything else. Games are web pages that need no install; apps are checked and handed to Android. |
| **PortCall** (`portcall/`) | Video calls between Portals, or between a Portal and a phone. Link up once over WhatsApp, then just press Call. |
| **PortCall server** (`server/`) | A small Cloudflare Worker that introduces the two devices. It also serves the page that opens from an invite, which can make calls from a phone with no app. |
| **Games** (`games/`) | Web games, one folder each. `games/star-catcher` is the first: steer a boat, catch stars, light up a constellation. |
| **PC setup wizard** (`setup/`) | A double-click Windows wizard that installs Portal Hub onto a Portal over USB and sets up its permissions. |
| **Release tooling** (`tools/`, `.github/`) | Builds and signs the apps, packs the app list, and publishes a release that Portals pick up. |

**Not yet tried on a real Portal.** The apps build, pass their tests and draw their screens correctly on a
PC, and real calls work between two web browsers. The Portal's own camera, microphone, remote and
install prompt still need testing on the device.

## First-time setup

You need a GitHub account (this repo), a Windows PC, and a USB-C cable that carries data.

1. **Make the signing key.** In `setup/`, run **`Make signing key.cmd`**. It creates one key, saves it
   to your Documents, and walks you through adding two secrets to this repo. Android only accepts
   updates signed with the same key, so back this key up and never commit it.
2. **Let GitHub build it.** On the **Actions** tab, open the newest run and choose **Re-run all jobs**.
   It builds the apps and publishes the first release.
3. **Set up your Portal.** On the Portal, turn on `Settings > Debug > ADB Enabled`. Then, in `setup/`,
   run **`Set up Portal.cmd`** and follow it. It installs Portal Hub and opens it.

## Set up calling

1. Put the server on your own Cloudflare account. The free plan is enough:

   [![Deploy to Cloudflare](https://deploy.workers.cloudflare.com/button)](https://deploy.workers.cloudflare.com/?url=https://github.com/kypopete/PortalCaller/tree/main/server)

   The button makes its own copy of the server's code. To update it later, run `npm install` and then
   `npx wrangler deploy` in the `server/` folder.
2. Copy the address it gives you, like `https://portcall.your-name.workers.dev`, into
   `portcall/server.properties` and push to `main`. PortCall then appears in Portal Hub.
3. Optional, for homes whose networks block direct calls: create a TURN key in the Cloudflare dashboard
   under Realtime, then add `TURN_KEY_ID` and `TURN_KEY_API_TOKEN` to the Worker as secrets.

To link up, choose **Invite** in PortCall and scan the code with your phone. WhatsApp opens with the
invite written for you. The other person opens it, then shows it to their Portal's camera or types the
code. You're then on each other's home screen for good.

During a call, press **Play a game** for Pair Up: each of you turns over one card, and the two have to match.
It works between Portals, and between a Portal and a phone. Press Back to stop playing; the call carries on.

On weak Wi-Fi, PortCall shrinks the picture to keep it clear and puts sound first. If the connection drops, it
tries to rejoin for 30 seconds before ending the call.

If callers echo or cut out, try the other **Echo removal** choice in PortCall's Settings.

## Privacy

Video and sound go straight between the two devices and are encrypted. If a relay is used, it can't see
the call. The server passes on sealed notes to start each call, and stores only which two devices belong
to each link. An unused invite, including its key, is kept until it's used or a day old. A used code never
works again, and a third device can't join a link.

## Updating

Adding a game is just a push to `main`: GitHub rebuilds it, and every Portal
picks up the change within a day, or the next time the hub is opened. Changes to an app get a new version
number by themselves. Android asks for one confirmation on the Portal.

Portals fetch updates straight from GitHub, with no PC involved. PortCall also checks for itself and shows
**Update ready** on its home screen; Portal Hub does the installing, then reopens PortCall.

## Adding a game

1. Make a folder under `games/`, for example `games/space-maze/`.
2. Put an `index.html` in it, plus whatever JavaScript, images and sound it needs. It runs offline,
   so keep everything inside the folder — no loading from the internet.
3. Add a `game.json`: `{ "title": "...", "tagline": "...", "colour": "#RRGGBB" }`. An optional
   `art.png` (16:9) becomes its tile.
4. Handle the remote: arrow keys to move, Enter for OK, Space for the second button. Back always exits.
5. Push to `main`.

## What it won't do

- **No root, no custom OS.** The bootloader stays locked and Meta's software is left in place. The
  one optional exception is turning off a Meta colour overlay that hides Android's install button on
  some models; the wizard asks first and tells you how to undo it.
- **Meta's own calling keeps working** as a backup, because nothing Meta installed is removed.
- **Aurora Store** (an unofficial way into Google Play) is an *optional* wizard step, off by default.
  It isn't made by Google and goes against Google Play's terms, so it's your call.

## Licence

Code under the MIT licence (`LICENSE`). The Bricolage Grotesque font is under the SIL Open Font
Licence (`common/FONT-LICENSE.txt`). The QR code maker in `server/public` is by Kazuhiko Arase, under the MIT licence.
