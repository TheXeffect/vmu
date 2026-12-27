#!/bin/bash
# build.sh — XVMU manual build pipeline (XSort/WUA-converter pattern):
# CMake+ninja (NDK toolchain) for libxvmu.so, then aapt2 -> javac ->
# d8 -> zipalign -> apksigner with the peppermini keystore. No Gradle.
# Keystore passwords are extracted at build time from the existing
# Dolphin build script into shell variables only — never written
# into this tree.
set -u
cd ~/workspace/xvmu || exit 1
source ~/workspace/android-toolchain/gradle-env.sh
export PATH="$JAVA_HOME/bin:$PATH"
BT=~/workspace/android-toolchain/sdk/build-tools/37.0.0
AJAR=~/workspace/android-toolchain/sdk/platforms/android-36/android.jar
NDK=~/workspace/android-toolchain/sdk/ndk/29.0.14206865
CMAKE=~/workspace/android-toolchain/sdk/cmake/3.22.1/bin/cmake
NINJA=~/workspace/android-toolchain/sdk/cmake/3.22.1/bin/ninja
KS=~/workspace/android-ai-agent/peppermini.keystore
OUT=~/workspace/your_files/XVMU.apk
LOG=~/workspace/xvmu/logs/${XVMU_BUILD_LOG:-build.log}
mkdir -p ~/workspace/xvmu/logs
exec > >(tee "$LOG") 2>&1

# Memory gate: the shared 8 GB box runs several builds; wait for a
# sane amount of free RAM instead of OOMing a neighbor.
echo "=== memory gate ==="
for i in $(seq 1 90); do
  AVAIL=$(awk '/MemAvailable/{print $2}' /proc/meminfo)
  echo "MemAvailable: ${AVAIL} kB"
  [ "$AVAIL" -ge 550000 ] && break
  sleep 20
done

KS_PASS="$(grep -oE 'ks-pass pass:[^ \\]+' ~/workspace/dolphin-split/stage9-7-build.sh | head -1 | sed 's/.*pass://')"
KEY_PASS="$(grep -oE 'key-pass pass:[^ \\]+' ~/workspace/dolphin-split/stage9-7-build.sh | head -1 | sed 's/.*pass://')"
echo "KS_PASS length: ${#KS_PASS}; KEY_PASS length: ${#KEY_PASS}"
if [ -z "$KS_PASS" ] || [ -z "$KEY_PASS" ]; then echo "PASSWORD EXTRACTION FAILED"; exit 1; fi

rm -rf build
mkdir -p build/native build/out build/classes build/dex build/gen

echo "=== native: CMake configure (arm64-v8a, API 28) ==="
"$CMAKE" -S app/src/main/cpp -B build/native \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28 \
  -DCMAKE_BUILD_TYPE=Release -G Ninja \
  -DCMAKE_MAKE_PROGRAM="$NINJA" || { echo "CMAKE CONFIGURE FAIL"; exit 1; }

echo "=== native: build libxvmu.so ==="
"$CMAKE" --build build/native -j1 || { echo "NATIVE BUILD FAIL"; exit 1; }
"$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" --strip-unneeded build/native/libxvmu.so
ls -la build/native/libxvmu.so

echo "=== aapt2 compile + link ==="
"$BT/aapt2" compile --dir app/src/main/res -o build/res.zip || { echo "AAPT2 COMPILE FAIL"; exit 1; }
"$BT/aapt2" link -o build/out/xvmu-unsigned.apk -I "$AJAR" --java build/gen \
  --manifest app/src/main/AndroidManifest.xml build/res.zip \
  -A app/src/main/assets \
  --min-sdk-version 28 --target-sdk-version 36 \
  --version-code 8 --version-name 1.7 || { echo "AAPT2 LINK FAIL"; exit 1; }

echo "=== javac ==="
javac -encoding UTF-8 --release 8 -cp "$AJAR" -d build/classes \
  $(find app/src/main/java -name "*.java") $(find build/gen -name "*.java") || { echo "JAVAC FAIL"; exit 1; }

echo "=== d8 ==="
(cd build/classes && jar cf ../app-classes.jar .) || { echo "JAR CLASSES FAIL"; exit 1; }
"$BT/d8" --lib "$AJAR" --min-api 28 --output build/dex build/app-classes.jar \
  || { echo "D8 FAIL"; exit 1; }
ls -la build/dex

echo "=== package dex + native lib, zipalign, sign ==="
jar uf build/out/xvmu-unsigned.apk -C build/dex classes.dex || { echo "ADD DEX FAIL"; exit 1; }
mkdir -p build/native/lib/arm64-v8a
cp build/native/libxvmu.so build/native/lib/arm64-v8a/
jar uf build/out/xvmu-unsigned.apk -C build/native lib/arm64-v8a/libxvmu.so || { echo "ADD SO FAIL"; exit 1; }
"$BT/zipalign" -f -p 4 build/out/xvmu-unsigned.apk build/out/xvmu-aligned.apk || { echo "ZIPALIGN FAIL"; exit 1; }
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:"$KS_PASS" --key-pass pass:"$KEY_PASS" \
  --out "$OUT" build/out/xvmu-aligned.apk || { echo "SIGN FAIL"; exit 1; }

echo "=== verify ==="
"$BT/apksigner" verify --print-certs "$OUT" || { echo "VERIFY FAIL"; exit 1; }
"$BT/aapt2" dump badging "$OUT" | head -6
unzip -l "$OUT"
ls -la "$OUT"
sha256sum "$OUT"
echo "=== XVMU BUILD DONE ==="
