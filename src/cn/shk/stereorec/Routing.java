package cn.shk.stereorec;

import android.content.Context;
import android.content.pm.PackageManager;
import android.media.*;
import android.os.Build;

/** Uses the public audio routing APIs. Never changes the system call route. */
final class Routing {
    static int call(Context c){
        try{
            AudioManager am=(AudioManager)c.getSystemService(Context.AUDIO_SERVICE);
            int mode=am.getMode();
            if(mode==AudioManager.MODE_IN_CALL)return Plan.PHONE;
            if(mode==AudioManager.MODE_IN_COMMUNICATION)return Plan.VOIP;
        }catch(RuntimeException ignored){}
        return Plan.NONE;
    }
    static boolean licensed(Context c){
        // The regular APK does not request this system-only permission.
        return c.getPackageManager().checkPermission("android.permission.CAPTURE_AUDIO_OUTPUT",
            c.getPackageName())==PackageManager.PERMISSION_GRANTED;
    }
    static int choose(Context c,int choice){
        return Plan.pick(choice,Build.VERSION.SDK_INT,call(c),usbId(c)!=0,licensed(c));
    }
    static boolean raw(Context c){
        if(Build.VERSION.SDK_INT<24)return false;
        try{
            AudioManager am=(AudioManager)c.getSystemService(Context.AUDIO_SERVICE);
            return "true".equalsIgnoreCase(am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED));
        }catch(RuntimeException ignored){return false;}
    }
    static int rate(Context c){
        try{
            AudioManager am=(AudioManager)c.getSystemService(Context.AUDIO_SERVICE);
            return Integer.parseInt(am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE));
        }catch(RuntimeException ignored){return 0;}
    }
    static boolean silenced(AudioRecord r){
        if(r==null||Build.VERSION.SDK_INT<29)return false;
        try{return Modern.silenced(r);}catch(RuntimeException ignored){return false;}
    }
    static int usbId(Context c){
        if(Build.VERSION.SDK_INT<23)return 0;
        try{return Ports.id(c);}catch(RuntimeException ignored){return 0;}
    }
    static int[] usbRates(Context c,int id){
        if(Build.VERSION.SDK_INT<23||id==0)return null;
        try{return Ports.rates(c,id);}catch(RuntimeException ignored){return null;}
    }
    static AudioRecord indexed(int source,int hz,int size){
        if(Build.VERSION.SDK_INT<23)throw new IllegalStateException("USB channel selection");
        return Ports.indexed(source,hz,size);
    }
    static boolean prefer(Context c,AudioRecord r,int id){
        if(Build.VERSION.SDK_INT<23||id==0)return false;
        try{return Ports.prefer(c,r,id);}catch(RuntimeException ignored){return false;}
    }
    static int deviceId(AudioRecord r){
        if(Build.VERSION.SDK_INT<23||r==null)return 0;
        try{return Ports.deviceId(r);}catch(RuntimeException ignored){return 0;}
    }
    static String name(AudioRecord r){
        if(Build.VERSION.SDK_INT<23||r==null)return "硬件输入";
        try{return Ports.name(r);}catch(RuntimeException ignored){return "硬件输入";}
    }
    private static final class Modern {
        static boolean silenced(AudioRecord rec){
            AudioRecordingConfiguration cfg=rec.getActiveRecordingConfiguration();
            return cfg!=null&&cfg.isClientSilenced();
        }
    }
    private static final class Ports {
        static AudioDeviceInfo find(Context c,int id){
            AudioManager am=(AudioManager)c.getSystemService(Context.AUDIO_SERVICE);
            AudioDeviceInfo any=null;
            for(AudioDeviceInfo d:am.getDevices(AudioManager.GET_DEVICES_INPUTS)){
                int t=d.getType();
                if(t!=AudioDeviceInfo.TYPE_USB_DEVICE&&t!=AudioDeviceInfo.TYPE_USB_HEADSET&&
                    t!=AudioDeviceInfo.TYPE_USB_ACCESSORY)continue;
                if(id!=0){if(id==d.getId())return d;continue;}
                if(any==null)any=d;
                for(int ch:d.getChannelCounts())if(ch==2)return d;
            }
            return any;
        }
        static int id(Context c){AudioDeviceInfo d=find(c,0);return d==null?0:d.getId();}
        static int[] rates(Context c,int id){
            AudioDeviceInfo d=find(c,id);return d==null?null:d.getSampleRates();
        }
        // Some USB endpoints expose channel numbers rather than left/right positions.
        static AudioRecord indexed(int source,int hz,int size){
            AudioFormat f=new AudioFormat.Builder().setSampleRate(hz)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelIndexMask(3).build();
            return new AudioRecord.Builder().setAudioSource(source).setAudioFormat(f)
                .setBufferSizeInBytes(size).build();
        }
        static boolean prefer(Context c,AudioRecord rec,int id){
            AudioDeviceInfo d=find(c,id);return d!=null&&rec.setPreferredDevice(d);
        }
        static int deviceId(AudioRecord r){
            AudioDeviceInfo d=r.getRoutedDevice();return d==null?0:d.getId();
        }
        static String name(AudioRecord r){
            AudioDeviceInfo d=r.getRoutedDevice();
            if(d==null)return "硬件输入";
            switch(d.getType()){
                case AudioDeviceInfo.TYPE_BUILTIN_MIC:return "手机麦克风";
                case AudioDeviceInfo.TYPE_USB_DEVICE:
                case AudioDeviceInfo.TYPE_USB_HEADSET:
                case AudioDeviceInfo.TYPE_USB_ACCESSORY:return "USB 输入";
                case AudioDeviceInfo.TYPE_WIRED_HEADSET:return "有线耳麦";
                case AudioDeviceInfo.TYPE_BLUETOOTH_SCO:
                case AudioDeviceInfo.TYPE_BLE_HEADSET:return "蓝牙耳麦";
                default:return "硬件输入";
            }
        }
    }
}
