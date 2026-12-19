package app.worldtv;

import android.content.SharedPreferences;

import java.util.Objects;

/** Writes to preferences that skip a value already stored (owner, 2026-12-16: no prefs written with the value they hold). */
final class PrefWrites {
    private PrefWrites() {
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
