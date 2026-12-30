"""Publishes a training checkpoint as the current network in weights/ (PyTorch, ONNX and int8).

    python snapshot.py runs/main/checkpoint.pt --data "data/*.bin"
"""
import argparse
import os
import subprocess
import sys

import torch

from data import HERE
from export import export

if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("checkpoint")
    ap.add_argument("--data", required=True, help="records used to calibrate the int8 version")
    a = ap.parse_args()
    out = os.path.join(HERE, "..", "weights")
    os.makedirs(out, exist_ok=True)
    ck = torch.load(a.checkpoint, map_location="cpu", weights_only=True)
    torch.save(dict(config=ck["config"], ema=ck["ema"]), os.path.join(out, "nova.pt"))
    print("largest export difference", export(os.path.join(out, "nova.pt"), os.path.join(out, "nova.onnx")))
    subprocess.run([sys.executable, "-W", "ignore", os.path.join(HERE, "quantize.py"), os.path.join(out, "nova.onnx"), os.path.join(out, "nova-int8.onnx"), "--data", a.data], check=True)
