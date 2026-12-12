package de.sschermer.homehub;

import android.content.Context;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;

final class VoiceActions {
    static String execute(Context context,String spoken) throws Exception {
        CredentialStore.Credentials auth=new CredentialStore(context).load();
        if(auth==null)throw new IllegalStateException("Tapo-Anmeldung fehlt");
        JSONArray data=new JSONArray(context.getSharedPreferences("devices",Context.MODE_PRIVATE).getString("lamps","[]"));
        Map<String,Lamp> lamps=new LinkedHashMap<>();
        Map<String,Set<String>> rooms=new LinkedHashMap<>(),groups=new LinkedHashMap<>(),names=new LinkedHashMap<>();
        for(int i=0;i<data.length();i++){
            Lamp l=Lamp.fromJson(data.getJSONObject(i));lamps.put(l.id,l);
            Set<String> single=Collections.singleton(l.id);
            VoiceCommand.register(names,l.label(),single);VoiceCommand.register(names,l.tapoName,single);
            for(String alias:Lamp.terms(l.aliases))VoiceCommand.register(names,alias,single);
            if(!l.room.isEmpty())rooms.computeIfAbsent(VoiceCommand.normalize(l.room),k->new LinkedHashSet<>()).add(l.id);
            for(String g:Lamp.terms(l.groups))groups.computeIfAbsent(VoiceCommand.normalize(g),k->new LinkedHashSet<>()).add(l.id);
        }
        rooms.forEach((name,ids)->VoiceCommand.register(names,name,ids));
        groups.forEach((name,ids)->VoiceCommand.register(names,name,ids));
        VoiceCommand c=VoiceCommand.parse(spoken,names,lamps.keySet());
        // Resolve current addresses via discovery before acting, and verify identity before every write.
        Map<String,String> addresses=new LinkedHashMap<>();
        for(String id:c.ids)addresses.put(id,lamps.get(id).ip);
        try{
            for(String ip:TapoClient.discover().keySet()){
                try{
                    TapoClient client=new TapoClient(ip);client.login(auth.email,auth.password);
                    String id=Lamp.identity(client.request("get_device_info",null));
                    if(c.ids.contains(id))addresses.put(id,ip);
                }catch(Exception ignored){}
            }
        }catch(Exception ignored){}
        ExecutorService pool=Executors.newFixedThreadPool(4);
        int ok=0;
        try{
            List<Callable<Boolean>> jobs=new ArrayList<>();
            for(String id:c.ids){String ip=addresses.get(id);jobs.add(()->apply(ip,id,auth,c));}
            for(Future<Boolean> f:pool.invokeAll(jobs))if(Boolean.TRUE.equals(f.get()))ok++;
        }finally{pool.shutdownNow();}
        if(ok!=c.ids.size())throw new IllegalStateException(ok+" von "+c.ids.size()+" Lampen bestätigt");
        return ok+" Lampe(n) bestätigt";
    }
    private static boolean apply(String ip,String id,CredentialStore.Credentials auth,VoiceCommand command){
        try{
            TapoClient client=new TapoClient(ip);client.login(auth.email,auth.password);
            JSONObject info=client.request("get_device_info",null);
            if(!id.equals(Lamp.identity(info)))return false;
            JSONObject change=new JSONObject();
            int v=command.value;
            switch(command.action){
                case "power":change.put("device_on",v!=0);break;
                case "brightness":change.put("brightness",v);break;
                case "brightnessDelta":change.put("brightness",Math.max(1,Math.min(100,info.optInt("brightness",50)+v)));break;
                case "temperature":change.put("color_temp",v);break;
                case "temperatureDelta":
                    int temp=info.optInt("color_temp",4500);if(temp<2500||temp>6500)temp=4500;
                    change.put("color_temp",Math.max(2500,Math.min(6500,temp+v)));break;
                case "hue":change.put("hue",v).put("saturation",100).put("color_temp",0);break;
                default:return false;
            }
            client.request("set_device_info",change);
            JSONObject after=client.request("get_device_info",null);
            if(!id.equals(Lamp.identity(after)))return false;
            Iterator<String> keys=change.keys();
            while(keys.hasNext()){String k=keys.next();if(!after.has(k)||!String.valueOf(after.get(k)).equals(String.valueOf(change.get(k))))return false;}
            return true;
        }catch(Exception e){return false;}
    }
}
