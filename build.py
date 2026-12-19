"""python build.py <JDK> <Android build-tools/35.0.0> <platforms/android-35/android.jar> <out>"""
from pathlib import Path
import os,sys,subprocess,tempfile,secrets,zipfile
if len(sys.argv)!=5:raise SystemExit(__doc__)
jdk,tools,api,dest=map(lambda x:Path(x).resolve(),sys.argv[1:])
home=Path(__file__).resolve().parent
dest.mkdir(exist_ok=True,parents=True)
def exe(root, name):
    return root/(name + ('.exe' if os.name == 'nt' else ''))
java=exe(jdk,'bin/java')
aapt=exe(tools,'aapt2')
signer=tools/'lib/apksigner.jar'
apk=dest/'StereoRecorder.apk'
with tempfile.TemporaryDirectory(dir=str(dest)) as td:
    work=Path(td)
    def call(*args):
        subprocess.run([str(i) for i in args],cwd=work,check=True)
    classes=work/'classes';classes.mkdir()
    call(aapt,'compile','--dir',home/'res','-o','res.zip')
    call(aapt,'link','-I',api,'--manifest',home/'AndroidManifest.xml','-o','unsigned.apk','res.zip')
    call(exe(jdk,'bin/javac'),'-encoding','UTF-8','-source','8','-target','8','-bootclasspath',
         str(tools/'core-lambda-stubs.jar')+os.pathsep+str(api),'-d',classes,*sorted((home/'src').rglob('*.java')))
    call(java,'-cp',tools/'lib/d8.jar','com.android.tools.r8.D8','--min-api','19','--lib',api,'--output',work,*sorted(classes.rglob('*.class')))
    with zipfile.ZipFile(work/'unsigned.apk','a') as z:z.write(work/'classes.dex','classes.dex')
    call(exe(tools,'zipalign'),'-f','4','unsigned.apk','aligned.apk')
    key=os.environ.get('STEREO_SIGN_FILE')
    if not key:
        key='local.p12'
        os.environ['STEREO_SIGN_PASS']=secrets.token_urlsafe(28)
        call(exe(jdk,'bin/keytool'),'-genkeypair','-keystore',key,'-storetype','PKCS12',
             '-storepass:env','STEREO_SIGN_PASS','-keyalg','RSA','-keysize','3072','-validity','3650',
             '-alias','local','-dname','CN=Stereo Recorder Local Test')
    elif not os.environ.get('STEREO_SIGN_PASS') or not Path(key).is_absolute():
        raise SystemExit('Supply an absolute STEREO_SIGN_FILE path and STEREO_SIGN_PASS for a signed build.')
    call(java,'-jar',signer,'sign','--ks',key,'--ks-pass','env:STEREO_SIGN_PASS','--v4-signing-enabled','false',
         '--out',apk,'aligned.apk')
    call(java,'-jar',signer,'verify','--verbose','--print-certs',apk)
    call(exe(tools,'zipalign'),'-c','4',apk)
    perms=subprocess.check_output([str(exe(tools,'aapt')),'dump','permissions',str(apk)])
    print(perms.decode('utf-8',errors='replace'))
    assert b'android.permission.INTERNET' not in perms
    assert b'android.permission.RECORD_AUDIO' in perms
    assert b'android.permission.CAPTURE_AUDIO_OUTPUT' not in perms
    print('Verified',apk)
