package cn.shk.stereorec;

import android.media.*;
import android.os.Build;

/** User-requested stereo self-test. Only these quiet synthetic tones allow capture. */
final class Tones {
    static void play(){
        if(Build.VERSION.SDK_INT<29)return;
        // Let the output mixer settle before the two known test signals.
        // Silence is sent to the player only. Never rewrite the captured WAV.
        short[] test=Wave.testTones();
        short[] pcm=new short[48000+test.length];
        System.arraycopy(test,0,pcm,48000,test.length);
        AudioAttributes attr=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_ALL).build();
        AudioTrack track=new AudioTrack.Builder().setAudioAttributes(attr)
            .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setSampleRate(48000).build())
            .setBufferSizeInBytes(pcm.length*2).setTransferMode(AudioTrack.MODE_STATIC).build();
        try{
            if(track.write(pcm,0,pcm.length)!=pcm.length)throw new IllegalStateException("tone write");
            track.play();
            long until=android.os.SystemClock.elapsedRealtime()+3200;
            while(track.getPlaybackHeadPosition()<pcm.length/2&&android.os.SystemClock.elapsedRealtime()<until)
                android.os.SystemClock.sleep(25);
        }finally{track.release();}
    }
}
