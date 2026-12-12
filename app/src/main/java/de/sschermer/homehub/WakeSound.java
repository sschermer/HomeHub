package de.sschermer.homehub;

import android.content.Context;
import android.media.*;
import android.net.Uri;
import android.os.SystemClock;
import android.util.AtomicFile;
import java.io.*;

final class WakeSound {
    private static final int MAX_BYTES=1024*1024;
    private static volatile WakeSound cached;
    private static volatile boolean loaded;
    private final int rate,channels;
    private final short[] pcm;
    private WakeSound(int rate,int channels,short[] pcm){this.rate=rate;this.channels=channels;this.pcm=pcm;}
    private static AtomicFile file(Context context){return new AtomicFile(new File(context.getFilesDir(),"wake-sound.wav"));}
    private static int u16(byte[] b,int at){return (b[at]&255)|((b[at+1]&255)<<8);}
    private static long u32(byte[] b,int at){return (long)u16(b,at)|((long)u16(b,at+2)<<16);}
    private static boolean tag(byte[] b,int at,String s){
        if(at<0||at+4>b.length)return false;
        for(int i=0;i<4;i++)if(b[at+i]!=(byte)s.charAt(i))return false;
        return true;
    }
    private static byte[] read(InputStream source) throws IOException {
        if(source==null)throw new IOException("Datei nicht verfügbar");
        try(InputStream in=source;ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[8192];int n;
            while((n=in.read(buf))!=-1){if(out.size()+n>MAX_BYTES)throw new IOException("WAV-Datei zu groß");out.write(buf,0,n);}
            return out.toByteArray();
        }
    }
    static WakeSound decode(byte[] b) throws IOException {
        if(b.length<44||!tag(b,0,"RIFF")||!tag(b,8,"WAVE"))throw new IOException("Nur PCM-WAV-Dateien");
        int rate=0,channels=0,bits=0,block=0,offset=-1,count=0;
        boolean pcmFormat=false;
        for(int p=12;p+8<=b.length;){
            long length=u32(b,p+4),start=p+8L,end=start+length;
            if(end>b.length)throw new IOException("WAV-Datei unvollständig");
            if(tag(b,p,"fmt ")&&length>=16){
                int f=(int)start;
                pcmFormat=u16(b,f)==1;channels=u16(b,f+2);long sampleRate=u32(b,f+4);
                if(sampleRate>Integer.MAX_VALUE)throw new IOException("Ungültige Abtastrate");
                rate=(int)sampleRate;block=u16(b,f+12);bits=u16(b,f+14);
            }else if(tag(b,p,"data")&&offset<0){offset=(int)start;count=(int)length;}
            p=(int)(end+(length&1));
        }
        if(!pcmFormat||(channels!=1&&channels!=2)||(bits!=8&&bits!=16)||rate<8000||rate>48000
            ||block!=channels*bits/8||offset<0||count<block||count%block!=0)
            throw new IOException("PCM-WAV, 8/16 Bit, Mono/Stereo, 8–48 kHz erforderlich");
        int frames=count/block;
        if(frames>rate*3L)throw new IOException("Aktivierungston maximal 3 Sekunden");
        short[] samples=new short[frames*channels];
        for(int i=0;i<samples.length;i++){
            int p=offset+i*(bits/8);
            samples[i]=bits==8?(short)(((b[p]&255)-128)<<8):(short)u16(b,p);
        }
        return new WakeSound(rate,channels,samples);
    }
    static synchronized void save(Context context,Uri uri) throws IOException {
        byte[] bytes=read(context.getContentResolver().openInputStream(uri));
        WakeSound sound=decode(bytes);
        AtomicFile target=file(context);FileOutputStream stream=target.startWrite();
        try{stream.write(bytes);target.finishWrite(stream);}
        catch(IOException e){target.failWrite(stream);throw e;}
        cached=sound;loaded=true;
    }
    static synchronized void reset(Context context){file(context).delete();cached=null;loaded=true;}
    static synchronized WakeSound get(Context context){
        if(!loaded){
            try{cached=decode(read(file(context).openRead()));}catch(IOException e){cached=null;}
            loaded=true;
        }
        return cached;
    }
    void play() throws Exception {
        int mask=channels==1?AudioFormat.CHANNEL_OUT_MONO:AudioFormat.CHANNEL_OUT_STEREO;
        AudioTrack track=new AudioTrack.Builder()
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(new AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(mask).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.length*2).build();
        try{
            if(track.getState()==AudioTrack.STATE_UNINITIALIZED||track.write(pcm,0,pcm.length)!=pcm.length)
                throw new IOException("Aktivierungston nicht abspielbar");
            int frames=pcm.length/channels;
            track.play();
            long until=SystemClock.elapsedRealtime()+frames*1000L/rate+1500;
            while(track.getPlaybackHeadPosition()<frames){
                if(SystemClock.elapsedRealtime()>=until)throw new IOException("Aktivierungston: Wiedergabe abgebrochen");
                Thread.sleep(10);
            }
            Thread.sleep(25);
        }finally{track.release();}
    }
}
