package com.jarvislink.mobile;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.content.pm.PackageManager;

import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.net.ssl.SSLException;

public final class MainActivity extends Activity {
    private static final int BG = 0xFFF2F6FD, CARD = 0xF7FFFFFF, TEXT = 0xFF142440, SOFT = 0xFF51627B, MINT = 0xFF086E68, WARN = 0xFFAB4627;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private Laptop laptop;
    private volatile int session;
    private boolean busy, listening; private volatile boolean closed;
    private SpeechRecognizer speech;
    private EditText code, command;
    private TextView state, result, hint, homeState, remoteState, deviceTitle; private Button desktopAction; private LinearLayout[] sections; private Button[] tabs; private LinearLayout pairEntry, pairGuide; private ScrollView pageScroll; private LinearLayout navigation; private Button brandSettings; private int activeSection; private int resultTone=MINT;
    private LinearLayout rememberedCard, rememberedList;
    private RememberedLaptop.Row[] rememberedRows=new RememberedLaptop.Row[0];
    private final java.util.HashMap<String,String> rememberedStates=new java.util.HashMap<>();
    private boolean rememberedUnavailable;
    private String rememberedActiveId;
    private Button pair, disconnect, mic, send, live, scan, chat, fileButton; private DesktopPanel panel; private FilesPanel filesPanel; private ChatCallPanel chatPanel;

    @Override public void onCreate(Bundle saved) {
        setTheme(AppAppearance.activityTheme(this));
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        AppAppearance.bind(shell,p->shell.setBackground(gradient(p.map(0xffedf2ff),p.map(0xfffbfbff),p.map(0xffe1f8f4))));
        shell.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets a = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
            v.setPadding(a.left, a.top, a.right, a.bottom);
            return insets;
        });
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        shell.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout body = column();
        body.setPadding(dp(20), dp(14), dp(20), dp(20));
        body.setFocusableInTouchMode(true);
        scroll.addView(body);
        setContentView(shell);
        body.requestFocus();

        LinearLayout brand = row(body,0);
        android.widget.ImageView brandIcon=new android.widget.ImageView(this);
        brandIcon.setImageResource(getApplicationInfo().icon);
        brandIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        brand.addView(brandIcon,new LinearLayout.LayoutParams(dp(42),dp(42)));
        LinearLayout wordmark=column();
        LinearLayout.LayoutParams wordmarkSize=new LinearLayout.LayoutParams(0,-2,1);
        wordmarkSize.leftMargin=dp(11);
        brand.addView(wordmark,wordmarkSize);
        TextView brandText=heading("FRIDAY",24);brandText.setLetterSpacing(.13f);
        wordmark.addView(brandText);
        wordmark.addView(label("Your personal AI assistant",12,SOFT));
        brandSettings=button("Settings",false,v->showSection(2));
        brand.addView(brandSettings,new LinearLayout.LayoutParams(-2,-2));

        sections=new LinearLayout[]{column(),column(),column(),column(),column()};
        for(LinearLayout page:sections)add(body,page,16);

        LinearLayout home=sections[0];
        LinearLayout hero=card(home);
        AppAppearance.bind(hero,p->hero.setBackground(gradient(p.map(0xffe7e9ff),p.map(0xfff6f8ff),p.map(0xffd5f7f3))));
        hero.addView(orb(72),new LinearLayout.LayoutParams(dp(72),dp(72)));
        add(hero,heading("Hello!",30),12);
        add(hero,label("How can I help you today?",16,SOFT),4);
        LinearLayout device=card(home);
        device.addView(heading("Your laptop",19));
        homeState=label("",14,MINT); add(device,homeState,5);
        add(device,button("Manage connection",false,v->showSection(1)),10);

        LinearLayout primary=row(home,12);
        live=button("Remote control",true,v->showSection(3));
        fileButton=button("Transfers",false,v->openTransfersFromUi());
        cell(primary,live,0); cell(primary,fileButton,8);
        LinearLayout secondary=row(home,8);
        chat=button("FRIDAY AI",true,v->openChat());
        cell(secondary,chat,0); cell(secondary,button("Devices",false,v->showSection(1)),8);

        LinearLayout devices=sections[1];
        deviceTitle=heading("Connect your devices",27);
        devices.addView(deviceTitle);
        add(devices,label("Pair your Windows laptop with this phone.",14,SOFT),5);
        LinearLayout pairCard=card(devices);
        pairCard.addView(heading("Windows laptop",19));
        state=label("Not connected",14,SOFT);
        state.setTypeface(null,Typeface.BOLD);
        AppAppearance.bind(state,p->{state.setBackground(shape(p.map(0xffecf3fa),20));state.setTextColor(p.map(laptop==null?SOFT:MINT));});
        state.setPadding(dp(12),dp(9),dp(12),dp(9));
        state.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(pairCard,state,8);
        rememberedCard=card(devices);
        rememberedCard.addView(heading("Remembered laptops",20));
        add(rememberedCard,label("Tap a saved laptop to connect without a QR. FRIDAY must be running on Windows.",14,SOFT),6);
        rememberedList=column();add(rememberedCard,rememberedList,6);
        pairEntry=card(devices);
        AppAppearance.bind(pairEntry,p->pairEntry.setBackground(gradient(p.map(0xffe7e9ff),p.map(0xfff6f8ff),p.map(0xffd5f7f3))));
        pairEntry.addView(heading("Pair this phone",20));
        add(pairEntry,label("Scan the QR from FRIDAY on Windows, or enter its six-character code. A remembered private-link QR saves the laptop to this list after it connects.",14,SOFT),6);
        code=field("Enter pairing code",InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,240);
        code.setContentDescription("Pairing code from laptop");
        code.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        scan=button("Scan pairing QR",true,v->scanPairing());
        add(pairEntry,scan,12);
        add(pairEntry,code,8);
        pair=button("Connect with code",false,v->pair());
        add(pairEntry,pair,8);
        disconnect=button("Disconnect",false,v->disconnect());
        add(pairCard,disconnect,8);
        pairGuide=card(devices);
        pairGuide.addView(heading("How to pair",20));
        add(pairGuide,label("1. Open FRIDAY on your laptop.",14,TEXT),8);
        add(pairGuide,label("2. Scan the QR or enter the code.",14,TEXT),5);
        add(pairGuide,label("3. For a short code, match the verification and approve on Windows.",14,TEXT),5);

        LinearLayout settings=sections[2];
        settings.addView(heading("Settings & personalization",26));
        add(settings,label("Make FRIDAY yours.",14,SOFT),4);
        LinearLayout preferences=card(settings);
        preferences.addView(heading("Appearance",20));
        add(preferences,label("Choose a theme. Your connection stays open.",14,SOFT),5);
        LinearLayout themeChoices=row(preferences,9);
        for(AppAppearance.Mode mode:new AppAppearance.Mode[]{AppAppearance.Mode.LIGHT,AppAppearance.Mode.DARK,AppAppearance.Mode.SYSTEM}){
            String caption=mode==AppAppearance.Mode.SYSTEM?"System":mode.display;
            Button option=button(caption,false,v->{AppAppearance.save(this,mode);applyAppearance();});
            option.setTextSize(13);
            option.setPadding(dp(2),dp(5),dp(2),dp(5));
            option.setContentDescription(mode.display);
            AppAppearance.bind(option,p->{
                boolean selected=AppAppearance.read(this)==mode;
                option.setText(selected?"✓ "+caption:caption);
                option.setSelected(selected);
                option.setTextColor(selected?Color.WHITE:p.ink());
                option.setBackground(selected?gradient(0xff087c82,0xff2063a2,0xff5154b7):shape(p.buttonOutline(),22));
            });
            cell(themeChoices,option,mode==AppAppearance.Mode.LIGHT?0:5);
        }
        LinearLayout settingsDevices=card(settings);
        settingsDevices.addView(heading("Device access",19));
        add(settingsDevices,label("Manage the connection to your Windows laptop.",14,SOFT),5);
        add(settingsDevices,button("Connected devices",false,v->showSection(1)),8);

        LinearLayout privacy=card(settings);
        privacy.addView(heading("Permissions & security",19));
        add(privacy,label("You control camera and microphone access in Android. Your laptop connection uses encrypted local Wi-Fi.",14,SOFT),5);
        add(privacy,button("Android app permissions",false,v->startActivity(new Intent(
            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            android.net.Uri.fromParts("package",getPackageName(),null)))),8);
        LinearLayout about=card(settings);
        about.addView(heading("About FRIDAY",19));
        add(about,label(versionLabel(),14,SOFT),5);

        LinearLayout remote=sections[3];
        remote.addView(heading("Remote control",27));
        add(remote,label("Use your Windows laptop from this phone.",14,SOFT),4);
        LinearLayout remoteCard=card(remote);
        remoteCard.addView(heading("Windows laptop",19));
        remoteState=label("",14,MINT);add(remoteCard,remoteState,5);
        add(remoteCard,label("Local · same Wi-Fi",14,SOFT),6);
        add(remoteCard,label("For a different network, use the private link set up on Windows and keep Tailscale active on both devices.",13,SOFT),4);
        desktopAction=button("Open live desktop",true,v->openDesktopFromUi());
        add(remoteCard,desktopAction,10);
        add(remoteCard,button("Manage connection",false,v->showSection(1)),7);
        LinearLayout phoneTools=card(remote);
        phoneTools.addView(heading("Share from this phone",19));
        add(phoneTools,label("Open the matching viewer in FRIDAY on Windows first. Nothing is shared until you approve it here.",13,SOFT),5);
        add(phoneTools,button("Share phone screen",false,v->requestPhonePreview()),8);
        add(phoneTools,button("Stop sharing phone screen",false,v->PhonePreviewService.stop(this)),5);
        add(phoneTools,button("Share a phone folder",false,v->phoneFolder.pick(this,laptop)),5);
        LinearLayout cmdCard = card(remote);
        cmdCard.addView(label("Manual command", 20, TEXT));
        command = field("Type or review what you said", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, 160);
        command.setContentDescription("Command to review");
        add(cmdCard, command, 10);
        mic = button("Tap to speak", false, v -> speak());
        send = button("Send command", true, v -> send());
        add(cmdCard, mic, 8);
        add(cmdCard, send, 6);
        hint = label("Tap the mic, then review the text before sending.", 14, SOFT);
        add(cmdCard, hint, 6);
        result = label("", 15, MINT);
        result.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE); AppAppearance.bind(result,p->result.setTextColor(p.map(resultTone)));
        add(cmdCard, result, 8);

        LinearLayout presets = card(remote);
        presets.addView(label("Try a command", 19, TEXT));
        add(presets, label("Tapping fills the command box. Nothing runs until you send it.", 14, SOFT), 5);
        for (String name : new String[]{"open notepad", "open calculator", "open youtube", "volume up", "show desktop", "play pause"}) {
            add(presets, button(name, false, v -> {
                command.setText(name);
                command.setSelection(command.length());
                hint.setText("Review the command above and tap Send command.");
            }), 5);
        }
        LinearLayout intro=sections[4];
        LinearLayout onboarding=card(intro);
        onboarding.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        onboarding.setPadding(dp(20),dp(34),dp(20),dp(26));
        AppAppearance.bind(onboarding,p->onboarding.setBackground(gradient(p.map(0xffe7e9ff),p.map(0xfff6f8ff),p.map(0xffd5f7f3))));
        onboarding.addView(orb(110),new LinearLayout.LayoutParams(dp(110),dp(110)));
        TextView introTitle=heading("Connect your devices",30);
        introTitle.setGravity(android.view.Gravity.CENTER);
        add(onboarding,introTitle,20);
        TextView introDetails=label("Use FRIDAY across your laptop and phone.",16,SOFT);
        introDetails.setGravity(android.view.Gravity.CENTER);
        add(onboarding,introDetails,9);
        add(onboarding,button("Get started",true,v->finishOnboarding(1)),26);
        add(onboarding,button("Skip for now",false,v->finishOnboarding(0)),9);

        navigation=row(shell,0);
        navigation.setPadding(dp(10),dp(6),dp(10),dp(9));
        AppAppearance.bind(navigation,p->navigation.setBackground(shape(p.map(CARD),18)));
        tabs=new Button[]{
            button("Home",false,v->showSection(0)),
            button("Devices",false,v->showSection(1)),
            button("Settings",false,v->showSection(2))
        };
        for(int i=0;i<tabs.length;i++){
            Button tab=tabs[i]; int page=i;
            tab.setTextSize(13);tab.setPadding(dp(4),dp(4),dp(4),dp(4));
            AppAppearance.bind(tab,p->{
                boolean selected=page==activeSection||(page==0&&activeSection==3);
                tab.setSelected(selected);
                tab.setTextColor(selected?p.map(MINT):p.soft());
                tab.setBackground(shape(selected?p.map(0xffe3f5f0):Color.TRANSPARENT,18));
            });
            cell(navigation,tab,i==0?0:4);
        }
        pageScroll=scroll;
        boolean onboarded=getSharedPreferences("friday_onboarding",MODE_PRIVATE).getBoolean("complete",false);
        showSection(saved==null?(onboarded?0:4):saved.getInt("friday_page",onboarded?0:4));
        loadRemembered();
        refresh();
    }

    private void showSection(int index) {
        if(index<0||index>=sections.length)index=0;
        activeSection=index;
        navigation.setVisibility(index==4?View.GONE:View.VISIBLE);
        brandSettings.setVisibility(index==4?View.GONE:View.VISIBLE);
        for(int i=0;i<sections.length;i++)sections[i].setVisibility(i==index?View.VISIBLE:View.GONE);
        ((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE))
            .hideSoftInputFromWindow(pageScroll.getWindowToken(),0);
        pageScroll.post(()->pageScroll.scrollTo(0,0));
        applyAppearance();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putInt("friday_page",activeSection);
        super.onSaveInstanceState(out);
    }

    @Override public void onBackPressed(){
        if(activeSection==4){finishOnboarding(0);return;}
        if(activeSection!=0)showSection(0);else super.onBackPressed();
    }

    private void finishOnboarding(int destination) {
        getSharedPreferences("friday_onboarding",MODE_PRIVATE).edit().putBoolean("complete",true).apply();
        showSection(destination);
    }

    private String versionLabel() {
        try {
            String name=getPackageManager().getPackageInfo(getPackageName(),0).versionName;
            return name==null?"FRIDAY for Android":"Android version "+name;
        } catch(PackageManager.NameNotFoundException e) {
            return "FRIDAY for Android";
        }
    }

    private LinearLayout column(){
        LinearLayout v=new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }

    private LinearLayout row(LinearLayout parent,int top){
        LinearLayout v=new LinearLayout(this);
        v.setOrientation(LinearLayout.HORIZONTAL);
        v.setGravity(android.view.Gravity.CENTER_VERTICAL);
        add(parent,v,top);
        return v;
    }

    private void cell(LinearLayout row,View view,int left){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1f);
        p.leftMargin=dp(left);row.addView(view,p);
    }

    private TextView heading(String title,int sp){
        TextView t=label(title,sp,TEXT);
        t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        return t;
    }

    private View orb(int size){
        final float scale=dp(size);
        View view=new View(this) {
            final android.graphics.Paint brush=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(android.graphics.Canvas c){
                super.onDraw(c);
                float x=getWidth()/2f,y=getHeight()/2f,r=Math.min(x,y)*.95f;
                if(r<=0)return;
                brush.setShader(new android.graphics.RadialGradient(x-r*.35f,y-r*.48f,r*1.58f,
                    new int[]{0xffd7fffc,0xff2acbcf,0xff3162c2,0xff5b42ae},
                    new float[]{0f,.29f,.68f,1f},android.graphics.Shader.TileMode.CLAMP));
                c.drawCircle(x,y,r,brush);
                brush.setShader(null);
                brush.setColor(0xaaffffff);
                brush.setStrokeWidth(Math.max(1f,scale*.021f));
                brush.setStyle(android.graphics.Paint.Style.STROKE);
                c.drawOval(x-r*.77f,y-r*.42f,x+r*.77f,y+r*.42f,brush);
                brush.setStyle(android.graphics.Paint.Style.FILL);
            }
        };
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return view;
    }


    private void scanPairing() {
        if(busy||laptop!=null)return;
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA},3);
        } else {
            startActivityForResult(new Intent(this,PairScannerActivity.class),4);
        }
    }
    @Override protected void onActivityResult(int request,int resultCode,Intent data) {
        super.onActivityResult(request,resultCode,data);
        if(phoneFolder.result(this,request,resultCode,data,laptop))return;
        if(request==6193){
            Laptop target=previewTarget;String nonce=previewNonce;
            previewTarget=null;previewNonce=null;
            if(!closed&&target!=null&&target==laptop&&nonce!=null&&resultCode==RESULT_OK&&data!=null)
                PhonePreviewService.start(this,target,nonce,resultCode,data);
            return;
        }
        if(filesPanel!=null&&filesPanel.onPickerResult(request,resultCode,data))return;
        if(request==4&&resultCode==RESULT_OK&&data!=null){
            String scanned=data.getStringExtra("pairing");
            if(scanned!=null&&scanned.length()<=240){code.setText("");beginPairing(scanned.trim(),true,null);}
        }
    }
    private void pair() {
        if(busy||laptop!=null)return;
        String entered=code.getText().toString().trim();
        code.setText("");
        beginPairing(entered,false,null);
    }
    private void loadRemembered() {
        final android.content.Context owner=getApplicationContext();
        io.execute(()->{
            RememberedLaptop.Row[] rows=null;
            try{rows=RememberedLaptop.list(owner);}catch(Exception ignored){}
            final RememberedLaptop.Row[] result=rows;
            runOnUiThread(()->{if(!closed){setRememberedRows(result);refresh();}});
        });
    }
    private void setRememberedRows(RememberedLaptop.Row[] rows) {
        rememberedUnavailable=rows==null;
        rememberedRows=rows==null?new RememberedLaptop.Row[0]:rows;
    }
    private void connectRemembered(RememberedLaptop.Row target) {
        if(busy||closed||target.id.equals(rememberedActiveId))return;
        if(laptop!=null)disconnect();
        beginPairing(null,false,target.id);
    }
    private void beginPairing(final String entered,final boolean scanned,final String rememberedId) {
        if(busy||closed||laptop!=null)return;
        final boolean saved=rememberedId!=null;
        if(!saved&&(entered==null||entered.isEmpty())){
            state.setText("Enter the code shown in FRIDAY on Windows.");return;
        }
        if(!saved&&!scanned&&entered.startsWith("FRIDAY-TRUST1:")){
            state.setText("Scan the remembered laptop QR shown on Windows.");return;
        }
        busy=true;
        final int match=++session;
        final android.content.Context owner=getApplicationContext();
        if(saved)rememberedStates.put(rememberedId,"Checking connection...");
        state.setText(saved?"Checking the remembered laptop.":"Checking the laptop.");
        refresh();
        io.execute(()->{
            String error=null, statusNote=null, activeId=rememberedId;
            RememberedLaptop.Row[] rows=null;
            Laptop candidate=null;
            try {
                if(saved) {
                    try{candidate=RememberedLaptop.connectTo(owner,rememberedId);}
                    catch(Exception unavailable){error="Could not unlock the saved link. Forget it and pair again.";}
                    if(candidate==null&&error==null)error="That laptop is no longer remembered.";
                }else{
                    candidate=PairSix.clean(entered).length()==6?
                        PairSix.pair(entered,check->runOnUiThread(()->{
                            if(!closed&&match==session)
                                state.setText("Verify "+check+". Compare it with Windows, then select Allow only if they match.");
                        }),()->closed||match!=session):Laptop.resolveCode(entered);
                }
                if(error==null&&candidate!=null){
                    Laptop.Result response=candidate.status();
                    if(!response.ok)
                        error=saved?"Laptop refused the saved link. Check Windows or forget the link and pair again.":response.message;
                    else if(!saved&&scanned&&candidate.isTrusted()&&!closed&&match==session){
                        try{
                            activeId=RememberedLaptop.save(owner,entered);
                            rows=RememberedLaptop.list(owner);
                        }catch(Exception storage){statusNote="Connected. Could not remember this laptop securely.";}
                    }
                }
            }catch(PairSix.PairError e){error=e.getMessage();}
            catch(IllegalArgumentException e){error="Invalid code. Enter the laptop code again or scan its QR.";}
            catch(Exception e){error=saved?"Remembered laptop not reachable. Check FRIDAY and the private connection, then tap the laptop again.":explain(e);}
            final String outcome=error, note=statusNote, deviceId=activeId;
            final Laptop proposed=candidate;
            final RememberedLaptop.Row[] updated=rows;
            runOnUiThread(()->{
                if(closed||match!=session)return;
                busy=false;
                laptop=outcome==null?proposed:null;
                rememberedActiveId=laptop!=null?deviceId:null;
                if(updated!=null)setRememberedRows(updated);
                if(saved)rememberedStates.put(rememberedId,laptop==null?"Not reachable":"Connected");
                state.setText(laptop==null?outcome:note!=null?note:
                    laptop.isTrusted()?"Connected | remembered laptop":
                    laptop.isMesh()?"Connected | private internet link":"Connected | local network");
                if(laptop!=null&&!saved)showSection(1);
                refresh();
            });
        });
    }
    private void forgetRemembered(String id) {
        if(closed||busy)return;
        if(laptop!=null&&laptop.isTrusted()&&(id==null||id.equals(rememberedActiveId)))disconnect();
        final int match=++session;
        final android.content.Context owner=getApplicationContext();
        busy=true;
        refresh();
        io.execute(()->{
            RememberedLaptop.Row[] rows=null;
            boolean removed=false;
            try{RememberedLaptop.forget(owner,id);rows=RememberedLaptop.list(owner);removed=true;}catch(Exception ignored){}
            final RememberedLaptop.Row[] update=rows;
            final boolean ok=removed;
            runOnUiThread(()->{
                if(closed||match!=session)return;
                busy=false;
                if(ok){setRememberedRows(update);if(id==null)rememberedStates.clear();else rememberedStates.remove(id);}
                state.setText(ok?"Remembered laptop removed from this phone.":"Could not remove the saved link. Try Forget again.");
                refresh();
            });
        });
    }
    private void renderRemembered() {
        rememberedCard.setVisibility(rememberedRows.length==0&&!rememberedUnavailable?View.GONE:View.VISIBLE);
        rememberedList.removeAllViews();
        if(rememberedUnavailable){
            add(rememberedList,label("Android could not unlock the saved laptop list.",14,SOFT),8);
            Button reset=button("Remove saved links",false,v->forgetRemembered(null));
            reset.setEnabled(!busy);add(rememberedList,reset,7);
            return;
        }
        for(RememberedLaptop.Row item:rememberedRows){
            boolean connected=item.id.equals(rememberedActiveId);
            String last=connected?"Connected":rememberedStates.getOrDefault(item.id,"Saved");
            LinearLayout actions=row(rememberedList,8);
            Button connect=button(item.label+" | "+last,true,v->connectRemembered(item));
            connect.setContentDescription(item.label+", "+last+(connected?"":", tap to connect"));
            connect.setEnabled(!busy&&!connected);
            actions.addView(connect,new LinearLayout.LayoutParams(0,-2,1f));
            Button forget=button("Forget",false,v->forgetRemembered(item.id));
            forget.setContentDescription("Forget "+item.label+" on this phone");
            forget.setEnabled(!busy);
            LinearLayout.LayoutParams fp=new LinearLayout.LayoutParams(-2,-2);
            fp.leftMargin=dp(7);actions.addView(forget,fp);
        }
    }
    private final PhoneFolder phoneFolder=new PhoneFolder();
    private Laptop previewTarget;
    private String previewNonce;

    private void requestPhonePreview() {
        Laptop target=laptop;
        if(target==null||closed||busy||previewTarget!=null)return;
        io.execute(()->{
            String nonce;
            try{nonce=PhonePreviewService.ready(target);}catch(Exception e){nonce=null;}
            final String verified=nonce;
            runOnUiThread(()->{
                if(closed||laptop!=target||previewTarget!=null)return;
                if(verified==null){
                    android.widget.Toast.makeText(this,"Open View phone screen in FRIDAY on Windows first.",android.widget.Toast.LENGTH_LONG).show();
                    return;
                }
                android.media.projection.MediaProjectionManager manager=getSystemService(android.media.projection.MediaProjectionManager.class);
                if(manager==null)return;
                previewTarget=target;previewNonce=verified;
                try{startActivityForResult(manager.createScreenCaptureIntent(),6193);}
                catch(RuntimeException e){previewTarget=null;previewNonce=null;}
            });
        });
    }

    private void clearPhoneTools(){
        previewTarget=null;previewNonce=null;phoneFolder.clear();PhonePreviewService.stop(this);
    }

    private void disconnect() {
        clearPhoneTools();
        closeDesktop(); closeChat(); closeFiles();
        ++session;
        if(rememberedActiveId!=null)rememberedStates.put(rememberedActiveId,"Saved");
        rememberedActiveId=null;
        laptop = null;
        busy = false;
        code.setText("");
        result.setText("");
        state.setText("Disconnected");
        refresh();
    }

    private void send() {
        final Laptop target = laptop;
        if (target == null || busy || listening) return;
        final String words = command.getText().toString().trim();
        if (words.isEmpty()) { result.setText("Say or type a command first."); return; }
        final int match = session;
        busy = true;
        resultTone=SOFT;result.setTextColor(AppAppearance.color(this,resultTone));
        result.setText("Sending…");
        refresh();
        io.execute(() -> {
            Laptop.Result response;
            try { response = target.command(words); }
            catch (Exception e) { response = new Laptop.Result(false, "No confirmation received. Check the laptop before retrying. " + explain(e)); }
            final Laptop.Result outcome = response;
            runOnUiThread(() -> {
                if (closed || match != session) return;
                busy = false;
                resultTone=outcome.ok?MINT:WARN;result.setTextColor(AppAppearance.color(this,resultTone));
                result.setText(outcome.message);
                refresh();
            });
        });
    }

    private static String explain(Exception e) {
        if (e instanceof SSLException) return "Couldn’t verify the laptop. Copy its current pairing code.";
        return "Check that the laptop app is running and both devices are on the same Wi-Fi.";
    }

    private void speak() {
        if (listening) { stopSpeech(); hint.setText("Listening stopped."); return; }
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
            hint.setText("Offline voice recognition is unavailable. You can still type commands.");
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
            return;
        }
        listen();
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] grants) {
        super.onRequestPermissionsResult(req, perms, grants);
        if(req==ChatCallPanel.MIC_REQUEST){
            if(chatPanel!=null)chatPanel.microphonePermission(grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED);
            return;
        }
        if(req==3){
            if(grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED)scanPairing();
            else state.setText("Camera access was not granted. You can still enter the code.");
            return;
        }
        if (req != 1) return;
        if (grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED && hasWindowFocus()) listen();
        else hint.setText("Tap the mic to speak, or type a command.");
    }

    private void listen() {
        if (closed || listening) return;
        try {
            final SpeechRecognizer current = SpeechRecognizer.createOnDeviceSpeechRecognizer(this);
            speech = current;
            current.setRecognitionListener(new RecognitionListener() {
                public void onReadyForSpeech(Bundle params) { if (speech == current) hint.setText("Listening offline…"); }
                public void onBeginningOfSpeech() { }
                public void onRmsChanged(float rms) { }
                public void onBufferReceived(byte[] data) { }
                public void onEndOfSpeech() { if (speech == current) hint.setText("Recognizing…"); }
                public void onPartialResults(Bundle data) { }
                public void onEvent(int type, Bundle data) { }
                public void onError(int error) {
                    if (speech != current) return;
                    stopSpeech();
                    hint.setText("No offline transcript. Try again or type a command. An offline English model may be needed.");
                }
                public void onResults(Bundle data) {
                    if (speech != current) return;
                    ArrayList<String> words = data == null ? null : data.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    stopSpeech();
                    if (words == null || words.isEmpty()) { hint.setText("No speech recognized. Try again or type a command."); return; }
                    command.setText(words.get(0));
                    command.setSelection(command.length());
                    hint.setText("Review the transcript, then tap Send command.");
                }
            });
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN");
            intent.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
            intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            listening = true;
            refresh();
            hint.setText("Starting offline recognition…");
            current.startListening(intent);
        } catch (RuntimeException e) {
            stopSpeech();
            hint.setText("Offline voice recognition could not start. Type a command instead.");
        }
    }

    private void stopSpeech() {
        SpeechRecognizer old = speech;
        speech = null;
        listening = false;
        if (old != null) { old.cancel(); old.destroy(); }
        refresh();
    }

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        applyAppearance();
        if (panel != null && panel.isShowing()) panel.reflow(config);
    }

    private void applyAppearance() {

        AppAppearance.apply(getWindow());
        if(panel!=null&&panel.isShowing())AppAppearance.apply(panel.getWindow());
        if(filesPanel!=null&&filesPanel.isShowing())AppAppearance.apply(filesPanel.getWindow());
        if(chatPanel!=null&&chatPanel.isShowing())AppAppearance.apply(chatPanel.getWindow());
    }

    void openDesktopFromUi() {
        if(closed||busy)return;
        closeChat(); if(laptop==null)return;
        if(panel!=null&&panel.isShowing())return;
        if(listening)stopSpeech();
        panel=new DesktopPanel(this,laptop,this::openChat,this::openVoiceFromDesktop,()->showSection(2));panel.setOwnerActivity(this);panel.show();AppAppearance.apply(panel.getWindow());
    }
    private void openTransfersFromUi() {
        openFilesFromUi();
        if(filesPanel!=null&&filesPanel.isShowing())filesPanel.openTransfers();
    }

    private void openVoiceFromDesktop() {
        openChat();
        if(chatPanel!=null&&chatPanel.isShowing())chatPanel.openVoice();
    }

    void openFilesFromUi() {
        if(closed||busy)return;
        closeChat(); if(laptop==null)return;
        if(filesPanel!=null&&filesPanel.isShowing())return;
        if(listening)stopSpeech();
        filesPanel=new FilesPanel(this,laptop);filesPanel.setOwnerActivity(this);filesPanel.show();AppAppearance.apply(filesPanel.getWindow());
    }
    private void closeFiles() {
        FilesPanel old=filesPanel;filesPanel=null;
        if(old!=null&&old.isShowing())old.dismiss();
    }
    private void closeDesktop() {
        DesktopPanel open = panel;
        panel = null;
        if (open != null && open.isShowing()) open.dismiss();
    }

    private void openChat() {
        if(closed||isFinishing()||busy||(chatPanel!=null&&chatPanel.isShowing()))return;
        if(listening)stopSpeech();
        chatPanel=new ChatCallPanel(this,laptop);
        chatPanel.setOwnerActivity(this);chatPanel.show();AppAppearance.apply(chatPanel.getWindow());
    }
    private void closeChat() {
        ChatCallPanel old=chatPanel;
        chatPanel=null;
        if(old!=null&&old.isShowing())old.dismiss();
    }
    @Override protected void onStop() {
        super.onStop();
        closeDesktop(); if(chatPanel!=null)chatPanel.pauseForBackground();
        if (listening) { stopSpeech(); hint.setText("Tap the mic to start listening."); }
    }

    @Override protected void onDestroy() {
        clearPhoneTools();
        closed = true;
        closeDesktop(); closeChat(); closeFiles();
        stopSpeech();
        laptop = null;
        io.shutdownNow();
        super.onDestroy();
    }

    private void refresh() {
        state.setTextColor(AppAppearance.color(this,laptop==null?SOFT:MINT));
        fileButton.setEnabled(!busy&&laptop!=null);fileButton.setAlpha(fileButton.isEnabled()?1f:.45f);
        chat.setEnabled(!busy); chat.setAlpha(chat.isEnabled()?1f:.45f);
        scan.setEnabled(!busy && laptop == null); scan.setVisibility(laptop==null?View.VISIBLE:View.GONE);
        boolean paired = laptop != null;
        boolean knownLaptop=rememberedRows.length>0;
        renderRemembered();
        homeState.setText(paired ? (laptop.isMesh()?"Paired via private internet link":"Paired via local network") : (knownLaptop?"Remembered laptop available. Tap Manage connection.":"Not paired"));
        remoteState.setText(paired ? (laptop.isMesh()?"Paired via private internet link":"Paired via local network") : "Waiting for laptop");
        deviceTitle.setText(paired?"Connected devices":"Connect your devices");
        pairEntry.setVisibility(paired?View.GONE:View.VISIBLE);
        pairGuide.setVisibility(paired?View.GONE:View.VISIBLE);
        desktopAction.setEnabled(!busy && paired);
        desktopAction.setAlpha(desktopAction.isEnabled()?1f:.45f);
        pair.setEnabled(!busy && !paired);
        code.setEnabled(!busy && laptop == null);
        disconnect.setVisibility(laptop == null ? View.GONE : View.VISIBLE);
        disconnect.setEnabled(!busy);
        mic.setText(listening ? "Cancel listening" : "Tap to speak");
        mic.setEnabled(!busy);
        send.setEnabled(laptop != null && !busy && !listening);
        for (Button button : new Button[]{pair, mic, send}) button.setAlpha(button.isEnabled() ? 1f : .45f);
    }

    private int dp(int px) { return Math.round(px * getResources().getDisplayMetrics().density); }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        AppAppearance.bind(view,p->view.setBackground(shape(p.map(CARD),23))); view.setElevation(dp(2));
        view.setPadding(dp(16), dp(15), dp(16), dp(15));
        add(parent, view, 16);
        return view;
    }

    private void add(LinearLayout parent, View child, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(top);
        parent.addView(child, p);
    }

    private GradientDrawable gradient(int a,int b,int c) {
        GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{a,b,c});
        g.setCornerRadius(dp(20));
        return g;
    }
    private GradientDrawable shape(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    private TextView label(String value, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(sp);
        AppAppearance.bind(t,p->t.setTextColor(p.map(color)));
        return t;
    }

    private EditText field(String placeholder, int type, int max) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setInputType(type);
        e.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_ACTION_DONE);
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});
        e.setSaveEnabled(false);
        e.setHint(placeholder);
        AppAppearance.bind(e,p->{e.setTextColor(p.map(TEXT));e.setHintTextColor(p.map(SOFT));e.setBackground(shape(p.map(BG),9));});

        e.setTextSize(15);

        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        e.setMinHeight(dp(48));
        return e;
    }

    private Button button(String title, boolean strong, View.OnClickListener l) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(title);
        b.setTextSize(15);
        b.setTypeface(null,Typeface.BOLD);
        b.setMinHeight(dp(48));
        AppAppearance.bind(b,p->{b.setTextColor(strong?Color.WHITE:p.map(TEXT));b.setBackground(strong?gradient(0xff087c82,0xff2063a2,0xff5154b7):shape(p.map(0xffeaf0fa),22));}); b.setPadding(dp(12),dp(5),dp(12),dp(5));
        b.setOnClickListener(l);
        return b;
    }
}
