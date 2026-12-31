"""Build the classic alarm tones bundled in app/src/main/res/raw (classic_*.ogg).

usage: py -3.13 scripts/tones/make_classic_tones.py [--out DIR] [--keep-wav] [--only NAME[,NAME]]

Needs numpy, scipy and an ffmpeg with libvorbis on PATH. The random parts are seeded, so a rerun
makes the same sound. Every tone is synthesized here, nothing is sampled: mono 44.1 kHz Vorbis,
levelled to -13 LUFS (the two tones already in res/raw sit at -12.5 and -13.7) with true peaks
under -1 dBFS. Each tone is built as one exact period of a periodic signal (bells use circular
convolution, so a ring's tail wraps into the next cycle) and the file repeats that period, so the
app's looping player runs from the last sample straight into the first with no click.

Four classic_* files are recordings and aren't built here: classic_twin_bell, classic_rooster,
classic_car_horn and classic_brass_band. They were cut and levelled to the same targets.
"""
import argparse
import re
import shutil
import subprocess
import sys
import tempfile
import wave
from pathlib import Path

import numpy as np
from scipy import signal

sys.stdout.reconfigure(encoding="utf-8", errors="replace")

SR = 44100
TARGET_LUFS = -13.0
MAX_TRUE_PEAK = -1.0
NYQ_LIMIT = 0.45 * SR
REPO = Path(__file__).resolve().parents[2]
RAW = REPO / "app" / "src" / "main" / "res" / "raw"


def samples(sec):
    return int(round(sec * SR))


def edges(x, attack=0.002, release=0.002):
    """Short linear fades so a gated tone starts and stops without a click."""
    n = len(x)
    a, r = min(samples(attack), n // 2), min(samples(release), n // 2)
    if a:
        x[:a] *= np.linspace(0.0, 1.0, a)
    if r:
        x[-r:] *= np.linspace(1.0, 0.0, r)
    return x


def pulse_from_phase(phase, freq, duty=0.5, max_k=None):
    """Band-limited pulse wave for a phase track (radians) and its instantaneous frequency.

    Harmonics above NYQ_LIMIT are masked per sample, so a sweeping tone never aliases."""
    out = np.zeros_like(phase)
    k = 1
    fmax = float(np.max(freq))
    while k * fmax < NYQ_LIMIT or (k == 1):
        if max_k and k > max_k:
            break
        coef = (2.0 / (k * np.pi)) * np.sin(k * np.pi * duty)
        if abs(coef) > 1e-9:
            mask = (k * freq) < NYQ_LIMIT
            out += mask * coef * np.cos(k * phase - k * np.pi * duty)
        k += 1
    return out


def pulse(freq_hz, dur, duty=0.5):
    n = samples(dur)
    f = np.full(n, float(freq_hz))
    phase = 2 * np.pi * np.cumsum(f) / SR
    return pulse_from_phase(phase, f, duty)


def triangle(freq_hz, dur):
    t = np.arange(samples(dur)) / SR
    out = np.zeros_like(t)
    k = 1
    while k * freq_hz < NYQ_LIMIT:
        out += ((-1) ** ((k - 1) // 2)) * np.sin(2 * np.pi * k * freq_hz * t) / (k * k)
        k += 2
    return out * (8 / np.pi ** 2)


def bandpass(x, lo, hi, order=2):
    sos = signal.butter(order, [lo, hi], btype="bandpass", fs=SR, output="sos")
    return signal.sosfilt(sos, x)


def highpass(x, hz, order=2):
    sos = signal.butter(order, hz, btype="highpass", fs=SR, output="sos")
    return signal.sosfilt(sos, x)


def resonator(x, hz, q):
    b, a = signal.iirpeak(hz, q, fs=SR)
    return signal.lfilter(b, a, x)


def circular_convolve(excitation, ir):
    """Convolve and wrap the tail around, so the result is one period of a periodic signal."""
    n = len(excitation)
    folded = np.zeros(n)
    for start in range(0, len(ir), n):
        chunk = ir[start:start + n]
        folded[:len(chunk)] += chunk
    return np.real(np.fft.ifft(np.fft.fft(excitation) * np.fft.fft(folded)))


def bell_ir(f0, partials, length):
    """Modal bell: (ratio, decay seconds, amplitude) per partial."""
    t = np.arange(samples(length)) / SR
    ir = np.zeros_like(t)
    for ratio, decay, amp in partials:
        f = f0 * ratio
        if f < NYQ_LIMIT:
            ir += amp * np.exp(-t / decay) * np.sin(2 * np.pi * f * t)
    return ir


def place(dst, src, at_sec, wrap=True):
    """Add src into dst at a time, wrapping past the end (dst is one period)."""
    start = samples(at_sec)
    idx = (start + np.arange(len(src))) % len(dst) if wrap else start + np.arange(len(src))
    np.add.at(dst, idx, src)


# ---------------------------------------------------------------- the tones

def digital_beep(rng):
    """Quartz alarm clock piezo: four quick beeps, a rest, again."""
    period = np.zeros(samples(1.0))
    beep = edges(pulse(4000, 0.07, duty=0.5), 0.001, 0.001) * 0.9
    for i in range(4):
        place(period, beep, i * 0.14)
    return period, 4


def clock_radio_buzzer(rng):
    """The harsh buzz of an old clock radio: a rattly low drone, on and off."""
    on = 0.5
    n = samples(on)
    t = np.arange(n) / SR
    tone = pulse(118, on, duty=0.12) + 0.6 * pulse(119.3, on, duty=0.18)
    rattle = 1.0 + 0.35 * np.sign(np.sin(2 * np.pi * 59 * t))
    tone = tone * rattle
    tone = resonator(tone, 1150, 2.5) * 1.4 + resonator(tone, 2600, 3.0) + 0.3 * highpass(tone, 400)
    tone = np.tanh(2.2 * tone / np.max(np.abs(tone)))
    # The drone's fundamental is below what a phone speaker plays and carries the peaks the
    # loudness meter ignores; the buzz lives in the harmonics.
    tone = highpass(tone, 320, order=4)
    tone = np.tanh(1.6 * tone / np.max(np.abs(tone)))
    period = np.zeros(samples(1.0))
    place(period, edges(tone, 0.006, 0.01), 0.0)
    return period, 4


def low_tone(rng):
    """A 520 Hz square wave, half a second on and half a second off."""
    period = np.zeros(samples(1.0))
    place(period, edges(pulse(520, 0.5), 0.004, 0.004), 0.0)
    return period, 4


def _strike_train(period_sec, ring_sec, rate_hz, bells, rng, jitter=0.0015):
    """Impulses for a hammer that alternates between bells while ringing."""
    trains = [np.zeros(samples(period_sec)) for _ in bells]
    n_strikes = int(ring_sec * rate_hz)
    for i in range(n_strikes):
        at = i / rate_hz + rng.uniform(-jitter, jitter)
        which = i % len(bells)
        idx = samples(max(at, 0.0)) % len(trains[which])
        trains[which][idx] += rng.uniform(0.85, 1.0)
    return trains


def _bells(period_sec, ring_sec, rate_hz, bells, rng, click=0.25, rattle=0.0):
    trains = _strike_train(period_sec, ring_sec, rate_hz, bells, rng)
    out = np.zeros(samples(period_sec))
    for train, (f0, partials, tail) in zip(trains, bells):
        out += circular_convolve(train, bell_ir(f0, partials, tail))
    hits = np.sum(trains, axis=0)
    if click:
        burst = highpass(rng.standard_normal(samples(0.0015)), 3000) * np.hanning(samples(0.0015))
        out += click * circular_convolve(hits, burst)
    if rattle:
        noise = bandpass(rng.standard_normal(len(out)), 350, 900)
        env = circular_convolve(hits, np.exp(-np.arange(samples(0.03)) / samples(0.008)))
        out += rattle * noise * env
    return out


GONG = [(1.0, 1.10, 1.0), (1.47, 0.80, 0.5), (2.09, 0.55, 0.35), (2.56, 0.40, 0.3), (3.65, 0.25, 0.15)]
SCHOOL = [(1.0, 0.90, 1.0), (1.51, 0.60, 0.45), (2.20, 0.42, 0.4), (2.79, 0.32, 0.25), (3.91, 0.22, 0.15)]


def rotary_phone(rng):
    """Old desk telephone: a clapper on two gongs, ring and pause."""
    bells = [(1040, GONG, 4.0), (1260, GONG, 4.0)]
    return _bells(2.8, 1.6, 20, bells, rng, click=0.15, rattle=0.15), 2


def school_bell(rng):
    """Electric school bell: one big bell, a fast striker, a long ring."""
    bells = [(880, SCHOOL, 5.0)]
    return _bells(5.4, 3.0, 38, bells, rng, click=0.2, rattle=0.25), 1


def cuckoo(rng):
    """Cuckoo clock: the little door clunks, then three cu-koos."""
    def pipe(f0, dur):
        n = samples(dur)
        t = np.arange(n) / SR
        droop = 1.0 - 0.015 * np.clip((t - (dur - 0.08)) / 0.08, 0, 1)
        phase = 2 * np.pi * np.cumsum(f0 * droop) / SR
        tone = np.sin(phase) + 0.25 * np.sin(2 * phase) + 0.12 * np.sin(3 * phase)
        breath = resonator(rng.standard_normal(n), f0, 6) * 0.08 + highpass(rng.standard_normal(n), 2500) * 0.01
        env = np.interp(t, [0, 0.025, dur - 0.06, dur], [0, 1, 0.85, 0])
        return (tone + breath) * env

    t = np.arange(samples(0.06)) / SR
    clunk = 0.6 * np.sin(2 * np.pi * 85 * t) * np.exp(-t / 0.012)
    clunk += 0.25 * bandpass(rng.standard_normal(len(t)), 1200, 2400) * np.exp(-t / 0.004)
    period = np.zeros(samples(4.0))
    place(period, clunk, 0.0)
    at = 0.12
    for _ in range(3):
        place(period, pipe(740, 0.22), at)
        place(period, pipe(587, 0.38), at + 0.30)
        at += 0.68 + 0.35
    return period, 1


def eight_bit_rise(rng):
    """Chiptune wake-up: square-wave arpeggios climbing over a triangle bass."""
    sixteenth = 0.1
    note = lambda name: 440.0 * 2 ** ((name - 69) / 12)  # noqa: E731 (MIDI number to Hz)
    C5, E5, F5, G5, A5, B5 = 72, 76, 77, 79, 81, 83
    C6, D6, E6, F6, G6, A6, B6, C7, D7 = 84, 86, 88, 89, 91, 93, 95, 96, 98
    lead = [
        C5, E5, G5, C6, E6, C6, G5, E5, C5, E5, G5, C6, E6, G6, E6, C6,
        F5, A5, C6, F6, A6, F6, C6, A5, F5, A5, C6, F6, A6, C7, A6, F6,
        G5, B5, D6, G6, B6, G6, D6, B5, G5, B5, D6, G6, B6, D7, B6, G6,
        C6, E6, G6, C7, C7, None, None, None, None, None, None, None, None, None, None, None,
    ]
    period = np.zeros(samples(sixteenth * len(lead)))
    i = 0
    while i < len(lead):
        if lead[i] is None:
            i += 1
            continue
        hold = 1
        while i + hold < len(lead) and lead[i + hold] is None and lead[i] == C7:
            hold += 1
        dur = sixteenth * hold * (0.98 if hold > 1 else 0.85)
        tone = pulse(note(lead[i]), dur, duty=0.25)
        if hold > 1:
            t = np.arange(len(tone)) / SR
            tone *= np.interp(t, [0, dur * 0.6, dur], [1.0, 0.8, 0.0])
        place(period, edges(tone, 0.002, 0.004) * 0.5, i * sixteenth)
        i += hold
    roots = [48, 41, 43, 48]
    for bar, root in enumerate(roots):
        for eighth in range(8):
            if bar == 3 and eighth >= 4:
                break
            midi = root + (12 if eighth % 2 else 0)
            place(period, edges(triangle(note(midi), 0.18), 0.003, 0.01) * 0.55, (bar * 16 + eighth * 2) * sixteenth)
    for step in range(0, len(lead), 2):
        if step >= 52:
            break
        if step % 8 == 4:
            hit = bandpass(rng.standard_normal(samples(0.08)), 1500, 8000) * np.exp(-np.arange(samples(0.08)) / samples(0.025))
            place(period, hit * 0.35, step * sixteenth)
        hat = highpass(rng.standard_normal(samples(0.03)), 7000) * np.exp(-np.arange(samples(0.03)) / samples(0.008))
        place(period, hat * 0.18, (step + 1) * sixteenth)
    return period, 1


TONES = {
    "classic_digital_beep": digital_beep,
    "classic_clock_radio_buzzer": clock_radio_buzzer,
    "classic_low_tone": low_tone,
    "classic_rotary_phone": rotary_phone,
    "classic_school_bell": school_bell,
    "classic_cuckoo": cuckoo,
    "classic_eight_bit_rise": eight_bit_rise,
}


# ---------------------------------------------------------------- output

def write_wav(path, x):
    pcm = np.clip(x, -1.0, 1.0)
    pcm = (pcm * 32767.0).astype("<i2")
    with wave.open(str(path), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(pcm.tobytes())


def measure(path):
    """Integrated loudness and true peak from ffmpeg's EBU R128 meter."""
    r = subprocess.run(
        ["ffmpeg", "-hide_banner", "-nostats", "-i", str(path), "-af", "ebur128=peak=true", "-f", "null", "-"],
        capture_output=True, text=True, encoding="utf-8", errors="replace",
    )
    summary = r.stderr.rsplit("Summary:", 1)[-1]
    lufs = float(re.search(r"I:\s+(-?[\d.]+) LUFS", summary).group(1))
    peak = float(re.search(r"Peak:\s+(-?[\d.]+|-inf) dBFS", summary).group(1))
    return lufs, peak


def build(name, make, out_dir, tmp, keep_wav):
    rng = np.random.default_rng(sum(map(ord, name)))
    period, repeats = make(rng)
    period = period / max(np.max(np.abs(period)), 1e-9) * 0.5
    x = np.tile(period, repeats)
    wav = tmp / f"{name}.wav"
    write_wav(wav, x)
    lufs, peak = measure(wav)
    gain = min(TARGET_LUFS - lufs, MAX_TRUE_PEAK - 0.6 - peak)   # Vorbis overshoots the WAV's peak a little
    out = out_dir / f"{name}.ogg"
    subprocess.run(
        ["ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-i", str(wav), "-af", f"volume={gain:.2f}dB",
         "-c:a", "libvorbis", "-q:a", "4", "-map_metadata", "-1", "-fflags", "+bitexact", "-flags:a", "+bitexact",
         str(out)],
        check=True,
    )
    if keep_wav:
        shutil.copy(wav, out_dir / f"{name}.wav")
    final_lufs, final_peak = measure(out)
    print(f"{name:28} {len(x) / SR:5.1f} s  {final_lufs:6.1f} LUFS  {final_peak:5.1f} dBTP  {out.stat().st_size // 1024:4} KB")
    return final_lufs, final_peak


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    ap.add_argument("--out", type=Path, default=RAW)
    ap.add_argument("--keep-wav", action="store_true")
    ap.add_argument("--only", default="")
    args = ap.parse_args()
    if not shutil.which("ffmpeg"):
        sys.exit("ffmpeg (with libvorbis) must be on PATH")
    wanted = [n for n in args.only.split(",") if n] or list(TONES)
    unknown = [n for n in wanted if n not in TONES]
    if unknown:
        sys.exit(f"unknown tone(s): {', '.join(unknown)}; known: {', '.join(TONES)}")
    args.out.mkdir(parents=True, exist_ok=True)
    bad = []
    with tempfile.TemporaryDirectory() as d:
        for name in wanted:
            lufs, peak = build(name, TONES[name], args.out, Path(d), args.keep_wav)
            if abs(lufs - TARGET_LUFS) > 1.0 or peak > MAX_TRUE_PEAK:
                bad.append(f"{name}: {lufs:.1f} LUFS, {peak:.1f} dBTP")
    if bad:
        sys.exit("off target: " + "; ".join(bad))


if __name__ == "__main__":
    main()
