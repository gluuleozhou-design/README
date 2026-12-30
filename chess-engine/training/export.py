"""Exports a checkpoint to ONNX for the C++ engine and checks that both agree.

    python export.py runs/main/checkpoint.pt nova.onnx
"""
import sys

import numpy as np
import onnxruntime as ort
import torch

from model import PLANES, load_net


def export(ckpt, out):
    net = load_net(ckpt)
    x = torch.rand(4, PLANES, 8, 8)
    names = dict(input_names=["planes"], output_names=["policy", "wdl", "moves"])
    torch.onnx.export(net, (x,), out, opset_version=17, dynamo=False, dynamic_axes={n: {0: "batch"} for n in ("planes", "policy", "wdl", "moves")}, **names)
    sess = ort.InferenceSession(out, providers=["CPUExecutionProvider"])
    for n in (1, 7):
        y = torch.rand(n, PLANES, 8, 8)
        with torch.no_grad():
            want = net(y)
        got = sess.run(None, {"planes": y.numpy()})
        err = max(float(np.abs(a.numpy() - b).max()) for a, b in zip(want, got))
        assert err < 1e-2, f"ONNX output differs by {err}"
    return err


if __name__ == "__main__":
    print(f"exported {sys.argv[2]}, max difference {export(sys.argv[1], sys.argv[2]):.2e}")
