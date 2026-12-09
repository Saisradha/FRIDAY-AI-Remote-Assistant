package com.jarvislink.mobile;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.SystemClock;
import android.view.Display;
import javax.net.ssl.HttpsURLConnection;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

/** View-only, user-initiated MediaProjection. Frames stay in memory and use the laptop's pinned TLS connection. */
public final class PhonePreviewService extends Service {
    private static final int MAX_SIDE=640, MAX_BYTES=96*1024;
    private static final long FRAME_MS=725, MAX_SILENCE_MS=6500;
    private static final int FRAME_TIMEOUT_MS=1800;
    private static final String BASE="/v1/phone-preview/";
    private static final String STOP="com.jarvislink.mobile.STOP_PHONE_PREVIEW";
    private static final String CHANNEL="friday_phone_preview";
    private static final AtomicReference<Start> pending=new AtomicReference<>();
    private static volatile boolean active;
    private HandlerThread captureThread;
    private Handler capture;
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private Start approved;
    private int dpi, width, height;
    private volatile boolean ending;
    private long lastAttempt, lastAccepted;
    private byte[] lastFrame;

    private static final class Start {
        final Laptop laptop;
        final String nonce;
        final int result;
        final Intent data;
        Start(Laptop laptop,String nonce,int result,Intent data){
            this.laptop=laptop;this.nonce=nonce;this.result=result;this.data=data;
        }
    }

    static String ready(Laptop laptop) throws Exception {
        HttpsURLConnection c=laptop.connection(BASE+"ready",3000);
        try{
            if(c.getResponseCode()!=200||c.getContentLength()!=32)return null;
            try(InputStream in=c.getInputStream()){
                String text=new String(in.readNBytes(33),StandardCharsets.US_ASCII);
                return text.matches("[0-9a-f]{32}")?text:null;
            }
        }finally{c.disconnect();}
    }
    static boolean start(Context context,Laptop laptop,String nonce,int result,Intent data){
        Start request=new Start(laptop,nonce,result,data);
        if(active||!pending.compareAndSet(null,request))return false;
        try{
            context.startForegroundService(new Intent(context,PhonePreviewService.class));
            return true;
        }catch(RuntimeException e){
            pending.compareAndSet(request,null);return false;
        }
    }
    static void stop(Context context){
        pending.set(null);
        context.stopService(new Intent(context,PhonePreviewService.class));
    }

    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(intent!=null&&STOP.equals(intent.getAction())){
            finishSharing();return START_NOT_STICKY;
        }
        if(active)return START_NOT_STICKY;
        approved=pending.getAndSet(null);
        if(approved==null){stopSelf(startId);return START_NOT_STICKY;}
        try{
            startForeground(166,notification(),ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
            active=true;
            captureThread=new HandlerThread("friday-phone-preview");
            captureThread.start();
            capture=new Handler(captureThread.getLooper());
            capture.post(this::startProjection);
        }catch(RuntimeException e){finishSharing();}
        return START_NOT_STICKY;
    }

    private Notification notification(){
        NotificationManager manager=getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,"FRIDAY phone screen sharing",NotificationManager.IMPORTANCE_LOW));
        Intent stop=new Intent(this,PhonePreviewService.class).setAction(STOP);
        PendingIntent cancel=PendingIntent.getService(this,166,stop,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this,CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("FRIDAY is sharing your phone screen")
            .setContentText("View only, to your paired Windows laptop")
            .setOngoing(true).setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(new Notification.Action.Builder(null,"Stop sharing",cancel).build())
            .build();
    }
    private final MediaProjection.Callback callback=new MediaProjection.Callback(){
        @Override public void onStop(){finishSharing();}
        @Override public void onCapturedContentResize(int width,int height){
            if(!ending&&display!=null)try{surface(width,height);}catch(RuntimeException e){finishSharing();}
        }
    };

    private void startProjection(){
        if(ending)return;
        try{
            MediaProjectionManager manager=getSystemService(MediaProjectionManager.class);
            projection=manager.getMediaProjection(approved.result,approved.data);
            if(projection==null){finishSharing();return;}
            projection.registerCallback(callback,capture);
            Point bound=screenSize();
            dpi=getResources().getConfiguration().densityDpi;
            surface(bound.x,bound.y);
            long start=SystemClock.elapsedRealtime();
            lastAccepted=start;lastAttempt=start-FRAME_MS;
            capture.postDelayed(stale,2000);
        }catch(RuntimeException e){finishSharing();}
    }
    private final Runnable stale=new Runnable(){
        @Override public void run(){
            if(ending)return;
            long now=SystemClock.elapsedRealtime();
            if(now-lastAccepted>MAX_SILENCE_MS){finishSharing();return;}
            // A still screen can stop producing image callbacks; keep the preview alive only for this consent.
            if(lastFrame!=null&&now-lastAttempt>=FRAME_MS){
                lastAttempt=now;
                try{offer(lastFrame);}catch(Exception ignored){}
            }
            capture.postDelayed(this,1500);
        }
    };

    private Point screenSize(){
        Display original=getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        if(original==null)throw new IllegalStateException("Default display is unavailable");
        Point bounds=new Point();
        original.getRealSize(bounds);
        return bounds;
    }
    private void surface(int originalW,int originalH){
        if(originalW<=0||originalH<=0)return;
        float scale=Math.min(1f,(float)MAX_SIDE/Math.max(originalW,originalH));
        int newW=Math.max(1,Math.round(originalW*scale)),newH=Math.max(1,Math.round(originalH*scale));
        if(reader!=null&&newW==width&&newH==height)return;
        ImageReader replacement=ImageReader.newInstance(newW,newH,PixelFormat.RGBA_8888,3);
        try{
            if(display==null){
                display=projection.createVirtualDisplay("FRIDAY phone preview",newW,newH,dpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,replacement.getSurface(),null,capture);
                if(display==null)throw new IllegalStateException("Screen display could not start");
            }else{
                display.resize(newW,newH,dpi);
                display.setSurface(replacement.getSurface());
            }
        }catch(RuntimeException e){replacement.close();throw e;}
        if(reader!=null)reader.close();
        width=newW;height=newH;reader=replacement;lastFrame=null;
        reader.setOnImageAvailableListener(this::sample,capture);
    }
    @Override public void onConfigurationChanged(Configuration conf){
        super.onConfigurationChanged(conf);
        // Before API 34, changes to full-screen capture size follow the physical display.
        if(android.os.Build.VERSION.SDK_INT>=34||ending||capture==null)return;
        capture.post(()->{
            if(ending||display==null)return;
            try{
                Point bound=screenSize();
                surface(bound.x,bound.y);
            }catch(RuntimeException e){finishSharing();}
        });
    }
    private void sample(ImageReader source){
        try(Image frame=source.acquireLatestImage()){
            if(frame==null||ending||source!=reader)return;
            long now=SystemClock.elapsedRealtime();
            if(now-lastAttempt<FRAME_MS)return;
            lastAttempt=now;
            Image.Plane plane=frame.getPlanes()[0];
            int pixelStride=plane.getPixelStride();
            if(pixelStride!=4)return;
            int strideWidth=plane.getRowStride()/pixelStride;
            if(strideWidth<width||strideWidth>width+256)return;
            Bitmap padded=Bitmap.createBitmap(strideWidth,height,Bitmap.Config.ARGB_8888);
            Bitmap visible=null;
            try{
                ByteBuffer pixels=plane.getBuffer();
                int required=strideWidth*height*pixelStride;
                int visibleBytes=(strideWidth*(height-1)+width)*pixelStride;
                if(pixels.remaining()<visibleBytes)return;
                // Some devices omit the trailing padding on the final row.
                if(pixels.remaining()<required){
                    ByteBuffer complete=ByteBuffer.allocate(required);
                    complete.put(pixels);
                    complete.rewind();
                    pixels=complete;
                }
                padded.copyPixelsFromBuffer(pixels);
                visible=strideWidth==width?padded:Bitmap.createBitmap(padded,0,0,width,height);
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                if(!visible.compress(Bitmap.CompressFormat.JPEG,60,out))return;
                if(out.size()>MAX_BYTES){
                    out.reset();
                    if(!visible.compress(Bitmap.CompressFormat.JPEG,38,out))return;
                }
                if(out.size()>MAX_BYTES||ending)return;
                lastFrame=out.toByteArray();
                offer(lastFrame);
            }finally{
                if(visible!=null&&visible!=padded)visible.recycle();
                padded.recycle();
            }
        }catch(Exception e){
            // Transient network issues can retry briefly; the watchdog stops rather than restarting a share.
        }
    }
    private void offer(byte[] frame) throws Exception {
        if(ending)return;
        int code=request(approved,"frame",frame);
        if(code==204)lastAccepted=SystemClock.elapsedRealtime();
        else if(code==401||code==403||code==404||code==409)finishSharing();
    }
    private static int request(Start chosen,String action,byte[] payload) throws Exception {
        HttpsURLConnection c=chosen.laptop.connection(BASE+action,FRAME_TIMEOUT_MS);
        try{
            c.setRequestMethod("POST");
            c.setRequestProperty("X-Friday-Preview",chosen.nonce);
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(payload.length);
            if(payload.length>0)c.setRequestProperty("Content-Type","image/jpeg");
            try(OutputStream out=c.getOutputStream()){out.write(payload);}
            return c.getResponseCode();
        }finally{c.disconnect();}
    }
    private void finishSharing(){
        ending=true;
        stopSelf();
    }
    @Override public void onDestroy(){
        ending=true;
        if(capture!=null){
            capture.removeCallbacks(stale);
            capture.post(()->{
                try{
                    if(display!=null){display.release();display=null;}
                    if(reader!=null){reader.close();reader=null;}
                    if(projection!=null){projection.unregisterCallback(callback);projection.stop();projection=null;}
                }finally{
                    Start old=approved;approved=null;lastFrame=null;
                    if(old!=null)try{request(old,"stop",new byte[0]);}catch(Exception ignored){}
                    active=false;
                    captureThread.quitSafely();
                }
            });
        }else active=false;
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent){return null;}
}
