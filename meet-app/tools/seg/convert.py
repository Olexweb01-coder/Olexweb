"""Turns Meet's background-blur model (public/meet/vision/selfie_segmenter.tflite, the one the website uses) into the
phone app's simple list of steps (app/src/main/assets/seg.bin), read by app/src/main/cpp/seg.c.
Needs the 'tflite' and 'numpy' Python packages. Run: python3 convert.py <model.tflite> <out.bin>"""
import struct, sys
import numpy as np
import tflite
from tflite.BuiltinOperator import BuiltinOperator as B

src, dst = sys.argv[1], sys.argv[2]
buf = open(src, 'rb').read()
m = tflite.Model.GetRootAsModel(buf, 0); g = m.Subgraphs(0)
names = {v: k for k, v in B.__dict__.items() if not k.startswith('_')}
def shape(t): return [int(x) for x in g.Tensors(t).ShapeAsNumpy()] if g.Tensors(t).ShapeLength() else []
def data(t):
    T = g.Tensors(t); b = m.Buffers(T.Buffer())
    if b.DataLength() == 0: return None
    raw = b.DataAsNumpy().tobytes()
    return np.frombuffer(raw, dtype={0: np.float32, 1: np.float16, 2: np.int32}[T.Type()]).reshape(shape(t))

const = {}                      # tensor -> numpy array (weights, dequantized to float32)
for t in range(g.TensorsLength()):
    d = data(t)
    if d is not None: const[t] = d
OPS = {'CONV_2D': 1, 'DEPTHWISE_CONV_2D': 2, 'RELU': 3, 'HARD_SWISH': 4, 'LOGISTIC': 5, 'ADD': 6, 'MUL': 7, 'AVERAGE_POOL_2D': 8, 'RESIZE_BILINEAR': 9, 'CUSTOM': 10}
steps = []
for i in range(g.OperatorsLength()):
    o = g.Operators(i); oc = m.OperatorCodes(o.OpcodeIndex()); n = names[max(oc.BuiltinCode(), oc.DeprecatedBuiltinCode())]
    ins = [o.Inputs(k) for k in range(o.InputsLength())]; outs = [o.Outputs(k) for k in range(o.OutputsLength())]
    if n == 'DEQUANTIZE': const[outs[0]] = const[ins[0]].astype(np.float32); continue
    tab = o.BuiltinOptions(); p = [0, 0, 0, 0, 0]          # padding (0 same, 1 valid), stride w, stride h, activation (0 none, 1 relu), extra
    if n in ('CONV_2D', 'DEPTHWISE_CONV_2D'):
        x = tflite.Conv2DOptions() if n == 'CONV_2D' else tflite.DepthwiseConv2DOptions(); x.Init(tab.Bytes, tab.Pos)
        assert x.DilationWFactor() == 1 and x.DilationHFactor() == 1
        p = [x.Padding(), x.StrideW(), x.StrideH(), x.FusedActivationFunction(), x.DepthMultiplier() if n != 'CONV_2D' else 0]
    elif n == 'AVERAGE_POOL_2D':
        x = tflite.Pool2DOptions(); x.Init(tab.Bytes, tab.Pos)
        assert x.FilterWidth() == shape(ins[0])[2] and x.FilterHeight() == shape(ins[0])[1] and x.Padding() == 1   # the whole picture: an average per channel
    elif n in ('ADD', 'MUL'):
        x = tflite.AddOptions() if n == 'ADD' else tflite.MulOptions(); x.Init(tab.Bytes, tab.Pos); p[3] = x.FusedActivationFunction()
    elif n == 'RESIZE_BILINEAR':
        x = tflite.ResizeBilinearOptions(); x.Init(tab.Bytes, tab.Pos); assert not x.AlignCorners() and x.HalfPixelCenters()
        ins = ins[:1]
    elif n == 'CUSTOM':
        assert oc.CustomCode() == b'Convolution2DTransposeBias'
        co = bytes(o.CustomOptionsAsNumpy()); pad, sw, sh = struct.unpack('<iii', co[:12]); p = [pad, sw, sh, 0, 0]
    for k in p[3:4]: assert k in (0, 1), n
    steps.append((OPS[n], ins, outs[0], p))

# the input and every step's result get a working space; steps after their last use free it for later ones
inp = g.Inputs(0); out = g.Outputs(0)
acts = [inp] + [s[2] for s in steps]
last = {}
for k, s in enumerate(steps):
    for t in s[1]:
        if t not in const: last[t] = k
last[out] = len(steps)
slots = []; where = {}; free = []
def size(t): return int(np.prod(shape(t)))
where[inp] = 0; slots.append(size(inp))
for k, s in enumerate(steps):
    t = s[2]; need = size(t)
    pick = next((j for j in free if slots[j] >= need), None)
    if pick is None:
        pick = next((j for j in free), None)
        if pick is None: pick = len(slots); slots.append(need)
        else: slots[pick] = max(slots[pick], need)
    free = [j for j in free if j != pick]
    where[t] = pick
    for x in set(s[1]):
        if x in where and last.get(x) == k and x != t: free.append(where[x])

o = bytearray(b'MSEG')
consts = sorted({t for s in steps for t in s[1] if t in const})
cid = {t: j for j, t in enumerate(consts)}
o += struct.pack('<iiii', len(slots), len(consts), len(steps), where[out])
for n in slots: o += struct.pack('<i', n)
for t in consts:
    a = const[t].astype('<f4').ravel(); o += struct.pack('<i', a.size) + a.tobytes()
def ref(t): return ('c', cid[t]) if t in const else ('a', where[t])
for op, ins, res, p in steps:
    o += struct.pack('<ii', op, len(ins))
    for t in ins:
        kind, j = ref(t); sh = (shape(t) + [1, 1, 1, 1])[:4] if len(shape(t)) == 4 else ([1, 1, 1] + shape(t))[-4:]
        o += struct.pack('<ii4i', 1 if kind == 'c' else 0, j, *sh)
    sh = shape(res); o += struct.pack('<i4i', where[res], *sh) + struct.pack('<5i', *p)
open(dst, 'wb').write(o)
mac = 0
for op, ins, res, p in steps:
    s = shape(res)
    if op == 1: w = shape(ins[1]); mac += s[1] * s[2] * s[3] * w[1] * w[2] * w[3]
    if op == 2: w = shape(ins[1]); mac += s[1] * s[2] * s[3] * w[1] * w[2]
print(f'{len(steps)} steps, {len(consts)} weights, {len(slots)} spaces ({sum(slots) * 4 / 1e6:.1f} MB), {mac / 1e6:.1f} M multiply-adds, {len(o) / 1e3:.0f} KB')
