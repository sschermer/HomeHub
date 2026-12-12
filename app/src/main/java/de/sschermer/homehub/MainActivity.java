package de.sschermer.homehub;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.*;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
    private final Map<String,Lamp> lamps=new LinkedHashMap<>();
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ExecutorService network=Executors.newFixedThreadPool(4);
    private final Handler handler=new Handler(Looper.getMainLooper());
    private CredentialStore credentialStore;
    private CredentialStore.Credentials credentials;
    private LinearLayout root,devices;
    private TextView status,levelText,temperatureText,selectionInfo;
    private SeekBar level,temperature;
    private Spinner target;
    private final List<Target> targets=new ArrayList<>();
    private String selectedKey="all";
    private ToneGenerator tones;
    private boolean busy,checkingUpdate;
    private TextView voiceStatus,voiceResult;
    private TextView wakeSoundStatus;
    private Switch voiceSwitch;
    private boolean syncingVoice;
    private long observedVoiceAction;
    private final Runnable voiceTick=new Runnable(){public void run(){updateVoiceUi();handler.postDelayed(this,800);}};
    private SwipeRefreshLayout refresh;
    private TextView updateStatus;
    private final ExecutorService updateWorker=Executors.newSingleThreadExecutor();
    private int pad;
    private static final class Target {
        final String key,label;
        final List<String> ids;
        Target(String key,String label,List<String> ids){this.key=key;this.label=label;this.ids=ids;}
        @Override public String toString(){return label;}
    }
    private static final class Probe {
        final String host,expected;
        JSONObject info;
        String id,error;
        Probe(String host,String expected){this.host=host;this.expected=expected;}
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        credentialStore=new CredentialStore(this);
        loadLamps();
        String startup="Bereit.";
        try{credentials=credentialStore.load();}catch(Exception e){startup="Gespeicherte Anmeldung nicht lesbar. Bitte neu anmelden.";}
        pad=(int)(16*getResources().getDisplayMetrics().density);
        ScrollView scroll=new ScrollView(this);
        refresh=new SwipeRefreshLayout(this);
        refresh.addView(scroll,new android.view.ViewGroup.LayoutParams(-1,-1));
        refresh.setOnChildScrollUpCallback((layout,child)->scroll.canScrollVertically(-1));
        refresh.setOnRefreshListener(this::refreshAll);
        root=vertical();root.setPadding(pad,pad*2,pad,pad);scroll.addView(root);setContentView(refresh);
        TextView title=text(root,"Bärenhöhle",30);
        text(root,installedVersion()+" · Lokale Lichtsteuerung",14);
        text(root,"Nach unten ziehen: Lampen und Updates aktualisieren",13);
        updateStatus=text(root,"Updates: noch nicht geprüft",13);
        button(root,"Nach App-Updates suchen",this::checkUpdate);
        voiceSwitch=new Switch(this);voiceSwitch.setText("Sprachassistent (Bärenhöhle)");root.addView(voiceSwitch);
        voiceStatus=text(root,"Deaktiviert",14);voiceResult=text(root,"",13);
        wakeSoundStatus=text(root,WakeSound.get(this)==null?"Aktivierungston: Standard":"Aktivierungston: Eigene WAV-Datei",13);
        button(root,"Aktivierungston auswählen",this::chooseWakeSound);
        button(root,"Standardton wiederherstellen",()->{WakeSound.reset(this);wakeSoundStatus.setText("Aktivierungston: Standard");});
        voiceSwitch.setOnCheckedChangeListener((v,checked)->{if(!syncingVoice){if(checked)enableVoice();else stopService(new Intent(this,VoiceService.class));}});
        button(root,"Sprachbefehle – Beispiele",()->new AlertDialog.Builder(this).setTitle("Bärenhöhle").setMessage("Erst Bärenhöhle sagen, Signalton abwarten, dann z. B.:\n\nMach das Licht aus.\nSchalte das Wohnzimmerlicht ein.\nDimme die Leselampe auf 30 Prozent.\nStelle das Licht auf Blau.\nMach das Licht etwas heller.").setPositiveButton("OK",null).show());
        LinearLayout tools=horizontal(root);
        button(tools,"Tapo-Anmeldung",this::loginDialog);
        button(tools,"Suchen / aktualisieren",this::refreshAll);
        button(root,"Lampe per IP hinzufügen",this::ipDialog);
        status=text(root,credentials==null?startup+" Anmeldung erforderlich.":startup,14);
        text(root,"Steuerung",20);
        target=new Spinner(this);root.addView(target,new LinearLayout.LayoutParams(-1,-2));
        selectionInfo=text(root,"",14);
        target.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            @Override public void onItemSelected(android.widget.AdapterView<?> parent,View view,int position,long id){
                Object item=parent.getItemAtPosition(position);
                if(item instanceof Target){selectedKey=((Target)item).key;updateSelection();}
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent){}
        });
        LinearLayout power=horizontal(root);
        button(power,"Einschalten",()->controlSelected(param("device_on",true)));
        button(power,"Ausschalten",()->controlSelected(param("device_on",false)));
        LinearLayout all=horizontal(root);
        button(all,"Alle an",()->control(new ArrayList<>(lamps.keySet()),param("device_on",true)));
        button(all,"Alle aus",()->control(new ArrayList<>(lamps.keySet()),param("device_on",false)));
        levelText=text(root,"",14);level=slider(root,99,49,1,levelText,"Helligkeit: "," %");
        button(root,"Helligkeit setzen",()->controlSelected(param("brightness",level.getProgress()+1)));
        temperatureText=text(root,"",14);temperature=slider(root,4000,2000,2500,temperatureText,"Weißtemperatur: "," K");
        button(root,"Weißtemperatur setzen",()->controlSelected(param("color_temp",temperature.getProgress()+2500)));
        LinearLayout colors=horizontal(root);
        button(colors,"Rot",()->color(0));button(colors,"Grün",()->color(120));button(colors,"Blau",()->color(240));
        text(root,"Meine Lampen",20);
        devices=vertical();root.addView(devices);
        try{tones=new ToneGenerator(AudioManager.STREAM_MUSIC,65);}catch(Exception ignored){}
        if(android.os.Build.VERSION.SDK_INT>=35){
            root.setOnApplyWindowInsetsListener((view,insets)->{
                android.graphics.Insets s=insets.getInsets(WindowInsets.Type.systemBars());
                view.setPadding(pad+s.left,pad+s.top,pad+s.right,pad+s.bottom);return insets;
            });
            root.requestApplyInsets();
        }
        render();
        if(credentials!=null)scan(null);
    }
    private void chooseWakeSound(){
        Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.setType("audio/*");
        try{startActivityForResult(pick,73);}
        catch(Exception e){wakeSoundStatus.setText("Dateiauswahl nicht verfügbar");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=73||result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();
        wakeSoundStatus.setText("Aktivierungston wird importiert …");
        updateWorker.execute(()->{
            try{
                WakeSound.save(getApplicationContext(),uri);
                runOnUiThread(()->{if(!isDestroyed())wakeSoundStatus.setText("Aktivierungston: Eigene WAV-Datei");});
            }catch(Exception e){
                runOnUiThread(()->{if(!isDestroyed())wakeSoundStatus.setText("Import fehlgeschlagen: "+e.getMessage());});
            }
        });
    }
    private void enableVoice(){
        if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},71);return;
        }
        if(android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},72);return;
        }
        startVoice();
    }
    private void startVoice(){
        if(isFinishing()||isDestroyed())return;
        try{startForegroundService(new Intent(this,VoiceService.class));voiceStatus.setText("Sprachassistent startet …");}
        catch(Exception e){voiceStatus.setText("Start fehlgeschlagen: "+e.getClass().getSimpleName());updateVoiceUi();}
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){
        super.onRequestPermissionsResult(code,permissions,results);
        if(code==71){if(results.length>0&&results[0]==android.content.pm.PackageManager.PERMISSION_GRANTED)enableVoice();else{VoiceService.status="Mikrofonberechtigung fehlt";updateVoiceUi();}}
        else if(code==72)startVoice();
    }
    private void updateVoiceUi(){
        if(voiceSwitch==null)return;
        syncingVoice=true;voiceSwitch.setChecked(VoiceService.running);syncingVoice=false;
        voiceStatus.setText(VoiceService.status);voiceResult.setText(VoiceService.lastResult);
        if(VoiceService.lastAction!=observedVoiceAction&&!busy&&credentials!=null){
            observedVoiceAction=VoiceService.lastAction;scan(null);
        }
    }
    @Override protected void onResume(){super.onResume();handler.removeCallbacks(voiceTick);handler.post(voiceTick);}
    @Override protected void onPause(){handler.removeCallbacks(voiceTick);super.onPause();}
    private String installedVersion(){
        try{return getPackageManager().getPackageInfo(getPackageName(),0).versionName;}
        catch(Exception e){return "0.3.2";}
    }
    private void syncRefresh(){if(refresh!=null)refresh.setRefreshing(busy||checkingUpdate);}
    private void refreshAll(){
        if(!busy&&credentials!=null)scan(null);
        checkUpdate();syncRefresh();
    }
    private void checkUpdate(){
        if(checkingUpdate)return;
        checkingUpdate=true;updateStatus.setText("Updates: Suche läuft …");syncRefresh();
        String installed=installedVersion();
        updateWorker.execute(()->{
            try{
                UpdateChecker.Release release=UpdateChecker.check(installed);
                runOnUiThread(()->{
                    checkingUpdate=false;if(isDestroyed()||isFinishing())return;syncRefresh();
                    if(release==null){updateStatus.setText("Updates: keine neuere veröffentlichte Version gefunden");return;}
                    updateStatus.setText("Update verfügbar: "+release.version);
                    new AlertDialog.Builder(this).setTitle("Bärenhöhle "+release.version+" verfügbar")
                        .setMessage("Installiert: "+installed+"\\nNeu: "+release.version+"\\n\\nDie signierte APK wird im Browser heruntergeladen. Öffne sie anschließend und bestätige das Android-Update. Deine App-Daten bleiben erhalten.")
                        .setNegativeButton("Später",null)
                        .setPositiveButton("APK herunterladen",(d,w)->{
                            try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(release.url)));}
                            catch(Exception e){updateStatus.setText("Download konnte nicht geöffnet werden.");}
                        }).show();
                });
            }catch(Exception e){
                runOnUiThread(()->{
                    checkingUpdate=false;if(isDestroyed()||isFinishing())return;syncRefresh();
                    updateStatus.setText("Updates: Prüfung fehlgeschlagen (Internet/GitHub). Erneut nach unten ziehen.");
                });
            }
        });
    }
    private LinearLayout vertical(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout horizontal(LinearLayout parent){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);parent.addView(l);return l;}
    private TextView text(LinearLayout parent,String value,int size){TextView t=new TextView(this);t.setText(value);t.setTextSize(size);parent.addView(t);return t;}
    private void button(LinearLayout parent,String label,Runnable task){
        Button b=new Button(this);b.setText(label);b.setAllCaps(false);
        b.setOnClickListener(v->{if(!busy)task.run();else Toast.makeText(this,"Bitte laufenden Vorgang abwarten",Toast.LENGTH_SHORT).show();});
        if(parent.getOrientation()==LinearLayout.HORIZONTAL)parent.addView(b,new LinearLayout.LayoutParams(0,-2,1));
        else parent.addView(b,new LinearLayout.LayoutParams(-1,-2));
    }
    private EditText field(LinearLayout parent,String hint,String value,int type){
        EditText e=new EditText(this);e.setHint(hint);e.setInputType(type);e.setSingleLine(true);e.setText(value);e.setSaveEnabled(false);parent.addView(e);return e;
    }
    private LinearLayout dialogBody(){LinearLayout l=vertical();l.setPadding(pad,0,pad,0);return l;}
    private SeekBar slider(LinearLayout parent,int max,int start,int offset,TextView text,String prefix,String suffix){
        SeekBar s=new SeekBar(this);s.setMax(max);s.setProgress(start);parent.addView(s);text.setText(prefix+(start+offset)+suffix);
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int n,boolean user){text.setText(prefix+(n+offset)+suffix);}
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){}
        });return s;
    }
    private void loginDialog(){
        LinearLayout body=dialogBody();
        text(body,"Zugangsdaten bleiben verschlüsselt auf diesem Gerät.",14);
        EditText email=field(body,"Tapo-E-Mail",credentials==null?"":credentials.email,InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        EditText pass=field(body,"Tapo-Passwort",credentials==null?"":credentials.password,InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Tapo-Anmeldung").setView(body)
            .setPositiveButton("Speichern",null).setNegativeButton("Abbrechen",null)
            .setNeutralButton("Löschen",(d,w)->{
                try{credentialStore.clear();credentials=null;for(Lamp l:lamps.values())l.reachable=false;render();status.setText("Anmeldung gelöscht.");}
                catch(Exception e){credentials=null;status.setText("Anmeldung konnte nicht vollständig gelöscht werden.");errorTone();}
            }).create();
        dialog.setOnShowListener(x->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String user=email.getText().toString().trim(),password=pass.getText().toString();
            if(user.isEmpty()||password.isEmpty()){email.setError("E-Mail und Passwort erforderlich");return;}
            try{
                CredentialStore.Credentials next=new CredentialStore.Credentials(user,password);
                credentialStore.save(next);credentials=next;dialog.dismiss();scan(null);
            }catch(Exception e){pass.setError("Sichere Speicherung fehlgeschlagen");errorTone();}
        }));dialog.show();
    }
    private void ipDialog(){
        if(!hasCredentials())return;
        LinearLayout body=dialogBody();
        EditText ip=field(body,"Lokale IPv4-Adresse","",InputType.TYPE_CLASS_PHONE);
        new AlertDialog.Builder(this).setTitle("Lampe hinzufügen").setView(body).setNegativeButton("Abbrechen",null)
            .setPositiveButton("Verbinden",(d,w)->{String host=ip.getText().toString().trim();if(!host.isEmpty())scan(host);}).show();
    }
    private void editLamp(Lamp lamp){
        LinearLayout body=dialogBody();
        text(body,"Tapo-Name: "+(lamp.tapoName.isEmpty()?"–":lamp.tapoName),14);
        EditText name=field(body,"Eigener Name (optional)",lamp.name,InputType.TYPE_CLASS_TEXT);
        EditText room=field(body,"Raum, z. B. Wohnzimmer",lamp.room,InputType.TYPE_CLASS_TEXT);
        EditText groups=field(body,"Gruppen, durch Komma getrennt",lamp.groups,InputType.TYPE_CLASS_TEXT);
        EditText aliases=field(body,"Rufnamen, durch Komma getrennt",lamp.aliases,InputType.TYPE_CLASS_TEXT);
        new AlertDialog.Builder(this).setTitle("Lampe bearbeiten").setView(body).setNegativeButton("Abbrechen",null)
            .setNeutralButton("Entfernen",(d,w)->new AlertDialog.Builder(this).setTitle("Lampe aus Bärenhöhle entfernen?")
                .setMessage("Die Lampe bleibt in Tapo eingerichtet und kann bei der nächsten Suche erneut erscheinen.")
                .setNegativeButton("Abbrechen",null).setPositiveButton("Entfernen",(dd,ww)->{lamps.remove(lamp.id);saveLamps();render();}).show())
            .setPositiveButton("Speichern",(d,w)->{
                lamp.name=name.getText().toString().trim();lamp.room=room.getText().toString().trim();
                lamp.groups=groups.getText().toString().trim();lamp.aliases=aliases.getText().toString().trim();
                saveLamps();render();
            }).show();
    }
    private void loadLamps(){
        try{
            JSONArray list=new JSONArray(getSharedPreferences("devices",MODE_PRIVATE).getString("lamps","[]"));
            for(int i=0;i<list.length();i++){Lamp l=Lamp.fromJson(list.getJSONObject(i));lamps.put(l.id,l);}
        }catch(Exception e){lamps.clear();}
    }
    private void saveLamps(){
        try{
            JSONArray list=new JSONArray();for(Lamp l:lamps.values())list.put(l.toJson());
            if(!getSharedPreferences("devices",MODE_PRIVATE).edit().putString("lamps",list.toString()).commit())
                throw new java.io.IOException("Speicherung fehlgeschlagen");
        }catch(Exception e){Toast.makeText(this,"Geräteverwaltung konnte nicht gespeichert werden",Toast.LENGTH_LONG).show();}
    }
    private void render(){
        String keep=selectedKey;targets.clear();
        List<Lamp> sorted=new ArrayList<>(lamps.values());sorted.sort(Comparator.comparing(Lamp::label,String.CASE_INSENSITIVE_ORDER));
        targets.add(new Target("all","Alle Lampen",new ArrayList<>(lamps.keySet())));
        Map<String,List<String>> rooms=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Map<String,List<String>> groups=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for(Lamp l:sorted){
            if(!l.room.isEmpty())rooms.computeIfAbsent(l.room,k->new ArrayList<>()).add(l.id);
            for(String g:Lamp.terms(l.groups)){List<String> ids=groups.computeIfAbsent(g,k->new ArrayList<>());if(!ids.contains(l.id))ids.add(l.id);}
        }
        rooms.forEach((name,ids)->targets.add(new Target("room:"+name,"Raum: "+name,ids)));
        groups.forEach((name,ids)->targets.add(new Target("group:"+name,"Gruppe: "+name,ids)));
        for(Lamp l:sorted)targets.add(new Target("lamp:"+l.id,l.label(),Collections.singletonList(l.id)));
        ArrayAdapter<Target> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,new ArrayList<>(targets));
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);target.setAdapter(adapter);
        int index=0;for(int i=0;i<targets.size();i++)if(targets.get(i).key.equals(keep)){index=i;break;}
        target.setSelection(index);selectedKey=targets.get(index).key;
        devices.removeAllViews();
        if(sorted.isEmpty())text(devices,"Noch keine Lampen gespeichert.",14);
        for(Lamp l:sorted){
            LinearLayout card=vertical();card.setPadding(0,pad/2,0,pad/2);devices.addView(card);
            text(card,l.label(),19);
            String location=(l.room.isEmpty()?"Kein Raum":l.room)+(l.groups.isEmpty()?"":" · "+l.groups);
            text(card,location+" · "+l.ip,13);
            text(card,l.reachable?(l.on?"An · "+l.brightness+" %":"Aus"):"Nicht erreichbar / Status unbekannt",14);
            LinearLayout row=horizontal(card);
            button(row,"An",()->control(Collections.singletonList(l.id),param("device_on",true)));
            button(row,"Aus",()->control(Collections.singletonList(l.id),param("device_on",false)));
            button(row,"Bearbeiten",()->editLamp(l));
            View line=new View(this);line.setBackgroundColor(0x337F7F7F);devices.addView(line,new LinearLayout.LayoutParams(-1,1));
        }
        updateSelection();
    }
    private Target selected(){Object obj=target.getSelectedItem();return obj instanceof Target?(Target)obj:null;}
    private void updateSelection(){
        Target t=selected();if(t==null)return;
        int online=0,on=0;Lamp single=null;
        for(String id:t.ids){Lamp l=lamps.get(id);if(l!=null&&l.reachable){online++;if(l.on)on++;single=l;}}
        selectionInfo.setText(t.ids.size()+" Lampen · "+online+" erreichbar · "+on+" an");
        if(t.ids.size()==1&&single!=null){
            level.setProgress(Math.max(0,Math.min(99,single.brightness-1)));
            if(single.temperature>=2500&&single.temperature<=6500)temperature.setProgress(single.temperature-2500);
        }
    }
    private boolean hasCredentials(){if(credentials!=null)return true;status.setText("Bitte zuerst Tapo-Anmeldung speichern.");loginDialog();return false;}
    private JSONObject param(String key,Object value){try{return new JSONObject().put(key,value);}catch(Exception e){throw new IllegalArgumentException(e);}}
    private void color(int hue){try{controlSelected(new JSONObject().put("hue",hue).put("saturation",100).put("color_temp",0));}catch(Exception e){errorTone();}}
    private void controlSelected(JSONObject change){Target t=selected();if(t!=null)control(new ArrayList<>(t.ids),change);}
    private Probe probe(String host,String expected,CredentialStore.Credentials auth,JSONObject change){
        Probe p=new Probe(host,expected);
        try{
            TapoClient lamp=new TapoClient(host);lamp.login(auth.email,auth.password);
            JSONObject info=lamp.request("get_device_info",null);
            String id=Lamp.identity(info);
            if(expected!=null&&!expected.equals(id))throw new java.io.IOException("Geräte-ID geändert. Bitte WLAN-Suche starten.");
            if(change!=null){
                lamp.request("set_device_info",change);
                info=lamp.request("get_device_info",null);
                if(!id.equals(Lamp.identity(info)))throw new java.io.IOException("Geräte-ID unerwartet geändert");
                for(String key: new String[]{"device_on","brightness","color_temp","hue","saturation"}){
                    if(!change.has(key))continue;
                    if(!info.has(key)||!String.valueOf(change.get(key)).equals(String.valueOf(info.get(key))))
                        throw new java.io.IOException("Gerät bestätigt Einstellung nicht: "+key);
                }
            }
            p.id=id;p.info=info;
        }catch(Exception e){p.error=e instanceof java.io.IOException?e.getMessage():e.getClass().getSimpleName();}
        return p;
    }
    private List<Probe> execute(List<Callable<Probe>> jobs) throws Exception{
        List<Probe> out=new ArrayList<>();
        for(Future<Probe> result:network.invokeAll(jobs))out.add(result.get());
        return out;
    }
    private void scan(String manual){
        if(!hasCredentials())return;
        final CredentialStore.Credentials auth=credentials;
        Set<String> known=new LinkedHashSet<>();for(Lamp l:lamps.values())if(!l.ip.isEmpty())known.add(l.ip);
        busy=true;status.setText("Suche und lese Lampen …");
        worker.execute(()->{
            android.net.wifi.WifiManager wifi=(android.net.wifi.WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);
            android.net.wifi.WifiManager.MulticastLock lock=null;
            Set<String> hosts=new LinkedHashSet<>();String discoveryError=null;
            try{
                if(manual!=null)hosts.add(manual);
                else{
                    try{
                        if(wifi!=null){lock=wifi.createMulticastLock("homehub-discovery");lock.acquire();}
                        hosts.addAll(TapoClient.discover().keySet());
                    }catch(Exception e){discoveryError="WLAN-Suche nicht vollständig";}
                    finally{if(lock!=null&&lock.isHeld())lock.release();}
                    hosts.addAll(known);
                }
                List<Callable<Probe>> jobs=new ArrayList<>();
                for(String host:hosts)jobs.add(()->probe(host,null,auth,null));
                List<Probe> results=execute(jobs);
                final String warning=discoveryError;
                runOnUiThread(()->{
                    busy=false;if(isDestroyed())return;syncRefresh();
                    if(manual==null)for(Lamp l:lamps.values())l.reachable=false;
                    Set<String> seen=new HashSet<>();int failed=0;String first="";
                    for(Probe p:results){
                        if(p.info==null){failed++;if(first.isEmpty())first=p.error;continue;}
                        if(seen.add(p.id)){Lamp l=lamps.computeIfAbsent(p.id,Lamp::new);l.update(p.host,p.info);}
                    }
                    saveLamps();render();
                    status.setText(seen.size()+" Lampe(n) erreicht · "+failed+" fehlgeschlagen"+(first.isEmpty()?"":" · "+first)
                        +(warning==null?"":" · "+warning)+(hosts.isEmpty()?" · IP manuell hinzufügen möglich.":""));
                    if(failed>0||warning!=null)errorTone();
                });
            }catch(Exception e){failure("Suche fehlgeschlagen: "+e.getClass().getSimpleName());}
        });
    }
    private void control(List<String> ids,JSONObject change){
        if(!hasCredentials())return;
        if(ids.isEmpty()){status.setText("Keine Lampe ausgewählt.");errorTone();return;}
        CredentialStore.Credentials auth=credentials;
        List<Callable<Probe>> jobs=new ArrayList<>();
        for(String id:new LinkedHashSet<>(ids)){
            Lamp l=lamps.get(id);if(l==null)continue;String host=l.ip;
            jobs.add(()->probe(host,id,auth,change));
        }
        busy=true;status.setText("Steuere "+jobs.size()+" Lampe(n) …");
        worker.execute(()->{
            try{
                List<Probe> results=execute(jobs);
                runOnUiThread(()->{
                    busy=false;if(isDestroyed())return;syncRefresh();
                    int ok=0;List<String> failures=new ArrayList<>();
                    for(Probe p:results){
                        Lamp l=lamps.get(p.expected);if(l==null)continue;
                        if(p.info!=null){l.update(p.host,p.info);ok++;}
                        else{l.reachable=false;failures.add(l.label()+": "+p.error);}
                    }
                    saveLamps();render();
                    status.setText(ok+" von "+results.size()+" bestätigt"+(failures.isEmpty()?"":" · "+android.text.TextUtils.join(" | ",failures)));
                    if(!failures.isEmpty())errorTone();else if(tones!=null)tones.startTone(ToneGenerator.TONE_PROP_ACK,120);
                });
            }catch(Exception e){failure("Steuerung fehlgeschlagen: "+e.getClass().getSimpleName());}
        });
    }
    private void failure(String message){runOnUiThread(()->{busy=false;if(isDestroyed())return;syncRefresh();status.setText(message);errorTone();});}
    private void errorTone(){if(tones==null)return;for(int i=0;i<3;i++)handler.postDelayed(()->{if(tones!=null)tones.startTone(ToneGenerator.TONE_PROP_BEEP,90);},i*170L);}
    @Override protected void onDestroy(){worker.shutdownNow();network.shutdownNow();updateWorker.shutdownNow();handler.removeCallbacksAndMessages(null);if(tones!=null){tones.release();tones=null;}super.onDestroy();}
}
