package com.jarvislink.mobile;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class ChatCallPanel extends Dialog {
    private static final int LIGHT=0xffeef4ff, SOFT=0xffb6c6df, MINT=0xff76eed6;
    private final Activity owner;
    private final Laptop laptop;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    static final int MIC_REQUEST=4302;
    private final ChatSurface surface;
    private final BundledSpeech input;
    private final EditText composer;

    private final Button call,mic,send;
    private boolean pendingPermission, startingVoice;
    private TextToSpeech tts;
    private volatile boolean closed;
    private volatile int epoch;
    private boolean active,muted,listening,working,speaking,ttsReady,ttsUnavailable;
    private int misses,utterance;
    private String lastAction,speakingId;
    private final Runnable listenNext=this::listen;

    private final Runnable outputTimeout=()->speechDone(speakingId);
    private final Runnable callTimeout=()->{if(active){endCall();bubble(false,"Call ended after 10 minutes. Start it again to keep talking.");}};

    ChatCallPanel(Activity owner,Laptop laptop){
        super(owner,AppAppearance.activityTheme(owner));
        this.owner=owner;this.laptop=laptop;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        Window w=getWindow();
        if(w!=null){w.setDecorFitsSystemWindows(false);w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);}
        input=new BundledSpeech(owner.getApplicationContext());
        surface=new ChatSurface(owner);
        composer=surface.composer;call=surface.call;mic=surface.mic;send=surface.send;
        call.setOnClickListener(v->{surface.showVoice(true);if(!active)startCall();});
        mic.setOnClickListener(v->toggleMicrophone());
        surface.setVoiceActions(()->{if(active)toggleMicrophone();else startCall();},()->{if(active)endCall();});
        send.setOnClickListener(v->typed());
        composer.setOnEditorActionListener((v,a,e)->{
            if(a!=EditorInfo.IME_ACTION_SEND)return false;typed();return true;
        });
        surface.setup.setOnClickListener(v->dismiss());
        surface.root.setFocusableInTouchMode(true);setContentView(surface.root);surface.root.requestFocus();
        refresh();
    }
    private void bubble(boolean user,String words){
        if(!closed)surface.bubble(user,words);
    }
    private void refresh(){
        if(closed)return;
        surface.updateStatus(laptop!=null,active,muted,working,speaking,listening);
    }
    @Override protected void onStart(){
        super.onStart();
        Window window=getWindow();
        if(window!=null){
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,WindowManager.LayoutParams.MATCH_PARENT);
            window.setStatusBarColor(android.graphics.Color.TRANSPARENT);
            window.setNavigationBarColor(android.graphics.Color.TRANSPARENT);
            AppAppearance.apply(window);
        }
    }
    void openVoice(){if(!closed)surface.showVoice(true);}
    private void toggleMicrophone(){
        if(!active||closed)return;
        muted=!muted;misses=0;
        if(muted)stopInput();else arm(150);
        refresh();
    }
    private void typed(){
        if(closed||working)return;String text=composer.getText().toString().trim();
        if(!text.isEmpty()){composer.setText("");submit(text);}
    }
    private void startCall(){
        if(closed||working||active||pendingPermission)return;
        if(owner.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            pendingPermission=true;
            owner.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},MIC_REQUEST);
            return;
        }
        activateCall();
    }
    void microphonePermission(boolean granted){
        if(!pendingPermission||closed)return;
        pendingPermission=false;
        if(!granted){bubble(false,"Microphone permission is off. Allow it in Android Settings to start a voice call.");return;}
        ui.postDelayed(()->{if(!closed&&isShowing())activateCall();},300);
    }
    private void activateCall(){
        if(closed||active||!isShowing())return;
        active=true;muted=false;misses=0;ui.removeCallbacks(callTimeout);ui.postDelayed(callTimeout,600000);
        if(tts==null&&!ttsUnavailable)
            tts=new TextToSpeech(owner.getApplicationContext(),result->ui.post(()->configureVoice(result)));
        refresh();arm(50);
    }
    void pauseForBackground(){
        if(!closed&&active)endCall();
    }
    private void configureVoice(int result){
        if(closed||tts==null)return;
        if(result==TextToSpeech.SUCCESS)try{
            Voice best=null;int rank=0;Set<Voice> voices=tts.getVoices();
            if(voices!=null)for(Voice v:voices){
                Locale lng=v.getLocale();if(lng==null||!"en".equals(lng.getLanguage())||v.isNetworkConnectionRequired())continue;
                if(v.getFeatures()!=null&&v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))continue;
                int score="IN".equals(lng.getCountry())?3:"US".equals(lng.getCountry())?2:1;
                if(score>rank){best=v;rank=score;}
            }
            if(best!=null&&tts.setVoice(best)==TextToSpeech.SUCCESS){
                tts.setSpeechRate(1.02f);ttsReady=true;
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener(){
                    public void onStart(String id){}
                    public void onDone(String id){ui.post(()->speechDone(id));}
                    @SuppressWarnings("deprecation") public void onError(String id){ui.post(()->speechDone(id));}
                });
            }
        }catch(RuntimeException ignored){}
        ttsUnavailable=!ttsReady;
    }
    private void arm(int delay){
        ui.removeCallbacks(listenNext);
        if(active&&!muted&&!working&&!speaking&&!startingVoice&&!listening&&!closed)ui.postDelayed(listenNext,delay);
    }
    private void listen(){
        if(closed||!active||muted||working||speaking||listening||startingVoice||!isShowing())return;
        startingVoice=true;refresh();
        input.start(new BundledSpeech.Listener(){
            public void ready(){
                if(closed||!active||muted)return;
                startingVoice=false;listening=true;refresh();
            }
            public void result(String heard){
                if(closed||!active||muted||(!listening&&!startingVoice))return;
                stopInput();misses=0;
                String words=heard==null?"":heard.trim();
                if(words.isEmpty()){voiceTimeout();return;}
                if(words.length()>280){reply("That was too long. Try a shorter request.");return;}
                submit(words);
            }
            public void error(String reason){
                stopInput();
                if(!active||closed)return;
                muted=true;
                bubble(false,(reason==null||reason.isBlank()?"The microphone couldn't start.":reason)+" You can type or unmute to try again.");
                refresh();
            }
            public void timeout(){
                if(closed||!active||muted)return;
                stopInput();voiceTimeout();
            }
        });
    }
    private void voiceTimeout(){
        if(!active||muted||closed||speaking||working)return;
        if(++misses<2){arm(300);refresh();return;}
        muted=true;bubble(false,"Listening paused after silence. Tap the microphone to continue.");refresh();
    }
    private void stopInput(){
        ui.removeCallbacks(listenNext);
        startingVoice=false;listening=false;
        input.stop();
    }
    private void stopOutput(){
        ui.removeCallbacks(outputTimeout);boolean wasSpeaking=speaking;speaking=false;speakingId=null;
        if(wasSpeaking&&tts!=null)try{tts.stop();}catch(RuntimeException ignored){}
    }
    private void speechDone(String id){
        if(id==null||!id.equals(speakingId))return;stopOutput();refresh();arm(400);
    }
    private void endCall(){
        active=false;muted=false;epoch++;ui.removeCallbacks(callTimeout);stopInput();stopOutput();refresh();
    }
    private void reply(String words){
        bubble(false,words);refresh();if(!active||closed)return;
        stopInput();stopOutput();
        if(!ttsReady||tts==null){arm(350);return;}
        speaking=true;speakingId="friday-"+(++utterance);refresh();
        try{if(tts.speak(words,TextToSpeech.QUEUE_FLUSH,null,speakingId)==TextToSpeech.SUCCESS){ui.postDelayed(outputTimeout,18000);return;}}catch(RuntimeException ignored){}
        speechDone(speakingId);
    }
    private void submit(String words){
        if(closed||working)return;
        stopInput();stopOutput();bubble(true,words);
        VoiceTurn.Choice choice=VoiceTurn.interpret(words,lastAction,active);
        if(choice.hangUp){endCall();bubble(false,choice.reply);return;}
        if(choice.reply!=null){reply(choice.reply);return;}
        if(laptop==null){reply("Connect your laptop from the top-right button before sending commands.");return;}
        working=true;refresh();final int turn=++epoch;
        io.execute(()->{
            ArrayList<String> accepted=new ArrayList<>();String detail=null;
            for(String action:choice.actions){
                if(closed||turn!=epoch)break;
                try{
                    Laptop.Result r=action.equals("@status")?laptop.status():laptop.command(action);
                    if(!r.ok){detail=r.message;break;}
                    if(action.equals("@status"))detail=r.message;else accepted.add(action);
                }catch(Exception e){detail="I couldn't verify the laptop response. Check the connection before retrying.";break;}
            }
            final String suffix=detail;
            ui.post(()->{
                if(closed)return;
                working=false;
                if(turn!=epoch){refresh();return;}
                if(!accepted.isEmpty())lastAction=accepted.get(accepted.size()-1);
                String text=accepted.isEmpty()?"":"Windows accepted: "+String.join("; ",accepted)+".";
                reply((text+" "+(suffix==null?"":suffix)).trim());
            });
        });
    }
    @Override public void dismiss(){
        if(!closed){
            closed=true;epoch++;active=false;
            stopInput();stopOutput();ui.removeCallbacksAndMessages(null);io.shutdownNow();
            if(tts!=null){tts.shutdown();tts=null;}
            input.close(); surface.messages.removeAllViews();lastAction=null;
        }
        super.dismiss();
    }
}
