package com.jarvislink.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Encrypts the entire saved-laptop list by a nonexportable per-install key. */
final class RememberedLaptop {
    private static final String ALIAS="com.jarvislink.mobile.remembered-laptops.v1";
    private static final String PREFS="friday_remembered_laptops", CONTENT="encrypted_v1";
    private static final byte[] AAD=ALIAS.getBytes(StandardCharsets.US_ASCII);
    private static final int IV_LENGTH=12, MAX_ENVELOPE=8192, MAX_LAPTOPS=8;

    static final class Row {
        final String id,label;
        Row(String id,String label){this.id=id;this.label=label;}
    }
    private static SharedPreferences prefs(Context owner) {
        return owner.getSharedPreferences(PREFS,Context.MODE_PRIVATE);
    }
    private static KeyStore keyStore() throws Exception {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        return store;
    }
    private static SecretKey key(boolean create) throws Exception {
        Key existing=keyStore().getKey(ALIAS,null);
        if(existing instanceof SecretKey)return (SecretKey)existing;
        if(!create||existing!=null)throw new IllegalStateException("Remembered link key unavailable");
        KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).setRandomizedEncryptionRequired(true).build());
        return generator.generateKey();
    }
    private static void write(Context owner,JSONArray items) throws Exception {
        byte[] text=items.toString().getBytes(StandardCharsets.US_ASCII), envelope=null;
        try {
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE,key(true));
            cipher.updateAAD(AAD);
            byte[] enc=cipher.doFinal(text), iv=cipher.getIV();
            if(iv.length!=IV_LENGTH)throw new IllegalStateException("Unexpected credential nonce");
            envelope=new byte[1+iv.length+enc.length];
            envelope[0]=1;
            System.arraycopy(iv,0,envelope,1,iv.length);
            System.arraycopy(enc,0,envelope,1+iv.length,enc.length);
            if(!prefs(owner).edit().putString(CONTENT,Base64.encodeToString(envelope,Base64.NO_WRAP)).commit())
                throw new IllegalStateException("Credential storage unavailable");
        }finally{Arrays.fill(text,(byte)0);if(envelope!=null)Arrays.fill(envelope,(byte)0);}
    }
    private static JSONArray read(Context owner) throws Exception {
        String encoded=prefs(owner).getString(CONTENT,null);
        if(encoded==null)return new JSONArray();
        if(encoded.length()>MAX_ENVELOPE)throw new IllegalStateException("Invalid remembered links");
        byte[] envelope=Base64.decode(encoded,Base64.NO_WRAP),plain=null;
        try {
            if(envelope.length<1+IV_LENGTH+17||envelope[0]!=1)throw new IllegalStateException("Invalid remembered links");
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,envelope,1,IV_LENGTH));
            cipher.updateAAD(AAD);
            plain=cipher.doFinal(envelope,1+IV_LENGTH,envelope.length-1-IV_LENGTH);
            JSONArray items=new JSONArray(new String(plain,StandardCharsets.US_ASCII));
            if(items.length()>MAX_LAPTOPS)throw new IllegalStateException("Invalid remembered links");
            return items;
        }finally{Arrays.fill(envelope,(byte)0);if(plain!=null)Arrays.fill(plain,(byte)0);}
    }
    private static Laptop trusted(String receipt) {
        if(receipt==null||receipt.length()>240)throw new IllegalArgumentException("Expected a trusted receipt");
        Laptop parsed=Laptop.fromCode(receipt);
        if(!parsed.isTrusted())throw new IllegalArgumentException("Expected a trusted receipt");
        return parsed;
    }
    static String save(Context owner,String receipt) throws Exception {
        Laptop target=trusted(receipt);
        JSONArray items=read(owner);
        boolean[] used=new boolean[MAX_LAPTOPS+1];
        for(int i=0;i<items.length();i++){
            JSONObject row=items.getJSONObject(i);
            if(target.sameEndpoint(trusted(row.getString("receipt")))){
                row.put("receipt",receipt);
                write(owner,items);return row.getString("id");
            }
            int number=row.getInt("number");
            if(number<1||number>MAX_LAPTOPS)throw new IllegalStateException("Invalid laptop number");
            used[number]=true;
        }
        if(items.length()>=MAX_LAPTOPS)throw new IllegalStateException("Remembered laptop limit reached");
        int number=1;
        while(used[number])number++;
        String id=UUID.randomUUID().toString();
        items.put(new JSONObject().put("id",id).put("number",number).put("receipt",receipt));
        write(owner,items);
        return id;
    }
    static Row[] list(Context owner) throws Exception {
        JSONArray items=read(owner);
        Row[] rows=new Row[items.length()];
        for(int i=0;i<rows.length;i++){
            JSONObject item=items.getJSONObject(i);
            rows[i]=new Row(item.getString("id"),"Laptop "+item.getInt("number"));
        }
        return rows;
    }
    static Laptop connectTo(Context owner,String id) throws Exception {
        JSONArray items=read(owner);
        for(int i=0;i<items.length();i++){
            JSONObject row=items.getJSONObject(i);
            if(id.equals(row.getString("id")))return trusted(row.getString("receipt"));
        }
        return null;
    }
    static void forget(Context owner,String id) throws Exception {
        if(id==null){forgetAll(owner);return;}
        JSONArray items=read(owner);
        for(int i=0;i<items.length();i++){
            if(id.equals(items.getJSONObject(i).getString("id"))){
                items.remove(i);
                if(items.length()==0)forgetAll(owner);else write(owner,items);
                return;
            }
        }
    }
    private static void forgetAll(Context owner) throws Exception {
        keyStore().deleteEntry(ALIAS);
        if(!prefs(owner).edit().remove(CONTENT).commit())throw new IllegalStateException("Credential storage unavailable");
    }
}
