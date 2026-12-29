"""Read-only access to the official game files of each supported version."""
import io
import json
import os
import urllib.request
import zipfile
from pathlib import Path

from PIL import Image

VERSIONS = ("1.21.4", "1.21.11")
MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
CACHE = Path(os.environ.get("CRYO_CACHE", Path(__file__).resolve().parents[1] / ".cache"))


def _get_json(url):
    with urllib.request.urlopen(url) as r:
        return json.load(r)


def version_info(version):
    CACHE.mkdir(parents=True, exist_ok=True)
    f = CACHE / f"{version}.json"
    if not f.exists():
        url = next(x["url"] for x in _get_json(MANIFEST)["versions"] if x["id"] == version)
        f.write_text(json.dumps(_get_json(url)))
    return json.loads(f.read_text())


class Vanilla:
    def __init__(self, version):
        self.version = version
        jar = CACHE / f"{version}.jar"
        if not jar.exists():
            tmp = jar.with_suffix(".part")
            urllib.request.urlretrieve(version_info(version)["downloads"]["client"]["url"], tmp)
            tmp.rename(jar)
        self.zip = zipfile.ZipFile(jar)
        root = "assets/minecraft/"
        self.files = {n[len(root):] for n in self.zip.namelist() if n.startswith(root) and not n.endswith("/")}

    def names(self, prefix):
        return sorted(n for n in self.files if n.startswith(prefix))

    def read(self, path):
        return self.zip.read("assets/minecraft/" + path)

    def image(self, path):
        return Image.open(io.BytesIO(self.read(path))).convert("RGBA")

    def sound(self, name):
        """Bytes of a game sound, which the game downloads separately from the jar."""
        info = version_info(self.version)["assetIndex"]
        index = CACHE / "assets/indexes" / f"{info['id']}.json"
        if not index.exists():
            index.parent.mkdir(parents=True, exist_ok=True)
            index.write_text(json.dumps(_get_json(info["url"])))
        h = json.loads(index.read_text())["objects"][f"minecraft/sounds/{name}.ogg"]["hash"]
        f = CACHE / "assets/objects" / h[:2] / h
        if not f.exists():
            f.parent.mkdir(parents=True, exist_ok=True)
            urllib.request.urlretrieve(f"https://resources.download.minecraft.net/{h[:2]}/{h}", f)
        return f.read_bytes()

    def json(self, path):
        return json.loads(self.read(path))
