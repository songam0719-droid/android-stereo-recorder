package cn.shk.stereorec;

/** Accumulates real PCM samples. No speech roles are inferred from levels. */
final class Signal {
    long frames, leftLive, rightLive;
    int left,right,peakL,peakR;
    boolean same=true;
    private double xx,yy,xy;
    private long useLeft,useRight;

    void inspect(short[] p,int start,int count,int stride,int channels) {
        if(count==0||channels==0)return;
        int maxL=0,maxR=0;
        long a=0,b=0,c=0;
        int limit=start+count*stride;
        for(int i=start;i<limit;i+=stride){
            int x=p[i],y=channels>1?p[i+1]:0;
            a+=(long)x*x;b+=(long)y*y;c+=(long)x*y;
            if(x!=y)same=false;
            maxL=Math.max(maxL,Math.abs(x));
            maxR=Math.max(maxR,Math.abs(y));
        }
        frames+=count;xx+=a;yy+=b;xy+=c;
        left=maxL;right=maxR;
        peakL=Math.max(peakL,left);peakR=Math.max(peakR,right);
        // Approx. -60 dBFS. Exact zero is checked separately from quiet audio.
        if(a>=1024L*count)leftLive+=count;
        if(b>=1024L*count)rightLive+=count;
        if(a>4096L*count && a>b*12)useLeft+=count;
        if(b>4096L*count && b>a*12)useRight+=count;
    }
    boolean empty(){return peakL==0&&peakR==0;}
    int peak(){return Math.max(peakL,peakR);}
    // Android mixers sometimes deliver small nonzero dither for a muted input.
    // Treat only sustained sub -72 dBFS noise with no peaks above -60 dBFS
    // as an inactive source when another useful stream is present.
    boolean quiet(){
        return empty()||(peak()<=32&&frames>0&&Math.max(xx,yy)<=64.0*frames);
    }
    int level(){return Math.max(left,right);}
    boolean active(int rate){return Math.max(leftLive,rightLive)>=Math.min(frames,rate/20)&&frames>0;}
    boolean oneWay(){return peakL==0||peakR==0;}
    boolean similar(){
        return xx>0&&yy>0&&(xy*xy)/(xx*yy)>=0.997;
    }
    int better(){return yy>xx?1:0;}
    boolean inverted(){return xy<0 && xx>0 && yy>0 && (xy*xy)/(xx*yy)>.80;}
    String label(int channels,int rate){
        if(empty())return "全程静音";
        if(quiet())return "声音极弱";
        if(channels==1)return active(rate)?"单声道":"单声道很弱";
        if(peakL==0)return "左路静音";
        if(peakR==0)return "右路静音";
        if(same)return "左右相同";
        if(similar())return "左右很相似";
        if(Math.min(leftLive,rightLive)<Math.min(frames,rate/25))return "一侧很弱";
        if(useLeft>rate/4&&useRight>rate/4)return "左右分别有声";
        return "两路有差异";
    }

    // If folding opposite phase would erase the input, retain its stronger side.
    int foldRule(int channels){
        if(channels==1)return 0;
        if(oneWay()||inverted()||similar())return better();
        return 2;
    }
    static short fold(short[] src,int i,int rule){
        return rule<2?src[i+rule]:(short)((src[i]+src[i+1])/2);
    }
}
