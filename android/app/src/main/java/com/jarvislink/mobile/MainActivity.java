package com.jarvislink.mobile;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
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
    private TextView state, result, hint; private Button appearanceButton; private int resultTone=MINT;
    private Button pair, disconnect, mic, send, live, scan, chat, fileButton; private DesktopPanel panel; private FilesPanel filesPanel; private ChatCallPanel chatPanel;

    @Override public void onCreate(Bundle saved) {
        setTheme(AppAppearance.activityTheme(this));
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        ScrollView scroll = new ScrollView(this);
        AppAppearance.bind(scroll,p->scroll.setBackground(gradient(p.map(0xffedf2ff),p.map(0xfffbfbff),p.map(0xffe1f8f4))));
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets a = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
            v.setPadding(a.left, a.top, a.right, a.bottom);
            return insets;
        });
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(22), dp(20), dp(22), dp(28));
        body.setFocusableInTouchMode(true);
        scroll.addView(body);
        setContentView(scroll);
        body.requestFocus();

        TextView eyebrow = label("FRIDAY  /  CONNECTION CENTER", 12, MINT);
        eyebrow.setLetterSpacing(.14f);
        body.addView(eyebrow);
        TextView title = label("Your devices, connected.", 30, TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        LinearLayout hero=card(body);
        AppAppearance.bind(hero,p->hero.setBackground(gradient(p.map(0xffe7e9ff),p.map(0xfff6f8ff),p.map(0xffd5f7f3))));
        TextView orb=label("F",21,Color.WHITE);
        orb.setGravity(android.view.Gravity.CENTER);orb.setTypeface(null,Typeface.BOLD);
        GradientDrawable glow=gradient(0xff41e7dd,0xff496ddd,0xff5344aa);glow.setShape(GradientDrawable.OVAL);
        orb.setBackground(glow);orb.setElevation(dp(4));hero.addView(orb,new LinearLayout.LayoutParams(dp(47),dp(47)));
        LinearLayout.LayoutParams titleMargin=new LinearLayout.LayoutParams(-1,-2);titleMargin.topMargin=dp(12);
        hero.addView(title,titleMargin);
        add(hero,label("Manage your Windows workspace from your phone.",15,TEXT),8);


        LinearLayout pairCard = card(body);
        pairCard.addView(label("Pair your laptop", 20, TEXT));
        state = label("Not connected", 14, SOFT); state.setTypeface(null,Typeface.BOLD); AppAppearance.bind(state,p->{state.setBackground(shape(p.map(0xffecf3fa),20));state.setTextColor(p.map(laptop==null?SOFT:MINT));}); state.setPadding(dp(12),dp(9),dp(12),dp(9));
        state.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(pairCard, state, 6);
        add(pairCard, label("Use your own laptop’s code on trusted home Wi-Fi. Keep the code private.", 14, SOFT), 8);
        code = field("Enter or paste pairing code", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, 240);
        code.setContentDescription("Pairing code from laptop");
        code.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        scan=button("Scan pairing QR",true,v->scanPairing());
        add(pairCard,scan,10);
        add(pairCard, code, 10);
        pair = button("Connect with code", false, v -> pair());
        disconnect = button("Disconnect", false, v -> disconnect());
        add(pairCard, pair, 8);
        add(pairCard, disconnect, 6);

        LinearLayout callCard=card(body);
        callCard.addView(label("FRIDAY chat",20,TEXT));
        add(callCard,label("Ask for a laptop action or start a voice call.",14,SOFT),6);
        chat=button("Open chat",true,v->openChat());
        add(callCard,chat,10);
        LinearLayout desk=card(body);
        desk.addView(label("Laptop controls",20,TEXT));
        add(desk,label("View your primary screen. Turn on touch only when you need it.",14,SOFT),6);
        live=button("Open live desktop",true,v->openDesktopFromUi());
        add(desk,live,8);
        fileButton=button("Browse laptop files",false,v->openFilesFromUi());
        add(desk,fileButton,8);

        LinearLayout preferences=card(body);
        preferences.addView(label("Appearance",20,TEXT));
        add(preferences,label("Choose a theme for FRIDAY.",14,SOFT),6);
        appearanceButton=button("", false, v -> showAppearance());
        add(preferences,appearanceButton,8);
        LinearLayout cmdCard = card(body);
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

        LinearLayout presets = card(body);
        presets.addView(label("Try a command", 19, TEXT));
        add(presets, label("Tapping fills the command box. Nothing runs until you send it.", 14, SOFT), 5);
        for (String name : new String[]{"open notepad", "open calculator", "open youtube", "volume up", "show desktop", "play pause"}) {
            add(presets, button(name, false, v -> {
                command.setText(name);
                command.setSelection(command.length());
                hint.setText("Review the command above and tap Send command.");
            }), 5);
        }
        applyAppearance();
        if(saved==null)body.post(()->openChat());
        refresh();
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
        if(filesPanel!=null&&filesPanel.onPickerResult(request,resultCode,data))return;
        if(request==4&&resultCode==RESULT_OK&&data!=null){
            String scanned=data.getStringExtra("pairing");
            if(scanned!=null&&scanned.length()<=240){code.setText(scanned);pair();}
        }
    }
    private void pair() {
        if (busy || laptop != null) return;
        final String entered = code.getText().toString().trim();
        if (entered.isEmpty()) { state.setText("Enter the code shown in FRIDAY on Windows."); return; }
        code.setText("");
        busy = true;
        final int match = ++session;
        state.setText("Checking the laptop…");
        refresh();
        io.execute(() -> {
            String error = null;
            Laptop candidate = null;
            try {
                candidate = PairSix.clean(entered).length()==6 ?
                    PairSix.pair(entered, check->runOnUiThread(()->{
                        if(!closed&&match==session)
                            state.setText("Verify "+check+". Compare it with Windows, then select Allow only if they match.");
                    }), ()->closed||match!=session) : Laptop.resolveCode(entered);
                Laptop.Result response = candidate.status();
                if (!response.ok) error = response.message;
            } catch (PairSix.PairError e) { error=e.getMessage();
            } catch (IllegalArgumentException e) {
                error = "Invalid code. Enter the laptop code again or scan its QR.";
            } catch (Exception e) { error = explain(e); }
            final String outcome = error;
            final Laptop proposed = candidate;
            runOnUiThread(() -> {
                if (closed || match != session) return;
                busy = false;
                laptop = outcome == null ? proposed : null;
                state.setText(outcome == null ? "Connected | encrypted Wi-Fi" : outcome);
                if(outcome==null)openChat();
                refresh();
            });
        });
    }

    private void disconnect() {
        closeDesktop(); closeChat(); closeFiles();
        ++session;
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

    private void showAppearance() {
        AppAppearance.Mode[] choices=AppAppearance.Mode.values();
        CharSequence[] names=new CharSequence[choices.length];
        for(int i=0;i<choices.length;i++)names[i]=choices[i].display;
        new android.app.AlertDialog.Builder(this,AppAppearance.palette(this).dark
                ? android.R.style.Theme_Material_Dialog_Alert : android.R.style.Theme_Material_Light_Dialog_Alert)
            .setTitle("Appearance")
            .setSingleChoiceItems(names,AppAppearance.read(this).ordinal(),(dialog,index)->{
                AppAppearance.save(this,choices[index]);
                dialog.dismiss();
                applyAppearance();
            })
            .setNegativeButton("Cancel",null).show();
    }

    private void applyAppearance() {
        if(appearanceButton!=null)appearanceButton.setText(AppAppearance.read(this).display);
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
        panel=new DesktopPanel(this,laptop);panel.setOwnerActivity(this);panel.show();AppAppearance.apply(panel.getWindow());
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
        live.setEnabled(!busy && laptop != null); live.setAlpha(live.isEnabled()?1f:.45f); pair.setEnabled(!busy && laptop == null);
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
