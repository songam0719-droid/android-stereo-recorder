package cn.shk.stereorec;

import java.io.*;
import java.util.Arrays;

/** Optional local stress test. All signals are generated, no microphone or network. */
public final class LongSession {
    public static void main(String[] args)throws Exception{
        int seconds=Integer.parseInt(args[1]);
        if(seconds<1||seconds>3600)throw new IllegalArgumentException("Choose 1-3600 seconds");
        long max=Runtime.getRuntime().maxMemory();
        if(max>32L*1024*1024)throw new AssertionError("Use -Xmx32m, current maximum is "+max);
        File dir=new File(args[0]);
        int rate=16000;
        long need=(long)seconds*rate*10+32L*1024*1024;
        if(!dir.isDirectory()||dir.getUsableSpace()<need)throw new IOException("Not enough temporary space");
        Timeline q=new Timeline(rate,1,2);
        RateConverter mic=new RateConverter(11025,rate,1,221);
        Wave wave=new Wave(dir,"longSession",rate,Plan.AUTO,1,2);
        short[] left=new short[221],pair=new short[640],out=new short[3*320];
        int blocks=seconds*50,drained=0;
        for(int i=0;i<blocks;i++){
            int samples=220+(i%2);
            short marker=(short)(1000+i/50);
            Arrays.fill(left,marker);
            int n=mic.convert(left,samples);
            q.offer(0,mic.samples,n);
            Arrays.fill(pair,(short)-marker);
            q.offer(1,pair,320);
            int frames;
            while((frames=q.drain(out,false))!=0){wave.write(out,frames);drained+=frames;}
        }
        int n;
        while((n=q.drain(out,true))!=0){wave.write(out,n);drained+=n;}
        if(drained!=rate*seconds||q.dropped(0)!=0||q.dropped(1)!=0)throw new AssertionError("timebase");
        Wave.Result result=wave.finish();
        if(result.channels!=2||result.millis!=1000L*seconds||result.file.length()!=44L+4L*drained)
            throw new AssertionError("file length");
        try(RandomAccessFile f=new RandomAccessFile(result.file,"r")){
            for(int sec=0;sec<seconds;sec++){
                int marker=1000+sec;
                f.seek(44L+4L*(sec*rate+rate/2));
                int a=Short.reverseBytes(f.readShort()),b=Short.reverseBytes(f.readShort());
                if(a!=marker||b!=-marker)throw new AssertionError("offset at second "+sec);
            }
        }
        System.out.println("PASS "+seconds+" seconds, "+drained+" stereo frames, one pair checked every second");
    }
}
