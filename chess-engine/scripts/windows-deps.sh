# Shared by the Windows build scripts: downloads ONNX Runtime, DirectML and the Microsoft
# C++ runtime once. ONNX Runtime and PyTorch need the last one, and not every PC has it.
cache=${NOVA_CACHE:-$root/engine/build/deps}
ort=1.24.4 dml=1.15.4 msvc=14.51.36231
mkdir -p "$cache"
fetch() { # name version
  [ -d "$cache/$1.$2" ] && return
  curl -fsSL -o "$cache/$1.zip" "https://api.nuget.org/v3-flatcontainer/$1/$2/$1.$2.nupkg"
  unzip -qo "$cache/$1.zip" -d "$cache/$1.$2" && rm "$cache/$1.zip"
}
fetch microsoft.ml.onnxruntime.directml $ort & fetch microsoft.ai.directml $dml & wait
o=$cache/microsoft.ml.onnxruntime.directml.$ort d=$cache/microsoft.ai.directml.$dml
if [ ! -d "$cache/msvc.$msvc" ]; then
  python3 -m pip download -q --no-deps --only-binary=:all: --platform win_amd64 --python-version 3.12 -d "$cache" msvc-runtime==$msvc
  unzip -qoj "$cache"/msvc_runtime-$msvc-*.whl '*/Scripts/*.dll' -d "$cache/msvc.$msvc" && rm "$cache"/msvc_runtime-$msvc-*.whl
fi
copy_runtime() { # everything an .exe that uses ONNX Runtime needs beside it
  cp "$o/runtimes/win-x64/native/onnxruntime.dll" "$d/bin/x64-win/DirectML.dll" "$cache/msvc.$msvc"/{msvcp140,msvcp140_1,vcruntime140,vcruntime140_1,vcruntime140_threads}.dll "$1/"
  cp "$o/LICENSE" "$1/onnxruntime-LICENSE.txt"
  cp "$d/LICENSE.txt" "$1/DirectML-LICENSE.txt"
}
