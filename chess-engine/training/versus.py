"""Measures the engine against another UCI engine such as Stockfish.

    python versus.py --engine ../engine/build/nova --weights nova.onnx --opponent stockfish --elo 2500 --games 40 --nodes 800
"""
import argparse
import json
import math
import random
import threading
from concurrent.futures import ThreadPoolExecutor

import chess
import chess.engine
import chess.pgn

OPENINGS = """e4 e5 Nf3 Nc6 Bb5 a6|e4 e5 Nf3 Nc6 Bc4 Bc5|e4 e5 Nf3 Nf6|e4 c5 Nf3 d6 d4 cxd4|e4 c5 Nf3 Nc6 d4 cxd4|e4 c5 Nf3 e6 d4 cxd4|e4 e6 d4 d5 Nc3 Nf6
e4 e6 d4 d5 e5 c5|e4 c6 d4 d5 e5 Bf5|e4 c6 d4 d5 Nc3 dxe4|e4 d5 exd5 Qxd5|e4 d6 d4 Nf6 Nc3 g6|e4 g6 d4 Bg7|d4 d5 c4 e6 Nc3 Nf6|d4 d5 c4 c6 Nf3 Nf6|d4 d5 c4 dxc4
d4 Nf6 c4 e6 Nc3 Bb4|d4 Nf6 c4 e6 Nf3 b6|d4 Nf6 c4 g6 Nc3 Bg7|d4 Nf6 c4 g6 Nc3 d5|d4 Nf6 c4 c5 d5 e6|d4 f5 g3 Nf6|d4 Nf6 Bf4 e6|d4 d5 Bf4 Nf6|c4 e5 Nc3 Nf6|c4 c5 Nf3 Nf6
Nf3 d5 g3 Nf6|e4 Nf6 e5 Nd5|e4 e5 Bc4 Nf6|e4 e5 Nc3 Nf6 f4 d5|e4 c5 c3 d5|e4 c5 Nc3 Nc6 g3 g6|d4 Nf6 c4 e5 dxe5 Ng4|d4 d5 Nc3 Nf6 Bg5 Nbd7|Nf3 Nf6 c4 b6|b3 e5 Bb2 Nc6|f4 d5 Nf3 g6
e4 e5 d4 exd4 Nf3 Nc6|e4 e5 Nf3 d6 d4 exd4|d4 e6 c4 b6"""
OPENINGS = [o.split() for line in OPENINGS.splitlines() for o in line.split("|")]


def elo(s):
    s = min(0.999, max(0.001, s))
    return -400 * math.log10(1 / s - 1)


def play(a, number, local):
    if not hasattr(local, "nova"):
        local.nova = chess.engine.SimpleEngine.popen_uci(a.engine, timeout=60)
        local.nova.configure({"WeightsFile": a.weights, "Device": a.device, "Threads": a.threads, **dict(o.split("=") for o in a.set)})
        local.opp = chess.engine.SimpleEngine.popen_uci(a.opponent, timeout=60)
        local.opp.configure({"Threads": 1, "Hash": 64, **({"UCI_LimitStrength": True, "UCI_Elo": a.elo} if a.elo else {})})
    board = chess.Board()
    for san in OPENINGS[(number // 2) % len(OPENINGS)]:
        board.push_san(san)
    white = number % 2 == 0
    mine = chess.engine.Limit(nodes=a.nodes) if a.nodes else chess.engine.Limit(time=a.time)
    theirs = chess.engine.Limit(nodes=a.opponent_nodes) if a.opponent_nodes else chess.engine.Limit(time=a.opponent_time)
    while not board.is_game_over(claim_draw=True) and board.ply() < 400:
        me = (board.turn == chess.WHITE) == white
        board.push((local.nova if me else local.opp).play(board, mine if me else theirs, game=number).move)
    res = board.result(claim_draw=True)
    score = 0.5 if res in ("1/2-1/2", "*") else float((res == "1-0") == white)
    g = chess.pgn.Game.from_board(board)
    g.headers["White"], g.headers["Black"] = ("Nova", "Opponent") if white else ("Opponent", "Nova")
    return score, str(g)


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--engine", required=True)
    ap.add_argument("--weights", required=True)
    ap.add_argument("--opponent", default="stockfish")
    ap.add_argument("--elo", type=int, default=0, help="limit Stockfish to this rating (0 = full strength)")
    ap.add_argument("--games", type=int, default=40)
    ap.add_argument("--nodes", type=int, default=0)
    ap.add_argument("--time", type=float, default=1.0)
    ap.add_argument("--opponent-time", type=float, default=0.1)
    ap.add_argument("--opponent-nodes", type=int, default=0)
    ap.add_argument("--concurrency", type=int, default=1)
    ap.add_argument("--threads", type=int, default=1)
    ap.add_argument("--device", default="cpu")
    ap.add_argument("--set", nargs="*", default=[], help="extra Name=value engine options")
    ap.add_argument("--pgn")
    a = ap.parse_args()
    local, scores = threading.local(), []
    with ThreadPoolExecutor(a.concurrency) as pool:
        for s, pgn in pool.map(lambda n: play(a, n, local), range(a.games)):
            scores.append(s)
            if a.pgn:
                with open(a.pgn, "a") as f:
                    f.write(pgn + "\n\n")
    n, mean = len(scores), sum(scores) / len(scores)
    se = math.sqrt(sum((s - mean) ** 2 for s in scores) / max(1, n - 1) / n)
    print(json.dumps(dict(opponent_elo=a.elo or "full", games=n, wins=scores.count(1.0), draws=scores.count(0.5), losses=scores.count(0.0), score=round(mean, 3),
                          elo_diff=round(elo(mean)), low=round(elo(mean - 1.96 * se)), high=round(elo(mean + 1.96 * se)))), flush=True)
    import os
    os._exit(0)  # engine processes close with their pipes
