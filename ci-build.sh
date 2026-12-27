#!/bin/bash
# ci-build.sh — XVMU build for GitHub Actions. The same manual
# pipeline as build.sh (CMake+ninja for libxvmu.so, then
# aapt2 -> javac -> d8 -> zipalign -> apksigner; no Gradle),
# driven by environment instead of Pepper's local toolchain:
#
#   ANDROID_HOME        Android SDK root (build-tools, platforms,
#                       ndk, cmake are picked from it)
#   PEPPERMINI_KEYSTORE path to the peppermini keystore file
#   KS_PASS, KEY_PASS   its passwords
#
# If the keystore env is absent the script still builds and
# packages an UNSIGNED apk (XVMU-1.19-unsigned.apk) so the
# compile is proven; with the keystore it produces the signed
# XVMU-1.19.apk and verifies it (badging + certs), failing the
# job if verification does not match com.xue.xvmu vc20/"1.19"
# signed by the peppermini cert.
set -eu
cd "$(dirname "$0")"

# The launcher icon PNGs are binary, so they live in the repo as
# base64 text (<name>.png.b64) — the connector that syncs this repo
# can only push text. Decode them back into place before building.
for b64 in $(find app/src/main/res -name "*.png.b64"); do
  base64 -d "$b64" > "${b64%.b64}"
  echo "decoded ${b64%.b64}"
done

SDK="${ANDROID_HOME:?ANDROID_HOME is not set}"
if [ -d "$SDK/build-tools/37.0.0" ]; then
  BT="$SDK/build-tools/37.0.0"
else
  BT="$SDK/build-tools/36.0.0"
fi
AJAR="$SDK/platforms/android-36/android.jar"
if [ -d "$SDK/ndk/29.0.14206865" ]; then
  NDK="$SDK/ndk/29.0.14206865"
else
  NDK="$(ls -d "$SDK"/ndk/* | sort -V | tail -1)"
fi
CMAKE="$SDK/cmake/3.22.1/bin/cmake"
NINJA="$SDK/cmake/3.22.1/bin/ninja"
echo "build-tools: $BT"
echo "ndk: $NDK"
java -version 2>&1 | head -2

rm -rf build
mkdir -p build/native build/out build/classes build/dex build/gen

echo "=== native: CMake configure (arm64-v8a, API 28) ==="
"$CMAKE" -S app/src/main/cpp -B build/native \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28 \
  -DCMAKE_BUILD_TYPE=Release -G Ninja \
  -DCMAKE_MAKE_PROGRAM="$NINJA"

echo "=== native: build libxvmu.so ==="
"$CMAKE" --build build/native -j"$(nproc)"
"$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" \
  --strip-unneeded build/native/libxvmu.so
ls -la build/native/libxvmu.so

echo "=== aapt2 compile + link ==="
"$BT/aapt2" compile --dir app/src/main/res -o build/res.zip
"$BT/aapt2" link -o build/out/xvmu-unsigned.apk -I "$AJAR" --java build/gen \
  --manifest app/src/main/AndroidManifest.xml build/res.zip \
  -A app/src/main/assets \
  --min-sdk-version 28 --target-sdk-version 36 \
  --version-code 20 --version-name 1.19

echo "=== javac ==="
javac -encoding UTF-8 --release 8 -cp "$AJAR" -d build/classes \
  $(find app/src/main/java -name "*.java") $(find build/gen -name "*.java")

echo "=== d8 ==="
(cd build/classes && jar cf ../app-classes.jar .)
"$BT/d8" --lib "$AJAR" --min-api 28 --output build/dex build/app-classes.jar
ls -la build/dex

echo "=== package dex + native lib, zipalign ==="
jar uf build/out/xvmu-unsigned.apk -C build/dex classes.dex
mkdir -p build/native/lib/arm64-v8a
cp build/native/libxvmu.so build/native/lib/arm64-v8a/
jar uf build/out/xvmu-unsigned.apk -C build/native lib/arm64-v8a/libxvmu.so
"$BT/zipalign" -f -p 4 build/out/xvmu-unsigned.apk build/out/xvmu-aligned.apk

mkdir -p dist
if [ -n "${PEPPERMINI_KEYSTORE:-}" ] && [ -n "${KS_PASS:-}" ] && [ -n "${KEY_PASS:-}" ]; then
  echo "=== sign (peppermini) ==="
  "$BT/apksigner" sign --ks "$PEPPERMINI_KEYSTORE" \
    --ks-pass pass:"$KS_PASS" --key-pass pass:"$KEY_PASS" \
    --out dist/XVMU-1.19.apk build/out/xvmu-aligned.apk

  echo "=== verify ==="
  "$BT/apksigner" verify --print-certs dist/XVMU-1.19.apk | tee build/verify-certs.txt
  "$BT/aapt2" dump badging dist/XVMU-1.19.apk | head -6 | tee build/verify-badging.txt
  grep -q "package: name='com.xue.xvmu' versionCode='20' versionName='1.19'" \
    build/verify-badging.txt
  grep -qi "68f5c96e8dde4b49f00017dc4ad46d4a7841d251da1963e594a1d7255fd64e76" \
    build/verify-certs.txt
  unzip -l dist/XVMU-1.19.apk
  ls -la dist/XVMU-1.19.apk
  sha256sum dist/XVMU-1.19.apk
  echo "=== XVMU CI BUILD DONE (signed) ==="
else
  echo "WARNING: keystore secrets not set — shipping the UNSIGNED apk as the artifact."
  cp build/out/xvmu-aligned.apk dist/XVMU-1.19-unsigned.apk
  "$BT/aapt2" dump badging dist/XVMU-1.19-unsigned.apk | head -6
  echo "=== XVMU CI BUILD DONE (unsigned — set the PEPPERMINI secrets and re-run) ==="
fi
