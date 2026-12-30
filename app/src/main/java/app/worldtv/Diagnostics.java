package app.worldtv;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.display.DisplayManager;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Display;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An event log and crash reports for the companion website, grouped by session: one each time WorldTV is
 * opened. Only the newest are kept, on this TV, and nothing is sent anywhere.
 * Channel names are included, and each stream's id and address ({@link #stream}; owner, 2026-12-26: until then
 * addresses were never written down), but neither for own channels and stations ({@link #named}; owner, 2026-12-29). What an error says of other addresses is still taken out ({@link #redact}).
 */
final class Diagnostics {
    /** How many sessions, and how many crash reports, are kept unless Settings says another number (owner, 2026-12-29). */
    static final int KEEP = 5;
    /** Off: nothing is written down, and what was is deleted (owner, 2026-12-29). */
    static final String[] KEEP_CHOICES = {"0", "5", "10", "20", "30"}, KEEP_LABELS = {"Off", "5", "10", "20", "30"};
    private static volatile int keepSessions = KEEP, keepCrashes = KEEP;
    /** A session that gets longer loses its oldest half. */
    static final int MAX_SESSION_BYTES = 64 * 1024;
    /** All sessions together, and all crash reports: past it the oldest go, however many Settings keeps (owner, 2026-12-29). */
    static final int MAX_BYTES = 1024 * 1024;
    /** An event longer than this is cut: one alone could fill its session. */
    static final int MAX_LINE_CHARS = 4_000;
    /** Back on screen sooner than this, it's still the same session. */
    private static final long SAME_SESSION_MS = 10 * 60_000;
    private static final int MAX_REPORT_CHARS = 64 * 1024;
    private static final int MAX_READ_BYTES = 512 * 1024;
    private static final int RECENT = 60;

    private static volatile File dir;
    /** Held while the files are written or deleted; the class itself only while the events in memory change. */
    private static final Object FILES = new Object();
    private static Context app;
    private static ExecutorService writer;
    private static volatile File session; // this one's events
    private static long lastStamp; // the newest session's or crash report's name
    private static long offScreenSince;
    private static final ArrayDeque<String> recent = new ArrayDeque<>();
    /** Goes up when the events so far are to be deleted: one still waiting to be written is of an older number, and dropped. */
    private static int sessionsCleared;
    /** The fewest that were to be kept since the files last went by it: Off and on again at once deletes them all the same. */
    private static int owedSessions = Integer.MAX_VALUE, owedCrashes = Integer.MAX_VALUE;
    /** How many files there are, counted when one comes or goes: Settings asks on the screen's thread. */
    private static volatile int sessionCount, crashCount;
    private static volatile Runnable counted;

    private Diagnostics() {}

    /** Once, as early as possible. A crash is saved, then handled by Android as usual. */
    static synchronized void install(Context context) {
        // First: a new session makes room for itself by these. And whenever the screen is made: a restore changes them.
        keep(context.getSharedPreferences("worldtv", Context.MODE_PRIVATE));
        if (app != null) return;
        app = context.getApplicationContext();
        if (dir == null) open(new File(app.getFilesDir(), "diagnostics")); // the device tests have theirs
        writer.execute(Diagnostics::hideOwn); // first: it learns the names from all that is there
        writer.execute(Diagnostics::prune); // had WorldTV ended before it was done
        Thread.UncaughtExceptionHandler before = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                saveCrash(t.getName(), e);
            } catch (Throwable ignored) {
            }
            if (before != null) before.uncaughtException(t, e);
        });
        log("Started");
    }

    /** Keeps as many as Settings says from now on; with fewer than before, the oldest go at once. */
    static synchronized void keep(SharedPreferences prefs) {
        int sessions = kept(prefs, "set_keepSessions"), crashes = kept(prefs, "set_keepCrashes");
        boolean fewer = sessions < keepSessions || crashes < keepCrashes;
        // Only when it goes down, and the files are gone through for it: what is owed must not wait for later logs.
        if (sessions < keepSessions) owedSessions = Math.min(owedSessions, sessions);
        if (crashes < keepCrashes) owedCrashes = Math.min(owedCrashes, crashes);
        keepSessions = sessions;
        keepCrashes = crashes;
        if (sessions == 0) forgetEvents();
        if (fewer && writer != null) writer.execute(Diagnostics::prune);
    }

    /** The events not written yet, and those a crash report would tell of, are deleted too. */
    private static synchronized void forgetEvents() {
        sessionsCleared++;
        recent.clear();
    }

    private static void prune() {
        synchronized (FILES) {
            hideOwn(); // before one goes: it can hold the only line that tells whose name another has
            int sessions, crashes;
            synchronized (Diagnostics.class) {
                sessions = Math.min(owedSessions, keepSessions);
                crashes = Math.min(owedCrashes, keepCrashes);
                owedSessions = owedCrashes = Integer.MAX_VALUE;
            }
            leave("session-", sessions, MAX_BYTES, session);
            leave("crash-", crashes, MAX_BYTES, null);
            recount();
        }
    }

    /** Who is told, on any thread, when there are more or fewer logs than before; null for no one. */
    static void onCount(Runnable changed) {
        counted = changed;
    }

    /** No longer told, unless another took its place. */
    static synchronized void offCount(Runnable changed) {
        if (counted == changed) counted = null;
    }

    /** With FILES held, after files came or went. */
    private static void recount() {
        int sessions = files("session-").length, crashes = files("crash-").length;
        if (sessions == sessionCount && crashes == crashCount) return;
        sessionCount = sessions;
        crashCount = crashes;
        Runnable tell = counted;
        if (tell != null) tell.run();
    }

    private static int kept(SharedPreferences prefs, String key) {
        String n = prefs.getString(key, null);
        return Arrays.asList(KEEP_CHOICES).contains(n) ? Integer.parseInt(n) : KEEP; // a damaged backup can hold anything
    }

    /**
     * Deletes the oldest files beyond so many, or so many bytes together.
     *
     * @param newest counts as the newest whatever its name says, or null: a TV's clock can be behind the older files'
     */
    private static void leave(String prefix, int most, long bytes, File newest) {
        File[] all = files(prefix);
        Arrays.sort(all, (a, b) -> Boolean.compare(b.equals(newest), a.equals(newest))); // the others stay as they are
        for (int i = 0; i < all.length; i++) {
            bytes -= all[i].length();
            if (i >= most || bytes < 0) //noinspection ResultOfMethodCallIgnored
                all[i].delete();
        }
    }

    /** Where the files go; the folder is made when there is something to write. */
    static synchronized void open(File folder) {
        dir = folder;
        newSession();
        if (writer == null) {
            writer = Executors.newSingleThreadExecutor(r -> Util.thread(r, "wtv-log", Thread.MIN_PRIORITY, true));
        }
        writer.execute(() -> {
            synchronized (FILES) {
                recount();
            }
        });
    }

    private static synchronized void newSession() {
        session = new File(dir, "session-" + stamp() + ".txt");
        ours.add(session);
        recent.clear();
    }

    /**
     * Names a session or crash report: the time, or just after the last one if that's not later.
     * Two in one millisecond would share a file, and the order the website shows them in comes from these.
     */
    private static synchronized long stamp() {
        return lastStamp = Math.max(System.currentTimeMillis(), lastStamp + 1);
    }

    static synchronized void onScreen() {
        if (dir != null && offScreenSince > 0 && System.currentTimeMillis() - offScreenSince > SAME_SESSION_MS) newSession();
        offScreenSince = 0;
        log("On screen");
    }

    static synchronized void offScreen() {
        offScreenSince = System.currentTimeMillis();
        log("Off screen");
    }

    static void log(String event) {
        log(event, null);
    }

    /**
     * What a line about a stream says of it (owner, 2026-12-26: "include the stream id and stream url"): the
     * channel's name, the stream's id as iptv-org writes it (the channel's id, with "@" and its feed when it has
     * one) and its address, each with what it is in front, and the status its server refused it with (owner, 2026-12-28:
     * "tag the stream id's and urls like "Stream ID: xxx", "URL: XXXX" and also include the status code when
     * applicable"). For an own one, that its address is hidden.
     *
     * @param status the HTTP status, or 0 when its server refused nothing
     */
    static String stream(Channel c, int index, int status) {
        if (index < 0 || index >= c.sources.size()) return named(c);
        Channel.Source s = c.sources.get(index);
        if (isOwn(c)) return named(c) + HIDDEN + (status > 0 ? Channel.KINDS_TIGHT + "Status code: " + status : "");
        return named(c) + Channel.KINDS_TIGHT + "Stream ID: " + c.id + (s.feed == null || s.feed.isEmpty() ? "" : "@" + s.feed)
                + Channel.KINDS_TIGHT + "Stream URL: " + s.url + (status > 0 ? Channel.KINDS_TIGHT + "Status code: " + status : "");
    }

    private static final String HIDDEN = Channel.KINDS_TIGHT + "Address hidden";

    /**
     * What a line says it is about, with what that is in front (owner, 2026-12-28: "add a tag for the channel name").
     * An own channel or station has a code instead of its name, to tell one from another (owner, 2026-12-29).
     */
    static String named(Channel c) {
        if (isOwn(c)) return own(c.radio, (Customs.isOwn(c.id) || c.sources.isEmpty() ? c.id : Customs.streamId(c.sources.get(0).url)).replace(Customs.PREFIX, ""));
        return (c.radio ? "Station: " : "Channel: ") + c.name;
    }

    /** One a backup brought with an id of its own making, and deleted since, is played from Recent or a group with that id. */
    private static boolean isOwn(Channel c) {
        return Customs.isOwn(c.id) || !LISTED.matcher(c.id).matches();
    }

    /** @param hash of its link: its first four characters are the code */
    private static String own(boolean radio, String hash) {
        return (radio ? "Own station" : "Own channel") + Channel.KINDS_TIGHT + "Code: " + hash.substring(0, Math.min(4, hash.length()));
    }

    /** What a line says of an own channel's stream as it was written until 2026.12.14: its name, its id and its address. */
    private static final Pattern OWN = Pattern.compile("(?:(Channel|Station): )?(.*?) · (?:Stream ID: )?" + Customs.PREFIX + "([0-9a-f]+).*?( · Status code: \\d+)?", Pattern.DOTALL);

    /** There once {@link #hideOwn} went through all the files. */
    private static final String CLEANED = "cleaned";

    /** The files this version began itself, in which own channels were never named. */
    private static final Set<File> ours = java.util.Collections.synchronizedSet(new HashSet<>());

    /** What was saved before own channels were hidden, hidden too: once, as nothing writes them any more. */
    private static void hideOwn() {
        synchronized (FILES) {
            File done = new File(dir, CLEANED);
            if (dir == null || !dir.isDirectory() || done.exists()) return;
            List<File> all = new ArrayList<>(Arrays.asList(files("session-")));
            all.addAll(Arrays.asList(files("crash-")));
            Map<String, String> own = new HashMap<>(); // names and addresses: some lines have the name alone
            if (app != null) {
                for (Channel c : Channel.listFromJson(Stores.open(app).custom.getString(Stores.CUSTOM, "[]"))) {
                    // Whatever its id: one from a backup may only get an own channel's (Customs.fixStored) after this.
                    if (!Customs.isOwn(c.id) && c.sources.isEmpty()) continue;
                    String id = Customs.isOwn(c.id) ? c.id : Customs.streamId(c.sources.get(0).url);
                    String code = own(c.radio, id.substring(Customs.PREFIX.length()));
                    own.put(oneLine(c.name), code);
                    for (Channel.Source s : c.sources) own.put(s.url, code);
                }
                // One no longer among them is still in Recent, a group or the stats when it was there.
                for (String store : new String[]{"worldtv", "worldtv_state", "worldtv_stats"}) {
                    for (Object held : app.getSharedPreferences(store, Context.MODE_PRIVATE).getAll().values()) {
                        if (held instanceof String && ((String) held).contains("\"id")) ownIn((String) held, own);
                    }
                }
            }
            boolean whole = true; // one that can't be read or written holds none of the others back
            Map<File, String[]> texts = new LinkedHashMap<>();
            for (File f : all) {
                try (FileInputStream in = new FileInputStream(f)) {
                    String[] lines = read(in).split("\n", -1);
                    texts.put(f, lines);
                    for (String line : lines) {
                        Matcher m = ownIn(about(line));
                        if (m != null) own.put(m.group(2), own("Station".equals(m.group(1)), m.group(3)));
                        else unlisted(about(line), own);
                    }
                } catch (IOException e) {
                    whole = false;
                }
            }
            for (Map.Entry<File, String[]> t : texts.entrySet()) {
                boolean changed = false;
                String[] lines = t.getValue();
                for (int i = 0; i < lines.length; i++) {
                    String line = LEFT_OVER.matcher(lines[i]).replaceAll("(address)");
                    String about = about(line), now = about == null ? null : hidden(about, own);
                    if (now != null) line = line.substring(0, line.length() - about.length() - 1) + now + "]";
                    if (line.equals(lines[i])) continue;
                    lines[i] = line;
                    changed = true;
                }
                try {
                    if (changed) replace(t.getKey(), String.join("\n", lines));
                } catch (IOException e) {
                    whole = false;
                }
            }
            try {
                if (whole) write(done, "", false);
            } catch (IOException ignored) { // the next start tries again
            }
        }
    }

    /** What a line is about: what it has in brackets at its end, after two spaces, which no event or name has. Null without. */
    private static String about(String line) {
        int at = line.endsWith("]") ? line.lastIndexOf("  [") : -1;
        return at < 0 ? null : line.substring(at + 3, line.length() - 1);
    }

    /** What a line says of a stream: name, id and address, as {@link #stream} writes them and as versions before did. */
    private static final Pattern STREAM = Pattern.compile("(?:(Channel|Station): )?(.*) · (?:Stream ID: )?((?:(?! · ).)+) · (?:Stream URL: )?(\\w+://\\S*)(?: · Status code: \\d+)?", Pattern.DOTALL);
    /** The ids of what the lists hold: iptv-org's, Free-TV's and Famelack's (and "u:" for one without), and the radio directory's. */
    private static final Pattern LISTED = Pattern.compile("\\S+\\.[A-Za-z]{2,3}(?:@\\S*)?|(?:freetv|famelack|u):.*|[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");

    /** An own channel a backup brought with an id of its own making, and deleted since: known by that id alone. */
    private static void unlisted(String about, Map<String, String> own) {
        Matcher m = about == null || !about.contains("://") ? null : STREAM.matcher(about);
        if (m == null || !m.matches() || LISTED.matcher(m.group(3)).matches()) return;
        String code = own("Station".equals(m.group(1)), Customs.streamId(m.group(4)).substring(Customs.PREFIX.length()));
        own.putIfAbsent(m.group(2), code); // one still known is known better
        own.putIfAbsent(m.group(4), code);
    }

    /** Adds the own channels, by name and address, a stored list or object holds. */
    private static void ownIn(String stored, Map<String, String> own) {
        try {
            ownIn(new org.json.JSONTokener(stored).nextValue(), own);
        } catch (JSONException ignored) { // not one
        }
    }

    private static void ownIn(Object at, Map<String, String> own) {
        if (at instanceof JSONArray) {
            for (int i = 0; i < ((JSONArray) at).length(); i++) ownIn(((JSONArray) at).opt(i), own);
        } else if (at instanceof JSONObject) {
            JSONObject o = (JSONObject) at;
            if (o.has("id") && o.has("name")) {
                try {
                    Channel c = Channel.fromJson(o);
                    if (!isOwn(c)) return;
                    own.put(oneLine(c.name), named(c));
                    for (Channel.Source s : c.sources) own.put(s.url, named(c));
                } catch (JSONException ignored) {
                }
                return;
            }
            for (java.util.Iterator<String> keys = o.keys(); keys.hasNext(); ) {
                Object held = o.opt(keys.next());
                // The stats hold each channel as a text of its own.
                if (held instanceof String && ((String) held).startsWith("{")) ownIn((String) held, own);
                else ownIn(held, own);
            }
        }
    }

    private static Matcher ownIn(String about) {
        if (about == null || !about.contains(Customs.PREFIX)) return null; // nearly every line
        Matcher m = OWN.matcher(about);
        return m.matches() ? m : null;
    }

    /** What to write instead when it is about an own channel, or null. */
    private static String hidden(String about, Map<String, String> own) {
        Matcher m = ownIn(about);
        if (m != null) return own("Station".equals(m.group(1)), m.group(3)) + HIDDEN + (m.group(4) == null ? "" : m.group(4));
        String kind = about.startsWith("Channel: ") || about.startsWith("Station: ") ? about.substring(0, 9) : "";
        String name = own.get(about.substring(kind.length()));
        if (name != null) return name;
        for (String part : about.split(Channel.KINDS_TIGHT)) { // one a backup brought with an id of another kind
            String code = own.get(part.startsWith("Stream URL: ") ? part.substring(12) : part);
            if (code != null && part.contains("://")) return code + HIDDEN;
        }
        return null;
    }

    /** The files that can be shown, newest first: while an older version's still name own channels, only this one's. */
    private static List<File> shown(String prefix) {
        List<File> out = new ArrayList<>(Arrays.asList(files(prefix)));
        if (!new File(dir, CLEANED).exists()) out.retainAll(new HashSet<>(ours));
        return out;
    }

    /** Whole or not at all; the file keeps its time, which is when its session ended. */
    private static void replace(File f, String text) throws IOException {
        long time = f.lastModified();
        File part = new File(f.getPath() + ".part");
        write(part, text, false);
        if (!part.setLastModified(time) || !part.renameTo(f)) throw new IOException("Couldn't replace " + f.getName());
    }

    /** @param channel the channel it happened on ({@link #named}) (or its stream, see {@link #stream}), or null: written as it is */
    static void log(String event, String channel) {
        String start = time(System.currentTimeMillis()) + "\t";
        String about = channel == null || channel.isEmpty() ? "" : "  [" + cut(oneLine(channel), MAX_LINE_CHARS / 2) + "]";
        // Cut before the addresses are taken out, as that takes long on a very long text, and once more to what the line has left.
        String line = start + cut(oneLine(redact(cut(event, MAX_LINE_CHARS))), MAX_LINE_CHARS - start.length() - about.length()) + about;
        synchronized (Diagnostics.class) {
            if (dir == null || keepSessions == 0) return;
            if (recent.size() >= RECENT) recent.removeFirst();
            recent.addLast(line);
            File file = session;
            int cleared = sessionsCleared;
            writer.execute(() -> append(file, line + "\n", cleared));
        }
    }

    /** A long text's start, up to a whole word: half an address would no longer look like one to {@link #redact}. */
    private static String cut(String s, int most) {
        if (s.length() <= most) return s;
        int end = most - 1; // and the "…"
        while (end > most - 300 && !Character.isWhitespace(s.charAt(end - 1))) end--;
        if (Character.isHighSurrogate(s.charAt(end - 1))) end--; // half a letter
        return s.substring(0, end) + "…";
    }

    /**
     * A player error in plain words, for the line logged beside the player's own name for it (owner, 2026-12-26:
     * "Error ERROR_CODE_PARSING_MANIFEST_MALFORMED, ParserException" was all a stream whose server sent an error page
     * left behind). By the player's error code (androidx.media3.common.PlaybackException) and, for a refusal by the
     * server, its HTTP status (0 when there was none).
     */
    static String inPlainWords(int errorCode, int httpStatus) {
        switch (errorCode) {
            case 1002: return "Playback fell too far behind the live stream";
            case 1003: return "The player waited too long for the stream or for this TV";
            case 2001: return "The stream's server couldn't be reached: no connection, or the server is down";
            case 2002: return "The stream's server didn't answer in time";
            case 2003: return "The stream's server sent something that isn't a stream";
            case 2004:
                if (httpStatus == 401 || httpStatus == 403) return "The stream's server refuses to send it (HTTP " + httpStatus + "): often limited to a region, or it wants a sign-in";
                if (httpStatus == 404 || httpStatus == 410) return "The stream is no longer at its address (HTTP " + httpStatus + ")";
                if (httpStatus == 429) return "The stream's server is turning requests away for now (HTTP 429)";
                if (httpStatus >= 500) return "The stream's server has a fault of its own (HTTP " + httpStatus + ")";
                return "The stream's server answered with an error" + (httpStatus > 0 ? " (HTTP " + httpStatus + ")" : "");
            case 2007: return "The stream's address is plain HTTP, which this TV doesn't allow";
            case 3001: return "The stream's data is damaged or cut short";
            case 3002: return "The stream's server sent something that isn't a playlist, often an error page: the stream is probably off at its source";
            case 3003: return "The stream is in a format WorldTV doesn't play";
            case 3004: return "The stream's playlist asks for something WorldTV doesn't support";
            case 4001: return "This TV couldn't start a decoder for the stream's picture or sound";
            case 4003: return "This TV's decoder failed on the stream's picture or sound";
            case 4004: return "The stream's picture or sound is more than this TV's decoder can handle";
            case 4005: return "This TV has no decoder for the stream's picture or sound";
            case 4006: return "Another app took the decoder this stream was using";
            default:
                if (errorCode >= 2000 && errorCode < 3000) return "The stream stopped arriving: a network or server problem";
                if (errorCode >= 3000 && errorCode < 4000) return "The stream's data couldn't be read";
                if (errorCode >= 4000 && errorCode < 5000) return "This TV couldn't decode the stream's picture or sound";
                if (errorCode >= 5000 && errorCode < 6000) return "This TV's sound output failed";
                if (errorCode >= 6000 && errorCode < 7000) return "The stream is copy-protected and can't be played here";
                return "The player stopped without saying more";
        }
    }

    private static String oneLine(String s) {
        return s.replaceAll("\\s+", " ").trim();
    }

    private static String time(long ms) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date(ms));
    }

    /** On the log's own thread: the screen's thread never waits for the files while it logs. */
    private static void append(File file, String line, int cleared) {
        File folder = file.getParentFile();
        synchronized (FILES) {
            synchronized (Diagnostics.class) {
                if (keepSessions == 0 || cleared != sessionsCleared) return; // turned off or deleted since it was logged
            }
            if (!folder.isDirectory() && !folder.mkdirs()) return;
            boolean first = !file.exists();
            byte[] added = line.getBytes(StandardCharsets.UTF_8);
            try {
                if (first) {
                    line = VERSION + version() + "\n" + line;
                    leave("session-", keepSessions - 1, MAX_BYTES - MAX_SESSION_BYTES, null); // room for this one
                } else if (file.length() + added.length > MAX_SESSION_BYTES) {
                    String all = read(file);
                    int half = all.indexOf('\n', all.length() / 2) + 1;
                    write(file, VERSION + version() + "\n" + time(System.currentTimeMillis()) + "\t(older events removed)\n"
                            + all.substring(half), false);
                }
                write(file, line, true);
            } catch (IOException ignored) {
            }
            if (first) recount();
        }
    }

    private static final String VERSION = "WorldTV\t";

    private static void write(File file, String text, boolean add) throws IOException {
        try (FileOutputStream out = new FileOutputStream(file, add)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    /** What isn't part of a link when it ends in it: the brackets, quotes and full stops of the text it is in. */
    private static final String AROUND = ")\\]}'\"<>,.;:";
    /** A link, up to what can't be in one; brackets and quotes inside belong to it, with what follows them. */
    private static final Pattern ADDRESS = Pattern.compile("(?i)\\b[a-z][a-z0-9+.-]*://(?:\\S*[^\\s" + AROUND + "])?");
    /** What versions up to 2026.12.14 left of a link after a bracket or quote in it. */
    private static final Pattern LEFT_OVER = Pattern.compile("\\(address\\)[)\\]'\"<>]+\\S*[^\\s" + AROUND + "]");
    private static final Pattern HOST = Pattern.compile("(?i)\\b(host(?:name)?[ =:]+\"?|connect(?:ion)? to /?)[^\\s\",]+");
    private static final Pattern IP = Pattern.compile("\\b\\d{1,3}(?:\\.\\d{1,3}){3}(?::\\d+)?\\b");
    private static final String IPV6_PART = "[0-9a-f]{1,4}", IPV6_END = "(?:\\d{1,3}(?:\\.\\d{1,3}){3}|" + IPV6_PART + ")";
    /**
     * An IPv6 address, with its network interface (%wlan0) and port if it has them: eight parts, or fewer around a
     * "::" and a digit among them. A time (12:34:56) or a device's hardware address (six parts) has neither.
     */
    private static final Pattern IPV6 = Pattern.compile("(?i)(?<![\\w:])(?=[0-9a-f:]*\\d)"
            + "(?:(?:" + IPV6_PART + ":){7}" + IPV6_PART + "|(?:" + IPV6_PART + ":){6}\\d{1,3}(?:\\.\\d{1,3}){3}"
            + "|(?:" + IPV6_PART + "(?::" + IPV6_PART + ")*)?::(?:(?:" + IPV6_PART + ":)*" + IPV6_END + ")?)"
            + "(?:%[\\w.-]+)?(?::\\d{1,5})?(?![\\w]|:[0-9a-f])");
    /** The names in a server's certificate, which Android logs when they don't match the server's: the rest of the line. */
    private static final Pattern CERTIFICATE = Pattern.compile("\\b(DN|subjectAltNames):[^\\r\\n]*");

    /** Takes out web addresses, server names and IP addresses: they can hold private keys or tell what was watched. */
    static String redact(String s) {
        if (s == null) return "";
        s = ADDRESS.matcher(s).replaceAll("(address)");
        s = HOST.matcher(s).replaceAll("$1(server)");
        s = CERTIFICATE.matcher(s).replaceAll("$1: (server)");
        s = IPV6.matcher(s).replaceAll("(ip)"); // before IP: it may end in an IPv4 address
        return IP.matcher(s).replaceAll("(ip)");
    }

    // ------------------------------------------------------------------ crashes

    static void saveCrash(String thread, Throwable e) throws IOException {
        String cause = causeOf(e);
        synchronized (FILES) {
            prune(); // what was still to go, before there is one more
            saveCrash(thread, cause);
            recount();
        }
    }

    private static String causeOf(Throwable e) {
        StringWriter trace = new StringWriter();
        e.printStackTrace(new PrintWriter(trace, true));
        String cause = redact(trace.toString());
        return cause.length() > MAX_REPORT_CHARS ? cause.substring(0, MAX_REPORT_CHARS) + "\n…" : cause;
    }

    private static void saveCrash(String thread, String cause) throws IOException {
        File folder;
        String before;
        long now;
        synchronized (Diagnostics.class) {
            folder = dir;
            now = stamp(); // after this session's start, so it belongs to it
            before = String.join("\n", recent).replace('\t', ' ');
        }
        if (before.length() > MAX_REPORT_CHARS) before = "…" + before.substring(before.length() - MAX_REPORT_CHARS);
        if (folder == null || keepCrashes == 0 || (!folder.isDirectory() && !folder.mkdirs())) return;
        String text = "Time: " + time(now) + "\n" + "WorldTV: " + version() + "\n" + "Device: " + device() + "\n"
                + "Thread: " + thread + "\n\n" + cause.trim() + "\n\nBefore the crash:\n" + before + "\n";
        File report = new File(folder, "crash-" + now + ".txt");
        ours.add(report);
        write(report, text, false);
        leave("crash-", keepCrashes, MAX_BYTES, report);
    }

    /** How many session logs, or crash reports, are there: no more than are kept, though the oldest are still to be deleted. */
    static int count(boolean sessions) {
        return sessions ? Math.min(sessionCount, keepSessions) : Math.min(crashCount, keepCrashes);
    }

    static File[] crashes() {
        return files("crash-");
    }

    /** Newest first. */
    private static File[] files(String prefix) {
        File folder = dir;
        File[] f = folder == null ? null : folder.listFiles((d, n) -> n.startsWith(prefix) && n.endsWith(".txt"));
        if (f == null) return new File[0];
        Arrays.sort(f, (a, b) -> Long.compare(timeOf(b), timeOf(a)));
        return f;
    }

    /** From the file's name. */
    private static long timeOf(File f) {
        String n = f.getName();
        try {
            return Long.parseLong(n.substring(n.indexOf('-') + 1, n.length() - ".txt".length()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** {@link #clear}, on the log's own thread, which goes on when the screen is closed. @param done told there whether all are gone */
    static void clearLater(boolean sessions, java.util.function.Consumer<Boolean> done) {
        writer.execute(() -> done.accept(clear(sessions)));
    }

    /** Deletes every session's events, or the crash reports. @return whether all of them are gone */
    static boolean clear(boolean sessions) {
        if (sessions) forgetEvents();
        boolean gone = true;
        synchronized (FILES) {
            for (File f : files(sessions ? "session-" : "crash-")) gone &= f.delete();
            recount();
        }
        return gone;
    }

    // ------------------------------------------------------------------ reports

    private static String version() {
        return BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")";
    }

    private static String device() {
        return model() + ", " + android() + " (API " + Build.VERSION.SDK_INT + ")";
    }

    /** The TV's Android version, as people know it: "Android 12". */
    static String android() {
        return "Android " + Build.VERSION.RELEASE;
    }

    /** The TV's maker and model, the maker once ("Google Chromecast", not "Google Google Chromecast"). */
    static String model() {
        return modelName(Build.MANUFACTURER, Build.MODEL);
    }

    static String modelName(String maker, String model) {
        if (maker == null || maker.isEmpty()) return model;
        return model.toLowerCase(java.util.Locale.ROOT).startsWith(maker.toLowerCase(java.util.Locale.ROOT)) ? model : maker + " " + model;
    }

    static String mb(long bytes) {
        return bytes / (1024 * 1024) + " MB";
    }

    /** One time WorldTV was open, with what happened in it. */
    private static final class Session {
        long start, end;
        String version = "", events = "";
        int crashes;
        final List<String> exits = new ArrayList<>();
    }

    /** Newest first. */
    private static List<Session> sessions() {
        List<Session> out = new ArrayList<>();
        for (File f : shown("session-")) {
            Session s = new Session();
            s.start = timeOf(f);
            s.end = Math.max(s.start, f.lastModified());
            StringBuilder b = new StringBuilder();
            for (String line : read(f).split("\n")) {
                if (line.startsWith(VERSION)) {
                    s.version = line.substring(VERSION.length());
                    continue;
                }
                String[] parts = line.split("\t");
                if (parts.length < 2) continue;
                b.append(parts[0]).append("  ").append(parts[1]).append('\n');
            }
            s.events = b.toString();
            out.add(s);
        }
        Session before = new Session(); // the oldest one kept: not told
        for (File f : shown("crash-")) at(out, timeOf(f), before).crashes++;
        for (Map.Entry<Long, String> e : exits().entrySet()) at(out, e.getKey(), before).exits.add(e.getValue());
        return out;
    }

    private static Session at(List<Session> all, long time, Session otherwise) {
        for (Session s : all) if (s.start <= time) return s;
        return otherwise;
    }

    /** What the website shows: the sessions and the crash reports apart (owner, 2026-12-29), each session with how many it had. */
    static JSONObject summary() throws JSONException {
        prune(); // a number just chosen counts at once
        JSONArray list = new JSONArray(), crashes = new JSONArray();
        for (File f : shown("crash-")) {
            String text = read(f);
            int at = text.indexOf("\n\n");
            String headline = at < 0 ? "" : text.substring(at + 2);
            int end = headline.indexOf('\n');
            if (end >= 0) headline = headline.substring(0, end);
            crashes.put(new JSONObject().put("time", timeOf(f)).put("headline", headline).put("text", text));
        }
        for (Session s : sessions()) {
            list.put(new JSONObject().put("start", s.start).put("end", s.end).put("version", s.version)
                    .put("events", s.events).put("crashes", s.crashes).put("exits", new JSONArray(s.exits)));
        }
        return new JSONObject().put("system", system()).put("sessions", list).put("crashes", crashes)
                .put("sessionsOff", keepSessions == 0).put("crashesOff", keepCrashes == 0);
    }

    /** Everything in one text file. */
    static String report() {
        prune(); // a number just chosen counts at once
        StringBuilder b = new StringBuilder("WorldTV diagnostics\nMade: ").append(time(System.currentTimeMillis())).append("\n\n");
        section(b, "This TV", system());
        for (Session s : sessions()) {
            StringBuilder t = new StringBuilder(s.events);
            for (String e : s.exits) t.append("\nEnded: ").append(e).append('\n');
            if (s.crashes > 0) t.append("\nCrashes: ").append(s.crashes).append('\n');
            section(b, "Session " + time(s.start) + " to " + time(s.end) + ", WorldTV " + s.version, t.toString());
        }
        for (File f : shown("crash-")) section(b, "Crash report " + time(timeOf(f)), read(f));
        section(b, "Android's log of WorldTV", systemLog());
        return b.toString();
    }

    private static void section(StringBuilder b, String title, String text) {
        b.append("==== ").append(title).append(" ====\n").append(text.trim()).append("\n\n");
    }

    private static String system() {
        StringBuilder b = new StringBuilder("WorldTV: ").append(version()).append('\n');
        Context c = app;
        if (c == null) return b.toString();
        b.append("Device: ").append(device()).append('\n');
        b.append("Build: ").append(Build.DISPLAY).append(", security patch ").append(Build.VERSION.SECURITY_PATCH).append('\n');
        b.append("Chip: ").append(Build.VERSION.SDK_INT >= 31 ? Build.SOC_MANUFACTURER + " " + Build.SOC_MODEL : Build.HARDWARE)
                .append(", ").append(Runtime.getRuntime().availableProcessors()).append(" cores, ")
                .append(String.join(" / ", Build.SUPPORTED_ABIS)).append('\n');
        DisplayMetrics m = c.getResources().getDisplayMetrics();
        b.append("Screen: ").append(m.widthPixels).append("×").append(m.heightPixels).append(", density ").append(m.densityDpi)
                .append(output(c)).append('\n');
        b.append("Video decoders: ").append(decoders()).append('\n');
        b.append("Network: ").append(network()).append('\n');
        Runtime r = Runtime.getRuntime();
        b.append("App memory: ").append(mb(r.totalMemory() - r.freeMemory())).append(" of ").append(mb(r.maxMemory())).append('\n');
        ActivityManager.MemoryInfo info = Util.memory(c);
        b.append("TV memory: ").append(mb(info.availMem)).append(" free of ").append(mb(info.totalMem))
                .append(info.lowMemory ? " (low)" : "").append('\n');
        b.append("Free storage: ").append(mb(freeStorage(c))).append('\n');
        long listed = TvRepository.updatedAt(c.getFilesDir());
        b.append("Channel list: ").append(listed > 0 ? "updated " + time(listed) : "not downloaded").append('\n');
        SharedPreferences prefs = c.getSharedPreferences("worldtv", Context.MODE_PRIVATE);
        b.append("Settings:");
        for (String key : new String[]{"lang", "stallSecs", "skipBrokenZap", "captions", "refreshHours", "startMode", "startPreview"}) {
            b.append(' ').append(key).append('=').append(prefs.getString("set_" + key, "default"));
        }
        return b.append('\n').toString();
    }

    /** The picture sent to the TV, which can be larger than what apps draw on. */
    private static String output(Context c) {
        int[] mode = outputMode(c);
        return mode == null ? "" : ", output " + mode[0] + "×" + mode[1] + " at " + mode[2] + " Hz";
    }

    /** That picture's {width, height, pictures a second}; null when the TV doesn't tell. */
    static int[] outputMode(Context c) {
        DisplayManager dm = (DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE);
        Display d = dm == null ? null : dm.getDisplay(Display.DEFAULT_DISPLAY);
        if (d == null) return null;
        Display.Mode mode = d.getMode();
        return new int[]{mode.getPhysicalWidth(), mode.getPhysicalHeight(), Math.round(mode.getRefreshRate())};
    }

    private static volatile String decoders; // asking takes a while, and the answer never changes
    /** Asked under a lock of its own: under the one every logged line needs, the screen's thread waited for it. */
    private static final Object DECODERS = new Object();

    /** Android's own decoders, which run on the processor instead of the TV's chip. */
    static boolean softwareDecoder(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.startsWith("omx.google.") || n.startsWith("c2.android.");
    }

    /** The video formats this TV decodes, up to which size and whether the chip does it. */
    private static String decoders() {
        if (decoders != null) return decoders;
        synchronized (DECODERS) {
            return decoders != null ? decoders : (decoders = askedDecoders());
        }
    }

    private static String askedDecoders() {
        Map<String, String> found = new LinkedHashMap<>();
        String[][] formats = {{"video/avc", "H.264"}, {"video/hevc", "H.265"}, {"video/x-vnd.on2.vp9", "VP9"}, {"video/av01", "AV1"}, {"video/mpeg2", "MPEG-2"}};
        try {
            for (MediaCodecInfo i : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
                if (i.isEncoder()) continue;
                boolean software = softwareDecoder(i.getName());
                for (String type : i.getSupportedTypes()) {
                    for (String[] f : formats) {
                        if (!f[0].equalsIgnoreCase(type) || (software && found.containsKey(f[1]))) continue;
                        MediaCodecInfo.VideoCapabilities v = i.getCapabilitiesForType(type).getVideoCapabilities();
                        if (v == null) continue;
                        found.put(f[1], (v.isSizeSupported(3840, 2160) ? v.areSizeAndRateSupported(3840, 2160, 60) ? "4K60" : "4K30"
                                : v.isSizeSupported(1920, 1080) ? v.areSizeAndRateSupported(1920, 1080, 60) ? "1080p60" : "1080p30" : "720p or less")
                                + (software ? " (software)" : ""));
                    }
                }
            }
        } catch (RuntimeException e) {
            return "unknown";
        }
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : found.entrySet()) b.append(b.length() == 0 ? "" : ", ").append(e.getKey()).append(' ').append(e.getValue());
        return b.toString();
    }

    /** Only the kind: no names or addresses. */
    private static String network() {
        List<String> kinds = networkKinds();
        if (kinds == null) return "unknown";
        kinds.remove(OTHER_NETWORK);
        return kinds.isEmpty() ? "none" : String.join(" / ", kinds);
    }

    /** The room left (bytes) where WorldTV keeps its files: the report's and Device status' "free". */
    static long freeStorage(Context c) {
        return c.getFilesDir().getUsableSpace();
    }

    /** In networkKinds: a network that is up but of none of the kinds told by name. */
    static final String OTHER_NETWORK = "";

    /**
     * The kinds of network the TV is on now ("Wi-Fi", "Ethernet", "VPN", and OTHER_NETWORK for one of another
     * kind); none for no network, null when it can't be told.
     */
    static List<String> networkKinds() {
        List<String> kinds = new ArrayList<>();
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.isLoopback() || !n.getInetAddresses().hasMoreElements()) continue;
                boolean reaches = false; // has an address that goes beyond its own link
                for (java.net.InetAddress address : Collections.list(n.getInetAddresses())) reaches |= !address.isLinkLocalAddress();
                String kind = networkKind(n.getName(), reaches);
                if (kind != null && !kinds.contains(kind)) kinds.add(kind);
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
        return kinds;
    }

    /**
     * The kind of network an interface that is up, with an address, stands for: by its name the ones told by name;
     * OTHER_NETWORK for another that {@code reaches} beyond its own link; null for one that is no network to be on
     * (Android keeps a "dummy0" up with nothing but a link-local address, also while the TV is off every network).
     */
    static String networkKind(String name, boolean reaches) {
        return name.startsWith("wlan") ? "Wi-Fi" : name.startsWith("eth") ? "Ethernet" : BackupServer.isVpn(name) ? "VPN"
                : reaches && !name.startsWith("dummy") ? OTHER_NETWORK : null;
    }

    /** Android's own record of when and why the app ended: also covers freezes and low memory, which leave no crash report. */
    private static Map<Long, String> exits() {
        Map<Long, String> out = new LinkedHashMap<>();
        Context c = app;
        if (c == null || Build.VERSION.SDK_INT < 30 || keepSessions == 0) return out; // told of a session; and 0 would ask for all
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return out;
        boolean frozen = false;
        try {
            for (ApplicationExitInfo i : am.getHistoricalProcessExitReasons(null, 0, keepSessions)) {
                StringBuilder b = new StringBuilder(time(i.getTimestamp())).append("  ").append(reason(i.getReason()));
                if (i.getDescription() != null) b.append(" · ").append(oneLine(redact(i.getDescription())));
                b.append(" · used ").append(i.getPss() / 1024).append(" MB");
                if (i.getReason() == ApplicationExitInfo.REASON_ANR && !frozen) { // the newest one's main thread
                    frozen = true;
                    try (InputStream in = i.getTraceInputStream()) {
                        String trace = in == null ? "" : read(in);
                        int at = trace.indexOf("\"main\"");
                        int end = at < 0 ? -1 : trace.indexOf("\n\n", at);
                        if (at >= 0) b.append('\n').append(redact(end < 0 ? trace.substring(at) : trace.substring(at, end)));
                    } catch (IOException ignored) {
                    }
                }
                out.put(i.getTimestamp(), b.toString());
            }
        } catch (RuntimeException ignored) {
            // some TVs refuse; the rest of the report still helps
        }
        return out;
    }

    private static String reason(int reason) {
        switch (reason) {
            case 1: return "Closed itself";
            case 2: return "Ended by a signal";
            case 3: return "Out of memory: closed by Android";
            case 4: return "Crash";
            case 5: return "Crash in native code";
            case 6: return "Stopped responding";
            case 7: return "Failed to start";
            case 8: return "Permission changed";
            case 9: return "Used too many resources";
            case 10: return "Closed by the user or an update";
            case 11: return "Stopped by the user";
            case 12: return "Something it needs closed";
            case 14: return "Frozen in the background";
            case 15: case 16: return "An update was installed";
            default: return "Other (" + reason + ")";
        }
    }

    /** An app can read its own lines without a permission. */
    private static String systemLog() {
        if (app == null) return "Not available";
        Process p = null;
        try {
            p = new ProcessBuilder("logcat", "-d", "-v", "time", "-t", "800").redirectErrorStream(true).start();
            try (InputStream in = p.getInputStream()) {
                return redact(read(in));
            }
        } catch (IOException e) {
            return "Not available";
        } finally {
            if (p != null) p.destroy();
        }
    }

    private static String read(File f) {
        try (FileInputStream in = new FileInputStream(f)) {
            return read(in);
        } catch (IOException e) {
            return "";
        }
    }

    private static String read(InputStream in) throws IOException {
        return new String(Util.readStart(in, MAX_READ_BYTES), StandardCharsets.UTF_8);
    }
}
