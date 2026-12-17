package cn.shk.stereorec;

import java.io.*;
import java.util.Locale;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** PCM s16le, two samples per frame. Only .wav files have been finalized. */
final class Wave {
    static final long MAX = 0xfffffff0L - 36;
    static final int SYSTEM = 0, SPLIT = 1, INPUT = 2;
    static final class Level {
        int l,r,totalL,totalR;
        long frames;
        boolean different;
        void inspect(short[] pcm,int count) {
            int a=0,b=0;
            for(int i=0;i<count;i+=2){
                int left=pcm[i],right=pcm[i+1];
                a=Math.max(a,Math.abs(left)); b=Math.max(b,Math.abs(right));
                if(left!=right)different=true;
            }
            l=a; r=b; frames+=count/2;
            totalL=Math.max(totalL,a); totalR=Math.max(totalR,b);
        }
        String warning(){
            if(totalL==0&&totalR==0)return "两路全静音";
            if(totalL==0)return "左路静音";
            if(totalR==0)return "右路静音";
            if(!different)return "左右完全相同";
            if(Math.min(totalL,totalR)<32)return "有一路很弱";
            return "";
        }
    }
    // Merge the microphone and mono playback, never synthesize the missing source.
    static void interleave(short[] left,short[] right,short[] dest,int frames){
        for(int i=0;i<frames;i++){dest[2*i]=left[i];dest[2*i+1]=right[i];}
    }
    static void foldPlayback(short[] src,short[] right){
        for(int i=0;i<right.length;i++)right[i]=(short)((src[i*2]+src[i*2+1])/2);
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
    private static byte[] header(int hz,long bytes){
        return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0x46464952).putInt((int)(36+bytes)).putInt(0x45564157)
            .putInt(0x20746d66).putInt(16).putShort((short)1).putShort((short)2)
            .putInt(hz).putInt(hz*4).putShort((short)4).putShort((short)16)
            .putInt(0x61746164).putInt((int)bytes).array();
    }
    private final RandomAccessFile file;
    final Level level=new Level();
    final File tmp;
    final int rate;
    long bytes;
    private byte[] buffer=new byte[0];
    Wave(File directory,String base,int hz) throws IOException {
        rate=hz;tmp=new File(directory,base+".part");
        if(!tmp.createNewFile())throw new IOException("临时文件重名，请重试");
        file=new RandomAccessFile(tmp,"rw");
        try{file.write(header(rate,0));}catch(IOException ex){file.close();throw ex;}
    }
    void write(short[] pcm,int size)throws IOException{
        if(size<0||size>pcm.length||(size&1)!=0)throw new IOException("双声道帧不完整");
        if(bytes+size*2L>MAX)throw new IOException("已达到单个 WAV 文件上限");
        if(buffer.length<size*2)buffer=new byte[size*2];
        for(int i=0,j=0;i<size;i++){short value=pcm[i];buffer[j++]=(byte)value;buffer[j++]=(byte)(value>>8);}
        file.write(buffer,0,size*2);bytes+=size*2L;
        level.inspect(pcm,size);
    }
    private static File rename(File tmp,String note)throws IOException {
        String s=tmp.getName();
        File out=new File(tmp.getParentFile(),s.substring(0,s.length()-5)+(note.isEmpty()?"":"_"+note)+".wav");
        if(out.exists()||!tmp.renameTo(out))throw new IOException("未能完成保存，请重新打开应用恢复");
        return out;
    }
    File finish()throws IOException {
        try{
            if(bytes>0){
                file.setLength(44+bytes);file.seek(0);
                file.write(header(rate,bytes));file.getFD().sync();
            }
        }finally{file.close();}
        if(bytes==0){tmp.delete();return null;}
        return rename(tmp,level.warning());
    }
    // A killed process cannot restart by itself. On the next launch recover complete frames only.
    static File repair(File f)throws IOException{
        if(!f.getName().endsWith(".part"))return null;
        if(f.length()<48){f.delete();return null;}
        try(RandomAccessFile out=new RandomAccessFile(f,"rw")){
            out.seek(24);int hz=Integer.reverseBytes(out.readInt());
            if(hz<8000||hz>192000)throw new IOException("采样率无效");
            long n=Math.min(MAX,(out.length()-44)&~3L);
            out.setLength(44+n);out.seek(0);out.write(header(hz,n));out.getFD().sync();
        }
        return rename(f,"中断恢复");
    }
    static String clock(long millis){
        long s=Math.max(0,millis/1000);
        return String.format(Locale.US,"%02d:%02d:%02d",s/3600,s/60%60,s%60);
    }
    static int rateOf(File f){
        try(RandomAccessFile in=new RandomAccessFile(f,"r")){
            in.seek(24);return Integer.reverseBytes(in.readInt());
        }catch(Exception e){return 0;}
    }
}
