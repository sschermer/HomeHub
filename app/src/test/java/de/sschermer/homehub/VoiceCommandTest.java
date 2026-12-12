package de.sschermer.homehub;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
public class VoiceCommandTest {
    private final Set<String> all=new LinkedHashSet<>(Arrays.asList("a","b"));
    private final Map<String,Set<String>> names=new HashMap<>();
    public VoiceCommandTest(){
        VoiceCommand.register(names,"Leselampe",Collections.singleton("a"));
        VoiceCommand.register(names,"Wohnzimmer",all);
    }
    @Test public void wake(){assertTrue(VoiceCommand.wake("Bärenhöhle"));assertTrue(VoiceCommand.wake("bären höhle"));assertFalse(VoiceCommand.wake("eine bärenhöhle"));}
    @Test public void allOff(){VoiceCommand c=VoiceCommand.parse("Mach das Licht aus",names,all);assertEquals(all,c.ids);assertEquals("power",c.action);assertEquals(0,c.value);}
    @Test public void roomOn(){assertEquals(all,VoiceCommand.parse("Schalte das Wohnzimmerlicht ein",names,all).ids);}
    @Test public void dim(){VoiceCommand c=VoiceCommand.parse("Dimme die Leselampe auf dreißig Prozent",names,all);assertEquals(Collections.singleton("a"),c.ids);assertEquals(30,c.value);}
    @Test public void color(){assertEquals(240,VoiceCommand.parse("Stelle das Licht auf Blau",names,all).value);}
    @Test public void relative(){assertEquals(10,VoiceCommand.parse("Mach das Licht etwas heller",names,all).value);}
    @Test(expected=IllegalArgumentException.class) public void unknown(){VoiceCommand.parse("Schalte Küche aus",names,all);}
    @Test(expected=IllegalArgumentException.class) public void negation(){VoiceCommand.parse("Mach das Licht nicht aus",names,all);}
    @Test(expected=IllegalArgumentException.class) public void ambiguity(){VoiceCommand.register(names,"Leselampe",Collections.singleton("b"));VoiceCommand.parse("Leselampe aus",names,all);}
}
