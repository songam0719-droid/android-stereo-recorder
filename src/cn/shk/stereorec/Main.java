package cn.shk.stereorec;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.media.*;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;

public final class Main extends Controls {
    private final boolean capable=Build.VERSION.SDK_INT>=29;
    private static final int PERMS=21,PROJECT=22,EXPORT=23;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Button[] choices=new Button[3];
    private TextView about,status,time,feedback,subtitle,detail;
    private LinearLayout list,modeRow;
    private Button primary,tone;
    private Meter meter;
    private int mode,lastRevision=-1;
    private boolean waiting,preparing,showAll,writing,noticeVisible=true;
    private Recorder shown;
    private String exportName;
    private MediaPlayer player;
    private Button playing;
    private CharSequence playLabel;
    private long dispatchAt;
    private final Runnable loop=new Runnable(){
        @Override public void run(){drawState();ui.postDelayed(this,Recorder.current==null&&!preparing?450:130);}
    };
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        if(state!=null){
            exportName=state.getString("export");waiting=state.getBoolean("waiting");
            mode=state.getInt("mode",capable?Wave.SYSTEM:Wave.INPUT);
        }else mode=capable?Wave.SYSTEM:Wave.INPUT;
        if(Recorder.current!=null)mode=Recorder.current.mode;
        LinearLayout root=box(false);initPage(root);
        LinearLayout header=box(true);
        item(header,text("双声道录音",24,TEXT,true),0);
        TextView os=text("Android "+Build.VERSION.RELEASE,13,GREEN,true);
        header.addView(os);add(root,header,0);
        subtitle=text("仅保存在本机   /   WAV · 16 位 · 2 声道",13,MUTED,false);add(root,subtitle,5);
        if(!capable){
            TextView old=text("本机低于 Android 10，没有通用的系统内录接口。下方只录硬件输入，可能是手机麦克风。",14,AMBER,true);
            old.setPadding(dp(13),dp(12),dp(13),dp(12));round(old,SAND,13);add(root,old,14);
        }
        modeRow=box(true);add(root,modeRow,18);
        String[] labels={"系统内录","麦克风 + 播放","硬件输入"};
        for(int n=0;n<3;n++){
            final int idx=n;
            Button b=button(labels[n],TEXT,WHITE,13);choices[n]=b;
            b.setOnClickListener(v->{mode=idx;select();});
            item(modeRow,b,n==0?0:5);
            if(n<2&&!capable)b.setVisibility(View.GONE);
        }
        if(!capable)modeRow.setVisibility(View.GONE);
        about=text("",14,MUTED,false);add(root,about,10);
        LinearLayout monitor=card(DARK);add(root,monitor,15);
        status=text("",14,MINT,true);add(monitor,status,0);
        time=text("00:00:00",38,WHITE,true);time.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);add(monitor,time,5);
        meter=new Meter(this);add(monitor,meter,3);
        detail=text("",12,0xffc6dcd4,false);add(monitor,detail,5);
        primary=button("开始录音",WHITE,GREEN,17);primary.setMinimumHeight(dp(55));
        primary.setOnClickListener(v->{
            Recorder r=Recorder.current;
            if(r!=null){r.end("");drawState();}
            else if(!waiting&&!preparing&&!writing)startRequest();
        });
        add(root,primary,12);
        tone=button("播放左右测试音  ·  先左后右",GREEN,PALE,14);
        tone.setOnClickListener(v->{
            tone.setEnabled(false);tone.setText("左低音  →  右高音");
            new Thread(()->{
                try{Tones.play();}catch(RuntimeException e){ui.post(()->say("无法播放测试音，请检查媒体音量。"));}
                ui.post(()->{tone.setText("播放左右测试音  ·  先左后右");tone.setEnabled(true);});
            },"stereo-tone").start();
        });
        add(root,tone,7);
        feedback=text("",14,AMBER,true);add(root,feedback,10);
        add(root,text("本机录音",18,TEXT,true),19);
        add(root,text("可单独试听左右声道。卸载前请将录音另存到本机文件夹。",12,MUTED,false),5);
        list=box(false);add(root,list,0);
        add(root,text("请先取得参与者同意。普通拨号和微信实时通话可能静音、缺一方或被系统打断。双声道不能证明双方已分开。",13,MUTED,false),16);
        if(Recorder.current==null){
            File[] todo=Recorder.folder(this).listFiles((dir,n)->n.endsWith(".part"));
            if(todo!=null)for(File f:todo)try{
                if(Wave.repair(f)!=null)Recorder.result="已尝试恢复上次中断的录音，请试听确认。";
            }catch(IOException ex){Recorder.result="上次录音未能恢复，临时文件已保留。";}
        }
        select();drawState();
    }
    private void select(){
        for(int i=0;i<choices.length;i++){
            Button b=choices[i];round(b,i==mode?GREEN:WHITE,12);b.setTextColor(i==mode?WHITE:TEXT);b.setSelected(i==mode);
        }
        about.setText(mode==Wave.SYSTEM?"保留允许内录的媒体左右声道，不开麦克风。授权弹窗可能写着共享屏幕，本应用只保存声音。":
            mode==Wave.SPLIT?"左侧录麦克风，右侧录获准播放的媒体。建议戴耳机。系统可能限制同时采集，无法保证收进通话对方。":
            "录当前硬件的左右声道。请先接好双声道 USB 声卡，或使用支持立体声的麦克风。这里只收输入端声音。");
        meter.update(0,0,mode==Wave.SPLIT);
        drawState();
    }
    private void drawState(){
        Recorder r=Recorder.current;
        if(r!=null||(lastRevision>=0&&Recorder.revision!=lastRevision))preparing=false;
        if(preparing&&SystemClock.elapsedRealtime()-dispatchAt>3600){
            preparing=false;Recorder.result="系统未能启动录音，请重新尝试。";
        }
        boolean active=r!=null;
        boolean busy=waiting||preparing||writing;
        if(active&&mode!=r.mode){mode=r.mode;select();return;}
        if(shown!=r){
            round(primary,active?RED:GREEN,14);shown=r;
        }
        for(Button b:choices){b.setEnabled(!busy&&!active);b.setAlpha(active&&!b.isSelected()?.48f:1);}
        primary.setEnabled(active?!r.stop:!busy);
        primary.setAlpha(primary.isEnabled()?1:.68f);
        primary.setText(active?(r.stop?"正在保存…":"停止并保存"):waiting?"等待授权…":
            preparing?"正在启动…":writing?"正在另存…":mode==Wave.INPUT?"开始录制硬件输入":"开始录音");
        status.setText((active?"●  录音中   /   ":"准备就绪   /   ")+Recorder.NAMES[mode]);
        time.setText(Wave.clock(active?r.timeMs:0));
        detail.setText(active?r.label:"双声道 WAV  ·  约 11 MB / 分钟");
        meter.update(active?r.left:0,active?r.right:0,mode==Wave.SPLIT);
        tone.setVisibility(active&&mode==Wave.SYSTEM&&!r.stop?View.VISIBLE:View.GONE);
        String msg=active?(r.hint.isEmpty()?"可切换应用。回到此页或展开录音通知停止。":r.hint):Recorder.result;
        if(active&&!noticeVisible)msg="通知已关闭，请回到本页停止。"+r.hint;
        feedback.setText(msg);feedback.setVisibility(msg.isEmpty()?View.GONE:View.VISIBLE);
        if(lastRevision!=Recorder.revision){
            lastRevision=Recorder.revision;renderClips();
        }
    }
    private void startRequest(){
        stopPlay();waiting=true;Recorder.result="";drawState();
        Recorder.createChannel(this);
        ArrayList<String> need=new ArrayList<>();
        if(Build.VERSION.SDK_INT>=23&&checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.RECORD_AUDIO);
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        if(!need.isEmpty())requestPermissions(need.toArray(new String[0]),PERMS);
        else askProjection();
    }
    private void fail(String note){waiting=false;preparing=false;Recorder.result=note;drawState();}
    @Override public void onRequestPermissionsResult(int which,String[] permissions,int[] grants){
        super.onRequestPermissionsResult(which,permissions,grants);
        if(which!=PERMS)return;
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            fail("请在设置中允许录音权限。安卓系统内录也需要此权限。");return;
        }
        askProjection();
    }
    private void askProjection(){
        if(mode==Wave.INPUT){dispatch(null);return;}
        if(!capable){fail("本机没有通用的系统内录接口。");return;}
        try{
            MediaProjectionManager manager=(MediaProjectionManager)getSystemService(MEDIA_PROJECTION_SERVICE);
            startActivityForResult(manager.createScreenCaptureIntent(),PROJECT);
        }catch(RuntimeException e){fail("系统内录授权不可用，请检查手机系统限制。");}
    }
    private void dispatch(Intent token){
        Intent request=new Intent(this,Recorder.class).setAction(Recorder.BEGIN).putExtra("mode",mode);
        if(token!=null)request.putExtra("projection",token);
        try{
            dispatchAt=SystemClock.elapsedRealtime();waiting=false;preparing=true;
            if(Build.VERSION.SDK_INT>=26)startForegroundService(request);else startService(request);
        }catch(RuntimeException e){fail("系统未允许启动前台服务，请在应用打开时重试。");}
    }
    @Override protected void onActivityResult(int which,int result,Intent data){
        super.onActivityResult(which,result,data);
        if(which==PROJECT){
            if(result==RESULT_OK&&data!=null)dispatch(data);else fail("已取消系统授权，没有录音。");
        }else if(which==EXPORT&&result==RESULT_OK&&data!=null&&data.getData()!=null&&exportName!=null){
            copyTo(new File(Recorder.folder(this),exportName),data.getData());
        }
    }

    private void renderClips(){
        list.removeAllViews();
        File[] files=Recorder.folder(this).listFiles((d,n)->n.endsWith(".wav"));
        if(files==null||files.length==0){
            LinearLayout empty=card(WHITE);
            add(empty,text("还没有录音",15,TEXT,true),0);
            add(empty,text(capable?"试录时可点击「播放左右测试音」，保存后分别试听。":"开启录音后请先确认顶部的实际输入设备。",13,MUTED,false),5);
            add(list,empty,10);return;
        }
        Arrays.sort(files,(a,b)->b.getName().compareTo(a.getName()));
        int count=showAll?files.length:Math.min(6,files.length);
        for(int j=0;j<count;j++){
            final File f=files[j];String name=f.getName();
            LinearLayout row=card(WHITE);
            int rate=Wave.rateOf(f);
            String dt=name.length()>19?name.substring(0,4)+"-"+name.substring(4,6)+"-"+name.substring(6,8)+"   "+
                name.substring(9,11)+":"+name.substring(11,13)+":"+name.substring(13,15):name;
            add(row,text(dt,16,TEXT,true),0);
            String desc=name.length()>24?name.substring(20,name.length()-4).replace("_"," · "):name;
            TextView tag=text(desc,13,desc.contains("·")?AMBER:GREEN,true);add(row,tag,5);
            String clock=rate>0?Wave.clock((f.length()-44)*250L/rate):"--";
            add(row,text(clock+"   /   "+rate+" Hz   /   "+String.format(Locale.US,"%.1f MB",f.length()/1e6),12,MUTED,false),4);
            LinearLayout buttons=box(true);
            for(int ch=0;ch<3;ch++){
                int which=ch;
                Button listen=button(ch==0?"双声道":ch==1?"只听左":"只听右",GREEN,PALE,13);
                listen.setOnClickListener(v->play(f,listen,which));item(buttons,listen,ch==0?0:6);
            }
            add(row,buttons,12);
            LinearLayout ops=box(true);
            Button save=button("另存 WAV",WHITE,GREEN,14);
            save.setOnClickListener(v->export(f));item(ops,save,0);
            Button remove=button("删除",RED,BG,14);
            remove.setOnClickListener(v->{
                if(writing||preparing||waiting||Recorder.current!=null){say("请先结束当前操作。");return;}
                new AlertDialog.Builder(this).setTitle("删除这份录音？").setMessage(f.getName())
                    .setNegativeButton("保留",null).setPositiveButton("删除",(d,w)->{
                        stopPlay();if(!f.delete())say("删除失败，请重试。");renderClips();
                    }).show();
            });item(ops,remove,6);
            add(row,ops,6);add(list,row,10);
        }
        if(count<files.length){
            Button more=button("全部 "+files.length+" 份录音",GREEN,WHITE,14);
            more.setOnClickListener(v->{stopPlay();showAll=true;renderClips();});add(list,more,10);
        }
    }
    private void play(File f,Button b,int ch){
        if(Recorder.current!=null||preparing||waiting){say("请先结束录音再试听。");return;}
        boolean already=playing==b;stopPlay();if(already)return;
        player=new MediaPlayer();playing=b;playLabel=b.getText();b.setText("停止");
        try{
            if(Build.VERSION.SDK_INT>=29){
                player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE).build());
            }
            player.setDataSource(f.getAbsolutePath());
            player.setVolume(ch==2?0f:1f,ch==1?0f:1f);
            player.setOnCompletionListener(p->{if(p==player)stopPlay();});
            player.setOnErrorListener((p,w,e)->{if(p==player){stopPlay();say("录音无法播放。");}return true;});
            player.setOnPreparedListener(p->{if(p==player)p.start();});
            player.prepareAsync();
        }catch(Exception error){stopPlay();say("请另存文件后使用 WAV 播放器试听。");}
    }
    private void stopPlay(){
        if(player!=null){player.release();player=null;}
        if(playing!=null){playing.setText(playLabel);playing=null;}
    }
    private void export(File f){
        if(writing||preparing||waiting||Recorder.current!=null){say("请先结束当前操作。");return;}
        stopPlay();exportName=f.getName();
        try{
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("audio/wav").putExtra(Intent.EXTRA_TITLE,exportName).putExtra(Intent.EXTRA_LOCAL_ONLY,true),EXPORT);
        }catch(Exception e){say("未找到本机文件选择器。");}
    }
    private void copyTo(File f,Uri destination){
        writing=true;drawState();
        new Thread(()->{
            boolean ok=false;
            try(InputStream in=new FileInputStream(f);OutputStream out=getContentResolver().openOutputStream(destination,"w")){
                if(out==null)throw new IOException();
                byte[] block=new byte[65536];int n;
                while((n=in.read(block))>0)out.write(block,0,n);
                out.flush();ok=true;
            }catch(Exception e){ok=false;}
            final String msg=ok?"已另存 WAV 文件":"另存失败，应用内的原件仍保留。";
            ui.post(()->{writing=false;drawState();say(msg);});
        },"wave-export").start();
    }
    @Override protected void onSaveInstanceState(Bundle out){
        out.putString("export",exportName);out.putBoolean("waiting",waiting);out.putInt("mode",mode);
        super.onSaveInstanceState(out);
    }
    @Override protected void onResume(){
        super.onResume();
        NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        noticeVisible=Build.VERSION.SDK_INT<24||nm.areNotificationsEnabled();
        if(Build.VERSION.SDK_INT>=26){
            NotificationChannel ch=nm.getNotificationChannel(Recorder.CHANNEL);
            if(ch!=null&&ch.getImportance()==NotificationManager.IMPORTANCE_NONE)noticeVisible=false;
        }
        ui.removeCallbacks(loop);loop.run();
    }
    @Override protected void onPause(){ui.removeCallbacks(loop);super.onPause();}
    @Override protected void onStop(){stopPlay();super.onStop();}
}
