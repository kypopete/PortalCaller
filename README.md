# Portal Caller

Turn a Meta Portal into a device you own again: a home-screen **hub** that installs and updates
your own apps and games over Wi-Fi, a calling app (**PortCall**, in progress), and a growing shelf
of games — all driven by the Portal TV remote, with no root and no changes to Meta's system software.

Meta discontinued the Portal and switched off most of its features, but the hardware is ordinary
Android 9/10 and Meta left a developer door open (`Settings > Debug > ADB Enabled`). This project
walks through that door.

## What's here

| Part | What it is |
| --- | --- |
| **Portal Hub** (`hub/`) | The one app you install from a PC. It reads an app list from this repo's releases and installs or updates everything else. Games are web pages that need no install; apps are checked and handed to Android. |
| **Games** (`games/`) | Web games, one folder each. `games/star-catcher` is the first: steer a boat, catch stars, light up a constellation. |
| **PC setup wizard** (`setup/`) | A double-click Windows wizard that installs Portal Hub onto a Portal over USB and sets up its permissions. |
| **Release tooling** (`tools/`, `.github/`) | Builds and signs the apps, packs the app list, and publishes a release that Portals pick up. |

PortCall, the video calling app, is the next part to be added. The plan is WebRTC with the camera and
a single microphone, software echo cancellation, and permanent pairing shared once over WhatsApp.

## First-time setup

You need a GitHub account (this repo), a Windows PC, and a USB-C cable that carries data.

1. **Make the signing key.** In `setup/`, run **`Make signing key.cmd`**. It creates one key, saves it
   to your Documents, and walks you through adding two secrets to this repo. Android only accepts
   updates signed with the same key, so back this key up and never commit it.
2. **Let the robot build it.** Once the secrets are set, GitHub builds Portal Hub and publishes the
   first release. Watch it on the repo's **Actions** tab.
3. **Set up your Portal.** On the Portal, turn on `Settings > Debug > ADB Enabled`. Then, in `setup/`,
   run **`Set up Portal.cmd`** and follow it. It installs Portal Hub and opens it.

After that, adding a game or an app is just a push to `main`: the robot rebuilds, and every Portal
picks up the change the next time the hub is opened.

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
Licence (`hub/FONT-LICENSE.txt`).
