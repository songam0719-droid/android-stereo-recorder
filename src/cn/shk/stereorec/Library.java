package cn.shk.stereorec;

import android.app.*;
import android.content.*;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.Arrays;
import java.util.Locale;

/** Private library. Export requires an explicit destination from the system file picker. */
abstract class Library extends Controls {
    private static final int EXPORT=23;
    private static final int PAGE=12;
    final Handler ui=new Handler(Looper.getMainLooper());
    private final Runnable progress=new Runnable(){
        @Override public void run(){
            if(player==null||!ready)return;
            try{
                int t=player.getCurrentPosition();
                if(!seeking)seek.setProgress(t);
                position.setText(Wave.clock(t)+"  /  "+Wave.clock(player.getDuration()));
                ui.postDelayed(this,260);
            }catch(RuntimeException ignored){}
        }
    };
    boolean writing;
    private File selected;
    private String exportName;
    private TextView position,count;
    private Button play;
    private final Button[] listen=new Button[3];
    private SeekBar seek;
    private MediaPlayer player;
    private boolean ready,seeking;
    private int channel,shown=PAGE;
    private LinearLayout list;
    private AlertDialog preview;
    abstract boolean busy();
    abstract void render();

    void library(LinearLayout root,Bundle saved){
        if(saved!=null)exportName=saved.getString("export");
        LinearLayout header=box(true);item(header,text("本机录音",18,TEXT,true),0);
        count=text("",13,MUTED,false);header.addView(count);add(root,header,19);
        list=box(false);add(root,list,0);
    }
    private static String date(String name){
        return name.length()<20?name:name.substring(4,6)+"月"+name.substring(6,8)+"日  "+
            name.substring(9,11)+":"+name.substring(11,13)+":"+name.substring(13,15);
    }
    private static String summary(String name){
        if(name.length()<24)return "本地 WAV";
        return name.substring(20,name.length()-4).replace("_"," · ");
    }
    void refreshFiles(){
        list.removeAllViews();
        File[] files=Recorder.folder(this).listFiles((d,n)->n.endsWith(".wav"));
        int total=files==null?0:files.length;
        count.setText(total==0?"WAV":total+" 份");
        if(total==0){
            LinearLayout empty=card(WHITE);
            add(empty,center("停止后，录音会保存在这里",14,MUTED,false),2);
            add(list,empty,10);return;
        }
        Arrays.sort(files,(a,b)->b.getName().compareTo(a.getName()));
        for(int j=0;j<Math.min(total,shown);j++){
            File f=files[j];String name=f.getName();
            Wave.Info info=Wave.Info.read(f);
            LinearLayout row=card(WHITE),line=box(true);
            item(line,text(date(name),15,TEXT,true),0);
            if(info!=null)line.addView(text(Wave.clock(info.duration),14,MUTED,false));
            add(row,line,0);
            String summary=summary(name);
            int fg=summary.contains("静音")||summary.contains("相似")||summary.contains("相同")||
                summary.contains("弱")||summary.contains("单声道")||summary.contains("仅麦克风")||
                summary.contains("仅播放")||(summary.contains("自检")&&!summary.contains(CallCheck.LR)&&!summary.contains(CallCheck.RL))?AMBER:GREEN;
            add(row,text(summary,13,fg,true),6);
            LinearLayout btns=box(true);
            Button listen=button("试听",GREEN,PALE,14);
            listen.setOnClickListener(v->{if(!busy())preview(f,info);else say("请先结束当前操作");});
            Button save=button("另存 WAV",GREEN,PALE,14);
            save.setOnClickListener(v->export(f));
            item(btns,listen,0);item(btns,save,7);
            add(row,btns,11);add(list,row,9);
        }
        if(shown<total){
            Button more=button("查看更多",GREEN,WHITE,14);
            more.setOnClickListener(v->{shown+=PAGE;refreshFiles();});add(list,more,10);
        }
        add(list,text("录音仅存于应用中。卸载前请先另存需要保留的文件。",12,MUTED,false),12);
    }
    private void preview(File f,Wave.Info info){
        closePreview();
        if(info==null){say("无法读取文件信息，请另存后检查");return;}
        selected=f;channel=0;ready=false;seeking=false;
        LinearLayout page=box(false);page.setPadding(dp(18),dp(12),dp(18),0);
        add(page,text(summary(f.getName()),14,GREEN,true),0);
        add(page,text((info.channels==1?"单声道":"双声道")+" · "+info.hz+" Hz · "+
                String.format(Locale.US,"%.1f MB",f.length()/1e6),13,MUTED,false),5);
        LinearLayout tabs=box(true);
        for(int n=0;n<3;n++){
            final int which=n;
            Button b=button(n==0?"全部":n==1?"只听左":"只听右",GREEN,PALE,13);
            listen[n]=b;b.setOnClickListener(v->{
                channel=which;chooseChannel();
                if(ready&&player!=null&&!player.isPlaying())toggle();
            });
            item(tabs,b,n==0?0:5);
        }
        if(info.channels==2)add(page,tabs,14);
        position=center("00:00:00  /  "+Wave.clock(info.duration),13,MUTED,false);
        add(page,position,14);
        seek=new SeekBar(this);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar s,int p,boolean user){}
            public void onStartTrackingTouch(SeekBar s){seeking=true;}
            public void onStopTrackingTouch(SeekBar s){
                seeking=false;
                if(player!=null&&ready)player.seekTo(s.getProgress());
            }
        });
        add(page,seek,10);play=button("正在打开",WHITE,GREEN,15);
        play.setOnClickListener(v->toggle());add(page,play,14);
        String detail=CallCheck.note(f.getName());
        if(!detail.isEmpty())add(page,text(detail,13,MUTED,false),9);
        else if(info.channels>1)add(page,text("两路有差异并不能说明通话双方已分开，请分别试听。",12,MUTED,false),9);
        ScrollView scroll=new ScrollView(this);scroll.addView(page);
        preview=new AlertDialog.Builder(this).setTitle(date(f.getName())).setView(scroll)
            .setNegativeButton("关闭",null).setNeutralButton("删除",(d,w)->remove(f)).create();
        preview.setOnDismissListener(d->{if(preview==d){preview=null;release();}});
        preview.show();load(f);
    }
    private void load(File f){
        release();
        player=new MediaPlayer();
        try(FileInputStream in=new FileInputStream(f)){
            if(Build.VERSION.SDK_INT>=29)SafePlay.protect(player);
            player.setDataSource(in.getFD());
            player.setOnErrorListener((p,w,e)->{
                if(p==player){release();play.setText("重新打开");say("播放器无法打开这份录音");}
                return true;
            });
            player.setOnCompletionListener(p->{if(p==player)play.setText("重播");});
            player.setOnPreparedListener(p->{
                if(p!=player)return;
                ready=true;seek.setMax(p.getDuration());chooseChannel();toggle();ui.post(progress);
            });
            player.prepareAsync();
        }catch(Exception e){release();play.setText("重新打开");say("无法打开 WAV 文件");}
    }
    private void chooseChannel(){
        for(int n=0;n<3;n++){
            round(listen[n],n==channel?GREEN:PALE,11);listen[n].setTextColor(n==channel?WHITE:GREEN);
        }
        if(player!=null&&ready)player.setVolume(channel==2?0f:1f,channel==1?0f:1f);
    }
    private void toggle(){
        if(player==null){load(selected);return;}
        if(!ready)return;
        try{
            if(player.isPlaying()){player.pause();play.setText("继续");}
            else{player.start();play.setText("暂停");}
        }catch(RuntimeException e){release();play.setText("重试");}
    }
    private void remove(File f){
        new AlertDialog.Builder(this).setTitle("删除这份录音？").setMessage(f.getName())
            .setNegativeButton("保留",null).setPositiveButton("删除",(d,w)->{
                if(!f.delete())say("删除失败，请重试");refreshFiles();
            }).show();
    }
    private static final class SafePlay {
        static void protect(MediaPlayer p){
            p.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE).build());
        }
    }
    private void release(){
        ui.removeCallbacks(progress);ready=false;
        if(player!=null){player.release();player=null;}
    }
    void closePreview(){
        if(preview!=null){preview.dismiss();preview=null;}
        release();
    }
    private void export(File f){
        if(busy()){say("请先结束当前操作");return;}
        exportName=f.getName();
        try{
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("audio/wav").putExtra(Intent.EXTRA_TITLE,exportName).putExtra(Intent.EXTRA_LOCAL_ONLY,true),EXPORT);
        }catch(RuntimeException e){say("没有找到本机的文件选择器");}
    }
    @Override protected void onActivityResult(int which,int result,Intent data){
        super.onActivityResult(which,result,data);
        if(which!=EXPORT||result!=RESULT_OK||data==null||data.getData()==null||exportName==null)return;
        final File f=new File(Recorder.folder(this),exportName);
        final Uri dest=data.getData();
        writing=true;render();
        new Thread(()->{
            boolean ok=false;
            try(InputStream in=new FileInputStream(f);OutputStream out=getContentResolver().openOutputStream(dest,"w")){
                if(out==null)throw new IOException();
                byte[] block=new byte[65536];int n;
                while((n=in.read(block))>0)out.write(block,0,n);
                out.flush();ok=true;
            }catch(Exception e){ok=false;}
            final String msg=ok?"已另存 WAV 文件":"另存失败，应用里的原件仍保留";
            ui.post(()->{writing=false;if(!isFinishing()&&!isDestroyed()){render();say(msg);}});
        },"export").start();
    }
    @Override protected void onSaveInstanceState(Bundle b){b.putString("export",exportName);super.onSaveInstanceState(b);}
    @Override protected void onStop(){closePreview();super.onStop();}
}
