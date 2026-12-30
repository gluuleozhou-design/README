"""Makes an int8 copy of an exported network: over twice as fast on processors.

    python quantize.py nova.onnx nova-int8.onnx --data "data/*.bin"

Activations are calibrated on real positions. Weights use 7 bits so that older
processors without VNNI instructions cannot overflow. The accuracy of both
versions is printed; the engine picks the faster one for each PC at start-up.
"""
import argparse
import glob
import os

import numpy as np
import onnx
import onnxruntime as ort
from onnxruntime.quantization import CalibrationDataReader, QuantFormat, QuantType, quantize_static
from onnxruntime.quantization.shape_inference import quant_pre_process

from data import RECORD, make_batch


class Reader(CalibrationDataReader):
    def __init__(self, records):
        self.it = iter([{"planes": make_batch(records[i:i + 64], False, 0)["planes"].numpy()} for i in range(0, len(records), 64)])

    def get_next(self):
        return next(self.it, None)


def accuracy(path, records):
    b = make_batch(records, False, 0)
    s = ort.InferenceSession(path, providers=["CPUExecutionProvider"])
    out = [s.run(None, {"planes": b["planes"][i:i + 256].numpy()}) for i in range(0, len(records), 256)]
    policy, wdl = (np.concatenate([o[k] for o in out]) for k in (0, 1))
    idx, t = b["idx"].numpy(), b["target"].numpy()
    l = np.where(idx >= 0, np.take_along_axis(policy, np.maximum(idx, 0), 1), -1e9)
    l -= l.max(1, keepdims=True)
    logp = l - np.log(np.exp(l).sum(1, keepdims=True))
    v = np.exp(wdl - wdl.max(1, keepdims=True))
    v /= v.sum(1, keepdims=True)
    kl = np.where(t > 0, t * (np.log(np.maximum(t, 1e-9)) - logp), 0).sum(1).mean()
    return dict(policy_kl=round(float(kl), 4), top1=round(float((l.argmax(1) == t.argmax(1)).mean()), 4), q_mse=round(float(((v[:, 0] - v[:, 2] - b["q"].numpy()) ** 2).mean()), 4))


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("source")
    ap.add_argument("target")
    ap.add_argument("--data", required=True)
    a = ap.parse_args()
    rec = np.fromfile(sorted(glob.glob(a.data))[0], np.uint8, count=6144 * RECORD).reshape(-1, RECORD)
    tmp = a.target + ".pre"
    quant_pre_process(a.source, tmp)
    tower = [n.name for n in onnx.load(tmp).graph.node if n.op_type == "Conv" and "tower" in n.name]
    assert tower, "no residual tower found in " + a.source
    quantize_static(tmp, a.target, Reader(rec[:2048]), quant_format=QuantFormat.QDQ, activation_type=QuantType.QUInt8, weight_type=QuantType.QInt8,
                    per_channel=True, reduce_range=True, nodes_to_quantize=tower)
    os.remove(tmp)
    test = rec[2048:]
    print("float", accuracy(a.source, test))
    print("int8 ", accuracy(a.target, test))
