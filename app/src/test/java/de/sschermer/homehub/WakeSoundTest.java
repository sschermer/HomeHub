package de.sschermer.homehub;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import static org.junit.Assert.*;
public class WakeSoundTest {
    private static byte[] sample(){
        ByteBuffer b=ByteBuffer.allocate(48).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(40);
        b.put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16);
        b.putShort((short)1).putShort((short)1).putInt(22050).putInt(22050).putShort((short)1).putShort((short)8);
        b.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(4).put(new byte[]{(byte)128,0,(byte)255,(byte)128});
        return b.array();
    }
    @Test public void acceptsEightBitMono() throws Exception {assertNotNull(WakeSound.decode(sample()));}
    @Test(expected=java.io.IOException.class) public void rejectsTruncated() throws Exception {WakeSound.decode(java.util.Arrays.copyOf(sample(),46));}
    @Test(expected=java.io.IOException.class) public void rejectsNonWav() throws Exception {WakeSound.decode(new byte[64]);}
}
