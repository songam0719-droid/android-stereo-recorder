package cn.shk.stereorec;

import java.io.*;
import java.util.Locale;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Single-pass capture to private storage. A two-source session temporarily keeps
 * both original channel pairs. Choose the output layout only after stopping.
 * A crash while rendering leaves the original .part for a later recovery attempt.
 */
final class Wave {
    static final long MAX=0xffffffffL-36;
    static final int HEAD=44, STRICT=8, TRIAL=16;
    static final long RESERVE=5L*1024*1024;
    final int rate,mode,a,b,tracks;
    final boolean strict,trial;
    final Signal first=new Signal(),second=new Signal();
    final File tmp;
    final String stem;
    long frames;
    private RandomAccessFile out;
    private byte[] buf=new byte[0];

    static final class Result {
        final File file;
        final String origin,quality;
        final int channels;
        final long millis;
        Result(File file,String origin,String quality,int channels,long millis){
            this.file=file;this.origin=origin;this.quality=quality;this.channels=channels;this.millis=millis;
        }
        String message(){
            if(file==null)return "仅有底噪".equals(quality)?"只检测到底噪，未生成录音":"没有录到声音，未保存空白文件";
            String check=CallCheck.note(quality);
            if(!check.isEmpty())return "自检 · "+check;
            return "已保存 "+clock(millis)+" · "+origin+" · "+quality;
        }
    }
    static final class Info {
        int hz,channels;
        long duration;
        static Info read(File f){
            Info i=new Info();
            try(RandomAccessFile r=new RandomAccessFile(f,"r")){
                r.seek(22);i.channels=Short.reverseBytes(r.readShort());i.hz=Integer.reverseBytes(r.readInt());
                if(i.channels<1||i.channels>2||i.hz<8000||i.hz>192000)return null;
                i.duration=(f.length()-HEAD)*500L/i.channels/i.hz;
                return i;
            }catch(IOException ignored){return null;}
        }
    }

    private static byte[] header(int hz,int ch,long bytes){
        return ByteBuffer.allocate(HEAD).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0x46464952).putInt((int)(36+bytes)).putInt(0x45564157)
            .putInt(0x20746d66).putInt(16).putShort((short)1).putShort((short)ch)
            .putInt(hz).putInt(hz*2*ch).putShort((short)(ch*2)).putShort((short)16)
            .putInt(0x61746164).putInt((int)bytes).array();
    }
    private static void pack(short[] src,int n,byte[] dest){
        for(int i=0,j=0;i<n;i++){
            int x=src[i];dest[j++]=(byte)x;dest[j++]=(byte)(x>>8);
        }
    }
    private static void unpack(byte[] src,int n,short[] dest){
        for(int i=0;i<n;i++)dest[i]=(short)((src[2*i]&255)|(src[2*i+1]<<8));
    }
    private Wave(String stem,File tmp,int hz,int mode,int a,int b)throws IOException{
        strict=(mode&STRICT)!=0;trial=(mode&TRIAL)!=0;mode&=~(STRICT|TRIAL);
        if(hz<8000||hz>192000||a<1||a>2||b<0||b>2||mode<0||mode>=Plan.NAMES.length)
            throw new IOException("录音格式无效");
        this.rate=hz;this.mode=mode;this.a=a;this.b=b;tracks=a+b;
        this.tmp=tmp;this.stem=stem;
    }
    Wave(File dir,String base,int hz,int mode,int a,int b)throws IOException{
        this(base,new File(dir,base+"."+mode+"."+a+"."+b+".part"),hz,mode,a,b);
        if(!tmp.createNewFile())throw new IOException("临时文件重名，请重试");
        out=new RandomAccessFile(tmp,"rw");
        try{out.write(header(rate,tracks,0));}
        catch(IOException ex){out.close();throw ex;}
    }
    long neededFree(){
        // During two-source rendering the final file may need four more bytes per frame.
        return RESERVE+(b>0?frames*4L:0);
    }
    void write(short[] pcm,int count)throws IOException{
        if(count<0||count>pcm.length/tracks)throw new IOException("录音帧不完整");
        if((frames+count)*2*tracks>MAX)throw new IOException("已到 WAV 文件上限");
        int bytes=count*tracks*2;
        if(buf.length<bytes)buf=new byte[bytes];
        pack(pcm,bytes/2,buf);out.write(buf,0,bytes);
        inspect(pcm,count);
    }
    private void inspect(short[] pcm,int count){
        first.inspect(pcm,0,count,tracks,a);
        if(b>0)second.inspect(pcm,a,count,tracks,b);
        frames+=count;
    }
    Result finish()throws IOException{
        try{out.setLength(HEAD+frames*2*tracks);out.getFD().sync();}
        finally{out.close();out=null;}
        return render(false);
    }

    private Result render(boolean recovered)throws IOException{
        if(frames==0||(first.empty()&&second.empty())){
            tmp.delete();return new Result(null,"","全程静音",0,0);
        }
        if(first.quiet()&&second.quiet()){
            tmp.delete();return new Result(null,"","仅有底噪",0,0);
        }
        boolean pair=b>0;
        boolean oneUseful=first.quiet()!=second.quiet();
        boolean merge=pair&&(mode==Plan.SPLIT||mode==Plan.OEM||(!oneUseful&&!first.empty()&&!second.empty()));
        boolean last=pair&&!merge&&(first.empty()||(!second.quiet()&&first.quiet()));
        // Never invent a second channel from one mono stream. In strict mode
        // retain the real two-source layout even if one input stayed silent.
        if(strict&&pair&&!merge&&(last?b:a)==1)merge=true;
        int channels=merge?2:last?b:a;
        String source=mode==Plan.OEM?"通话源":mode==Plan.USB?"USB":
            mode==Plan.SYSTEM?"系统播放":merge?"麦克风和播放":last?"仅播放":
            pair?"仅麦克风":"麦克风";
        Signal result=first;
        File file=tmp;
        if(pair){
            result=new Signal();
            file=new File(tmp.getParentFile(),tmp.getName()+".render");
            int leftRule=first.foldRule(a),rightRule=second.foldRule(b);
            byte[] block=new byte[4096*tracks*2];
            short[] raw=new short[4096*tracks],pcm=new short[4096*channels];
            try(RandomAccessFile from=new RandomAccessFile(tmp,"r");
                RandomAccessFile to=new RandomAccessFile(file,"rw")){
                from.seek(HEAD);to.setLength(0);to.write(header(rate,channels,frames*2*channels));
                for(long i=0;i<frames;i+=4096){
                    int n=(int)Math.min(frames-i,4096);
                    from.readFully(block,0,n*tracks*2);
                    unpack(block,n*tracks,raw);
                    for(int k=0,u=0,v=0;k<n;k++,u+=tracks){
                        if(merge){
                            pcm[v++]=Signal.fold(raw,u,leftRule);
                            pcm[v++]=Signal.fold(raw,u+a,rightRule);
                        }else{
                            int p=u+(last?a:0);
                            pcm[v++]=raw[p];if(channels==2)pcm[v++]=raw[p+1];
                        }
                    }
                    result.inspect(pcm,0,n,channels,channels);
                    pack(pcm,n*channels,block);
                    to.write(block,0,n*channels*2);
                }
                to.getFD().sync();
            }catch(IOException e){file.delete();throw e;}
        }else{
            try(RandomAccessFile f=new RandomAccessFile(tmp,"rw")){
                f.setLength(HEAD+frames*2*channels);f.seek(0);
                f.write(header(rate,channels,frames*2*channels));f.getFD().sync();
            }
        }
        String note=trial?CallCheck.evaluate(file,rate,channels,frames):result.label(channels,rate);
        File dest=new File(tmp.getParentFile(),stem+"_"+source+"_"+note+(recovered?"_恢复":"")+".wav");
        if(dest.exists()||!file.renameTo(dest))throw new IOException("未能保存，请重新打开应用恢复");
        if(pair)tmp.delete();
        return new Result(dest,source,note,channels,frames*1000L/rate);
    }

    static Result repair(File f)throws IOException{
        if(!f.getName().endsWith(".part"))return null;
        File render=new File(f.getParentFile(),f.getName()+".render");
        if(render.exists()&&!render.delete())throw new IOException("无法清理上次未完成的输出");
        String[] key=f.getName().split("\\.");
        if(key.length!=5)throw new IOException("无法识别录音片段");
        if(f.length()<=HEAD){f.delete();return null;}
        File[] files=f.getParentFile().listFiles();
        if(files!=null)for(File other:files)if(other.getName().startsWith(key[0]+"_")&&other.getName().endsWith(".wav")){
            f.delete();return null;
        }
        Wave wave;
        try(RandomAccessFile from=new RandomAccessFile(f,"r")){
            if(from.readInt()!=0x52494646)throw new IOException("无法识别录音片段");
            from.seek(8);
            if(from.readInt()!=0x57415645||from.readInt()!=0x666d7420||Integer.reverseBytes(from.readInt())!=16||
                Short.reverseBytes(from.readShort())!=1)throw new IOException("无法识别录音格式");
            int count=Short.reverseBytes(from.readShort());
            int rate=Integer.reverseBytes(from.readInt());
            try{wave=new Wave(key[0],f,rate,Integer.parseInt(key[1]),Integer.parseInt(key[2]),Integer.parseInt(key[3]));}
            catch(IllegalArgumentException e){throw new IOException("片段信息无效",e);}
            if(wave.tracks!=count||Integer.reverseBytes(from.readInt())!=rate*count*2||
                    Short.reverseBytes(from.readShort())!=count*2||Short.reverseBytes(from.readShort())!=16||
                    from.readInt()!=0x64617461)throw new IOException("录音片段头部损坏");
            long n=Math.min(MAX,f.length()-HEAD)/(count*2);
            byte[] bytes=new byte[4096*count*2];short[] pcm=new short[4096*count];
            from.seek(HEAD);
            for(long i=0;i<n;i+=4096){
                int chunk=(int)Math.min(n-i,4096);
                from.readFully(bytes,0,chunk*count*2);unpack(bytes,chunk*count,pcm);
                wave.inspect(pcm,chunk);
            }
        }
        return wave.render(true);
    }
    static short[] testTones(){
        int hz=48000;
        short[] pcm=new short[2*hz*2];
        for(int ch=0;ch<2;ch++)for(int i=0;i<33600;i++){
            double gain=Math.min(1,Math.min(i,33599-i)/720d);
            int index=(ch*hz+4800+i)*2+ch;
            pcm[index]=(short)(Math.sin(2*Math.PI*(ch==0?440:880)*i/hz)*3500*gain);
        }
        return pcm;
    }
    static String clock(long millis){
        long s=Math.max(0,millis/1000);
        return String.format(Locale.US,"%02d:%02d:%02d",s/3600,s/60%60,s%60);
    }
}
