#!/usr/bin/env bash
# Builds the Wraith native attach library for Linux (.so) and Windows (.dll, via mingw-w64).
set -e
DIR="$(cd "$(dirname "$0")" && pwd)"
JDK="${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-amd64}"
OUT="$DIR/build"
mkdir -p "$OUT"

echo "[linux]   libwraith_attach.so"
g++ -O1 -fPIC -shared -fno-exceptions -fno-rtti \
  -I"$JDK/include" -I"$JDK/include/linux" \
  "$DIR/wraith_attach.cpp" -o "$OUT/libwraith_attach.so" \
  -static-libgcc -static-libstdc++

echo "[windows] wraith_attach.dll"
x86_64-w64-mingw32-g++ -O0 -fno-exceptions -fno-rtti -fno-reorder-functions -fno-stack-protector \
  -fno-asynchronous-unwind-tables -shared \
  -I"$DIR/jni-win32" \
  "$DIR/wraith_attach.cpp" -o "$OUT/wraith_attach.dll" \
  -static -static-libgcc -static-libstdc++ -Wl,--kill-at

echo "done:"; ls -la "$OUT"
