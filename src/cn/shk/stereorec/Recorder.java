package cn.shk.stereorec;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;
import android.widget.Toast;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;

/** User-started, visible, local recording only. A killed service never restarts. */
public final class Recorder extends Service {
    static final String BEGIN="cn.shk.stereorec.v2.BEGIN",END="cn.shk.stereorec.v2.END";
    static final String CHANNEL="local_recording";
    static final int NOTIFICATION=117;
    static volatile Recorder current;
    static volatile String result="";
    static volatile int revision;
    static volatile boolean recovering,screenVisible;
    private static final Handler ui=new Handler(Looper.getMainLooper());
    volatile boolean stop,running,trial;
    volatile int left,right,width=2,mode,actual,call,hz;
    volatile long timeMs,lastRead;
    volatile String label="正在检测输入",hint="",reason="";
    private volatile Capture capture;
    private boolean autoEnd,allowMono;
    private int usb;

    static File folder(Context c){
        File d=new File(c.getFilesDir(),"WAV");d.mkdirs();return d;
    }
    static void recover(Context c){
        if(current!=null||recovering)return;
        File[] parts=folder(c).listFiles((dir,name)->name.endsWith(".part"));
        if(parts==null||parts.length==0)return;
        recovering=true;
        new Thread(()->{
            int n=0,bad=0;
            for(File f:parts)try{
                Wave.Result r=Wave.repair(f);if(r!=null&&r.file!=null)n++;
            }catch(Exception e){bad++;}
            final String note=bad!=0?"有录音尚未恢复，已保留原始片段":n>0?"已恢复 "+n+" 份中断录音":"";
            ui.post(()->{result=note;revision++;recovering=false;});
        },"recover").start();
    }
    @Override public IBinder onBind(Intent i){return null;}
    synchronized void end(String why){
        if(stop)return;
        reason=why;stop=true;
        if(Build.VERSION.SDK_INT<23){
            ui.postDelayed(()->{
                Capture c=capture;
                if(c!=null&&current==this&&running)new Thread(c::wakeLegacy,"end-input").start();
            },160);
        }
    }
    static void createChannel(Context context){
        if(Build.VERSION.SDK_INT>=26){
            NotificationChannel ch=new NotificationChannel(CHANNEL,"录音与停止操作",NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);ch.setSound(null,null);
            ((NotificationManager)context.getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(ch);
        }
    }
    private Notification notice(String info){
        int flags=PendingIntent.FLAG_UPDATE_CURRENT|(Build.VERSION.SDK_INT>=23?PendingIntent.FLAG_IMMUTABLE:0);
        PendingIntent launch=PendingIntent.getActivity(this,1,new Intent(this,Main.class)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP),flags);
        PendingIntent done=PendingIntent.getService(this,2,new Intent(this,Recorder.class).setAction(END),flags);
        Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,CHANNEL):new Notification.Builder(this);
        if(Build.VERSION.SDK_INT>=31)b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        if(Build.VERSION.SDK_INT>=21)b.setVisibility(Notification.VISIBILITY_PRIVATE).setCategory(Notification.CATEGORY_SERVICE);
        b.setSmallIcon(getResources().getIdentifier("ic_rec","drawable",getPackageName()))
            .setContentTitle("正在录音 · "+Plan.NAMES[mode]).setContentText(info).setOngoing(true)
            .setOnlyAlertOnce(true).setContentIntent(launch).setWhen(System.currentTimeMillis()-timeMs)
            .setUsesChronometer(true).addAction(android.R.drawable.ic_media_pause,"停止并保存",done);
        return b.build();
    }
    @Override public int onStartCommand(Intent i,int flags,int startId){
        if(i==null||!BEGIN.equals(i.getAction())){
            if(current==this)end("");else stopSelf();
            return START_NOT_STICKY;
        }
        if(current!=null||recovering)return START_NOT_STICKY;
        mode=i.getIntExtra("mode",-1);actual=mode;
        if(mode<0||mode>=Plan.NAMES.length){stopSelf();return START_NOT_STICKY;}
        current=this;result="";stop=false;running=false;reason="";timeMs=0;left=right=0;hint="";
        label="正在检测输入";width=2;hz=0;
        trial=i.getBooleanExtra("trial",false);
        autoEnd=i.getBooleanExtra("autoEnd",false);allowMono=i.getBooleanExtra("mono",true);
        usb=i.getIntExtra("usb",0);
        final Intent token=i.getParcelableExtra("projection");
        try{
            createChannel(this);
            Notification n=notice("正在检测输入，随时可以停止");
            if(Build.VERSION.SDK_INT>=29){
                int type=Plan.projection(mode)?ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION:0;
                if(Build.VERSION.SDK_INT>=30&&Plan.mic(mode))type|=ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
                startForeground(NOTIFICATION,n,type);
            }else startForeground(NOTIFICATION,n);
            new Thread(()->record(token),"capture").start();
            Widget.refresh(this);
            if(Build.VERSION.SDK_INT<23)ui.postDelayed(legacyWatch,250);
        }catch(RuntimeException e){done("无法启动前台录音，请检查权限后重试");}
        return START_NOT_STICKY;
    }
    private final Runnable legacyWatch=new Runnable(){
        @Override public void run(){
            if(current!=Recorder.this||stop)return;
            Capture c=capture;
            if(c!=null&&running){
                if(Plan.yieldToCall(Build.VERSION.SDK_INT,c.initialCall,Routing.call(Recorder.this),mode))
                    end("已将麦克风让给通话，接通后再试");
                else if(SystemClock.elapsedRealtime()-lastRead>4000)end("设备长时间未返回音频");
            }
            if(!stop)ui.postDelayed(this,200);
        }
    };
    private void hint(String msg){
        if(hint.equals(msg))return;
        hint=msg;
        String text=msg.isEmpty()?"正在录音，展开通知可停止":msg;
        ui.post(()->{
            if(current!=this||stop)return;
            try{((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).notify(NOTIFICATION,notice(text));}
            catch(RuntimeException ignored){}
        });
    }
    private String explain(Capture c,Wave wave,boolean sl,boolean sr){
        if(sl&&(width==1||sr)&&call!=Plan.NONE)return "两路都没有有效声音，通话应用可能独占音频";
        if(c.denied())return "系统限制了麦克风，可能录不到自己或对方";
        if(!c.status().isEmpty())return c.status();
        if(sl&&(width==1||sr))return call==Plan.NONE?"暂时没有声音，请检查音源":"暂无声音，通话应用可能独占音频";
        if(width==2&&sr)return wave.b>0?(call!=Plan.NONE?"播放声无信号，可能录不到对方":"播放声暂时静音，部分应用不允许内录"):"右侧暂时静音";
        if(width==2&&sl)return wave.b>0?"麦克风暂无信号，可能只录到播放声":"左侧暂时静音";
        if(call!=Plan.NONE&&mode!=Plan.OEM&&mode!=Plan.USB)return "通话可能缺少一方，请在结束后分声道试听";
        if(width==1)return "设备只提供单声道";
        if(wave.b==0&&timeMs>2200&&!wave.first.empty()&&wave.first.same)return "左右声道的数据完全相同";
        return "";
    }
    private void record(Intent token){
        Wave wave=null;String failure="";Wave.Result saved=null;
        Capture c=new Capture(this,mode,allowMono,usb,()->stop);
        capture=c;
        try{
            try{android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);}catch(RuntimeException ignored){}
            File dir=folder(this);
            if(dir.getUsableSpace()<8L*1024*1024)throw new IOException("手机存储空间不足");
            c.start(token,()->{if(capture==c)end("系统已结束内录授权");});
            if(!stop){
                hz=c.rate;actual=c.mode;call=c.initialCall;
                width=c.b>0?2:c.a;label=c.route();
                String base=new SimpleDateFormat("yyyyMMdd_HHmmss_SSS",Locale.US).format(new Date());
                wave=new Wave(dir,base,hz,c.mode|(allowMono?0:Wave.STRICT)|(trial?Wave.TRIAL:0),c.a,c.b);
                take(c,wave,dir);
            }
        }catch(SecurityException e){failure="系统未允许访问录音源，请检查授权";}
        catch(IOException e){failure=e.getMessage()==null?"音频写入失败":e.getMessage();}
        catch(Exception e){failure="录音源不可用，请检查权限或更换方式";}
        finally{
            running=false;stop=true;capture=null;
            c.close();
            try{android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DEFAULT);}catch(RuntimeException ignored){}
            if(wave!=null)try{saved=wave.finish();}
            catch(Exception e){failure="保存中断，已保留片段，重新打开应用可尝试恢复";}
            String note=failure.isEmpty()?reason:failure;
            String result=saved!=null?saved.message():note.isEmpty()?"本次没有录到声音":"";
            if(saved!=null&&saved.file==null&&c.initialCall!=Plan.NONE)
                result="通话期间没有可用声音，请用另一台手机或外接输入重试";
            else if(saved!=null&&saved.file==null&&!note.isEmpty())result="";
            final String answer=note+(note.isEmpty()||result.isEmpty()?"":"\n")+result;
            ui.post(()->done(answer));
        }
    }
    private void take(Capture c,Wave wave,File dir)throws IOException{
        short[] block=new short[Math.max(256,hz/50)*wave.tracks];
        long now=SystemClock.elapsedRealtime(),meter=now,check=now-1000,modeCheck=now-300;
        long lastL=now,lastR=now,callEnded=0,started=now;
        int lMax=0,rMax=0;
        lastRead=now;running=true;
        try{
            while(!stop){
                now=SystemClock.elapsedRealtime();
                if(trial&&now-started>=CallCheck.SECONDS*1000L){end("");break;}
                if(now-modeCheck>=180){
                    modeCheck=now;call=Routing.call(this);
                    if(Plan.yieldToCall(Build.VERSION.SDK_INT,c.initialCall,call,mode)){
                        end("已将麦克风让给通话，接通后再试");break;
                    }
                    if(c.initialCall!=Plan.NONE&&call==Plan.NONE&&(autoEnd||mode==Plan.OEM)){
                        if(callEnded==0)callEnded=now;
                        if(now-callEnded>1700||mode==Plan.OEM){end("通话已结束");break;}
                    }else callEnded=0;
                }
                int n=c.read(block);
                now=SystemClock.elapsedRealtime();
                if(n==0){
                    if(now-lastRead>3500)throw new IOException("设备未返回音频，请检查录音输入");
                    SystemClock.sleep(5);continue;
                }
                lastRead=now;
                // A call may briefly lose its audio mode during route changes.
                // Discard post-call sounds during the confirmation window.
                if(callEnded!=0)Arrays.fill(block,(short)0);
                wave.write(block,n);timeMs=SystemClock.elapsedRealtime()-started;
                if(c.b==0&&wave.first.empty()&&wave.frames*1000L/hz>timeMs+180)SystemClock.sleep(20);
                int l=c.b>0?wave.first.level():wave.first.left;
                int r=c.b>0?wave.second.level():wave.first.right;
                if(l>32)lastL=now;if(r>32)lastR=now;
                lMax=Math.max(lMax,l);rMax=Math.max(rMax,r);
                if(now-meter>=85){left=lMax;right=rMax;lMax=rMax=0;meter=now;}
                if(now-check>=800){
                    check=now;
                    if(dir.getUsableSpace()<wave.neededFree())throw new IOException("存储空间不足，录制已结束");
                    label=c.route();
                    hint(explain(c,wave,now-lastL>2800,now-lastR>2800));
                }
            }
        }finally{
            int n;
            if(callEnded==0)while((n=c.flush(block))>0)wave.write(block,n);
        }
    }
    private void done(String msg){
        if(current!=this)return;
        ui.removeCallbacks(legacyWatch);result=msg;revision++;current=null;
        Widget.refresh(this);stopForeground(true);stopSelf();
        if(!screenVisible)Toast.makeText(getApplicationContext(),msg,Toast.LENGTH_LONG).show();
    }
    @Override public void onDestroy(){end("录音服务已结束");super.onDestroy();}
}
