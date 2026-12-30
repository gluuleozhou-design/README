#!/bin/bash
# Builds the engine, trainer library and self-play tools for this Linux machine.
#   scripts/build-linux.sh
# Set OPENVINO_DIR to a pip-installed openvino folder for much faster self-play on Intel CPUs.
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
build=$root/engine/build ort=1.24.4
mkdir -p "$build/deps"
if [ ! -d "$build/deps/onnxruntime-linux-x64-$ort" ]; then
  curl -fsSL "https://github.com/microsoft/onnxruntime/releases/download/v$ort/onnxruntime-linux-x64-$ort.tgz" | tar xz -C "$build/deps"
fi
cmake -S "$root/engine" -B "$build" -DNATIVE=ON -DORT_DIR="$build/deps/onnxruntime-linux-x64-$ort" -DOPENVINO_DIR="${OPENVINO_DIR:-}"
cmake --build "$build" -j"$(nproc)"
cp -L "$build/deps/onnxruntime-linux-x64-$ort/lib/libonnxruntime.so" "$build/"
"$build/test_position"
