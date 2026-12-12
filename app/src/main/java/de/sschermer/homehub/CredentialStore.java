package de.sschermer.homehub;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class CredentialStore {
    private static final String ALIAS="homehub_tapo_credentials_v1";
    private final SharedPreferences prefs;
    CredentialStore(Context context){prefs=context.getSharedPreferences("secure_credentials",Context.MODE_PRIVATE);}
    static final class Credentials {
        final String email,password;
        Credentials(String email,String password){this.email=email;this.password=password;}
    }
    private SecretKey key(boolean create) throws Exception {
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        java.security.Key existing=ks.getKey(ALIAS,null);
        if(existing instanceof SecretKey)return (SecretKey)existing;
        if(!create)throw new IllegalStateException("Schlüssel fehlt");
        KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build());
        return g.generateKey();
    }
    Credentials load() throws Exception {
        String stored=prefs.getString("cipher",null);
        if(stored==null)return null;
        byte[] iv=Base64.decode(prefs.getString("iv",""),Base64.NO_WRAP);
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,iv));
        JSONObject j=new JSONObject(new String(cipher.doFinal(Base64.decode(stored,Base64.NO_WRAP)),StandardCharsets.UTF_8));
        return new Credentials(j.getString("email"),j.getString("password"));
    }
    void save(Credentials credentials) throws Exception {
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,key(true));
        byte[] bytes=new JSONObject().put("email",credentials.email).put("password",credentials.password).toString().getBytes(StandardCharsets.UTF_8);
        String encrypted=Base64.encodeToString(cipher.doFinal(bytes),Base64.NO_WRAP);
        if(!prefs.edit().putString("cipher",encrypted).putString("iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)).commit())
            throw new java.io.IOException("Speichern fehlgeschlagen");
    }
    void clear() throws Exception {
        if(!prefs.edit().clear().commit())throw new java.io.IOException("Löschen fehlgeschlagen");
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);ks.deleteEntry(ALIAS);
    }
}
