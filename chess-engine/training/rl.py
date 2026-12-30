"""Self-play reinforcement learning, AlphaZero style.

Each round the best network plays itself, a copy trains on those games, and the copy
takes over only if it wins a match against the old one.

    python rl.py --init runs/main/checkpoint.pt --out runs/rl --anchor "data/*.bin"
    python rl.py --from-zero --out runs/zero        # no outside games at all
"""
import argparse
import glob
import json
import os
import shutil
import subprocess
import sys
import time

import numpy as np
import torch

from data import HERE, RECORD
from export import export
from model import NovaNet


def tool(name):
    exe = name + (".exe" if os.name == "nt" else "")
    for d in (os.environ.get("NOVA_BIN_DIR", ""), os.path.join(HERE, "..", "engine", "build")):
        if d and os.path.exists(os.path.join(d, exe)):
            return os.path.abspath(os.path.join(d, exe))
    raise FileNotFoundError(f"{exe} not found; build the engine first (see README)")


def play(*args):
    out = subprocess.run([tool("selfplay"), *map(str, args)], check=True, stdout=subprocess.PIPE, text=True).stdout
    return json.loads(out.strip().splitlines()[-1])


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--init", help="checkpoint to start from")
    ap.add_argument("--from-zero", action="store_true", help="start from random weights")
    ap.add_argument("--out", required=True)
    ap.add_argument("--anchor", help="extra records mixed into training to prevent forgetting")
    ap.add_argument("--selfplay-share", type=float, default=0.4, help="share of each batch from self-play when --anchor is used")
    ap.add_argument("--rounds", type=int, default=1000000)
    ap.add_argument("--games", type=int, default=1000)
    ap.add_argument("--nodes", type=int, default=200, help="searched positions for recorded moves")
    ap.add_argument("--parallel", type=int, default=128)
    ap.add_argument("--window", type=int, default=20, help="rounds of games kept for training")
    ap.add_argument("--samples", type=float, default=0, help="training positions per round; 0 = 8x new positions")
    ap.add_argument("--lr", type=float, default=0.004)
    ap.add_argument("--match-games", type=int, default=200)
    ap.add_argument("--match-nodes", type=int, default=100)
    ap.add_argument("--accept", type=float, default=0.5, help="match score the new network must exceed")
    ap.add_argument("--channels", type=int, default=96)
    ap.add_argument("--blocks", type=int, default=8)
    a = ap.parse_args()
    os.makedirs(os.path.join(a.out, "games"), exist_ok=True)
    best_pt, best_onnx = os.path.join(a.out, "best.pt"), os.path.join(a.out, "best.onnx")
    cand_onnx, cand_dir = os.path.join(a.out, "candidate.onnx"), os.path.join(a.out, "candidate")
    log = os.path.join(a.out, "log.jsonl")
    if not os.path.exists(best_pt):
        if a.from_zero:
            net = NovaNet(a.channels, a.blocks)
            ck = dict(config=net.config, model=net.state_dict(), ema=net.state_dict())
        elif a.init:
            src = torch.load(a.init, map_location="cpu", weights_only=True)
            ck = dict(config=src["config"], model=src["ema"], ema=src["ema"])
        else:
            ap.error("give --init or --from-zero")
        torch.save(ck, best_pt)
        export(best_pt, best_onnx)
    done = sum(1 for _ in open(log)) if os.path.exists(log) else 0
    for r in range(done, done + a.rounds):
        t = time.time()
        raw, shard = os.path.join(a.out, "raw.tmp"), os.path.join(a.out, "games", f"round{r:05d}.bin")
        print(f"Round {r + 1}: playing {a.games} games against itself...", flush=True)
        stats = play("train", best_onnx, raw, a.games, a.nodes, 1000 + r, a.parallel)
        rec = np.fromfile(raw, np.uint8).reshape(-1, RECORD)
        np.random.default_rng(r).shuffle(rec)
        rec.tofile(shard)
        os.remove(raw)
        for old in sorted(glob.glob(os.path.join(a.out, "games", "round*.bin")))[: -a.window]:
            os.remove(old)
        t_play = time.time() - t
        shutil.rmtree(cand_dir, ignore_errors=True)
        own = os.path.join(a.out, "games", "round*.bin")
        data = [f"{own}@{a.selfplay_share}", a.anchor] if a.anchor else [own]
        samples = a.samples or max(200 * 1024, 8 * len(rec))
        subprocess.run([sys.executable, os.path.join(HERE, "train.py"), "--data", *data, "--out", cand_dir, "--init", best_pt, "--samples", str(samples),
                        "--lr", str(a.lr), "--adam-lr", str(a.lr / 10), "--warmup", "30", "--ema", "0.99", "--save-minutes", "1000", "--seed", str(r)], check=True)
        t_train = time.time() - t - t_play
        print(f"Round {r + 1}: {a.match_games}-game match, new version against the old one...", flush=True)
        cand_pt = os.path.join(cand_dir, "checkpoint.pt")
        export(cand_pt, cand_onnx)
        m = play("match", cand_onnx, best_onnx, a.match_games, a.match_nodes, 500000 + r, min(a.match_games, a.parallel))
        accepted = m["score"] > a.accept
        if accepted:
            os.replace(cand_pt, best_pt)
            os.replace(cand_onnx, best_onnx)
        line = dict(round=r, accepted=accepted, **m, positions=stats["positions"], draws_selfplay=stats["draws"], seconds_play=round(t_play),
                    seconds_train=round(t_train), seconds_match=round(time.time() - t - t_play - t_train))
        with open(log, "a") as f:
            f.write(json.dumps(line) + "\n")
        print(f"Round {r + 1}: new version {'KEPT' if accepted else 'rejected'}: {m['wins']} wins, {m['draws']} draws, {m['losses']} losses ({m['elo']:+.0f} Elo)\n", flush=True)
