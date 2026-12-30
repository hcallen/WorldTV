package app.worldtv;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.lifecycle.ActivityLifecycleCallback;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;

import org.junit.runner.Description;
import org.junit.runner.Result;
import org.junit.runner.notification.RunListener;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Leaves the app on the device as the tests found it (review of the release, 2026-12-29): each test starts from the
 * settings, the lists of its own, the stats and the browsers let in that were there before, in the language of
 * Settings, and what is logged goes to a folder of the tests' own. The runner finds it by META-INF/services, for
 * every run. What was there is on the disk meanwhile, so a run that was cut off is made good by the next.
 * The screen stays on while a test shows WorldTV: a screensaver over it hides it, and what goes by the clock starts
 * over (UpdateNotesTest on a Fire TV, 2026-12-29).
 */
public final class KeepDevice extends RunListener {
    private static final String[] STORES = {"worldtv", "worldtv_state", "worldtv_stats", "worldtv_custom"};
    /** Where everything the tests log goes, unless one has its own ({@link Reach#ownLogs}). */
    static File logs;

    private Map<String, Map<String, Object>> before;
    /** Kept here: the monitor holds it weakly, and would soon forget one that nothing else holds. */
    private final ActivityLifecycleCallback screenOn = (activity, stage) -> {
        if (stage == Stage.RESUMED) activity.getWindow().getDecorView().setKeepScreenOn(true);
    };

    private static Context app() {
        return InstrumentationRegistry.getInstrumentation().getTargetContext();
    }

    private static File kept() {
        return new File(app().getFilesDir(), "before-the-tests");
    }

    @Override
    public void testRunStarted(Description all) throws Exception {
        before = kept().exists() ? read() : now();
        if (kept().exists()) putBack(); else write();
        logs = new File(app().getCacheDir(), "test-logs");
        empty(logs);
        Diagnostics.open(logs); // before the first screen would open the app's own
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() ->
                ActivityLifecycleMonitorRegistry.getInstance().addLifecycleCallback(screenOn));
    }

    @Override
    public void testFinished(Description test) {
        putBack();
    }

    @Override
    public void testRunFinished(Result result) {
        putBack();
        //noinspection ResultOfMethodCallIgnored
        kept().delete();
    }

    private static Map<String, Map<String, Object>> now() {
        Map<String, Map<String, Object>> all = new HashMap<>();
        for (String store : STORES) all.put(store, values(Reach.prefs(store)));
        return all;
    }

    private static Map<String, Object> values(SharedPreferences prefs) {
        Map<String, Object> values = new HashMap<>();
        for (Map.Entry<String, ?> e : prefs.getAll().entrySet()) {
            values.put(e.getKey(), e.getValue() instanceof Set ? new HashSet<>((Set<?>) e.getValue()) : e.getValue());
        }
        return values;
    }

    /** Only what differs is written. */
    private void putBack() {
        for (String store : STORES) {
            SharedPreferences prefs = Reach.prefs(store);
            Map<String, Object> was = before.get(store), is = values(prefs);
            if (was.equals(is)) continue;
            SharedPreferences.Editor e = prefs.edit();
            for (String key : is.keySet()) if (!was.containsKey(key)) e.remove(key);
            for (Map.Entry<String, Object> v : was.entrySet()) if (!v.getValue().equals(is.get(v.getKey()))) put(e, v.getKey(), v.getValue());
            e.commit();
        }
        I18n.set(Reach.prefs("worldtv").getString("set_lang", "auto"));
    }

    @SuppressWarnings("unchecked")
    private static void put(SharedPreferences.Editor e, String key, Object value) {
        if (value instanceof String) e.putString(key, (String) value);
        else if (value instanceof Boolean) e.putBoolean(key, (Boolean) value);
        else if (value instanceof Integer) e.putInt(key, (Integer) value);
        else if (value instanceof Long) e.putLong(key, (Long) value);
        else if (value instanceof Float) e.putFloat(key, (Float) value);
        else e.putStringSet(key, (Set<String>) value);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Map<String, Object>> read() throws IOException, ClassNotFoundException {
        try (ObjectInputStream in = new ObjectInputStream(new FileInputStream(kept()))) {
            return (Map<String, Map<String, Object>>) in.readObject();
        }
    }

    /** Whole or not at all: half of it would be put back as if it were everything. */
    private void write() throws IOException {
        File part = new File(kept().getPath() + ".part");
        try (ObjectOutputStream out = new ObjectOutputStream(new FileOutputStream(part))) {
            out.writeObject(before);
        }
        if (!part.renameTo(kept())) throw new IOException("Couldn't note what is on the device");
    }

    static void empty(File folder) {
        File[] files = folder.listFiles();
        if (files != null) for (File f : files) f.delete();
        //noinspection ResultOfMethodCallIgnored
        folder.delete();
    }
}
