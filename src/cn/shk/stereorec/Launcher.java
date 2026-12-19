package cn.shk.stereorec;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/** Discard all intents from external launchers. They can only open the UI. */
public final class Launcher extends Activity {
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        startActivity(new Intent(this,Main.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }
}
