package de.sschermer.homehub;

import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.spec.*;

final class TapoClient {
    private final String base;
    private String cookie;
    private byte[] key, ivPrefix, sig;
    private int sequence;
    TapoClient(String host) throws Exception {
        if (!host.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) throw new IOException("Lokale IPv4-Adresse erforderlich");
        InetAddress addr=InetAddress.getByName(host);
        if (!addr.isSiteLocalAddress()) throw new IOException("Nur private IPv4-Adressen erlaubt");
        base="http://"+addr.getHostAddress()+"/app";
    }
    private static byte[] utf(String s){return s.getBytes(StandardCharsets.UTF_8);}
    private static byte[] concat(byte[]... parts) throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        for(byte[] p:parts) out.write(p);
        return out.toByteArray();
    }
    private static byte[] hash(String algo, byte[]... parts) throws Exception {
        return MessageDigest.getInstance(algo).digest(concat(parts));
    }
    private static byte[] sha(byte[]... parts) throws Exception {return hash("SHA-256",parts);}
    private byte[] post(String path, byte[] body) throws Exception {
        HttpURLConnection c=(HttpURLConnection)new URL(base+path).openConnection(Proxy.NO_PROXY);
        try {
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(4000); c.setReadTimeout(4000);
            c.setRequestMethod("POST"); c.setDoOutput(true);
            c.setRequestProperty("Content-Type","application/octet-stream");
            c.setRequestProperty("Accept","*/*");
            if(cookie!=null)c.setRequestProperty("Cookie",cookie);
            c.setFixedLengthStreamingMode(body.length);
            try(OutputStream out=c.getOutputStream()){out.write(body);}
            int status=c.getResponseCode();
            if(status!=200)throw new IOException("HTTP "+status+" ("+path.split("\\?")[0]+")");
            for(Map.Entry<String,List<String>> h:c.getHeaderFields().entrySet()){
                if("Set-Cookie".equalsIgnoreCase(h.getKey()))
                    for(String s:h.getValue())if(s.startsWith("TP_SESSIONID="))cookie=s.split(";",2)[0];
            }
            try(InputStream in=c.getInputStream(); ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] buf=new byte[4096];int n;
                while((n=in.read(buf))!=-1){out.write(buf,0,n);if(out.size()>1048576)throw new IOException("Antwort zu groß");}
                return out.toByteArray();
            }
        }finally{c.disconnect();}
    }
    void login(String email,String password) throws Exception {
        byte[] local=new byte[16];new SecureRandom().nextBytes(local);
        byte[] first=post("/handshake1",local);
        if(first.length!=48)throw new IOException("Keine gültige KLAP-Antwort");
        byte[] remote=Arrays.copyOf(first,16), proof=Arrays.copyOfRange(first,16,48);
        byte[] auth2=sha(hash("SHA-1",utf(email)),hash("SHA-1",utf(password)));
        byte[] auth1=hash("MD5",hash("MD5",utf(email)),hash("MD5",utf(password)));
        boolean v2=MessageDigest.isEqual(proof,sha(local,remote,auth2));
        byte[] auth;
        if(v2)auth=auth2;
        else if(MessageDigest.isEqual(proof,sha(local,auth1)))auth=auth1;
        else throw new IOException("KLAP-Anmeldung abgelehnt: Zugangsdaten oder Protokoll prüfen");
        if(cookie==null)throw new IOException("Sitzungs-ID fehlt");
        post("/handshake2",v2?sha(remote,local,auth):sha(remote,auth));
        key=Arrays.copyOf(sha(utf("lsk"),local,remote,auth),16);
        byte[] iv=sha(utf("iv"),local,remote,auth);
        ivPrefix=Arrays.copyOf(iv,12);
        sequence=ByteBuffer.wrap(iv,28,4).getInt();
        sig=Arrays.copyOf(sha(utf("ldk"),local,remote,auth),28);
    }
    JSONObject request(String method, JSONObject params) throws Exception {
        JSONObject msg=new JSONObject().put("method",method);
        if(params!=null)msg.put("params",params);
        byte[] seq=ByteBuffer.allocate(4).putInt(++sequence).array();
        IvParameterSpec iv=new IvParameterSpec(concat(ivPrefix,seq));
        Cipher aes=Cipher.getInstance("AES/CBC/PKCS5Padding");
        SecretKeySpec k=new SecretKeySpec(key,"AES");
        aes.init(Cipher.ENCRYPT_MODE,k,iv);
        byte[] enc=aes.doFinal(utf(msg.toString()));
        byte[] reply=post("/request?seq="+sequence,concat(sha(sig,seq,enc),enc));
        if(reply.length<48)throw new IOException("Ungültige Geräteantwort");
        byte[] encrypted=Arrays.copyOfRange(reply,32,reply.length);
        if(!MessageDigest.isEqual(Arrays.copyOf(reply,32),sha(sig,seq,encrypted)))throw new IOException("Antwortsignatur ungültig");
        aes.init(Cipher.DECRYPT_MODE,k,iv);
        JSONObject result=new JSONObject(new String(aes.doFinal(encrypted),StandardCharsets.UTF_8));
        if(result.optInt("error_code",-1)!=0)throw new IOException("Tapo-Fehler "+result.optInt("error_code",-1));
        return result.optJSONObject("result");
    }
    static Map<String,String> discover() throws Exception {
        byte[] probe={2,0,0,1,0,0,0,0,0,0,0,0,0x46,0x3c,(byte)0xb5,(byte)0xd3};
        Map<String,String> found=new LinkedHashMap<>();
        try(DatagramSocket socket=new DatagramSocket()){
            socket.setBroadcast(true);socket.setSoTimeout(350);
            List<InetAddress> targets=new ArrayList<>();
            targets.add(InetAddress.getByName("255.255.255.255"));
            Enumeration<NetworkInterface> interfaces=NetworkInterface.getNetworkInterfaces();
            if(interfaces!=null)while(interfaces.hasMoreElements()){
                NetworkInterface net=interfaces.nextElement();
                if(net.isUp()&&!net.isLoopback())for(InterfaceAddress a:net.getInterfaceAddresses())
                    if(a.getBroadcast()!=null)targets.add(a.getBroadcast());
            }
            for(InetAddress target:targets)try{socket.send(new DatagramPacket(probe,probe.length,target,20002));}catch(IOException ignored){}
            long until=android.os.SystemClock.elapsedRealtime()+3500;
            while(android.os.SystemClock.elapsedRealtime()<until){
                byte[] buf=new byte[8192];DatagramPacket packet=new DatagramPacket(buf,buf.length);
                try{socket.receive(packet);}catch(SocketTimeoutException e){continue;}
                if(!packet.getAddress().isSiteLocalAddress()||packet.getLength()<=16)continue;
                try{
                    JSONObject json=new JSONObject(new String(buf,16,packet.getLength()-16,StandardCharsets.UTF_8));
                    JSONObject info=json.optJSONObject("result");if(info==null)continue;
                    String model=info.optString("device_model","");
                    if(model.toUpperCase(Locale.ROOT).startsWith("L530"))found.put(packet.getAddress().getHostAddress(),model);
                }catch(Exception ignored){}
            }
        }
        return found;
    }
}
