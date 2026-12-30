package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import app.worldtv.Fakes.MemoryPrefs;

import org.json.JSONObject;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/** The companion website and its code: the website is off at first, its code on (owner, 2026-12-29). */
public class WebAccessTest {
    private final MemoryPrefs prefs = new MemoryPrefs();
    private long now;
    private final WebAccess code = new WebAccess(prefs, () -> now * 1_000_000);

    private static String wrong(WebAccess c) {
        return c.code.equals("000000") ? "000001" : "000000";
    }

    /** The cookie a browser sends back, from the header that set it. */
    private static String cookie(String header) {
        return header.substring(header.indexOf(' ') + 1, header.indexOf(';'));
    }

    @Test
    public void onlyBrowsersWithTheCodeAreLetInUntilItIsTurnedOff() {
        assertFalse("no code required at first", code.lets(null));
        assertTrue(code.code, code.code.matches("[0-9]{6}"));
        assertFalse(code.lets("worldtv=" + code.code));
        assertNull(code.enter(wrong(code)));
        String cookie = cookie(code.enter(code.code));
        assertTrue(code.lets("other=1; " + cookie));
        assertFalse(code.lets(cookie + "0"));
        assertTrue("remembered when WorldTV opens again", new WebAccess(prefs, () -> 0).lets(cookie));
        assertFalse("the browser's key itself is stored", prefs.getAll().toString().contains(cookie.substring("worldtv=".length())));
        WebAccess.turnCode(prefs, false);
        assertTrue("turned off", code.lets(null));
        WebAccess.turnCode(prefs, true);
        assertFalse("turned off, it forgets the browsers", code.lets(cookie));
    }

    /** Found by the review of 2026-12-29: a code guessed while none was asked for counted once it was. */
    @Test
    public void aCodeEnteredWhileNoneIsAskedForDoesntCount() {
        WebAccess.turnCode(prefs, false);
        assertNull(code.enter(code.code));
        assertFalse("a browser was stored", prefs.contains("webBrowsers"));
        prefs.edit().putString("webBrowsers", "[\"left\"]").commit();
        WebAccess.turnCode(prefs, true);
        assertFalse("a browser from before is still known", prefs.contains("webBrowsers"));
    }

    @Test
    public void afterFiveWrongCodesNoneIsTakenForAMinute() {
        WebAccess.turnCode(prefs, true);
        for (int i = 0; i < 5; i++) {
            assertFalse("after " + i, code.waiting());
            assertNull(code.enter(wrong(code)));
        }
        assertTrue(code.waiting());
        assertNull("the right one neither", code.enter(code.code));
        now = 59_999;
        assertNull(code.enter(code.code));
        now = 60_000;
        assertNotNull(code.enter(code.code));
    }

    @Test
    public void theOldestOfTwentyBrowsersMakesRoom() {
        WebAccess.turnCode(prefs, true);
        String first = cookie(code.enter(code.code)), second = cookie(code.enter(code.code));
        for (int i = 0; i < 19; i++) code.enter(code.code);
        assertFalse(code.lets(first));
        assertTrue(code.lets(second));
    }

    @Test
    public void aBackupNeitherHoldsNorChangesWhoMayUseTheWebsite() throws Exception {
        String before = BackupServer.exportBackup(new Stores(prefs));
        WebAccess.turnCode(prefs, true);
        code.enter(code.code);
        String backup = BackupServer.exportBackup(new Stores(prefs));
        assertEquals(before, backup);
        JSONObject turnsOff = new JSONObject(backup);
        turnsOff.getJSONObject("settings").put("webCode", "off").put("webSite", "on");
        new BackupRestore(prefs, new Stats(prefs)).apply(turnsOff.toString());
        assertTrue(WebAccess.codeOn(prefs));
        assertFalse(WebAccess.siteOn(prefs));
    }

    private static String ask(int port, String request, String headers, String body) throws Exception {
        try (Socket s = new Socket("127.0.0.1", port)) {
            s.setSoTimeout(3000);
            s.getOutputStream().write((request + " HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\nX-WorldTV-Page: 1\r\n" + headers
                    + "Content-Type: application/json\r\nContent-Length: " + body.length() + "\r\n\r\n" + body).getBytes(StandardCharsets.UTF_8));
            InputStream in = s.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            for (int b; (b = in.read()) != -1; ) out.write(b);
            return out.toString("UTF-8");
        }
    }

    /** Everything the website asks the TV for or tells it needs the code; only the empty page and its icon don't. */
    @Test
    public void theServerAnswersNothingWithoutTheCode() throws Exception {
        BackupServer server = new BackupServer(prefs, new BackupRestore(prefs, new Stats(prefs)), null, null);
        int port = server.start(0);
        try {
            for (String path : new String[]{"/status", "/backup.json", "/settings.json", "/unlock", "/licenses"}) {
                assertTrue("off at first: " + path, ask(port, "GET /worldtv" + path, "", "").startsWith("HTTP/1.1 404"));
            }
            assertTrue(ask(port, "POST /worldtv/unlock", "", "{\"code\":\"" + server.webAccess.code + "\"}").startsWith("HTTP/1.1 404"));
            String off = ask(port, "GET /worldtv", "", "");
            assertTrue(off, off.startsWith("HTTP/1.1 200") && off.contains("<h2>The companion website is turned off</h2>"));
            assertTrue(off, off.contains("Choose <b>Enable the companion website</b>"));
            assertFalse("the website itself", off.contains("id='app'") || off.contains("X-WorldTV-Page") || off.contains("{{"));
            WebAccess.turnSite(prefs, true);
            assertTrue("turned on, it asks for the code", ask(port, "GET /worldtv/status", "", "").startsWith("HTTP/1.1 401"));
            assertTrue(ask(port, "GET /worldtv", "", "").contains("id='unlock'"));
            for (String path : new String[]{"GET /status", "GET /backup.json", "GET /diagnostics.txt", "GET /diagnostics.json", "GET /stats.json",
                    "GET /settings.json", "GET /channels.json", "POST /restore", "POST /diagnostics/clear/sessions", "POST /diagnostics/clear/crashes", "POST /settings/set", "POST /settings/run",
                    "POST /channels/add", "POST /channels/remove", "POST /sync/find", "POST /sync/copy", "POST /sync/cancel"}) {
                String answer = ask(port, path.replace(" ", " /worldtv"), "", path.startsWith("POST") ? "{}" : "");
                assertTrue(path + ": " + answer, answer.startsWith("HTTP/1.1 401"));
            }
            server.files = path -> new java.io.FileInputStream("src/main/assets/" + path);
            String licenses = ask(port, "GET /worldtv/licenses", "", ""); // public, and nothing of this TV
            assertTrue(licenses.substring(0, 200), licenses.startsWith("HTTP/1.1 200") && licenses.contains("Content-Type: text/plain"));
            for (String part : new String[]{"PolyForm Noncommercial License 1.0.0", "Apache License", "GNU LESSER GENERAL PUBLIC LICENSE", "Copyright (c) Project Nayuki"}) assertTrue(part, licenses.contains(part));
            String wrong = ask(port, "POST /worldtv/unlock", "", "{\"code\":\"" + wrong(server.webAccess) + "\"}");
            assertTrue(wrong, wrong.startsWith("HTTP/1.1 401") && !wrong.contains("Set-Cookie"));
            String right = ask(port, "POST /worldtv/unlock", "", "{\"code\":\"" + server.webAccess.code + "\"}");
            assertTrue(right, right.startsWith("HTTP/1.1 200"));
            assertTrue(right, right.contains("; HttpOnly; SameSite=Strict\r\n"));
            String cookie = cookie(right.substring(right.indexOf("Set-Cookie:")));
            assertTrue(ask(port, "GET /worldtv/backup.json", "Cookie: " + cookie + "\r\n", "").startsWith("HTTP/1.1 200"));
            for (int i = 0; i < 5; i++) wrong = ask(port, "POST /worldtv/unlock", "", "{\"code\":\"" + wrong(server.webAccess) + "\"}");
            assertTrue(wrong, wrong.startsWith("HTTP/1.1 429"));
        } finally {
            server.stop();
        }
    }

    /** What is kept of a browser is its key's hash as every version wrote it: it stays let in over an update. */
    @Test
    public void aBrowserLetInBeforeIsStillKnown() {
        prefs.edit().putString("webBrowsers", "[\"" + "0".repeat(64) + "\",\"ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad\"]").commit(); // SHA-256's own example, "abc"
        assertTrue(code.lets("worldtv=abc"));
        assertFalse(code.lets("worldtv=abd"));
        assertFalse(code.lets("worldtv="));
    }
}
