package com.jarvislink.mobile;

import java.io.InputStream;
import java.net.URL;
import java.net.Proxy;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.BooleanSupplier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import org.json.JSONObject;

final class PairSix {
    private static final String ABC="0123456789ABCDEFGHJKMNPQRSTVWXYZ";
    static final class PairError extends Exception { PairError(String text){super(text);} }
    static String clean(String value){return value.toUpperCase(Locale.ROOT).replaceAll("[\\s-]","").replace('O','0').replace('I','1').replace('L','1');}

    static Laptop pair(String raw,Consumer<String> verification,BooleanSupplier cancelled)throws Exception {
        String code=clean(raw);
        if(code.length()!=6)throw new IllegalArgumentException();
        int encoded=0;
        for(int i=0;i<6;i++){int n=ABC.indexOf(code.charAt(i));if(n<0)throw new IllegalArgumentException();encoded=encoded*32+n;}
        int number=encoded>>>5;
        String ip;
        if(number<16777216)ip="10."+((number>>>16)&255)+"."+((number>>>8)&255)+"."+(number&255);
        else if(number<17825792){int n=number-16777216;ip="172."+(16+(n>>>16))+"."+((n>>>8)&255)+"."+(n&255);}
        else if(number<17891328){int n=number-17825792;ip="192.168."+((n>>>8)&255)+"."+(n&255);}
        else throw new IllegalArgumentException();
        // Learn the certificate without sending any pairing secret. The human comparison
        // below authenticates this exact certificate; all later requests are pinned to it.
        String fp=request(ip,"hello",null)[1];
        byte[] random=new byte[32];new SecureRandom().nextBytes(random);String nonce=hex(random);
        String[] challenge=request(ip,"start/"+code+"/"+hash("JL commit v1:"+fp+":"+nonce),fp)[0].split(":",-1);
        if(challenge.length!=2||!challenge[0].matches("[a-f0-9]{32}")||!challenge[1].matches("[a-f0-9]{64}"))throw new PairError("The laptop returned an invalid pairing response.");
        String path=challenge[0]+"/"+nonce;
        if(!"pending".equals(request(ip,"reveal/"+path,fp)[0]))throw new PairError("The laptop did not open the approval prompt.");
        String digest=hash("JL verify v1:"+fp+":"+challenge[0]+":"+nonce+":"+challenge[1]);
        int bits=(int)(Long.parseLong(digest.substring(0,8),16)>>>2);
        char[] ch=new char[6];for(int i=5;i>=0;i--){ch[i]=ABC.charAt(bits&31);bits>>>=5;}
        verification.accept(new String(ch));
        long until=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(57);
        while(!cancelled.getAsBoolean()&&System.nanoTime()<until){
            Thread.sleep(850);
            if(cancelled.getAsBoolean())break;
            String result=request(ip,"wait/"+path,fp)[0];
            if("pending".equals(result))continue;
            if(!result.matches("[a-f0-9]{64}"))throw new PairError("The laptop returned an invalid approval.");
            return Laptop.fromCode("JARVIS1:"+ip+":8765:"+fp+":"+result);
        }
        throw new PairError("Pairing expired. Try again or scan the QR.");
    }
    private static String[] request(String ip,String name,String pin)throws Exception {
        X509TrustManager trust=new X509TrustManager(){
            public void checkClientTrusted(X509Certificate[] c,String a)throws CertificateException{throw new CertificateException();}
            public void checkServerTrusted(X509Certificate[] c,String a)throws CertificateException {
                if(c==null||c.length==0)throw new CertificateException();
                c[0].checkValidity();
                if(pin!=null){
                    try{
                        if(!MessageDigest.isEqual(pin.getBytes(StandardCharsets.US_ASCII),
                            hex(MessageDigest.getInstance("SHA-256").digest(c[0].getEncoded())).getBytes(StandardCharsets.US_ASCII)))
                            throw new CertificateException("Laptop certificate changed during setup.");
                    }catch(CertificateException e){throw e;}catch(Exception e){throw new CertificateException(e);}
                }
            }
            public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
        };
        SSLContext ssl=SSLContext.getInstance("TLSv1.2");ssl.init(null,new TrustManager[]{trust},null);
        HttpsURLConnection c=(HttpsURLConnection)new URL("https",ip,8765,"/v1/pair6/"+name).openConnection(Proxy.NO_PROXY);
        try {
            c.setSSLSocketFactory(ssl.getSocketFactory());
            c.setHostnameVerifier((host,session)->ip.equals(host)&&("TLSv1.2".equals(session.getProtocol())||"TLSv1.3".equals(session.getProtocol())));
            c.setConnectTimeout(4000);c.setReadTimeout(4500);c.setUseCaches(false);c.setInstanceFollowRedirects(false);c.setRequestProperty("Connection","close");
            int status=c.getResponseCode();
            if(status!=200){
                if(status==404)throw new PairError("Use the current six-character code from the Windows app.");
                if(status==401)throw new PairError("Start the updated Windows tray app or use its QR.");
                if(status==409)throw new PairError("Request busy, expired, or declined on Windows. Try again or scan the QR.");
                throw new PairError("The laptop could not start this pairing request.");
            }
            String fingerprint=hex(MessageDigest.getInstance("SHA-256").digest(c.getServerCertificates()[0].getEncoded()));
            if(pin!=null&&!pin.equals(fingerprint))throw new SSLException("Laptop certificate changed.");
            byte[] bytes;try(InputStream in=c.getInputStream()){bytes=in.readNBytes(513);}
            if(bytes.length>512)throw new PairError("Invalid laptop reply.");
            String message=new JSONObject(new String(bytes,StandardCharsets.UTF_8)).optString("message","");
            return new String[]{message,fingerprint};
        }finally{c.disconnect();}
    }
    private static String hash(String s)throws Exception{return hex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.US_ASCII)));}
    private static String hex(byte[] b){
        char[] h="0123456789abcdef".toCharArray(),v=new char[b.length*2];
        for(int i=0;i<b.length;i++){v[i*2]=h[(b[i]&255)>>>4];v[i*2+1]=h[b[i]&15];}return new String(v);
    }
}
