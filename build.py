"""Windows. python build.py <JDK> <Android build-tools/35.0.0> <platforms/android-35/android.jar> <out>"""
from pathlib import Path
import os,sys,subprocess,tempfile,secrets,zipfile
if len(sys.argv)!=5:raise SystemExit(__doc__)
jdk,tools,api,dest=map(lambda x:Path(x).resolve(),sys.argv[1:])
home=Path(__file__).resolve().parent
dest.mkdir(exist_ok=True,parents=True)
java=jdk/'bin/java.exe'
aapt=tools/'aapt2.exe'
signer=tools/'lib/apksigner.jar'
apk=dest/'StereoRecorder.apk'
with tempfile.TemporaryDirectory(dir=str(dest)) as td:
    work=Path(td)
    def call(*args):
        subprocess.run([str(i) for i in args],cwd=work,check=True)
    classes=work/'classes';classes.mkdir()
    call(aapt,'compile','--dir',home/'res','-o','res.zip')
    call(aapt,'link','-I',api,'--manifest',home/'AndroidManifest.xml','-o','unsigned.apk','res.zip')
    call(jdk/'bin/javac.exe','-encoding','UTF-8','-source','8','-target','8','-bootclasspath',
         str(tools/'core-lambda-stubs.jar')+os.pathsep+str(api),'-d',classes,*sorted((home/'src').rglob('*.java')))
    call(java,'-cp',tools/'lib/d8.jar','com.android.tools.r8.D8','--min-api','21','--lib',api,'--output',work,*sorted(classes.rglob('*.class')))
    with zipfile.ZipFile(work/'unsigned.apk','a') as z:z.write(work/'classes.dex','classes.dex')
    call(tools/'zipalign.exe','-f','4','unsigned.apk','aligned.apk')
    os.environ['PILOT_PASS']=secrets.token_urlsafe(24)
    call(jdk/'bin/keytool.exe','-genkeypair','-keystore','local.p12','-storetype','PKCS12',
         '-storepass:env','PILOT_PASS','-keyalg','RSA','-keysize','3072','-validity','3650',
         '-alias','local','-dname','CN=Stereo Recorder Local Pilot')
    call(java,'-jar',signer,'sign','--ks','local.p12','--ks-pass','env:PILOT_PASS','--v4-signing-enabled','false',
         '--out',apk,'aligned.apk')
    call(java,'-jar',signer,'verify','--verbose','--print-certs',apk)
    call(tools/'zipalign.exe','-c','4',apk)
    perms=subprocess.check_output([str(tools/'aapt.exe'),'dump','permissions',str(apk)])
    print(perms.decode('utf-8',errors='replace'))
    assert b'android.permission.INTERNET' not in perms
    assert b'android.permission.RECORD_AUDIO' in perms
    assert b'android.permission.CAPTURE_AUDIO_OUTPUT' not in perms
    print('Verified',apk)
