package app.worldtv;

import android.content.SharedPreferences;

import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Writes to preferences that skip a value already stored (owner, 2026-12-16: no prefs written with the value they
 * hold), and none at all of what is older than what is stored (after a backup was restored).
 */
final class PrefWrites {
    private PrefWrites() {
    }

    /** What a backup or another TV's setup wrote, by file, until WorldTV has read it anew. */
    private static final Map<SharedPreferences, Set<String>> restored = new ConcurrentHashMap<>();

    /**
     * A backup or another TV's setup is being written to these keys: what WorldTV holds in memory of them (Recent,
     * groups, own channels) is from before and is no longer saved, or the next channel played would put the old
     * Recent back over the restored one before WorldTV has opened anew.
     */
    static void restored(SharedPreferences prefs, Collection<String> keys) {
        restored.computeIfAbsent(prefs, p -> ConcurrentHashMap.newKeySet()).addAll(keys);
    }

    /** WorldTV reads these preferences anew (it opens, or the restore failed): what it holds of them is saved again. */
    static void readAnew(SharedPreferences prefs) {
        restored.remove(prefs);
    }

    /** Whether what is held in memory of this key is older than what is stored: it isn't saved. */
    static boolean stale(SharedPreferences prefs, String key) {
        Set<String> keys = restored.get(prefs);
        return keys != null && keys.contains(key);
    }

    /** Stores value under key (null removes it) unless that is already what is stored. @return whether it was written */
    static boolean putIfChanged(SharedPreferences prefs, String key, String value) {
        if (value == null ? !prefs.contains(key) : Objects.equals(prefs.getString(key, null), value)) return false;
        SharedPreferences.Editor e = prefs.edit();
        if (value == null) e.remove(key);
        else e.putString(key, value);
        e.apply();
        return true;
    }
}
