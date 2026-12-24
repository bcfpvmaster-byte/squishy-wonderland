# -*- coding: utf-8 -*-
"""生成 XR 揉捏交互专用的高质量原创音效（纯 numpy 合成，无版权风险）。

- squish_loop.wav   : 可无缝循环的湿黏揉捏声（手掌搓揉软体时循环播放，音量音调随手速变化）
- squish_deep.wav   : 低沉 Q 弹噗叽声（开始捏下、捏扁软芯时的反馈）
- splat_juicy.wav   : 多汁爆浆噗嗤声（流心喷射时更有冲击力）
- rebound_pop.wav   : 松手慢回弹的 Q 弹啵啵声
"""
import os
import wave
import numpy as np

SR = 44100
OUT = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "app", "src", "main", "res", "raw")
os.makedirs(OUT, exist_ok=True)
rng = np.random.default_rng(20261224)


def save_wav(name, data):
    d = np.asarray(data, dtype=np.float32)
    peak = np.max(np.abs(d)) if len(d) else 1.0
    if peak > 0.96:
        d = d * (0.96 / peak)
    pcm = (d * 32767).astype(np.int16)
    path = os.path.join(OUT, name)
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(pcm.tobytes())
    print(name, round(len(d) / SR, 3), "s")


def lowpass(x, alpha):
    y = np.zeros_like(x)
    acc = 0.0
    for i in range(len(x)):
        acc += alpha * (x[i] - acc)
        y[i] = acc
    return y


def fast_lp(x, win):
    # 简单移动平均低通（快速且足够湿黏）
    k = np.ones(win) / win
    return np.convolve(x, k, mode="same")


# 1. 无缝循环揉捏湿黏声：前后做 80ms 等功率交叉淡化消除接缝
dur = 1.6
n = int(SR * dur)
raw = rng.standard_normal(n)
wet = fast_lp(raw, 14) * 0.7 + fast_lp(raw, 48) * 1.6
t = np.arange(n) / SR
# 有机揉捏起伏（2.5Hz 主揉动 + 6.3Hz 细泡膜震动）
env = 0.55 + 0.28 * np.sin(2 * np.pi * 2.5 * t) + 0.17 * np.sin(2 * np.pi * 6.3 * t + 1.1)
wet = wet * env
# 叠加 7 个小湿泡破裂噗噗声（位置避开首尾边界 60ms 以外，保证循环自然）
for bp_t in [0.14, 0.38, 0.61, 0.84, 1.02, 1.24, 1.43]:
    start = int(bp_t * SR)
    L = int(0.055 * SR)
    idx = np.arange(L) / SR
    f0 = rng.uniform(260, 520)
    chirp = np.sin(2 * np.pi * (f0 * idx + 1.4e3 * idx * idx)) * np.exp(-idx * 65) * 0.45
    wet[start:start + L] += chirp
# 首尾 50ms 交叉淡化
fade = int(0.05 * SR)
head = wet[:fade].copy()
tail = wet[-fade:].copy()
ramp = np.linspace(0, 1, fade)
wet[:fade] = head * ramp + tail * (1 - ramp)
wet = wet[:-fade]
save_wav("squish_loop.wav", wet)

# 2. 低沉噗叽挤压声
d2 = 0.30
n2 = int(SR * d2)
t2 = np.arange(n2) / SR
thump = np.sin(2 * np.pi * (135 * t2 - 90 * t2 * t2)) * np.exp(-t2 * 12)
squelch = fast_lp(rng.standard_normal(n2), 10) * np.exp(-t2 * 16) * np.sin(2 * np.pi * 38 * t2 * 0.3) * 2.2
save_wav("squish_deep.wav", thump * 0.85 + squelch * 0.9)

# 3. 多汁爆浆噗嗤声
d3 = 0.42
n3 = int(SR * d3)
t3 = np.arange(n3) / SR
burst = fast_lp(rng.standard_normal(n3), 6) * np.exp(-t3 * 9) * 1.8
juice = fast_lp(rng.standard_normal(n3), 30) * np.exp(-t3 * 6) * 2.4
sub = np.sin(2 * np.pi * (95 * t3 - 40 * t3 * t3)) * np.exp(-t3 * 14) * 0.7
save_wav("splat_juicy.wav", burst + juice + sub)

# 4. 松手回弹啵啵声（音高从低到高弹起）
d4 = 0.24
n4 = int(SR * d4)
t4 = np.arange(n4) / SR
freq = 240 + 480 * (1 - np.exp(-t4 * 18))
phase = 2 * np.pi * np.cumsum(freq) / SR
boing = np.sin(phase) * np.exp(-t4 * 15) * (1 - np.exp(-t4 * 90))
pop = np.sin(2 * np.pi * 520 * t4) * np.exp(-t4 * 60) * 0.6
save_wav("rebound_pop.wav", boing * 0.8 + pop)
