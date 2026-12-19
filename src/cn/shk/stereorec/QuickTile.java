package cn.shk.stereorec;

import android.os.Build;
import android.service.quicksettings.*;

/** Android 7+ optional quick setting. Prompts appear in the visible activity. */
public final class QuickTile extends TileService {
    @Override public void onStartListening(){
        super.onStartListening();
        Tile t=getQsTile();
        if(t!=null){
            boolean active=Recorder.current!=null;
            t.setState(active?Tile.STATE_ACTIVE:Tile.STATE_INACTIVE);
            t.setLabel(active?"停止并保存":"双声道录音");t.updateTile();
        }
    }
    @Override public void onClick(){
        super.onClick();
        Recorder r=Recorder.current;
        if(r!=null){r.end("");return;}
        if(isLocked())unlockAndRun(this::start);else start();
    }
    private void start(){
        if(Build.VERSION.SDK_INT>=34)startActivityAndCollapse(Widget.open(this,false));
        else startActivityAndCollapse(Widget.pressed(this,false));
    }
}
