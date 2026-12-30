package app.worldtv;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PushbackInputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.GZIPInputStream;

/**
 * The program guide: what is on now and next, for the channels whose streams have a published guide.
 *
 * <p>iptv-org's guides.json says where each stream's guide is published. Only the ready-made XMLTV files are
 * used (i.mjh.nz and the files iptv-org lists as sources); the other guide sites would have to be scraped. A
 * guide file is checked in the background for the Guide and full-screen program information, read as it arrives, and only the
 * programs of the next day for the channels WorldTV knows are kept, here and on disk for a few hours.
 */
final class Guide {
    static final String INDEX_URL = "https://iptv-org.github.io/api/guides.json";
    private static final String MJH = "https://raw.githubusercontent.com/matthuisman/i.mjh.nz/master/";
    /** A guide file is downloaded again after this long at most (see {@link #keepMs}). */
    static final long KEEP_MS = 6 * Util.HOUR_MS;
    /** How far ahead programs are kept, unless Settings says otherwise. */
    static final int DEFAULT_AHEAD_HOURS = 24;
    /** A guide file that couldn't be loaded is tried again after this long. */
    private static final long RETRY_MS = 30L * 60 * 1000;
    private static final long MAX_DOWNLOAD = 40L * 1024 * 1024;
    /** How large a compressed guide may grow once unzipped: guides shrink to a tenth or a twentieth. */
    private static final long MAX_UNZIPPED = 30 * MAX_DOWNLOAD;
    private static final int CACHE_FORMAT = 7; // 7: with the channels it was read for
    private static final int MAX_DESCRIPTION = 512;
    /** Where some guides stop every description (tvguide.com's, through epg.kanya.io), often in the middle of a word. */
    static final int SOURCE_CUT = 199;

    /**
     * A description as it is best shown: one a guide stopped short at its limit ends on its last whole word with
     * "…", rather than in the middle of a word ("…and the winners g"); a stand-in such as "no info available" is
     * no description at all.
     */
    static String tidyDescription(String d) {
        if (d.isEmpty()) return d;
        if (d.equalsIgnoreCase("no info available") || d.equalsIgnoreCase("no description available")) return "";
        if (d.length() < SOURCE_CUT || d.length() > SOURCE_CUT + 1) return d;
        char last = d.charAt(d.length() - 1);
        if (".!?…\"'”’)]".indexOf(last) >= 0) return d; // a sentence that happens to end there
        int space = d.lastIndexOf(' ');
        String kept = space > d.length() / 2 ? d.substring(0, space) : d;
        int end = kept.length();
        while (end > 0 && ",;:-–—".indexOf(kept.charAt(end - 1)) >= 0) end--;
        return kept.substring(0, end).trim() + "…";
    }
    private static final Program[] EMPTY = new Program[0];
    static final long HALF_HOUR = 30L * 60 * 1000;

    /** One program. Times are milliseconds since 1970. */
    static final class Program {
        final long start, stop;
        final String title, description;

        Program(long start, long stop, String title) {
            this(start, stop, title, "");
        }

        Program(long start, long stop, String title, String description) {
            this.description = description;
            this.start = start;
            this.stop = stop;
            this.title = title;
        }
    }

    /** Where one stream's guide is published: the stream's feed, the guide file and the channel's id in it. */
    static final class Ref {
        final String feed, file, id;

        Ref(String feed, String file, String id) {
            this.feed = feed;
            this.file = file;
            this.id = id;
        }
    }

    /** One line of guides.json that WorldTV can use. */
    static final class Entry {
        final String channel, feed, file, id;

        Entry(String channel, String feed, String file, String id) {
            this.channel = channel;
            this.feed = feed;
            this.file = file;
            this.id = id;
        }
    }

    /** Where every stream's guide is published, and which channels each guide file has to be read for. */
    static final class Index {
        /** Channel id → where its streams' guides are, the preferred ones first. */
        final Map<String, List<Ref>> byChannel;
        /** Guide file → the ids of the channels in it that WorldTV knows, each once (an array: it stays in memory). */
        final Map<String, String[]> idsByFile;

        Index(Map<String, List<Ref>> byChannel, Map<String, String[]> idsByFile) {
            this.byChannel = byChannel;
            this.idsByFile = idsByFile;
        }
    }

    private final File dir;
    private volatile long aheadMs = DEFAULT_AHEAD_HOURS * 2 * HALF_HOUR;
    /** Null until read. */
    private volatile Index index;
    /** Guide file → channel id in it → programs, by start time. */
    private final Map<String, Map<String, Program[]>> schedules = new ConcurrentHashMap<>();
    private final Map<String, Long> loadedAt = new ConcurrentHashMap<>();
    /** Guide file → the ids its programs in memory were read for; none for one put there without saying. */
    private final Map<String, Set<String>> readFor = new ConcurrentHashMap<>();
    /**
     * Guide file → the ids asked about that it wasn't read for: a channel played from Recent or a group after the
     * lists dropped it still shows what is on. Read for those too from then on.
     */
    private final Map<String, Set<String>> asked = new ConcurrentHashMap<>();
    private final Map<String, Long> failedAt = new ConcurrentHashMap<>();
    private final Set<String> pending = Collections.newSetFromMap(new ConcurrentHashMap<>());
    /**
     * Files that finished loading (or failed) since the Guide last processed arrivals. Each file once, in the order
     * they arrived: while the Guide is closed nothing drains it, so it mustn't grow.
     */
    private final Set<String> arrivedFiles = java.util.Collections.synchronizedSet(new java.util.LinkedHashSet<>());
    private volatile int scheduleReset;
    /** One file at a time, behind everything else: the guide never slows down playback or the lists. */
    private final ExecutorService work = Executors.newSingleThreadExecutor(r -> Util.thread(r, "guide", Thread.MIN_PRIORITY, true));

    Guide(File dir) {
        this.dir = dir;
    }

    /** How far ahead to keep programs. What was kept for a shorter time is loaded again when it's on screen. */
    void ahead(int hours) {
        long ms = hours * 2 * HALF_HOUR;
        if (ms == aheadMs) return;
        aheadMs = ms;
        clearSchedules();
    }

    synchronized void clearSchedules() {
        schedules.clear();
        loadedAt.clear();
        readFor.clear();
        arrivedFiles.clear();
        scheduleReset++;
    }

    int scheduleReset() {
        return scheduleReset;
    }

    Object indexToken() {
        return index;
    }

    /** Drains files that finished loading since the last call, deduplicated in arrival order. */
    Set<String> drainArrivedFiles() {
        synchronized (arrivedFiles) {
            Set<String> out = new java.util.LinkedHashSet<>(arrivedFiles);
            arrivedFiles.clear();
            return out;
        }
    }

    void clearArrivedFiles() {
        arrivedFiles.clear();
    }

    long aheadMs() {
        return aheadMs;
    }

    /**
     * How long a guide file's programs are used before it is downloaded again: never more than half the time
     * they reach ahead, so the listings don't run out while they are still in use.
     */
    static long keepMs(long ahead) {
        return Math.min(KEEP_MS, ahead / 2);
    }

    void shutdown() {
        work.shutdownNow();
    }

    boolean hasIndex() {
        return index != null;
    }

    private List<Channel> withGuides = Collections.emptyList(), withGuidesFrom;
    private Map<String, List<Channel>> channelsByFile = Collections.emptyMap();
    private List<String> guideFiles = Collections.emptyList();
    private Index withGuidesIndex;

    /**
     * The channels in {@code all} that have a guide published anywhere, in the same order. Worked out once for
     * each channel list and index, together with the reverse file index used for incremental program arrivals.
     * On the UI thread only.
     */
    List<Channel> withGuides(List<Channel> all) {
        Index i = index;
        if (all != withGuidesFrom || i != withGuidesIndex) {
            List<Channel> out = new ArrayList<>();
            Map<String, List<Channel>> byFile = new HashMap<>();
            java.util.LinkedHashSet<String> files = new java.util.LinkedHashSet<>();
            if (i != null) {
                Set<String> seen = new HashSet<>();
                for (Channel c : all) {
                    List<Ref> r = i.byChannel.get(c.id);
                    if (r == null || r.isEmpty()) continue;
                    out.add(c);
                    seen.clear();
                    for (Ref ref : r) {
                        if (seen.add(ref.file)) {
                            byFile.computeIfAbsent(ref.file, k -> new ArrayList<>()).add(c);
                            files.add(ref.file);
                        }
                    }
                }
            }
            withGuides = out;
            channelsByFile = byFile;
            guideFiles = new ArrayList<>(files);
            withGuidesFrom = all;
            withGuidesIndex = i;
        }
        return withGuides;
    }

    /** Channels in {@code all} whose guide index references {@code file}. On the UI thread only. */
    List<Channel> channelsInFile(List<Channel> all, String file) {
        withGuides(all);
        List<Channel> list = channelsByFile.get(file);
        return list != null ? list : Collections.emptyList();
    }

    /** Distinct guide files referenced by {@code all}, in encounter order. On the UI thread only. */
    List<String> filesFor(List<Channel> all) {
        withGuides(all);
        return guideFiles;
    }

    /** The Guide closed: the channel list it was worked out from need not stay. */
    void forgetChannels() {
        withGuides = Collections.emptyList();
        channelsByFile = Collections.emptyMap();
        guideFiles = Collections.emptyList();
        withGuidesFrom = null;
        arrivedFiles.clear();
    }

    /** Where a channel's streams' guides are published, the preferred ones first; empty when none is. */
    List<Ref> refs(String channelId) {
        Index i = index;
        List<Ref> r = i != null ? i.byChannel.get(channelId) : null;
        return r != null ? r : Collections.emptyList();
    }

    /**
     * Reads the index, asking for it again when it is older than the lists (downloaded only when it changed);
     * then runs done (on this thread) if the index differs from the one there when this was asked: one that was
     * fresh or unchanged changes nothing to fill. Compared with the one at the time of asking, not when the work
     * starts: a request still queued behind another that brought the first index (the info bar's, say) is then
     * told of it too.
     */
    void loadIndex(Runnable done, java.util.function.Consumer<IOException> failed) {
        Index before = index;
        work.execute(() -> {
            try {
                loadIndex(INDEX_URL);
                if (index != before) done.run();
            } catch (IOException e) {
                failed.accept(e);
            }
        });
    }

    /** @param from where iptv-org publishes the index */
    void loadIndex(String from) throws IOException {
        loadIndex(from, false);
    }

    /** @param allowHttp whether {@code from} may be plain HTTP: only a test's own server is */
    void loadIndex(String from, boolean allowHttp) throws IOException {
        File f = new File(dir, "guides.txt");
        boolean fresh = TvRepository.fresh(f);
        if (index == null && f.exists()) {
            try {
                List<Entry> entries = new ArrayList<>();
                readIndex(f, entries, null);
                if (entries.isEmpty()) throw new IOException("Empty guide index");
                use(entries);
            } catch (IOException e) {
                fresh = false;
            }
        }
        if (fresh) return;
        try {
            // Only an index that was read can stay as it is.
            List<Entry> entries = Http.getIfChanged(from, allowHttp, f, index != null,
                    in -> keepIndex(parseIndex(in), f));
            if (entries == null) entries = cameBack(f); // the same as last time
            if (entries != null) use(entries);
        } catch (IOException e) {
            if (index == null) throw e; // an older index will do
            Diagnostics.log("The guide index couldn't be refreshed: " + e);
        }
    }

    /** Puts an index in use, and lets go of what was kept for the guide files it no longer names. */
    private void use(List<Entry> entries) {
        Index i = arrange(entries);
        index = i;
        forgetDropped(i);
        wantedChanged();
    }

    /**
     * Deletes the programs kept on disk ({@link #cacheFile}) of guide files the index no longer names: nothing else
     * would, and iptv-org's guides come and go. Those of every file it names stay, however old (they are shown
     * while a download fails: see {@link #showOlder}), and so does everything else in the folder: the index's
     * own files, and downloads still being written. On the guide's own thread, as its loads are, once per index.
     */
    private void forgetDropped(Index i) {
        Set<String> named = new HashSet<>(i.idsByFile.size() * 2);
        for (String file : i.idsByFile.keySet()) named.add(cacheFile(file).getName());
        File[] dropped = dir.listFiles((d, name) -> CACHE_NAME.matcher(name).matches() && !named.contains(name));
        if (dropped != null) for (File f : dropped) //noinspection ResultOfMethodCallIgnored
            f.delete();
    }

    /** The lists' channels, or null while they aren't known: until then, every channel of a guide file is read. */
    private volatile List<Channel> listed;
    /** The index and lists that what is loaded was last checked against. On the guide's own thread only. */
    private Index checkedIndex;
    private List<Channel> checkedListed;

    /**
     * The channels WorldTV lists (all of them, whatever the filters). Programs are read and kept, in memory and on
     * disk, for those alone: about a quarter of the channels that have a guide have no stream to play (2026-12-21
     * audit: 944 of the 3,966 guides WorldTV can use), and their programs took the room all the same.
     */
    void channels(List<Channel> all) {
        if (all == listed) return;
        listed = all;
        work.execute(this::wantedChanged);
    }

    /**
     * The ids to read from each of these guide files: those of the lists' channels, or of every channel the index
     * names in it while the lists aren't known. A file nothing is read from isn't in it.
     */
    static Map<String, Set<String>> wanted(Index i, List<Channel> all, Set<String> files) {
        Map<String, Set<String>> out = new HashMap<>();
        if (all == null) {
            for (String file : files) {
                String[] ids = i.idsByFile.get(file);
                if (ids != null) out.put(file, new HashSet<>(java.util.Arrays.asList(ids)));
            }
            return out;
        }
        for (Channel c : all) {
            List<Ref> refs = i.byChannel.get(c.id);
            if (refs == null) continue;
            for (Ref r : refs) {
                if (!files.contains(r.file)) continue;
                Set<String> ids = out.get(r.file);
                if (ids == null) out.put(r.file, ids = new HashSet<>());
                ids.add(r.id);
            }
        }
        return out;
    }

    /** {@link #wanted} for the index and lists there are now, with what was {@link #asked} about besides. */
    private Map<String, Set<String>> wantedNow(Index i, Set<String> files) {
        Map<String, Set<String>> out = wanted(i, listed, files);
        for (String file : files) {
            Set<String> more = asked.get(file);
            if (more == null) continue;
            Set<String> ids = out.get(file);
            if (ids == null) out.put(file, ids = new HashSet<>());
            ids.addAll(more);
        }
        return out;
    }

    /**
     * The index or the lists changed: what is loaded was read for the channels of before. A file that now has
     * channels it wasn't read for is due again (asked for the next time one of them shows; what is on disk says
     * what it was read for too, see {@link #readSchedule}), and one read for channels that are gone lets go of
     * their programs. On the guide's own thread.
     */
    private void wantedChanged() {
        Index i = index;
        List<Channel> all = listed;
        if (i == checkedIndex && all == checkedListed) return;
        checkedIndex = i;
        checkedListed = all;
        if (i == null || readFor.isEmpty()) return;
        Set<String> loaded = new HashSet<>(readFor.keySet());
        Map<String, Set<String>> now = wantedNow(i, loaded);
        for (String file : loaded) {
            Set<String> had = readFor.get(file), ids = now.get(file);
            if (had == null) continue;
            if (ids == null) ids = Collections.emptySet();
            if (!had.containsAll(ids)) loadedAt.remove(file);
            else if (had.size() > ids.size()) keepOnly(file, ids);
        }
    }

    /** Lets go of a loaded file's programs for every channel but these. */
    private synchronized void keepOnly(String file, Set<String> ids) {
        Map<String, Program[]> s = schedules.get(file);
        if (s == null) return;
        Map<String, Program[]> kept = new HashMap<>();
        for (Map.Entry<String, Program[]> e : s.entrySet()) if (ids.contains(e.getKey())) kept.put(e.getKey(), e.getValue());
        schedules.put(file, kept);
        readFor.put(file, ids);
    }

    /**
     * Whether a loaded guide file wasn't read for this stream's channel (the lists don't have it): then it is noted
     * as {@link #asked} about, and the file is due again, to be read for it too. Not before the lists are there: until
     * then what is on disk is used as it is (see {@link #load}), so it would be read from disk over and over; it is
     * due when they come ({@link #wantedChanged}).
     */
    private boolean unread(Ref r) {
        Set<String> read = readFor.get(r.file);
        if (read == null || read.contains(r.id)) return false;
        Set<String> more = asked.get(r.file);
        if (more == null) asked.put(r.file, more = Collections.newSetFromMap(new ConcurrentHashMap<>()));
        more.add(r.id);
        if (listed == null) return false; // looked at after noting the id, so lists that come meanwhile find it
        loadedAt.remove(r.file);
        return true;
    }

    /**
     * The programs of a stream's guide, or null while they are still to be loaded: then they are loaded in the
     * background and loaded runs afterwards (on the guide's thread).
     */
    Program[] programs(Ref r, Runnable loaded) {
        Map<String, Program[]> s = schedules.get(r.file);
        if (unread(r) || stale(r.file, System.currentTimeMillis())) request(r.file, loaded);
        if (s != null) {
            Program[] p = s.get(r.id);
            return p != null ? p : EMPTY;
        }
        return failed(r.file) ? EMPTY : null;
    }

    /** The first of a stream's programs that isn't over with that in its title ({@link Channel#norm}ed); null if none is loaded. */
    Program find(Ref ref, String title, long now) {
        Map<String, Program[]> file = ref == null ? null : schedules.get(ref.file);
        return file == null ? null : find(file.get(ref.id), title, now);
    }

    static Program find(Program[] p, String title, long now) {
        if (p != null) for (Program one : p) if (one.stop > now && Channel.has(one.title, title)) return one;
        return null;
    }

    /** Known not to load lately: its channels show no guide. */
    boolean failed(String file) {
        Long at = failedAt.get(file);
        return at != null && Util.fresh(at, System.currentTimeMillis(), RETRY_MS);
    }

    /** Keep usable listings even when a refresh failed. */
    static boolean hasListings(Program[] p, long now) {
        return p != null && p.length > 0 && p[p.length - 1].stop > now;
    }

    boolean confirmed(Ref ref, long now) {
        Map<String, Program[]> file = schedules.get(ref.file);
        return file != null && hasListings(file.get(ref.id), now);
    }

    /** Whether it has come and has a program on now. */
    boolean on(Ref ref, long now) {
        Map<String, Program[]> file = schedules.get(ref.file);
        return file != null && now(file.get(ref.id), now) != null;
    }

    /**
     * Of a feed's guides that have come: the first with a program on now, as the info about what plays takes it, else the
     * first that lists something later. Its row was empty beside a program full screen named (found 2026-12-30).
     */
    Ref showing(List<Ref> refs, String feed, long now) {
        Ref later = null;
        for (Ref r : refs) {
            Map<String, Program[]> file = r.feed.equals(feed) ? schedules.get(r.file) : null;
            Program[] listed = file != null ? file.get(r.id) : null;
            if (!hasListings(listed, now)) continue;
            if (now(listed, now) != null) return r;
            if (later == null) later = r;
        }
        return later;
    }

    /**
     * The first of a feed's guides to be downloaded, up to one with a program on now: one that lists only what comes later
     * leaves room for another that has what is on (review of 2026-12-30: that one was never asked for).
     */
    Ref toCheck(List<Ref> refs, String feed, long now) {
        for (Ref r : refs) {
            if (!r.feed.equals(feed)) continue;
            if (needsCheck(r, now)) return r;
            if (on(r, now)) return null;
        }
        return null;
    }

    boolean fileNeedsCheck(String file, long now) {
        return stale(file, now) && !failed(file);
    }

    /** Not loaded, or not within the time its programs are used for (see {@link #keepMs}). */
    private boolean stale(String file, long now) {
        Long at = loadedAt.get(file);
        return at == null || !Util.fresh(at, now, keepMs(aheadMs));
    }

    boolean needsCheck(Ref ref, long now) {
        return fileNeedsCheck(ref.file, now);
    }

    void requestFile(String file, Runnable loaded) {
        if (fileNeedsCheck(file, System.currentTimeMillis())) request(file, loaded);
    }

    private void request(String file, Runnable loaded) {
        if (failed(file) || !pending.add(file)) return;
        work.execute(() -> {
            try {
                load(file);
            } catch (IOException | RuntimeException e) {
                failedAt.put(file, System.currentTimeMillis());
                Diagnostics.log("A program guide from " + Customs.hostName(file) + " couldn't be loaded: " + e);
            } finally {
                pending.remove(file);
                arrivedFiles.add(file);
            }
            loaded.run();
        });
    }

    private void load(String file) throws IOException {
        long now = System.currentTimeMillis(), ahead = aheadMs;
        wantedChanged(); // so that what is loaded now is checked against the index and lists it is read for
        Index i = index;
        // Without an index nothing says which channels a file has: what is on disk is used as it is.
        Set<String> ids = i == null ? null : wantedNow(i, Collections.singleton(file)).get(file);
        if (i != null && ids == null) ids = Collections.emptySet();
        // Every id the index names in the file, the ones not read too: they tell which id a file's channel is.
        String[] named = i == null ? null : i.idsByFile.get(file);
        Set<String> known = named == null ? ids : new HashSet<>(java.util.Arrays.asList(named));
        if (known != null && ids != null) known.addAll(ids);
        File cache = cacheFile(file);
        long kept = cache.lastModified(); // 0 when there is none
        if (Util.fresh(kept, now, keepMs(ahead))) { // and not dated in the future, by a clock that was ahead then
            try {
                // Before the lists are there, nothing says which channels are wanted: what is on disk is used as it
                // is, and checked against the lists when they come (wantedChanged), not downloaded again for all.
                if (i != null && listed == null) {
                    java.util.concurrent.atomic.AtomicReference<Set<String>> keptFor = new java.util.concurrent.atomic.AtomicReference<>();
                    put(file, readSchedule(cache, file, ahead, null, false, keptFor), kept, ahead, keptFor.get());
                } else {
                    put(file, readSchedule(cache, file, ahead, ids, true), kept, ahead, ids);
                }
                return;
            } catch (IOException damaged) {
                // downloaded again below: unreadable, or read for other channels than these
            }
        }
        Map<String, Program[]> s;
        try {
            s = fetch.get(file, ids != null ? ids : Collections.emptySet(), known != null ? known : Collections.emptySet(), now, ahead);
        } catch (IOException e) {
            if (!schedules.containsKey(file)) showOlder(file, cache, now, ahead, ids);
            if (e instanceof CutShort) showPart(file, ((CutShort) e).read, ahead, ids);
            throw e; // failed all the same: asked for again after RETRY_MS
        }
        try {
            writeSchedule(s, cache, file, ahead, ids);
        } catch (IOException e) {
            Diagnostics.log("A program guide couldn't be kept: " + e);
        }
        put(file, s, now, ahead, ids); // read for these, as what is read from disk is
    }

    /** Uses the programs on disk, however old, while any is still to come: they stay due. */
    private void showOlder(String file, File cache, long now, long ahead, Set<String> ids) {
        try {
            Map<String, Program[]> older = readSchedule(cache, file, 0, ids, false);
            for (Program[] p : older.values()) {
                if (!hasListings(p, now)) continue;
                put(file, older, 0, ahead, ids);
                return;
            }
        } catch (IOException none) {
            // nothing to show, then
        }
    }

    /**
     * Uses what was read of a guide file before its download broke off, beside the older programs there are: a
     * channel's older ones stay where they reach further. They stay due, and aren't kept on disk as the whole file.
     */
    private void showPart(String file, Map<String, Program[]> part, long ahead, Set<String> ids) {
        Map<String, Program[]> older = schedules.get(file);
        Map<String, Program[]> all = older != null ? new HashMap<>(older) : new HashMap<>();
        for (Map.Entry<String, Program[]> e : part.entrySet()) {
            Program[] p = e.getValue();
            if (!hasListings(all.get(e.getKey()), p[p.length - 1].stop)) all.put(e.getKey(), p);
        }
        put(file, all, 0, ahead, ids);
    }

    /** Where a guide file's programs are kept on disk. */
    File cacheFile(String file) {
        return new File(dir, "g" + Integer.toHexString(file.hashCode()) + ".bin");
    }

    /** The names {@link #cacheFile} gives. */
    private static final java.util.regex.Pattern CACHE_NAME = java.util.regex.Pattern.compile("g[0-9a-f]{1,8}\\.bin");

    /** Gets a guide file's programs for these ids from where it is published. */
    interface Fetch {
        Map<String, Program[]> get(String file, Set<String> ids, Set<String> known, long now, long ahead) throws IOException;
    }

    /** {@link #download}; a test gives its own, to do without the internet. */
    Fetch fetch = Guide::download;

    private static Map<String, Program[]> download(String file, Set<String> ids, Set<String> known, long now, long ahead) throws IOException {
        HttpURLConnection c = Http.openHttps(file);
        try (InputStream raw = new Limited(new BufferedInputStream(c.getInputStream(), 65536), MAX_DOWNLOAD)) {
            return readGuide(raw, ids, known, now, ahead, MAX_UNZIPPED);
        } finally {
            c.disconnect();
        }
    }

    /**
     * Reads a guide file as it arrives, compressed or not (told by its first two bytes, whatever its name says),
     * keeping the programs of these channels from half an hour ago, as far back as the Guide ever shows, to
     * {@code ahead} from now.
     *
     * @param maxUnzipped how large a compressed file may grow once unzipped
     */
    static Map<String, Program[]> readGuide(InputStream raw, Set<String> ids, long now, long ahead, long maxUnzipped)
            throws IOException {
        return readGuide(raw, ids, ids, now, ahead, maxUnzipped);
    }

    /** @param known see {@link #parseXmltv(InputStream, Set, Set, long, long)} */
    static Map<String, Program[]> readGuide(InputStream raw, Set<String> ids, Set<String> known, long now, long ahead, long maxUnzipped)
            throws IOException {
        PushbackInputStream in = new PushbackInputStream(raw, 2);
        int first = in.read(), second = first < 0 ? -1 : in.read();
        if (second >= 0) in.unread(second);
        if (first >= 0) in.unread(first);
        InputStream xml = first == 0x1f && second == 0x8b ? new Limited(new GZIPInputStream(in, 65536), maxUnzipped) : in;
        return parseXmltv(xml, ids, known, now - HALF_HOUR, now + ahead);
    }

    void put(String file, Map<String, Program[]> s, long at, long ahead) {
        put(file, s, at, ahead, null);
    }

    /** @param ids the ids it was read for; null when that isn't known */
    private synchronized void put(String file, Map<String, Program[]> s, long at, long ahead, Set<String> ids) {
        if (ahead != aheadMs) return; // the setting changed meanwhile: it is asked for again
        if (ids != null) readFor.put(file, ids);
        else readFor.remove(file);
        schedules.put(file, s);
        loadedAt.put(file, at);
        failedAt.remove(file);
    }

    // ------------------------------------------------------------------ what's on

    /** The program on at that time, or null. */
    static Program now(Program[] p, long t) {
        int i = at(p, t);
        return i >= 0 ? p[i] : null;
    }

    /** The first program after the one on at that time (or after that time, if nothing is on), or null. */
    static Program next(Program[] p, long t) {
        int i = after(p, t);
        return p != null && i < p.length ? p[i] : null;
    }

    /**
     * The highlight on the time line, one program on (dir 1) or back (dir -1) from this time: the start of that
     * program, but never before now or after end. Where nothing is listed it moves by half an hour.
     */
    static long move(Program[] p, long cursor, int dir, long now, long end) {
        long to = cursor + dir * HALF_HOUR;
        if (p != null && p.length > 0) {
            int next = after(p, cursor);
            if (dir > 0 && next == p.length) return cursor; // the listings end here
            int before = next - 1;
            if (before >= 0 && p[before].stop > cursor) before--; // skip the current program
            to = dir > 0 ? p[next].start : before < 0 ? now : p[before].start;
        }
        return dir > 0 ? (to > end ? cursor : to) : Math.max(now, to);
    }

    /**
     * The time at the left edge, on the half hour, so that the cursor is well in view; moves only when it has to.
     *
     * @param zone how far the TV's clock is ahead of UTC, in ms: half hours are the clock's (not UTC's, which
     *             are a quarter of an hour off in Nepal, for one)
     */
    static long window(long from, long cursor, long now, long span, long zone) {
        long first = onHalfHour(now, zone);
        if (from < first) from = first;
        if (cursor < from) from = onHalfHour(cursor, zone);
        else if (cursor >= from + span * 3 / 4) from = onHalfHour(cursor, zone) - HALF_HOUR;
        return Math.max(first, from);
    }

    private static long onHalfHour(long t, long zone) {
        return t - Math.floorMod(t + zone, HALF_HOUR);
    }

    private static int at(Program[] p, long t) {
        int i = after(p, t) - 1;
        return i >= 0 && p[i].stop > t ? i : -1;
    }

    private static int after(Program[] p, long t) {
        int lo = 0, hi = p == null ? 0 : p.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (p[mid].start <= t) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    // ------------------------------------------------------------------ the index

    private static List<Entry> parseIndex(InputStream raw) throws IOException {
        List<Entry> out = new ArrayList<>();
        try (android.util.JsonReader r = new android.util.JsonReader(new InputStreamReader(
                new Limited(new BufferedInputStream(raw, 65536), 200L * 1024 * 1024), StandardCharsets.UTF_8))) {
            r.beginArray();
            while (r.hasNext()) {
                String channel = null, feed = null, site = null, siteId = null, source = null;
                r.beginObject();
                while (r.hasNext()) {
                    switch (r.nextName()) {
                        case "channel": channel = str(r); break;
                        case "feed": feed = str(r); break;
                        case "site": site = str(r); break;
                        case "site_id": siteId = str(r); break;
                        case "sources": source = source(r); break;
                        default: r.skipValue();
                    }
                }
                r.endObject();
                Entry e = entry(channel, feed, site, siteId, source);
                if (e != null) out.add(e);
            }
            r.endArray();
        } catch (IllegalStateException | NumberFormatException e) {
            throw new IOException("Unreadable guide index", e);
        }
        return out;
    }

    private static String str(android.util.JsonReader r) throws IOException {
        if (r.peek() == android.util.JsonToken.NULL) {
            r.nextNull();
            return null;
        }
        return r.nextString();
    }

    /** The ready-made file among a guide's sources, compressed when offered. */
    private static String source(android.util.JsonReader r) throws IOException {
        String plain = null, gz = null;
        if (r.peek() == android.util.JsonToken.NULL) {
            r.nextNull();
            return null;
        }
        r.beginArray();
        while (r.hasNext()) {
            String url = null, format = null;
            r.beginObject();
            while (r.hasNext()) {
                switch (r.nextName()) {
                    case "url": url = str(r); break;
                    case "format": format = str(r); break;
                    default: r.skipValue();
                }
            }
            r.endObject();
            if (url == null || !url.startsWith("https://")) continue;
            if ("GZIP".equals(format) || url.endsWith(".gz")) gz = url;
            else if (plain == null) plain = url;
        }
        r.endArray();
        return gz != null ? gz : plain;
    }

    /** A guide WorldTV can download as it is, or null: i.mjh.nz's files, or a source iptv-org lists. */
    static Entry entry(String channel, String feed, String site, String siteId, String source) {
        if (channel == null || channel.isEmpty()) return null;
        String f = feed != null ? feed : "";
        if ("i.mjh.nz".equals(site) && siteId != null) {
            int hash = siteId.indexOf('#');
            if (hash <= 0 || hash == siteId.length() - 1) return null;
            String path = siteId.substring(0, hash);
            if (path.contains("..")) return null;
            return new Entry(channel, f, MJH + path + ".xml.gz", siteId.substring(hash + 1));
        }
        if (source != null) return new Entry(channel, f, source, feed != null ? channel + "@" + feed : channel);
        return null;
    }

    /**
     * Every guide of each stream, the one to try first in front: i.mjh.nz's, and among those the file most other
     * streams use, so fewer files are downloaded; the large catch-all files come last. The others stand in when
     * a file turns out to have nothing (some are no longer updated).
     */
    static Index arrange(List<Entry> entries) {
        Map<String, Integer> uses = new HashMap<>();
        for (Entry e : entries) uses.merge(e.file, 1, Integer::sum);
        List<Entry> sorted = new ArrayList<>(entries);
        Collections.sort(sorted, (a, b) -> {
            int ours = Boolean.compare(b.file.startsWith(MJH), a.file.startsWith(MJH));
            return ours != 0 ? ours : uses.get(b.file) - uses.get(a.file);
        });
        Map<String, List<Ref>> out = new HashMap<>();
        Map<String, Set<String>> ids = new HashMap<>();
        for (Entry e : sorted) {
            List<Ref> l = out.get(e.channel);
            if (l == null) out.put(e.channel, l = new ArrayList<>(1));
            l.add(new Ref(e.feed, e.file, e.id));
            Set<String> inFile = ids.get(e.file);
            if (inFile == null) ids.put(e.file, inFile = new java.util.LinkedHashSet<>());
            inFile.add(e.id);
        }
        Map<String, String[]> idsByFile = new HashMap<>(ids.size() * 2);
        for (Map.Entry<String, Set<String>> f : ids.entrySet()) idsByFile.put(f.getKey(), f.getValue().toArray(new String[0]));
        return new Index(out, idsByFile);
    }

    /**
     * Keeps the index just downloaded, without the files that are gone. Those are kept aside in the same file:
     * while the server's index stays the same, only they are checked again (see {@link #cameBack}).
     *
     * @return the entries kept
     */
    static List<Entry> keepIndex(List<Entry> entries, File f) throws IOException {
        writeIndex(entries, dropMissing(entries), f);
        return entries;
    }

    /**
     * The server's index is the same as last time: only the files that were gone then are checked again, and
     * those the server says are back join the index (the file is written again only then). One that couldn't be
     * checked stays left out until the next time.
     *
     * @return the entries in use now, or null when none came back
     */
    static List<Entry> cameBack(File f) throws IOException {
        List<Entry> entries = new ArrayList<>(), gone = new ArrayList<>();
        readIndex(f, entries, gone);
        if (gone.isEmpty()) return null;
        Map<String, Boolean> missing = checkMissing(gone);
        List<Entry> back = new ArrayList<>();
        gone.removeIf(e -> Boolean.FALSE.equals(missing.get(e.file)) && back.add(e));
        if (back.isEmpty()) return null;
        entries.addAll(back);
        writeIndex(entries, gone, f);
        return entries;
    }

    /**
     * iptv-org's list can name files that are gone: those would only look like a guide until they are opened.
     *
     * @return the entries left out
     */
    private static List<Entry> dropMissing(List<Entry> entries) throws IOException {
        Map<String, Boolean> missing = checkMissing(entries); // one that couldn't be checked is tried when it's needed
        List<Entry> gone = new ArrayList<>();
        entries.removeIf(e -> Boolean.TRUE.equals(missing.get(e.file)) && gone.add(e));
        return gone;
    }

    /** How many guide files are checked at a time: the first index waits for all of them, and each only waits for its server. */
    private static final int CHECKS = 6;

    /**
     * Guide file → whether it is gone. One that can't be checked isn't in it, nor are the other files of its server
     * not begun by then; nor any not begun once {@link #CHECKS} failed in a row: without a network, that takes the
     * time of one check, not of one for every file.
     *
     * @throws java.io.InterruptedIOException when the guide was shut down meanwhile: nothing is kept of half a check
     */
    private static Map<String, Boolean> checkMissing(List<Entry> entries) throws IOException {
        Set<String> files = new java.util.LinkedHashSet<>();
        for (Entry e : entries) files.add(e.file);
        Map<String, Boolean> missing = new ConcurrentHashMap<>();
        if (files.isEmpty()) return missing;
        java.util.concurrent.atomic.AtomicReference<Exception> failed = new java.util.concurrent.atomic.AtomicReference<>();
        // The servers that didn't answer, and how many checks failed one after the other with none answered between.
        Set<String> down = ConcurrentHashMap.newKeySet();
        java.util.concurrent.atomic.AtomicInteger inARow = new java.util.concurrent.atomic.AtomicInteger();
        List<java.util.concurrent.Callable<Void>> checks = new ArrayList<>(files.size());
        for (String file : files) {
            String server = server(file);
            checks.add(() -> {
                // A server that didn't answer isn't asked about its other files; and when as many in a row failed
                // as are checked at a time, it is the network: nothing more is asked.
                if (down.contains(server) || inARow.get() >= CHECKS) return null;
                try {
                    missing.put(file, Http.isMissing(file));
                    inARow.set(0);
                } catch (IOException | RuntimeException e) {
                    down.add(server);
                    inARow.incrementAndGet();
                    failed.compareAndSet(null, e); // told once, below
                }
                return null;
            });
        }
        ExecutorService checkers = Executors.newFixedThreadPool(Math.min(CHECKS, files.size()),
                r -> Util.thread(r, "guide check", Thread.MIN_PRIORITY, true));
        try {
            checkers.invokeAll(checks); // until the last one is done
        } catch (InterruptedException e) {
            throw new java.io.InterruptedIOException();
        } finally {
            checkers.shutdownNow();
        }
        if (failed.get() != null) Diagnostics.log("The program guides couldn't all be checked: " + failed.get());
        return missing;
    }

    /** The server a guide file is on (its name and port), or the address itself when it has none to read. */
    private static String server(String file) {
        try {
            String server = java.net.URI.create(file).getAuthority();
            return server != null ? server : file;
        } catch (IllegalArgumentException e) {
            return file;
        }
    }

    /** The fifth field of the line of an entry whose file was gone (older versions skip lines of five fields). */
    private static final String GONE = "gone";

    private static void writeIndex(List<Entry> entries, List<Entry> gone, File f) throws IOException {
        Util.writeAtomically(f, raw -> {
            BufferedWriter w = new BufferedWriter(new OutputStreamWriter(raw, StandardCharsets.UTF_8));
            for (Entry e : entries) writeEntry(w, e, "\n");
            for (Entry e : gone) writeEntry(w, e, "\t" + GONE + "\n");
            w.flush();
        });
    }

    private static void writeEntry(BufferedWriter w, Entry e, String end) throws IOException {
        w.write(e.channel + "\t" + e.feed + "\t" + e.file + "\t" + e.id + end);
    }

    /**
     * Reads the index kept on disk.
     *
     * @param gone where the entries whose files were gone go; null to skip them
     */
    private static void readIndex(File f, List<Entry> entries, List<Entry> gone) throws IOException {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) {
                String[] p = line.split("\t", -1);
                if (p.length == 4) entries.add(new Entry(p[0], p[1], p[2], p[3]));
                else if (gone != null && p.length == 5 && GONE.equals(p[4])) gone.add(new Entry(p[0], p[1], p[2], p[3]));
            }
        }
    }

    // ------------------------------------------------------------------ XMLTV

    /**
     * Reads an XMLTV file as it arrives, keeping only the programs of these channels that overlap the given
     * time. Programs come out by start time, without overlaps. A file that turns out to be broken part way (a
     * name XML doesn't know, such as &amp;nbsp;, or XML that ends too early) keeps what was read before that. One
     * whose download breaks off fails with what was read ({@link CutShort}): the rest is there to be asked for again.
     */
    static Map<String, Program[]> parseXmltv(InputStream in, Set<String> ids, long from, long to) throws IOException {
        return parseXmltv(in, ids, ids, from, to);
    }

    /** A guide file's download broke off after some of its programs were read. */
    static final class CutShort extends IOException {
        final transient Map<String, Program[]> read;

        CutShort(Map<String, Program[]> read, IOException cause) {
            super("Broke off part way: " + cause, cause);
            this.read = read;
        }
    }

    /**
     * @param ids   the channels whose programs are kept
     * @param known every id the index names in this file, ids among them: two of them that end the same way aren't
     *              told apart by their end, whether both are kept or one
     */
    static Map<String, Program[]> parseXmltv(InputStream in, Set<String> ids, Set<String> known, long from, long to) throws IOException {
        Map<String, List<Program>> found = new HashMap<>();
        // Plex puts its own prefix before a channel's id, and changes it from time to time ("prefix-id"): an id
        // the file doesn't have is found by what follows the dash, when only one of the ids ends that way.
        Map<String, String> byEnd = new HashMap<>();
        Set<String> endsTwice = new HashSet<>();
        for (String id : known) {
            int dash = id.lastIndexOf('-');
            if (dash > 0 && dash < id.length() - 1 && byEnd.put(id.substring(dash + 1), id) != null) {
                endsTwice.add(id.substring(dash + 1));
            }
        }
        byEnd.keySet().removeAll(endsTwice);
        if (known != ids) byEnd.values().retainAll(ids); // an end that is a channel's alone, but of one that isn't kept
        // Id → the file's channel whose programs are kept for it: the id itself, or the first one found by its end.
        // Another channel that only ends the same way is a different one.
        Map<String, String> foundAs = new HashMap<>();
        // Channel → when its first program after the time kept starts: when the one before it ends, if the file
        // doesn't say.
        Map<String, Long> after = new HashMap<>();
        // Channel → when its programs that aren't kept start (over, or without a title): they end the one before too.
        Map<String, Skipped> skipped = new HashMap<>();
        Map<String, String> titles = new HashMap<>(); // the same shows come back all day: each title is kept once
        IOException brokeOff = null;
        try {
            XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
            XmlPullParser x = factory.newPullParser();
            x.setInput(in, null);
            String channel = null, title = null;
            long start = 0, stop = 0;
            boolean inTitle = false, inDescription = false, wanted = false;
            String description = "";
            StringBuilder summary = new StringBuilder();
            for (int ev = x.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = x.next()) {
                if (ev == XmlPullParser.START_TAG) {
                    String tag = x.getName();
                    if ("programme".equals(tag)) {
                        channel = keptAs(x.getAttributeValue(null, "channel"), ids, byEnd, foundAs, found, after, skipped);
                        wanted = false;
                        if (channel != null) { // the times of only the channels kept are worked out
                            start = time(x.getAttributeValue(null, "start"));
                            stop = time(x.getAttributeValue(null, "stop")); // may be left out
                            if (start >= to) after.merge(channel, start, Math::min);
                            wanted = start > 0 && start < to && (stop == 0 || stop > start && stop > from);
                        }
                        title = null;
                        description = "";
                    } else if (wanted && "desc".equals(tag) && description.isEmpty()) {
                        inDescription = true;
                        summary.setLength(0);
                    } else if (wanted && "title".equals(tag) && title == null) {
                        inTitle = true;
                        title = "";
                    }
                } else if (ev == XmlPullParser.TEXT && inTitle) {
                    title += x.getText();
                } else if (ev == XmlPullParser.TEXT && inDescription && summary.length() <= MAX_DESCRIPTION) {
                    String part = x.getText();
                    summary.append(part, 0, Math.min(part.length(), MAX_DESCRIPTION + 1 - summary.length()));
                } else if (ev == XmlPullParser.END_TAG) {
                    String tag = x.getName();
                    if ("desc".equals(tag) && inDescription) {
                        inDescription = false;
                        if (summary.length() > MAX_DESCRIPTION) {
                            int cut = MAX_DESCRIPTION - 1;
                            if (Character.isHighSurrogate(summary.charAt(cut - 1))) cut--;
                            summary.setLength(cut);
                            summary.append('…');
                        }
                        description = tidyDescription(summary.toString().trim());
                    } else if ("title".equals(tag)) inTitle = false;
                    else if ("programme".equals(tag)) {
                        if (wanted && title != null) title = title.trim();
                        if (wanted && title != null && !title.isEmpty()
                                && !title.equalsIgnoreCase("No guide information available at this time")
                                && !title.equalsIgnoreCase("No guide information available at this time.")) {
                            List<Program> l = found.get(channel);
                            if (l == null) found.put(channel, l = new ArrayList<>());
                            if (description.equalsIgnoreCase(title)) description = "";
                            l.add(new Program(start, stop, DataFile.same(titles, title), DataFile.same(titles, description)));
                        } else if (channel != null && start > 0 && start < to) {
                            skipped.computeIfAbsent(channel, k -> new Skipped()).add(start, from);
                        }
                        wanted = false;
                    }
                }
            }
        } catch (XmlPullParserException e) {
            if (found.isEmpty()) throw new IOException("Unreadable guide", e);
            Diagnostics.log("A program guide was read up to an error in it: " + e);
        } catch (IOException e) {
            brokeOff = e;
        }
        Map<String, Program[]> out = new HashMap<>();
        for (Map.Entry<String, List<Program>> e : found.entrySet()) {
            List<Program> l = e.getValue();
            Collections.sort(l, (a, b) -> Long.compare(a.start, b.start));
            List<Program> clean = new ArrayList<>(l.size());
            for (int i = 0; i < l.size(); i++) {
                Program p = l.get(i);
                long stop = p.stop;
                if (stop == 0) { // XMLTV may leave out when a program ends: when the next one starts
                    int next = i + 1;
                    while (next < l.size() && l.get(next).start == p.start) next++;
                    Long later = after.get(e.getKey());
                    stop = next < l.size() ? l.get(next).start : later != null ? later : 0;
                }
                // One that isn't kept (over by now, or without a title) ends it where it starts, as one that is kept
                // does below: so a program ends at the same time whenever the file is read.
                Skipped others = skipped.get(e.getKey());
                long other = others != null ? others.after(p.start) : 0;
                if (other > 0 && (stop == 0 || other < stop)) stop = other;
                if (stop <= from) continue; // over, or nothing after it to tell
                if (stop != p.stop) p = new Program(p.start, stop, p.title, p.description);
                if (!clean.isEmpty()) {
                    Program before = clean.get(clean.size() - 1);
                    if (p.start == before.start) continue; // a repeated listing keeps the first
                    if (p.start < before.stop) { // the one before ends where this one starts (owner, 2026-12-26)
                        clean.remove(clean.size() - 1);
                        if (p.start > from) clean.add(new Program(before.start, p.start, before.title, before.description));
                    }
                }
                clean.add(p);
            }
            if (!clean.isEmpty()) out.put(e.getKey(), clean.toArray(new Program[0]));
        }
        if (brokeOff != null) throw out.isEmpty() ? brokeOff : new CutShort(out, brokeOff);
        return out;
    }

    /**
     * When a channel's programs that aren't kept start. A program the file gives no stop ends at the first of them
     * after it; one before the time kept ends a program that is over by then, whichever it is. So of those (most of
     * them: a guide file holds days that are over) only the latest is held, and each of the few after it.
     */
    static final class Skipped {
        /** The latest start up to the time kept; 0 for none. */
        private long latestBefore;
        /** The starts after it, in order; null for none. */
        private java.util.TreeSet<Long> later;

        void add(long start, long from) {
            if (start <= from) {
                latestBefore = Math.max(latestBefore, start);
            } else {
                if (later == null) later = new java.util.TreeSet<>();
                later.add(start);
            }
        }

        /**
         * Where a program starting then ends by these: when the first of them after it starts, or, when that is up
         * to the time kept, another that is too (the program is over either way); 0 when none starts after it.
         */
        long after(long start) {
            if (latestBefore > start) return latestBefore;
            Long next = later != null ? later.higher(start) : null;
            return next != null ? next : 0;
        }

        /** How many starts are held. */
        int held() {
            return (latestBefore > 0 ? 1 : 0) + (later != null ? later.size() : 0);
        }
    }

    /**
     * The id a programme's channel is kept as, or null when none: the channel's own id, or the one it is found as
     * by what follows its dash (see {@link #parseXmltv}). Once the file turns out to have the id itself, what was
     * kept for it from a channel that only ends the same way is let go.
     */
    private static String keptAs(String channel, Set<String> ids, Map<String, String> byEnd, Map<String, String> foundAs,
                                 Map<String, List<Program>> found, Map<String, Long> after,
                                 Map<String, Skipped> skipped) {
        if (channel == null) return null;
        if (ids.contains(channel)) {
            String before = foundAs.put(channel, channel);
            if (before != null && !before.equals(channel)) {
                found.remove(channel);
                after.remove(channel);
                skipped.remove(channel);
            }
            return channel;
        }
        int dash = channel.lastIndexOf('-');
        String id = dash > 0 && !byEnd.isEmpty() ? byEnd.get(channel.substring(dash + 1)) : null;
        if (id == null) return null;
        String before = foundAs.putIfAbsent(id, channel);
        return before == null || before.equals(channel) ? id : null;
    }

    /**
     * XMLTV's "20261213193700 +0000" (the seconds may be missing, and the offset: then UTC), or 0. Worked out
     * in plain numbers: a guide has hundreds of thousands of these.
     */
    static long time(String s) {
        if (s == null) return 0;
        s = s.trim();
        if (s.length() < 12) return 0;
        int year = digits(s, 0, 4), month = digits(s, 4, 6), day = digits(s, 6, 8), hour = digits(s, 8, 10),
                minute = digits(s, 10, 12), second = s.length() >= 14 ? Math.max(0, digits(s, 12, 14)) : 0;
        if (year < 0 || month < 1 || month > 12 || day < 1 || day > 31 || hour < 0 || hour > 23 || minute < 0
                || minute > 59) return 0;
        long t = ((daysSince1970(year, month, day) * 24 + hour) * 60 + minute) * 60_000L + second * 1000L;
        // Its hours from UTC, after the time: with a space in between, as nearly every guide writes it, or without.
        int z = Math.min(s.length(), 12);
        while (z < s.length() && s.charAt(z) != ' ' && s.charAt(z) != '+' && s.charAt(z) != '-') z++;
        if (z < s.length()) {
            while (z < s.length() && s.charAt(z) == ' ') z++;
            if (z + 5 <= s.length() && (s.charAt(z) == '+' || s.charAt(z) == '-')) {
                int h = digits(s, z + 1, z + 3), m = digits(s, z + 3, z + 5);
                if (h < 0 || m < 0) return 0;
                t -= (s.charAt(z) == '-' ? -1 : 1) * (h * 60L + m) * 60_000L;
            }
        }
        return t;
    }

    /** The number written from start to end, or -1 when that isn't all digits. */
    private static int digits(String s, int start, int end) {
        int n = 0;
        for (int i = start; i < end; i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return -1;
            n = n * 10 + c - '0';
        }
        return n;
    }

    /** The days from 1 January 1970 to that date, in the Gregorian calendar (Howard Hinnant's days_from_civil). */
    private static long daysSince1970(int year, int month, int day) {
        int y = month <= 2 ? year - 1 : year;
        int era = Math.floorDiv(y, 400), ofEra = y - era * 400;
        int ofYear = (153 * (month > 2 ? month - 3 : month + 9) + 2) / 5 + day - 1;
        return era * 146_097L + ofEra * 365 + ofEra / 4 - ofEra / 100 + ofYear - 719_468;
    }

    // ------------------------------------------------------------------ kept on disk

    /**
     * Keeps a guide file's programs, made from that file for this long ahead.
     *
     * @param readFor the ids the guide file was read for, which a later read may ask more than; null when unknown
     */
    static void writeSchedule(Map<String, Program[]> s, File f, String file, long ahead, Set<String> readFor) throws IOException {
        DataFile.write(f, CACHE_FORMAT, file, out -> {
            out.writeLong(ahead);
            out.writeInt(readFor == null ? -1 : readFor.size());
            if (readFor != null) for (String id : readFor) DataFile.put(out, id);
            out.writeInt(s.size());
            for (Map.Entry<String, Program[]> e : s.entrySet()) {
                DataFile.put(out, e.getKey());
                out.writeInt(e.getValue().length);
                for (Program p : e.getValue()) {
                    out.writeLong(p.start);
                    out.writeLong(p.stop);
                    DataFile.put(out, p.description);
                    DataFile.put(out, p.title.length() > 200 ? p.title.substring(0, 200) : p.title);
                }
            }
        });
    }

    /**
     * What was kept, if it was made from that file and reaches as far ahead as asked for.
     *
     * @param ids   the channels to keep the programs of; null for all it has
     * @param whole whether it must have been read for every one of ids: if not (the lists or the index have channels
     *              since that it wasn't read for), it fails, and the guide file is downloaded again
     */
    static Map<String, Program[]> readSchedule(File f, String file, long ahead, Set<String> ids, boolean whole) throws IOException {
        return readSchedule(f, file, ahead, ids, whole, null);
    }

    /** @param keptFor is given the ids the file was read for when it was kept (null: it doesn't say); may be null */
    private static Map<String, Program[]> readSchedule(File f, String file, long ahead, Set<String> ids, boolean whole,
            java.util.concurrent.atomic.AtomicReference<Set<String>> keptFor) throws IOException {
        return DataFile.read(f, CACHE_FORMAT, file, in -> {
            if (in.readLong() < ahead) throw new IOException("Outdated");
            int readFor = in.readInt();
            Set<String> lacking = whole && ids != null ? new HashSet<>(ids) : Collections.emptySet();
            Set<String> was = keptFor != null && readFor >= 0 ? new HashSet<>() : null;
            for (int n = readFor; n > 0; n--) {
                String id = DataFile.get(in, null);
                if (!lacking.isEmpty()) lacking.remove(id);
                if (was != null) was.add(id);
            }
            if (keptFor != null) keptFor.set(was);
            if (!lacking.isEmpty()) throw new IOException("Read for other channels");
            Map<String, Program[]> s = new HashMap<>();
            Map<String, String> same = new HashMap<>(); // the same shows come back all day: each text is kept once
            for (int n = in.readInt(); n > 0; n--) {
                String id = DataFile.get(in, null);
                // A channel the lists no longer have is read past: its programs, and their texts, aren't kept.
                boolean keep = ids == null || ids.contains(id);
                int count = in.readInt();
                Program[] p = keep ? new Program[count] : null;
                for (int i = 0; i < count; i++) {
                    long start = in.readLong(), stop = in.readLong();
                    String description = DataFile.get(in, keep ? same : null), title = DataFile.get(in, keep ? same : null);
                    if (keep) p[i] = new Program(start, stop, title, tidyDescription(description)); // tidied: also in guides saved before it
                }
                if (keep) s.put(id, p);
            }
            return s;
        });
    }

    /** Stops a download that grows past a limit. */
    private static final class Limited extends FilterInputStream {
        private long left;

        Limited(InputStream in, long max) {
            super(in);
            left = max;
        }

        @Override
        public int read() throws IOException {
            if (left <= 0) throw new IOException("Download too large");
            int b = super.read();
            if (b >= 0) left--;
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (left <= 0) throw new IOException("Download too large");
            int n = super.read(b, off, (int) Math.min(len, left));
            if (n > 0) left -= n;
            return n;
        }
    }
}
