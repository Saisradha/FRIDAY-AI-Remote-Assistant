package com.jarvislink.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import javax.net.ssl.HttpsURLConnection;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** One explicitly approved snapshot of immediate children. Never persists a grant or reads a file. */
final class PhoneFolder {
    private static final int PICK_FOLDER=7432, MAX_ENTRIES=150, MAX_BYTES=36*1024, TIMEOUT=7000;
    private static final String ROUTE="/v1/phone-folder";
    private volatile int generation;
    private Laptop selectedLaptop;
    private String nonce;
    private boolean busy;

    void clear() {
        generation++;
        selectedLaptop=null;
        nonce=null;
        busy=false;
    }

    void pick(Activity owner,Laptop laptop) {
        if(laptop==null) { notice(owner,"Pair your laptop first.");return; }
        if(busy)return;
        final int turn=++generation;
        busy=true;
        new Thread(()->{
            HttpsURLConnection c=null;
            String ticket=null;
            try {
                c=laptop.connection(ROUTE,TIMEOUT);
                c.setRequestProperty("Accept","application/json");
                if(c.getResponseCode()==200) {
                    try(InputStream in=c.getInputStream()) {
                        ByteArrayOutputStream buffer=new ByteArrayOutputStream();
                        for(int next=0;buffer.size()<256&&(next=in.read())!=-1;)buffer.write(next);
                        byte[] raw=buffer.toByteArray();
                        if(raw.length<256) {
                            String candidate=new JSONObject(new String(raw,StandardCharsets.UTF_8)).optString("nonce","");
                            if(candidate.matches("[0-9a-f]{32}"))ticket=candidate;
                        }
                    }
                }
            }catch(Exception ignored){}finally{if(c!=null)c.disconnect();}
            final String current=ticket;
            owner.runOnUiThread(()->{
                if(generation!=turn||owner.isFinishing()||owner.isDestroyed())return;
                if(current==null){clear();notice(owner,"Open Phone files in FRIDAY on Windows and allow a folder listing first.");return;}
                nonce=current;selectedLaptop=laptop;
                try {
                    Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    owner.startActivityForResult(i,PICK_FOLDER);
                }catch(Exception ex){clear();notice(owner,"Android could not open the folder picker.");}
            });
        },"friday-folder-request").start();
    }

    boolean result(Activity owner,int requestCode,int resultCode,Intent data,Laptop laptop) {
        if(requestCode!=PICK_FOLDER)return false;
        if(resultCode!=Activity.RESULT_OK||data==null||data.getData()==null||
           laptop==null||laptop!=selectedLaptop||nonce==null) { clear();return true; }
        final Uri tree=data.getData();
        if(!"content".equals(tree.getScheme())||!DocumentsContract.isTreeUri(tree)||
           (data.getFlags()&Intent.FLAG_GRANT_READ_URI_PERMISSION)==0){clear();notice(owner,"Android did not grant folder access.");return true;}
        final int turn=generation;
        final String ticket=nonce;
        new AlertDialog.Builder(owner)
            .setTitle("Share this folder’s listing?")
            .setMessage("Send names, item types and file sizes from this folder to the paired laptop once. Subfolders are not opened and no file contents are sent.")
            .setNegativeButton("Cancel",(dialog,which)->clear())
            .setOnCancelListener(dialog->clear())
            .setPositiveButton("Send listing",(dialog,which)->{
                if(turn!=generation)return;
                new Thread(()->submit(owner,laptop,tree,ticket,turn),"friday-folder-send").start();
            }).show();
        return true;
    }

    private static boolean safeName(String name) {
        if(name==null||name.isEmpty()||name.length()>200||name.equals(".")||name.equals(".."))return false;
        for(int i=0;i<name.length();i++) {
            char c=name.charAt(i);
            if(c<=0x1f||(c>=0x7f&&c<=0x9f)||c=='/'||c=='\\'||c==0x061c||c==0x200e||c==0x200f||
               (c>=0x2028&&c<=0x202e)||(c>=0x2066&&c<=0x2069))return false;
            if(Character.isHighSurrogate(c)){if(++i>=name.length()||!Character.isLowSurrogate(name.charAt(i)))return false;}
            else if(Character.isLowSurrogate(c))return false;
        }
        return true;
    }

    private void submit(Activity owner,Laptop laptop,Uri tree,String ticket,int turn) {
        HttpsURLConnection c=null;
        String message="Could not send the folder listing.";
        try {
            JSONArray entries=new JSONArray();boolean truncated=false;
            Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree));
            String[] columns={DocumentsContract.Document.COLUMN_DISPLAY_NAME,DocumentsContract.Document.COLUMN_MIME_TYPE,DocumentsContract.Document.COLUMN_SIZE};
            JSONObject snapshot=new JSONObject().put("nonce",ticket).put("entries",entries).put("truncated",true);
            try(Cursor cursor=owner.getContentResolver().query(children,columns,null,null,null)) {
                if(cursor==null)throw new IllegalStateException();
                int scanned=0;
                while(cursor.moveToNext()) {
                    if(turn!=generation||owner.isFinishing()||owner.isDestroyed())return;
                    if(++scanned>MAX_ENTRIES){truncated=true;break;}
                    String name=cursor.getString(0);
                    if(!safeName(name)){truncated=true;continue;}
                    boolean folder=DocumentsContract.Document.MIME_TYPE_DIR.equals(cursor.getString(1));
                    long size=folder||cursor.isNull(2)?-1:cursor.getLong(2);
                    entries.put(new JSONObject().put("name",name).put("kind",folder?"folder":"file")
                        .put("size",size<0?JSONObject.NULL:Math.min(size,9007199254740991L)));
                    if(snapshot.toString().getBytes(StandardCharsets.UTF_8).length>MAX_BYTES-64){
                        entries.remove(entries.length()-1);truncated=true;break;
                    }
                }
            }
            byte[] body=snapshot.put("truncated",truncated).toString().getBytes(StandardCharsets.UTF_8);
            if(turn!=generation||owner.isFinishing()||owner.isDestroyed())return;
            c=laptop.connection(ROUTE,TIMEOUT);
            if(turn!=generation||owner.isFinishing()||owner.isDestroyed())return;
            c.setRequestMethod("POST");c.setDoOutput(true);c.setFixedLengthStreamingMode(body.length);
            c.setRequestProperty("Content-Type","application/json");
            try(OutputStream out=c.getOutputStream()){out.write(body);}
            int status=c.getResponseCode();
            if(status==204)message="Folder listing sent.";
            else if(status==409||status==403)message="Open a new Phone files viewer on your laptop, then try again.";
        }catch(Exception ignored){}finally{if(c!=null)c.disconnect();}
        final String outcome=message;
        owner.runOnUiThread(()->{
            if(turn!=generation||owner.isFinishing()||owner.isDestroyed())return;
            clear();notice(owner,outcome);
        });
    }

    private static void notice(Activity owner,String message) {
        Toast.makeText(owner,message,Toast.LENGTH_LONG).show();
    }
}
