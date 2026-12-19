"""Offline check for a short WAV containing one built-in left/right tone test only."""
from array import array
from pathlib import Path
import cmath
import itertools
import math
import statistics
import sys
import wave


def fft(samples):
    if len(samples) == 1:
        return samples
    even, odd = fft(samples[::2]), fft(samples[1::2])
    phase = -2j * math.pi / len(samples)
    data = [cmath.exp(phase*k)*v for k, v in enumerate(odd)]
    return [x+y for x, y in zip(even, data)] + [x-y for x, y in zip(even, data)]


def dominant(block, rate):
    n = len(block)
    window = [(.5 - .5 * math.cos(2*math.pi*j/(n-1))) * v for j, v in enumerate(block)]
    amplitudes = [abs(a) for a in fft(window)[:n//2]]
    k = max(range(1, len(amplitudes)-1), key=amplitudes.__getitem__)
    a, b, c = (math.log(max(1e-8, m)) for m in amplitudes[k-1:k+2])
    delta = .5*(a-c)/(a-2*b+c) if a-2*b+c else 0
    return (k+delta)*rate/n


def inspect(path):
    with wave.open(str(path), 'rb') as w:
        hz = w.getframerate()
        if (w.getnchannels(), w.getsampwidth(), w.getcomptype()) != (2, 2, 'NONE'):
            raise ValueError('Expected a stereo, PCM 16-bit WAV')
        if w.getnframes() > hz*60:
            raise ValueError('Use a short test file of at most one minute')
        data = array('h', w.readframes(w.getnframes()))
        if sys.byteorder != 'little':
            data.byteswap()
    print(path.name, hz, 'Hz,', round(len(data)/(2*hz), 3), 'seconds')
    ok = True
    starts = []
    for ch in (0, 1):
        samples = data[ch::2]
        peak = max(map(abs, samples), default=0)
        if peak < 64:
            raise ValueError('One side is silent or too weak')
        start = next(i for i, x in enumerate(samples) if abs(x) > .07*peak)
        end = len(samples)-next(i for i, x in enumerate(reversed(samples)) if abs(x) > .07*peak)
        starts.append(start)
        s = samples[start:end]
        other = data[2*start+1-ch:2*end:2]
        n = 4096 if hz >= 22050 else 2048
        freq = [dominant(s[i:i+n], hz) for i in range(0, len(s)-n+1, n)
                if max(map(abs, s[i:i+n])) > .2*peak]
        if not freq:
            raise ValueError('Test tone was too short')
        center = statistics.median(freq)
        leak = math.sqrt(sum(x*x for x in other) / max(1, sum(x*x for x in s)))
        gaps = [sum(1 for _ in g) for quiet, g in itertools.groupby(s, lambda x: abs(x) < 7) if quiet]
        ms = [round(1000*gap/hz, 1) for gap in gaps if gap > hz/1000]
        print('LR'[ch], 'median spectral peak', round(center, 2), 'Hz, other peak', max(map(abs, other)),
              'relative RMS', round(leak, 5), 'near-silence >1 ms', ms)
        ok = ok and abs(center-(440, 880)[ch]) < 6 and leak < .01 and len(s) > hz*.5
    if not ok or abs(starts[1]-starts[0]-hz) > .15*hz:
        raise ValueError('Check the test playback, channel order or separation')
    print('PASS tone frequencies, timing and channel isolation. Inspect gaps separately.')


if __name__ == '__main__':
    if len(sys.argv) < 2:
        raise SystemExit('python tests/inspect_tones.py path/to/short-test.wav')
    for filename in sys.argv[1:]:
        inspect(Path(filename))
