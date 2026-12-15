#!/usr/bin/env python3
"""
Gera os efeitos sonoros originais do mago do Tower Rush (síntese própria, sem samples).

Uso:  python3 tools/generate_wizard_sfx.py
Saída: app/src/main/res/raw/wiz_*.wav  (22050 Hz, mono, 16 bits — curtos e leves)
"""
import math
import os
import random
import struct
import wave

RATE = 22050
OUT = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "res", "raw")
random.seed(42)


def buf(seconds):
    return [0.0] * int(RATE * seconds)


def env_adsr(i, n, a=0.01, r=0.15):
    t = i / RATE
    dur = n / RATE
    e = 1.0
    if t < a:
        e = t / a
    if t > dur - r:
        e *= max(0.0, (dur - t) / r)
    return e


def bell(out, start, freq, dur, amp=0.35, decay=6.0):
    """Sino/celesta: fundamental + parciais inarmônicos com decaimento exponencial."""
    s = int(start * RATE)
    n = int(dur * RATE)
    for i in range(n):
        if s + i >= len(out):
            break
        t = i / RATE
        e = math.exp(-decay * t) * min(1.0, t / 0.004)
        v = (math.sin(2 * math.pi * freq * t)
             + 0.45 * math.sin(2 * math.pi * freq * 2.76 * t) * math.exp(-4 * t)
             + 0.25 * math.sin(2 * math.pi * freq * 5.4 * t) * math.exp(-9 * t))
        out[s + i] += amp * e * v


def glide(out, start, f0, f1, dur, amp=0.3, vib=0.0, vib_rate=7.0, shape="sine", curve=1.0, a=0.01, r=0.08):
    """Tom com glissando (f0 -> f1), vibrato opcional e forma de onda suave."""
    s = int(start * RATE)
    n = int(dur * RATE)
    ph = 0.0
    for i in range(n):
        if s + i >= len(out):
            break
        k = (i / n) ** curve
        f = f0 + (f1 - f0) * k
        f *= 1.0 + vib * math.sin(2 * math.pi * vib_rate * i / RATE)
        ph += 2 * math.pi * f / RATE
        if shape == "sine":
            v = math.sin(ph)
        elif shape == "soft":  # sine + harmônicos (timbre de "voz" de desenho)
            v = math.sin(ph) + 0.35 * math.sin(2 * ph) + 0.15 * math.sin(3 * ph)
            v *= 0.7
        else:  # "tri"
            v = 2 / math.pi * math.asin(math.sin(ph))
        out[s + i] += amp * env_adsr(i, n, a, r) * v


def noise_sweep(out, start, dur, f0, f1, amp=0.25):
    """Sopro/whoosh: ruído filtrado por um passa-banda simples que varre f0 -> f1."""
    s = int(start * RATE)
    n = int(dur * RATE)
    lp1 = lp2 = 0.0
    for i in range(n):
        if s + i >= len(out):
            break
        k = i / n
        fc = f0 + (f1 - f0) * k
        a = min(0.99, 2 * math.pi * fc / RATE)
        x = random.uniform(-1, 1)
        lp1 += a * (x - lp1)
        lp2 += a * 0.5 * (lp1 - lp2)
        band = lp1 - lp2
        e = math.sin(math.pi * k) ** 1.5
        out[s + i] += amp * e * band * 3.0


def sparkle(out, start, dur, count, lo=1800, hi=4200, amp=0.12):
    for _ in range(count):
        t = start + random.random() * dur
        bell(out, t, random.uniform(lo, hi), 0.25, amp=amp * random.uniform(0.5, 1.0), decay=14)


def save(name, data, gain=0.9):
    peak = max(1e-6, max(abs(v) for v in data))
    k = gain / peak
    # fade final curtinho para não estalar
    fade = int(0.01 * RATE)
    for i in range(fade):
        data[-1 - i] *= i / fade
    frames = b"".join(struct.pack("<h", int(max(-1, min(1, v * k)) * 32767)) for v in data)
    path = os.path.join(OUT, name + ".wav")
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(frames)
    print(f"{path}  {len(data) / RATE:.2f}s")


C5, D5, E5, G5, A5 = 523.25, 587.33, 659.25, 783.99, 880.0
C6, E6, G6 = 1046.5, 1318.5, 1568.0

# 1. movimento: sopro suave de nuvem + brilhinho
d = buf(0.55)
noise_sweep(d, 0.0, 0.5, 300, 1400, amp=0.5)
sparkle(d, 0.18, 0.25, 3, amp=0.08)
save("wiz_move", d, gain=0.55)

# 2. pequena magia (idle): celesta pentatônica subindo
d = buf(0.7)
for i, f in enumerate([E6, G6, A5 * 2, C6 * 2]):
    bell(d, i * 0.07, f, 0.45, amp=0.3, decay=8)
sparkle(d, 0.1, 0.4, 4, amp=0.08)
save("wiz_twinkle", d, gain=0.6)

# 3. risadinha: "hi-hi-hi-hi" com vibrato, descendo
d = buf(0.75)
for i in range(5):
    f = 760 - i * 45
    glide(d, i * 0.12, f * 1.08, f, 0.09, amp=0.4, vib=0.03, vib_rate=28, shape="soft", a=0.008, r=0.03)
save("wiz_giggle", d, gain=0.6)

# 4. ação espontânea: "boing" elástico
d = buf(0.45)
glide(d, 0.0, 220, 520, 0.12, amp=0.45, shape="soft", curve=0.6, a=0.005, r=0.02)
glide(d, 0.11, 520, 300, 0.3, amp=0.35, vib=0.06, vib_rate=13, shape="soft", a=0.005, r=0.12)
save("wiz_pop", d, gain=0.55)

# 5. surpresa: "ôô!" subindo rápido (apito) + pinguinho
d = buf(0.5)
glide(d, 0.0, 420, 980, 0.22, amp=0.4, shape="soft", curve=0.5, a=0.01, r=0.04)
glide(d, 0.2, 980, 900, 0.2, amp=0.25, vib=0.04, vib_rate=9, shape="sine", a=0.005, r=0.12)
bell(d, 0.22, 2093, 0.2, amp=0.1, decay=12)
save("wiz_surprise", d, gain=0.55)

# 6. feitiço sendo carregado: varredura ascendente cintilante
d = buf(0.8)
noise_sweep(d, 0.0, 0.75, 400, 3200, amp=0.3)
glide(d, 0.0, 330, 1320, 0.7, amp=0.18, vib=0.015, vib_rate=11, shape="sine", curve=1.6)
sparkle(d, 0.3, 0.45, 7, amp=0.1)
save("wiz_spell", d, gain=0.6)

# 7. poder concedido: acorde de sinos (C maj7 add9) brilhante
d = buf(1.1)
for i, f in enumerate([C5, E5, G5, 987.77, C6 * 1.122]):
    bell(d, i * 0.035, f, 1.0, amp=0.26, decay=3.5)
sparkle(d, 0.05, 0.6, 9, lo=2500, hi=5000, amp=0.09)
save("wiz_grant", d, gain=0.65)

# 8. comemoração: "ta-da!" curto
d = buf(0.75)
bell(d, 0.0, G5, 0.3, amp=0.3, decay=9)
bell(d, 0.09, C6, 0.3, amp=0.3, decay=9)
for f in (C6, E6, G6):
    bell(d, 0.2, f, 0.55, amp=0.22, decay=4.5)
sparkle(d, 0.25, 0.35, 5, amp=0.08)
save("wiz_cheer", d, gain=0.6)

# 9. descansar/deitar: bocejo suave descendo
d = buf(0.85)
glide(d, 0.0, 330, 400, 0.25, amp=0.3, shape="soft", a=0.08, r=0.05)
glide(d, 0.22, 400, 210, 0.6, amp=0.3, vib=0.02, vib_rate=5, shape="soft", a=0.05, r=0.3)
save("wiz_yawn", d, gain=0.45)

# 10. tristeza (fim de jogo): "uó-uóóó" descendo, sem ser pesado
d = buf(0.95)
glide(d, 0.0, 392, 370, 0.3, amp=0.35, vib=0.02, vib_rate=6, shape="tri", a=0.02, r=0.06)
glide(d, 0.32, 349, 262, 0.6, amp=0.35, vib=0.035, vib_rate=6, shape="tri", a=0.02, r=0.3)
save("wiz_sad", d, gain=0.5)
