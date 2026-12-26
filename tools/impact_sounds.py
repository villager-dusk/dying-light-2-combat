"""Build original melee effects from noise, damped modes and transient pulses.

Run with Python 3, NumPy, SciPy and SoundFile. No samples or game files are inputs.
"""
import argparse
import json
from pathlib import Path

import numpy as np
import soundfile as sf
from scipy.signal import butter, fftconvolve, sosfilt

ASSETS = Path(__file__).resolve().parents[1] / "src/main/resources/assets/dyinglight2_execution"
RATE = 44100
AIR = {"air_light": (.053, 520), "air_blade": (.069, 1080),
       "air_point": (.044, 1450), "air_heavy": (.094, 270)}
# Body resonance, decay time, skin attack, material texture.
BODY = {"fist": (99, .070, 1050, .52), "stab": (138, .046, 2650, .67),
        "slice": (121, .059, 4750, .85), "chop": (80, .103, 2150, .84),
        "club": (90, .095, 890, .63), "crush": (68, .138, 1410, .91)}
GUARD = {"metal": (1260, .23), "block": (760, .12), "parry": (1880, .28), "break": (898, .13)}


ADDITIONAL = ("body", "extract", "rip", "fall")


def effect(kind, seed):
    rng = np.random.default_rng(seed)
    t = np.arange(RATE, dtype=float) / RATE
    ratio = rng.uniform(.93, 1.07)
    white = lambda: rng.normal(size=len(t))

    def band(lo, hi, signal=None):
        sos = butter(2, [lo, hi], btype="band", fs=RATE, output="sos")
        x = sosfilt(sos, white() if signal is None else signal)
        return x / (x.std() + 1e-9)

    def env(delay, decay, attack=.0005):
        u = np.maximum(t - delay, 0)
        return -np.expm1(-u / attack) * np.exp(-u / decay)

    def mode(freq, decay, delay=0, bend=0, fall=.013):
        u = np.maximum(t - delay, 0)
        phase = freq * u + bend * fall * (1 - np.exp(-u / fall))
        return np.sin(2 * np.pi * ratio * phase) * env(delay, decay)

    def chips(n, length, freq, decay):
        texture = np.zeros_like(t)
        for _ in range(n):
            delay = rng.uniform(.002, length)
            f = freq * rng.uniform(.56, 1.5)
            texture += mode(f, decay * rng.uniform(.38, 1.3), delay, f * 1.2, .002) * rng.uniform(.18, .56)
        return texture

    if kind in AIR:
        width, center = AIR[kind]
        peak = .082 * ratio
        z = (t - peak) / width
        arc = np.exp(-np.square(z * np.where(z < 0, 1.25, .91)))
        gust = band(center*.35, center*1.75)
        edge = band(center*1.6, center*5.1)
        x = arc * (.72*gust + .33*edge*np.exp(-np.square(z+.35)))
        x += .28 * band(90, 420) * env(.043, width*1.1, .04)
        if kind == "air_blade":
            x += .18 * mode(2930, .075, .052, 690, .02)
        duration = peak + width*3.4
    elif kind == "effort":
        # Turbulent exhalation mixed with a rough, short voiced onset.
        rate = 79 + 62*np.exp(-np.square((t-.073)/.075)) + 11*band(5, 42)
        pulses = np.maximum(0, np.sin(2*np.pi*np.cumsum(rate*ratio)/RATE))**5
        throat = pulses * env(.006, .103, .014) + .19*white()*env(.012, .137, .041)
        x = (.72*band(355, 645, throat) + .45*band(870, 1320, throat)
             + .16*band(2420, 3420, throat) + 1.6*throat)
        x += .42*band(610, 2400)*env(.14, .12, .07)
        duration = .54
    elif kind in BODY:
        low, decay, skin, texture = BODY[kind]
        x = 1.65*mode(low, decay, .002, low*2.16) + .83*mode(low*1.87, decay*.74, .007, low)
        x += .77*band(104, 515)*env(.002, decay*.52, .003)
        x += texture*band(skin*.48, skin*1.9)*env(0, .017)
        x += .54*band(1900, 8000)*env(.001, .005)
        if kind in ("stab", "slice", "chop"):
            length = {"stab": .048, "slice": .093, "chop": .067}[kind]
            x += .58*band(1400, 6900)*env(.009, length, .012)
            x += .46*chips(24, length*1.24, 770, .007)
            x += .19*mode(2600, .073, .008, 432, .016)
            if kind == "stab":
                x += .39*band(610, 3200)*env(.095, .034, .008)
        elif kind == "crush":
            x += .73*chips(19, .086, 520, .008) + .61*mode(50, .115, .024, 113)
        elif kind == "club":
            x += .82*mode(421, .055, .003, 180) + .31*mode(802, .05, .002)
        else:
            x += .43*band(620, 2600)*env(.012, .032)
        duration = max(.34, decay*4.5)
    elif kind == "body":
        # Air expelled from a compressed cavity and a much shorter rib resonance.
        x = 1.13*mode(61, .088, .001, 136, .021) + .71*mode(104, .048, .005, 171, .023)
        x += .62*band(64, 302)*env(.001, .067, .006)
        x += .26*band(280, 890)*env(.012, .049, .007) + .25*chips(10, .061, 443, .008)
        duration = .39
    elif kind == "extract":
        # A seal opening on a straight pull, followed by a small spray.
        x = .7*band(320, 1470)*env(0, .041, .009)
        x += .68*mode(557, .018, .017, -369, .012) + .77*mode(149, .032, .021, 315, .007)
        x += .45*band(1450, 6700)*env(.021, .077, .013)
        x += .49*chips(21, .139, 980, .005)
        duration = .34
    elif kind == "rip":
        # Staggered fibres tearing along the edge, with an unpitched friction tail.
        x = .41*band(540, 2500)*env(.002, .063, .009)
        for i in range(9):
            delay = .003 + .0011*i*i + rng.uniform(0, .005)
            x += (.48-.017*i)*band(1340, 6300)*env(delay, .007)
            x += .49*mode(610-41*i, .012, delay, 583, .002)
        x += .23*band(1800, 7900)*env(.063, .058, .011) + .32*chips(13, .19, 840, .004)
        duration = .37
    elif kind == "fall":
        # Two uneven floor contacts and a cloth skid, driven by the ragdoll collision.
        x = 1.2*mode(68, .097, .002, 123, .019) + .6*mode(143, .065, .008, 109)
        x += .78*band(88, 695)*env(0, .062, .002)
        delay = rng.uniform(.061, .114)
        x += .63*mode(91, .081, delay, 184) + .68*band(130, 780)*env(delay, .042)
        x += .22*band(780, 4150)*env(.031, .134, .024) + .18*chips(13, .24, 830, .013)
        duration = .62
    elif kind == "wet":
        x = .64*band(580, 3940)*env(.004, .071, .011) + chips(48, .153, 704, .005)
        for _ in range(10):
            x += mode(rng.uniform(820, 2730), .006, rng.uniform(.028, .22), -613, .004)*.28
        duration = .31
    elif kind in GUARD:
        f, decay = GUARD[kind]
        x = 1.12*mode(145, .058, .002, 260) + band(800, 9100)*env(0, .019)
        for i, mul in enumerate((.53, 1, 1.63, 2.81, 3.7)):
            x += mode(f*mul, decay/(1+.26*i), .0009*i)*.24
            x += mode(f*mul * rng.uniform(1.013, 1.068), decay*.55, .004+.0015*i)*.15
        x += .57*band(3500, 8300)*env(.012, .048)
        x += .57*band(340, 1850)*env(.006, .034) + chips(8, .047, 1820, .011)
        if kind == "break":
            x += chips(33, .24, 1340, .016) + mode(108, .112, .065, 310)
        duration = min(.98, decay*4.8)
    else:
        f, count, span = {"bone": (1160, 18, .065), "wood": (487, 10, .08),
                          "stone": (1850, 35, .134)}[kind]
        x = .74*band(810, 7320)*env(.001, .013) + chips(count, span, f, .009)
        x += mode(f*.46, .025, .002, 370) + mode(176 if kind=="bone" else 113, .055, 0, 290)
        if kind == "stone":
            x += .69*band(410, 2420)*env(.012, .054)
        duration = .33
    # Scattered early reflections and a short diffuse tail keep the transient in front.
    if kind in BODY or kind in GUARD or kind in ("wood", "stone", "bone"):
        echo = band(170, 4200) * env(.017, .078, .016)
        echo = .21 * echo / np.linalg.norm(echo)
        for delay, gain in ((.013, .11), (.029, -.081), (.051, .055)):
            echo[int(delay*RATE*ratio)] += gain
        x += fftconvolve(x, echo)[:len(t)]
        duration = min(.98, duration+.14)
    x = x[:int(RATE*duration)]
    x = sosfilt(butter(2, 34, btype="highpass", fs=RATE, output="sos"), x)
    x = np.tanh(1.63*x/np.max(np.abs(x)))
    x[:40] *= np.linspace(0, 1, 40)
    x[-1500:] *= np.linspace(1, 0, 1500)
    return .83*x


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--additional-only", action="store_true")
    args = parser.parse_args()
    out = ASSETS / "sounds/impact"
    out.mkdir(parents=True, exist_ok=True)
    entries = []
    for index, kind in enumerate([*AIR, *BODY, "effort", "wet", "bone", "wood", "stone", *GUARD, *ADDITIONAL]):
        sounds = []
        for take in range(1, 4):
            name = f"{kind}_{take}"
            if not args.additional_only or kind in ADDITIONAL:
                sf.write(out / (name+".ogg"), effect(kind, 79607+index*11+take), RATE, subtype="VORBIS")
            sounds.append("dyinglight2_execution:impact/" + name)
        entries.append(f'  "impact.{kind}": ' + json.dumps({"sounds": sounds}))
    manifest = ASSETS / "sounds.json"
    original = manifest.read_text(encoding="utf-8")
    # Keep unrelated events intact, including ones added after a previous generation.
    saved = {k: v for k, v in json.loads(original).items() if not k.startswith("impact.")}
    prefix = original.split(',\n  "impact.', 1)[0].rstrip()
    if '"impact.' not in original:
        prefix = prefix[:-1].rstrip()
    content = prefix + ",\n" + ",\n".join(entries) + "\n}\n"
    try:
        events = json.loads(content)
    except json.JSONDecodeError:
        events = {}
    if {k: v for k, v in events.items() if not k.startswith("impact.")} != saved or not events:
        saved.update(json.loads("{" + ",".join(entries) + "}"))
        content = json.dumps(saved, ensure_ascii=False, indent=2) + "\n"
    manifest.write_text(content, encoding="utf-8")


if __name__ == "__main__":
    main()
