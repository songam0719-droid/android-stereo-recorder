package cn.shk.stereorec;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;
import android.widget.Toast;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;

public final class Recorder extends Service {
    static final String BEGIN="cn.shk.stereorec.BEGIN",END="cn.shk.stereorec.END";
    static final String CHANNEL="visible_audio_recording";
    static final String[] NAMES={"系统内录","麦克风和播放声","硬件输入"};
    static volatile Recorder current;
    static volatile String result="";
    static volatile int revision;
    private static final int NOTIFICATION=117;
    int mode;
    volatile boolean stop;
    volatile String reason="",label="正在启动…",hint="";
    volatile long timeMs;
    volatile int left,right;
    private final Handler ui=new Handler(Looper.getMainLooper());
    static File folder(Context c){
        File d=new File(c.getFilesDir(),"WAV");d.mkdirs();return d;
    }
    @Override public IBinder onBind(Intent i){return null;}
    void end(String detail){
        if(!stop){reason=detail;stop=true;}
    }
    static void createChannel(Context context){
        if(Build.VERSION.SDK_INT>=26){
            NotificationChannel ch=new NotificationChannel(CHANNEL,"录音与停止操作",NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);ch.setSound(null,null);
            ((NotificationManager)context.getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(ch);
        }
    }
    private Notification notice(String info){
        final int flags=PendingIntent.FLAG_UPDATE_CURRENT|(Build.VERSION.SDK_INT>=23?PendingIntent.FLAG_IMMUTABLE:0);
        PendingIntent launch=PendingIntent.getActivity(this,1,new Intent(this,Main.class)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP),flags);
        PendingIntent done=PendingIntent.getService(this,2,new Intent(this,Recorder.class).setAction(END),flags);
        Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,CHANNEL):new Notification.Builder(this);
        if(Build.VERSION.SDK_INT>=31)b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        b.setSmallIcon(getResources().getIdentifier("ic_rec","drawable",getPackageName()))
            .setContentTitle("正在录音 · "+NAMES[mode]).setContentText(info).setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setOnlyAlertOnce(true).setContentIntent(launch)
            .setCategory(Notification.CATEGORY_SERVICE).setWhen(System.currentTimeMillis()-timeMs)
            .setUsesChronometer(true).addAction(android.R.drawable.ic_media_pause,"停止并保存",done);
        return b.build();
    }
    @Override public int onStartCommand(Intent i,int flags,int startId){
        if(i==null||!BEGIN.equals(i.getAction())){
            if(current==this)end("");else stopSelf();
            return START_NOT_STICKY;
        }
        if(current!=null)return START_NOT_STICKY;
        mode=i.getIntExtra("mode",-1);
        if(mode<0||mode>2){stopSelf();return START_NOT_STICKY;}
        current=this;result="";stop=false;reason="";timeMs=0;left=right=0;hint="";label="正在启动…";
        final Intent token=i.getParcelableExtra("projection");
        try{
            createChannel(this);
            Notification n=notice("正在准备 · 可随时停止");
            if(Build.VERSION.SDK_INT>=29){
                int type=mode==Wave.INPUT?0:ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
                if(Build.VERSION.SDK_INT>=30&&mode!=Wave.SYSTEM)type|=ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
                startForeground(NOTIFICATION,n,type);
            }else startForeground(NOTIFICATION,n);
            new Thread(()->record(token),"local-wave").start();
        }catch(Exception ex){done("系统未允许前台录音，请检查权限后重试。");}
        return START_NOT_STICKY;
    }
    private void showHint(String msg){
        if(hint.equals(msg))return;
        hint=msg;
        final String text=msg.isEmpty()?"本地 WAV · 展开通知可停止":msg;
        ui.post(()->{
            if(current!=this||stop)return;
            try{((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).notify(NOTIFICATION,notice(text));}
            catch(RuntimeException ignored){}
        });
    }
    private void record(Intent token){
        Capture capture=new Capture(this,mode);
        Wave wave=null;String failure="";File saved=null;
        try{
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
            File dir=folder(this);
            if(dir.getUsableSpace()<8L*1024*1024)throw new IOException("手机存储空间不足");
            capture.open(this,token,()->end("系统已结束内录授权"));
            int rate=capture.rate;
            short[] block=new short[rate/25];
            String base=new SimpleDateFormat("yyyyMMdd_HHmmss_SSS",Locale.US).format(new Date())+"_"+NAMES[mode];
            wave=new Wave(dir,base,rate);
            if(!stop)capture.start();
            String suffix=" · "+(rate==48000?"48":"44.1")+" kHz";
            label=capture.inputLabel()+suffix;
            long stamp=SystemClock.elapsedRealtime(),meter=stamp,check=stamp-1000,lastRead=stamp;
            long lastL=stamp,lastR=stamp;
            int lMax=0,rMax=0;
            while(!stop){
                int n=capture.read(block);
                long now=SystemClock.elapsedRealtime();
                if(n==0){
                    if(now-lastRead>3500)throw new IOException("录音源未返回数据，请检查设备或改用单一来源");
                    SystemClock.sleep(5);continue;
                }
                lastRead=now;
                wave.write(block,n);
                Wave.Level lv=wave.level;
                timeMs=lv.frames*1000L/rate;
                if(lv.l>0)lastL=now;if(lv.r>0)lastR=now;
                lMax=Math.max(lMax,lv.l);rMax=Math.max(rMax,lv.r);
                if(now-meter>=100){
                    left=lMax;right=rMax;lMax=rMax=0;meter=now;
                }
                if(now-check>=1000){
                    check=now;
                    if(dir.getUsableSpace()<4L*1024*1024)throw new IOException("可用空间不足，已停止");
                    label=capture.inputLabel()+suffix;
                    boolean sl=now-lastL>2800,sr=now-lastR>2800;
                    String msg=sl&&sr?"两路暂无声音，请检查来源和播放权限":
                        sl?"左声道暂无声音":sr?"右声道暂无声音":
                        timeMs>2800&&!lv.different?"左右数据完全相同":"";
                    if(capture.inCall())msg="当前通话音频受限，可能静音或缺少一方";
                    showHint(msg);
                }
            }
        }catch(SecurityException ex){failure="未获录音或系统内录授权，请重新授权。";}
        catch(IOException ex){failure=ex.getMessage()==null?"写入失败":ex.getMessage();}
        catch(Exception ex){failure="录音源不可用（"+ex.getClass().getSimpleName()+"），可尝试系统内录单独使用。";}
        finally{
            capture.close();
            if(wave!=null){
                try{saved=wave.finish();}catch(IOException ex){failure="保存中断，请重新打开应用尝试恢复。";}
            }
            String note=failure.isEmpty()?reason:failure;
            final String answer=(note.isEmpty()?"":note+"\n")+(saved!=null?"已保存 "+Wave.clock(timeMs)+
                (wave.level.warning().isEmpty()?"":" · "+wave.level.warning()):"没有可保存的音频帧");
            ui.post(()->done(answer));
        }
    }
    private void done(String msg){
        if(current!=this)return;
        result=msg;revision++;current=null;
        stopForeground(true);stopSelf();
        Toast.makeText(getApplicationContext(),msg,Toast.LENGTH_LONG).show();
    }
    @Override public void onDestroy(){end("录音服务已结束");super.onDestroy();}
}
