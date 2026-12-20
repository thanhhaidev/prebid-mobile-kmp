"""The demo video's music, synthesized here (no samples, nothing downloaded), then added to the video.

    python3 music.py            → out/music.wav, and out/prebid-mobile-kmp-demo.mp4 gets it as its sound track
    python3 music.py --wav-only

120 BPM from 5 s, where the first scene starts, so every scene starts on a beat. Am, F, C, G, one chord a bar, under a
pad, a plucked arpeggio, a bass and soft drums; a riser and a cymbal into each scene; a blip on each callback the
consoles print, a click on each tap, a coin for the reward; a last chord under the end card. The times follow index.html.
Plain Python, so it takes about half a minute.
"""
import math
import os
import random
import shutil
import subprocess
import sys
import wave
from array import array

RATE = 44100
DURATION = 65.5
N = int(RATE * DURATION)
HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, 'out')

BEAT = 0.5          # 120 BPM
START = 5.0         # the groove starts with the first scene
SCENES = [12.0, 24.0, 38.0, 50.0]
OUTRO = 57.0
# Callbacks printed in the consoles, taps, the reward: from index.html (scene start + offset).
BLIPS = [8.9, 18.7, 19.3, 30.8, 32.5, 36.7, 44.0, 49.9, 53.4]
TAPS = [31.6, 36.0, 44.4, 49.4]
COIN = 48.5

random.seed(7)
L = array('d', bytes(8 * N))
R = array('d', bytes(8 * N))


def freq(midi):
    return 440.0 * 2 ** ((midi - 69) / 12)


def table(harmonics, size=4096):
    """One cycle of a waveform from (harmonic, amplitude) pairs, normalized."""
    t = [sum(a * math.sin(2 * math.pi * h * i / size) for h, a in harmonics) for i in range(size)]
    peak = max(abs(x) for x in t)
    return [x / peak for x in t]


PAD = table([(1, 1), (2, .5), (3, .33), (4, .2), (5, .12), (6, .07)])
SOFT = table([(1, 1), (2, .25), (3, .08)])
SIZE = 4096


def add(start, samples, gain=1.0, pan=0.0):
    """Mixes mono samples in at `start` seconds; pan -1 (left) … 1 (right)."""
    i0 = int(start * RATE)
    gl, gr = gain * math.cos((pan + 1) * math.pi / 4), gain * math.sin((pan + 1) * math.pi / 4)
    for j, x in enumerate(samples):
        i = i0 + j
        if i >= N:
            break
        if i >= 0:
            L[i] += x * gl
            R[i] += x * gr


def osc(wavetable, f, length, attack, release, detune=0.0):
    n = int(length * RATE)
    step = f * (1 + detune) * SIZE / RATE
    a, r = max(1, int(attack * RATE)), max(1, int(release * RATE))
    out, phase = [], random.random() * SIZE
    for j in range(n):
        env = min(1.0, j / a, (n - j) / r)
        out.append(wavetable[int(phase) % SIZE] * env)
        phase += step
    return out


def pluck(f, length=0.9, bright=0.5):
    """Karplus-Strong: a plucked string."""
    period = max(2, int(RATE / f))
    buf = [random.uniform(-1, 1) for _ in range(period)]
    out = []
    for j in range(int(length * RATE)):
        k = j % period
        x = buf[k]
        buf[k] = (x + buf[(k + 1) % period]) * 0.5 * (0.996 if bright > 0.4 else 0.99)
        out.append(x)
    return out


def decay(f, length, tau, harmonics=((1, 1),), fsweep=None):
    out, phase = [], 0.0
    for j in range(int(length * RATE)):
        t = j / RATE
        ff = fsweep(t) if fsweep else f
        phase += 2 * math.pi * ff / RATE
        out.append(sum(a * math.sin(h * phase) for h, a in harmonics) * math.exp(-t / tau) * min(1.0, j / 40))
    return out


def noise(length, tau, highpass=True, rise=False):
    out, prev, lp = [], 0.0, 0.0
    n = int(length * RATE)
    for j in range(n):
        x = random.uniform(-1, 1)
        if highpass:
            x, prev = x - prev, x
        else:  # a riser: lowpass opening up
            k = 0.02 + 0.5 * (j / n) ** 2
            lp += k * (x - lp)
            x = lp
        env = (j / n) ** 2 if rise else math.exp(-(j / RATE) / tau)
        out.append(x * env)
    return out


def bell(f, length=1.6):
    return decay(f, length, 0.45, ((1, 1), (2.76, .35), (5.4, .12)))


CHORDS = [  # bass, pad notes
    (45, [57, 60, 64, 67]),  # Am7
    (41, [53, 57, 60, 64]),  # Fmaj7
    (48, [55, 60, 64, 67]),  # C
    (43, [55, 59, 62, 66]),  # G with F#: a lift into Am
]
ARP = [0, 2, 1, 3, 2, 1, 3, 2]


def chord_at(t):
    return CHORDS[int((t - START) // (4 * BEAT)) % 4] if t >= START else CHORDS[0]


def build():
    # Intro: the Am pad swells, a sparse arpeggio, a riser into the first scene.
    for note in CHORDS[0][1]:
        add(0.0, osc(PAD, freq(note), START + .2, 2.2, .6, -.003), .05, -.4)
        add(0.0, osc(PAD, freq(note), START + .2, 2.2, .6, .003), .05, .4)
    for k in range(8):
        add(1.0 + k * BEAT, pluck(freq(CHORDS[0][1][ARP[k]] + 12), .9), .10 * (k + 2) / 10, (-1) ** k * .3)
    add(3.0, noise(2.0, 0, highpass=False, rise=True), .25)

    # The groove: a bar per chord until the outro.
    bar = START
    while bar < OUTRO - 1e-6:
        bass, notes = chord_at(bar)
        length = min(4 * BEAT, OUTRO - bar)
        for note in notes:
            add(bar, osc(PAD, freq(note), length + .3, .25, .35, -.004), .045, -.45)
            add(bar, osc(PAD, freq(note), length + .3, .25, .35, .004), .045, .45)
        for b in range(int(round(length / BEAT))):
            t = bar + b * BEAT
            add(t, decay(freq(bass), .45, .22, ((1, 1), (2, .3))), .32)
            add(t + BEAT / 2, decay(freq(bass + 12), .2, .1, ((1, 1),)), .08)
        for e in range(int(round(length / (BEAT / 2)))):
            t = bar + e * BEAT / 2
            add(t, pluck(freq(notes[ARP[e % 8]] + 12), .7), .11, (-1) ** e * .35)
        bar += 4 * BEAT

    # Drums: kick on 1 and 3 in the first scene, on every beat after; a hat between.
    kick = decay(0, .35, .14, fsweep=lambda t: 45 + 95 * math.exp(-t / .03))
    t = START
    while t < OUTRO - 1e-6:
        beat = round((t - START) / BEAT)
        if t >= SCENES[0] or beat % 2 == 0:
            add(t, kick, .55)
        add(t + BEAT / 2, noise(.06, .018), .07, .25)
        if beat % 4 == 3:
            add(t + BEAT * .75, noise(.05, .015), .04, -.25)
        t += BEAT

    # Into each scene: a riser, a cymbal and a chime.
    for s in [START] + SCENES:
        if s != START:
            add(s - 1.5, noise(1.5, 0, highpass=False, rise=True), .18)
        add(s, noise(1.6, .4), .055)
        add(s, bell(freq(88)), .07, .3)

    # Callbacks, taps, the reward.
    for b in BLIPS:
        add(b, decay(freq(93), .25, .05, ((1, 1), (2, .2))), .09, .2)
        add(b + .07, decay(freq(100), .25, .05, ((1, 1),)), .06, .2)
    for t in TAPS:
        add(t, decay(2200, .03, .006), .10)
    add(COIN, bell(freq(95), .5), .14, -.2)
    add(COIN + .09, bell(freq(100), 1.0), .16, .2)

    # The end card: a cymbal, a last chord that rings out, bells up the chord.
    add(OUTRO, noise(6.0, .9), .07)
    for note in [48, 55, 60, 64, 67, 71]:
        add(OUTRO, osc(PAD, freq(note), DURATION - OUTRO, .05, 4.5, -.003), .05, -.4)
        add(OUTRO, osc(PAD, freq(note), DURATION - OUTRO, .05, 4.5, .003), .05, .4)
    add(OUTRO, decay(freq(36), 3.0, 1.0, ((1, 1), (2, .3))), .35)
    for k, note in enumerate([72, 76, 79, 83, 84]):
        add(OUTRO + .5 + k * .25, bell(freq(note), 2.5), .06, (-1) ** k * .4)


def finish():
    fade_in, fade_out = int(.3 * RATE), int(3.0 * RATE)
    peak = 1e-9
    for i in range(N):
        g = min(1.0, i / fade_in, (N - i) / fade_out)
        # Soft saturation glues the mix and stops peaks.
        L[i], R[i] = math.tanh(L[i] * 1.2) * g, math.tanh(R[i] * 1.2) * g
        peak = max(peak, abs(L[i]), abs(R[i]))
    gain = 0.89 / peak
    os.makedirs(OUT, exist_ok=True)
    path = os.path.join(OUT, 'music.wav')
    pcm = array('h', (int(x * gain * 32767) for pair in zip(L, R) for x in pair))
    with wave.open(path, 'wb') as w:
        w.setnchannels(2)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(pcm.tobytes())
    return path


def mux(wav):
    """Puts the music on out/prebid-mobile-kmp-demo.mp4, at about -16 LUFS; the picture is copied, not encoded."""
    video = os.path.join(OUT, 'prebid-mobile-kmp-demo.mp4')
    tmp = os.path.join(OUT, 'with-music.mp4')
    subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-i', video, '-i', wav, '-map', '0:v', '-map', '1:a',
                    '-c:v', 'copy', '-af', 'loudnorm=I=-16:TP=-1.5:LRA=11', '-ar', '48000', '-c:a', 'aac',
                    '-b:a', '192k', '-shortest', '-movflags', '+faststart', tmp], check=True)
    shutil.move(tmp, video)
    print(video)


if __name__ == '__main__':
    build()
    wav = finish()
    print(wav)
    if '--wav-only' not in sys.argv:
        mux(wav)
