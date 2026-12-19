package cn.shk.stereorec;

/**
 * Bounded stereo/mono source queues. If a read stalls the other side continues.
 * An actual gap is represented by zeroes only on the missing side. Very late
 * samples are discarded instead of shifting the entire conversation in time.
 */
final class Timeline {
    private final Lane[] lanes;
    private final int waitFrames;
    long emitted;
    static final class Lane {
        final short[] data;
        final int width,capacity;
        int start,available;
        long offset,received,missed;
        Lane(int width,int frames){this.width=width;capacity=frames;data=new short[frames*width];}
        long end(){return offset+received;}
        void add(short[] src,int frames,long cursor) {
            if(frames<0||frames*width>src.length||frames>capacity-available)throw new IllegalArgumentException("queue");
            int skip=(int)Math.min(frames,Math.max(0L,cursor-end()));
            received+=frames;
            int n=frames-skip;
            int at=(start+available)%capacity,first=Math.min(n,capacity-at);
            System.arraycopy(src,skip*width,data,at*width,first*width);
            if(first<n)System.arraycopy(src,(skip+first)*width,data,0,(n-first)*width);
            available+=n;
        }
        int copy(long time,short[] dest,int index){
            if(available>0&&time>=end()-available){
                int p=start*width;
                dest[index++]=data[p];if(width==2)dest[index++]=data[p+1];
                if(++start==capacity)start=0;
                available--;
            }else{
                if(time>=offset)missed++;
                dest[index++]=0;if(width==2)dest[index++]=0;
            }
            return index;
        }
    }
    Timeline(int rate,int a,int b){
        if(rate<8000||a<1||a>2||b<1||b>2)throw new IllegalArgumentException("layout");
        lanes=new Lane[]{new Lane(a,rate/2),new Lane(b,rate/2)};
        waitFrames=rate*140/1000;
    }
    void startOffset(int side,int frames){
        if(lanes[side].received==0&&emitted==0)lanes[side].offset=Math.max(0,Math.min(frames,waitFrames));
    }
    long dropped(int side){return lanes[side].missed;}
    int space(int side){return lanes[side].capacity-lanes[side].available;}
    void offer(int side,short[] block,int n){
        Lane l=lanes[side];
        // After a long interruption some drivers resume without any catch-up
        // data. Start the returning lane at the current timeline in that case.
        if(n>0&&l.available==0&&emitted-l.end()>waitFrames)l.offset=emitted-l.received;
        l.add(block,n,emitted);
    }
    int drain(short[] dest,boolean flush){
        Lane a=lanes[0],b=lanes[1];
        long min=Math.min(a.end(),b.end()),max=Math.max(a.end(),b.end());
        long end=flush?max:Math.max(min,max-waitFrames);
        int frames=(int)Math.min(Math.max(0L,end-emitted),dest.length/(a.width+b.width));
        for(int n=0,j=0;n<frames;n++){
            j=a.copy(emitted,dest,j);j=b.copy(emitted,dest,j);emitted++;
        }
        return frames;
    }
}
