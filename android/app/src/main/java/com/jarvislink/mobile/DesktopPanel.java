package com.jarvislink.mobile;

import android.app.Dialog;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONObject;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class DesktopPanel extends Dialog {
    private final Laptop laptop;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ImageView picture;
    private final TextView status;
    private final CheckBox control;
    private final EditText typing;
    private final LinearLayout tools;
    private final LinearLayout workspace;
    private final ScrollView controls;
    private boolean gesture,dragMode,dragGesture;
    private volatile boolean active=true;
    private boolean busy,hasFrame;
    private volatile long inputGeneration;
    private double x=0.5,y=0.5;
    private float startX,startY;
    private long downAt;
    private final Runnable poll=this::frame;
    DesktopPanel(Context c,Laptop laptop) {
        super(c,AppAppearance.activityTheme(c));
        this.laptop=laptop;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout root=new LinearLayout(c);root.setOrientation(LinearLayout.VERTICAL);
        AppAppearance.bind(root,p->root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,p.dark?new int[]{0xff261a52,0xff0b1224,0xff073a45}:p.map(0xffedf2ff,0xfffbfbff,0xffe1f8f4))));
        root.setPadding(dp(14),dp(10),dp(14),dp(10));
        root.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets i=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.ime());
            v.setPadding(dp(14)+i.left,dp(10)+i.top,dp(14)+i.right,dp(10)+i.bottom);
            return insets;
        });
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        root.setFocusableInTouchMode(true);
        setContentView(root);
        root.requestFocus();
        LinearLayout bar=new LinearLayout(c);bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=text("Live desktop",23); title.setTypeface(null,android.graphics.Typeface.BOLD);
        bar.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        bar.addView(button("Close",this::dismiss));root.addView(bar);
        status=text("Connecting to primary screen…",14);root.addView(status);
        workspace=new LinearLayout(c);
        root.addView(workspace,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout controlsBody=new LinearLayout(c);
        controlsBody.setOrientation(LinearLayout.VERTICAL);
        controls=new ScrollView(c);
        controls.addView(controlsBody,new ScrollView.LayoutParams(-1,-2));
        picture=new ImageView(c);picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
        picture.setBackgroundColor(0xff080c19);picture.setContentDescription("Laptop primary screen");
        control=new CheckBox(c);AppAppearance.bind(control,p->{control.setTextColor(p.ink());control.setButtonTintList(android.content.res.ColorStateList.valueOf(p.map(0xff086e68)));});control.setText("Enable touch and typing");controlsBody.addView(control);
        tools=new LinearLayout(c);tools.setOrientation(LinearLayout.VERTICAL);tools.setVisibility(View.GONE);controlsBody.addView(tools);
        TextView hint=text("Tap to click, hold for right-click, swipe to scroll.",12);tools.addView(hint);
        Button drag=new Button(c);drag.setText("Drag mode: off");drag.setAllCaps(false);
        drag.setOnClickListener(v->{
            gesture=false;dragMode=!dragMode;
            drag.setText(dragMode?"Drag mode: on":"Drag mode: off");
            hint.setText(dragMode?"Swipe from an item to move it. Tap and hold still right-clicks.":"Tap to click, hold for right-click, swipe to scroll.");
        });
        tools.addView(drag);
        LinearLayout type=new LinearLayout(c);
        typing=new EditText(c);AppAppearance.bind(typing,p->{typing.setTextColor(p.ink());typing.setHintTextColor(p.soft());typing.setBackgroundTintList(android.content.res.ColorStateList.valueOf(p.map(0xff086e68)));});
        typing.setHint("Type into focused Windows app");typing.setSingleLine(true);typing.setSaveEnabled(false);
        typing.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        typing.setFilters(new InputFilter[]{new InputFilter.LengthFilter(120)});
        type.addView(typing,new LinearLayout.LayoutParams(0,-2,1));
        type.addView(button("Send",()->{String t=typing.getText().toString();if(!t.isEmpty()) input("text","text",t);}));
        tools.addView(type);
        HorizontalScrollView ribbon=new HorizontalScrollView(c);LinearLayout keys=new LinearLayout(c);
        keys.addView(button("Double-click",()->input("double",null,null)));
        String[][] shortcuts={{"Enter","enter"},{"Esc","escape"},{"Tab","tab"},{"Backspace","backspace"},
            {"Left","left"},{"Up","up"},{"Right","right"},{"Down","down"},{"Home","home"},{"End","end"},
            {"Page Up","pageup"},{"Page Down","pagedown"},{"Explorer","explorer"},{"Back","back"},{"Forward","forward"},
            {"Parent","parent"},{"Address bar","address"},{"Find","find"},{"Select all","selectall"},{"Copy","copy"},
            {"Paste","paste"},{"Switch app","switch"}};
        for(String[] key:shortcuts)keys.addView(button(key[0],()->input("key","key",key[1])));
        ribbon.addView(keys);tools.addView(ribbon);
        control.setOnCheckedChangeListener((v,checked)->{inputGeneration++;tools.setVisibility(checked?View.VISIBLE:View.GONE);});
        picture.setOnTouchListener((v,e)->{
            if(!control.isChecked()||!hasFrame) { gesture=false; return false; }
            if(e.getActionMasked()==MotionEvent.ACTION_CANCEL||e.getActionMasked()==MotionEvent.ACTION_POINTER_DOWN) { gesture=false; return true; }
            if(e.getActionMasked()==MotionEvent.ACTION_DOWN) {
                android.graphics.drawable.Drawable d=picture.getDrawable();
                if(d==null)return false;
                double w=d.getIntrinsicWidth(),h=d.getIntrinsicHeight();
                double scale=Math.min(picture.getWidth()/w,picture.getHeight()/h);
                double left=(picture.getWidth()-w*scale)/2,top=(picture.getHeight()-h*scale)/2;
                double mx=(e.getX()-left)/(w*scale),my=(e.getY()-top)/(h*scale);
                if(mx<0||mx>1||my<0||my>1)return false;
                gesture=true;dragGesture=dragMode;x=mx;y=my;startX=e.getX();startY=e.getY();downAt=android.os.SystemClock.uptimeMillis();return true;
            }
            if(e.getActionMasked()==MotionEvent.ACTION_UP&&gesture) {
                gesture=false;
                float dy=e.getY()-startY,dx=e.getX()-startX;
                if(dragGesture&&Math.hypot(dx,dy)>=dp(10)){
                    android.graphics.drawable.Drawable d=picture.getDrawable();
                    if(d!=null){
                        double w=d.getIntrinsicWidth(),h=d.getIntrinsicHeight();
                        double scale=Math.min(picture.getWidth()/w,picture.getHeight()/h);
                        double left=(picture.getWidth()-w*scale)/2,top=(picture.getHeight()-h*scale)/2;
                        double mx=Math.max(0,Math.min(1,(e.getX()-left)/(w*scale)));
                        double my=Math.max(0,Math.min(1,(e.getY()-top)/(h*scale)));
                        input("drag",null,null,mx,my);
                    }
                }
                else if(Math.abs(dy)>dp(24)&&Math.abs(dy)>Math.abs(dx)) input("scroll","direction",dy<0?-1:1);
                else if(Math.abs(dy)<dp(24)&&Math.abs(dx)<dp(24)) input(android.os.SystemClock.uptimeMillis()-downAt>=480?"right":"tap",null,null);
            }
            return true;
        });
        reflow(c.getResources().getConfiguration());
        ui.post(poll);
    }

    void reflow(Configuration config) {
        gesture=false;
        inputGeneration++;
        boolean landscape=config.orientation==Configuration.ORIENTATION_LANDSCAPE && config.screenWidthDp>=500;
        workspace.removeAllViews();
        workspace.setOrientation(landscape?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        workspace.addView(picture,landscape?new LinearLayout.LayoutParams(0,-1,1):new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout.LayoutParams rail=landscape
            ? new LinearLayout.LayoutParams(dp(Math.min(310,config.screenWidthDp/3)),-1)
            : new LinearLayout.LayoutParams(-1,-2);
        if(landscape) rail.setMarginStart(dp(12));
        workspace.addView(controls,rail);
    }

    private void frame() {
        if(!active||busy||inputQueued)return;
        busy=true;
        worker.execute(()->{
            Bitmap bitmap=null;
            try {bitmap=laptop.screen();} catch(Exception ignored){}
            final Bitmap b=bitmap;
            ui.post(()->{
                if(!active)return;
                hasFrame=b!=null;
                picture.setImageBitmap(b);
                status.setText(hasFrame ? "PRIMARY SCREEN   /   LOCAL WI-FI" : "Screen unavailable. Unlock Windows and check that desktop sharing is on in Jarvis Link.");
                busy=false; if(!inputQueued)ui.postDelayed(poll,hasFrame?(control.isChecked()?115:210):1300);
            });
        });
    }
    private void input(String kind,String key,Object value) {input(kind,key,value,-1,-1);}
    private void input(String kind,String key,Object value,double toX,double toY) {
        if(!active||!hasFrame||!control.isChecked())return;
        // Queue at most one user action, never repeat failed actions.
        if(inputQueued)return;
        JSONObject p=new JSONObject();
        try {
            p.put("kind",kind);
            if(key!=null)p.put(key,value);
            if(kind.equals("drag")){p.put("toX",Math.round(toX*10000));p.put("toY",Math.round(toY*10000));}
            if(!kind.equals("key")&&!kind.equals("text")) {p.put("x",Math.round(x*10000));p.put("y",Math.round(y*10000));}
        } catch(Exception ignored){return;}
        inputQueued=true;
        final long expiry=android.os.SystemClock.uptimeMillis()+1200;
        final long generation=inputGeneration;
        ui.removeCallbacks(poll);
        worker.execute(()->{
            Laptop.Result result=null;
            if(active&&inputGeneration==generation&&android.os.SystemClock.uptimeMillis()<expiry)
                try {result=laptop.input(p);} catch(Exception ignored){}
            final Laptop.Result outcome=result;
            ui.post(()->{
                if(!active)return;
                inputQueued=false;
                if(outcome!=null&&outcome.ok) { if(kind.equals("text")&&typing.getText().toString().equals(value))typing.setText(""); }
                else status.setText("Input not confirmed. Check the laptop before retrying.");
                ui.removeCallbacks(poll);
                ui.postDelayed(poll,outcome!=null&&outcome.ok?100:900);
            });
        });
    }
    private boolean inputQueued;
    @Override public void dismiss(){
        active=false; inputGeneration++;ui.removeCallbacksAndMessages(null);worker.shutdownNow();picture.setImageDrawable(null);
        super.dismiss();
    }
    private int dp(int i){return Math.round(i*getContext().getResources().getDisplayMetrics().density);}
    private TextView text(String s,int size){TextView t=new TextView(getContext());t.setText(s);t.setTextSize(size);AppAppearance.bind(t,p->t.setTextColor(p.ink()));t.setPadding(0,dp(4),0,dp(6));return t;}
    private Button button(String name,Runnable action){Button b=new Button(getContext());b.setAllCaps(false);b.setText(name);b.setOnClickListener(v->action.run());return b;}
}
