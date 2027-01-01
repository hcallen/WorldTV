package app.worldtv;

import app.worldtv.Fakes.MemoryPrefs;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static app.worldtv.FakeSpanned.EXCLUSIVE;
import static app.worldtv.FakeSpanned.INCLUSIVE;
import static org.junit.Assert.*;

public class WorldTVAuditTest {

    // ---- 1. Version comparison & update URL allowlist ----

    @Test
    public void compareVersionsHandlesNormalAndHugeNumbers() {
        assertTrue(MainActivity.compareVersions("1.1.10", "1.1.9") > 0);
        assertEquals(0, MainActivity.compareVersions("1.1.13", "1.1.13"));
        assertTrue(MainActivity.compareVersions("20261210999999999999", "1.1.13") > 0);
        assertEquals(0, MainActivity.compareVersions(null, ""));
        // Calendar versions (YEAR.MONTH.N, from 2026.12.1): newer than the old ones, and by number, not by text.
        assertTrue(MainActivity.compareVersions("2026.12.1", "1.4.10") > 0);
        assertTrue(MainActivity.compareVersions("2026.12.10", "2026.12.9") > 0);
        assertTrue(MainActivity.compareVersions("2027.1.1", "2026.12.2") > 0);
    }

    @Test
    public void updateUrlAllowlistEnforcesHttpsAndGitHubHosts() {
        assertTrue(UpdateRelease.isAllowedUpdateUrl("https://github.com/hcallen/WorldTV/releases/download/v1.1.14/WorldTV.apk"));
        assertTrue(UpdateRelease.isAllowedUpdateUrl("https://objects.githubusercontent.com/abc/WorldTV.apk"));
        assertTrue(UpdateRelease.isAllowedUpdateUrl("https://release-assets.githubusercontent.com/abc/WorldTV.apk"));
        assertFalse(UpdateRelease.isAllowedUpdateUrl("http://github.com/hcallen/WorldTV/releases/download/v1.1.14/WorldTV.apk"));
        assertFalse(UpdateRelease.isAllowedUpdateUrl("https://github.com.evil.example/WorldTV.apk"));
        assertFalse(UpdateRelease.isAllowedUpdateUrl("file:///sdcard/WorldTV.apk"));
        assertFalse(UpdateRelease.isAllowedUpdateUrl(null));
    }

    // ---- 2. Http scheme & HTTPS enforcement ----

    @Test
    public void httpRejectsNonHttpSchemeAndCleartextWhenHttpsRequired() {
        try {
            Http.open("file:///etc/hosts");
            fail("Expected IOException for file:// scheme");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("Unsupported URL scheme"));
        }

        try {
            Http.openHttps("http://example.com/test.apk");
            fail("Expected IOException for http:// in openHttps");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("HTTPS required"));
        }
    }

    // ---- 3. Language code normalization (id / he) ----

    @Test
    public void isoLanguageMappingHandlesIndonesianAndHebrew() {
        assertEquals("id", TvRepository.toIso2Language("ind"));
        assertEquals("id", TvRepository.toIso2Language("in"));
        assertEquals("id", TvRepository.toIso2Language("id"));
        assertEquals("he", TvRepository.toIso2Language("heb"));
        assertEquals("he", TvRepository.toIso2Language("iw"));
        assertEquals("he", TvRepository.toIso2Language("he"));
        assertEquals("zh", TvRepository.toIso2Language("cmn"));
        assertEquals("fa", TvRepository.toIso2Language("fas"));

        assertEquals("id", RadioRepository.langNameToIso2("indonesian"));
        assertEquals("he", RadioRepository.langNameToIso2("hebrew"));
        assertEquals("fa", RadioRepository.langNameToIso2("farsi"));
    }

    // ---- 4. BackupServer: page-only requests, CSRF protection, header limits, export/import ----

    private static String sendRawHttp(int port, String rawRequest) throws IOException {
        return sendRawHttp(port, rawRequest, 3000);
    }

    /** @param waitMs how long to wait for each part of the reply */
    private static String sendRawHttp(int port, String rawRequest, int waitMs) throws IOException {
        try (Socket s = new Socket("127.0.0.1", port)) {
            s.setSoTimeout(waitMs);
            OutputStream out = s.getOutputStream();
            out.write(rawRequest.getBytes(StandardCharsets.UTF_8));
            out.flush();
            BufferedReader br = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
            }
            return sb.toString();
        }
    }

    @Test
    public void companionWebsiteWorksOnlyWhileOpenAndBlocksOtherSites() throws Exception {
        MemoryPrefs prefs = new MemoryPrefs();
        prefs.edit().putString("set_lang", "es").putString("favorites", "[]").commit();
        AtomicBoolean restored = new AtomicBoolean(false);
        BackupServer srv = new BackupServer(Fakes.website(prefs), new BackupRestore(prefs, new Stats(prefs)), null, () -> restored.set(true));
        int port = srv.start(0);
        String host = "Host: 127.0.0.1:" + port + "\r\n", page = host + "X-WorldTV-Page: 1\r\n";
        try {
            // 1. The page opens, also from the bare address
            assertTrue(sendRawHttp(port, "GET /worldtv HTTP/1.1\r\n" + host + "\r\n").startsWith("HTTP/1.1 200 OK"));
            assertTrue(sendRawHttp(port, "GET / HTTP/1.1\r\n" + host + "\r\n").contains("Location: /worldtv"));
            assertTrue(sendRawHttp(port, "GET /worldtv/status HTTP/1.1\r\n" + host + "\r\n").startsWith("HTTP/1.1 200 OK"));

            // 2. Without the page's header, or through a name that could be another site's -> 403
            assertTrue(sendRawHttp(port, "GET /worldtv/backup.json HTTP/1.1\r\n" + host + "\r\n").startsWith("HTTP/1.1 403"));
            assertTrue(sendRawHttp(port, "GET /worldtv/backup.json HTTP/1.1\r\nHost: evil.example:" + port
                    + "\r\nX-WorldTV-Page: 1\r\n\r\n").startsWith("HTTP/1.1 403"));

            // 3. From the page -> 200 with exported backup
            String r3 = sendRawHttp(port, "GET /worldtv/backup.json HTTP/1.1\r\n" + page + "\r\n");
            assertTrue(r3.startsWith("HTTP/1.1 200 OK"));
            assertTrue(r3.contains("\"set_lang\":\"es\""));

            String payload = "{\"app\":\"WorldTV\",\"version\":1,\"settings\":{\"set_lang\":\"fr\",\"evil_key\":\"x\"}}";
            byte[] payloadBytes = payload.getBytes(StandardCharsets.UTF_8);

            // 4. Cross-origin POST -> 403
            String r4 = sendRawHttp(port, "POST /worldtv/restore HTTP/1.1\r\nHost: 127.0.0.1:" + port
                    + "\r\nOrigin: https://evil.example\r\nContent-Type: application/json\r\nX-WorldTV-Page: 1"
                    + "\r\nContent-Length: " + payloadBytes.length + "\r\n\r\n" + payload);
            assertTrue(r4.startsWith("HTTP/1.1 403 Forbidden"));
            assertFalse(restored.get());

            // 5. Simple-CORS text/plain POST -> 415
            String r5 = sendRawHttp(port, "POST /worldtv/restore HTTP/1.1\r\nHost: 127.0.0.1:" + port
                    + "\r\nContent-Type: text/plain\r\nX-WorldTV-Page: 1"
                    + "\r\nContent-Length: " + payloadBytes.length + "\r\n\r\n" + payload);
            assertTrue(r5.startsWith("HTTP/1.1 415 Unsupported Media Type"));
            assertFalse(restored.get());

            // 6. Valid same-origin POST -> 200 and updates only set_* keys
            String r6 = sendRawHttp(port, "POST /worldtv/restore HTTP/1.1\r\nHost: 127.0.0.1:" + port
                    + "\r\nOrigin: http://127.0.0.1:" + port + "\r\nContent-Type: application/json\r\nX-WorldTV-Page: 1"
                    + "\r\nContent-Length: " + payloadBytes.length + "\r\n\r\n" + payload);
            assertTrue(r6.startsWith("HTTP/1.1 200 OK"));
            assertTrue(restored.get());
            assertEquals("fr", prefs.getString("set_lang", ""));
            assertNull(prefs.getString("evil_key", null));

            // 7. Too many headers -> 431
            StringBuilder spam = new StringBuilder("GET / HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\n");
            for (int i = 0; i < 70; i++) spam.append("X-H").append(i).append(": val\r\n");
            spam.append("\r\n");
            String r7 = sendRawHttp(port, spam.toString());
            assertTrue(r7.startsWith("HTTP/1.1 431"));
        } finally {
            srv.stop();
        }
        // 8. Closed: nothing listens there any more. (The JDK lets go of the port once the thread waiting in
        // accept() has woken up, which can take a moment on a busy machine.)
        String late = null;
        for (int i = 0; i < 50; i++) {
            try {
                late = sendRawHttp(port, "GET /worldtv HTTP/1.1\r\n" + host + "\r\n");
                Thread.sleep(100);
            } catch (java.net.ConnectException refused) {
                late = null;
                break;
            }
        }
        assertNull("the website still answered 5 s after it was stopped", late);
    }

    @Test
    public void downloadsAreNamedByTheDateWhereTheBrowserIs() {
        // toISOString() is the date in UTC: tomorrow's, on an evening in the Americas.
        assertFalse(CompanionPage.html().contains("toISOString"));
        assertTrue(CompanionPage.html().contains("'worldtv-backup-'+day()+'.json'"));
    }

    @Test
    public void diagnosticsNameChannelsButHideAddresses() throws Exception {
        assertEquals("Failed: (address) and Unable to resolve host \"(server)\" via (ip)",
                Diagnostics.redact("Failed: https://user:key@cdn.example/live?token=abc and Unable to resolve host \"cdn.example\" via 10.0.0.7:443"));
        assertEquals("java.net.ConnectException: Failed to connect to (server)",
                Diagnostics.redact("java.net.ConnectException: Failed to connect to cdn.example/203.0.113.9:8080"));

        File dir = Fakes.tempDir();
        Diagnostics.open(dir);
        Diagnostics.log("Loading https://cdn.example/secret.m3u8", "Example Channel");
        for (int i = 0; i < 12; i++) Diagnostics.saveCrash("main", new IllegalStateException("http://cdn.example/key" + i));
        assertEquals(5, Diagnostics.crashes().length); // 12 saved, the newest 5 kept
        Fakes.waitUntil(() -> sessionFiles(dir).length > 0, 15_000);

        MemoryPrefs prefs = new MemoryPrefs();
        StubSite site = new StubSite(new BackupServer.Revisions(1));
        BackupServer srv = new BackupServer(Fakes.website(prefs), new BackupRestore(prefs, new Stats(prefs)), null, null);
        srv.site = site;
        int port = srv.start(0);
        try {
            String page = " HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\nX-WorldTV-Page: 1\r\n";
            String plain = sendRawHttp(port, "GET /worldtv/diagnostics.txt" + page + "\r\n");
            assertTrue(plain.startsWith("HTTP/1.1 200"));
            assertTrue(plain.contains("Loading (address)"));
            assertTrue(plain.contains("IllegalStateException: (address)"));
            assertFalse(plain.contains("cdn.example"));
            assertTrue(plain.contains("[Example Channel]"));
            String named = sendRawHttp(port, "GET /worldtv/diagnostics.json" + page + "\r\n");
            assertTrue(named.contains("Example Channel"));
            assertFalse(named.contains("cdn.example"));

            assertTrue(sendRawHttp(port, "POST /worldtv/diagnostics/clear/crashes" + page
                    + "Origin: https://evil.example\r\n\r\n").startsWith("HTTP/1.1 403"));
            assertTrue(sendRawHttp(port, "POST /worldtv/diagnostics/clear/sessions" + page
                    + "Origin: https://evil.example\r\n\r\n").startsWith("HTTP/1.1 403"));
            assertTrue(Diagnostics.crashes().length > 0 && sessionFiles(dir).length > 0);
            long shown = site.revisions().settings();
            assertTrue(sendRawHttp(port, "POST /worldtv/diagnostics/clear/crashes" + page + "\r\n").startsWith("HTTP/1.1 200"));
            assertTrue("the settings still say how many there were", site.revisions().settings() > shown);
            assertEquals(0, Diagnostics.crashes().length);
            assertEquals(0, Diagnostics.count(false));
            assertEquals(sessionFiles(dir).length, Diagnostics.count(true));
            assertTrue("each kind by itself", sessionFiles(dir).length > 0);
            assertTrue(sendRawHttp(port, "POST /worldtv/diagnostics/clear/sessions" + page + "\r\n").startsWith("HTTP/1.1 200"));
            assertEquals(0, sessionFiles(dir).length);
        } finally {
            srv.stop();
        }
    }

    /**
     * A line about a stream names it by its id and its address, after the channel's name (owner, 2026-12-26: "include
     * the stream id and stream url"; until then addresses were never written): the id as iptv-org writes it, with the
     * feed when the stream has one. An own channel or station has neither name nor address, but a code (owner, 2026-12-29). Each has
     * what it is in front, with the status a server refused it with (owner, 2026-12-28). What an error says of an
     * address is still taken out.
     */
    @Test
    public void diagnosticsNameAStreamByItsIdAndAddress() throws Exception {
        Channel listed = new Channel(false, "NewsOne.uk", "News One");
        listed.sources.add(new Channel.Source("https://tv.example/one/sd.m3u8", null, null, "480p", null, false));
        listed.sources.add(new Channel.Source("https://tv.example/one/hd.m3u8?x=1", null, null, "1080p", null, false, "HD"));
        assertEquals("Channel: News One · Stream ID: NewsOne.uk · Stream URL: https://tv.example/one/sd.m3u8", Diagnostics.stream(listed, 0, 0));
        assertEquals("Channel: News One · Stream ID: NewsOne.uk@HD · Stream URL: https://tv.example/one/hd.m3u8?x=1", Diagnostics.stream(listed, 1, 0));
        assertEquals("Station: Radio One", Diagnostics.named(new Channel(true, "960761d5-0601-11e8-ae97-52543be04c81", "Radio One")));
        assertEquals("no such stream: the name alone", "Channel: News One", Diagnostics.stream(listed, 2, 404));
        String link = "http://www.private.example:8080/key/live.m3u8";
        Channel own = Customs.make(false, "Harbour camera", link, null);

        File dir = Fakes.tempDir();
        Diagnostics.open(dir);
        Diagnostics.log("TV: loading stream 2 of 2", Diagnostics.stream(listed, 1, 0));
        Diagnostics.log("Error loading https://cdn.example/segment.ts?key=abc", Diagnostics.stream(own, 0, 403));
        assertTrue(Fakes.waitUntil(() -> sessionFiles(dir).length > 0 && Diagnostics.report().contains("Own channel"), 15_000));
        String report = Diagnostics.report();
        assertTrue(report, report.contains("TV: loading stream 2 of 2  [Channel: News One · Stream ID: NewsOne.uk@HD · Stream URL: https://tv.example/one/hd.m3u8?x=1]"));
        assertTrue(report, report.contains("Error loading (address)  [Own channel · Code: " + own.id.substring(7, 11) + " · Address hidden · Status code: 403]"));
        for (String secret : new String[]{"Harbour camera", "private.example", link, own.id}) assertFalse(secret, report.contains(secret));
        assertEquals("Own channel · Code: " + own.id.substring(7, 11), Diagnostics.named(own));
        assertTrue(Diagnostics.named(Customs.make(true, "My radio", link, null)).startsWith("Own station · Code: "));
        assertFalse("an address an error named was written", report.contains("cdn.example"));
    }

    /** What was saved while own channels were still named (until 2026.12.14) is hidden as well, and what was hidden stays so. */
    @Test
    public void ownChannelsSavedBeforeAreHiddenToo() throws Exception {
        Channel own = Customs.make(false, "Harbour camera", "http://www.private.example:8080/key/live.m3u8", null);
        String code = own.id.substring(7, 11), url = own.sources.get(0).url;
        File dir = Fakes.tempDir();
        String listed = "10:00\tTV: loading stream 1 of 1  [Channel: News One · Stream ID: NewsOne.uk · Stream URL: https://tv.example/one.m3u8]\n";
        java.nio.file.Files.write(new File(dir, "session-1.txt").toPath(), (listed
                + "10:01\tTV: loading stream 1 of 1  [Channel: Harbour camera · Stream ID: " + own.id + " · Stream URL: " + url + "]\n"
                + "10:02\tPlays after 900 ms  [Channel: Harbour camera]\n"
                + "10:03\tError  [Channel: Harbour camera · Stream ID: " + own.id + " · Stream URL: " + url + " · Status code: 403]\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.nio.file.Files.write(new File(dir, "crash-2.txt").toPath(), "Time: x\n\njava.lang.Error\n\nBefore the crash:\n10:02 Plays after 900 ms  [Channel: Harbour camera]\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertTrue(new File(dir, "session-1.txt").setLastModified(1_700_000_000_000L));
        Diagnostics.open(dir);
        java.lang.reflect.Method hide = Diagnostics.class.getDeclaredMethod("hideOwn"); // as the app's start does
        hide.setAccessible(true);
        hide.invoke(null);
        String saved = new String(java.nio.file.Files.readAllBytes(new File(dir, "session-1.txt").toPath()), java.nio.charset.StandardCharsets.UTF_8);
        assertEquals(listed + "10:01\tTV: loading stream 1 of 1  [Own channel · Code: " + code + " · Address hidden]\n"
                + "10:02\tPlays after 900 ms  [Own channel · Code: " + code + "]\n"
                + "10:03\tError  [Own channel · Code: " + code + " · Address hidden · Status code: 403]\n", saved);
        assertEquals("when the session ended", 1_700_000_000_000L, new File(dir, "session-1.txt").lastModified());
        String crash = new String(java.nio.file.Files.readAllBytes(new File(dir, "crash-2.txt").toPath()), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(crash, crash.contains("  [Own channel · Code: " + code + "]") && !crash.contains("Harbour"));

        // One that can't be read (here a folder): the next start tries again, also a name with a line separator of Unicode's.
        File marker = new File(dir, "cleaned"), unreadable = new File(dir, "session-3.txt"), odd = new File(dir, "session-4.txt");
        assertTrue(marker.delete() && unreadable.mkdir());
        java.nio.file.Files.write(odd.toPath(), ("10:04\tError  [Channel: Harbour\u2028two · Stream ID: " + own.id + " · Stream URL: " + url + "]\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        hide.invoke(null);
        assertFalse("counted as done", marker.exists());
        assertTrue(unreadable.delete());
        hide.invoke(null);
        assertTrue(marker.exists());
        assertEquals("10:04\tError  [Own channel · Code: " + code + " · Address hidden]\n",
                new String(java.nio.file.Files.readAllBytes(odd.toPath()), java.nio.charset.StandardCharsets.UTF_8));
    }

    /** While an old log couldn't be gone through, none of an older version's is shown: another may name an own channel. */
    @Test
    public void oldLogsAreNotShownUntilOwnChannelsAreHiddenInThem() throws Exception {
        Channel own = Customs.make(false, "Harbour camera", "http://www.private.example:8080/key/live.m3u8", null);
        String url = own.sources.get(0).url;
        File dir = Fakes.tempDir(), unreadable = new File(dir, "session-2.txt");
        java.nio.file.Files.write(new File(dir, "session-1.txt").toPath(), ("10:00\tTV: loading stream 1 of 1  [Channel: News One · Stream ID: NewsOne.uk · Stream URL: https://tv.example/one.m3u8]\n"
                + "10:01\tError  [Harbour camera · " + own.id + " · " + url + "]\n10:02\tPlays  [Only named there]\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.nio.file.Files.write(new File(dir, "crash-3.txt").toPath(), "Time: x\n\njava.lang.Error\n\nBefore the crash:\n10:02 Plays  [Channel: Harbour camera]\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertTrue(unreadable.mkdir());
        Diagnostics.open(dir);
        Diagnostics.log("Of this version");
        assertTrue(Fakes.waitUntil(() -> Diagnostics.report().contains("Of this version"), 15_000)); // asked before and during
        for (String shown : new String[]{Diagnostics.report(), Diagnostics.summary().toString().replace("\\/", "/")}) {
            for (String secret : new String[]{"Harbour", "private.example", own.id, "Only named there"}) assertFalse(secret + " in " + shown, shown.contains(secret));
            assertTrue(shown, shown.contains("Of this version"));
        }
        String cleaned = new String(java.nio.file.Files.readAllBytes(new File(dir, "session-1.txt").toPath()), java.nio.charset.StandardCharsets.UTF_8);
        assertFalse("one that can't be read held back the others", cleaned.contains("private.example"));
        assertTrue(unreadable.delete());
        String code = "Own channel · Code: " + own.id.substring(7, 11);
        for (String shown : new String[]{Diagnostics.report(), Diagnostics.summary().toString().replace("\\/", "/")}) {
            assertFalse(shown, shown.contains("Harbour") || shown.contains("private.example"));
            assertTrue(shown, shown.contains("Error  [" + code + " · Address hidden]"));
            assertTrue("the crash report", shown.contains("Plays  [" + code + "]"));
            assertTrue("a listed channel's address", shown.contains("Stream URL: https://tv.example/one.m3u8"));
        }
    }

    /** Hiding own channels goes over each line once, whatever number of names there are: it holds up whoever deletes the logs. */
    @Test(timeout = 20_000)
    public void manyOwnChannelsAreHiddenInOneGo() throws Exception {
        File dir = Fakes.tempDir();
        StringBuilder named = new StringBuilder(), alone = new StringBuilder();
        String hash = Util.sha256Hex("x");
        for (int i = 0; i < 3_000; i++) named.append("10:00\tE  [Name ").append(i).append(" · custom:").append(hash).append(" · http://a.example/").append(i).append("]\n");
        for (int i = 0; i < 6_000; i++) alone.append("10:01\tPlays  [Somebody ").append(i).append("]\n");
        alone.append("10:02\tPlays  [Name 2999]\n");
        java.nio.file.Files.write(new File(dir, "session-1.txt").toPath(), named.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        for (int i = 2; i <= 30; i++) java.nio.file.Files.write(new File(dir, "session-" + i + ".txt").toPath(), alone.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Diagnostics.open(dir);
        java.lang.reflect.Method hide = Diagnostics.class.getDeclaredMethod("hideOwn");
        hide.setAccessible(true);
        long start = System.nanoTime();
        hide.invoke(null);
        long ms = (System.nanoTime() - start) / 1_000_000;
        String last = new String(java.nio.file.Files.readAllBytes(new File(dir, "session-30.txt").toPath()), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(last.endsWith("Plays  [Own channel · Code: " + hash.substring(0, 4) + "]\n"));
        assertTrue(last.contains("[Somebody 5999]"));
        assertTrue("took " + ms + " ms", ms < 3_000); // each name over each file took over ten times that
    }

    /** A backup can hold an own channel with any id: it gets its link's, in its copies too, so that the log knows it as own. */
    @Test
    public void ownChannelsOfABackupAreKnownAsOwnWhateverTheirId() throws Exception {
        String link = "https://www.private.example/key/live.aac";
        Channel odd = new Channel(true, "t", "Harbour radio"), listed = new Channel(true, "t", "Listed"), good = Customs.make(false, "Fine", "https://b.example/1.m3u8", null);
        odd.sources.add(new Channel.Source(link, null, null, null, null, false));
        listed.sources.add(new Channel.Source("https://listed.example/a.aac", null, null, null, null, false));
        JSONObject backup = new JSONObject().put("app", "WorldTV")
                .put("custom", new JSONArray().put(odd.toJson()).put(good.toJson()))
                .put("recents", new JSONArray().put(odd.toJsonWithStream()).put(listed.toJsonWithStream()))
                .put("groups", new JSONArray().put(new JSONObject().put("name", "G").put("radio", true).put("channels", new JSONArray().put(odd.toJson()))));
        MemoryPrefs played = new MemoryPrefs();
        Stats stats = new Stats(played);
        stats.add(odd, null, null, 60_000);
        stats.add(new Channel(true, "u", "Another"), null, null, 30_000);
        stats.save();
        backup.put("stats", new JSONObject(played.getString("stats", "")));
        MemoryPrefs prefs = new MemoryPrefs();
        new BackupRestore(prefs, new Stats(prefs)).apply(backup.toString());
        ownWhateverTheirId(prefs, link, good);

        MemoryPrefs stored = new MemoryPrefs(); // as an older version restored it
        for (String key : new String[]{"custom", "recents", "groups"}) stored.edit().putString(key, backup.getJSONArray(key).toString()).apply();
        stored.edit().putString("stats", backup.getJSONObject("stats").toString()).putString("last", odd.toJsonWithStream().toString()).apply();
        Customs.fixStored(stored, stored);
        ownWhateverTheirId(stored, link, good);
        assertEquals(Customs.streamId(link), new JSONObject(stored.getString("last", "")).getString("id"));

        // The same link added in the app as well: its times are one channel's, together.
        MemoryPrefs twice = new MemoryPrefs();
        Stats both = new Stats(twice);
        both.add(odd, null, null, 60_000);
        both.add(Customs.make(true, "Harbour radio", link, null), null, null, 90_000);
        both.save();
        twice.edit().putString("custom", new JSONArray().put(odd.toJson()).toString()).apply();
        Customs.fixStored(twice, twice);
        Stats.Entry one = new Stats(twice).entries.get("radio:" + Customs.streamId(link));
        assertEquals(150_000, one.ms);
        assertEquals("this year's", 150_000L, one.years.values().iterator().next().longValue());
    }

    private static void ownWhateverTheirId(MemoryPrefs prefs, String link, Channel good) throws Exception {
        Channel own = new Customs(prefs).list(true).get(0);
        assertEquals(Customs.streamId(link), own.id);
        assertEquals(good.id, new Customs(prefs).list(false).get(0).id);
        JSONArray recents = new JSONArray(prefs.getString("recents", ""));
        Channel copy = Channel.fromJsonWithStream(new JSONArray(prefs.getString("groups", "")).getJSONObject(0).getJSONArray("channels").getJSONObject(0));
        for (Channel c : new Channel[]{own, copy, Channel.fromJsonWithStream(recents.getJSONObject(0))}) {
            assertEquals("Own station · Code: " + Customs.streamId(link).substring(7, 11) + " · Address hidden", Diagnostics.stream(c, 0, 0));
        }
        Map<String, Stats.Entry> stats = new Stats(prefs).entries; // the globe plays a channel from there
        Stats.Entry times = stats.get(own.key());
        assertEquals("its times", 60_000, times.ms);
        assertEquals(own.id, Channel.fromJson(new JSONObject(times.json)).id);
        assertEquals("a listed station's", 30_000, stats.get("radio:u").ms);
        assertEquals("a listed station with the same id", "t", recents.getJSONObject(1).getString("id"));
    }

    /** Holds up the log's thread until the test says so. */
    private static java.util.concurrent.CountDownLatch holdTheLog() throws Exception {
        java.lang.reflect.Field f = Diagnostics.class.getDeclaredField("writer");
        f.setAccessible(true);
        java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1), held = new java.util.concurrent.CountDownLatch(1);
        ((java.util.concurrent.ExecutorService) f.get(null)).execute(() -> {
            held.countDown();
            try {
                go.await(30, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
        });
        assertTrue(held.await(15, java.util.concurrent.TimeUnit.SECONDS));
        return go;
    }

    /** Until all that was asked of the log's thread is done. */
    private static void logDone() throws Exception {
        java.util.concurrent.CountDownLatch go = holdTheLog();
        go.countDown();
    }

    /** What was logged before a deletion never comes after it, also when it was still waiting to be written. */
    @Test
    public void deletedLogsStayDeletedWhenTheWritingIsBehind() throws Exception {
        MemoryPrefs prefs = new MemoryPrefs();
        try {
            Diagnostics.open(Fakes.tempDir());
            Diagnostics.log("Written before");
            logDone();
            java.util.concurrent.CountDownLatch go = holdTheLog();
            Diagnostics.log("Waiting before");
            assertTrue(Diagnostics.clear(true));
            Diagnostics.log("Logged after");
            go.countDown();
            logDone();
            String report = Diagnostics.report();
            assertFalse(report, report.contains("Written before") || report.contains("Waiting before"));
            assertTrue(report, report.contains("Logged after"));

            for (boolean read : new boolean[]{false, true}) { // the website may ask before the files were gone through
                Diagnostics.open(Fakes.tempDir());
                Diagnostics.log("Written before");
                Diagnostics.saveCrash("main", new IllegalStateException("crashed before"));
                logDone();
                go = holdTheLog();
                Diagnostics.log("Waiting before");
                for (String n : new String[]{"0", "5"}) { // Off, and on again at once
                    prefs.edit().putString("set_keepSessions", n).putString("set_keepCrashes", n).apply();
                    Diagnostics.keep(prefs);
                }
                Diagnostics.log("Logged after");
                if (read) assertFalse(Diagnostics.report().contains("before"));
                go.countDown();
                logDone();
                report = Diagnostics.report();
                assertFalse(report, report.contains("Written before") || report.contains("Waiting before") || report.contains("crashed before"));
                assertTrue(report, report.contains("Logged after"));
            }

            // Each kind by itself.
            Diagnostics.saveCrash("main", new IllegalStateException("crash to keep"));
            for (String n : new String[]{"0", "5"}) {
                prefs.edit().putString("set_keepSessions", n).apply();
                Diagnostics.keep(prefs);
            }
            logDone();
            assertEquals(1, Diagnostics.crashes().length);
        } finally {
            Diagnostics.keep(new MemoryPrefs());
        }
    }

    /** Off and later on again: what is logged from then on stays, up to the new number. */
    @Test
    public void logsStayAfterBeingTurnedOnAgain() throws Exception {
        MemoryPrefs prefs = new MemoryPrefs();
        File dir = Fakes.tempDir();
        try {
            Diagnostics.open(dir);
            for (String n : new String[]{"0", "10"}) {
                prefs.edit().putString("set_keepSessions", n).putString("set_keepCrashes", n).apply();
                Diagnostics.keep(prefs);
                logDone(); // each gone through by itself
            }
            for (int i = 1; i <= 8; i++) {
                Diagnostics.open(dir);
                Diagnostics.log("Session " + i);
                logDone();
                Diagnostics.saveCrash("main", new IllegalStateException("crash " + i));
            }
            assertTrue(Diagnostics.report(), Diagnostics.report().contains("Session 1\n"));
            assertEquals(8, sessionFiles(dir).length);
            assertEquals(8, Diagnostics.crashes().length);
        } finally {
            Diagnostics.keep(new MemoryPrefs());
        }
    }

    /** The number is told again whenever the screen is made: that alone never makes later logs go. */
    @Test
    public void theSameNumberToldAgainCostsNoLogsLater() throws Exception {
        for (String first : new String[]{"0", "5"}) {
            MemoryPrefs prefs = new MemoryPrefs();
            File dir = Fakes.tempDir();
            try {
                Diagnostics.open(dir);
                for (String n : new String[]{first, first, "10"}) {
                    prefs.edit().putString("set_keepSessions", n).putString("set_keepCrashes", n).apply();
                    Diagnostics.keep(prefs);
                    logDone();
                }
                for (int i = 1; i <= 8; i++) {
                    Diagnostics.open(dir);
                    Diagnostics.log("Session " + i);
                    logDone();
                }
                assertTrue(Diagnostics.report().contains("Session 1\n"));
                assertEquals("from " + first, 8, sessionFiles(dir).length);
            } finally {
                Diagnostics.keep(new MemoryPrefs());
                logDone();
            }
        }
    }

    /** The old logs may be gone through before the stored own channels were given their ids. */
    @Test
    public void anOwnChannelWithAnotherIdIsHiddenInOldLogs() throws Exception {
        String url = "https://www.private.example/key/live.aac";
        Channel odd = new Channel(true, "t", "Harbour radio");
        odd.sources.add(new Channel.Source(url, null, null, null, null, false));
        MemoryPrefs prefs = new MemoryPrefs();
        prefs.edit().putString("custom", new JSONArray().put(odd.toJson()).toString()).apply();
        File dir = Fakes.tempDir();
        java.nio.file.Files.write(new File(dir, "session-1.txt").toPath(), ("10:01\tError  [Harbour radio · t · " + url + "]\n10:02\tPlays  [Harbour radio]\n"
                + "10:03\tPlays  [Listed · 960761d5-0601-11e8-ae97-52543be04c81 · https://listed.example/a.aac]\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.lang.reflect.Field app = Diagnostics.class.getDeclaredField("app");
        app.setAccessible(true);
        Diagnostics.open(dir);
        app.set(null, new android.content.ContextWrapper(null) {
            @Override
            public android.content.SharedPreferences getSharedPreferences(String name, int mode) {
                return prefs;
            }
        });
        try {
            java.lang.reflect.Method hide = Diagnostics.class.getDeclaredMethod("hideOwn");
            hide.setAccessible(true);
            hide.invoke(null);
        } finally {
            app.set(null, null);
        }
        String report = Diagnostics.report(), code = "Own station · Code: " + Customs.streamId(url).substring(7, 11);
        assertFalse(report, report.contains("Harbour") || report.contains("private.example"));
        assertTrue(report, report.contains("Error  [" + code + " · Address hidden]") && report.contains("Plays  [" + code + "]"));
        assertTrue("a listed one", report.contains("[Listed · 960761d5-0601-11e8-ae97-52543be04c81 · https://listed.example/a.aac]"));
    }

    /** Settings and the website are told when there are more or fewer logs, and only then. */
    @Test
    public void whoShowsTheNumberOfLogsIsToldWhenItChanges() throws Exception {
        java.util.concurrent.atomic.AtomicInteger told = new java.util.concurrent.atomic.AtomicInteger();
        Runnable tell = told::incrementAndGet;
        Diagnostics.open(Fakes.tempDir());
        logDone();
        Diagnostics.onCount(tell);
        try {
            Diagnostics.log("One");
            Diagnostics.log("Two");
            logDone();
            assertEquals(1, Diagnostics.count(true));
            assertEquals("once for a new log, not for each line", 1, told.get());
            assertTrue(Diagnostics.clear(true));
            assertEquals(0, Diagnostics.count(true));
            assertEquals(2, told.get());
            Diagnostics.log("Three");
            logDone();
            assertEquals(1, Diagnostics.count(true));
            assertEquals(3, told.get());
        } finally {
            Diagnostics.offCount(tell);
        }
        assertTrue(Diagnostics.clear(true));
        assertEquals("no longer told", 3, told.get());
    }

    @Test
    public void diagnosticsHideTheNamesInAServersCertificate() {
        // What Android logs when a stream's server shows a certificate for other names.
        String logged = "javax.net.ssl.SSLPeerUnverifiedException: Hostname cdn.example.com not verified:\n"
                + "    certificate: sha256/AbCdEf0123456789=\n"
                + "    DN: CN=cdn.example.com,O=Example Streams,L=Springfield,C=US\n"
                + "    subjectAltNames: [cdn.example.com, live.example.com]\n"
                + "\tat okhttp3.internal.connection.RealConnection.connectTls(RealConnection.java:1)";
        assertEquals("javax.net.ssl.SSLPeerUnverifiedException: Hostname (server) not verified:\n"
                + "    certificate: sha256/AbCdEf0123456789=\n"
                + "    DN: (server)\n"
                + "    subjectAltNames: (server)\n"
                + "\tat okhttp3.internal.connection.RealConnection.connectTls(RealConnection.java:1)", Diagnostics.redact(logged));
    }

    /** Android names both ends of a connection that failed, the TV's own address too: often IPv6, the same all over the world. */
    @Test
    public void diagnosticsHideIpv6AddressesButNotTimes() {
        assertEquals("failed to connect to (server) (port 443) from /(ip) (port 41234) after 15000ms",
                Diagnostics.redact("failed to connect to example.org/2a02:1234:abcd::1 (port 443) from "
                        + "/2a02:1234:abcd:0:1111:2222:3333:4444 (port 41234) after 15000ms"));
        String[] addresses = {"2a02:1234:abcd::1", "::1", "fe80::1a2b:3c4d%wlan0", "2A02:1234::", "::ffff:10.0.0.7",
                "2a02:1234:abcd::1:41234", "2a02:1234:abcd:0:1111:2222:3333:4444:443", "64:ff9b:0:0:0:0:192.0.2.33"};
        for (String a : addresses) {
            assertEquals(a, "from /(ip), then", Diagnostics.redact("from /" + a + ", then"));
            assertEquals(a, "/(ip): connect failed", Diagnostics.redact("/" + a + ": connect failed"));
        }
        assertEquals("via [(ip)]:443", Diagnostics.redact("via [2a02:1234:abcd::1]:443"));
        // A stream's address with such a server is hidden whole: what follows the bracket is the private part.
        assertEquals("Error loading (address) again", Diagnostics.redact("Error loading https://[2a02:1234:abcd::1]:443/private/list.m3u8?token=abc again"));
        assertEquals("[(address)]", Diagnostics.redact("[https://tv.example/list.m3u8]"));
        for (String kept : new String[]{"2026-12-26 08:15:02\tPlays  [Example Channel]", "from 12:34:56 to 12:35", "12:34:56:789",
                "hardware 02:00:5e:10:00:ff", "sha1 AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF:01",
                "at android::Parcel::read1", "position 1:02:03: stalled"}) {
            assertEquals(kept, Diagnostics.redact(kept));
        }
    }

    @Test
    public void loggingNeverWaitsForTheFiles() throws Exception {
        // The session's file is made a pipe nobody reads yet, so writing to it waits, as a slow disk would.
        File dir = Fakes.tempDir();
        Diagnostics.open(dir);
        Diagnostics.log("Opened");
        assertTrue("the session's file was never written", Fakes.waitUntil(() -> sessionFiles(dir).length > 0, 5_000));
        File pipe = sessionFiles(dir)[0];
        // Something else logged in between writes the file again: then it is made a pipe again.
        boolean made = false;
        for (int i = 0; i < 10 && !made; i++) {
            made = pipe.delete() && new ProcessBuilder("mkfifo", pipe.getPath()).start().waitFor() == 0;
        }
        assertTrue("no pipe could be made", made);
        AtomicBoolean done = new AtomicBoolean();
        Thread reader = new Thread(() -> { // from the end of the test on, until the log has moved on
            while (!done.get()) {
                try (java.io.FileInputStream in = new java.io.FileInputStream(pipe)) {
                    while (in.read() != -1) {
                        // what was written: not needed
                    }
                } catch (IOException e) {
                    return;
                }
            }
        });
        File after = Fakes.tempDir();
        boolean movedOn;
        try {
            Diagnostics.log("First event");
            assertTrue("the log never started writing to the pipe",
                    Fakes.waitUntil(() -> running("wtv-log", java.io.FileOutputStream.class, "<init>"), 5_000));
            Thread screen = new Thread(() -> {
                Diagnostics.offScreen();
                Diagnostics.onScreen();
                Diagnostics.log("Second event");
            });
            screen.start();
            screen.join(2_000);
            assertFalse("logging waited for the file to be written", screen.isAlive());
        } finally {
            reader.start(); // the log goes on
            Diagnostics.open(after);
            Diagnostics.log("Moved on");
            // The log writes in order: once this is in the new folder, nothing more is written to the pipe.
            movedOn = Fakes.waitUntil(() -> sessionFiles(after).length > 0, 10_000);
            done.set(true);
            // Opening a pipe both ways doesn't wait (on Linux), and wakes a reader waiting for something to read.
            for (int i = 0; i < 50 && reader.isAlive(); i++) {
                new java.io.RandomAccessFile(pipe, "rw").close();
                reader.join(100);
            }
            pipe.delete();
        }
        assertTrue("the log never got past the pipe", movedOn);
        assertFalse("the pipe's reader never ended", reader.isAlive());
    }

    /** Whether a thread (any, for null) is in a method of a class. */
    private static boolean running(String thread, Class<?> type, String method) {
        return threadsIn(thread, type, method) > 0;
    }

    /** How many threads with this name (any, for null) are in a method of a class. */
    private static int threadsIn(String thread, Class<?> type, String method) {
        int n = 0;
        for (Map.Entry<Thread, StackTraceElement[]> t : Thread.getAllStackTraces().entrySet()) {
            if (thread != null && !t.getKey().getName().equals(thread)) continue;
            for (StackTraceElement e : t.getValue()) {
                if (e.getClassName().equals(type.getName()) && e.getMethodName().equals(method)) {
                    n++;
                    break;
                }
            }
        }
        return n;
    }

    private static File[] sessionFiles(File dir) {
        File[] f = dir.listFiles((d, n) -> n.startsWith("session-"));
        return f == null ? new File[0] : f;
    }

    @Test
    public void diagnosticsAreGroupedBySessionAndStaySmall() throws Exception {
        File dir = Fakes.tempDir();
        for (int i = 0; i < 25; i++) {
            Diagnostics.open(dir); // a new session, as when WorldTV starts
            Diagnostics.log("Session number " + i);
        }
        Diagnostics.saveCrash("main", new IllegalStateException("last one"));
        String last = "Session number 24";
        JSONObject d = newestSessionHolds(last);
        assertEquals(5, d.getJSONArray("sessions").length()); // 25 started, the newest 5 kept (owner, 2026-12-29)
        JSONObject newest = d.getJSONArray("sessions").getJSONObject(0);
        assertTrue(newest.getString("events").contains(last));
        assertEquals(1, newest.getInt("crashes"));
        assertEquals(0, d.getJSONArray("sessions").getJSONObject(1).getInt("crashes"));

        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 40; i++) text.append("a long event ");
        for (int i = 0; i < 400; i++) Diagnostics.log(i + " " + text);
        assertTrue(newestSessionHolds("399 a long").getJSONArray("sessions").getJSONObject(0).getString("events").contains("399 a long"));
        File[] kept = sessionFiles(dir);
        assertEquals(5, kept.length);
        // 400 events of ~520 bytes are ~208 KB written; a session file stays near 64 KB.
        for (File f : kept) assertTrue(f.getName() + " is " + f.length(), f.length() < 65536 + 2048);
    }

    /** However many are kept and whatever is logged, the files stay small (owner, 2026-12-29: "so the session logs don't grow forever"). */
    @Test
    public void theLogsNeverGrowPastTheirLimits() throws Exception {
        MemoryPrefs prefs = new MemoryPrefs();
        File dir = Fakes.tempDir();
        try {
            prefs.edit().putString("set_keepSessions", "30").putString("set_keepCrashes", "30").apply();
            Diagnostics.keep(prefs);
            char[] much = new char[3_000_000];
            java.util.Arrays.fill(much, 'x');
            Diagnostics.open(dir);
            Diagnostics.log(new String(much), new String(much));
            Diagnostics.log("After it");
            newestSessionHolds("After it");
            Diagnostics.open(dir);
            StringBuilder wide = new StringBuilder();
            for (int i = 0; i < 5_000; i++) wide.append("\uD83D\uDE00"); // two chars each
            Diagnostics.log(wide.toString(), "Station: " + wide);
            newestSessionHolds("\uD83D\uDE00");
            for (File f : sessionFiles(dir)) for (String line : new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8).split("\n")) {
                assertTrue("a line of " + line.length(), line.length() <= 4_000);
                assertFalse("half a letter", line.contains("?")); // what Java writes for one
                if (line.contains("xxx") || line.contains("Station: ")) assertTrue("cut without its end", line.endsWith("…]") && line.length() > 3_000);
            }

            byte[] full = new byte[64 * 1024];
            java.util.Arrays.fill(full, (byte) 'x');
            for (int i = 1; i <= 29; i++) { // older than any real one
                java.nio.file.Files.write(new File(dir, "session-" + i + ".txt").toPath(), full);
                java.nio.file.Files.write(new File(dir, "crash-" + i + ".txt").toPath(), full);
            }
            Diagnostics.open(dir);
            Diagnostics.log("The newest");
            assertTrue(newestSessionHolds("The newest").getJSONArray("sessions").getJSONObject(0).getString("events").contains("The newest"));
            Diagnostics.saveCrash("main", new IllegalStateException("the newest crash"));
            for (String kind : new String[]{"session-", "crash-"}) {
                long total = 0;
                File[] files = dir.listFiles((d, n) -> n.startsWith(kind));
                for (File f : files) total += f.length();
                assertTrue(kind + " " + total + " bytes", total <= 1024 * 1024);
                assertTrue(kind + " only " + files.length + " left", files.length >= 14);
                assertTrue(kind + " the oldest stayed", !new File(dir, kind + "1.txt").exists() && new File(dir, kind + "29.txt").exists());
            }
            assertTrue(Diagnostics.report().contains("the newest crash"));
        } finally {
            Diagnostics.keep(new MemoryPrefs());
        }
    }

    /** What was just written is never what goes, also on a TV whose clock is behind the older files. */
    @Test
    public void theNewestLogStaysWhenTheClockIsBehind() throws Exception {
        MemoryPrefs prefs = new MemoryPrefs();
        File dir = Fakes.tempDir();
        try {
            prefs.edit().putString("set_keepSessions", "10").apply();
            Diagnostics.keep(prefs);
            Diagnostics.open(dir);
            Diagnostics.log("Written just now");
            newestSessionHolds("Written just now");
            for (int i = 0; i < 6; i++) for (String kind : new String[]{"session-", "crash-"}) { // of the year 2286
                java.nio.file.Files.write(new File(dir, kind + (9_999_999_999_990L + i) + ".txt").toPath(), new byte[]{'x'});
            }
            Diagnostics.saveCrash("main", new IllegalStateException("crashed just now"));
            assertEquals(5, Diagnostics.crashes().length);
            assertTrue(Diagnostics.report(), Diagnostics.report().contains("crashed just now"));
            prefs.edit().putString("set_keepSessions", "5").apply();
            Diagnostics.keep(prefs);
            assertTrue(Fakes.waitUntil(() -> sessionFiles(dir).length == 5, 15_000));
            assertTrue("this session's went", Diagnostics.summary().toString().contains("Written just now"));
        } finally {
            Diagnostics.keep(new MemoryPrefs());
        }
    }

    /** A long event is cut at a whole word: half an address isn't recognized, and would be written down. */
    @Test
    public void aLongEventIsNotCutWithinAnAddress() throws Exception {
        File dir = Fakes.tempDir();
        Diagnostics.open(dir);
        char[] much = new char[3_987];
        java.util.Arrays.fill(much, 'x');
        Diagnostics.log(new String(much) + " 203.0.113.99 and more"); // character 4,000 is within it
        Diagnostics.log("After the long one");
        String all = newestSessionHolds("After the long one").toString();
        assertTrue(all.contains("After the long one") && all.contains("xxxx"));
        assertFalse(all.contains("203.0"));
    }

    /** Settings says how many sessions and crash reports are kept, 5 of each unless told; with fewer, the oldest go at once. */
    @Test
    public void asManySessionsAndCrashReportsStayAsSettingsSays() throws Exception {
        MemoryPrefs prefs = new MemoryPrefs();
        File dir = Fakes.tempDir();
        try {
            prefs.edit().putString("set_keepSessions", "20").putString("set_keepCrashes", "10").apply();
            Diagnostics.keep(prefs);
            for (int i = 0; i < 25; i++) {
                Diagnostics.open(dir);
                Diagnostics.log("Session number " + i);
                Diagnostics.saveCrash("main", new IllegalStateException("crash " + i));
            }
            newestSessionHolds("Session number 24");
            assertEquals(20, sessionFiles(dir).length);
            assertEquals(10, Diagnostics.crashes().length);

            prefs.edit().putString("set_keepSessions", "5").apply();
            Diagnostics.keep(prefs);
            assertTrue("the oldest are still there", Fakes.waitUntil(() -> sessionFiles(dir).length == 5, 15_000));
            assertTrue("the newest went", newestSessionHolds("Session number 24").getJSONArray("sessions").getJSONObject(0).getString("events").contains("Session number 24"));

            prefs.edit().putString("set_keepSessions", "lots").remove("set_keepCrashes").apply(); // a damaged backup
            Diagnostics.keep(prefs);
            for (int i = 25; i < 40; i++) {
                Diagnostics.open(dir);
                Diagnostics.log("Session number " + i);
                Diagnostics.saveCrash("main", new IllegalStateException("crash " + i));
            }
            newestSessionHolds("Session number 39");
            assertEquals(5, sessionFiles(dir).length);
            assertEquals(5, Diagnostics.crashes().length);

            // Off (owner, 2026-12-29: "make sure you can turn off"): what was there goes and nothing more is written.
            prefs.edit().putString("set_keepSessions", "0").apply();
            Diagnostics.keep(prefs);
            Diagnostics.log("Not to be written down");
            assertTrue("the sessions are still there", Fakes.waitUntil(() -> sessionFiles(dir).length == 0, 15_000));
            Diagnostics.saveCrash("main", new IllegalStateException("only this"));
            assertEquals("crash reports are another setting", 5, Diagnostics.crashes().length);
            assertTrue("the website says off", Diagnostics.summary().getBoolean("sessionsOff") && !Diagnostics.summary().getBoolean("crashesOff"));
            String report = Diagnostics.report();
            assertTrue(report, report.contains("only this"));
            assertFalse(report, report.contains("Not to be written down"));
            prefs.edit().putString("set_keepSessions", "5").putString("set_keepCrashes", "0").apply();
            Diagnostics.keep(prefs);
            assertTrue("the crash reports are still there", Fakes.waitUntil(() -> Diagnostics.crashes().length == 0, 15_000));
            Diagnostics.saveCrash("main", new IllegalStateException("not this"));
            assertEquals(0, Diagnostics.crashes().length);
            assertTrue(!Diagnostics.summary().getBoolean("sessionsOff") && Diagnostics.summary().getBoolean("crashesOff"));
            Diagnostics.log("On again"); // in the same session
            assertTrue(newestSessionHolds("On again").getJSONArray("sessions").getJSONObject(0).getString("events").contains("On again"));
            assertEquals("something was written while it was off", 1, sessionFiles(dir).length);
            assertFalse(Diagnostics.report().contains("Not to be written down"));
        } finally {
            Diagnostics.keep(new MemoryPrefs());
        }
    }

    /**
     * Waits (up to 15 s) for the log's writer thread to put an event in the newest session's file. Events are
     * written in order, so the ones before it, and the trimming of old sessions, are done too. Only the session's
     * own events count: a crash report holds a copy of the latest events, written at once.
     */
    private static JSONObject newestSessionHolds(String event) throws Exception {
        JSONObject[] d = {null};
        Fakes.waitUntil(() -> {
            try {
                d[0] = Diagnostics.summary();
                JSONObject newest = d[0].getJSONArray("sessions").optJSONObject(0);
                return newest != null && newest.getString("events").contains(event);
            } catch (JSONException e) {
                throw new AssertionError(e);
            }
        }, 15_000);
        return d[0];
    }

    @Test
    public void crashReportsNeverShareAFile() throws Exception {
        // A session can start ahead of the clock: several opened in one millisecond, or a TV that sets its clock
        // back after WorldTV started. 1000 sessions open in about a millisecond, so the last starts ~1 s ahead.
        File dir = Fakes.tempDir();
        for (int i = 0; i < 1000; i++) Diagnostics.open(dir);
        Diagnostics.log("Before the crashes");
        Diagnostics.saveCrash("main", new IllegalStateException("first"));
        Diagnostics.saveCrash("main", new IllegalStateException("second"));
        File[] newestFirst = Diagnostics.crashes();
        assertEquals(2, newestFirst.length);
        assertTrue(Fakes.read(newestFirst[0])
                .contains("IllegalStateException: second\n"));
        assertTrue(Fakes.read(newestFirst[1])
                .contains("IllegalStateException: first\n"));
        JSONObject d = newestSessionHolds("Before the crashes");
        assertEquals(1, d.getJSONArray("sessions").length());
        assertEquals(2, d.getJSONArray("sessions").getJSONObject(0).getInt("crashes")); // counted in their session
        // The reports themselves are apart from the sessions, newest first, on the page and in the file (owner, 2026-12-29).
        JSONArray reports = d.getJSONArray("crashes");
        assertEquals(2, reports.length());
        assertEquals("java.lang.IllegalStateException: second", reports.getJSONObject(0).getString("headline"));
        assertEquals("java.lang.IllegalStateException: first", reports.getJSONObject(1).getString("headline"));
        assertFalse(d.getJSONArray("sessions").toString().contains("IllegalStateException"));
        String file = Diagnostics.report();
        int session = file.indexOf("==== Session "), second = file.indexOf("==== Crash report "), first = file.indexOf("==== Crash report ", second + 1);
        assertTrue(file, session > 0 && session < second && second < first);
        assertTrue(file, file.indexOf("IllegalStateException") > second);
        assertTrue(file, file.substring(second, first).contains("IllegalStateException: second") && file.substring(first).contains("IllegalStateException: first"));
    }

    @Test
    public void mergedCatalogComesBackTheSame() throws Exception {
        File file = new File(Fakes.tempDir(), "catalog.bin");
        TvRepository.Catalog c = new TvRepository.Catalog();
        c.countries.put("FR", new String[]{"France", null});
        c.categoryNames.put("news", "News");
        Channel a = new Channel(false, "a.fr", "Côte TV");
        a.country = "FR";
        a.countryName = "France";
        a.categories = new String[]{"news"};
        a.languages = new String[]{"fr"};
        a.sources.add(new Channel.Source("https://one.example/a", null, "UA", "720p", "Nice", false));
        a.sources.add(new Channel.Source("https://two.example/a", "https://ref.example", null, null, null, true));
        c.all.add(a);
        TvRepository.write(c, file, "v1");

        TvRepository.Data d = TvRepository.arrange(TvRepository.read(file, "v1"));
        Channel b = d.all.get(0);
        assertEquals("tv:a.fr", b.key());
        assertEquals("cote tv", b.searchName());
        assertEquals("News", b.tags);
        assertEquals(a.toJson().put("tags", "News").toString(), b.toJson().toString());
        assertTrue(b.hasLanguage("fr"));
        assertEquals(1, d.byCountry.get("FR").size());
        assertEquals(1, d.byCategory.get("news").size());

        // Other downloads, or a file cut short, mean it has to be made again.
        for (String signature : new String[]{"v2", "v1"}) {
            if (signature.equals("v1")) {
                byte[] all = java.nio.file.Files.readAllBytes(file.toPath());
                java.nio.file.Files.write(file.toPath(), java.util.Arrays.copyOf(all, all.length - 6));
            }
            try {
                TvRepository.read(file, signature);
                fail("accepted " + signature);
            } catch (IOException expected) {
            }
        }
    }

    @Test
    public void favoritesBecomeAGroupAndGroupsAreKept() throws Exception {
        Channel tv = new Channel(false, "a", "A"), fm = new Channel(true, "b", "B");
        MemoryPrefs prefs = new MemoryPrefs();
        prefs.edit().putString("favorites", new JSONArray().put(tv.toJson()).put(fm.toJson()).toString()).apply();
        ChannelGroups g = new ChannelGroups(prefs, "Favorites");
        assertEquals(1, g.list("Favorites", false).size());
        assertEquals(1, g.list("Favorites", true).size());
        assertFalse(prefs.contains("favorites"));

        // The favorites, TV's and Radio's, became a TV group and a Radio group (owner, 2026-12-17).
        assertEquals(java.util.Arrays.asList("Favorites"), g.names(false));
        assertEquals(java.util.Arrays.asList("Favorites"), g.names(true));
        assertTrue(g.add(" News ", false));
        assertFalse(g.add("news", false)); // the same name
        assertTrue(g.toggle("News", tv, -1));
        assertFalse(g.toggle("Favorites", tv, -1));
        assertTrue(g.contains(tv.key()));
        assertEquals(java.util.Arrays.asList("News"), g.namesWith(tv, -1));
        assertEquals(java.util.Arrays.asList("Favorites", "News"), g.names(false)); // TV's Favorites, empty now
        assertEquals(java.util.Arrays.asList("Favorites"), g.names(true));
        assertFalse(g.rename("News", "favorites", false));
        assertTrue(g.rename("News", "NEWS", false));

        // Through a backup, and from one made by an older version
        MemoryPrefs other = new MemoryPrefs();
        new BackupRestore(other, new Stats(other)).apply(BackupServer.exportBackup(new Stores(prefs)));
        ChannelGroups copy = new ChannelGroups(other, "Favorites");
        assertEquals(java.util.Arrays.asList("Favorites", "NEWS"), copy.names(false));
        assertEquals(java.util.Arrays.asList("Favorites"), copy.names(true));
        assertEquals(tv.key(), copy.list("NEWS", false).get(0).key());
        assertEquals(fm.key(), copy.list("Favorites", true).get(0).key());
        new BackupRestore(other, new Stats(other)).apply(new JSONObject().put("app", "WorldTV")
                .put("favorites", new JSONArray().put(tv.toJson())).toString());
        assertEquals(java.util.Arrays.asList("Starred"), new ChannelGroups(other, "Starred").names(false));
        assertEquals(java.util.Collections.emptyList(), new ChannelGroups(other, "Starred").names(true));

        g.delete("NEWS", false);
        assertFalse(g.contains(tv.key()));
        g.clear();
        assertEquals(0, new ChannelGroups(prefs, "Favorites").size());
    }

    @Test
    public void websiteSettingsFollowTheAppsModel() throws Exception {
        SettingsModel m = new SettingsModel();
        String[] now = {"off"};
        int[] runs = {0, 0};
        m.section("📋", "Browsing");
        m.heading("What to list");
        m.row("hideGeo", "Hide", () -> "About").choices(() -> java.util.Arrays.asList(new String[]{"on", "On"},
                new String[]{"off", "Off"}), () -> now[0], v -> now[0] = v);
        m.action("Clear", "Clear", () -> "", () -> "Clear  ›", () -> runs[0]++).clears(() -> now[0].equals("on"), () -> runs[1]++);
        JSONArray rows = m.json().getJSONObject(0).getJSONArray("rows");
        assertEquals("heading", rows.getJSONObject(0).getString("type"));
        assertEquals("off", rows.getJSONObject(1).getString("now"));
        assertEquals("Clear", rows.getJSONObject(2).getString("value"));
        assertFalse(m.run("Clear")); // nothing to clear
        assertFalse(m.set("hideGeo", "maybe"));
        assertFalse(m.set("other", "on"));
        assertFalse(m.run("hideGeo"));
        assertTrue(m.set("hideGeo", "on"));
        assertEquals("on", now[0]);
        assertTrue(m.run("Clear"));
        assertEquals(0, runs[0]); // the website asks by itself instead of wanting a second press
        assertEquals(1, runs[1]);
    }

    @Test
    public void websiteAddsChannelsOnlyForThePage() throws Exception {
        MemoryPrefs prefs = new MemoryPrefs();
        BackupServer srv = new BackupServer(Fakes.website(prefs), new BackupRestore(prefs, new Stats(prefs)), null, null);
        List<Channel> added = new java.util.ArrayList<>();
        BackupServer.Revisions revisions = new BackupServer.Revisions(7);
        revisions.stored("custom", -1, -1);
        srv.site = new StubSite(revisions) {
            @Override public boolean set(String id, String value) { return id.equals("a") && value.equals("b"); }
            @Override public List<Channel> add(boolean radio, List<Channel> found) { added.addAll(found); return found; }
        };
        int port = srv.start(0);
        String base = "http://127.0.0.1:" + port + "/worldtv";
        try {
            // What the page asks every few seconds, without its header: the settings and My channels revisions.
            String status = sendRawHttp(port, "GET /worldtv/status HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\n\r\n");
            assertTrue(status, status.startsWith("HTTP/1.1 200 OK") && status.endsWith("\n7 8\n"));
            String page = " HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\nX-WorldTV-Page: 1\r\n\r\n";
            assertTrue(sendRawHttp(port, "GET /worldtv/stats.json" + page).startsWith("HTTP/1.1 200 OK"));
            // Groups and Recent are no longer on the website (owner, 2026-12-26): the TV doesn't hand them out there.
            String gone = sendRawHttp(port, "GET /worldtv/library.json" + page);
            assertTrue(gone, gone.startsWith("HTTP/1.1 404"));
            assertFalse(CompanionPage.html().contains("library") || CompanionPage.html().contains("Groups &amp; Recent"));
            assertEquals(403, post(base + "/channels/add", "{\"link\":\"https://a.example/x.m3u8\"}", false));
            assertEquals(0, added.size());
            assertEquals(200, post(base + "/channels/add", "{\"link\":\"https://a.example/x.m3u8\",\"name\":\"Mine\"}", true));
            assertEquals("Mine", added.get(0).name);
            assertEquals(200, post(base + "/channels/add", "{\"link\":\"file:///etc/hosts\"}", true));
            assertEquals(1, added.size());
            assertEquals(200, post(base + "/channels/add", new JSONObject().put("radio", true)
                    .put("playlist", "#EXTM3U\n#EXTINF:-1 group-title=\"News;Talk\",One\nhttps://a.example/1\nhttps://a.example/2").toString(), true));
            assertEquals(3, added.size());
            assertTrue(added.get(1).radio);
            assertEquals("News / Talk", added.get(1).tags);
            assertEquals(400, post(base + "/settings/set", "{}", true));
            assertEquals(200, post(base + "/settings/set", "{\"id\":\"a\",\"value\":\"b\"}", true));
        } finally {
            srv.stop();
        }
    }

    /** A website's TV that answers every question with nothing in it. */
    private static class StubSite implements BackupServer.Site {
        private final BackupServer.Revisions revisions;

        StubSite(BackupServer.Revisions revisions) {
            this.revisions = revisions;
        }

        @Override public BackupServer.Revisions revisions() { return revisions; }
        @Override public String settings() throws IOException { return "{}"; }
        @Override public String stats() throws IOException { return "{}"; }
        @Override public void saveStats() throws IOException { }
        @Override public boolean set(String id, String value) throws IOException { return false; }
        @Override public boolean run(String id) throws IOException { return false; }
        @Override public String channels() throws IOException { return "{}"; }
        @Override public List<Channel> add(boolean radio, List<Channel> found) throws IOException { return found; }
        @Override public boolean remove(String key) throws IOException { return false; }
    }

    @Test
    public void backupDownloadsAskTheScreenToSaveStatsBeforeTheBackupIsMade() throws Exception {
        // The time of what is playing is counted, and stats saved, only when asked to: as the TV does it before it
        // sends its setup to another TV, the website's download asks for it first, then reads what is stored.
        List<String> steps = Collections.synchronizedList(new ArrayList<>());
        MemoryPrefs prefs = new MemoryPrefs() {
            @Override public Map<String, ?> getAll() {
                steps.add("backup made");
                return super.getAll();
            }
        };
        BackupServer srv = new BackupServer(Fakes.website(prefs), new BackupRestore(prefs, new Stats(prefs)), null, null);
        srv.site = new StubSite(new BackupServer.Revisions(1)) {
            @Override public void saveStats() { steps.add("stats saved"); }
        };
        int port = srv.start(0);
        try {
            steps.clear(); // what was read to start
            String reply = sendRawHttp(port, "GET /worldtv/backup.json HTTP/1.1\r\nHost: 127.0.0.1:" + port
                    + "\r\nX-WorldTV-Page: 1\r\n\r\n");
            assertTrue(reply, reply.startsWith("HTTP/1.1 200 OK"));
            assertEquals(Arrays.asList("stats saved", "backup made"), steps);
        } finally {
            srv.stop();
        }
    }

    @Test
    public void noBackupIsDownloadedWhenStatsCantBeSaved() throws Exception {
        MemoryPrefs prefs = new MemoryPrefs();
        BackupServer srv = new BackupServer(Fakes.website(prefs), new BackupRestore(prefs, new Stats(prefs)), null, null);
        srv.site = new StubSite(new BackupServer.Revisions(1)) {
            @Override public void saveStats() throws IOException { throw new IOException("the screen didn't answer in time"); }
        };
        int port = srv.start(0);
        try {
            String reply = sendRawHttp(port, "GET /worldtv/backup.json HTTP/1.1\r\nHost: 127.0.0.1:" + port
                    + "\r\nX-WorldTV-Page: 1\r\n\r\n");
            assertTrue(reply, reply.startsWith("HTTP/1.1 500"));
            assertFalse(reply, reply.contains("worldtv-backup.json"));
        } finally {
            srv.stop();
        }
    }

    @Test
    public void aRequestThereIsNoRoomForIsRefusedInsteadOfClosingWorldTV() throws Exception {
        MemoryPrefs prefs = new MemoryPrefs();
        BackupServer srv = new BackupServer(Fakes.website(prefs), new BackupRestore(prefs, new Stats(prefs)), null, null);
        srv.site = new StubSite(new BackupServer.Revisions(1)) {
            @Override public String stats() { throw new OutOfMemoryError("made up for the test"); }
        };
        int port = srv.start(0);
        try {
            String page = " HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\nX-WorldTV-Page: 1\r\n\r\n";
            String reply = sendRawHttp(port, "GET /worldtv/stats.json" + page);
            assertTrue(reply, reply.startsWith("HTTP/1.1 503"));
            assertTrue(sendRawHttp(port, "GET /worldtv/settings.json" + page).startsWith("HTTP/1.1 200 OK"));
        } finally {
            srv.stop();
        }

        // Taking a setup from another TV, and sending one, fail the same way.
        MemoryPrefs full = new MemoryPrefs() {
            @Override public Map<String, ?> getAll() { throw new OutOfMemoryError("made up for the test"); }
        };
        assertFalse(new BackupRestore(full, new Stats(full)).applied("{\"app\":\"WorldTV\",\"settings\":{}}"));
        Object tooBig = new Object() {
            @Override public String toString() { throw new OutOfMemoryError("made up for the test"); }
        };
        assertEquals(TvSync.Result.FAILED, new TvSync.Call().send(peer(1), "Me",
                new JSONObject().put("app", "WorldTV").put("custom", tooBig)));
    }

    /** A request to restore a setup, whose body is {@code length} bytes long, without the body. */
    private static String restoreHead(int port, int length) {
        return "POST /worldtv/restore HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\nX-WorldTV-Page: 1\r\n"
                + "Content-Type: application/json\r\nContent-Length: " + length + "\r\n\r\n";
    }

    /** Whether one of the workers of the server on this port is reading a request's body. */
    private static boolean readingABody(int port) {
        return running(BackupServer.workerName(port), Util.class, "readStart");
    }

    /** A valid backup of 100 000 bytes, a large body, that sets the language: the spaces are in a value of its own. */
    private static String largeBackup(String lang) {
        String backup = "{\"app\":\"WorldTV\",\"pad\":\"" + " ".repeat(99_945) + "\",\"settings\":{\"set_lang\":\"" + lang + "\"}}";
        assertEquals(100_000, backup.getBytes(StandardCharsets.UTF_8).length);
        return backup;
    }

    @Test
    public void largeUploadsAreTakenOneAtATime() throws Exception {
        MemoryPrefs prefs = new MemoryPrefs();
        prefs.edit().putString("set_lang", "es").commit();
        BackupServer srv = new BackupServer(Fakes.website(prefs), new BackupRestore(prefs, new Stats(prefs)), null, null);
        int port = srv.start(0);
        String backup = largeBackup("fr");
        try {
            try (Socket slow = new Socket("127.0.0.1", port)) {
                OutputStream out = slow.getOutputStream();
                out.write((restoreHead(port, 100_000) + "{\"app\"").getBytes(StandardCharsets.UTF_8)); // and no more yet
                out.flush();
                assertTrue("the first upload never started", Fakes.waitUntil(() -> readingABody(port), 5_000));
                String busy = sendRawHttp(port, restoreHead(port, backup.length()) + backup);
                assertTrue(busy, busy.startsWith("HTTP/1.1 503"));
                assertEquals("es", prefs.getString("set_lang", ""));
            }
            // Its turn ends with it.
            String reply = null;
            for (int i = 0; i < 50 && (reply == null || reply.startsWith("HTTP/1.1 503")); i++) {
                if (reply != null) Thread.sleep(100);
                reply = sendRawHttp(port, restoreHead(port, backup.length()) + backup);
            }
            assertTrue(reply, reply.startsWith("HTTP/1.1 200 OK"));
            assertEquals("fr", prefs.getString("set_lang", ""));
        } finally {
            srv.stop();
        }
    }

    /** Sends {@code head}, then a byte every half second until stopped or the server hangs up. */
    private static Thread trickle(int port, String head, AtomicBoolean stop) {
        Thread t = new Thread(() -> {
            try (Socket s = new Socket("127.0.0.1", port)) {
                OutputStream out = s.getOutputStream();
                out.write(head.getBytes(StandardCharsets.UTF_8));
                while (!stop.get()) {
                    out.write('a');
                    out.flush();
                    Thread.sleep(500);
                }
            } catch (IOException | InterruptedException ignored) {
                // the server hung up
            }
        });
        t.setDaemon(true);
        t.start();
        return t;
    }

    @Test
    public void slowRequestsCantKeepTheWebsiteBusy() throws Exception {
        // Each read gets a byte well within the socket's own 10 seconds, so only a limit on the whole request ends them.
        // The limits are made shorter than the TV's own, so the test doesn't take half a minute.
        MemoryPrefs prefs = new MemoryPrefs();
        BackupServer srv = new BackupServer(Fakes.website(prefs), new BackupRestore(prefs, new Stats(prefs)), null, null);
        srv.headMs = 2_000;
        srv.bodyMs = 3_000;
        int port = srv.start(0);
        String worker = BackupServer.workerName(port);
        AtomicBoolean stop = new AtomicBoolean();
        String status = "GET /worldtv/status HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\n\r\n";
        try {
            // Headers that never end, on every worker: the request line and headers have 2 seconds.
            for (int i = 0; i < 4; i++) trickle(port, "GET /worldtv/status HTTP/1.1\r\nX-Slow: ", stop);
            assertTrue("the workers never all read slow headers",
                    Fakes.waitUntil(() -> threadsIn(worker, BackupServer.class, "readLine") == 4, 5_000));
            long start = System.nanoTime();
            String reply = sendRawHttp(port, status, 8_000);
            long ms = (System.nanoTime() - start) / 1_000_000;
            assertTrue(reply, reply.startsWith("HTTP/1.1 200 OK"));
            assertTrue("answered after " + ms + " ms", ms > 1_000 && ms < 4_000);

            // Bodies that never end: a body has 3 seconds.
            for (int i = 0; i < 4; i++) trickle(port, restoreHead(port, 1000), stop);
            assertTrue("the workers never all read slow bodies",
                    Fakes.waitUntil(() -> threadsIn(worker, Util.class, "readStart") == 4, 5_000));
            start = System.nanoTime();
            reply = sendRawHttp(port, status, 9_000);
            ms = (System.nanoTime() - start) / 1_000_000;
            assertTrue(reply, reply.startsWith("HTTP/1.1 200 OK"));
            assertTrue("answered after " + ms + " ms", ms > 1_500 && ms < 6_000);
        } finally {
            stop.set(true);
            srv.stop();
        }
    }

    @Test
    public void repliesThatAreNeverTakenCantKeepTheWebsiteBusy() throws Exception {
        // A backup of 4 MB, far more than a connection that isn't read holds, asked for on every worker by devices that
        // then read nothing: the socket's timeout only limits reads, so only a time for the reply frees the workers.
        // The time is made shorter than the TV's own, so the test doesn't take half a minute.
        MemoryPrefs prefs = new MemoryPrefs();
        prefs.edit().putString("set_pad", "x".repeat(4_000_000)).commit();
        BackupServer srv = new BackupServer(Fakes.website(prefs), new BackupRestore(prefs, new Stats(prefs)), null, null);
        srv.bodyMs = 1_500;
        int port = srv.start(0);
        String worker = BackupServer.workerName(port);
        List<Socket> stuck = new ArrayList<>();
        try {
            for (int i = 0; i < 4; i++) {
                Socket s = new Socket();
                s.setReceiveBufferSize(4096); // before connecting, so the window stays small
                s.connect(new java.net.InetSocketAddress("127.0.0.1", port));
                s.getOutputStream().write(("GET /worldtv/backup.json HTTP/1.1\r\nHost: 127.0.0.1:" + port
                        + "\r\nX-WorldTV-Page: 1\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                stuck.add(s);
            }
            assertTrue("the workers never all got stuck writing a backup",
                    Fakes.waitUntil(() -> threadsIn(worker, BackupServer.class, "writeResponse") == 4, 5_000));
            long start = System.nanoTime();
            String reply = sendRawHttp(port, "GET /worldtv/status HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\n\r\n", 8_000);
            long ms = (System.nanoTime() - start) / 1_000_000;
            assertTrue(reply, reply.startsWith("HTTP/1.1 200 OK"));
            assertTrue("answered after " + ms + " ms", ms < 4_000);
            // Each stuck device was hung up on with its backup unfinished. Every reply's time is up first: one that
            // is read just before it is would get its whole backup after all.
            assertTrue("a reply nobody took was still being written", Fakes.waitUntil(() -> threadsIn(worker, BackupServer.class, "writeResponse") == 0, 3_000));
            for (Socket s : stuck) {
                s.setSoTimeout(3_000);
                long got = 0;
                try {
                    for (int n; (n = s.getInputStream().read(new byte[65536])) != -1; ) got += n;
                } catch (java.net.SocketException reset) {
                    // hung up on with what it hadn't read: as good
                }
                assertTrue("a whole backup of " + got + " bytes", got < 4_000_000);
            }
        } finally {
            for (Socket s : stuck) s.close();
            srv.stop();
        }
    }

    @Test
    public void stoppingHangsUpOnEveryConnection() throws Exception {
        // Four devices hold the workers, reading their heads (given far longer than the test waits), and a fifth waits
        // for a worker. Stopping the website ends all five connections at once.
        MemoryPrefs prefs = new MemoryPrefs();
        BackupServer srv = new BackupServer(Fakes.website(prefs), new BackupRestore(prefs, new Stats(prefs)), null, null);
        srv.headMs = 60_000;
        int port = srv.start(0);
        List<Socket> idle = new ArrayList<>();
        try {
            for (int i = 0; i < 5; i++) idle.add(new Socket("127.0.0.1", port));
            assertTrue("the workers never all took a connection", Fakes.waitUntil(
                    () -> threadsIn(BackupServer.workerName(port), BackupServer.class, "readLine") == 4, 5_000));
            srv.stop();
            for (Socket s : idle) {
                s.setSoTimeout(2_000);
                try {
                    assertEquals(-1, s.getInputStream().read());
                } catch (java.net.SocketException reset) {
                    // hung up on: as good
                }
            }
        } finally {
            for (Socket s : idle) s.close();
            srv.stop();
        }
    }

    /**
     * Sends a restore with a body of 100 000 bytes, of which the first 1000 come before the reply is read and the rest
     * after it, as a browser still uploading does; the reply, and then the end of the connection, without a reset.
     */
    private static String answeredWhileSending(int port, String head) throws IOException {
        try (Socket s = new Socket("127.0.0.1", port)) {
            s.setSoTimeout(3_000);
            OutputStream out = s.getOutputStream();
            byte[] chunk = new byte[1000];
            Arrays.fill(chunk, (byte) ' ');
            out.write(head.getBytes(StandardCharsets.UTF_8));
            out.write(chunk);
            out.flush();
            java.io.InputStream in = new java.io.BufferedInputStream(s.getInputStream());
            StringBuilder reply = new StringBuilder();
            int length = 0;
            for (String line; (line = BackupServer.readLine(in)) != null && !line.isEmpty(); ) {
                reply.append(line).append('\n');
                if (line.startsWith("Content-Length: ")) length = Integer.parseInt(line.substring(16));
            }
            byte[] body = new byte[length];
            for (int got = 0, n; got < length && (n = in.read(body, got, length - got)) != -1; ) got += n;
            reply.append('\n').append(new String(body, StandardCharsets.UTF_8));
            for (int sent = 1000; sent < 100_000; sent += 1000) { // the rest of the body, as it is uploaded
                out.write(chunk);
                out.flush();
                try {
                    Thread.sleep(2);
                } catch (InterruptedException e) {
                    throw new IOException(e);
                }
            }
            assertEquals("more than the reply", -1, in.read());
            return reply.toString();
        }
    }

    @Test
    public void uploadsRefusedBeforeTheyAreReadStillGetTheirReply() throws Exception {
        MemoryPrefs prefs = new MemoryPrefs();
        prefs.edit().putString("set_lang", "es").commit();
        BackupServer srv = new BackupServer(Fakes.website(prefs), new BackupRestore(prefs, new Stats(prefs)), null, null);
        int port = srv.start(0);
        try {
            // Not from the page: refused from its head alone.
            String forbidden = answeredWhileSending(port, restoreHead(port, 100_000).replace("X-WorldTV-Page: 1\r\n", ""));
            assertTrue(forbidden, forbidden.startsWith("HTTP/1.1 403"));
            // Another large upload is being read: busy.
            try (Socket slow = new Socket("127.0.0.1", port)) {
                OutputStream out = slow.getOutputStream();
                out.write((restoreHead(port, 100_000) + "{\"app\"").getBytes(StandardCharsets.UTF_8)); // and no more yet
                out.flush();
                assertTrue("the first upload never started", Fakes.waitUntil(() -> readingABody(port), 5_000));
                String busy = answeredWhileSending(port, restoreHead(port, 100_000));
                assertTrue(busy, busy.startsWith("HTTP/1.1 503"));
                assertTrue(busy, busy.endsWith("{\"ok\":false,\"error\":\"Busy\"}"));
            }
            assertEquals("es", prefs.getString("set_lang", ""));
        } finally {
            srv.stop();
        }
    }

    @Test
    public void connectionsBeyondThoseWaitingAreClosedAtOnce() throws Exception {
        MemoryPrefs prefs = new MemoryPrefs();
        BackupServer srv = new BackupServer(Fakes.website(prefs), new BackupRestore(prefs, new Stats(prefs)), null, null);
        int port = srv.start(0);
        List<Socket> idle = new ArrayList<>();
        try {
            // 4 workers and 16 waiting: the 21st connection is turned away instead of waiting behind the others.
            // (Connections are taken in the order they came, so the 16 are waiting by the time the 21st is taken.)
            for (int i = 0; i < 20; i++) idle.add(new Socket("127.0.0.1", port));
            assertTrue("the workers never all took a connection", Fakes.waitUntil(
                    () -> threadsIn(BackupServer.workerName(port), BackupServer.class, "readLine") == 4, 5_000));
            try (Socket last = new Socket("127.0.0.1", port)) {
                last.setSoTimeout(2_000);
                assertEquals(-1, last.getInputStream().read());
            }
        } finally {
            for (Socket s : idle) s.close();
            srv.stop();
        }
    }

    private static int post(String url, String json, boolean fromPage) throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        if (fromPage) c.setRequestProperty("X-WorldTV-Page", "1");
        c.getOutputStream().write(json.getBytes("UTF-8"));
        try {
            return c.getResponseCode();
        } finally {
            c.disconnect();
        }
    }

    @Test
    public void statsPlayAChannelAsItIsToday() throws Exception {
        MemoryPrefs prefs = new MemoryPrefs();
        Stats st = new Stats(prefs);
        Channel before = Fakes.channel("a", "A", "https://old.example/1");
        st.tried(before);
        st.add(before, null, null, 5 * 60_000);
        // The list was refreshed since: the channel moved. Playing it again keeps the new address.
        Channel after = Fakes.channel("a", "A", "https://new.example/1");
        st.tried(after);
        st.add(after, null, null, 5 * 60_000);
        st.save();
        st = new Stats(prefs);
        List<Stats.Play> plays = st.plays(false, 0, 5);
        assertEquals(1, plays.size());
        assertEquals("https://new.example/1", st.channel(plays.get(0).entry).sources.get(0).url);

        // Chosen in Stats before it was played again: today's list wins over the saved copy.
        Channel saved = Fakes.channel("b", "B", "https://old.example/b1", "https://old.example/b2").withStream("https://old.example/b2");
        Channel live = Fakes.channel("b", "B", "https://new.example/b1", "https://old.example/b2");
        List<Channel> all = java.util.Arrays.asList(Fakes.channel("x", "X", "https://x.example/"), live);
        Channel now = MainActivity.latest(saved, all);
        assertEquals("https://new.example/b1", now.sources.get(0).url);
        assertEquals(1, now.groupStream()); // still tied to the stream the row was about
        // That stream is gone: tied to none, so WorldTV asks which one.
        Channel moved = MainActivity.latest(saved, Collections.singletonList(Fakes.channel("b", "B", "https://new.example/b1", "https://new.example/b2")));
        assertEquals(-1, moved.groupStream());
        assertEquals("https://new.example/b2", moved.sources.get(1).url);
        // No longer in the list: the saved copy is all there is.
        assertSame(saved, MainActivity.latest(saved, Collections.singletonList(Fakes.channel("x", "X", "https://x.example/"))));
    }

    @Test
    public void multiViewCountsEveryPlayingPaneButTimeTunedInOnce() {
        Stats st = new Stats(new MemoryPrefs());
        Channel heardOne = Fakes.channel("a", "A", "https://a.example/1"), mutedOne = Fakes.channel("b", "B", "https://b.example/1", "https://b.example/2");
        PlayCounter heard = new PlayCounter(), muted = new PlayCounter();
        long start = 5_000_000;
        heard.record(st, start, heardOne, null, null, true);
        muted.record(st, start, mutedOne, "https://b.example/2", "B (2)", false);
        heard.record(st, start + 10 * 60_000, heardOne, null, null, true);
        muted.record(st, start + 10 * 60_000, null, null, null, false); // that pane stopped
        muted.record(st, start + 30 * 60_000, null, null, null, false); // nothing was playing there meanwhile
        assertEquals(10 * 60_000, st.msFor(heardOne.key()));
        assertEquals("the muted pane's channel counts too", 10 * 60_000, st.msFor(mutedOne.key()));
        assertEquals("ten minutes of two panes are ten minutes tuned in", 10 * 60_000, st.total(false));
        assertEquals(10 * 60_000, st.lastDays(1, false));
        boolean streamCounted = false;
        for (Stats.Play p : st.plays(false, 0, 10)) {
            streamCounted |= "https://b.example/2".equals(p.url) && p.ms == 10 * 60_000;
        }
        assertTrue("each stream counts by itself, in a muted pane too", streamCounted);

        heard.stop(); // leaving WorldTV: the time away isn't counted
        heard.record(st, start + 90 * 60_000, null, null, null, true);
        assertEquals(10 * 60_000, st.msFor(heardOne.key()));
    }

    @Test
    public void timeTunedInComesFromThePaneHeardOrElseTheFirstPlaying() {
        assertEquals(2, PlayCounter.totalFrom(new boolean[]{true, false, true, false}, 2));
        assertEquals("the heard pane is paused or loading", 1, PlayCounter.totalFrom(new boolean[]{false, true, true, false}, 0));
        assertEquals(-1, PlayCounter.totalFrom(new boolean[]{false, false, false, false}, 0));
    }

    @Test
    public void statsSavedInTheBackgroundNeverReplaceNewerOnes() throws Exception {
        MemoryPrefs prefs = new MemoryPrefs();
        Stats st = new Stats(prefs);
        Channel c = Fakes.channel("a", "A", "https://a.example/1");
        // The background thread is busy, so the first save is still waiting when the second one happens.
        java.util.concurrent.CountDownLatch busy = new java.util.concurrent.CountDownLatch(1);
        Stats.writer().execute(() -> {
            try {
                busy.await();
            } catch (InterruptedException ignored) {
            }
        });
        st.add(c, null, null, 5 * 60_000);
        st.saveSoon();
        assertNull("it was written on the caller's thread", prefs.getString("stats", null));
        st.add(c, null, null, 7 * 60_000);
        st.save(); // leaving WorldTV: written at once
        assertEquals(12 * 60_000, new Stats(prefs).total(false));
        busy.countDown();
        Stats.writer().submit(() -> {}).get(10, java.util.concurrent.TimeUnit.SECONDS); // the waiting save has run
        assertEquals(12 * 60_000, new Stats(prefs).total(false));

        // By itself a background save does get written.
        st.add(c, null, null, 60_000);
        st.saveSoon();
        Stats.writer().submit(() -> {}).get(10, java.util.concurrent.TimeUnit.SECONDS);
        assertEquals(13 * 60_000, new Stats(prefs).total(false));

        // A restore drops a save that is still waiting, so it can't overwrite what was restored.
        java.util.concurrent.CountDownLatch busyAgain = new java.util.concurrent.CountDownLatch(1);
        Stats.writer().execute(() -> {
            try {
                busyAgain.await();
            } catch (InterruptedException ignored) {
            }
        });
        st.add(c, null, null, 60_000);
        st.saveSoon();
        assertTrue(st.beginRestore(true));
        prefs.edit().putString("stats", "{\"restored\":true}").commit();
        busyAgain.countDown();
        Stats.writer().submit(() -> {}).get(10, java.util.concurrent.TimeUnit.SECONDS);
        assertEquals("{\"restored\":true}", prefs.getString("stats", null));
    }

    @Test
    public void aPauseEndsOnTheStreamThatWasPlaying() {
        // Stream 0 was chosen, it broke, and backup 2 took over: play goes on with 2.
        assertEquals(2, MainActivity.streamAfterPause(false, 2, 0));
        assertEquals(0, MainActivity.streamAfterPause(false, 0, 0));
        // Every stream had failed: start over from the chosen one.
        assertEquals(0, MainActivity.streamAfterPause(true, 2, 0));
    }

    @Test
    public void onlyTheStreamThatFailedIsListed() {
        MemoryPrefs prefs = new MemoryPrefs();
        Channel c = new Channel(false, "a", "A");
        c.sources.add(new Channel.Source("https://x.example/1", null, null, "720p", "East", false));
        c.sources.add(new Channel.Source("https://x.example/2", null, null, "480p", "West", false));
        Stats st = new Stats(prefs);
        st.tried(c);
        st.streamFailed(c, 0, "East");
        st.worked(c, 1);
        assertFalse(st.recentlyFailed(c)); // the channel still plays
        assertTrue(st.streamFailing(c, 0));
        assertFalse(st.streamFailing(c, 1));
        st.save();
        st = new Stats(prefs);
        assertTrue(st.streamFailing(c, 0));
        assertEquals(1, Fakes.failed(st).size());
        assertEquals("East", Fakes.failed(st).get(0).stream.name);
        st.worked(c, 0);
        assertFalse(st.streamFailing(c, 0));
        assertEquals(2, Fakes.failed(st).get(0).tries);

        // All of them: that is the channel, and not its streams as well
        st = new Stats(new MemoryPrefs());
        st.tried(c);
        st.streamFailed(c, 0, "East");
        st.streamFailed(c, 1, "West");
        st.failed(c);
        assertTrue(st.recentlyFailed(c));
        assertEquals(1, Fakes.failed(st).size());
        assertTrue(Fakes.failed(st).get(0).stream == null);
        // Each stays marked, also after a restart, until it plays.
        st.save();
        st.worked(c, 1);
        assertFalse(st.recentlyFailed(c));
        assertTrue(st.streamFailing(c, 0));
        assertFalse(st.streamFailing(c, 1));

        // One by one, on different visits: the channel counts as failed too, until one plays or it's forgotten
        st = new Stats(new MemoryPrefs());
        assertFalse(st.hasFailing());
        st.streamFailed(c, 0, "East");
        assertFalse(st.recentlyFailed(c));
        st.streamFailed(c, 1, "West");
        assertTrue(st.recentlyFailed(c));
        st.worked(c, 1);
        assertFalse(st.recentlyFailed(c));
        st.streamFailed(c, 1, "West");
        assertTrue(st.hasFailing());
        st.forgetFailing();
        assertFalse(st.recentlyFailed(c));
        assertFalse(st.hasFailing());
        assertEquals(2, Fakes.failed(st).size()); // how often each failed is still known
        st.failed(c);
        assertTrue(st.recentlyFailed(c));
        st.forgetFailing();
        assertFalse(st.recentlyFailed(c));
    }

    @Test
    public void aStreamThatKeepsStallingIsTriedWithoutItsRateLimitOnlyOnce() {
        StreamOptions o = new StreamOptions();
        Set<Integer> rates = heights(1_000_000, 4_000_000); // any set of numbers
        assertFalse("no limit to lift", o.retryWithoutLimit());
        assertTrue(o.rebuffer(4_000_000, rates));
        assertTrue("one more try of the same stream", o.retryWithoutLimit());
        assertTrue(o.rebuffer(4_000_000, rates));
        assertFalse("it would be tried for ever, and its backup never", o.retryWithoutLimit());
        assertEquals("the limit stays for what plays on", 1_000_000, o.autoLimit);
        o.newStream();
        assertTrue(o.rebuffer(4_000_000, rates));
        assertTrue("another stream gets its own try", o.retryWithoutLimit());
        assertTrue(o.rebuffer(4_000_000, rates));
        o.startOver();
        assertTrue("so does one started by hand", o.retryWithoutLimit());
    }

    @Test
    public void hiddenStreamsArentCountedOrOffered() {
        Channel c = new Channel(false, "a", "A");
        c.sources.add(new Channel.Source("https://x.example/1", null, null, "1080p", "East", false));
        c.sources.add(new Channel.Source("https://x.example/2", null, null, "720p", "West", false));
        c.sources.add(new Channel.Source("https://x.example/3", null, null, "480p", "North", false));
        assertEquals(java.util.Arrays.asList(0, 1, 2), c.streams(-1));
        java.util.Set<Integer> failed = new java.util.HashSet<>(java.util.Arrays.asList(0));
        try {
            Channel.hidden = (ch, stream) -> failed.contains(stream);
            assertEquals(java.util.Arrays.asList(1, 2), c.streams(-1));
            assertEquals("2 streams  ·  720p / 480p", c.meta());
            assertEquals("Stream 1 of 2", c.streamNumber(1));
            assertEquals(java.util.Arrays.asList(0, 1, 2), c.streams(0)); // it's playing after all
            failed.add(1);
            assertEquals("480p", c.meta()); // one left: nothing to count
            failed.add(2);
            assertEquals(java.util.Arrays.asList(0, 1, 2), c.streams(-1)); // none left: all of them, marked
        } finally {
            Channel.hidden = (ch, stream) -> false;
        }
    }

    @Test
    public void updateCheckWorksFromTheReleasePage() throws Exception {
        UpdateRelease r = UpdateRelease.parse(UpdateRelease.fromPage("https://github.com/hcallen/WorldTV/releases/tag/v1.1.17"));
        assertEquals("1.1.17", r.version);
        assertEquals("https://github.com/hcallen/WorldTV/releases/download/v1.1.17/WorldTV.apk", r.apk);
        assertEquals("", r.notes);
        try {
            UpdateRelease.fromPage("https://github.com/hcallen/WorldTV/releases");
            org.junit.Assert.fail();
        } catch (org.json.JSONException expected) {
        }
    }

    @Test
    public void groupsRememberWhichStreamWasAdded() throws Exception {
        Channel c = new Channel(false, "a", "A");
        c.sources.add(new Channel.Source("https://x.example/1", null, null, "720p", "East", false));
        c.sources.add(new Channel.Source("https://x.example/2", null, null, "480p", null, false));
        MemoryPrefs prefs = new MemoryPrefs();
        ChannelGroups g = new ChannelGroups(prefs, "Favorites");
        g.add("News", false);
        g.add("Any", false);
        g.toggle("News", c, 1);
        g.toggle("Any", c, -1);
        g = new ChannelGroups(prefs, "Favorites");
        assertEquals(1, g.get("News", c, 1).groupStream());
        assertEquals("Stream 2 of 2  ·  A  ·  480p", g.list("News", false).get(0).meta()); // named like in the stream list
        assertEquals(-1, g.get("Any", c, -1).groupStream());
        assertEquals(-1, c.groupStream());
        assertEquals(-1, g.everything(false).get(0).groupStream());
        g.setStreams(key -> "https://gone.example/"); // not one of its streams
        assertEquals(-1, g.get("Any", c, -1).groupStream());
        g.setStreams(key -> "https://x.example/1"); // only where it isn't known yet
        assertEquals(0, new ChannelGroups(prefs, "Favorites").get("Any", c, 0).groupStream());
        assertEquals(1, g.get("News", c, 1).groupStream());
        Recents recents = new Recents(new MemoryPrefs());
        recents.add(g.get("News", c, 1));
        assertEquals("2 streams  ·  720p / 480p", recents.list(false, 5).get(0).meta());
    }

    /** Owner (2026-12-16): a group holds streams, not channels, and can hold several streams of one channel. */
    @Test
    public void aGroupHoldsStreamsSeveralOfAChannelEachByItself() throws Exception {
        Channel c = new Channel(false, "a", "A");
        c.sources.add(new Channel.Source("https://x.example/1", null, null, "720p", "East", false));
        c.sources.add(new Channel.Source("https://x.example/2", null, null, "480p", "West", false));
        c.sources.add(new Channel.Source("https://x.example/3", null, null, "480p", "North", false));
        Channel one = new Channel(false, "b", "B");
        one.sources.add(new Channel.Source("https://y.example/", null, null, "720p", null, false));
        MemoryPrefs prefs = new MemoryPrefs();
        ChannelGroups g = new ChannelGroups(prefs, "Favorites");
        g.add("News", false);
        assertTrue(g.toggle("News", c, 0));
        assertTrue(g.toggle("News", one, -1));
        assertTrue(g.toggle("News", c, 2)); // a second stream of the same channel: added, not taken out
        g = new ChannelGroups(prefs, "Favorites"); // as saved
        List<Channel> news = g.list("News", false);
        assertEquals(3, news.size());
        assertEquals(0, news.get(0).groupStream());
        assertEquals("b", news.get(1).id);
        assertEquals(2, news.get(2).groupStream()); // in the order added
        assertEquals(java.util.Arrays.asList("News"), g.namesWith(c, 0));
        assertEquals(java.util.Arrays.asList("News"), g.namesWith(c, 2));
        assertEquals(java.util.Collections.emptyList(), g.namesWith(c, 1)); // that stream isn't in it
        assertEquals(java.util.Arrays.asList("News"), g.namesWith(one, -1));
        assertEquals("Stream 3 of 3  ·  North  ·  480p", g.get("News", c, 2).meta());
        // Taking one stream out leaves the other.
        assertFalse(g.toggle("News", c, 0));
        assertEquals(java.util.Collections.emptyList(), g.namesWith(c, 0));
        assertEquals(java.util.Arrays.asList("News"), g.namesWith(c, 2));
        assertTrue(g.contains(c.key())); // the 📁 mark: a stream of it is in a group
        assertEquals(2, new ChannelGroups(prefs, "Favorites").list("News", false).size());
        assertFalse(g.toggle("News", c, 2));
        assertFalse(g.contains(c.key()));
        assertEquals(1, g.everything(false).size());

        // One added by an older version without its stream counts for each stream, and goes out as one.
        g.add("Old", false);
        assertTrue(g.toggle("Old", c, -1));
        assertEquals(java.util.Arrays.asList("Old"), g.namesWith(c, 1));
        assertFalse(g.toggle("Old", c, 1));
        assertEquals(java.util.Collections.emptyList(), g.namesWith(c, -1));
        // Tied to a stream later, it keeps its place, and isn't there twice when that stream is there already.
        assertTrue(g.toggle("Old", c, -1));
        assertTrue(g.toggle("Old", one, -1));
        assertEquals(1, g.setStream("Old", false, c.key(), "https://x.example/2").groupStream());
        assertEquals(java.util.Arrays.asList("a", "b"), idsOf(g.list("Old", false)));
        assertEquals(1, g.list("Old", false).get(0).groupStream());
        // Saved by an older version with the channel twice, untied and tied to stream 2: tying the first drops it.
        prefs.edit().putString("groups", new org.json.JSONArray().put(new org.json.JSONObject().put("name", "Twice")
                .put("channels", new org.json.JSONArray().put(c.toJsonWithStream())
                        .put(c.withStream("https://x.example/2").toJsonWithStream()))).toString()).commit();
        g = new ChannelGroups(prefs, "Favorites");
        assertEquals(2, g.list("Twice", false).size());
        assertEquals(1, g.setStream("Twice", false, c.key(), "https://x.example/2").groupStream());
        assertEquals(1, g.list("Twice", false).size());
    }

    private static List<String> idsOf(List<Channel> list) {
        List<String> out = new ArrayList<>();
        for (Channel c : list) out.add(c.id);
        return out;
    }

    @Test
    public void infoLineListsEveryQuality() {
        Channel c = new Channel(false, "x", "X");
        c.tags = "News, Business"; // as saved by older versions
        for (String q : new String[]{"480p", "1080p", null, "720p", "1080p"}) {
            c.sources.add(new Channel.Source("https://x.example/" + c.sources.size(), null, null, q, null, false));
        }
        assertEquals("1080p / 720p / 480p", c.qualities());
        assertEquals("News / Business  ·  5 streams  ·  1080p / 720p / 480p", c.meta());
        c.sources.add(new Channel.Source("https://x.example/y", null, null, "576p", "X West", false));
        assertEquals("News / Business  ·  X West", c.playbackDescription(5));
        assertEquals("News / Business  ·  X", c.playbackDescription(0)); // unnamed streams still say which one is on
        assertEquals("News / Business  ·  X", c.playbackDescription(1)); // the Stream N of M badge tells them apart, not a web address
        assertTrue(c.streamText(1).endsWith("x.example")); // the stream choices still show it
        Channel one = new Channel(false, "y", "Y");
        one.sources.add(new Channel.Source("https://y.example/", null, null, "720p", null, false));
        assertEquals("", one.playbackDescription(0)); // one stream: the title already names it
        assertEquals("News / Business  ·  Stream 1 of 6  ·  X  ·  480p", c.meta(0)); // while it plays: only that stream
        assertEquals("News / Business  ·  Stream 6 of 6  ·  X West  ·  576p", c.meta(5));
    }

    /** Owner (2026-12-17): My channels is A to Z, whatever the order they were added in, as other lists file names. */
    @Test
    public void myChannelsAreListedAToZ() {
        I18n.set("en");
        Customs own = new Customs(new Fakes.MemoryPrefs());
        List<Channel> added = new ArrayList<>();
        for (String name : new String[]{"zebra TV", "News 24", "_Arts", "Éclair", "beta", "9 Live"}) {
            added.add(Customs.make(false, name, "https://x.example/" + added.size(), null));
        }
        added.add(Customs.make(true, "Alpha FM", "https://x.example/fm", null));
        own.addAll(added);
        List<String> names = new ArrayList<>();
        for (Channel c : own.list(false)) names.add(c.name);
        assertEquals(Arrays.asList("9 Live", "_Arts", "beta", "Éclair", "News 24", "zebra TV"), names);
    }

    /** A row names the country, the categories and the quality; tied to one of several streams, that stream too. */
    @Test
    public void rowsNameTheCountryCategoriesAndStream() {
        Channel c = new Channel(false, "x", "X");
        c.country = "FR";
        c.countryName = "France";
        c.tags = "News / Business";
        c.sources.add(new Channel.Source("https://x.example/", null, null, "720p", null, false));
        assertEquals("🇫🇷 France  ·  News / Business  ·  720p", c.meta());
        c.sources.add(new Channel.Source("https://x.example/2", null, null, "1080p", "X 2", false));
        assertEquals("🇫🇷 France  ·  News / Business  ·  Stream 2 of 2  ·  X 2  ·  1080p", c.withStream("https://x.example/2").meta());
    }

    @Test
    public void guidesShareSearchFirstMenuAndModeSpecificLabels() {
        List<Group> tv = new java.util.ArrayList<>(Group.menu(false)), radio = new java.util.ArrayList<>(Group.menu(true));
        assertEquals(Group.SEARCH, tv.get(0).type);
        // The program guide is TV's own (radio stations publish none), right above the globe.
        int guide = -1;
        for (int i = 0; i < tv.size(); i++) if (tv.get(i).type == Group.GUIDE) guide = i;
        assertEquals(Group.GLOBE, tv.get(guide + 1).type);
        assertEquals(Group.GROUPS, tv.get(guide + 2).type); // owner, 2026-12-29: Groups, My channels, then Recent
        assertEquals(Group.CUSTOM, tv.get(guide + 3).type);
        assertEquals(Group.RECENT, tv.get(guide + 4).type);
        // Radio has Popular worldwide (listener counts, which TV has none of) where TV has the Guide (owner, 2026-12-29).
        int popular = -1;
        for (int i = 0; i < radio.size(); i++) if (radio.get(i).type == Group.POPULAR) popular = i;
        assertEquals("in the Guide's place", guide, popular);
        for (Group g : tv) assertNotEquals(Group.POPULAR, g.type);
        for (Group g : radio) assertNotEquals(Group.GUIDE, g.type);
        tv.remove(guide);
        radio.remove(popular);
        assertEquals(tv.size(), radio.size());
        for (int i = 0; i < tv.size(); i++) {
            Group t = tv.get(i), r = radio.get(i);
            assertEquals(t.id, r.id);
            assertEquals(t.type, r.type);
            if (t.type == Group.CUSTOM || t.type == Group.REFRESH) assertNotEquals(t.label, r.label);
            else assertEquals(t.label, r.label);
        }
    }

    @Test
    public void countryRanksCombineRadioAndTvAndBreakTiesConsistently() throws Exception {
        Stats stats = new Stats(new MemoryPrefs());
        for (String code : new String[]{"US", "UK", "GB", "CA"}) {
            Channel c = new Channel(code.equals("GB"), code, "Demo");
            c.country = code;
            stats.add(c, null, null, Stats.MINUTE);
        }
        for (int year : new int[]{0, java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)}) {
            List<Map.Entry<String, Long>> ranked = stats.countriesBy(year, 0);
            assertEquals(3, ranked.size());
            assertEquals("GB", ranked.get(0).getKey());
            assertEquals(2 * Stats.MINUTE, ranked.get(0).getValue().longValue());
            assertEquals("CA", ranked.get(1).getKey());
            assertEquals("US", ranked.get(2).getKey());
        }
        assertEquals("GB", stats.summary(2026).getJSONArray("countries").getJSONArray(0).getString(0));
    }

    /**
     * Owner (2026-12-26): the website's Stats show the top countries, each with its flag before its name, in
     * place of every country explored. The TV writes them out, so the website has no flags or names of its own.
     */
    @Test
    public void theWebsiteGetsTheTopCountriesEachWithItsFlagAndName() throws Exception {
        Stats stats = new Stats(new MemoryPrefs());
        String[] codes = {"NZ", "CA", "DE", "FR", "JP", "BR", "KE"};
        for (int i = 0; i < codes.length; i++) {
            Channel c = new Channel(i % 2 == 1, codes[i], "Demo " + codes[i]);
            c.country = codes[i];
            stats.add(c, null, null, (codes.length - i) * Stats.MINUTE); // NZ the longest, KE the shortest
        }
        assertEquals("every country is still counted", codes.length, stats.countriesBy(0, 0).size());
        org.json.JSONArray sent = stats.summary(2026).getJSONArray("countries");
        assertEquals("the top five only", 5, sent.length());
        assertEquals("NZ", sent.getJSONArray(0).getString(0));
        assertEquals(7 * Stats.MINUTE, sent.getJSONArray(0).getLong(1));
        assertEquals("\uD83C\uDDF3\uD83C\uDDFF  New Zealand", sent.getJSONArray(0).getString(2)); // 🇳🇿
        assertEquals("\uD83C\uDDEF\uD83C\uDDF5  Japan", sent.getJSONArray(4).getString(2)); // 🇯🇵, the fifth
        // Named as the app's lists name it (the catalog's name), not as this TV's Android happens to (found
        // 2026-12-26: "Turkey" on the website of a TV whose lists said "Turkiye").
        Map<String, String> names = I18n.catalogNames();
        I18n.catalogCountryNames(Collections.singletonMap("NZ", "Aotearoa New Zealand"));
        try {
            assertEquals("\uD83C\uDDF3\uD83C\uDDFF  Aotearoa New Zealand", stats.summary(2026).getJSONArray("countries").getJSONArray(0).getString(2));
        } finally {
            I18n.catalogCountryNames(names);
        }
        // And the page shows what it is sent under the app's own heading.
        assertTrue(CompanionPage.html().contains("card('Top countries'"));
        assertFalse(CompanionPage.html().contains("Countries explored"));
        assertFalse("names of its own", CompanionPage.html().contains("Intl.DisplayNames"));
    }

    /** A stream named as its channel, also with its quality behind it, doesn't say the name twice; another name follows it. */
    @Test
    public void aStreamNamedAsItsChannelIsNamedOnceInStats() throws Exception {
        for (String[] names : new String[][]{{"Demo  ·  1080p", "Demo  ·  1080p"}, {"Demo · 1080p", "Demo · 1080p"}, {"Demo", "Demo"},
                {"Demo West", "Demo · Demo West"}}) {
            Stats stats = new Stats(new MemoryPrefs());
            stats.add(new Channel(false, "demo", "Demo"), "https://x.example/1", names[0], Stats.MINUTE);
            assertEquals(names[1], stats.summary(2026).getJSONObject("tv").getJSONArray("top").getJSONArray(0).getString(0));
        }
    }

    @Test
    public void companionSummarySeparatesStreamsAndOmitsAddresses() throws Exception {
        Stats stats = new Stats(new MemoryPrefs());
        Channel c = new Channel(false, "demo", "Demo");
        c.country = "US";
        stats.add(c, "https://x.example/east", "East", 4 * Stats.MINUTE);
        stats.add(c, "https://x.example/west", "West", 6 * Stats.MINUTE);
        stats.add(new Channel(true, "fm", "FM"), null, null, Stats.MINUTE);
        JSONObject data = stats.summary(java.util.Calendar.getInstance().get(java.util.Calendar.YEAR));
        assertFalse(data.toString().contains("example"));
        assertEquals(2, data.getJSONObject("tv").getJSONArray("yearTop").length());
        assertEquals("Demo · West", data.getJSONObject("tv").getJSONArray("top").getJSONArray(0).getString(0));
        assertEquals(10 * Stats.MINUTE, data.getJSONObject("days").getJSONArray("bars").getJSONArray(13).getLong(0));
        assertEquals("the last bar's date, for the website's labels", java.time.LocalDate.now().toString(), data.getJSONObject("days").getString("last"));
        assertEquals(Stats.MINUTE, data.getJSONObject("radio").getLong("week"));
        assertEquals(12, data.getJSONObject("months").getJSONArray("bars").length());
        assertEquals(1, data.getJSONArray("countries").length());
    }

    @Test
    public void statsRememberWhichStreamWasWatched() {
        MemoryPrefs prefs = new MemoryPrefs();
        Stats stats = new Stats(prefs);
        Channel c = new Channel(false, "bbc", "BBC One");
        stats.add(c, "https://x.example/east", "East", 5 * Stats.MINUTE);
        stats.add(c, "https://x.example/west", "West", 9 * Stats.MINUTE);
        stats.add(c, "https://x.example/east", "East", 6 * Stats.MINUTE);
        stats.add(c, "https://x.example/north", "North", 1000); // flicked past
        stats.save();
        for (int year : new int[]{0, java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)}) {
            List<Stats.Play> plays = new Stats(prefs).plays(false, year, 5);
            assertEquals(2, plays.size()); // a row for each stream
            assertEquals("East", plays.get(0).stream.name);
            assertEquals("https://x.example/east", plays.get(0).url);
            assertEquals(11 * Stats.MINUTE, plays.get(0).ms);
            assertEquals("West", plays.get(1).stream.name);
        }
        stats = new Stats(prefs);
        stats.add(c, null, null, 4 * Stats.MINUTE); // from before streams were told apart
        assertEquals(3, stats.plays(false, 0, 5).size());
        assertTrue(stats.plays(false, 0, 5).get(2).stream == null);
        assertEquals(4 * Stats.MINUTE, stats.plays(false, 0, 5).get(2).ms);
        assertEquals(1, stats.count(false)); // still one channel
    }

    @Test
    public void setupsCanBeCopiedFromOlderTvsThatIndentTheirReply() throws Exception {
        // WorldTV 1.2.12 and older reply with the setup indented: bigger than what a TV takes as an upload.
        StringBuilder pad = new StringBuilder();
        while (pad.length() < 10 * 1024 * 1024) pad.append("\n        ");
        String body = "{\n  \"result\": \"done\",\n  \"backup\": {\n    \"app\": \"WorldTV\"," + pad + "\"custom\": \"[]\"\n  }\n}";
        assertTrue(body.length() > BackupServer.MAX_BODY_BYTES);
        try (java.net.ServerSocket older = new java.net.ServerSocket(0)) {
            Thread tv = new Thread(() -> {
                try (Socket s = older.accept()) {
                    java.io.InputStream in = s.getInputStream();
                    StringBuilder head = new StringBuilder();
                    while (!head.toString().endsWith("\r\n\r\n")) head.append((char) in.read());
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)content-length: *(\\d+)").matcher(head);
                    int left = m.find() ? Integer.parseInt(m.group(1)) : 0;
                    while (left-- > 0) in.read();
                    byte[] reply = body.getBytes(StandardCharsets.UTF_8);
                    OutputStream out = s.getOutputStream();
                    out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: " + reply.length
                            + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    out.write(reply);
                    out.flush();
                } catch (IOException ignored) {
                    // the test below reports what went wrong
                }
            });
            tv.start();
            TvSync.Call call = new TvSync.Call();
            assertEquals(TvSync.Result.DONE, call.send(peer(older.getLocalPort()), "Me", null));
            assertEquals("WorldTV", new JSONObject(call.backup).getString("app"));
            tv.join(10_000);
        }
    }

    /**
     * A sync copies a TV's settings, groups and own channels, and nothing of what was played (owner, 2026-12-26):
     * Recent and the stats are neither sent nor replaced, whichever way the setup goes, and also when an older
     * WorldTV still sends them along.
     */
    @Test
    public void aSyncCopiesTheSetupAndLeavesWhatWasPlayedOnEachTv() throws Exception {
        MemoryPrefs here = aTvThatPlayed("de", "here", 60_000), there = aTvThatPlayed("es", "there", 120_000);
        BackupServer srv = new BackupServer(there, new BackupRestore(there, new Stats(there)), tv("Den", true, null), null);
        TvSync.Peer p = peer(srv.start(0));
        try {
            // Its setup, asked for: what it sends, and what becomes of it here.
            TvSync.Call get = new TvSync.Call();
            assertEquals(TvSync.Result.DONE, get.send(p, "Me", null));
            JSONObject got = new JSONObject(get.backup);
            assertEquals("es", got.getJSONObject("settings").getString("set_lang"));
            assertEquals("there", got.getJSONArray("custom").getJSONObject(0).getString("id"));
            assertEquals("there-group", got.getJSONArray("groups").getJSONObject(0).getString("name"));
            assertFalse("Recent was sent: " + got.names(), got.has("recents"));
            assertFalse("the stats were sent: " + got.names(), got.has("stats"));
            new BackupRestore(here, new Stats(here)).applySetup(get.backup);
            assertEquals("es", here.getString("set_lang", ""));
            assertEquals("there", new JSONArray(here.getString("custom", "")).getJSONObject(0).getString("name"));
            assertEquals("here", playedLast(here));
            assertEquals(60_000, playedToday(here));

        } finally {
            srv.stop();
        }
        // A setup offered to a TV, as this version sends it and as an older one did, with all it had played. (A TV
        // each: WorldTV opens anew after taking one.)
        for (boolean older : new boolean[]{false, true}) {
            MemoryPrefs third = aTvThatPlayed("fr", "third", 180_000), taker = aTvThatPlayed("es", "there", 120_000);
            String sent = older ? BackupServer.exportBackup(new Stores(third)) : BackupServer.exportSetup(new Stores(third));
            assertEquals(older, new JSONObject(sent).has("stats"));
            BackupServer takes = new BackupServer(taker, new BackupRestore(taker, new Stats(taker)), tv("Den", true, null), null);
            try {
                assertEquals(TvSync.Result.DONE, new TvSync.Call().send(peer(takes.start(0)), "Me", new JSONObject(sent)));
            } finally {
                takes.stop();
            }
            assertEquals("fr", taker.getString("set_lang", ""));
            assertEquals("third", new JSONArray(taker.getString("custom", "")).getJSONObject(0).getString("name"));
            assertEquals("third-group", new JSONArray(taker.getString("groups", "")).getJSONObject(0).getString("name"));
            assertEquals("its Recent was replaced", "there", playedLast(taker));
            assertEquals("its stats were replaced", 120_000, playedToday(taker));

            // And the same setup asked for from the website (Backup & sync, copy from another TV), which takes it
            // on its own way (found by the review of this change: an older TV's Recent and stats still came with it).
            MemoryPrefs asker = aTvThatPlayed("es", "there", 120_000);
            BackupServer asks = new BackupServer(asker, new BackupRestore(asker, new Stats(asker)), tv("Den", true, null), null);
            java.util.concurrent.atomic.AtomicReference<TvSync.Call> copying = copyingOf(asks);
            try {
                asks.start(0);
                TvSync.Call call = new TvSync.Call();
                call.backup = sent;
                copying.set(call); // as while the other TV is asked
                assertEquals("done", asks.copied(call, false, TvSync.Result.DONE));
            } finally {
                asks.stop();
            }
            assertEquals("fr", asker.getString("set_lang", ""));
            assertEquals("third", new JSONArray(asker.getString("custom", "")).getJSONObject(0).getString("name"));
            assertEquals("the website's copy replaced Recent", "there", playedLast(asker));
            assertEquals("the website's copy replaced the stats", 120_000, playedToday(asker));
        }
    }

    /** The copy a server's website has going with another TV: tests set it as it is while that TV is asked. */
    @SuppressWarnings("unchecked")
    private static java.util.concurrent.atomic.AtomicReference<TvSync.Call> copyingOf(BackupServer server) throws Exception {
        java.lang.reflect.Field field = BackupServer.class.getDeclaredField("copying");
        field.setAccessible(true);
        return (java.util.concurrent.atomic.AtomicReference<TvSync.Call>) field.get(server);
    }

    /** A TV with a language, a group, a channel of its own, something in Recent and some time watched today. */
    private static MemoryPrefs aTvThatPlayed(String lang, String id, int watchedMs) throws Exception {
        MemoryPrefs prefs = new MemoryPrefs();
        String own = new JSONArray().put(new JSONObject(Fakes.channel(id, id, "https://tv.example/" + id).toJson().toString())).toString();
        prefs.edit().putString("set_lang", lang).putString("custom", own).putString("recents", own)
                .putString("groups", new JSONArray().put(new JSONObject().put("name", id + "-group").put("radio", false).put("channels", new JSONArray())).toString())
                .putString("stats", new JSONObject().put("days", new JSONObject().put(today(), new JSONArray().put(watchedMs).put(0))).toString())
                .commit();
        return prefs;
    }

    private static String today() {
        return new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date());
    }

    private static String playedLast(MemoryPrefs prefs) throws Exception {
        return new JSONArray(prefs.getString("recents", "[]")).getJSONObject(0).getString("id");
    }

    private static int playedToday(MemoryPrefs prefs) throws Exception {
        return new JSONObject(prefs.getString("stats", "{}")).getJSONObject("days").getJSONArray(today()).getInt(0);
    }

    /** A TV that answers every question the same way; null leaves it unanswered. */
    private static BackupServer.SyncHost tv(String name, Boolean answer, AtomicBoolean dismissed) {
        return tv(name, answer, dismissed, Collections.emptyList());
    }

    private static BackupServer.SyncHost tv(String name, Boolean answer, AtomicBoolean dismissed, List<TvSync.Peer> peers) {
        return tv(name, answer, dismissed, peers, (java.util.function.Consumer<TvSync.Question>) null);
    }

    /** @param onAsk run when the TV is asked to show a question */
    private static BackupServer.SyncHost tv(String name, Boolean answer, AtomicBoolean dismissed, List<TvSync.Peer> peers, Runnable onAsk) {
        return tv(name, answer, dismissed, peers, (TvSync.Question q) -> onAsk.run());
    }

    /** @param onAsk given the question when the TV is asked to show it, or null */
    private static BackupServer.SyncHost tv(String name, Boolean answer, AtomicBoolean dismissed, List<TvSync.Peer> peers,
                                            java.util.function.Consumer<TvSync.Question> onAsk) {
        return new BackupServer.SyncHost() {
            @Override public List<TvSync.Peer> findTvs() { return peers; }
            @Override public boolean prepareCopy() { return true; }
            @Override public String name() { return name; }
            @Override public String model() { return "Model"; }
            @Override public String version() { return "1.0"; }
            @Override public void ask(TvSync.Question q) {
                if (onAsk != null) onAsk.accept(q);
                if (answer != null) q.settle(answer);
            }
            @Override public void dismiss(TvSync.Question q) { if (dismissed != null) dismissed.set(true); }
        };
    }

    private static TvSync.Peer peer(int port) {
        TvSync.Peer p = new TvSync.Peer();
        p.name = "Other";
        p.ip = "127.0.0.1";
        p.port = port;
        return p;
    }

    private static JSONObject browserSync(int port, String action, JSONObject data) throws Exception {
        String body = data.toString();
        String reply = sendRawHttp(port, "POST /worldtv/sync/" + action + " HTTP/1.1\r\nHost: 127.0.0.1:" + port
                + "\r\nX-WorldTV-Page: 1\r\nContent-Type: application/json\r\nContent-Length: "
                + body.getBytes(StandardCharsets.UTF_8).length + "\r\n\r\n" + body);
        assertTrue(reply.startsWith("HTTP/1.1 200 OK"));
        return new JSONObject(reply.substring(reply.indexOf("\n\n") + 2));
    }

    /** Turned off, the website can't cancel a copy it started any more: the TV does (review of 2026-12-29). */
    @Test
    public void turningTheWebsiteOffCallsOffItsCopy() throws Exception {
        MemoryPrefs a = new MemoryPrefs(), b = new MemoryPrefs();
        CountDownLatch asked = new CountDownLatch(1), gone = new CountDownLatch(1);
        AtomicBoolean dismissed = new AtomicBoolean();
        BackupServer other = new BackupServer(b, new BackupRestore(b, new Stats(b)), tv("Other", null, dismissed, null, asked::countDown), null);
        TvSync.Peer peer = peer(other.start(0));
        peer.id = "other";
        BackupServer local = new BackupServer(Fakes.website(a), new BackupRestore(a, new Stats(a)),
                tv("Local", null, null, Collections.singletonList(peer)), null);
        try {
            int port = local.start(0);
            browserSync(port, "find", new JSONObject());
            String[] result = new String[1];
            Thread page = new Thread(() -> {
                try {
                    result[0] = browserSync(port, "copy", new JSONObject().put("direction", "copy").put("id", "other")).getString("result");
                } catch (Exception | AssertionError e) {
                    result[0] = e.toString();
                }
                gone.countDown();
            });
            page.start();
            assertTrue("the other TV never asked", asked.await(5, TimeUnit.SECONDS));
            local.cancelCopy();
            assertTrue("it still waits for the other TV", gone.await(5, TimeUnit.SECONDS));
            assertEquals("cancelled", result[0]);
            for (int i = 0; i < 50 && !dismissed.get(); i++) Thread.sleep(100);
            assertTrue("the other TV still asks", dismissed.get());
        } finally {
            local.stop();
            other.stop();
        }
        String source = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("src/main/java/app/worldtv/MainActivity.java")), StandardCharsets.UTF_8);
        assertEquals("both settings call it off", 3, source.split("websiteAccessChanged\\(\\);", -1).length);
        assertTrue(source.contains("backupServer.cancelCopy();"));
    }

    @Test
    public void theWebsiteCanLookAndCopyAgainTheMomentItHasAReply() throws Exception {
        // The page may ask again as soon as a reply arrives: by then the TV is no longer busy with the last request.
        // The reply's stream sends the next request the instant it is written, before the handler returns.
        MemoryPrefs a = new MemoryPrefs(), b = new MemoryPrefs();
        BackupServer other = new BackupServer(b, new BackupRestore(b, new Stats(b)), tv("Other", true, null), null);
        TvSync.Peer peer = peer(other.start(0));
        peer.id = "other";
        BackupServer local = new BackupServer(Fakes.website(a), new BackupRestore(a, new Stats(a)),
                tv("Local", null, null, Collections.singletonList(peer)), null);
        try {
            int port = local.start(0);
            assertEquals(1, browserSync(port, "find", new JSONObject()).getJSONArray("peers").length());
            java.lang.reflect.Method handle = BackupServer.class.getDeclaredMethod("handleWebsiteSync",
                    java.io.OutputStream.class, String.class, String.class);
            handle.setAccessible(true);
            JSONObject copy = new JSONObject().put("direction", "send").put("id", peer.id);
            for (String[] route : new String[][]{{"/sync/find", "{}", "find"}, {"/sync/copy", copy.toString(), "copy"}}) {
                JSONObject[] next = new JSONObject[1];
                java.io.ByteArrayOutputStream reply = new java.io.ByteArrayOutputStream() {
                    @Override
                    public void flush() {
                        if (next[0] != null || size() == 0) return;
                        try {
                            next[0] = browserSync(port, route[2], new JSONObject(route[1]));
                        } catch (Exception e) {
                            throw new AssertionError(e);
                        }
                    }
                };
                handle.invoke(local, reply, route[0], route[1]);
                reply.flush();
                assertNotNull(route[2] + ": the reply was never written", next[0]);
                assertNotEquals(route[2] + " again right after a reply", "busy", next[0].optString("result"));
            }
        } finally {
            local.stop();
            other.stop();
        }
    }

    @Test
    public void companionCopiesOnlyAfterTheOtherTvApproves() throws Exception {
        for (boolean send : new boolean[]{true, false}) for (boolean allow : new boolean[]{true, false}) {
            MemoryPrefs a = new MemoryPrefs(), b = new MemoryPrefs();
            a.edit().putString("set_lang", "en").apply();
            b.edit().putString("set_lang", "fr").apply();
            AtomicBoolean reloaded = new AtomicBoolean();
            BackupServer other = new BackupServer(b, new BackupRestore(b, new Stats(b)), tv("Other", allow, null), null);
            TvSync.Peer peer = peer(other.start(0));
            peer.id = "other";
            BackupServer local = new BackupServer(Fakes.website(a), new BackupRestore(a, new Stats(a)),
                    tv("Local", null, null, Collections.singletonList(peer)), () -> reloaded.set(true));
            try {
                int port = local.start(0);
                JSONObject request = new JSONObject().put("direction", send ? "send" : "copy").put("id", peer.id);
                assertEquals("missing", browserSync(port, "copy", request).getString("result"));
                assertEquals(1, browserSync(port, "find", new JSONObject()).getJSONArray("peers").length());
                JSONObject reply = browserSync(port, "copy", request);
                assertEquals(allow ? "done" : "declined", reply.getString("result"));
                assertFalse(reply.has("backup"));
                assertEquals(allow && !send ? "fr" : "en", a.getString("set_lang", ""));
                assertEquals(allow && send ? "en" : "fr", b.getString("set_lang", ""));
                assertEquals(allow && !send, reloaded.get());
            } finally {
                local.stop();
                other.stop();
            }
        }
    }

    @Test
    public void cancelComesTooLateForASetupTheOtherTvTook() throws Exception {
        // The page's Cancel can arrive just after the other TV answered, before this TV looks at the answer. A setup
        // sent there is taken all the same, so the page is told it was done; one that came from there isn't taken.
        MemoryPrefs a = new MemoryPrefs();
        a.edit().putString("set_lang", "en").apply();
        BackupServer local = new BackupServer(Fakes.website(a), new BackupRestore(a, new Stats(a)), tv("Local", null, null), null);
        java.util.concurrent.atomic.AtomicReference<TvSync.Call> copying = copyingOf(local);
        String theirs = "{\"app\":\"WorldTV\",\"version\":1,\"settings\":{\"set_lang\":\"fr\"}}";
        try {
            int port = local.start(0);
            for (boolean send : new boolean[]{true, false}) {
                TvSync.Call call = new TvSync.Call();
                call.backup = send ? null : theirs;
                copying.set(call); // as while the other TV is asked
                assertEquals("cancelled", browserSync(port, "cancel", new JSONObject()).getString("result"));
                assertEquals(send ? "done" : "cancelled", local.copied(call, send, TvSync.Result.DONE));
                assertFalse(local.copying());
            }
            assertEquals("taken after Cancel", "en", a.getString("set_lang", ""));
            // Without Cancel, the same setup from there is taken.
            TvSync.Call call = new TvSync.Call();
            call.backup = theirs;
            copying.set(call);
            assertEquals("done", local.copied(call, false, TvSync.Result.DONE));
            assertEquals("fr", a.getString("set_lang", ""));
            // A send that didn't get through is cancelled when Cancel was chosen.
            TvSync.Call failed = new TvSync.Call();
            copying.set(failed);
            assertEquals("cancelled", browserSync(port, "cancel", new JSONObject()).getString("result"));
            assertEquals("cancelled", local.copied(failed, true, TvSync.Result.FAILED));
        } finally {
            local.stop();
        }
    }

    @Test
    public void radioFiltersPersistAndClear() {
        MemoryPrefs prefs = new MemoryPrefs();
        RadioBrowse filters = new RadioBrowse(prefs);
        filters.country("CA");
        filters.genre("jazz");
        filters.country("US");
        assertEquals("one genre for every country, as TV's category (owner, 2026-12-20)", "jazz", filters.genre());
        filters.country("CA");
        RadioBrowse restored = new RadioBrowse(prefs);
        assertEquals("CA", restored.country());
        assertEquals("jazz", restored.genre());
        Channel music = new Channel(true, "j", "Café FM");
        music.genreMask = RadioGenres.classify("jazz");
        Channel news = new Channel(true, "n", "Cafe News");
        news.genreMask = RadioGenres.classify("news");
        assertEquals(Collections.singletonList(music), restored.query("cafe", "any", false, false).taken(java.util.Arrays.asList(music, news), null));
        assertTrue(restored.query("news", "any", false, false).taken(Collections.singletonList(music), null).isEmpty());
        // Genre counts: the same stations, country and search, with each genre in turn.
        RadioBrowse.Query inCanada = restored.query("cafe", "any", false, false);
        assertEquals("c:CA", inCanada.source()); // the genre and the search are applied on the device
        assertEquals(inCanada.source(), inCanada.withGenre("news").source());
        assertEquals(Collections.singletonList(news), inCanada.withGenre("news").taken(java.util.Arrays.asList(music, news), null));
        assertEquals(2, inCanada.withGenre(null).taken(java.util.Arrays.asList(music, news), null).size());
        restored.clear();
        assertEquals("s:cafe", restored.query("cafe", "any", false, false).source());
        assertEquals("l:fr", restored.query("", "fr", false, false).source());
        // Every station of the countries in prime time since 2026-12-28 (PrimeCountriesTest); the language is applied to them here.
        String prime = restored.query("", "fr", true, false).source();
        assertTrue("other stations are loaded for the Prime time filter: " + prime, prime.startsWith("p:"));
        assertEquals("the same ones whatever the language", prime, restored.query("", "any", true, false).source());
        assertEquals("but a search finds every station anyway", "s:cafe", restored.query("cafe", "any", true, false).source());
        assertNull(new RadioBrowse(prefs).country());
        restored.country("CA");
        assertNull(restored.genre());
    }

    /** Until 1.4.10 each country kept a genre of its own: the one of the country in use is kept, the others go. */
    @Test
    public void radiosGenresPerCountryBecomeOne() {
        MemoryPrefs prefs = new MemoryPrefs();
        prefs.edit().putString("radioCountry", "CA").putString("genre.CA", "jazz").putString("genre.US", "news")
                .putString("genre.*", "rock").commit();
        RadioBrowse radio = new RadioBrowse(prefs);
        assertEquals("jazz", radio.genre());
        radio.country("US");
        assertEquals("jazz", radio.genre());
        for (String key : prefs.getAll().keySet()) assertFalse(key, key.startsWith("genre."));
        prefs.edit().putString("radioCountry", "").putString("genre.*", "rock").putString("genre.CA", "jazz").commit();
        assertEquals("worldwide, the worldwide one", "rock", new RadioBrowse(prefs).genre());
        prefs.edit().clear().putString("radioCountry", "FR").putString("genre.CA", "jazz").commit();
        assertNull("none kept for the country in use: none", new RadioBrowse(prefs).genre());
        assertFalse(prefs.contains("genre.CA"));
    }

    @Test
    public void syncNeedsAnAnswerOnTheOtherTv() throws Exception {
        MemoryPrefs prefs = new MemoryPrefs();
        prefs.edit().putString("set_lang", "es").putString("favorites", "[{\"id\":\"a\"}]").commit();
        AtomicBoolean restored = new AtomicBoolean(false);
        JSONObject mine = new JSONObject("{\"app\":\"WorldTV\",\"settings\":{\"set_lang\":\"fr\"},\"favorites\":[]}");

        BackupServer no = new BackupServer(prefs, new BackupRestore(prefs, new Stats(prefs)), tv("Den", false, null),
                () -> restored.set(true));
        TvSync.Peer p = peer(no.start(0));
        try {
            assertEquals(TvSync.Result.DECLINED, new TvSync.Call().send(p, "Me", mine));
            TvSync.Call copy = new TvSync.Call();
            assertEquals(TvSync.Result.DECLINED, copy.send(p, "Me", null));
            assertNull(copy.backup);
            assertEquals("es", prefs.getString("set_lang", ""));
            assertFalse(restored.get());
            assertNull("finds itself", TvSync.probe("127.0.0.1", p.port));
        } finally {
            no.stop();
        }

        BackupServer yes = new BackupServer(prefs, new BackupRestore(prefs, new Stats(prefs)), tv("Den", true, null),
                () -> restored.set(true));
        p = peer(yes.start(0));
        try {
            TvSync.Call copy = new TvSync.Call();
            assertEquals(TvSync.Result.DONE, copy.send(p, "Me", null));
            assertEquals("es", new JSONObject(copy.backup).getJSONObject("settings").getString("set_lang"));
            assertFalse(restored.get());
            assertEquals(TvSync.Result.FAILED, new TvSync.Call().send(p, "Me", new JSONObject("{\"app\":\"Else\"}")));
            assertEquals("es", prefs.getString("set_lang", ""));
            assertEquals(TvSync.Result.DONE, new TvSync.Call().send(p, "Me", mine));
            assertEquals("fr", prefs.getString("set_lang", ""));
            Fakes.waitUntil(restored::get, 1_000);
            assertTrue(restored.get());
        } finally {
            yes.stop();
        }
    }

    @Test
    public void syncTakesTheNextQuestionOnceTheLastIsAnswered() throws Exception {
        // The TV that took a setup restarts after its reply. A call that comes meanwhile (or any call right after a
        // reply) is a question of its own, not "busy".
        MemoryPrefs prefs = new MemoryPrefs();
        prefs.edit().putString("set_lang", "es").commit();
        java.util.concurrent.CountDownLatch nextDone = new java.util.concurrent.CountDownLatch(1);
        AtomicBoolean restarting = new AtomicBoolean();
        BackupServer srv = new BackupServer(prefs, new BackupRestore(prefs, new Stats(prefs)), tv("Den", true, null), () -> {
            restarting.set(true);
            try {
                nextDone.await(10, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        });
        TvSync.Peer p = peer(srv.start(0));
        try {
            JSONObject mine = new JSONObject("{\"app\":\"WorldTV\",\"settings\":{\"set_lang\":\"fr\"},\"favorites\":[]}");
            assertEquals(TvSync.Result.DONE, new TvSync.Call().send(p, "Me", mine));
            Fakes.waitUntil(restarting::get, 5_000);
            assertTrue("the restart began", restarting.get());
            TvSync.Call copy = new TvSync.Call();
            assertEquals(TvSync.Result.DONE, copy.send(p, "Me", null));
            assertEquals("fr", new JSONObject(copy.backup).getJSONObject("settings").getString("set_lang"));
        } finally {
            nextDone.countDown();
            srv.stop();
        }
    }

    @Test
    public void syncAsksOneQuestionAtATimeAndEndsWhenCancelled() throws Exception {
        MemoryPrefs prefs = new MemoryPrefs();
        AtomicBoolean dismissed = new AtomicBoolean(false);
        java.util.concurrent.CountDownLatch asked = new java.util.concurrent.CountDownLatch(1);
        BackupServer srv = new BackupServer(prefs, new BackupRestore(prefs, new Stats(prefs)),
                tv("Den", null, dismissed, Collections.emptyList(), asked::countDown), null);
        TvSync.Peer p = peer(srv.start(0));
        try {
            TvSync.Call first = new TvSync.Call();
            Thread t = new Thread(() -> first.send(p, "Me", null));
            t.start();
            assertTrue("the first question never reached the TV", asked.await(10, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(TvSync.Result.BUSY, new TvSync.Call().send(p, "Me", null));
            assertFalse(dismissed.get());
            first.cancel();
            Fakes.waitUntil(dismissed::get, 3_000);
            assertTrue(dismissed.get());
        } finally {
            srv.stop();
        }
    }

    @Test
    public void syncRejectsWebPages() throws Exception {
        MemoryPrefs prefs = new MemoryPrefs();
        BackupServer srv = new BackupServer(Fakes.website(prefs), new BackupRestore(prefs, new Stats(prefs)), tv("Den", true, null), null);
        int port = srv.start(0);
        try {
            String host = "Host: 127.0.0.1:" + port + "\r\n";
            assertTrue(sendRawHttp(port, "GET /worldtv/hello HTTP/1.1\r\n" + host + "\r\n").startsWith("HTTP/1.1 403"));
            String hello = sendRawHttp(port, "GET /worldtv/hello HTTP/1.1\r\n" + host + "X-WorldTV-Sync: 1\r\n\r\n");
            assertTrue(hello.startsWith("HTTP/1.1 200") && hello.contains("\"name\":\"Den\""));
            java.util.function.BiPredicate<java.net.InetAddress, java.net.InetAddress> was = TvSync.allowed;
            TvSync.allowed = (from, own) -> false; // a TV on another network
            try {
                assertTrue(sendRawHttp(port, "GET /worldtv/hello HTTP/1.1\r\n" + host + "X-WorldTV-Sync: 1\r\n\r\n").startsWith("HTTP/1.1 403"));
                for (String site : new String[]{"", "/status", "/stats.json", "/backup.json"}) {
                    String answer = sendRawHttp(port, "GET /worldtv" + site + " HTTP/1.1\r\n" + host + "X-WorldTV-Page: 1\r\n\r\n");
                    assertTrue("the website" + site + " as well: " + answer, answer.startsWith("HTTP/1.1 403"));
                }
            } finally {
                TvSync.allowed = was;
            }
            // A page whose own name was pointed at this TV sends the header from there, with that name.
            String renamed = sendRawHttp(port, "GET /worldtv/hello HTTP/1.1\r\nHost: tv.evil.example:" + port
                    + "\r\nX-WorldTV-Sync: 1\r\n\r\n");
            assertTrue(renamed, renamed.startsWith("HTTP/1.1 403"));
            assertFalse(renamed.contains("Den"));
            String post = "POST /worldtv/request HTTP/1.1\r\n" + host + "X-WorldTV-Sync: 1\r\nContent-Length: 2\r\n";
            assertTrue(sendRawHttp(port, post + "Content-Type: application/json\r\nOrigin: http://127.0.0.1:" + port
                    + "\r\n\r\n{}").startsWith("HTTP/1.1 403"));
            assertTrue(sendRawHttp(port, post + "Content-Type: text/plain\r\n\r\n{}").startsWith("HTTP/1.1 415"));
        } finally {
            srv.stop();
        }
    }

    /** A TV that keeps asking is asked about twice, not for good; one Decline may have been a slip, and an Allow starts afresh. */
    @Test
    public void aTvDeclinedTwiceIsntAskedAboutAgainAtOnce() throws Exception {
        MemoryPrefs prefs = new MemoryPrefs();
        java.util.concurrent.atomic.AtomicInteger questions = new java.util.concurrent.atomic.AtomicInteger();
        AtomicBoolean allow = new AtomicBoolean();
        BackupServer srv = new BackupServer(prefs, new BackupRestore(prefs, new Stats(prefs)), tv("Den", null, null, Collections.emptyList(), (TvSync.Question q) -> {
            questions.incrementAndGet();
            q.settle(allow.get());
        }), null);
        TvSync.Peer p = peer(srv.start(0));
        try {
            assertEquals(TvSync.Result.DECLINED, new TvSync.Call().send(p, "Me", null));
            allow.set(true);
            assertEquals("asked again after one", TvSync.Result.DONE, new TvSync.Call().send(p, "Me", null));
            allow.set(false);
            for (int i = 0; i < 5; i++) assertEquals(TvSync.Result.DECLINED, new TvSync.Call().send(p, "Me", null));
            assertEquals("questions on screen", 4, questions.get());
            srv.quietMs = 0; // a minute later
            allow.set(true);
            assertEquals("never asked about again", TvSync.Result.DONE, new TvSync.Call().send(p, "Me", null));
        } finally {
            srv.stop();
        }
    }

    @Test
    public void aSlowOfferDoesntKeepOtherTvsWaiting() throws Exception {
        // The setup another TV offers is read before it takes the turn to ask: while it arrives, another TV can ask.
        MemoryPrefs prefs = new MemoryPrefs();
        prefs.edit().putString("set_lang", "es").commit();
        BackupServer srv = new BackupServer(prefs, new BackupRestore(prefs, new Stats(prefs)), tv("Den", true, null), null);
        TvSync.Peer p = peer(srv.start(0));
        try (Socket slow = new Socket("127.0.0.1", p.port)) {
            OutputStream out = slow.getOutputStream();
            out.write((offerHead(p.port, 1000) + "{\"from\"").getBytes(StandardCharsets.UTF_8));
            out.flush();
            assertTrue("the offer never started", Fakes.waitUntil(() -> readingABody(p.port), 5_000));
            TvSync.Call copy = new TvSync.Call();
            assertEquals(TvSync.Result.DONE, copy.send(p, "Me", null));
            assertEquals("es", new JSONObject(copy.backup).getJSONObject("settings").getString("set_lang"));
        } finally {
            srv.stop();
        }
    }

    /** A request from another TV that offers its setup, whose body is {@code length} bytes long, without the body. */
    private static String offerHead(int port, int length) {
        return "POST /worldtv/offer HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\nX-WorldTV-Sync: 1\r\n"
                + "Content-Type: application/json\r\nContent-Length: " + length + "\r\n\r\n";
    }

    @Test
    public void aQuestionOnScreenDoesntKeepLargeUploadsWaiting() throws Exception {
        // A large setup is read before its question, which may then stay on screen for 45 seconds: meanwhile the
        // website's backups are taken, and another TV's large offer is told this TV is busy.
        MemoryPrefs prefs = new MemoryPrefs();
        prefs.edit().putString("set_lang", "es").commit();
        CountDownLatch asked = new CountDownLatch(1);
        BackupServer srv = new BackupServer(Fakes.website(prefs), new BackupRestore(prefs, new Stats(prefs)),
                tv("Den", null, null, Collections.emptyList(), asked::countDown), null);
        TvSync.Peer p = peer(srv.start(0));
        TvSync.Call first = new TvSync.Call();
        JSONObject mine = new JSONObject(largeBackup("de"));
        Thread offering = new Thread(() -> first.send(p, "Me", mine));
        try {
            offering.start();
            assertTrue("the first offer never reached the screen", asked.await(10, TimeUnit.SECONDS));
            String offer = new JSONObject().put("from", "Them").put("backup", new JSONObject(largeBackup("it"))).toString();
            String second = sendRawHttp(p.port, offerHead(p.port, offer.getBytes(StandardCharsets.UTF_8).length) + offer);
            assertTrue(second, second.startsWith("HTTP/1.1 409"));
            assertEquals(TvSync.Result.BUSY, new TvSync.Call().send(p, "Them", new JSONObject(largeBackup("it"))));
            String backup = largeBackup("fr");
            String reply = sendRawHttp(p.port, restoreHead(p.port, backup.length()) + backup);
            assertTrue(reply, reply.startsWith("HTTP/1.1 200 OK"));
            assertEquals("fr", prefs.getString("set_lang", ""));
        } finally {
            first.cancel();
            offering.join(10_000);
            srv.stop();
        }
    }

    /**
     * A setup that is allowed on screen is taken apart once more to be applied. That waits for a large upload from
     * the website that is being read at that moment: applied beside it, the two together took the memory that large
     * bodies are read one at a time to save.
     */
    @Test
    public void aSetupAllowedOnScreenWaitsForALargeUploadToBeDoneWith() throws Exception {
        for (boolean doneInTime : new boolean[]{false, true}) {
            MemoryPrefs prefs = new MemoryPrefs();
            prefs.edit().putString("set_lang", "es").commit();
            java.util.concurrent.atomic.AtomicReference<TvSync.Question> question = new java.util.concurrent.atomic.AtomicReference<>();
            CountDownLatch asked = new CountDownLatch(1);
            BackupServer srv = new BackupServer(Fakes.website(prefs), new BackupRestore(prefs, new Stats(prefs)),
                    tv("Den", null, null, Collections.emptyList(), (TvSync.Question q) -> {
                        question.set(q);
                        asked.countDown();
                    }), null);
            srv.restoreTurnMs = doneInTime ? 20_000 : 300;
            TvSync.Peer p = peer(srv.start(0));
            TvSync.Call call = new TvSync.Call();
            java.util.concurrent.atomic.AtomicReference<TvSync.Result> result = new java.util.concurrent.atomic.AtomicReference<>();
            JSONObject mine = new JSONObject(largeBackup("de"));
            Thread offering = new Thread(() -> result.set(call.send(p, "Me", mine)));
            try (Socket website = new Socket("127.0.0.1", p.port)) {
                offering.start();
                assertTrue("the offer never reached the screen", asked.await(10, TimeUnit.SECONDS));
                // The website starts a large upload and is slow about the rest of it. (It turns out not to be a
                // backup: one that is taken makes WorldTV start anew, and no setup is taken after it.)
                String upload = largeBackup("fr").replace("\"app\":\"WorldTV\"", "\"app\":\"Another\"");
                OutputStream out = website.getOutputStream();
                out.write((restoreHead(p.port, upload.length()) + upload.substring(0, 10)).getBytes(StandardCharsets.UTF_8));
                out.flush();
                assertTrue("the upload never started", Fakes.waitUntil(() -> readingABody(p.port), 5_000));
                assertTrue(question.get().settle(true)); // Allow, on the TV
                if (doneInTime) {
                    // The setup isn't taken beside the upload…
                    assertFalse("it didn't wait for the upload", Fakes.waitUntil(() -> result.get() != null, 700));
                    assertEquals("es", prefs.getString("set_lang", ""));
                    // …but after it: once the upload is read and refused, the other TV's setup sets German.
                    out.write(upload.substring(10).getBytes(StandardCharsets.UTF_8));
                    out.flush();
                    offering.join(10_000);
                    assertEquals(TvSync.Result.DONE, result.get());
                    assertEquals("de", prefs.getString("set_lang", ""));
                } else {
                    // An upload that goes on and on: the other TV hears that this one is busy, and nothing is taken.
                    offering.join(10_000);
                    assertEquals(TvSync.Result.BUSY, result.get());
                    assertEquals("es", prefs.getString("set_lang", ""));
                }
            } finally {
                call.cancel();
                offering.join(10_000);
                srv.stop();
            }
        }
    }

    @Test
    public void aLargeOfferWhileAnotherIsArrivingIsToldBusy() throws Exception {
        // Large setups are read one at a time: another TV's large offer meanwhile hears that this TV is busy, as it
        // does while a question is on screen, not that the copy failed.
        MemoryPrefs prefs = new MemoryPrefs();
        prefs.edit().putString("set_lang", "es").commit();
        BackupServer srv = new BackupServer(prefs, new BackupRestore(prefs, new Stats(prefs)), tv("Den", true, null), null);
        TvSync.Peer p = peer(srv.start(0));
        try (Socket slow = new Socket("127.0.0.1", p.port)) {
            OutputStream out = slow.getOutputStream();
            out.write((offerHead(p.port, 100_000) + "{\"from\"").getBytes(StandardCharsets.UTF_8)); // and no more yet
            out.flush();
            assertTrue("the first offer never started", Fakes.waitUntil(() -> readingABody(p.port), 5_000));
            assertEquals(TvSync.Result.BUSY, new TvSync.Call().send(p, "Them", new JSONObject(largeBackup("fr"))));
            assertEquals("es", prefs.getString("set_lang", ""));
        } finally {
            srv.stop();
        }
    }

    @Test
    public void syncRefusesASetupTooLargeToSendOn() throws Exception {
        // A reply may be larger than the limit (older TVs indent it), but the setup in it, as this TV keeps it, may
        // not: it could no longer be downloaded or sent on. {"app":"WorldTV","x":""} is 24 characters.
        // With "é", two bytes as UTF-8, it is the bytes that count, not the characters.
        for (String letter : new String[]{"a", "é"}) for (int extra : new int[]{0, 1}) {
            int size = letter.getBytes(StandardCharsets.UTF_8).length;
            String setup = "{\"app\":\"WorldTV\",\"x\":\"" + letter.repeat((BackupServer.MAX_BODY_BYTES - 24) / size + extra) + "\"}";
            assertEquals(BackupServer.MAX_BODY_BYTES + extra * size, setup.getBytes(StandardCharsets.UTF_8).length);
            if (size > 1) assertTrue("too long by its characters alone", setup.length() <= BackupServer.MAX_BODY_BYTES);
            try (java.net.ServerSocket other = answering("{\"result\":\"done\",\"backup\":" + setup + "}")) {
                TvSync.Call copy = new TvSync.Call();
                TvSync.Result result = copy.send(peer(other.getLocalPort()), "Me", null);
                if (extra == 0) {
                    assertEquals(TvSync.Result.DONE, result);
                    assertEquals(setup, copy.backup);
                } else {
                    assertEquals(TvSync.Result.FAILED, result);
                    assertNull(copy.backup);
                }
            }
        }
    }

    @Test
    public void theTestServerGoesOnAfterAHandlerFailsAndReadsBodiesByTheByte() throws Exception {
        try (java.net.ServerSocket server = TestServer.start(r -> {
            if (r.path.equals("/fail")) throw new IllegalStateException("made up for the test");
            return TestServer.reply(200, "", "fine");
        })) {
            int port = server.getLocalPort();
            String failed = sendRawHttp(port, "GET /fail HTTP/1.1\r\n\r\n");
            assertTrue(failed, failed.startsWith("HTTP/1.1 500"));
            assertTrue(sendRawHttp(port, "GET /next HTTP/1.1\r\n\r\n").endsWith("\nfine\n"));
            // 100 characters of two bytes each: Content-Length counts bytes.
            String reply = sendRawHttp(port, "POST /next HTTP/1.1\r\nContent-Length: 200\r\n\r\n" + "é".repeat(100));
            assertTrue(reply, reply.endsWith("\nfine\n"));
        }
    }

    /** Answers every request with the same reply: a stand-in for a faulty or hostile device on port 8765. */
    private static java.net.ServerSocket answering(String body) throws IOException {
        return TestServer.start(r -> TestServer.reply(200, "Content-Type: application/json\r\n", body));
    }

    @Test
    public void jsonNestedTooDeepIsRefusedInsteadOfClosingWorldTV() throws Exception {
        // Android's JSON parser calls itself once per "[": this many overflow the stack.
        String nested = "[".repeat(200_000);
        MemoryPrefs prefs = new MemoryPrefs();
        AtomicBoolean restored = new AtomicBoolean(false);
        BackupServer srv = new BackupServer(Fakes.website(prefs), new BackupRestore(prefs, new Stats(prefs)), tv("Den", true, null), () -> restored.set(true));
        int port = srv.start(0);
        try {
            String host = "Host: 127.0.0.1:" + port + "\r\n", length = "Content-Type: application/json\r\nContent-Length: " + nested.length() + "\r\n\r\n";
            // From another TV, and from the website
            assertTrue(sendRawHttp(port, "POST /worldtv/offer HTTP/1.1\r\n" + host + "X-WorldTV-Sync: 1\r\n" + length + nested).startsWith("HTTP/1.1 400"));
            assertTrue(sendRawHttp(port, "POST /worldtv/restore HTTP/1.1\r\n" + host + "X-WorldTV-Page: 1\r\n" + length + nested).startsWith("HTTP/1.1 400"));
            assertFalse(restored.get());
            // and it still answers afterwards
            assertTrue(sendRawHttp(port, "GET /worldtv/hello HTTP/1.1\r\n" + host + "X-WorldTV-Sync: 1\r\n\r\n").startsWith("HTTP/1.1 200"));
        } finally {
            srv.stop();
        }

        // The other way round: a device that answers this TV with such a reply.
        try (java.net.ServerSocket other = answering(nested)) {
            assertEquals(TvSync.Result.FAILED, new TvSync.Call().send(peer(other.getLocalPort()), "Me", null));
        }
    }

    @Test
    public void syncCleansNamesAndKnowsAddresses() throws Exception {
        assertEquals("Den 2", TvSync.cleanName(" Den\n\t2 ", "x"));
        assertEquals("x", TvSync.cleanName("\u0000", "x"));
        assertTrue(TvSync.isIpv4("192.168.1.20"));
        assertFalse(TvSync.isIpv4("192.168.1.256"));
    }

    /** The rule is asked on both sides: by a TV that is called, by one that looks for others, and before it copies. */
    @Test
    public void whatIsNotOnTheTvsNetworkNeitherSyncsNorIsFound() throws Exception {
        List<String> asked = java.util.Collections.synchronizedList(new ArrayList<>());
        java.net.ServerSocket other = TestServer.start(r -> {
            asked.add(r.path);
            return TestServer.reply(200, "Content-Type: application/json\r\n", "{\"app\":\"WorldTV\",\"id\":\"other\",\"name\":\"Den\",\"result\":\"declined\"}");
        });
        java.util.function.BiPredicate<java.net.InetAddress, java.net.InetAddress> was = TvSync.allowed;
        try {
            int port = other.getLocalPort();
            assertEquals("Den", TvSync.probe("127.0.0.1", port).name);
            assertEquals(TvSync.Result.DECLINED, new TvSync.Call().send(peer(port), "Me", null));
            asked.clear();
            List<String> ways = java.util.Collections.synchronizedList(new ArrayList<>());
            TvSync.allowed = (from, own) -> !ways.add(from.getHostAddress() + " from " + own.getHostAddress());
            assertNull(TvSync.probe("127.0.0.1", port));
            assertEquals(TvSync.Result.FAILED, new TvSync.Call().send(peer(port), "Me", null));
            assertEquals("nothing is sent there", java.util.Collections.emptyList(), asked);
            try (java.net.ServerSocket silent = new java.net.ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))) {
                silent.setSoTimeout(500);
                assertNull(TvSync.probe("127.0.0.1", silent.getLocalPort()));
                org.junit.Assert.assertThrows("not even a connection is made", java.net.SocketTimeoutException.class, silent::accept);
                ways.remove(ways.size() - 1);
            }
            assertEquals("by the address the system would use", java.util.Arrays.asList("127.0.0.1 from 127.0.0.1", "127.0.0.1 from 127.0.0.1"), ways);
        } finally {
            TvSync.allowed = was;
            other.close();
        }
    }

    /** Only a VPN that is in the way is told of: when the home network is reached through it, not when there is none. */
    @Test
    public void aVpnThatStopsASyncIsNamed() throws Exception {
        java.util.function.Predicate<java.net.InetAddress> was = TvSync.ofVpn;
        java.util.function.BiPredicate<java.net.InetAddress, java.net.InetAddress> rule = TvSync.allowed;
        MemoryPrefs a = new MemoryPrefs();
        BackupServer local = new BackupServer(Fakes.website(a), new BackupRestore(a, new Stats(a)), tv("Local", null, null), null);
        local.near = (from, own) -> true; // the browser is at home; only the way to the other TV isn't
        try {
            int port = local.start(0);
            TvSync.ofVpn = own -> false;
            assertFalse(TvSync.vpnInTheWay("127.0.0.1"));
            assertFalse(browserSync(port, "find", new JSONObject()).getBoolean("vpn"));
            TvSync.allowed = (from, own) -> false;
            assertEquals("not a VPN's doing", TvSync.Result.FAILED, new TvSync.Call().send(peer(port), "Me", null));
            TvSync.ofVpn = own -> true;
            assertTrue("the home network is reached through it", TvSync.vpnInTheWay("127.0.0.1"));
            assertFalse("no home network: turning the VPN off wouldn't help", TvSync.vpnInTheWay(null));
            String[][] next = {{"192.168.1.2", "192.168.1.3"}, {"192.168.1.1", "192.168.1.3"}, {"192.168.1.3", "192.168.1.2"},
                    {"192.168.1.130", "192.168.1.131"}, {"192.168.1.254", "192.168.1.252"}, {"192.168.1.252", "192.168.1.253"}};
            for (String[] n : next) assertEquals("in its network, and not the router", n[1], TvSync.neighbour(n[0]));
            assertEquals(TvSync.Result.VPN, new TvSync.Call().send(peer(port), "Me", null));
            org.junit.Assume.assumeNotNull(BackupServer.syncIp());
            assertTrue("the website is told", browserSync(port, "find", new JSONObject()).getBoolean("vpn"));
        } finally {
            TvSync.ofVpn = was;
            TvSync.allowed = rule;
            local.stop();
        }
    }

    /** Syncing is for the network this TV is on: never over a VPN, on this TV or on the router (owner, 2026-12-29). */
    @Test
    public void syncTakesOnlyTheTvsOwnNetworkAndNoVpn() throws Exception {
        java.net.InetAddress tv = java.net.InetAddress.getByName("192.168.1.2");
        assertTrue("next to it", TvSync.inNetwork(java.net.InetAddress.getByName("192.168.1.20"), tv, 24));
        assertTrue("a larger home network", TvSync.inNetwork(java.net.InetAddress.getByName("192.168.3.20"), tv, 22));
        assertFalse("one that ends before", TvSync.inNetwork(java.net.InetAddress.getByName("192.168.4.20"), tv, 22));
        assertFalse("a device on the router's VPN", TvSync.inNetwork(java.net.InetAddress.getByName("10.8.0.6"), tv, 24));
        assertFalse("another kind of address", TvSync.inNetwork(java.net.InetAddress.getByName("fd12::20"), tv, 24));
        assertFalse("a network without a size", TvSync.inNetwork(java.net.InetAddress.getByName("8.8.8.8"), tv, 0));
        for (String vpn : new String[]{"tun0", "tap0", "ppp0", "wg0", "ipsec0"}) assertTrue(vpn, BackupServer.isVpn(vpn));
        for (String home : new String[]{"wlan0", "eth0", "ap0"}) assertFalse(home, BackupServer.isVpn(home));

        java.net.InetAddress own8 = java.net.InetAddress.getByName("10.8.0.2"), next = java.net.InetAddress.getByName("10.8.0.6");
        assertTrue("a home network with those addresses", TvSync.maySync(next, own8, "eth0", 24));
        assertFalse("the same on this TV's VPN", TvSync.maySync(next, own8, "tun0", 24));
        assertTrue("itself", TvSync.maySync(java.net.InetAddress.getLoopbackAddress(), java.net.InetAddress.getLoopbackAddress()));
        assertFalse("an address that isn't this TV's", TvSync.maySync(java.net.InetAddress.getByName("203.0.113.20"), java.net.InetAddress.getByName("203.0.113.2")));
        // This computer's own network, as the TV's would be.
        String ip = BackupServer.syncIp();
        org.junit.Assume.assumeNotNull(ip);
        java.net.InetAddress own = java.net.InetAddress.getByName(ip);
        assertTrue("its own network", TvSync.maySync(own, own));
        assertFalse("a private address of another network, which was taken before", TvSync.maySync(java.net.InetAddress.getByName(ip.startsWith("10.") ? "192.168.77.6" : "10.77.0.6"), own));
    }

    @Test
    public void backupExportAndImportTolerateCorruptEntries() throws Exception {
        MemoryPrefs prefs = new MemoryPrefs();
        prefs.edit()
                .putString("set_lang", "de")
                .putString("favorites", "NOT_JSON")
                .putString("recents", "[{\"id\":\"a\"}]")
                .commit();
        JSONObject exported = new JSONObject(BackupServer.exportBackup(new Stores(prefs)));
        assertEquals("WorldTV", exported.getString("app"));
        assertEquals("de", exported.getJSONObject("settings").getString("set_lang"));
        assertEquals(0, exported.getJSONArray("favorites").length());
        assertEquals(1, exported.getJSONArray("recents").length());

        // Reject arbitrary non-WorldTV JSON
        try {
            new BackupRestore(prefs, new Stats(prefs)).apply("{\"settings\":{\"set_lang\":\"xx\"}}");
            fail("Expected JSONException for non-WorldTV backup");
        } catch (JSONException expected) {
        }
    }

    // ---- 5. Customs M3U / PLS parser security & bounds ----

    @Test
    public void customsPlaylistValidatesSchemesAndCapsPls() {
        String pls = "[playlist]\n"
                + "File1=file:///etc/passwd\n"
                + "Title1=Bad Local\n"
                + "File2=javascript:alert(1)\n"
                + "Title2=Bad JS\n"
                + "File3=https://stream.example.com/live.mp3\n"
                + "Title3=Good Radio\n";
        List<Channel> parsed = Customs.parsePlaylist(true, "", "https://example.com/list.pls", pls);
        assertEquals(1, parsed.size());
        assertEquals("Good Radio", parsed.get(0).name);
        assertEquals("https://stream.example.com/live.mp3", parsed.get(0).sources.get(0).url);

        // HLS masquerading as .m3u returns single stream
        String hls = "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-STREAM-INF:BANDWIDTH=1000000\nseg.m3u8\n";
        List<Channel> hlsOut = Customs.parsePlaylist(false, "My HLS", "https://example.com/live.m3u", hls);
        assertEquals(1, hlsOut.size());
        assertEquals("https://example.com/live.m3u", hlsOut.get(0).sources.get(0).url);

        // PLS cap at 2000
        StringBuilder hugePls = new StringBuilder("[playlist]\n");
        for (int i = 1; i <= 2100; i++) {
            hugePls.append("File").append(i).append("=https://s.example.com/").append(i).append(".mp3\n");
        }
        List<Channel> capped = Customs.parsePlaylist(true, "", "https://example.com/huge.pls", hugePls.toString());
        assertEquals(2000, capped.size());

        // Group titles: "a ; b" becomes "a / b", and a long run of spaces doesn't take quadratic time.
        assertEquals("News / Kids / Talk", Customs.groups(" News ; Kids;  Talk "));
        assertEquals("News", Customs.groups("News"));
        StringBuilder spaces = new StringBuilder("#EXTM3U\n#EXTINF:-1 group-title=\"x");
        for (int i = 0; i < 200_000; i++) spaces.append(' ');
        spaces.append("y\",Slow\nhttps://a.example/1\n");
        long t0 = System.nanoTime();
        List<Channel> slow = Customs.parsePlaylist(false, "", "https://example.com/list.m3u", spaces.toString());
        assertTrue("group title parsing took too long", System.nanoTime() - t0 < 2_000_000_000L);
        assertEquals(1, slow.size());
    }

    // ---- 6. Corrupted JSON resilience in Favorites, Recents, Stats ----

    @Test
    public void storageClassesSkipCorruptItemsInsteadOfDroppingAll() {
        MemoryPrefs prefs = new MemoryPrefs();
        String mixed = "[\"corrupt_string\",{\"radio\":false,\"id\":\"ok1\",\"name\":\"Good TV\",\"sources\":[{\"url\":\"https://a.example/1.m3u8\"}]}]";
        prefs.edit()
                .putString("favorites", mixed)
                .putString("recents", mixed)
                .putString("custom", mixed)
                .putString("stats", "{\"ch\":[\"bad\",{\"k\":\"tv:ok1\",\"n\":\"Good TV\",\"c\":\"US\",\"r\":false,\"ms\":120000}],\"days\":{\"bad\":\"oops\",\"2026-12-10\":[60000,0]}}")
                .commit();

        assertEquals(1, new ChannelGroups(prefs, "Favorites").list("Favorites", false).size());
        assertEquals(1, new Recents(prefs).list(false, 10).size());
        assertEquals(1, new Customs(prefs).list(false).size());
        Stats st = new Stats(prefs);
        assertEquals(120000L, st.msFor("tv:ok1"));
        assertEquals(60000L, st.dayTotal("2026-12-10"));
    }

    @Test
    public void focusLayoutSupportsEveryMainPaneAndRemoteNavigation() {
        MultiLayout layout = new MultiLayout();
        for (int n = 2; n <= 4; n++) {
            for (int main = 0; main < n; main++) {
                layout.select(main);
                int[][] tiles = layout.rects(1921, 1081, n);
                int left = 1383; // the main pane takes 72% of 1921
                assertArrayEquals(new int[]{0, 0, left, 1081}, tiles[main]);
                int pane = layout.move(n, main, 1);
                int y = 0;
                for (int row = 0; row < n - 1; row++) {
                    assertTrue(layout.isSide(pane));
                    assertEquals(left, tiles[pane][0]);
                    assertEquals(y, tiles[pane][1]);
                    assertEquals(1921 - left, tiles[pane][2]);
                    y += tiles[pane][3];
                    assertEquals(main, layout.move(n, pane, 3));
                    assertEquals(pane, layout.move(n, main, 1));
                    int next = layout.move(n, pane, 2);
                    if (row < n - 2) assertEquals(pane, layout.move(n, next, 0));
                    pane = next;
                }
                assertEquals(1081, y);
            }
        }
        layout.remove(1);
        assertEquals(0, layout.rects(1920, 1080, 3)[2][0]);
        layout.remove(2);
        assertEquals(0, layout.rects(1920, 1080, 2)[0][0]);
        layout.select(-1);
        assertArrayEquals(new int[]{480, 540, 960, 540}, layout.rects(1920, 1080, 3)[2]);
        assertEquals(3, layout.move(4, 1, 2));
    }

    @Test
    public void staleRadioCallbacksCannotResumePlayback() {
        RandomPlayback pick = new RandomPlayback();
        pick.begin();
        int old = pick.token();
        pick.cancel();
        assertFalse(pick.accepts(old));
        pick.begin();
        assertFalse(pick.accepts(old));
        int current = pick.token();
        assertTrue(pick.accepts(current));
        assertTrue(pick.retry());
        assertFalse(pick.accepts(current));
    }

    @Test
    public void largeBackupReplacesSettingsAndBlocksStaleStats() throws Exception {
        MemoryPrefs source = new MemoryPrefs(), target = new MemoryPrefs();
        JSONArray channels = new JSONArray();
        for (int i = 0; i < 2001; i++) channels.put(new JSONObject(Fakes.channel("channel" + i, "Channel " + i, "https://tv.example/" + i).toJson().toString()));
        source.edit().putString("custom", channels.toString()).putString("favorites", channels.toString())
                .putString("set_multiFocus", "on").putString("stats", "{\"days\":{}}").apply();
        target.edit().putString("set_lang", "fr").putString("other", "keep").apply();
        Stats old = new Stats(target);
        old.tried(new Channel(false, "a", "A"));
        new BackupRestore(target, old).apply(BackupServer.exportBackup(new Stores(source)));
        old.save();
        assertEquals("{\"days\":{}}", target.getString("stats", ""));
        assertFalse(target.contains("set_lang"));
        assertEquals("on", target.getString("set_multiFocus", ""));
        assertEquals("keep", target.getString("other", ""));
        assertEquals(2001, new Customs(target).list(false).size());
        assertEquals(2001, new ChannelGroups(target, "Favorites").list("Favorites", false).size());
    }

    @Test
    public void failedRestoreRollsBackAndResumesStats() throws Exception {
        MemoryPrefs prefs = new MemoryPrefs();
        prefs.edit().putString("set_lang", "fr").apply();
        prefs.failCommit = true;
        Stats stats = new Stats(prefs);
        try {
            new BackupRestore(prefs, stats).apply("{\"app\":\"WorldTV\",\"settings\":{}}");
            fail("Expected write failure");
        } catch (IOException expected) {
            assertEquals("fr", prefs.getString("set_lang", ""));
        }
        stats.tried(new Channel(false, "a", "A"));
        stats.save();
        assertTrue(prefs.contains("stats"));
    }

    @Test
    public void statsWaitingToBeWrittenSurviveAFailedRestore() throws Exception {
        MemoryPrefs prefs = new MemoryPrefs();
        prefs.edit().putString("set_lang", "fr").apply(); // something for the restore to write: one that changes nothing writes nothing
        Stats stats = new Stats(prefs);
        // The background thread is busy, so the stats saved just before the restore haven't been written yet.
        java.util.concurrent.CountDownLatch busy = new java.util.concurrent.CountDownLatch(1);
        Stats.writer().execute(() -> {
            try {
                busy.await();
            } catch (InterruptedException ignored) {
            }
        });
        stats.add(Fakes.channel("a", "A", "https://a.example/1"), null, null, 5 * 60_000);
        stats.saveSoon();
        prefs.failCommit = true;
        try {
            new BackupRestore(prefs, stats).apply("{\"app\":\"WorldTV\",\"settings\":{}}");
            fail("Expected write failure");
        } catch (IOException expected) {
            // the restore failed, so what was there before stays
        }
        prefs.failCommit = false;
        busy.countDown();
        Stats.writer().submit(() -> {}).get(10, java.util.concurrent.TimeUnit.SECONDS);
        stats.save(); // leaving WorldTV, with nothing played since
        assertEquals(5 * 60_000, new Stats(prefs).total(false));
    }

    @Test
    public void legacyCustomIdsMigrateAcrossCollectionsAndStats() throws Exception {
        String a = "https://example.org/Aa", b = "https://example.org/BB";
        assertEquals(a.hashCode(), b.hashCode());
        Channel first = Customs.make(false, "First", a, null);
        Channel second = Customs.make(false, "Second", b, null);
        assertNotEquals(first.key(), second.key());
        String id = "custom:" + Integer.toHexString(a.hashCode()) + ":" + a.length();
        JSONObject legacy = first.toJson().put("id", id);
        String list = new JSONArray().put(legacy).toString();
        JSONObject entry = new JSONObject().put("k", "tv:" + id).put("ms", 123).put("j", legacy.toString());
        MemoryPrefs prefs = new MemoryPrefs();
        prefs.edit().putString("custom", list).putString("favorites", list).putString("recents", list)
                .putString("stats", new JSONObject().put("ch", new JSONArray().put(entry)).toString()).apply();
        Customs customs = new Customs(prefs);
        customs.addAll(Collections.singletonList(second));
        assertEquals(2, customs.list(false).size());
        assertTrue(new ChannelGroups(prefs, "Favorites").contains(first.key()));
        assertEquals(first.key(), new Recents(prefs).list(false, 1).get(0).key());
        assertEquals(123, new Stats(prefs).msFor(first.key()));
    }

    @Test
    public void recycledLogoTargetsShareWorkAndSkipAbandonedRequests() {
        PendingImages<String> pending = new PendingImages<>();
        assertTrue(pending.attach("logo", "preview"));
        assertFalse(pending.attach("logo", "fullscreen"));
        assertTrue(pending.start("logo"));
        pending.detach("logo", "preview");
        assertEquals(Collections.singleton("fullscreen"), pending.finish("logo"));
        assertTrue(pending.attach("next", "row"));
        pending.detach("next", "row");
        assertFalse(pending.start("next"));
        assertTrue(pending.attach("next", "row"));
    }

    @Test
    public void logosThatFailedForNowAreTriedAgain() throws Exception {
        FailedImages failed = new FailedImages();
        assertFalse(failed.skip("a", 1_000));
        // No network when WorldTV opened: left alone for a minute, then asked for again.
        failed.add("a", false, 1_000);
        assertTrue(failed.skip("a", 1_001));
        assertTrue(failed.skip("a", 60_999));
        assertFalse(failed.skip("a", 61_000));
        assertFalse(failed.skip("a", 61_001)); // and no longer remembered as failed
        // Not a picture, or no such file: not asked for again.
        failed.add("b", true, 1_000);
        assertTrue(failed.skip("b", 1_000 + 24 * 3_600_000L));
        // It doesn't grow without end.
        for (int i = 0; i < 1_000; i++) failed.add("u" + i, true, 0);
        int kept = 0;
        for (int i = 0; i < 1_000; i++) if (failed.skip("u" + i, 0)) kept++;
        assertEquals(500, kept);
        // The newest kept, the oldest gone.
        assertTrue(failed.skip("u999", 0));
        assertFalse(failed.skip("u0", 0));

        // Which failures are for good
        assertTrue(Http.isGone(new Http.Status(404)));
        assertTrue(Http.isGone(new Http.Status(410)));
        assertTrue(Http.isGone(new Http.Status(403)));
        assertFalse(Http.isGone(new Http.Status(503)));
        assertFalse(Http.isGone(new Http.Status(429)));
        assertFalse(Http.isGone(new Http.Status(408)));
        assertFalse(Http.isGone(new java.net.UnknownHostException("logos.example")));
        assertFalse(Http.isGone(new java.net.SocketTimeoutException()));
        assertTrue(Http.isGone(new java.net.MalformedURLException("no protocol")));
        try {
            Http.getBytes("https://[bad", 10);
            fail("fetched a malformed address");
        } catch (IOException e) {
            assertTrue(e.toString(), Http.isGone(e));
        }
    }

    @Test
    public void aSaveThatCantBeFinishedKeepsTheOldFile() throws Exception {
        File dir = Fakes.tempDir();
        File dest = new File(dir, "channels.json");
        Util.writeAtomically(dest, out -> out.write("first".getBytes(StandardCharsets.UTF_8)));
        try {
            Util.writeAtomically(dest, out -> {
                out.write("second".getBytes(StandardCharsets.UTF_8));
                // The half-written copy disappears before it can take the old one's place (cleared away meanwhile).
                for (File f : dir.listFiles((d, n) -> n.endsWith(".part"))) assertTrue(f.delete());
            });
            fail("a save that never happened was reported as saved");
        } catch (IOException expected) {
            // reported
        }
        assertEquals("first", Fakes.read(dest));
    }

    @Test
    public void filesAreReplacedOnlyByCompleteOnes() throws Exception {
        File dir = Fakes.tempDir();
        File dest = new File(new File(dir, "sub"), "list.json"); // its folder is made when needed
        Util.writeAtomically(dest, out -> out.write("first".getBytes(StandardCharsets.UTF_8)));
        assertEquals("first", Fakes.read(dest));
        try {
            Util.writeAtomically(dest, out -> {
                out.write("half of the sec".getBytes(StandardCharsets.UTF_8));
                throw new IOException("connection lost");
            });
            fail("a failed write was reported as saved");
        } catch (IOException expected) {
            assertEquals("connection lost", expected.getMessage());
        }
        assertEquals("first", Fakes.read(dest));
        assertArrayEquals(new String[]{"list.json"}, dest.getParentFile().list()); // nothing unfinished left behind
        Util.writeAtomically(dest, out -> out.write("second".getBytes(StandardCharsets.UTF_8)));
        assertEquals("second", Fakes.read(dest));
        assertArrayEquals(new String[]{"list.json"}, dest.getParentFile().list());

        // What a closed WorldTV left half-written is cleared away later; a download still running isn't.
        File old = new File(dir, "channels.json.123.part"), running = new File(dir, "radio.json.456.part"), kept = new File(dir, "channels.json");
        for (File f : new File[]{old, running, kept}) assertTrue(f.createNewFile());
        long now = 1_800_000_000_000L;
        assertTrue(old.setLastModified(now - 11 * 60_000) && running.setLastModified(now - 30_000) && kept.setLastModified(now - 3_600_000));
        Util.deleteUnfinished(dir, now);
        assertFalse(old.exists());
        assertTrue(running.exists());
        assertTrue(kept.exists());
    }

    /** Files of {@code bytes} each, named by their age in minutes, used that long before {@code now}. */
    private static void filesUsedAgo(File dir, long now, int bytes, int... minutes) throws IOException {
        for (int m : minutes) {
            File f = new File(dir, m + ".bin");
            java.nio.file.Files.write(f.toPath(), new byte[bytes]);
            assertTrue(f.setLastModified(now - m * 60_000L));
        }
    }

    private static Set<String> names(File dir) {
        return new HashSet<>(java.util.Arrays.asList(dir.list()));
    }

    @Test
    public void downloadsKeptOnDiskStayWithinTheirLimitsTheLastUsedFirst() throws Exception {
        long now = 1_800_000_000_000L;
        java.io.FileFilter lists = f -> f.getName().endsWith(".bin");

        // Within both limits: nothing goes, also not past the smaller size it trims down to.
        File dir = Fakes.tempDir();
        filesUsedAgo(dir, now, 100, 5, 1, 3);
        Util.trim(dir, lists, 3, 300, 150, now);
        assertEquals(new HashSet<>(Arrays.asList("1.bin", "3.bin", "5.bin")), names(dir));

        // Too many: the ones used least recently go, whatever order they were made in. Other files don't count.
        File other = new File(dir, "notes.txt");
        java.nio.file.Files.write(other.toPath(), new byte[1000]);
        assertTrue(other.setLastModified(now - 99 * 60_000L));
        filesUsedAgo(dir, now, 100, 2, 9);
        Util.trim(dir, lists, 3, 10_000, 10_000, now);
        assertEquals(new HashSet<>(Arrays.asList("1.bin", "2.bin", "3.bin", "notes.txt")), names(dir));

        // Too large: down to the smaller size, so the next download doesn't trim again; unfinished writes go too.
        dir = Fakes.tempDir();
        filesUsedAgo(dir, now, 100, 4, 2, 6, 1, 3);
        File unfinished = new File(dir, "x.bin.7" + Util.PART);
        assertTrue(unfinished.createNewFile() && unfinished.setLastModified(now - Util.UNFINISHED_MS - 1));
        Util.trim(dir, null, Integer.MAX_VALUE, 450, 300, now);
        assertEquals(new HashSet<>(Arrays.asList("1.bin", "2.bin", "3.bin")), names(dir));

        // The one used last stays, even alone over the limit.
        dir = Fakes.tempDir();
        filesUsedAgo(dir, now, 500, 8, 2);
        Util.trim(dir, null, 5, 400, 400, now);
        assertEquals(new HashSet<>(Arrays.asList("2.bin")), names(dir));
    }

    @Test
    public void streamsAreReadOnlyUpToTheirLimit() throws Exception {
        byte[] ten = "0123456789".getBytes(StandardCharsets.US_ASCII);
        assertArrayEquals(ten, Util.readAll(new java.io.ByteArrayInputStream(ten), 10));
        try {
            Util.readAll(new java.io.ByteArrayInputStream(ten), 9);
            fail("read past the limit");
        } catch (IOException expected) {
            // refused
        }
        assertArrayEquals("0123".getBytes(StandardCharsets.US_ASCII), Util.readStart(new java.io.ByteArrayInputStream(ten), 4));
        assertArrayEquals(ten, Util.readStart(new java.io.ByteArrayInputStream(ten), 50));
        // SHA-256("abc"), from the standard's own examples
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Util.sha256Hex("abc"));
    }

    @Test
    public void radioGenreMatchingKeepsMultipleGenresAndOther() {
        assertTrue(RadioGenres.RADIO_GENRES.length <= Integer.SIZE);
        for (String[] genre : RadioGenres.RADIO_GENRES) {
            for (int i = 2; i < genre.length; i++) {
                assertFalse(genre[i].contains(","));
                assertTrue(RadioGenres.matches(RadioGenres.classify(genre[i]), genre[0]));
            }
        }
        int mask = RadioGenres.classify("Local, Indie Rock, TOP 40, ROCK, podcast");
        assertTrue(RadioGenres.matches(mask, "rock"));
        assertTrue(RadioGenres.matches(mask, "hits"));
        assertTrue(RadioGenres.matches(mask, "talk"));
        assertFalse(RadioGenres.matches(mask, ""));
        assertTrue(RadioGenres.matches(RadioGenres.classify("ro,ck"), ""));
    }

    @Test
    public void indexedPickerPreservesCountsAndAccentedSearch() {
        Channel a = new Channel(false, "a", "Télé Côte");
        Channel b = new Channel(false, "b", "Sports");
        a.country = "FR";
        b.country = "US";
        a.categories = new String[]{"sports", "news"};
        b.categories = new String[]{"sports"};
        List<Channel> all = java.util.Arrays.asList(a, b);
        Map<String, List<Channel>> countries = new HashMap<>(), categories = new HashMap<>();
        countries.put("FR", Collections.singletonList(a));
        countries.put("US", Collections.singletonList(b));
        categories.put("sports", all);
        categories.put("news", Collections.singletonList(a));
        TvRepository.Data data = new TvRepository.Data(all, countries, categories,
                java.util.Arrays.asList(new Group(Group.COUNTRY, "FR", "France", 1),
                        new Group(Group.COUNTRY, "US", "USA", 1)),
                java.util.Arrays.asList(new Group(Group.CATEGORY, "sports", "Sports", 2),
                        new Group(Group.CATEGORY, "news", "News", 1)));
        assertEquals("tele cote", a.searchName());
        assertSame(a.searchName(), a.searchName());
        assertSame(countries.get("FR"), data.pickerSource("FR", null));
        assertSame(countries.get("FR"), data.pickerSource("FR", "sports"));
        assertSame(categories.get("news"), data.pickerSource(null, "news"));
    }

    @Test
    public void cursorFollowsTheRowAcrossFoldersReorderingAndRemoval() {
        Channel a = new Channel(false, "one", "One"), b = new Channel(false, "two", "Two");
        List<Group> folders = Collections.singletonList(new Group(Group.COUNTRY, "FR", "France", 2));
        List<Channel> channels = java.util.Arrays.asList(a, b);
        ListCursor cursor = new ListCursor(folders, channels, 2);
        assertEquals(0, cursor.resolve(Collections.emptyList(), java.util.Arrays.asList(b, a)));
        assertEquals(1, cursor.resolve(folders, Collections.singletonList(a)));
        assertEquals(-1, cursor.resolve(Collections.emptyList(), Collections.emptyList()));
        // A group can hold two streams of one channel: the highlight stays on the one it was on.
        Channel twice = Fakes.channel("twice", "Twice", "https://tv.example/t-1", "https://tv.example/t-2");
        Channel first = twice.withStream("https://tv.example/t-1"), second = twice.withStream("https://tv.example/t-2");
        ListCursor onSecond = new ListCursor(Collections.emptyList(), java.util.Arrays.asList(first, second, a), 1);
        assertEquals(2, onSecond.resolve(Collections.emptyList(), java.util.Arrays.asList(a, first, second)));
        ListCursor folder = new ListCursor(folders, channels, 0);
        assertEquals(1, folder.resolve(java.util.Arrays.asList(new Group(Group.CATEGORY, "FR", "Other", 1), folders.get(0)), channels));
    }

    @Test
    public void releaseNotesComeFromTheSameReleaseAsTheApk() throws Exception {
        String apk = "https://github.com/hcallen/WorldTV/releases/download/v1.1.14/WorldTV.apk";
        JSONObject release = new JSONObject().put("tag_name", "v1.1.14")
                .put("body", "  New layouts\r\n\r\n• Grid\r\n• Focus\n")
                .put("assets", new JSONArray()
                        .put(new JSONObject().put("name", "Other.apk").put("browser_download_url", apk))
                        .put(new JSONObject().put("name", "WorldTV.apk").put("browser_download_url", apk)));
        UpdateRelease result = UpdateRelease.parse(release);
        assertEquals("1.1.14", result.version);
        assertEquals(apk, result.apk);
        assertEquals("New layouts\n\n• Grid\n• Focus", result.notes);
        assertEquals("", UpdateRelease.parse(release.put("body", JSONObject.NULL)).notes);
        assertEquals("", UpdateRelease.parse(release.put("body", " \n ")).notes);
        release.remove("body");
        assertEquals("", UpdateRelease.parse(release).notes);
    }

    @Test
    public void notesAloneCannotMakeAnUpdateInstallable() throws Exception {
        JSONObject release = new JSONObject().put("body", "Release notes");
        assertNull(UpdateRelease.parse(release));
        release.put("tag_name", "v1.1.15");
        assertNull(UpdateRelease.parse(release).apk);
        release.put("assets", new JSONArray().put(new JSONObject().put("name", "WorldTV.apk")
                .put("browser_download_url", "https://example.org/WorldTV.apk")));
        assertNull(UpdateRelease.parse(release).apk);
    }

    @Test
    public void addStreamOnlyOffersPlayableTvChannelsOutsideTheCurrentPanes() {
        Channel a = Customs.make(false, "First", "https://example.org/1", null);
        Channel b = Customs.make(false, "Second", "https://example.org/2", null);
        Set<String> playing = new HashSet<>();
        playing.add("https://example.org/1");
        assertTrue(MainActivity.canAddStream(b, playing));
        assertFalse(MainActivity.canAddStream(Customs.make(false, "Renamed", a.sources.get(0).url, null), playing));
        assertFalse(MainActivity.canAddStream(Customs.make(true, "Radio", "https://example.org/r", null), playing));
        assertFalse(MainActivity.canAddStream(new Channel(false, "missing", "No sources"), playing));
        playing.add("https://example.org/2");
        assertFalse(MainActivity.canAddStream(b, playing));
    }

    /** Owner (2026-12-19): the same stream never plays in two panes, but different streams of one channel can. */
    @Test
    public void anotherStreamOfAChannelOnScreenCanBeAddedButNotTheSameOne() {
        Channel c = Fakes.channel("a", "A", "https://a.example/1", "https://a.example/2", "https://a.example/3");
        Set<String> playing = new HashSet<>(java.util.Arrays.asList("https://a.example/1"));
        assertTrue("its other streams are free", MainActivity.canAddStream(c, playing));
        assertEquals("the one on screen isn't offered", java.util.Arrays.asList(1, 2), MainActivity.freeStreams(c, -1, playing));
        assertFalse("tied to the one on screen by a group", MainActivity.canAddStream(c.withStream("https://a.example/1"), playing));
        assertTrue("tied to another one", MainActivity.canAddStream(c.withStream("https://a.example/3"), playing));
        playing.add("https://a.example/2");
        playing.add("https://a.example/3");
        assertFalse("all of them are on screen", MainActivity.canAddStream(c, playing));
        assertTrue(MainActivity.freeStreams(c, -1, playing).isEmpty());
        assertEquals("nothing else to play", 0, MainActivity.freeStream(c, 0, playing, i -> false));
        playing.remove("https://a.example/2");
        playing.remove("https://a.example/3");
        assertEquals("the second failed the last time", 2, MainActivity.freeStream(c, 0, playing, i -> i == 1));
        assertEquals("both did", 1, MainActivity.freeStream(c, 0, playing, i -> true));
    }

    /** A stream hidden because it failed is offered only when nothing else is left: the others play in other panes. */
    @Test
    public void aHiddenStreamIsOfferedOnlyWhenTheOthersAreOnScreen() {
        Channel c = Fakes.channel("a", "A", "https://a.example/1", "https://a.example/2", "https://a.example/3");
        Channel.hidden = (channel, stream) -> stream == 2;
        try {
            Set<String> playing = new HashSet<>(java.util.Arrays.asList("https://a.example/1"));
            assertEquals(java.util.Arrays.asList(1), MainActivity.freeStreams(c, -1, playing));
            playing.add("https://a.example/2");
            assertEquals(java.util.Arrays.asList(2), MainActivity.freeStreams(c, -1, playing));
            // What a pane plays or is to play stays, also when it is hidden: only another pane's stream makes way.
            playing.remove("https://a.example/2");
            assertEquals("a backup played on after a pause", 2, MainActivity.freeStream(c, 2, playing, i -> i == 2));
            assertEquals("the first one is in another pane", 1, MainActivity.freeStream(c, 0, playing, i -> i == 2));
        } finally {
            Channel.hidden = (ch, stream) -> false;
        }
    }

    @Test
    public void streamHealthReportsOnlyKnownReadings() {
        assertEquals("1920×1080 · 50 fps · 4.20 Mbps", StreamHealth.video(1920, 1080, 50f, 4_200_000));
        assertEquals("1280×720", StreamHealth.video(1280, 720, -1f, -1));
        assertEquals("", StreamHealth.video(-1, -1, -1f, -1));
        assertEquals("mp4a.40.2 · 48 kHz · 2 ch · 128 kbps", StreamHealth.audio("mp4a.40.2", 48000, 2, 128_000));
        assertEquals("44.1 kHz", StreamHealth.audio(null, 44100, -1, -1));
        assertEquals("avc", StreamHealth.codec(null, "video/avc"));
        assertEquals("avc1.64001f", StreamHealth.codec("avc1.64001f", "video/avc"));
        assertEquals("", StreamHealth.codec("", null));
    }

    @Test
    public void streamHealthStateFollowsThePlayer() {
        int idle = androidx.media3.common.Player.STATE_IDLE, buffering = androidx.media3.common.Player.STATE_BUFFERING,
                ready = androidx.media3.common.Player.STATE_READY, ended = androidx.media3.common.Player.STATE_ENDED;
        assertEquals(StreamHealth.State.ERROR, StreamHealth.state(true, ready, true, true, false));
        assertEquals(StreamHealth.State.ENDED, StreamHealth.state(false, ended, true, false, false));
        assertEquals(StreamHealth.State.PAUSED, StreamHealth.state(false, idle, true, false, true));
        assertEquals(StreamHealth.State.PAUSED, StreamHealth.state(false, ready, false, false, false));
        assertEquals(StreamHealth.State.BUFFERING, StreamHealth.state(false, buffering, true, false, false));
        assertEquals(StreamHealth.State.PLAYING, StreamHealth.state(false, ready, true, true, false));
        assertEquals(StreamHealth.State.LOADING, StreamHealth.state(false, idle, true, false, false));
    }

    @Test
    public void bufferingTimeSkipsGapsWhileHidden() {
        StreamHealth h = new StreamHealth();
        assertEquals(0, h.track(StreamHealth.State.BUFFERING, 1000));
        assertEquals(1000, h.track(StreamHealth.State.BUFFERING, 2000));
        assertEquals(2000, h.track(StreamHealth.State.PLAYING, 3000));
        assertEquals(2000, h.track(StreamHealth.State.PLAYING, 4000));
        h.track(StreamHealth.State.BUFFERING, 5000);
        h.suspend(); // hidden: the time until it shows again isn't counted
        assertEquals(2000, h.track(StreamHealth.State.BUFFERING, 60_000));
        assertEquals(2000, h.track(StreamHealth.State.BUFFERING, 70_000)); // too far apart to count
        assertEquals(3000, h.track(StreamHealth.State.PLAYING, 71_000));
    }

    @Test
    public void streamHealthCornersCycleAndFallBack() {
        assertEquals(StreamHealth.DEFAULT_CORNER, StreamHealth.corner("middle"));
        assertEquals("bottom-left", StreamHealth.nextCorner("top-right"));
        assertEquals("top-left", StreamHealth.nextCorner("bottom-right"));
        assertEquals(android.view.Gravity.BOTTOM | android.view.Gravity.START, StreamHealth.gravity("bottom-left"));
    }

    @Test
    public void streamOptionsResetOnlyForADifferentStream() {
        StreamOptions o = new StreamOptions();
        assertTrue(o.tune("a"));
        o.toggleCaptions(false);
        o.height = 720;
        assertFalse(o.tune("a"));
        assertTrue(o.captions(false));
        assertEquals(720, o.height);
        assertTrue(o.tune("b"));
        assertFalse(o.captions(false));
        assertEquals(0, o.height);
    }

    private static java.util.Set<Integer> heights(Integer... h) {
        return new java.util.HashSet<>(java.util.Arrays.asList(h));
    }

    @Test
    public void multiViewLowersQualityWithinTheStream() {
        StreamOptions o = new StreamOptions();
        assertEquals(0, o.cap(0, heights(1080, 576)));              // one stream: no limit
        assertEquals(576, o.cap(576, heights()));                   // not loaded yet
        assertEquals(576, o.cap(576, heights(1080, 720, 480)));
        assertEquals(720, o.cap(576, heights(1080, 720, 240)));     // 240p is too low
        assertEquals(576, o.cap(576, heights(240)));                // but it's all there is
        assertTrue(StreamOptions.tallerThan(576, heights(1080, 480)));
        assertFalse(StreamOptions.tallerThan(576, heights(480, 360)));
        assertFalse(StreamOptions.tallerThan(576, heights(1080)));  // nothing else to fall back to
        o.uncapped = true;                                          // the lower level failed
        assertEquals(0, o.cap(576, heights(1080, 480)));
        o.tune("next");
        assertEquals(576, o.cap(576, heights(1080, 480)));
        o.height = 1080;                                            // chosen by hand
        assertEquals(0, o.cap(576, heights(1080, 480)));

        MultiLayout grid = new MultiLayout();
        assertEquals(729, MultiLayout.videoHeight(grid.rects(1920, 1080, 2)[1], 1920, 2));
        assertEquals(576, MultiLayout.videoHeight(grid.rects(1920, 1080, 4)[3], 1920, 4));
        grid.select(0);
        assertEquals(1050, MultiLayout.videoHeight(grid.rects(1920, 1080, 3)[0], 1920, 3), 5);
        assertEquals(408, MultiLayout.videoHeight(grid.rects(1920, 1080, 3)[1], 1920, 3), 5);
    }

    @Test
    public void multiViewLowersQualityOfStreamsListedByRateOnly() {
        // Pluto TV lists five levels by rate with no sizes, so a size limit let the top one through.
        java.util.Set<Integer> pluto = heights(640_930, 1_042_180, 1_577_180, 2_294_080, 3_321_280);
        StreamOptions o = new StreamOptions();
        o.tune("pluto");
        assertEquals(Integer.MAX_VALUE, o.rateCap(576, pluto));   // no size seen yet: no limit
        assertTrue(o.saw(3_321_280, 684, 0));
        assertFalse(o.saw(3_321_280, 684, 4_000));                // nothing new
        assertFalse(o.saw(0, 684, 4_000));
        assertEquals(Integer.MAX_VALUE, o.rateCap(0, pluto));     // one stream: no limit
        assertEquals(2_294_080, o.rateCap(576, pluto));           // ≈568p
        assertEquals(1_042_180, o.rateCap(408, pluto));           // ≈383p
        assertEquals(1_042_180, o.rateCap(320, pluto));           // ≈300p is too low: the next one up
        assertEquals(3_321_280, o.rateCap(729, pluto));           // all fit

        // Focus view: the main pane is worth every level, the side panes a low one.
        MultiLayout focus = new MultiLayout();
        focus.select(0);
        int main = MultiLayout.videoHeight(focus.rects(1920, 1080, 4)[0], 1920, 4);
        int side = MultiLayout.videoHeight(focus.rects(1920, 1080, 4)[1], 1920, 4);
        assertEquals(3_321_280, o.rateCap(main, pluto));
        assertEquals(408, side, 2);
        assertEquals(1_042_180, o.rateCap(side, pluto));          // ≈383p

        // Ads come in other sizes at the same rate: a level keeps the size it shows most.
        assertFalse(o.saw(3_321_280, 1080, 60_000));              // an ad after a minute of 684p
        assertFalse(o.saw(3_321_280, 240, 75_000));
        assertFalse(o.saw(3_321_280, 684, 90_000));               // and back
        assertEquals(2_294_080, o.rateCap(576, pluto));
        assertEquals(2_294_080, o.rateCap(560, pluto));           // ≈568p
        assertFalse(o.saw(3_321_280, 720, 100_000));              // a new size that keeps playing
        assertTrue(o.saw(3_321_280, 684, 400_000));               // takes over after a while
        assertEquals(1_577_180, o.rateCap(560, pluto));           // 2.29 Mbps now looks like ≈598p

        // A level seen playing counts as it is: one step down when the guess was off, then no going back and forth.
        o.forgetSizes();
        assertTrue(o.saw(3_321_280, 684, 0));
        assertTrue(o.saw(2_294_080, 720, 4_000));
        assertEquals(1_577_180, o.rateCap(576, pluto));           // ≈597p: close enough to try
        assertTrue(o.saw(1_577_180, 640, 8_000));                 // taller than guessed
        assertEquals(1_042_180, o.rateCap(576, pluto));           // ≈520p
        assertTrue(o.saw(1_042_180, 432, 12_000));
        assertEquals(1_042_180, o.rateCap(576, pluto));
        assertFalse(o.saw(1_042_180, 432, 30_000));
        assertEquals(1_042_180, o.rateCap(576, pluto));
        assertEquals(640_930, o.rateCap(200, heights(640_930, 3_321_280))); // none fits: the smallest

        o.uncapped = true;                                        // the lower level failed
        assertEquals(Integer.MAX_VALUE, o.rateCap(576, pluto));
        o.uncapped = false;
        o.quality(1_042_180, true);                               // chosen by hand
        assertEquals(Integer.MAX_VALUE, o.rateCap(576, pluto));
        o.quality(0, false);
        assertEquals(Integer.MAX_VALUE, o.rateCap(576, heights(3_321_280))); // nothing to choose from
        o.forgetSizes();                                          // another of the channel's streams
        assertEquals(Integer.MAX_VALUE, o.rateCap(576, pluto));
        o.saw(3_321_280, 684, 0);
        o.tune("next");
        assertEquals(Integer.MAX_VALUE, o.rateCap(576, pluto));
    }

    @Test
    public void aLinkStillBeingReadIsDroppedWhenTheFormCloses() {
        FormState form = new FormState();
        form.open();
        int first = form.begin();
        assertTrue(first >= 0);
        assertTrue(form.busy());
        assertEquals(-1, form.begin()); // Save again while it reads: nothing new starts
        form.close();                    // BACK
        assertFalse(form.busy());
        assertFalse("a cancelled link was added", form.finish(first));
        // Opened again (for a group's name, say) while the old link was still being read
        form.open();
        int ticket = form.begin();
        form.close();
        form.open();
        assertFalse(form.finish(ticket));
        assertTrue(form.begin() >= 0); // the new form's own Save works
        // Nothing cancelled: the answer is used, once.
        FormState plain = new FormState();
        plain.open();
        int t = plain.begin();
        assertTrue(plain.finish(t));
        assertFalse(plain.busy());
        assertFalse(plain.finish(t));
    }

    @Test
    public void anUpdateThatFailsIsNeverTakenForInstalled() {
        assertTrue(Util.succeeds(() -> {}));
        assertFalse(Util.succeeds(() -> { throw new IOException(); }));      // no message
        assertFalse(Util.succeeds(() -> { throw new SecurityException("installs not allowed"); }));
        assertFalse(Util.succeeds(() -> { throw new IllegalStateException(); }));
    }

    @Test
    public void namesAreListedUnderTheirLetterAsListsSortThem() {
        assertEquals('O', LetterJump.letter("Österreich"));
        assertEquals('E', LetterJump.letter("état"));
        assertEquals('C', LetterJump.letter("Côte d'Ivoire"));
        assertEquals('B', LetterJump.letter("brazil"));
        // Leading signs don't count, as in the A–Z sort; every name starting with a digit is one stop, #.
        assertEquals('D', LetterJump.letter("_DEEJAY"));
        assertEquals('D', LetterJump.letter("- DJ"));
        assertEquals('#', LetterJump.letter(".977"));
        assertEquals('#', LetterJump.letter("1+1"));
        assertEquals('#', LetterJump.letter("24 Horas"));
        assertEquals('#', LetterJump.letter(""));
        assertEquals('#', LetterJump.letter(null));
        assertEquals('Ж', LetterJump.letter("жара"));
        // Where the menu language sorts a letter by itself, it is a stop of its own: Ñ in Spanish.
        assertEquals('N', LetterJump.letter("Ñandú"));
        try {
            I18n.set("es");
            assertEquals('Ñ', LetterJump.letter("Ñandú"));
            assertEquals('E', LetterJump.letter("état"));
        } finally {
            I18n.set("en");
        }
    }

    @Test
    public void listsSortByNameIgnoringAccentsAndLeadingSignsAndInOrderListsStayAsTheyAre() {
        List<Channel> list = new ArrayList<>();
        for (String n : new String[]{"Zulu", "_DEEJAY", "état", "Alpha", "Écho", "beta"}) list.add(new Channel(true, n, n));
        I18n.sortByName(list);
        List<String> names = new ArrayList<>();
        for (Channel c : list) names.add(c.name);
        assertEquals(Arrays.asList("Alpha", "beta", "_DEEJAY", "Écho", "état", "Zulu"), names);
        // Sorting a sorted list again keeps it (ties too, in their order).
        Channel same1 = new Channel(true, "s1", "Same"), same2 = new Channel(true, "s2", "same");
        List<Channel> again = new ArrayList<>(Arrays.asList(list.get(0), same2, same1, list.get(5)));
        List<Channel> before = new ArrayList<>(again);
        I18n.sortByName(again);
        assertEquals(before, again);
        // A list in reverse order is not taken for sorted.
        List<Channel> reverse = new ArrayList<>(list);
        Collections.reverse(reverse);
        I18n.sortByName(reverse);
        assertEquals(list, reverse);
    }

    private static LetterJump.Index letters(int folders, String... names) {
        return new LetterJump.Index(names.length, folders, i -> names[i]);
    }

    @Test
    public void holdingUpOrDownStepsAnAToZListLetterByLetterAndStopsAtTheEnds() {
        // A folder row above the channels, then # A A B B B C Z
        LetterJump.Index l = letters(1, "🇫🇷  France", "1+1", "Abc", "Alpha", "Beta", "Bravo", "Bulgar", "Charlie", "Zulu");
        assertEquals(1, l.step(0, 1));   // from the folder: the first letter (#)
        assertEquals(2, l.step(1, 1));   // # -> A
        assertEquals(4, l.step(2, 1));   // A -> B, from the first A
        assertEquals(4, l.step(3, 1));   // and from inside A
        assertEquals(7, l.step(5, 1));   // B -> C
        assertEquals(8, l.step(7, 1));   // C -> Z
        assertEquals(-1, l.step(8, 1));  // the end: no wrap
        assertEquals(4, l.step(6, -1));  // up from inside B: the start of B first
        assertEquals(2, l.step(4, -1));  // then the start of A
        assertEquals(1, l.step(2, -1));  // then #
        assertEquals(0, l.step(1, -1));  // then the top, the folder
        assertEquals(-1, l.step(0, -1)); // the top: no wrap
        assertEquals(-1, l.step(-1, 1));
        assertEquals(LetterJump.NONE, l.letter(0));
        assertEquals('B', l.letter(5));
        // The last letter steps on to the last row.
        LetterJump.Index tail = letters(0, "Alpha", "Zed", "Zero");
        assertEquals(1, tail.step(0, 1));
        assertEquals(2, tail.step(1, 1));
    }

    @Test
    public void letterJumpsGoAToZWhateverOrderTheListIsIn() {
        // Only lists from A to Z offer letters; should one not be in order, steps still go # A B C … Z.
        LetterJump.Index l = letters(0, "Zed", "Bob", "Ann", "Bill", "Carl", "9 News");
        assertArrayEquals(new char[]{'#', 'A', 'B', 'C', 'Z'}, l.letters);
        assertArrayEquals(new int[]{5, 2, 1, 4, 0}, l.first);
        assertEquals(1, l.step(2, 1));   // A -> the first B, above it
        assertEquals(4, l.step(3, 1));   // B -> C
        assertEquals(0, l.step(4, 1));   // C -> Z, the first row
        assertEquals(-1, l.step(0, 1));  // after Z: the end (the last row is #, back where the hold began)
        assertEquals(1, l.step(3, -1));  // up from a later B: the first B
        assertEquals(2, l.step(1, -1));  // from the first B: A
        assertEquals(5, l.step(2, -1));  // from A: #
        assertEquals(-1, l.step(5, -1)); // from #: the end (the top row is Z)

        // Holding a key through such a list always comes to an end, a letter at a time, never back and forth.
        for (String[] names : new String[][]{{"Carl", "Ann", "Bob"}, {"Zed", "Bob", "Ann", "Bill", "Carl", "9 News"},
                {"Bob", "Ann", "Bob", "Ann"}}) {
            LetterJump.Index list = letters(0, names);
            for (int start = 0; start < names.length; start++) {
                for (int dir : new int[]{1, -1}) {
                    int at = start, steps = 0;
                    StringBuilder path = new StringBuilder(String.valueOf(at));
                    for (int next = list.step(at, dir); next >= 0; next = list.step(at, dir)) {
                        at = next;
                        path.append(' ').append(at);
                        assertTrue(java.util.Arrays.toString(names) + " held " + dir + ": " + path, ++steps <= names.length);
                    }
                }
            }
        }

        // Digits come before every letter, Latin or not.
        assertArrayEquals(new char[]{'#', 'Ж'}, letters(0, "Жара", "1TV").letters);
    }

    @Test
    public void aHeldKeyMovesRowsForAMomentThenStepsALetterEveryQuarterSecond() {
        LetterJump hold = new LetterJump();
        assertEquals(LetterJump.MOVE, hold.key(1000, 1000, 0));   // a press moves a row
        assertEquals(LetterJump.MOVE, hold.key(1000, 1500, 1));   // the first repeats too
        assertEquals(LetterJump.MOVE, hold.key(1000, 1699, 5));
        assertEquals(LetterJump.STEP, hold.key(1000, 1700, 6));   // held 0.7 s: a letter
        assertEquals(LetterJump.WAIT, hold.key(1000, 1750, 7));   // repeats in between wait
        assertEquals(LetterJump.WAIT, hold.key(1000, 1949, 11));
        assertEquals(LetterJump.STEP, hold.key(1000, 1950, 12));  // a quarter second later: the next letter
        // A new press starts again with rows.
        assertEquals(LetterJump.MOVE, hold.key(5000, 5000, 0));
        assertEquals(LetterJump.MOVE, hold.key(5000, 5600, 3));
        assertEquals(LetterJump.STEP, hold.key(5000, 5710, 6));
    }

    @Test
    public void aListsLettersAreReadOnceAndEachStepIsQuick() {
        int n = 20000;
        String[] names = new String[n];
        for (int i = 0; i < n; i++) names[i] = (char) ('A' + i * 26 / n) + "Station " + i;
        int[] reads = {0};
        LetterJump.Index l = new LetterJump.Index(n, 0, i -> { reads[0]++; return names[i]; });
        assertEquals(n, reads[0]);
        assertEquals(26, l.letters.length);
        int at = 0, steps = 0;
        while ((at = l.step(at, 1)) >= 0) steps++;
        assertEquals(26, steps); // B … Z, then the last row
        assertEquals(n, reads[0]); // stepping never reads the names again
    }

    @Test
    public void categoriesAreNamedForTheListTheyFilter() {
        List<Group> tv = Collections.singletonList(new Group(Group.CATEGORY, "news", "📰  News", 0));
        assertEquals("Hits & top 40", MainActivity.categoryLabel("hits", true, tv));
        assertEquals("R&B & soul", MainActivity.categoryLabel("rnb", true, tv));
        // A TV list in the pop-up while radio is browsed (or the other way round) keeps its own names.
        assertEquals("📰  News", MainActivity.categoryLabel("news", false, tv));
        assertEquals("News", MainActivity.categoryLabel("news", true, tv)); // the radio genre of that name
        assertEquals("Hits", MainActivity.categoryLabel("hits", false, tv)); // not a TV category: its key
        assertEquals("Other", MainActivity.categoryLabel("", true, tv));
    }

    @Test
    public void radioCountryCountsMatchWhatChoosingThemShows() {
        assertEquals(2000, MainActivity.radioCountShown(null, "", 2000));
        assertEquals(2000, MainActivity.radioCountShown(null, "  ", 2000));
        assertEquals(0, MainActivity.radioCountShown("jazz", "", 2000)); // the genre kept for it shows fewer
        assertEquals(0, MainActivity.radioCountShown(null, "café", 2000)); // so does a search
    }

    @Test
    public void burstsOfWorkRunOncePerInterval() {
        Throttle t = new Throttle(150);
        assertEquals(0, t.request(1_000));   // first: at once
        t.ran(1_000);
        assertEquals(100, t.request(1_050)); // soon after: at the end of the interval
        assertEquals(-1, t.request(1_060));  // more meanwhile: covered by the one waiting
        assertEquals(-1, t.request(1_149));
        t.ran(1_150);
        assertEquals(150, t.request(1_150));
        t.cancel();                           // the Guide closed: the wait is forgotten
        assertEquals(0, t.request(1_400));   // a quiet moment later: at once again
    }

    @Test
    public void languagesAreNamedInTheMenuLanguage() {
        try {
            I18n.set("en");
            assertEquals("English", I18n.languageName("en"));
            assertEquals("English", I18n.languageName("en-US"));
            assertEquals("German", I18n.languageName("de"));
            assertEquals("", I18n.languageName("und"));
            assertEquals("", I18n.languageName(null));
            I18n.set("fr");
            assertEquals("Allemand", I18n.languageName("de")); // capitalised, as a menu entry
        } finally {
            I18n.set("en");
        }
    }

    @Test
    public void streamsAreLabelledTheSameWhereverTheyAreListed() {
        Channel c = new Channel(false, "a", "A");
        c.sources.add(new Channel.Source("https://a.example/1", null, null, "720p", "East", false));
        c.sources.add(new Channel.Source("https://b.example/2", null, null, "480p", "West", true));
        assertEquals("Stream 1 of 2  ·  East  ·  720p", c.streamLabel(0));
        assertEquals("Stream 2 of 2  ·  West  ·  480p  ·  🔒 region-locked", c.streamLabel(1));
        assertEquals("Stream 2 of 2  ·  West  ·  480p  ·  🔒 region-locked", c.meta(1)); // no country or categories
        assertEquals("East  ·  720p", c.streamDescription(0));
        assertEquals("West  ·  480p  ·  🔒 region-locked", c.streamDescription(1));
        assertEquals("Stream 2 of 2  ·  West  ·  480p  ·  🔒 region-locked", c.streamLabel(5)); // past the end: the last
    }

    @Test
    public void theRadioClockTurnsWithTheMinute() {
        long minute = 1_800_000_000_000L - 1_800_000_000_000L % 60_000; // on a minute
        assertEquals(60_000, Util.untilNext(minute, Util.MINUTE_MS));
        assertEquals(15_000, Util.untilNext(minute + 45_000, Util.MINUTE_MS));
        assertEquals(1_000, Util.untilNext(minute + 59_500, Util.MINUTE_MS)); // not the one after: it would show the old minute all through this one
    }

    @Test
    public void countryListsCountWhatEachCountryWouldShow() {
        Channel a = new Channel(false, "a", "A"), b = new Channel(false, "b", "B"), c = new Channel(false, "c", "C");
        a.country = "FR";
        b.country = "FR";
        c.country = "US";
        TvRepository.Data data = new TvRepository.Data(java.util.Arrays.asList(a, b, c), new HashMap<>(), new HashMap<>(),
                java.util.Arrays.asList(new Group(Group.COUNTRY, "FR", "France", 2), new Group(Group.COUNTRY, "US", "USA", 1),
                        new Group(Group.COUNTRY, "DE", "Germany", 4)),
                Collections.emptyList());
        // Only the French ones match the other filters: the US and Germany have none, but Germany is the one chosen.
        List<String[]> items = MainActivity.countryItems(data, java.util.Arrays.asList(a, b), "DE");
        assertEquals(3, items.size());
        assertEquals("*", items.get(0)[0]);
        assertEquals("🌍  All countries", items.get(0)[1]);
        assertEquals("2", items.get(0)[3]);
        assertEquals("France", items.get(1)[1]);
        assertEquals("2", items.get(1)[3]);
        assertEquals("DE", items.get(2)[0]);
        assertEquals("Germany", items.get(2)[1]);
        assertEquals("0", items.get(2)[3]);
    }

    /** Owner (2026-12-31): the TV's own country has a row of its own on top, as Device language has among the languages. */
    @Test
    public void theTvsOwnCountryComesRightAfterAllCountries() {
        List<String[]> items = new ArrayList<>();
        items.add(new String[]{"*", "🌍  All countries", "", "9"});
        items.add(new String[]{"FR", "🇫🇷  France", "France", "2"});
        items.add(new String[]{"UK", "🇬🇧  United Kingdom", "United Kingdom", "7"});
        assertEquals("without one it is A to Z from the first country", 1, MainActivity.countriesFrom(items));

        assertNull("nor does any row stand for it", MainActivity.ofDeviceCountry(items));

        MainActivity.withDeviceCountry(items, "GB");
        assertEquals(4, items.size());
        assertArrayEquals(new String[]{"device", "🇬🇧  Device country  ·  United Kingdom", "", "7", "UK"}, items.get(1));
        assertEquals("the TV lists' own name for it", "UK", MainActivity.ofDeviceCountry(items));
        assertEquals("its own row stays among the others", "UK", items.get(3)[0]);
        assertEquals(2, MainActivity.countriesFrom(items));

        // One the filters leave nothing of has no row, as any other country; nor has a TV that tells none.
        for (String none : new String[]{"US", ""}) {
            List<String[]> others = new ArrayList<>(items);
            others.remove(1);
            others.add(new String[]{"", "🌐  Somewhere", "Somewhere", "1"}); // stations that name no country
            MainActivity.withDeviceCountry(others, none);
            assertEquals(none, 4, others.size());
            assertEquals(none, 1, MainActivity.countriesFrom(others));
        }
    }

    /** The chosen country's own row stays with 0 where the other filters leave nothing of it; Device country is there only while they leave it something. */
    @Test
    public void theTvsOwnCountryHasNoRowOnTopWhenTheFiltersLeaveNothingOfIt() {
        for (String count : new String[]{"0", "", "7"}) {
            List<String[]> items = new ArrayList<>();
            items.add(new String[]{"*", "🌍  All countries", "", ""});
            items.add(new String[]{"FR", "🇫🇷  France", "France", "2"});
            items.add(new String[]{"UK", "🇬🇧  United Kingdom", "United Kingdom", count});
            MainActivity.withDeviceCountry(items, "GB");
            boolean offered = !count.equals("0"); // without a number radio's directory can't tell: it may have some
            assertEquals("with '" + count + "'", offered ? "UK" : null, MainActivity.ofDeviceCountry(items));
            assertEquals("its own row stays, with '" + count + "'", "UK", items.get(items.size() - 1)[0]);
            assertEquals(offered ? 4 : 3, items.size());
        }
    }

    /** Owner (2026-12-31): "make sure to account for issues when the devices country can't be determined". */
    @Test
    public void aTvWhoseLanguageNamesNoCountryGoesByItsTimeZone() {
        assertEquals("its own first, wherever its clock is", "CA", MainActivity.deviceCountry("CA", "US"));
        assertEquals("ca is Canada too", "CA", MainActivity.deviceCountry("ca", "US"));
        assertEquals("Latin America is no country", "MX", MainActivity.deviceCountry("419", "MX"));
        assertEquals("nor is nothing", "MX", MainActivity.deviceCountry("", "MX"));
        assertEquals("nor null", "MX", MainActivity.deviceCountry(null, "MX"));
        assertEquals("nor the sign for unknown", "MX", MainActivity.deviceCountry("ZZ", "MX"));
        assertEquals("a clock on UTC is anywhere", "", MainActivity.deviceCountry("419", "001"));
        assertEquals("", MainActivity.deviceCountry("", ""));
    }

    @Test
    public void okIsAPressOrAHoldNeverBoth() {
        PressOrHold ok = new PressOrHold();
        // A quick press: down, up.
        assertEquals(PressOrHold.NOTHING, ok.key(true, 0, false));
        assertEquals(PressOrHold.PRESS, ok.key(false, 0, false));
        // Held: one repeat isn't a hold yet; the second is, once; letting go then does nothing.
        assertEquals(PressOrHold.NOTHING, ok.key(true, 0, false));
        assertEquals(PressOrHold.NOTHING, ok.key(true, 1, false));
        assertEquals(PressOrHold.HOLD, ok.key(true, 2, false));
        assertEquals(PressOrHold.NOTHING, ok.key(true, 3, false));
        assertEquals(PressOrHold.NOTHING, ok.key(false, 0, false));
        // A remote that marks the hold itself, on the first repeat.
        ok.key(true, 0, false);
        assertEquals(PressOrHold.HOLD, ok.key(true, 1, true));
        ok.key(false, 0, false);
        // OK let go here after it went down somewhere else (it opened this list): nothing.
        assertEquals(PressOrHold.NOTHING, ok.key(false, 0, false));
        assertEquals(PressOrHold.NOTHING, ok.key(true, 5, true)); // a hold that began elsewhere
        // The screen changed while it was down.
        ok.key(true, 0, false);
        ok.reset();
        assertEquals(PressOrHold.NOTHING, ok.key(false, 0, false));
    }

    @Test
    public void aPaneBuffersLessWhileOtherStreamsShareTheScreen() {
        PaneLoadControl c = new PaneLoadControl();
        androidx.media3.exoplayer.analytics.PlayerId id = androidx.media3.exoplayer.analytics.PlayerId.UNSET;
        c.onPrepared(id);
        c.onTracksSelected(loadParams(id, 0, false), new androidx.media3.exoplayer.source.TrackGroupArray(),
                new androidx.media3.exoplayer.trackselection.ExoTrackSelection[0]);
        // Alone, a stream buffers up to 50 s (media3's own default); with others on screen, 12 s.
        assertTrue(c.shouldContinueLoading(loadParams(id, 20_000_000, false)));
        c.multiView = true;
        assertFalse(c.shouldContinueLoading(loadParams(id, 20_000_000, false)));
        assertTrue(c.shouldContinueLoading(loadParams(id, 11_000_000, false)));
        // Multi-view panes start playing with 1.5 s buffered; a stream alone with 1 s (media3's default).
        assertFalse(c.shouldStartPlayback(loadParams(id, 1_200_000, false)));
        c.multiView = false;
        assertTrue(c.shouldStartPlayback(loadParams(id, 1_200_000, false)));
        assertTrue(c.shouldContinueLoading(loadParams(id, 20_000_000, false))); // back to one: buffers more again
        c.onReleased(id);
    }

    /** It goes by the TV's own memory, so neither a backup nor another TV's setup carries it, or takes away what was chosen here. */
    @Test
    public void lowMemoryModeStaysWithItsTv() throws Exception {
        MemoryPrefs from = new MemoryPrefs(), to = new MemoryPrefs();
        from.edit().putString("set_lowMemory", "off").putString("set_evenVolume", "on").apply();
        for (String raw : new String[]{BackupServer.exportSetup(new Stores(from)), BackupServer.exportBackup(new Stores(from))}) {
            assertFalse(raw, raw.contains("lowMemory"));
            to.edit().putString("set_lowMemory", "on").putString("set_evenVolume", "off").apply();
            JSONObject older = new JSONObject(raw); // one that has it all the same
            older.getJSONObject("settings").put("set_lowMemory", "off");
            new BackupRestore(to, new Stats(to)).apply(older.toString());
            assertEquals("on", to.getString("set_lowMemory", null));
            assertEquals("the others are taken", "on", to.getString("set_evenVolume", null));
        }
    }

    private static androidx.media3.exoplayer.LoadControl.Parameters loadParams(androidx.media3.exoplayer.analytics.PlayerId id,
            long bufferedUs, boolean rebuffering) {
        return new androidx.media3.exoplayer.LoadControl.Parameters(id, androidx.media3.common.Timeline.EMPTY,
                androidx.media3.exoplayer.LoadControl.EMPTY_MEDIA_PERIOD_ID, 0, bufferedUs, 1f, true, rebuffering,
                androidx.media3.common.C.TIME_UNSET, androidx.media3.common.C.TIME_UNSET);
    }

    @Test
    public void pagesMergeIntoTheSortedListInOrder() {
        List<Integer> sorted = new java.util.ArrayList<>(java.util.Arrays.asList(1, 4, 7, 10));
        assertEquals(java.util.Arrays.asList(0, 1, 4, 4, 5, 7, 10, 11),
                MainActivity.mergeSorted(sorted, java.util.Arrays.asList(0, 4, 5, 11), Integer::compare));
        // The list a pane plays from stays as it was: its rows still match the pane's place in it.
        assertEquals(java.util.Arrays.asList(1, 4, 7, 10), sorted);
        assertEquals(java.util.Arrays.asList(2, 3), MainActivity.mergeSorted(new java.util.ArrayList<>(), java.util.Arrays.asList(2, 3), Integer::compare));
        assertEquals(java.util.Arrays.asList(2, 3), MainActivity.mergeSorted(java.util.Arrays.asList(2, 3), new java.util.ArrayList<>(), Integer::compare));
    }

    @Test
    public void recentSearchesKeepTheNewestWithoutDuplicates() {
        List<String> list = MainActivity.addRecentSearch(new java.util.ArrayList<>(), " news ", 3);
        list = MainActivity.addRecentSearch(list, "sport", 3);
        list = MainActivity.addRecentSearch(list, "NEWS", 3);
        assertEquals(java.util.Arrays.asList("NEWS", "sport"), list);
        list = MainActivity.addRecentSearch(list, "a", 3);
        list = MainActivity.addRecentSearch(list, "b", 3);
        assertEquals(java.util.Arrays.asList("b", "a", "NEWS"), list);
        assertEquals(list, MainActivity.addRecentSearch(list, "  ", 3));
    }

    @Test
    public void countryAliasesMatchInBothSearches() {
        for (String q : new String[]{"us", "usa", "u.s.a.", "u.s.", "america", "united states"}) {
            assertTrue(q, I18n.countryMatches("US", "United States", Channel.norm(q)));
        }
        for (String q : new String[]{"uk", "gb", "gbr", "britain", "england"}) {
            assertTrue(q, I18n.countryMatches("UK", "United Kingdom", Channel.norm(q)));
        }
        assertTrue(I18n.countryMatches("DE", "Germany", Channel.norm("deutschland")));
        assertTrue(I18n.countryMatches("JP", "Japan", Channel.norm("jpn")));
        assertFalse(I18n.countryMatches("US", "United States", Channel.norm("germany")));
        assertFalse(I18n.countryMatches("US", "United States", ""));
    }

    /** The stream played until t, then stalls: what the watch does about it in the next minute, and when. */
    private static long[] stallAfterPlaying(StallWatch w, long t) {
        w.ready();
        w.buffering(t);
        return tickUntilAction(w, t + 1_000, t + 60_000, false, 15_000);
    }

    /** Checks once a second, as the app does, until the watch acts; returns when and what. */
    private static long[] tickUntilAction(StallWatch w, long from, long to, boolean growing, long capMs) {
        for (long t = from; t <= to; t += 1_000) {
            StallWatch.Step step = w.check(t, growing ? t : 700, capMs);
            if (step != StallWatch.Step.WAIT) return new long[]{t, step.ordinal()};
        }
        return new long[]{-1, StallWatch.Step.WAIT.ordinal()};
    }

    /**
     * A buffering stream stands still once nothing new has come for 4 seconds: when its subtitles are left out
     * (found 2026-12-26), long before it is loaded again or given up at 12.
     */
    @Test
    public void aBufferingStreamStandsStillAfterFourSecondsWithNothingNew() {
        StallWatch w = new StallWatch();
        w.start(0);
        assertEquals(StallWatch.Step.WAIT, w.check(1_000, 0, 15_000));
        assertFalse("after a second", w.standsStill(1_000));
        assertEquals(StallWatch.Step.WAIT, w.check(3_000, 0, 15_000));
        assertFalse("a second early", w.standsStill(3_000));
        assertEquals(StallWatch.Step.WAIT, w.check(4_000, 0, 15_000));
        assertTrue("4 seconds with nothing new", w.standsStill(4_000));
        // Data arriving counts from there again.
        assertEquals(StallWatch.Step.WAIT, w.check(5_000, 700, 15_000));
        assertFalse("something came", w.standsStill(5_000));
        assertEquals(StallWatch.Step.WAIT, w.check(8_000, 700, 15_000));
        assertFalse("3 seconds since", w.standsStill(8_000));
        assertEquals(StallWatch.Step.WAIT, w.check(9_000, 700, 15_000));
        assertTrue("4 seconds since", w.standsStill(9_000));
        // Left out, the wait starts over (restart): it has its 4 seconds, and all its time, again.
        w.restart(9_000);
        assertFalse(w.standsStill(9_000));
        for (long t = 10_000; t <= 16_000; t += 1_000) { // every second, as the app checks: a longer gap starts the wait over by itself
            assertEquals("given up 15 s after it began, though it was helped at 9 s (" + t + ")", StallWatch.Step.WAIT, w.check(t, 700, 15_000));
        }
        // A stream that plays doesn't stand still, however long ago something was loaded.
        w.ready();
        assertFalse("while it plays", w.standsStill(60_000));
        assertTrue("still a third of the time before it is loaded again", StallWatch.SUBTITLES_MS * 3 <= StallWatch.QUIET_MS);
    }

    @Test
    public void stalledStreamsGiveUpEarlyAndReloadOnceAfterPlaying() {
        int fail = StallWatch.Step.FAIL.ordinal(), reload = StallWatch.Step.RELOAD.ordinal();
        StallWatch w = new StallWatch();
        // Nothing more arrives: gives up after 12.5 s, not the full 25 s.
        w.start(0);
        assertArrayEquals(new long[]{13_000, fail}, tickUntilAction(w, 1_000, 60_000, false, 25_000));
        // Data keeps arriving: waits up to the chosen limit.
        w.start(0);
        assertArrayEquals(new long[]{25_000, fail}, tickUntilAction(w, 1_000, 60_000, true, 25_000));
        // A short limit wins over the quiet check.
        w.start(0);
        assertArrayEquals(new long[]{10_000, fail}, tickUntilAction(w, 1_000, 60_000, false, 10_000));
        // The default 15 s: nothing more arriving gives up after 12 s, a slow stream gets the full 15 s.
        assertEquals(15, MainActivity.DEFAULT_STALL_SECS);
        w.start(0);
        assertArrayEquals(new long[]{12_000, fail}, tickUntilAction(w, 1_000, 60_000, false, 15_000));
        w.start(0);
        assertArrayEquals(new long[]{15_000, fail}, tickUntilAction(w, 1_000, 60_000, true, 15_000));

        // A stream that played and then stalls is reloaded three times, then given up.
        w.start(0);
        w.ready();
        w.buffering(100_000);
        assertArrayEquals(new long[]{113_000, reload}, tickUntilAction(w, 101_000, 200_000, false, 25_000));
        assertArrayEquals(new long[]{126_000, reload}, tickUntilAction(w, 114_000, 200_000, false, 25_000));
        assertArrayEquals(new long[]{139_000, reload}, tickUntilAction(w, 127_000, 200_000, false, 25_000));
        assertArrayEquals(new long[]{152_000, fail}, tickUntilAction(w, 140_000, 200_000, false, 25_000));

        // Left buffering when the player stopped: buffering again later starts a fresh wait.
        w.start(0);
        w.check(1_000, 0, 25_000);
        w.buffering(500_000);
        assertArrayEquals(new long[]{513_000, fail}, tickUntilAction(w, 501_000, 600_000, false, 25_000));
        // Not buffering: nothing to do.
        w.ready();
        assertArrayEquals(new long[]{-1, StallWatch.Step.WAIT.ordinal()}, tickUntilAction(w, 601_000, 700_000, false, 10_000));
    }

    /** Owner (2026-12-16): never reload for ever, or the failed-stream handling would never come. */
    @Test
    public void aStreamThatKeepsStallingEveryMinuteFailsOverInTheEnd() {
        int fail = StallWatch.Step.FAIL.ordinal(), reload = StallWatch.Step.RELOAD.ordinal();
        StallWatch w = new StallWatch();
        w.start(0);
        w.ready();
        // Plays for about a minute after each reload, then stalls: one reload every 75 s, never 3 within 3 minutes.
        long t = 0;
        int reloads = 0;
        long[] act;
        while (true) {
            t += 60_000;
            act = stallAfterPlaying(w, t);
            assertNotEquals(-1, act[0]);
            t = act[0];
            if (act[1] != reload) break;
            reloads++;
            assertTrue("still reloading after " + t / 1000 + " s", t < 30 * 60_000);
        }
        assertEquals(fail, act[1]);
        assertEquals(StallWatch.MAX_RELOADS_LONG, reloads);
        assertTrue("failed over after " + t / 1000 + " s", t <= StallWatch.LONG_WINDOW_MS);

        // An occasional stall during a long watch, every 4 minutes, keeps being reloaded.
        w.start(0);
        w.ready();
        t = 0;
        for (int i = 0; i < 12; i++) {
            t += 240_000;
            act = stallAfterPlaying(w, t);
            assertEquals("stall " + i + " at " + t / 1000 + " s", reload, act[1]);
            t = act[0];
        }
    }

    @Test
    public void frozenPicturesAreReloaded() {
        StallWatch.Step wait = StallWatch.Step.WAIT, reload = StallWatch.Step.RELOAD, fail = StallWatch.Step.FAIL;
        StallWatch w = new StallWatch();
        w.start(0);
        w.ready();
        for (int t = 1; t <= 10; t++) assertEquals(wait, w.playing(t * 1_000, t * 25, t * 1_000));
        // The sound goes on but no more pictures come out.
        for (int t = 11; t <= 17; t++) assertEquals(wait, w.playing(t * 1_000, 250, t * 1_000));
        assertEquals(reload, w.playing(18_000, 250, 18_000));
        // It freezes again after each reload; when reloading doesn't help, the sound is left playing.
        int reloads = 0;
        for (int t = 19; t <= 120; t++) {
            StallWatch.Step step = w.playing(t * 1_000, 250, t * 1_000);
            assertNotEquals(fail, step);
            if (step == reload) reloads++;
        }
        assertEquals(StallWatch.MAX_RELOADS - 1, reloads);

        // A still image with sound, and radio, stand still on purpose.
        w.start(200_000);
        w.ready();
        for (int t = 200; t <= 260; t++) assertEquals(wait, w.playing(t * 1_000, 1, t * 1_000));
        w.start(300_000);
        w.ready();
        for (int t = 300; t <= 360; t++) assertEquals(wait, w.playing(t * 1_000, -1, t * 1_000));

        // Nothing moves at all: reloaded, then given up.
        w.start(400_000);
        w.ready();
        StallWatch.Step last = wait;
        for (int t = 400; t <= 460 && last != fail; t++) last = w.playing(t * 1_000, -1, 0);
        assertEquals(fail, last);

        // Not checked for a while (paused): no old time counts.
        w.start(500_000);
        w.ready();
        for (int t = 500; t <= 510; t++) w.playing(t * 1_000, (t - 500) * 25, t);
        assertEquals(wait, w.playing(600_000, 250, 510));
    }

    private static java.nio.ByteBuffer sample(int... bytes) {
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocateDirect(64);
        for (int v : bytes) b.put((byte) v);
        return b;
    }

    @Test
    public void picturesMarkedTwiceReachTheDecoderWhole() {
        // Start mark, SPS, PPS: the settings alone.
        java.nio.ByteBuffer settings = sample(0, 0, 0, 1, 9, 0x10, 0, 0, 0, 1, 0x67, 1, 2, 0, 0, 1, 0x68, 3);
        assertFalse(WholePictures.hasPicture(settings));
        assertEquals(18, settings.position());
        // Start mark, SEI, IDR: the picture. Also an ordinary one, and something unrecognizable.
        java.nio.ByteBuffer picture = sample(0, 0, 0, 1, 9, 0x10, 0, 0, 1, 6, 5, 0, 0, 1, 0x65, 7, 8);
        assertTrue(WholePictures.hasPicture(picture));
        assertTrue(WholePictures.hasPicture(sample(0, 0, 0, 1, 9, 0x30, 0, 0, 1, 0x41, 7)));
        assertTrue(WholePictures.hasPicture(sample(1, 2, 3)));

        byte[] first = new byte[settings.position()];
        settings.flip();
        settings.get(first);
        WholePictures.prepend(first, first.length, picture, new byte[WholePictures.SCRATCH]);
        java.nio.ByteBuffer whole = sample(0, 0, 0, 1, 9, 0x10, 0, 0, 0, 1, 0x67, 1, 2, 0, 0, 1, 0x68, 3,
                0, 0, 1, 6, 5, 0, 0, 1, 0x65, 7, 8);
        whole.flip();
        picture.flip();
        assertEquals(whole, picture);

        // No room: the picture stays as it was.
        java.nio.ByteBuffer tight = java.nio.ByteBuffer.allocate(8);
        tight.put(new byte[]{0, 0, 1, 0x65, 7, 8});
        WholePictures.prepend(first, first.length, tight, new byte[WholePictures.SCRATCH]);
        assertEquals(6, tight.position());
        assertEquals(0x65, tight.get(3));
    }

    @Test
    public void settingsGoInFrontOfALargePictureWithinItsOwnBuffer() {
        // A picture larger than the scratch space, whose bytes count 0..250 over and over (no start mark inside).
        int size = 3 * 7 + 5; // with a scratch of 7 bytes: four pieces and a short one
        for (boolean direct : new boolean[]{true, false}) {
            for (int[] aud : new int[][]{{}, {0, 0, 1, 9, 0x10, 0, 0, 0, 0, 0, 0, 0}}) {
                java.nio.ByteBuffer data = direct ? java.nio.ByteBuffer.allocateDirect(64) : java.nio.ByteBuffer.allocate(64);
                for (int v : aud) data.put((byte) v);
                data.put(new byte[]{0, 0, 1, 0x65});
                for (int i = 0; i < size; i++) data.put((byte) (i % 251 + 2));
                // Settings in a larger buffer: only their first 6 bytes count.
                byte[] settings = {0, 0, 1, 6, 5, 9, 99, 99};
                WholePictures.prepend(settings, 6, data, new byte[7]);
                byte[] expected = new byte[6 + 4 + size];
                System.arraycopy(settings, 0, expected, 0, 6);
                expected[6] = 0;
                expected[7] = 0;
                expected[8] = 1;
                expected[9] = 0x65;
                for (int i = 0; i < size; i++) expected[10 + i] = (byte) (i % 251 + 2);
                // Without the access unit delimiter the picture moves 6 bytes on; with its 12 bytes, 6 back
                // (its zeros before the picture's start mark stay out: the picture's own 00 00 01 is kept).
                assertEquals(direct + " " + aud.length, expected.length, data.position());
                byte[] got = new byte[expected.length];
                data.flip();
                data.get(got);
                assertArrayEquals(direct + " " + aud.length, expected, got);
            }
        }
    }

    @Test
    public void brokenStreamsThatPlayedAreReloadedBeforeGivingUp() {
        StallWatch w = new StallWatch();
        // A stream that never played fails over at once.
        w.start(0);
        assertEquals(-1, w.retryAfterError(5_000));
        // One that played (e.g. its live playlist stopped updating) is reloaded after 2, 4 and 6 s.
        w.ready();
        assertEquals(2_000, w.retryAfterError(10_000));
        assertEquals(4_000, w.retryAfterError(40_000));
        assertEquals(6_000, w.retryAfterError(70_000));
        assertEquals(-1, w.retryAfterError(100_000));
        // The budget refills as old reloads leave the 3-minute window.
        assertEquals(6_000, w.retryAfterError(190_000));
        // A new stream starts with a full budget, once it has played.
        w.start(200_000);
        assertEquals(-1, w.retryAfterError(201_000));
        w.ready();
        assertEquals(2_000, w.retryAfterError(202_000));
    }

    @Test
    public void liveFeedsStuckLongAgoAreNotReloaded() {
        long now = 1_765_000_000_000L;
        assertFalse(MainActivity.frozenLive(now - 30_000, now));                // a normal short stall
        assertFalse(MainActivity.frozenLive(now - 14L * 3_600_000, now));      // an encoder clock hours off
        assertTrue(MainActivity.frozenLive(now - 25L * 3_600_000, now));
        assertTrue(MainActivity.frozenLive(now - 366L * 24 * 3_600_000, now)); // frozen a year ago
    }

    @Test
    public void liveDelayStaysReadableWhenFarBehind() {
        assertEquals("4.5 s", StreamHealth.delay(4_500));
        assertEquals("5 min", StreamHealth.delay(5 * 60_000 + 10_000));
        assertEquals("3 h", StreamHealth.delay(3 * 3_600_000L));
        assertEquals("366 d", StreamHealth.delay(366L * 86_400_000));
        assertEquals("0.0 s", StreamHealth.delay(-5));
    }

    @Test
    public void playlistStampsAreRemovedAndTheNewestSegmentIsDated() {
        String pl = "#EXTM3U\n#EXT-X-TARGETDURATION:9\n#EXT-X-MEDIA-SEQUENCE:7\n"
                + "#EXTINF:6.0,\na.ts\n#EXT-X-PROGRAM-DATE-TIME:2026-12-13T15:39:26.869Z\r\n#EXTINF:5.5,\nb.ts\n"
                + "#EXT-X-DISCONTINUITY\n#EXT-X-PROGRAM-DATE-TIME:2026-12-13T15:50:00Z\n#EXTINF:0.8,\nc.ts";
        PlaylistRepair.Repaired r = PlaylistRepair.repair(pl, new java.util.TreeMap<>());
        assertEquals("#EXTM3U\n#EXT-X-TARGETDURATION:9\n#EXT-X-MEDIA-SEQUENCE:7\n"
                + "#EXTINF:6.0,\na.ts\n#EXTINF:5.5,\nb.ts\n#EXT-X-DISCONTINUITY\n#EXTINF:0.8,\nc.ts", r.text);
        assertEquals("2026-12-13T15:39:26.869Z", r.stamp);   // the first stamp dates the segment after it
        assertEquals(6.0, r.secondsBefore, 1e-9);
        assertEquals(12.3, r.secondsTotal, 1e-9);
        // Multivariant playlists are left alone.
        assertNull(PlaylistRepair.repair("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nv.m3u8\n", new java.util.TreeMap<>()));
    }

    @Test
    public void audioAndVideoCanNumberTheSameBreakDifferently() {
        PlaylistRepair repair = new PlaylistRepair();
        String first = "#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:100\n#EXT-X-DISCONTINUITY-SEQUENCE:5\n"
                + "#EXTINF:5,\na.ts\n#EXT-X-DISCONTINUITY\n#EXTINF:5,\nb.ts\n";
        repair.repairTrack(first, "");
        repair.repairTrack(first.replace(":100", ":101"), "audio");
        String later = "#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:101\n#EXT-X-DISCONTINUITY-SEQUENCE:6\n#EXTINF:5,\nb.ts\n";
        assertTrue(repair.repairTrack(later, "").text.contains("DISCONTINUITY-SEQUENCE:6"));
        assertTrue(repair.repairTrack(later.replace(":101", ":102"), "audio").text.contains("DISCONTINUITY-SEQUENCE:6"));
    }

    @Test
    public void captionChoicesUseEqualStepsAndKeepOriginalDefaults() {
        MainActivity.CaptionChoice size = MainActivity.CaptionChoice.SIZE;
        assertEquals("100", size.def);
        assertEquals("100%", size.labels[size.index("unknown")]);
        assertEquals(5, size.values.length);
        for (int i = 0; i < size.values.length; i++) {
            assertEquals(50 + 25 * i, Integer.parseInt(size.values[i]));
            assertEquals(size.values[i] + "%", size.labels[i]);
        }
        MainActivity.CaptionChoice placement = MainActivity.CaptionChoice.POSITION;
        assertEquals("bottom", placement.def);
        assertEquals("Bottom", placement.labels[placement.index(null)]);
    }

    /** Full screen's info: how far the program on now is, and when it says a minute less. */
    @Test
    public void aProgramsProgressAndItsNextMinute() {
        Guide.Program p = new Guide.Program(1_000_000, 1_600_000, "Ten minutes");
        assertEquals(0, MainActivity.progress(p, 900_000));
        assertEquals(2_500, MainActivity.progress(p, 1_150_000));
        assertEquals(10_000, MainActivity.progress(p, 1_700_000));
        assertEquals(0, MainActivity.progress(new Guide.Program(5, 5, "No length"), 5));
        assertEquals("a whole number of minutes left: one of them has just begun", 60_000, MainActivity.untilNextMinute(p, 1_000_000));
        assertEquals("90 s left", 30_000, MainActivity.untilNextMinute(p, 1_510_000));
        assertEquals(1, MainActivity.untilNextMinute(p, 1_600_000));
    }

    @Test
    public void shortLiveWindowsStartInTheirMiddle() {
        // 111 TV: three segments (≈29 s) with a 14 s target, so three target durations don't fit.
        String shortWindow = "#EXTM3U\r\n#EXT-X-VERSION:3\r\n#EXT-X-TARGETDURATION:14\r\n#EXT-X-MEDIA-SEQUENCE:62613\r\n"
                + "#EXTINF:12.5,\r\na.ts\r\n#EXTINF:8.334,\r\nb.ts\r\n#EXTINF:8.333,\r\nc.ts\r\n";
        String fixed = startInside(shortWindow);
        assertTrue(fixed, fixed.startsWith("#EXTM3U\r\n#EXT-X-START:TIME-OFFSET=-14.584\n#EXT-X-VERSION:3"));
        assertEquals(fixed.replace("#EXT-X-START:TIME-OFFSET=-14.584\n", ""), shortWindow);
        assertSame(fixed, startInside(fixed)); // once is enough

        String longWindow = "#EXTM3U\n#EXT-X-TARGETDURATION:6\n" + "#EXTINF:6.0,\ns.ts\n".repeat(5);
        assertSame(longWindow, startInside(longWindow)); // 24 s fit in 30 s
        assertTrue(startInside("#EXTM3U\n#EXT-X-TARGETDURATION:6\n" + "#EXTINF:6.0,\ns.ts\n".repeat(3))
                .contains("TIME-OFFSET=-9.000"));
        for (String told : new String[]{"#EXT-X-ENDLIST\n", "#EXT-X-START:TIME-OFFSET=-20\n",
                "#EXT-X-SERVER-CONTROL:HOLD-BACK=20\n"}) {
            String pl = shortWindow + told;
            assertSame(told, pl, startInside(pl));
        }
        assertNull(PlaylistRepair.repair("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nv.m3u8\n", new java.util.TreeMap<>())); // not a media playlist
        for (String broken : new String[]{"#EXTM3U\n#EXT-X-TARGETDURATION:x\n#EXTINF:6.0,\ns.ts\n",
                "#EXTM3U\n#EXT-X-TARGETDURATION:14\n#EXTINF:x,\ns.ts\n#EXTINF:6.0,\ns.ts\n"}) {
            assertSame(broken, startInside(broken));
        }
        // The stamps are taken out in the same pass, and the start still goes in.
        String stamped = "#EXTM3U\n#EXT-X-TARGETDURATION:14\n#EXT-X-PROGRAM-DATE-TIME:2026-01-01T00:00:00Z\n#EXTINF:10.0,\na.ts\n";
        assertEquals("#EXTM3U\n#EXT-X-START:TIME-OFFSET=-5.000\n#EXT-X-TARGETDURATION:14\n#EXTINF:10.0,\na.ts\n", startInside(stamped));
    }

    /** A media playlist as WorldTV hands it to the player. */
    private static String startInside(String playlist) {
        return PlaylistRepair.startInsideWindow(PlaylistRepair.repair(playlist, new java.util.TreeMap<>()));
    }

    @Test
    public void playlistsWithBlankLinesBeforeTheHeaderAreRead() throws Exception {
        // ExoPlayer's own parser skips these, so such a stream plays: it must not be turned away first.
        for (String text : new String[]{"\r\n#EXTM3U\n#EXTINF:6,\na.ts\n", "  \n\t#EXTM3U\n", "\uFEFF\n#EXTM3U\n"}) {
            byte[] playlist = text.getBytes(StandardCharsets.UTF_8);
            assertArrayEquals(playlist, PlaylistRepair.read(new java.io.ByteArrayInputStream(playlist)));
        }
        // Read a little at a time while it is all blank, up to a limit.
        byte[] lateHeader = (String.join("", Collections.nCopies(900, "\n")) + "#EXTM3U\n").getBytes(StandardCharsets.UTF_8);
        assertArrayEquals(lateHeader, PlaylistRepair.read(new java.io.ByteArrayInputStream(lateHeader)));
        byte[] onlyBlank = (String.join("", Collections.nCopies(2000, " ")) + "#EXTM3U\n").getBytes(StandardCharsets.UTF_8);
        try {
            PlaylistRepair.read(new java.io.ByteArrayInputStream(onlyBlank));
            fail("read on through 2000 blanks");
        } catch (androidx.media3.common.ParserException expected) {
            // refused
        }
        byte[] notOne = "\n\n<html>#EXTM3U".getBytes(StandardCharsets.UTF_8);
        try {
            PlaylistRepair.read(new java.io.ByteArrayInputStream(notOne));
            fail("a web page was read as a playlist");
        } catch (androidx.media3.common.ParserException expected) {
            // refused
        }
    }

    @Test
    public void onlyPlaylistsAreReadWhole() throws Exception {
        byte[] playlist = "#EXTM3U\n#EXTINF:6,\na.ts\n".getBytes(StandardCharsets.UTF_8);
        assertArrayEquals(playlist, PlaylistRepair.read(new java.io.ByteArrayInputStream(playlist)));
        byte[] marked = ("\uFEFF" + "#EXTM3U\n").getBytes(StandardCharsets.UTF_8); // a byte-order mark first
        assertArrayEquals(marked, PlaylistRepair.read(new java.io.ByteArrayInputStream(marked)));

        // An address that is really an endless stream: given up after its first bytes.
        int[] taken = {0};
        java.io.InputStream endless = new java.io.InputStream() {
            @Override public int read() {
                taken[0]++;
                return 0x47; // the first byte of every MPEG-TS packet
            }
        };
        try {
            PlaylistRepair.read(endless);
            fail("an endless stream was read as a playlist");
        } catch (IOException expected) {
            assertTrue("read " + taken[0] + " bytes first", taken[0] <= 16);
        }
        for (String other : new String[]{"", "#EXT", "<html>"}) {
            try {
                PlaylistRepair.read(new java.io.ByteArrayInputStream(other.getBytes(StandardCharsets.UTF_8)));
                fail("accepted " + other);
            } catch (IOException expected) {
                // refused
            }
        }
        // A playlist that never ends is refused too, past 8 MB.
        java.io.InputStream neverEnding = new java.io.SequenceInputStream(new java.io.ByteArrayInputStream(playlist), new java.io.InputStream() {
            @Override public int read() {
                taken[0]++;
                return '\n';
            }
        });
        taken[0] = 0;
        try {
            PlaylistRepair.read(neverEnding);
            fail("a playlist without end was read");
        } catch (IOException expected) {
            assertTrue("read " + taken[0] + " bytes", taken[0] > 8_000_000 && taken[0] < 9_000_000);
        }
    }

    @Test
    public void paneSelectionKeepsToThePaneWithoutResettingThePlayer() {
        androidx.media3.common.Format p720 = new androidx.media3.common.Format.Builder().setHeight(720).setAverageBitrate(3_000_000).build();
        androidx.media3.common.Format rateOnly = new androidx.media3.common.Format.Builder().setAverageBitrate(3_321_280).build();
        androidx.media3.common.Format unknown = new androidx.media3.common.Format.Builder().build();
        assertTrue(PaneSelection.fits(p720, 0, Integer.MAX_VALUE));        // one stream: anything
        assertFalse(PaneSelection.fits(p720, 576, Integer.MAX_VALUE));
        assertTrue(PaneSelection.fits(p720, 720, Integer.MAX_VALUE));
        assertTrue(PaneSelection.fits(rateOnly, 576, Integer.MAX_VALUE)); // no size to judge by
        assertFalse(PaneSelection.fits(rateOnly, 576, 2_294_080));          // so by rate
        assertTrue(PaneSelection.fits(rateOnly, 576, 3_321_280));
        assertTrue(PaneSelection.fits(unknown, 576, 2_294_080));
    }

    @Test
    public void coloursTakeAnAlpha() {
        assertEquals(0x403B82F6, Palette.alpha(0xFF3B82F6, 0x40));
        assertEquals(0xFF161B22, Palette.alpha(0x00161B22, 0xFF));
        assertEquals(0x00FFFFFF, Palette.alpha(0xFFFFFFFF, 0));
    }

    @Test
    public void aColourLaidOverAnotherIsWhatTheScreenShows() {
        assertEquals("half white over black is mid grey", 0xFF808080, Palette.over(0x80FFFFFF, 0xFF000000));
        assertEquals("an opaque top hides what is under it", 0xFF123456, Palette.over(0xFF123456, 0xFF000000));
        assertEquals("over nothing, the top is unchanged", 0x505586D5, Palette.over(0x505586D5, 0x00000000));
        assertEquals("nothing over a colour leaves it", 0xFF1A2130, Palette.over(0x00000000, 0xFF1A2130));
        // 0x50 of 0x5586D5 over 0x1A2130, by hand: red (85·80 + 26·175) / 255 = 44.5, green 64.7, blue 99.8.
        assertEquals(0xFF2D4164, Palette.over(0x505586D5, 0xFF1A2130));
    }

    /** BBC Drama's shape, simplified: a block with a letter cut out of it, and letters under it. */
    private static final String[] BLOCK_AND_LETTERS = {
            "############",
            "###    #####",
            "### ### ####",
            "###    #####",
            "### ### ####",
            "###    #####",
            "############",
            "            ",
            "###  #  # # ",
            "# #  #  # # ",
            "# #  #  ### ",
            "###  #  # # "};

    @Test
    public void logosTooPaleForTheLightTileGetADarkOne() {
        // The colours of real logos that can't be read on the light tile.
        assertTrue("BBC Food, white", darkTile(BLOCK_AND_LETTERS, '#', 0xFFFFFFFF));
        assertTrue("BBC Drama, cyan", darkTile(BLOCK_AND_LETTERS, '#', 0xFF00FFFF));
        assertTrue("BBC Three, lime", darkTile(BLOCK_AND_LETTERS, '#', 0xFF8CFF00));
        assertTrue("Mansudae, yellow", darkTile(BLOCK_AND_LETTERS, '#', 0xFFFFE600));
        assertTrue("TV Arta, light grey", darkTile(BLOCK_AND_LETTERS, '#', 0xFFB4B4B4));
        assertTrue("Paraguay TV, faint white", darkTile(BLOCK_AND_LETTERS, '#', 0x70FFFFFF));
        // Colours that show on the light tile keep it.
        assertFalse("BBC First, black", darkTile(BLOCK_AND_LETTERS, '#', 0xFF000000));
        assertFalse("BBC Brit, navy", darkTile(BLOCK_AND_LETTERS, '#', 0xFF0A2864));
        assertFalse("BBC Two, teal", darkTile(BLOCK_AND_LETTERS, '#', 0xFF14AA8C));
        assertFalse("BBC News, red", darkTile(BLOCK_AND_LETTERS, '#', 0xFFBB0000));
        assertFalse("Nickelodeon, orange", darkTile(BLOCK_AND_LETTERS, '#', 0xFFFF6E00));
    }

    @Test
    public void logosOfTwoColoursGetTheTileThatHidesLess() {
        String[] twoWords = {
                "ooo o o ooo ", "o   o o  o  ", "ooo ooo  o  ", "o   o o  o  ", "            ",
                "### # # ### ", "#   # #  #  ", "### ###  #  ", "#   # #  #  "};
        String[] blocksAndWord = {
                "ooooo ooooo ooooo", "o##oo o###o o#ooo", "o#o#o oo#oo o#ooo", "o##oo oo#oo o#ooo", "o#o#o oo#oo o##oo", "ooooo ooooo ooooo",
                "                 ", "  ## ### ## # #  ", "  #  # # #  # #  ", "  #  ### ## ###  "};
        assertTrue("RTL Web Radio: the red blocks show on both tiles, the white word only on the dark one",
                darkTile(blocksAndWord, 'o', 0xFFE63228, '#', 0xFFFFFFFF));
        assertFalse("white and black: the dark tile would hide the black", darkTile(twoWords, 'o', 0xFF000000, '#', 0xFFFFFFFF));
        String[] twoOfThree = {
                "ooo o o ooo ", "o   o o  o  ", "ooo ooo  o  ", "o   o o  o  ", "            ",
                "ooo o o ooo ", "o   o o  o  ", "ooo ooo  o  ", "o   o o  o  ", "            ",
                "### # # ### ", "#   # #  #  ", "### ###  #  ", "#   # #  #  "};
        assertFalse("Distrito Comedia, lime and navy: the dark tile would hide its name", darkTile(twoOfThree, 'o', 0xFF14E600, '#', 0xFF1E1464));
        assertTrue("the same in lime and orange", darkTile(twoOfThree, 'o', 0xFF14E600, '#', 0xFFFF6E00));
    }

    @Test
    public void logosReadableByTheirOwnBackgroundOrOutlineKeepTheLightTile() {
        String[] card = {
                "                ", "  oooooooooooo  ", "  o##oo##oo##o  ", "  o#o#o#o#o#oo  ", "  o##oo##oo#oo  ",
                "  o#o#o#o#o#oo  ", "  o##oo##oo##o  ", "  oooooooooooo  ", "                "};
        assertFalse("BBC News: white letters on a red card", darkTile(card, 'o', 0xFFBB0000, '#', 0xFFFFFFFF));
        assertFalse("KTV News: blue letters on a white card", darkTile(card, 'o', 0xFFFFFFFF, '#', 0xFF1E50A0));
        // No see-through part at all: the tile is only a frame.
        String[] solid = {"oooooo", "o#oo#o", "o#oo#o", "oooooo"};
        assertFalse(darkTile(solid, 'o', 0xFFFFFFFF, '#', 0xFF000000));
        assertFalse(darkTile(solid, 'o', 0xFFFFFFFF, '#', 0xFFFFFFFF));
        // TV3: navy letters in a thin white outline, drawn larger than a pixel is looked at.
        String[] outlined = {
                "oooooooooo  ooooo", "o########o  o###o", "o########o  o###o", "ooooo#oooo  o###o", "    o#o     o###o",
                "    o#o     o###o", "    o#o     o###o", "    ooo     ooooo"};
        assertFalse("the navy shows behind the lost outline", darkTile(outlined, 'o', 0xFFFFFFFF, '#', 0xFF1E1E78));
        assertTrue("the same shape all white is lost", darkTile(outlined, 'o', 0xFFFFFFFF, '#', 0xFFFFFFFF));
    }

    @Test
    public void aLogosTileIsTheSameAtAnySizeAndNothingDrawnKeepsTheLightOne() {
        for (int scale : new int[]{1, 4, 13, 26}) { // up to 312 pixels a side, the most a tile's logo is loaded at
            int size = 12 * scale;
            assertTrue("white at " + size, darkTile(scale, BLOCK_AND_LETTERS, '#', 0xFFFFFFFF));
            assertFalse("navy at " + size, darkTile(scale, BLOCK_AND_LETTERS, '#', 0xFF0A2864));
        }
        assertFalse(LogoShade.needsDarkTile(new int[100], 10, new int[]{0, 0, 10, 10}));
        assertFalse(LogoShade.needsDarkTile(new int[]{0xFFFFFFFF}, 1, new int[]{0, 0, 1, 1}));
    }

    @Test
    public void seeThroughMarginsAroundALogoAreLeftOut() {
        int width = 20, height = 12;
        int[] px = new int[width * height];
        for (int y = 4; y < 9; y++) for (int x = 6; x < 17; x++) px[y * width + x] = 0xFFFFFFFF;
        px[0] = 0x0A000000; // a trace nobody sees doesn't keep the margin
        int[] box = LogoShade.drawing(px, width, height);
        assertArrayEquals(new int[]{6, 4, 11, 5}, box);
        // A faint shadow that can be seen isn't cut off, nor is anything of a logo that fills its picture.
        px[10 * width + 18] = 0x40000000;
        assertArrayEquals(new int[]{6, 4, 13, 7}, LogoShade.drawing(px, width, height));
        px[0] = px[px.length - 1] = 0xFF000000;
        assertArrayEquals(new int[]{0, 0, width, height}, LogoShade.drawing(px, width, height));
        assertArrayEquals("nothing drawn: the whole picture", new int[]{0, 0, 5, 3}, LogoShade.drawing(new int[15], 5, 3));
    }

    /** Whether a logo drawn in characters (a space is see-through) gets the dark tile, at 8 pixels a character. */
    private static boolean darkTile(String[] rows, int... characterAndColour) {
        return darkTile(8, rows, characterAndColour);
    }

    private static boolean darkTile(int scale, String[] rows, int... characterAndColour) {
        return tileOf(scale, rows, characterAndColour) == LogoShade.DARK_TILE;
    }

    /** The tile a logo drawn in characters (a space is see-through) gets, at {@code scale} pixels a character. */
    private static int tileOf(int scale, String[] rows, int... characterAndColour) {
        int width = rows[0].length() * scale, height = rows.length * scale;
        int[] px = new int[width * height];
        for (int i = 0; i < px.length; i++) {
            char c = rows[i / width / scale].charAt(i % width / scale);
            for (int k = 0; k < characterAndColour.length; k += 2) if (c == characterAndColour[k]) px[i] = characterAndColour[k + 1];
        }
        return LogoShade.tile(px, width, LogoShade.drawing(px, width, height));
    }

    /**
     * Owner (2026-12-17): KIIS FM's logo was hard to read. Its three colours, as its picture has them: a pale grey FM
     * that the light tile loses, and a magenta KIIS and a grey 102.7 that the dark tile loses. The deep tile keeps all
     * three; a logo of only one of those kinds keeps its usual tile.
     */
    @Test
    public void aLogoInPaleAndMiddlingColoursGetsTheDeepTile() {
        int pale = 0xFFBDBCC1, magenta = 0xFFD0007F, grey = 0xFF707070;
        String[] kiis = {
                "     ggg ggg ggg     ", "     g g g g g g     ", "     ggg g g ggg     ", "                     ",
                "mmmm mmmm  pppp pppp ", "m  m m  m  p    p  p ", "mmmm mmmm  ppp  p  p ", "m    m     p    p  p "};
        assertEquals("KIIS FM", LogoShade.DEEP_TILE, tileOf(8, kiis, 'g', grey, 'm', magenta, 'p', pale));
        assertEquals("only its magenta and grey: the light tile shows them", LogoShade.LIGHT_TILE, tileOf(8, kiis, 'g', grey, 'm', magenta, 'p', grey));
        assertEquals("all pale: the dark tile", LogoShade.DARK_TILE, tileOf(8, kiis, 'g', pale, 'm', pale, 'p', pale));
        assertEquals("all black: the light tile", LogoShade.LIGHT_TILE, tileOf(8, kiis, 'g', 0xFF000000, 'm', 0xFF000000, 'p', 0xFF000000));
    }

    @Test
    public void aTvsModelNamesItsMakerOnce() {
        assertEquals("Amazon AFTKM", Diagnostics.modelName("Amazon", "AFTKM"));
        assertEquals("Google TV Streamer", Diagnostics.modelName("Google", "Google TV Streamer"));
        assertEquals("Google Chromecast", Diagnostics.modelName("Google", "Chromecast"));
        assertEquals("NVIDIA SHIELD Android TV", Diagnostics.modelName("NVIDIA", "SHIELD Android TV"));
        assertEquals("AFTKM", Diagnostics.modelName("", "AFTKM"));
    }

    @Test
    public void radioAndTvNameACountryAlikeByItsCode() {
        try {
            I18n.set("en");
            I18n.catalogCountryNames(Map.of("US", "United States", "HK", "Hong Kong"));
            Channel station = new Channel(true, "s", "KEXP");
            station.country = "US";
            station.countryName = "The United States Of America"; // as radio-browser.info sends it
            Channel channel = new Channel(false, "c", "CNN");
            channel.country = "US";
            channel.countryName = "United States";                 // the TV catalog's (iptv-org)
            assertEquals(Util.flag("US") + " United States", channel.meta());
            assertEquals(Util.flag("US") + " United States", station.meta());
            // The TV catalog's name, not Android's ("Hong Kong SAR China").
            assertEquals("Hong Kong", I18n.country("HK", "Hong Kong SAR"));
            // A country the TV catalog lacks: Android's English name, not the directory's.
            assertEquals("United Kingdom", I18n.country("GB", "The United Kingdom Of Great Britain And Northern Ireland"));
            assertEquals("a code nobody knows keeps the name given", "Somewhere", I18n.country("Q1", "Somewhere"));
        } finally {
            I18n.catalogCountryNames(Map.of());
        }
    }

    @Test
    public void theCompanionWebsiteChartsTvAndRadioInTheAppsColours() {
        assertEquals("#3B82F6", Palette.css(0xFF3B82F6));
        assertEquals("#0D1117", Palette.css(0xFF0D1117));
        List<String> tvThenRadio = Arrays.asList(Palette.css(Palette.TV), Palette.css(Palette.RADIO));
        assertEquals("the website's day bars: TV below, radio above", tvThenRadio, colours(CompanionPage.html(), "linear-gradient(to top,"));
        assertEquals("the chosen day's reading: TV, then radio", tvThenRadio, colours(CompanionPage.html(), ".reading span"));
        java.util.regex.Matcher left = java.util.regex.Pattern.compile("[A-Z]+_COLOR").matcher(CompanionPage.html());
        assertFalse("no placeholder left unfilled", left.find());
    }

    /** The first two colours (#RRGGBB) the page uses from where on, written out or by the highlight's name. */
    private static List<String> colours(String page, String where) {
        int at = page.indexOf(where);
        assertTrue("the page has no " + where, at >= 0);
        java.util.regex.Matcher colour = java.util.regex.Pattern.compile("#[0-9A-Fa-f]{6}\\b|var\\(--acc\\)").matcher(page).region(at, page.length());
        String highlight = page.split("--acc:")[1].substring(0, 7);
        List<String> out = new ArrayList<>();
        while (out.size() < 2 && colour.find()) out.add(colour.group().startsWith("#") ? colour.group() : highlight);
        return out;
    }

    @Test
    public void optionAndSettingsNamesAreInSentenceCase() {
        StringBuilder wrong = new StringBuilder();
        for (String[][] table : new String[][][]{MainActivity.SETTINGS_ICONS, MainActivity.OPTION_ICONS}) {
            for (String[] row : table) {
                String[] words = row[0].split(" ");
                for (int i = 1; i < words.length; i++) {
                    // Only names stay capitalised, like TV.
                    if (Character.isUpperCase(words[i].charAt(0)) && !words[i].equals("TV")) wrong.append(row[0]).append("; ");
                }
            }
        }
        assertEquals("", wrong.toString());
    }

    @Test
    public void theLeftMenuRowsShareTheListHeight() {
        // 10 entries in 780 px: each row gets 78 px, so the last one ends at the bottom.
        assertEquals(78, MenuFit.rowPx(780, 10));
        // Leftover pixels stay at the bottom rather than making the last row taller than the rest.
        assertEquals(78, MenuFit.rowPx(789, 10));
        assertEquals("not laid out yet: rows keep their own height", 0, MenuFit.rowPx(0, 10));
        assertEquals("an empty menu has no rows to size", 0, MenuFit.rowPx(780, 0));
        // A row too short for a line of text (a short window, many entries) keeps its own height instead of clipping it.
        assertEquals(78, MenuFit.orNatural(78, 45));
        assertEquals(45, MenuFit.orNatural(45, 45));
        assertEquals(0, MenuFit.orNatural(30, 45));
    }

    @Test
    public void theCompanionWebsiteQrCodeReadsBackAsItsAddress() throws Exception {
        for (String address : new String[]{"http://192.168.1.20:8765/worldtv", "http://10.0.2.15:8765/worldtv"}) {
            boolean[][] dark = Qr.modules(address);
            int n = dark.length;
            // A light border 4 squares wide on every side, which cameras need to find the code.
            for (int i = 0; i < n; i++) {
                for (int b = 0; b < 4; b++) {
                    assertFalse(dark[b][i] || dark[n - 1 - b][i] || dark[i][b] || dark[i][n - 1 - b]);
                }
            }
            assertTrue("the code starts right inside the border", dark[4][4]);
            // As drawn for a 300 px box: whole pixels per square, no wider than the box.
            int scale = Qr.scale(n, 300), size = n * scale;
            assertTrue(size <= 300 && size + n > 300);
            int[] pixels = Qr.pixels(dark, scale);
            assertEquals("the top-left corner is the white border", 0xFFFFFFFF, pixels[0]);
            assertEquals("the finder pattern's corner is black", 0xFF000000, pixels[4 * scale * size + 4 * scale]);
            // Read back as a phone would.
            com.google.zxing.Result read = new com.google.zxing.qrcode.QRCodeReader().decode(new com.google.zxing.BinaryBitmap(
                    new com.google.zxing.common.HybridBinarizer(new com.google.zxing.RGBLuminanceSource(size, size, pixels))));
            assertEquals(address, read.getText());
        }
    }

    @Test
    public void aPaneThatFindsNoVideoDecoderFreeDoesNotCountAgainstItsStream() {
        // As the Google TV Streamer refused a fifth decoder (its log), under media3's wrapper. 4001 is media3's
        // code for a decoder that couldn't start, 2004 a server's error answer.
        Throwable busy = new RuntimeException("Decoder init failed: c2.mtk.avc.decoder",
                new IllegalStateException("Failed to initialize c2.mtk.avc.decoder, error 0xfffffff4 (NO_MEMORY)"));
        assertTrue(MainActivity.noVideoDecoderFree(4001, "video/avc", busy));
        assertTrue(MainActivity.noVideoDecoderFree(4001, "video/hevc", busy));
        // Everything else still counts against the stream:
        assertFalse(MainActivity.noVideoDecoderFree(4001, "audio/mp4a-latm", busy)); // a sound decoder
        assertFalse(MainActivity.noVideoDecoderFree(4001, null, busy));              // not a renderer's
        assertFalse(MainActivity.noVideoDecoderFree(2004, "video/avc", busy));       // the server's answer
        assertFalse(MainActivity.noVideoDecoderFree(4001, "video/avc",               // no decoder can play it
                new RuntimeException("Decoder init failed: OMX.google.h264.decoder, profile not supported")));
        assertFalse(MainActivity.noVideoDecoderFree(4001, "video/avc", null));
    }

    @Test
    public void multiViewDecodesSoundOnlyForTheHeardPane() {
        assertTrue(MainActivity.decodesAudio(true, true));
        assertFalse(MainActivity.decodesAudio(false, true)); // muted panes leave their sound undecoded
        assertTrue(MainActivity.decodesAudio(false, false)); // one stream keeps its sound ready, even muted in preview
        assertTrue(MainActivity.decodesAudio(true, false));

        androidx.media3.common.TrackSelectionParameters start = new androidx.media3.common.TrackSelectionParameters.Builder()
                .setMaxVideoSize(Integer.MAX_VALUE, 576).setMaxVideoBitrate(2_000_000).build();
        assertSame(start, MainActivity.withAudio(start, true)); // nothing to change: no new selection
        androidx.media3.common.TrackSelectionParameters off = MainActivity.withAudio(start, false);
        assertTrue(off.disabledTrackTypes.contains(androidx.media3.common.C.TRACK_TYPE_AUDIO));
        assertEquals(576, off.maxVideoHeight); // the pane's quality limits stay
        assertEquals(2_000_000, off.maxVideoBitrate);
        assertSame(off, MainActivity.withAudio(off, false));
        assertEquals(start, MainActivity.withAudio(off, true));
    }

    @Test
    public void theFullScreenKeysAreNamedInEveryLanguage() {
        assertEquals("[OK or BACK]Close overlay", KeyHintsTest.shown("OK or BACK  ·  close overlay"));
        try {
            for (String lang : I18n.COLUMNS) {
                I18n.set(lang);
                assertNotEquals(lang, "OK or BACK  ·  close overlay", I18n.t("OK or BACK  ·  close overlay"));
                assertTrue(lang, KeyHintsTest.shown(I18n.t("OK or BACK  ·  close overlay")).startsWith("[OK "));
                assertNotEquals(lang, "BACK  ·  close overlay", I18n.t("BACK  ·  close overlay"));
                // One name for BACK, wherever it is told of.
                String key = KeyHintsTest.shown(I18n.t("BACK  ·  close menu")).split("]")[0];
                for (String does : new String[]{"close overlay", "cancel move"}) {
                    assertEquals(lang, key, KeyHintsTest.shown(I18n.t("BACK  ·  " + does)).split("]")[0]);
                }
            }
        } finally {
            I18n.set("en");
        }
    }

    @Test
    public void captionRepeatedAcrossSegmentsShowsOnce() {
        // Pluto repeats a cue that crosses into the next subtitle segment, so both are active at once.
        androidx.media3.common.text.Cue line = new androidx.media3.common.text.Cue.Builder().setText("I'm really constipated.").build();
        androidx.media3.common.text.Cue again = new androidx.media3.common.text.Cue.Builder().setText("I'm really constipated.").build();
        androidx.media3.common.text.Cue next = new androidx.media3.common.text.Cue.Builder().setText("You know what?").build();
        assertEquals("I'm really constipated.", MainActivity.joinCues(java.util.Arrays.asList(line, again)).toString());
        assertEquals("You know what?\nI'm really constipated.", MainActivity.joinCues(java.util.Arrays.asList(next, line, again)).toString());
        assertEquals("", MainActivity.joinCues(Collections.emptyList()).toString());
        // Copies that differ only in spacing or line breaks, and a line repeated within one cue, show once.
        androidx.media3.common.text.Cue wrapped = new androidx.media3.common.text.Cue.Builder().setText("We got about an hour\nand a half left.").build();
        androidx.media3.common.text.Cue rewrapped = new androidx.media3.common.text.Cue.Builder().setText("We got about an hour and a half left. ").build();
        assertEquals("We got about an hour\nand a half left.", MainActivity.joinCues(java.util.Arrays.asList(wrapped, rewrapped)).toString());
        androidx.media3.common.text.Cue twice = new androidx.media3.common.text.Cue.Builder().setText("I gotta go talk to Harlan.\nI gotta go talk to Harlan. ").build();
        assertEquals("I gotta go talk to Harlan.", MainActivity.joinCues(Collections.singletonList(twice)).toString());
    }

    @Test
    public void layoutChangesCannotTriggerCascadingQualityDrops() {
        StreamOptions first = new StreamOptions(), second = new StreamOptions();
        first.tracksChanged(1000);
        assertFalse(first.canAdapt(1100));
        assertTrue(second.canAdapt(1100));
        first.tracksChanged(6000);
        assertFalse(first.canAdapt(14000));
        assertTrue(first.canAdapt(18000));
        first.quality(1577180, true);
        assertFalse(first.canAdapt(25000));
    }

    @Test
    public void bitrateRecoveryStaysInItsPaneAndKeepsTheSizeLimit() {
        StreamOptions[] panes = {new StreamOptions(), new StreamOptions(), new StreamOptions(), new StreamOptions()};
        panes[1].quality(1577180, true);
        panes[2].quality(720, false);
        java.util.Set<Integer> sizes = heights(360, 480, 720, 1080);
        assertTrue(panes[0].rebuffer(3321280, heights(1577180, 2294080, 3321280)));
        assertEquals(576, panes[0].cap(576, sizes));
        assertEquals(0, panes[0].cap(0, sizes));
        assertEquals(2294080, panes[0].autoLimit);
        assertTrue(panes[0].releaseRateLimit());
        assertFalse(panes[0].releaseRateLimit());
        assertEquals(576, panes[0].cap(576, sizes));
        assertEquals(1577180, panes[1].bitrate);
        assertEquals(720, panes[2].height);
        assertEquals(Integer.MAX_VALUE, panes[3].autoLimit);
        assertEquals(480, panes[3].cap(480, sizes));
    }

    @Test
    public void automaticQualityRecoversAndRespectsManualChoices() {
        StreamOptions o = new StreamOptions();
        java.util.Set<Integer> rates = heights(640930, 1042180, 1577180, 2294080, 3321280);
        assertTrue(o.automatic());
        assertFalse(o.rebuffer(-1, rates));
        assertTrue(o.rebuffer(3321280, rates));
        assertEquals(2294080, o.autoLimit);
        assertTrue(o.rebuffer(2294080, rates));
        assertEquals(1577180, o.autoLimit);
        assertFalse(o.rebuffer(3321280, rates));
        assertFalse(o.playing(1000, true));
        assertFalse(o.playing(44000, false));
        assertFalse(o.playing(50000, true));
        assertFalse(o.playing(94999, true));
        assertTrue(o.playing(95000, true));
        assertEquals(Integer.MAX_VALUE, o.autoLimit);
        o.quality(2294080, true);
        assertFalse(o.rebuffer(2294080, rates));
        assertEquals(0, o.cap(480, heights(360, 720)));
        o.quality(720, false);
        assertFalse(o.rebuffer(2294080, rates));
        o.quality(0, true);
        assertTrue(o.automatic());
        assertFalse(o.rebuffer(640930, rates));
    }

    @Test
    public void discontinuityCountsStayTheSameForEachSegment() {
        java.util.TreeMap<Long, Long> counts = new java.util.TreeMap<>();
        // Segments 100-102, then a new program from 103: counts 5, 5, 5, 6.
        String first = "#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:100\n#EXT-X-DISCONTINUITY-SEQUENCE:5\n"
                + "#EXTINF:6,\na.ts\n#EXTINF:6,\nb.ts\n#EXTINF:6,\nc.ts\n#EXT-X-DISCONTINUITY\n#EXTINF:6,\nd.ts\n";
        assertTrue(PlaylistRepair.repair(first, counts).text.contains("#EXT-X-DISCONTINUITY-SEQUENCE:5\n"));
        // The next refresh claims 7 for the same segments (seen on a live feed); 101 is still 5.
        String next = "#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:101\n#EXT-X-DISCONTINUITY-SEQUENCE:7\n"
                + "#EXTINF:6,\nb.ts\n#EXTINF:6,\nc.ts\n#EXT-X-DISCONTINUITY\n#EXTINF:6,\nd.ts\n#EXTINF:6,\ne.ts\n";
        PlaylistRepair.Repaired r = PlaylistRepair.repair(next, counts);
        assertTrue(r.text.contains("#EXT-X-DISCONTINUITY-SEQUENCE:5\n"));
        assertFalse(r.text.contains(":7"));
        assertEquals(Long.valueOf(6), counts.get(104L));
        // Once the first program has left the window, the count is the second program's: 6.
        String later = "#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:103\n#EXT-X-DISCONTINUITY-SEQUENCE:4\n"
                + "#EXTINF:6,\nd.ts\n#EXTINF:6,\ne.ts\n#EXTINF:6,\nf.ts\n";
        assertTrue(PlaylistRepair.repair(later, counts).text.contains("#EXT-X-DISCONTINUITY-SEQUENCE:6\n"));
        // A playlist without the header gets one when the remembered count isn't 0.
        String bare = "#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:104\n#EXTINF:6,\ne.ts\n";
        assertTrue(PlaylistRepair.repair(bare, counts).text.startsWith("#EXTM3U\n#EXT-X-DISCONTINUITY-SEQUENCE:6\n"));
        // A restarted stream (numbering far back) starts afresh with the server's count.
        String restarted = "#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:1\n#EXT-X-DISCONTINUITY-SEQUENCE:0\n#EXTINF:6,\nz.ts\n";
        counts.put(1000L, 50L);
        assertTrue(PlaylistRepair.repair(restarted, counts).text.contains("#EXT-X-DISCONTINUITY-SEQUENCE:0\n"));
    }

    /**
     * A low-latency stream's delta playlist leaves out segments it listed before, so the first one it does list
     * isn't number MEDIA-SEQUENCE: it is read as it came, and the counts stay those of the whole playlists.
     */
    @Test
    public void aPlaylistThatSkipsSegmentsIsLeftAsItCame() {
        java.util.TreeMap<Long, Long> counts = new java.util.TreeMap<>();
        String whole = "#EXTM3U\n#EXT-X-SERVER-CONTROL:CAN-SKIP-UNTIL=24\n#EXT-X-MEDIA-SEQUENCE:100\n#EXT-X-DISCONTINUITY-SEQUENCE:5\n"
                + "#EXTINF:6,\na.ts\n#EXTINF:6,\nb.ts\n#EXTINF:6,\nc.ts\n";
        assertNotNull("a whole one that may be followed by such", PlaylistRepair.repair(whole, counts));
        java.util.TreeMap<Long, Long> before = new java.util.TreeMap<>(counts);
        assertEquals(java.util.Map.of(100L, 5L, 101L, 5L, 102L, 5L), before);
        // Segments 100 to 102 skipped, a new program from 103: its count is 6, not that of 100.
        String delta = "#EXTM3U\n#EXT-X-SERVER-CONTROL:CAN-SKIP-UNTIL=24\n#EXT-X-MEDIA-SEQUENCE:100\n#EXT-X-DISCONTINUITY-SEQUENCE:5\n"
                + "#EXT-X-SKIP:SKIPPED-SEGMENTS=3\n#EXT-X-DISCONTINUITY\n#EXTINF:6,\nd.ts\n#EXTINF:6,\ne.ts\n";
        assertNull("numbered as if nothing were skipped", PlaylistRepair.repair(delta, counts));
        assertEquals("what it lists was remembered under the wrong numbers", before, counts);
    }


    @Test
    public void radioCountriesAreKeptByHowManyStationsTheyHold() {
        java.util.Map<String, List<Integer>> m = Util.recentLists(10);
        m.put("lu", Collections.nCopies(2, 0));
        m.put("be", Collections.nCopies(3, 0));
        m.put("nl", Collections.nCopies(4, 0));
        assertEquals(3, m.size()); // 9 in all: many small countries fit
        m.get("lu");               // used again
        m.put("de", Collections.nCopies(6, 0)); // 15: the least recently used go until 10 fit
        assertEquals(new HashSet<>(java.util.Arrays.asList("lu", "de")), m.keySet());
        m.put("us", Collections.nCopies(50, 0)); // larger than the limit by itself: still kept, alone
        assertEquals(Collections.singleton("us"), m.keySet());
        m.put("us", Collections.nCopies(1, 0));  // loaded again, smaller
        m.put("mt", Collections.nCopies(1, 0));
        assertEquals(2, m.size());
    }

    @Test
    public void radioStationsShareRepeatedTextsAndLinksAreListedOnce() throws Exception {
        // Built at run time, so equal texts are separate objects, as they are when a reply is parsed.
        JSONArray reply = new JSONArray();
        for (int i = 0; i < 3; i++) {
            reply.put(new JSONObject().put("stationuuid", "id" + i).put("name", "Station " + i)
                    .put("url_resolved", "https://radio.example/" + (i == 2 ? 0 : i)) // the third repeats the first link
                    .put("countrycode", new String("FR")).put("country", new String("France"))
                    .put("tags", new String("jazz,swing")).put("languagecodes", new String("fr"))
                    .put("codec", new String("MP3")).put("bitrate", 128));
        }
        reply.put(new JSONObject().put("name", "No id or link"));
        List<Channel> list = RadioRepository.stations(reply, new HashSet<>(), new HashMap<>());
        assertEquals(2, list.size());
        Channel a = list.get(0), b = list.get(1);
        assertEquals("Station 0", a.name);
        assertEquals("Station 1", b.name);
        assertEquals("France", a.countryName);
        assertEquals("jazz / swing", a.tags);
        assertEquals("MP3 128 kbps", a.sources.get(0).quality);
        assertArrayEquals(new String[]{"fr"}, a.languages);
        assertSame(a.country, b.country);
        assertSame(a.countryName, b.countryName);
        assertSame(a.tags, b.tags);
        assertSame(a.sources.get(0).quality, b.sources.get(0).quality);
        assertSame(a.languages[0], b.languages[0]);
    }

    @Test
    public void groupNamesLeaveOutTheirFlag() {
        assertEquals("France", new Group(Group.COUNTRY, "FR", "🇫🇷  France", 3).name());
        assertEquals("Côte d'Ivoire", new Group(Group.COUNTRY, "CI", "🇨🇮  Côte d'Ivoire", 0).name());
        assertEquals("News", new Group(Group.CATEGORY, "news", "News", 0).name());
    }

    @Test
    public void radioListCachesKeepOnlyTheMostRecentlyUsed() {
        java.util.Map<String, Integer> m = Util.recent(3);
        m.put("us", 1);
        m.put("fr", 2);
        m.put("de", 3);
        m.get("us");            // used again, so it stays
        m.put("jp", 4);         // the least recently used, fr, goes
        assertEquals(3, m.size());
        assertTrue(m.containsKey("us"));
        assertFalse(m.containsKey("fr"));
    }

    @Test
    public void broadcastLanguageCanFollowTheDeviceOrTheMenus() {
        assertEquals("any", MainActivity.resolveBroadcastLang("any", "fr", "de"));
        assertEquals("fr", MainActivity.resolveBroadcastLang("device", "fr", "de"));
        assertEquals("de", MainActivity.resolveBroadcastLang("menu", "fr", "de"));
        assertEquals("he", MainActivity.resolveBroadcastLang("device", "iw", "en"));
        assertEquals("id", MainActivity.resolveBroadcastLang("menu", "en", "in"));
        assertEquals("ja", MainActivity.resolveBroadcastLang("ja", "en", "en"));
        assertEquals("any", MainActivity.resolveBroadcastLang("device", "", "en"));
    }

    @Test
    public void guideReadsXmltvTimesAndKeepsOnlyWhatIsNeeded() throws Exception {
        assertEquals(1797202800000L, Guide.time("20261213230000 +0000")); // 2026-12-13 23:00 UTC
        assertEquals(1797202800000L, Guide.time("20261214000000 +0100"));
        assertEquals(1797202800000L, Guide.time("20261213180000 -0500"));
        assertEquals(1797202800000L, Guide.time("20261213230000"));
        assertEquals(0, Guide.time("soon"));
        assertEquals(0, Guide.time(null));

        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><tv>"
                + "<channel id=\"a\"><display-name>A</display-name></channel>"
                + "<programme start=\"20261213220000 +0000\" stop=\"20261213230000 +0000\" channel=\"a\"><title lang=\"en\">Old &amp; gone</title></programme>"
                + "<programme start=\"20261214000000 +0000\" stop=\"20261214010000 +0000\" channel=\"a\"><title>Later</title><desc> </desc><desc> Plans &amp; places </desc><desc>Other</desc></programme>"
                + "<programme start=\"20261213230000 +0000\" stop=\"20261214000000 +0000\" channel=\"a\"><title>Now &amp; then</title><title>Second title</title></programme>"
                + "<programme start=\"20261213233000 +0000\" stop=\"20261214003000 +0000\" channel=\"a\"><title>Overlapping</title></programme>"
                + "<programme start=\"20261213230000 +0000\" stop=\"20261214000000 +0000\" channel=\"b\"><title>Not wanted</title></programme>"
                + "<programme start=\"20261213230000 +0000\" stop=\"20261214000000 +0000\" channel=\"c\"><title> </title></programme>"
                + "<programme start=\"20261213230000 +0000\" stop=\"20261214000000 +0000\" channel=\"c\"><title>No guide information available at this time.</title></programme>"
                + "<programme start=\"20261213230000 +0000\" stop=\"20261214000000 +0000\" channel=\"a\"><title>No guide information available at this time</title></programme>"
                + "<programme start=\"20261213230000 +0000\" stop=\"20261214000000 +0000\" channel=\"newprefix-abc\"><desc>" + new String(new char[600]).replace('\0', 'x') + "</desc><title>Plex</title></programme>"
                + "</tv>";
        long t = 1797202800000L + 20 * 60_000L; // 23:20
        Map<String, Guide.Program[]> s = Guide.parseXmltv(new java.io.ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)),
                new HashSet<>(java.util.Arrays.asList("a", "c", "oldprefix-abc")), t, t + 24 * 3_600_000L);
        assertFalse(s.containsKey("b"));
        assertFalse(s.containsKey("c")); // no title
        assertEquals("Plex", s.get("oldprefix-abc")[0].title); // found by what follows the dash
        Guide.Program[] a = s.get("a");
        // The old one is before the window; of two that overlap the earlier ends where the later starts (owner, 2026-12-26).
        assertEquals(3, a.length);
        assertEquals("Now & then", a[0].title);
        assertEquals("until 23:30", 1797202800000L + 30 * 60_000L, a[0].stop);
        assertEquals("Overlapping", a[1].title);
        assertEquals("until midnight", 1797202800000L + 60 * 60_000L, a[1].stop);
        assertEquals("Later", a[2].title);
        assertEquals("Now & then", Guide.now(a, t).title);
        assertEquals("Overlapping", Guide.next(a, t).title);
        assertNull(Guide.now(a, a[2].stop));
        assertNull(Guide.next(a, a[2].stop));
        assertNull(Guide.next(null, t));
        assertEquals("Overlapping", Guide.next(a, a[0].start).title);
        assertEquals("Now & then", Guide.next(a, a[0].start - 1).title); // nothing on yet: the first one
        assertNull(Guide.now(null, t));

        File f = new File(Fakes.tempDir(), "g.bin");
        Guide.writeSchedule(s, f, "https://example.org/x.xml.gz", 24, null);
        Map<String, Guide.Program[]> back = Guide.readSchedule(f, "https://example.org/x.xml.gz", 12, null, false);
        assertEquals("Later", back.get("a")[2].title);
        assertEquals(512, back.get("oldprefix-abc")[0].description.length());
        assertTrue(back.get("oldprefix-abc")[0].description.endsWith("…"));
        assertEquals("Plans & places", a[2].description);
        assertEquals("", a[0].description);
        assertEquals(a[2].description, back.get("a")[2].description);
        assertEquals(a[0].stop, back.get("a")[0].stop);
        try {
            Guide.readSchedule(f, "https://example.org/other.xml", 24, null, false);
            fail("another file's programs");
        } catch (IOException expected) {
        }
        try {
            Guide.readSchedule(f, "https://example.org/x.xml.gz", 48, null, false);
            fail("kept for a shorter time than asked for now");
        } catch (IOException expected) {
        }
    }

    @Test
    public void guideCountsOnlyVerifiedListings() {
        Guide.Program[] p = {new Guide.Program(10, 20, "News"), new Guide.Program(30, 40, "Sports")};
        assertFalse(Guide.hasListings(null, 10));
        assertFalse(Guide.hasListings(new Guide.Program[0], 10));
        assertTrue(Guide.hasListings(p, 15));
        assertTrue(Guide.hasListings(p, 25));
        assertFalse(Guide.hasListings(p, 40));
        assertFalse(Guide.hasListings(p, 100));
    }

    @Test
    public void guideHighlightMovesProgramByProgram() {
        long h = 3_600_000L, t = 1797202800000L, now = t + h / 4, end = now + 24 * h; // t is on the hour
        Guide.Program[] p = {new Guide.Program(t - h, t, "Over"), new Guide.Program(t, t + h, "On"),
                new Guide.Program(t + h, t + 2 * h, "Next"), new Guide.Program(t + 3 * h, t + 4 * h, "After a gap")};
        long c = Guide.move(p, now, 1, now, end);
        assertEquals(t + h, c);
        c = Guide.move(p, c, 1, now, end);
        assertEquals(t + 3 * h, c); // over the gap
        assertEquals(c, Guide.move(p, c, 1, now, end)); // nothing further
        c = Guide.move(p, c, -1, now, end);
        assertEquals(t + h, c);
        c = Guide.move(p, c, -1, now, end);
        assertEquals(now, c); // what's on, never the past
        assertEquals(now, Guide.move(p, c, -1, now, end));
        assertEquals(t + h, Guide.move(p, t + 5 * h / 2, -1, now, end)); // from inside the gap
        assertEquals(t + 3 * h, Guide.move(p, t + 2 * h, 1, now, end));
        assertEquals(t + 3 * h, Guide.move(p, t + 4 * h, -1, now, end));
        assertEquals("After a gap", Guide.next(p, t + 2 * h).title);
        // No listings: half an hour at a time
        assertEquals(now + h / 2, Guide.move(null, now, 1, now, end));
        assertEquals(now, Guide.move(new Guide.Program[0], now, -1, now, end));
        assertEquals(end, Guide.move(null, end, 1, now, end));

        // The window stays on the half hour and moves only when the highlight would leave it
        assertEquals(t, Guide.window(0, now, now, 2 * h, 0));
        assertEquals(t, Guide.window(t, t + h, now, 2 * h, 0));
        assertEquals(t + 5 * h / 2, Guide.window(t, t + 3 * h, now, 2 * h, 0));
        assertEquals(t + h, Guide.window(t + 5 * h / 2, t + h, now, 2 * h, 0));
        assertEquals(t, Guide.window(t - h, now, now, 2 * h, 0));
    }

    @Test
    public void guideStartsOnTheClocksHalfHourInEveryTimeZone() {
        long m = 60_000, h = 60 * m;
        long nepal = 5 * h + 45 * m;                 // UTC+5:45
        long now = 1_000 * 24 * h + 10 * h + 7 * m;  // 10:07 UTC = 15:52 in Kathmandu
        long from = Guide.window(0, now, now, 2 * h, nepal);
        assertEquals(now - 22 * m, from);            // 15:30 there
        assertEquals(0, (from + nepal) % (30 * m));
        // The highlight moves three hours on: the window follows, still on that clock's half hours.
        long later = Guide.window(from, now + 3 * h, now, 2 * h, nepal);
        assertEquals(from + 2 * h + 30 * m, later);  // 18:00, half an hour before the highlight's 18:30
        // West of UTC, and with no offset at all
        long newfoundland = -(3 * h + 30 * m);       // 06:37 there
        assertEquals(now - 7 * m, Guide.window(0, now, now, 2 * h, newfoundland));
        long chatham = 12 * h + 45 * m;              // 22:52 there
        assertEquals(now - 22 * m, Guide.window(0, now, now, 2 * h, chatham));
        assertEquals(now - 7 * m, Guide.window(0, now, now, 2 * h, 0));
    }

    @Test
    public void guidePrefersReadyMadeFilesThatServeMostStreams() {
        Guide.Entry pluto = Guide.entry("A.us", "SD", "i.mjh.nz", "PlutoTV/us#123", null);
        assertEquals("https://raw.githubusercontent.com/matthuisman/i.mjh.nz/master/PlutoTV/us.xml.gz", pluto.file);
        assertEquals("123", pluto.id);
        Guide.Entry kanya = Guide.entry("A.us", "SD", "plex.tv", "5fd1", "https://epg.kanya.io/us/guide.xml.gz");
        assertEquals("A.us@SD", kanya.id);
        assertNull(Guide.entry("A.us", "SD", "tvtv.us", "x", null)); // a site to scrape: not used
        assertNull(Guide.entry(null, "SD", "i.mjh.nz", "PlutoTV/us#1", null));
        assertNull(Guide.entry("A.us", "SD", "i.mjh.nz", "../x#1", null));
        assertNull(Guide.entry("A.us", "SD", "i.mjh.nz", "PlutoTV/us#", null));
        assertEquals("", Guide.entry("A.us", null, "i.mjh.nz", "Plex/us#9", null).feed);

        List<Guide.Entry> all = new java.util.ArrayList<>();
        all.add(kanya);
        all.add(pluto);
        all.add(Guide.entry("A.us", "SD", "i.mjh.nz", "Plex/us#7", null));
        all.add(Guide.entry("B.us", "SD", "i.mjh.nz", "Plex/us#8", null));
        all.add(Guide.entry("A.us", "East", "i.mjh.nz", "Roku/all#e", null));
        all.add(Guide.entry("C.us", "SD", "plex.tv", "zz", "https://epg.kanya.io/us/guide.xml.gz"));
        Map<String, List<Guide.Ref>> index = Guide.arrange(all).byChannel;
        StringBuilder sd = new StringBuilder();
        for (Guide.Ref r : index.get("A.us")) {
            if (r.feed.equals("SD")) sd.append(r.id).append(' ');
            else assertEquals("e", r.id);
        }
        // Plex/us serves two streams, PlutoTV one, kanya comes last; the others stand in when the first is empty.
        assertEquals("7 123 A.us@SD ", sd.toString());
        assertEquals("C.us@SD", index.get("C.us").get(0).id); // kanya when there is nothing else
    }
    /** Plays {@code seconds} of a 1 kHz tone at {@code rmsDb} (0 = silence) and returns the last output peak. */
    private static int playTone(VolumeLeveler l, double rmsDb, double seconds) {
        int rate = 48000, frames = 1024, peakOut = 0;
        double amp = rmsDb == 0 ? 0 : Math.sqrt(2) * Math.pow(10, rmsDb / 20) * 32767;
        for (int n = 0; n < seconds * rate / frames; n++) {
            java.nio.ByteBuffer in = java.nio.ByteBuffer.allocateDirect(frames * 4).order(java.nio.ByteOrder.nativeOrder());
            for (int f = 0; f < frames; f++) {
                short v = (short) Math.round(amp * Math.sin(2 * Math.PI * 1000 * (n * frames + f) / rate));
                in.putShort(v).putShort(v);
            }
            in.flip();
            l.queueInput(in);
            java.nio.ByteBuffer out = l.getOutput();
            peakOut = 0;
            while (out.hasRemaining()) peakOut = Math.max(peakOut, Math.abs(out.getShort()));
        }
        return peakOut;
    }

    private static VolumeLeveler leveler() throws Exception {
        VolumeLeveler l = new VolumeLeveler();
        l.configure(new androidx.media3.common.audio.AudioProcessor.AudioFormat(48000, 2, androidx.media3.common.C.ENCODING_PCM_16BIT));
        l.flush();
        return l;
    }

    @Test
    public void evenVolumeBringsQuietAndLoudChannelsTogether() throws Exception {
        VolumeLeveler.enabled = true;
        VolumeLeveler quiet = leveler();
        playTone(quiet, -29, 12);
        assertEquals(6, quiet.gainDb(), 0.5); // -29 brought up to the -23 target
        VolumeLeveler loud = leveler();
        playTone(loud, -10, 12);
        assertEquals(-13, loud.gainDb(), 0.5);
        VolumeLeveler whisper = leveler();
        playTone(whisper, -40, 15);
        assertEquals(10, whisper.gainDb(), 0.1); // turned up only so far
        // A pause doesn't turn the sound up.
        double before = quiet.gainDb();
        playTone(quiet, 0, 10);
        assertEquals(before, quiet.gainDb(), 0.01);
        // A quiet channel with full-scale peaks isn't turned up into clipping.
        VolumeLeveler peaks = leveler();
        playTone(peaks, -29, 6);
        int peak = playTone(peaks, -4, 0.05); // peaks at 0.89 of full scale; turned up 6 dB they would clip
        assertTrue("peak " + peak, peak <= 29300);
        // Off: back to the sound as sent.
        VolumeLeveler.enabled = false;
        try {
            playTone(loud, -10, 5);
            assertEquals(0, loud.gainDb(), 0.01);
        } finally {
            VolumeLeveler.enabled = false; // the default
        }
    }

    @Test
    public void lifetimeSurvivesTrimmingReloadAndClear() throws Exception {
        MemoryPrefs prefs = new MemoryPrefs();
        Stats stats = new Stats(prefs);
        for (int i = 0; i < 350; i++) stats.add(new Channel(false, "demo" + i, "Demo"), null, null, Stats.MINUTE);
        Channel station = new Channel(true, "station", "Radio");
        stats.add(station, null, null, 5000);
        stats.save();
        assertEquals("the 300 busiest and the 50 played last", 350, new JSONObject(prefs.getString("stats", "")).getJSONArray("ch").length());
        assertEquals(350 * Stats.MINUTE, stats.total(false));
        // Simulate the daily records aging out, so only the independent totals can recover this time.
        JSONObject saved = new JSONObject(prefs.getString("stats", ""));
        saved.remove("days");
        prefs.edit().putString("stats", saved.toString()).apply();
        Stats restored = new Stats(prefs);
        assertEquals(350 * Stats.MINUTE, restored.total(false));
        assertEquals(5000, restored.total(true));
        restored.add(station, null, null, 1000);
        restored.save();
        assertEquals(6000, new Stats(prefs).total(true));
        restored.clear();
        assertEquals(0, new Stats(prefs).total(false) + new Stats(prefs).total(true));
    }

    @Test
    public void olderStatsUseBestSurvivingTotalPerModeWithoutDoubleCounting() throws Exception {
        MemoryPrefs prefs = new MemoryPrefs();
        Stats stats = new Stats(prefs);
        stats.add(new Channel(false, "a", "A"), null, null, 3000);
        stats.add(new Channel(true, "b", "B"), null, null, 5000);
        stats.save();
        JSONObject old = new JSONObject(prefs.getString("stats", ""));
        old.remove("lifetime");
        old.put("days", new JSONObject().put(Stats.day(new java.util.Date()), new JSONArray().put(4000).put(2000)));
        prefs.edit().putString("stats", old.toString()).apply();
        Stats loaded = new Stats(prefs);
        assertEquals(4000, loaded.total(false));
        assertEquals(5000, loaded.total(true));
        loaded.add(new Channel(false, "a", "A"), null, null, 1000);
        loaded.save();
        assertEquals(5000, new Stats(prefs).total(false));
    }

    @Test
    public void dayFollowsTimezoneChangesOnTheSameThread() {
        java.util.TimeZone original = java.util.TimeZone.getDefault();
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("GMT+14"));
            assertEquals("1970-01-01", Stats.day(new java.util.Date(0)));
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("GMT-10"));
            assertEquals("1969-12-31", Stats.day(new java.util.Date(0)));
        } finally {
            java.util.TimeZone.setDefault(original);
        }
    }

    @Test
    public void liveEdgeRetriesShareTheBudgetAndExpire() {
        StallWatch watch = new StallWatch();
        watch.start(0);
        assertEquals(-1, watch.retryAfterError(0));
        assertTrue(watch.retryLiveEdge(1));
        assertTrue(watch.retryLiveEdge(2));
        watch.ready();
        assertEquals(3 * StallWatch.RETRY_STEP_MS, watch.retryAfterError(3));
        assertFalse(watch.retryLiveEdge(4));
        assertEquals(-1, watch.retryAfterError(5));
        assertTrue(watch.retryLiveEdge(1 + StallWatch.RELOAD_WINDOW_MS));
        watch.start(2 + StallWatch.RELOAD_WINDOW_MS);
        assertTrue(watch.retryLiveEdge(3 + StallWatch.RELOAD_WINDOW_MS));
    }

    @Test
    public void levelerChangesFrameSizeOnlyOnFlush() throws Exception {
        VolumeLeveler.enabled = true;
        try {
            VolumeLeveler l = leveler();
            l.configure(new androidx.media3.common.audio.AudioProcessor.AudioFormat(48000, 6,
                    androidx.media3.common.C.ENCODING_PCM_16BIT));
            java.nio.ByteBuffer input = java.nio.ByteBuffer.allocateDirect(4096);
            l.queueInput(input);
            assertEquals(4096, l.getOutput().remaining());
            assertEquals(0, input.remaining());
            l.flush();
            input.rewind();
            l.queueInput(input);
            assertEquals(4092, l.getOutput().remaining());
            assertEquals(4, input.remaining());
        } finally {
            VolumeLeveler.enabled = false;
        }
    }

    @Test
    public void disabledLevelerCopiesOnlyWholeFramesWithoutChangingSamples() throws Exception {
        VolumeLeveler.enabled = false;
        VolumeLeveler l = leveler();
        java.nio.ByteBuffer input = java.nio.ByteBuffer.allocateDirect(12);
        for (int i = 0; i < 12; i++) input.put((byte) (i * 23));
        input.flip();
        input.position(2);
        l.queueInput(input);
        assertEquals(10, input.position());
        assertEquals(12, input.limit());
        java.nio.ByteBuffer output = l.getOutput();
        assertEquals(8, output.remaining());
        for (int i = 2; i < 10; i++) assertEquals(input.get(i), output.get());
        assertEquals(0, l.gainDb(), 0);
    }

    @Test
    public void genreTotalsMatchIndividualFiltersAfterSearch() {
        Channel mix = new Channel(true, "1", "Café mix");
        mix.genreMask = RadioGenres.classify("jazz,rock,news");
        Channel other = new Channel(true, "2", "Cafe unknown");
        Channel excluded = new Channel(true, "3", "Rock");
        excluded.genreMask = RadioGenres.classify("rock");
        List<Channel> stations = java.util.Arrays.asList(mix, other, excluded);
        RadioBrowse.Query q = new RadioBrowse.Query("CA", "jazz", "cafe", "any", false, false);
        List<Channel> all = q.withGenre(null).taken(stations, null);
        assertEquals(2, all.size());
        int[] counts = RadioGenres.count(all);
        int counted = 0;
        for (int i = 0; i < counts.length; i++) {
            String genre = RadioGenres.RADIO_GENRES[i][0];
            // Only "Café mix" has genres, one station in each of its three; "Rock" isn't in the search.
            int expected = genre.equals("jazz") || genre.equals("rock") || genre.equals("news") ? 1 : 0;
            assertEquals(genre, expected, counts[i]);
            assertEquals(genre, expected, q.withGenre(genre).taken(stations, null).size());
            counted += counts[i];
        }
        assertEquals(3, counted);
    }

    @Test
    public void theGuideLooksOnlyAtChannelsWithAGuideWorksThemOutOnceAndForgetsThemWhenClosed() throws Exception {
        File dir = Fakes.tempDir();
        java.nio.file.Files.write(new File(dir, "guides.txt").toPath(),
                "Alpha.us\t\thttps://example.org/a.xml\tA\nCharlie.us\tEast\thttps://example.org/c.xml\tC\n".getBytes(StandardCharsets.UTF_8));
        Guide guide = new Guide(dir);
        try {
            List<Channel> all = new ArrayList<>();
            for (String id : new String[]{"Alpha.us", "Bravo.us", "Charlie.us", "Delta.us"}) all.add(new Channel(false, id, id));
            assertTrue("no index yet: no channel has a guide", guide.withGuides(all).isEmpty());
            CountDownLatch read = new CountDownLatch(1);
            guide.loadIndex(read::countDown, e -> { throw new AssertionError(e); });
            assertTrue(read.await(5, TimeUnit.SECONDS));
            List<Channel> with = guide.withGuides(all);
            assertEquals(Arrays.asList(all.get(0), all.get(2)), with); // in the list's order
            assertSame("worked out again for the same list and index", with, guide.withGuides(all));
            List<Channel> other = new ArrayList<>(all.subList(1, 4));
            assertEquals(Collections.singletonList(all.get(2)), guide.withGuides(other)); // a new channel list
            with = guide.withGuides(all);
            guide.forgetChannels(); // the Guide closed
            List<Channel> again = guide.withGuides(all);
            assertNotSame("the list was kept after the Guide closed", with, again);
            assertEquals(with, again);
        } finally {
            guide.shutdown();
        }
    }

    @Test
    public void trimmedGuideCanLoadAgain() throws Exception {
        Guide guide = new Guide(null);
        Guide.Ref ref = new Guide.Ref("", "file", "one");
        long now = System.currentTimeMillis();
        Guide.Program[] programs = {new Guide.Program(now, now + 60000, "Demo")};
        try {
            guide.put(ref.file, Collections.singletonMap(ref.id, programs), now, guide.aheadMs());
            assertTrue(guide.confirmed(ref, now));
            guide.clearSchedules();
            assertFalse(guide.confirmed(ref, now));
            assertTrue(guide.needsCheck(ref, now));
            guide.put(ref.file, Collections.singletonMap(ref.id, programs), now, guide.aheadMs());
            // A fresh schedule is answered from memory, without asking for the file again.
            // (The callback runs on Guide's own thread, so it is recorded here and checked on this one.)
            AtomicBoolean loadedAgain = new AtomicBoolean(false);
            assertSame(programs, guide.programs(ref, () -> loadedAgain.set(true)));
            Fakes.waitUntil(loadedAgain::get, 300);
            assertFalse("a fresh schedule was fetched again", loadedAgain.get());
        } finally {
            guide.shutdown();
        }
    }

    @Test
    public void longPlaylistReusesOriginalAndKeepsContinuityAtTail() {
        StringBuilder b = new StringBuilder("#EXTM3U\n");
        for (int i = 0; i < 2000; i++) {
            if (i == 4) b.append("#EXT-X-DISCONTINUITY\n");
            b.append("#EXTINF:6,\n").append(i).append(".ts\n");
        }
        String original = b.toString();
        java.util.TreeMap<Long, Long> counts = new java.util.TreeMap<>();
        assertSame(original, PlaylistRepair.repair(original, counts).text);
        assertEquals(301, counts.size()); // the newest 300 segments and the one before them
        assertEquals(1699L, counts.firstKey().longValue());
        String next = "#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:1999\n#EXTINF:6,\n1999.ts\n";
        assertTrue(PlaylistRepair.repair(next, counts).text.contains("#EXT-X-DISCONTINUITY-SEQUENCE:1"));
    }

    // ---- UiWrites: a text is written again only when it would look different ----

    /** A span whose look is all in its fields, like a colour: equal when they are. */
    private static final class Tint {
        final int color;

        Tint(int color) {
            this.color = color;
        }

        @Override public boolean equals(Object o) { return o instanceof Tint && ((Tint) o).color == color; }
        @Override public int hashCode() { return color; }
    }

    /** A span that says nothing about whether another one looks like it. */
    private static final class Opaque {
    }

    /** What a view adds to its text by itself (as ArrowText does for arrows). */
    private static final class Own implements UiWrites.Decoration {
    }

    @Test
    public void plainTextIsTheSameOnlyWithTheSameCharacters() {
        assertTrue(UiWrites.same("Arte", new StringBuilder("Arte")));
        assertFalse(UiWrites.same("Arte", "Arte "));
        assertFalse(UiWrites.same("Arte", "arte"));
        assertFalse(UiWrites.same("BBC One", "BBC Two"));
        assertTrue("setText(null) shows nothing", UiWrites.same("", null));
        assertTrue(UiWrites.same(null, ""));
        assertFalse(UiWrites.same(null, "x"));
    }

    @Test
    public void theViewsOwnDecorationsDontCountAsAChange() {
        FakeSpanned shown = new FakeSpanned("▲ ▼  change channel").span(new Own(), 0, 1, EXCLUSIVE).span(new Own(), 2, 3, EXCLUSIVE);
        assertTrue(UiWrites.same(shown, "▲ ▼  change channel"));
        assertFalse(UiWrites.same(shown, "▲ ▼  change station"));
    }

    @Test
    public void droppingOrAddingStylingIsAChange() {
        FakeSpanned styled = new FakeSpanned("● Good").span(new Tint(0xFF00FF00), 0, 6, EXCLUSIVE);
        assertFalse("plain text in place of styled text", UiWrites.same(styled, "● Good"));
        assertFalse("styled text in place of plain text", UiWrites.same("● Good", styled));
    }

    @Test
    public void aRebuiltTextWithLikeSpansIsTheSame() {
        FakeSpanned shown = new FakeSpanned("OK  open").span(new Tint(1), 0, 2, EXCLUSIVE).span(new Tint(2), 4, 8, EXCLUSIVE);
        // Built again: new span objects, listed in another order.
        FakeSpanned again = new FakeSpanned("OK  open").span(new Tint(2), 4, 8, EXCLUSIVE).span(new Tint(1), 0, 2, EXCLUSIVE);
        assertTrue(UiWrites.same(shown, again));
        assertFalse("another colour", UiWrites.same(shown,
                new FakeSpanned("OK  open").span(new Tint(1), 0, 2, EXCLUSIVE).span(new Tint(3), 4, 8, EXCLUSIVE)));
        assertFalse("another place", UiWrites.same(shown,
                new FakeSpanned("OK  open").span(new Tint(1), 0, 3, EXCLUSIVE).span(new Tint(2), 4, 8, EXCLUSIVE)));
        assertFalse("other flags", UiWrites.same(shown,
                new FakeSpanned("OK  open").span(new Tint(1), 0, 2, INCLUSIVE).span(new Tint(2), 4, 8, EXCLUSIVE)));
        assertFalse("a span less", UiWrites.same(shown, new FakeSpanned("OK  open").span(new Tint(1), 0, 2, EXCLUSIVE)));
        assertFalse("the same span twice is not two different ones", UiWrites.same(shown,
                new FakeSpanned("OK  open").span(new Tint(1), 0, 2, EXCLUSIVE).span(new Tint(1), 0, 2, EXCLUSIVE)));
    }

    @Test
    public void aSpanThatCantBeComparedIsAChangeUnlessItIsTheSameOne() {
        Opaque span = new Opaque();
        FakeSpanned shown = new FakeSpanned("News").span(span, 0, 4, EXCLUSIVE);
        assertTrue(UiWrites.same(shown, new FakeSpanned("News").span(span, 0, 4, EXCLUSIVE)));
        assertFalse(UiWrites.same(shown, new FakeSpanned("News").span(new Opaque(), 0, 4, EXCLUSIVE)));
    }

    // ---- Filter chips are built again only when what they show changes ----

    @Test
    public void filterChipsShowEverythingThatChangesTheirLook() {
        // Each of filterChipsShow's arguments as the chips start, and changed: one changed at a time below.
        Object[] start = {"🌍  All countries  ▾", false, "🏷  All categories  ▾", false, "🗣  All languages  ▾", false, false, false, false, false, false, false, "📶  All qualities  ▾", false};
        Object[] other = {"France  ▾", true, "🏷  News  ▾", true, "🗣  French  ▾", true, true, true, true, true, true, true, "📶  4K  ▾", true};
        String base = chipsShow(start);
        assertEquals(base, chipsShow(start.clone()));
        String[] changed = new String[start.length];
        for (int i = 0; i < start.length; i++) {
            Object[] args = start.clone();
            args[i] = other[i];
            changed[i] = chipsShow(args);
        }
        Set<String> all = new HashSet<>(Arrays.asList(changed));
        all.add(base);
        assertEquals("each change makes a different signature", changed.length + 1, all.size());
        // A label can't pass for the one beside it.
        assertNotEquals(MainActivity.filterChipsShow("a", false, "b\nfalse", false, "c", false, false, false, false, false, false, false, "d", false),
                MainActivity.filterChipsShow("a", false, "b", false, "false\nc", false, false, false, false, false, false, false, "d", false));
    }

    /** filterChipsShow with its fourteen arguments in an array. */
    private static String chipsShow(Object[] a) {
        return MainActivity.filterChipsShow((String) a[0], (boolean) a[1], (String) a[2], (boolean) a[3], (String) a[4],
                (boolean) a[5], (boolean) a[6], (boolean) a[7], (boolean) a[8], (boolean) a[9], (boolean) a[10], (boolean) a[11], (String) a[12], (boolean) a[13]);
    }
}
