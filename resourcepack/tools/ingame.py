#!/usr/bin/env python3
"""Load a pack in the real game on a virtual display, walk through a test arena, and record it.

    ingame.py <version> <pack.zip | none> <out_dir> [display number] [seed] [stage,stage,...]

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

class Long(int):
    pass


def nbt(x):
    """(type id, payload) for bool/int/float/str/list/dict; ints are TAG_Int, Long TAG_Long, bools TAG_Byte."""
    if isinstance(x, bool):
        return 1, struct.pack(">b", x)
    if isinstance(x, Long):
        return 4, struct.pack(">q", x)
    if isinstance(x, int):
        return 3, struct.pack(">i", x)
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


def write_world(world, version, game, seed):
    """An ordinary survival world. The stages build on whatever terrain the seed gives."""
    def noise(preset, source):
        return {"type": "minecraft:noise", "settings": f"minecraft:{preset}", "biome_source": source}

    overworld = noise("overworld", {"type": "minecraft:fixed", "biome": "minecraft:plains"})  # open ground, some trees
    nether = noise("nether", {"type": "minecraft:multi_noise", "preset": "minecraft:nether"})
    end = noise("end", {"type": "minecraft:the_end"})
    data = {
        "DataVersion": game["world_version"], "version": 19133, "LevelName": "cryo", "GameType": 0,
        "Difficulty": False, "allowCommands": True, "initialized": False, "hardcore": False,
        "DayTime": 6000, "LastPlayed": 1,
        "Version": {"Id": game["world_version"], "Name": version, "Series": "main", "Snapshot": False},
        "DataPacks": {"Enabled": ["vanilla", "file/arena"], "Disabled": []},
        "WorldGenSettings": {"seed": Long(seed), "generate_features": True, "bonus_chest": False, "dimensions": {
            "minecraft:overworld": {"type": "minecraft:overworld", "generator": overworld},
            "minecraft:the_nether": {"type": "minecraft:the_nether", "generator": nether},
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
            "execute if score #t t matches 100 run function arena:build"]
    at = 260  # let the terrain load and the recipe pop-ups clear
    for name, ticks, cmds in STAGES:
        (fn / f"{name}.mcfunction").write_text("\n".join(cmds + [f"say stage {name}"]) + "\n")
        tick.append(f"execute if score #t t matches {at} run function arena:{name}")
        at += ticks
    tick.append(f"execute if score #t t matches {at} run say stage done")
    (fn / "tick.mcfunction").write_text("\n".join(tick) + "\n")
    (fn / "build.mcfunction").write_text("\n".join(arena()) + "\n")


def on(x, z, cmd):
    """Run cmd on the ground at an offset from the spawn point, whatever height the ground is there."""
    return (f"execute at @e[type=marker,tag=home,limit=1] positioned ~{x} ~ ~{z} "
            f"positioned over motion_blocking_no_leaves run {cmd}")


def look(x, z, tag, up=0):
    return on(x, z, f"tp @a ~ ~{up} ~ facing entity @e[type=marker,tag={tag},limit=1] feet")


def crystal(x, z, tag="c"):
    return [on(x, z, "summon end_crystal ~ ~1 ~ {ShowBottom:0b,Tags:[\"%s\"]}" % tag), on(x, z, "setblock ~ ~ ~ obsidian")]


BLOCKS = ("stone cobblestone deepslate andesite granite dirt sand gravel netherrack oak_planks spruce_planks birch_planks "
          "stone_bricks bricks end_stone obsidian crying_obsidian glowstone red_wool lime_concrete").split()
ORES = "coal iron copper gold redstone lapis diamond emerald".split()


# Rows of the base, left to right: depth, height, blocks
BASE = (
    (-3, 0, "oak_log birch_planks " + "stone_bricks " * 9 + "birch_planks oak_log"),
    (-3, 1, "oak_log bookshelf note_block target redstone_lamp[lit=true] sculk chiseled_copper copper_bulb[lit=true] "
            "honeycomb_block tnt loom[facing=south] bee_nest[facing=south] oak_log"),
    (-3, 2, "oak_log melon carved_pumpkin[facing=south] hay_block white_glazed_terracotta blue_glazed_terracotta "
            "dispenser[facing=south] observer[facing=south] cherry_planks warped_stem crimson_stem ancient_debris oak_log"),
    (-2, 0, "crafting_table furnace[facing=south,lit=true] barrel[facing=south] chest[facing=south] "
            "ender_chest[facing=south] blue_shulker_box white_shulker_box enchanting_table anvil beacon "
            "smithing_table blast_furnace[facing=south] hopper"),
    (0, 0, "iron_door[facing=north,half=lower] spruce_door[facing=north,half=lower] cherry_door[facing=north,half=lower] "
           "air lantern soul_lantern air red_bed[facing=east,part=foot] red_bed[facing=east,part=head] air "
           "iron_trapdoor[facing=south,open=true] oak_trapdoor[facing=south,open=true] ladder[facing=south]"),
    (0, 1, "iron_door[facing=north,half=upper] spruce_door[facing=north,half=upper] cherry_door[facing=north,half=upper]"),
    (2, 0, "poppy dandelion cornflower allium oxeye_daisy oak_sapling torch blue_orchid red_tulip lily_of_the_valley "
           "azure_bluet sweet_berry_bush[age=3] campfire"),
)


def arena():
    r = random.Random(4)
    c = ["difficulty peaceful", "gamemode adventure @a",  # no outline around the block you look at
         # Functions run at the world spawn, which depends only on the seed. Players start at a random spot near it.
         "execute align xz positioned ~.5 ~ ~.5 positioned over motion_blocking_no_leaves run summon marker ~ ~ ~ "
         "{Tags:[\"home\"]}", "tp @a @e[type=marker,tag=home,limit=1]"]
    # The fight: obsidian with crystals, anchors, a hole blown in the ground, an armored opponent
    home = "execute at @e[type=marker,tag=home,limit=1] run "
    c += [home + "fill ~-9 ~-4 ~-11 ~9 ~-2 ~8 dirt", home + "fill ~-9 ~-1 ~-11 ~9 ~-1 ~8 grass_block",
          home + "fill ~-9 ~ ~-11 ~9 ~9 ~8 air", home + "fill ~-7 ~-2 ~-8 ~-5 ~-1 ~-6 air",
          home + "fill ~-6 ~-3 ~-7 ~-5 ~-1 ~-5 air", home + "setblock ~-4 ~-1 ~-7 air"]
    for x, z in ((0, -3), (3, -5), (-2, -6)):
        c += crystal(x, z)
    c += [on(1, -3, "setblock ~ ~ ~ obsidian"), on(-1, -1, "setblock ~ ~ ~ respawn_anchor[charges=1]"),
          on(-3, -2, "setblock ~ ~ ~ respawn_anchor[charges=0]"), on(5, -3, "setblock ~ ~ ~ glowstone"),
          on(5, -6, "setblock ~ ~ ~ crying_obsidian"),
          on(1, -7, "summon armor_stand ~ ~ ~ {ShowArms:1b,NoBasePlate:1b,Tags:[\"foe\"]}"),
          on(0.5, -4, "summon marker ~ ~-0.2 ~ {Tags:[\"fight\"]}"), on(-2, -2, "summon marker ~ ~-0.6 ~ {Tags:[\"anchor\"]}"),
          on(0, -45, "summon marker ~ ~ ~ {Tags:[\"far\"]}")]
    for slot, item in (("armor.head", "netherite_helmet"), ("armor.chest", "netherite_chestplate"),
                       ("armor.legs", "netherite_leggings"), ("armor.feet", "netherite_boots"),
                       ("weapon.mainhand", "netherite_sword"), ("weapon.offhand", "totem_of_undying")):
        c.append(f"item replace entity @e[tag=foe] {slot} with {item}")
        if slot.startswith("armor"):
            c.append(f"item replace entity @a {slot} with {item}")
    # A pit that shows the ground in cross-section, with ores in its wall
    pit = "execute at @e[type=marker,tag=pit,limit=1] run "
    c += [on(28, 0, "summon marker ~ ~ ~ {Tags:[\"pit\"]}"), pit + "fill ~-6 ~-11 ~-5 ~6 ~8 ~5 air",
          pit + "fill ~-6 ~-11 ~-7 ~6 ~-9 ~-6 deepslate", pit + "fill ~-6 ~-8 ~-7 ~6 ~-3 ~-6 stone",
          pit + "fill ~-6 ~-12 ~-6 ~6 ~-12 ~6 cobblestone", pit + "summon marker ~ ~-7.5 ~-6 {Tags:[\"ores\"]}",
          pit + "setblock ~ ~-7 ~-1 light", pit + "setblock ~-4 ~-9 ~-2 light", pit + "setblock ~4 ~-9 ~-2 light"]
    for i, ore in enumerate(ORES):
        for _ in range(4):
            x, y = -5 + i % 4 * 3 + r.randint(0, 1), (-7 if i < 4 else -5) + r.randint(0, 1)
            c.append(pit + f"setblock ~{x} ~{y} ~-6 {ore}_ore")
            c.append(pit + f"setblock ~{-5 + (i * 3 + r.randint(0, 1)) % 11} ~{r.randint(-11, -9)} ~-6 deepslate_{ore}_ore")
    # A base: storage, tools, light and plants
    base = "execute at @e[type=marker,tag=base,limit=1] run "
    c += [on(0, 32, 'summon marker ~ ~ ~ {Tags:["base"]}'), base + "fill ~-8 ~ ~-5 ~8 ~8 ~8 air",
          base + "fill ~-8 ~-1 ~-5 ~8 ~-1 ~8 grass_block", base + "fill ~-6 ~-1 ~-3 ~6 ~-1 ~0 spruce_planks",
          base + 'summon marker ~ ~1.1 ~-2 {Tags:["basecenter"]}']
    for z, y, row in BASE:
        for i, b in enumerate(row.split()):
            if b != "air":
                c.append(base + f"setblock ~{i - 6} ~{y} ~{z} {b}")
    # Block samples
    c += [on(-26, 0, "summon marker ~ ~ ~ {Tags:[\"wall\"]}")]
    wall = "execute at @e[type=marker,tag=wall,limit=1] run "
    c += [wall + "fill ~-7 ~ ~-1 ~7 ~9 ~9 air", wall + "fill ~-7 ~-1 ~-1 ~7 ~-1 ~9 grass_block"]
    for i, b in enumerate(BLOCKS):
        x, y = -5 + i % 5 * 2, 6 - i // 5 * 2
        c.append(wall + f"fill ~{x} ~{y} ~-1 ~{x + 1} ~{y + 1} ~-1 {b}")
    c.append(wall + "summon marker ~ ~3 ~-1 {Tags:[\"samples\"]}")
    for slot, item in enumerate(("netherite_sword", "end_crystal 64", "obsidian 64", "ender_pearl 16",
                                 "respawn_anchor 64", "glowstone 64", "golden_apple 64", "netherite_pickaxe",
                                 "totem_of_undying")):
        c.append(f"item replace entity @a hotbar.{slot} with {item}")
    return c


OFFHAND = "item replace entity @a weapon.offhand with totem_of_undying"
SWORD, HOLD = ("item replace entity @a hotbar.0 with " + x for x in ("netherite_sword", "end_crystal 64"))
AT_FIGHT = look(0.5, 3, "fight")
STAGES = [
    ("world", 50, [OFFHAND, on(0, 14, "fill ~-1 ~11 ~-1 ~1 ~11 ~1 barrier"), look(0, 14, "far", 12)]),
    ("arena", 50, [look(2, 2, "fight"), HOLD]),
    ("crystal", 50, [look(1, 0, "fight"), SWORD]),
    ("anchors", 50, [look(-2, 1, "anchor")]),
    ("ores", 50, ["execute at @e[type=marker,tag=pit,limit=1] run tp @a ~ ~-11 ~1 facing entity "
                  "@e[type=marker,tag=ores,limit=1] feet"]),
    ("samples", 50, ["execute at @e[type=marker,tag=wall,limit=1] run tp @a ~ ~ ~7 facing entity "
                     "@e[type=marker,tag=samples,limit=1] feet"]),
    ("base", 50, ["execute at @e[type=marker,tag=base,limit=1] run fill ~-1 ~1 ~3 ~1 ~1 ~5 barrier",
                  "execute at @e[type=marker,tag=base,limit=1] run tp @a ~ ~2 ~3.4 facing entity "
                  "@e[type=marker,tag=basecenter,limit=1] feet"]),
    ("night", 50, [AT_FIGHT, "scoreboard players set #dark t 1", "time set 18000"]),
    ("floorfire", 50, ["scoreboard players set #dark t 0", on(1, 0, "setblock ~ ~ ~ fire"), on(2, 0, "setblock ~ ~ ~ fire"),
                       on(-1, 1, "setblock ~ ~ ~ fire")]),
    ("burning", 50, ["effect give @a fire_resistance 30 1 true", "execute at @p run setblock ~ ~ ~ fire"]),
    ("clear", 50, ["execute at @p run fill ~-4 ~-2 ~-4 ~4 ~2 ~2 air replace fire", "effect clear @a", OFFHAND]),
    ("charge", 40, ["execute at @a run playsound block.respawn_anchor.charge block @a ~ ~ ~"]),
    ("pop", 60, ["damage @p 100 generic"]),
    ("blast", 50, ["effect clear @a", OFFHAND, "gamemode creative @a",
                   "damage @e[type=end_crystal,sort=nearest,limit=1] 1 generic"]),
]


# ---- run -----------------------------------------------------------------------------------------------------

def main(version, pack, out, display="77", seed="7", only=""):
    out = Path(out).resolve()
    shutil.rmtree(out, ignore_errors=True)
    game_dir = out / "game"
    v, info = Vanilla(version), version_info(version)
    game = json.loads(v.zip.read("version.json"))
    libs = libraries(info)
    with ThreadPoolExecutor(24) as ex:
        list(ex.map(fetch, libs + assets(info)))

    if only:
        STAGES[:] = [s for s in STAGES if s[0] in only.split(",")]
    write_world(game_dir / "saves/cryo", version, game, int(seed))
    packs = ["vanilla"]
    if pack != "none":
        (game_dir / "resourcepacks").mkdir()
        shutil.copy(pack, game_dir / "resourcepacks")
        packs.append("file/" + Path(pack).name)
    (game_dir / "options.txt").write_text("\n".join([
        f"version:{game['world_version']}", f"resourcePacks:{json.dumps(packs)}", "onboardAccessibility:false",
        "tutorialStep:none", "pauseOnLostFocus:false", "narrator:0", "renderDistance:9", "simulationDistance:5",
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
            offs = (0.35, 0.8, 1.3) if n in ("pop", "blast") else (1.9,)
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
