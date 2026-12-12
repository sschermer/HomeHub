package de.sschermer.homehub;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;

final class VoiceCommand {
    final Set<String> ids;
    final String action;
    final int value;
    VoiceCommand(Set<String> ids,String action,int value){this.ids=ids;this.action=action;this.value=value;}
    static String normalize(String s){
        return Normalizer.normalize(s.toLowerCase(Locale.GERMAN).replace("ß","ss"),Normalizer.Form.NFD)
            .replaceAll("\\p{M}","").replaceAll("[^a-z0-9 ]"," ").replaceAll("\\s+"," ").trim();
    }
    static boolean wake(String s){
        String n=normalize(s).replace(" ","");
        return n.equals("barenhohle")||n.equals("baerenhoehle");
    }
    private static String targetKey(String s){
        return normalize(s).replaceAll("\\b(alle|alles|das|die|den|der|dem|im|in|am|an|von|licht|lichter|lampe|lampen|leuchte|leuchten|beleuchtung|raum|gruppe|bitte)\\b"," ")
            .replaceAll("\\s+","").replaceFirst("(beleuchtung|leuchten|leuchte|lichter|licht|lampen|lampe)$","");
    }
    private static Integer number(String raw){
        String s=normalize(raw).replace(" ","");
        try{return Integer.parseInt(s);}catch(NumberFormatException ignored){}
        String[] units={"null","ein","zwei","drei","vier","funf","sechs","sieben","acht","neun"};
        String[] tens={"","","zwanzig","dreissig","vierzig","funfzig","sechzig","siebzig","achtzig","neunzig"};
        if(s.equals("eins"))return 1;
        if(s.equals("zehn"))return 10;if(s.equals("elf"))return 11;if(s.equals("zwolf"))return 12;
        if(s.equals("dreizehn"))return 13;if(s.equals("vierzehn"))return 14;if(s.equals("funfzehn"))return 15;
        if(s.equals("sechzehn"))return 16;if(s.equals("siebzehn"))return 17;if(s.equals("achtzehn"))return 18;if(s.equals("neunzehn"))return 19;
        if(s.equals("hundert")||s.equals("einhundert"))return 100;
        for(int i=0;i<units.length;i++)if(s.equals(units[i]))return i;
        for(int t=2;t<10;t++){if(s.equals(tens[t]))return t*10;for(int u=1;u<10;u++)if(s.equals(units[u]+"und"+tens[t]))return t*10+u;}
        return null;
    }
    private static String trimVerb(String s){
        return s.replaceFirst("^(?:bitte )?(?:schalte|schalt|mach|mache|dimme|dimm|stelle|stell|setze|setz)\\s+","").replaceFirst("\\s+bitte$","").trim();
    }
    static VoiceCommand parse(String spoken,Map<String,Set<String>> names,Set<String> all){
        String s=trimVerb(normalize(spoken));
        if(s.isEmpty()||s.matches(".*\\b(nicht|kein|keine|keinen|ausser|ohne|oder|wenn|spater)\\b.*"))throw new IllegalArgumentException("Unklarer Befehl");
        String action=null, target=null;int value=0;
        Matcher power=Pattern.compile("^(.*?)\\s+(aus|an|ein)$").matcher(s);
        Matcher percent=Pattern.compile("^(.*?)\\s+(?:auf\\s+)?([0-9]+|[a-z]+(?:\\s+[a-z]+){0,3})\\s+prozent$").matcher(s);
        Matcher relative=Pattern.compile("^(.*?)\\s+(?:etwas\\s+)?(heller|dunkler|warmer|kalter|kuhler)$").matcher(s);
        Matcher color=Pattern.compile("^(.*?)\\s+(?:auf\\s+)?(rot|grun|blau|gelb|orange|violett|lila|warmweiss|kaltweiss|neutralweiss|warm weiss|kalt weiss|neutral weiss)$").matcher(s);
        if(power.matches()){target=power.group(1);action="power";value=power.group(2).equals("aus")?0:1;}
        else if(percent.matches()){
            // A greedy target may swallow part of a spoken compound number. Prefer a split at 'auf'.
            String remainder=s.substring(0,s.length()-" prozent".length());
            int at=remainder.lastIndexOf(" auf ");
            Integer n=null;
            if(at>=0){target=remainder.substring(0,at);n=number(remainder.substring(at+5));}
            else {
                for(int split=remainder.indexOf(' ');split>=0;split=remainder.indexOf(' ',split+1)){
                    Integer candidate=number(remainder.substring(split+1));
                    if(candidate!=null){target=remainder.substring(0,split);n=candidate;break;}
                }
            }
            if(n==null||n<1||n>100)throw new IllegalArgumentException("Helligkeit 1–100 Prozent");
            action="brightness";value=n;
        }else if(relative.matches()){
            target=relative.group(1);
            String change=relative.group(2);
            action=(change.equals("heller")||change.equals("dunkler"))?"brightnessDelta":"temperatureDelta";
            value=change.equals("heller")?10:change.equals("dunkler")?-10:change.equals("warmer")?-500:500;
        }else if(color.matches()){
            target=color.group(1);String c=color.group(2).replace(" ","");
            if(c.endsWith("weiss")){action="temperature";value=c.equals("warmweiss")?2700:c.equals("neutralweiss")?4500:6500;}
            else{action="hue";value=c.equals("rot")?0:c.equals("orange")?30:c.equals("gelb")?60:c.equals("grun")?120:c.equals("blau")?240:280;}
        }
        if(action==null||target==null)throw new IllegalArgumentException("Befehl nicht unterstützt");
        String key=targetKey(target);
        Set<String> ids;
        if(key.isEmpty()){
            if(!normalize(target).matches(".*\\b(licht|lichter|lampe|lampen|leuchte|leuchten|beleuchtung|alle|alles)\\b.*"))
                throw new IllegalArgumentException("Kein Lichtziel");
            ids=all;
        }else{
            ids=names.get(key);
            if(ids==null||ids.isEmpty())throw new IllegalArgumentException("Lampe oder Gruppe unbekannt");
        }
        if(ids.isEmpty())throw new IllegalArgumentException("Keine Lampen gespeichert");
        return new VoiceCommand(new LinkedHashSet<>(ids),action,value);
    }
    static void register(Map<String,Set<String>> names,String label,Set<String> ids){
        String key=targetKey(label);if(key.isEmpty())return;
        if(!names.containsKey(key))names.put(key,new LinkedHashSet<>(ids));
        else if(!names.get(key).equals(ids))names.put(key,Collections.emptySet());
    }
}
