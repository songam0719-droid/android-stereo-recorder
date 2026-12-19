package cn.shk.stereorec;

import android.app.PendingIntent;
import android.appwidget.*;
import android.content.*;
import android.os.Build;
import android.widget.RemoteViews;

/** Explicit user action on a home screen control, including on 4.4–6.0. */
public final class Widget extends AppWidgetProvider {
    static final String START="cn.shk.stereorec.v2.PRESS",STOP="cn.shk.stereorec.v2.SAVE";
    static Intent pressed(Context c,boolean active){
        return new Intent(c,Main.class).setAction(active?STOP:START)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }
    static PendingIntent open(Context c,boolean active){
        return PendingIntent.getActivity(c,active?42:41,pressed(c,active),
            PendingIntent.FLAG_UPDATE_CURRENT|(Build.VERSION.SDK_INT>=23?PendingIntent.FLAG_IMMUTABLE:0));
    }
    static void refresh(Context c){
        try{
            AppWidgetManager mgr=AppWidgetManager.getInstance(c);
            int[] ids=mgr.getAppWidgetIds(new ComponentName(c,Widget.class));
            if(ids.length>0)update(c,mgr,ids);
        }catch(RuntimeException ignored){}
    }
    private static void update(Context c,AppWidgetManager mgr,int[] ids){
        int toggle=c.getResources().getIdentifier("toggle","id",c.getPackageName());
        int layout=c.getResources().getIdentifier("control","layout",c.getPackageName());
        RemoteViews v=new RemoteViews(c.getPackageName(),layout);
        boolean active=Recorder.current!=null;
        v.setTextViewText(toggle,active?"■  停止保存":"●  开始录音");
        v.setTextColor(toggle,active?0xffffb8a7:0xffb8f2db);
        v.setOnClickPendingIntent(toggle,open(c,active));
        mgr.updateAppWidget(ids,v);
    }
    @Override public void onUpdate(Context c,AppWidgetManager m,int[] ids){update(c,m,ids);}
}
