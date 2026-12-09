package com.jarvislink.mobile;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Chat layout only; the controller owns its actions and session. */
final class ChatSurface {
    private static final int BG=0xfff0f6fc, SURFACE=0xfaffffff, BUBBLE=0xffe1e8ff,
        INK=0xff142440, SOFT=0xff5e6d86, LINE=0xffd8e4f3;
    final LinearLayout root,messages;
    final ScrollView scroll;
    final EditText composer;
    final TextView status;
    final Button call,mic,send,setup;
    private final Activity owner;
    private final LinearLayout intro;
    private final IconButton voice;

    ChatSurface(Activity owner) {
        this.owner=owner;
        root=vertical();
        AppAppearance.bind(root,p->root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,p.map(0xffedf0ff,0xfffafbff,0xffdef7f3))));
        root.setFocusableInTouchMode(true);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets edge=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.ime());
            v.setPadding(edge.left,edge.top,edge.right,edge.bottom);
            return insets;
        });

        LinearLayout header=new LinearLayout(owner);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(19),0,dp(12),0);
        TextView title=label("FRIDAY",20,INK);
        title.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        setup=new IconButton("laptop",false);
        setup.setContentDescription("Laptop and connection settings");
        header.addView(setup,new LinearLayout.LayoutParams(dp(48),dp(48)));
        root.addView(header,new LinearLayout.LayoutParams(-1,dp(58)));

        status=label("",12,SOFT);
        status.setPadding(dp(20),0,dp(20),dp(4));
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        AppAppearance.bind(status,p->{status.setBackground(shape(p.map(0xffe3f5f0),20,0));status.setTextColor(p.map(0xff156860));});
        status.setPadding(dp(12),dp(7),dp(12),dp(7));
        LinearLayout.LayoutParams statusSpace=new LinearLayout.LayoutParams(-1,-2);
        statusSpace.setMargins(dp(17),0,dp(17),dp(6));
        root.addView(status,statusSpace);
        if(owner instanceof MainActivity) {
            MainActivity main=(MainActivity)owner;
            LinearLayout modes=new LinearLayout(owner);modes.setPadding(dp(15),0,dp(15),0);
            Button desktop=tab("Live desktop"); desktop.setOnClickListener(v->main.openDesktopFromUi());
            Button files=tab("Files");files.setOnClickListener(v->main.openFilesFromUi());
            Button voiceTab=tab("Voice");voiceTab.setOnClickListener(v->startVoice());
            Button current=tab("Chat");AppAppearance.bind(current,p->{current.setTextColor(p.map(0xff246676));current.setBackground(shape(p.map(0xffdef5f0),18,0));});current.setEnabled(false);
            for(Button m:new Button[]{current,voiceTab,desktop,files}){
                LinearLayout.LayoutParams slot=new LinearLayout.LayoutParams(0,dp(44),1);slot.setMargins(dp(2),0,dp(2),0);modes.addView(m,slot);
            }
            root.addView(modes,new LinearLayout.LayoutParams(-1,-2));
        }

        scroll=new ScrollView(owner);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        messages=vertical();
        messages.setPadding(dp(18),dp(8),dp(18),dp(20));
        intro=vertical();
        intro.setGravity(Gravity.CENTER);
        TextView mark=label("✦",27,INK);
        mark.setGravity(Gravity.CENTER);
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        intro.addView(mark,new LinearLayout.LayoutParams(dp(72),dp(72)));
        TextView greeting=label("How can I help?",25,INK);
        greeting.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        greeting.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams gap=new LinearLayout.LayoutParams(-2,-2);gap.topMargin=dp(14);intro.addView(greeting,gap);
        TextView caption=label("Message FRIDAY or start a voice call.",14,SOFT);
        caption.setGravity(Gravity.CENTER);
        caption.setPadding(dp(12),dp(8),dp(12),0);
        intro.addView(caption,new LinearLayout.LayoutParams(-2,-2));
        messages.addView(intro,new LinearLayout.LayoutParams(-1,0,1));
        scroll.addView(messages,new ScrollView.LayoutParams(-1,-2));
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));

        LinearLayout bottom=vertical();
        bottom.setPadding(dp(12),dp(4),dp(12),dp(12));
        LinearLayout capsule=new LinearLayout(owner);
        capsule.setGravity(Gravity.CENTER_VERTICAL);
        capsule.setPadding(dp(13),dp(4),dp(5),dp(4));
        AppAppearance.bind(capsule,p->capsule.setBackground(shape(p.map(SURFACE),28,p.map(LINE))));
        composer=new EditText(owner);
        AppAppearance.bind(composer,p->{composer.setTextColor(p.map(INK));composer.setHintTextColor(p.map(SOFT));});

        composer.setHint("Message FRIDAY");
        composer.setTextSize(16);
        composer.setMinHeight(dp(48));
        composer.setPadding(dp(4),0,dp(4),0);
        composer.setBackgroundColor(Color.TRANSPARENT);
        composer.setSingleLine(true);
        composer.setSaveEnabled(false);
        composer.setFilters(new InputFilter[]{new InputFilter.LengthFilter(280)});
        composer.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        composer.setImeOptions(EditorInfo.IME_ACTION_SEND|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        capsule.addView(composer,new LinearLayout.LayoutParams(0,-2,1));

        IconButton sendButton=new IconButton("send",false);
        sendButton.setContentDescription("Send message");
        send=sendButton;
        capsule.addView(send,new LinearLayout.LayoutParams(dp(48),dp(48)));

        IconButton muteButton=new IconButton("mic",false);
        muteButton.setContentDescription("Mute microphone");
        mic=muteButton;
        capsule.addView(mic,new LinearLayout.LayoutParams(dp(48),dp(48)));

        voice=new IconButton("voice",true);
        call=voice;
        LinearLayout.LayoutParams callSize=new LinearLayout.LayoutParams(dp(48),dp(48));
        callSize.leftMargin=dp(2);
        capsule.addView(call,callSize);
        bottom.addView(capsule,new LinearLayout.LayoutParams(-1,-2));
        root.addView(bottom,new LinearLayout.LayoutParams(-1,-2));
        callState(false,false);
    }

    void bubble(boolean user,String words) {
        if(words==null||words.isEmpty())return;
        if(!user&&intro.getParent()!=null&&messages.getChildCount()==1&&
           words.startsWith("Chat or start a voice call"))return;
        if(intro.getParent()==messages)messages.removeView(intro);
        TextView v=label(words,16,INK);
        v.setLineSpacing(dp(3),1.05f);
        v.setContentDescription((user?"You: ":"FRIDAY: ")+words);
        v.setMaxWidth(Math.max(dp(160),Math.min(dp(720),getChatWidth()-(user?dp(82):dp(40)))));
        if(user) {
            AppAppearance.bind(v,p->v.setBackground(shape(p.map(BUBBLE),21,0)));
            v.setPadding(dp(15),dp(11),dp(15),dp(11));
        } else {
            AppAppearance.bind(v,p->v.setBackground(shape(p.map(SURFACE),21,p.map(LINE)))); v.setPadding(dp(15),dp(11),dp(15),dp(11));
        }
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,-2);
        p.gravity=user?Gravity.END:Gravity.START;
        p.topMargin=dp(12);
        messages.addView(v,p);
        while(messages.getChildCount()>28)messages.removeViewAt(0);
        scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));
    }

    void callState(boolean active,boolean muted) {
        voice.setIcon(active?"end":"voice",true);
        call.setContentDescription(active?"End voice call":"Start voice call");
        call.setTooltipText(active?"End call":"Start voice call");
        mic.setVisibility(active?View.VISIBLE:View.GONE);
        ((IconButton)mic).setIcon(muted?"muted":"mic",false);
        mic.setContentDescription(muted?"Unmute microphone":"Mute microphone");
        mic.setTooltipText(muted?"Unmute microphone":"Mute microphone");
    }

    private void startVoice(){if(call.isEnabled())call.performClick();}
    private Button tab(String name) {
        Button b=new Button(owner,null,android.R.attr.borderlessButtonStyle);
        b.setText(name);b.setAllCaps(false);b.setTextSize(12);b.setPadding(0,0,0,0);
        AppAppearance.bind(b,p->{b.setTextColor(p.map(INK));b.setBackground(shape(p.map(SURFACE),18,p.map(LINE)));});return b;
    }
    private GradientDrawable orb(int a,int b,int c) {
        GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{a,b,c});
        g.setShape(GradientDrawable.OVAL);return g;
    }
    private int getChatWidth() {
        int width=root.getWidth();
        return width>0?width:owner.getResources().getDisplayMetrics().widthPixels;
    }
    private int dp(int n){return Math.round(n*owner.getResources().getDisplayMetrics().density);}
    private LinearLayout vertical(){LinearLayout l=new LinearLayout(owner);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private TextView label(String value,int sp,int color){
        TextView v=new TextView(owner);v.setText(value);v.setTextSize(sp);AppAppearance.bind(v,p->v.setTextColor(p.map(color)));return v;
    }
    private GradientDrawable shape(int fill,int radius,int edge) {
        GradientDrawable result=new GradientDrawable();
        result.setColor(fill);
        result.setCornerRadius(dp(radius));
        if(edge!=0) result.setStroke(dp(1),edge);
        return result;
    }

    private final class IconButton extends Button {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private String icon;
        private boolean filled;
        IconButton(String icon,boolean filled) {
            super(owner, null, android.R.attr.borderlessButtonStyle);
            setPadding(0,0,0,0);
            setMinWidth(0);setMinimumWidth(0);setMinHeight(0);setMinimumHeight(0);
            setStateListAnimator(null);
            setIcon(icon,filled); AppAppearance.bind(this,this::paintIcon);
        }
        void setIcon(String icon,boolean filled) {
            if(icon.equals(this.icon)&&filled==this.filled)return;
            this.icon=icon;
            this.filled=filled;
            paintIcon(AppAppearance.palette(owner));
        }
        private void paintIcon(AppAppearance.Palette p){
            GradientDrawable content=filled?("end".equals(icon)?shape(0xffd83e61,60,0):orb(0xff27b8ba,0xff5570dd,0xff5848a9)):shape(Color.TRANSPARENT,60,0);
            setBackground(new RippleDrawable(ColorStateList.valueOf(filled?0x33ffffff:p.map(0x1c32688d)),content,shape(INK,60,0)));
            invalidate();
        }
        @Override protected void onDraw(Canvas c) {
            c.save();
            c.translate(getWidth()/2f,getHeight()/2f);
            c.scale(dp(1),dp(1));
            paint.setColor(!isEnabled()?0xff718099:filled?Color.WHITE:AppAppearance.color(owner,INK));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(1.9f);
            switch(icon) {
                case "laptop":
                    c.drawRoundRect(-9,-7,9,5,1.8f,1.8f,paint);
                    c.drawLine(-11,8,11,8,paint);
                    break;
                case "send":
                    c.drawLine(0,8,0,-7,paint);
                    c.drawLine(-5,-2,0,-7,paint);
                    c.drawLine(5,-2,0,-7,paint);
                    break;
                case "mic":
                case "muted":
                    c.drawRoundRect(-3,-9,3,2,3f,3f,paint);
                    c.drawArc(-6,-5,6,6,0,180,false,paint);
                    c.drawLine(0,6,0,9,paint);
                    if("muted".equals(icon))c.drawLine(-9,-8,9,9,paint);
                    break;
                case "end":
                    paint.setStyle(Paint.Style.FILL);
                    c.drawRoundRect(-6,-6,6,6,2f,2f,paint);
                    break;
                default:
                    c.drawLine(-8,-2,-8,2,paint);
                    c.drawLine(-4,-5,-4,5,paint);
                    c.drawLine(0,-8,0,8,paint);
                    c.drawLine(4,-5,4,5,paint);
                    c.drawLine(8,-2,8,2,paint);
            }
            c.restore();
        }
    }
}
