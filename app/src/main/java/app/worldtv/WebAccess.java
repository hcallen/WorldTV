package app.worldtv;

import android.content.SharedPreferences;

import org.json.JSONArray;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;

/**
 * Who may use the companion website: nobody until it is turned on on the TV, and then only browsers the code shown on the
 * TV was entered in once, unless the code is turned off (owner, 2026-12-29: the website off at first, its code on).
 *
 * The keys don't begin with "set_": a backup or another TV's setup neither holds nor changes them, and a restore can't
 * open the website.
 */
final class WebAccess {
    static final int DIGITS = 6;
    /** Wrong codes, from all browsers together, until none is taken for a while. */
    static final int TRIES = 5;
    static final long WAIT_MS = 60_000;
    /** Browsers remembered; another one takes the place of the oldest. */
    static final int MOST_BROWSERS = 20;
    private static final String SITE = "webSite", CODE = "webCode", BROWSERS = "webBrowsers", COOKIE = "worldtv";

    private final SharedPreferences prefs;
    private final LongSupplier nanos;
    private final SecureRandom random = new SecureRandom();
    /** The same while WorldTV stays open, so it can be read on the TV and then entered. */
    final String code = String.format(Locale.ROOT, "%0" + DIGITS + "d", random.nextInt(1_000_000));
    private int wrong;
    private long wrongAt;
    /** Counts how often access was taken away: a request let in before that, whose upload was still coming, changes nothing any more. */
    private static final AtomicInteger REVOKED = new AtomicInteger();

    WebAccess(SharedPreferences prefs, LongSupplier nanos) {
        this.prefs = prefs;
        this.nanos = nanos;
    }

    static boolean siteOn(SharedPreferences prefs) {
        return prefs.getBoolean(SITE, false);
    }

    static void turnSite(SharedPreferences prefs, boolean on) {
        prefs.edit().putBoolean(SITE, on).apply();
        if (!on) REVOKED.incrementAndGet(); // after it is stored: a request that reads the count first can't miss both
    }

    /** Read before a request is let in, and again once its body has arrived: another number means it may be let in no more. */
    static int revoked() {
        return REVOKED.get();
    }

    static boolean codeOn(SharedPreferences prefs) {
        return prefs.getBoolean(CODE, true);
    }

    /** Either way the browsers are forgotten: whenever it is turned on, each has to enter the code anew. */
    static void turnCode(SharedPreferences prefs, boolean on) {
        synchronized (WebAccess.class) { // not between enter()'s look and what it stores
            prefs.edit().putBoolean(CODE, on).remove(BROWSERS).apply();
        }
        if (on) REVOKED.incrementAndGet();
    }

    /** Whether a request has what the code asks for. @param cookies its Cookie header, or null */
    boolean lets(String cookies) {
        if (!codeOn(prefs)) return true;
        if (cookies == null) return false;
        for (String cookie : cookies.split(";")) {
            String c = cookie.trim();
            if (c.startsWith(COOKIE + "=") && knows(Util.sha256Hex(c.substring(COOKIE.length() + 1)))) return true;
        }
        return false;
    }

    /** Whether there were too many wrong codes just now: even the right one isn't taken. */
    synchronized boolean waiting() {
        if (wrong < TRIES) return false;
        if (nanos.getAsLong() - wrongAt < WAIT_MS * 1_000_000) return true;
        wrong = 0;
        return false;
    }

    /** @return the header that makes the browser a known one, or null when the code is wrong or none is taken now */
    synchronized String enter(String entered) {
        if (waiting()) return null;
        if (!code.equals(entered)) {
            wrong++;
            wrongAt = nanos.getAsLong();
            return null;
        }
        wrong = 0;
        byte[] key = new byte[16];
        random.nextBytes(key);
        String browser = Util.hex(key);
        synchronized (WebAccess.class) {
            if (!codeOn(prefs)) return null;
            List<String> known = browsers();
            known.add(Util.sha256Hex(browser));
            while (known.size() > MOST_BROWSERS) known.remove(0);
            prefs.edit().putString(BROWSERS, new JSONArray(known).toString()).apply();
        }
        return "Set-Cookie: " + COOKIE + "=" + browser + "; Path=" + BackupServer.PAGE + "; Max-Age=31536000; HttpOnly; SameSite=Strict\r\n";
    }

    /** Asked with every request, every few seconds from an open page: looked for in the text as it is kept, not read anew. */
    private boolean knows(String hash) {
        return prefs.getString(BROWSERS, "").contains('"' + hash + '"');
    }

    /** Only the hash of each browser's key is kept. */
    private List<String> browsers() {
        JSONArray a = Util.array(prefs.getString(BROWSERS, "[]"));
        List<String> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) out.add(a.optString(i));
        return out;
    }
}
