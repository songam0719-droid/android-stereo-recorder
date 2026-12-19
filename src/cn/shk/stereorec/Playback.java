package cn.shk.stereorec;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.media.*;
import android.media.projection.*;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;

/** Kept in a separate class so an Android 4.x VM never loads projection APIs. */
final class Playback implements Capture.Play {
    private final MediaProjection projection;
    private AudioTrack clock;
    private final MediaProjection.Callback callback;

    static Intent request(Context c){
        MediaProjectionManager pm=(MediaProjectionManager)c.getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        return pm.createScreenCaptureIntent();
    }
    Playback(Context c,Intent token,final Runnable end)throws IOException{
        if(token==null)throw new IOException("请授权本次系统内录");
        MediaProjectionManager pm=(MediaProjectionManager)c.getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        projection=pm.getMediaProjection(Activity.RESULT_OK,token);
        if(projection==null)throw new IOException("系统未授权本次内录");
        callback=new MediaProjection.Callback(){@Override public void onStop(){end.run();}};
        try{projection.registerCallback(callback,new Handler(Looper.getMainLooper()));}
        catch(RuntimeException e){close();throw e;}
    }
    @Override public AudioRecord create(int rate,int channels){
        AudioPlaybackCaptureConfiguration config=new AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build();
        AudioFormat fmt=new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(rate).setChannelMask(Capture.mask(channels)).build();
        return new AudioRecord.Builder().setAudioPlaybackCaptureConfig(config).setAudioFormat(fmt)
            .setBufferSizeInBytes(Capture.bytes(rate,channels,true)).build();
    }
    // Some audio HALs cannot create a playback capture while their output
    // profile is idle. Start a short loop of zero samples, with no audio
    // focus, routing or volume changes. Only after user consent, on failure.
    @Override public boolean prime(){
        if(clock!=null)return true;
        try{
            AudioAttributes attr=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
            int rate=48000;
            short[] silence=new short[rate/5];
            clock=new AudioTrack.Builder().setAudioAttributes(attr)
                .setAudioFormat(new AudioFormat.Builder().setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).build())
                .setBufferSizeInBytes(silence.length*2).setTransferMode(AudioTrack.MODE_STATIC).build();
            if(clock.write(silence,0,silence.length)!=silence.length){unprime();return false;}
            clock.setLoopPoints(0,silence.length/2,-1);clock.play();
            for(int i=0;i<10&&clock.getPlaybackHeadPosition()==0;i++)android.os.SystemClock.sleep(8);
            return true;
        }catch(RuntimeException e){unprime();return false;}
    }
    @Override public void unprime(){
        if(clock!=null){
            try{clock.stop();}catch(RuntimeException ignored){}
            try{clock.release();}catch(RuntimeException ignored){}
            clock=null;
        }
    }
    @Override public void close(){
        unprime();
        try{projection.unregisterCallback(callback);}catch(RuntimeException ignored){}
        try{projection.stop();}catch(RuntimeException ignored){}
    }
}
