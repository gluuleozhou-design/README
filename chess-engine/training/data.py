"""Streams training records from disk through the C++ encoder."""
import ctypes
import glob
import os
import queue
import re
import threading

import numpy as np
import torch

MAX_MOVES = 112
HERE = os.path.dirname(os.path.abspath(__file__))


def _library():
    name = "nova.dll" if os.name == "nt" else "libnova.so"
    for d in (os.environ.get("NOVA_LIB_DIR", ""), os.path.join(HERE, "..", "engine", "build"), HERE):
        p = os.path.join(d, name)
        if d and os.path.exists(p):
            return ctypes.CDLL(os.path.abspath(p))
    raise FileNotFoundError(f"{name} not found; build the engine first (see README)")


LIB = _library()
PLANES, RECORD = LIB.nova_planes(), LIB.nova_record_size()


def make_batch(records, augment, seed):
    n = len(records)
    planes = np.empty((n, PLANES, 64), np.float32)
    idx = np.empty((n, MAX_MOVES), np.int64)
    target = np.empty((n, MAX_MOVES), np.float32)
    q, d, result, plies = (np.empty(n, np.float32) for _ in range(4))
    p = lambda a: a.ctypes.data_as(ctypes.c_void_p)
    LIB.nova_batch(p(records), n, MAX_MOVES, int(augment), ctypes.c_uint64(seed), p(planes), p(idx), p(target), p(q), p(d), p(result), p(plies))
    width = max(1, int((idx >= 0).sum(1).max()))
    t = torch.from_numpy
    return dict(planes=t(planes).view(n, PLANES, 8, 8), idx=t(idx[:, :width].copy()), target=t(target[:, :width].copy()),
                q=t(q), d=t(d), result=t(result), plies=t(plies))


class Stream:
    """Endless batches drawn from every shard matching the patterns.

    A pattern may end in "@share" (for example "selfplay/*.bin@0.3") to fix its share of
    each batch; the rest is split between the other patterns in proportion to size.

    Shards are already shuffled internally, so sequential reads across all of them
    give well-mixed batches without random disk access.
    """

    def __init__(self, patterns, batch, seed=0, augment=True, workers=1, refresh=False):
        self.patterns = [(m[1], float(m[2])) if (m := re.match(r"(.*)@([0-9.]+)$", p)) else (p, None) for p in patterns]
        self.batch, self.augment, self.refresh = batch, augment, refresh
        self.rng = np.random.default_rng(seed)
        self.shards, self.pos, self.share = {}, {}, {}
        self.lock = threading.Lock()
        self.scan()
        if not self.shards:
            raise FileNotFoundError(f"no training data matches {patterns}")
        self.q = queue.Queue(8)
        for _ in range(workers):
            threading.Thread(target=self.work, daemon=True).start()

    def scan(self):
        for pat, share in self.patterns:
            for f in sorted(glob.glob(pat)):
                if f not in self.shards and os.path.getsize(f) >= RECORD:
                    m = np.memmap(f, np.uint8, "r").reshape(-1, RECORD)
                    self.shards[f], self.pos[f], self.share[f] = m, int(self.rng.integers(len(m))), (pat, share)

    def draw(self):
        names = list(self.shards)
        size = np.array([len(self.shards[n]) for n in names], float)
        w = np.zeros(len(names))
        groups = {g: np.array([self.share[n] == g for n in names]) for g in set(self.share.values())}
        fixed = sum(share for _, share in groups if share is not None)
        free = sum(size[m].sum() for (_, share), m in groups.items() if share is None)
        for (_, share), m in groups.items():
            w[m] = size[m] / size[m].sum() * share if share is not None else size[m] / free * (1 - fixed)
        counts = self.rng.multinomial(self.batch, w / w.sum())
        out = []
        for n, c in zip(names, counts):
            m, s = self.shards[n], self.pos[n]
            take = (s + np.arange(c)) % len(m)
            out.append(np.asarray(m[take]))
            self.pos[n] = (s + int(c)) % len(m)
        return np.concatenate(out)

    def work(self):
        k = 0
        while True:
            with self.lock:
                k += 1
                if self.refresh and k % 200 == 0:
                    self.scan()
                rec, seed = self.draw(), int(self.rng.integers(2**63))
            self.q.put(make_batch(rec, self.augment, seed))

    def __iter__(self):
        while True:
            yield self.q.get()
