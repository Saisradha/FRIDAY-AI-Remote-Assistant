package com.jarvislink.mobile;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Typeface;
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
    private static final int PICK_UPLOAD=4311,PICK_DOWNLOAD=4312;
    private static final long MAX_FILE=512L*1024*1024;
    private static final int META_TIMEOUT=10000, TRANSFER_TIMEOUT=16000, JSON_LIMIT=2*1024*1024;
    private static final int FG=0xff142440,DIM=0xff51627b,ACCENT=0xff086e68;
    private final Activity owner;
    private final Laptop laptop;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final LinearLayout rows;
    private final ScrollView scroll;
    private final TextView location,status;
    private final ProgressBar progress;
    private final Button up,upload,cancel;
    private volatile boolean closed;
    private volatile int generation;
    private volatile HttpsURLConnection active;
    private final Object networkLock=new Object();
    private boolean working;
    private String drive,relative="";
    private int pendingRequest;
    private String pendingDrive,pendingPath;
    private long lastProgress;

    FilesPanel(Activity activity,Laptop laptop){
        super(activity,AppAppearance.activityTheme(activity));
        this.owner=activity;this.laptop=laptop;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        Window w=getWindow(); if(w!=null) w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout body=new LinearLayout(owner);
        body.setOrientation(LinearLayout.VERTICAL);
        AppAppearance.bind(body,p->body.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,p.map(0xffedf2ff,0xfffbfbff,0xffe1f8f4))));
        body.setOnApplyWindowInsetsListener((v,insets)->{
            if(Build.VERSION.SDK_INT>=30){
                android.graphics.Insets i=insets.getInsets(WindowInsets.Type.systemBars());
                v.setPadding(i.left+dp(16),i.top+dp(12),i.right+dp(16),i.bottom+dp(12));
            }
            return insets;
        });
        LinearLayout header=new LinearLayout(owner);header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=label("Laptop files",23,FG);title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        Button close=button("Close",false);close.setOnClickListener(v->dismiss());header.addView(close);
        body.addView(header);
        location=label("Drives",15,FG);location.setTypeface(Typeface.MONOSPACE);
        location.setPadding(dp(3),dp(11),dp(3),dp(7));body.addView(location);
        LinearLayout bar=new LinearLayout(owner);bar.setGravity(Gravity.CENTER_VERTICAL);
        up=button("Up",false);up.setOnClickListener(v->goUp());bar.addView(up);
        upload=button("Upload here",true);upload.setOnClickListener(v->selectUpload());
        bar.addView(upload,new LinearLayout.LayoutParams(0,-2,1));body.addView(bar);
        status=label("",14,DIM);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setPadding(dp(3),dp(8),dp(3),dp(8));body.addView(status);
        progress=new ProgressBar(owner,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(100);
        progress.setProgressTintList(ColorStateList.valueOf(ACCENT));body.addView(progress,new LinearLayout.LayoutParams(-1,dp(5)));
        cancel=button("Cancel",false);cancel.setOnClickListener(v->cancelCurrent());body.addView(cancel);
        scroll=new ScrollView(owner);scroll.setFillViewport(true);
        rows=new LinearLayout(owner);rows.setOrientation(LinearLayout.VERTICAL);scroll.addView(rows);
        body.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(body);
        refresh();loadRoots();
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
    private void refresh(){
        up.setEnabled(!working&&pendingRequest==0&&drive!=null);
        upload.setEnabled(!working&&pendingRequest==0&&drive!=null);
        cancel.setVisibility(working?View.VISIBLE:View.GONE);
        progress.setVisibility(working?View.VISIBLE:View.GONE);
    }
    private int begin(String description){
        working=true;lastProgress=0;int token=++generation;
        status.setText(description);progress.setIndeterminate(true);refresh();return token;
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
        disconnectCurrent();status.setText("Cancelled. If an upload had just finished, refresh the folder to check.");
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

    private void loadRoots(){
        if(closed||working)return;
        drive=null;relative="";location.setText("Drives");rows.removeAllViews();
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
                        row(d.name,caption,()->loadDirectory(d.id,"",0,false));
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
                        if(e.directory)row(e.name,"Folder",()->loadDirectory(id,child,0,false));
                        else row(e.name, e.size>=0 ? bytes(e.size)+"  ·  Save to phone":"Save to phone",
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
    private void row(String primary,String secondary,Runnable tapped){
        LinearLayout card=new LinearLayout(owner);card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14),dp(9),dp(14),dp(9));card.setMinimumHeight(dp(60));
        AppAppearance.bind(card,p->{GradientDrawable bg=new GradientDrawable();bg.setColor(p.map(0xfaffffff));bg.setStroke(dp(1),p.map(0xffd8e4f3));bg.setCornerRadius(dp(17));card.setBackground(bg);});
        TextView title=label(primary,16,FG),description=label(secondary,13,DIM);
        title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        card.addView(title);card.addView(description);
        card.setContentDescription(primary+", "+secondary);
        card.setFocusable(true);card.setClickable(true);
        card.setOnClickListener(v->{if(!closed&&!working&&pendingRequest==0)tapped.run();});
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(7);rows.addView(card,p);
    }

    private void selectUpload(){
        if(drive==null||working||pendingRequest!=0)return;
        Intent picker=new Intent(Intent.ACTION_OPEN_DOCUMENT);picker.setType("*/*");
        picker.addCategory(Intent.CATEGORY_OPENABLE);picker.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        picker.putExtra(Intent.EXTRA_LOCAL_ONLY,true);
        startPicker(PICK_UPLOAD,picker,drive,relative);
    }
    private void selectDownload(String id,String path,Entry file){
        if(working||pendingRequest!=0)return;
        if(file.size>MAX_FILE){status.setText("This file exceeds the 512 MB per-file transfer limit.");return;}
        Intent picker=new Intent(Intent.ACTION_CREATE_DOCUMENT);picker.setType("application/octet-stream");
        picker.addCategory(Intent.CATEGORY_OPENABLE);picker.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        picker.putExtra(Intent.EXTRA_TITLE,file.name);picker.putExtra(Intent.EXTRA_LOCAL_ONLY,true);
        startPicker(PICK_DOWNLOAD,picker,id,path);
    }
    private void startPicker(int req,Intent picker,String id,String path){
        pendingRequest=req;pendingDrive=id;pendingPath=path;refresh();
        try{owner.startActivityForResult(picker,req);}
        catch(RuntimeException e){clearPicker();status.setText("Android could not open the file picker.");}
    }
    private void clearPicker(){pendingRequest=0;pendingDrive=null;pendingPath=null;refresh();}
    boolean onPickerResult(int request,int result,Intent data){
        if(request!=PICK_UPLOAD&&request!=PICK_DOWNLOAD)return false;
        if(closed||request!=pendingRequest)return true;
        String id=pendingDrive,path=pendingPath;clearPicker();
        Uri uri=data==null?null:data.getData();
        if(result!=Activity.RESULT_OK||uri==null){status.setText("No file selected.");return true;}
        if(!"content".equals(uri.getScheme())){status.setText("Choose a file from Android's document picker.");return true;}
        if(request==PICK_UPLOAD)uploadFile(id,path,uri);else downloadFile(id,path,uri);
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
        int token=begin("Preparing the selected upload…");
        worker.execute(()->{
            File staged=null;
            try{
                String name=pickedName(uri);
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
                complete(token,"Uploaded "+name+". Use Refresh folder to reload the list.",null);
            }catch(Exception e){
                complete(token,errorMessage(e),null);
            }finally{if(staged!=null)staged.delete();}
        });
    }
    private void downloadFile(String id,String path,Uri doc){
        int token=begin("Starting download…");
        worker.execute(()->{
            File staged=null;
            try{
                staged=File.createTempFile("jarvis-receive-",".part",owner.getCacheDir());
                HttpsURLConnection c=null;
                try{
                    c=connect(token,endpoint("download",id,path),TRANSFER_TIMEOUT);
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
                complete(token,"Saved to the location you selected on your phone.",null);
            }catch(Exception e){
                complete(token,errorMessage(e),null);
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
                    if(!current(token))return;progress.setIndeterminate(expected<=0);
                    if(expected>0)progress.setProgress((int)(done*100/expected));
                    status.setText(stage+" · "+bytes(done)+(expected>=0?" of "+bytes(expected):""));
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
        if(!closed){closed=true;generation++;disconnectCurrent();worker.shutdownNow();ui.removeCallbacksAndMessages(null);}
        super.dismiss();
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
