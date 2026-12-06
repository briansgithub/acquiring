"""Generate the bundled degree cues with Kokoro v1.0 and WORLD vocoder.

Install kokoro-onnx==0.6.1, pyworld, scipy, numpy, onnx==1.23.2, and onnxruntime.
Get the full-precision kokoro-v1.0.onnx and voices-v1.0.bin from
https://github.com/thewh1teagle/kokoro-onnx/releases/tag/model-files-v1.0
The Kokoro-82M model is Apache-2.0: https://huggingface.co/hexgrad/Kokoro-82M.
"""

import argparse
from pathlib import Path
import tempfile

from kokoro_onnx import Kokoro
import numpy as np
import onnx
import onnxruntime
import pyworld as pw
from scipy import signal

RATE = 24_000
DEGREES = ("one", "two", "three", "four", "five", "six", "seven")
# C3 through B4 (24 semitones): matches af_heart's natural alto/mezzo range and
# sits above smartphone speaker roll-off, eliminating runtime pitch shifting.
ROOT_PITCHES = range(48, 72)
# C3 through B3 (12 semitones): pre-pitched mode announcements.
MODE_PITCHES = range(48, 60)
VOICE = "af_heart"

# Concise musician phrasing so multi-word suffixes fit real tempos cleanly.
SUFFIXES = {
    "min": "mˈaɪnɚ",
    "seven": "sˈɛvən",
    "sev_maj": "mˈeɪdʒɚ sˈɛvən",
    "sev_min": "mˈaɪnɚ sˈɛvən",
    "min_sev_maj": "mˈaɪnɚ mˈeɪdʒɚ sˈɛvən",
    "dim": "dɪmˈɪnɪʃt",
    "dim_sev": "dɪmˈɪnɪʃt sˈɛvən",
    "half_dim": "hˈæf dɪmˈɪnɪʃt",
    "aug": "ˈɔɡmɛntɪd",
    "sus_two": "sˈʌs tˈu",
    "sus_four": "sˈʌs fˈɔɹ",
    "sus_two_four": "sˈʌs tˈu fˈɔɹ",
    "seventh_sus_two": "sˈɛvən sˈʌs tˈu",
    "seventh_sus_four": "sˈɛvən sˈʌs fˈɔɹ",
    "seventh_sus_two_four": "sˈɛvən sˈʌs tˈu fˈɔɹ",
}
ACCIDENTALS = {"flat": "flˈæt", "sharp": "ʃˈɑɹp"}
MELODY_FUNCTIONS = {
    "root": "root",
    "second": "second",
    "third": "third",
    "fourth": "fourth",
    "fifth": "fifth",
    "sixth": "sixth",
    "seventh": "seventh",
    "ninth": "ninth",
    "eleventh": "eleventh",
    "thirteenth": "thirteenth",
    "passing": "passing",
    "chromatic_passing": "chromatic passing",
    "upper_neighbor": "upper neighbor",
    "lower_neighbor": "lower neighbor",
    "anticipation": "anticipation",
    "suspension": "suspension",
    "retardation": "retardation",
    "held_over": "held over",
    "appoggiatura": "appoggiatura",
    "escape": "escape",
    "leading": "leading",
    "pedal": "pedal",
    "color": "color",
    "chromatic_color": "chromatic color",
    "one": "one",
    "two": "two",
    "three": "three",
    "four": "four",
    "five": "five",
    "six": "six",
    "seven": "seven",
}
MODES = (
    "major", "minor", "dorian", "phrygian", "lydian", "mixolydian", "locrian",
    "ionian", "aeolian", "harmonic minor", "phrygian dominant",
)


def clarify_seven(samples, timings, first_frame):
    # This take has a prominent /s/ and a much quieter second syllable.
    # Lift the /ən/ without boosting the sibilant or adding a syllable break.
    token_frames = {
        t.phoneme: round(t.start * RATE) - first_frame for t in timings
    }
    gain = np.interp(
        np.arange(len(samples)),
        [0, token_frames["ɛ"], token_frames["v"], token_frames["ə"]],
        [0.6, 0.6, 1.0, 3.2],
    )
    samples = samples * gain
    window = RATE // 100
    levels = np.sqrt(np.mean(samples[:len(samples) // window * window].reshape(-1, window) ** 2, axis=1))
    last = np.flatnonzero(levels > levels.max() * 0.007)[-1]
    return samples[:(last + 3) * window]


def synthesize(model, word, clarify=False):
    lead = "hˈiɹ ɪz ðə kjˈu. "
    samples, rate, timings = model.create_timed(
        lead + word + ". nˈaʊ lˈɪsən əɡˈɛn.",
        voice=VOICE, is_phonemes=True, trim=False,
        sentence_pause=0, clause_pause=0,
    )
    start = len(model.tokenizer.known(lead))
    stop = start + len(model.tokenizer.known(word))
    if rate != RATE or "".join(t.phoneme for t in timings[start:stop]) != model.tokenizer.known(word):
        raise ValueError(f"Unexpected synthesis timing for {word!r}")
    first = max(0, round(timings[start].start * RATE) - 240)
    last = round(timings[stop - 1].end * RATE)
    cue = samples[first:last + 480]
    return clarify_seven(cue, timings[start:stop], first) if clarify else cue


def _clarity_eq(samples):
    """100 Hz high-pass + subtle +2.5 dB presence bell at 3.2 kHz for phone speaker clarity."""
    x = np.asarray(samples, dtype=np.float64)
    # 2nd-order Butterworth high-pass at 100 Hz.
    b_hp, a_hp = signal.butter(2, 100.0 / (RATE / 2.0), btype="highpass")
    x = signal.lfilter(b_hp, a_hp, x)

    # Peaking EQ: +2.5 dB at 3200 Hz, Q = 1.2 (RBJ audio EQ cookbook).
    gain_db = 2.5
    f0 = 3200.0
    q = 1.2
    a_amp = 10.0 ** (gain_db / 40.0)
    w0 = 2.0 * np.pi * f0 / RATE
    alpha = np.sin(w0) / (2.0 * q)
    cos_w0 = np.cos(w0)
    b0 = 1.0 + alpha * a_amp
    b1 = -2.0 * cos_w0
    b2 = 1.0 - alpha * a_amp
    a0 = 1.0 + alpha / a_amp
    a1 = -2.0 * cos_w0
    a2 = 1.0 - alpha / a_amp
    b_eq = np.array([b0, b1, b2]) / a0
    a_eq = np.array([1.0, a1 / a0, a2 / a0])
    return signal.lfilter(b_eq, a_eq, x)


def _warp_spectral_envelope(sp, warp_factor):
    """Subtle formant frequency scaling so low/high notes stay warm and open."""
    if abs(warp_factor - 1.0) < 1e-3:
        return sp
    n_bins = sp.shape[1]
    bins = np.arange(n_bins, dtype=np.float64)
    src_bins = np.clip(bins / warp_factor, 0.0, n_bins - 1.0)
    idx0 = np.floor(src_bins).astype(np.int64)
    idx1 = np.minimum(idx0 + 1, n_bins - 1)
    frac = src_bins - idx0
    return np.ascontiguousarray(sp[:, idx0] * (1.0 - frac) + sp[:, idx1] * frac, dtype=np.float64)


def pitched_variants(samples, pitches=ROOT_PITCHES):
    """Resynthesize [samples] at each MIDI note in [pitches] using WORLD vocoder."""
    x = np.asarray(samples, dtype=np.float64)
    target_len = len(x)
    f0, t = pw.harvest(x, RATE, f0_floor=70.0, f0_ceil=500.0, frame_period=5.0)
    f0 = pw.stonemask(x, f0, t, RATE)
    sp = pw.cheaptrick(x, f0, t, RATE)
    ap = pw.d4c(x, f0, t, RATE)

    voiced = f0 > 0.0
    if np.any(voiced):
        median_f0 = float(np.median(f0[voiced]))
        # Retain 15% of the natural relative pitch contour (clamped within +/-40 cents)
        # so the voice sounds alive while staying unmistakably locked to target_hz.
        rel_ratio = np.ones_like(f0)
        rel_ratio[voiced] = np.clip((f0[voiced] / median_f0) ** 0.15, 2.0 ** (-40.0 / 1200.0), 2.0 ** (40.0 / 1200.0))
    else:
        median_f0 = 200.0
        rel_ratio = np.ones_like(f0)

    for midi in pitches:
        target_hz = 440.0 * (2.0 ** ((midi - 69) / 12.0))
        tuned_f0 = np.zeros_like(f0)
        tuned_f0[voiced] = target_hz * rel_ratio[voiced]
        # Subtle 15% formant scaling toward target pitch avoids pinched highs & hollow lows.
        formant_warp = float((target_hz / max(median_f0, 80.0)) ** 0.15)
        warped_sp = _warp_spectral_envelope(sp, formant_warp)
        tuned = pw.synthesize(tuned_f0, warped_sp, ap, RATE, frame_period=5.0)
        if len(tuned) >= target_len:
            tuned = tuned[:target_len]
        else:
            tuned = np.pad(tuned, (0, target_len - len(tuned)))
        yield tuned


def pcm(samples):
    """Apply clarity EQ, RMS loudness normalization with soft-clip ceiling, and edge fades."""
    x = _clarity_eq(samples)
    fade = min(120, len(x) // 2)
    if fade > 0:
        x[:fade] *= np.linspace(0.0, 1.0, fade)
        x[-fade:] *= np.linspace(1.0, 0.0, fade)
    # RMS loudness normalization over active speech frames (above -30 dB of peak)
    # so plosive words ("six", "flat") match vowel-heavy words ("one", "four").
    peak = float(np.max(np.abs(x)))
    if peak > 1e-6:
        active = x[np.abs(x) > peak * 0.03]
        rms = float(np.sqrt(np.mean(active ** 2))) if len(active) > 0 else float(np.sqrt(np.mean(x ** 2)))
        target_rms = 0.22
        if rms > 1e-6:
            x = x * (target_rms / rms)
        # Soft-clip ceiling at ~0.85 (-1.4 dBFS) to preserve dynamics without harsh clipping.
        ceiling = 0.85
        x = ceiling * np.tanh(x / ceiling)
    return np.clip(np.round(x * 32_767.0), -32_768, 32_767).astype("<i2").tobytes()


def load_model(model_path, voices_path, timed_path):
    graph = onnx.load(model_path)
    duration = next(node.output[0] for node in graph.graph.node if node.name == "/encoder/Cast")
    graph.graph.node.append(onnx.helper.make_node("Identity", [duration], ["duration"]))
    graph.graph.output.append(onnx.helper.make_tensor_value_info("duration", onnx.TensorProto.INT64, [None, None]))
    onnx.save(graph, timed_path)
    session = onnxruntime.InferenceSession(str(timed_path), providers=["CPUExecutionProvider"])
    return Kokoro.from_session(session, str(voices_path))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("model", type=Path)
    parser.add_argument("voices", type=Path)
    output = Path(__file__).resolve().parents[1] / "app/src/main/res/raw"
    cues = {
        **{f"root_degree_{word}": word for word in DEGREES},
        **{f"root_suffix_{key}": phonemes for key, phonemes in SUFFIXES.items()},
        **{f"root_accidental_{key}": phonemes for key, phonemes in ACCIDENTALS.items()},
        **{f"melody_fn_{key}": word for key, word in MELODY_FUNCTIONS.items()},
        **{f"mode_{name.replace(' ', '_')}": name for name in MODES},
    }
    parser.add_argument("--only", nargs="+", choices=sorted(cues), help="Regenerate only the named PCM resources.")
    args = parser.parse_args()
    with tempfile.TemporaryDirectory() as temp:
        model = load_model(args.model, args.voices, Path(temp) / "timed.onnx")
        for name in args.only or cues:
            word = cues[name]
            phonemes = word if name.startswith("root_suffix_") or name.startswith("root_accidental_") else model.tokenizer.phonemize(word, "en-us")
            samples = synthesize(model, phonemes, clarify=name == "root_degree_seven")
            pitches = MODE_PITCHES if name.startswith("mode_") else ROOT_PITCHES
            rendered = b"".join(map(pcm, pitched_variants(samples, pitches=pitches)))
            (output / f"{name}.pcm").write_bytes(rendered)
            print(f"Generated {name}.pcm ({len(rendered):,} bytes, {len(pitches)} pitches)")


if __name__ == "__main__":
    main()
