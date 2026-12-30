#!/bin/bash
# Makes nova-training-windows.zip: everything needed to train on a Windows PC with an
# NVIDIA card, plus the app to play against it. Built on Linux, after build-windows.sh.
# Needs g++-mingw-w64-x86-64, libz-mingw-w64-dev, curl, unzip.
#   scripts/build-training-kit.sh <validation-records>
# Uses weights/nova.pt, weights/nova.onnx and weights/nova-int8.onnx.
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
source "$root/scripts/windows-deps.sh"
kit=$root/app/dist/nova-training-windows
rm -rf "$kit" && mkdir -p "$kit/engine/build" "$kit/training" "$kit/weights"
cd "$root/engine"
flags="-std=c++17 -O3 -msse4.2 -mpopcnt -static -s"
cxx=x86_64-w64-mingw32-g++-posix
core="src/bitboard.cpp src/position.cpp src/encoding.cpp"
$cxx $flags -I"$o/build/native/include" $core src/{backend_ort,mcts,selfplay}.cpp -o "$kit/engine/build/selfplay.exe"
$cxx $flags -I"$o/build/native/include" $core src/{backend_ort,mcts,uci}.cpp -o "$kit/engine/build/nova.exe"
$cxx $flags $core src/convert.cpp -lz -o "$kit/engine/build/convert.exe"
$cxx $flags -shared $core src/pylib.cpp -o "$kit/engine/build/nova.dll"
copy_runtime "$kit/engine/build"
cp "$root"/training/{*.py,requirements.txt} "$kit/training/"
cp "$root"/weights/nova{.pt,.onnx,-int8.onnx} "$kit/weights/"
cp "$1" "$kit/weights/validation.dat"
sed 's/$/\r/' "$root/scripts/train-on-this-pc.bat" > "$kit/train-on-this-pc.bat"
cp "$root/README.md" "$kit/"
sed 's/$/\r/' "$root/scripts/START-HERE.txt" > "$kit/START-HERE.txt"
cp "$root"/app/dist/Nova-Chess-Setup-*.exe "$kit/"
cd "$root/app/dist" && rm -f nova-training-windows.zip
python3 -c "import shutil; shutil.make_archive('nova-training-windows', 'zip', '.', 'nova-training-windows')"
ls -la nova-training-windows.zip
