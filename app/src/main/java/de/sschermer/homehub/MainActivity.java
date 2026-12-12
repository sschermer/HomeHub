package de.sschermer.homehub;

import android.app.Activity;
import android.os.Bundle;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import org.json.JSONObject;
import java.util.Map;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
    private EditText email,password,ip;
    private TextView status,levelText,temperatureText;
    private SeekBar level,temperature;
    private LinearLayout root,devices,actions;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private ToneGenerator tones;
    private boolean busy;
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        ScrollView scroll=new ScrollView(this);
        root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        int p=(int)(20*getResources().getDisplayMetrics().density);
        root.setPadding(p,p*2,p,p);scroll.addView(root);setContentView(scroll);
        TextView title=new TextView(this);title.setText("Bärenhöhle");title.setTextSize(30);root.addView(title);
        TextView sub=new TextView(this);sub.setText("0.1.0 · Lokale Lichtsteuerung · Tapo L530");root.addView(sub);
        email=field("Tapo-E-Mail",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        password=field("Tapo-Passwort",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        email.setSaveEnabled(false);password.setSaveEnabled(false);
        ip=field("Lokale IPv4-Adresse der Lampe",InputType.TYPE_CLASS_PHONE);
        button(root,"Lampen im WLAN suchen",()->scan());
        devices=new LinearLayout(this);devices.setOrientation(LinearLayout.VERTICAL);root.addView(devices);
        status=new TextView(this);status.setText("Bereit. WLAN und Tapo-Drittanbieter-Kompatibilität prüfen.");root.addView(status);
        actions=new LinearLayout(this);actions.setOrientation(LinearLayout.VERTICAL);root.addView(actions);
        button(actions,"Status abfragen",()->command(null));
        button(actions,"Einschalten",()->command(param("device_on",true)));
        button(actions,"Ausschalten",()->command(param("device_on",false)));
        levelText=new TextView(this);actions.addView(levelText);
        level=slider(actions,99,49,1,levelText,"Helligkeit: "," %");
        button(actions,"Helligkeit setzen",()->command(param("brightness",level.getProgress()+1)));
        temperatureText=new TextView(this);actions.addView(temperatureText);
        temperature=slider(actions,4000,2000,2500,temperatureText,"Farbtemperatur: "," K");
        button(actions,"Weißtemperatur setzen",()->command(param("color_temp",temperature.getProgress()+2500)));
        LinearLayout colors=new LinearLayout(this);actions.addView(colors);
        button(colors,"Rot",()->color(0));button(colors,"Grün",()->color(120));button(colors,"Blau",()->color(240));
        try{tones=new ToneGenerator(AudioManager.STREAM_MUSIC,65);}catch(Exception ignored){}
        if(android.os.Build.VERSION.SDK_INT>=35){
            root.setOnApplyWindowInsetsListener((view,insets)->{
                android.graphics.Insets s=insets.getInsets(WindowInsets.Type.systemBars());
                view.setPadding(p+s.left,p+s.top,p+s.right,p+s.bottom);return insets;
            });
            root.requestApplyInsets();
        }
    }
    private EditText field(String hint,int type){
        EditText e=new EditText(this);e.setHint(hint);e.setInputType(type);e.setSingleLine(true);root.addView(e);return e;
    }
    private void button(LinearLayout target,String label,Runnable task){
        Button b=new Button(this);b.setText(label);b.setOnClickListener(v->{if(!busy)task.run();});target.addView(b);
    }
    private SeekBar slider(LinearLayout target,int max,int start,int offset,TextView text,String prefix,String suffix){
        SeekBar s=new SeekBar(this);s.setMax(max);s.setProgress(start);target.addView(s);text.setText(prefix+(start+offset)+suffix);
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int n,boolean user){text.setText(prefix+(n+offset)+suffix);}
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){}
        });return s;
    }
    private JSONObject param(String key,Object value){try{return new JSONObject().put(key,value);}catch(Exception e){throw new IllegalArgumentException(e);}}
    private void color(int hue){try{command(new JSONObject().put("hue",hue).put("saturation",100).put("color_temp",0));}catch(Exception ignored){}}
    private void scan(){
        busy=true;status.setText("Suche läuft …");devices.removeAllViews();
        worker.execute(()->{
            android.net.wifi.WifiManager wifi=(android.net.wifi.WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);
            android.net.wifi.WifiManager.MulticastLock lock=null;
            try{
                if(wifi!=null){lock=wifi.createMulticastLock("homehub-discovery");lock.acquire();}
                Map<String,String> found=TapoClient.discover();
                runOnUiThread(()->{
                    busy=false;if(isDestroyed())return;
                    for(Map.Entry<String,String> d:found.entrySet())button(devices,d.getValue()+" · "+d.getKey(),()->{ip.setText(d.getKey());command(null);});
                    status.setText(found.isEmpty()?"Keine L530 gefunden. IP-Adresse manuell aus Tapo/Router eingeben.":found.size()+" Lampe(n) gefunden. Lampe auswählen.");
                });
            }catch(Exception e){failure(e);}finally{if(lock!=null&&lock.isHeld())lock.release();}
        });
    }
    private void command(JSONObject change){
        String host=ip.getText().toString().trim(), user=email.getText().toString().trim(), pass=password.getText().toString();
        if(host.isEmpty()||user.isEmpty()||pass.isEmpty()){status.setText("IP-Adresse, Tapo-E-Mail und Passwort eingeben.");errorTone();return;}
        busy=true;status.setText("Verbinde lokal …");
        worker.execute(()->{
            try{
                TapoClient lamp=new TapoClient(host);lamp.login(user,pass);
                JSONObject info=lamp.request("get_device_info",null);
                if(info==null||!info.optString("model","").toUpperCase(java.util.Locale.ROOT).startsWith("L530"))
                    throw new java.io.IOException("Nur L530-Leuchtmittel werden in dieser Version gesteuert");
                if(change!=null){lamp.request("set_device_info",change);info=lamp.request("get_device_info",null);}
                final JSONObject result=info;
                runOnUiThread(()->{
                    busy=false;if(isDestroyed())return;
                    status.setText(result.optString("model")+" · "+(result.optBoolean("device_on")?"An":"Aus")+" · "+result.optInt("brightness")+" %");
                    level.setProgress(Math.max(0,result.optInt("brightness",50)-1));
                    int kelvin=result.optInt("color_temp",4500);if(kelvin>=2500&&kelvin<=6500)temperature.setProgress(kelvin-2500);
                    if(change!=null&&tones!=null)tones.startTone(ToneGenerator.TONE_PROP_ACK,120);
                });
            }catch(Exception e){failure(e);}
        });
    }
    private void failure(Exception e){
        String message=e instanceof java.io.IOException?e.getMessage():e.getClass().getSimpleName();
        runOnUiThread(()->{busy=false;if(isDestroyed())return;status.setText("Fehler: "+message);errorTone();});
    }
    private void errorTone(){
        if(tones==null)return;
        android.os.Handler h=new android.os.Handler(android.os.Looper.getMainLooper());
        for(int i=0;i<3;i++)h.postDelayed(()->{if(tones!=null)tones.startTone(ToneGenerator.TONE_PROP_BEEP,90);},i*170L);
    }
    @Override protected void onDestroy(){worker.shutdownNow();if(tones!=null){tones.release();tones=null;}super.onDestroy();}
}
