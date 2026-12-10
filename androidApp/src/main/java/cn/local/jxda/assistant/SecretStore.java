package cn.local.jxda.assistant;

import android.content.*;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import java.security.KeyStore;

/** AES/GCM at rest for the CAS password, using an Android Keystore managed key. */
public final class SecretStore {
    static final String KEY_ALIAS = "jxda-secret";
    static final String PREF_KEY = "cas_password_enc";

    static SecretKey key() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (!store.containsAlias(KEY_ALIAS)) {
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build());
            generator.generateKey();
        }
        return (SecretKey) store.getKey(KEY_ALIAS, null);
    }

    public static boolean save(Context ctx, String plain) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key());
            byte[] iv = cipher.getIV();
            byte[] body = cipher.doFinal(plain.getBytes("UTF-8"));
            String packed = Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(body, Base64.NO_WRAP);
            return ctx.getSharedPreferences(ErkeReader.PREF, Context.MODE_PRIVATE).edit()
                    .putString(PREF_KEY, packed).remove("cas_password").commit();
        } catch (Exception error) {
            return false;
        }
    }

    public static String load(Context ctx) {
        SharedPreferences prefs = ctx.getSharedPreferences(ErkeReader.PREF, Context.MODE_PRIVATE);
        String plain = prefs.getString("cas_password", "");
        if (!plain.isEmpty()) { save(ctx, plain); return plain; }   // migrate legacy cleartext
        String packed = prefs.getString(PREF_KEY, "");
        if (packed.isEmpty()) return "";
        try {
            String[] parts = packed.split(":");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)));
            return new String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), "UTF-8");
        } catch (Exception error) {
            return "";
        }
    }
}
