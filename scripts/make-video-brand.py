#!/usr/bin/env python3
"""Draws the opening and the closing of the tutorial videos and composes their music (videos/brand/).

    python3 scripts/make-video-brand.py                 # everything
    python3 scripts/make-video-brand.py --only music    # or: picture
    python3 scripts/make-video-brand.py --stills DIR    # a few frames as PNG, to look at before a full run

Only needed to change the look or the music: the results are kept in videos/brand/, and
scripts/make-video.py puts them around every film that has no theme of its own.

  intro-<lang>.mp4   "<fxt>" is typed, the editor closes the tag, and the "><" between the two tags becomes
                     the logo; ends on the empty title card, on which make-video.py builds the title
  outro.mp4          starts on the empty card; the brackets meet, name and web address, fade to black
  music-intro.flac   the music of the opening, starts with the picture
  music-bed.flac     8 s loop (120 BPM, 4 bars) for below the narration of the two cards
  music-outro.flac   the finale, starts with outro.mp4

The music is computed here note by note: no samples, no third-party recordings, nothing to license.
Needs numpy, scipy, cairocffi, fonttools, opencv-python-headless and ffmpeg."""
import argparse
import subprocess
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "videos" / "brand"
FONTS = ROOT / "src" / "main" / "resources" / "css" / "fonts"
W, H, FPS = 1920, 1080, 30
INTRO, OUTRO = 4.6, 6.0          # seconds; make-video.py reads the lengths from the files
KICKER = {"de": "Lernvideos", "en": "Tutorials"}
URL = "www.freexmltoolkit.org"

NAVY, BLUE, LIGHT, ORANGE = (42, 40, 76), (19, 115, 217), (76, 155, 245), (240, 140, 46)
WHITE, MUTED = (255, 255, 255), (176, 184, 214)
CARD, BAR = (246, 248, 251), 14  # the title card of make-video.py: background, height of the bar on top

# ---------------------------------------------------------------- music: 120 BPM, D major

SR = 48000
BEAT = 0.5
LOUDNESS = -18.0                 # LUFS of all three files; make-video.py sets them relative to the voice


def hz(note):
    """'F#4' -> frequency"""
    names = {"C": 0, "D": 2, "E": 4, "F": 5, "G": 7, "A": 9, "B": 11}
    return 440.0 * 2 ** ((names[note[0]] + ("#" in note) + 12 * (int(note[-1]) + 1) - 69) / 12)


class Track:
    """A stereo buffer that sounds are added to; reverb and echo are sends of their own."""

    def __init__(self, seconds, seed=7):
        self.n = int(seconds * SR)
        self.dry = np.zeros((self.n, 2))
        self.wet = np.zeros((self.n, 2))
        self.echo = np.zeros((self.n, 2))
        self.rng = np.random.default_rng(seed)

    def add(self, at, sound, gain=1.0, pan=0.0, wet=0.2, echo=0.0):
        i = int(round(at * SR))
        if sound.ndim == 1:
            a = (pan + 1) * np.pi / 4
            sound = np.stack([sound * np.cos(a), sound * np.sin(a)], 1) * 1.2
        lo, hi = max(0, i), min(self.n, i + len(sound))
        if hi <= lo:
            return
        part = sound[lo - i:hi - i] * gain
        self.dry[lo:hi] += part
        self.wet[lo:hi] += part * wet
        self.echo[lo:hi] += part * echo

    def mix(self):
        from scipy.signal import fftconvolve
        delay = int(0.75 * BEAT * SR)       # a dotted eighth, from side to side
        tail, send = self.echo.copy(), self.echo
        for k in range(1, 5):
            send = np.roll(send, delay, 0)[:, ::-1] * 0.45
            send[:delay] = 0
            tail += send
        tail -= self.echo
        t = np.arange(int(1.9 * SR)) / SR
        room = self.rng.standard_normal((len(t), 2)) * np.exp(-t / 0.42)[:, None]
        room = band(room, 250, 6500)
        room[:int(0.012 * SR)] = 0
        room /= np.sqrt((room ** 2).sum(0))
        wet = np.stack([fftconvolve(self.wet[:, c] + tail[:, c] * 0.3, room[:, c])[:self.n] for c in (0, 1)], 1)
        out = self.dry + tail + wet * 0.9
        return band(out + 0.9 * band(out, 2200, None), 35, None)       # a little more air on top


def band(x, low, high):
    from scipy.signal import butter, sosfilt
    if low and high:
        sos = butter(2, [low, high], "band", fs=SR, output="sos")
    elif low:
        sos = butter(2, low, "high", fs=SR, output="sos")
    else:
        sos = butter(2, high, "low", fs=SR, output="sos")
    return sosfilt(sos, x, axis=0)


def times(seconds):
    return np.arange(int(seconds * SR)) / SR


def pluck(f, seconds=0.9, bright=1.0):
    """A soft mallet: a few partials that die away the faster the higher they are."""
    t = times(seconds)
    out = sum(a * np.sin(2 * np.pi * f * r * t) * np.exp(-t / d) for r, a, d in
              ((1, 1.0, 0.30), (2, 0.42 * bright, 0.17), (3.01, 0.20 * bright, 0.09), (4.02, 0.13 * bright, 0.06),
               (6.8, 0.06 * bright, 0.025)))
    return out * np.minimum(1, t / 0.0025) * np.minimum(1, (seconds - t) / 0.05) * 0.5


def bell(f, seconds=2.4):
    t = times(seconds)
    mod = np.sin(2 * np.pi * f * 3.5 * t) * 1.1 * np.exp(-t / 0.25)
    out = np.sin(2 * np.pi * f * t + mod) * np.exp(-t / 0.75) + 0.3 * np.sin(2 * np.pi * 2 * f * t) * np.exp(-t / 0.4)
    return out * np.minimum(1, t / 0.003) * np.minimum(1, (seconds - t) / 0.2) * 0.4


def pad(notes, seconds, cutoff=1500, attack=0.25, release=0.5):
    """Detuned saws through a low-pass, each voice a little to one side."""
    rng = np.random.default_rng(3)
    t = times(seconds + release)
    out = np.zeros((len(t), 2))
    for note in notes:
        for k, cents in enumerate((-9, -4, 0, 5, 10)):
            f = hz(note) * 2 ** (cents / 1200)
            phase = rng.random()
            wave_ = sum(np.sin(2 * np.pi * (f * h * t + phase * h)) / h for h in range(1, 13) if f * h < 9000)
            a = (k / 4) * np.pi / 2
            out += np.stack([wave_ * np.cos(a), wave_ * np.sin(a)], 1)
    env = np.minimum(1, t / attack) * np.clip((seconds + release - t) / release, 0, 1)
    return band(out, 160, cutoff) * env[:, None] * 0.05


def bass(f, seconds):
    t = times(seconds)
    out = np.sin(2 * np.pi * f * t) + 0.35 * np.sin(4 * np.pi * f * t) + 0.12 * np.sin(6 * np.pi * f * t)
    return np.tanh(out * 1.1) * np.minimum(1, t / 0.008) * np.minimum(1, (seconds - t) / 0.06) * np.exp(-t / 1.6) * 0.5


def kick():
    t = times(0.38)
    phase = 2 * np.pi * (47 * t + 85 * 0.035 * (1 - np.exp(-t / 0.035)))
    return np.sin(phase) * np.exp(-t / 0.12) * np.minimum(1, t / 0.001) * np.minimum(1, (0.38 - t) / 0.05)


def clap(rng):
    t = times(0.25)
    env = sum(np.where(t >= d, np.exp(-(t - d) / w), 0) for d, w in ((0, 0.006), (0.011, 0.006), (0.022, 0.055)))
    return band(rng.standard_normal(len(t)), 900, 4200) * env * 0.55


def shaker(rng, seconds=0.07):
    t = times(seconds)
    return band(rng.standard_normal(len(t)), 6000, 13000) * np.minimum(1, t / 0.012) * np.exp(-t / 0.022) * 0.5


def whoosh(rng, seconds, peak):
    """Noise that rises, brightens and falls again; peak = the share of the time at which it is loudest."""
    t = times(seconds)
    u = t / seconds
    env = np.where(u < peak, (u / peak) ** 2.2, ((1 - u) / (1 - peak)) ** 1.6)
    noise = rng.standard_normal((len(t), 2))
    dark, light = band(noise, 250, 1400), band(noise, 1400, 7000)
    return (dark * (1 - env[:, None] * 0.4) + light * env[:, None] * 0.7) * env[:, None] * 0.4


CHORDS = {"D": ("D2", ("D4", "F#4", "A4", "E4"), ("D4", "A4", "D5", "E5", "F#5", "E5", "D5", "A4")),
          "A": ("C#2", ("C#4", "E4", "A4"), ("C#4", "A4", "C#5", "E5", "A5", "E5", "C#5", "A4")),
          "Bm": ("B1", ("D4", "F#4", "B4"), ("D4", "B4", "D5", "F#5", "A5", "F#5", "D5", "B4")),
          "G": ("G1", ("D4", "G4", "B4", "A4"), ("D4", "B4", "D5", "G5", "A5", "G5", "D5", "B4"))}


def bars(track, start, names, drums=1.0, arpeggio=1.0, sweep=2400):
    """One bar per chord: pad, bass, an arpeggio in eighths and light drums."""
    for i, name in enumerate(names):
        at = start + i * 4 * BEAT
        root, chord, run_ = CHORDS[name]
        track.add(at, pad(chord, 4 * BEAT, sweep), 0.55, wet=0.35)
        for beat, length in ((0, 1.5), (1.5, 0.5), (2, 1.5), (3.5, 0.5)):
            track.add(at + beat * BEAT, bass(hz(root) * (1 if hz(root) > 45 else 2), length * BEAT * 0.96), 0.29, wet=0)
        for k, note in enumerate(run_):
            accent = 1.0 if k % 4 == 0 else 0.72 if k % 2 == 0 else 0.55
            track.add(at + k * BEAT / 2, pluck(hz(note), bright=1.7), 0.42 * accent * arpeggio, pan=-0.35 + 0.1 * k, wet=0.3, echo=0.30)
        for beat in range(4):
            t = at + beat * BEAT
            if beat % 2 == 0:
                track.add(t, kick(), 0.46 * drums, wet=0.02)
            else:
                track.add(t, clap(track.rng), 0.42 * drums, pan=0.08, wet=0.35)
            for k in range(2):
                track.add(t + k * BEAT / 2, shaker(track.rng), (0.50 if k else 0.28) * drums, pan=0.3, wet=0.1)


def motif(track, at, gain=1.0):
    """The three notes of the logo, f - x - t, over a wide chord."""
    for k, (note, g) in enumerate((("A5", 0.75), ("D6", 0.8), ("F#6", 1.0))):
        track.add(at + k * BEAT / 2, bell(hz(note)), 0.34 * g * gain, pan=(-0.3, 0, 0.3)[k], wet=0.55, echo=0.25)


def impact(track, at, gain=1.0):
    track.add(at, kick(), 0.80 * gain, wet=0.1)
    track.add(at, clap(track.rng), 0.28 * gain, wet=0.6)
    t = times(1.8)
    shine = band(track.rng.standard_normal((len(t), 2)), 5000, 12000) * np.exp(-t / 0.45)[:, None]
    track.add(at, shine, 0.045 * gain, wet=0.3)


def finish(x, name, fade_in=0.0, fade_out=0.0):
    """To LOUDNESS, peaks held below -1.5 dBFS, written as 16 bit FLAC."""
    if fade_in:
        k = int(fade_in * SR)
        x[:k] *= np.linspace(0, 1, k)[:, None]
    if fade_out:
        k = int(fade_out * SR)
        x[-k:] *= (np.linspace(1, 0, k) ** 1.5)[:, None]
    x = x / np.abs(x).max() * 0.5
    for _ in range(3):
        x = x * 10 ** ((LOUDNESS - loudness(x)) / 20)
        limit = 10 ** (-1.5 / 20)
        knee = limit * 0.7
        over = np.abs(x) > knee
        x = np.where(over, np.sign(x) * (knee + (limit - knee) * np.tanh((np.abs(x) - knee) / (limit - knee))), x)
    path = OUT / f"{name}.flac"
    pcm = (np.clip(x, -1, 1) * 32767).round().astype("<i2").tobytes()
    subprocess.run(["ffmpeg", "-y", "-v", "error", "-f", "s16le", "-ar", str(SR), "-ac", "2", "-i", "-",
                    "-compression_level", "8", str(path)], input=pcm, check=True)
    print(f"  {path.relative_to(ROOT)}  {len(x) / SR:.3f} s  {loudness(x):.1f} LUFS  peak {20 * np.log10(np.abs(x).max()):.1f} dBFS")


def loudness(x):
    """Integrated loudness (ITU-R BS.1770, gated), as ffmpeg's ebur128 measures it."""
    from scipy.signal import lfilter
    y = lfilter([1.53512485958697, -2.69169618940638, 1.19839281085285], [1, -1.69065929318241, 0.73248077421585], x, axis=0)
    y = lfilter([1.0, -2.0, 1.0], [1, -1.99004745483398, 0.99007225036621], y, axis=0)
    size, hop = int(0.4 * SR), int(0.1 * SR)
    power = np.array([(y[i:i + size] ** 2).mean(0).sum() for i in range(0, len(y) - size + 1, hop)])
    level = -0.691 + 10 * np.log10(power + 1e-12)
    power = power[level > -70]
    gate = -0.691 + 10 * np.log10(power.mean()) - 10
    return -0.691 + 10 * np.log10(power[-0.691 + 10 * np.log10(power) > gate].mean())


def music():
    OUT.mkdir(parents=True, exist_ok=True)
    # the opening; it hits when the logo is complete (2.0 s), the loop takes over at 4.0 s
    tr = Track(6.0)
    for k, note in enumerate(("D5", "A4", "D5", "E5", "A5")):      # one note per typed character of "<fxt>"
        tr.add(TYPE_AT[k], pluck(hz(note), bright=0.8), 0.50, pan=-0.3 + 0.12 * k, wet=0.3, echo=0.35)
    for k, note in enumerate(("D5", "F#5", "A5", "D6")):           # the closing tag appears at once
        tr.add(CLOSE_AT + k * 0.022, pluck(hz(note)), 0.42, pan=-0.2 + 0.15 * k, wet=0.4, echo=0.35)
    tr.add(0.0, pad(("D4", "A4"), 1.6, 900, attack=1.2, release=0.4), 0.55, wet=0.5)
    tr.add(HIT - 0.95, whoosh(tr.rng, 1.15, 0.82), 0.42, wet=0.25)
    impact(tr, HIT)
    motif(tr, HIT)
    bars(tr, HIT, ["D"], arpeggio=0.55, sweep=2600)
    tr.add(WIPE_AT - 0.25, whoosh(tr.rng, 0.85, 0.5), 0.36, wet=0.25)
    finish(tr.mix(), "music-intro", fade_out=0.8)
    # the loop: the middle one of three rounds, so that echoes and reverb run on over the join
    tr = Track(24.0)
    for r in range(3):
        bars(tr, r * 8.0, ["D", "A", "Bm", "G"])
    x = tr.mix()
    finish(x[8 * SR:16 * SR], "music-bed")
    # the finale: two chords that lead home, then the same hit and the same three notes as in the opening
    tr = Track(OUTRO)
    tr.add(-0.05, whoosh(tr.rng, 0.85, 0.45), 0.36, wet=0.25)
    for at, name in ((0.0, "G"), (1.0, "A")):
        root, chord, run_ = CHORDS[name]
        tr.add(at, pad(chord, 1.0, 1900, attack=0.05, release=0.25), 0.62, wet=0.35)
        tr.add(at, bass(hz("G1") * 2 if name == "G" else hz("A1"), 0.95), 0.34, wet=0)
        for k, note in enumerate(run_[:4]):
            tr.add(at + k * BEAT / 2, pluck(hz(note)), 0.42, pan=-0.3 + 0.2 * k, wet=0.3, echo=0.3)
        tr.add(at, kick(), 0.48, wet=0.02)
        tr.add(at + BEAT, clap(tr.rng), 0.42, wet=0.35)
    tr.add(HIT - 0.95, whoosh(tr.rng, 1.15, 0.82), 0.40, wet=0.25)
    impact(tr, HIT)
    motif(tr, HIT)
    tr.add(HIT, pad(("D3", "A3", "D4", "F#4", "A4", "E5"), 2.6, 2600, attack=0.02, release=1.3), 0.62, wet=0.5)
    tr.add(HIT, bass(hz("D2"), 3.0), 0.40, wet=0)
    for k, note in enumerate(("D4", "A4", "D5", "F#5", "A5", "D6")):
        tr.add(HIT + 1.0 + k * BEAT / 2, pluck(hz(note), 1.2), 0.30 * (1 - k * 0.09), pan=-0.4 + 0.16 * k, wet=0.5, echo=0.35)
    finish(tr.mix(), "music-outro", fade_out=1.6)


# ---------------------------------------------------------------- picture

TYPE_AT = [0.125 + 0.125 * k for k in range(5)]    # "<fxt>", sixteenths
CLOSE_AT = 1.0                                     # "</fxt>" is completed by the editor
HIT = 2.0                                          # the brackets are the logo
NAME_AT = 2.75
KICKER_AT = 3.25
WIPE_AT = 4.0
MONO, SPAN = 150.0, 90.0                           # size of the code line, width of a character
# the logo's brackets in its 512 px box (as src/main/resources/img/logo-symbol.png), centre 256,256
LEFT = [(118, 122), (214, 256), (118, 390)]
RIGHT = [(394, 122), (298, 256), (394, 390)]
STROKE = 64


def clamp(u):
    return min(1.0, max(0.0, u))


def smooth(u):
    u = clamp(u)
    return u * u * (3 - 2 * u)


def out_cubic(u):
    return 1 - (1 - clamp(u)) ** 3


def in_cubic(u):
    return clamp(u) ** 3


def blend(a, b, u):
    return tuple(x + (y - x) * u for x, y in zip(a, b))


class Face:
    """A font whose text is drawn as outlines, so it can move and grow by fractions of a pixel."""

    def __init__(self, name):
        from fontTools.ttLib import TTFont
        from PIL import ImageFont
        path = FONTS / f"{name}.ttf"
        self.font = TTFont(path)
        self.glyphs, self.cmap = self.font.getGlyphSet(), self.font.getBestCmap()
        self.units = self.font["head"].unitsPerEm
        self.measure = ImageFont.truetype(str(path), 1000)          # lengths with kerning

    def width(self, text, size):
        return self.measure.getlength(text) * size / 1000

    def draw(self, c, text, x, y, size, colour, alpha=1.0):
        from fontTools.pens.cairoPen import CairoPen
        s = size / self.units
        for i, ch in enumerate(text):
            c.save()
            c.translate(x + self.width(text[:i + 1], size) - self.width(ch, size), y)
            c.scale(s, -s)
            self.glyphs[self.cmap[ord(ch)]].draw(CairoPen(self.glyphs, c))
            c.restore()
        paint(c, colour, alpha)
        c.fill()


def paint(c, colour, alpha=1.0):
    c.set_source_rgba(*(v / 255 for v in colour), alpha)


def bracket(c, points, width, colour, alpha=1.0):
    import cairocffi as cairo
    c.set_line_cap(cairo.LINE_CAP_ROUND)
    c.set_line_join(cairo.LINE_JOIN_ROUND)
    c.set_line_width(width)
    c.move_to(*points[0])
    for p in points[1:]:
        c.line_to(*p)
    paint(c, colour, alpha)
    c.stroke()


def placed(points, k, cx, cy, dx=0.0):
    return [(cx + (x - 256 + dx) * k, cy + (y - 256) * k) for x, y in points]


def mark(c, k, cx, cy, apart=0.0, alpha=1.0):
    bracket(c, placed(LEFT, k, cx, cy, -apart), STROKE * k, LIGHT, alpha)
    bracket(c, placed(RIGHT, k, cx, cy, apart), STROKE * k, ORANGE, alpha)


def echoes(c, t, k, cx, cy):
    """After the hit, thin copies of the brackets run outwards and fade."""
    for i in range(3):
        u = clamp((t - HIT - i * 0.09) / 0.8)
        if 0 < u < 1:
            a = (1 - u) ** 2 * (0.55 - i * 0.13)
            dx = 60 + 330 * out_cubic(u) + i * 26
            bracket(c, placed(LEFT, k, cx, cy, -dx), 5, LIGHT, a)
            bracket(c, placed(RIGHT, k, cx, cy, dx), 5, ORANGE, a)


class Lockup:
    """Logo, name and a line below, centred on the page."""
    K, SIZE, GAP = 0.62, 148.0, 56.0

    def __init__(self, below, below_face="Inter-Medium", below_size=54):
        self.name, self.small = Face("Inter-Bold"), Face(below_face)
        self.below, self.below_size = below, below_size
        self.mark_w = (394 - 118 + STROKE) * self.K
        self.text_w = self.name.width("FreeXmlToolkit", self.SIZE)
        left = (W - self.mark_w - self.GAP - self.text_w) / 2
        self.mark_x, self.text_x, self.y = left + self.mark_w / 2, left + self.mark_w + self.GAP, 510

    def draw(self, c, t, name_at, below_at):
        """The logo glides from the centre to its place, the name comes out from behind it."""
        u = smooth((t - name_at) / 0.55)
        x, y, k = 960 + (self.mark_x - 960) * u, 540 + (self.y - 540) * u, 1.05 + (self.K - 1.05) * u
        if t >= name_at:
            v = out_cubic((t - name_at - 0.12) / 0.6)
            edge = x + self.mark_w / 2 * k / self.K + self.GAP * 0.35
            c.save()
            c.rectangle(edge, 0, W - edge, H)
            c.clip()
            tx = self.text_x - (1 - v) * (self.text_w * 0.55)
            base = self.y + 0.73 * self.SIZE / 2 - 16
            at = tx
            for part, colour in (("Free", WHITE), ("Xml", LIGHT), ("Toolkit", WHITE)):
                self.name.draw(c, part, at, base, self.SIZE, colour, smooth(v * 1.6))
                at += self.name.width(part, self.SIZE)
            c.restore()
            w = out_cubic((t - below_at) / 0.5)
            self.small.draw(c, self.below, self.text_x + 6, base + 92 + 22 * (1 - w), self.below_size, MUTED, w)
        return x, y, k


def background(c, colour):
    paint(c, colour)
    c.paint()


def empty_card(c):
    background(c, CARD)
    paint(c, BLUE)
    c.rectangle(0, 0, W, BAR)
    c.fill()


def chevron(c, x, slope):
    """Everything to the right of a bracket-shaped edge with its tip at x (slope < 0: '<', > 0: '>')."""
    d = -slope
    c.move_to(x + d, -2)
    c.line_to(x, H / 2)
    c.line_to(x + d, H + 2)
    c.line_to(W + 900, H + 2)
    c.line_to(W + 900, -2)
    c.close_path()


def wipe(c, u, base, over):
    """`over` comes in from the right behind an orange and a blue band, all with the edge of a '<'."""
    base(c)
    reach = 387
    tip = W + 20 - (W + 20 + reach + 2 * 130 + 20) * u
    for offset, draw in ((0, ORANGE), (130, LIGHT), (260, over)):
        c.save()
        chevron(c, tip + offset, -reach)
        c.clip()
        if callable(draw):
            draw(c)
        else:
            background(c, draw)
        c.restore()


class Intro:
    def __init__(self, lang):
        self.code = Face("JetBrainsMono-Bold")
        self.lock = Lockup(KICKER[lang])
        self.seconds = INTRO

    def opening(self, c, t):
        """The typed line and the way of its inner brackets to the logo."""
        x0, base = 960 - 5.5 * SPAN, 540 + 0.33 * MONO
        text = "<fxt></fxt>"
        go = smooth((t - 1.42) / 0.58)
        typed = sum(t >= at for at in TYPE_AT)
        shift = 45.0 * go                                  # the pair "><" sits left of the centre
        for i, ch in enumerate(text):
            if i in (4, 5) and t >= 1.42:
                continue
            if i < 5:
                if i >= typed:
                    continue
                alpha, lift = 1.0, 0.0
            else:
                v = out_cubic((t - CLOSE_AT) / 0.18)
                alpha, lift = v, 10 * (1 - v)
            side = -1 if i < 4 else 1
            x = x0 + i * SPAN + shift + side * 420 * in_cubic((t - 1.42) / 0.45)
            alpha *= 1 - smooth((t - 1.42) / 0.40)
            if alpha > 0:
                self.code.draw(c, ch, x, base + lift, MONO, WHITE if ch in "fxt" else MUTED, alpha)
        if t < 1.42:                                       # the caret stands between the two tags
            if t < CLOSE_AT + 0.05 or (t * 2) % 1 < 0.6:
                paint(c, LIGHT)
                c.rectangle(x0 + typed * SPAN - 3, base - 0.80 * MONO, 6, MONO * 1.0)
                c.fill()
            return
        # '>' and '<' of the code font as lines: the same places at the start, the logo's at the end
        s = MONO / 1000
        thin = [[(76, 545), (478, 329), (76, 113)], [(524, 545), (122, 329), (524, 113)]]
        for points, target, i, colour in ((thin[0], LEFT, 4, LIGHT), (thin[1], RIGHT, 5, ORANGE)):
            start = [(x0 + i * SPAN + px * s, base - py * s) for px, py in points]
            grow = 1 + 0.10 * np.sin(np.pi * clamp((t - 1.42) / 0.58))
            end = placed(target, 1.05 * grow, 960, 540, (-1 if i == 4 else 1) * 46 * np.sin(np.pi * go))
            bracket(c, [blend(a, b, go) for a, b in zip(start, end)], 16 + (STROKE * 1.05 - 16) * go,
                    blend(MUTED, colour, smooth((t - 1.42) / 0.3)))

    def dark(self, c, t):
        background(c, NAVY)
        if t < HIT:
            self.opening(c, t)
            return
        x, y, k = self.lock.draw(c, t, NAME_AT, KICKER_AT)
        echoes(c, t, 1.05, 960, 540)
        push = 9 * np.exp(-(t - HIT) / 0.12) * np.cos((t - HIT) * 30)
        mark(c, k * (1 + 0.05 * np.exp(-(t - HIT) / 0.10)), x, y, -push * 0.4)

    def draw(self, c, t):
        if t < WIPE_AT:
            self.dark(c, t)
        else:
            wipe(c, smooth((t - WIPE_AT) / 0.55), lambda c: self.dark(c, t), empty_card)


class Outro:
    def __init__(self):
        self.lock = Lockup(URL)
        self.seconds = OUTRO

    def dark(self, c, t):
        background(c, NAVY)
        if t < HIT:                                        # the brackets come from both sides and meet
            u = in_cubic((t - 0.9) / (HIT - 0.9))
            if t >= 0.9:
                mark(c, 1.05, 960, 540, apart=(1 - u) * 900, alpha=smooth((t - 0.9) / 0.3))
            return
        x, y, k = self.lock.draw(c, t, NAME_AT, KICKER_AT)
        echoes(c, t, 1.05, 960, 540)
        push = 9 * np.exp(-(t - HIT) / 0.12) * np.cos((t - HIT) * 30)
        mark(c, k * (1 + 0.05 * np.exp(-(t - HIT) / 0.10)), x, y, -push * 0.4)

    def draw(self, c, t):
        if t < 0.6:
            wipe(c, smooth(t / 0.55), empty_card, lambda c: self.dark(c, t))
        else:
            self.dark(c, t)
        if t > OUTRO - 0.6:
            paint(c, (0, 0, 0), clamp((t - OUTRO + 0.6) / 0.55))
            c.paint()


def frame(scene, t):
    """One picture as an RGB array."""
    import cairocffi as cairo
    import cv2
    surface = cairo.ImageSurface(cairo.FORMAT_RGB24, W, H)
    scene.draw(cairo.Context(surface), t)
    surface.flush()
    return cv2.cvtColor(np.frombuffer(surface.get_data(), np.uint8).reshape(H, W, 4), cv2.COLOR_BGRA2RGB)


def film(scene, name):
    """Encodes a scene; the colour matrix is the one make-video.py's cards and recordings have."""
    path, part = OUT / f"{name}.mp4", OUT / f"{name}.part.mp4"
    ff = subprocess.Popen(["ffmpeg", "-y", "-v", "error", "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{W}x{H}",
                           "-r", str(FPS), "-i", "-", "-vf",
                           "scale=out_color_matrix=bt601:out_range=tv:flags=bicubic+accurate_rnd+full_chroma_int,format=yuv420p",
                           "-colorspace", "smpte170m", "-color_primaries", "bt709", "-color_trc", "bt709",
                           "-c:v", "libx264", "-preset", "medium", "-crf", "12", str(part)], stdin=subprocess.PIPE)
    for i in range(round(scene.seconds * FPS)):
        ff.stdin.write(frame(scene, i / FPS).tobytes())
    ff.stdin.close()
    if ff.wait():
        raise SystemExit("ffmpeg failed")
    part.rename(path)
    print(f"  {path.relative_to(ROOT)}  {scene.seconds} s  {path.stat().st_size / 1024:.0f} KB")


def stills(folder):
    from PIL import Image
    folder.mkdir(parents=True, exist_ok=True)
    for name, scene, at in (("intro", Intro("de"), (0.7, 1.3, 1.5, 1.7, 1.87, 2.0, 2.2, 2.95, 3.8, 4.2, 4.33, 4.57)),
                            ("outro", Outro(), (0.0, 0.25, 0.4, 1.7, 2.1, 5.0))):
        for t in at:
            Image.fromarray(frame(scene, t)).save(folder / f"{name}-{t:.2f}.png")


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--only", choices=("music", "picture"))
    ap.add_argument("--stills", type=Path, metavar="DIR", help="only write a few frames as PNG")
    args = ap.parse_args()
    if args.stills:
        stills(args.stills)
        return
    if args.only != "picture":
        music()
    if args.only != "music":
        OUT.mkdir(parents=True, exist_ok=True)
        for lang in KICKER:
            film(Intro(lang), f"intro-{lang}")
        film(Outro(), "outro")


if __name__ == "__main__":
    main()
