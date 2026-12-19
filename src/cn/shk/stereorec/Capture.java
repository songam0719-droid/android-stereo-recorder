package cn.shk.stereorec;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.*;
import android.os.Build;
import android.os.SystemClock;
import java.io.IOException;

/**
 * Opens only user-selected, publicly available input sources on stock Android.
 * Format negotiation includes actual startRecording(), not just construction.
 */
final class Capture {
    interface Play {AudioRecord create(int rate,int channels);boolean prime();void unprime();void close();}
    interface Cancel {boolean requested();}
    private static final int PLAY=-2;
    private static final int PCM=AudioFormat.ENCODING_PCM_16BIT;
    final Context context;
    final int initialCall,request,usb;
    final boolean mono;
    final Cancel cancel;
    int rate,a,b,mode;
    String change="";
    private Play playback;
    private Part first,second;
    private Timeline queue;
    private int attempts;
    private final int[] blocked=new int[3];
    private long opened;

    Capture(Context c,int kind,boolean allowMono,int usbId,Cancel cancel){
        context=c;request=mode=kind;mono=allowMono;usb=usbId;
        initialCall=Routing.call(c);this.cancel=cancel;
    }
    static int mask(int channels){
        return channels==2?AudioFormat.CHANNEL_IN_STEREO:AudioFormat.CHANNEL_IN_MONO;
    }
    static int bytes(int hz,int channels,boolean virtual){
        int min=AudioRecord.getMinBufferSize(hz,mask(channels),PCM);
        if(min<=0&&!virtual)return -1;
        int frame=2*channels;
        return Math.max(Math.max(0,min)*2,hz/4*frame)/frame*frame+frame;
    }
    private static void release(AudioRecord rec){
        if(rec==null)return;
        try{rec.stop();}catch(RuntimeException ignored){}
        try{rec.release();}catch(RuntimeException ignored){}
    }

    private final class Part {
        final int source,hz,count;
        final short[] data;
        int restarts;
        boolean indexed;
        RateConverter converter;
        AudioRecord rec;
        long started;
        Part(int source,int hz,int count){
            this.source=source;this.hz=hz;this.count=count;
            data=new short[Math.max(1,hz/50)*count];
        }
        boolean open(){
            AudioRecord fresh=null;
            try{
                if(source==PLAY){
                    if(playback==null)return false;
                    fresh=playback.create(hz,count);
                }else if(indexed){
                    fresh=Routing.indexed(source,hz,bytes(hz,count,true));
                }else{
                    int size=bytes(hz,count,false);if(size<=0)return false;
                    fresh=new AudioRecord(source,hz,mask(count),PCM,size);
                }
                if(fresh.getState()!=AudioRecord.STATE_INITIALIZED||fresh.getSampleRate()!=hz||
                    fresh.getChannelCount()!=count||fresh.getAudioFormat()!=PCM)return false;
                if(request==Plan.USB&&!Routing.prefer(context,fresh,usb))return false;
                if(cancel.requested())return false;
                fresh.startRecording();started=SystemClock.elapsedRealtime();
                if(fresh.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING){
                    if(source!=PLAY)blocked[count]++;
                    return false;
                }
                if(request==Plan.USB){
                    for(int i=0;i<12&&!cancel.requested()&&Routing.deviceId(fresh)==0;i++)SystemClock.sleep(10);
                    if(Routing.deviceId(fresh)!=usb)return false;
                }
                rec=fresh;fresh=null;return true;
            }catch(SecurityException e){throw e;}
            catch(RuntimeException unsupported){return false;}
            finally{release(fresh);}
        }
        void close(){release(rec);rec=null;}
        void matchRate(int target){
            if(target!=hz)converter=new RateConverter(hz,target,count,data.length/count);
        }
        void feed(int lane)throws IOException{
            int space=queue.space(lane);
            int n=read(converter==null?space:converter.inputLimit(space));
            if(n<=0)return;
            if(converter==null)queue.offer(lane,data,n);
            else{
                int frames=converter.convert(data,n);
                queue.offer(lane,converter.samples,frames);
            }
        }
        int read(int available)throws IOException{
            if(rec==null||available<=0)return 0;
            if(request==Plan.USB&&Routing.deviceId(rec)!=usb)
                throw new IOException("USB 输入已断开，已停止");
            int size=Math.min(data.length,available*count);
            int n;
            try{
                n=Build.VERSION.SDK_INT>=23?rec.read(data,0,size,AudioRecord.READ_NON_BLOCKING):rec.read(data,0,size);
            }catch(IllegalStateException bad){n=AudioRecord.ERROR_INVALID_OPERATION;}
            if(n>=0){
                if(n%count!=0)throw new IOException("设备返回了不完整的声道数据");
                return n/count;
            }
            if(cancel.requested())return 0;
            close();
            if(n==AudioRecord.ERROR_DEAD_OBJECT&&restarts++==0&&Routing.call(context)==initialCall&&open()){
                change="输入曾中断，已恢复";return 0;
            }
            if(queue==null||((first==null||first.rec==null)&&(second==null||second.rec==null)))
                throw new IOException("录音输入中断，错误码 "+n);
            change=(source==PLAY?"播放声":"一路输入")+"中断，正在保留另一路";
            return 0;
        }
    }

    private Part attempt(int src,int hz,int channels){
        return attempt(src,hz,channels,false);
    }
    private Part attempt(int src,int hz,int channels,boolean indexed){
        if(cancel.requested())return null;
        // Stop probing if a pre-10 handset has entered a call during startup.
        if(Build.VERSION.SDK_INT<29&&initialCall==Plan.NONE&&Routing.call(context)!=Plan.NONE)return null;
        if(++attempts>2&&SystemClock.elapsedRealtime()-opened>3600)return null;
        Part p=new Part(src,hz,channels);p.indexed=indexed;
        return p.open()?p:null;
    }
    private boolean hardware(int[] rates,boolean tryMono){
        boolean raw=Routing.raw(context);
        int[] src=Plan.inputs(raw,initialCall!=Plan.NONE,request==Plan.USB);
        SharedPreferences prefs=context.getSharedPreferences("audio_formats",Context.MODE_PRIVATE);
        String key=request+"_"+initialCall;
        String known=prefs.getString(key,"");
        boolean exclusive=Build.VERSION.SDK_INT<29&&initialCall!=Plan.NONE&&request==Plan.INPUT;
        for(Plan.Format f:Plan.formats(rates,src,tryMono,known)){
            // Several initialized but rejected inputs during a pre-10 call
            // indicate occupation. Still try mono separately if permitted.
            if(exclusive&&blocked[f.channels]>=3)continue;
            first=attempt(f.source,f.rate,f.channels);
            if(first==null&&request==Plan.USB&&f.channels==2&&f.source==Plan.MIC)
                first=attempt(f.source,f.rate,2,true);
            if(first!=null){
                if(!f.toString().equals(known))prefs.edit().putString(key,f.toString()).apply();
                return true;
            }
            if(cancel.requested())break;
        }
        return false;
    }
    private Part player(int[] rates,boolean allowOne){
        Part p=attempt(PLAY,rates[0],2);
        if(p!=null||cancel.requested())return p;
        boolean primed=playback.prime();
        try{
            for(int channels=2;channels>=(allowOne?1:2);channels--)
                for(int hz:rates){
                    if(cancel.requested())return null;
                    if(!primed&&hz==rates[0]&&channels==2)continue;
                    p=attempt(PLAY,hz,channels);
                    if(p!=null)return p;
                }
            return null;
        }finally{playback.unprime();}
    }
    private boolean official(int[] rates){
        // Requires a preinstalled manufacturer build with CAPTURE_AUDIO_OUTPUT.
        // No request for elevated privileges is made by the installed app.
        if(!Routing.licensed(context)||initialCall==Plan.NONE)return false;
        for(int hz:rates){
            first=attempt(MediaRecorder.AudioSource.VOICE_UPLINK,hz,1);
            if(first!=null){
                try{second=attempt(MediaRecorder.AudioSource.VOICE_DOWNLINK,hz,1);}
                finally{if(second==null){first.close();first=null;}}
                if(second!=null)return true;
            }
        }
        for(int hz:rates){
            first=attempt(MediaRecorder.AudioSource.VOICE_CALL,hz,2);
            if(first!=null)return true;
        }
        if(mono)for(int hz:rates){
            first=attempt(MediaRecorder.AudioSource.VOICE_CALL,hz,1);
            if(first!=null)return true;
        }
        return false;
    }
    void start(Intent token,Runnable revoke)throws IOException{
        if(request==Plan.USB&&usb==0)throw new IOException("未检测到 USB 音频输入");
        if(Plan.projection(request)){
            if(Build.VERSION.SDK_INT<29)throw new IOException("这台手机只能录硬件输入");
            playback=new Playback(context,token,revoke);
        }
        opened=SystemClock.elapsedRealtime();
        int[] rates=Plan.rates(Build.VERSION.SDK_INT<23,initialCall!=Plan.NONE,
            Routing.usbRates(context,usb),Routing.rate(context));
        if(request==Plan.OEM){
            if(!official(rates))throw new IOException("厂商通话源不可用，请重新选择输入");
        }else if(request==Plan.SYSTEM){
            first=player(rates,mono);
        }else if(request==Plan.AUTO||request==Plan.SPLIT){
            // A one-channel microphone and one-channel player are still two independent inputs.
            boolean found=hardware(rates,true);
            if(found){
                second=player(Plan.prefer(first.hz,rates),true);
                if(second==null&&request==Plan.SPLIT)throw new IOException("两路无法同时启动，试试自动选择");
                if(second==null){
                    mode=Plan.INPUT;change="只有麦克风输入，可能录不到对方";
                    if(first.count==1&&!mono)throw new IOException("只有单声道输入");
                }
            }else if(request==Plan.AUTO){
                first=player(rates,mono);
                if(first!=null){mode=Plan.SYSTEM;change="麦克风不可用，仅保留系统播放";}
            }
        }else hardware(rates,mono);
        if(first==null){
            if(request==Plan.USB)throw new IOException("USB 未正确接入，未切换到手机麦克风");
            if(initialCall!=Plan.NONE)throw new IOException("通话应用占用音频，建议用另一台手机或独立双路输入");
            if(!mono)throw new IOException("没有可用的双声道输入，可在录音设置中允许单声道");
            throw new IOException("音频输入不可用，请检查录音权限和设备");
        }
        rate=second==null?first.hz:Math.max(first.hz,second.hz);a=first.count;b=second==null?0:second.count;
        if(second!=null){
            first.matchRate(rate);second.matchRate(rate);
            queue=new Timeline(rate,a,b);
            queue.startOffset(1,(int)((second.started-first.started)*rate/1000));
        }
    }
    int read(short[] dest)throws IOException{
        if(queue==null){
            int n=first.read(dest.length/a);
            if(n>0)System.arraycopy(first.data,0,dest,0,n*a);
            return n;
        }
        first.feed(0);second.feed(1);
        return queue.drain(dest,false);
    }
    int flush(short[] dest){return queue==null?0:queue.drain(dest,true);}
    boolean denied(){return first!=null&&Routing.silenced(first.rec);}
    String route(){
        if(mode==Plan.USB)return "USB 输入";
        if(mode==Plan.SYSTEM)return "系统播放";
        if(mode==Plan.OEM)return b>0?"通话上行 / 下行":"厂商通话源";
        return second==null?Routing.name(first.rec):"麦克风 / 播放声";
    }
    String status(){
        if(!change.isEmpty())return change;
        if(queue!=null&&(queue.dropped(0)>rate/2||queue.dropped(1)>rate/2))return "一路输入断续，请检查两边的声音";
        return "";
    }
    // On API 19–22 read() can block. After a stop request let the HAL wake the reader.
    void wakeLegacy(){
        Part p=first;
        if(p!=null&&p.rec!=null)try{p.rec.stop();}catch(RuntimeException ignored){}
    }
    void close(){
        if(first!=null)first.close();if(second!=null)second.close();
        if(playback!=null)playback.close();
    }
}
