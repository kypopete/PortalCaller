# Notes for Claude Code

Portal Caller repurposes discontinued Meta Portal devices (the target is a **Portal TV**, codename
`ripley`, Android 9 / API 28). Everything is sideloaded over ADB. No root, no custom ROM, and none of
Meta's own packages are removed, so Meta's Messenger and WhatsApp calling stay as a backup.

## Layout

- `hub/` — Portal Hub, the installer app (Kotlin, no AndroidX, no Google Play Services). Plain Android
  views built in code, not XML layouts. `minSdk 28`, `targetSdk 29`.
- `portcall/` — PortCall, the calling app. `Link.kt` (sealed notes to the server), `Call.kt` (WebRTC), and one
  file per screen. `PortCallApp` holds the links and the current call.
- `common/` — the app list (`Catalog.kt`), and shared colours, fonts and sizes. Sizes are 1/960 of the screen width.
- `server/` — Cloudflare Worker and the phone web page. `public/link.js` and `public/call.js` are the same
  protocol as `Link.kt` and `Call.kt`: change both sides together.
- `server/public/together/<id>/` — games played during a call, used by the web page and bundled into PortCall.
  The device that rang is the host and keeps the score. `together.js` explains what a game is given.
- `server/public/quality.js` and `Quality.kt` are the same rules: change both.
- `games/<id>/` — a web game per folder: `index.html` + assets + `game.json`. Runs offline inside the
  hub's WebView, served from a fake host so each game keeps its own storage.
- `setup/` — Windows PowerShell wizard (`.cmd` launchers call `.ps1`). Windows PowerShell 5.1, ASCII only.
- `tools/build_catalog.py` — packs games and apps into `dist/` with `catalog.json`.
- `.github/workflows/release.yml` — builds, tests, signs, and releases on push to `main`.

## Hard rules

- **No Google Play Services, Firebase, or AndroidX.** The Portal has none. Keep the dependency tree tiny.
  PortCall adds only WebRTC, OkHttp and ZXing.
- **Everything works from the remote.** D-pad focus with a visible ring; nothing that needs touch only.
  Manifest needs both `LAUNCHER` and `LEANBACK_LAUNCHER`, plus a `banner` drawable, or the app won't
  appear on the Portal TV home screen.
- **Downloads are verified.** The hub only fetches from this repo's releases and checks every SHA-256.
  APKs must be signed with the same key as the hub. Don't loosen `Catalog.TRUSTED_BASE` or the checks.
- **Signing key is sacred.** One key signs every release; losing it means reinstalling everything on
  every Portal. It lives in GitHub secrets (`SIGNING_KEY`, `SIGNING_PASSWORD`), never in the repo.

## Versions

Version numbers count the commits that touched each app (see its `build.gradle.kts`). Never rewrite or squash
`main`: a lower number would stop Portals updating.

## Building and testing

- `./gradlew assembleDebug` — build both APKs.
- `cd server && npm install && python3 test/call_test.py` — real calls between two browsers (needs Playwright).
  `test/weak_test.py` does the same through a slow network that then cuts out; `SHOW=1` prints the picture size.
- `./gradlew testDebugUnitTest lintDebug` — unit tests (Robolectric) and lint. Pictures of every screen land in
  `*/build/screens/`; look at them after changing a layout. `CatalogTest` covers the catalogue
  and download-safety logic; `ScreenTest` drives the real screens with remote key events.
- Install to a connected Portal: `adb install -r hub/build/outputs/apk/debug/hub-debug.apk`
- Fill in device facts from Phase 0 (below) once a real Portal TV has been probed.

## Device facts (fill in from a real Portal TV)

- Camera sizes open to apps (reviews say 720p video; the sensor is 12.5 MP). PortCall films at 720p.
- Android API level (expected 28), CPU ABI, screen size and density, WebView engine + version,
  remote key codes, three.js frame rate at 1080p, mic behaviour at sofa distance. Portal Hub's
  **Device check** screen reports most of these.

## Known constraints

- No Google push, so an always-on app (PortCall) must keep its own connection and stay running.
- Meta's docs say sideloaded apps get a single mic, not the far-field array. The Hey Muse app reports using the
  Portal's own beamforming without root. PortCall's Echo removal setting switches between the Portal's processing
  and WebRTC's; neither has been compared on a real Portal TV yet.
- Android asks the user to confirm each APK install/update. On some models a Meta overlay hides the
  Install button; the wizard offers to disable `com.facebook.aloha.rro.niu.android`.
