package de.sschermer.homehub;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.*;
import android.os.*;
import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;
import java.io.*;
import java.util.zip.*;

public final class VoiceService extends Service {
    private static final String CHANNEL="homehub_voice";
    private static final int NOTICE=38, RATE=16000;
    private static final String MODEL="vosk-model-small-de-0.15";
    static volatile boolean running=false;
    static volatile String status="Deaktiviert";
    static volatile long lastAction=0;
    private volatile boolean listening=false;
    private volatile AudioRecord recorder;
    private Thread thread;
    private PowerManager.WakeLock wakeLock;

    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(intent!=null&&"stop".equals(intent.getAction())){stopSelf();return START_NOT_STICKY;}
        if(listening)return START_NOT_STICKY;
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){status="Mikrofonberechtigung fehlt";stopSelf();return START_NOT_STICKY;}
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL,"Bärenhöhle Sprachassistent",NotificationManager.IMPORTANCE_LOW));
        running=true;listening=true;status="Sprachmodell wird geladen …";
        try{
            if(Build.VERSION.SDK_INT>=30)startForeground(NOTICE,notification(status),ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            else startForeground(NOTICE,notification(status));
            PowerManager pm=getSystemService(PowerManager.class);
            wakeLock=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"HomeHub:Voice");wakeLock.setReferenceCounted(false);wakeLock.acquire();
            thread=new Thread(this::loop,"homehub-voice");thread.start();
        }catch(Exception e){running=false;listening=false;status="Start fehlgeschlagen: "+e.getClass().getSimpleName();stopSelf();}
        return START_NOT_STICKY;
    }
    private Notification notification(String text){
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,VoiceService.class).setAction("stop"),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentTitle("Bärenhöhle")
            .setContentText(text).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,"Deaktivieren",stop).build()).build();
    }
    private void state(String value){
        status=value;
        if(listening)getSystemService(NotificationManager.class).notify(NOTICE,notification(value));
    }
    private File prepareModel() throws Exception {
        File parent=new File(getFilesDir(),"speech");if(!parent.exists()&&!parent.mkdirs())throw new IOException("Sprachordner");
        File model=new File(parent,MODEL),marker=new File(parent,MODEL+".ready");
        if(marker.isFile()&&new File(model,"am/final.mdl").isFile())return model;
        try(ZipInputStream zip=new ZipInputStream(getAssets().open(MODEL+".zip"))){
            ZipEntry entry;byte[] buf=new byte[32768];long total=0;
            while((entry=zip.getNextEntry())!=null){
                if(!listening)throw new InterruptedIOException();
                File out=new File(parent,entry.getName());
                if(!out.getCanonicalPath().startsWith(parent.getCanonicalPath()+File.separator))throw new IOException("Ungültiges Spracharchiv");
                if(entry.isDirectory()){if(!out.isDirectory()&&!out.mkdirs())throw new IOException("Modellordner");}
                else{
                    File dir=out.getParentFile();if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Modellordner");
                    try(OutputStream stream=new FileOutputStream(out)){int n;while((n=zip.read(buf))!=-1){total+=n;if(total>300_000_000L)throw new IOException("Modell zu groß");stream.write(buf,0,n);}}
                }
                zip.closeEntry();
            }
        }
        if(!new File(model,"am/final.mdl").isFile())throw new IOException("Sprachmodell unvollständig");
        if(!marker.createNewFile()&&!marker.isFile())throw new IOException("Modellmarker");
        return model;
    }
    private static String field(String json,String key){try{return new JSONObject(json).optString(key,"");}catch(Exception e){return "";}}
    private void loop(){
        AudioRecord audio=null;
        try(Model model=new Model(prepareModel().getAbsolutePath());Recognizer rec=new Recognizer(model,RATE)){
            if(!listening)return;
            WakeSound.get(this); // Decode the selected sound before listening for the hotword.
            int minimum=AudioRecord.getMinBufferSize(RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
            if(minimum<=0)throw new IOException("Mikrofonformat nicht unterstützt");
            if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)throw new IOException("Mikrofonberechtigung fehlt");
            audio=new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(minimum,8192));
            recorder=audio;
            if(audio.getState()!=AudioRecord.STATE_INITIALIZED)throw new IOException("Mikrofon nicht verfügbar");
            audio.startRecording();
            if(audio.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IOException("Mikrofonstart fehlgeschlagen");
            short[] samples=new short[800];boolean command=false;long deadline=0,wakeSince=0;
            state("Wartet auf „Bärenhöhle“");
            while(listening&&!Thread.currentThread().isInterrupted()){
                int n=audio.read(samples,0,samples.length);
                if(n<0){if(!listening)break;throw new IOException("Mikrofon nicht verfügbar");}
                if(n==0)continue;
                boolean finalResult=rec.acceptWaveForm(samples,n);
                if(!command){
                    String hypothesis=field(finalResult?rec.getResult():rec.getPartialResult(),finalResult?"text":"partial");
                    boolean wake=VoiceCommand.wake(hypothesis);
                    long now=SystemClock.elapsedRealtime();
                    if(wake){if(wakeSince==0)wakeSince=now;}else wakeSince=0;
                    if(wake&&(finalResult||now-wakeSince>=200)){
                        wakeSince=0;
                        audio.stop();rec.reset();play(0);
                        if(!listening)break;
                        audio.startRecording();command=true;deadline=SystemClock.elapsedRealtime()+9000;
                        state("Aufnahmebereit – Lichtbefehl sprechen");
                    }else if(finalResult){wakeSince=0;rec.reset();}
                }else if(finalResult||SystemClock.elapsedRealtime()>=deadline){
                    String spoken=field(finalResult?rec.getResult():rec.getFinalResult(),"text");
                    audio.stop();rec.reset();command=false;
                    boolean success=false;
                    try{
                        if(!listening)break;
                        if(spoken.trim().isEmpty())throw new IllegalArgumentException("Kein Befehl erkannt");
                        state("Befehl wird ausgeführt …");
                        long started=SystemClock.elapsedRealtime();
                        String result=VoiceActions.execute(this,spoken);lastAction=SystemClock.elapsedRealtime();
                        status="Erfolg: "+result+" · Steuerung "+(lastAction-started)+" ms";success=true;
                    }catch(Exception e){status="Fehler: "+(e.getMessage()==null?"Befehl nicht ausführbar":e.getMessage());}
                    // Keep the result visible in the activity; never store speech recordings or transcripts.
                    lastResult=status;
                    if(!listening)break;
                    play(success?1:2);
                    if(!listening)break;
                    audio.startRecording();state("Wartet auf „Bärenhöhle“");
                }
            }
        }catch(Exception|LinkageError e){if(listening){status="Sprachassistent: "+(e.getMessage()==null?e.getClass().getSimpleName():e.getMessage());lastResult=status;try{play(2);}catch(Exception ignored){}}}
        finally{
            recorder=null;if(audio!=null){try{audio.stop();}catch(Exception ignored){}audio.release();}
            listening=false;running=false;stopSelf();
        }
    }
    static volatile String lastResult="";
    private void play(int type) throws Exception {
        if(type==0){
            WakeSound selected=WakeSound.get(this);
            if(selected!=null){try{selected.play();return;}catch(InterruptedException e){throw e;}catch(Exception ignored){/* fall back to built-in sound */}}
        }
        // Built-in wake fallback, soft success, exactly three short error notes.
        int[] notes=type==0?new int[]{880,1320}:type==1?new int[]{1100}:new int[]{660,660,660};
        int ms=type==0?95:type==1?130:85,gap=type==2?80:35;
        int length=RATE*ms/1000, silence=RATE*gap/1000;
        short[] pcm=new short[notes.length*length+(notes.length-1)*silence];
        for(int j=0;j<notes.length;j++)for(int i=0;i<length;i++){
            double envelope=Math.min(1.0,Math.min(i,length-i-1)/(RATE*0.012));
            pcm[j*(length+silence)+i]=(short)(11000*envelope*(Math.sin(2*Math.PI*notes[j]*i/RATE)+0.15*Math.sin(4*Math.PI*notes[j]*i/RATE))/1.15);
        }
        AudioTrack track=new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.length*2).build();
        try{track.write(pcm,0,pcm.length);track.play();Thread.sleep(pcm.length*1000L/RATE+25);}
        finally{track.release();}
    }
    @Override public void onDestroy(){
        listening=false;running=false;
        AudioRecord r=recorder;if(r!=null)try{r.stop();}catch(Exception ignored){}
        if(thread!=null)thread.interrupt();
        if(wakeLock!=null&&wakeLock.isHeld())wakeLock.release();
        stopForeground(STOP_FOREGROUND_REMOVE);
        if(!status.startsWith("Sprachassistent:")&&!status.startsWith("Start fehlgeschlagen"))status="Deaktiviert";
        super.onDestroy();
    }
}
