# Nova Chess

A chess engine in the style of AlphaZero and Leela: a neural network looks at the board and
suggests moves and a winning chance, and a tree search uses those opinions to look ahead.
It has no hand-written chess knowledge beyond the rules.

| Folder | What it is |
|---|---|
| `engine/` | C++: rules, search, UCI interface, self-play generator |
| `training/` | Python: the network, the trainer, the self-play learning loop, strength tests |
| `app/` | Electron: a simple board to play against the engine |
| `scripts/` | Builds for Windows and Linux |
| `weights/` | The current network |

## Play

Run the Windows installer. The engine measures your graphics card and
your processor at start-up and uses whichever is faster. `nova.exe` in the install folder
(`resources/engine`) also speaks UCI, so it works in Arena, Cute Chess, Banksia and similar programs.

## Build

```bash
scripts/build-linux.sh                       # engine, trainer library, self-play tools, rules test
scripts/build-windows.sh weights/nova.onnx   # Windows installer and training kit, built on Linux
engine/build/test_search weights/nova.onnx   # search tests
```

## Train on a Windows PC with an NVIDIA card

Extract `nova-training-windows.zip` and double-click `train-on-this-pc.bat`. It installs everything it needs
inside its own folder, measures the graphics card, picks the largest network that card can train in about
8 hours, downloads recorded games, trains, and then keeps teaching itself. Close the window to stop and run it
again to continue. Improved networks are copied into the Nova Chess app automatically.
Build the zip with `scripts/build-training-kit.sh <validation-records>`.

## Train by hand

```bash
pip install torch numpy onnx onnxruntime python-chess
cd training
```

**Learn from its own games.** Each round the best network plays itself, a copy trains on those
games, and the copy takes over only if it beats the old one in a match. Stop and restart it whenever you like.

```bash
python rl.py --init ../weights/nova.pt --out runs/rl     # continue from the current network
python rl.py --from-zero --out runs/zero                 # start from random moves, no outside games
```

An NVIDIA graphics card is used automatically for training. For a bigger, stronger network on a good
card, use for example `--from-zero --channels 192 --blocks 15`.

**Learn from recorded games.** `engine/build/convert game-archive.tar out.bin 0.6 1` turns Leela Chess Zero
training archives into Nova's format, then:

```bash
python train.py --data "data/*.bin" --out runs/main --samples 30e6
python export.py runs/main/checkpoint.pt ../weights/nova.onnx
python quantize.py ../weights/nova.onnx ../weights/nova-int8.onnx --data "data/*.bin"   # faster on processors
```

**Measure strength** against Stockfish at a chosen rating:

```bash
python versus.py --engine ../engine/build/nova --weights ../weights/nova.onnx --elo 2500 --games 100 --nodes 800
```

## How it works

- **Network**: 8 residual blocks of 96 channels with squeeze-and-excitation (1.7M parameters). Outputs a
  probability for every move, win/draw/loss chances, and the expected number of moves left.
- **Input**: 60 planes: the last three positions, castling, en passant, repetition, the fifty-move clock,
  and which squares each piece type attacks. The trainer and the engine share the same C++ encoder.
- **Search**: PUCT with batched evaluation, proof of forced wins and losses, tree reuse between moves,
  an evaluation cache, and early stopping once no other move can catch up.

## Credits

The first version of the network was trained on self-play games published by the
[Leela Chess Zero](https://lczero.org) project under the
[Open Database License](https://opendatacommons.org/licenses/odbl/1.0/).
Uses ONNX Runtime and DirectML (Microsoft), chess.js (Jeff Hlywa) and piece drawings by Colin M.L. Burnett.
