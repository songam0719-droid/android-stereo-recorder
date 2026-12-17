package cn.shk.stereorec;

import android.content.Context;
import android.content.Intent;
import android.media.*;
import android.media.projection.*;
import android.os.*;
import java.io.IOException;

/** One recorder per source. Only the explicit input modes open a microphone. */
final class Capture {
    private final int mode;
    private final AudioManager audio;
    private AudioRecord main,mic;
    private MediaProjection projection;
    private MediaProjection.Callback callback;
    private short[] left,playback,right;
    private int lReady,rReady;
    int rate;
    private static final int STEREO=AudioFormat.CHANNEL_IN_STEREO;
    private static final int PCM=AudioFormat.ENCODING_PCM_16BIT;
    Capture(Context c,int m){mode=m;audio=(AudioManager)c.getSystemService(Context.AUDIO_SERVICE);}
    private static int buffer(int hz,int channels){
        int min=AudioRecord.getMinBufferSize(hz,channels,PCM);
        int frameBytes=(channels==STEREO)?4:2;
        return Math.max(min,hz*frameBytes/3);
    }
    private static AudioRecord hardware(int hz,int channels) {
        return new AudioRecord(MediaRecorder.AudioSource.MIC,hz,channels,PCM,buffer(hz,channels));
    }
    private static void verify(AudioRecord r,int hz,int count)throws IOException{
        if(r==null||r.getState()!=AudioRecord.STATE_INITIALIZED||r.getChannelCount()!=count||
            r.getSampleRate()!=hz||r.getAudioFormat()!=PCM)throw new IOException("音频格式不可用");
    }
    // This class is only loaded on Android 10+.
    private static final class Playback {
        static AudioRecord create(MediaProjection projection,int hz){
            AudioPlaybackCaptureConfiguration config=new AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build();
            AudioFormat fmt=new AudioFormat.Builder().setEncoding(PCM).setSampleRate(hz)
                .setChannelMask(STEREO).build();
            return new AudioRecord.Builder().setAudioPlaybackCaptureConfig(config).setAudioFormat(fmt)
                .setBufferSizeInBytes(buffer(hz,STEREO)).build();
        }
    }
    void open(Context c,Intent token,final Runnable revoked)throws IOException {
        if(mode!=Wave.INPUT){
            if(Build.VERSION.SDK_INT<29||token==null)throw new IOException("此系统无法使用播放内录");
            MediaProjectionManager pm=(MediaProjectionManager)c.getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            projection=pm.getMediaProjection(android.app.Activity.RESULT_OK,token);
            if(projection==null)throw new IOException("未取得系统内录授权");
            callback=new MediaProjection.Callback(){@Override public void onStop(){revoked.run();}};
            projection.registerCallback(callback,new Handler(Looper.getMainLooper()));
        }
        for(int hz:new int[]{48000,44100}){
            try{
                main=mode==Wave.INPUT?hardware(hz,STEREO):Playback.create(projection,hz);
                verify(main,hz,2);
                if(mode==Wave.SPLIT){
                    mic=hardware(hz,AudioFormat.CHANNEL_IN_MONO);verify(mic,hz,1);
                    left=new short[hz/50];right=new short[hz/50];playback=new short[hz/25];
                }
                rate=hz;return;
            }catch(SecurityException denied){throw denied;}
            catch(Exception e){drop();}
        }
        throw new IOException(mode==Wave.INPUT?"设备没有提供可用的双声道输入。请检查声卡或麦克风。":
            mode==Wave.SYSTEM?"系统未提供双声道内录，请确认媒体允许捕获。":"设备不允许同时开两路，请单独试系统内录。");
    }
    void start()throws IOException{
        main.startRecording();
        if(mic!=null)mic.startRecording();
        if(main.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING||
            (mic!=null&&mic.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING))
            throw new IOException("启动录音失败，输入可能正被占用。");
    }
    private static int readFrom(AudioRecord a,short[] dst,int pos,int count)throws IOException{
        if(count==0)return 0;
        int n=Build.VERSION.SDK_INT>=23?a.read(dst,pos,count,AudioRecord.READ_NON_BLOCKING):a.read(dst,pos,count);
        if(n<0)throw new IOException("录音输入中断（"+n+"）");
        return n;
    }
    // Keep both sources on the same frame count. This is not a sample-accurate shared clock.
    int read(short[] out)throws IOException{
        if(mode!=Wave.SPLIT)return readFrom(main,out,0,out.length);
        rReady+=readFrom(main,playback,rReady,playback.length-rReady);
        lReady+=readFrom(mic,left,lReady,left.length-lReady);
        if(lReady!=left.length||rReady!=playback.length)return 0;
        Wave.foldPlayback(playback,right);
        Wave.interleave(left,right,out,lReady);lReady=0;rReady=0;return out.length;
    }
    String inputLabel(){
        if(mode==Wave.SYSTEM)return "系统播放 · 原始左右声道";
        if(mode==Wave.SPLIT)return "左侧麦克风 · 右侧媒体播放";
        if(Build.VERSION.SDK_INT>=23){
            try{
                AudioDeviceInfo d=main.getRoutedDevice();
                if(d!=null){
                    switch(d.getType()){
                        case AudioDeviceInfo.TYPE_BUILTIN_MIC:return "内置麦克风 · 环境声";
                        case AudioDeviceInfo.TYPE_USB_DEVICE:
                        case AudioDeviceInfo.TYPE_USB_HEADSET:
                        case AudioDeviceInfo.TYPE_USB_ACCESSORY: return "USB 输入 · "+d.getProductName();
                        default:return "硬件输入 · "+d.getProductName();
                    }
                }
            }catch(RuntimeException ignored){}
        }
        return "系统默认录音输入 · 可能是内置麦克风";
    }
    boolean inCall(){
        int m=audio.getMode();
        return m==AudioManager.MODE_IN_CALL||m==AudioManager.MODE_IN_COMMUNICATION;
    }
    private static void release(AudioRecord r){
        if(r==null)return;
        try{r.stop();}catch(Exception ignored){}
        try{r.release();}catch(Exception ignored){}
    }
    private void drop(){release(main);main=null;release(mic);mic=null;}
    void close(){
        drop();
        if(projection!=null){
            try{projection.unregisterCallback(callback);}catch(Exception ignored){}
            try{projection.stop();}catch(Exception ignored){}
            projection=null;
        }
    }
}
