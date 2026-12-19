package cn.shk.stereorec;

import java.io.*;

/**
 * Optional 12-second turn-taking check. Measure the final WAV, including any
 * layout chosen by automatic mode. Never infer identity from voice or content.
 */
final class CallCheck {
    static final int SECONDS=12;
    static final String LR="自检先左后右",RL="自检先右后左";
    static String step(int s){
        if(s<2)return "准备 · "+(2-s);
        if(s<6)return "请我方说话 · "+(6-s);
        if(s<8)return "双方暂停 · "+(8-s);
        return s<SECONDS?"请对方说话 · "+(SECONDS-s):"自检完成";
    }
    static String note(String result){
        if(result.contains(LR))return "按提示轮流说话时，我方偏左、对方偏右。请分开试听确认。";
        if(result.contains(RL))return "按提示轮流说话时，我方偏右、对方偏左。请分开试听确认。";
        if(result.contains("自检缺少我方"))return "第一段声音过弱，请检查本机输入。";
        if(result.contains("自检缺少对方"))return "第二段声音过弱，可能没有录到对方。";
        if(result.contains("自检单声道"))return "只得到单声道，无法确认双方分轨。";
        if(result.contains("自检未分开"))return "两段没有分别集中在不同声道，建议检查双路输入。";
        if(result.contains("自检未完成"))return "试录时间太短，请按提示完成 12 秒自检。";
        if(result.contains("自检声音过弱"))return "两段都没有足够的声音，无法判断分轨。";
        return "";
    }
    static String evaluate(File file,int rate,int channels,long frames)throws IOException{
        if(frames*1000L/rate<11750)return "自检未完成";
        if(channels!=2)return "自检单声道";
        try(RandomAccessFile f=new RandomAccessFile(file,"r")){
            int a=side(f,rate,2),b=side(f,rate,8);
            if(a==0&&b==0)return "自检声音过弱";
            if(a==0)return "自检缺少我方";
            if(b==0)return "自检缺少对方";
            if(a==1&&b==2)return LR;
            if(a==2&&b==1)return RL;
            return "自检未分开";
        }
    }
    // Ignore a quarter-second at either end of each turn. Require at least
    // 300 ms of nontrivial signal and ~12 dB separation in both directions.
    private static int side(RandomAccessFile f,int rate,int sec)throws IOException{
        f.seek(Wave.HEAD+4L*(sec*rate+rate/4));
        int length=rate*7/2,block=Math.max(1,rate/50),live=0;
        long x=0,y=0;
        byte[] bytes=new byte[block*4];
        for(int at=0;at<length;at+=block){
            int n=Math.min(block,length-at);
            f.readFully(bytes,0,n*4);
            long l=0,r=0;
            for(int j=0;j<n*4;j+=4){
                int a=(short)((bytes[j]&255)|(bytes[j+1]<<8));
                int b=(short)((bytes[j+2]&255)|(bytes[j+3]<<8));
                l+=(long)a*a;r+=(long)b*b;
            }
            if(Math.max(l,r)>10000L*n)live+=n;
            x+=l;y+=r;
        }
        if(live*10<rate*3)return 0;
        if(x>16*y)return 1;
        if(y>16*x)return 2;
        return 3;
    }
}
