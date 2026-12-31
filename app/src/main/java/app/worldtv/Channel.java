package app.worldtv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A TV channel (from iptv-org) or a radio station (from radio-browser), with one or more stream URLs. */
public class Channel {

    public static class Source {
        public final String url, referrer, userAgent, quality, label;
        public final boolean geoBlocked;
        /** iptv-org's feed of the stream ("SD", "East"…), which its program guide is listed under; may be null. */
        public final String feed;

        public Source(String url, String referrer, String userAgent, String quality, String label, boolean geoBlocked) {
            this(url, referrer, userAgent, quality, label, geoBlocked, null);
        }

        public Source(String url, String referrer, String userAgent, String quality, String label, boolean geoBlocked,
                      String feed) {
            this.feed = feed;
            this.url = url;
            this.referrer = referrer;
            this.userAgent = userAgent;
            this.quality = quality;
            this.label = label;
            this.geoBlocked = geoBlocked;
        }

        JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("url", url);
            if (referrer != null) o.put("referrer", referrer);
            if (userAgent != null) o.put("userAgent", userAgent);
            if (quality != null) o.put("quality", quality);
            if (label != null) o.put("label", label);
            o.put("geo", geoBlocked);
            if (feed != null) o.put("feed", feed);
            return o;
        }

        static Source fromJson(JSONObject o) {
            return new Source(Util.opt(o, "url"), Util.optNull(o, "referrer"), Util.optNull(o, "userAgent"),
                    Util.optNull(o, "quality"), Util.optNull(o, "label"), o.optBoolean("geo"), Util.optNull(o, "feed"));
        }
    }

    public final boolean radio;
    public final String id;
    public final String name;
    private final String key;
    public String country = "";      // ISO code
    public String countryName = "";
    public String tags = "";         // category names (TV) or genre tags (radio), shortened for display
    int genreMask;                  // RadioGenres membership for directory stations
    public String logo;              // may be null
    public String[] categories = new String[0];
    public String[] languages = new String[0]; // canonical ISO 639-1 codes (e.g. "en", "es", "ja")
    public final List<Source> sources = new ArrayList<>();
    /** It, or a stream of its, came with an update of the lists within the days chosen: what Recently added lets through. */
    boolean added;
    /** In a group: the address of the stream that was added, when there are several. */
    private String groupStream;

    /** The same channel, tied to one of its streams or (with null) to none. */
    Channel withStream(String url) {
        if (java.util.Objects.equals(url, groupStream)) return this;
        Channel c = copy();
        c.groupStream = url;
        return c;
    }

    /** The same station under the name its stream has told since this one was made ({@link RadioNames}). */
    Channel named() {
        return name.equals(RadioNames.readable(id, name)) ? this : copy();
    }

    private Channel copy() {
        Channel c = new Channel(radio, id, name);
        c.country = country;
        c.countryName = countryName;
        c.tags = tags;
        c.genreMask = genreMask;
        c.logo = logo;
        c.categories = categories;
        c.languages = languages;
        c.sources.addAll(sources);
        c.added = added;
        c.groupStream = groupStream;
        return c;
    }

    /** This station and the same stream under another country, as one: with the genres and languages of both. */
    Channel with(Channel other) {
        Channel c = copy();
        c.genreMask |= other.genreMask;
        java.util.Set<String> both = new java.util.LinkedHashSet<>(java.util.Arrays.asList(languages));
        both.addAll(java.util.Arrays.asList(other.languages));
        c.languages = both.toArray(new String[0]);
        return c;
    }

    /** Which of its streams a group's channel is tied to, or -1. */
    int groupStream() {
        for (int i = 0; groupStream != null && sources.size() > 1 && i < sources.size(); i++) {
            if (groupStream.equals(sources.get(i).url)) return i;
        }
        return -1;
    }

    String groupStreamUrl() {
        return groupStream;
    }

    /** A stream's name and quality; with its site when another one has the same. */
    String streamText(int stream) {
        return nameAndQuality(stream) + site(stream);
    }

    /** "  ·  site" when another stream has the same name and quality, to tell them apart; else nothing. */
    private String site(int stream) {
        String text = nameAndQuality(stream);
        for (int i = 0; i < sources.size(); i++) {
            if (i == stream || !nameAndQuality(i).equals(text)) continue;
            String url = sources.get(stream).url, site = Customs.hostName(url);
            return site.equals(url) ? "" : KINDS + site;
        }
        return "";
    }

    /** A stream's name and quality, without its site: for where the stream number already says which. */
    String nameAndQuality(int stream) {
        Source s = sources.get(stream);
        String text = s.label == null || s.label.isEmpty() ? name : s.label;
        return s.quality == null || s.quality.isEmpty() ? text : text + KINDS + s.quality;
    }

    public Channel(boolean radio, String id, String name) {
        this.radio = radio;
        this.id = id;
        // A station's name the directory lost letters of is the one its stream told, once it has: in every list,
        // in Recent, in groups and in what was saved before (owner, 2026-12-28).
        this.name = radio ? RadioNames.readable(id, name) : name;
        this.key = (radio ? "radio:" : "tv:") + id;
    }

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private String normalizedName;

    String searchName() {
        if (normalizedName == null) normalizedName = norm(name);
        return normalizedName;
    }

    /** Lower-cases and strips accents, so "cote" finds "Côte". A Greek ς counts as σ, as in "ΕΛΛΑΣ" typed for part of a word. */
    static String norm(String s) {
        boolean ascii = true;
        for (int i = 0; i < s.length() && ascii; i++) ascii = s.charAt(i) < 128;
        if (ascii) return s.toLowerCase(Locale.ROOT);
        return MARKS.matcher(Normalizer.normalize(s, Normalizer.Form.NFD)).replaceAll("").toLowerCase(Locale.ROOT).replace('ς', 'σ');
    }

    /**
     * Whether a text has in it what was typed, {@link #norm}ed: as norm(text).contains(typed), but without making a new
     * text when it has only plain letters. The Guide asks it of tens of thousands of programs for each search.
     */
    static boolean has(String text, String typed) {
        int n = text.length(), m = typed.length();
        for (int i = 0; i < n; i++) if (text.charAt(i) >= 128) return norm(text).contains(typed);
        for (int at = 0; at + m <= n; at++) {
            int k = 0;
            while (k < m && lower(text.charAt(at + k)) == typed.charAt(k)) k++;
            if (k == m) return true;
        }
        return false;
    }

    private static char lower(char ascii) {
        return ascii >= 'A' && ascii <= 'Z' ? (char) (ascii + 32) : ascii;
    }

    public String key() {
        return key;
    }

    /** The channels a group has several streams of, by their key, each with the addresses of those streams. */
    static java.util.Map<String, java.util.Set<String>> severalStreams(List<Channel> group) {
        java.util.Map<String, java.util.Set<String>> all = new java.util.HashMap<>(), several = new java.util.HashMap<>();
        for (Channel c : group) {
            java.util.Set<String> streams = all.get(c.key());
            if (streams == null) all.put(c.key(), streams = new java.util.HashSet<>());
            else several.put(c.key(), streams);
            streams.add(c.groupStream);
        }
        return several;
    }

    public boolean allGeoBlocked() {
        if (sources.isEmpty()) return false;
        for (Source s : sources) if (!s.geoBlocked) return false;
        return true;
    }

    public boolean hasLanguage(String iso2) {
        if (iso2 == null || iso2.isEmpty()) return true;
        for (String l : languages) if (iso2.equalsIgnoreCase(l)) return true;
        return false;
    }

    /** Tells which of a channel's streams are left out, with Hide streams that failed on. */
    interface Hidden {
        boolean test(Channel c, int stream);
    }

    static final Hidden NONE = (c, stream) -> false;
    static volatile Hidden hidden = NONE;

    /** Cached {@link #meta()} line for list scrolling, validated cheaply against inputs that can change it. */
    private static final class MetaCache {
        final int i18n, sourceCount;
        final long hiddenMask;
        final String country, countryName, tags, value;
        final Row row;

        MetaCache(int i18n, int sourceCount, long hiddenMask, String country, String countryName, String tags, String value, Row row) {
            this.i18n = i18n;
            this.sourceCount = sourceCount;
            this.hiddenMask = hiddenMask;
            this.country = country;
            this.countryName = countryName;
            this.tags = tags;
            this.value = value;
            this.row = row;
        }
    }

    /**
     * What a row of a list tells besides the name (owner, 2026-12-29, "D3"): a line under it, and a badge at the right end.
     * Which details, and in which order, is chosen for each of the two (Settings, Browsing); one can be in both (owner, 2026-12-30).
     */
    static final class Row {
        /** What a row can tell of, and what it does until someone chooses. */
        static final int KIND = 1, LOCK = 2, STREAMS = 4, GROUP = 8, ADDED = 16, QUALITY = 32, PLACE = 64, LANGUAGE = 128, FLAG = 256,
                USUAL = FLAG | PLACE, USUAL_IN_GUIDE = FLAG | PLACE | KIND | LOCK | STREAMS;
        /** The order they come in until someone moves them: Region lock at the end (owner, 2026-12-30). */
        static final int[] ORDER = {FLAG, PLACE, LANGUAGE, KIND, STREAMS, QUALITY, GROUP, ADDED, LOCK};
        /** In a badge these are icons, which stand together; a thin line is only beside words. */
        private static final int ICONS = FLAG | LOCK | STREAMS | GROUP | ADDED;
        final String place, kind;
        private final String stream, which;
        private final String[] languages;
        private final String quality;
        private final boolean locked;
        private final int streams;

        /**
         * @param place  its flag and country
         * @param stream which of a channel's streams it is, where the row is of one
         * @param which  the same as a badge has it ({@link Channel#streamPlace})
         */
        Row(String place, String stream, String which, String[] languages, String kind, boolean locked, int streams, String quality) {
            this.place = place;
            this.stream = stream;
            this.which = which;
            this.languages = languages;
            this.kind = kind;
            this.quality = quality;
            this.locked = locked;
            this.streams = streams;
        }

        /** These details, in the usual order. */
        static int[] usual(int tells) {
            return without(ORDER, ~tells);
        }

        /** The same but for these, in the same order. */
        static int[] without(int[] tells, int but) {
            int left = 0;
            for (int of : tells) if ((of & but) == 0) left++;
            if (left == tells.length) return tells;
            int[] out = new int[left];
            int i = 0;
            for (int of : tells) if ((of & but) == 0) out[i++] = of;
            return out;
        }

        /** The same and this one after them. */
        static int[] with(int[] tells, int of) {
            int[] out = java.util.Arrays.copyOf(tells, tells.length + 1);
            out[tells.length] = of;
            return out;
        }

        /** All of them in one number. */
        static int all(int[] tells) {
            int all = 0;
            for (int of : tells) all |= of;
            return all;
        }

        /** {@link #badge(String, String, String, String, int[])} with all its qualities, in the usual order. */
        String badge(String country, String language, String kind, int tells) {
            return badge(country, language, kind, quality, usual(tells));
        }

        /**
         * The badge's text; empty when there is nothing to tell.
         *
         * @param country its country's name, or as much of it as there is room for
         * @param language its languages ({@link #language})
         * @param kind  as much of the row's kind as there is room for
         * @param quality its qualities, or as many of them as there is room for ({@link #quality})
         * @param tells what it may tell of, in this order: GROUP and ADDED only for a channel that is in a group or new
         */
        String badge(String country, String language, String kind, String quality, int[] tells) {
            StringBuilder out = new StringBuilder();
            int before = 0;
            for (int of : tells) {
                String what = of == PLACE ? country : of == LANGUAGE ? language : of == KIND ? kind : of == QUALITY ? quality
                        : of == LOCK ? locked ? "🔒" : "" : of == STREAMS ? streams > 1 ? "📡 " + streams : which.isEmpty() ? "" : "📡 " + which : words(of, "");
                if (what.isEmpty()) continue;
                if (before != 0) out.append(flagAndName(before, of) ? " " : (before & ICONS) != 0 && (of & ICONS) != 0 ? GAP : GAP + ArrowText.RULE + GAP);
                out.append(what);
                before = of;
            }
            return out.toString();
        }

        /** {@link #line(int[])} in the usual order. */
        String line(int tells) {
            return line(usual(tells));
        }

        /** What is under the name, nothing that isn't chosen (owner, 2026-12-30: "always controlled by the channel / guide details"). */
        String line(int[] tells) {
            return line(!stream.isEmpty() ? stream : streams > 1 ? I18n.f("%d streams", streams) : "", tells);
        }

        private String line(String stream, int[] tells) {
            StringBuilder out = new StringBuilder();
            int before = 0;
            for (int of : tells) {
                String what = words(of, stream);
                if (what.isEmpty()) continue;
                (flagAndName(before, of) ? out.append(' ') : sep(out)).append(what);
                before = of;
            }
            return out.toString();
        }

        /** A detail as the line under a name has it. */
        private String words(int of, String stream) {
            switch (of) {
                case FLAG: return flag();
                case PLACE: return country();
                case LANGUAGE: return language(true);
                case KIND: return kind;
                case STREAMS: return stream;
                case QUALITY: return quality;
                case LOCK: return locked ? lockedText() : "";
                case GROUP: return "📁";
                case ADDED: return "🆕";
                default: throw new IllegalArgumentException(String.valueOf(of));
            }
        }

        /** A flag right beside its country's name belongs to it: nothing is between them. */
        private static boolean flagAndName(int one, int next) {
            return (one | next) == (FLAG | PLACE);
        }

        /**
         * The languages it is in, by name (owner, 2026-12-30: "display the actual language", never a code): "English / Spanish",
         * or the first and how many more ("English +1") for a badge with no room for all.
         */
        String language(boolean all) {
            StringBuilder out = new StringBuilder();
            int more = 0;
            for (String code : languages) {
                String name = I18n.languageName(code);
                if (name.isEmpty()) continue;
                if (out.length() == 0 || all) out.append(out.length() > 0 ? BETWEEN : "").append(name);
                else more++;
            }
            return more > 0 ? out.append(" +").append(more).toString() : out.toString();
        }

        /** All qualities it comes in, or the best and how many more ("2160p +4") for a badge that would take the name's room. */
        String quality(boolean all) {
            int more = all ? 0 : quality.split(BETWEEN).length - 1;
            return more == 0 ? quality : quality.substring(0, quality.indexOf(BETWEEN)) + " +" + more;
        }

        /** Its flag and its country's name are details of their own (owner, 2026-12-30: "separate the Country Name and Flag"). */
        String flag() {
            return place.substring(0, Math.max(0, place.indexOf(' ')));
        }

        String country() {
            return place.substring(place.indexOf(' ') + 1);
        }

        /** Two parts of a badge with the thin line between them, or the one there is. */
        static String beside(String a, String b) {
            return a.isEmpty() ? b : b.isEmpty() ? a : a + GAP + ArrowText.RULE + GAP + b;
        }

        static final String GAP = "  ";
    }

    private volatile MetaCache metaCache;

    /**
     * The streams to choose from and to count: without the ones that failed, when those are hidden. All of them
     * when nothing would be left.
     *
     * @param keep one that stays in any case, such as the one playing, or -1
     */
    List<Integer> streams(int keep) {
        List<Integer> all = new ArrayList<>(), left = new ArrayList<>();
        for (int i = 0; i < sources.size(); i++) {
            all.add(i);
            if (sources.size() > 1 && hidden.test(this, i)) {
                if (i == keep) left.add(i);
            } else {
                left.add(i);
            }
        }
        return left.isEmpty() || left.size() == 1 && left.get(0) == keep && hidden.test(this, keep) ? all : left;
    }

    /**
     * The number a stream has in a list of some of them: its place among the ones to choose from and the ones
     * listed, in the channel's order, so no two rows share a number (the list can have streams that are hidden
     * otherwise: the one playing, or the only ones left when the others play in other panes).
     */
    static int streamNumberAmong(java.util.Collection<Integer> numbered, int stream) {
        int before = 0;
        for (int i : numbered) if (i < stream) before++;
        return before + 1;
    }

    /** The streams a list of some of them numbers ({@link #streamNumberAmong}): worked out once for the whole list. */
    java.util.SortedSet<Integer> streamsNumbered(List<Integer> listed) {
        java.util.TreeSet<Integer> all = new java.util.TreeSet<>(streams(-1));
        all.addAll(listed);
        return all;
    }

    /** "Stream 2 of 5", among the ones to choose from. */
    String streamNumber(int stream) {
        return streamNumber(streams(stream), stream);
    }

    private static String streamNumber(java.util.Collection<Integer> among, int stream) {
        return I18n.f("Stream %d of %d", streamNumberAmong(among, stream), among.size());
    }

    /** The same in a badge: "2 / 5", or nothing for a channel's only stream. */
    String streamPlace(int stream) {
        return streamPlace(streams(stream), stream);
    }

    private static String streamPlace(java.util.Collection<Integer> among, int stream) {
        return among.size() < 2 || !among.contains(stream) ? "" : streamNumberAmong(among, stream) + " / " + among.size();
    }

    /** Bitmask of hidden streams for channels with up to 64 streams; 0 when no streams can be hidden. */
    private long hiddenMask(Hidden h, int n) {
        if (n <= 1 || h == NONE) return 0L;
        long mask = 0L;
        for (int i = 0; i < n; i++) {
            if (h.test(this, i)) mask |= 1L << i;
        }
        return mask;
    }

    /** The line under the name in lists: what the channel has to offer, the same whatever filters are in use (owner). */
    public String meta() {
        return told().value;
    }

    /** The same for a row of a list, in its two places. */
    Row row() {
        return told().row;
    }

    /**
     * The same for a row of a group that has other streams of this channel too: with Hide streams that failed on, two that failed
     * had the same number, each being counted without the other (found by the review of 2026-12-30).
     *
     * @param urls the addresses of the streams the group has ({@link #severalStreams})
     */
    Row rowBeside(java.util.Set<String> urls) {
        int at = groupStream();
        if (at < 0 || hidden == NONE) return row();
        List<Integer> listed = new ArrayList<>();
        for (int i = 0; i < sources.size(); i++) if (urls.contains(sources.get(i).url)) listed.add(i);
        java.util.Set<Integer> numbered = streamsNumbered(listed);
        return numbered.size() == streams(at).size() ? row() : rowOfStream(at, numbered); // the same ones: the row is kept already
    }

    /** The row of one of its streams, numbered among these. */
    private Row rowOfStream(int stream, java.util.Collection<Integer> among) {
        Source s = sources.get(stream);
        StringBuilder line = new StringBuilder();
        if (sources.size() > 1) sep(line).append(streamNumber(among, stream));
        if (s.label != null && !s.label.isEmpty() && !s.label.equals(name)) sep(line).append(s.label);
        return new Row(place().toString(), line.toString(), streamPlace(among, stream), languages, kind(), s.geoBlocked, 1, s.quality == null ? "" : s.quality);
    }

    private MetaCache told() {
        int n = sources.size();
        Hidden h = hidden;
        boolean cacheable = n <= 64 || h == NONE;
        long mask = cacheable ? hiddenMask(h, n) : 0L;
        int i18n = I18n.version();
        if (cacheable) {
            MetaCache m = metaCache;
            if (m != null && m.i18n == i18n && m.sourceCount == n && m.hiddenMask == mask
                    && java.util.Objects.equals(m.country, country)
                    && java.util.Objects.equals(m.countryName, countryName)
                    && java.util.Objects.equals(m.tags, tags)) {
                return m;
            }
        }
        String value;
        Row row;
        int gs = groupStream();
        if (gs >= 0 && gs < n) {
            value = meta(gs);
            row = rowOfStream(gs, streams(gs));
        } else {
            StringBuilder sb = about();
            List<Integer> streams = streams(-1);
            if (streams.size() > 1) sep(sb).append(I18n.f("%d streams", streams.size()));
            String qualities = qualities(streams);
            if (!qualities.isEmpty()) sep(sb).append(qualities);
            boolean locked = !streams.isEmpty();
            for (int i : streams) locked &= sources.get(i).geoBlocked;
            value = locked(sb, locked);
            row = new Row(place().toString(), "", "", languages, kind(), locked, streams.size(), qualities);
        }
        MetaCache now = new MetaCache(i18n, n, mask, country, countryName, tags, value, row);
        if (cacheable) metaCache = now;
        return now;
    }

    /** {@link #guideLine(int[])} in the usual order. */
    String guideLine(int tells) {
        return guideLine(Row.usual(tells));
    }

    /** The line under a name in the Guide, where rows have no badge: {@link #meta()}, of what is chosen (Settings, Guide details). */
    String guideLine(int[] tells) {
        Row row = row();
        int at = groupStream();
        String stream;
        if (at < 0 || at >= sources.size()) {
            int n = streams(-1).size();
            stream = n > 1 ? I18n.f("%d streams", n) : "";
        } else {
            String label = sources.get(at).label;
            boolean own = label != null && !label.isEmpty() && !label.equals(name);
            stream = sources.size() > 1 ? streamNumber(at) + KINDS + (own ? label : name) : own ? label : "";
        }
        return row.line(stream, tells);
    }

    /** The line under the name while it plays: only what is true of the stream on screen. */
    String meta(int stream) {
        if (stream < 0 || stream >= sources.size()) return locked(about(), allGeoBlocked());
        Source s = sources.get(stream);
        StringBuilder sb = about();
        if (sources.size() > 1) return sep(sb).append(streamLabel(stream)).toString();
        if (s.label != null && !s.label.isEmpty() && !s.label.equals(name)) sep(sb).append(s.label);
        if (s.quality != null && !s.quality.isEmpty()) sep(sb).append(s.quality);
        return locked(sb, s.geoBlocked);
    }

    /**
     * What the panel under the preview tells besides its name, its place and quality (owner, 2026-12-30: "show the quality badge
     * instead" of the category): of a stream its own quality, of a channel with none chosen (-1) all that its streams come in.
     */
    Row inCard(int stream) {
        String quality = stream < 0 || stream >= sources.size() ? qualities() : sources.get(stream).quality;
        return new Row(place().toString(), "", "", new String[0], "", false, 1, quality == null ? "" : quality);
    }

    /**
     * The playback overlay already shows quality, source number and region restrictions in badges. With several
     * streams it always names the one on screen, as Switch stream does, even when that is the channel's own name.
     */
    String playbackDescription(int stream) {
        StringBuilder sb = about();
        if (stream >= 0 && stream < sources.size() && sources.size() > 1) {
            String label = sources.get(stream).label;
            sep(sb).append(label == null || label.isEmpty() ? name : label); // the badge shows its number
        } else if (stream >= 0 && stream < sources.size()) {
            String label = sources.get(stream).label;
            if (label != null && !label.isEmpty() && !label.equals(name)) sep(sb).append(label);
        }
        return sb.toString();
    }

    private StringBuilder about() {
        StringBuilder sb = place();
        String kind = kind();
        if (!kind.isEmpty()) sep(sb).append(kind);
        return sb;
    }

    private StringBuilder place() {
        StringBuilder sb = new StringBuilder();
        if (!countryName.isEmpty()) sb.append(Util.flag(country)).append(' ').append(I18n.country(country, countryName));
        return sb;
    }

    /** Its categories or genres: "Documentary / Nature". */
    private String kind() {
        // Channels saved by older versions have commas between their categories.
        return tags.isEmpty() ? "" : radio && !Customs.isOwn(id) ? genres(tags) : tags.replace(", ", BETWEEN);
    }

    /**
     * A station's genres as they show: each starts with a capital ("Arts / Classical"; owner, 2026-12-28:
     * "capitalize the music genres that appear in the radio descriptions"). The radio directory writes them small,
     * and so they are kept and searched. Your own stations have their own words, left as they are.
     */
    static String genres(String tags) {
        StringBuilder out = new StringBuilder(tags.length());
        for (String genre : tags.replace(", ", BETWEEN).split(java.util.regex.Pattern.quote(BETWEEN))) {
            if (out.length() > 0) out.append(BETWEEN);
            out.append(I18n.capital(genre));
        }
        return out.toString();
    }

    private static String locked(StringBuilder sb, boolean locked) {
        if (locked) sep(sb).append(lockedText());
        return sb.toString();
    }

    /** The mark of a stream that works only in some countries. */
    static String lockedText() {
        return "🔒 " + I18n.t("region-locked");
    }

    /**
     * A stream among the channel's others, as Switch stream shows it: "Stream 2 of 5  ·  West  ·  720p". The
     * number tells it apart, so its site is left out.
     */
    String streamLabel(int stream) {
        stream = Math.min(stream, sources.size() - 1);
        return locked(new StringBuilder(streamNumber(stream)).append(KINDS).append(nameAndQuality(stream)), sources.get(stream).geoBlocked);
    }

    /** What sets a stream apart from the channel's others: its title or edition, quality and, if need be, its site. */
    String streamDescription(int stream) {
        return locked(new StringBuilder(streamText(stream)), sources.get(stream).geoBlocked);
    }

    /** Between several values of one kind, such as categories. */
    static final String BETWEEN = " / ";

    /** Values cut short right after one of them, or a few letters into the next, end with it: "News…", not "News /…" or "News / Mo…". */
    static String neatCut(String cut) {
        int end = cut.length() - 1;
        if (end < 0 || cut.charAt(end) != '…') return cut;
        int last = cut.lastIndexOf(BETWEEN);
        if (last > 0 && end - last - BETWEEN.length() < 4) end = last;
        while (end > 0 && BETWEEN.indexOf(cut.charAt(end - 1)) >= 0) end--;
        return cut.substring(0, end) + "…";
    }

    /** Every quality its streams come in, best first: "1080p / 720p". */
    String qualities() {
        return qualities(streams(-1));
    }

    private String qualities(List<Integer> streams) {
        List<String> all = new ArrayList<>();
        for (int i : streams) {
            String quality = sources.get(i).quality;
            if (quality != null && !quality.isEmpty() && !all.contains(quality)) all.add(quality);
        }
        if (all.size() > 1) Collections.sort(all, (a, b) -> Integer.compare(lines(b), lines(a)));
        return String.join(BETWEEN, all);
    }

    /** The choices of the Quality filter (owner, 2026-12-31), best first: 4K, 1080p or better, 720p or better, below 720p. */
    static final String[] QUALITIES = {"2160", "1080", "720", "below"};

    /** Whether a picture of this many lines is one of {@link #QUALITIES}; one whose quality the lists don't tell (0) is none. */
    static boolean inQuality(int lines, String choice) {
        return choice.equals("below") ? lines > 0 && lines < 720 : lines >= Integer.parseInt(choice);
    }

    /** Whether one of its streams is in that quality; one tied to a stream (in the Guide, whose row plays that one) goes by it. */
    boolean inQuality(String choice) {
        int stream = groupStream();
        if (stream >= 0) return inQuality(sources.get(stream), choice);
        for (Source s : sources) if (inQuality(s, choice)) return true;
        return false;
    }

    private static boolean inQuality(Source s, String choice) {
        return s.quality != null && inQuality(lines(s.quality), choice);
    }

    /** "1080i" → 1080. */
    static int lines(String quality) {
        int n = 0;
        for (int i = 0; i < quality.length() && Character.isDigit(quality.charAt(i)); i++) n = n * 10 + quality.charAt(i) - '0';
        return n;
    }

    /** Between different kinds of information ("News  ·  1080p"); values of one kind have {@link #BETWEEN}. */
    static final String KINDS = "  ·  ";

    /** The same where room is short: the readings in a corner of the picture, a count beside a title. */
    static final String KINDS_TIGHT = " · ";

    /** Ready for the next kind of information. */
    static StringBuilder sep(StringBuilder sb) {
        return sep(sb, KINDS);
    }

    static StringBuilder sep(StringBuilder sb, String between) {
        if (sb.length() > 0) sb.append(between);
        return sb;
    }

    /** With the stream it is tied to, as groups and multi-view keep it. */
    JSONObject toJsonWithStream() throws JSONException {
        return toJson().putOpt("stream", groupStream);
    }

    static Channel fromJsonWithStream(JSONObject o) throws JSONException {
        return fromJson(o).withStream(Util.optNull(o, "stream"));
    }

    /** The address of its first stream, or null: a favorite of an older version can have none. */
    String url() {
        return sources.isEmpty() ? null : sources.get(0).url;
    }

    /** A saved list of channels; entries that can't be read are left out. */
    static List<Channel> listFromJson(String json) {
        JSONArray a = Util.array(json);
        List<Channel> out = new ArrayList<>(a.length());
        for (int i = 0; i < a.length(); i++) {
            try {
                out.add(fromJson(a.getJSONObject(i)));
            } catch (JSONException ignored) {
            }
        }
        return out;
    }

    static String listToJson(Iterable<Channel> channels) {
        JSONArray a = new JSONArray();
        try {
            for (Channel c : channels) a.put(c.toJson());
        } catch (JSONException ignored) {
        }
        return a.toString();
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("radio", radio);
        o.put("id", id);
        o.put("name", name);
        o.put("country", country);
        o.put("countryName", countryName);
        o.put("tags", tags);
        if (logo != null) o.put("logo", logo);
        if (languages.length > 0) {
            JSONArray la = new JSONArray();
            for (String l : languages) la.put(l);
            o.put("langs", la);
        }
        JSONArray a = new JSONArray();
        for (Source s : sources) a.put(s.toJson());
        o.put("sources", a);
        return o;
    }

    public static Channel fromJson(JSONObject o) throws JSONException {
        String id = Util.opt(o, "id");
        JSONArray a = o.optJSONArray("sources");
        if (Customs.isOwn(id) && id.indexOf(':', 7) >= 0 && a != null && a.length() > 0) {
            String url = Util.opt(a.getJSONObject(0), "url");
            if (!url.isEmpty()) id = Customs.streamId(url);
        }
        Channel c = new Channel(o.optBoolean("radio"), id, Util.opt(o, "name"));
        c.country = Util.opt(o, "country");
        c.countryName = Util.opt(o, "countryName");
        c.tags = Util.opt(o, "tags");
        if (!c.radio && !Customs.isOwn(id)) c.tags = I18n.savedCategories(c.tags); // your own channels have their own words
        c.logo = Util.optNull(o, "logo");
        JSONArray la = o.optJSONArray("langs");
        if (la != null && la.length() > 0) {
            c.languages = new String[la.length()];
            for (int i = 0; i < la.length(); i++) c.languages[i] = la.optString(i);
        }
        if (a != null) for (int i = 0; i < a.length(); i++) c.sources.add(Source.fromJson(a.getJSONObject(i)));
        return c;
    }
}
