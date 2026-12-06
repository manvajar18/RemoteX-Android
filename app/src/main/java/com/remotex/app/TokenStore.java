package com.remotex.app;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

public class TokenStore {

    private static final String FILE = "remotex_secure_prefs";
    private static final String KEY_SERVER = "server";
    private static final String KEY_TOKEN = "device_token";
    private static final String KEY_NAME = "device_name";

    private final SharedPreferences prefs;

    public TokenStore(Context context) {
        try {
            Context app = context.getApplicationContext();
            MasterKey masterKey = new MasterKey.Builder(app)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build();
            prefs = EncryptedSharedPreferences.create(
                    app,
                    FILE,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot open secure storage", e);
        }
    }

    public void save(String server, String token, String name) {
        prefs.edit()
                .putString(KEY_SERVER, server)
                .putString(KEY_TOKEN, token)
                .putString(KEY_NAME, name)
                .apply();
    }

    public String getServer() { return prefs.getString(KEY_SERVER, null); }
    public String getToken() { return prefs.getString(KEY_TOKEN, null); }
    public String getName() { return prefs.getString(KEY_NAME, null); }

    public boolean isPaired() {
        return getToken() != null && getServer() != null;
    }

    public void clear() {
        prefs.edit().clear().apply();
    }
}