Built with the help of AI. Tested on the AYN Thor only. Untested on other devices.
I'm still a rookie — this is my first time developing apps and building with AI. Please go easy on me.

# XVMU

XVMU — standalone VMU app: load a real VMU save image, play mini-games, and link with XD over Wi-Fi for Chao trading and battles.

XVMU is the second VMU for XD's Wi-Fi VMU link: run XVMU on a phone and XD on the AYN Thor, and the two VMUs link over Wi-Fi (TCP port 52100, NSD service `_xdvmulink._tcp`) the way two real VMUs plug into each other — Chao trading and battles included.

## Version

- This source snapshot is internal build **versionCode 4 / versionName "1.3"**.
- v4 changes: the Sleep pill is relabeled **Pause**, the A and B buttons are white like the D-pad (v3 had A red, B blue), and every button gives a short vibration tick on press (adds the `VIBRATE` permission).
- The public release is **1.0** — Xue posts releases himself on this repo's Releases page with the matching APK.
- The in-app update checker watches this repo's latest release.

## What's in here

- `app/src/main/java/com/xue/xvmu/` — the app (Java): LCD screen with XD's VMU screen effects (scale modes, LCD patterns, scaling filters), D-pad + A/B, Load/Save, Pause, the VMU Link screens, and the update checker.
- `app/src/main/cpp/vmu_link.cpp` / `vmu_link.h` — the Wi-Fi link transport, shared byte-for-byte with XD (the Fix 15 link-stability fix is in: a dead link stays down instead of flapping, and failed sessions clean up fully).
- `app/src/main/cpp/libevmu/` — the vendored libevmu VMU emulator with the EvmuSio serial-link engine (SIO1 IRQ vector $3B).
- `build.sh` — the build script (manual NDK/aapt2/javac/d8 pipeline, no Gradle; signing key is supplied locally at build time and is not in this repo).
- `XVMU_BUILD_NOTES.md` — full build notes, compatibility strategy, and verification results.
- `logs/` — build logs.

Package `com.xue.xvmu`, minSdk 28, arm64-v8a only. A VMU image must be a full 131,072-byte VMU save image.
