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
    /** Whichever of its servers answers. */
    static final String DIRECTORY = "all.api.radio-browser.info";
    private static final String[] HOSTS = {
            "https://" + DIRECTORY,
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
    /** Lists worldwide: a language's ("de") and a genre's ("genre-metal"). */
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
        if (directoryCountries == null || !fresh(COUNTRIES)) return null;
        synchronized (this) { // looked at again: newer ones may just have come, and aren't replaced by these
            return named(directoryCountries);
        }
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
        List<Group> out = inMenuLanguage(found);
        directoryCountries = found;
        namedWith = names;
        countries = out;
        return out;
    }

    private static List<Group> inMenuLanguage(List<Group> found) {
        List<Group> out = new ArrayList<>(found.size());
        for (Group g : found) out.add(g.id.equals(TvRepository.UNSORTED) ? TvRepository.unsorted(g.count) : new Group(Group.COUNTRY, g.id, Util.flag(g.id) + "  " + I18n.country(g.id, g.label), g.count));
        Collections.sort(out, (x, y) -> I18n.compare(x.name(), y.name()));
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

    /**
     * Takes a list into memory and notes it, unless Refresh came since it was asked for: a page that comes late would
     * take the place of the newer list, or count as what Refresh asked for (found by the review of 2026-12-29).
     *
     * @param due {@link #madeDue} before the list was asked for
     * @return whether it was taken
     */
    private synchronized boolean unlessRefreshed(int due, Runnable take) {
        if (due != madeDue.get()) return false;
        take.run();
        return true;
    }

    /** Takes an older list into memory, which stays due: not in place of a new one that came meanwhile. */
    private synchronized void takeOlder(String key, Runnable take) {
        if (!fresh(key)) take.run();
    }

    /** The countries with stations; older ones when they are due and can't be had ({@link #cachedCountries} is null then). */
    List<Group> countries() throws IOException {
        int due = madeDue.get();
        List<Group> c = cachedCountries();
        if (c != null) return c;
        List<Group> found = saved(COUNTRIES, RadioRepository::readWholeCountries, false);
        if (found != null) {
            List<Group> read = found;
            unlessRefreshed(due, () -> named(read));
        } else {
            try {
                List<Group> downloaded = found = fetchCountries();
                save(COUNTRIES, due, true, () -> named(downloaded), out -> {
                    out.writeInt(-downloaded.size()); // below 0: readWholeCountries
                    for (Group g : downloaded) {
                        out.writeUTF(g.id);
                        out.writeUTF(g.label);
                        out.writeInt(g.count);
                    }
                });
            } catch (IOException e) {
                List<Group> had = found = older(e, directoryCountries, COUNTRIES, RadioRepository::readCountries);
                takeOlder(COUNTRIES, () -> named(had));
            }
        }
        synchronized (this) {
            return found == directoryCountries ? named(found) : inMenuLanguage(found); // else newer ones have come
        }
    }

    private static List<Group> readCountries(java.io.DataInputStream in) throws IOException {
        List<Group> l = new ArrayList<>();
        for (int n = Math.abs(in.readInt()); n > 0; n--) l.add(new Group(Group.COUNTRY, in.readUTF(), in.readUTF(), in.readInt()));
        return l;
    }

    /**
     * The same, unless an older WorldTV saved them: those left out the stations without a country, whose row then stayed away until
     * the lists were refreshed, up to 30 days (owner, 2026-12-31: "what happened to the other/unsorted"). They are due, and do until newer ones come.
     */
    private static List<Group> readWholeCountries(java.io.DataInputStream in) throws IOException {
        in.mark(4);
        if (in.readInt() > 0) throw new IOException("Due");
        in.reset();
        return readCountries(in);
    }

    /** The countries with stations, labelled with the directory's own (English) names. */
    private List<Group> fetchCountries() throws IOException {
        return askEach(host -> countries(ask(host + "/json/countries?hidebroken=true")));
    }

    /** One server's answer read: one that is no list of countries is of no use, and the next server is asked. */
    private static List<Group> countries(String reply) throws IOException {
        try {
            JSONArray a = new JSONArray(reply);
            List<Group> out = new ArrayList<>();
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                String code = Util.opt(o, "iso_3166_1");
                int count = o.optInt("stationcount");
                String name = Util.opt(o, "name").trim();
                // Some 3,800 stations without a country are the directory's "ZZ", which has no name (owner, 2026-12-31: a row of their own, as TV's).
                if (code.length() != 2 || count <= 0 || name.isEmpty() && !code.equals(TvRepository.UNSORTED)) continue;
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
        return new File(dir, (key.equals(COUNTRIES) || key.equals(MARKS) ? key : LIST + key.replaceAll("[^A-Za-z0-9]", "_")) + ".bin");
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
     * can't be kept is downloaded again then. When Refresh came since it was asked for, it is
     * neither noted nor kept.
     *
     * @param due    {@link #madeDue} before it was asked for
     * @param memory takes it into memory: before it is noted as new, as another screen that asks for it meanwhile
     *               would get the one before as the new one
     */
    private void save(String key, int due, boolean keep, Runnable memory, DataFile.Body body) {
        long now;
        synchronized (this) {
            if (due != madeDue.get()) return;
            memory.run();
            now = clock.getAsLong();
            fetched.put(key, now);
            if (key.equals(COUNTRIES)) updated(now);
        }
        if (dir == null || !keep) return;
        synchronized (WRITING) {
            if (due != madeDue.get()) return; // while another was written: the newer list may be there already
            // Dated by the time of its last use, for {@link #prune}, as in saved().
            writeDated(file(key), SAVED_FORMAT, key, now, due, out -> {
                out.writeLong(now);
                body.write(out);
            }, "A radio list");
            prune(now);
        }
    }

    /** One file is written or trimmed at a time; not this: the screen asks for what is in memory. */
    private static final Object WRITING = new Object();

    /**
     * Writes one of its files and dates it, as due when Refresh came since {@code due}; false when it couldn't be
     * (logged as what it is). It has its date before it takes the old one's place: a large list takes a while to
     * write, and Refresh must find either the old file or the new one, never one that is dated after it.
     */
    private boolean writeDated(File f, int format, String tag, long at, int due, DataFile.Body body, String what) {
        File part = new File(f.getPath() + Util.PART);
        synchronized (WRITING) {
            try {
                DataFile.write(part, format, tag, body);
                synchronized (this) {
                    //noinspection ResultOfMethodCallIgnored: only a date
                    part.setLastModified(due == madeDue.get() ? at : 0);
                    if (!part.renameTo(f)) throw new IOException("Can't save " + f.getName());
                }
                return true;
            } catch (IOException e) {
                //noinspection ResultOfMethodCallIgnored
                part.delete();
                Diagnostics.log(what + " couldn't be kept: " + e);
                return false;
            }
        }
    }

    /** Drops the station lists used least recently beyond the limits, and writes a closed WorldTV left unfinished. */
    private void prune(long now) {
        synchronized (WRITING) {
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
            if (TvRepository.keepPlayable(c)) l.add(c);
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

    private void saveStations(String key, int due, Runnable memory, List<Channel> l) {
        save(key, due, !l.isEmpty(), memory, out -> writeStations(out, l));
    }

    /**
     * Receives each page of stations as it arrives (only the new ones), so long lists show quickly.
     * Returns false to stop fetching, e.g. when the user has already moved on.
     */
    interface PageListener {
        boolean onPage(List<Channel> added);

        /** Whether more is still wanted: asked before something more is downloaded for it, without handing anything on. */
        default boolean wanted() {
            return true;
        }
    }

    /** A listener that is asked for only while {@code wanted} says so: the list it fills is still the one on screen. */
    static PageListener whileWanted(java.util.function.BooleanSupplier wanted, PageListener pages) {
        return new PageListener() {
            @Override
            public boolean onPage(List<Channel> added) {
                return wanted.getAsBoolean() && pages.onPage(added);
            }

            @Override
            public boolean wanted() {
                return wanted.getAsBoolean();
            }
        };
    }

    static final int PAGE = 2000;

    /** Every station in a country, fetched in pages. Cached once complete. */
    List<Channel> byCountry(String code, PageListener listener) throws IOException {
        // Downloaded for Prime time's list a moment ago: those are its stations, as old as they are there, and they
        // aren't asked for a second time (found in the audit of 2026-12-28; the other way round it was so already).
        int due = madeDue.get();
        String own = COUNTRY + code, lentBy = SEVERAL + code;
        List<Channel> lent = !fresh(own) && fresh(lentBy) ? several.get(code) : null;
        Long at = lent == null ? null : fetched.get(lentBy);
        if (at != null) unlessRefreshed(due, () -> {
            keep(byCountry, COUNTRY, code, lent);
            fetched.put(own, at);
        });
        return stationList(byCountry, COUNTRY, code, true, listener, page -> allPages(countryPath(code), page));
    }

    private static final String COUNTRY = "country-";

    /** What the directory is asked for a country's stations. */
    private static String countryPath(String code) {
        return "/json/stations/bycountrycodeexact/" + code + "?" + FILTER;
    }

    List<Channel> popular() throws IOException {
        int due = madeDue.get();
        List<Channel> l = fresh("popular") ? popular : null;
        if (l != null) {
            RadioNames.askAgain(l);
            return l;
        }
        List<Channel> read = saved("popular", RadioRepository::readStations, false);
        if (read != null) {
            unlessRefreshed(due, () -> popular = read);
            return read;
        }
        try {
            List<Channel> found = stations("/json/stations/search?" + FILTER + "&limit=300");
            saveStations("popular", due, () -> popular = found, found);
            return found;
        } catch (IOException e) {
            List<Channel> had = older(e, popular, "popular", RadioRepository::readStations);
            takeOlder("popular", () -> popular = had);
            return had;
        }
    }

    /** Every station worldwide in a broadcast language (ISO 639-1 code), fetched in pages. Cached once complete. */
    List<Channel> byLanguage(String iso2, PageListener listener) throws IOException {
        String key = iso2.toLowerCase(java.util.Locale.ROOT);
        return stationList(worldwide, WORLDWIDE, key, true, listener, page -> severalSearches(inLanguage(key), null, page));
    }

    // ------------------------------------------------------------------ several countries at once

    /** How many countries are downloaded at once: each part of a large one is megabytes while it is read. */
    static final int COUNTRIES_AT_ONCE = 3;
    /** Stations are told this many at least at a time: a country with a handful isn't a part of its own for the screen. */
    static final int TOLD_AT_LEAST = 1000;
    private static final String SEVERAL = "several-";
    /**
     * The stations of the countries last asked for together (those in prime time), by country. Such a list is made
     * again whenever a country comes or goes, or another filter is chosen: only the countries it lacks are downloaded
     * then, and those no longer asked for are let go of. Not on disk: they are dozens of lists, tens of megabytes.
     */
    private final Map<String, List<Channel>> several = new java.util.concurrent.ConcurrentHashMap<>();
    /** How often {@link #letGoOfSeveral} was asked: the downloads begun before stop. */
    private final java.util.concurrent.atomic.AtomicInteger letGone = new java.util.concurrent.atomic.AtomicInteger();
    /** The countries the last such list asked for: only theirs are kept, whenever their download ends. */
    private volatile Set<String> severalWanted = Collections.emptySet();
    /**
     * The countries' downloads, and the names a letter's place is found by: each in a pool of its own, so that a jump
     * to a letter never waits behind dozens of countries (found by the review of 2026-12-28).
     */
    private java.util.concurrent.ExecutorService severalPool, namesPool;

    /** What a job of the pool came to; what it threw, as the IOException it was (or in one). */
    private static <T> T result(java.util.concurrent.Future<T> job) throws IOException, InterruptedException {
        try {
            return job.get();
        } catch (java.util.concurrent.ExecutionException e) {
            throw e.getCause() instanceof IOException ? (IOException) e.getCause() : new IOException(e.getCause());
        }
    }

    /** The thread that waited for the pool was told to stop. */
    private static IOException cancelled() {
        Thread.currentThread().interrupt();
        return new IOException("Cancelled");
    }

    /** The list isn't wanted any more: its thread goes on to other work, so it isn't marked as told to stop. */
    private static IOException left() {
        return new IOException("Cancelled");
    }

    /** {@link #COUNTRIES_AT_ONCE} threads that ask the directory, there only while something is asked. */
    private static java.util.concurrent.ExecutorService pool(String name) {
        java.util.concurrent.ThreadPoolExecutor pool = new java.util.concurrent.ThreadPoolExecutor(COUNTRIES_AT_ONCE, COUNTRIES_AT_ONCE,
                30, java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.LinkedBlockingQueue<>(),
                r -> Util.thread(r, name, Thread.NORM_PRIORITY, true));
        pool.allowCoreThreadTimeOut(true); // no threads while nothing is loading
        return pool;
    }

    private synchronized java.util.concurrent.ExecutorService severalPool() {
        if (severalPool == null) severalPool = pool("radio-countries");
        return severalPool;
    }

    private synchronized java.util.concurrent.ExecutorService namesPool() {
        if (namesPool == null) namesPool = pool("radio-names");
        return namesPool;
    }

    /**
     * Hands on what several downloads find, {@link #TOLD_AT_LEAST} at a time, until the listener wants no more: it
     * said so, it is no longer wanted (asked each time: a small country never came to a thousand stations, so dozens
     * were still downloaded for a list that was left, found by the review of 2026-12-28), or the stations were let go of.
     */
    private static final class Parts {
        private final PageListener to;
        private final java.util.function.BooleanSupplier kept;
        private List<Channel> waiting = new ArrayList<>();
        private boolean stopped;

        /** @param kept whether what is downloaded is still kept: not after {@link #letGoOfSeveral} */
        Parts(PageListener to, java.util.function.BooleanSupplier kept) {
            this.to = to;
            this.kept = kept;
        }

        synchronized boolean add(List<Channel> stations) {
            if (stopped()) return false;
            waiting.addAll(stations);
            return waiting.size() < TOLD_AT_LEAST || tell();
        }

        synchronized boolean tell() {
            if (stopped() || waiting.isEmpty()) return !stopped;
            List<Channel> part = waiting;
            waiting = new ArrayList<>();
            stopped = !to.onPage(part);
            return !stopped;
        }

        synchronized boolean stopped() {
            if (!stopped && !(kept.getAsBoolean() && to.wanted())) {
                stopped = true;
                waiting = new ArrayList<>();
            }
            return stopped;
        }
    }

    /**
     * Every station of each of these countries (Prime time's: all the countries it is prime time in), the countries
     * with the fewest first, {@link #COUNTRIES_AT_ONCE} at a time. A country that can't be had leaves the others
     * coming, and is told of at the end.
     *
     * @param codes countries the directory has no stations for are left out
     */
    void inCountries(java.util.Collection<String> codes, PageListener listener) throws IOException {
        int run = letGone.get(); // before the countries are asked for, which can take a while
        List<Group> wanted = new ArrayList<>();
        for (Group g : countries()) if (codes.contains(g.id)) wanted.add(g);
        Collections.sort(wanted, (x, y) -> Integer.compare(x.count, y.count));
        Set<String> ids = new HashSet<>();
        for (Group g : wanted) ids.add(g.id);
        synchronized (several) {
            // A list that was left meanwhile changes nothing of what is kept: that is another list's by now, or let go of.
            if (run != letGone.get() || !listener.wanted()) throw left();
            severalWanted = ids;
            for (String had : new ArrayList<>(several.keySet())) if (!ids.contains(had)) letGoOf(had);
        }
        Parts parts = new Parts(listener, () -> run == letGone.get());
        // The countries that are there come as one part, as any list that is kept does: only what is downloaded
        // comes a thousand at a time (found in the audit of 2026-12-28: with all of them kept, a list made again for
        // another category was put on screen a thousand stations at a time, some twenty times).
        List<Channel> there = new ArrayList<>();
        List<Group> missing = new ArrayList<>();
        for (Group g : wanted) {
            List<Channel> l = had(g.id);
            if (parts.stopped()) throw left();
            if (l == null) {
                missing.add(g);
                continue;
            }
            there.addAll(l);
        }
        RadioNames.askAgain(there);
        parts.add(there);
        parts.tell();
        List<java.util.concurrent.Future<?>> jobs = new ArrayList<>();
        for (Group g : missing) {
            jobs.add(severalPool().submit(() -> {
                if (!parts.stopped()) download(g.id, parts);
                return null;
            }));
        }
        IOException failed = null;
        for (java.util.concurrent.Future<?> job : jobs) {
            try {
                result(job);
            } catch (IOException e) {
                if (failed == null) failed = e;
            } catch (InterruptedException e) {
                for (java.util.concurrent.Future<?> rest : jobs) rest.cancel(true);
                throw cancelled();
            }
        }
        if (!parts.tell()) throw left();
        if (failed != null) throw failed;
    }

    /** One country's stations for {@link #inCountries} as they are there: those kept, or its own list where that was opened (kept from now on); null when neither is. */
    private List<Channel> had(String code) {
        int due = madeDue.get();
        String own = COUNTRY + code;
        List<Channel> kept = fresh(SEVERAL + code) ? several.get(code) : null;
        if (kept != null) return kept;
        List<Channel> opened = fresh(own) ? byCountry.get(code) : null;
        List<Channel> l = opened != null ? opened : saved(own, RadioRepository::readStations, false);
        Long at = l == null ? null : fetched.get(own);
        return at != null && unlessRefreshed(due, () -> keepSeveral(code, l, at)) ? l : null; // as old as it is there
    }

    /** One country's stations for {@link #inCountries}, downloaded. */
    private void download(String code, Parts parts) throws IOException {
        String key = SEVERAL + code;
        int due = madeDue.get();
        boolean[] shown = {false};
        try {
            List<Channel> l = allPages(countryPath(code), page -> {
                shown[0] = true;
                return parts.add(page);
            });
            unlessRefreshed(due, () -> keepSeveral(code, l, clock.getAsLong()));
        } catch (IOException e) {
            if (shown[0] || parts.stopped()) throw e;
            parts.add(older(e, several.get(code), key, RadioRepository::readStations)); // the one kept, though due; none is on disk
        }
    }

    /**
     * A country's stations are kept for the lists to come, unless they were let go of while they came, or the list
     * asked for since has other countries (found by the review of 2026-12-28: they came back after being let go of).
     *
     * @param at when they were downloaded
     */
    private void keepSeveral(String code, List<Channel> l, long at) {
        several.put(code, l);
        fetched.put(SEVERAL + code, at);
        if (!severalWanted.contains(code)) letGoOf(code); // looked at once it is kept: let go of here, or by whoever no longer wants it
    }

    private void letGoOf(String code) {
        several.remove(code);
        fetched.remove(SEVERAL + code);
    }

    /** Lets go of what {@link #inCountries} keeps: no list shows them any more. What is still downloading isn't kept either. */
    void letGoOfSeveral() {
        synchronized (several) {
            letGone.incrementAndGet();
            severalWanted = Collections.emptySet();
            for (String had : new ArrayList<>(several.keySet())) letGoOf(had);
        }
    }

    /** How many stations {@link #inCountries} keeps; the tests look at it. */
    int severalKept() {
        int n = 0;
        for (List<Channel> l : several.values()) n += l.size();
        return n;
    }

    /** Every station worldwide of a genre ({@link RadioGenres}), fetched in pages. Cached once complete. */
    List<Channel> byGenre(String genre, PageListener listener) throws IOException {
        List<String> searches = new ArrayList<>();
        for (String tag : RadioGenres.searches(genre)) searches.add("/json/stations/search?tag=" + URLEncoder.encode(tag, "UTF-8") + "&" + FILTER);
        // "pop" finds "popular" too
        return stationList(worldwide, WORLDWIDE, "genre-" + genre, true, listener,
                page -> severalSearches(searches, c -> RadioGenres.matches(c.genreMask, genre), page));
    }

    /**
     * What several searches find, each station once, page by page.
     *
     * @param wanted which of them are taken, or null for all. One that isn't doesn't stand for its stream: the
     *               directory lists some streams twice, and the other entry may be one that is wanted.
     */
    private List<Channel> severalSearches(List<String> paths, java.util.function.Predicate<Channel> wanted, PageListener page) throws IOException {
        List<Channel> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Map<String, String> same = new HashMap<>();
        for (String path : paths) {
            allPages(path, seen, same, wanted, found -> {
                out.addAll(found);
                return page.onPage(found);
            });
        }
        return out;
    }

    // ------------------------------------------------------------------ every station, in parts

    /** Every station from A to Z, as the directory sorts them. */
    private static final String ALL_PATH = "/json/stations/search?hidebroken=true&order=name", ALL = "all";
    /** How many stations before a part are asked for with it again: some may have come or gone since the part before. */
    static final int OVERLAP = 100;

    /** The one the lists on screen show (Search & browse and the pop-up share it); gone once neither does. */
    private java.lang.ref.WeakReference<AllStations> all = new java.lang.ref.WeakReference<>(null);

    /**
     * The directory's first names that belong under a letter here (a sign in front of them): every jump to a letter
     * needs them, and reading the 2,000 they are among from disk takes a second each time. Kept while memory allows and
     * they aren't due.
     */
    private java.lang.ref.SoftReference<List<Channel>> signLed = new java.lang.ref.SoftReference<>(null);
    private static final String SIGN_LED = "all-sign-led";

    /** Every station, as far as the lists on screen have loaded them; from the start when none has, or they are due. */
    synchronized AllStations allStations() {
        AllStations now = all.get();
        if (now == null || !Util.fresh(now.since, clock.getAsLong(), maxAgeMs)) all = new java.lang.ref.WeakReference<>(now = new AllStations(0));
        return now;
    }

    /**
     * Every station from one place in the directory on ({@link #startFor}): where a jump to a letter lands, without
     * the tens of thousands before it. From 0 it is the list from the start.
     */
    AllStations allStations(int start) {
        return start <= OVERLAP ? allStations() : new AllStations(start - OVERLAP);
    }

    /** The list a list on screen showed, to fill it again: itself while it isn't due (nothing is asked for), else anew from where it starts. */
    AllStations again(AllStations had) {
        return had == null || had.due() ? allStations(had == null ? 0 : had.low() + OVERLAP) : had;
    }

    private static final String MARKS = "marks";
    private List<String> marks;
    private final java.util.concurrent.locks.ReentrantLock marking = new java.util.concurrent.locks.ReentrantLock(); // one asks, the others wait for its answer

    /**
     * The name at every {@link #PAGE}th place of all the stations by name: they tell in which part the names under a
     * letter start. One station is asked for at each place ({@link #COUNTRIES_AT_ONCE} at a time, a dozen seconds in
     * all), once per refresh interval, and they are kept for the next starts. Older ones do when new ones can't be
     * had: a part too early or too late is read on from ({@link AllStations#reach}).
     */
    List<String> marks() throws IOException {
        return marks(() -> true);
    }

    /**
     * Asks for them unless somebody is asking already: a list opened again and again while the directory is slow took
     * every background thread to wait for the same answer, and nothing else loaded (found by Codex, 2026-12-28).
     */
    void marksAhead() throws IOException {
        if (!marking.tryLock()) return;
        try {
            marks();
        } finally {
            marking.unlock();
        }
    }

    /** @param wanted asked while another one's answer is waited for: a letter gone past waits no longer */
    private List<String> marks(java.util.function.BooleanSupplier wanted) throws IOException {
        if (!wanted.getAsBoolean()) throw left();
        try {
            while (!marking.tryLock(200, java.util.concurrent.TimeUnit.MILLISECONDS)) if (!wanted.getAsBoolean()) throw left();
        } catch (InterruptedException e) {
            throw cancelled();
        }
        try {
            if (!wanted.getAsBoolean()) throw left(); // since; from here on they are asked for whole: every later jump uses them
            int due = madeDue.get();
            List<String> had;
            synchronized (this) {
                had = marks;
                if (had != null && fresh(MARKS)) return had;
            }
            List<String> found = saved(MARKS, RadioRepository::readNames, false);
            if (found == null) {
                try {
                    List<String> asked = found = askedMarks();
                    save(MARKS, due, true, () -> marks = asked, out -> {
                        out.writeInt(asked.size());
                        for (String name : asked) out.writeUTF(name);
                    });
                } catch (IOException e) {
                    found = older(e, had, MARKS, RadioRepository::readNames);
                }
            }
            synchronized (this) {
                return marks = found;
            }
        } finally {
            marking.unlock();
        }
    }

    private static List<String> readNames(java.io.DataInputStream in) throws IOException {
        List<String> names = new ArrayList<>();
        for (int n = in.readInt(); n > 0; n--) names.add(in.readUTF());
        return names;
    }

    private List<String> askedMarks() throws IOException {
        List<String> names = new ArrayList<>();
        for (int at = 0; ; at += COUNTRIES_AT_ONCE * PAGE) {
            for (String name : namesAt(at, PAGE)) {
                if (name == null) return names; // past the last station
                names.add(name);
            }
        }
    }

    /** The names at {@link #COUNTRIES_AT_ONCE} places of all the stations by name, {@code apart} from each other, asked for at once; null past the last station. */
    private List<String> namesAt(int first, int apart) throws IOException {
        List<java.util.concurrent.Future<String>> jobs = new ArrayList<>();
        for (int i = 0; i < COUNTRIES_AT_ONCE; i++) {
            String path = ALL_PATH + "&offset=" + (first + i * apart) + "&limit=1";
            jobs.add(namesPool().submit(() -> {
                JSONObject o = fetchArray(path).optJSONObject(0);
                return o == null ? null : Util.opt(o, "name");
            }));
        }
        List<String> names = new ArrayList<>();
        for (java.util.concurrent.Future<String> job : jobs) {
            try {
                names.add(result(job));
            } catch (InterruptedException e) {
                throw cancelled();
            }
        }
        return names;
    }

    /** How closely a letter's start is found: a part is this many of these. */
    static final int NEAR = PAGE / (COUNTRIES_AT_ONCE + 1);
    /** A jump to a letter loads this many stations first: where the letter starts, and {@link #OVERLAP} either side. */
    static final int FIRST = NEAR + 2 * OVERLAP;
    /** Where letters start, found since the marks were last asked for. */
    private final Map<Character, Integer> starts = new HashMap<>();
    private List<String> startsBy;

    /**
     * Where in the directory the names under a letter start, to within {@link #NEAR} stations: the marks tell in which
     * part, and the names at three places within that part (asked for at once, the first time a letter is jumped to)
     * in which quarter of it. So a jump loads a few hundred stations before the list shows, not a whole part
     * (measured 2026-12-28 on a Google TV Streamer: three seconds for a part and one to read it, half a second for 300).
     */
    int startFor(char letter) throws IOException {
        return startFor(letter, () -> true);
    }

    int startFor(char letter, java.util.function.BooleanSupplier wanted) throws IOException {
        if (!LetterJump.latin(letter)) return 0;
        List<String> marks = marks(wanted);
        synchronized (starts) {
            if (startsBy != marks) starts.clear();
            startsBy = marks;
            Integer found = starts.get(letter);
            if (found != null) return found;
        }
        if (!wanted.getAsBoolean()) throw left(); // the marks may have taken a while
        int part = partFor(marks, letter) * PAGE;
        List<String> within = new ArrayList<>();
        within.add(""); // the part's own start is before the letter
        try {
            for (String name : namesAt(part + NEAR, NEAR)) within.add(name == null ? "" : name);
        } catch (IOException e) {
            return part; // read on from the part's start, and asked again the next time
        }
        int start = part + partFor(within, letter) * NEAR;
        synchronized (starts) {
            if (startsBy == marks) starts.put(letter, start);
        }
        return start;
    }

    /**
     * The part in which the names under a Latin letter start: the last one whose first name the directory has under
     * an earlier letter, or among the signs and digits it puts before them all. A name in other letters says nothing
     * (those are at the directory's end, and the menu language may sort them elsewhere), and neither does a sign or
     * a digit once the letters have begun: the directory has such names after Z too ("[", "~", a star or a face in
     * front), and took every letter there with them (found by the review of 2026-12-28).
     */
    static int partFor(List<String> marks, char letter) {
        int part = 0;
        if (!LetterJump.latin(letter)) return part; // the digits are where it all starts
        boolean letters = false; // a name under a Latin letter was seen: what comes now is no longer the start
        for (int i = 0; i < marks.size(); i++) {
            String name = marks.get(i);
            if (name.isEmpty()) continue;
            char first = Character.isLetter(name.codePointAt(0)) ? LetterJump.letter(name) : LetterJump.DIGITS;
            boolean latin = LetterJump.latin(first);
            if (latin ? first < letter : first == LetterJump.DIGITS && !letters) part = i;
            letters |= latin;
        }
        return part;
    }

    /**
     * Every station of the directory (some 70,000), A to Z, downloaded a part at a time as the list is gone through.
     * The directory puts signs in front of a name first (" Dark Radio" before "1 FM"), the lists here go by the first
     * letter: a station that belongs further on is held back until the parts reach its place, so nothing comes in
     * above what is already listed (but for the odd one the two sort differently). Only the first part is kept on
     * disk, for the next start.
     *
     * One that starts at a later part (a jump to a letter) lists what lies between the ends of the parts it has read:
     * {@link #loadBefore} reads the part before as well, down to the start.
     */
    final class AllStations {
        private final long since = clock.getAsLong();
        /** Those listed so far, in the order they came, and those held back. */
        private final List<Channel> listed = new ArrayList<>();
        private List<Channel> held = new ArrayList<>();
        private final Set<String> seen = new HashSet<>();
        /** Where in the directory the parts read start and end, and how far its end has been read from behind. */
        private volatile int low;
        private int offset, endOffset;
        private boolean started;
        private final int dueThen = madeDue.get();
        /** How far the parts have come: the stations up to this one can be listed. */
        private Channel upTo;
        /** And from which one on, while the parts don't start at the directory's start. */
        private Channel downTo;
        private volatile boolean before;

        /** @param from where in the directory its first stations are asked for; 0 for the list from the start */
        private AllStations(int from) {
            low = offset = from;
            before = from > 0;
        }

        /** Whether there are stations before the ones listed: {@link #loadBefore} brings them. */
        boolean before() {
            return before;
        }

        /** Refresh was asked for since, or it is older than lists are kept. */
        private boolean due() {
            return dueThen != madeDue.get() || !Util.fresh(since, clock.getAsLong(), maxAgeMs);
        }

        /** How many stations the directory has before the parts read: 0 for the list from the start. */
        int low() {
            return low;
        }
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
            try {
                while (true) {
                    told = tellFrom(told, listener);
                    if (ended || told >= want) return;
                    if (!listener.wanted()) throw left();
                    if (needsEnd()) readEnd();
                    else readPart(listener::wanted);
                    if (ended || !needsEnd()) list();
                }
            } finally {
                noteBefore();
            }
        }

        /** Whether more comes above what is listed: looked at once a read is over, however it ended. */
        private void noteBefore() {
            before = low > 0 || needsEnd();
        }

        /** What was read is listed, with the first part's end read first where it is needed for it. */
        private void listWithEnd(java.util.function.BooleanSupplier wanted) throws IOException {
            while (needsEnd()) {
                if (!wanted.getAsBoolean()) throw left();
                readEnd();
            }
            list();
        }

        /** Tells the listener of those listed after the first {@code told}. @return how many it has been told of now */
        private int tellFrom(int told, PageListener listener) throws IOException {
            if (told >= listed.size()) return told;
            tell(listener, new ArrayList<>(listed.subList(told, listed.size())));
            return listed.size();
        }

        /**
         * Reads the part before the ones read so far and tells the listener of the stations it lets be listed (after the
         * first {@code told}, as {@link #load}): they belong above the ones listed.
         */
        synchronized void loadBefore(int told, PageListener listener) throws IOException {
            if (!listener.wanted()) throw left();
            try {
                if (!started) readPart(listener::wanted);
                else if (low > 0) readBefore();
                listWithEnd(listener::wanted);
                tellFrom(told, listener);
            } finally {
                noteBefore();
            }
        }

        /**
         * Reads on until the names under a letter start among those listed: with a name under an earlier letter above
         * them, or nothing before them. The marks it was started by may be a day old, and names in other letters among
         * them say nothing: a part too early or too late is read on from, a few parts at most.
         */
        synchronized void reach(char letter) throws IOException {
            reach(letter, () -> true);
        }

        /** @param wanted asked before each part: a letter gone past, or a list left, downloads no more of them */
        synchronized void reach(char letter, java.util.function.BooleanSupplier wanted) throws IOException {
            try {
                for (int parts = 0; parts < 6; parts++) {
                    if (!wanted.getAsBoolean()) throw left();
                    boolean earlier = false, there = false;
                    for (Channel c : listed) {
                        if (LetterJump.before(LetterJump.letter(c.name), letter)) earlier = true;
                        else there = true;
                    }
                    if (!there && !ended) readPart(wanted);
                    else if (earlier || low == 0 && !needsEnd()) return;
                    else if (low > 0) readBefore(); // else only the directory's end is missing: left before it was read
                    listWithEnd(wanted);
                }
            } finally {
                noteBefore();
            }
        }

        /** @param wanted asked again before its second download, when the names with a sign in front had to come first */
        private void readPart(java.util.function.BooleanSupplier wanted) throws IOException {
            List<Channel> part;
            boolean first = !started;
            if (offset == 0) {
                part = unseen(firstPart(true));
                offset = PAGE;
            } else {
                // The directory has a name with a sign in front first of all: here it belongs by its first letter.
                List<Channel> signs = first ? signLed() : null;
                if (first && !wanted.getAsBoolean()) throw left(); // nothing noted yet: asked again, it starts over
                // After a jump to a letter only where the letter starts: the list shows sooner, and goes on from there.
                int from = first ? low : offset - OVERLAP, many = first ? FIRST : PAGE;
                JSONArray a = fetchArray(ALL_PATH + "&offset=" + from + "&limit=" + many);
                if (first) hold(unseen(signs));
                part = stations(a, seen, new HashMap<>());
                offset = from + many;
                ended = a.length() < many || endStart != null && has(a, endStart);
            }
            started = true;
            hold(part);
            // The lowest of its last few: one that is sorted differently here mustn't let the others through early.
            Channel last = edge(part, false);
            if (last != null && (upTo == null || I18n.compareNames(last, upTo) > 0)) upTo = last;
            if (first && low > 0) downTo = edge(part, true);
        }

        private void readBefore() throws IOException {
            int from = Math.max(0, low - PAGE + OVERLAP);
            List<Channel> part = from == 0 ? unseen(firstPart(true))
                    : stations(fetchArray(ALL_PATH + "&offset=" + from + "&limit=" + PAGE), seen, new HashMap<>());
            low = from;
            hold(part);
            downTo = from == 0 ? null : edge(part, true);
        }

        /**
         * Of a part's last few names the lowest, or of its first few the highest ({@code start}): the others of that end
         * may belong to the part beyond it. Null when it has none with a letter or digit in front.
         */
        private Channel edge(List<Channel> part, boolean start) {
            Channel edge = null;
            for (int i = start ? 0 : part.size() - 1, n = 0; i >= 0 && i < part.size() && n < 10; i += start ? 1 : -1) {
                Channel c = part.get(i);
                if (!I18n.startsWithLetter(c.name)) continue;
                n++;
                if (edge == null || (start ? I18n.compareNames(c, edge) > 0 : I18n.compareNames(c, edge) < 0)) edge = c;
            }
            return edge;
        }

        /** Those of a list that aren't held yet. */
        private List<Channel> unseen(List<Channel> part) {
            List<Channel> fresh = new ArrayList<>();
            for (Channel c : part) if (RadioRepository.unseen(c, seen)) fresh.add(c);
            return fresh;
        }

        /** Those of the directory's first part that belong under a letter. */
        private List<Channel> signLed() throws IOException {
            List<Channel> kept = fresh(SIGN_LED) ? signLed.get() : null;
            if (kept != null) return kept;
            int due = madeDue.get();
            List<Channel> found = new ArrayList<>();
            for (Channel c : firstPart(false)) if (LetterJump.letter(c.name) != LetterJump.DIGITS) found.add(c);
            if (!olderPart) unlessRefreshed(due, () -> { // an older part's do for now: asked for again at the next jump
                signLed = new java.lang.ref.SoftReference<>(found);
                fetched.put(SIGN_LED, clock.getAsLong());
            });
            return found;
        }

        /** The first part couldn't be had just now: it is the older one. */
        private boolean olderPart;

        /**
         * The directory's first part. From disk while that is fresh, and also when the directory can't be reached.
         *
         * @param read whether the list has it now: one that is all there is ends it then
         */
        private List<Channel> firstPart(boolean read) throws IOException {
            int due = madeDue.get();
            olderPart = false;
            List<Channel> part = saved(ALL, RadioRepository::readStations, false);
            if (part == null) {
                try {
                    JSONArray a = fetchArray(ALL_PATH + "&offset=0&limit=" + PAGE);
                    part = stations(a, new HashSet<>(), new HashMap<>());
                    if (a.length() >= PAGE) saveStations(ALL, due, () -> { }, part);
                    else if (read) ended = true; // not saved: a part read back wouldn't say that it is all there is
                } catch (IOException e) {
                    part = older(e, null, ALL, RadioRepository::readStations);
                    olderPart = true;
                }
            }
            fetched.remove(ALL); // not a list that is kept in memory
            return part;
        }

        /**
         * Past the digits, where the menu language's own letters come next, and these are at the directory's end. Not
         * while the parts read start further on: those letters belong before them.
         */
        private boolean needsEnd() {
            return !endRead && low == 0 && upTo != null && Character.isLetter(upTo.name.codePointAt(0)) && I18n.ownLettersFirst();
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
            List<Channel> shown = RadioNames.listed(part);
            I18n.sortKeysAhead(shown);
            held.addAll(shown);
        }

        /** Lists those held back whose place the parts have reached. */
        private void list() {
            List<Channel> later = new ArrayList<>();
            for (Channel c : held) {
                boolean reached = (ended || upTo != null && I18n.compareNames(c, upTo) <= 0) && (downTo == null || I18n.compareNames(c, downTo) >= 0);
                (reached ? listed : later).add(c);
            }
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
        return RadioNames.listed(stations(ALL_PATH + "&reverse=" + random.nextBoolean() + "&offset=" + random.nextInt(Math.max(1, total - SOME + 1)) + "&limit=" + SOME));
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
            int due = madeDue.get();
            if (addedKept == null) readKept();
            long now = clock.getAsLong();
            if (!fresh(ADDED_KEY)) {
                IOException failed = null;
                // Its log can be megabytes: when no server could tell, not downloaded again at every list for a while.
                if (addedHeldBack()) failed = new IOException("The new stations couldn't be had a moment ago");
                else try {
                    Map<String, Long> times = new HashMap<>();
                    Map<String, Channel> current = new HashMap<>();
                    List<Channel> found = fetchAdded(times, current, now);
                    if (keepAdded(found, times, current, now) || keptUnread) writeKept(now);
                    else asked(now);
                } catch (IOException e) {
                    unlessRefreshed(due, () -> addedFailedAt = now); // Refresh asks at once
                    failed = e;
                }
                if (failed != null && addedKept.isEmpty()) throw failed;
            }
            if (newForMs != keptForMs && !addedHeldBack()) keepFor(now, due);
            if (due != madeDue.get()) dueAgain(); // Refresh, while any of it was read, asked or written: asked again
            addedKept = RadioNames.named(addedKept); // the same list unless a stream has told a name since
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

    /** Whether this station was added within the days it is marked new for, by what is kept: false until that is loaded. */
    boolean isNew(String id) {
        NewMarks marks = addedMarks;
        return marks != null && NewMarks.shows(marks.at(id), clock.getAsLong(), newForMs);
    }

    /** When this station was added, by what is kept; 0 for one that isn't among those. */
    long addedAt(String id) {
        NewMarks marks = addedMarks;
        return marks == null ? 0 : marks.at(id);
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
    private void keepFor(long now, int due) {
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
            unlessRefreshed(due, () -> addedFailedAt = now);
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
        if (writeDated(new File(dir, NEW_STATIONS), NEW_STATIONS_FORMAT, "", askedAt, madeDue.get(), out -> {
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
                if (c.added && RadioNames.listed(c)) l.add(c); // the numbers are counted from these too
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
     *
     * @param addedAt gets when each of them was added
     * @param current gets those kept (or dated new) that the log names, as the directory has them now: null when
     *                they don't work now, or are gone
     * @param now     the log is asked from when it last was (at first, from as long ago as stations are marked new,
     *                or a refresh interval if longer), no further back than anything is kept; when that has more
     *                changes than can be read at once, from a refresh interval ago, or a week if that is shorter
     */
    private List<Channel> fetchAdded(Map<String, Long> addedAt, Map<String, Channel> current, long now) throws IOException {
        long since = Math.min(addedAskedAt > 0 ? Math.max(now - addedAskedAt, LOG_OVERLAP_MS)
                : Math.max(newForMs, maxAgeMs), NewMarks.KEPT_MS);
        try {
            return fetchAddedSince(addedAt, current, since, now);
        } catch (TooManyChanges e) { // only then: no other failure is asked twice
            long shorter = Math.min(maxAgeMs, LOG_FITS_MS);
            if (since <= shorter) throw e;
            Diagnostics.log("The new stations since the last time couldn't be had (" + e + "): fewer days'");
            return fetchAddedSince(addedAt, current, shorter, now);
        }
    }

    /** A week's changes (about 26,000) can be read at once; the 30 days Refresh lists can be set to may be too many. */
    private static final long LOG_FITS_MS = 7 * Util.DAY_MS;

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
            for (Channel c : stations(a, seen, same, s -> ids.contains(s.id) || named.contains(s.id))) { // no other stands for their stream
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
            JSONArray a = array(ask(host + "/json/stations/changed?lastchangeuuid=" + from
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

    /**
     * What the directory's stations call some languages besides their English name ("chinese"), by their code: a
     * station that says only "cantonese" is Chinese too, and is asked for by that name.
     */
    private static final String[][] OTHER_LANGUAGE_NAMES = {{"zh", "mandarin", "cantonese"}, {"fa", "farsi"}, {"id", "indonesian"}, {"he", "hebrew"}};

    /** The searches that find every station in a language, the most listened-to first. */
    static List<String> inLanguage(String language) throws IOException {
        Set<String> names = new java.util.LinkedHashSet<>();
        names.add(new java.util.Locale(language).getDisplayLanguage(java.util.Locale.ENGLISH).toLowerCase(java.util.Locale.ROOT));
        for (String[] other : OTHER_LANGUAGE_NAMES) if (other[0].equals(language)) names.addAll(java.util.Arrays.asList(other).subList(1, other.length));
        List<String> out = new ArrayList<>();
        for (String name : names) if (!name.isEmpty()) out.add("/json/stations/search?language=" + URLEncoder.encode(name, "UTF-8") + "&" + FILTER);
        return out;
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
        int due = madeDue.get();
        List<Channel> there = fresh(key) ? kept.get(id) : null;
        if (there != null) RadioNames.askAgain(there); // one read from disk has just been asked for
        else if (onDisk) {
            List<Channel> read = there = saved(key, RadioRepository::readStations, false);
            if (read != null) unlessRefreshed(due, () -> keep(kept, prefix, id, read));
        }
        if (there != null) {
            if (listener != null) tell(listener, there);
            return there;
        }
        boolean[] shown = {false};
        try {
            List<Channel> l = fetch.get(added -> {
                shown[0] = true;
                return listener.onPage(added);
            });
            if (!onDisk && l.size() > MAX_SEARCH_STATIONS) { // the newest always stays where lists are kept: not put there
                unlessRefreshed(due, () -> {
                    kept.remove(id); // nor the one it was before
                    fetched.remove(key);
                });
            } else save(key, due, onDisk && !l.isEmpty(), () -> keep(kept, prefix, id, l), out -> writeStations(out, l));
            return l;
        } catch (IOException e) {
            if (shown[0]) throw e; // also when the listener stopped it
            List<Channel> l = older(e, kept.get(id), key, RadioRepository::readStations);
            if (listener != null) tell(listener, l);
            takeOlder(key, () -> keep(kept, prefix, id, l));
            return l;
        }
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
        if (!listener.onPage(stations)) throw left();
    }

    /** Fetches a station query page by page until the directory runs out, reporting each page. */
    private List<Channel> allPages(String path, PageListener listener) throws IOException {
        List<Channel> out = new ArrayList<>();
        allPages(path, new HashSet<>(), new HashMap<>(), null, added -> {
            out.addAll(added);
            return listener.onPage(added);
        });
        return out;
    }

    /** The same, reporting only: with the links and texts seen by the queries before, when a list takes several. */
    private void allPages(String path, Set<String> seen, Map<String, String> same, java.util.function.Predicate<Channel> wanted,
                          PageListener listener) throws IOException {
        for (int offset = 0; ; offset += PAGE) {
            JSONArray a = fetchArray(path + "&offset=" + offset + "&limit=" + PAGE);
            tell(listener, stations(a, seen, same, wanted));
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
        return stations(a, seen, same, null);
    }

    /** @param wanted which of them are taken (see {@link #severalSearches}), or null for all */
    private static List<Channel> stations(JSONArray a, Set<String> seen, Map<String, String> same, java.util.function.Predicate<Channel> wanted) {
        List<Channel> out = new ArrayList<>();
        boolean unreadable = false;
        for (int i = 0; i < a.length(); i++) {
            Channel c = station(a.optJSONObject(i), same);
            if (c == null || wanted != null && !wanted.test(c) || !unseen(c, seen)) continue;
            out.add(c);
            unreadable |= !RadioNames.listed(c);
        }
        if (!unreadable) return out; // nearly every reply
        out.removeIf(c -> !RadioNames.listed(c) && seen.contains(c.sources.get(0).url)); // its other entry came after it
        List<Channel> named = RadioNames.named(out);
        for (Channel c : named) if (RadioNames.listed(c)) seen.add(c.sources.get(0).url); // those told now stand for their stream too
        return named;
    }

    /**
     * Whether a station is the first of its stream, which it stands for from now on. One whose name can't be read
     * doesn't: it isn't listed, and the directory may have the same stream under a name that can (found by the audit
     * of 2026-12-29: neither was listed).
     */
    private static boolean unseen(Channel c, Set<String> seen) {
        String url = c.sources.get(0).url;
        return RadioNames.listed(c) ? seen.add(url) : !seen.contains(url) && seen.add("unreadable " + url);
    }

    /**
     * A list from the directory. Read as it comes from each server: one that answers with something else (a page that
     * says it is being worked on) is left for the next one, and isn't the one asked first from then on.
     */
    private JSONArray fetchArray(String path) throws IOException {
        return askEach(host -> array(ask(host + path)));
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
        if (!Http.isWebLink(url)) url = Util.opt(o, "url");
        if (uuid.isEmpty() || name.isEmpty() || !Http.isWebLink(url)) return null;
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
            for (String[] other : OTHER_LANGUAGE_NAMES) for (int i = 1; i < other.length; i++) m.put(other[i], other[0]);
            langNameMap = m;
        }
        return m.get(n);
    }

    /**
     * How long a server of the directory may take to be reached and between the parts of its answer, and for the
     * whole of it: one that stalls, or sends a little now and then, is left for the next one. A part of 2,000 stations
     * is 2.4 MB: on a slow connection it takes longer than that, and is waited for as long as it keeps coming at
     * STEADY bytes a second or more (found by the review of 2026-12-28: under 40 KB/s no large list could be loaded).
     */
    static int ANSWER_MS = 15_000, WHOLE_MS = Http.WHOLE_MS, STEADY = Http.STEADY;

    private static String ask(String url) throws IOException {
        return Http.getString(url, ANSWER_MS, WHOLE_MS, STEADY);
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
