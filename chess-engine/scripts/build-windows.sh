#!/bin/bash
# Builds the Windows app on Linux: cross-compiles the engine, adds the ONNX Runtime
# and DirectML libraries, and packages everything with electron-builder.
# Needs: g++-mingw-w64-x86-64, node, curl, unzip, wine (electron-builder uses it for the icon).
#   scripts/build-windows.sh [weights.onnx]
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
weights=${1:-$root/weights/nova.onnx}
cache=${NOVA_CACHE:-$root/engine/build/deps}
ort=1.24.4 dml=1.15.4
[ -f "$weights" ] || { echo "no weights at $weights"; exit 1; }
mkdir -p "$cache"
fetch() { # name version
  [ -d "$cache/$1.$2" ] && return
  curl -fsSL -o "$cache/$1.zip" "https://api.nuget.org/v3-flatcontainer/$1/$2/$1.$2.nupkg"
  unzip -qo "$cache/$1.zip" -d "$cache/$1.$2" && rm "$cache/$1.zip"
}
fetch microsoft.ml.onnxruntime.directml $ort & fetch microsoft.ai.directml $dml & wait
o=$cache/microsoft.ml.onnxruntime.directml.$ort d=$cache/microsoft.ai.directml.$dml
out=$root/app/engine
mkdir -p "$out"
cd "$root/engine"
x86_64-w64-mingw32-g++-posix -std=c++17 -O3 -msse4.2 -mpopcnt -static -s -I"$o/build/native/include" \
  src/{bitboard,position,encoding,backend_ort,mcts,uci}.cpp -o "$out/nova.exe"
cp "$o/runtimes/win-x64/native/onnxruntime.dll" "$d/bin/x64-win/DirectML.dll" "$out/"
cp "$o/LICENSE" "$out/onnxruntime-LICENSE.txt"
cp "$d/LICENSE.txt" "$out/DirectML-LICENSE.txt"
cp "$weights" "$out/nova.onnx"
small=${weights%.onnx}-int8.onnx
if [ -f "$small" ]; then cp "$small" "$out/nova-int8.onnx"; else rm -f "$out/nova-int8.onnx"; fi
cd "$root/app"
[ -d node_modules ] || npm ci --no-fund --no-audit
npx electron-builder --win nsis --x64 --publish never

# Training kit: the same Python code plus Windows builds of the tools it calls.
kit=$root/app/dist/nova-training-windows
rm -rf "$kit" && mkdir -p "$kit/engine/build" "$kit/training" "$kit/weights"
cd "$root/engine"
flags="-std=c++17 -O3 -msse4.2 -mpopcnt -static -s"
x86_64-w64-mingw32-g++-posix $flags -I"$o/build/native/include" src/{bitboard,position,encoding,backend_ort,mcts,selfplay}.cpp -o "$kit/engine/build/selfplay.exe" &
x86_64-w64-mingw32-g++-posix $flags -shared src/{bitboard,position,encoding,pylib}.cpp -o "$kit/engine/build/nova.dll" &
wait
cp "$out"/*.dll "$out"/*LICENSE.txt "$out/nova.exe" "$kit/engine/build/"
cp "$root"/training/*.py "$kit/training/"
cp "$root/README.md" "$kit/"
[ -f "$root/weights/nova.pt" ] && cp "$root/weights/nova.pt" "$kit/weights/"
cp "$out"/nova*.onnx "$kit/weights/"
printf '@echo off\r\ncd /d "%%~dp0training"\r\nrem Needs Python 3.10+ (python.org). Close the window to stop; run it again to continue.\r\npython -m pip install -q numpy onnx onnxruntime python-chess || goto :fail\r\npython -c "import torch" 2>nul || python -m pip install torch --index-url https://download.pytorch.org/whl/cu130 || goto :fail\r\npython rl.py --init ..\\weights\\nova.pt --out runs\\rl\r\n:fail\r\npause\r\n' > "$kit/train-on-this-pc.bat"
cd "$root/app/dist" && rm -f nova-training-windows.zip && python3 -c "import shutil; shutil.make_archive('nova-training-windows','zip','.','nova-training-windows')"
ls -la "$root"/app/dist/*.exe "$root"/app/dist/*.zip
