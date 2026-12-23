package nl.larguspapio.largus;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import android.util.Base64;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Everything Largus keeps, in the app's private folder. Passwords and keys are locked with a key that never leaves the phone's Keystore. */
final class Store {
    private static final Object LOCK = new Object();
    private static final int MOST = 500;
    private final File dir; private final SharedPreferences prefs;

    Store(Context c) { dir = c.getFilesDir(); prefs = c.getSharedPreferences("largus", Context.MODE_PRIVATE); }

    String get(String key, String or) { return prefs.getString(key, or); }
    void set(String key, String value) { prefs.edit().putString(key, value).apply(); }
    boolean on(String key, boolean or) { return prefs.getBoolean(key, or); }
    void set(String key, boolean value) { prefs.edit().putBoolean(key, value).apply(); }
    long number(String key) { return prefs.getLong(key, 0); }
    void set(String key, long value) { prefs.edit().putLong(key, value).apply(); }

    // LISTS: "orders", "records" and "talk", each one JSON file, oldest first.
    JSONArray list(String name) {
        synchronized (LOCK) {
            try { return new JSONArray(new String(new AtomicFile(new File(dir, name + ".json")).readFully(), StandardCharsets.UTF_8)); }
            catch (IOException | JSONException e) { return new JSONArray(); }
        }
    }
    void save(String name, JSONArray list) {
        synchronized (LOCK) {
            AtomicFile file = new AtomicFile(new File(dir, name + ".json")); FileOutputStream out = null;
            try { out = file.startWrite(); out.write(list.toString().getBytes(StandardCharsets.UTF_8)); file.finishWrite(out); }
            catch (IOException e) { if (out != null) file.failWrite(out); }
        }
    }
    void add(String name, JSONObject item) {
        synchronized (LOCK) {
            JSONArray list = list(name); list.put(item);
            while (list.length() > MOST) list.remove(0);
            save(name, list);
        }
    }
    static JSONObject item(String... pairs) {
        JSONObject o = new JSONObject();
        try { o.put("at", System.currentTimeMillis()); for (int i = 0; i + 1 < pairs.length; i += 2) o.put(pairs[i], pairs[i + 1]); } catch (JSONException e) { throw new IllegalArgumentException(e); }
        return o;
    }
    void clear(String name) { synchronized (LOCK) { new AtomicFile(new File(dir, name + ".json")).delete(); } }

    // SECRETS
    private static SecretKey key() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore"); store.load(null);
        if (store.getKey("largus", null) instanceof SecretKey) return (SecretKey) store.getKey("largus", null);
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder("largus", KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
        return g.generateKey();
    }
    boolean secret(String name, String value) {
        if (value.isEmpty()) { prefs.edit().remove("s_" + name).apply(); return true; }
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key());
            byte[] body = c.doFinal(value.getBytes(StandardCharsets.UTF_8));
            set("s_" + name, Base64.encodeToString(c.getIV(), Base64.NO_WRAP) + ":" + Base64.encodeToString(body, Base64.NO_WRAP));
            return true;
        } catch (Exception e) { return false; }
    }
    String secret(String name) {
        String[] parts = get("s_" + name, "").split(":");
        if (parts.length != 2) return "";
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)));
            return new String(c.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), StandardCharsets.UTF_8);
        } catch (Exception e) { return ""; }
    }
}
