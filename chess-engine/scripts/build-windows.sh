#!/bin/bash
# Builds the Windows app on Linux: cross-compiles the engine, adds the ONNX Runtime
# and DirectML libraries, and packages everything with electron-builder.
# Needs: g++-mingw-w64-x86-64, node, curl, unzip, wine (electron-builder uses it for the icon).
#   scripts/build-windows.sh [weights.onnx]
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
weights=${1:-$root/weights/nova.onnx}
[ -f "$weights" ] || { echo "no weights at $weights"; exit 1; }
source "$root/scripts/windows-deps.sh"
out=$root/app/engine
mkdir -p "$out"
cd "$root/engine"
x86_64-w64-mingw32-g++-posix -std=c++17 -O3 -msse4.2 -mpopcnt -static -s -I"$o/build/native/include" \
  src/{bitboard,position,encoding,backend_ort,mcts,uci}.cpp -o "$out/nova.exe"
copy_runtime "$out"
cp "$weights" "$out/nova.onnx"
small=${weights%.onnx}-int8.onnx
if [ -f "$small" ]; then cp "$small" "$out/nova-int8.onnx"; else rm -f "$out/nova-int8.onnx"; fi
cd "$root/app"
[ -d node_modules ] || npm ci --no-fund --no-audit
npx electron-builder --win nsis --x64 --publish never
ls -la dist/*.exe
