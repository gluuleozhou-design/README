#!/usr/bin/env python3
"""Load a pack in the real game on a virtual display, walk through a test arena, and record it.

    ingame.py <version> <pack.zip | none> <out_dir> [display number]

Needs Java 21, Xvfb, ffmpeg and Mesa. Writes video, game audio, the game log and one image per stage.
"""
import gzip
import json
import os
import random
import re
import shutil
import struct
import subprocess
import sys
import time
import urllib.request
import zipfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from cryo.vanilla import CACHE, Vanilla, version_info  # noqa: E402

W, H = 1280, 720


# ---- game files ----------------------------------------------------------------------------------------------

def fetch(job):
    url, path = job
    path = Path(path)
    if not path.exists():
        path.parent.mkdir(parents=True, exist_ok=True)
        tmp = path.with_suffix(path.suffix + f".{os.getpid()}")
        urllib.request.urlretrieve(url, tmp)
        tmp.rename(path)
    return path


def libraries(info):
    jobs = []
    for lib in info["libraries"]:
        ok = not lib.get("rules")
        for r in lib.get("rules", []):
            if r.get("os", {}).get("name") in (None, "linux"):
                ok = r["action"] == "allow"
        a = lib["downloads"].get("artifact")
        if ok and a and "arm64" not in a["path"] and "aarch" not in a["path"]:
            jobs.append((a["url"], CACHE / "libraries" / a["path"]))
    return jobs


def assets(info):
    """Everything except music and translations, which this check never uses."""
    ix = info["assetIndex"]
    f = fetch((ix["url"], CACHE / "assets/indexes" / f"{ix['id']}.json"))
    skip = ("minecraft/sounds/music", "minecraft/sounds/records", "minecraft/lang/", "realms/lang")
    hashes = {o["hash"] for k, o in json.loads(f.read_text())["objects"].items() if not k.startswith(skip)}
    return [(f"https://resources.download.minecraft.net/{h[:2]}/{h}", CACHE / "assets/objects" / h[:2] / h)
            for h in hashes]


# ---- minimal world -------------------------------------------------------------------------------------------

def nbt(x):
    """(type id, payload) for bool/int/float/str/list/dict; ints are TAG_Int, bools TAG_Byte."""
    if isinstance(x, bool):
        return 1, struct.pack(">b", x)
    if isinstance(x, int):
        return (3, struct.pack(">i", x)) if abs(x) < 2 ** 31 else (4, struct.pack(">q", x))
    if isinstance(x, str):
        b = x.encode()
        return 8, struct.pack(">H", len(b)) + b
    if isinstance(x, list):
        items = [nbt(i) for i in x]
        return 9, struct.pack(">bi", items[0][0] if items else 0, len(items)) + b"".join(p for _, p in items)
    out = b""
    for k, val in x.items():
        t, p = nbt(val)
        out += struct.pack(">bH", t, len(k)) + k.encode() + p
    return 10, out + b"\0"


def write_world(world, version, game):
    flat = {"type": "minecraft:flat", "settings": {
        "biome": "minecraft:plains", "features": False, "lakes": False, "structure_overrides": [],
        "layers": [{"block": f"minecraft:{b}", "height": h} for b, h in
                   (("bedrock", 1), ("dirt", 2), ("grass_block", 1))]}}
    noise = {"type": "minecraft:noise", "settings": "minecraft:nether",
             "biome_source": {"type": "minecraft:multi_noise", "preset": "minecraft:nether"}}
    end = {"type": "minecraft:noise", "settings": "minecraft:end", "biome_source": {"type": "minecraft:the_end"}}
    data = {
        "DataVersion": game["world_version"], "version": 19133, "LevelName": "cryo", "GameType": 1,
        "Difficulty": True, "allowCommands": True, "initialized": True, "hardcore": False,
        "SpawnX": 0, "SpawnY": -60, "SpawnZ": 6, "DayTime": 6000, "LastPlayed": 1,
        "Version": {"Id": game["world_version"], "Name": version, "Series": "main", "Snapshot": False},
        "DataPacks": {"Enabled": ["vanilla", "file/arena"], "Disabled": []},
        "WorldGenSettings": {"seed": 5_000_000_000, "generate_features": False, "bonus_chest": False, "dimensions": {
            "minecraft:overworld": {"type": "minecraft:overworld", "generator": flat},
            "minecraft:the_nether": {"type": "minecraft:the_nether", "generator": noise},
            "minecraft:the_end": {"type": "minecraft:the_end", "generator": end}}},
    }
    world.mkdir(parents=True)
    (world / "level.dat").write_bytes(gzip.compress(b"\x0a\0\0" + nbt({"Data": data})[1]))

    pack = world / "datapacks/arena"
    fn = pack / "data/arena/function"
    tags = pack / "data/minecraft/tags/function"
    fn.mkdir(parents=True)
    tags.mkdir(parents=True)
    p = game["pack_version"]
    fmt = {"pack_format": p["data"]} if "data" in p else \
        {"min_format": [p["data_major"], 0], "max_format": [p["data_major"], p["data_minor"]]}
    (pack / "pack.mcmeta").write_text(json.dumps({"pack": {"description": "arena", **fmt}}))
    (tags / "load.json").write_text('{"values":["arena:load"]}')
    (tags / "tick.json").write_text('{"values":["arena:tick"]}')
    (fn / "load.mcfunction").write_text("scoreboard objectives add t dummy\nscoreboard players set #t t 0\n")
    tick = ["execute if entity @a run scoreboard players add #t t 1", "execute unless score #dark t matches 1 run time set 6000", "weather clear",
            "execute if score #t t matches 5 run function arena:build"]
    at = 170  # let the recipe pop-ups clear
    for name, ticks, cmds in STAGES:
        (fn / f"{name}.mcfunction").write_text("\n".join(cmds + [f"say stage {name}"]) + "\n")
        tick.append(f"execute if score #t t matches {at} run function arena:{name}")
        at += ticks
    tick.append(f"execute if score #t t matches {at} run say stage done")
    (fn / "tick.mcfunction").write_text("\n".join(tick) + "\n")
    (fn / "build.mcfunction").write_text("\n".join(arena()) + "\n")


CRYSTAL = "summon end_crystal {} {{ShowBottom:0b}}"
TERRAIN = ("grass_block dirt stone cobblestone deepslate deepslate_tiles sand sandstone gravel snow_block netherrack "
           "nether_bricks blackstone basalt soul_sand end_stone end_stone_bricks bedrock obsidian crying_obsidian "
           "oak_planks spruce_planks birch_planks oak_log quartz_block purpur_block diamond_ore deepslate_redstone_ore "
           "diamond_block sea_lantern glowstone magma_block glass ice red_wool lime_concrete").split()


def arena():
    r = random.Random(4)
    c = ["difficulty peaceful", "gamemode creative @a", "fill -16 -60 -12 16 -50 -12 stone"]
    for x in range(-16, 17):
        for y in range(-60, -50):
            k = r.random()
            if k < 0.32:
                c.append(f"setblock {x} {y} {-11 if k < 0.16 else -12} {r.choice(['deepslate', 'stone', 'cobblestone'])}")
    c += ["fill 0 -60 0 1 -60 0 obsidian", CRYSTAL.format("0.5 -59 0.5"),
          "setblock -2 -60 -1 respawn_anchor[charges=1]", "setblock -4 -60 -1 respawn_anchor[charges=4]",
          "setblock -6 -60 -1 respawn_anchor[charges=0]", "setblock 3 -60 -2 glowstone",
          "setblock 4 -60 0 crying_obsidian", "setblock 4 -60 -3 obsidian", CRYSTAL.format("4.5 -59 -2.5"),
          "summon armor_stand -1.5 -60 -5 {ShowArms:1b,NoBasePlate:1b,Tags:[\"foe\"]}"]
    for slot, item in (("armor.head", "netherite_helmet"), ("armor.chest", "netherite_chestplate"),
                       ("armor.legs", "netherite_leggings"), ("armor.feet", "netherite_boots"),
                       ("weapon.mainhand", "end_crystal"), ("weapon.offhand", "totem_of_undying")):
        c.append(f"item replace entity @e[tag=foe] {slot} with {item}")
    for i, b in enumerate(TERRAIN):  # sample wall, far to the side
        x, y = 40 + (i % 9) * 2, -60 + (i // 9) * 2
        c.append(f"fill {x} {y} 0 {x + 1} {y + 1} 0 {b}")
    # Plants, tree, fluids
    c += ["fill -46 -60 -6 -45 -60 -5 short_grass", "setblock -44 -60 -6 fern", "setblock -43 -60 -5 tall_grass",
          "setblock -43 -59 -5 tall_grass[half=upper]", "fill -40 -60 -8 -40 -57 -8 oak_log",
          "fill -42 -56 -10 -38 -55 -6 oak_leaves[persistent=true]", "fill -36 -61 -7 -34 -61 -5 water",
          "fill -32 -61 -7 -30 -61 -5 lava", "setblock -47 -60 -8 netherrack", "setblock -47 -59 -8 fire",
          "setblock -49 -60 -8 soul_sand", "setblock -49 -59 -8 soul_fire",
          "summon pig -44.5 -60 -8.5 {NoAI:1b,Fire:20000s,Tags:[\"hot\"],Rotation:[0f,0f]}",
          "effect give @e[tag=hot] fire_resistance infinite 1 true"]
    for slot, item in enumerate(("netherite_sword", "end_crystal 64", "obsidian 64", "ender_pearl 16",
                                 "respawn_anchor 64", "glowstone 64", "golden_apple 64", "netherite_pickaxe",
                                 "totem_of_undying")):
        c.append(f"item replace entity @a hotbar.{slot} with {item}")
    return c


OFFHAND = "item replace entity @a weapon.offhand with totem_of_undying"
STAGES = [
    ("arena", 70, ["tp @a 3.2 -60 5.2 facing -0.8 -59.2 -1"]),
    ("crystal", 60, ["tp @a 2.6 -60 3.0 facing 0.6 -59.4 0.4"]),
    ("anchors", 60, ["tp @a -3.5 -60 2.6 facing -3.6 -59.6 -1"]),
    ("samples", 60, ["tp @a 49 -58 10 facing 49 -56.6 0"]),
    ("nature", 60, ["tp @a -40.5 -59 3 facing -40 -58.6 -7"]),
    ("fires", 60, ["tp @a -46.8 -60 -4.6 facing -47 -59.6 -8.5"]),
    ("floorfire", 60, ["fill 2 -60 3 3 -60 3 fire", "setblock 4 -60 5 soul_fire", "setblock 5 -61 3 soul_sand",
                       "setblock 5 -60 3 soul_fire", "tp @a 2.6 -60 5.8 facing 2.6 -60.2 2.6"]),
    ("held", 60, ["fill 2 -60 3 5 -60 5 air", "tp @a 0.5 -60 7 facing 0.5 -59 0", OFFHAND]),
    ("burning", 60, ["gamemode survival @a", "effect give @a fire_resistance 30 1 true",
                     "setblock 0 -60 7 fire"]),
    ("clear", 60, ["fill -1 -60 6 1 -60 8 air", "effect clear @a", "gamemode creative @a", OFFHAND]),
    ("pop", 60, ["gamemode survival @a", OFFHAND, "effect clear @a", "damage @p 100 generic"]),
    ("popped", 40, ["gamemode creative @a", "effect clear @a"]),
    ("blast", 60, ["tp @a 0.5 -60 6.5 facing 0.5 -59 0", CRYSTAL.format("0.5 -59 0.5"),
                   "damage @e[type=end_crystal,x=0.5,y=-59,z=0.5,distance=..1,limit=1] 1 generic"]),
    ("night", 60, ["scoreboard players set #dark t 1", "time set 18000", CRYSTAL.format("0.5 -59 0.5"),
                   "tp @a 3.2 -60 5.2 facing -0.8 -59.2 -1"]),
    ("hero", 60, ["scoreboard players set #dark t 0", "tp @a 2.9 -60 4.1 facing 0.2 -59.3 0",
                  "item replace entity @a hotbar.0 with end_crystal 64", OFFHAND]),
]


# ---- run -----------------------------------------------------------------------------------------------------

def main(version, pack, out, display="77"):
    out = Path(out).resolve()
    shutil.rmtree(out, ignore_errors=True)
    game_dir = out / "game"
    v, info = Vanilla(version), version_info(version)
    game = json.loads(v.zip.read("version.json"))
    libs = libraries(info)
    with ThreadPoolExecutor(24) as ex:
        list(ex.map(fetch, libs + assets(info)))

    write_world(game_dir / "saves/cryo", version, game)
    packs = ["vanilla"]
    if pack != "none":
        (game_dir / "resourcepacks").mkdir()
        shutil.copy(pack, game_dir / "resourcepacks")
        packs.append("file/" + Path(pack).name)
    (game_dir / "options.txt").write_text("\n".join([
        f"version:{game['world_version']}", f"resourcePacks:{json.dumps(packs)}", "onboardAccessibility:false",
        "tutorialStep:none", "pauseOnLostFocus:false", "narrator:0", "renderDistance:4", "simulationDistance:5",
        "maxFps:30", "fov:0.5", "bobView:false", "guiScale:2", "chatVisibility:2", "skipMultiplayerWarning:true",
        "soundCategory_music:0.0", "soundCategory_weather:0.0", "enableVsync:false", "gamma:0.5",
        "darkMojangStudiosBackground:true"]) + "\n")
    (out / "alsoft.conf").write_text(f"[general]\ndrivers=wave\n[wave]\nfile={out / 'audio.wav'}\n")

    env = {**os.environ, "DISPLAY": f":{display}", "LIBGL_ALWAYS_SOFTWARE": "1", "GALLIUM_DRIVER": "llvmpipe",
           "LP_NUM_THREADS": "2", "ALSOFT_CONF": str(out / "alsoft.conf")}
    xvfb = subprocess.Popen(["Xvfb", f":{display}", "-screen", "0", f"{W}x{H}x24", "+extension", "GLX"],
                            stderr=subprocess.DEVNULL)
    time.sleep(1)
    cp = ":".join([str(p) for _, p in libs] + [str(CACHE / f"{version}.jar")])
    log = open(out / "console.log", "w")
    java = subprocess.Popen(
        ["java", "-Xmx3G", "-cp", cp, info["mainClass"], "--username", "Tester", "--version", version, "--gameDir",
         str(game_dir), "--assetsDir", str(CACHE / "assets"), "--assetIndex", info["assetIndex"]["id"], "--uuid",
         "0" * 32, "--accessToken", "0", "--userType", "legacy", "--width", str(W), "--height", str(H),
         "--quickPlaySingleplayer", "cryo"], stdout=log, stderr=subprocess.STDOUT, env=env, cwd=game_dir)
    rec, times, t0 = None, {}, 0
    try:
        deadline = time.time() + 240
        while time.time() < deadline and java.poll() is None and "done" not in times:
            text = (out / "console.log").read_text(errors="replace")
            if rec is None and "joined the game" in text:
                t0 = time.time()
                rec = subprocess.Popen(
                    ["ffmpeg", "-v", "error", "-y", "-f", "x11grab", "-framerate", "15", "-video_size", f"{W}x{H}",
                     "-i", f":{display}", "-c:v", "libx264", "-preset", "ultrafast", "-qp", "8",
                     str(out / "video.mkv")], stdin=subprocess.PIPE)
            for s in re.findall(r"stage (\w+)", text):
                times.setdefault(s, time.time() - t0)
            time.sleep(0.05)
        if "done" not in times:
            subprocess.run(["import", "-display", f":{display}", "-window", "root", str(out / "stuck.png")])
    finally:
        if rec:
            rec.communicate(b"q")
        java.terminate()
        java.wait(20)
        xvfb.terminate()
        log.close()
    (out / "stages.json").write_text(json.dumps(times, indent=1))
    names = [s[0] for s in STAGES]
    jobs = []
    for n in names:
        if n in times:
            offs = (0.35, 0.8, 1.3) if n in ("pop", "blast") else (2.2,)
            jobs += [(n if len(offs) == 1 else f"{n}{i}", times[n] + o) for i, o in enumerate(offs)]
    for n, t in jobs:
        subprocess.run(["ffmpeg", "-v", "error", "-y", "-ss", f"{t:.2f}", "-i", str(out / "video.mkv"), "-frames:v",
                        "1", str(out / f"{n}.png")])
    text = (out / "console.log").read_text(errors="replace")
    bad = [x for x in text.splitlines()
           if re.search(r"WARN|ERROR|Exception", x) and re.search(r"cryo:|Cryo|minecraft:|textures/|shader|pack|model|sound",
                                                                 x, re.I)]
    print(f"{version} pack={pack}: stages {len(times)}/{len(names) + 1}, suspicious log lines: {len(bad)}")
    print("\n".join(b[:300] for b in bad[:25]))
    return 0 if "done" in times else 1


if __name__ == "__main__":
    sys.exit(main(*sys.argv[1:]))
