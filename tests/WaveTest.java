package cn.shk.stereorec;
import java.io.*;
import java.util.Arrays;

public final class WaveTest {
    static int checks=0;
    static void test(boolean b,String reason){
        checks++;
        if(!b)throw new AssertionError(reason);
    }
    static void verify(File f,int hz,short[] data) throws Exception{
        test(Wave.rateOf(f)==hz,"rate");
        test(f.length()==44+2L*data.length,"size");
        try(RandomAccessFile r=new RandomAccessFile(f,"r")){
            test(r.readInt()==0x52494646,"RIFF");
            test(Integer.reverseBytes(r.readInt())==f.length()-8,"riff bytes");
            test(r.readInt()==0x57415645,"WAVE");
            r.seek(20);test(r.readUnsignedByte()==1,"PCM");r.seek(22);test(r.readUnsignedByte()==2,"stereo");
            r.seek(28);test(Integer.reverseBytes(r.readInt())==hz*4,"byte rate");
            r.seek(34);test(r.readUnsignedByte()==16,"s16");r.seek(40);
            test(Integer.reverseBytes(r.readInt())==2*data.length,"data size");
            byte[] b=new byte[2*data.length];r.readFully(b);
            for(int k=0;k<data.length;k++)
                if((short)((b[k*2]&255)|(b[k*2+1]<<8))!=data[k])throw new AssertionError("sample "+k);
        }
    }
    public static void main(String[] args)throws Exception{
        File dir=new File(args[0]);dir.mkdirs();
        short[] pattern=Wave.testTones();
        Wave stereo=new Wave(dir,"calibration",48000);
        for(int p=0;p<pattern.length;p+=1920)stereo.write(Arrays.copyOfRange(pattern,p,p+1920),1920);
        test(stereo.level.frames==96000&&stereo.level.warning().isEmpty(),"two seconds");
        for(int i=0;i<48000;i++){
            if(pattern[i*2+1]!=0||pattern[96000+i*2]!=0)throw new AssertionError("tone leaked "+i);
        }
        verify(stereo.finish(),48000,pattern);
        short[] mic={Short.MIN_VALUE,-10,0,50,Short.MAX_VALUE};
        short[] media={100,200,50,0,Short.MAX_VALUE,Short.MAX_VALUE,Short.MIN_VALUE,Short.MIN_VALUE,-2,2};
        short[] right=new short[5],out=new short[10];
        Wave.foldPlayback(media,right);Wave.interleave(mic,right,out,5);
        test(Arrays.equals(out,new short[]{-32768,150,-10,25,0,32767,50,-32768,32767,0}),"merge");
        Wave split=new Wave(dir,"split",44100);
        split.write(out,10);verify(split.finish(),44100,out);
        short[][] probes={{0,0},{1,0},{0,2},{4,4},{4,3},{32767,-32768}};
        String[] warnings={"两路全静音","右路静音","左路静音","左右完全相同","有一路很弱",""};
        for(int i=0;i<probes.length;i++){
            Wave w=new Wave(dir,"probe"+i,48000);
            w.write(probes[i],2);test(w.level.warning().equals(warnings[i]),"warning "+i);
            File file=w.finish();test(file.getName().contains(warnings[i]),"file label");
            verify(file,48000,probes[i]);
        }
        Wave empty=new Wave(dir,"empty",48000);
        boolean rejected=false;try{empty.write(mic,3);}catch(IOException e){rejected=true;}
        test(rejected,"reject partial frame");
        test(empty.finish()==null&&!empty.tmp.exists(),"no empty file");
        File broken=new File(dir,"recover.part");
        try(RandomAccessFile b=new RandomAccessFile(broken,"rw")){
            b.seek(24);b.writeInt(Integer.reverseBytes(48000));b.seek(44);
            b.write(new byte[]{2,0,3,0,1,2,3});
        }
        verify(Wave.repair(broken),48000,new short[]{2,3});
        test("01:02:05".equals(Wave.clock(3725001)),"clock");
        System.out.println("PASS "+checks+" assertions + every sample checked");
    }
}
