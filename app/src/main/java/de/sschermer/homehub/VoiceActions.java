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
        // Fast path: use known addresses; rediscover only for failures before a write.
        ExecutorService pool=Executors.newFixedThreadPool(4);
        int ok=0;
        Set<String> retry=new LinkedHashSet<>();
        try{
            List<String> ids=new ArrayList<>(c.ids);
            List<Callable<Integer>> jobs=new ArrayList<>();
            for(String id:ids){String ip=lamps.get(id).ip;jobs.add(()->apply(ip,id,auth,c));}
            List<Future<Integer>> results=pool.invokeAll(jobs);
            for(int i=0;i<results.size();i++){
                int outcome=results.get(i).get();
                if(outcome==1)ok++;else if(outcome==0)retry.add(ids.get(i));
            }
            if(!retry.isEmpty()){
                Map<String,String> recovered=new LinkedHashMap<>();
                try{
                    List<String> hosts=new ArrayList<>(TapoClient.discover().keySet());
                    List<Callable<String>> identify=new ArrayList<>();
                    for(String host:hosts)identify.add(()->{
                        try{
                            TapoClient client=new TapoClient(host);client.login(auth.email,auth.password);
                            return Lamp.identity(client.request("get_device_info",null));
                        }catch(Exception e){return null;}
                    });
                    List<Future<String>> identities=pool.invokeAll(identify);
                    for(int i=0;i<hosts.size();i++){String id=identities.get(i).get();if(id!=null&&retry.contains(id))recovered.put(id,hosts.get(i));}
                }catch(Exception ignored){}
                List<Callable<Integer>> fallback=new ArrayList<>();
                for(String id:retry){String ip=recovered.get(id);if(ip!=null)fallback.add(()->apply(ip,id,auth,c));}
                for(Future<Integer> f:pool.invokeAll(fallback))if(f.get()==1)ok++;
            }
        }finally{pool.shutdownNow();}
        if(ok!=c.ids.size())throw new IllegalStateException(ok+" von "+c.ids.size()+" Lampen bestätigt");
        return ok+" Lampe(n) bestätigt";
    }
    private static int apply(String ip,String id,CredentialStore.Credentials auth,VoiceCommand command){
        boolean writeAttempted=false;
        try{
            TapoClient client=new TapoClient(ip);client.login(auth.email,auth.password);
            JSONObject info=client.request("get_device_info",null);
            if(!id.equals(Lamp.identity(info)))return 0;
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
                default:return -1;
            }
            writeAttempted=true;
            client.request("set_device_info",change);
            JSONObject after=client.request("get_device_info",null);
            if(!id.equals(Lamp.identity(after)))return -1;
            Iterator<String> keys=change.keys();
            while(keys.hasNext()){String k=keys.next();if(!after.has(k)||!String.valueOf(after.get(k)).equals(String.valueOf(change.get(k))))return -1;}
            return 1;
        }catch(Exception e){return writeAttempted?-1:0;}
    }
}
