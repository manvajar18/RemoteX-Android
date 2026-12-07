package com.remotex.app;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class TokenStore {

    /** One paired PC. */
    public static class Pc {
        public final String id;
        public final String server;
        public final String token;
        public final String name;

        Pc(String id, String server, String token, String name) {
            this.id = id;
            this.server = server;
            this.token = token;
            this.name = name;
        }
    }

    private static final String FILE = "remotex_secure_prefs";
    private static final String KEY_PCS = "pcs";
    private static final String KEY_ACTIVE = "active_id";

    // Old single-PC keys. Only used to move old data into the new list.
    private static final String OLD_SERVER = "server";
    private static final String OLD_TOKEN = "device_token";
    private static final String OLD_NAME = "device_name";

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
        migrateOldData();
    }

    // ------------------------------------------------------------ reading

    public List<Pc> getAll() {
        List<Pc> list = new ArrayList<>();
        String raw = prefs.getString(KEY_PCS, null);
        if (raw == null) {
            return list;
        }
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.getJSONObject(i);
                list.add(new Pc(
                        o.getString("id"),
                        o.getString("server"),
                        o.getString("token"),
                        o.optString("name", "This phone")));
            }
        } catch (JSONException e) {
            list.clear();
        }
        return list;
    }

    /** The PC the app is using now, or null when nothing is paired. */
    public Pc getActive() {
        List<Pc> list = getAll();
        String activeId = prefs.getString(KEY_ACTIVE, null);
        for (Pc pc : list) {
            if (pc.id.equals(activeId)) {
                return pc;
            }
        }
        return list.isEmpty() ? null : list.get(0);
    }

    public String getServer() {
        Pc pc = getActive();
        return pc == null ? null : pc.server;
    }

    public String getToken() {
        Pc pc = getActive();
        return pc == null ? null : pc.token;
    }

    public String getName() {
        Pc pc = getActive();
        return pc == null ? null : pc.name;
    }

    public boolean isPaired() {
        return getActive() != null;
    }

    // ------------------------------------------------------------ changing

    /** Adds a PC (or updates the token when the same address is paired again) and makes it active. */
    public void save(String server, String token, String name) {
        List<Pc> list = getAll();
        String id = null;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).server.equals(server)) {
                id = list.get(i).id;
                list.set(i, new Pc(id, server, token, name));
                break;
            }
        }
        if (id == null) {
            id = UUID.randomUUID().toString();
            list.add(new Pc(id, server, token, name));
        }
        write(list, id);
    }

    public void setActive(String id) {
        write(getAll(), id);
    }

    /** Removes one PC from this phone. If it was the active one, the first PC left becomes active. */
    public void remove(String id) {
        List<Pc> list = getAll();
        Pc active = getActive();
        boolean wasActive = active != null && active.id.equals(id);
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(id)) {
                list.remove(i);
                break;
            }
        }
        String newActive = wasActive
                ? (list.isEmpty() ? null : list.get(0).id)
                : (active == null ? null : active.id);
        write(list, newActive);
    }

    /** Removes the ACTIVE PC only (used by Disconnect and by a 401 answer). */
    public void clear() {
        Pc active = getActive();
        if (active != null) {
            remove(active.id);
        }
    }

    // ------------------------------------------------------------ private

    private void write(List<Pc> list, String activeId) {
        JSONArray array = new JSONArray();
        try {
            for (Pc pc : list) {
                JSONObject o = new JSONObject();
                o.put("id", pc.id);
                o.put("server", pc.server);
                o.put("token", pc.token);
                o.put("name", pc.name);
                array.put(o);
            }
        } catch (JSONException e) {
            return;
        }
        prefs.edit()
                .putString(KEY_PCS, array.toString())
                .putString(KEY_ACTIVE, activeId)
                .apply();
    }

    private void migrateOldData() {
        if (prefs.contains(KEY_PCS)) {
            return;
        }
        String server = prefs.getString(OLD_SERVER, null);
        String token = prefs.getString(OLD_TOKEN, null);
        if (server != null && token != null) {
            List<Pc> list = new ArrayList<>();
            Pc pc = new Pc(UUID.randomUUID().toString(), server, token,
                    prefs.getString(OLD_NAME, "This phone"));
            list.add(pc);
            write(list, pc.id);
        }
        prefs.edit().remove(OLD_SERVER).remove(OLD_TOKEN).remove(OLD_NAME).apply();
    }
}