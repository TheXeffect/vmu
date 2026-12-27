Built with the help of AI. Tested on the AYN Thor only. Untested on other devices.
I'm still a rookie — this is my first time developing apps and building with AI. Please go easy on me.

# XVMU

XVMU — standalone VMU app: load a real VMU save image, play mini-games, and link with XD over Wi-Fi for Chao trading and battles.

XVMU is the second VMU for XD's Wi-Fi VMU link: run XVMU on a phone and XD on the AYN Thor, and the two VMUs link over Wi-Fi (TCP port 52100, NSD service `_xdvmulink._tcp`) the way two real VMUs plug into each other — Chao trading and battles included.

## Version

- **1.7** (versionCode 8) — 12/27/2026. What was added on top of the earlier builds:
  - The app is drawn as a real VMU in 12 colorways: 5 translucent shells with the circuit board, chips and battery pack showing through, 6 solid colors, and a White RGB edition. Retroid-style D-pad, a flickering green activity LED, and a battery-level strip (green / yellow / red) on the rim beside the screen. The LCD picture itself is untouched.
  - NEW: a home-screen widget — the same VMU in the same colorway, showing the game name, battery level and the VMU's current screen. Tap it to open the app.
  - VMU Screen and VMU Link are slide-out menus (dark rows on pure black): Screen slides in from the side, Link slides up from the bottom, and neither ever covers the VMU screen. The body-color picker lives in the Screen menu.
  - Builds now run on GitHub Actions (`.github/workflows/build.yml` + `ci-build.sh`) and the signed APK lands as a workflow artifact.
- **1.6** (versionCode 7) — VMU Screen gained four LCD shaders (Grid, Dots, Shadow Mask, Aperture Grille), a pattern-strength slider, a color-correction toggle, ghosting with a strength slider, and three scaling filters. (That build was published from a local source snapshot; this repo's source catches up at 1.7.)
- **1.4** (versionCode 5) — the VMU theme build: the whole app becomes a real VMU — grey-white rounded body, LCD window at the top, D-pad + A/B in the real VMU positions, and all menu buttons (Load VMU, Save, VMU Link, VMU Screen, plus the Pause pill) in theme. Also fixed: the manual-IP field in the VMU Link screen no longer eats the dots while typing an address (it used phone-number input). See `THEME.md` for the theme build/test notes.
- v4 changes: the Sleep pill is relabeled **Pause**, the A and B buttons are white like the D-pad (v3 had A red, B blue), and every button gives a short vibration tick on press (adds the `VIBRATE` permission).
- Xue posts releases himself on this repo's Releases page with the matching APK.
- The in-app update checker watches this repo's latest release.

## What's in here

- `app/src/main/java/com/xue/xvmu/` — the app (Java): LCD screen with XD's VMU screen effects (scale modes, LCD patterns, scaling filters), D-pad + A/B, Load/Save, Pause, the VMU Link screens, and the update checker.
- `app/src/main/cpp/vmu_link.cpp` / `vmu_link.h` — the Wi-Fi link transport, shared byte-for-byte with XD (the Fix 15 link-stability fix is in: a dead link stays down instead of flapping, and failed sessions clean up fully).
- `app/src/main/cpp/libevmu/` — the vendored libevmu VMU emulator with the EvmuSio serial-link engine (SIO1 IRQ vector $3B).
- `build.sh` — the local build script (manual NDK/aapt2/javac/d8 pipeline, no Gradle; signing key is supplied locally at build time and is not in this repo).
- `ci-build.sh` + `.github/workflows/build.yml` — the GitHub Actions build: the same pipeline on an Ubuntu runner; the signing keystore comes from repo secrets, never from the repo itself.
- `XVMU_BUILD_NOTES.md` — full build notes, compatibility strategy, and verification results.
- `logs/` — build logs.

Package `com.xue.xvmu`, minSdk 28, arm64-v8a only. A VMU image must be a full 131,072-byte VMU save image.
