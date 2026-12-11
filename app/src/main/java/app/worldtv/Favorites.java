package app.worldtv;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** Favorites are stored whole (name, logo, stream URLs) so they work even before the channel list loads. */
final class Favorites {
    private final SharedPreferences prefs;
    private final LinkedHashMap<String, Channel> map = new LinkedHashMap<>();

    Favorites(SharedPreferences prefs) {
        this.prefs = prefs;
        try {
            JSONArray a = new JSONArray(prefs.getString("favorites", "[]"));
            for (int i = 0; i < a.length(); i++) {
                try {
                    Channel c = Channel.fromJson(a.getJSONObject(i));
                    map.put(c.key(), c);
                } catch (JSONException ignored) {
                }
            }
        } catch (JSONException ignored) {
        }
    }

    boolean contains(String key) {
        return map.containsKey(key);
    }

    /** @return true if the channel is now a favorite. */
    boolean toggle(Channel c) {
        boolean added;
        if (map.containsKey(c.key())) {
            map.remove(c.key());
            added = false;
        } else {
            map.put(c.key(), c);
            added = true;
        }
        save();
        return added;
    }

    List<Channel> list(boolean radio) {
        List<Channel> out = new ArrayList<>();
        for (Channel c : map.values()) if (c.radio == radio) out.add(c);
        return out;
    }

    int size() {
        return map.size();
    }

    void clear() {
        map.clear();
        save();
    }

    private void save() {
        JSONArray a = new JSONArray();
        try {
            for (Channel c : map.values()) a.put(c.toJson());
        } catch (JSONException ignored) {
        }
        prefs.edit().putString("favorites", a.toString()).apply();
    }
}
