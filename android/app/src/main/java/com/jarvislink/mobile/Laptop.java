package com.jarvislink.mobile;

import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Locale;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

final class Laptop {
    private final String host, token;
    private final byte[] fingerprint;
    private final int port;
    private final boolean mesh, trusted;

    boolean isMesh(){return mesh;}
    boolean isTrusted(){return trusted;}
    boolean sameEndpoint(Laptop other){return other!=null&&port==other.port&&host.equals(other.host);}

    private Laptop(String host, int port, byte[] fingerprint, String token) {
        this(host,port,fingerprint,token,false,false);
    }

    private Laptop(String host, int port, byte[] fingerprint, String token, boolean mesh, boolean trusted) {
        this.mesh = mesh;
        this.trusted = trusted;
        this.host = host;
        this.port = port;
        this.fingerprint = fingerprint;
        this.token = token;
    }


    // Compact pairing contains the private LAN address and a 128-bit random secret.
    // The initial request carries only a fresh nonce. The secret never leaves the phone.
    // Verify the laptop's HMAC before pinning its certificate and sending any bearer token.
    static Laptop resolveCode(String raw) throws Exception {
        if (raw.trim().startsWith("JARVIS1:")||raw.trim().startsWith("FRIDAY-MESH1:")||raw.trim().startsWith("FRIDAY-TRUST1:")) return fromCode(raw);
        final String alphabet = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
        String code = raw.toUpperCase(Locale.ROOT).replaceAll("[\\s-]", "")
            .replace('O','0').replace('I','1').replace('L','1');
        if (code.length()!=32) throw new IllegalArgumentException("Pairing text should be 32 characters or a full JARVIS1 code.");
        byte[] packed=new byte[20];
        int bits=0,value=0,index=0;
        for(int i=0;i<code.length();i++){
            int symbol=alphabet.indexOf(code.charAt(i));
            if(symbol<0)throw new IllegalArgumentException("Invalid pairing character.");
            value=(value<<5)|symbol; bits+=5;
            if(bits>=8){bits-=8;packed[index++]=(byte)(value>>>bits);}
        }
        String host=(packed[0]&255)+"."+(packed[1]&255)+"."+(packed[2]&255)+"."+(packed[3]&255);
        if(!privateAddress(host))throw new IllegalArgumentException("Invalid laptop address.");
        byte[] secret=java.util.Arrays.copyOfRange(packed,4,20);
        java.util.Arrays.fill(packed,(byte)0);
        try {
            byte[] salt=new byte[32];new java.security.SecureRandom().nextBytes(salt);
            String nonce=hexBytes(salt);
            X509TrustManager discovery=new X509TrustManager(){
                public void checkClientTrusted(X509Certificate[] chain,String type)throws CertificateException{throw new CertificateException();}
                public void checkServerTrusted(X509Certificate[] chain,String type)throws CertificateException{
                    if(chain==null||chain.length==0)throw new CertificateException();
                    chain[0].checkValidity();
                }
                public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
            };
            SSLContext context=SSLContext.getInstance("TLSv1.2");
            context.init(null,new TrustManager[]{discovery},null);
            HttpsURLConnection c=(HttpsURLConnection)new URL("https",host,8765,"/v1/pair/"+nonce).openConnection(Proxy.NO_PROXY);
            byte[] fingerprint;
            try{
                c.setConnectTimeout(4000);c.setReadTimeout(5000);
                c.setInstanceFollowRedirects(false);c.setUseCaches(false);
                c.setSSLSocketFactory(context.getSocketFactory());
                c.setHostnameVerifier((peer,session)->host.equals(peer)&&("TLSv1.2".equals(session.getProtocol())||"TLSv1.3".equals(session.getProtocol())));
                c.setRequestProperty("Connection","close");
                if(c.getResponseCode()!=200)throw new javax.net.ssl.SSLException("Pairing handshake refused.");
                byte[] bytes;
                try(InputStream in=c.getInputStream()){bytes=in.readNBytes(513);}
                if(bytes.length>512)throw new javax.net.ssl.SSLException("Invalid pairing reply.");
                String text=new JSONObject(new String(bytes,StandardCharsets.UTF_8)).optString("message","");
                if(!text.matches("[0-9a-f]{64}:[0-9a-f]{64}"))throw new javax.net.ssl.SSLException("Invalid laptop proof.");
                String pin=text.substring(0,64);
                fingerprint=readHex(pin);
                byte[] expected=pairMac(secret,"JarvisLink proof v1:"+host+":"+pin+":"+nonce);
                byte[] presented=MessageDigest.getInstance("SHA-256").digest(c.getServerCertificates()[0].getEncoded());
                if(!MessageDigest.isEqual(expected,readHex(text.substring(65)))||
                   !MessageDigest.isEqual(fingerprint,presented))throw new javax.net.ssl.SSLException("Could not verify laptop pairing.");
            }finally{c.disconnect();}
            return new Laptop(host,8765,fingerprint,hexBytes(pairMac(secret,"JarvisLink token v1")));
        }finally{java.util.Arrays.fill(secret,(byte)0);}
    }
    private static byte[] pairMac(byte[] key,String msg)throws Exception{
        javax.crypto.Mac mac=javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new javax.crypto.spec.SecretKeySpec(key,"HmacSHA256"));
        return mac.doFinal(msg.getBytes(StandardCharsets.US_ASCII));
    }
    private static String hexBytes(byte[] bytes){
        char[] h="0123456789abcdef".toCharArray(),out=new char[bytes.length*2];
        for(int i=0;i<bytes.length;i++){out[2*i]=h[(bytes[i]&255)>>>4];out[2*i+1]=h[bytes[i]&15];}
        return new String(out);
    }
    private static byte[] readHex(String s){
        byte[] out=new byte[s.length()/2];
        for(int i=0;i<out.length;i++)out[i]=(byte)Integer.parseInt(s.substring(2*i,2*i+2),16);
        return out;
    }

    static Laptop fromCode(String raw) {
        String[] fields = raw.trim().split(":", -1);
        boolean trusted=fields.length==5&&fields[0].equals("FRIDAY-TRUST1");
        boolean mesh=trusted||(fields.length==5&&fields[0].equals("FRIDAY-MESH1"));
        if (fields.length != 5 || (!mesh&&!fields[0].equals("JARVIS1")) ||
            !fields[2].matches("[1-9][0-9]{0,4}") || !fields[3].matches("[0-9a-fA-F]{64}") ||
            !fields[4].matches("[0-9a-fA-F]{64}") || !(mesh?meshAddress(fields[1]):privateAddress(fields[1]))) {
            throw new IllegalArgumentException("Invalid pairing code");
        }
        int p = Integer.parseInt(fields[2]);
        if (p > 65535 || (mesh&&p!=8765)) throw new IllegalArgumentException("Invalid pairing code");
        byte[] pin = new byte[32];
        for (int i = 0; i < pin.length; i++) pin[i] = (byte) Integer.parseInt(fields[3].substring(i*2, i*2+2), 16);
        return new Laptop(fields[1], p, pin, fields[4].toLowerCase(Locale.ROOT),mesh,trusted);
    }

    private static boolean meshAddress(String raw) {
        String[] octets=raw.split("\\.",-1);
        if(octets.length!=4||!octets[0].equals("100"))return false;
        for(String o:octets)if(!o.matches("0|[1-9][0-9]{0,2}")||Integer.parseInt(o)>255)return false;
        int second=Integer.parseInt(octets[1]);
        return second>=64&&second<=127;
    }

    private static boolean privateAddress(String raw) {
        String[] a = raw.split("\\.", -1);
        if (a.length != 4) return false;
        for (String o : a) {
            if (!o.matches("0|[1-9][0-9]{0,2}") || Integer.parseInt(o) > 255) return false;
        }
        int first = Integer.parseInt(a[0]), second = Integer.parseInt(a[1]);
        return first == 10 || (first == 192 && second == 168) || (first == 172 && second >= 16 && second <= 31);
    }

    private void checkPin(X509Certificate cert) throws CertificateException {
        try {
            cert.checkValidity();
            byte[] actual = MessageDigest.getInstance("SHA-256").digest(cert.getEncoded());
            if (!MessageDigest.isEqual(fingerprint, actual)) throw new CertificateException("Laptop certificate mismatch");
        } catch (CertificateException e) { throw e; }
        catch (Exception e) { throw new CertificateException("Cannot verify laptop"); }
    }

    private SSLContext tls() throws Exception {
        // The fingerprint from the laptop is the trust anchor. System CA roots aren't used.
        TrustManager trust = new X509TrustManager() {
            public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                throw new CertificateException("Client certificates are unsupported");
            }
            public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                if (chain == null || chain.length < 1) throw new CertificateException("Missing laptop certificate");
                checkPin(chain[0]);
            }
            public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        };
        SSLContext ctx = SSLContext.getInstance("TLSv1.2"); // Android API 31+ also negotiates modern TLS.
        ctx.init(null, new TrustManager[]{trust}, null);
        return ctx;
    }

    Result status() throws Exception { return request("/v1/status",null); }
    Result command(String command) throws Exception { return request("/v1/command",new JSONObject().put("command",command)); }
    Result input(JSONObject input) throws Exception { return request("/v1/input",input); }
    android.graphics.Bitmap screen() throws Exception {
        HttpsURLConnection c=connection("/v1/screen",2000);
        try {
            if(c.getResponseCode()!=200||!"image/jpeg".equals(c.getContentType()))return null;
            int size=c.getContentLength();
            if(size<1||size>1100000)return null;
            byte[] raw;
            try(InputStream in=c.getInputStream()){raw=in.readNBytes(size);}
            if(raw.length!=size)return null;
            android.graphics.BitmapFactory.Options opt=new android.graphics.BitmapFactory.Options();
            opt.inJustDecodeBounds=true;
            android.graphics.BitmapFactory.decodeByteArray(raw,0,size,opt);
            if(opt.outWidth<1||opt.outWidth>1200||opt.outHeight<1||opt.outHeight>1200)return null;
            return android.graphics.BitmapFactory.decodeByteArray(raw,0,size);
        } finally {c.disconnect();}
    }
    HttpsURLConnection connection(String path,int timeout) throws Exception {
        HttpsURLConnection c = (HttpsURLConnection) new URL("https", host, port, path).openConnection(Proxy.NO_PROXY);
        c.setSSLSocketFactory(tls().getSocketFactory());
        c.setHostnameVerifier((peer, session) -> {
            if (!host.equals(peer) || !("TLSv1.2".equals(session.getProtocol()) || "TLSv1.3".equals(session.getProtocol()))) return false;
            try {
                checkPin((X509Certificate) session.getPeerCertificates()[0]);
                return true;
            } catch (SSLPeerUnverifiedException | CertificateException | RuntimeException e) { return false; }
        });
        c.setInstanceFollowRedirects(false);
        c.setUseCaches(false);
        c.setConnectTimeout(timeout);
        c.setReadTimeout(timeout);
        c.setRequestProperty("Authorization", "Bearer " + token);
        c.setRequestProperty("Connection", "close");
        return c;
    }

    private Result request(String path,JSONObject payload) throws Exception {
        HttpsURLConnection c=connection(path,6000);
        try {
            c.setRequestProperty("Accept","application/json");
            if (payload != null) {
                byte[] body = payload.toString().getBytes(StandardCharsets.UTF_8);
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(body.length);
                c.setRequestProperty("Content-Type", "application/json");
                try (OutputStream out = c.getOutputStream()) { out.write(body); }
            }
            int status = c.getResponseCode();
            if (status == 401 || status == 403) return new Result(false, "Pairing was refused. Use the current laptop code.");
            if (status >= 300 && status < 400) throw new IllegalStateException("Redirect refused");
            InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in == null) return new Result(false, "The laptop did not return a result.");
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            try (InputStream stream = in) {
                byte[] bytes = new byte[1024];
                int n;
                while ((n = stream.read(bytes)) != -1) {
                    if (buffer.size() + n > 8192) throw new IllegalStateException("Response too large");
                    buffer.write(bytes, 0, n);
                }
            }
            JSONObject json = new JSONObject(new String(buffer.toByteArray(), StandardCharsets.UTF_8));
            String message = json.optString("message", "No result message returned.");
            return new Result(status >= 200 && status < 300 && json.optBoolean("ok", false), message.substring(0, Math.min(300, message.length())));
        } finally { c.disconnect(); }
    }

    static final class Result {
        final boolean ok;
        final String message;
        Result(boolean ok, String message) { this.ok = ok; this.message = message; }
    }
}
