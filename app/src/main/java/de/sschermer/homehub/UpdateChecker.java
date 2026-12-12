package de.sschermer.homehub;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

final class UpdateChecker {
    private static final String API="https://api.github.com/repos/sschermer/HomeHub/releases/latest";
    private static final String DOWNLOAD="https://github.com/sschermer/HomeHub/releases/download/";
    static final class Release {
        final String version,url;
        Release(String version,String url){this.version=version;this.url=url;}
    }
    static int compare(String a,String b){
        if(!a.matches("[0-9]+\\.[0-9]+\\.[0-9]+")||!b.matches("[0-9]+\\.[0-9]+\\.[0-9]+"))
            throw new IllegalArgumentException("Unbekanntes Versionsformat");
        String[] x=a.split("\\."),y=b.split("\\.");
        for(int i=0;i<3;i++){int cmp=Integer.compare(Integer.parseInt(x[i]),Integer.parseInt(y[i]));if(cmp!=0)return cmp;}
        return 0;
    }
    static Release check(String installed) throws Exception {
        HttpURLConnection c=(HttpURLConnection)new URL(API).openConnection();
        try {
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(6000);c.setReadTimeout(6000);
            c.setRequestProperty("Accept","application/vnd.github+json");
            c.setRequestProperty("User-Agent","Baerenhoehle-Android");
            int status=c.getResponseCode();
            if(status==404)return null;
            if(status!=200)throw new IOException("GitHub HTTP "+status);
            JSONObject json;
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] buf=new byte[4096];int n;
                while((n=in.read(buf))!=-1){out.write(buf,0,n);if(out.size()>1048576)throw new IOException("GitHub-Antwort zu groß");}
                json=new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8));
            }
            if(json.optBoolean("draft")||json.optBoolean("prerelease"))return null;
            String tag=json.getString("tag_name");
            if(!tag.matches("v[0-9]+\\.[0-9]+\\.[0-9]+"))throw new IOException("Unbekannte Release-Version");
            String version=tag.substring(1);
            if(compare(version,installed)<=0)return null;
            String expected=DOWNLOAD+tag+"/Baerenhoehle.apk";
            JSONArray assets=json.getJSONArray("assets");
            for(int i=0;i<assets.length();i++){
                JSONObject a=assets.getJSONObject(i);
                if("Baerenhoehle.apk".equals(a.optString("name"))&&expected.equals(a.optString("browser_download_url"))
                    &&"uploaded".equals(a.optString("state"))&&a.optLong("size")>0)return new Release(version,expected);
            }
            throw new IOException("Neue Version vorhanden, APK fehlt");
        }finally{c.disconnect();}
    }
}
