package cn.shk.stereorec;

import java.io.*;
import java.util.*;
import java.nio.file.Files;

public final class WaveTest {
    static int checks;
    static File dir;

    static void test(boolean ok,String reason){
        checks++;
        if(!ok)throw new AssertionError(reason);
    }
    static void verify(Wave.Result result,int hz,int count,short[] pcm)throws Exception{
        File file=result.file;
        test(file!=null&&file.length()==44+2L*pcm.length,"length");
        test(result.channels==count&&result.millis==1000L*pcm.length/count/hz,"layout");
        Wave.Info info=Wave.Info.read(file);
        test(info!=null&&info.hz==hz&&info.channels==count&&info.duration==result.millis,"file description");
        try(RandomAccessFile f=new RandomAccessFile(file,"r")){
            test(f.readInt()==0x52494646,"RIFF");
            test(Integer.reverseBytes(f.readInt())==file.length()-8,"RIFF bytes");
            test(f.readInt()==0x57415645,"WAVE");
            f.seek(20);
            test(Short.reverseBytes(f.readShort())==1,"PCM");
            test(Short.reverseBytes(f.readShort())==count,"channels");
            test(Integer.reverseBytes(f.readInt())==hz,"rate");
            test(Integer.reverseBytes(f.readInt())==hz*count*2,"byte rate");
            test(Short.reverseBytes(f.readShort())==count*2,"frame width");
            test(Short.reverseBytes(f.readShort())==16,"PCM 16 bit");
            f.seek(40);test(Integer.reverseBytes(f.readInt())==2*pcm.length,"data size");
            byte[] bytes=new byte[2*pcm.length];f.readFully(bytes);
            for(int k=0;k<pcm.length;k++){
                int value=(short)((bytes[2*k]&255)|(bytes[2*k+1]<<8));
                if(value!=pcm[k])throw new AssertionError(file+" sample "+k+" "+value+" != "+pcm[k]);
            }
        }
    }
    static Wave.Result make(String name,int rate,int mode,int a,int b,short[] raw)throws Exception{
        Wave w=new Wave(dir,name,rate,mode,a,b);
        int width=a+b;
        for(int at=0;at<raw.length;at+=rate/50*width){
            int end=Math.min(raw.length,at+rate/50*width);
            w.write(Arrays.copyOfRange(raw,at,end),(end-at)/width);
        }
        Wave.Result r=w.finish();
        test(!w.tmp.exists(),"committed or discarded");
        return r;
    }
    static void formats(){
        for(int api=19;api<=36;api++){
            for(int call=Plan.NONE;call<=Plan.VOIP;call++){
                int mode=Plan.pick(Plan.AUTO,api,call,false,false);
                test(mode==(api<29?Plan.INPUT:Plan.AUTO),"stock recording API "+api);
                test(Plan.pick(Plan.SYSTEM,api,call,false,false)==(api>=29?Plan.SYSTEM:-1),"system API guard");
                test(Plan.pick(Plan.AUTO,api,call,true,false)==(api>=23?Plan.USB:mode),"USB availability");
                test(Plan.pick(Plan.INPUT,api,call,true,true)==Plan.INPUT,"explicit input");
                test(Plan.yieldToCall(api,Plan.NONE,call,Plan.INPUT)==(api<29&&call!=Plan.NONE),"pre-10 yield");
                test(!Plan.yieldToCall(api,Plan.PHONE,call,Plan.INPUT),"user began mid-call");
            }
        }
        test(Plan.pick(Plan.AUTO,23,Plan.PHONE,false,true)==Plan.OEM,"licensed manufacturer");
        int[] rates=Plan.rates(true,false,null,0);
        test(rates[0]==44100&&rates.length==7,"legacy priority");
        test(Plan.rates(false,true,null,48000)[0]==16000,"call format");
        test(Plan.rates(false,true,new int[]{16000,44100},48000)[0]==44100,"USB native");
        test(Plan.prefer(8000,rates)[0]==8000&&Plan.prefer(8000,rates).length==rates.length,"prefer matched rate");
        test(Plan.inputs(true,false,false)[0]==Plan.RAW&&Plan.inputs(true,true,false)[0]==Plan.MIC,"sources");
        List<Plan.Format> cache=Plan.formats(rates,Plan.inputs(false,false,false),true,"16000:1:1");
        test(cache.get(0).channels==2,"mono cache cannot suppress stereo");
        for(Plan.Format f:cache)if(f.channels==1){test(f.rate==16000&&f.source==1,"reuse mono");break;}
        test(Plan.formats(rates,Plan.inputs(true,false,false),true,"48000:6:2").get(0).toString().equals("48000:6:2"),"reuse valid stereo");
        test(Plan.formats(rates,Plan.inputs(false,false,false),true,"48000:9:2").get(0).source!=9,"reject stale format");
        for(boolean mono:new boolean[]{true,false}){
            boolean reachedMono=false;Set<String> seen=new HashSet<>();
            for(Plan.Format f:Plan.formats(rates,Plan.inputs(true,false,false),mono)){
                test(seen.add(f.toString()),"unique combinations");
                if(f.channels==1)reachedMono=true;
                else test(!reachedMono,"all stereo before mono");
            }
            test(reachedMono==mono,"respect mono switch");
        }
    }
    static void waveFiles()throws Exception{
        short[] tone=Wave.testTones();
        Wave.Result reference=make("calibration",48000,Plan.SYSTEM,2,0,tone);
        test(reference.quality.equals("左右分别有声"),"two-sided tone detection");
        verify(reference,48000,2,tone);
        for(int hz:Plan.rates(false,false,null,0)){
            short[] edge={Short.MIN_VALUE,Short.MAX_VALUE,-1,0,234,-93,812,-245};
            verify(make("raw"+hz,hz,Plan.USB,2,0,edge),hz,2,edge);
        }
        test(make("zero",16000,Plan.AUTO,2,2,new short[32000]).file==null,"exact silence");
        short[] dither=new short[32000];Arrays.fill(dither,(short)7);
        test(make("dither",16000,Plan.INPUT,2,0,dither).file==null,"inaudible mixer dither");
        dither[20]=45;
        test(make("weak",16000,Plan.INPUT,2,0,dither).file!=null,"preserve uncertain weak data");
        short[] mono={-1254,5000,100,-600,3000,-8000};
        verify(make("mono",8000,Plan.INPUT,1,0,mono),8000,1,mono);
        short[] pair={-1254,0,5000,0,100,0,-600,0,3000,0,-8000,0};
        verify(make("fallback",8000,Plan.AUTO,1,1,pair),8000,1,mono);
        Wave.Result strict=make("strict",8000,Plan.AUTO|Wave.STRICT,1,1,pair);
        verify(strict,8000,2,pair);
        test(strict.quality.equals("右路静音"),"strict keeps actual silent side");
        verify(make("explicit",8000,Plan.SPLIT,1,1,pair),8000,2,pair);
        short[] all=new short[tone.length*2];
        for(int k=0;k<tone.length;k+=2){
            all[k*2]=3;all[k*2+1]=-3;
            all[k*2+2]=tone[k];all[k*2+3]=tone[k+1];
        }
        Wave.Result only=make("playOnly",48000,Plan.AUTO,2,2,all);
        test(only.origin.equals("仅播放"),"keep native stereo if microphone is quiet");
        verify(only,48000,2,tone);
        short[] folded={600,0,700,-700, -650,0,-900,900, 1000,0,2000,-2000};
        verify(make("opposite",44100,Plan.AUTO,2,2,folded),44100,2,new short[]{600,700,-650,-900,1000,2000});
        short[] three={12,100,200,3,200,-300,44,1000,20,85,300,-200};
        verify(make("three",32000,Plan.SPLIT,1,2,three),32000,2,new short[]{12,150,3,-50,44,510,85,50});
        test(make("same",44100,Plan.INPUT,2,0,new short[]{500,500,-10,-10}).quality.equals("左右相同"),"fake stereo");
        test(make("similar",44100,Plan.INPUT,2,0,new short[]{500,1000,-200,-400}).quality.equals("左右很相似"),"amplified mono");
        test(make("one",44100,Plan.INPUT,2,0,new short[]{0,200,0,-500}).quality.equals("左路静音"),"one silent lane");
        test(Wave.clock(3725001).equals("01:02:05"),"clock");
    }
    static void calls()throws Exception{
        String[] expected={CallCheck.LR,CallCheck.RL,"自检未分开","自检未分开","自检缺少对方","自检缺少我方",
            "自检声音过弱","自检未分开","自检单声道","自检未完成"};
        for(int type=0;type<expected.length;type++){
            int hz=type==0?44100:11025,width=type==8?1:2;
            short[] data=new short[hz*(type==9?5:12)*width];
            for(int i=0;i<data.length/width;i++){
                int t=i/hz;
                if(t<2||(t>=6&&t<8))continue;
                short tone=(short)(Math.sin(2*Math.PI*(t<6?400:600)*i/hz)*4000);
                boolean a=t<6;
                int j=i*width;
                if(type==8){data[j]=tone;continue;}
                if(type==2)data[j]=data[j+1]=tone;
                else if(type==3)data[j]=tone;
                else if(type==4&&!a||type==5&&a)continue;
                else if(type==6)data[j]=(short)(tone/95);
                else if(type==7){data[j+(a?0:1)]=tone;data[j+(a?1:0)]=(short)(tone/2);}
                else data[j+((a^(type==1))?0:1)]=tone;
            }
            Wave.Result r=make("turn"+type,hz,Plan.INPUT|Wave.TRIAL,width,0,data);
            test(r.quality.equals(expected[type]),"turn "+type+" "+r.quality);
            test(!CallCheck.note(r.quality).isEmpty(),"instructions");
            verify(r,hz,width,data);
        }
    }
    static void timing(){
        short[] left={1,2,3,4},right={5,6,7,8,9,10},out=new short[12];
        Timeline q=new Timeline(8000,1,2);
        q.startOffset(1,1);q.offer(0,left,4);q.offer(1,right,3);
        test(q.drain(out,false)==4,"start skew");
        test(Arrays.equals(out,new short[]{1,0,0,2,5,6,3,7,8,4,9,10}),"interleave with offset");
        short[] data=new short[8000],tmp=new short[16000];
        Arrays.fill(data,(short)31);
        q=new Timeline(8000,1,1);q.offer(0,data,3200);
        test(q.drain(tmp,false)==2080,"bounded wait");
        test(q.dropped(1)==2080,"lost right data");
        q.offer(1,data,1120);
        test(q.drain(tmp,false)==1120&&tmp[0]==31&&tmp[1]==31,"stalled lane recovers");
        q.offer(0,data,171);
        test(q.drain(tmp,false)==0&&q.drain(tmp,true)==171&&tmp[1]==0,"flush unpaired tail");
        q=new Timeline(8000,1,1);
        for(int i=0;i<300;i++){
            int n=(i*37)%803+30;
            for(int j=0;j<n;j++)data[j]=(short)(j+i);
            q.offer(0,data,n);q.offer(1,data,n);test(q.drain(tmp,false)==n,"ring wrap");
            for(int j=0;j<n;j++)if(tmp[2*j]!=data[j]||tmp[2*j+1]!=data[j])throw new AssertionError("queue order");
        }
        q=new Timeline(8000,1,1);q.offer(0,data,1200);
        test(q.drain(tmp,false)==80,"brief stall");
        q.offer(1,data,1200);
        test(q.drain(tmp,false)==1120&&tmp[1]==data[80],"drop late copies");
    }
    static void resample(){
        for(int rate:new int[]{8000,11025,16000,22050,32000,44100,48000}){
            int hz=48000;
            RateConverter c=new RateConverter(rate,hz,2,997);
            short[] input=new short[997*2];
            long generated=0;
            for(int i=0;i<500;i++){
                int n=(i*19)%997+1;
                for(int j=0;j<n;j++){input[2*j]=1000;input[2*j+1]=-3000;}
                int nout=c.convert(input,n);
                test(nout<=c.samples.length/2,"resampler capacity");
                for(int j=0;j<nout;j++)if(c.samples[2*j]!=1000||c.samples[2*j+1]!=-3000)
                    throw new AssertionError("conversion leaked");
                generated+=(long)n*hz;
                test(generated/rate-(generated-(long)n*hz)/rate==nout,"exact fractional time");
                test(c.inputLimit(500)*hz<=500*rate,"respect queue free space");
            }
        }
        RateConverter half=new RateConverter(8000,16000,1,2);
        test(half.convert(new short[]{0,1000},2)==4,"two frames");
        test(Arrays.equals(half.samples,new short[]{0,0,500,1000}),"linear interpolation");
        half.convert(new short[]{2000,3000},2);
        test(Arrays.equals(half.samples,new short[]{1500,2000,2500,3000}),"history across reads");
    }
    static void recovery()throws Exception{
        Wave w=new Wave(dir,"record",16000,Plan.AUTO,1,1);
        short[] raw={-500,400,500,955,1234,-512};
        w.write(raw,3);
        File interrupted=new File(dir,"restart.0.1.1.part");
        Files.copy(w.tmp.toPath(),interrupted.toPath());
        try(FileOutputStream f=new FileOutputStream(interrupted,true)){f.write(55);}
        Wave.Result recovered=Wave.repair(interrupted);
        verify(recovered,16000,2,raw);test(recovered.file.getName().contains("恢复"),"label recovered file");
        File orphan=new File(dir,"dup.0.1.1.part");
        Files.copy(w.tmp.toPath(),orphan.toPath());
        File old=new File(dir,"dup_example.wav");
        Files.copy(recovered.file.toPath(),old.toPath());
        test(Wave.repair(orphan)==null&&!orphan.exists(),"no duplicate after completed rename");
        File bad=new File(dir,"bad.0.1.1.part");
        Files.copy(w.tmp.toPath(),bad.toPath());
        try(RandomAccessFile r=new RandomAccessFile(bad,"rw")){r.seek(34);r.writeByte(0);}
        try{Wave.repair(bad);throw new AssertionError("corrupt");}
        catch(IOException expected){test(bad.exists(),"keep unreadable fragments");}
        bad.delete();w.finish();
        Wave empty=new Wave(dir,"empty",44100,Plan.INPUT,2,0);
        try{empty.write(new short[3],2);throw new AssertionError("short block");}
        catch(IOException expected){test(empty.frames==0,"invalid data rejected");}
        test(empty.finish().file==null&&!empty.tmp.exists(),"no empty file");
        test(dir.listFiles((d,f)->f.endsWith(".part")||f.endsWith(".render")).length==0,"no abandoned data");
    }
    public static void main(String[] args)throws Exception{
        dir=new File(args[0]);formats();waveFiles();calls();timing();resample();recovery();
        System.out.println("PASS "+checks+" assertions + PCM comparisons");
    }
}
