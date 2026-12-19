"""python tests/test.py <JDK directory> [empty sample folder] [--long]"""
from pathlib import Path
import sys, tempfile, subprocess, wave, array, math, xml.etree.ElementTree as ET

long_test = '--long' in sys.argv
if long_test:
    sys.argv.remove('--long')
if len(sys.argv) not in (2, 3):
    raise SystemExit(__doc__)
root = Path(__file__).resolve().parents[1]
jdk = Path(sys.argv[1]).resolve() / 'bin'
src = root / 'src/cn/shk/stereorec'
classes = 'Plan Signal Wave Timeline RateConverter CallCheck'.split()
manifest = ET.parse(root / 'AndroidManifest.xml')
android = '{http://schemas.android.com/apk/res/android}'
assert manifest.find('uses-sdk').get(android + 'minSdkVersion') == '19'
perms = {x.get(android + 'name').split('.')[-1] for x in manifest.findall('uses-permission')}
assert perms == {'RECORD_AUDIO', 'POST_NOTIFICATIONS', 'FOREGROUND_SERVICE',
                 'FOREGROUND_SERVICE_MEDIA_PROJECTION', 'FOREGROUND_SERVICE_MICROPHONE'}
assert manifest.find('application').get(android + 'allowBackup') == 'false'
for x in manifest.find('application'):
    if x.get(android + 'name', '').endswith(('.Main', '.Recorder', '.Widget')):
        assert x.get(android + 'exported') == 'false'
print('PASS permissions and private entry points')

with tempfile.TemporaryDirectory() as td:
    dest = Path(sys.argv[2]).resolve() if len(sys.argv) > 2 else Path(td) / 'test'
    dest.mkdir(exist_ok=True, parents=True)
    if any(dest.iterdir()):
        raise SystemExit('Use an empty folder for samples')
    subprocess.run([str(jdk / 'javac'), '-encoding', 'UTF-8', '-d', td,
                    *(str(src / (name + '.java')) for name in classes),
                    str(root / 'tests/WaveTest.java'), str(root / 'tests/LongSession.java')], check=True)
    subprocess.run([str(jdk / 'java'), '-cp', td, 'cn.shk.stereorec.WaveTest', str(dest)], check=True)
    samples = list(dest.glob('*.wav'))
    assert len(samples) >= 20
    for path in samples:
        with wave.open(str(path), 'rb') as w:
            assert w.getnchannels() in (1, 2)
            assert w.getsampwidth() == 2 and w.getcomptype() == 'NONE'
            assert path.stat().st_size == 44 + w.getnframes()*2*w.getnchannels()
            assert w.getnframes() > 0
    with wave.open(str(next(dest.glob('calibration_*.wav'))), 'rb') as w:
        assert (w.getframerate(), w.getnchannels(), w.getsampwidth(), w.getnframes()) == (48000, 2, 2, 96000)
        data = array.array('h', w.readframes(96000))
        if sys.byteorder != 'little':
            data.byteswap()
    for i, hz in enumerate((440, 880)):
        block = data[i*96000:(i+1)*96000]
        assert not any(block[1-i::2])
        a = block[i::2]
        count = sum(x > 0 and y <= 0 for x, y in zip(a, a[1:]))
        assert abs(count-hz*.7) < 2
        print('Half', i+1, 'tone', hz, 'Hz, opposite channel silent, RMS',
              round(math.sqrt(sum(x*x for x in a)/len(a))))
    print('PASS independently parsed', len(samples), 'WAV files')
    if long_test:
        with tempfile.TemporaryDirectory() as directory:
            subprocess.run([str(jdk / 'java'), '-Xmx32m', '-cp', td,
                            'cn.shk.stereorec.LongSession', directory, '3600'], check=True)
            with wave.open(str(next(Path(directory).glob('longSession_*.wav'))), 'rb') as w:
                assert w.getnframes() == 3600*16000 and w.getnchannels() == 2 and w.getsampwidth() == 2
                print('PASS one-hour output with 32 MiB Java heap')
