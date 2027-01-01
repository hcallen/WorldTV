package app.worldtv;

import static org.junit.Assert.assertTrue;

import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Device tests reach MainActivity's private parts by name, the way they would press its keys. */
final class Reach {
    private Reach() {
    }

    /** A real catalog logo: Euronews English's other one, dark letters on see-through. It loads. */
    static final String EURONEWS_LOGO = "https://i.imgur.com/8t9mdg9.png";

    // ------------------------------------------------------------------ stored settings

    /** Where the stats are kept: a file of their own (Stores). */
    static SharedPreferences statsPrefs() {
        return prefs("worldtv_stats");
    }

    /** One of WorldTV's own stores of settings, by name ("worldtv", "worldtv_state"). */
    static SharedPreferences prefs(String name) {
        return InstrumentationRegistry.getInstrumentation().getTargetContext().getSharedPreferences(name, Context.MODE_PRIVATE);
    }

    /**
     * Notes what the keys hold now (text, or nothing). @return what puts them back as they were: each key that held
     * nothing is removed again
     */
    /**
     * Waits for the update check WorldTV makes 4 seconds after starting to finish: it changes the Check for updates
     * row ("Checking…", then what came of it), which the website shows too.
     */
    static void waitForUpdateCheck(ActivityScenario<MainActivity> scenario) {
        org.junit.Assert.assertTrue("the update check at start never finished", waitFor(scenario, a -> {
            Object state = field(a, "updateState");
            return !state.equals(field(a, "UPDATE_IDLE")) && !state.equals(field(a, "UPDATE_CHECKING"));
        }));
    }

    /** For a test that leaves WorldTV and comes back to a preview that plays on, which it does only with the setting on; {@link #keepPlays} puts it back. */
    static void previewPlaysOnReturn() {
        prefs("worldtv").edit().putString("set_startPreview", "on").commit();
    }

    /**
     * For a test that plays real channels: what playing changes (Recent, Stats, the last channel, the streams
     * chosen and the multi-view streams kept for next time) and what {@link #startOnTheMenu} forgets, to put back once the test's activity has closed (from an @After).
     */
    static Runnable keepPlays() {
        Runnable played = keep(prefs("worldtv"), "recents"), stats = keep(statsPrefs(), Stores.STATS);
        Runnable state = keep(prefs("worldtv_state"), "last", "streamChoices", "leftOff", "browseCountry", "browseCategory", "quality", "globeFilters", "ownFilters", "globeLang", "globePage");
        Runnable filter = keep(prefs("worldtv"), "set_broadcastLang", "set_startPreview");
        return () -> {
            played.run();
            stats.run();
            state.run();
            filter.run();
        };
    }

    /**
     * Session logs and crash reports in an empty folder of the test's own ({@link #logFolder}), five of each kept,
     * whatever Settings says. @return what goes back to the folder all tests share ({@link KeepDevice})
     */
    static Runnable ownLogs() {
        logsWritten();
        Runnable kept = keep(prefs("worldtv"), "set_keepSessions", "set_keepCrashes");
        java.io.File folder = new java.io.File(InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir(), "test-logs-" + System.nanoTime());
        Diagnostics.open(folder);
        prefs("worldtv").edit().putString("set_keepSessions", "5").putString("set_keepCrashes", "5").commit();
        Diagnostics.keep(prefs("worldtv"));
        return () -> {
            kept.run();
            logsWritten(); // nothing is left to do in the folder
            Diagnostics.open(KeepDevice.logs);
            Diagnostics.keep(prefs("worldtv"));
            KeepDevice.empty(folder);
        };
    }

    /** An hour watched in France, in Stats of the test's own: Stats' globe opens only with a country to show, and a device may have none. */
    static void watchedInFrance(MainActivity a) {
        android.content.SharedPreferences own = prefs("worldtv-test-stats");
        own.edit().clear().commit();
        Stats stats = new Stats(own);
        Channel tv = new Channel(false, "watched-in-france.fr", "Une chaîne");
        tv.country = "FR";
        tv.sources.add(new Channel.Source("https://example.com/fr.m3u8", null, null, null, null, false));
        stats.add(tv, null, null, 3_600_000L);
        set(a, "stats", stats);
    }

    static java.io.File logFolder() {
        return (java.io.File) ofDiagnostics("dir");
    }

    /** Waits until all that was asked of the log's thread so far is done. */
    static void logsWritten() {
        try {
            ((java.util.concurrent.ExecutorService) ofDiagnostics("writer")).submit(() -> { }).get(15, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static Object ofDiagnostics(String name) {
        try {
            Field f = Diagnostics.class.getDeclaredField(name);
            f.setAccessible(true);
            return f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    static Runnable keep(SharedPreferences prefs, String... keys) {
        String[] was = new String[keys.length];
        for (int i = 0; i < keys.length; i++) was[i] = prefs.getString(keys[i], null);
        return () -> {
            SharedPreferences.Editor e = prefs.edit();
            for (int i = 0; i < keys.length; i++) {
                if (was[i] == null) e.remove(keys[i]); else e.putString(keys[i], was[i]);
            }
            e.commit();
        };
    }

    /**
     * Forgets where WorldTV was left (a list, the Guide, what was playing) and Search & browse's filters, so it opens on
     * the browse screen with every channel, the highlight on its first row and nothing under the preview, also when a
     * test before was stopped halfway or left what it played. Something left playing is started again when WorldTV
     * opens: the highlight goes to its row, and a long line scrolling by under the preview keeps the screen drawing,
     * so a test's looks at the screen come many seconds late (found 2026-12-28, in three tests).
     */
    static void startOnTheMenu() {
        prefs("worldtv_state").edit().remove("leftOff").remove("last").putString("browseCountry", "").remove("browseCategory")
                .remove("globeFilters").remove("ownFilters").remove("globeLang").remove("globePage")
                .putLong("startUpdate", System.currentTimeMillis()).commit(); // no start waits for new lists: FirstPictureDeviceTest has those that do
        prefs("worldtv").edit().remove("set_broadcastLang").commit();
    }

    /** Everything in Diagnostics, every session's lines one after another. The log is written on a thread of its own: wait for a line. */
    static String logged() {
        try {
            org.json.JSONArray sessions = Diagnostics.summary().getJSONArray("sessions");
            StringBuilder all = new StringBuilder();
            for (int i = 0; i < sessions.length(); i++) all.append(sessions.getJSONObject(i).getString("events")).append('\n');
            return all.toString();
        } catch (org.json.JSONException e) {
            throw new AssertionError(e);
        }
    }

    /** A release as GitHub tells of it, with its installer. */
    static UpdateRelease release(String version, String notes) {
        try {
            org.json.JSONObject page = UpdateRelease.fromPage("https://github.com/hcallen/WorldTV/releases/tag/v" + version);
            return UpdateRelease.parse(page.put("body", notes));
        } catch (org.json.JSONException e) {
            throw new AssertionError(e);
        }
    }

    /** What Android tells of an install that ended this way (PackageInstaller.STATUS_…), sent in WorldTV's own name. */
    static void installEnded(int status) {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        app.sendBroadcast(new android.content.Intent("app.worldtv.INSTALL_STATUS").setPackage(app.getPackageName())
                .putExtra(android.content.pm.PackageInstaller.EXTRA_STATUS, status));
    }

    /** The short messages WorldTV says while this runs, in its note ({@link BusyNote#say}). */
    static List<String> messages(ActivityScenario<MainActivity> scenario, Runnable during) {
        List<String> said = java.util.Collections.synchronizedList(new ArrayList<>());
        TextView[] label = {null};
        android.text.TextWatcher heard = new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(android.text.Editable s) {
                if (s.toString().equals(field(label[0].getParent(), "said"))) said.add(s.toString());
            }
        };
        scenario.onActivity(a -> {
            label[0] = (TextView) ((android.view.ViewGroup) field(a, "busy")).getChildAt(1);
            label[0].setText(""); // the same message as before is heard too
            label[0].addTextChangedListener(heard);
        });
        try {
            during.run();
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> label[0].removeTextChangedListener(heard));
        }
        return new ArrayList<>(said);
    }

    // ------------------------------------------------------------------ waiting

    /** What f finds in the activity, looked at on the UI thread. */
    static <T> T read(ActivityScenario<MainActivity> scenario, Function<MainActivity, T> f) {
        List<T> out = new ArrayList<>(1);
        scenario.onActivity(a -> out.add(f.apply(a)));
        return out.get(0);
    }

    /** Looks every quarter of a second, up to ms, until it is there. @return whether it got there */
    static boolean waitUntil(BooleanSupplier there, long ms) {
        return waitUntil(there, ms, 250);
    }

    /** Looks every everyMs, up to ms (and once more then), until it is there. @return whether it got there */
    static boolean waitUntil(BooleanSupplier there, long ms, long everyMs) {
        try {
            return Waits.until(there, ms, everyMs);
        } catch (InterruptedException e) {
            throw new AssertionError("interrupted while waiting", e);
        }
    }

    /** Waits up to 30 s for the screen to get there, looking on the UI thread every quarter of a second. */
    static boolean waitFor(ActivityScenario<MainActivity> scenario, Predicate<MainActivity> there) {
        return waitFor(scenario, there, 30_000);
    }

    static boolean waitFor(ActivityScenario<MainActivity> scenario, Predicate<MainActivity> there, long ms) {
        return waitUntil(() -> read(scenario, there::test), ms);
    }

    /**
     * Waits, looking every quarter of a second, until value has stayed the same (equals) for quietMs; null means it
     * hasn't started yet, which is never quiet. @return the value it settled on, or null if it didn't within maxMs
     */
    static <T> T waitForQuiet(Supplier<T> value, long quietMs, long maxMs) {
        long start = SystemClock.uptimeMillis(), since = start;
        T last = null;
        while (SystemClock.uptimeMillis() - start < maxMs) {
            T now = value.get();
            if (now == null || !Objects.equals(now, last)) since = SystemClock.uptimeMillis();
            else if (SystemClock.uptimeMillis() - since >= quietMs) return now;
            last = now;
            SystemClock.sleep(250);
        }
        return null;
    }

    /** Runs work on handler's thread and returns what it gave; fails if it throws or takes over 5 s. */
    static <T> T on(Handler handler, Callable<T> work) {
        return on(handler, work, 5);
    }

    private static <T> T on(Handler handler, Callable<T> work, int seconds) {
        FutureTask<T> task = new FutureTask<>(work);
        handler.post(task);
        try {
            return task.get(seconds, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException) throw (RuntimeException) e.getCause();
            if (e.getCause() instanceof Error) throw (Error) e.getCause();
            throw new AssertionError(e.getCause());
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    /**
     * Runs work on the UI thread and returns what it gave. Its limit is there to catch work that hangs, not to time
     * it: a TV slowed down by its own heat takes over twice as long (the TiVo, 2026-12-26: loading the globe three
     * times went past 5 s after hours of tests, and four globe tests failed on that alone).
     */
    static <T> T onMain(Callable<T> work) {
        return onMain(work, 20);
    }

    /** The same for work that takes a slow TV longer, such as every hop on the globe (over 5 s on the TiVo). */
    static <T> T onMain(Callable<T> work, int seconds) {
        return on(new Handler(Looper.getMainLooper()), work, seconds);
    }

    // ------------------------------------------------------------------ keys

    /**
     * Holds a key the way a remote does: a key down, after half a second repeats every 50 ms. Returns the time
     * from the key down and the highlighted row of the list after each; every ▲ or ▼ but one must be handled within 250 ms.
     * One: just after a start a slow Fire TV stalls for a moment now and then, whatever the key does (2026-12-30).
     * OK isn't timed: the press that opens a pop-up takes as long as that does (298 ms on the TiVo, 2026-12-30).
     */
    static List<int[]> hold(ActivityScenario<MainActivity> scenario, int key, long ms, Function<MainActivity, ListView> list) {
        Instrumentation ins = InstrumentationRegistry.getInstrumentation();
        List<int[]> rows = new ArrayList<>();
        long down = SystemClock.uptimeMillis(), slowest = 0, second = 0;
        int repeat = 0;
        while (true) {
            long now = SystemClock.uptimeMillis();
            if (now - down > ms) break;
            ins.sendKeySync(new KeyEvent(down, now, KeyEvent.ACTION_DOWN, key, repeat++));
            long took = SystemClock.uptimeMillis() - now;
            second = Math.max(second, Math.min(slowest, took));
            slowest = Math.max(slowest, took);
            int[] at = {0};
            ins.runOnMainSync(() -> at[0] = list.apply(current(scenario)).getSelectedItemPosition());
            rows.add(new int[]{(int) (now - down), at[0]});
            SystemClock.sleep(repeat == 1 ? 500 : 50);
        }
        ins.sendKeySync(new KeyEvent(down, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, key, 0));
        Log.i("Reach", "held " + KeyEvent.keyCodeToString(key) + " " + ms + " ms: slowest keys " + slowest + " and " + second + " ms");
        boolean jumps = key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN;
        assertTrue("keys took " + slowest + " and " + second + " ms: letter jumps should keep up with the remote", !jumps || second < 250);
        return rows;
    }

    private static MainActivity current(ActivityScenario<MainActivity> scenario) {
        return read(scenario, a -> a);
    }

    // ------------------------------------------------------------------ the app's parts

    /** A text's weight as drawn: "bold" (titles, headings, row titles, menu entries) or "regular". */
    static String weight(TextView t) {
        return t.getTypeface() != null && t.getTypeface().isBold() ? "bold" : "regular";
    }

    /** A text's size and weight, to compare with another's. */
    static String look(TextView t) {
        return t.getTextSize() + " px " + weight(t);
    }

    /** Calls a method by its name and number of arguments. */
    static Object call(Object a, String method, Object... args) {
        for (Method m : a.getClass().getDeclaredMethods()) {
            if (!m.getName().equals(method) || m.getParameterTypes().length != args.length) continue;
            try {
                m.setAccessible(true);
                return m.invoke(a, args);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(method, e);
            }
        }
        throw new AssertionError("no " + method + " with " + args.length + " arguments");
    }

    /**
     * Waits until the player has taken up the stream the pane in use was just given (Pane.awaitTaken): what it tells
     * before that is the stream before's, and left out. For a test that tells the pane something by hand.
     */
    static void taken(ActivityScenario<MainActivity> scenario) {
        assertTrue("the player never took the stream", waitFor(scenario, a -> field(call(a, "active"), "awaited") == null, 10_000));
    }

    /** What has the highlight, for a failed check to say. */
    static String lit(ActivityScenario<MainActivity> scenario) {
        return read(scenario, a -> {
            android.view.View f = a.getCurrentFocus();
            return f == null ? "nothing" : f.getClass().getSimpleName() + " " + f.getTag() + " " + f.getContentDescription() + " " + place(f) + " in " + f.getParent().getClass().getSimpleName();
        });
    }

    /**
     * A press of a key on the remote, and whatever it sets going at once. The release goes right behind the press,
     * not once the press has been dealt with (as sendKeyDownUpSync does): a busy TV can take so long over a press
     * that the system holds the key down by itself meanwhile, and its repeat moves a list a second row (the TiVo,
     * 2026-12-26: 20 presses of ▼ moved 21 rows, once in several runs).
     */
    static void press(int key) {
        android.app.Instrumentation keys = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation();
        android.app.UiAutomation remote = keys.getUiAutomation();
        long at = android.os.SystemClock.uptimeMillis();
        for (int action : new int[]{android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP}) {
            boolean sent = remote.injectInputEvent(new android.view.KeyEvent(at, at, action, key, 0, 0, android.view.KeyCharacterMap.VIRTUAL_KEYBOARD,
                    0, android.view.KeyEvent.FLAG_FROM_SYSTEM, android.view.InputDevice.SOURCE_KEYBOARD), action == android.view.KeyEvent.ACTION_UP);
            assertTrue("the key " + android.view.KeyEvent.keyCodeToString(key) + " wasn't taken", sent);
        }
        keys.waitForIdleSync();
    }

    /** Holds a key down, as a remote does: a press with a few repeats, then the release. */
    static void hold(int key) {
        hold(key, 4);
    }

    /** A key held down for this many repeats after the first press. */
    static void hold(int key, int repeats) {
        android.app.Instrumentation keys = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation();
        long down = android.os.SystemClock.uptimeMillis();
        for (int repeat = 0; repeat <= repeats; repeat++) {
            keys.sendKeySync(new android.view.KeyEvent(down, android.os.SystemClock.uptimeMillis(), android.view.KeyEvent.ACTION_DOWN, key, repeat));
        }
        keys.sendKeySync(new android.view.KeyEvent(down, android.os.SystemClock.uptimeMillis(), android.view.KeyEvent.ACTION_UP, key, 0));
        keys.waitForIdleSync();
    }

    /** Switches to TV and waits until the channel list is read. */
    static void tv(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(a -> call(a, "switchMode", false));
        assertTrue("the TV channel list never loaded",
                waitFor(scenario, a -> ((TvRepository) field(a, "tv")).data() != null));
        opened(scenario);
    }

    /**
     * Waits until WorldTV has opened: its menu filled, the highlight put there, and what it was left playing started
     * again. A test that moved the highlight before that would lose it, and one that played something would have it
     * replaced by what was left playing.
     */
    static void opened(ActivityScenario<MainActivity> scenario) {
        assertTrue("the menu was never filled", waitFor(scenario, a -> (boolean) field(a, "resumedLast") && !((List<?>) field(a, "groups")).isEmpty()));
    }

    /** The first n real TV channels of the catalog that pass, in its order. */
    static List<Channel> channels(MainActivity a, Predicate<Channel> pass, int n) {
        List<Channel> out = new ArrayList<>();
        for (Channel c : ((TvRepository) field(a, "tv")).data().all) {
            if (out.size() == n) break;
            if (pass.test(c)) out.add(c);
        }
        return out;
    }

    /** Whether none of a channel's streams is geo-blocked. */
    static boolean unblocked(Channel c) {
        for (Channel.Source s : c.sources) if (s.geoBlocked) return false;
        return true;
    }

    /** The first n real TV channels with one stream each (not geo-blocked), so playing one asks nothing. */
    static List<Channel> singleStreamChannels(MainActivity a, int n) {
        return channels(a, c -> c.sources.size() == 1 && unblocked(c), n);
    }

    /** Plays the first of n single-stream channels full screen, with the rest to zap to. @return the n channels */
    static List<Channel> playFullScreen(ActivityScenario<MainActivity> scenario, int n) {
        return playFullScreen(scenario, read(scenario, a -> singleStreamChannels(a, n)));
    }

    /** Plays the first of these channels in full screen, the others above and below it. */
    static List<Channel> playFullScreen(ActivityScenario<MainActivity> scenario, List<Channel> channels) {
        scenario.onActivity(a -> call(a, "play", channels, 0, true));
        assertTrue("full screen didn't open", waitFor(scenario, a -> (boolean) field(a, "fullscreen")));
        return channels;
    }

    /**
     * What was chosen counts as started in the preview, whatever its server does: until it has, OK and ▶ open no full screen. For a test
     * of a real channel's row, whose stream can be slow or gone; that a stream starting does this is OnScreenKeysTest's.
     */
    static void started(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(a -> {
            set(call(a, "active"), "logPlayed", true);
            set(call(a, "active"), "failed", false);
        });
    }

    static void exitFullScreen(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(a -> call(a, "exitFullscreen"));
    }

    /** Asks the companion website on this device, as its page does; json is sent when there is one. @return its answer */
    static String page(int port, String path, String json) throws java.io.IOException {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL("http://127.0.0.1:" + port + "/worldtv" + path).openConnection();
        c.setRequestProperty("X-WorldTV-Page", "1");
        if (json != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            c.getOutputStream().write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        try (java.io.InputStream in = c.getInputStream()) {
            return new String(Util.readAll(in, 1_000_000), java.nio.charset.StandardCharsets.UTF_8);
        } finally {
            c.disconnect();
        }
    }

    /** The key the website has for the own channel or station of that name, in its /channels.json. */
    static String ownKey(String channels, String name) throws Exception {
        org.json.JSONObject d = new org.json.JSONObject(channels);
        for (String list : new String[]{"tv", "radio"}) {
            for (int i = 0; i < d.getJSONArray(list).length(); i++) {
                org.json.JSONObject c = d.getJSONArray(list).getJSONObject(i);
                if (c.getString("name").equals(name)) return c.getString("key");
            }
        }
        throw new AssertionError("not in My channels: " + name);
    }

    /** Turns the companion website on, without a code, and waits until it is up. @return its port */
    static int websitePort(ActivityScenario<MainActivity> scenario) {
        WebAccess.turnSite(prefs("worldtv"), true);
        WebAccess.turnCode(prefs("worldtv"), false); // left on by whoever used this device before
        assertTrue("the website never started", waitFor(scenario, a -> {
            Object server = field(a, "backupServer");
            return server != null && call(server, "address") != null;
        }));
        return read(scenario, a -> (int) call(field(a, "backupServer"), "port"));
    }

    /**
     * Opens the Guide and waits until it is filled and has checked every guide it lists. The first time after
     * installing, each guide file is downloaded and read, one at a time (about 30 files, over 90 seconds on a Fire TV
     * Stick); later they come from storage in a few seconds.
     */
    static void openGuide(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(a -> call(a, "showGuide"));
        assertTrue("the Guide never filled", waitFor(scenario, a -> ((android.view.ViewGroup) field(a, "guideFilters")).getChildCount() > 0
                && guideChannels(a).size() > 2 && !(boolean) field(a, "checkingGuides"), 300_000));
    }

    /** What the setting of this name says at its right end; null when it isn't in Settings. */
    static String settingSays(MainActivity a, String title) {
        for (Object row : (List<?>) field(a, "settingsFocusRows")) {
            List<String> texts = texts((View) row);
            if (texts.get(0).equals(title)) return texts.get(texts.size() - 1);
        }
        return null;
    }

    /** The Guide's rows. */
    @SuppressWarnings("unchecked")
    static List<Channel> guideChannels(MainActivity a) {
        return (List<Channel>) field(a, "guideChannels");
    }

    /**
     * Plays a row of the Guide in the preview. WorldTV opens where it was left, so the row may be playing there
     * already (left by an earlier test or run): OK on it then opens full screen, as it does for a viewer, and it is
     * brought back to the preview here. Found 2026-12-27: two tests failed whenever their row was the one left playing.
     */
    static void previewFromGuide(MainActivity a, int row) {
        call(a, "playFromGuide", row);
        if ((Boolean) field(a, "fullscreen")) call(a, "exitFullscreen");
    }

    /** The channels or stations the list on screen has. */
    @SuppressWarnings("unchecked")
    static List<Channel> shown(MainActivity a) {
        return (List<Channel>) field(a, "shown");
    }

    static ListView channelList(MainActivity a) {
        return (ListView) field(a, "channelList");
    }

    static ListView leftMenu(MainActivity a) {
        return (ListView) field(a, "leftList");
    }

    /** A left menu row's name (folded, its icon). */
    static TextView menuLabel(View row) {
        return ((TextView[]) row.getTag())[0];
    }

    /** The note under a left menu row's name: Refresh's, when the list was last updated. */
    static TextView menuNote(View row) {
        return ((TextView[]) row.getTag())[2];
    }

    /** Gives the channel list the highlight, on its top row. */
    static void focusTopChannel(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(a -> {
            channelList(a).requestFocus();
            channelList(a).setSelection(0);
        });
    }

    /** The holders (name, meta, logo…) of the channel rows on screen, by their place in the list; not country rows. */
    static Map<Integer, Object> channelHolders(MainActivity a) {
        Map<Integer, Object> out = new LinkedHashMap<>();
        ListView list = channelList(a);
        for (int i = 0; i < list.getChildCount(); i++) {
            Object holder = list.getChildAt(i).getTag();
            if (holder != null && holder.getClass().getSimpleName().equals("ChannelHolder")) {
                out.put(list.getFirstVisiblePosition() + i, holder);
            }
        }
        return out;
    }

    /** Opens the options pop-up's list of choices (call on the UI thread). */
    static void showQuickChoices(MainActivity a, String title, List<String> choices, int chosen) {
        ((View) field(a, "quickMenuOverlay")).setVisibility(View.VISIBLE);
        call(a, "showQuickChoices", title, choices, chosen, (IntConsumer) i -> { });
    }

    static void hideQuickChoices(MainActivity a) {
        ((View) field(a, "quickMenuOverlay")).setVisibility(View.GONE);
    }

    /** Pretends the active pane plays row at of the open list; returns what it had, for {@link #restorePane}. */
    @SuppressWarnings("unchecked")
    static Object[] playFromShown(ActivityScenario<MainActivity> scenario, int at) {
        Object[] was = new Object[3];
        scenario.onActivity(a -> {
            Object pane = call(a, "active");
            List<Channel> shown = (List<Channel>) field(a, "shown");
            was[0] = field(pane, "playlist");
            was[1] = field(pane, "channel");
            was[2] = field(pane, "playIndex");
            set(pane, "playlist", shown);
            set(pane, "channel", shown.get(at));
            set(pane, "playIndex", at);
        });
        return was;
    }

    static void restorePane(ActivityScenario<MainActivity> scenario, Object[] was) {
        scenario.onActivity(a -> {
            Object pane = call(a, "active");
            set(pane, "playlist", was[0]);
            set(pane, "channel", was[1]);
            set(pane, "playIndex", was[2]);
        });
    }

    // ------------------------------------------------------------------ the options pop-up

    /** The rows of the options pop-up, or of what is open in it (a submenu, a list of choices). */
    static List<View> optionRows(MainActivity a) {
        android.view.ViewGroup rows = (android.view.ViewGroup) field(a, "quickMenuRows");
        List<View> out = new ArrayList<>();
        for (int i = 0; i < rows.getChildCount(); i++) out.add(rows.getChildAt(i));
        return out;
    }

    /** A row's title (line 0) or what it says under it (line 1); "" while that line is hidden. */
    static String optionText(View row, int line) {
        View end = ((android.view.ViewGroup) row).getChildAt(((android.view.ViewGroup) row).getChildCount() - 1);
        if (line == 1 && isSwitch(end)) return ((TextView) end).getText().toString(); // "On" or "Off", drawn as a switch at the row's end
        TextView t = (TextView) ((android.view.ViewGroup) ((android.view.ViewGroup) row).getChildAt(0)).getChildAt(line);
        return t.getVisibility() == View.VISIBLE ? t.getText().toString() : "";
    }

    /** Whether this text is drawn as a switch (SwitchSpan). */
    static boolean isSwitch(View v) {
        CharSequence says = v instanceof TextView ? ((TextView) v).getText() : null;
        return says instanceof android.text.Spanned && ((android.text.Spanned) says).getSpans(0, says.length(), SwitchSpan.class).length == 1;
    }

    static List<String> optionTitles(MainActivity a) {
        List<String> out = new ArrayList<>();
        for (View row : optionRows(a)) out.add(optionText(row, 0));
        return out;
    }

    /** The options row with this title. */
    static View optionRow(MainActivity a, String title) {
        for (View row : optionRows(a)) if (optionText(row, 0).equals(title)) return row;
        throw new AssertionError("no row " + title + " in " + optionTitles(a));
    }

    /** Where a view is in the window, and how big. */
    static Rect place(View v) {
        int[] at = new int[2];
        v.getLocationInWindow(at);
        return new Rect(at[0], at[1], at[0] + v.getWidth(), at[1] + v.getHeight());
    }

    /** Sets a field of MainActivity, as the app's own code would. */
    /**
     * Whether something the activity runs later (a Runnable it keeps in the field {@code name}) is waiting to run on
     * its main thread. Asked of Android by name: the question is its own on every version, but only public since 10.
     */
    static boolean waitsToRun(MainActivity a, String name) {
        try {
            Handler ui = (Handler) field(a, "ui");
            return (boolean) Handler.class.getMethod("hasCallbacks", Runnable.class).invoke(ui, field(a, name));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(name, e);
        }
    }

    static void setStatic(Class<?> c, String name, Object value) {
        try {
            Field f = c.getDeclaredField(name);
            f.setAccessible(true);
            f.set(null, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(name, e);
        }
    }

    static void set(Object o, String name, Object value) {
        try {
            Field f = o.getClass().getDeclaredField(name);
            f.setAccessible(true);
            f.set(o, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(name, e);
        }
    }

    /** What a channel's badge tells from the next start on, as Settings keeps it; what puts it back is returned. */
    static Runnable badge(String details) {
        Runnable putBack = keep(prefs("worldtv"), "set_rowBadge");
        prefs("worldtv").edit().putString("set_rowBadge", details).commit();
        return putBack;
    }

    /**
     * A channel row's line (in a list or the Guide) as it reads on screen: its text, then the text of anything else the
     * row shows besides its name, with what is between kinds. Neither lists nor the Guide have icons at the end of a
     * line (owner, 2026-12-20 and 2026-12-21): any that came back would show here.
     */
    static String rowLine(Object holder) {
        TextView meta = (TextView) field(holder, "meta"), name = (TextView) field(holder, "name");
        StringBuilder line = new StringBuilder(meta.getText());
        View row = meta;
        while (row.getParent() instanceof View && !(row.getParent() instanceof android.widget.AbsListView)) row = (View) row.getParent();
        for (TextView t : textsIn(row)) {
            if (t != meta && t != name && t.isShown() && t.length() > 0) line.append(Channel.KINDS).append(t.getText());
        }
        return line.toString();
    }

    /** What every text under a view says, in the order they are laid out, shown or not (those of Settings' sections that aren't open too). */
    static List<String> texts(View v) {
        List<String> out = new ArrayList<>();
        for (TextView t : textsIn(v)) out.add(t.getText().toString());
        return out;
    }

    /** Every text showing under a view that starts with this: a tile of readings ("Stream health ", "Device status "). */
    static List<TextView> shownStarting(View v, String start) {
        List<TextView> out = new ArrayList<>();
        if (v.getVisibility() != View.VISIBLE) return out;
        if (v instanceof TextView && ((TextView) v).getText().toString().startsWith(start)) out.add((TextView) v);
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) out.addAll(shownStarting(((ViewGroup) v).getChildAt(i), start));
        return out;
    }

    static List<TextView> textsIn(View v) {
        List<TextView> out = new ArrayList<>();
        if (v instanceof TextView) out.add((TextView) v);
        else if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) out.addAll(textsIn(((ViewGroup) v).getChildAt(i)));
        return out;
    }

    /** A field of MainActivity or of one of its own parts (a pane, a Guide row). */
    static Object field(Object o, String name) {
        // Settings is made in steps after a start: a test that looks into it finds all of it, as whoever opens it does.
        if (o instanceof MainActivity && (name.startsWith("settings") || name.startsWith("website")) && !name.equals("settingsSteps") && !name.equals("settingsAhead")
                && Looper.myLooper() == Looper.getMainLooper()) call(o, "finishSettings");
        try {
            Field f = o.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.get(o);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(name, e);
        }
    }

    /** What a text says, its lines and spaces of any kind as one space: keys keep their words together with spaces of their own. */
    static String words(MainActivity a, String view) {
        return ((TextView) field(a, view)).getText().toString().replace("\u2060", "").replaceAll("[\\p{Zs}\\n]+", " ");
    }

    // ------------------------------------------------------------------ filter chips and lists of choices

    /** The tags of the chips in a row, in order. */
    static List<String> chipTags(android.view.ViewGroup row) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < row.getChildCount(); i++) out.add(String.valueOf(row.getChildAt(i).getTag()));
        return out;
    }

    /** The chip with this tag in the row the field holds (such as "globeFilterRow"), or null. */
    static View chip(Object activity, String row, String tag) {
        android.view.ViewGroup chips = (android.view.ViewGroup) field(activity, row);
        int at = chipTags(chips).indexOf(tag);
        return at < 0 ? null : chips.getChildAt(at);
    }

    /** The rows of the list of choices that is open: {value, label, name}. */
    @SuppressWarnings("unchecked")
    static List<String[]> choices(Object activity) {
        return (List<String[]>) field(activity, "listPickerItems");
    }

    /** Chooses the row with this value in the list of choices that is open, as OK on it does. */
    static void choose(Object activity, String value) {
        assertTrue("no list of choices is open", (boolean) call(activity, "listPickerShowing"));
        List<String[]> items = choices(activity);
        for (int i = 0; i < items.size(); i++) {
            if (!items.get(i)[0].equals(value)) continue;
            ((ListView) field(activity, "listPickerList")).performItemClick(null, i, i);
            return;
        }
        throw new AssertionError("no choice " + value);
    }

    // ------------------------------------------------------------------ drawing

    private static final int W = 240, H = 140;

    /** A background drawn at one size (as when it doesn't have the highlight), to compare with another's. */
    static Bitmap drawn(Drawable d) {
        return drawn(d, new int[0]);
    }

    /** @param state the view's state to draw it in, such as focused */
    static Bitmap drawn(Drawable d, int[] state) {
        Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        paint(d, state, b);
        return b;
    }

    /** A list's highlight drawn focused with a row's background over it in rowState, as the list draws them. */
    static Bitmap drawnOver(ListView list, Drawable row, int... rowState) {
        Bitmap b = drawn(list.getSelector(), new int[]{android.R.attr.state_focused});
        paint(row, rowState, b);
        return b;
    }

    private static void paint(Drawable d, int[] state, Bitmap on) {
        Drawable copy = d.getConstantState() != null ? d.getConstantState().newDrawable().mutate() : d;
        copy.setState(state);
        copy.setBounds(0, 0, on.getWidth(), on.getHeight());
        copy.draw(new Canvas(on));
    }

    /** The colour in the middle of a drawn background: its fill. */
    static int middle(Bitmap b) {
        return b.getPixel(b.getWidth() / 2, b.getHeight() / 2);
    }

    /** The colour just inside the top edge of a drawn background: its ring. */
    static int ring(Bitmap b) {
        return b.getPixel(b.getWidth() / 2, 1);
    }

    /** Two colours a rounding apart. */
    static boolean near(int x, int y) {
        for (int shift = 0; shift <= 24; shift += 8) if (Math.abs((x >> shift & 0xFF) - (y >> shift & 0xFF)) > 2) return false;
        return true;
    }

    /** How light a colour looks (Rec. 601 weights), 0 to 255. */
    static int luma(int c) {
        return (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000;
    }

    /** Closes Settings as choosing another entry of the menu does, with the highlight in the menu. */
    static void closeSettings(MainActivity a) {
        call(a, "closePage");
        call(a, "focusLeft");
    }

    /** A row of filters or tabs (ChipRow) is laid out and none of its chips is still gliding to its new width. */
    static boolean atRest(android.view.ViewGroup row) {
        android.animation.ValueAnimator glide = (android.animation.ValueAnimator) field(row, "glider");
        return row.getWidth() > 0 && !row.isLayoutRequested() && (glide == null || !glide.isStarted());
    }

    /** A channel row's name, after "playing " when the mark of the one that plays is at the end of its line; its words never have one (owner, 2026-12-30). */
    static String playingName(Object holder) {
        String name = ((android.widget.TextView) field(holder, "name")).getText().toString();
        assertTrue("the mark is in the name: " + name, !name.contains("▶"));
        return (PlayingMark.on((android.widget.TextView) field(holder, "name")) ? "playing " : "") + name;
    }

    /** The filters of a row have the same room around each, 🔍 before them too, and end where their row does. */
    static void reachesAcross(android.view.ViewGroup row, View search, String when) {
        View scroll = (View) row.getParent(), last = null;
        for (int i = 0; i < row.getChildCount(); i++) {
            View chip = row.getChildAt(i);
            if (chip.getVisibility() != View.VISIBLE) continue;
            last = chip;
            int more = chip.getPaddingLeft() - search.getPaddingLeft();
            // Short of room the icons close in first, and the one showing its name keeps its own.
            org.junit.Assert.assertTrue(when + ": chip " + i + " has " + chip.getPaddingLeft() + " px beside it, 🔍 " + search.getPaddingLeft(),
                    more >= -1 && (more <= 1 || chip.isFocused()));
        }
        int left = scroll.getWidth() - last.getRight() - ((android.view.ViewGroup.MarginLayoutParams) last.getLayoutParams()).rightMargin;
        org.junit.Assert.assertTrue(when + ": the filters end " + left + " px before their row does", left >= 0 && left <= 2);
    }
}
