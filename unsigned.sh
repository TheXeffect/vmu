#!/bin/bash
set -eu
cd "$(dirname "$0")"
BT=$ANDROID_HOME/build-tools/35.0.0
AJAR=$ANDROID_HOME/platforms/android-36/android.jar
NDK=$ANDROID_HOME/ndk/28.2.13676358
CMAKE=$ANDROID_HOME/cmake/3.31.5/bin/cmake
NINJA=$(dirname "$CMAKE")/ninja
mkdir -p build/native build/out build/classes build/dex

echo "=== native: CMake configure (arm64-v8a, API 28) ==="
"$CMAKE" -S app/src/main/cpp -B build/native \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28 \
  -DCMAKE_BUILD_TYPE=Release -G Ninja \
  -DCMAKE_MAKE_PROGRAM="$NINJA" || { echo "CMAKE CONFIGURE FAIL"; exit 1; }

echo "=== native: build libxvmu.so ==="
"$CMAKE" --build build/native -j2 || { echo "NATIVE BUILD FAIL"; exit 1; }
"$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" --strip-unneeded build/native/libxvmu.so
ls -la build/native/libxvmu.so

echo "=== aapt2 compile + link ==="
"$BT/aapt2" compile --dir app/src/main/res -o build/res.zip || { echo "AAPT2 COMPILE FAIL"; exit 1; }
"$BT/aapt2" link -o build/out/xvmu-unsigned.apk -I "$AJAR" \
  --manifest app/src/main/AndroidManifest.xml build/res.zip \
  -A app/src/main/assets \
  --min-sdk-version 28 --target-sdk-version 36 \
  --version-code 5 --version-name 1.4 || { echo "AAPT2 LINK FAIL"; exit 1; }

echo "=== javac ==="
javac -encoding UTF-8 --release 8 -cp "$AJAR" -d build/classes \
  $(find app/src/main/java -name "*.java") || { echo "JAVAC FAIL"; exit 1; }

echo "=== d8 ==="
(cd build/classes && jar cf ../app-classes.jar .) || { echo "JAR CLASSES FAIL"; exit 1; }
"$BT/d8" --lib "$AJAR" --min-api 28 --output build/dex build/app-classes.jar \
  || { echo "D8 FAIL"; exit 1; }
ls -la build/dex

echo "=== package dex + native lib, zipalign ==="
jar uf build/out/xvmu-unsigned.apk -C build/dex classes.dex || { echo "ADD DEX FAIL"; exit 1; }
mkdir -p build/native/lib/arm64-v8a
cp build/native/libxvmu.so build/native/lib/arm64-v8a/
jar uf build/out/xvmu-unsigned.apk -C build/native lib/arm64-v8a/libxvmu.so || { echo "ADD SO FAIL"; exit 1; }
"$BT/zipalign" -f -P 16 4 build/out/xvmu-unsigned.apk build/out/xvmu-aligned.apk || { echo "ZIPALIGN FAIL"; exit 1; }
