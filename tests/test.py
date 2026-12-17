"""python tests/test.py <JDK directory> [sample folder]"""
from pathlib import Path
import sys, tempfile, subprocess, wave, array, math
root=Path(__file__).resolve().parents[1]
jdk=Path(sys.argv[1]).resolve()/'bin'
with tempfile.TemporaryDirectory() as td:
    dest=Path(sys.argv[2]).resolve() if len(sys.argv)>2 else Path(td)/'test'
    subprocess.run([str(jdk/'javac'),'-encoding','UTF-8','-d',td,
        str(root/'src/cn/shk/stereorec/Wave.java'),str(root/'tests/WaveTest.java')],check=True)
    subprocess.run([str(jdk/'java'),'-cp',td,'cn.shk.stereorec.WaveTest',str(dest)],check=True)
    with wave.open(str(dest/'calibration.wav'),'rb') as w:
        assert (w.getframerate(),w.getnchannels(),w.getsampwidth(),w.getnframes())==(48000,2,2,96000)
        data=array.array('h',w.readframes(96000))
        if sys.byteorder!='little':data.byteswap()
    for i,hz in enumerate((440,880)):
        block=data[i*96000:(i+1)*96000]
        assert not any(block[1-i::2])
        a=block[i::2]
        count=sum(x>0 and y<=0 for x,y in zip(a,a[1:]))
        assert abs(count-hz*.7)<2
        print('Half',i+1,'tone',hz,'Hz, opposite channel silent, RMS',round(math.sqrt(sum(x*x for x in a)/len(a))))
    print('PASS independently parsed stereo reference')
