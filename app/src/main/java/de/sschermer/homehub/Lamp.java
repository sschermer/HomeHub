package de.sschermer.homehub;

import android.util.Base64;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class Lamp {
    final String id;
    String ip="", model="", tapoName="", name="", room="", groups="", aliases="";
    boolean reachable=false, on=false;
    int brightness=50, temperature=4500, hue=0, saturation=0;
    Lamp(String id){this.id=id;}
    String label(){return name.isEmpty()?(tapoName.isEmpty()?model+" · "+ip:tapoName):name;}
    static String identity(JSONObject info) throws java.io.IOException {
        if(info==null||!info.optString("model","").toUpperCase(Locale.ROOT).startsWith("L530"))
            throw new java.io.IOException("Kein unterstütztes L530-Leuchtmittel");
        String id=info.optString("device_id","").trim();
        if(!id.isEmpty())return "id:"+id.toLowerCase(Locale.ROOT);
        String mac=info.optString("mac","").replaceAll("[^0-9A-Fa-f]","").toLowerCase(Locale.ROOT);
        if(mac.length()==12)return "mac:"+mac;
        throw new java.io.IOException("Stabile Geräte-ID fehlt");
    }
    private static String nickname(String raw){
        if(raw.isEmpty())return "";
        try {
            String decoded=new String(Base64.decode(raw,Base64.DEFAULT),StandardCharsets.UTF_8).trim();
            if(!decoded.isEmpty()&&decoded.indexOf('\uFFFD')<0&&decoded.codePoints().noneMatch(Character::isISOControl))return decoded;
        }catch(IllegalArgumentException ignored){}
        return raw;
    }
    void update(String host,JSONObject info){
        ip=host;model=info.optString("model",model);
        String nickname=nickname(info.optString("nickname",""));
        if(!nickname.isEmpty())tapoName=nickname;
        on=info.optBoolean("device_on");brightness=info.optInt("brightness",50);
        temperature=info.optInt("color_temp",0);hue=info.optInt("hue",0);saturation=info.optInt("saturation",0);
        reachable=true;
    }
    static Set<String> terms(String s){
        Set<String> terms=new LinkedHashSet<>();
        for(String term:s.split("[,;]")){String trimmed=term.trim();if(!trimmed.isEmpty())terms.add(trimmed);}
        return terms;
    }
    JSONObject toJson() throws Exception {
        return new JSONObject().put("id",id).put("ip",ip).put("model",model).put("tapoName",tapoName)
            .put("name",name).put("room",room).put("groups",groups).put("aliases",aliases);
    }
    static Lamp fromJson(JSONObject j) throws Exception {
        Lamp l=new Lamp(j.getString("id"));l.ip=j.optString("ip");l.model=j.optString("model");l.tapoName=j.optString("tapoName");
        l.name=j.optString("name");l.room=j.optString("room");l.groups=j.optString("groups");l.aliases=j.optString("aliases");return l;
    }
}
