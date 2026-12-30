"""Trains the network. Resumable; checkpoints keep a smoothed (EMA) copy used for play.

    python train.py --data "data/*.bin" --out runs/main --samples 25e6
"""
import argparse
import copy
import json
import math
import os
import time

import numpy as np
import torch
import torch.nn.functional as F

from data import Stream, make_batch, RECORD
from model import NovaNet


class Muon(torch.optim.Optimizer):
    """SGD with orthogonalised momentum, for convolution and matrix weights."""

    def __init__(self, params, lr=0.02, momentum=0.95, weight_decay=0.0):
        super().__init__(params, dict(lr=lr, momentum=momentum, weight_decay=weight_decay))

    @staticmethod
    def orthogonalize(g):
        x = g.flatten(1)
        flip = x.shape[0] > x.shape[1]
        x = x.T if flip else x
        x = x / (x.norm() + 1e-7)
        for _ in range(5):  # Newton-Schulz iteration towards the nearest orthogonal matrix
            a = x @ x.T
            b = -4.7750 * a + 2.0315 * (a @ a)
            x = 3.4445 * x + b @ x
        return (x.T if flip else x).reshape(g.shape)

    @torch.no_grad()
    def step(self):
        for group in self.param_groups:
            for p in group["params"]:
                if p.grad is None:
                    continue
                buf = self.state[p].setdefault("m", torch.zeros_like(p))
                buf.mul_(group["momentum"]).add_(p.grad)
                u = self.orthogonalize(p.grad + group["momentum"] * buf)
                rows, cols = p.shape[0], p[0].numel()
                p.mul_(1 - group["lr"] * group["weight_decay"])
                p.add_(u, alpha=-group["lr"] * max(1, rows / cols) ** 0.5)


def losses(net, b, q_mix):
    policy, wdl, moves = net(b["planes"])
    policy, wdl, moves = policy.float(), wdl.float(), moves.float()
    legal = b["idx"] >= 0
    logits = policy.gather(1, b["idx"].clamp(min=0)).masked_fill(~legal, -1e9)
    logp = F.log_softmax(logits, 1)
    t = b["target"]
    entropy = -(t * t.clamp(min=1e-9).log()).sum(1).mean()
    lp = -(t * logp.masked_fill(~legal, 0)).sum(1).mean()
    # value target: blend of the search's opinion and how the game actually ended
    d = b["d"].clamp(0, 1)
    q = torch.maximum(torch.minimum(b["q"], 1 - d), d - 1)
    search = torch.stack([(1 - d + q) / 2, d, (1 - d - q) / 2], 1)
    r = b["result"]
    game = torch.stack([(r > 0).float(), (r == 0).float(), (r < 0).float()], 1)
    lv = -((q_mix * search + (1 - q_mix) * game) * F.log_softmax(wdl, 1)).sum(1).mean()
    lm = F.huber_loss(moves[:, 0], b["plies"].clamp(max=300) / 100, delta=0.2)
    with torch.no_grad():
        top = (logits.argmax(1) == t.argmax(1)).float().mean()
        p = wdl.softmax(1)
        mse = (p[:, 0] - p[:, 2] - b["q"]).pow(2).mean()
    return lp + 1.0 * lv + 0.5 * lm, dict(policy_kl=lp - entropy, top1=top, value=lv, q_mse=mse, moves=lm)


@torch.no_grad()
def evaluate(net, batches, q_mix):
    net.eval()
    tot = {}
    for b in batches:
        with torch.autocast("cpu", torch.bfloat16, enabled=AMP and DEVICE == "cpu"):
            _, m = losses(net, {k: v.to(DEVICE) for k, v in b.items()}, q_mix)
        for k, v in m.items():
            tot[k] = tot.get(k, 0) + float(v) / len(batches)
    return tot


def save(path, **ck):
    torch.save(ck, path + ".tmp")
    os.replace(path + ".tmp", path)


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--data", nargs="+", required=True)
    ap.add_argument("--val", help="held-out record file; default: none")
    ap.add_argument("--out", required=True)
    ap.add_argument("--init", help="start from this checkpoint's weights (new schedule)")
    ap.add_argument("--channels", type=int, default=96)
    ap.add_argument("--blocks", type=int, default=8)
    ap.add_argument("--batch", type=int, default=1024)
    ap.add_argument("--samples", type=float, default=25e6, help="length of the learning-rate schedule")
    ap.add_argument("--lr", type=float, default=0.02)
    ap.add_argument("--adam-lr", type=float, default=2e-3)
    ap.add_argument("--opt", default="muon", choices=["muon", "adam"])
    ap.add_argument("--warmup", type=int, default=200)
    ap.add_argument("--q-mix", type=float, default=0.7)
    ap.add_argument("--ema", type=float, default=0.999)
    ap.add_argument("--save-minutes", type=float, default=5)
    ap.add_argument("--max-seconds", type=float, default=0, help="stop early after this long (it can be resumed)")
    ap.add_argument("--threads", type=int, default=0)
    ap.add_argument("--seed", type=int, default=1)
    ap.add_argument("--refresh", action="store_true", help="pick up new data shards while running")
    a = ap.parse_args()
    if a.threads:
        torch.set_num_threads(a.threads)
    os.makedirs(a.out, exist_ok=True)
    DEVICE = "cuda" if torch.cuda.is_available() else "cpu"
    AMP = True
    torch.manual_seed(a.seed)
    torch.backends.cudnn.benchmark = True
    ckpt = os.path.join(a.out, "checkpoint.pt")
    ck = torch.load(ckpt, map_location="cpu", weights_only=True) if os.path.exists(ckpt) else None
    if ck:
        net = NovaNet(**ck["config"])
        net.load_state_dict(ck["model"])
    elif a.init:
        src = torch.load(a.init, map_location="cpu", weights_only=True)
        net = NovaNet(**src["config"])
        net.load_state_dict(src["ema"])
    else:
        net = NovaNet(a.channels, a.blocks)
    net = net.to(DEVICE, memory_format=torch.channels_last)
    ema = copy.deepcopy(net).eval()
    if ck:
        ema.load_state_dict(ck["ema"])
    matrices = [p for p in net.parameters() if p.ndim >= 2]
    rest = [p for p in net.parameters() if p.ndim < 2]
    if a.opt == "muon":
        opts = [Muon(matrices, lr=a.lr, weight_decay=0.01), torch.optim.AdamW(rest, lr=a.adam_lr, weight_decay=0)]
    else:
        opts = [torch.optim.AdamW([dict(params=matrices, weight_decay=0.01), dict(params=rest, weight_decay=0)], lr=a.adam_lr)]
    base = [[g["lr"] for g in o.param_groups] for o in opts]
    step = 0
    if ck:
        step = ck["step"]
        for o, s in zip(opts, ck["opts"]):
            o.load_state_dict(s)
    total = int(a.samples / a.batch)
    n = sum(p.numel() for p in net.parameters())
    print(f"{net.config} {n/1e6:.2f}M parameters on {DEVICE}, step {step}/{total}", flush=True)
    val = []
    if a.val:
        rec = np.fromfile(a.val, np.uint8).reshape(-1, RECORD)[:16384]
        val = [make_batch(rec[i:i + 1024], False, 0) for i in range(0, len(rec) - 1023, 1024)]
    net.train()
    stream = iter(Stream(a.data, a.batch, seed=a.seed + step, workers=3 if DEVICE == "cuda" else 1, refresh=a.refresh))
    start = t0 = last_save = time.time()
    s0, acc = step, {}

    def checkpoint():
        save(ckpt, config=net.config, model=net.state_dict(), ema=ema.state_dict(), opts=[o.state_dict() for o in opts], step=step)
        line = dict(step=step, samples=step * a.batch, minutes=round((time.time() - start) / 60, 1))
        if val:
            line.update({"val_" + k: round(v, 4) for k, v in evaluate(ema, val, a.q_mix).items()})
        with open(os.path.join(a.out, "log.jsonl"), "a") as f:
            f.write(json.dumps(line) + "\n")
        print("saved", json.dumps(line), flush=True)

    while step < total:
        b = next(stream)
        frac = min(1, (step + 1) / a.warmup) * (0.02 + 0.98 * 0.5 * (1 + math.cos(math.pi * step / total)))
        for o, bs in zip(opts, base):
            for g, lr in zip(o.param_groups, bs):
                g["lr"] = lr * frac
        b = {k: v.to(DEVICE) for k, v in b.items()}
        b["planes"] = b["planes"].contiguous(memory_format=torch.channels_last)
        with torch.autocast(DEVICE, torch.bfloat16, enabled=AMP):
            loss, m = losses(net, b, a.q_mix)
        loss.backward()
        torch.nn.utils.clip_grad_norm_(net.parameters(), 10.0)
        for o in opts:
            o.step()
            o.zero_grad(set_to_none=True)
        if not math.isfinite(loss.item()):
            raise SystemExit(f"loss became {loss.item()} at step {step}")
        step += 1
        with torch.no_grad():
            decay = min(a.ema, (1 + step) / (10 + step))
            for e, p in zip(ema.state_dict().values(), net.state_dict().values()):
                e.lerp_(p, 1 - decay) if e.is_floating_point() else e.copy_(p)
        for k, v in m.items():
            acc[k] = acc.get(k, 0) + v.item()
        if step % 100 == 0:
            now = time.time()
            stats = " ".join(f"{k} {v/(step-s0):.4f}" for k, v in acc.items())
            speed = (step - s0) * a.batch / (now - t0)
            print(f"step {step}/{total} {stats} | {speed:.0f} pos/s, {(total-step)*a.batch/speed/3600:.1f} h left", flush=True)
            t0, s0, acc = now, step, {}
        if time.time() - last_save > a.save_minutes * 60:
            checkpoint()
            last_save = t0 = time.time()
            s0, acc = step, {}
        if a.max_seconds and time.time() - start > a.max_seconds:
            break
    checkpoint()
