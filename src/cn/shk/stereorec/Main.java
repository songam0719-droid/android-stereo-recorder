package cn.shk.stereorec;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;

/** Private UI entry point. Only an explicit button, widget or tile press starts a session. */
public final class Main extends Library {
    private static final int PERMS=21,PROJECT=22;
    private SharedPreferences prefs;
    private Button primary,options,test;
    private TextView state,clock,detail,message,aid;
    private Meter meter;
    private boolean waiting,preparing,pressed,notified=true,visible,trial;
    private int mode,chosen,pendingUsb,revision=-1,cachedCall,cachedMode=-1;
    private long when,checked;
    private int wasActive=-1;
    private long displayedSecond=-1;
    private AlertDialog settings;
    private final Runnable refresh=new Runnable(){
        @Override public void run(){
            if(!visible)return;
            render();ui.postDelayed(this,Recorder.current==null&&!preparing?650:135);
        }
    };
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        prefs=getSharedPreferences("record",MODE_PRIVATE);
        chosen=prefs.getInt("source",Plan.AUTO);
        if(chosen<Plan.AUTO||chosen>Plan.SPLIT||(Build.VERSION.SDK_INT<29&&chosen>=Plan.SYSTEM))chosen=Plan.AUTO;
        if(saved!=null){
            waiting=saved.getBoolean("waiting");trial=saved.getBoolean("trial");
            mode=saved.getInt("pending");pendingUsb=saved.getInt("usb");
        }
        LinearLayout page=box(false);initPage(page);
        boolean narrow=getResources().getConfiguration().screenWidthDp<350;
        LinearLayout header=box(true);
        item(header,text("双声道录音",narrow?21:23,TEXT,true),0);
        options=button("录音设置",GREEN,PALE,14);
        options.setOnClickListener(v->settings());header.addView(options);
        add(page,header,0);
        LinearLayout hero=card(DARK);add(page,hero,13);
        state=center("准备就绪",14,MINT,true);add(hero,state,2);
        clock=center("00:00:00",narrow?37:43,WHITE,true);
        clock.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);
        clock.setSingleLine(true);clock.setHorizontallyScrolling(false);
        add(hero,clock,5);
        meter=new Meter(this);add(hero,meter,8);
        detail=center("",12,0xffc3ded6,false);add(hero,detail,7);
        primary=button("●   开始录音",DARK,MINT,18);
        primary.setMinimumHeight(dp(57));primary.setMinHeight(dp(57));
        primary.setOnClickListener(v->{
            Recorder r=Recorder.current;
            if(r!=null){r.end("");render();}
            else if(!busy())request();
        });
        add(hero,primary,15);
        test=button("播放左右测试音",GREEN,PALE,14);
        test.setOnClickListener(v->playTones());add(page,test,10);
        message=text("",14,GREEN,true);
        message.setPadding(dp(12),dp(11),dp(12),dp(11));add(page,message,11);
        aid=text("",13,MUTED,false);add(page,aid,11);
        library(page,saved);
        TextView privacy=center("仅存本机   ·   请在参与者同意后录制",12,MUTED,false);
        add(page,privacy,20);
        Recorder.recover(this);Widget.refresh(this);
        if(saved==null)external(getIntent());
        render();
    }
    @Override protected void onNewIntent(Intent i){
        super.onNewIntent(i);external(i);if(visible)consume();
    }
    private void external(Intent i){
        if(i==null)return;
        if(Widget.STOP.equals(i.getAction())){
            Recorder r=Recorder.current;
            if(r!=null)r.end("");
        }else if(Widget.START.equals(i.getAction())&&Recorder.current==null)pressed=true;
        i.setAction(null);
    }
    private void consume(){
        if(pressed){pressed=false;if(!busy())request();}
    }
    @Override boolean busy(){return waiting||preparing||writing||Recorder.current!=null||Recorder.recovering;}
    private void settings(){
        if(busy())return;
        LinearLayout page=box(false);page.setPadding(dp(18),dp(8),dp(18),dp(5));
        RadioGroup group=new RadioGroup(this);
        String[] descriptions=Build.VERSION.SDK_INT>=29?
            new String[]{"自动选择（推荐）","仅录硬件输入","仅录系统播放","左麦克风，右系统播放"}:
            new String[]{"自动选择（推荐）","仅录硬件输入"};
        for(int i=0;i<descriptions.length;i++){
            RadioButton row=new RadioButton(this);row.setText(descriptions[i]);row.setTextSize(15);
            row.setMinHeight(dp(43));row.setId(100+i);group.addView(row);
        }
        group.check(100+chosen);add(page,group,0);
        if(Build.VERSION.SDK_INT<23)group.setVisibility(View.GONE);
        CheckBox mono=new CheckBox(this),finish=new CheckBox(this);
        mono.setText("双声道不可用时保留单声道");mono.setTextSize(14);mono.setMinHeight(dp(42));
        mono.setChecked(prefs.getBoolean("mono",true));
        finish.setText("通话中开始，挂断后自动保存");finish.setTextSize(14);finish.setMinHeight(dp(42));
        finish.setChecked(prefs.getBoolean("autoEnd",true));
        add(page,mono,5);add(page,finish,0);
        add(page,text((Build.VERSION.SDK_INT>=23?"自动选择会优先尝试可识别的 USB 输入。":"")+
            (Build.VERSION.SDK_INT>=29?"没有外设时，尝试同时录麦克风和允许内录的播放声。仅录系统播放可用左右测试音自检。":
                "本机没有通用的系统播放内录接口，使用默认录音输入。"),13,MUTED,false),9);
        add(page,text("手机拨号和微信可能限制通话音频，双声道不等于两个人分别占一路。接通后再点开始，录完请分别试听。",13,MUTED,false),8);
        add(page,text("可添加桌面小组件"+(Build.VERSION.SDK_INT>=24?"或下拉快捷设置按钮":"")+"快速开始录音。",13,MUTED,false),8);
        add(page,text("Android "+Build.VERSION.RELEASE+"    /    双声道录音 2.0",12,GREEN,true),10);
        ScrollView scroll=new ScrollView(this);scroll.addView(page);
        Runnable apply=()->{
                chosen=group.getCheckedRadioButtonId()-100;
                prefs.edit().putInt("source",chosen).putBoolean("mono",mono.isChecked())
                    .putBoolean("autoEnd",finish.isChecked()).apply();
                cachedMode=-1;Recorder.result="";render();
        };
        settings=new AlertDialog.Builder(this).setTitle("录音设置").setView(scroll)
            .setNegativeButton("取消",null).setPositiveButton("完成",(d,w)->apply.run())
            .setNeutralButton("通话自检",(d,w)->{
                if(busy())return;
                settings=new AlertDialog.Builder(this).setTitle("12 秒通话自检")
                    .setMessage("请先接通测试电话或微信，征得双方同意。授权后按屏幕倒计时轮流说话。\n\n"+
                        "0–2 秒　准备\n2–6 秒　只有我方说话\n6–8 秒　双方暂停\n8–12 秒　只有对方说话\n\n"+
                        "测试将使用刚选的设置并自动结束。只比较两段音量，结果请分别试听确认。")
                    .setNegativeButton("取消",null).setPositiveButton("开始自检",(view,id)->{
                        if(!busy()){apply.run();request(true);}
                    }).show();
            }).show();
    }
    private void playTones(){
        if(Recorder.current==null||Routing.call(this)!=Plan.NONE)return;
        enabled(test,false);test.setText("左低音   →   右高音");
        new Thread(()->{
            try{Tones.play();}catch(RuntimeException e){ui.post(()->say("无法播放测试音"));}
            ui.post(()->{test.setText("播放左右测试音");enabled(test,true);});
        },"tones").start();
    }
    private static void show(TextView t,String s){
        if(!s.contentEquals(t.getText()))t.setText(s);
    }
    @Override void render(){
        Recorder r=Recorder.current;
        long now=SystemClock.elapsedRealtime();
        if(r!=null||(revision>=0&&Recorder.revision!=revision))preparing=false;
        if(preparing&&now-when>5500){preparing=false;Recorder.result="录音服务未能启动，请在应用内重试";}
        boolean active=r!=null;
        if(!active&&(cachedMode<0||now-checked>1450)){
            checked=now;cachedCall=Routing.call(this);cachedMode=Routing.choose(this,chosen);
        }
        if(registered(active)){
            round(primary,active?STOP:MINT,16);
            state.setTextColor(active?STOP:MINT);
        }
        enabled(options,!busy());enabled(primary,active?!r.stop:!busy());
        show(primary,active?(r.stop?"正在保存…":"■   停止并保存"):waiting?"等待授权…":preparing?"检测中…":
            writing?"正在另存…":Recorder.recovering?"正在恢复…":"●   开始录音");
        int route=active?r.actual:cachedMode;
        int call=active?r.call:cachedCall;
        String title=call==Plan.NONE?"":Plan.callName(call)+" · ";
        show(state,active&&r.trial&&r.running&&!r.stop?CallCheck.step((int)(r.timeMs/1000)):
            title+(active?(r.stop?"正在保存":r.running?"录音中":"正在启动"):Plan.NAMES[chosen]));
        long sec=active?r.timeMs/1000:0;
        if(displayedSecond!=sec){displayedSecond=sec;clock.setText(Wave.clock(sec*1000));}
        boolean split=route==Plan.SPLIT||route==Plan.AUTO;
        boolean one=active&&r.width==1;
        meter.update(active?r.left:0,active?r.right:0,one?"单声道":split?"麦克风":"左",one?"":split?"播放":"右");
        String type=route==Plan.AUTO?"麦克风 + 可录播放声":route==Plan.INPUT?"硬件输入":route>=0?Plan.NAMES[route]:"输入不可用";
        show(detail,active?r.label+(r.hz>0?" · "+r.hz+" Hz":""):type+"  ·  WAV");
        String note=active?r.hint:Recorder.result;
        if(active&&!notified)note="通知已关闭，请回到此页停止。"+note;
        if(!message.getText().toString().equals(note)){
            message.setText(note);
            boolean warn=active||!note.startsWith("已保存")||note.contains("静音")||note.contains("相同")||
                note.contains("相似")||note.contains("弱")||note.contains("单声道")||note.contains("仅麦克风")||note.contains("仅播放");
            message.setTextColor(warn?AMBER:GREEN);round(message,warn?SAND:PALE,14);
        }
        message.setVisibility(note.isEmpty()?View.GONE:View.VISIBLE);
        String tip;
        if(active)tip=r.stop?"正在写入本机 WAV 文件。":
            r.trial?"自检将在 12 秒后结束，请按上方提示轮流说话。":
            (Build.VERSION.SDK_INT>=35&&Plan.projection(r.mode))?"请保持屏幕解锁，可切到其他应用。":"可切换应用，回到这里或展开通知停止录音。";
        else if(call!=Plan.NONE)tip="通话声可能受限。录完请单独试听两侧，确认是否录到了双方。";
        else if(route==Plan.USB)tip="已检测到 USB 输入。请检查左右接线，录制时不要拔出。";
        else if(route==Plan.SYSTEM)tip="只收允许内录的声音。确认系统授权后可用测试音检查左右声道。";
        else if(route==Plan.INPUT)tip=Build.VERSION.SDK_INT<29?"本机仅支持硬件输入。电话和微信请接通后再点开始。":
            "使用当前麦克风。免提时可能收到双方声音，但无法保证分轨。";
        else tip="电话或微信请接通后再录。系统可能提示共享屏幕，应用只保存声音。";
        show(aid,tip);
        test.setVisibility(active&&route==Plan.SYSTEM&&r.running&&!r.stop&&!r.trial&&call==Plan.NONE?View.VISIBLE:View.GONE);
        if(revision!=Recorder.revision){revision=Recorder.revision;refreshFiles();}
    }
    private boolean registered(boolean active){
        int n=active?1:0;if(n==wasActive)return false;wasActive=n;return true;
    }

    private void request(){request(false);}
    private void request(boolean selfTest){
        trial=selfTest;
        closePreview();if(settings!=null)settings.dismiss();
        Recorder.result="";waiting=true;
        mode=Routing.choose(this,chosen);pendingUsb=mode==Plan.USB?Routing.usbId(this):0;
        if(mode<0){fail("该模式在本机不可用");return;}
        render();Recorder.createChannel(this);
        ArrayList<String> need=new ArrayList<>();
        if(Build.VERSION.SDK_INT>=23&&checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)
            need.add(android.Manifest.permission.RECORD_AUDIO);
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            need.add(android.Manifest.permission.POST_NOTIFICATIONS);
        if(need.isEmpty())authorize();
        else requestPermissions(need.toArray(new String[0]),PERMS);
    }
    private void fail(String msg){waiting=false;preparing=false;Recorder.result=msg;render();}
    @Override public void onRequestPermissionsResult(int code,String[] perms,int[] status){
        super.onRequestPermissionsResult(code,perms,status);
        if(code!=PERMS||!waiting)return;
        if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            fail("未开始录音。请允许麦克风权限后再试。");
            if(!shouldShowRequestPermissionRationale(android.Manifest.permission.RECORD_AUDIO)&&!isFinishing()){
                new AlertDialog.Builder(this).setTitle("需要录音权限")
                    .setMessage("请打开应用权限，允许使用麦克风。返回这里后再点开始录音。")
                    .setNegativeButton("取消",null).setPositiveButton("打开权限设置",(dialog,id)->{
                        try{startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            android.net.Uri.parse("package:"+getPackageName())));}
                        catch(RuntimeException e){say("请从手机设置打开应用权限");}
                    }).show();
            }
            return;
        }
        authorize();
    }
    private void authorize(){
        if(!Plan.projection(mode)){dispatch(null);return;}
        try{startActivityForResult(Playback.request(this),PROJECT);}
        catch(RuntimeException e){fail("系统内录不可用，可在录音设置中改用麦克风");}
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(code!=PROJECT||!waiting)return;
        if(result==RESULT_OK&&data!=null)dispatch(data);
        else fail("未授权内录，未开始。可在设置中改用硬件输入。");
    }
    private void dispatch(Intent token){
        Intent req=new Intent(this,Recorder.class).setAction(Recorder.BEGIN).putExtra("mode",mode)
            .putExtra("trial",trial).putExtra("usb",pendingUsb).putExtra("mono",prefs.getBoolean("mono",true))
            .putExtra("autoEnd",prefs.getBoolean("autoEnd",true));
        if(token!=null)req.putExtra("projection",token);
        try{
            waiting=false;preparing=true;when=SystemClock.elapsedRealtime();
            if(Build.VERSION.SDK_INT>=26)startForegroundService(req);else startService(req);
        }catch(RuntimeException e){fail("系统限制了前台服务，请打开应用后重试");}
    }
    @Override protected void onSaveInstanceState(Bundle b){
        b.putBoolean("trial",trial);b.putBoolean("waiting",waiting);b.putInt("pending",mode);b.putInt("usb",pendingUsb);super.onSaveInstanceState(b);
    }
    @Override protected void onResume(){
        super.onResume();visible=true;Recorder.screenVisible=true;cachedMode=-1;
        NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        notified=Build.VERSION.SDK_INT<24||nm.areNotificationsEnabled();
        if(Build.VERSION.SDK_INT>=26){
            NotificationChannel ch=nm.getNotificationChannel(Recorder.CHANNEL);
            if(ch!=null&&ch.getImportance()==NotificationManager.IMPORTANCE_NONE)notified=false;
        }
        ui.removeCallbacks(refresh);refresh.run();consume();
    }
    @Override protected void onPause(){visible=false;Recorder.screenVisible=false;ui.removeCallbacks(refresh);super.onPause();}
}
