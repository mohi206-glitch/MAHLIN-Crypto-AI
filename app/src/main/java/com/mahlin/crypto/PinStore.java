package com.mahlin.crypto;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.io.IOException;
import java.security.*;
import java.util.Arrays;
import javax.crypto.*;
import javax.crypto.spec.PBEKeySpec;

final class PinStore {
    interface Keys { Key get(boolean create) throws Exception; }
    private static final String ALIAS = "mahlin.pin.hmac.v1";
    private final SharedPreferences prefs;
    private final Keys keys;
    private static boolean writeFailed;
    PinStore(Context context, Keys keys) {
        prefs = context.getSharedPreferences("entry_lock_v1", Context.MODE_PRIVATE);
        this.keys = keys;
    }

    static Key deviceKey(boolean create) throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        Key key = store.getKey(ALIAS, null);
        if (key != null) return key;
        if (!create) throw new KeyStoreException();
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                .setDigests(KeyProperties.DIGEST_SHA256).build());
        return generator.generateKey();
    }

    boolean configured() { return prefs.contains("check"); }
    boolean biometric() { return configured() && prefs.getBoolean("bio", false); }
    void biometric(boolean enabled) throws IOException { save(prefs.edit().putBoolean("bio", enabled)); }
    private void save(SharedPreferences.Editor editor) throws IOException {
        if (writeFailed || !editor.commit()) {
            writeFailed = true;
            throw new IOException();
        }
    }

    private byte[] derive(byte[] digits, byte[] salt, boolean create) throws Exception {
        if (digits.length != 4) throw new IllegalArgumentException();
        for (byte b : digits) if (b < 0 || b > 9) throw new IllegalArgumentException();
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(keys.get(create));
        mac.update(salt);
        byte[] secret = mac.doFinal(digits);
        char[] chars = new char[secret.length*2];
        for (int i=0; i<secret.length; i++) {
            chars[2*i] = Character.forDigit((secret[i] & 255) >>> 4,16);
            chars[2*i+1] = Character.forDigit(secret[i] & 15,16);
        }
        Arrays.fill(secret,(byte)0);
        PBEKeySpec spec = new PBEKeySpec(chars,salt,160000,256);
        Arrays.fill(chars,'\0');
        try {
            // SHA-1 PRF is supported down to API 24. The input is a device-keyed MAC.
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).getEncoded();
        } finally { spec.clearPassword(); }
    }

    // All mutations are serialized on the single lock worker.
    void set(byte[] pin, boolean replacing) throws Exception {
        if (configured() != replacing) throw new IllegalStateException();
        byte[] salt = new byte[24];
        new SecureRandom().nextBytes(salt);
        byte[] check = derive(pin,salt,!replacing);
        save(prefs.edit().clear().putString("salt",Base64.encodeToString(salt,2))
                .putString("check",Base64.encodeToString(check,2)));
    }

    static long delay(int failures) {
        return failures < 5 ? 0 : Math.min(3600000L,30000L << Math.min(7,failures-5));
    }
    long remaining() {
        long duration = delay(prefs.getInt("tries",0));
        long elapsed = android.os.SystemClock.elapsedRealtime() - prefs.getLong("uptime",0);
        if (elapsed < 0) elapsed = Math.max(0,System.currentTimeMillis()-prefs.getLong("wall",0));
        return Math.max(0,duration-elapsed);
    }
    boolean verify(byte[] pin) throws Exception {
        if (!configured() || remaining()>0) return false;
        // Reserve an attempt before doing the expensive operation, even across process death.
        save(prefs.edit().putInt("tries",Math.min(12,prefs.getInt("tries",0)+1))
                .putLong("uptime",android.os.SystemClock.elapsedRealtime()).putLong("wall",System.currentTimeMillis()));
        byte[] expected = Base64.decode(prefs.getString("check",""),2);
        if (!MessageDigest.isEqual(expected,derive(pin,Base64.decode(prefs.getString("salt",""),2),false))) return false;
        save(prefs.edit().remove("tries").remove("wall").remove("uptime"));
        return true;
    }
}
