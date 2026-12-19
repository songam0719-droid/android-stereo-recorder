package cn.shk.stereorec;

/**
 * Match two input rates without changing playback speed. Only upsampling is
 * needed because the file uses the faster input. Carry fractional time and
 * the last frame over read boundaries. No block rounding or float drift.
 */
final class RateConverter {
    private final int in,out,width;
    final short[] samples;
    private int phase;
    private short lastLeft,lastRight;
    private boolean first=true;

    RateConverter(int input,int output,int channels,int block){
        if(input<8000||output<input||output>192000||channels<1||channels>2||block<=0)
            throw new IllegalArgumentException("invalid rate conversion");
        in=input;out=output;width=channels;
        samples=new short[(int)(((long)block*out+in-1)/in)*width];
    }
    int inputLimit(int space){
        return (int)Math.min(Integer.MAX_VALUE,(long)space*in/out);
    }
    private short mix(short prev,short now){
        return (short)(((long)prev*phase+(long)now*(out-phase))/out);
    }
    int convert(short[] data,int frames){
        if(frames<0||frames>data.length/width||((long)phase+(long)frames*out)/in>samples.length/width)
            throw new IllegalArgumentException("short input or output");
        int j=0;
        for(int i=0;i<frames*width;i+=width){
            short l=data[i],r=width==2?data[i+1]:0;
            if(first){lastLeft=l;lastRight=r;first=false;}
            phase+=out;
            while(phase>=in){
                phase-=in;
                samples[j++]=mix(lastLeft,l);
                if(width==2)samples[j++]=mix(lastRight,r);
            }
            lastLeft=l;lastRight=r;
        }
        return j/width;
    }
}
