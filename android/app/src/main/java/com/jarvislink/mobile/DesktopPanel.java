package com.jarvislink.mobile;

import android.app.Dialog;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONObject;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class DesktopPanel extends Dialog {
    private final Laptop laptop;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ImageView picture;
    private final TextView state, latency, previewLatency, hint, placeholder;
    private final EditText typing, command;
    private final LinearLayout root, workspace, controlBody, keyboardPane, deviceCard, tabs, bar, composer, tiles;
    private final FrameLayout preview;
    private final ScrollView controls;
    private final LinearLayout touchTile, keyboardTile;
    private boolean gesture,dragMode,dragGesture,touch,keyboard,expanded,saveData;
    private boolean busy,hasFrame,inputQueued;
    private volatile boolean active=true;
    private volatile long inputGeneration;
    private double x=.5,y=.5;
    private float startX,startY;
    private long downAt;
    private final Runnable poll=this::frame;
    private final Runnable openChat, openVoice, openSettings;

    DesktopPanel(Context c,Laptop laptop) { this(c,laptop,null,null,null); }

    DesktopPanel(Context c,Laptop laptop,Runnable chat,Runnable voice,Runnable settings) {
        super(c,AppAppearance.activityTheme(c));
        this.laptop=laptop;
        openChat=chat;openVoice=voice;openSettings=settings;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        Window w=getWindow();
        w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        root=column();
        AppAppearance.bind(root,p->root.setBackground(gradient(p.dark
            ?new int[]{0xff082333,0xff080f1a,0xff171c33}:new int[]{0xffe4f7fb,0xfff7f8ff,0xffeeebfd},0,0)));
        root.setFocusableInTouchMode(true);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets in=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.ime());
            root.setPadding(dp(12)+in.left,dp(5)+in.top,dp(12)+in.right,dp(7)+in.bottom);
            return insets;
        });

        bar=row();bar.setGravity(Gravity.CENTER_VERTICAL);
        Icon logo=new Icon("loop",31);
        bar.addView(logo,new LinearLayout.LayoutParams(dp(44),dp(44)));
        LinearLayout brand=column();
        brand.addView(label("FRIDAY",21,true));
        brand.addView(label("Your Personal AI Assistant",11,false));
        bar.addView(brand,new LinearLayout.LayoutParams(0,-2,1));
        bar.addView(iconButton("info","Session details",this::showSessionInfo),square(43,6));
        bar.addView(iconButton("gear","Settings",()->go(openSettings)),square(43,6));
        add(root,bar,-2,0);

        tabs=row();tabs.setGravity(Gravity.CENTER_VERTICAL);
        decorate(tabs,18,0xffeceffc,0xff111e2d,0xffe3e9f8,0xff213449);
        tabs.setPadding(dp(3),dp(3),dp(3),dp(3));
        addTab("chat","Chat",false,openChat);
        addTab("waves","Live Voice",false,openVoice);
        addTab("display","Live Desktop",true,null);
        add(root,tabs,dp(41),7);

        deviceCard=row();deviceCard.setGravity(Gravity.CENTER_VERTICAL);
        decorate(deviceCard,17,0xfff2f9ff,0xff111e31,0xffb6d8f3,0xff168290);
        deviceCard.setPadding(dp(10),dp(5),dp(9),dp(5));
        FrameLayout badge=new FrameLayout(c);
        AppAppearance.bind(badge,p->badge.setBackground(gradient(p.dark?new int[]{0xff103c53,0xff20284b}:new int[]{0xffd0f9f5,0xffd8e4ff},10,0)));
        FrameLayout.LayoutParams il=new FrameLayout.LayoutParams(dp(30),dp(30),Gravity.CENTER);
        badge.addView(new Icon("laptop",28),il);
        deviceCard.addView(badge,new LinearLayout.LayoutParams(dp(51),dp(42)));
        LinearLayout names=column();
        names.addView(label("Windows laptop",14,true));
        names.addView(label("Primary display",11,false));
        LinearLayout.LayoutParams fill=new LinearLayout.LayoutParams(0,-2,1);fill.setMarginStart(dp(9));deviceCard.addView(names,fill);
        LinearLayout meta=column();meta.setGravity(Gravity.END);
        state=chip("Connecting",true);
        meta.addView(state,new LinearLayout.LayoutParams(-2,-2));
        latency=label("Local network",11,false);
        meta.addView(latency,new LinearLayout.LayoutParams(-2,-2));
        deviceCard.addView(meta,new LinearLayout.LayoutParams(-2,-2));
        deviceCard.addView(iconButton("chevron","Refresh options",this::showSessionInfo),square(40,3));
        add(root,deviceCard,dp(61),10);

        workspace=row();
        LinearLayout.LayoutParams area=new LinearLayout.LayoutParams(-1,0,1);area.topMargin=dp(10);
        root.addView(workspace,area);

        preview=new FrameLayout(c);
        AppAppearance.bind(preview,p->preview.setBackground(gradient(p.dark
            ?new int[]{0xff0c3041,0xff090f21,0xff1b1a38}:new int[]{0xffcff8ff,0xffeff7ff,0xffe9dfff},19,
            p.dark?0xff198b8e:0xff8ccfff)));
        preview.setClipToOutline(true);
        picture=new ImageView(c);picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
        picture.setContentDescription("Live Windows desktop");
        FrameLayout.LayoutParams screenLp=new FrameLayout.LayoutParams(-1,-1);
        screenLp.setMargins(dp(1),dp(43),dp(1),dp(3));preview.addView(picture,screenLp);
        placeholder=label("Connecting to your display…",14,true);placeholder.setGravity(Gravity.CENTER);
        placeholder.setPadding(dp(18),dp(35),dp(18),dp(5));
        preview.addView(placeholder,new FrameLayout.LayoutParams(-1,-1));

        LinearLayout overlay=row();overlay.setGravity(Gravity.CENTER_VERTICAL);
        overlay.setPadding(dp(10),dp(3),dp(7),dp(3));
        overlay.addView(chip("Live Desktop",false));
        overlay.addView(new View(c),new LinearLayout.LayoutParams(0,1,1));
        previewLatency=chip("Waiting",false);overlay.addView(previewLatency);
        overlay.addView(iconButton("expand","Expand live desktop",this::toggleExpanded),square(42,3));
        preview.addView(overlay,new FrameLayout.LayoutParams(-1,dp(43),Gravity.TOP));

        controls=new ScrollView(c);controls.setFillViewport(false);
        controlBody=column();controls.addView(controlBody,new ScrollView.LayoutParams(-1,-2));
        tiles=row();
        touchTile=tile("touch","Touch",()->{
            touch=!touch;gesture=false;inputGeneration++;
            if(!touch){dragMode=false;keyboard=false;hideIme();}
            updateControls();
        });
        keyboardTile=tile("keyboard","Keyboard",()->{
            keyboard=!keyboard;if(keyboard&&!touch){touch=true;inputGeneration++;}
            if(!keyboard)hideIme();updateControls();
        });
        for(LinearLayout tile:new LinearLayout[]{touchTile,keyboardTile,
              tile("mic","Microphone",()->go(openVoice)),tile("stop","Stop",this::dismiss)}){
            LinearLayout.LayoutParams item=new LinearLayout.LayoutParams(0,dp(66),1);
            item.setMargins(dp(2),0,dp(2),0);tiles.addView(tile,item);
        }
        tiles.getChildAt(2).setEnabled(openVoice!=null);
        tiles.getChildAt(2).setAlpha(openVoice==null?.45f:1);
        add(controlBody,tiles,-2,9);

        hint=label("",11,false);hint.setPadding(dp(3),dp(2),dp(3),0);
        add(controlBody,hint,-2,5);
        keyboardPane=column();
        decorate(keyboardPane,14,0xfff0f6fd,0xff101e2e,0xffdce7fc,0xff243b4d);
        keyboardPane.setPadding(dp(7),dp(4),dp(7),dp(4));
        LinearLayout type=row();
        typing=entry("Type into Windows",120);
        type.addView(typing,new LinearLayout.LayoutParams(0,dp(40),1));
        type.addView(iconButton("arrow","Send text to Windows",()->{
            String t=typing.getText().toString();if(!t.isEmpty())input("text","text",t);
        }),square(43,4));
        keyboardPane.addView(type);
        HorizontalScrollView ribbon=new HorizontalScrollView(c);ribbon.setHorizontalScrollBarEnabled(false);
        LinearLayout keys=row();
        keys.addView(button("Drag",()->{dragMode=!dragMode;gesture=false;updateControls();}));
        keys.addView(button("Double-click",()->input("double",null,null)));
        String[][] shortcuts={{"Enter","enter"},{"Esc","escape"},{"Tab","tab"},{"Backspace","backspace"},
            {"Left","left"},{"Up","up"},{"Right","right"},{"Down","down"},{"Home","home"},{"End","end"},
            {"Page Up","pageup"},{"Page Down","pagedown"},{"Explorer","explorer"},{"Back","back"},{"Forward","forward"},
            {"Parent","parent"},{"Address bar","address"},{"Find","find"},{"Select all","selectall"},{"Copy","copy"},
            {"Paste","paste"},{"Switch app","switch"}};
        for(String[] key:shortcuts)keys.addView(button(key[0],()->input("key","key",key[1])));
        ribbon.addView(keys);keyboardPane.addView(ribbon);
        add(controlBody,keyboardPane,-2,6);

        composer=row();composer.setGravity(Gravity.CENTER_VERTICAL);
        AppAppearance.bind(composer,p->composer.setBackground(gradient(p.dark
            ?new int[]{0xff092b39,0xff141d31,0xff25234a}:new int[]{0xffe4fbff,0xfff5f9ff,0xffede7fd},27,
            p.dark?0xff1f8b98:0xffb8d4ff)));
        composer.setPadding(dp(10),dp(3),dp(4),dp(3));
        composer.addView(new Icon("waves",28),new LinearLayout.LayoutParams(dp(36),dp(40)));
        LinearLayout words=column();
        command=entry(openVoice==null?"Type a command…":"Say a command…",120);
        command.setImeOptions(EditorInfo.IME_ACTION_SEND|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        command.setOnEditorActionListener((v,action,e)->{if(action!=EditorInfo.IME_ACTION_SEND)return false;sendCommand();return true;});
        words.addView(command,new LinearLayout.LayoutParams(-1,dp(30)));
        TextView example=label("Try “Open Notepad” or “Show desktop”",10,false);
        example.setPadding(dp(6),0,0,dp(2));words.addView(example);
        composer.addView(words,new LinearLayout.LayoutParams(0,-2,1));
        FrameLayout composerActions=new FrameLayout(c);
        View speak=iconButton(openVoice==null?"arrow":"mic",openVoice==null?"Send command":"Open live voice",()->{
            if(command.getText().toString().trim().isEmpty()&&openVoice!=null)go(openVoice);else sendCommand();
        });
        composerActions.addView(speak,new FrameLayout.LayoutParams(dp(44),dp(44),Gravity.CENTER));
        composer.addView(composerActions,new LinearLayout.LayoutParams(dp(46),dp(46)));
        add(controlBody,composer,-2,8);

        picture.setOnTouchListener((v,e)->touchScreen(e));
        updateControls();reflow(c.getResources().getConfiguration());
        setContentView(root);root.requestFocus();ui.post(poll);
    }

    private void addTab(String glyph,String name,boolean selected,Runnable target) {
        LinearLayout tab=row();tab.setGravity(Gravity.CENTER);tab.setPadding(dp(2),0,dp(2),0);
        Icon icon=new Icon(glyph,15);
        tab.addView(icon,new LinearLayout.LayoutParams(dp(20),dp(25)));
        TextView title=label(name,11,selected);title.setSingleLine(true);tab.addView(title);
        if(selected)AppAppearance.bind(tab,p->tab.setBackground(gradient(p.dark
            ?new int[]{0xff0f575e,0xff193345,0xff2e3156}:new int[]{0xffbdf6f8,0xffdff6ff,0xffddd3fb},16,
            p.dark?0xff20a1ab:0xffa6c7fa)));
        else if(target!=null){tab.setOnClickListener(v->go(target));tab.setFocusable(true);}
        else {tab.setAlpha(.45f);tab.setEnabled(false);}
        tab.setContentDescription(name+(selected?", selected":""));
        tabs.addView(tab,new LinearLayout.LayoutParams(0,-1,1));
    }
    private LinearLayout tile(String glyph,String title,Runnable action){
        LinearLayout tile=column();tile.setGravity(Gravity.CENTER);
        Icon icon=new Icon(glyph,23);
        tile.addView(icon,new LinearLayout.LayoutParams(dp(28),dp(29)));
        tile.addView(label(title,11,true));tile.setContentDescription(title);
        tile.setOnClickListener(v->action.run());tile.setFocusable(true);
        AppAppearance.bind(tile,p->{
            boolean selected=("touch".equals(glyph)&&touch)||("keyboard".equals(glyph)&&keyboard);
            int[] colors= "stop".equals(glyph)
                ?(p.dark?new int[]{0xff302034,0xff201d30}:new int[]{0xffffedf5,0xfff3e9fb})
                : selected
                    ?(p.dark?new int[]{0xff0f5a60,0xff122c40}:new int[]{0xffc9f7f7,0xffdaf6fb})
                    :(p.dark?new int[]{0xff192638,0xff111d2e}:new int[]{0xfff6f9ff,0xffedf0fa});
            tile.setBackground(gradient(colors,15,selected?(p.dark?0xff28a8aa:0xff8edce3):
                (p.dark?0xff304153:0xffdfe6f7)));
        });
        return tile;
    }
    private void updateControls(){
        touchTile.setContentDescription(touch?"Touch enabled. Tap to turn off.":"Touch disabled. Tap to turn on.");
        keyboardTile.setContentDescription(keyboard?"Hide Windows keyboard controls":"Show Windows keyboard controls");
        keyboardPane.setVisibility(keyboard?View.VISIBLE:View.GONE);
        hint.setText(!touch?"Turn on Touch when you want to control Windows."
            : dragMode?"Drag mode • swipe to move an item. Use Keyboard → Drag to turn off."
            :"Tap to click • hold for right-click • swipe to scroll.");
        if(getWindow()!=null)AppAppearance.apply(getWindow());
    }
    private void showSessionInfo(){
        String[] options={"Live refresh","Data saver"};
        new android.app.AlertDialog.Builder(getContext(),AppAppearance.palette(getContext()).dark
            ?android.R.style.Theme_Material_Dialog_Alert:android.R.style.Theme_Material_Light_Dialog_Alert)
            .setTitle("Display refresh")
            .setSingleChoiceItems(options,saveData?1:0,(dialog,which)->{
                saveData=which==1;dialog.dismiss();ui.removeCallbacks(poll);ui.post(poll);
            }).setNegativeButton("Close",null).show();
    }
    private void toggleExpanded(){
        expanded=!expanded;gesture=false;inputGeneration++;
        if(expanded)hideIme();
        reflow(getContext().getResources().getConfiguration());
    }
    private void go(Runnable destination){dismiss();if(destination!=null)destination.run();}
    private void hideIme(){
        android.view.inputmethod.InputMethodManager service=getContext().getSystemService(android.view.inputmethod.InputMethodManager.class);
        if(service!=null)service.hideSoftInputFromWindow(root.getWindowToken(),0);
    }
    private void sendCommand(){
        String words=command.getText().toString().trim();
        if(words.isEmpty()||busy||inputQueued||!active)return;
        hideIme();inputQueued=true;ui.removeCallbacks(poll);
        worker.execute(()->{
            Laptop.Result out=null;
            if(active)try{out=laptop.command(words);}catch(Exception ignored){}
            final Laptop.Result result=out;
            ui.post(()->{
                if(!active)return;
                inputQueued=false;
                if(result!=null&&result.ok&&command.getText().toString().trim().equals(words))command.setText("");
                hint.setText(result==null?"Command not confirmed.":result.message);
                ui.postDelayed(poll,80);
            });
        });
    }
    private boolean touchScreen(MotionEvent e){
        if(!touch||!hasFrame){gesture=false;return false;}
        int action=e.getActionMasked();
        if(action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_POINTER_DOWN){gesture=false;return true;}
        if(action==MotionEvent.ACTION_DOWN){
            double[] xy=normalized(e.getX(),e.getY(),false);
            if(xy==null)return false;
            gesture=true;dragGesture=dragMode;x=xy[0];y=xy[1];
            startX=e.getX();startY=e.getY();downAt=SystemClock.uptimeMillis();return true;
        }
        if(action==MotionEvent.ACTION_UP&&gesture){
            gesture=false;
            float dy=e.getY()-startY,dx=e.getX()-startX;
            if(dragGesture&&Math.hypot(dx,dy)>=dp(10)){
                double[] to=normalized(e.getX(),e.getY(),true);
                if(to!=null)input("drag",null,null,to[0],to[1]);
            }else if(Math.abs(dy)>dp(24)&&Math.abs(dy)>Math.abs(dx))input("scroll","direction",dy<0?-1:1);
            else if(Math.abs(dy)<dp(24)&&Math.abs(dx)<dp(24))input(SystemClock.uptimeMillis()-downAt>=480?"right":"tap",null,null);
        }
        return true;
    }
    private double[] normalized(float px,float py,boolean clamp){
        android.graphics.drawable.Drawable d=picture.getDrawable();
        if(d==null||picture.getWidth()==0||picture.getHeight()==0)return null;
        double w=d.getIntrinsicWidth(),h=d.getIntrinsicHeight();
        if(w<=0||h<=0)return null;
        double scale=Math.min(picture.getWidth()/w,picture.getHeight()/h);
        double mx=(px-(picture.getWidth()-w*scale)/2)/(w*scale);
        double my=(py-(picture.getHeight()-h*scale)/2)/(h*scale);
        if(!clamp&&(mx<0||mx>1||my<0||my>1))return null;
        return new double[]{Math.max(0,Math.min(1,mx)),Math.max(0,Math.min(1,my))};
    }

    void reflow(Configuration config){
        gesture=false;inputGeneration++;
        boolean land=!expanded&&config.orientation==Configuration.ORIENTATION_LANDSCAPE&&config.screenWidthDp>=500;
        workspace.removeAllViews();workspace.setOrientation(land?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        workspace.addView(preview,land?new LinearLayout.LayoutParams(0,-1,1):new LinearLayout.LayoutParams(-1,0,1));
        if(!expanded){
            LinearLayout.LayoutParams rail=land?new LinearLayout.LayoutParams(dp(Math.min(335,config.screenWidthDp/2)),-1)
                :new LinearLayout.LayoutParams(-1,-2);
            if(land)rail.setMarginStart(dp(10));
            workspace.addView(controls,rail);
        }
        bar.setVisibility(expanded?View.GONE:View.VISIBLE);
        tabs.setVisibility(expanded?View.GONE:View.VISIBLE);
        deviceCard.setVisibility(expanded?View.GONE:View.VISIBLE);
    }
    private void frame(){
        if(!active||busy||inputQueued)return;
        busy=true;worker.execute(()->{
            Bitmap bitmap=null;
            long started=SystemClock.elapsedRealtime();
            try{bitmap=laptop.screen();}catch(Exception ignored){}
            final Bitmap b=bitmap;final long took=SystemClock.elapsedRealtime()-started;
            ui.post(()->{
                if(!active)return;
                hasFrame=b!=null;picture.setImageBitmap(b);
                state.setText(hasFrame?"• Connected":"Display unavailable");
                latency.setText(hasFrame?"Local network":"Check laptop");
                previewLatency.setText(hasFrame?took+" ms frame":"Waiting");
                placeholder.setVisibility(hasFrame?View.GONE:View.VISIBLE);
                if(!hasFrame)placeholder.setText("Screen unavailable. Unlock Windows and check desktop sharing.");
                busy=false;if(!inputQueued)ui.postDelayed(poll,hasFrame?(saveData?750:(touch?115:210)):1300);
            });
        });
    }
    private void input(String kind,String key,Object value){input(kind,key,value,-1,-1);}
    private void input(String kind,String key,Object value,double toX,double toY){
        if(!active||!hasFrame||!touch||inputQueued)return;
        JSONObject p=new JSONObject();
        try{
            p.put("kind",kind);if(key!=null)p.put(key,value);
            if(kind.equals("drag")){p.put("toX",Math.round(toX*10000));p.put("toY",Math.round(toY*10000));}
            if(!kind.equals("key")&&!kind.equals("text")){p.put("x",Math.round(x*10000));p.put("y",Math.round(y*10000));}
        }catch(Exception e){return;}
        inputQueued=true;
        final long expiry=SystemClock.uptimeMillis()+1200;
        final long generation=inputGeneration;
        ui.removeCallbacks(poll);
        worker.execute(()->{
            Laptop.Result result=null;
            if(active&&inputGeneration==generation&&SystemClock.uptimeMillis()<expiry)
                try{result=laptop.input(p);}catch(Exception ignored){}
            final Laptop.Result outcome=result;
            ui.post(()->{
                if(!active)return;
                inputQueued=false;
                if(outcome!=null&&outcome.ok){
                    if(kind.equals("text")&&typing.getText().toString().equals(value))typing.setText("");
                }else hint.setText("Input not confirmed. Check the laptop before retrying.");
                ui.removeCallbacks(poll);ui.postDelayed(poll,outcome!=null&&outcome.ok?80:900);
            });
        });
    }
    @Override public void dismiss(){
        active=false;inputGeneration++;ui.removeCallbacksAndMessages(null);worker.shutdownNow();picture.setImageDrawable(null);
        super.dismiss();
    }
    private int dp(int i){return Math.round(i*getContext().getResources().getDisplayMetrics().density);}
    private LinearLayout row(){return new LinearLayout(getContext());}
    private LinearLayout column(){LinearLayout l=row();l.setOrientation(LinearLayout.VERTICAL);return l;}
    private void add(LinearLayout parent,View child,int h,int top){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,h);lp.topMargin=dp(top);parent.addView(child,lp);}
    private LinearLayout.LayoutParams square(int side,int margin){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(side),dp(side));lp.setMarginStart(dp(margin));return lp;}
    private TextView label(String s,int size,boolean bold){
        TextView t=new TextView(getContext());t.setText(s);t.setTextSize(size);t.setIncludeFontPadding(false);
        if(bold)t.setTypeface(null,Typeface.BOLD);
        AppAppearance.bind(t,p->t.setTextColor(bold?p.ink():p.soft()));return t;
    }
    private TextView chip(String s,boolean green){
        TextView t=label(s,11,true);t.setPadding(dp(8),dp(4),dp(8),dp(4));t.setSingleLine(true);
        AppAppearance.bind(t,p->{t.setTextColor(green?(p.dark?0xff79f5d4:0xff007e65):p.ink());
             t.setBackground(gradient(new int[]{green?(p.dark?0xff15433d:0xffd7f6ed):(p.dark?0xff1a3446:0xffe9f6ff),
                 green?(p.dark?0xff15433d:0xffd7f6ed):(p.dark?0xff1c2c46:0xffedf2ff)},20,0));});
        return t;
    }
    private EditText entry(String caption,int max){
        EditText e=new EditText(getContext());e.setSingleLine(true);e.setSaveEnabled(false);
        e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        e.setHint(caption);e.setTextSize(13);e.setPadding(dp(6),0,dp(4),0);
        e.setBackgroundColor(Color.TRANSPARENT);e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});
        e.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        AppAppearance.bind(e,p->{e.setTextColor(p.ink());e.setHintTextColor(p.soft());});return e;
    }
    private Button button(String caption,Runnable action){
        Button b=new Button(getContext());b.setAllCaps(false);b.setText(caption);b.setTextSize(12);
        b.setMinWidth(dp(44));b.setMinimumWidth(dp(44));b.setOnClickListener(v->action.run());
        AppAppearance.bind(b,p->b.setTextColor(p.ink()));return b;
    }
    private Icon iconButton(String glyph,String name,Runnable action){
        Icon v=new Icon(glyph,20);v.setFocusable(true);v.setContentDescription(name);v.setOnClickListener(a->action.run());
        decorate(v,22,0xfff4f7ff,0xff1a2a3b,0xffe5e9f9,0xff2c3f54);
        return v;
    }
    private void decorate(View v,int radius,int light,int dark,int lightEdge,int darkEdge){
        AppAppearance.bind(v,p->v.setBackground(gradient(new int[]{p.dark?dark:light,p.dark?dark:light},radius,p.dark?darkEdge:lightEdge)));
    }
    private GradientDrawable gradient(int[] colors,int radius,int edge){
        GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TL_BR,colors);
        d.setCornerRadius(dp(radius));if(edge!=0)d.setStroke(dp(1),edge);
        return d;
    }

    private final class Icon extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String glyph;private final int size;private int color;
        Icon(String id,int dpSize){
            super(DesktopPanel.this.getContext());glyph=id;size=dpSize;
            AppAppearance.bind(this,p->{
                color="stop".equals(glyph)?(p.dark?0xffff668f:0xffb10c55):
                    ("loop".equals(glyph)||"waves".equals(glyph)||"laptop".equals(glyph)||"touch".equals(glyph))
                        ?(p.dark?0xff57f4e4:0xff008c9b):p.ink();
                invalidate();
            });
        }
        @Override protected void onDraw(Canvas canvas){
            super.onDraw(canvas);canvas.save();
            float side=Math.min(dp(size),Math.min(getWidth(),getHeight()));
            canvas.translate((getWidth()-side)/2,(getHeight()-side)/2);canvas.scale(side/24f,side/24f);
            paint.setColor(color);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.6f);
            paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);
            switch(glyph){
                case "loop":
                    paint.setStrokeWidth(2.8f);
                    Path loop=new Path();loop.moveTo(12,12);loop.cubicTo(7,4,1,6,1,12);loop.cubicTo(1,18,7,20,12,12);
                    loop.cubicTo(17,4,23,6,23,12);loop.cubicTo(23,18,17,20,12,12);canvas.drawPath(loop,paint);break;
                case "waves":
                    for(int i=0;i<7;i++){int h=new int[]{3,7,12,18,11,7,3}[i];canvas.drawLine(2+i*3.3f,12-h*.5f,2+i*3.3f,12+h*.5f,paint);}break;
                case "chat":
                    canvas.drawRoundRect(3,4,21,17,3,3,paint);line(canvas,8,17,6,21,11,17);break;
                case "display":case "laptop":
                    canvas.drawRoundRect(3,3,21,17,2,2,paint);line(canvas,12,17,12,21,7,21,17,21);
                    if("laptop".equals(glyph)){paint.setStyle(Paint.Style.FILL);paint.setColor(0x444c69f0);canvas.drawRoundRect(4,4,20,16,1,1,paint);}
                    break;
                case "keyboard":
                    canvas.drawRoundRect(2,5,22,19,3,3,paint);
                    for(int y=9;y<=12;y+=3)for(int x=6;x<=18;x+=4)canvas.drawPoint(x,y,paint);
                    canvas.drawLine(8,16,16,16,paint);break;
                case "touch":
                    line(canvas,9,13,9,5,12,4,13,5,13,12,16,11,19,13,19,18,17,22,10,22,5,16,5,14,7,13,9,15);break;
                case "mic":
                    canvas.drawRoundRect(9,2,15,15,3,3,paint);canvas.drawArc(5,7,19,19,10,160,false,paint);
                    line(canvas,12,19,12,23,8,23,16,23);break;
                case "stop":canvas.drawRoundRect(5,5,19,19,2,2,paint);break;
                case "expand":line(canvas,3,8,3,3,8,3);line(canvas,16,3,21,3,21,8);
                    line(canvas,21,16,21,21,16,21);line(canvas,8,21,3,21,3,16);break;
                case "arrow":line(canvas,12,21,12,3);line(canvas,6,9,12,3,18,9);break;
                case "chevron":line(canvas,7,10,12,15,17,10);break;
                case "info":canvas.drawCircle(12,12,9,paint);canvas.drawPoint(12,7,paint);line(canvas,12,11,12,17);break;
                case "gear":canvas.drawCircle(12,12,7,paint);canvas.drawCircle(12,12,2.6f,paint);
                    for(int i=0;i<8;i++){double a=i*Math.PI/4;canvas.drawLine(12+7*(float)Math.cos(a),12+7*(float)Math.sin(a),12+10*(float)Math.cos(a),12+10*(float)Math.sin(a),paint);}break;
            }
            canvas.restore();
        }
        private void line(Canvas c,float... positions){
            Path path=new Path();path.moveTo(positions[0],positions[1]);
            for(int i=2;i<positions.length;i+=2)path.lineTo(positions[i],positions[i+1]);c.drawPath(path,paint);
        }
    }
}
