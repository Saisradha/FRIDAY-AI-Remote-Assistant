package com.jarvislink.mobile;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.text.Editable;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.util.Date;

/** Native chat and live-voice surfaces. Only the controller owns connections, capture and commands. */
final class ChatSurface {
    private static final int INK=0xff142440, SOFT=0xff5e6d86, MINT=0xff096d69;
    private static final int WHITE=0xfff8fbff, BORDER=0xffdce9f4;
    final LinearLayout root,messages;
    final ScrollView scroll;
    final EditText composer;
    final Button call,mic,send,setup;
    private final Activity owner;
    private final LinearLayout chat, voice;
    private final TextView voiceTitle, voiceDetail, taskTitle, taskDetail;
    private final TextView chatConnection, voiceConnection;
    private final Button chatTab, voiceTab, attach, notifications;
    private final IconButton primaryVoice, pause, end;
    private final Art waveform;
    private boolean voiceMode,connected;


    ChatSurface(Activity owner) {
        this.owner=owner;
        FrameLayout backdrop=new FrameLayout(owner);
        root=column();
        root.setFocusableInTouchMode(true);
        root.setOnApplyWindowInsetsListener((view,insets)->{
            Insets edge=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.ime());
            view.setPadding(edge.left,edge.top,edge.right,edge.bottom);
            return insets;
        });
        root.addView(backdrop,new LinearLayout.LayoutParams(-1,0,1));
        backdrop.addView(new Art("background"),new FrameLayout.LayoutParams(-1,-1));
        LinearLayout page=column();
        backdrop.addView(page,new FrameLayout.LayoutParams(-1,-1));

        LinearLayout header=row();
        header.setPadding(dp(16),0,dp(14),0);
        android.widget.ImageView brandIcon=new android.widget.ImageView(owner);
        brandIcon.setImageResource(owner.getApplicationInfo().icon);
        brandIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(brandIcon,new LinearLayout.LayoutParams(dp(44),dp(40)));
        LinearLayout wordmark=column();
        wordmark.setPadding(dp(8),0,0,0);
        wordmark.addView(label("FRIDAY",22,true),new LinearLayout.LayoutParams(-1,-2));
        wordmark.addView(label("Your personal remote assistant",11,false),new LinearLayout.LayoutParams(-1,-2));
        header.addView(wordmark,new LinearLayout.LayoutParams(0,-2,1));
        notifications=icon("bell",false,"Connection status");
        setup=icon("settings",false,"Device and appearance settings");
        header.addView(notifications,size(44,44,0));
        header.addView(setup,size(44,44,4));
        page.addView(header,new LinearLayout.LayoutParams(-1,dp(62)));

        LinearLayout navigation=row();
        navigation.setPadding(dp(3),dp(3),dp(3),dp(3));
        AppAppearance.bind(navigation,p->navigation.setBackground(glass(p,false,24)));
        chatTab=tab("Chat",()->showVoice(false));
        voiceTab=tab("Live Voice",()->showVoice(true));
        Button desktop=tab("Live Desktop",()->openDesktop());
        for(Button b:new Button[]{chatTab, voiceTab, desktop}) navigation.addView(b,new LinearLayout.LayoutParams(0,dp(42),1));
        page.addView(navigation,space(13,3,13,10));

        chat=column();
        DeviceRow chatDevice=deviceCard();
        chatConnection=chatDevice.status;
        chat.addView(chatDevice.card,space(13,0,13,4));

        scroll=new ScrollView(owner);scroll.setFillViewport(true);scroll.setVerticalScrollBarEnabled(false);scroll.setClipToPadding(false);
        messages=column();messages.setPadding(dp(13),0,dp(13),dp(12));
        LinearLayout greeting=column();greeting.setGravity(Gravity.CENTER_HORIZONTAL);greeting.setPadding(0,dp(5),0,dp(8));
        greeting.addView(new Art("orb"),new LinearLayout.LayoutParams(dp(150),dp(126)));
        TextView title=label("Hello!",25,true);title.setGravity(Gravity.CENTER);
        greeting.addView(title,new LinearLayout.LayoutParams(-1,-2));
        TextView sub=label("How can I help you today?",16,false);sub.setGravity(Gravity.CENTER);
        greeting.addView(sub,space(0,2,0,1));
        messages.addView(greeting,new LinearLayout.LayoutParams(-1,-2));
        scroll.addView(messages,new ScrollView.LayoutParams(-1,-2));
        chat.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));

        LinearLayout entry=row();
        entry.setPadding(dp(4),dp(3),dp(4),dp(3));
        AppAppearance.bind(entry,p->entry.setBackground(glass(p,false,30)));
        attach=icon("attach",false,"Open file sharing");
        attach.setOnClickListener(v->openFiles());
        entry.addView(attach,size(46,46,0));
        composer=new EditText(owner);
        composer.setHint("Message FRIDAY…"); composer.setTextSize(15);composer.setSingleLine(true);
        composer.setSaveEnabled(false);composer.setBackgroundColor(Color.TRANSPARENT);
        composer.setPadding(dp(3),0,dp(4),0);composer.setMinHeight(dp(48));
        composer.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        composer.setFilters(new InputFilter[]{new InputFilter.LengthFilter(280)});
        composer.setImeOptions(EditorInfo.IME_ACTION_SEND | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        AppAppearance.bind(composer,p->{composer.setTextColor(p.ink());composer.setHintTextColor(p.soft());});
        entry.addView(composer,new LinearLayout.LayoutParams(0,dp(48),1));
        send=icon("send",true,"Send message");entry.addView(send,size(46,46,2));
        call=icon("mic",true,"Start live voice");entry.addView(call,size(46,46,2));
        composer.addTextChangedListener(new TextWatcher(){
            @Override public void beforeTextChanged(CharSequence s,int st,int n,int a){}
            @Override public void onTextChanged(CharSequence s,int st,int before,int c){ showComposerAction(); }
            @Override public void afterTextChanged(Editable s){}
        });
        chat.addView(entry,space(13,4,13,9));
        page.addView(chat,new LinearLayout.LayoutParams(-1,0,1));

        voice=column();
        ScrollView voiceScroll=new ScrollView(owner);voiceScroll.setFillViewport(false);voiceScroll.setVerticalScrollBarEnabled(false);
        LinearLayout voiceContent=column();
        voiceContent.setGravity(Gravity.CENTER_HORIZONTAL);
        Art large=new Art("voiceOrb");
        int artHeight=Math.max(152,Math.min(219,owner.getResources().getConfiguration().screenHeightDp/3));
        voiceContent.addView(large,new LinearLayout.LayoutParams(-1,dp(artHeight)));
        voiceTitle=label("Live Voice",29,true);voiceTitle.setGravity(Gravity.CENTER);
        voiceTitle.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        voiceContent.addView(voiceTitle,space(12,1,12,0));
        voiceDetail=label("",16,false);voiceDetail.setGravity(Gravity.CENTER);
        voiceContent.addView(voiceDetail,space(15,3,15,0));
        waveform=new Art("wave");
        voiceContent.addView(waveform,new LinearLayout.LayoutParams(dp(240),dp(46)));

        LinearLayout task=row();task.setPadding(dp(13),dp(10),dp(12),dp(10));
        AppAppearance.bind(task,p->task.setBackground(glass(p,false,21)));
        task.addView(new Art("task"),size(49,49,0));
        LinearLayout job=column();job.setPadding(dp(11),0,dp(4),0);
        taskTitle=label("",15,true);taskDetail=label("",12,false);
        job.addView(taskTitle,new LinearLayout.LayoutParams(-1,-2));job.addView(taskDetail,space(0,2,0,0));
        task.addView(job,new LinearLayout.LayoutParams(0,-2,1));
        Button viewTask=icon("next",false,"View task in chat");
        viewTask.setOnClickListener(v->showVoice(false));task.addView(viewTask,size(44,44,0));
        voiceContent.addView(task,space(13,1,13,9));
        DeviceRow voiceDevice=deviceCard(); voiceConnection=voiceDevice.status;
        voiceContent.addView(voiceDevice.card,space(13,0,13,7));
        voiceScroll.addView(voiceContent,new ScrollView.LayoutParams(-1,-2));
        voice.addView(voiceScroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout controls=row();controls.setGravity(Gravity.CENTER);
        pause=icon("pause",false,"Mute microphone");
        mic=pause;
        primaryVoice=icon("mic",true,"Start voice call");
        end=icon("end",false,"End voice call");
        controls.addView(pause,size(54,54,0));
        controls.addView(primaryVoice,size(78,78,22));
        controls.addView(end,size(54,54,22));
        voice.addView(controls,space(8,1,8,10));
        page.addView(voice,new LinearLayout.LayoutParams(-1,0,1));

        notifications.setOnClickListener(v->Toast.makeText(owner,connected?"Windows laptop paired":"No laptop paired",Toast.LENGTH_SHORT).show());
        AppAppearance.bind(page,p->paintTabs());
        updateStatus(false,false,false,false,false,false);
        showVoice(false);showComposerAction();
    }

    void setVoiceActions(Runnable startOrResume,Runnable hangUp) {
        primaryVoice.setOnClickListener(v->startOrResume.run());
        end.setOnClickListener(v->hangUp.run());
    }

    void showVoice(boolean show) {
        voiceMode=show;chat.setVisibility(show?View.GONE:View.VISIBLE);voice.setVisibility(show?View.VISIBLE:View.GONE);
        if(show&&composer.hasFocus()){
            android.view.inputmethod.InputMethodManager imm=owner.getSystemService(android.view.inputmethod.InputMethodManager.class);
            if(imm!=null)imm.hideSoftInputFromWindow(composer.getWindowToken(),0);
            composer.clearFocus();
        }
        paintTabs();
    }

    void updateStatus(boolean paired,boolean active,boolean muted,boolean working,boolean speaking,boolean listening) {
        connected=paired;
        for(TextView state:new TextView[]{chatConnection,voiceConnection}){
            state.setText(paired?"●  Paired":"○  Not paired");applyConnectionColor(state);
        }
        voiceTitle.setText(!active?"Live Voice":muted?"Microphone paused":working?"Working…":speaking?"FRIDAY is speaking":listening?"Listening…":"Starting microphone…");
        voiceDetail.setText(!active?"Tap the microphone to start.":muted?"Tap the microphone to resume.":working?"Waiting for the laptop to respond.":speaking?"You can mute or end the call.":listening?"Go ahead, I’m here.":"Get ready to speak.");
        taskTitle.setText(working?"Executing task…":"No task running");
        taskDetail.setText(working?"Waiting for Windows confirmation":"Request details appear in chat.");
        waveform.running=active&&!muted&&(listening||speaking); waveform.invalidate();
        pause.setIcon(muted?"play":"pause",false);pause.setEnabled(active);pause.setAlpha(active?1f:.45f);
        pause.setContentDescription(muted?"Resume microphone":"Mute microphone");
        primaryVoice.setIcon(active&&muted?"muted":"mic",true);
        primaryVoice.setContentDescription(active?(muted?"Resume microphone":"Mute microphone"):"Start voice call");
        primaryVoice.setEnabled(active||!working);
        end.setEnabled(active);end.setAlpha(active?1f:.45f);
        composer.setEnabled(!working);send.setEnabled(!working);call.setEnabled(active||!working);
        showComposerAction();
    }

    void bubble(boolean user,String words) {
        if(words==null||words.trim().isEmpty())return;
        LinearLayout line=row();line.setGravity(user?Gravity.END|Gravity.BOTTOM:Gravity.START|Gravity.BOTTOM);
        if(!user) {
            Art avatar=new Art("avatar");
            LinearLayout.LayoutParams avatarSlot=size(31,31,0);avatarSlot.setMarginEnd(dp(7));avatarSlot.bottomMargin=dp(2);
            line.addView(avatar,avatarSlot);
        }
        LinearLayout box=column(); box.setPadding(dp(12),dp(8),dp(12),dp(7));
        AppAppearance.bind(box,p->box.setBackground(glass(p,user,19)));
        TextView content=label(words,14,false);AppAppearance.bind(content,p->content.setTextColor(p.ink()));
        content.setLineSpacing(dp(1),1.07f);
        content.setMaxWidth(Math.max(dp(156),Math.min(dp(600),getWidth()-(user?dp(90):dp(101)))));
        box.addView(content,new LinearLayout.LayoutParams(-2,-2));
        TextView stamp=label(DateFormat.getTimeFormat(owner).format(new Date()),11,false);
        stamp.setGravity(user?Gravity.END:Gravity.START);
        box.addView(stamp,space(0,4,0,0));
        line.addView(box,new LinearLayout.LayoutParams(-2,-2));
        messages.addView(line,space(0,9,0,0));
        while(messages.getChildCount()>29)messages.removeViewAt(1);
        if(!voiceMode)scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));
    }

    private void showComposerAction(){
        boolean typing=composer.getText().length()>0;send.setVisibility(typing?View.VISIBLE:View.GONE);call.setVisibility(typing?View.GONE:View.VISIBLE);
    }

    private void openDesktop(){
        if(connected && owner instanceof MainActivity)((MainActivity)owner).openDesktopFromUi();
        else Toast.makeText(owner,"Pair your Windows laptop first.",Toast.LENGTH_SHORT).show();
    }

    private void openFiles(){
        if(connected && owner instanceof MainActivity)((MainActivity)owner).openFilesFromUi();
        else Toast.makeText(owner,"Pair your Windows laptop first.",Toast.LENGTH_SHORT).show();
    }

    private DeviceRow deviceCard(){
        LinearLayout card=row();card.setPadding(dp(11),dp(5),dp(9),dp(5));
        card.setMinimumHeight(dp(57));
        AppAppearance.bind(card,p->card.setBackground(glass(p,false,20)));
        card.addView(new Art("laptop"),size(51,38,0));
        LinearLayout info=column();info.setPadding(dp(8),0,dp(2),0);
        info.addView(label("Windows laptop",15,true),new LinearLayout.LayoutParams(-1,-2));
        TextView connection=label("",12,false);AppAppearance.bind(connection,p->applyConnectionColor(connection));info.addView(connection,space(0,1,0,0));
        card.addView(info,new LinearLayout.LayoutParams(0,-2,1));
        Button wifi=icon("wifi",false,"Manage laptop connection");
        wifi.setOnClickListener(v->setup.performClick());
        card.addView(wifi,size(42,42,0));
        return new DeviceRow(card,connection);
    }
    private static final class DeviceRow { final LinearLayout card; final TextView status; DeviceRow(LinearLayout card,TextView status){this.card=card;this.status=status;} }
    private void applyConnectionColor(TextView v){AppAppearance.Palette p=AppAppearance.palette(owner);v.setTextColor(connected?(p.dark?0xff45f3d9:0xff087b68):p.soft());}
    private int getWidth(){return root.getWidth()>0?root.getWidth():owner.getResources().getDisplayMetrics().widthPixels;}
    private void paintTabs(){
        AppAppearance.Palette p=AppAppearance.palette(owner);
        paintTab(chatTab,!voiceMode,p);paintTab(voiceTab,voiceMode,p);
    }
    private void paintTab(Button b,boolean selected,AppAppearance.Palette p){
        b.setTextColor(p.ink());b.setSelected(selected);
        b.setBackground(selected?glass(p,true,20):solid(Color.TRANSPARENT,20,0));
    }
    private Button tab(String text,Runnable action){
        Button b=new Button(owner,null,android.R.attr.borderlessButtonStyle);
        b.setAllCaps(false);b.setText(text);b.setTextSize(12);b.setPadding(0,0,0,0);
        b.setMinWidth(0);b.setMinimumWidth(0);b.setStateListAnimator(null);
        AppAppearance.bind(b,p->b.setTextColor(p.ink()));
        b.setOnClickListener(v->action.run());return b;
    }
    private IconButton icon(String name,boolean filled,String description){
        IconButton b=new IconButton(name,filled);b.setContentDescription(description);b.setTooltipText(description);return b;
    }
    private int dp(int n){return Math.round(n*owner.getResources().getDisplayMetrics().density);}
    private LinearLayout column(){LinearLayout l=new LinearLayout(owner);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout row(){LinearLayout l=new LinearLayout(owner);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private TextView label(String value,int sp,boolean bold){
        TextView t=new TextView(owner); t.setText(value);t.setTextSize(sp);
        if(bold)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        AppAppearance.bind(t,p->t.setTextColor(bold?p.ink():p.soft()));return t;
    }
    private LinearLayout.LayoutParams size(int w,int h,int start){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(dp(w),dp(h));p.setMarginStart(dp(start));return p;
    }
    private LinearLayout.LayoutParams space(int l,int t,int r,int b){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.setMargins(dp(l),dp(t),dp(r),dp(b));return p;
    }
    private GradientDrawable solid(int fill,int radius,int stroke){
        GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setCornerRadius(dp(radius));if(stroke!=0)d.setStroke(dp(1),stroke);return d;
    }
    private GradientDrawable glass(AppAppearance.Palette p,boolean selected,int radius) {
        int[] colors=selected?(p.dark?new int[]{0xff103e50,0xff242a52}:new int[]{0xffd7f9fc,0xffe8e5ff}):(p.dark?new int[]{0xff101f2d,0xff152136}:new int[]{0xfff8fdff,0xffeef3ff});
        GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TL_BR,colors);
        d.setCornerRadius(dp(radius));d.setStroke(dp(1),selected?(p.dark?0xff237e91:0xffbfdfea):(p.dark?0xff35465b:0xfff9fdff));return d;
    }

    private final class IconButton extends Button {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private String name;private boolean filled;
        IconButton(String name,boolean filled) {
            super(owner,null,android.R.attr.borderlessButtonStyle);
            setPadding(0,0,0,0);setMinWidth(0);setMinimumWidth(0);setMinHeight(0);setMinimumHeight(0);setStateListAnimator(null);
            this.name=name;this.filled=filled;AppAppearance.bind(this,this::surface);
        }
        private void setIcon(String next,boolean strong){name=next;filled=strong;surface(AppAppearance.palette(owner));}
        private void surface(AppAppearance.Palette p){
            GradientDrawable base;
            if(filled){
                base=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff03cdbf,0xff073b59,0xff3259ee,0xff9146ef});
                base.setCornerRadius(dp(90));base.setStroke(dp(1),0xff54e7f8);
            } else if(name.equals("attach")||name.equals("next"))base=solid(Color.TRANSPARENT,90,0);
            else base=solid(p.dark?0xff16273c:0xffeff7fe,90,p.dark?0xff30495f:0xfffdfdff);
            setBackground(new RippleDrawable(ColorStateList.valueOf(filled?0x55ffffff:0x4477bde1),base,solid(Color.WHITE,90,0)));invalidate();
        }
        @Override protected void onDraw(Canvas c){
            c.save();c.translate(getWidth()*.5f,getHeight()*.5f);
            float scale=getWidth()>dp(60)?getResources().getDisplayMetrics().density*1.38f:getResources().getDisplayMetrics().density;
            c.scale(scale,scale);
            AppAppearance.Palette p=AppAppearance.palette(owner);
            paint.setColor(filled?Color.WHITE:name.equals("end")?0xffff5672:name.equals("wifi")?(p.dark?0xff35eeeb:0xff087e78):p.ink());
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.7f);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);
            switch(name){
                case "settings":
                    c.drawCircle(0,0,5.8f,paint);c.drawCircle(0,0,2.2f,paint);
                    for(int i=0;i<8;i++){ c.save();c.rotate(i*45);c.drawLine(0,-8.7f,0,-5.9f,paint);c.restore();}break;
                case "bell":
                    c.drawArc(-6,-8,6,5,180,180,false,paint);c.drawLine(-6,-1,-7,5,paint);c.drawLine(6,-1,7,5,paint);c.drawLine(-7,5,7,5,paint);c.drawArc(-2,5,2,9,0,180,false,paint);break;
                case "send":
                    c.drawLine(-7,-1,8,-7,paint);c.drawLine(8,-7,2,8,paint);c.drawLine(2,8,-1,2,paint);c.drawLine(-1,2,-7,-1,paint);c.drawLine(-1,2,8,-7,paint);break;
                case "wifi":
                    c.drawArc(-10,-3,10,12,215,110,false,paint);c.drawArc(-7,1,7,11,218,104,false,paint);c.drawArc(-3,5,3,10,216,108,false,paint);c.drawPoint(0,8,paint);break;
                case "pause": c.drawLine(-3,-6,-3,6,paint);c.drawLine(3,-6,3,6,paint);break;
                case "play": c.drawLine(-3,-6,-3,6,paint);c.drawLine(-3,6,5,0,paint);c.drawLine(5,0,-3,-6,paint);break;
                case "next":c.drawLine(-2,-6,4,0,paint);c.drawLine(4,0,-2,6,paint);break;
                case "end":
                    c.drawArc(-9,-2,9,10,202,136,false,paint);
                    c.drawLine(-8,1,-8,4,paint);c.drawLine(8,1,8,4,paint);break;
                case "attach":
                    c.save();c.rotate(42);
                    c.drawArc(-5,-10,5,0,180,180,false,paint);c.drawLine(-5,-5,-5,5,paint);c.drawLine(5,-5,5,6,paint);c.drawArc(-5,2,3,10,0,180,false,paint);c.drawLine(3,6,3,-3,paint);c.restore();break;
                default:
                    c.drawRoundRect(-3,-10,3,2,3,3,paint);c.drawArc(-6,-6,6,6,0,180,false,paint);c.drawLine(0,6,0,10,paint);c.drawLine(-3,10,3,10,paint);
                    if(name.equals("muted"))c.drawLine(-9,-9,9,9,paint);
            }
            c.restore();
        }
    }

    private final class Art extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String kind;boolean running;
        Art(String kind){super(owner);this.kind=kind;setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);AppAppearance.bind(this,x->invalidate());}
        @Override protected void onDraw(Canvas c){
            boolean dark=AppAppearance.palette(owner).dark;float w=getWidth(),h=getHeight();
            if(w<1||h<1)return;
            p.setStrokeCap(Paint.Cap.ROUND); p.setShader(null);p.setStyle(Paint.Style.FILL);
            switch(kind){
                case "background":
                    p.setShader(new LinearGradient(0,0,w,h,dark?new int[]{0xff010711,0xff061220,0xff040917}:new int[]{0xfff9fbfd,0xfff1f2ff,0xfff9fcff},null,Shader.TileMode.CLAMP));c.drawRect(0,0,w,h,p);
                    field(c,w*.83f,h*.16f,w*.68f,dark?0x4000a1b8:0x5076ebed);
                    field(c,0,h*.87f,w*.78f,dark?0x580083bc:0x6081e3ee);
                    field(c,w*.92f,h*.97f,w*.80f,dark?0x4e00a9d2:0x5880f1ef);
                    field(c,w*.92f,h*.52f,w*.65f,dark?0x2c5932da:0x255a51ee);
                    ribbon(c,w,h,dark);break;
                case "avatar":
                    if(kind.equals("avatar")){
                        p.setColor(dark?0xff12324a:0xfff3fdff);c.drawCircle(w/2,h/2,Math.min(w,h)*.48f,p);
                    }
                    c.save();c.translate(w/2,h/2);float k=w/42f;c.scale(k,k);infinity(c);c.restore();break;
                case "wave": wave(c,w,h,dark);break;
                case "laptop": laptop(c,w,h,dark);break;
                case "task":
                    float r=Math.min(w,h)*.37f;p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(3));p.setColor(dark?0xff365362:0xffd3e1ee);
                    c.drawCircle(w/2,h/2,r,p);
                    p.setColor(dark?0xff17cddb:0xff008a83);
                    c.drawArc(w/2-r,h/2-r,w/2+r,h/2+r,-86,88,false,p);
                    p.setStrokeWidth(dp(1));c.drawLine(w*.43f,h*.51f,w*.48f,h*.56f,p);c.drawLine(w*.48f,h*.56f,w*.58f,h*.44f,p);break;
                default: orb(c,w,h,dark,kind.equals("voiceOrb"));break;
            }
            p.setShader(null);p.setStyle(Paint.Style.FILL);
        }
        private void field(Canvas c,float x,float y,float r,int color){
            p.setShader(new RadialGradient(x,y,r,new int[]{color,color&0x00ffffff},null,Shader.TileMode.CLAMP));
            p.setStyle(Paint.Style.FILL);c.drawCircle(x,y,r,p);p.setShader(null);
        }
        private void ribbon(Canvas c,float w,float h,boolean dark){
            Path edge=new Path();edge.moveTo(0,h*.83f);edge.cubicTo(w*.25f,h*.87f,w*.37f,h*1.03f,w*.7f,h*.92f);
            edge.cubicTo(w*.84f,h*.87f,w*.95f,h*.88f,w,h*.83f);edge.lineTo(w,h);edge.lineTo(0,h);edge.close();
            p.setShader(new LinearGradient(0,h*.84f,w,h,dark?new int[]{0x542acff1,0x00041a2d,0x6620e1ef}:new int[]{0x5e69ecdf,0x00e9e5ff,0x7197ecfa},null,Shader.TileMode.CLAMP));
            c.drawPath(edge,p);p.setShader(null);
        }
        private void infinity(Canvas c){
            p.setShader(new LinearGradient(-17,0,17,0,new int[]{0xff00b69e,0xff04d9e9,0xff414dff},null,Shader.TileMode.CLAMP));
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(3.3f);
            Path i=new Path();i.moveTo(0,0);i.cubicTo(-6,-13,-16,-11,-17,-2);i.cubicTo(-18,7,-8,11,-1,2);i.cubicTo(8,-10,17,-9,17,-1);i.cubicTo(18,7,9,11,3,5);c.drawPath(i,p);
            p.setShader(null);p.setStyle(Paint.Style.FILL);
        }
        private void wave(Canvas c,float w,float h,boolean dark){
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(2));
            p.setShader(new LinearGradient(0,0,w,0,new int[]{0x0011bcae,0xff04cdbb,0xff12aafd,0xffa34efd,0x009f67ff},null,Shader.TileMode.CLAMP));
            float mid=h*.5f,start=w*.27f,end=w*.73f;
            c.drawLine(0,mid,start-dp(6),mid,p);c.drawLine(end+dp(6),mid,w,mid,p);
            int[] pattern={4,17,9,26,12,34,43,30,14,24,11,16,7};
            for(int i=0;i<pattern.length;i++){
                float x=start+(end-start)*i/(pattern.length-1);
                float beat=running?(float)(.80+.20*Math.sin(android.os.SystemClock.uptimeMillis()/150f+i*.75)):.28f;
                float ext=Math.max(dp(2),h*.39f*pattern[i]/43*beat);c.drawLine(x,mid-ext,x,mid+ext,p);
            }
            if(running&&isShown())postInvalidateDelayed(75);
        }
        private void laptop(Canvas c,float w,float h,boolean dark){
            p.setColor(dark?0xff627997:0xff536b81);c.drawRoundRect(w*.13f,h*.14f,w*.87f,h*.75f,dp(3),dp(3),p);
            p.setShader(new LinearGradient(w*.18f,h*.78f,w*.87f,h*.15f,new int[]{0xff02152b,0xff0158a6,0xff5462e6,0xff99efff},null,Shader.TileMode.CLAMP));
            c.drawRoundRect(w*.17f,h*.18f,w*.83f,h*.70f,dp(1),dp(1),p);p.setShader(null);
            p.setColor(dark?0xffbeccd9:0xff879bad);c.drawRoundRect(w*.02f,h*.76f,w*.98f,h*.82f,dp(1),dp(1),p);
        }
        private void orb(Canvas c,float w,float h,boolean dark,boolean large){
            float x=w*.50f,y=h*.49f,r=Math.min(w,h)*(large?.412f:.383f);
            field(c,x-r*.20f,y,r*1.45f,dark?0x8a00d4e9:0x7800cdde);
            field(c,x+r*.52f,y+r*.11f,r*1.27f,dark?0x87773af7:0x5a9350fb);
            if(large){
                c.save();c.rotate(11,x,y);p.setColor(dark?0xcb50d5fa:0xaf16adc9);p.setStrokeWidth(dp(1));p.setStyle(Paint.Style.STROKE);
                p.setPathEffect(new DashPathEffect(new float[]{dp(1),dp(4)},0));
                c.drawOval(x-1.31f*r,y-.48f*r,x+1.31f*r,y+.48f*r,p);
                p.setPathEffect(null);p.setStyle(Paint.Style.FILL);c.restore();
            }
            Path sphere=new Path();sphere.addCircle(x,y,r,Path.Direction.CW);
            c.save();c.clipPath(sphere);
            p.setShader(new RadialGradient(x-r*.56f,y-r*.65f,r*2.0f,new int[]{0xff81fff3,0xff07b7cd,0xff062443,0xff050c34,0xff4026b5},new float[]{0,.20f,.43f,.72f,1},Shader.TileMode.CLAMP));
            c.drawCircle(x,y,r,p);
            field(c,x+r*.78f,y+r*.17f,r*1.01f,0xc7722bed);
            field(c,x-r*.58f,y+r*.49f,r*.94f,0xbb00dff1);
            field(c,x+r*.09f,y+r*.98f,r*.79f,0x8f168cff);
            for(int i=0;i<2;i++){
                Path wave=new Path();float off=i==0?0:-r*.50f;
                wave.moveTo(x-r*1.05f,y+off-r*.19f);
                wave.cubicTo(x-r*.52f,y+off+r*.98f,x+r*.23f,y+off-r*.72f,x+r*1.08f,y+off+r*.26f);
                p.setShader(new LinearGradient(x-r,y,x+r,y,new int[]{0xff4dfff1,0xff0affff,0xff4688ff,0xffe486ff},null,Shader.TileMode.CLAMP));p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1,r*.07f));p.setAlpha(i==0?125:38);c.drawPath(wave,p);
                p.setStrokeWidth(Math.max(1,r*.018f));p.setAlpha(i==0?235:100);c.drawPath(wave,p);
                p.setAlpha(255);p.setShader(null);p.setStyle(Paint.Style.FILL);
            }
            c.restore();
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(Math.max(1,r*.024f));
            p.setShader(new LinearGradient(x-r,y-r,x+r,y+r,new int[]{0xffb4fffb,0xff23d6f5,0x556c92f9,0xffb46bff},null,Shader.TileMode.CLAMP));
            c.drawCircle(x,y,r,p);p.setShader(null);p.setStyle(Paint.Style.FILL);
        }
    }
}
