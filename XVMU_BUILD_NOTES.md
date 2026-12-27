# XVMU — standalone VMU app (build notes, 2026-12-25)

**Deliverable:** `~/workspace/your_files/XVMU.apk` — 639,706 B,
sha256 `6841919829a4f678d45cd9c209827e33efcc0cbf00fc547b891c0b2f69970322`,
package `com.xue.xvmu`, versionCode 1, versionName `1.0`,
minSdk 28, targetSdk 36, arm64-v8a only, local-signing
(cert SHA-256 `68f5c96e8dde4b49f00017dc4ad46d4a7841d251da1963e594a1d7255fd64e76`).
Project tree: `~/workspace/xvmu/` (rebuild: `~/workspace/xvmu/build.sh`,
log `~/workspace/xvmu/logs/build.log`). Nothing published or pushed.

## Why this exists
Xue has one Thor, so XD vc27's two-device Wi-Fi VMU link had no
second device. XVMU is a standalone VMU that runs on his Galaxy
S25 Ultra and links with XD on the Thor: phone VMU ↔ Thor VMU.

## Compatibility strategy: reuse, verbatim
The app ships XD's own code, copied byte-for-byte and verified with
`cmp`/`diff -r` at copy time:
- `app/src/main/cpp/vmu_link.cpp` / `vmu_link.h` — XD vc27's link
  transport (sha256 `1fe1c6b4…fa621ad`, identical both sides).
  Same TCP port 52100, same HELLO (version byte 1 + role A/B,
  same-role and version-mismatch fail the session), same 1-byte
  credit protocol (HELLO/CREDIT/DATA), same shadow-device attach
  model, same link-down behavior (detach on socket death; the
  receiving side's own logic never publishes a partial file).
- `app/src/main/cpp/libevmu/` — XD's whole vendored libevmu
  (pin d6f31e4 + EvmuSio engine; its three EvmuSio files also
  diff-verified identical to the spike's proven copies). SIO1 IRQ
  vector $3B handling lives in this copy, as in XD.
- Java side advertises/discovers NSD service `_xdvmulink._tcp`
  under the name "XD VMU Link", exactly like XD.

New code written for XVMU: `xvmu_jni.cpp` (session glue — XD's Play
VMU design minus the Flycast coupling: dedicated ~60 Hz session
thread, atomic button mask, LCD snapshot, pre-validation before
load, raw 128 KB write-out via temp+rename, 15 s autosave),
`MainActivity.java` (one black screen: big LCD, touch D-pad + A/B/
Sleep, Load/Save, Link panel), `NativeVmu.java`,
`UpdateChecker.java` (XD's checker adapted: repo
`TheXeffect/vmu`, dotted comparison against versionName "1.0",
fails completely silent while the repo doesn't exist).

## Protocol verification (desktop harness, `~/workspace/xvmu/verify/`)
The harness links the app's EXACT native sources (libevmu +
vmu_link.cpp) into two separate processes over a real TCP socket,
driven the way XD's session thread drives them (one
`xdLinkEmuSlice` per ~60 Hz frame), running the spike's
LinkSend/LinkRecv VMU programs on the spike's images
(a.bin `6355360c…`, b.bin `0ff0fd55…` — hashes match SPIKE2_REPORT).
Full log: `verify/verify_run2.log`.

- Session 1 (host = LinkSend image, join = LinkRecv image):
  connected both ends; receiver's saved image lists LINKTEST
  (type 0x33, 1 block, firstBlock 100) with block 100
  **byte-identical** to the pattern; sender's image intact. PASS
- Session 2 (images swapped — host runs the receiver program,
  joiner runs the sender): payload flowed joiner→host; receiver
  got LINKTEST byte-identical; sender intact. PASS (both HELLO
  role assignments and both payload directions covered)
- Session 3 (negative): receiver `kill -9`'d mid-transfer —
  sender reported LINK-DOWN (harness exit 3), its own image
  intact, the receiver's on-disk image byte-identical to its
  untouched input (sha `0ff0fd55…`), no partial LINKTEST
  anywhere. PASS
- The joiner's exit-3 in sessions 1/2 is the harness's budget
  artifact: the host's budget expires first and it closes the
  socket, so the joiner correctly reports the link going down.

First-run failure, diagnosed and fixed in the harness (not the
protocol): the first harness called `xdLinkEmuSlice` once per
1 ms slice, unpaced. vmu_link counts its HELLO window in slice
calls (900 calls ≈ 15 s at XD's 60 Hz frame cadence), so the
window shrank ~17× and both ends timed out before the peer
started. With XD's real cadence — the cadence both apps use —
everything above passes. (`verify/verify_run.log` is the failed
first run, kept for the record.)

NOT verified (needs Xue's devices): real phone↔Thor pairing,
NSD discovery against XD's live advertisement on a real LAN, a
real VMU game (Chao Adventure) driving the link — the harness
used the spike's purpose-built link programs, same caveat as the
spikes — and the update prompt (repo `TheXeffect/vmu` doesn't
exist yet, so the checker is silent by design).

## Judgment calls
1. **minSdk 28** (not the converter's 26): libgimbal calls
   `aligned_alloc`, which bionic only declares at API 28+; the
   native build fails at 26. The vendored code was NOT patched
   (verbatim principle wins). His S25 Ultra and Thor are far
   above 28.
2. **Mode button not wired.** libevmu's gamepad exposes a mode
   bit, but XD's hard-won finding stands: EXIT_EX is
   unimplemented in the emulated BIOS, so a Mode press blanks
   the running session. Sleep IS wired (bit 64). Leaving the
   app is the Mode-equivalent.
3. **No same-device local link** — that's XD-internal; XVMU's
   one VMU is the Wi-Fi peer.
4. **No in-panel Back button** (Xue's latest rule): the Link
   panel opens from the "VMU Link" button, which flips to
   "Back" while the panel is open.
5. **Session keeps running while the process lives** (a real
   VMU is always on); saveNow on pause, 15 s autosave, final
   save on destroy — an Android process kill loses ≤15 s.
6. **LCD palette:** XD's snapshot convention (white=on) is
   mapped to classic VMU colors (dark pixels on LCD
   green-grey). Simple nearest-neighbor scaling, no shader
   panel (noted as a possible later add).
7. **NSD name collision:** XVMU advertises as "XD VMU Link"
   like XD; if both advertise at once Android may suffix one
   name — joining works off the resolved IP, so it doesn't
   matter functionally.
8. **Icon:** original flat vector glyph (VMU body, teal
   screen, D-pad, two buttons) on the #14181D background his
   other apps use. Name/icon are his to change.
9. The verbatim `vmu_link.cpp` keeps its `XD-VMU3` logcat tag —
   the file is byte-identical on purpose.

## Xue's test list
1. Install XVMU.apk on the S25 Ultra.
2. Load VMU → pick his Sonic Adventure VMU image (the known-good
   131,072-byte file). It should boot Chao Adventure; D-pad/A/B
   should drive it; Sleep button present. Wrong-size and
   non-VMU files should get a plain refusal message.
3. Kill/reopen the app: the same VMU reloads and his Chao state
   is still there (autosave). Save button forces a save.
4. Link, phone hosts: on the phone, VMU Link → Host a link. In
   XD on the Thor: Play VMU → VMU Link → join the phone's row
   (or type the phone's IP). Both should say the VMUs are
   plugged in; then trade a file / use Chao link features.
5. Link, Thor hosts: XD hosts; on the phone, VMU Link → tap
   XD's row (or type the Thor's IP) → same checks the other way.
6. Mid-link: Unplug on either side (or kill one app) — the
   other side should report the link lost, no half-copied file,
   and Reset VMU in the panel unwedges a stuck link screen.

================================================================
XVMU v2 (versionCode 2, versionName "1.1") — built 2026-12-25
================================================================
Deliverable: ~/workspace/your_files/XVMU.apk — 833,231 B,
sha256 bc423449be221c03e166c50609254a7389558b02248b13bdd226ba7a8ef3be1c,
package com.xue.xvmu, arm64-v8a, minSdk 28 / targetSdk 36, local-signing
(cert SHA-256 68f5c96e...64e76, apksigner-verified). Build log:
~/workspace/xvmu/logs/build-v2.log (build.sh now takes the log name
from XVMU_BUILD_LOG). NO GitHub push/repo work (Xue skipped it for
this build); the v1 update checker is untouched (TheXeffect/vmu
string verified in the shipped dex; repo still doesn't exist, so it
stays silent by design).

1. LAYOUT SWAP (Xue's spec): top row directly under the VMU screen
   is now [Load VMU] [Save] [VMU Link] [VMU Screen]; Sleep sits
   centered directly underneath the Save button (second row, spacer
   columns mirroring the Load/Save column widths); the D-pad
   cluster and A/B buttons moved to the very bottom of the screen
   (weight-1 spacer above them). Colors: D-pad buttons white
   (#FFFFFF bg, dark text), A red (#ED1C24), B yellow (#FFC90E,
   dark text). Sleep is pill-shaped (150x48dp, 24dp corner radius)
   and keeps v1's exact slate background #263238 — shape only, per
   Xue's correction. Top buttons keep v1's slate style at 13sp so
   all four fit one row on a phone-width screen. Status label moved
   up under the Sleep row so link/session state stays visible near
   the controls that cause it.

2. VMU SCREEN SETTINGS (item 3): XD's full set, ported from
   flycast-vmu3's VmuPresentation/VmuFxDialog/VmuGlRenderer —
   scale modes (Full Width, Zoom, Stretch, Edge Stretch, Pixel
   Perfect), patterns (None, LCD Grid = "subpixels strong",
   Scanlines, Soft Cells), strength 0-100 step 5, color correction
   on/off, LCD ghosting Off/Light with ghost strength 0-95 step 5,
   filters (Smooth, Scale2x, Scale4x, HQ2x, MMPX, xBR level 2,
   xBR level 3, OmniScale, Sharpen). Rendering: the main screen is
   now a GLSurfaceView running XD's VmuGlRenderer (package-renamed,
   log tag XVMU) with the vmu_shaders assets copied from XD's tree;
   the CPU side (ghosting blend + color-correction LUT) is ported
   into FxPipeline with XD's exact LCD palette (on 0xFF2B3326 /
   off 0xFF9EAA87). Defaults are XD's (LCD Grid, strength 35, CC
   off, ghosting off, ghost strength 50, filter Sharpen, scale
   Full Width). Settings persist in SharedPreferences "xvmu_screen"
   under XD's key names and apply live via a generation counter.
   Judgment call: XD's ghosting selector is a 3-way Off/Light/
   Smart-Strong in its panel, but the Smart/Strong CPU modes are
   heavy per-frame loops; Xue's spec said ghosting on/off, so the
   UI is an on/off toggle mapping to XD's Light mode (the mode
   XD's own default-off state pairs with). The old LcdView class
   was removed.

3. DEDICATED MENUS (item 4): VMU Link and VMU Screen are now
   full-screen activities (LinkActivity, ScreenSettingsActivity),
   not bottom panels. LinkActivity carries v1's panel + all NSD
   code unchanged (discovery in onResume, cleanup in
   onPause/onDestroy; hardware Back returns — no in-screen Back
   button, matching Xue's XD rule). ScreenSettingsActivity has its
   own live GL preview (its own GLSurfaceView + renderer, pixels
   pumped from NativeVmu.copyPixels) above XD's full control list
   in a ScrollView. MainActivity no longer contains NSD code.

4. ICON (added by Xue mid-build, supersedes "icon unchanged"):
   ~/workspace/your_files/XVMU-icon-final.webp (sha256
   a175f0b5...547e; two grey-white VMUs + blue Wi-Fi arcs on dark)
   generated XD's way: legacy ic_launcher.png at 48/72/96/144/192
   in mipmap-mdpi..xxxhdpi (RGB), adaptive foreground
   drawable-xxxhdpi/ic_launcher_foreground.png at 432x432 RGBA,
   background a solid shape whose color was sampled from the
   artwork's dark edge (#13171A, edge-midpoint samples
   #11181A-#15161A). The v1 vector glyph was deleted so every
   density scales the real artwork. Verified in the built APK:
   the packaged foreground extracted and compared pixel-for-pixel
   against a 432px resize of the source — mean abs diff 0.0.

5. LINK ENGINE = XD FIX 15 (item 5): copied from XD's tree after
   the Fix 15 source landed (vmu_link.cpp written 2026-12-25
   22:56 UTC and byte-stable for ~2 h afterward; re-checked after
   the XVMU build — still identical). sha256 dfc439fa...e99c on
   BOTH sides; cmp clean for vmu_link.cpp and vmu_link.h;
   diff -rq on the whole libevmu tree (XD jni/libevmu vs XVMU
   cpp/libevmu): fully identical — Fix 15 changed no libevmu
   files. The fix (all in vmu_link.cpp): XD_LINK_DOWN is now
   terminal in xdLinkEmuSlice (a dead socket can no longer be
   re-attached by the still-validated HELLO — that re-attach loop
   was the on-device Connected/Lost flap); failSession voids the
   HELLO and shutdown()s the data fd (new g_activeFd +
   killTransport), so a failure on one side is an immediate clean
   close on both instead of a half-open socket and a stuck
   "already active"; xdLinkStop resets the full protocol state.
   Wire protocol, HELLO semantics and the credit rule unchanged.
   Note: XD's own vc30 build was still queued behind the shared
   machine's memory gate when XVMU v2 shipped; the engine SOURCE
   XVMU ships is byte-identical to the source XD will ship.
   Harness (verify/, rebuilt from the app tree so it compiled the
   fixed vmu_link.cpp; logs in verify/work/): Session 1 host
   sends -> LINKTEST block 100 byte-identical at the receiver,
   sender image intact. Session 2 roles/images swapped ->
   byte-identical the other way. Both sessions show the same
   host rc=0 / join rc=3 "LINK-DOWN after connect" pattern as
   v1's passing run (the joiner sees the host's harness exit as a
   link-down AFTER the payload landed — now a clean terminal
   close instead of a lingering half-open socket). Session 3
   negative (receiver kill -9 mid-transfer): sender reports
   LINK-DOWN (rc=3), its image intact, no partial LINKTEST on the
   receiver's disk. All summary checks 0 = PASS.

6. UNCHANGED FROM v1: 131,072-byte image validation, autosave
   cadence + save-on-pause, Sleep wired (bit 64), Mode unwired,
   NSD name/type (_xdvmulink._tcp / "XD VMU Link") and port 52100
   (strings verified in the shipped dex), no same-device local
   link, all four link permissions present in the shipped
   manifest. Not verified (needs Xue's devices): real phone<->Thor
   pairing holding a stable connection under Chao Adventure with
   the Fix 15 engine — that is the device test this build exists
   for — and the new settings' look on the phone.

## v2 device feedback (Xue, 2026-12-25 ~17:59 CST, phone test)
- The D-pad is TOO LOW on the phone. Next build (v3): raise the D-pad cluster (and keep A/B with it) up from the very bottom.
- Full-screen request (same call): hide the phone's status/notification bar and bottom navigation bar while XVMU is open (immersive mode), so it's just the VMU on screen. Add to the v3 list.
- D-pad amount clarified by Xue (same call): up A LITTLE bit, not a big move.
- Status label fix (same call): the "Playing <game name>" label (e.g. "Playing SONICADV_VM...") is shifted too far left — center it in v3.
- Button size fix (same call): the top-row buttons (Load VMU, Save, VMU Link) are big, but the VMU Screen button is smaller — make all four the same size in v3.
- B button color (same call): change B from yellow to BLUE in v3. (v2 colors: D-pad white, A red, B yellow.)

================================================================
XVMU v3 (versionCode 3, versionName "1.2") — built 2026-12-25
================================================================
Deliverable: ~/workspace/your_files/XVMU.apk — 833,230 B,
sha256 0a909d575e55cb615fcc06bacf502c1f1c863a3b1c9d55ac42fedca62676812c,
package com.xue.xvmu, arm64-v8a, minSdk 28 / targetSdk 36, local-signing
(cert SHA-256 68f5c96e...64e76, apksigner-verified from the shipped
APK). Installs over v2. Build log: ~/workspace/xvmu/logs/build-v3.log.
All changes are in MainActivity.java only (plus build.sh's version
bump); Xue's five fixes from his S25 Ultra test of v2, nothing else:

1. D-PAD UP A LITTLE: the bottom controls row (D-pad + A/B as one
   cluster) got a 20dp bottom margin, lifting the whole cluster a
   small nudge off the very bottom edge. Not a big move, per Xue.
2. FULL SCREEN: new enterImmersive() — on API 30+ it uses
   WindowInsetsController with BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
   and hide(systemBars()), hiding BOTH the status/notification bar
   and the bottom navigation bar; API 28-29 fall back to the legacy
   IMMERSIVE_STICKY flag set. Called from onCreate and re-applied
   in onWindowFocusChanged. Edge swipe brings the bars back
   temporarily (standard Android immersive behavior).
3. STATUS LABEL CENTERED: statusLabel (the "Playing: ..." line)
   now has Gravity.CENTER_HORIZONTAL — v2's text hugged the left.
4. EQUAL TOP BUTTONS: all four top-row buttons (Load VMU, Save,
   VMU Link, VMU Screen) now share ONE size spec via a new
   topButtonLp() helper — width 0 with weight 1 and one fixed
   height of 52dp; the only per-slot difference is the 6dp gap
   after non-last buttons. makeTopButton also sets minHeight 0
   and singleLine so "VMU Screen" can't wrap or size differently.
5. B BUTTON BLUE: B is now #2196F3 with white text (was yellow
   #FFC90E with dark text — the yellow constant is gone from the
   source). Xue named no hex; #2196F3 (Material Blue 500) is the
   pick — bright, clearly blue, pairs with A's #ED1C24 red.
   A stays red, D-pad stays white, Sleep unchanged (slate pill).

UNTOUCHED, verified: vmu_link.cpp sha256 dfc439fa...e99c and
vmu_link.h 850c4601... — byte-identical to XD's Fix 15 copies,
hashed before and after the build; the whole libevmu tree hash
is likewise unchanged (c9b575f8...). VMU Screen GL pipeline and
settings untouched; icon untouched; update checker untouched
(TheXeffect/vmu string verified in the shipped dex — repo has a
release now, so the checker is live; it compares against
versionName 1.2). Dex verification: enterImmersive method and
WindowInsetsController/systemBars references present in
MainActivity. NOT device-verified: the immersive behavior, the
raised cluster's feel, and the equal sizing on Xue's phone —
that's his install test.

## v5 / versionName "1.4" — the VMU theme build (2026-12-26)

Built by Codex from the v4 source snapshot; signed by Pepper with the
same release key and device-tested by Xue on his phone before this
source push.

- THEME: the whole app is now a real VMU unit — grey-white rounded
  body, LCD window at the top, D-pad + A/B buttons in the real VMU
  positions. All menu buttons are in theme: Load VMU, Save, VMU Link,
  VMU Screen, plus the Pause pill. Theme colors approved by Xue:
  off-white cream, translucent clear smoke-grey, solid black,
  translucent blue. See THEME.md.
- FIX (LinkActivity): the manual-IP field used phone-number input,
  which ate the dots while typing an address; fixed so a full dotted
  IP (e.g. 192.168.1.20) types and pastes correctly.
- versionCode 5 / versionName "1.4" (build.sh). AndroidManifest is
  unchanged from v4. Update checker untouched (TheXeffect/vmu).
- unsigned.sh is Codex's unsigned build script (builds
  build/out/xvmu-aligned.apk; signing happens separately with the
  original key). UpdateTest.java is a desktop harness for the update
  checker's dotted-version comparison.
- Device test (Xue, 2026-12-26): installed over v4 and the theme
  approved in use ("I like the white color"). Link behavior unchanged
  from v4 — only the UI and the IP field were touched.

---

## vc8 / "1.7" (2026-12-27) — VMU-body UI + widget + GitHub Actions build

- Frozen design (Xue, 2026-12-27): the app is drawn as a VMU —
  12 colorways (01 Clear, 02 Smoky Purple, 03 Smoke Grey,
  04 Smoke Black, 05 Green Clear translucent with fixed-seed
  hardware art showing through — PCB/traces/chips/ribbon/
  battery pack, NO screws; 06–11 solids with darker-shade
  buttons and D-pad; 12 White RGB with per-button colors).
  Retroid-style D-pad (solid on every shell, drawn — dish +
  plus, triangle arrows, pressed-arm shading), diagonal A/B
  cluster (B upper-right, A lower-left), green activity LED
  at the top-center tip flickering on a random 90–2600 ms
  loop, battery pills GREEN/YELLOW/RED top-to-bottom on the
  right rim beside the screen (one lit, steady; ≥60 green,
  40–59 yellow, <40 red). Screen, bezel and GL pipeline
  untouched. House theme: pure black page and panels.
- VMU Screen / VMU Link are slide-out panels inside
  MainActivity (LinkActivity / ScreenSettingsActivity
  deleted): Premium-style rows (dark card, circle icon, bold
  title + description, control as a filled black pill with a
  light outline) on pure black. Screen slides from the right
  full-width under the display; Link slides up from the
  bottom to just under the screen (IP field + Join sit high
  in the panel for keyboard clearance). The screen is never
  covered. Back closes a panel first. NSD host/join code
  ported unchanged (service type _xdvmulink._tcp, port
  52100, multicast lock, 500 ms status poll while open).
- NEW home-screen widget (XvmuWidgetProvider + VmuArt.
  renderWidget): the identical body at 9:15 aspect, same
  colorway (shared "body_color" pref), game name from the
  "game_name" pref (set by MainActivity.startSession),
  battery from BatteryManager, LCD frame from
  filesDir/widget_frame.png (MainActivity saves the FX
  pipeline output every ~150 changed frames + onPause).
  updatePeriodMillis 1800000. Tap opens the app.
- New code: VmuArt.java (hardware art, ShellDrawable, D-pad,
  LED, battery strip, widget renderer), BodyViews.java
  (DpadView/LedView/BatteryStripView). BodyColors rewritten
  to the 12 approved colorways (same prefs file/key).
- Launcher icon foreground is now a vector
  (res/drawable/ic_launcher_foreground.xml) — the repo never
  had the launcher PNGs, so a clean CI checkout could not
  link before; minSdk 28 uses the adaptive icon only.
- Build moved to GitHub Actions: .github/workflows/
  build.yml + ci-build.sh (same manual pipeline as build.sh;
  JDK 17, build-tools 37.0.0/36.0.0, platform android-36,
  NDK 29.0.14206865, CMake 3.22.1). Signing keystore comes
  from repo secrets (PEPPERMINI_KEYSTORE_B64 /
  PEPPERMINI_KS_PASS / PEPPERMINI_KEY_PASS); without them
  the job builds an unsigned apk so compile breaks are never
  masked. ci-build.sh verifies badging (com.xue.xvmu vc8 /
  "1.7") and the peppermini cert SHA-256 when signed.
  Artifact: XVMU-1.7-apk (contains XVMU-1.7.apk). Releases
  are still published by Xue by hand.
- Local verification (light pipeline, existing .so reused —
  full native build skipped for RAM): aapt2 + javac + d8 +
  package + sign + verify all pass; badging com.xue.xvmu
  vc8/"1.7", peppermini cert 68f5c96e…, widget receiver in
  the manifest, widget layout/info in the APK.
