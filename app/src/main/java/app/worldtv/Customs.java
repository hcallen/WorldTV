package app.worldtv;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The viewer's own TV channels and radio stations ("My channels" / "My stations"), added from a stream
 * link or imported from an .m3u / .pls playlist. Stored whole on the device, like groups.
 */
final class Customs {
    private static final int MAX_IMPORT = 2000;
    /** As much of a playlist as is read: room for MAX_IMPORT streams with long descriptions. */
    static final int MAX_PLAYLIST_BYTES = 2 * 1024 * 1024;
    /** How much of a link's reply is looked at first, to tell a playlist from a live stream. */
    static final int START_BYTES = 4096;

    private final SharedPreferences prefs;
    private final LinkedHashMap<String, Channel> map = new LinkedHashMap<>();

    Customs(SharedPreferences prefs) {
        this.prefs = prefs;
        for (Channel c : Channel.listFromJson(prefs.getString(Stores.CUSTOM, "[]"))) map.put(c.key(), c);
    }

    /** Your own channels or stations, always A to Z (owner, 2026-12-17), on the TV and on the website alike. */
    List<Channel> list(boolean radio) {
        List<Channel> out = new ArrayList<>();
        for (Channel c : map.values()) if (c.radio == radio) out.add(c);
        I18n.sortByName(out);
        return out;
    }

    boolean contains(Channel c) {
        return c != null && map.containsKey(c.key());
    }

    void remove(Channel c) {
        map.remove(c.key());
        save();
    }

    /** Adds (or replaces, for the same link) and saves. */
    void addAll(List<Channel> list) {
        for (Channel c : list) map.put(c.key(), c);
        save();
    }

    private void save() {
        if (PrefWrites.stale(prefs, Stores.CUSTOM)) return; // a backup was just restored: these are the ones from before
        prefs.edit().putString(Stores.CUSTOM, Channel.listToJson(map.values())).apply();
    }

    static boolean isLink(String link) {
        return link.matches("(?i)https?://\\S+");
    }

    static String streamId(String url) {
        return "custom:" + Util.sha256Hex(url);
    }

    static Channel make(boolean radio, String name, String url, String logo) {
        return make(radio, name, url, logo, null);
    }

    static Channel make(boolean radio, String name, String url, String logo, String group) {
        // The link identifies the entry, so adding the same link again just renames it.
        Channel c = new Channel(radio, streamId(url), name);
        c.logo = logo;
        c.tags = group != null && !group.isEmpty() ? group : hostName(url); // shown under the name
        c.sources.add(new Channel.Source(url, null, null, null, null, false));
        return c;
    }

    /**
     * An #EXTINF line's quoted attributes (tvg-logo, group-title…), named in lower-case letters and dashes; an empty
     * one is left out. Read by hand: a regex such as ([a-z-]+)=" takes quadratic time on a long run of dashes, and
     * the playlist comes from anywhere.
     */
    static java.util.Map<String, String> extinfAttributes(String line) {
        java.util.Map<String, String> out = new java.util.HashMap<>();
        scanAttributes(line, out);
        return out;
    }

    /**
     * Reads an #EXTINF line's attributes into {@code out}, when not null, and tells where they end: just after the
     * last one's closing quote, or 0 without any.
     */
    private static int scanAttributes(String line, java.util.Map<String, String> out) {
        int end = 0;
        for (int at = line.indexOf("=\""); at >= 0; at = line.indexOf("=\"", at)) {
            int name = at;
            while (name > 0 && (line.charAt(name - 1) >= 'a' && line.charAt(name - 1) <= 'z' || line.charAt(name - 1) == '-')) name--;
            int close = line.indexOf('"', at + 2);
            if (close < 0) break;
            if (name == at) { // no name: what follows may be one's value all the same
                at++;
                continue;
            }
            if (out != null && close > at + 2) out.put(line.substring(name, at), line.substring(at + 2, close));
            at = end = close + 1;
        }
        return end;
    }

    /**
     * The name on an #EXTINF line: after the first comma that follows its attributes, so it may hold commas and
     * quotes of its own, and an attribute's value may hold commas.
     */
    static String extinfTitle(String line) {
        int comma = line.indexOf(',', scanAttributes(line, null));
        return comma >= 0 ? line.substring(comma + 1).trim() : null;
    }
    private static final Pattern PLS_FILE = Pattern.compile("(?i)^File(\\d+)=(.+)$");
    private static final Pattern PLS_TITLE = Pattern.compile("(?i)^Title(\\d+)=(.+)$");

    /**
     * Turns a link into entries. An .m3u playlist (IPTV lists, radio playlists) or a .pls file becomes
     * one entry per stream inside; anything else, including HLS (.m3u8) streams, is a single entry.
     * Runs network I/O, so call it off the UI thread.
     */
    static List<Channel> resolve(boolean radio, String name, String url) throws IOException {
        List<Channel> out = new ArrayList<>();
        String lower = url.toLowerCase(Locale.ROOT);
        String path = lower.split("[?#]")[0];
        boolean maybeList = path.endsWith(".m3u") || path.endsWith(".pls") || path.endsWith(".txt");
        if (maybeList) {
            String body;
            HttpURLConnection c = Http.open(url);
            try (InputStream in = c.getInputStream()) {
                body = playlistText(in);
            } finally {
                c.disconnect();
            }
            List<Channel> parsed = parsePlaylist(radio, name, url, body);
            if (!parsed.isEmpty()) return parsed;
        }
        out.add(make(radio, name.isEmpty() ? hostName(url) : name, url, null));
        return out;
    }

    /**
     * A playlist's text, up to MAX_PLAYLIST_BYTES (the streams listed after that are left out); null when its start
     * isn't a playlist's, which also leaves a live stream behind such a link at that, rather than read for minutes.
     */
    static String playlistText(InputStream in) throws IOException {
        byte[] start = Util.readStart(in, START_BYTES);
        if (!looksLikePlaylist(new String(start, StandardCharsets.UTF_8))) return null;
        byte[] all = Util.readStart(new java.io.SequenceInputStream(new java.io.ByteArrayInputStream(start), in), MAX_PLAYLIST_BYTES + 1);
        int length = all.length;
        if (length > MAX_PLAYLIST_BYTES) { // cut short: its last line may be unfinished, its last letter too
            length = MAX_PLAYLIST_BYTES - 1;
            while (length > 0 && all[length] != '\n') length--;
        }
        return decoded(all, length);
    }

    /**
     * The text of a playlist file as the companion website sends it: its bytes, a character each, read here as a
     * playlist from a link is (found in the review of 2026-12-28: the page read every file as UTF-8, and an older
     * file's "Télé" was kept with its letters lost for good).
     */
    static String fileText(String bytes) {
        byte[] text = bytes.getBytes(StandardCharsets.ISO_8859_1);
        return decoded(text, text.length);
    }

    /**
     * Text in UTF-8, or in Windows' Western European letters (ISO-8859-1's too) where it isn't: older playlists are.
     * Line by line, so one line that isn't UTF-8 (a name cut through a letter, a stray byte) leaves the other lines'
     * letters as they are.
     */
    private static String decoded(byte[] text, int length) {
        // A decoder of its own refuses what isn't UTF-8, where new String puts "\uFFFD" in its place.
        java.nio.charset.CharsetDecoder utf8 = StandardCharsets.UTF_8.newDecoder();
        try {
            return utf8.decode(java.nio.ByteBuffer.wrap(text, 0, length)).toString(); // nearly always: all of it at once
        } catch (java.nio.charset.CharacterCodingException notAllUtf8) {
            StringBuilder out = new StringBuilder(length);
            for (int from = 0, to; from < length; from = to) {
                to = from;
                while (to < length && text[to] != '\n') to++;
                if (to < length) to++; // with its line end
                try {
                    out.append(utf8.decode(java.nio.ByteBuffer.wrap(text, from, to - from)));
                } catch (java.nio.charset.CharacterCodingException notUtf8) {
                    out.append(new String(text, from, to - from, java.nio.charset.Charset.forName("windows-1252")));
                }
            }
            return out.toString();
        }
    }

    /**
     * Whether a line of it is one only a playlist has: #EXTM3U or #EXTINF, [playlist] or File1=, or a stream link.
     * Anything may come before it (a comment, a title, NumberOfEntries=), as {@link #parsePlaylist} skips that too;
     * but a web page (an error, a network's sign-in page) is none, whatever links it holds.
     */
    static boolean looksLikePlaylist(String start) {
        for (String raw : start.split("\\r?\\n")) {
            String line = raw.substring(Util.textStart(raw));
            if (line.startsWith("<")) return false;
            String l = line.toLowerCase(Locale.ROOT);
            if (l.startsWith("#extm3u") || l.startsWith("#extinf") || l.startsWith("[playlist]")
                    || PLS_FILE.matcher(line).matches() || Http.isWebLink(line)) return true;
        }
        return false;
    }

    /**
     * "News ; Talk" → "News / Talk". Split and trimmed by hand: a regex such as \s*;\s* takes quadratic time on a
     * long run of spaces, and the playlist comes from anywhere.
     */
    static String groups(String value) {
        String[] parts = value.trim().split(";", -1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) sb.append(i > 0 ? Channel.BETWEEN : "").append(parts[i].trim());
        return sb.toString();
    }

    /** Parses M3U / PLS playlist text into channels (validating http/https schemes and capping at MAX_IMPORT). */
    static List<Channel> parsePlaylist(boolean radio, String name, String sourceUrl, String body) {
        List<Channel> out = new ArrayList<>();
        if (body == null || body.isEmpty()) return out;
        if (body.contains("#EXT-X-")) {
            // Actually an HLS stream that happens to end in .m3u: play it as one.
            out.add(make(radio, name.isEmpty() ? hostName(sourceUrl) : name, sourceUrl, null));
            return out;
        }
        String title = null, logo = null, group = null;
        java.util.Map<String, String> plsTitles = new java.util.HashMap<>();
        List<String[]> pls = new ArrayList<>();
        for (String raw : body.split("\\r?\\n")) {
            String line = raw.substring(Util.textStart(raw)).trim(); // a byte order mark may come first
            if (line.isEmpty()) continue;
            if (line.startsWith("#EXTINF")) {
                // #EXTINF:-1 tvg-logo="…" group-title="…",Channel name
                java.util.Map<String, String> a = extinfAttributes(line);
                logo = a.get("tvg-logo");
                group = a.containsKey("group-title") ? groups(a.get("group-title")) : null;
                title = extinfTitle(line);
                continue;
            }
            Matcher f = PLS_FILE.matcher(line);
            if (f.matches()) {
                String u = f.group(2).trim();
                if (Http.isWebLink(u)) pls.add(new String[]{f.group(1), u});
                continue;
            }
            Matcher t = PLS_TITLE.matcher(line);
            if (t.matches()) {
                plsTitles.put(t.group(1), t.group(2).trim());
                continue;
            }
            if (line.startsWith("#")) continue;
            if (Http.isWebLink(line)) {
                String n = title != null && !title.isEmpty() ? title : hostName(line);
                out.add(make(radio, n, line, logo, group));
                title = null;
                logo = null;
                group = null;
                if (out.size() >= MAX_IMPORT) break;
            }
        }
        for (String[] p : pls) {
            if (out.size() >= MAX_IMPORT) break;
            String n = plsTitles.get(p[0]);
            out.add(make(radio, n != null && !n.isEmpty() ? n : hostName(p[1]), p[1], null));
        }
        // A playlist holding one stream (common for radio) takes the name the viewer typed.
        if (out.size() == 1 && !name.isEmpty()) {
            Channel only = out.get(0);
            out.set(0, make(radio, name, only.sources.get(0).url, only.logo, null));
        }
        return out;
    }

    /** The server a link is on, without "www."; the link itself when it names none. */
    static String hostName(String url) {
        String h = Util.host(url);
        if (h == null) return url;
        return h.startsWith("www.") ? h.substring(4) : h;
    }
}
