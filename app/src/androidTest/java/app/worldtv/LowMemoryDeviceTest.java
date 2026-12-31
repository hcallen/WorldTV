package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.ComponentCallbacks2;
import android.content.SharedPreferences;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Low memory mode (owner, 2026-12-29): by what is chosen and what Android says of the memory. */
@RunWith(AndroidJUnit4.class)
public class LowMemoryDeviceTest {
    private Runnable plays, logs, setting;
    private boolean ranLow;

    @Before
    public void keep() throws ReflectiveOperationException {
        plays = Reach.keepPlays();
        logs = Reach.ownLogs();
        setting = Reach.keep(Reach.prefs("worldtv"), "set_lowMemory");
        java.lang.reflect.Field f = MainActivity.class.getDeclaredField("ranLow");
        f.setAccessible(true);
        ranLow = f.getBoolean(null);
    }

    @After
    public void restore() {
        Reach.setStatic(MainActivity.class, "ranLow", ranLow);
        setting.run();
        logs.run();
        plays.run();
    }

    @Test
    public void lowMemoryModeIsOffUntilChosenOrAndroidRunsLow() {
        SharedPreferences prefs = Reach.prefs("worldtv");
        Reach.startOnTheMenu();
        prefs.edit().remove("set_lowMemory").commit();
        Reach.setStatic(MainActivity.class, "ranLow", false); // an earlier test may have run low
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            scenario.onActivity(a -> {
                SettingsModel settings = (SettingsModel) Reach.field(a, "settingsModel");
                // Android can have said meanwhile that this TV runs low, and then it is on by itself, as it should (the TiVo, 2026-12-31).
                Reach.setStatic(MainActivity.class, "ranLow", false);
                assertEquals("off by default on any TV", "off", shown(settings));
                Object pane = ((Object[]) Reach.field(a, "panes"))[0];
                Reach.call(pane, "ensurePlayer");
                PaneLoadControl loading = (PaneLoadControl) Reach.field(pane, "buffering");

                Reach.set(a, "ranLow", false);
                Reach.set(a, "lowMemory", true);
                Reach.call(a, "applyLowMemory");
                assertEquals(false, loading.lowMemory);
                assertEquals("Low memory mode is off", lastLogged());
                a.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN); // only out of sight: not short of memory
                assertEquals(false, loading.lowMemory);
                a.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW);
                assertEquals("Android said it runs low", true, loading.lowMemory);
                assertTrue(lastLogged(), lastLogged().matches("Low memory mode is on: the TV ran low on memory · Free memory: [1-9][0-9]* MB"));
                assertEquals("the setting says so", "on", shown(settings));

                settings.set("lowMemory", "off");
                assertEquals("turned off", false, loading.lowMemory);
                a.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL);
                assertEquals("turned off stays off", false, loading.lowMemory);
                settings.set("lowMemory", "on");
                assertEquals("turned on", true, loading.lowMemory);
                assertTrue(lastLogged(), lastLogged().matches("Low memory mode is on: turned on in Settings · Free memory: [1-9][0-9]* MB"));

                Channel c = new Channel(false, "Example.uk", "Example");
                c.sources.add(new Channel.Source("http://127.0.0.1:9/none.m3u8", null, null, null, null, false));
                Reach.set(pane, "channel", c);
                loading.multiView = false;
                Reach.call(pane, "logLoading");
                assertTrue(lastLogged(), lastLogged().startsWith("TV: loading stream 1 of 1, in low memory mode  ["));
                loading.multiView = true; // several streams have buffers of their own
                Reach.call(pane, "logLoading");
                assertTrue(lastLogged(), lastLogged().startsWith("TV: loading stream 1 of 1  ["));
                Reach.set(pane, "channel", null);
            });
        }
    }

    /** Low memory mode (owner, 2026-12-29): one stream alone stops at 64 MB; without it at media3's own limit, more than twice that. */
    @Test
    public void lowMemoryModeLoadsLessAhead() {
        androidx.media3.exoplayer.analytics.PlayerId id = androidx.media3.exoplayer.analytics.PlayerId.UNSET;
        PaneLoadControl c = new PaneLoadControl();
        c.onPrepared(id);
        c.onTracksSelected(loadParams(id, 0, false), new androidx.media3.exoplayer.source.TrackGroupArray(),
                new androidx.media3.exoplayer.trackselection.ExoTrackSelection[]{new androidx.media3.exoplayer.trackselection.FixedTrackSelection(
                        new androidx.media3.common.TrackGroup(new androidx.media3.common.Format.Builder().setSampleMimeType("video/avc").build()), 0)});
        int segment = c.getAllocator().getIndividualAllocationLength();
        c.lowMemory = true;
        for (long had = 0; had < 60L * 1024 * 1024; had += segment) c.getAllocator().allocate();
        assertTrue("stops too soon", c.shouldContinueLoading(loadParams(id, 20_000_000, false)));
        for (long had = 0; had < 5L * 1024 * 1024; had += segment) c.getAllocator().allocate();
        assertFalse("goes on past 64 MB", c.shouldContinueLoading(loadParams(id, 20_000_000, false)));
        c.lowMemory = false; // turned off while it plays
        assertTrue(c.shouldContinueLoading(loadParams(id, 20_000_000, false)));
        c.onReleased(id);
    }

    /** Low memory mode (owner, 2026-12-29): sound alone stops where it always does, and what was played gives its memory back, also after multi-view. */
    @Test
    public void lowMemoryModeGivesBackWhatWasPlayed() throws Exception {
        androidx.media3.exoplayer.analytics.PlayerId id = androidx.media3.exoplayer.analytics.PlayerId.UNSET;
        java.lang.reflect.Field spare = androidx.media3.exoplayer.upstream.DefaultAllocator.class.getDeclaredField("availableCount");
        spare.setAccessible(true);
        for (String type : new String[]{"audio/mpeg", "video/avc"}) {
            boolean sound = type.startsWith("audio");
            PaneLoadControl c = new PaneLoadControl();
            c.onPrepared(id);
            c.onTracksSelected(loadParams(id, 0, false), new androidx.media3.exoplayer.source.TrackGroupArray(),
                    new androidx.media3.exoplayer.trackselection.ExoTrackSelection[]{new androidx.media3.exoplayer.trackselection.FixedTrackSelection(
                            new androidx.media3.common.TrackGroup(new androidx.media3.common.Format.Builder().setSampleMimeType(type).build()), 0)});
            androidx.media3.exoplayer.upstream.Allocator memory = c.getAllocator();
            int segment = memory.getIndividualAllocationLength();
            java.util.ArrayDeque<androidx.media3.exoplayer.upstream.Allocation> samples = new java.util.ArrayDeque<>();
            int loaded = (sound ? 14 : 80) << 20;
            for (int had = 0; had < loaded; had += segment) samples.add(memory.allocate());
            assertEquals(type + " in normal mode", !sound, c.shouldContinueLoading(loadParams(id, 20_000_000, false)));

            c.multiView = true;
            c.lowMemory = true;
            c.multiView = false; // back to one stream
            assertFalse(type + " loads on in low memory mode", c.shouldContinueLoading(loadParams(id, 20_000_000, false)));
            assertEquals("what is still to be played stays", loaded, memory.getTotalBytesAllocated() + spare.getInt(memory) * segment);
            while (!samples.isEmpty()) memory.release(samples.remove());
            assertTrue(c.shouldContinueLoading(loadParams(id, 20_000_000, false)));
            assertEquals(type + " holds", sound ? 200 * segment : 64 << 20, spare.getInt(memory) * segment); // media3's 12.5 MB for sound
            c.onReleased(id);
        }
    }

    private static androidx.media3.exoplayer.LoadControl.Parameters loadParams(androidx.media3.exoplayer.analytics.PlayerId id,
            long bufferedUs, boolean rebuffering) {
        return new androidx.media3.exoplayer.LoadControl.Parameters(id, androidx.media3.common.Timeline.EMPTY,
                androidx.media3.exoplayer.LoadControl.EMPTY_MEDIA_PERIOD_ID, 0, bufferedUs, 1f, true, rebuffering,
                androidx.media3.common.C.TIME_UNSET, androidx.media3.common.C.TIME_UNSET);
    }

    /** The screen made anew (another language, a restored backup) doesn't forget that the TV ran low. */
    @Test
    public void aScreenMadeAnewStillKnowsTheTvRanLow() {
        SharedPreferences prefs = Reach.prefs("worldtv");
        Reach.startOnTheMenu();
        prefs.edit().remove("set_lowMemory").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            scenario.onActivity(a -> a.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW));
            scenario.recreate();
            Reach.opened(scenario);
            scenario.onActivity(a -> {
                assertEquals("on", shown((SettingsModel) Reach.field(a, "settingsModel")));
            });
        }
    }

    /** What the setting is on, as the website is told. */
    private static String shown(SettingsModel settings) {
        try {
            org.json.JSONArray sections = settings.json();
            for (int i = 0; i < sections.length(); i++) {
                org.json.JSONArray rows = sections.getJSONObject(i).getJSONArray("rows");
                for (int k = 0; k < rows.length(); k++) if ("lowMemory".equals(rows.getJSONObject(k).optString("id"))) return rows.getJSONObject(k).getString("now");
            }
            throw new AssertionError("no such setting");
        } catch (org.json.JSONException e) {
            throw new AssertionError(e);
        }
    }

    /** The session log's last line, without its time. */
    private static String lastLogged() {
        try {
            java.lang.reflect.Field f = Diagnostics.class.getDeclaredField("recent");
            f.setAccessible(true);
            synchronized (Diagnostics.class) {
                String line = (String) ((java.util.ArrayDeque<?>) f.get(null)).getLast();
                return line.substring(line.indexOf('\t') + 1);
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }
}
