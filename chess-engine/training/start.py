"""One-stop training on your own graphics card. Started by train-on-this-pc.bat.

1. Learns from Leela Chess Zero's published self-play games (about one night).
2. Then teaches itself for as long as you let it run, keeping only versions that win.

It can be closed at any time; running it again continues where it stopped.
"""
import argparse
import glob
import json
import os
import re
import shutil
import subprocess
import sys
import threading
import time
from concurrent.futures import ThreadPoolExecutor

import torch

from data import HERE
from export import export
from model import PLANES, NovaNet
from rl import tool
from train import Muon

SOURCE = "https://storage.lczero.org/files/training_data/test80/"
SIZES = [(192, 15), (192, 12), (128, 10)]  # largest that can learn enough in the time given
VALIDATION = os.path.join(HERE, "..", "weights", "validation.dat")
INCLUDED = os.path.join(HERE, "..", "weights", "nova.pt")


def download(url, path, size=0, stop=None):
    """Fetches url into path with curl (part of Windows), continuing where it left off.

    Leela's server refuses about one request in fifteen, so failures are retried for a while."""
    problem = ""
    for attempt in range(25 if size else 10):
        if attempt and not stop:
            say(f"  No answer from Leela's server, trying again... ({problem})")
        if attempt and (stop.wait if stop else time.sleep)(min(3 * attempt, 30)):
            return
        if size and os.path.exists(path) and os.path.getsize(path) > size:
            os.remove(path)
        if not size or not os.path.exists(path) or os.path.getsize(path) < size:
            cmd = ["curl", "-sSfL", "-A", "nova-chess-trainer/1.0", "--connect-timeout", "30", "--speed-limit", "1000", "--speed-time", "60", "-o", path]
            p = subprocess.Popen(cmd + (["-C", "-"] if size else []) + [url], stderr=subprocess.PIPE, text=True, errors="replace")
            while p.poll() is None:
                if stop and stop.is_set():
                    p.kill()
                time.sleep(0.2)
            problem = p.stderr.read().strip() or f"curl error {p.returncode}"
            if stop and stop.is_set():
                return
            if p.returncode:
                continue
        if not size or os.path.getsize(path) == size:
            return
    raise SystemExit(f"\nLeela's server could not be reached after many tries. Run this again later; finished parts are kept.\nDetails: {problem}")


def say(text=""):
    print(text, flush=True)


def run(script, *args):
    subprocess.run([sys.executable, "-W", "ignore", os.path.join(HERE, script), *map(str, args)], check=True)


def keep_awake():
    if os.name == "nt":  # stop Windows from sleeping while this window is open; the screen may still turn off
        import ctypes
        ctypes.windll.kernel32.SetThreadExecutionState(0x80000001)


def training_speed(channels, blocks, device, batch=1024, seconds=6):
    """Positions per second for a full training step."""
    net = NovaNet(channels, blocks).to(device, memory_format=torch.channels_last)
    opt = Muon([p for p in net.parameters() if p.ndim >= 2], lr=1e-4)
    x = torch.rand(batch, PLANES, 8, 8, device=device).to(memory_format=torch.channels_last)

    def step():
        with torch.autocast(device, torch.bfloat16):
            p, w, m = net(x)
            loss = p.float().pow(2).mean() + w.float().pow(2).mean() + m.float().mean()
        loss.backward()
        opt.step()
        opt.zero_grad(set_to_none=True)
        return loss.item()  # waits for the graphics card

    step(), step()
    t, n = time.time(), 0
    while time.time() - t < seconds:
        step()
        n += 1
    return n * batch / (time.time() - t)


def make_plan(a, device):
    say("Measuring how fast this PC can train...")
    for channels, blocks in [(a.channels, a.blocks)] if a.channels else SIZES:
        speed = training_speed(channels, blocks, device)
        say(f"  {blocks} blocks x {channels} channels: {speed:,.0f} positions/s")
        if speed * a.hours * 3600 >= 60e6:
            break
    # real training is a little slower than the measurement; more than 2.5 passes over the games stops helping
    samples = max(1e6, min(0.85 * speed * a.hours * 3600, a.archives * 4.0e6 * 2.5)) if not a.samples else a.samples
    return dict(channels=channels, blocks=blocks, samples=samples)


def fetch_games(folder, count):
    """Downloads archives four at a time, converts each, and deletes the download."""
    os.makedirs(folder, exist_ok=True)
    if len(glob.glob(os.path.join(folder, "training-*.bin"))) >= count:
        return
    say("Fetching the list of Leela's games...")
    listing = os.path.join(folder, "list.html")
    download(SOURCE, listing)
    with open(listing, encoding="utf-8", errors="replace", newline="") as f:
        page = f.read()
    os.remove(listing)
    found = re.findall(r'href="(training-run1-test80-20250[1-8]\d\d-\d{4}\.tar)">.*?(\d+)\s*[\r\n]', page)
    names = [(n, int(size)) for n, size in found if 650e6 < int(size) < 1000e6]
    if len(names) < count:
        raise SystemExit("The list of games could not be read. Please try again later.")
    wanted = [names[i * len(names) // count] for i in range(count)]
    ready = {n for n, _ in wanted if os.path.exists(os.path.join(folder, n.replace(".tar", ".bin")))}
    stop = threading.Event()

    def one(job):
        name, size = job
        tar = os.path.join(folder, name)
        download(SOURCE + name, tar, size, stop)
        if stop.is_set():
            return
        with convert_lock:  # needs a few GB of memory, so one at a time
            subprocess.run([tool("convert"), tar, tar.replace(".tar", ".bin"), "1.0", str(size)], check=True, stdout=subprocess.DEVNULL)
        ready.add(name)
        os.remove(tar)

    convert_lock = threading.Lock()

    def progress():
        done = 0
        for n, size in wanted:
            try:
                done += size if n in ready else os.path.getsize(os.path.join(folder, n))
            except OSError:
                pass  # not started
        return done

    total, start, before = sum(size for _, size in wanted), time.time(), progress()
    say(f"Downloading {(total - before) / 1e9:.1f} GB of games.")
    with ThreadPoolExecutor(4) as pool:
        jobs = [pool.submit(one, j) for j in wanted if j[0] not in ready]
        try:
            while not all(j.done() for j in jobs):
                time.sleep(1)
                have = progress()
                speed = (have - before) / (time.time() - start)
                left = f"about {max(0, total - have) / speed / 60:.0f} min left" if speed > 1e4 else "waiting for the server"
                print(f"\r  {have / 1e9:.2f} of {total / 1e9:.1f} GB, {speed / 1e6:.1f} MB/s, {left}, {len(ready)}/{count} archives ready      ", end="", flush=True)
                if any(j.done() and j.exception() for j in jobs):
                    break
        finally:
            stop.set()
    say()
    for j in jobs:
        j.result()


def install(checkpoint):
    """Makes this network the one the Nova Chess app plays with."""
    onnx = os.path.join(HERE, "..", "weights", "nova.onnx")
    small = onnx.replace(".onnx", "-int8.onnx")
    export(checkpoint, onnx)
    run("quantize.py", onnx, small, "--data", VALIDATION)
    app = os.path.join(os.environ.get("LOCALAPPDATA", ""), "Programs", "nova-chess", "resources", "engine")
    if os.path.isdir(app):
        try:
            shutil.copy(onnx, app), shutil.copy(small, app)
            say("The Nova Chess app now uses this network. Restart the app if it is open.")
        except OSError as e:
            say(f"Could not update the Nova Chess app ({e}). Close it and run this again.")
    else:
        say("Nova Chess is not installed on this PC; the new network is in the weights folder.")


def self_play(out, *start, anchor=None, rounds=0):
    say("\nTeaching itself: it plays its own games, learns from them, and keeps a new version only if it wins.")
    best = os.path.join(out, "best.pt")
    n = 0
    while not rounds or n < rounds:
        before = os.path.getmtime(best) if os.path.exists(best) else 0
        run("rl.py", *start, "--out", out, "--rounds", 1, *EXTRA, *(["--anchor", anchor] if anchor else []))
        n += 1
        if os.path.getmtime(best) != before:
            install(best)


if __name__ == "__main__":
    ap = argparse.ArgumentParser(allow_abbrev=False)
    ap.add_argument("--mode", choices=["bigger", "included", "zero"], help="skip the menu")
    ap.add_argument("--hours", type=float, default=8, help="length of the first stage")
    ap.add_argument("--archives", type=int, default=16, help="game archives to download, about 0.8 GB each")
    ap.add_argument("--channels", type=int)
    ap.add_argument("--blocks", type=int, default=10)
    ap.add_argument("--samples", type=float, default=0)
    ap.add_argument("--rounds", type=int, default=0, help="stop after this many self-play rounds")
    ap.add_argument("--allow-cpu", action="store_true")
    a, EXTRA = ap.parse_known_args()
    os.chdir(HERE)
    keep_awake()
    if torch.cuda.is_available():
        device = "cuda"
        say(f"Graphics card: {torch.cuda.get_device_name(0)}, {torch.cuda.get_device_properties(0).total_memory / 1e9:.0f} GB")
    elif a.allow_cpu:
        device = "cpu"
    else:
        raise SystemExit("No NVIDIA graphics card was found. Update the NVIDIA driver, restart, and try again.")
    os.makedirs("runs", exist_ok=True)
    state = os.path.join("runs", "plan.json")
    plan = json.load(open(state)) if os.path.exists(state) else {}
    if not plan:
        mode = a.mode
        while not mode:
            say("\n  1  Train a bigger, stronger network: one night on Leela's games, then it teaches itself (recommended)")
            say("  2  Keep improving the included small network by self-play")
            say("  3  Start from random moves and use only its own games (weeks before it plays well)")
            mode = {"": "bigger", "1": "bigger", "2": "included", "3": "zero"}.get(input("\nChoose 1, 2 or 3 and press Enter [1]: ").strip())
        if mode == "bigger" and not a.allow_cpu and shutil.disk_usage(".").free < (a.archives * 1.3 + 5) * 1e9:
            raise SystemExit(f"Please free up some space: this needs about {a.archives * 1.3 + 5:.0f} GB on this drive.")
        plan = dict(mode=mode, archives=a.archives, **(make_plan(a, device) if mode != "included" else {}))
        with open(state, "w") as f:
            json.dump(plan, f)
    if plan["mode"] == "bigger":
        main, games = os.path.join("runs", "main"), os.path.join("runs", "games")
        done = os.path.join(main, "done")
        fetch_games(games, plan["archives"])
        pattern = os.path.join(games, "training-*.bin")
        if not os.path.exists(done):
            say(f"\nTraining {plan['blocks']} blocks x {plan['channels']} channels on {plan['samples'] / 1e6:,.0f} million positions.")
            run("train.py", "--data", pattern, "--val", VALIDATION, "--out", main, "--samples", plan["samples"], "--channels", plan["channels"], "--blocks", plan["blocks"])
            install(os.path.join(main, "checkpoint.pt"))
            open(done, "w").close()
        self_play(os.path.join("runs", "rl"), "--init", os.path.join(main, "checkpoint.pt"), anchor=pattern, rounds=a.rounds)
    elif plan["mode"] == "included":
        self_play(os.path.join("runs", "rl"), "--init", INCLUDED, rounds=a.rounds)
    else:
        self_play(os.path.join("runs", "zero"), "--from-zero", "--channels", plan["channels"], "--blocks", plan["blocks"], rounds=a.rounds)
