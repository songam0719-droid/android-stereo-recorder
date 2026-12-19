package cn.shk.stereorec;

import android.app.Activity;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Build;
import android.view.*;
import android.widget.*;
import android.content.Context;
import java.util.Locale;

abstract class Controls extends Activity {
    static final int BG=0xfff3f6f3,WHITE=0xffffffff,DARK=0xff10322f,TEXT=0xff142e2a,
        MUTED=0xff506660,GREEN=0xff006452,MINT=0xffa4efce,PALE=0xffe1eee7,
        RED=0xffa93726,STOP=0xffffbeaa,SAND=0xffffeed9,AMBER=0xff854106;
    int dp(float x){return (int)(x*getResources().getDisplayMetrics().density+.5f);}
    GradientDrawable shape(int bg,int r){
        GradientDrawable d=new GradientDrawable();d.setColor(bg);d.setCornerRadius(dp(r));return d;
    }
    void round(View v,int color,int radius){
        if(v instanceof Button){
            StateListDrawable states=new StateListDrawable();
            states.addState(new int[]{android.R.attr.state_pressed},shape(color==GREEN?DARK:0xffc0dfd0,radius));
            states.addState(new int[]{},shape(color,radius));
            v.setBackground(states);
        }else v.setBackground(shape(color,radius));
    }
    LinearLayout box(boolean horizontal){
        LinearLayout pane=new LinearLayout(this);pane.setOrientation(horizontal?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        if(horizontal)pane.setGravity(Gravity.CENTER_VERTICAL);return pane;
    }
    LinearLayout card(int bg){
        LinearLayout b=box(false);b.setPadding(dp(16),dp(15),dp(16),dp(15));round(b,bg,20);return b;
    }
    void add(LinearLayout pane,View v,int top){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(top);pane.addView(v,p);
    }
    void item(LinearLayout pane,View v,int left){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1f);p.leftMargin=dp(left);pane.addView(v,p);
    }
    TextView text(String s,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(s);t.setTextColor(color);t.setTextSize(size);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLineSpacing(dp(1),1.06f);t.setIncludeFontPadding(false);return t;
    }
    TextView center(String s,int size,int color,boolean bold){
        TextView t=text(s,size,color,bold);t.setGravity(Gravity.CENTER);return t;
    }
    Button button(String s,int fg,int bg,int size){
        Button b=new Button(this);b.setText(s);b.setTextSize(size);b.setTextColor(fg);b.setAllCaps(false);
        b.setTypeface(Typeface.DEFAULT_BOLD);b.setPadding(dp(10),dp(8),dp(10),dp(8));
        b.setMinWidth(0);b.setMinimumWidth(0);b.setMinimumHeight(dp(46));b.setMinHeight(dp(46));
        b.setGravity(Gravity.CENTER);
        if(Build.VERSION.SDK_INT>=21){b.setStateListAnimator(null);b.setBackgroundTintList(null);}
        round(b,bg,13);return b;
    }
    void enabled(View v,boolean on){if(v.isEnabled()!=on){v.setEnabled(on);v.setAlpha(on?1f:.57f);}}
    void initPage(LinearLayout page){
        FrameLayout shell=new FrameLayout(this);shell.setFitsSystemWindows(true);shell.setBackgroundColor(DARK);
        if(Build.VERSION.SDK_INT>=35)Edges.pad(shell);
        ScrollView sc=new ScrollView(this);sc.setFillViewport(true);sc.setBackgroundColor(BG);sc.addView(page);
        shell.addView(sc,new FrameLayout.LayoutParams(-1,-1));setContentView(shell);
        if(Build.VERSION.SDK_INT>=35)Edges.contrast(getWindow());
        int x=dp(getResources().getConfiguration().screenWidthDp<350?14:19);
        page.setPadding(x,dp(11),x,dp(28));
    }
    private static final class Edges {
        static void contrast(Window window){
            window.setNavigationBarContrastEnforced(false);
            WindowInsetsController controller=window.getInsetsController();
            int flags=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            if(controller!=null)controller.setSystemBarsAppearance(flags,flags);
        }
        static void pad(FrameLayout view){
            view.setBackgroundColor(BG);
            view.setOnApplyWindowInsetsListener((v,insets)->{
                Insets i=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                v.setPadding(i.left,i.top,i.right,i.bottom);return WindowInsets.CONSUMED;
            });
        }
    }
    void say(String msg){Toast.makeText(this,msg,Toast.LENGTH_LONG).show();}
    static final class Meter extends View {
        int l,r;
        String left="左",right="右";
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF rect=new RectF();
        final float d;
        Meter(Context c){
            super(c);d=getResources().getDisplayMetrics().density;
            p.setTextSize(12*d);p.setTypeface(Typeface.DEFAULT_BOLD);
        }
        @Override protected void onMeasure(int w,int h){
            setMeasuredDimension(MeasureSpec.getSize(w),(int)(d*53));
        }
        void update(int a,int b,String lName,String rName){
            if(l==a&&r==b&&left.equals(lName)&&right.equals(rName))return;
            l=a;r=b;left=lName;right=rName;invalidate();
        }
        static String db(int v){return v<=0?"–":Math.round(20*Math.log10(v/32768d))+" dB";}
        void row(Canvas c,float y,String name,int v,int fill){
            p.setColor(0xffd6ebe3);p.setTextAlign(Paint.Align.LEFT);c.drawText(name,0,y+d*4,p);
            p.setTextAlign(Paint.Align.RIGHT);c.drawText(db(v),getWidth(),y+d*4,p);
            float x=left.length()>1||right.length()>1?43*d:22*d,end=getWidth()-49*d,step=(end-x)/29;
            double n=v==0?0:Math.max(0,1+20*Math.log10(v/32768d)/60);
            for(int i=0;i<29;i++){
                p.setColor(i<n*29?(i>=27?STOP:fill):0xff365955);
                rect.set(x+i*step,y-4*d,x+(i+1)*step-1.7f*d,y+4*d);
                c.drawRoundRect(rect,1.5f*d,1.5f*d,p);
            }
        }
        @Override protected void onDraw(Canvas c){
            if(right.isEmpty())row(c,getHeight()*.5f,left,l,MINT);
            else{row(c,getHeight()*.25f,left,l,MINT);row(c,getHeight()*.75f,right,r,0xff90d4ff);}
        }
    }
}
