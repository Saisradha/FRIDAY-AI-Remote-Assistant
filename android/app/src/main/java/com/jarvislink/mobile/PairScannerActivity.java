package com.jarvislink.mobile;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.hardware.Camera;
import android.os.Bundle;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@SuppressWarnings("deprecation")
public final class PairScannerActivity extends Activity implements SurfaceHolder.Callback {
    private final ExecutorService decode=Executors.newSingleThreadExecutor();
    private Camera camera;
    private SurfaceHolder surface;
    private boolean foreground, done;
    private TextView info;
    @Override protected void onCreate(Bundle in) {
        super.onCreate(in);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xff10192d);
        root.setPadding(20,16,20,20);
        root.setOnApplyWindowInsetsListener((v,w)->{
            android.graphics.Insets a=w.getInsets(android.view.WindowInsets.Type.systemBars());
            v.setPadding(a.left+20,a.top+16,a.right+20,a.bottom+20);return w;
        });
        info=new TextView(this);
        info.setTextColor(Color.WHITE);info.setTextSize(18);
        info.setText("Point your phone at the private FRIDAY QR code on your laptop.");
        root.addView(info);
        SurfaceView view=new SurfaceView(this);
        view.getHolder().addCallback(this);
        root.addView(view,new LinearLayout.LayoutParams(-1,0,1));
        Button close=new Button(this);close.setText("Cancel");close.setOnClickListener(v->finish());root.addView(close);
        setContentView(root);
    }
    private void start(){
        if(!foreground||done||surface==null||camera!=null)return;
        try {
            int chosen=-1;
            for(int i=0;i<Camera.getNumberOfCameras();i++){
                Camera.CameraInfo ci=new Camera.CameraInfo();Camera.getCameraInfo(i,ci);
                if(ci.facing==Camera.CameraInfo.CAMERA_FACING_BACK){chosen=i;break;}
            }
            if(chosen<0)throw new IllegalStateException();
            Camera.CameraInfo cameraInfo=new Camera.CameraInfo();Camera.getCameraInfo(chosen,cameraInfo);
            camera=Camera.open(chosen);
            Camera.Parameters p=camera.getParameters();
            if(p.getSupportedFocusModes()!=null&&p.getSupportedFocusModes().contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))
                p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            java.util.List<Camera.Size> sizes=p.getSupportedPreviewSizes();
            if(sizes!=null){
                Camera.Size best=null;
                for(Camera.Size size:sizes){
                    if(size.width>=640&&size.width<=1280&&(best==null||Math.abs(size.width-960)<Math.abs(best.width-960)))best=size;
                }
                if(best!=null)p.setPreviewSize(best.width,best.height);
            }
            camera.setParameters(p);
            camera.setDisplayOrientation(cameraInfo.orientation);
            camera.setPreviewDisplay(surface);
            camera.startPreview();
            next(camera);
        }catch(Exception e){stop();info.setText("Camera unavailable. Cancel and paste the pairing code instead.");}
    }
    private void next(Camera current){
        if(!foreground||done||camera!=current)return;
        try{current.setOneShotPreviewCallback((data,c)->{
            if(c!=camera||!foreground||done)return;
            Camera.Size size=c.getParameters().getPreviewSize();
            int w=size.width,h=size.height;
            if(data==null||data.length<w*h){next(c);return;}
            final byte[] frame=java.util.Arrays.copyOf(data,w*h);
            decode.execute(()->{
                String valid=null;
                try{
                    PlanarYUVLuminanceSource source=new PlanarYUVLuminanceSource(frame,w,h,0,0,w,h,false);
                    String raw=new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(source))).getText();
                    if(raw!=null&&raw.length()<=240){Laptop.fromCode(raw);valid=raw;}
                }catch(Exception ignored){}
                final String value=valid;
                runOnUiThread(()->{
                    if(!foreground||done||camera!=c)return;
                    if(value==null){next(c);return;}
                    done=true;
                    setResult(RESULT_OK,new Intent().putExtra("pairing",value));
                    finish();
                });
            });
        });}catch(RuntimeException ignored){stop();info.setText("Camera unavailable. Cancel and paste the pairing code instead.");}
    }
    private void stop(){
        Camera c=camera;camera=null;
        if(c!=null){
            try{c.setPreviewCallback(null);c.stopPreview();}catch(RuntimeException ignored){}
            c.release();
        }
    }
    @Override public void surfaceCreated(SurfaceHolder holder){surface=holder;start();}
    @Override public void surfaceChanged(SurfaceHolder holder,int fmt,int w,int h){surface=holder;start();}
    @Override public void surfaceDestroyed(SurfaceHolder holder){surface=null;stop();}
    @Override protected void onResume(){super.onResume();foreground=true;start();}
    @Override protected void onPause(){foreground=false;stop();super.onPause();}
    @Override protected void onDestroy(){decode.shutdownNow();super.onDestroy();}
}
