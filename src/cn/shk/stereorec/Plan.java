package cn.shk.stereorec;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/** Input policy independent of the Android UI. All probes are within an approved session. */
final class Plan {
    static final int AUTO=0, INPUT=1, SYSTEM=2, SPLIT=3, USB=4, OEM=5;
    static final int NONE=0, PHONE=1, VOIP=2;
    static final String[] NAMES={"自动选择","麦克风","系统内录","麦克风 + 播放","USB 输入","厂商通话源"};
    static final int DEFAULT=0, MIC=1, RECOGNITION=6, RAW=9;

    static int pick(int chosen,int sdk,int call,boolean external,boolean licensed) {
        if(chosen==USB)return USB;
        if(chosen==INPUT)return INPUT;
        if(chosen==SYSTEM||chosen==SPLIT)return sdk>=29?chosen:-1;
        if(chosen!=AUTO)return -1;
        if(external&&sdk>=23)return USB;
        if(call!=NONE&&licensed)return OEM;
        return sdk>=29?AUTO:INPUT;
    }
    static boolean projection(int mode){return mode==SYSTEM||mode==SPLIT||mode==AUTO;}
    static boolean mic(int mode){return mode!=SYSTEM;}
    static String callName(int call){return call==PHONE?"电话通话":call==VOIP?"网络通话":"";}
    static boolean yieldToCall(int sdk,int startCall,int now,int mode){
        return sdk<29&&mode==INPUT&&startCall==NONE&&now!=NONE;
    }

    // Unprocessed mode avoids voice filtering where a device advertises it.
    static int[] inputs(boolean raw,boolean activeCall,boolean ext) {
        if(ext)return new int[]{MIC,DEFAULT};
        if(raw&&!activeCall)return new int[]{RAW,MIC,RECOGNITION,DEFAULT};
        if(raw)return new int[]{MIC,RAW,RECOGNITION,DEFAULT};
        return new int[]{MIC,RECOGNITION,DEFAULT};
    }
    static int[] rates(boolean old,boolean call,int[] nativeRates,int hint){
        LinkedHashSet<Integer> set=new LinkedHashSet<>();
        if(nativeRates!=null){
            for(int p:new int[]{48000,44100,32000,16000,22050,8000})
                for(int r:nativeRates)if(r==p)set.add(r);
        }
        if(call)set.add(16000);
        if(hint==48000||hint==44100)set.add(hint);
        set.add(old?44100:48000);
        set.add(old?48000:44100);
        for(int r:new int[]{16000,32000,22050,8000,11025})set.add(r);
        int[] out=new int[set.size()];int i=0;
        for(Integer r:set)out[i++]=r;
        return out;
    }

    static int[] prefer(int rate,int[] rates){
        LinkedHashSet<Integer> order=new LinkedHashSet<>();order.add(rate);
        for(int r:rates)order.add(r);
        int[] output=new int[order.size()];int j=0;
        for(int r:order)output[j++]=r;
        return output;
    }
    static final class Format {
        final int rate,source,channels;
        Format(int hz,int src,int count){rate=hz;source=src;channels=count;}
        @Override public String toString(){return rate+":"+source+":"+channels;}
    }
    static List<Format> formats(int[] rates,int[] sources,boolean allowMono){
        return formats(rates,sources,allowMono,"");
    }
    static List<Format> formats(int[] rates,int[] sources,boolean allowMono,String known){
        ArrayList<Format> out=new ArrayList<>();
        for(int count=2;count>=(allowMono?1:2);count--)
            for(int i=0;i<rates.length;i++)
                for(int j=0;j<(i<3?sources.length:1);j++)
                    out.add(new Format(rates[i],sources[j],count));
        // Reuse a format only within its own channel group. A remembered
        // mono setup must never suppress stereo on a newly connected device.
        for(int i=0;i<out.size();i++){
            Format f=out.get(i);
            if(!f.toString().equals(known))continue;
            int at=i;
            while(at>0&&out.get(at-1).channels==f.channels)at--;
            if(at<i){out.remove(i);out.add(at,f);}
            break;
        }
        return out;
    }
}
