package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.ContextWrapper;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import app.worldtv.Fakes.MemoryPrefs;

/** What the review of the whole release found in the logs and crash reports (2026-12-29). */
public class DiagnosticsPrivacyTest {
    private static final String LINK = "https://www.private.example/key/live.m3u8", LISTED = "[Channel: News One · Stream ID: NewsOne.uk@HD · Stream URL: https://tv.example/one.m3u8]";

    @After
    public void backToTheUsual() throws Exception {
        app(null);
        Diagnostics.keep(new MemoryPrefs());
        written();
    }

    private static Object diagnostics(String field) throws Exception {
        Field f = Diagnostics.class.getDeclaredField(field);
        f.setAccessible(true);
        return f.get(null);
    }

    /** Whose stores the old logs are gone through with; null: none. */
    private static void app(MemoryPrefs prefs) throws Exception {
        Field f = Diagnostics.class.getDeclaredField("app");
        f.setAccessible(true);
        f.set(null, prefs == null ? null : new ContextWrapper(null) {
            @Override
            public SharedPreferences getSharedPreferences(String name, int mode) {
                return prefs;
            }
        });
    }

    private static void written() throws Exception {
        ((ExecutorService) diagnostics("writer")).submit(() -> { }).get(15, TimeUnit.SECONDS);
    }

    private static void save(File dir, String name, String text) throws Exception {
        Files.write(new File(dir, name).toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    /** What both the website and the text file show. The first look, while the stores are there, goes through the old logs. */
    private static String shown() throws Exception {
        java.lang.reflect.Method prune = Diagnostics.class.getDeclaredMethod("prune");
        prune.setAccessible(true);
        prune.invoke(null); // as at the app's start
        app(null); // what tells of the TV itself needs a real one
        return Diagnostics.report() + Diagnostics.summary().toString().replace("\\/", "/");
    }

    /** An own channel deleted since is still in Recent, a group or the stats: its name alone in an old log is hidden too. */
    @Test
    public void deletedOwnChannelsAreHiddenInOldLogs() throws Exception {
        for (String where : new String[]{"recents", "groups", "stats", "last"}) {
            Channel own = Customs.make(false, "Harbour camera", LINK, null);
            MemoryPrefs prefs = new MemoryPrefs();
            JSONObject copy = own.toJson();
            Object held = where.equals("recents") ? new JSONArray().put(copy) : where.equals("last") ? copy
                    : where.equals("groups") ? new JSONArray().put(new JSONObject().put("name", "G").put("channels", new JSONArray().put(copy)))
                    : new JSONObject().put("ch", new JSONArray().put(new JSONObject().put("k", own.key()).put("n", own.name).put("j", copy.toString())));
            prefs.edit().putString(where, held.toString()).apply();
            File dir = Fakes.tempDir();
            save(dir, "crash-5.txt", "Time: x\n\njava.lang.Error\n\nBefore the crash:\n10:02 Plays  [Harbour camera]\n10:03 Plays  [News One]\n");
            Diagnostics.open(dir);
            app(prefs);
            String shown = shown();
            assertFalse(where + ": " + shown, shown.contains("Harbour"));
            assertTrue(shown, shown.contains("Plays  [Own channel · Code: " + own.id.substring(7, 11) + "]") && shown.contains("Plays  [News One]"));
        }
    }

    /** More logs than are kept now (2026.12.14 kept 20): the oldest may hold the only line that tells an own channel by its id. */
    @Test
    public void whatTheOldestLogTellsIsLearntBeforeItGoes() throws Exception {
        Channel own = Customs.make(false, "Harbour camera", LINK, null);
        File dir = Fakes.tempDir();
        save(dir, "session-1.txt", "10:00\tError  [Harbour camera · " + own.id + " · " + LINK + "]\n");
        for (int i = 2; i <= 7; i++) save(dir, "session-" + i + ".txt", "10:0" + i + "\tPlays  [Harbour camera]\n");
        Diagnostics.open(dir);
        String shown = shown();
        assertEquals("only the newest are kept", 5, dir.listFiles((d, n) -> n.startsWith("session-")).length);
        assertFalse(shown, shown.contains("Harbour"));
        assertTrue(shown, shown.contains("Plays  [Own channel"));
    }

    /** One a backup brought with an id of its own making, deleted since: no list has such ids, so it was an own one. */
    @Test
    public void streamsOfNoListAreTakenForOwnOnesInOldLogs() throws Exception {
        File dir = Fakes.tempDir();
        String station = "[Radio One · 960761d5-0601-11e8-ae97-52543be04c81 · https://radio.example/one.aac]", extra = "[Kanali 7 · freetv:al:Kanali 7 · https://k.example/7.m3u8]",
                loose = "[Loose · famelack:abc · https://l.example/1.m3u8]";
        save(dir, "session-1.txt", "10:00\tError  [Harbour camera · t · " + LINK + "]\n10:01\tPlays  [Harbour camera]\n10:02\tA  " + LISTED + "\n10:03\tB  "
                + station + "\n10:04\tC  " + extra + "\n10:05\tD  " + loose + "\n");
        Diagnostics.open(dir);
        String shown = shown();
        assertFalse(shown, shown.contains("Harbour") || shown.contains("private.example"));
        for (String listed : new String[]{LISTED, station, extra, loose}) assertTrue(listed + " in " + shown, shown.contains(listed));
    }

    /** One a backup brought with an id of its own making, deleted since: Recent, a group or the stats still play it by that id. */
    @Test
    public void anOwnChannelWithAnotherIdIsHiddenAfterItWasDeleted() throws Exception {
        Channel own = new Channel(false, "t", "Harbour camera"), listed = new Channel(false, "u:News One", "News One");
        own.sources.add(new Channel.Source(LINK, null, null, null, null, false));
        listed.sources.add(new Channel.Source("https://tv.example/one.m3u8", null, null, null, null, false));
        String code = "Own channel · Code: " + Customs.streamId(LINK).substring(Customs.PREFIX.length()).substring(0, 4);
        assertEquals(code, Diagnostics.named(own));
        assertTrue(Diagnostics.stream(own, 0, 0), Diagnostics.stream(own, 0, 0).startsWith(code));
        assertFalse(Diagnostics.stream(own, 0, 0).contains("private.example"));
        assertEquals("Channel: News One", Diagnostics.named(listed));
        assertTrue(Diagnostics.stream(listed, 0, 0), Diagnostics.stream(listed, 0, 0).contains("Stream ID: u:News One"));

        MemoryPrefs prefs = new MemoryPrefs();
        prefs.edit().putString("recents", new JSONArray().put(own.toJson()).put(listed.toJson()).toString()).apply();
        File dir = Fakes.tempDir();
        save(dir, "crash-5.txt", "Time: x\n\njava.lang.Error\n\nBefore the crash:\n10:02 Plays  [Harbour camera]\n10:03 Plays  [News One]\n");
        Diagnostics.open(dir);
        app(prefs);
        String shown = shown();
        assertFalse(shown, shown.contains("Harbour"));
        assertTrue(shown, shown.contains("Plays  [" + code + "]") && shown.contains("Plays  [News One]"));
    }

    /** The whole link goes, whatever is in it, and what is around it stays. */
    @Test
    public void aLinkIsTakenOutWithWhatFollowsABracketInIt() {
        String[][] cases = {
                {"Failed: https://a.example/live(hd)/x.m3u8?token=abc", "Failed: (address)"},
                {"(https://a.example/x)", "((address))"},
                {"[https://a.example/live(hd)?token=abc], again", "[(address)], again"},
                {"'https://a.example/it's?token=abc' failed", "'(address)' failed"},
                {"\"https://a.example/a]b?token=abc\": no", "\"(address)\": no"},
                {"at http://[2a02:1234::1]:80/a(b)?token=abc.", "at (address)."},
                {"see <https://a.example/x>, then", "see <(address)>, then"},
                {"https://a.example/a\"b<c>?token=abc failed", "(address) failed"},
                {"nothing (here) to see: a://", "nothing (here) to see: (address)"}};
        for (String[] c : cases) assertEquals(c[0], c[1], Diagnostics.redact(c[0]));
    }

    @Test
    public void aCrashReportHoldsNothingOfALink() throws Exception {
        Diagnostics.open(Fakes.tempDir());
        Diagnostics.saveCrash("main", new IllegalStateException("https://a.example/live(hd)/x.m3u8?token=abcdef"));
        File old = Fakes.tempDir();
        String now = shown();
        save(old, "crash-1.txt", "Time: x\n\njava.lang.Error: (address))/x.m3u8?token=abcdef\n\tat a.b(C.java:1)\nCaused by: ((address)), then (address)]\n");
        Diagnostics.open(old);
        String before = shown();
        for (String shown : new String[]{now, before}) assertFalse(shown, shown.contains("abcdef") || shown.contains("x.m3u8"));
        assertTrue(before, before.contains("java.lang.Error: (address)\n\tat a.b(C.java:1)\nCaused by: ((address)), then (address)]"));
    }

    /** The file is never over its limit, also right after the event that would have been one too many. */
    @Test
    public void aSessionNeverGoesOverItsLimit() throws Exception {
        for (String letter : new String[]{"x", "語"}) {
            File dir = Fakes.tempDir();
            Diagnostics.open(dir);
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < 3_800; i++) text.append(letter);
            for (int i = 0; i < 40; i++) {
                Diagnostics.log("Event " + i + " " + text);
                written();
                File file = dir.listFiles((d, n) -> n.startsWith("session-"))[0];
                assertTrue(letter + " after " + i + ": " + file.length(), file.length() <= Diagnostics.MAX_SESSION_BYTES);
            }
            String kept = new String(Files.readAllBytes(dir.listFiles((d, n) -> n.startsWith("session-"))[0].toPath()), StandardCharsets.UTF_8);
            assertTrue(kept.startsWith("WorldTV\t") && kept.contains("(older events removed)") && kept.contains("\tEvent 39 "));
            for (String line : kept.split("\n")) assertTrue(line.substring(0, 20), line.contains("\t"));
        }
    }

    /** Who deletes in Settings is told when it is done, and whether it was. */
    @Test
    public void whoDeletesIsToldWhetherItWorked() throws Exception {
        File dir = Fakes.tempDir();
        Diagnostics.open(dir);
        Diagnostics.log("Something");
        written();
        for (boolean works : new boolean[]{true, false}) {
            if (!works) { // a folder with something in it can't be deleted as a file
                assertTrue(new File(dir, "session-9.txt/in it").mkdirs());
            }
            CountDownLatch told = new CountDownLatch(1);
            boolean[] gone = {!works};
            Diagnostics.clearLater(true, all -> {
                gone[0] = all;
                told.countDown();
            });
            assertTrue(told.await(15, TimeUnit.SECONDS));
            assertEquals(works, gone[0]);
        }
    }

    /** What the website deletes is done when it is answered, and answered as it went; what is off or empty isn't run. */
    @Test
    public void theWebsiteGetsWhatADeletionCameTo() {
        SettingsModel settings = new SettingsModel();
        settings.section("", "History");
        boolean[] there = {true}, ran = {false};
        settings.action("logs", "Logs", () -> "", () -> "", () -> ran[0] = true).clears(() -> there[0], () -> ran[0] = true).works(() -> false);
        settings.action("stats", "Stats", () -> "", () -> "", () -> ran[0] = true);
        assertEquals(false, settings.work("logs").get());
        assertFalse("the TV's own way ran too", ran[0]);
        assertEquals(null, settings.work("stats"));
        there[0] = false;
        assertEquals(null, settings.work("logs"));
        assertFalse(settings.run("logs"));
    }
}
