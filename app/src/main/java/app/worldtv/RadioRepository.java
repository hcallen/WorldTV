package app.worldtv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Internet radio from the free, community-run radio-browser.info directory. */
final class RadioRepository {
    private static final String[] HOSTS = {
            "https://all.api.radio-browser.info",
            "https://de1.api.radio-browser.info",
            "https://fi1.api.radio-browser.info",
            "https://de2.api.radio-browser.info",
    };
    private static final String FILTER = "hidebroken=true&order=clickcount&reverse=true";

    /** Where lists are kept between starts (see {@link #saved}); null to keep them in memory only. */
    private final File dir;
    private final String[] hosts;

    RadioRepository() {
        this(null);
    }

    RadioRepository(File dir) {
        this(dir, HOSTS);
    }

    /** @param hosts the directory's servers, tried in turn */
    RadioRepository(File dir, String... hosts) {
        this.dir = dir;
        this.hosts = hosts;
    }

    /** The countries as the directory names them (as kept on disk), and as the menu names them (named()). */
    private volatile List<Group> directoryCountries, countries;
    /** The TV catalog's country names that countries were named with: named again once those arrive. */
    private Map<String, String> namedWith;
    private volatile List<Channel> popular;
    // Station lists are kept for the countries and languages used most recently, not all of them: the cache
    // otherwise lives for a day. A country can hold a few dozen stations or many thousands, so countries are
    // limited by their stations in all. Tests look at what is kept.
    static final int MAX_COUNTRY_STATIONS = 20_000;
    final Map<String, List<Channel>> byCountry = Util.recentLists(MAX_COUNTRY_STATIONS);
    final Map<String, List<Channel>> byLanguage = Util.recent(8);
    /**
     * Searches worldwide whose stations all arrived, for a while: a new genre or language is applied to them here, not
     * by downloading every page again. In memory only, limited by their stations in all.
     */
    static final int MAX_SEARCH_STATIONS = 10_000;
    final Map<String, List<Channel>> searches = Util.recentLists(MAX_SEARCH_STATIONS);

    private volatile int hostIndex = 0;
    private volatile long maxAgeMs = 24L * 60 * 60 * 1000;
    /**
     * When each list in memory was downloaded (by its key on disk, see {@link #saved}): each is due by itself, so
     * one list due doesn't make the others be read again. Only lists still in memory have theirs.
     */
    final Map<String, Long> fetched = new java.util.concurrent.ConcurrentHashMap<>();
    /** What time it is, for how old the lists are; tests set their own. */
    java.util.function.LongSupplier clock = System::currentTimeMillis;

    /** How long downloaded station lists are kept before being fetched again (Settings, Refresh lists). */
    void setMaxAge(long ms) {
        maxAgeMs = ms;
    }

    /**
     * Whether the list kept in memory under this key is younger than the refresh interval. Once it isn't, the next
     * request reads it from disk while that is still fresh, or downloads it afresh.
     */
    private boolean fresh(String key) {
        Long at = fetched.get(key);
        return at != null && Util.fresh(at, clock.getAsLong(), maxAgeMs);
    }

    /** The countries in memory, named as the menu names them now; null until loaded, or when due. */
    List<Group> cachedCountries() {
        List<Group> found = directoryCountries;
        return found != null && fresh(COUNTRIES) ? named(found) : null;
    }

    /**
     * The countries named in the menu language here, not on disk: that can change before the next start. In English
     * they take the TV catalog's names, so they are named again once those arrive (the TV list may load later).
     */
    private synchronized List<Group> named(List<Group> found) {
        Map<String, String> names = I18n.catalogNames();
        if (found == directoryCountries && countries != null && (names == namedWith || names.equals(namedWith))) {
            namedWith = names;
            return countries;
        }
        List<Group> out = new ArrayList<>(found.size());
        for (Group g : found) out.add(new Group(Group.COUNTRY, g.id, Util.flag(g.id) + "  " + I18n.country(g.id, g.label), g.count));
        Collections.sort(out, (x, y) -> I18n.compare(x.name(), y.name()));
        directoryCountries = found;
        namedWith = names;
        countries = out;
        return out;
    }

    /**
     * Refresh stations, and Settings, Refresh lists now: every list is due, also the ones on disk (their time is 0,
     * see {@link #saved}). Each is kept until its download replaces it, for when there is none to be had.
     */
    synchronized void makeDue() {
        fetched.clear();
        File[] kept = dir != null ? dir.listFiles((d, name) -> name.endsWith(".bin")) : null;
        if (kept != null) for (File f : kept) //noinspection ResultOfMethodCallIgnored
            f.setLastModified(0);
    }

    /** The countries with stations; older ones when they are due and can't be had ({@link #cachedCountries} is null then). */
    List<Group> countries() throws IOException {
        List<Group> c = cachedCountries();
        if (c != null) return c;
        List<Group> found = saved(COUNTRIES, RadioRepository::readCountries, false);
        if (found == null) {
            try {
                List<Group> downloaded = found = fetchCountries();
                save(COUNTRIES, true, out -> {
                    out.writeInt(downloaded.size());
                    for (Group g : downloaded) {
                        out.writeUTF(g.id);
                        out.writeUTF(g.label);
                        out.writeInt(g.count);
                    }
                });
            } catch (IOException e) {
                found = older(e, directoryCountries, COUNTRIES, RadioRepository::readCountries);
            }
        }
        return named(found);
    }

    private static List<Group> readCountries(java.io.DataInputStream in) throws IOException {
        List<Group> l = new ArrayList<>();
        for (int n = in.readInt(); n > 0; n--) l.add(new Group(Group.COUNTRY, in.readUTF(), in.readUTF(), in.readInt()));
        return l;
    }

    /** The countries with stations, labelled with the directory's own (English) names. */
    private List<Group> fetchCountries() throws IOException {
        try {
            JSONArray a = new JSONArray(get("/json/countries?hidebroken=true"));
            List<Group> out = new ArrayList<>();
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                String code = Util.opt(o, "iso_3166_1");
                int count = o.optInt("stationcount");
                String name = Util.opt(o, "name").trim();
                if (code.length() != 2 || count <= 0 || name.isEmpty()) continue;
                out.add(new Group(Group.COUNTRY, code, name, count));
            }
            if (out.isEmpty()) throw new IOException("No countries from the radio directory"); // never in place of the ones there
            return out;
        } catch (JSONException e) {
            throw new IOException("Bad response from radio directory");
        }
    }

    // ------------------------------------------------------------------ lists kept between starts

    private static final String COUNTRIES = "countries";
    private static final int SAVED_FORMAT = 1;
    /**
     * Station lists kept on disk: the ones used most recently, as many as this and in all no more than
     * {@link #MAX_SAVED_BYTES} (a large country's list takes a few MB); the newest always stays.
     */
    static final int MAX_SAVED_LISTS = 6;
    static final long MAX_SAVED_BYTES = 16L * 1024 * 1024;
    private static final String LIST = "list-";

    private File file(String key) {
        return new File(dir, (key.equals(COUNTRIES) ? key : LIST + key.replaceAll("[^A-Za-z0-9]", "_")) + ".bin");
    }

    /**
     * A list kept on disk by an earlier start (or this one) while it is younger than the Refresh lists setting;
     * null when there is none, or it is due. Restarts (a new menu language, a sync or a restore) don't download
     * what was just downloaded.
     *
     * @param older also one that is due, which stays due
     */
    private <T> T saved(String key, DataFile.Parser<T> parser, boolean older) {
        if (dir == null) return null;
        File f = file(key);
        boolean madeDue = f.lastModified() <= 0; // by makeDue(), or there is none
        if (madeDue && !older) return null;
        long now = clock.getAsLong();
        long[] at = new long[1];
        try {
            T t = DataFile.read(f, SAVED_FORMAT, key, in -> {
                at[0] = in.readLong();
                if (!older && !Util.fresh(at[0], now, maxAgeMs)) throw new IOException("Due"); // not read any further
                return parser.read(in);
            });
            if (!older) fetched.put(key, at[0]); // due when it is due on disk, not a refresh interval from now
            //noinspection ResultOfMethodCallIgnored: the time of its last use, for {@link #prune}
            if (!madeDue) f.setLastModified(now);
            return t;
        } catch (IOException missingOrDue) {
            return null;
        }
    }

    /**
     * The list to go on with when its download failed: the one in memory, though due, or else the one on disk. It
     * stays due, so the next request asks for it again.
     *
     * @param failure why there is no new one: thrown when there is no older one either
     */
    private <T> T older(IOException failure, T inMemory, String key, DataFile.Parser<T> parser) throws IOException {
        T l = inMemory != null ? inMemory : saved(key, parser, true);
        if (l == null) throw failure;
        Diagnostics.log("A radio list couldn't be refreshed, the older one is used: " + failure);
        return l;
    }

    /**
     * Notes a list just downloaded, and keeps it for the next starts (when {@code keep}: not an empty one); one that
     * can't be kept is downloaded again then.
     */
    private void save(String key, boolean keep, DataFile.Body body) {
        long now = clock.getAsLong();
        fetched.put(key, now);
        if (dir == null || !keep) return;
        try {
            File f = file(key);
            DataFile.write(f, SAVED_FORMAT, key, out -> {
                out.writeLong(now);
                body.write(out);
            });
            //noinspection ResultOfMethodCallIgnored: the time of its last use, for {@link #prune}, as in saved()
            f.setLastModified(now);
        } catch (IOException e) {
            Diagnostics.log("A radio list couldn't be kept: " + e);
        }
        prune(now);
    }

    /** Drops the station lists used least recently beyond the limits, and writes a closed WorldTV left unfinished. */
    private static final Object PRUNING = new Object(); // not this: the screen asks for what is in memory

    private void prune(long now) {
        synchronized (PRUNING) {
            Util.trim(dir, f -> f.getName().startsWith(LIST) && f.getName().endsWith(".bin"),
                    MAX_SAVED_LISTS, MAX_SAVED_BYTES, MAX_SAVED_BYTES, now);
        }
    }

    private static List<Channel> readStations(java.io.DataInputStream in) throws IOException {
        Map<String, String> same = new HashMap<>(); // one copy of texts that repeat
        List<Channel> l = new ArrayList<>();
        for (int n = in.readInt(); n > 0; n--) {
            Channel c = DataFile.getChannel(in, true, same);
            c.tags = DataFile.get(in, same);
            c.genreMask = in.readInt();
            l.add(c);
        }
        return l;
    }

    private void saveStations(String key, List<Channel> l) {
        save(key, !l.isEmpty(), out -> {
            out.writeInt(l.size());
            for (Channel c : l) {
                DataFile.putChannel(out, c);
                DataFile.put(out, c.tags);
                out.writeInt(c.genreMask);
            }
        });
    }

    /**
     * Receives each page of stations as it arrives (only the new ones), so long lists show quickly.
     * Returns false to stop fetching, e.g. when the user has already moved on.
     */
    interface PageListener {
        boolean onPage(List<Channel> added);
    }

    static final int PAGE = 2000;

    /** Every station in a country, fetched in pages. Cached once complete. */
    List<Channel> byCountry(String code, PageListener listener) throws IOException {
        return stationList(byCountry, "country-", code, true, listener,
                page -> allPages("/json/stations/bycountrycodeexact/" + code + "?" + FILTER, page));
    }

    List<Channel> popular() throws IOException {
        List<Channel> l = fresh("popular") ? popular : null;
        if (l == null) l = saved("popular", RadioRepository::readStations, false);
        if (l == null) {
            try {
                saveStations("popular", l = stations("/json/stations/search?" + FILTER + "&limit=300"));
            } catch (IOException e) {
                l = older(e, popular, "popular", RadioRepository::readStations);
            }
        }
        popular = l;
        return l;
    }

    /** Popular stations worldwide in a broadcast language (ISO 639-1 code). Cached by language code. */
    List<Channel> byLanguage(String iso2) throws IOException {
        String key = iso2.toLowerCase(java.util.Locale.ROOT);
        return stationList(byLanguage, "language-", key, true, null, page -> stations(popularIn(key, 200)));
    }

    /** Many more of the popular stations worldwide ("any") or in a language: enough that few countries have none. */
    List<Channel> widely(String iso2) throws IOException {
        String key = iso2.toLowerCase(java.util.Locale.ROOT);
        return stationList(byLanguage, "language-", key + "-widely", true, null, page -> stations(popularIn(key, PAGE)));
    }

    private static String popularIn(String language, int limit) throws IOException {
        String english = language.equals("any") ? "" : new java.util.Locale(language).getDisplayLanguage(java.util.Locale.ENGLISH)
                .toLowerCase(java.util.Locale.ROOT);
        return "/json/stations/search?" + (english.isEmpty() ? "" : "language=" + URLEncoder.encode(english, "UTF-8") + "&")
                + FILTER + "&limit=" + limit;
    }

    /** Every station whose name matches, fetched in pages. Kept for a while once complete, in memory only. */
    List<Channel> search(String q, PageListener listener) throws IOException {
        return stationList(searches, "search:", q, false, listener,
                page -> allPages("/json/stations/search?name=" + URLEncoder.encode(q, "UTF-8") + "&" + FILTER, page));
    }

    private interface Fetch {
        /** @param listener gets each page as it arrives, when the list comes in pages */
        List<Channel> get(PageListener listener) throws IOException;
    }

    /**
     * A list of stations, kept in {@code kept} by its id and noted by {@code prefix + id}: from memory while it is
     * fresh, otherwise from disk while that is (when {@code onDisk}), otherwise fetched and kept. When it can't be
     * fetched, the older list is used ({@link #older}), unless part of the new one was already shown.
     *
     * @param listener gets a kept list in one go, and may stop it as it stops a download; or null
     */
    private List<Channel> stationList(Map<String, List<Channel>> kept, String prefix, String id, boolean onDisk,
                                      PageListener listener, Fetch fetch) throws IOException {
        String key = prefix + id;
        List<Channel> l = fresh(key) ? kept.get(id) : null;
        if (l == null && onDisk && (l = saved(key, RadioRepository::readStations, false)) != null) keep(kept, prefix, id, l);
        if (l != null) {
            if (listener != null) tell(listener, l);
            return l;
        }
        boolean[] shown = {false};
        try {
            l = fetch.get(added -> {
                shown[0] = true;
                return listener.onPage(added);
            });
            if (onDisk) saveStations(key, l);
            else fetched.put(key, clock.getAsLong());
        } catch (IOException e) {
            if (shown[0]) throw e; // also when the listener stopped it
            l = older(e, kept.get(id), key, RadioRepository::readStations);
            if (listener != null) tell(listener, l);
        }
        keep(kept, prefix, id, l);
        return l;
    }

    /**
     * Keeps a list in memory. The times of the lists this leaves out go too: only theirs, not that of a list another
     * thread has just noted and is about to keep.
     */
    private void keep(Map<String, List<Channel>> kept, String prefix, String id, List<Channel> l) {
        List<String> had;
        synchronized (kept) {
            had = new ArrayList<>(kept.keySet());
        }
        kept.put(id, l);
        for (String k : had) if (!kept.containsKey(k)) fetched.remove(prefix + k);
    }

    /** Hands stations to the listener; it may stop them there (the viewer moved on). */
    private static void tell(PageListener listener, List<Channel> stations) throws IOException {
        if (!listener.onPage(stations)) throw new IOException("Cancelled");
    }

    /** Fetches a station query page by page until the directory runs out, reporting each page. */
    private List<Channel> allPages(String path, PageListener listener) throws IOException {
        List<Channel> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Map<String, String> same = new java.util.HashMap<>();
        for (int offset = 0; ; offset += PAGE) {
            JSONArray a = fetchArray(path + "&offset=" + offset + "&limit=" + PAGE);
            List<Channel> added = stations(a, seen, same);
            out.addAll(added);
            tell(listener, added);
            if (a.length() < PAGE) return out;
        }
    }

    private List<Channel> stations(String path) throws IOException {
        return stations(fetchArray(path), new HashSet<>(), new java.util.HashMap<>());
    }

    /**
     * The stations of one reply that weren't seen before (the directory lists some links more than once).
     *
     * @param same texts already read: thousands of stations repeat the same country, tags and sound quality,
     *             and share one copy of each
     */
    static List<Channel> stations(JSONArray a, Set<String> seen, Map<String, String> same) {
        List<Channel> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            Channel c = station(a.optJSONObject(i), same);
            if (c != null && seen.add(c.sources.get(0).url)) out.add(c);
        }
        return out;
    }

    private JSONArray fetchArray(String path) throws IOException {
        try {
            return new JSONArray(get(path));
        } catch (JSONException e) {
            throw new IOException("Bad response from radio directory");
        }
    }

    private static Channel station(JSONObject o, Map<String, String> same) {
        if (o == null) return null;
        String uuid = Util.opt(o, "stationuuid");
        String name = Util.opt(o, "name").trim();
        String url = Util.opt(o, "url_resolved");
        if (url.isEmpty()) url = Util.opt(o, "url");
        if (uuid.isEmpty() || name.isEmpty() || url.isEmpty()) return null;
        Channel c = new Channel(true, uuid, name);
        c.country = DataFile.same(same, Util.opt(o, "countrycode"));
        c.countryName = DataFile.same(same, Util.opt(o, "country"));
        c.logo = Util.optNull(o, "favicon");
        StringBuilder tags = new StringBuilder();
        int n = 0;
        String rawTags = Util.opt(o, "tags");
        for (String t : rawTags.split(",")) {
            t = t.trim();
            if (t.isEmpty()) continue;
            if (tags.length() > 0) tags.append(Channel.BETWEEN);
            tags.append(t);
            if (++n == 2) break;
        }
        c.tags = DataFile.same(same, tags.toString());
        c.genreMask = RadioGenres.classify(rawTags);
        Set<String> langs = new java.util.LinkedHashSet<>();
        for (String lc : Util.opt(o, "languagecodes").split(",")) {
            String iso2 = TvRepository.toIso2Language(lc);
            if (iso2 != null) langs.add(DataFile.same(same, iso2));
        }
        if (langs.isEmpty()) {
            for (String ln : Util.opt(o, "language").split(",")) {
                String iso2 = langNameToIso2(ln);
                if (iso2 != null) langs.add(DataFile.same(same, iso2));
            }
        }
        if (!langs.isEmpty()) c.languages = langs.toArray(new String[0]);
        int bitrate = o.optInt("bitrate");
        String codec = Util.opt(o, "codec");
        String quality = bitrate > 0 ? (codec.isEmpty() ? "" : codec + " ") + bitrate + " kbps" : null;
        c.sources.add(new Channel.Source(url, null, null, DataFile.same(same, quality), null, false));
        return c;
    }

    private static volatile Map<String, String> langNameMap;

    static String langNameToIso2(String name) {
        if (name == null) return null;
        String n = name.trim().toLowerCase(java.util.Locale.ROOT);
        if (n.isEmpty()) return null;
        Map<String, String> m = langNameMap;
        if (m == null) {
            m = new HashMap<>(256);
            for (String iso2 : java.util.Locale.getISOLanguages()) {
                String norm = TvRepository.normalizeIso2(iso2);
                String en = new java.util.Locale(norm).getDisplayLanguage(java.util.Locale.ENGLISH)
                        .toLowerCase(java.util.Locale.ROOT);
                if (!en.isEmpty()) m.put(en, norm);
            }
            m.put("mandarin", "zh");
            m.put("cantonese", "zh");
            m.put("farsi", "fa");
            m.put("indonesian", "id");
            m.put("hebrew", "he");
            langNameMap = m;
        }
        return m.get(n);
    }

    private String get(String path) throws IOException {
        IOException last = null;
        for (int i = 0; i < hosts.length; i++) {
            int h = (hostIndex + i) % hosts.length;
            try {
                String s = Http.getString(hosts[h] + path);
                hostIndex = h;
                return s;
            } catch (IOException e) {
                last = e;
            }
        }
        throw last != null ? last : new IOException("Radio directory unreachable");
    }
}
