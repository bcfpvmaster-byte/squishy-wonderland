# -*- coding: utf-8 -*-
"""
圣诞捏捏奇境 —— 原创立体声 ASMR 音效合成脚本（纯 Python 标准库，无需第三方依赖）

所有声音均由数学公式实时合成：
- 蜡壳碎裂 crack_1/2/3：多段高通噪声脉冲 + 高频共振衰减
- 剥壳 peel：密集颗粒撕裂声
- 软芯挤压 squish / 气泡破裂 pop / 爆浆 splat：低频调制 + 扫频正弦
- 碎片落盘 shard_ceramic / shard_wood / shard_silicone：不同材质谐波与二次弹跳
- 二次碾碎 crush：由粗到细的颗粒粉碎声
- 圣诞铃 bell：FM 合成铃音
- 循环 BGM bgm_jingle.wav：公有领域《Jingle Bells》副歌八音盒编曲（长度按整拍无缝循环）
"""
import math
import os
import random
import struct
import wave

SR = 44100
OUT_DIR = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
                       "app", "src", "main", "res", "raw")
os.makedirs(OUT_DIR, exist_ok=True)
random.seed(1225)


def clamp(x, lo=-1.0, hi=1.0):
    return lo if x < lo else hi if x > hi else x


def write_stereo(name, left, right):
    peak = max(1e-6, max(max(abs(v) for v in left), max(abs(v) for v in right)))
    gain = min(1.0, 0.92 / peak) if peak > 0.92 else 1.0
    frames = bytearray()
    for l, r in zip(left, right):
        frames += struct.pack("<hh", int(clamp(l * gain) * 32767), int(clamp(r * gain) * 32767))
    path = os.path.join(OUT_DIR, name + ".wav")
    with wave.open(path, "wb") as w:
        w.setnchannels(2)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(bytes(frames))
    print("generated", name + ".wav", round(len(left) / SR, 3), "s")


def lowpass(prev, x, alpha):
    return prev + alpha * (x - prev)


def gen_crack(name, duration, n_bursts, bright, seed_offset):
    rng = random.Random(100 + seed_offset)
    n = int(SR * duration)
    left = [0.0] * n
    right = [0.0] * n
    lp_l = lp_r = hp_prev_l = hp_prev_r = 0.0
    # 背景细微碎裂颗粒
    for i in range(n):
        t = i / SR
        env_all = math.exp(-t * 7.0)
        noise = rng.uniform(-1, 1)
        lp_l = lowpass(lp_l, noise, 0.28)
        hp = noise - lp_l
        left[i] += hp * 0.22 * env_all
        right[i] += hp * 0.22 * env_all
    # 主爆裂脉冲串
    for b in range(n_bursts):
        center_t = (b / n_bursts) ** 0.85 * duration * 0.82 + rng.uniform(0.0, 0.012)
        idx0 = int(center_t * SR)
        blen = int(rng.uniform(0.004, 0.022) * SR)
        freq = rng.uniform(1900, 5600) * bright
        amp = rng.uniform(0.4, 1.0) * (1.0 - b / (n_bursts * 1.4))
        pan = rng.uniform(-0.35, 0.35)
        gl = math.sqrt(0.5 * (1 - pan))
        gr = math.sqrt(0.5 * (1 + pan))
        phase = rng.uniform(0, 6.28)
        lp = 0.0
        for k in range(blen):
            idx = idx0 + k
            if idx >= n:
                break
            t = k / SR
            noise = rng.uniform(-1, 1)
            lp = lowpass(lp, noise, 0.55 * bright)
            sig = ((noise - lp) * 0.65 + math.sin(2 * math.pi * freq * t + phase) * 0.45) * math.exp(-t * 210.0)
            left[idx] += sig * amp * gl
            right[idx] += sig * amp * gr
    write_stereo(name, left, right)


def gen_peel():
    dur = 0.58
    n = int(SR * dur)
    left = [0.0] * n
    right = [0.0] * n
    lp = 0.0
    # 粘性撕裂的断续包络
    for i in range(n):
        t = i / SR
        env = math.sin(math.pi * min(1.0, t / dur)) ** 0.7
        gate = 1.0 if math.sin(t * 95 + math.sin(t * 37) * 2.5) > -0.2 else 0.2
        noise = random.uniform(-1, 1)
        lp = lowpass(lp, noise, 0.35 + 0.2 * math.sin(t * 60))
        hp = noise - lp
        sig = hp * gate * env * 0.55
        left[i] = sig * 0.9
        right[i] = sig * 0.9
    # 随机爆裂点
    for _ in range(140):
        idx0 = int(random.uniform(0.01, dur - 0.04) * SR)
        freq = random.uniform(1500, 4200)
        pan = random.uniform(-0.3, 0.3)
        for k in range(int(0.008 * SR)):
            idx = idx0 + k
            if idx >= n:
                break
            t = k / SR
            s = math.sin(2 * math.pi * freq * t) * math.exp(-t * 450) * 0.5
            left[idx] += s * (1 - pan)
            right[idx] += s * (1 + pan)
    write_stereo("peel", left, right)


def gen_squish():
    dur = 0.34
    n = int(SR * dur)
    left = [0.0] * n
    right = [0.0] * n
    phase = 0.0
    lp = 0.0
    for i in range(n):
        t = i / SR
        u = t / dur
        env = math.sin(math.pi * u) ** 0.8
        f = 95 - 45 * u + 22 * math.sin(t * 70)
        phase += 2 * math.pi * f / SR
        noise = random.uniform(-1, 1)
        lp = lowpass(lp, noise, 0.06 + 0.12 * (0.5 + 0.5 * math.sin(t * 53)))
        bubble = 0.5 + 0.5 * math.sin(t * 210 + math.sin(t * 310) * 2.0)
        sig = (math.sin(phase) * 0.42 + lp * 2.2 * bubble) * env * 0.65
        left[i] = sig * (1.0 - 0.12 * math.sin(t * 30))
        right[i] = sig * (1.0 + 0.12 * math.sin(t * 30))
    write_stereo("squish", left, right)


def gen_pop():
    dur = 0.13
    n = int(SR * dur)
    left = [0.0] * n
    right = [0.0] * n
    ph = 0.0
    for i in range(n):
        t = i / SR
        f = 320 + 980 * (1 - math.exp(-t * 95))
        ph += 2 * math.pi * f / SR
        s = math.sin(ph) * math.exp(-t * 32) * 0.85 + random.uniform(-0.4, 0.4) * math.exp(-t * 900)
        left[i] = s * 0.95
        right[i] = s * 0.95
    write_stereo("pop", left, right)


def gen_splat():
    dur = 0.3
    n = int(SR * dur)
    left = [0.0] * n
    right = [0.0] * n
    lp = 0.0
    for i in range(n):
        t = i / SR
        alpha = 0.05 + 0.35 * math.exp(-t * 25)
        noise = random.uniform(-1, 1)
        lp = lowpass(lp, noise, alpha)
        s = lp * 2.4 * math.exp(-t * 11)
        left[i] = s
        right[i] = s
    # 几滴飞溅液滴
    for dt, f0, pan in [(0.035, 900, -0.5), (0.07, 1200, 0.45), (0.12, 700, -0.2), (0.17, 1450, 0.3)]:
        i0 = int(dt * SR)
        ph = 0.0
        for k in range(int(0.05 * SR)):
            idx = i0 + k
            if idx >= n:
                break
            t = k / SR
            ph += 2 * math.pi * (f0 + 1200 * t * 20) / SR
            s = math.sin(ph) * math.exp(-t * 80) * 0.35
            left[idx] += s * (1 - pan)
            right[idx] += s * (1 + pan)
    write_stereo("splat", left, right)


def gen_shard(name, partials, decay, bounce_times, noise_amt):
    dur = 0.32
    n = int(SR * dur)
    left = [0.0] * n
    right = [0.0] * n
    for b_i, bt in enumerate(bounce_times):
        gain_b = 1.0 / ((b_i + 1) ** 1.7)
        i0 = int(bt * SR)
        for k in range(n - i0):
            t = k / SR
            s = 0.0
            for j, (f, w) in enumerate(partials):
                s += w * math.sin(2 * math.pi * f * t + j) * math.exp(-t * decay[j])
            s = s * 0.45 + random.uniform(-1, 1) * noise_amt * math.exp(-t * 650)
            s *= gain_b
            pan = -0.25 + 0.2 * b_i
            left[i0 + k] += s * (1 - pan)
            right[i0 + k] += s * (1 + pan)
    write_stereo(name, left, right)


def gen_crush():
    dur = 0.42
    n = int(SR * dur)
    left = [0.0] * n
    right = [0.0] * n
    lp = 0.0
    for i in range(n):
        t = i / SR
        u = t / dur
        env = math.sin(math.pi * min(1.0, u * 1.15)) * (1 - 0.4 * u)
        grain_rate = 60 + 120 * u  # 颗粒越来越密
        gate = 1.0 if math.sin(t * grain_rate * 6.28 + math.sin(t * 47) * 3) > 0.1 else 0.15
        noise = random.uniform(-1, 1)
        lp = lowpass(lp, noise, 0.3 + 0.35 * u)
        hp = noise - lp
        s = (hp * 0.7 + lp * 0.6) * gate * env
        pan = 0.25 * math.sin(t * 25)
        left[i] = s * (1 - pan)
        right[i] = s * (1 + pan)
    write_stereo("crush", left, right)


def gen_rebound():
    dur = 0.32
    n = int(SR * dur)
    left = [0.0] * n
    right = [0.0] * n
    lp = 0.0
    ph = 0.0
    for i in range(n):
        t = i / SR
        u = t / dur
        lp = lowpass(lp, random.uniform(-1, 1), 0.08)
        ph += 2 * math.pi * (180 + 160 * u) / SR
        s = (lp * 1.8 * math.sin(math.pi * u) + 0.15 * math.sin(ph) * math.exp(-t * 14)) * 0.7
        left[i] = s
        right[i] = s
    write_stereo("rebound", left, right)


def gen_bell():
    dur = 1.35
    n = int(SR * dur)
    left = [0.0] * n
    right = [0.0] * n
    notes = [(1567.98, 0.0, -0.35), (2093.0, 0.09, 0.3), (2637.02, 0.19, -0.1), (3135.96, 0.30, 0.25)]
    for f0, start, pan in notes:
        i0 = int(start * SR)
        ph1 = ph2 = 0.0
        for k in range(n - i0):
            t = k / SR
            ph1 += 2 * math.pi * f0 / SR
            mod = math.sin(2 * math.pi * f0 * 2.76 * t) * math.exp(-t * 14) * 1.8
            sig = math.sin(ph1 + mod) * math.exp(-t * 3.6) * 0.32
            left[i0 + k] += sig * (1 - pan)
            right[i0 + k] += sig * (1 + pan)
    write_stereo("bell", left, right)


def gen_bgm():
    # Jingle Bells 公有领域旋律（C 大调），132 BPM 八音盒风格
    bpm = 132.0
    beat = 60.0 / bpm
    # (音名频率, 拍数)
    G4, A4, B4, C5, D5, E5, F5, G5 = 392.0, 440.0, 493.88, 523.25, 587.33, 659.25, 698.46, 783.99
    E4 = 329.63
    melody = [
        (E5, 1), (E5, 1), (E5, 2), (E5, 1), (E5, 1), (E5, 2),
        (E5, 1), (G5, 1), (C5, 1.5), (D5, 0.5), (E5, 2),
        (F5, 1), (F5, 1), (F5, 1), (F5, 1), (F5, 1), (E5, 1), (E5, 1), (E5, 0.5), (E5, 0.5),
        (E5, 1), (D5, 1), (D5, 1), (E5, 1), (D5, 2), (G5, 2),
        # 第二遍 B 段：Oh! what fun it is to ride...
        (E5, 1), (E5, 1), (E5, 2), (E5, 1), (E5, 1), (E5, 2),
        (E5, 1), (G5, 1), (C5, 1.5), (D5, 0.5), (E5, 2),
        (F5, 1), (F5, 1), (F5, 1), (F5, 1), (F5, 1), (E5, 1), (E5, 1), (E5, 0.5), (E5, 0.5),
        (G5, 1), (F5, 1), (D5, 1), (C5, 1), (C5, 4), (0.0, 1.0),
    ]
    total_beats = sum(b for _, b in melody)
    # 补齐到 64 拍整数循环
    while total_beats % 32 != 0:
        melody.append((0.0, 1.0))
        total_beats += 1
    dur = total_beats * beat
    n = int(SR * dur)
    left = [0.0] * n
    right = [0.0] * n

    # 温暖和弦垫底（每 4 拍换和弦：C - C - F - C | C - G - C）
    chords = [
        (130.81, 196.0, 261.63), (130.81, 196.0, 261.63),
        (174.61, 220.0, 261.63), (130.81, 196.0, 261.63),
        (196.0, 246.94, 293.66), (130.81, 196.0, 261.63),
        (196.0, 246.94, 293.66), (130.81, 196.0, 261.63),
    ]
    bar_beats = 8
    num_bars = int(total_beats // bar_beats)
    for bar in range(num_bars):
        chord = chords[bar % len(chords)]
        start_s = bar * bar_beats * beat
        # 循环接缝处做首尾交叉淡化，保证无缝
        for k in range(int(bar_beats * beat * SR)):
            idx = int(start_s * SR) + k
            if idx >= n:
                break
            t = k / SR
            env = min(1.0, t / 0.25) * min(1.0, (bar_beats * beat - t) / 0.35)
            s = sum(math.sin(2 * math.pi * f * t) for f in chord) * 0.025 * env
            left[idx] += s
            right[idx] += s

    cursor_beats = 0.0
    for f, beats in melody:
        if f > 0:
            start_s = cursor_beats * beat
            i0 = int(start_s * SR)
            length = min(n - i0, int(beats * beat * 1.6 * SR))
            ph1 = ph2 = ph3 = 0.0
            pan = 0.12 * math.sin(start_s * 0.7)
            for k in range(max(0, length)):
                t = k / SR
                # 八音盒泛音：基音 + 2 倍 + 3.99 倍短衰减泛音
                ph1 += 2 * math.pi * f / SR
                ph2 += 2 * math.pi * f * 2.0 / SR
                ph3 += 2 * math.pi * f * 3.99 / SR
                sig = (math.sin(ph1) * math.exp(-t * 3.4) * 0.22 +
                       math.sin(ph2) * math.exp(-t * 7.0) * 0.08 +
                       math.sin(ph3) * math.exp(-t * 20.0) * 0.05)
                # 轻柔和声低八度
                sig += math.sin(ph1 * 0.5) * math.exp(-t * 4.5) * 0.08
                # 循环边界 wrap-around，避免接缝爆音
                wrap_idx = i0 + k
                if wrap_idx >= n:
                    wrap_idx -= n
                left[wrap_idx] += sig * (1 - pan)
                right[wrap_idx] += sig * (1 + pan)
            # 每拍加一点极轻的铃鼓声
        cursor_beats += beats

    # 轻快雪橇铃节拍（八分音符）
    step = beat / 2.0
    steps = int(total_beats * 2)
    for s_i in range(steps):
        accent = 0.055 if s_i % 4 == 0 else (0.03 if s_i % 2 == 0 else 0.018)
        i0 = int(s_i * step * SR)
        length = min(n - i0, int(0.09 * SR))
        for k in range(max(0, length)):
            t = k / SR
            v = (math.sin(2 * math.pi * 6200 * t) + math.sin(2 * math.pi * 7850 * t) * 0.6) * math.exp(-t * 45) * accent
            wrap_idx = (i0 + k) % n
            left[wrap_idx] += v
            right[wrap_idx] += v * 0.9

    # 首尾 80ms 交叉淡化确保无缝循环
    fade = int(0.08 * SR)
    for i in range(fade):
        w = i / fade
        l = left[i] * w + left[n - fade + i] * (1 - w)
        r = right[i] * w + right[n - fade + i] * (1 - w)
        left[i] = l
        right[i] = r
    write_stereo("bgm_jingle", left, right)


if __name__ == "__main__":
    gen_crack("crack_1", 0.26, 12, 1.05, 1)
    gen_crack("crack_2", 0.34, 18, 0.9, 2)
    gen_crack("crack_3", 0.44, 26, 0.78, 3)
    gen_peel()
    gen_squish()
    gen_pop()
    gen_splat()
    gen_shard("shard_ceramic", [(3180, 1.0), (4860, 0.6), (6350, 0.35)], [34, 48, 62], [0.0, 0.052, 0.09], 0.25)
    gen_shard("shard_wood", [(610, 1.0), (1420, 0.55), (2380, 0.2)], [40, 65, 90], [0.0, 0.062], 0.5)
    gen_shard("shard_silicone", [(215, 1.0), (430, 0.4)], [48, 70], [0.0], 0.35)
    gen_crush()
    gen_rebound()
    gen_bell()
    gen_bgm()
    print("ALL AUDIO DONE ->", OUT_DIR)
