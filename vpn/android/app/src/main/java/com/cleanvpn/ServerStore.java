package com.cleanvpn;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** The saved servers (name + WireGuard config) and which one is selected. Stays on this device only. */
final class ServerStore {
    static final class Server {
        final String name;
        final String config;

        Server(String name, String config) {
            this.name = name;
            this.config = config;
        }
    }

    private static final String KEY_SERVERS = "servers";
    private static final String KEY_SELECTED = "selected";
    private final SharedPreferences prefs;

    ServerStore(Context context) {
        prefs = context.getSharedPreferences("servers", Context.MODE_PRIVATE);
    }

    List<Server> all() {
        List<Server> out = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(prefs.getString(KEY_SERVERS, "[]"));
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.getJSONObject(i);
                out.add(new Server(o.getString("name"), o.getString("config")));
            }
        } catch (JSONException e) {
            // Corrupt storage: start empty rather than crash.
        }
        return out;
    }

    /** The selected server, or the first one if none is selected, or null if there are none. */
    Server selected() {
        List<Server> servers = all();
        String name = prefs.getString(KEY_SELECTED, null);
        for (Server s : servers) if (s.name.equals(name)) return s;
        return servers.isEmpty() ? null : servers.get(0);
    }

    void select(String name) {
        prefs.edit().putString(KEY_SELECTED, name).apply();
    }

    /** Adds a server, or replaces the one with the same name, and selects it. */
    void put(Server server) {
        List<Server> servers = all();
        servers.removeIf(s -> s.name.equals(server.name));
        servers.add(server);
        save(servers);
        select(server.name);
    }

    void remove(String name) {
        List<Server> servers = all();
        servers.removeIf(s -> s.name.equals(name));
        save(servers);
    }

    private void save(List<Server> servers) {
        JSONArray array = new JSONArray();
        try {
            for (Server s : servers) array.put(new JSONObject().put("name", s.name).put("config", s.config));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        prefs.edit().putString(KEY_SERVERS, array.toString()).apply();
    }
}
