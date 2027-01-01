package app.worldtv;

import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/** Shared by browser uploads and TV-to-TV restores. */
final class BackupRestore {
    private final Stores stores;
    private final SharedPreferences prefs;
    private final Stats stats;

    /** Everything in one file, as the tests keep it. */
    BackupRestore(SharedPreferences prefs, Stats stats) {
        this(new Stores(prefs), stats);
    }

    BackupRestore(Stores stores, Stats stats) {
        this.stores = stores;
        this.prefs = stores.main;
        this.stats = stats;
    }

    /** Whether a backup or another TV's setup holds this: the settings, but not the one that goes by the TV's own memory. */
    static boolean isCopied(String key) {
        return key.startsWith("set_") && !key.equals("set_lowMemory");
    }

    /** A backup: everything it holds replaces what is here. */
    void apply(String raw) throws JSONException, IOException {
        apply(raw, true, () -> true);
    }

    /** @param allowed asked last, when all of it was read: false leaves everything as it is. @return whether it is in */
    boolean apply(String raw, java.util.function.BooleanSupplier allowed) throws JSONException, IOException {
        return apply(raw, true, allowed);
    }

    /**
     * Another TV's setup, from a sync: its settings, groups and own channels replace the ones here. What was played
     * here (Recent, the stats) stays as it is, also when an older WorldTV still sends its own. The stats go on being
     * counted and saved by the screen's thread alone: this runs on another, while something may play.
     */
    void applySetup(String raw) throws JSONException, IOException {
        apply(raw, false, () -> true);
    }

    boolean appliedSetup(String raw) {
        return applied(raw, false);
    }

    private boolean apply(String raw, boolean played, java.util.function.BooleanSupplier allowed) throws JSONException, IOException {
        JSONObject root = new JSONObject(raw);
        if (!"WorldTV".equals(root.optString("app"))) throw new JSONException("Not a WorldTV backup");
        Map<String, String> changes = new HashMap<>();
        if (root.has("settings")) {
            JSONObject settings = root.getJSONObject("settings");
            for (String key : prefs.getAll().keySet()) {
                if (isCopied(key)) changes.put(key, null);
            }
            for (Iterator<String> it = settings.keys(); it.hasNext(); ) {
                String key = it.next();
                if (!isCopied(key)) continue;
                if (key.length() > 64 || !(settings.get(key) instanceof String)
                        || settings.getString(key).length() > 256) throw new JSONException("Invalid setting");
                changes.put(key, settings.getString(key));
            }
        }
        Map<String, org.json.JSONArray> lists = new LinkedHashMap<>();
        for (String key : new String[]{"groups", "favorites", "custom", "recents"}) {
            if (!root.has(key) || (!played && key.equals("recents"))) continue;
            org.json.JSONArray list = root.getJSONArray(key);
            if ("groups".equals(key)) ChannelGroups.validateBackup(list);
            else {
                // The own channels and Recent as a group's channels are: one that can't be read would be left out
                // without a word when WorldTV opens, and an own channel is its link (found 2026-12-26: any object
                // passed). An older version's favorites are taken as they come, and made a group of what can be read.
                for (int i = 0; i < list.length(); i++) {
                    JSONObject item = list.getJSONObject(i);
                    if ("favorites".equals(key)) continue;
                    if (ChannelGroups.validChannel(item).sources.isEmpty() && "custom".equals(key)) throw new JSONException("An own channel without a link");
                }
            }
            lists.put(key, list);
        }
        if (lists.containsKey("custom")) Customs.fixIds(lists.get("custom"), lists.get("groups"), lists.get("favorites"), lists.get("recents"), played ? root.optJSONObject("stats") : null);
        for (Map.Entry<String, org.json.JSONArray> list : lists.entrySet()) changes.put(list.getKey(), ChannelGroups.once(list.getKey(), list.getValue()).toString());
        // Backups from older versions have favorites: they become a group when WorldTV reloads.
        if (root.has("groups")) changes.put("favorites", null);
        else if (root.has("favorites")) changes.put("groups", null);
        if (!played) {
            // the stats stay
        } else if (root.has("stats")) changes.put("stats", root.getJSONObject("stats").toString());
        else if (root.has("settings") && (root.has("groups") || root.has("favorites")) && root.has("custom") && root.has("recents")) {
            changes.put("stats", null);
        }

        if (!allowed.getAsBoolean()) return false;
        boolean saved = false;
        // Each in the file it is kept in (Stores).
        Map<SharedPreferences, Map<String, String>> byFile = new LinkedHashMap<>(), previous = new LinkedHashMap<>();
        if (!stats.beginRestore(changes.containsKey(Stores.STATS))) throw new IOException("Restore already in progress");
        try { // right away: nothing is saved from here on
            for (Map.Entry<String, String> change : changes.entrySet()) {
                SharedPreferences file = stores.of(change.getKey());
                byFile.computeIfAbsent(file, f -> new HashMap<>()).put(change.getKey(), change.getValue());
                previous.computeIfAbsent(file, f -> new HashMap<>()).put(change.getKey(), file.getString(change.getKey(), null));
            }
            // From here on, what WorldTV holds in memory of them (Recent, groups, own channels) is older than
            // what is stored, and no longer saved: it opens anew once the backup is in.
            for (Map.Entry<SharedPreferences, Map<String, String>> file : byFile.entrySet()) PrefWrites.restored(file.getKey(), file.getValue().keySet());
            for (Map.Entry<SharedPreferences, Map<String, String>> file : byFile.entrySet()) {
                if (!edit(file.getKey(), file.getValue()).commit()) throw new IOException("Could not save backup");
            }
            saved = true;
        } finally {
            // Whatever stopped it, too little memory included: nothing would be saved any more until WorldTV closed (audit, 2026-12-31).
            if (!saved) {
                try {
                    // As it was, in every file: Android updates the in-memory map even when its disk write fails.
                    for (Map.Entry<SharedPreferences, Map<String, String>> file : previous.entrySet()) edit(file.getKey(), file.getValue()).apply();
                } finally {
                    stats.resumeSaving();
                    for (SharedPreferences file : byFile.keySet()) PrefWrites.readAnew(file);
                }
            }
            // On success the recreated activity loads a fresh Stats instance, and reads the rest anew.
        }
        return true;
    }

    /**
     * Restores a setup that came from another TV. @return false when it can't be (not a backup, not saved, or too
     * much to make room for), never closing WorldTV
     */
    boolean applied(String raw) {
        return applied(raw, true);
    }

    private boolean applied(String raw, boolean played) {
        try {
            if (played) apply(raw); else applySetup(raw);
            return true;
        } catch (Exception | OutOfMemoryError e) {
            return false;
        }
    }

    private static SharedPreferences.Editor edit(SharedPreferences file, Map<String, String> values) {
        SharedPreferences.Editor editor = file.edit();
        for (Map.Entry<String, String> entry : values.entrySet()) {
            if (entry.getValue() == null) editor.remove(entry.getKey());
            else editor.putString(entry.getKey(), entry.getValue());
        }
        return editor;
    }
}
