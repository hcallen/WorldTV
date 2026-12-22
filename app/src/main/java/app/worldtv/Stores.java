package app.worldtv;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Where WorldTV keeps what was made on this TV: settings, groups and Recent in one file, the stats and the own
 * channels each in a file of their own. Android writes a whole file out again for any change in it, and those two can
 * be hundreds of KB: in one file with the rest (as before 2026.12.5), every channel played and every setting changed
 * wrote them out again.
 */
final class Stores {
    static final String STATS = "stats", CUSTOM = "custom";

    final SharedPreferences main, stats, custom;

    /** All in one file: as the tests keep them. */
    Stores(SharedPreferences all) {
        this(all, all, all);
    }

    Stores(SharedPreferences main, SharedPreferences stats, SharedPreferences custom) {
        this.main = main;
        this.stats = stats;
        this.custom = custom;
    }

    /** This TV's files, with what an older version kept in the main one moved to its own. */
    static Stores open(Context c) {
        Stores s = new Stores(c.getSharedPreferences("worldtv", Context.MODE_PRIVATE),
                c.getSharedPreferences("worldtv_stats", Context.MODE_PRIVATE),
                c.getSharedPreferences("worldtv_custom", Context.MODE_PRIVATE));
        s.moveOut();
        return s;
    }

    /** The file something is kept in, by the name it has there and in a backup. */
    SharedPreferences of(String key) {
        return STATS.equals(key) ? stats : CUSTOM.equals(key) ? custom : main;
    }

    /** Each file once. */
    SharedPreferences[] files() {
        java.util.Set<SharedPreferences> all = new java.util.LinkedHashSet<>(java.util.Arrays.asList(main, stats, custom));
        return all.toArray(new SharedPreferences[0]);
    }

    /**
     * Moves the stats and the own channels an older version kept in the main file to their own files. Each is
     * written there for good before it leaves the main file, so WorldTV closing in between loses nothing; one that
     * couldn't be written stays where it is, for the next start. What a file of its own already has is the newer.
     */
    void moveOut() {
        for (String key : new String[]{STATS, CUSTOM}) {
            SharedPreferences own = of(key);
            if (own == main || !main.contains(key)) continue;
            String old = main.getString(key, null);
            if (old != null && !own.contains(key) && !own.edit().putString(key, old).commit()) continue;
            main.edit().remove(key).apply();
        }
    }
}
