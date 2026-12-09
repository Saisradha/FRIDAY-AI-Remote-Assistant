package com.jarvislink.mobile;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Typeface;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONObject;

/** User-selected file transfers over the existing paired, pinned TLS connection. */
final class FilesPanel extends Dialog {
    private static final int PICK_UPLOAD=4311,PICK_DOWNLOAD=4312,PICK_OFFER=4313;
    private static final long MAX_FILE=512L*1024*1024;
    private static final int META_TIMEOUT=10000, TRANSFER_TIMEOUT=16000, JSON_LIMIT=2*1024*1024;
    private static final int FG=0xff142440,DIM=0xff51627b,ACCENT=0xff086e68;
    private final Activity owner;
    private final Laptop laptop;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final LinearLayout rows;
    private final ScrollView scroll;
    private final TextView location,status,heading;
    private final LinearLayout browserTools,transferRows;
    private final ScrollView transferScroll;
    private final Button explore,history,phone;
    private static final java.util.WeakHashMap<Laptop,ArrayList<Transfer>> SESSION_TRANSFERS=new java.util.WeakHashMap<>();
    private final ArrayList<Transfer> transfers;
    private Transfer transfer;
    private ProgressBar activeTransferProgress;
    private TextView activeTransferDetail;
    private boolean transfersVisible;
    private final Button up,upload;
    private volatile boolean closed;
    private volatile int generation;
    private volatile HttpsURLConnection active;
    private final Object networkLock=new Object();
    private boolean working;
    private String drive,relative="";
    private int pendingRequest;
    private String pendingDrive,pendingPath,pendingName;
    private long lastProgress;

    FilesPanel(Activity activity,Laptop laptop){
        super(activity,AppAppearance.activityTheme(activity));
        this.owner=activity;this.laptop=laptop;
        transfers=SESSION_TRANSFERS.computeIfAbsent(laptop,unused->new ArrayList<>());
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        Window w=getWindow(); if(w!=null) w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout body=new LinearLayout(owner);
        body.setOrientation(LinearLayout.VERTICAL);
        AppAppearance.bind(body,p->body.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                p.dark?new int[]{0xff102136,0xff12172d,0xff211b3e}:new int[]{0xffe9faff,0xfff8f9ff,0xffeee8f9})));
        body.setOnApplyWindowInsetsListener((v,insets)->{
            if(Build.VERSION.SDK_INT>=30){
                android.graphics.Insets i=insets.getInsets(WindowInsets.Type.systemBars());
                v.setPadding(i.left+dp(17),i.top+dp(12),i.right+dp(17),i.bottom+dp(13));
            }
            return insets;
        });
        LinearLayout header=new LinearLayout(owner);header.setGravity(Gravity.CENTER_VERTICAL);
        TextView mark=label("\u221e",31,ACCENT);mark.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        header.addView(mark,new LinearLayout.LayoutParams(dp(45),-2));
        TextView brand=label("FRIDAY",20,FG);brand.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        header.addView(brand,new LinearLayout.LayoutParams(0,-2,1));
        Button close=button("\u00d7",false);close.setTextSize(24);close.setContentDescription("Close laptop files");
        close.setOnClickListener(v->dismiss());header.addView(close,new LinearLayout.LayoutParams(dp(52),dp(48)));
        body.addView(header);
        heading=label("File Explorer",25,FG);heading.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        heading.setPadding(dp(1),dp(16),dp(1),dp(13));body.addView(heading);
        LinearLayout tabs=new LinearLayout(owner);tabs.setPadding(dp(4),dp(2),dp(4),dp(2));
        surface(tabs,18,0xffe8effc,0xffd8e4f3);
        explore=button("File Explorer",true);explore.setOnClickListener(v->showTransfers(false));
        history=button("Transfers",false);history.setOnClickListener(v->showTransfers(true));
        tabs.addView(explore,new LinearLayout.LayoutParams(0,dp(45),1));
        tabs.addView(history,new LinearLayout.LayoutParams(0,dp(45),1));
        body.addView(tabs);

        browserTools=new LinearLayout(owner);browserTools.setOrientation(LinearLayout.VERTICAL);
        LinearLayout devices=new LinearLayout(owner);devices.setPadding(dp(3),dp(3),dp(3),dp(3));
        surface(devices,16,0xffe8effc,0xffd8e4f3);
        Button laptopHome=button("Laptop",true);laptopHome.setContentDescription("Browse laptop drives");
        laptopHome.setOnClickListener(v->loadRoots());
        phone=button("Phone files",false);phone.setContentDescription("Choose a phone file to upload here");
        phone.setOnClickListener(v->selectUpload());
        devices.addView(laptopHome,new LinearLayout.LayoutParams(0,dp(46),1));
        devices.addView(phone,new LinearLayout.LayoutParams(0,dp(46),1));
        LinearLayout.LayoutParams controls=new LinearLayout.LayoutParams(-1,-2);controls.topMargin=dp(12);
        browserTools.addView(devices,controls);
        Button incoming=button("Incoming from laptop",false);
        incoming.setOnClickListener(v->loadOffers());
        browserTools.addView(incoming,new LinearLayout.LayoutParams(-1,dp(46)));
        LinearLayout path=new LinearLayout(owner);path.setGravity(Gravity.CENTER_VERTICAL);path.setPadding(dp(11),0,dp(3),0);
        surface(path,14,0xfaffffff,0xffd8e4f3);
        TextView pathMark=label("\u203a",19,ACCENT);pathMark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);path.addView(pathMark);
        location=label("Laptop drives",14,FG);location.setSingleLine(true);
        location.setEllipsize(android.text.TextUtils.TruncateAt.START);location.setPadding(dp(10),0,dp(5),0);
        path.addView(location,new LinearLayout.LayoutParams(0,-2,1));
        up=button("Up",false);up.setOnClickListener(v->goUp());path.addView(up);
        LinearLayout.LayoutParams breadcrumb=new LinearLayout.LayoutParams(-1,-2);breadcrumb.topMargin=dp(9);
        browserTools.addView(path,breadcrumb);body.addView(browserTools);
        status=label("",13,DIM);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setPadding(dp(3),dp(9),dp(3),dp(9));body.addView(status);
        scroll=new ScrollView(owner);scroll.setFillViewport(true);scroll.setClipToPadding(false);
        scroll.setPadding(0,0,0,dp(4));
        rows=new LinearLayout(owner);rows.setOrientation(LinearLayout.VERTICAL);scroll.addView(rows);
        body.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        transferScroll=new ScrollView(owner);transferScroll.setFillViewport(true);
        transferRows=new LinearLayout(owner);transferRows.setOrientation(LinearLayout.VERTICAL);transferScroll.addView(transferRows);
        body.addView(transferScroll,new LinearLayout.LayoutParams(-1,0,1));
        upload=button("Upload from phone",true);upload.setOnClickListener(v->selectUpload());
        AppAppearance.bind(upload,p->{
            GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                p.dark?new int[]{0xff1a555c,0xff293773,0xff4a316e}:new int[]{0xffb5f7ef,0xffd3e7fe,0xffded0fa});
            g.setCornerRadius(dp(22));g.setStroke(dp(1),p.dark?0xff425e80:0xffc0d9ed);
            upload.setBackgroundTintList(null);upload.setBackground(g);upload.setTextColor(p.ink());
        });
        body.addView(upload,new LinearLayout.LayoutParams(-1,dp(49)));
        setContentView(body);
        AppAppearance.apply(w);
        showTransfers(false);loadRoots();
    }

    private int dp(float n){return Math.round(n*getContext().getResources().getDisplayMetrics().density);}
    private TextView label(String words,int sp,int color){
        TextView v=new TextView(owner);v.setText(words);v.setTextSize(sp);AppAppearance.bind(v,p->v.setTextColor(p.map(color)));return v;
    }
    private Button button(String words,boolean primary){
        Button b=new Button(owner);b.setText(words);b.setAllCaps(false);b.setMinHeight(dp(47));
        b.setTypeface(null,android.graphics.Typeface.BOLD);
        AppAppearance.bind(b,p->{b.setTextColor(primary?android.graphics.Color.WHITE:p.ink());b.setBackgroundTintList(ColorStateList.valueOf(primary?p.button():p.buttonOutline()));});
        return b;
    }
    private void surface(View v,int radius,int fill,int stroke){
        AppAppearance.bind(v,p->{
            GradientDrawable bg=new GradientDrawable();bg.setColor(p.map(fill));
            bg.setStroke(dp(1),p.map(stroke));bg.setCornerRadius(dp(radius));v.setBackground(bg);
        });
    }
    void openTransfers(){if(!closed)showTransfers(true);}
    private void showTransfers(boolean show){
        transfersVisible=show;
        heading.setText(show?"File Transfers":"File Explorer");
        browserTools.setVisibility(show?View.GONE:View.VISIBLE);
        scroll.setVisibility(show?View.GONE:View.VISIBLE);
        transferScroll.setVisibility(show?View.VISIBLE:View.GONE);
        upload.setVisibility(show?View.GONE:View.VISIBLE);
        styleTab(explore,!show);styleTab(history,show);
        explore.setSelected(!show);history.setSelected(show);
        if(show)renderTransfers();refresh();
    }
    private void styleTab(Button tab,boolean selected){
        AppAppearance.Palette p=AppAppearance.palette(owner);
        tab.setTextColor(selected?p.map(0xff086e68):p.soft());
        tab.setBackgroundTintList(ColorStateList.valueOf(selected?p.map(0xffd5f7f3):p.buttonOutline()));
    }
    private void renderTransfers(){
        transferRows.removeAllViews();activeTransferProgress=null;activeTransferDetail=null;
        if(transfers.isEmpty()){
            TextView empty=label("No transfers this session. Upload a phone file or save one from your laptop to get started.",15,DIM);
            empty.setPadding(dp(13),dp(13),dp(13),dp(13));
            surface(empty,16,0xfaffffff,0xffd8e4f3);transferRows.addView(empty);return;
        }
        for(Transfer t:transfers){
            LinearLayout card=new LinearLayout(owner);card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(12),dp(11),dp(12),dp(11));surface(card,18,0xfaffffff,0xffd8e4f3);
            LinearLayout line=new LinearLayout(owner);line.setGravity(Gravity.CENTER_VERTICAL);
            Icon icon=new Icon(t.upload?"upload":"download",ACCENT);surface(icon,12,0xffd5f7f3,0xffd5f7f3);
            line.addView(icon,new LinearLayout.LayoutParams(dp(41),dp(41)));
            LinearLayout titles=new LinearLayout(owner);titles.setOrientation(LinearLayout.VERTICAL);titles.setPadding(dp(11),0,dp(4),0);
            TextView title=label(t.name,16,FG);title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
            title.setMaxLines(2);title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            TextView detail=label(t.detail,13,DIM);
            titles.addView(title);titles.addView(detail);line.addView(titles,new LinearLayout.LayoutParams(0,-2,1));
            if(t==transfer){
                Button cancel=button("Cancel",false);cancel.setOnClickListener(v->cancelCurrent());line.addView(cancel);
            }
            card.addView(line);
            ProgressBar bar=new ProgressBar(owner,null,android.R.attr.progressBarStyleHorizontal);bar.setMax(100);
            AppAppearance.bind(bar,p->bar.setProgressTintList(ColorStateList.valueOf(p.map(ACCENT))));
            bar.setProgressBackgroundTintList(ColorStateList.valueOf(AppAppearance.color(owner,0xffe1e8ff)));
            bar.setIndeterminate(t==transfer&&t.percent<0);bar.setProgress(Math.max(0,t.percent));
            LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-1,dp(8));bp.topMargin=dp(9);card.addView(bar,bp);
            if(t==transfer){activeTransferProgress=bar;activeTransferDetail=detail;}
            LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.bottomMargin=dp(10);transferRows.addView(card,cp);
        }
    }
    private void refresh(){
        up.setEnabled(!working&&pendingRequest==0&&drive!=null);
        upload.setEnabled(!working&&pendingRequest==0&&drive!=null);
        phone.setEnabled(!working&&pendingRequest==0&&drive!=null);
        upload.setAlpha(upload.isEnabled()?1f:.55f);
    }
    private void startTransfer(String name,boolean upload){
        transfer=new Transfer(name,upload);transfers.add(0,transfer);
        while(transfers.size()>12)transfers.remove(transfers.size()-1);
        showTransfers(true);
    }
    private void finishTransfer(String detail,boolean success){
        if(transfer==null)return;
        transfer.detail=detail;transfer.percent=success?100:Math.max(0,transfer.percent);
        transfer=null;
        if(transfersVisible)renderTransfers();
    }
    private int begin(String description){
        working=true;lastProgress=0;int token=++generation;
        status.setText(description);refresh();return token;
    }
    private boolean current(int token){return !closed&&generation==token&&!Thread.currentThread().isInterrupted();}
    private void ensure(int token){if(!current(token))throw new CancellationException();}
    private void complete(int token,String description,Runnable display){
        ui.post(()->{
            if(!current(token))return;
            working=false;status.setText(description);refresh();if(display!=null)display.run();
        });
    }
    private void cancelCurrent(){
        if(!working||closed)return;
        generation++;working=false;
        disconnectCurrent();finishTransfer("Cancelled",false);status.setText("Cancelled. If an upload had just finished, refresh the folder to check.");
        refresh();
    }
    private void disconnectCurrent(){
        HttpsURLConnection c;
        synchronized(networkLock){c=active;active=null;}
        if(c!=null)new Thread(c::disconnect,"jarvis-file-cancel").start();
    }
    private HttpsURLConnection connect(int token,String endpoint,int timeout)throws Exception{
        ensure(token);
        HttpsURLConnection c=laptop.connection(endpoint,timeout);
        synchronized(networkLock){
            if(!current(token)){c.disconnect();throw new CancellationException();}
            active=c;
        }
        return c;
    }
    private void endNetwork(HttpsURLConnection c){
        if(c==null)return;
        synchronized(networkLock){if(active==c)active=null;}
        c.disconnect();
    }

    private void loadOffers(){
        if(closed||working||pendingRequest!=0)return;
        drive=null;relative="";location.setText("Incoming from laptop");rows.removeAllViews();
        int token=begin("Looking for files offered by Windows.");
        worker.execute(()->{
            try{
                JSONArray raw=metadata(token,"/v1/files/outbox").getJSONArray("offers");
                ArrayList<Entry> offers=new ArrayList<>();
                ArrayList<String> ids=new ArrayList<>();
                for(int i=0;i<raw.length()&&i<8;i++){
                    JSONObject entry=raw.getJSONObject(i);
                    String id=entry.getString("id"),name=entry.getString("name");
                    long size=entry.getLong("size");
                    if(!id.matches("[a-f0-9]{32}")||!validName(name)||size<0||size>MAX_FILE)continue;
                    ids.add(id);offers.add(new Entry(name,false,size));
                }
                complete(token,offers.isEmpty()?"No files offered yet. Use Send to phone in FRIDAY on Windows.":"Tap an offered file to pick where to save it.",()->{
                    for(int i=0;i<offers.size();i++){
                        Entry item=offers.get(i);String id=ids.get(i);
                        row(item.name,bytes(item.size)+"  /  Save to phone","file",()->pickSave(PICK_OFFER,null,id,item));
                    }
                    row("Refresh incoming files","Check for new offers",this::loadOffers);scroll.scrollTo(0,0);
                });
            }catch(Exception e){complete(token,errorMessage(e),()->row("Try again","Check for offered files",this::loadOffers));}
        });
    }
    private void loadRoots(){
        if(closed||working)return;
        drive=null;relative="";location.setText("Laptop drives");rows.removeAllViews();
        int token=begin("Finding drives shared by Windows…");
        worker.execute(()->{
            try{
                JSONArray raw=metadata(token,"/v1/files/roots").getJSONArray("drives");
                ArrayList<Drive> available=new ArrayList<>();
                for(int i=0;i<raw.length()&&i<26;i++){
                    JSONObject d=raw.getJSONObject(i);String id=d.getString("id");
                    if(!id.matches("[A-Z]"))continue;
                    available.add(new Drive(id,d.optString("name",id+":"),d.optLong("total",-1),d.optLong("free",-1)));
                }
                complete(token,available.isEmpty()?"No local drives are currently available.":"Choose a drive.",()->{
                    for(Drive d:available){
                        String caption=d.total>=0&&d.free>=0 ? bytes(d.free)+" free of "+bytes(d.total) : "Local storage";
                        row(d.name,caption,"drive",()->loadDirectory(d.id,"",0,false));
                    }
                    scroll.scrollTo(0,0);
                });
            }catch(Exception e){complete(token,errorMessage(e),()->row("Try again","Find laptop drives",this::loadRoots));}
        });
    }
    private void loadDirectory(String id,String path,long offset,boolean append){
        if(closed||working||pendingRequest!=0)return;
        int token=begin(append?"Loading more…":"Opening folder…");
        worker.execute(()->{
            try{
                String address=endpoint("list",id,path)+(offset>0?"&offset="+offset:"");
                JSONObject json=metadata(token,address);
                JSONArray raw=json.getJSONArray("entries");
                ArrayList<Entry> items=new ArrayList<>();
                for(int i=0;i<raw.length()&&i<1000;i++){
                    JSONObject e=raw.getJSONObject(i);
                    String name=e.getString("name"),type=e.getString("type");
                    if(validName(name)&&("directory".equals(type)||"file".equals(type)))
                        items.add(new Entry(name,"directory".equals(type),e.optLong("size",-1)));
                }
                long next=json.optLong("nextOffset",-1);
                complete(token,items.isEmpty()&&!append?"This folder is empty.":"Tap a folder to open it or a file to save it.",()->{
                    drive=id;relative=path;location.setText(id+":"+(path.isEmpty()?"/":"/"+path));refresh();
                    if(!append){rows.removeAllViews();scroll.scrollTo(0,0);}
                    else if(rows.getChildCount()>0)rows.removeViewAt(rows.getChildCount()-1);
                    for(Entry e:items){
                        String child=join(path,e.name);
                        if(e.directory)row(e.name,"Folder","folder",()->loadDirectory(id,child,0,false));
                        else row(e.name, e.size>=0 ? bytes(e.size)+"  /  Save to phone":"Save to phone","file",
                                ()->selectDownload(id,child,e));
                    }
                    if(!append)row("Refresh folder","Check for new files",()->loadDirectory(id,path,0,false));
                    if(next>offset)row("Load more","More items in this folder",()->loadDirectory(id,path,next,true));
                });
            }catch(Exception e){complete(token,errorMessage(e),null);}
        });
    }
    private void goUp(){
        if(drive==null||working)return;
        if(relative.isEmpty()){loadRoots();return;}
        int slash=relative.lastIndexOf('/');
        loadDirectory(drive,slash<0?"":relative.substring(0,slash),0,false);
    }
    private void row(String primary,String secondary,String type,Runnable tapped){
        LinearLayout card=new LinearLayout(owner);card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(11),dp(8),dp(12),dp(8));card.setMinimumHeight(dp(60));
        surface(card,15,0xfaffffff,0xffd8e4f3);
        boolean file="file".equals(type);
        Icon glyph=new Icon(type,file?0xff5364ae:ACCENT);
        surface(glyph,9,file?0xffe7e9ff:0xffd5f7f3,file?0xffe7e9ff:0xffd5f7f3);
        card.addView(glyph,new LinearLayout.LayoutParams(dp(39),dp(37)));
        LinearLayout words=new LinearLayout(owner);words.setOrientation(LinearLayout.VERTICAL);words.setPadding(dp(11),0,dp(6),0);
        TextView title=label(primary,16,FG),description=label(secondary,13,DIM);
        title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);title.setMaxLines(2);title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        words.addView(title);words.addView(description);card.addView(words,new LinearLayout.LayoutParams(0,-2,1));
        TextView arrow=label("\u203a",22,DIM);arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);card.addView(arrow);
        card.setContentDescription(primary+", "+secondary);card.setFocusable(true);card.setClickable(true);
        card.setOnClickListener(v->{if(!closed&&!working&&pendingRequest==0)tapped.run();});
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(7);rows.addView(card,p);
    }
    private void row(String primary,String secondary,Runnable tapped){row(primary,secondary,"shortcut",tapped);}
    private final class Icon extends View{
        final String type;final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        Icon(String type,int color){super(owner);this.type=type;setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            AppAppearance.bind(this,p->{pen.setColor(p.dark&&color==0xff5364ae?0xffc7ccff:p.map(color));invalidate();});}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);c.save();float scale=Math.min(getWidth(),getHeight())/30f;
            c.translate((getWidth()-24*scale)/2f,(getHeight()-24*scale)/2f);c.scale(scale,scale);
            pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(1.7f);pen.setStrokeCap(Paint.Cap.ROUND);pen.setStrokeJoin(Paint.Join.ROUND);
            Path shape=new Path();
            switch(type){
                case "folder":
                    shape.moveTo(3,7);shape.lineTo(3,19);shape.lineTo(21,19);shape.lineTo(21,8);
                    shape.lineTo(12,8);shape.lineTo(9,5);shape.lineTo(3,5);shape.close();c.drawPath(shape,pen);break;
                case "drive":
                    c.drawRoundRect(3,6,21,18,3,3,pen);c.drawLine(4,13,20,13,pen);c.drawCircle(16,15.5f,0.5f,pen);break;
                case "file":
                    shape.moveTo(6,3);shape.lineTo(15,3);shape.lineTo(19,7);shape.lineTo(19,21);shape.lineTo(6,21);shape.close();
                    c.drawPath(shape,pen);c.drawLine(9,12,16,12,pen);c.drawLine(9,15,16,15,pen);break;
                case "upload": case "download":
                    boolean up=type.equals("upload");
                    c.drawLine(12,4,12,15,pen);
                    c.drawLine(8,up?8:11,12,up?4:15,pen);c.drawLine(16,up?8:11,12,up?4:15,pen);
                    shape.moveTo(4,13);shape.lineTo(4,20);shape.lineTo(20,20);shape.lineTo(20,13);c.drawPath(shape,pen);break;
                default:
                    c.drawLine(5,12,19,12,pen);c.drawLine(15,8,19,12,pen);c.drawLine(15,16,19,12,pen);
            }
            c.restore();
        }
    }
    private void selectUpload(){
        if(drive==null||working||pendingRequest!=0)return;
        Intent picker=new Intent(Intent.ACTION_OPEN_DOCUMENT);picker.setType("*/*");
        picker.addCategory(Intent.CATEGORY_OPENABLE);picker.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        picker.putExtra(Intent.EXTRA_LOCAL_ONLY,true);
        startPicker(PICK_UPLOAD,picker,drive,relative);
    }
    private void selectDownload(String id,String path,Entry file){pickSave(PICK_DOWNLOAD,id,path,file);}
    private void pickSave(int request,String id,String path,Entry file){
        if(working||pendingRequest!=0)return;
        if(file.size>MAX_FILE){status.setText("This file exceeds the 512 MB per-file transfer limit.");return;}
        Intent picker=new Intent(Intent.ACTION_CREATE_DOCUMENT);picker.setType("application/octet-stream");
        picker.addCategory(Intent.CATEGORY_OPENABLE);picker.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        picker.putExtra(Intent.EXTRA_TITLE,file.name);picker.putExtra(Intent.EXTRA_LOCAL_ONLY,true);
        pendingName=file.name;
        startPicker(request,picker,id,path);
    }
    private void startPicker(int req,Intent picker,String id,String path){
        pendingRequest=req;pendingDrive=id;pendingPath=path;refresh();
        try{owner.startActivityForResult(picker,req);}
        catch(RuntimeException e){clearPicker();status.setText("Android could not open the file picker.");}
    }
    private void clearPicker(){pendingRequest=0;pendingDrive=null;pendingPath=null;pendingName=null;refresh();}
    boolean onPickerResult(int request,int result,Intent data){
        if(request!=PICK_UPLOAD&&request!=PICK_DOWNLOAD&&request!=PICK_OFFER)return false;
        if(closed||request!=pendingRequest)return true;
        String id=pendingDrive,path=pendingPath,name=pendingName;clearPicker();
        Uri uri=data==null?null:data.getData();
        if(result!=Activity.RESULT_OK||uri==null){status.setText("No file selected.");return true;}
        if(!"content".equals(uri.getScheme())){status.setText("Choose a file from Android's document picker.");return true;}
        if(request==PICK_UPLOAD)uploadFile(id,path,uri);else if(request==PICK_OFFER)downloadFile("/v1/files/outbox/"+Uri.encode(path),name,uri);else downloadFile(endpoint("download",id,path),name,uri);
        return true;
    }

    private String pickedName(Uri uri)throws IOException{
        try(Cursor c=owner.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(c!=null&&c.moveToFirst()&&!c.isNull(0)){
                String name=c.getString(0);
                if(validName(name))return name;
            }
        }
        throw new IOException("Android didn't provide a Windows-compatible file name.");
    }
    private void uploadFile(String id,String path,Uri uri){
        startTransfer("Selected phone file",true); Transfer item=transfer;
        int token=begin("Preparing the selected upload…");
        worker.execute(()->{
            File staged=null;
            try{
                String name=pickedName(uri);
                ui.post(()->{if(current(token)&&transfer==item){item.name=name;if(transfersVisible)renderTransfers();}});
                staged=File.createTempFile("jarvis-send-",".part",owner.getCacheDir());
                try(InputStream from=owner.getContentResolver().openInputStream(uri); OutputStream to=new FileOutputStream(staged)){
                    if(from==null)throw new IOException("Android couldn't open that file.");
                    transfer(token,from,to,-1,"Preparing upload");
                }
                long size=staged.length();
                HttpsURLConnection c=null;
                try{
                    c=connect(token,endpoint("upload",id,join(path,name)),TRANSFER_TIMEOUT);
                    c.setRequestMethod("POST");c.setDoOutput(true);c.setFixedLengthStreamingMode(size);
                    c.setRequestProperty("Content-Type","application/octet-stream");
                    try(InputStream from=new FileInputStream(staged);OutputStream to=c.getOutputStream()){
                        transfer(token,from,to,size,"Uploading");
                    }
                    ensure(token);int code=c.getResponseCode();
                    if(code!=201)throw responseError(c,code);
                }finally{endNetwork(c);}
                complete(token,"Uploaded "+name+".",()->finishTransfer("Uploaded to laptop",true));
            }catch(Exception e){
                complete(token,errorMessage(e),()->finishTransfer(errorMessage(e),false));
            }finally{if(staged!=null)staged.delete();}
        });
    }
    private void downloadFile(String address,String name,Uri doc){
        startTransfer(name,false);
        int token=begin("Starting download…");
        worker.execute(()->{
            File staged=null;
            try{
                staged=File.createTempFile("jarvis-receive-",".part",owner.getCacheDir());
                HttpsURLConnection c=null;
                try{
                    c=connect(token,address,TRANSFER_TIMEOUT);
                    int code=c.getResponseCode();if(code!=200)throw responseError(c,code);
                    long size=c.getContentLengthLong();
                    if(size<0||size>MAX_FILE)throw new IOException("This file exceeds the download limit or the laptop did not report its size.");
                    try(InputStream from=c.getInputStream();OutputStream to=new FileOutputStream(staged)){
                        if(transfer(token,from,to,size,"Downloading")!=size)throw new IOException("The laptop returned an incomplete file.");
                    }
                }finally{endNetwork(c);}
                ensure(token);
                try(InputStream from=new FileInputStream(staged);OutputStream to=owner.getContentResolver().openOutputStream(doc,"wt")){
                    if(to==null)throw new IOException("Android couldn't save to that location.");
                    transfer(token,from,to,staged.length(),"Saving to phone");
                }
                complete(token,"Saved to the location you selected on your phone.",()->finishTransfer("Saved to phone",true));
            }catch(Exception e){
                complete(token,errorMessage(e),()->finishTransfer(errorMessage(e),false));
            }finally{if(staged!=null)staged.delete();}
        });
    }
    private long transfer(int token,InputStream from,OutputStream to,long expected,String stage)throws IOException{
        byte[] buffer=new byte[65536];long count=0;
        while(true){
            ensure(token);int n=from.read(buffer);if(n==-1)break;if(n==0)continue;
            ensure(token);count+=n;
            if(count>MAX_FILE || (expected>=0&&count>expected))throw new IOException("This file is larger than expected or over the 512 MB limit.");
            to.write(buffer,0,n);
            long now=SystemClock.elapsedRealtime();
            if(now-lastProgress>=300){
                lastProgress=now;long done=count;
                ui.post(()->{
                    if(!current(token))return;
                    String detail=stage+"  /  "+bytes(done)+(expected>=0?" of "+bytes(expected):"");
                    int percent=expected>0?(int)(done*100/expected):-1;
                    if(transfer!=null){transfer.percent=percent;transfer.detail=detail;}
                    if(activeTransferProgress!=null){activeTransferProgress.setIndeterminate(percent<0);if(percent>=0)activeTransferProgress.setProgress(percent);}
                    if(activeTransferDetail!=null)activeTransferDetail.setText(detail);
                    if(!transfersVisible)status.setText(detail);
                });
            }
        }
        ensure(token);if(expected>=0&&count!=expected)throw new IOException("The file did not finish transferring.");
        return count;
    }
    private JSONObject metadata(int token,String path)throws Exception{
        HttpsURLConnection c=null;
        try{
            c=connect(token,path,META_TIMEOUT);
            c.setRequestProperty("Accept","application/json");
            int status=c.getResponseCode();if(status!=200)throw responseError(c,status);
            JSONObject data=readJson(c.getInputStream(),JSON_LIMIT);
            ensure(token);return data;
        }finally{endNetwork(c);}
    }
    private static JSONObject readJson(InputStream input,int limit)throws Exception{
        if(input==null)throw new IOException("Empty response from laptop.");
        try(InputStream in=input;ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] block=new byte[8192];int n;
            while((n=in.read(block))!=-1){
                if(out.size()+n>limit)throw new IOException("The laptop's response was too large.");
                if(n>0)out.write(block,0,n);
            }
            return new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8));
        }
    }
    private static IOException responseError(HttpsURLConnection c,int code){
        if(code==401)return new IOException("Pairing expired. Reconnect the phone and laptop.");
        if(code==403)return new IOException("Start a Windows session with file access enabled, or check permission for this file.");
        if(code==404&&"/v1/files/roots".equals(c.getURL().getPath()))return new IOException("Update Jarvis Link on Windows and enable file access.");
        if(code==409)return new IOException("That name is already in use on Windows. Rename the phone file before uploading.");
        try{
            String detail=readJson(c.getErrorStream(),8192).optString("message","").trim();
            if(!detail.isEmpty()&&detail.length()<=260)return new IOException(detail);
        }catch(Exception ignored){}
        return new IOException("The laptop declined the request (HTTP "+code+").");
    }
    private static String errorMessage(Exception e){
        if(e instanceof java.net.SocketTimeoutException)return "The laptop did not respond in time. Check both devices are still connected.";
        if(e instanceof javax.net.ssl.SSLException)return "The laptop's encrypted session changed. Pair again.";
        if(e.getClass()==IOException.class&&e.getMessage()!=null)return e.getMessage();
        return "This request could not finish. Check the connection and try again.";
    }
    private static boolean validName(String name){
        if(name==null||name.length()>255||name.isEmpty()||name.equals(".")||name.equals("..")||name.endsWith(" ")||name.endsWith("."))return false;
        for(int i=0;i<name.length();i++){
            char c=name.charAt(i);
            if(c<32||c==127||"\\/:*?\"<>|".indexOf(c)>=0)return false;
        }
        return !name.matches("(?i)^(CON|PRN|AUX|NUL|CONIN\\$|CONOUT\\$|(?:COM|LPT)[1-9¹²³])(?:\\..*)?$");
    }
    private static String join(String directory,String name){return directory.isEmpty()?name:directory+"/"+name;}
    private static String endpoint(String action,String drive,String path){
        return "/v1/files/"+action+"?drive="+Uri.encode(drive)+"&path="+Uri.encode(path);
    }
    private static String bytes(long n){
        if(n<1024)return n+" B";
        String[] units={"KB","MB","GB","TB","PB"};double v=n;int i=-1;
        do{v/=1024;i++;}while(v>=1024&&i<units.length-1);
        return String.format(Locale.US,v>=10?"%.0f %s":"%.1f %s",v,units[i]);
    }
    @Override public void dismiss(){
        if(!closed){
            if(transfer!=null){transfer.detail="Cancelled";transfer.percent=Math.max(0,transfer.percent);transfer=null;}
            closed=true;generation++;disconnectCurrent();worker.shutdownNow();ui.removeCallbacksAndMessages(null);
        }
        super.dismiss();
    }
    private static final class Transfer{
        String name,detail="Preparing…";final boolean upload;int percent=-1;
        Transfer(String name,boolean upload){this.name=name;this.upload=upload;}
    }
    private static final class Drive{
        final String id,name;final long total,free;
        Drive(String id,String name,long total,long free){this.id=id;this.name=name;this.total=total;this.free=free;}
    }
    private static final class Entry{
        final String name;final boolean directory;final long size;
        Entry(String name,boolean directory,long size){this.name=name;this.directory=directory;this.size=size;}
    }
}
