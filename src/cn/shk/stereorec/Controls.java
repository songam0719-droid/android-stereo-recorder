package cn.shk.stereorec;

import android.app.Activity;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.*;
import android.widget.*;
import android.content.Context;
import java.util.Locale;

abstract class Controls extends Activity {
    static final int BG=0xfff2f5f4,WHITE=0xffffffff,DARK=0xff0c332f,TEXT=0xff102d29,
        MUTED=0xff4c6863,GREEN=0xff006658,MINT=0xffc4f4de,PALE=0xffe5f1ed,
        RED=0xffb33528,SAND=0xffffefdf,AMBER=0xff834517;
    int dp(float x){return (int)(x*getResources().getDisplayMetrics().density+.5f);}
    void round(View v,int color,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));v.setBackground(d);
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
    Button button(String s,int fg,int bg,int size){
        Button b=new Button(this);b.setText(s);b.setTextSize(size);b.setTextColor(fg);b.setAllCaps(false);
        b.setTypeface(Typeface.DEFAULT_BOLD);b.setPadding(dp(5),dp(8),dp(5),dp(8));b.setMinWidth(0);
        b.setMinimumWidth(0);b.setMinimumHeight(dp(46));b.setMinHeight(dp(46));b.setGravity(Gravity.CENTER);
        b.setStateListAnimator(null);b.setBackgroundTintList(null);round(b,bg,13);return b;
    }
    void initPage(LinearLayout page){
        FrameLayout shell=new FrameLayout(this);shell.setFitsSystemWindows(true);shell.setBackgroundColor(DARK);
        if(Build.VERSION.SDK_INT>=35)shell.setOnApplyWindowInsetsListener((v,insets)->{
            Insets i=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(i.left,i.top,i.right,i.bottom);return WindowInsets.CONSUMED;
        });
        ScrollView sc=new ScrollView(this);sc.setFillViewport(true);sc.setBackgroundColor(BG);sc.addView(page);
        shell.addView(sc,new FrameLayout.LayoutParams(-1,-1));setContentView(shell);
        page.setPadding(dp(18),dp(20),dp(18),dp(26));
    }
    void say(String msg){Toast.makeText(this,msg,Toast.LENGTH_LONG).show();}
    static final class Meter extends View {
        int l,r;
        String left="L",right="R";
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        final float d;
        Meter(Context c){super(c);d=getResources().getDisplayMetrics().density;setMinimumHeight((int)(d*58));}
        void update(int a,int b,boolean split){
            l=a;r=b;left=split?"麦克风":"L";right=split?"播放":"R";
            setContentDescription(left+" "+db(l)+"   "+right+" "+db(r));invalidate();
        }
        static String db(int v){
            return v<=0?"−∞ dB":String.format(Locale.US,"%.0f dB",20*Math.log10(v/32768d));
        }
        void row(Canvas c, float y,String name,int v,int fill){
            p.setTextSize(12*d);p.setColor(WHITE);p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextAlign(Paint.Align.LEFT);c.drawText(name,0,y+d*4,p);
            p.setTextAlign(Paint.Align.RIGHT);c.drawText(db(v),getWidth(),y+d*4,p);
            float x=44*d,end=getWidth()-51*d,step=(end-x)/26;
            double n=v==0?0:Math.max(0,1+20*Math.log10(v/32768d)/60);
            for(int i=0;i<26;i++){
                p.setColor(i<n*26?(i>=24?0xffffa784:fill):0xff335550);
                c.drawRoundRect(x+i*step,y-5*d,x+(i+1)*step-d,y+5*d,1.5f*d,1.5f*d,p);
            }
        }
        @Override protected void onDraw(Canvas c){row(c,getHeight()*.25f,left,l,0xff93e8bc);row(c,getHeight()*.75f,right,r,0xff8bcff2);}
    }
}
