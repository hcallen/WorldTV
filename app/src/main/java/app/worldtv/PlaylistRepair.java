package app.worldtv;

import android.net.Uri;

import androidx.media3.common.C;
import androidx.media3.common.util.Util;
import androidx.media3.exoplayer.hls.playlist.DefaultHlsPlaylistParserFactory;
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist;
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist;
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist;
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParserFactory;
import androidx.media3.exoplayer.upstream.ParsingLoadable;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.TreeMap;

/**
 * Repairs common faults in live HLS playlists before ExoPlayer reads them. The first two make a stream stutter
 * or jump whenever one program hands over to the next (an EXT-X-DISCONTINUITY):
 * <ul>
 * <li>Wall-clock stamps (#EXT-X-PROGRAM-DATE-TIME) that drift from the segment lengths. ExoPlayer places each
 * refreshed playlist by its stamp, so a new program lands seconds off. They are removed, and ExoPlayer
 * lines refreshes up by segment number, as other players do. The stamp is still read, to notice feeds
 * that stopped updating long ago.</li>
 * <li>A discontinuity count (#EXT-X-DISCONTINUITY-SEQUENCE) that changes for the same segment from one
 * refresh to the next. ExoPlayer keeps one time mapping per count, so a wrong count puts a new program
 * on an old program's mapping, minutes away. The count is kept consistent here, by segment number, which
 * all quality levels of a stream share.</li>
 * </ul>
 * A third: a live window too short for the usual distance from its newest end (three target durations).
 * ExoPlayer then plays from the window's oldest segment, which leaves the window before the next refill of a
 * small multi-view buffer (BehindLiveWindowException). Such playlists get a start in the middle of the window.
 * A fourth: a list of qualities whose codecs (CODECS) name the picture's only, though its segments carry sound too.
 * ExoPlayer believes it and leaves the sound out (owner, 2026-12-20: a channel heard nowhere). See {@link #soundUndeclared}.
 * A fifth: a list of qualities that starts with a list of key pictures, which ExoPlayer takes for the whole stream's
 * codecs, the sound left out again (owner, 2026-12-26). See {@link #withoutKeyPictureLists}.
 * One instance serves one stream (all of its playlists).
 */
@androidx.media3.common.util.UnstableApi
final class PlaylistRepair implements HlsPlaylistParserFactory {
    static final String STAMP = "#EXT-X-PROGRAM-DATE-TIME";
    static final String DISC_SEQ = "#EXT-X-DISCONTINUITY-SEQUENCE";
    static final String DISC = "#EXT-X-DISCONTINUITY";
    static final String MEDIA_SEQ = "#EXT-X-MEDIA-SEQUENCE";
    /** In a low-latency stream's delta playlist, in place of the segments already listed before. */
    static final String SKIP = "#EXT-X-SKIP:";
    /** Segment numbers kept, a few windows' worth; older ones can no longer appear. */
    static final int KEEP = 300;

    private final HlsPlaylistParserFactory base = new DefaultHlsPlaylistParserFactory();
    /** Where the stream's own clock puts the end of its newest segment (Unix ms), or C.TIME_UNSET. */
    volatile long newestEndMs = C.TIME_UNSET;
    /** Discontinuity count of each segment number seen so far. */
    private final java.util.Map<String, TreeMap<Long, Long>> counts = new java.util.HashMap<>();

    /** Video variants share segment numbers. Separate audio and subtitle playlists
     * can use different numbers for the same time, especially across ad breaks. */
    private static String timeline(HlsMultivariantPlaylist master, Uri uri) {
        if (master != null) {
            for (HlsMultivariantPlaylist.Rendition r : master.audios) if (uri.equals(r.url)) return uri.toString();
            for (HlsMultivariantPlaylist.Rendition r : master.subtitles) if (uri.equals(r.url)) return uri.toString();
        }
        return "";
    }

    synchronized Repaired repairTrack(String playlist, String track) {
        return repair(playlist, counts.computeIfAbsent(track, ignored -> new TreeMap<>()));
    }

    @Override
    public ParsingLoadable.Parser<HlsPlaylist> createPlaylistParser() {
        return wrap(base.createPlaylistParser(), null);
    }

    @Override
    public ParsingLoadable.Parser<HlsPlaylist> createPlaylistParser(
            HlsMultivariantPlaylist multivariantPlaylist, HlsMediaPlaylist previousMediaPlaylist) {
        return wrap(base.createPlaylistParser(multivariantPlaylist, previousMediaPlaylist), multivariantPlaylist);
    }

    private ParsingLoadable.Parser<HlsPlaylist> wrap(ParsingLoadable.Parser<HlsPlaylist> parser, HlsMultivariantPlaylist master) {
        return (Uri uri, InputStream in) -> parser.parse(uri, repaired(in, timeline(master, uri)));
    }

    /** What the parser reads in place of a playlist as it came: the same bytes, or the playlist repaired. */
    InputStream repaired(InputStream in, String track) throws IOException {
        byte[] bytes = read(in);
        String original = new String(bytes, StandardCharsets.UTF_8);
        Repaired r = repairTrack(original, track);
        if (r == null) {
            String levels = soundUndeclared(withoutKeyPictureLists(original));
            return new ByteArrayInputStream(levels == original ? bytes : levels.getBytes(StandardCharsets.UTF_8));
        }
        String text = startInsideWindow(r);
        if (text == original) return new ByteArrayInputStream(bytes);
        if (r.stamp != null) {
            try {
                newestEndMs = Util.parseXsDateTime(r.stamp) + Math.round((r.secondsTotal - r.secondsBefore) * 1000);
            } catch (Exception ignored) {
                // An unreadable stamp only means the feed's age is unknown.
            }
        }
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    static final String START = "#EXT-X-START", TARGET = "#EXT-X-TARGETDURATION:", LEVEL = "#EXT-X-STREAM-INF:";
    private static final String EXTINF = "#EXTINF:";
    private static final java.util.regex.Pattern CODECS = java.util.regex.Pattern.compile("(?<=[:,])CODECS=\"([^\"]*)\",?"); // not SUPPLEMENTAL-CODECS

    /**
     * A list of qualities without the codecs of the levels that name a picture's codec and no sound's, when it has
     * no sound of its own (no EXT-X-MEDIA with TYPE=AUDIO); otherwise the same one. ExoPlayer takes such codecs as
     * the whole of what the segments hold and drops their sound unheard. Without them it looks into the first
     * segment instead, as it does for any playlist that names no codecs, and finds the sound there.
     */
    static String soundUndeclared(String playlist) {
        if (!playlist.contains(LEVEL) || playlist.contains("TYPE=AUDIO")) return playlist;
        String[] lines = playlist.split("\n", -1);
        boolean changed = false;
        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].trim().startsWith(LEVEL)) continue;
            java.util.regex.Matcher m = CODECS.matcher(lines[i]);
            if (!m.find() || !pictureOnly(m.group(1))) continue;
            String line = lines[i].substring(0, m.start()) + lines[i].substring(m.end());
            lines[i] = line.replaceAll(",(\\s*)$", "$1"); // CODECS was the last: no comma left at the end
            changed = true;
        }
        return changed ? String.join("\n", lines) : playlist;
    }

    static final String KEY_PICTURES = "#EXT-X-I-FRAME-STREAM-INF";

    /**
     * A list of qualities without its lists of key pictures (EXT-X-I-FRAME-STREAM-INF: for winding through a
     * recording, which live TV has no use for); otherwise the same one. ExoPlayer reads what a stream holds from the
     * codecs of the first entry in the list, and counts these among the entries: when one comes first, the picture's
     * codec is all it names, and the sound in the segments is left out unheard (owner, 2026-12-26: a channel with a
     * picture and no sound on every TV, its sound named by every quality but not by the key pictures listed first).
     */
    static String withoutKeyPictureLists(String playlist) {
        if (!playlist.contains(KEY_PICTURES)) return playlist;
        StringBuilder out = new StringBuilder(playlist.length());
        for (int from = 0; from < playlist.length(); ) {
            int eol = playlist.indexOf('\n', from), next = eol < 0 ? playlist.length() : eol + 1;
            // The tag holds its address itself (URI="…"): no line of its own follows it.
            if (!playlist.startsWith(KEY_PICTURES, app.worldtv.Util.textStart(playlist, from, next))) out.append(playlist, from, next);
            from = next;
        }
        return out.length() == playlist.length() ? playlist : out.toString();
    }

    /** Whether codecs ("avc1.640028,mp4a.40.2") name a picture's and no sound's, by Media3's reading of each. */
    static boolean pictureOnly(String codecs) {
        boolean picture = false;
        for (String codec : codecs.split(",")) {
            String mime = androidx.media3.common.MimeTypes.getMediaMimeType(codec.trim());
            if (androidx.media3.common.MimeTypes.isAudio(mime)) return false;
            picture |= androidx.media3.common.MimeTypes.isVideo(mime);
        }
        return picture;
    }

    /**
     * A live media playlist with a start in the middle of its window, when the window can't hold three target
     * durations and one segment more and the playlist says nothing of where to start; otherwise the same one.
     */
    static String startInsideWindow(Repaired r) {
        String playlist = r.text;
        if (r.startGiven || r.target <= 0 || r.secondsTotal <= 0 || 4 * r.target <= r.secondsTotal) return playlist;
        int eol = playlist.indexOf('\n', Math.max(0, playlist.indexOf(HEADER_TAG))); // the header's line, not a blank one before it
        String offset = String.format(java.util.Locale.ROOT, "%.3f", -r.secondsTotal / 2);
        return eol < 0 ? playlist : playlist.substring(0, eol + 1) + START + ":TIME-OFFSET=" + offset + "\n"
                + playlist.substring(eol + 1);
    }

    /** No playlist is this long: six hours of two-second segments take about 1 MB. */
    static final int MAX_BYTES = 8 * 1024 * 1024;
    private static final String HEADER_TAG = "#EXTM3U";
    private static final byte[] HEADER = HEADER_TAG.getBytes(StandardCharsets.US_ASCII);

    /**
     * Whether the line from {@code from} to {@code to} is the header's: blank lines and a byte order mark may come
     * before it, as {@link #read} lets them.
     */
    private static boolean isHeader(String s, int from, int to) {
        return s.startsWith(HEADER_TAG, app.worldtv.Util.textStart(s, from, to));
    }
    /** Blank lines and spaces before the header, as ExoPlayer's parser skips them too; more than this and it isn't a playlist. */
    private static final int MAX_LEADING_SPACE = 1024;

    /**
     * The whole playlist. An address that sends something else (a broken catalog entry that is really an endless
     * radio or video stream) is refused after its first bytes, as ExoPlayer's own parser does, instead of being
     * read until memory runs out.
     */
    static byte[] read(InputStream in) throws IOException {
        int most = 3 + MAX_LEADING_SPACE + HEADER.length;
        java.io.PushbackInputStream src = new java.io.PushbackInputStream(in, most);
        byte[] head = app.worldtv.Util.readStart(src, 3 + HEADER.length);
        int from = head.length >= 3 && (head[0] & 255) == 0xEF && (head[1] & 255) == 0xBB && (head[2] & 255) == 0xBF ? 3 : 0;
        while (true) { // more is read only while all of it so far is blank, up to the limit
            while (from < head.length && head[from] >= 0 && Character.isWhitespace(head[from])) from++;
            if (from + HEADER.length <= head.length) break;
            byte[] more = app.worldtv.Util.readStart(src, Math.min(most, from + HEADER.length) - head.length);
            if (more.length == 0) break;
            byte[] longer = java.util.Arrays.copyOf(head, head.length + more.length);
            System.arraycopy(more, 0, longer, head.length, more.length);
            head = longer;
        }
        for (int i = 0; i < HEADER.length; i++) {
            if (from + i >= head.length || head[from + i] != HEADER[i]) {
                throw androidx.media3.common.ParserException.createForMalformedManifest(
                        "Input does not start with the #EXTM3U header.", null);
            }
        }
        src.unread(head);
        return app.worldtv.Util.readAll(src, MAX_BYTES);
    }

    static final class Repaired {
        final String text, stamp;
        /** Seconds of segments listed before the first stamp, and in the whole playlist. */
        final double secondsBefore, secondsTotal;
        /** Its target duration in seconds; 0 when it gives none. */
        final double target;
        /** Where to start playing is settled: it has ended, says so itself, or its lengths can't be read. */
        final boolean startGiven;

        Repaired(String text, String stamp, double secondsBefore, double secondsTotal, double target, boolean startGiven) {
            this.text = text;
            this.stamp = stamp;
            this.secondsBefore = secondsBefore;
            this.secondsTotal = secondsTotal;
            this.target = target;
            this.startGiven = startGiven;
        }
    }

    /** The number after a tag and its colon on the line from {@code from} to {@code to} (trimmed), or fallback. */
    private static long number(String s, int from, int to, String tag, long fallback) {
        int at = from + tag.length() + 1;
        if (at > to) return fallback;
        try {
            return Long.parseLong(s.substring(at, to).trim());
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /** Powers of ten a double holds exactly. */
    private static final double[] TENS = {1e0, 1e1, 1e2, 1e3, 1e4, 1e5, 1e6, 1e7, 1e8, 1e9, 1e10, 1e11, 1e12, 1e13, 1e14, 1e15};

    /**
     * The number from {@code from} to {@code to}, as Double.parseDouble reads it once trimmed, to the last bit. A
     * segment's length ("6.000") is worked out in place: at most 15 digits make a whole number a double holds
     * exactly, as it does the power of ten that divides it, and a division is rounded as the parse rounds. Any
     * other way of writing it (signs, exponents, more digits) is left to the parse.
     *
     * @throws NumberFormatException when it isn't a number
     */
    static double seconds(String s, int from, int to) {
        int a = from, b = to;
        while (a < b && s.charAt(a) <= ' ') a++;
        while (b > a && s.charAt(b - 1) <= ' ') b--;
        long whole = 0;
        int digits = 0, decimals = -1;
        for (int i = a; i < b; i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9' && digits < 15) {
                whole = whole * 10 + (c - '0');
                digits++;
                if (decimals >= 0) decimals++;
            } else if (c == '.' && decimals < 0) {
                decimals = 0;
            } else {
                return Double.parseDouble(s.substring(a, b));
            }
        }
        if (digits == 0) return Double.parseDouble(s.substring(a, b));
        return decimals > 0 ? whole / TENS[decimals] : whole;
    }

    /** Whether the line from {@code from} to {@code to} starts with a tag. */
    private static boolean is(String s, int from, int to, String tag) {
        return to - from >= tag.length() && s.startsWith(tag, from);
    }

    /**
     * The playlist without stamps and with a consistent discontinuity count, or null when it is to be read as it
     * came: not a media playlist (a multivariant playlist, for one), or one that only says what changed since the
     * last (its segments can't be numbered without the ones it skips, so nothing of it is remembered either).
     * Its lines are read where they are, not split into a string each, and what changes is written in one go: a
     * long live window has thousands of lines, and it comes again every few seconds in every pane.
     *
     * @param counts discontinuity counts by segment number from earlier refreshes; updated
     */
    static Repaired repair(String playlist, TreeMap<Long, Long> counts) {
        if (!playlist.contains("#EXTINF") || playlist.contains(SKIP)) return null;
        int n = playlist.length();
        // The header's line ends at headerEnd (its line end, or the end); -1 when there is none.
        int headerEnd = -1;
        for (int s = 0; s <= n; ) {
            int e = playlist.indexOf('\n', s);
            if (e < 0) e = n;
            if (isHeader(playlist, s, e)) {
                headerEnd = e;
                break;
            }
            s = e + 1;
        }
        boolean startGiven = headerEnd < 0; // no header: ExoPlayer says so itself
        long mediaSeq = 0, serverCount = 0;
        int tags = 0;
        String stamp = null;
        double total = 0, before = 0, target = 0;
        // Where each stamp's line starts and ends, and the stream's own count's line: left out, or written again.
        int[] stamps = new int[16];
        int stampLines = 0, countStart = -1, countEnd = -1;
        // Segment i (in order) has number mediaSeq + i and comes after tagsBefore[i] discontinuities.
        int[] tagsBefore = new int[64];
        int segments = 0;
        // From after the header: what comes before it (blank lines, a byte order mark) is no segment.
        for (int s = headerEnd < 0 ? n + 1 : headerEnd + 1; s <= n; ) {
            int e = playlist.indexOf('\n', s);
            if (e < 0) e = n;
            int ts = s, te = e; // the line as trim() leaves it
            while (ts < te && playlist.charAt(ts) <= ' ') ts++;
            while (te > ts && playlist.charAt(te - 1) <= ' ') te--;
            if (is(playlist, ts, te, STAMP)) {
                if (stamp == null && te - ts > STAMP.length() + 1) {
                    stamp = playlist.substring(ts + STAMP.length() + 1, te).trim();
                    before = total;
                }
                if (2 * stampLines == stamps.length) stamps = java.util.Arrays.copyOf(stamps, 2 * stamps.length);
                stamps[2 * stampLines] = s;
                stamps[2 * stampLines + 1] = e;
                stampLines++;
            } else if (is(playlist, ts, te, DISC_SEQ)) {
                serverCount = number(playlist, ts, te, DISC_SEQ, 0);
                countStart = s;
                countEnd = e;
            } else if (is(playlist, ts, te, MEDIA_SEQ)) {
                mediaSeq = number(playlist, ts, te, MEDIA_SEQ, 0);
            } else if (te - ts == DISC.length() && is(playlist, ts, te, DISC)) {
                tags++;
            } else if (is(playlist, ts, te, EXTINF)) {
                int comma = ts + EXTINF.length();
                while (comma < te && playlist.charAt(comma) != ',') comma++;
                try {
                    total += seconds(playlist, ts + EXTINF.length(), comma);
                } catch (NumberFormatException ignored) {
                    startGiven = true; // ExoPlayer reports a malformed segment itself.
                }
            } else if (is(playlist, ts, te, TARGET)) {
                try {
                    target = Double.parseDouble(playlist.substring(ts + TARGET.length(), te).trim());
                } catch (NumberFormatException ignored) {
                    startGiven = true;
                }
            } else if (is(playlist, ts, te, "#EXT-X-ENDLIST") || is(playlist, ts, te, START)
                    || is(playlist, ts, te, "#EXT-X-SERVER-CONTROL")) {
                startGiven = true;
            } else if (ts < te && playlist.charAt(ts) != '#') {
                if (segments == tagsBefore.length) tagsBefore = java.util.Arrays.copyOf(tagsBefore, 2 * segments);
                tagsBefore[segments++] = tags;
            }
            s = e + 1;
        }
        // A stream that restarted its numbering: what was remembered no longer applies.
        if (!counts.isEmpty() && mediaSeq + segments < counts.lastKey() - KEEP) counts.clear();
        long count = serverCount;
        for (int i = 0; i < segments; i++) {
            Long known = counts.get(mediaSeq + i);
            if (known != null) {
                count = known - tagsBefore[i];
                break;
            }
        }
        // Only the last KEEP + 1 entries survive pruning, even on a long DVR playlist.
        for (int i = Math.max(0, segments - KEEP - 1); i < segments; i++)
            counts.put(mediaSeq + i, count + tagsBefore[i]);
        while (!counts.isEmpty() && counts.firstKey() < counts.lastKey() - KEEP) counts.pollFirstEntry();

        // Return the original object so the parser can reuse its UTF-8 bytes.
        if (stampLines == 0 && countStart < 0 && count == 0) return new Repaired(playlist, null, before, total, target, startGiven);
        StringBuilder out = new StringBuilder(n + 40);
        int from = 0;
        if (countStart < 0 && count != 0) {
            // Right after the header, never above it: a tag before the header makes the playlist unreadable.
            int at = Math.min(headerEnd + 1, n);
            out.append(playlist, 0, at).append(DISC_SEQ).append(':').append(count).append('\n');
            from = at;
        }
        // What lies between the stamps' lines as it was; a stamp's line goes with its line end (the last line has
        // none: the one before keeps its own), and the stream's count is written again in its line.
        for (int k = 0; k <= stampLines; k++) {
            int cut = k < stampLines ? stamps[2 * k] : n;
            if (countStart >= from && countStart < cut) {
                out.append(playlist, from, countStart).append(DISC_SEQ).append(':').append(count);
                if (playlist.charAt(countEnd - 1) == '\r') out.append('\r');
                from = countEnd;
            }
            out.append(playlist, from, cut);
            if (k < stampLines) from = Math.min(stamps[2 * k + 1] + 1, n);
        }
        return new Repaired(out.toString(), stamp, before, total, target, startGiven);
    }
}
