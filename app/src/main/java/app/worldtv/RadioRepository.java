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
        RadioNames.keepIn(dir == null ? null : new File(dir, NAMES));
    }

    /** The countries as the directory names them (as kept on disk), and as the menu names them (named()). */
    private volatile List<Group> directoryCountries, countries;
    /** The TV catalog's country names that countries were named with: named again once those arrive. */
    private Map<String, String> namedWith;
    private volatile List<Channel> popular;
    // Station lists are kept for the countries, languages and genres used most recently, not all of them: the cache
    // otherwise lives for a day. One can hold a few dozen stations or many thousands, so they are limited by their
    // stations in all. Tests look at what is kept.
    static final int MAX_COUNTRY_STATIONS = 20_000;
    final Map<String, List<Channel>> byCountry = Util.recentLists(MAX_COUNTRY_STATIONS);
    /** Lists worldwide: a language's ("de"), its most popular ("de-widely") and a genre's ("genre-metal"). */
    static final int MAX_WORLDWIDE_STATIONS = 10_000;
    final Map<String, List<Channel>> worldwide = Util.recentLists(MAX_WORLDWIDE_STATIONS);
    /** As they are noted; not "language-", under which older versions kept only a language's 200 most popular. */
    private static final String WORLDWIDE = "worldwide-";
    /**
     * Searches worldwide whose stations all arrived, for a while: a new genre or language is applied to them here, not
     * by downloading every page again. In memory only, limited by their stations in all; one with more than that by
     * itself (a single common letter finds tens of thousands) isn't kept, so it is let go of with its list.
     */
    static final int MAX_SEARCH_STATIONS = 10_000;
    final Map<String, List<Channel>> searches = Util.recentLists(MAX_SEARCH_STATIONS);

    private volatile int hostIndex = 0;
    private volatile long maxAgeMs = Util.DAY_MS;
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

    /**
     * When the stations were last updated: their countries downloaded (what Refresh stations downloads again, and what
     * a station list is found with); 0 when never.
     */
    long updatedAt() {
        return updatedAt.get();
    }

    /**
     * Reads when the countries were last downloaded from those saved, for {@link #updatedAt} before they are read or
     * downloaded: once, away from the UI thread (it reads the file through).
     */
    void readUpdatedAt() {
        if (dir == null) return;
        try {
            updated(DataFile.read(file(COUNTRIES), SAVED_FORMAT, COUNTRIES, in -> {
                long saved = in.readLong();
                readCountries(in); // all of it: what follows it is checked
                return saved;
            }));
        } catch (IOException none) {
            // none saved yet
        }
    }

    /** The countries were downloaded at this time, or found saved from it: only ever later, whichever comes first. */
    private void updated(long at) {
        updatedAt.accumulateAndGet(at, Math::max);
    }

    /** When the countries were last downloaded; 0 until known. Making them due leaves it as it is. */
    private final java.util.concurrent.atomic.AtomicLong updatedAt = new java.util.concurrent.atomic.AtomicLong();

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
        madeDue.incrementAndGet(); // an ask under way when it came doesn't count for it
        all = new java.lang.ref.WeakReference<>(null);
        fetched.clear();
        addedFailedAt = Long.MIN_VALUE / 2; // asked for: tried again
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
    /** What streams told of their names ({@link RadioNames}). Not a ".bin": Refresh leaves it, and so does prune(). */
    private static final String NAMES = "station-names.dat";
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
        int due = madeDue.get();
        boolean isDue = f.lastModified() <= 0; // by makeDue(), or there is none
        if (isDue && !older) return null;
        long now = clock.getAsLong();
        long[] at = new long[1];
        try {
            T t = DataFile.read(f, SAVED_FORMAT, key, in -> {
                at[0] = in.readLong();
                if (!older && !Util.fresh(at[0], now, maxAgeMs)) throw new IOException("Due"); // not read any further
                return parser.read(in);
            });
            if (key.equals(COUNTRIES)) updated(at[0]);
            synchronized (this) { // makeDue() comes before these or after them, never in between
                if (due == madeDue.get()) { // else Refresh, while it was read: it stays due, in memory and on disk
                    if (!older) fetched.put(key, at[0]); // due when it is due on disk, not a refresh interval from now
                    //noinspection ResultOfMethodCallIgnored: the time of its last use, for {@link #prune}
                    if (!isDue) f.setLastModified(now);
                }
            }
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
        if (key.equals(COUNTRIES)) updated(now);
        if (dir == null || !keep) return;
        // Dated by the time of its last use, for {@link #prune}, as in saved().
        writeDated(file(key), SAVED_FORMAT, key, now, out -> {
            out.writeLong(now);
            body.write(out);
        }, "A radio list");
        prune(now);
    }

    /** Writes one of its files and dates it; false when it couldn't be (logged as what it is). */
    private static boolean writeDated(File f, int format, String tag, long at, DataFile.Body body, String what) {
        try {
            DataFile.write(f, format, tag, body);
            //noinspection ResultOfMethodCallIgnored: only a date
            f.setLastModified(at);
            return true;
        } catch (IOException e) {
            Diagnostics.log(what + " couldn't be kept: " + e);
            return false;
        }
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
        return RadioNames.named(l); // a list kept from before streams were asked for their names
    }

    /** A list of stations as {@link #readStations} reads it: the saved lists' and the new stations' kept. */
    private static void writeStations(java.io.DataOutputStream out, List<Channel> l) throws IOException {
        out.writeInt(l.size());
        for (Channel c : l) {
            DataFile.putChannel(out, c);
            DataFile.put(out, c.tags);
            out.writeInt(c.genreMask);
        }
    }

    private void saveStations(String key, List<Channel> l) {
        save(key, !l.isEmpty(), out -> writeStations(out, l));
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

    /** Every station worldwide in a broadcast language (ISO 639-1 code), fetched in pages. Cached once complete. */
    List<Channel> byLanguage(String iso2, PageListener listener) throws IOException {
        String key = iso2.toLowerCase(java.util.Locale.ROOT);
        return stationList(worldwide, WORLDWIDE, key, true, listener, page -> allPages(popularIn(key), page));
    }

    /** Many more of the popular stations worldwide ("any") or in a language: enough that few countries have none. */
    List<Channel> widely(String iso2) throws IOException {
        String key = iso2.toLowerCase(java.util.Locale.ROOT);
        return stationList(worldwide, WORLDWIDE, key + "-widely", true, null, page -> stations(popularIn(key) + "&limit=" + PAGE));
    }

    /** Every station worldwide of a genre ({@link RadioGenres}), fetched in pages. Cached once complete. */
    List<Channel> byGenre(String genre, PageListener listener) throws IOException {
        return stationList(worldwide, WORLDWIDE, "genre-" + genre, true, listener, page -> {
            List<Channel> out = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            Map<String, String> same = new HashMap<>();
            for (String tag : RadioGenres.searches(genre)) {
                allPages("/json/stations/search?tag=" + URLEncoder.encode(tag, "UTF-8") + "&" + FILTER, seen, same, found -> {
                    found.removeIf(c -> !RadioGenres.matches(c.genreMask, genre)); // "pop" finds "popular" too
                    out.addAll(found);
                    return page.onPage(found);
                });
            }
            return out;
        });
    }

    // ------------------------------------------------------------------ every station, in parts

    /** Every station from A to Z, as the directory sorts them. */
    private static final String ALL_PATH = "/json/stations/search?hidebroken=true&order=name", ALL = "all";
    /** How many stations before a part are asked for with it again: some may have come or gone since the part before. */
    static final int OVERLAP = 100;

    /** The one the lists on screen show (Search & browse and the pop-up share it); gone once neither does. */
    private java.lang.ref.WeakReference<AllStations> all = new java.lang.ref.WeakReference<>(null);

    /** Every station, as far as the lists on screen have loaded them; from the start when none has, or they are due. */
    synchronized AllStations allStations() {
        AllStations now = all.get();
        if (now == null || !Util.fresh(now.since, clock.getAsLong(), maxAgeMs)) all = new java.lang.ref.WeakReference<>(now = new AllStations());
        return now;
    }

    /**
     * Every station of the directory (some 70,000), A to Z, downloaded a part at a time as the list is gone through.
     * The directory puts signs in front of a name first (" Dark Radio" before "1 FM"), the lists here go by the first
     * letter: a station that belongs further on is held back until the parts reach its place, so nothing comes in
     * above what is already listed (but for the odd one the two sort differently). Only the first part is kept on
     * disk, for the next start.
     */
    final class AllStations {
        private final long since = clock.getAsLong();
        /** Those listed so far, and those held back. */
        private final List<Channel> listed = new ArrayList<>();
        private List<Channel> held = new ArrayList<>();
        private final Set<String> seen = new HashSet<>();
        private int offset, endOffset;
        /** How far the parts have come: the stations up to this one can be listed. */
        private Channel upTo;
        /** With the menu language's own letters first ({@link I18n#ownLettersFirst}): the directory's end, read early. */
        private boolean endRead;
        private String endStart;
        private volatile boolean ended;
        private volatile int size;

        /** Whether there are more than the first {@code told}. */
        boolean more(int told) {
            return !ended || told < size;
        }

        /**
         * Tells the listener of the stations after the first {@code told}: those loaded already in one go, then a part
         * at a time until it has {@code want} of them, or all.
         */
        synchronized void load(int told, int want, PageListener listener) throws IOException {
            while (true) {
                if (told < listed.size()) {
                    List<Channel> next = new ArrayList<>(listed.subList(told, listed.size()));
                    told = listed.size();
                    tell(listener, next);
                }
                if (ended || told >= want) return;
                if (needsEnd()) readEnd();
                else readPart();
                if (ended || !needsEnd()) list();
            }
        }

        private void readPart() throws IOException {
            List<Channel> part;
            if (offset == 0) part = firstPart();
            else {
                int from = offset - OVERLAP;
                JSONArray a = fetchArray(ALL_PATH + "&offset=" + from + "&limit=" + PAGE);
                part = stations(a, seen, new HashMap<>());
                offset = from + PAGE;
                ended = a.length() < PAGE || endStart != null && has(a, endStart);
            }
            hold(part);
            // The lowest of its last few: one that is sorted differently here mustn't let the others through early.
            Channel last = null;
            for (int i = part.size() - 1, n = 0; i >= 0 && n < 10; i--) {
                Channel c = part.get(i);
                if (!I18n.startsWithLetter(c.name)) continue;
                n++;
                if (last == null || I18n.compareNames(c, last) < 0) last = c;
            }
            if (last != null && (upTo == null || I18n.compareNames(last, upTo) > 0)) upTo = last;
        }

        /** From disk while that is fresh, and also when the directory can't be reached. */
        private List<Channel> firstPart() throws IOException {
            List<Channel> part = saved(ALL, RadioRepository::readStations, false);
            if (part == null) {
                try {
                    JSONArray a = fetchArray(ALL_PATH + "&offset=0&limit=" + PAGE);
                    part = stations(a, new HashSet<>(), new HashMap<>());
                    ended = a.length() < PAGE;
                    if (!ended) saveStations(ALL, part); // else a part read back wouldn't say it is all there is
                } catch (IOException e) {
                    part = older(e, null, ALL, RadioRepository::readStations);
                }
            }
            fetched.remove(ALL); // not a list that is kept in memory
            for (Channel c : part) seen.add(c.sources.get(0).url);
            offset = PAGE;
            return part;
        }

        /** Past the digits, where the menu language's own letters come next, and these are at the directory's end. */
        private boolean needsEnd() {
            return !endRead && upTo != null && Character.isLetter(upTo.name.codePointAt(0)) && I18n.ownLettersFirst();
        }

        /** The directory's end, read backwards up to the Latin letters. */
        private void readEnd() throws IOException {
            JSONArray a = fetchArray(ALL_PATH + "&reverse=true&offset=" + endOffset + "&limit=" + PAGE);
            hold(stations(a, seen, new HashMap<>()));
            endOffset += PAGE;
            JSONObject first = a.optJSONObject(a.length() - 1);
            if (first != null) endStart = Util.opt(first, "stationuuid");
            String name = first == null ? "" : Util.opt(first, "name").trim();
            endRead = a.length() < PAGE || !name.isEmpty() && name.charAt(0) < 0x250;
        }

        private void hold(List<Channel> part) {
            I18n.sortKeysAhead(part);
            held.addAll(part);
        }

        /** Lists those held back whose place the parts have reached. */
        private void list() {
            List<Channel> later = new ArrayList<>();
            for (Channel c : held) (ended || upTo != null && I18n.compareNames(c, upTo) <= 0 ? listed : later).add(c);
            held = later;
            size = listed.size();
        }
    }

    private static boolean has(JSONArray a, String id) {
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && id.equals(Util.opt(o, "stationuuid"))) return true;
        }
        return false;
    }

    /** How many stations Random gets at once: when one doesn't play, it goes on to another of them. */
    static final int SOME = 20;

    /**
     * Some stations next to each other anywhere among all of them, for Random.
     *
     * @param total about how many there are: counted from either end, so a number a little low leaves none out
     */
    List<Channel> someOfAll(int total, java.util.Random random) throws IOException {
        return stations(ALL_PATH + "&reverse=" + random.nextBoolean() + "&offset=" + random.nextInt(Math.max(1, total - SOME + 1)) + "&limit=" + SOME);
    }

    /** What the log of changes is due by, as the language lists it once was one of (and an older version's file is named). */
    private static final String ADDED_KEY = "language-added";
    /** The most changes read at once: 10,000 were tens of MB in memory for a moment, perhaps while something plays. */
    static final int MAX_CHANGES = 2_000;

    /**
     * The stations added to the directory within the days they are marked new for (Settings, Mark as new for), every
     * one of them marked so ({@link Channel#added}). Once a refresh interval the directory's log of changes tells
     * those added since it was last asked (at first, within those days); they are kept with the ones before, with
     * when they were added, for as long as anything is kept ({@link NewMarks}), but all about them only for the days
     * chosen: a longer choice has the others asked for by their ids. When the log can't be had, those kept are what
     * there is.
     */
    List<Channel> added() throws IOException {
        synchronized (addedLock) { // the list and the globe's counts ask at once: downloaded once, for both
            if (addedKept == null) readKept();
            long now = clock.getAsLong();
            if (!fresh(ADDED_KEY)) {
                IOException failed = null;
                int due = madeDue.get();
                // Its log can be megabytes: when no server could tell, not downloaded again at every list for a while.
                if (addedHeldBack()) failed = new IOException("The new stations couldn't be had a moment ago");
                else try {
                    Map<String, Long> times = new HashMap<>();
                    Map<String, Channel> current = new HashMap<>();
                    List<Channel> found = fetchAdded(times, current, now);
                    if (keepAdded(found, times, current, now) || keptUnread) writeKept(now);
                    else asked(now);
                    if (due != madeDue.get()) dueAgain(); // Refresh, while it was asked: asked again
                } catch (IOException e) {
                    addedFailedAt = now;
                    failed = e;
                }
                if (failed != null && addedKept.isEmpty()) throw failed;
            }
            if (newForMs != keptForMs && !addedHeldBack()) keepFor(now);
            return shownAdded();
        }
    }

    /** {@link #added()} if what is kept has been read, else null: for counts, which don't wait for it. */
    List<Channel> addedNow() {
        return addedKept == null ? null : shownAdded();
    }

    /** Counts {@link #makeDue}s. */
    private final java.util.concurrent.atomic.AtomicInteger madeDue = new java.util.concurrent.atomic.AtomicInteger();

    /** The log asked again at the next list, as {@link #makeDue} makes it. */
    private void dueAgain() {
        fetched.remove(ADDED_KEY);
        //noinspection ResultOfMethodCallIgnored: asked again this time only otherwise
        if (dir != null) new File(dir, NEW_STATIONS).setLastModified(0);
    }

    /**
     * Once a station listed new has stopped being new (or one dated ahead of the clock has become new): listed
     * again; true when that changed what is listed since the last time it told, whatever read it meanwhile (the
     * counts do), so the lists on screen are made again once.
     */
    boolean markAgain() {
        if (addedKept == null) return false;
        synchronized (shownLock) {
            List<Channel> l = shownAdded();
            boolean changed = l != told;
            told = l;
            toldUntil = shownUntil;
            return changed;
        }
    }

    /** The stations kept: another list once other stations are kept (the same while only the clock moves). */
    List<Channel> keptNow() {
        return addedKept;
    }

    /**
     * When what is listed new changes by the clock alone ({@link #markAgain}): at once when it already has and that
     * wasn't told yet; never while nothing is kept.
     */
    long newUntil() {
        return addedKept == null ? Long.MAX_VALUE : toldUntil;
    }

    /** Whether {@link #added()} has something to ask: the log of changes is due again, or another Mark as new for. */
    boolean addedDue() {
        return !fresh(ADDED_KEY) || newForMs != keptForMs;
    }

    /** How long a new station is marked new (Settings, Mark as new for). */
    void setNewFor(long ms) {
        newForMs = ms;
    }

    private volatile long newForMs = NewMarks.DEFAULT_DAYS * Util.DAY_MS;

    /**
     * The new stations kept, all about them, for {@link #keptForMs}; and when each was added, for longer ({@link
     * NewMarks#KEPT_MS}): replaced together, as they change.
     */
    private volatile List<Channel> addedKept;
    private volatile NewMarks addedMarks;
    /** How long the stations themselves are kept: the Mark as new for they were kept for. */
    private volatile long keptForMs;

    /**
     * The file they are kept in, one of its own, never trimmed with the lists. It has when the log was asked when it
     * was written; its time is when it was last asked since (only dated again when nothing changed), 0 when
     * {@link #makeDue} made it due.
     */
    private static final String NEW_STATIONS = "new-stations.bin";
    private static final int NEW_STATIONS_FORMAT = 2;
    /** The file was there but couldn't be read (damaged, or of another version): written anew at the next ask. */
    private volatile boolean keptUnread;

    /**
     * Adds the stations just found to those kept, takes those the directory changed since as it has them now, and lets
     * go of those kept longer than anything is, and of all about those older than the days chosen; true when that
     * changed anything. The same stations again leave the list as it is.
     *
     * @param current those kept (or dated new) the log names, as the directory has them now; null when they don't
     *                work now, or are gone (their date stays, for when they are back)
     */
    private boolean keepAdded(List<Channel> found, Map<String, Long> times, Map<String, Channel> current, long now) {
        NewMarks marks = addedMarks;
        boolean changed = marks.prune(now);
        // Every station the log calls new, those not listed now too (not working at the moment, or past the pages
        // looked through): a longer Mark as new for asks for them; dated as the directory dates them, never later
        // than now, whatever its clock says (or this TV's).
        for (Map.Entry<String, Long> e : times.entrySet()) changed |= marks.add(e.getKey(), Math.min(e.getValue(), now));
        for (Channel c : found) changed |= marks.add(c.id, now);
        Map<String, Channel> byId = new java.util.LinkedHashMap<>();
        for (Channel c : found) byId.put(c.id, c); // as the directory has them now
        for (Channel c : current.values()) if (c != null) byId.putIfAbsent(c.id, c);
        for (Channel c : addedKept) if (!current.containsKey(c.id)) byId.putIfAbsent(c.id, c);
        List<Channel> l = new ArrayList<>(byId.size());
        for (Channel c : byId.values()) if (keeps(marks.at(c.id), now, newForMs)) l.add(c);
        if (sameStations(l, addedKept)) return changed;
        addedKept = l;
        return true;
    }

    /** Whether two lists have the same stations, all about them as kept on disk, in whatever order. */
    private static boolean sameStations(List<Channel> a, List<Channel> b) {
        if (a.size() != b.size()) return false;
        Map<String, Channel> byId = new HashMap<>();
        for (Channel c : b) byId.put(c.id, c);
        for (Channel c : a) {
            Channel was = byId.get(c.id);
            if (was == null || was != c && !java.util.Arrays.equals(record(was), record(c))) return false;
        }
        return true;
    }

    /** A station as {@link #writeStations} keeps it. */
    private static byte[] record(Channel c) {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try {
            writeStations(new java.io.DataOutputStream(bytes), Collections.singletonList(c));
        } catch (IOException inMemory) {
            // none
        }
        return bytes.toByteArray();
    }

    /**
     * Another Mark as new for: all about the stations kept only for those days. A longer one asks for the stations
     * added before that are only dated, by their ids; those the directory has no more are let go of.
     */
    private void keepFor(long now) {
        long forMs = newForMs;
        NewMarks marks = addedMarks;
        Set<String> have = new HashSet<>();
        for (Channel c : addedKept) have.add(c.id);
        List<String> wanted = new ArrayList<>();
        for (String id : marks.within(now, forMs)) if (!have.contains(id)) wanted.add(id);
        List<Channel> l = new ArrayList<>(addedKept);
        List<Channel> got;
        try {
            got = byIds(wanted);
        } catch (IOException e) {
            addedFailedAt = now;
            Diagnostics.log("The new stations of before couldn't be had: " + e);
            return; // asked again later
        }
        Set<String> missing = new HashSet<>(wanted);
        for (Channel c : got) if (missing.remove(c.id)) l.add(c);
        for (String id : missing) marks.remove(id); // gone from the directory, or not working: not asked again
        l.removeIf(c -> !keeps(marks.at(c.id), now, forMs));
        addedKept = l;
        keptForMs = forMs;
        writeKept(addedAskedAt);
    }

    /** Whether all about a station added at this time is kept: while it is new, and when dated ahead of the clock. */
    private static boolean keeps(long at, long now, long forMs) {
        return at != 0 && now - at < forMs;
    }

    /** The stations of a reply that were working when the directory last tried them. */
    static JSONArray working(JSONArray a) {
        JSONArray out = new JSONArray();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && o.optInt("lastcheckok", 1) == 1) out.put(o);
        }
        return out;
    }

    /** How many stations are asked for by their ids at once. */
    static final int BY_ID = 100;

    /** The stations of these ids that work now, as the directory has them. */
    private List<Channel> byIds(List<String> ids) throws IOException {
        List<Channel> out = new ArrayList<>();
        for (int from = 0; from < ids.size(); from += BY_ID) {
            List<String> some = ids.subList(from, Math.min(ids.size(), from + BY_ID));
            // Those working only, as the log's are (hidebroken), which this way of asking doesn't do itself.
            out.addAll(stations(working(fetchArray("/json/stations/byuuid?uuids=" + String.join(",", some))),
                    new HashSet<>(), new HashMap<>()));
        }
        return out;
    }

    /** When the log was last asked: 0 when never, or made due since ({@link #makeDue}). */
    private volatile long addedAskedAt;

    /** The log was asked just now, and nothing changed: only noted (by the file's time), not written again. */
    private void asked(long now) {
        addedAskedAt = now;
        fetched.put(ADDED_KEY, now);
        File f = dir == null ? null : new File(dir, NEW_STATIONS);
        if (f != null && (!f.exists() || !f.setLastModified(now))) writeKept(now);
    }

    /** Reads the new stations kept, and when the log was last asked (unless Refresh made it due since). */
    private void readKept() {
        if (dir != null) {
            File f = new File(dir, NEW_STATIONS);
            try {
                long[] times = new long[2];
                NewMarks[] marks = new NewMarks[1];
                List<Channel> l = DataFile.read(f, NEW_STATIONS_FORMAT, "", in -> {
                    times[0] = in.readLong();
                    times[1] = in.readLong();
                    marks[0] = NewMarks.read(in);
                    return readStations(in);
                });
                addedMarks = marks[0];
                keptForMs = times[1];
                long dated = f.lastModified(); // 0: made due, the log is asked from when it was written
                addedAskedAt = Math.max(times[0], dated);
                if (dated > 0) fetched.put(ADDED_KEY, addedAskedAt);
                addedKept = l;
                return;
            } catch (IOException none) {
                keptUnread = f.exists(); // none yet, or not one this can read
            }
        }
        addedMarks = new NewMarks();
        keptForMs = newForMs;
        addedKept = new ArrayList<>();
    }

    /** Writes what is kept, dated as the log was last asked. */
    private void writeKept(long askedAt) {
        addedAskedAt = askedAt;
        fetched.put(ADDED_KEY, askedAt);
        if (dir == null) return;
        List<Channel> l = addedKept;
        NewMarks marks = addedMarks;
        long keptFor = keptForMs;
        if (writeDated(new File(dir, NEW_STATIONS), NEW_STATIONS_FORMAT, "", askedAt, out -> {
            out.writeLong(askedAt);
            out.writeLong(keptFor);
            marks.write(out);
            writeStations(out, l);
        }, "The new stations")) keptUnread = false;
    }

    /**
     * Those kept that are within the days they are marked new for, each marked so: worked out again only when those
     * kept or the days change, or the first of them stops being new (or one dated ahead becomes new); the same list
     * while none has.
     */
    private List<Channel> shownAdded() {
        List<Channel> kept = addedKept;
        NewMarks marks = addedMarks;
        long now = clock.getAsLong(), forMs = newForMs;
        synchronized (shownLock) {
            if (kept == shownFrom && forMs == shownFor && now < shownUntil) return shown;
            boolean byClock = kept == shownFrom && forMs == shownFor; // told at the next markAgain
            List<Channel> l = new ArrayList<>();
            long until = Long.MAX_VALUE;
            for (Channel c : kept) {
                long at = marks.at(c.id);
                c.added = NewMarks.shows(at, now, forMs);
                until = Math.min(until, NewMarks.changesAt(at, now, forMs)); // becomes, or stops being, new then
                if (c.added) l.add(c);
            }
            if (!l.equals(shown)) shown = l; // the same stations: the same list, not counted again
            shownFrom = kept;
            shownFor = forMs;
            shownUntil = until;
            if (!byClock) { // other stations kept, or other days: those who asked for them list them anew
                told = shown;
                toldUntil = until;
            }
            return shown;
        }
    }

    private final Object shownLock = new Object();
    private List<Channel> shown, shownFrom;
    private long shownFor;
    private volatile long shownUntil;
    /** What {@link #markAgain} last told (or what was listed anew since), and until when that stays as it is. */
    private List<Channel> told;
    private volatile long toldUntil;

    private final Object addedLock = new Object();
    private volatile long addedFailedAt = Long.MIN_VALUE / 2;
    static final long ADDED_RETRY_MS = Util.HOUR_MS;

    /**
     * Whether the new stations couldn't be had a while ago, and aren't asked for again yet (Refresh asks at once): for
     * {@link #added} and for whatever would ask it at every hop on the globe.
     */
    boolean addedHeldBack() {
        return Util.fresh(addedFailedAt, clock.getAsLong(), ADDED_RETRY_MS); // not for ever when the clock was ahead then
    }

    /**
     * The directory's log of changes says which stations are new, but not all about them (nor whether they work):
     * that comes from the stations changed last, of which there are no more than there are changes.
     */
    /**
     * @param addedAt gets when each of them was added
     * @param current gets those kept (or dated new) that the log names, as the directory has them now: null when
     *                they don't work now, or are gone
     * @param now     the log is asked from when it last was (at first, from as long ago as stations are marked new,
     *                or a refresh interval if longer), no further back than anything is kept; when that has more
     *                changes than can be read at once, from a refresh interval ago
     */
    private List<Channel> fetchAdded(Map<String, Long> addedAt, Map<String, Channel> current, long now) throws IOException {
        long since = Math.min(addedAskedAt > 0 ? Math.max(now - addedAskedAt, LOG_OVERLAP_MS)
                : Math.max(newForMs, maxAgeMs), NewMarks.KEPT_MS);
        try {
            return fetchAddedSince(addedAt, current, since, now);
        } catch (TooManyChanges e) { // only then: no other failure is asked twice
            if (since <= maxAgeMs) throw e;
            Diagnostics.log("The new stations since the last time couldn't be had (" + e + "): an interval's");
            return fetchAddedSince(addedAt, current, maxAgeMs, now);
        }
    }

    /**
     * The least the log is asked back, however soon it is asked again (Refresh twice): the changes its servers copy
     * from each other a little late are in it too. Those found again change nothing.
     */
    static final long LOG_OVERLAP_MS = Util.HOUR_MS;

    /** @param sinceMs how far back the log is asked */
    private List<Channel> fetchAddedSince(Map<String, Long> addedAt, Map<String, Channel> current, long sinceMs, long now)
            throws IOException {
        java.text.SimpleDateFormat times = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.ROOT);
        times.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        List<Change> changes = changesSince(sinceMs, now, times);
        // The others have a few old changes copied late too: by the newest one's time, not by the TV's clock.
        long newest = 0;
        for (Change c : changes) newest = Math.max(newest, c.at);
        // Every station kept new, as the directory has it now: one can stop working (its own checks) or move without
        // the log naming it (Codex, 2026-12-20).
        NewMarks marks = addedMarks;
        Set<String> ids = new HashSet<>(), named = new HashSet<>(marks.within(now, newForMs)), changed = new HashSet<>();
        for (Change c : changes) {
            changed.add(c.id);
            if (c.at < newest - sinceMs) continue;
            // One already new that it names again (edited, a new address, called new again): as it is now.
            if (keeps(marks.at(c.id), now, newForMs)) named.add(c.id);
            if (c.added) {
                ids.add(c.id);
                addedAt.merge(c.id, c.at > 0 ? c.at : newest > 0 ? newest : clock.getAsLong(), Math::min); // as the directory dates it
            }
        }
        List<Channel> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Map<String, String> same = new HashMap<>();
        // No further than there are stations changed: a busy log names the same ones over and over, and a new one
        // that doesn't work is on no page, however many are read.
        for (int offset = 0; !ids.isEmpty() && offset < changed.size(); offset += PAGE) {
            JSONArray a = fetchArray("/json/stations/search?hidebroken=true&order=changetimestamp&reverse=true&offset=" + offset + "&limit=" + PAGE);
            for (Channel c : stations(a, seen, same)) {
                if (ids.remove(c.id)) out.add(c);
                if (named.remove(c.id)) current.put(c.id, c);
            }
            if (a.length() < PAGE) break;
        }
        // Those not on the pages looked through: asked for by their ids; not working now, or gone, if not there.
        List<String> left = new ArrayList<>(named);
        for (String id : left) current.put(id, null);
        if (!left.isEmpty()) for (Channel c : byIds(left)) if (current.containsKey(c.id)) current.put(c.id, c);
        return out;
    }

    /** How many times the log is read on from where a full reading of it ended, the first included: 100,000 changes. */
    static final int MAX_CHANGE_READS = 50;

    /**
     * Once this much of a log has been read, it is judged whether it is a history copied anew ({@link #copiedAnew}).
     * Not by the first reading alone: a few late copies can fill much of one, and a copied history can start after it.
     */
    static final int JUDGED_CHANGES = 10_000;

    /** What is used of one change in the directory's log: the station, when, and whether it was added by it. */
    private static final class Change {
        final String id;
        final long at;
        final boolean added;

        Change(JSONObject o, java.text.SimpleDateFormat times) {
            id = Util.opt(o, "stationuuid");
            at = changedAt(o, times);
            added = java.util.Arrays.asList(Util.opt(o, "source").split(",")).contains("new");
        }
    }

    /**
     * The directory's log of changes from sinceMs ago, oldest first. A server gives no more than {@link #MAX_CHANGES}
     * at once: a time with more of its own (seen 2026-12-26: 26,000 in a week, 15,000 of them in one day, which left
     * a TV that asked for the first time with no new stations at all, "Couldn't load this list") is read on from
     * the last change it gave, {@link #MAX_CHANGE_READS} readings at most. Only what is used of each change is
     * kept, so what one reading took is let go before the next.
     */
    private List<Change> changesSince(long sinceMs, long now, java.text.SimpleDateFormat times) throws IOException {
        // Each server's log is read through from its own start: where one's ended says nothing of another's.
        List<Change> log = askEach(host -> changesOf(host, sinceMs, now, times));
        if (log == null) throw new TooManyChanges();
        return log;
    }

    /**
     * One server's log of changes; null when it has more of its own than can be read, as the others would too.
     *
     * @throws TooManyChanges when it is full of a history copied anew: another server is asked
     */
    private static List<Change> changesOf(String host, long sinceMs, long now, java.text.SimpleDateFormat times) throws IOException {
        List<Change> out = new ArrayList<>();
        // A change it can't know: it goes by the seconds then. One of its servers that has copied the others' whole
        // history anew has years of it as of now (seen 2026-12-20: changes from January in the last week's log), and
        // doesn't say what was new: another is asked.
        String from = java.util.UUID.randomUUID().toString();
        boolean judged = false;
        for (int reading = 0; reading < MAX_CHANGE_READS; reading++) {
            JSONArray a = array(Http.getString(host + "/json/stations/changed?lastchangeuuid=" + from
                    + "&fallbackseconds=" + sinceMs / 1000 + "&limit=" + MAX_CHANGES));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null) out.add(new Change(o, times));
            }
            if (a.length() < MAX_CHANGES) return out; // its end
            JSONObject end = a.optJSONObject(a.length() - 1);
            String last = end == null ? "" : Util.opt(end, "changeuuid"); // where it goes on
            // It doesn't say where it ended, or ended where it started (a server that doesn't know that change and
            // gives the same again): it can't be read on.
            boolean stuck = last.isEmpty() || last.equals(from);
            if (!judged && (stuck || out.size() >= JUDGED_CHANGES)) {
                if (copiedAnew(out, now - sinceMs)) throw new TooManyChanges();
                judged = true;
            }
            if (stuck) throw new TooManyChanges(); // this server can't be read on: another may
            from = last;
        }
        return null;
    }

    /** A log with more changes than could be read: more could be missing from it. */
    static final class TooManyChanges extends IOException {
        TooManyChanges() {
            super("More changes than there can be");
        }
    }

    /**
     * Whether a full log is a history copied anew rather than this window's own changes: most of those it dates were
     * made well before the window (a day before, so a TV clock a little off doesn't count this window's own). A
     * healthy server's late copies are only a few; a log that dates none can't tell, so it is taken for a copy.
     */
    private static boolean copiedAnew(List<Change> changes, long windowStart) {
        int dated = 0, before = 0;
        for (Change c : changes) {
            if (c.at == 0) continue;
            dated++;
            if (c.at < windowStart - Util.DAY_MS) before++;
        }
        return dated == 0 || 2 * before > dated;
    }

    /** When this change was made; 0 if it doesn't say. */
    private static long changedAt(JSONObject change, java.text.SimpleDateFormat times) {
        java.util.Date at = times.parse(Util.opt(change, "lastchangetime_iso8601"), new java.text.ParsePosition(0));
        return at == null ? 0 : at.getTime();
    }

    private static String popularIn(String language) throws IOException {
        String english = language.equals("any") ? "" : new java.util.Locale(language).getDisplayLanguage(java.util.Locale.ENGLISH)
                .toLowerCase(java.util.Locale.ROOT);
        return "/json/stations/search?" + (english.isEmpty() ? "" : "language=" + URLEncoder.encode(english, "UTF-8") + "&")
                + FILTER;
    }

    /** Every station whose name matches, fetched in pages. Kept for a while once complete (unless it is too long), in memory only. */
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
            else if (l.size() > MAX_SEARCH_STATIONS) { // the newest always stays where lists are kept: not put there
                kept.remove(id); // nor the one it was before
                fetched.remove(key);
                return l;
            } else fetched.put(key, clock.getAsLong());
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
        allPages(path, new HashSet<>(), new HashMap<>(), added -> {
            out.addAll(added);
            return listener.onPage(added);
        });
        return out;
    }

    /** The same, reporting only: with the links and texts seen by the queries before, when a list takes several. */
    private void allPages(String path, Set<String> seen, Map<String, String> same, PageListener listener) throws IOException {
        for (int offset = 0; ; offset += PAGE) {
            JSONArray a = fetchArray(path + "&offset=" + offset + "&limit=" + PAGE);
            tell(listener, stations(a, seen, same));
            if (a.length() < PAGE) return;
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
        return RadioNames.named(out);
    }

    private JSONArray fetchArray(String path) throws IOException {
        return array(get(path));
    }

    private static JSONArray array(String reply) throws IOException {
        try {
            return new JSONArray(reply);
        } catch (JSONException e) {
            throw new IOException("Bad response from radio directory");
        }
    }

    /**
     * The longest link to a station's picture that is taken. Some have the picture itself there (data:), which can't be
     * shown, and one of more than 65,535 bytes couldn't be written: its whole list was never kept on disk.
     */
    static final int MAX_LOGO_LINK = 2048;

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
        String logo = Util.optNull(o, "favicon");
        if (logo != null && logo.length() <= MAX_LOGO_LINK && Http.isWebLink(logo)) c.logo = logo;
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
        return askEach(host -> Http.getString(host + path));
    }

    private interface Asker<T> {
        /** @throws IOException if this server's answer is of no use: another one is asked */
        T ask(String host) throws IOException;
    }

    /** Asks the directory's servers one after the other, from the one that answered last, until one's answer can be used. */
    private <T> T askEach(Asker<T> asker) throws IOException {
        IOException last = null;
        for (int i = 0; i < hosts.length; i++) {
            int h = (hostIndex + i) % hosts.length;
            try {
                T answer = asker.ask(hosts[h]);
                hostIndex = h;
                return answer;
            } catch (IOException e) {
                last = e;
            }
        }
        throw last != null ? last : new IOException("Radio directory unreachable");
    }
}
