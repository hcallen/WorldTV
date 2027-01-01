package app.worldtv;

import android.util.JsonReader;
import android.util.JsonToken;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Live TV channels from the iptv-org community database (https://github.com/iptv-org/api), with the channels
 * Free-TV/IPTV's playlist and Famelack's list add to it ({@link ExtraChannels}). Files are cached on the device and
 * refreshed as often as Settings says.
 */
final class TvRepository {
    static final String API = "https://iptv-org.github.io/api/";
    /** How old the downloaded lists may get before they are fetched again (Settings, Refresh lists). */
    static volatile long maxAgeMs = Util.DAY_MS;
    static final String UNSORTED = "ZZ";

    /** The row in the lists of countries for what has none, TV's and radio's alike: a plain flag, as the globe is All countries' and 🌐 the languages'. */
    static Group unsorted(int count) {
        return new Group(Group.COUNTRY, UNSORTED, "🚩  " + I18n.t("Other / unsorted"), count);
    }

    interface Progress {
        void update(String message);
    }

    static final class Data {
        final List<Channel> all;
        final Map<String, List<Channel>> byCountry;
        final Map<String, List<Channel>> byCategory;
        final List<Group> countries;
        final List<Group> categories;
        /** Whether the Recently added filter has anything to show: not before an update has added something. */
        final boolean anyAdded;
        /**
         * The channels updates added something for within the days that is marked new for ({@link Channel#added}),
         * and the addresses of what they added.
         */
        final Set<String> addedIds, addedStreams;

        Data(List<Channel> all, Map<String, List<Channel>> byCountry, Map<String, List<Channel>> byCategory,
             List<Group> countries, List<Group> categories) {
            this(all, byCountry, byCategory, countries, categories, Collections.emptySet());
        }

        /** What updates added, as kept ({@link #markAgain} marks by it); null without. */
        final NewMarks marks;
        /** When one of the channels marked new stops being new: marked again then ({@link #markAgain}). */
        final long newUntil;

        Data(List<Channel> all, Map<String, List<Channel>> byCountry, Map<String, List<Channel>> byCategory,
             List<Group> countries, List<Group> categories, Set<String> addedStreams) {
            this(all, byCountry, byCategory, countries, categories, addedStreams, null, Long.MAX_VALUE);
        }

        Data(List<Channel> all, Map<String, List<Channel>> byCountry, Map<String, List<Channel>> byCategory,
             List<Group> countries, List<Group> categories, Set<String> addedStreams, NewMarks marks, long newUntil) {
            this(all, byCountry, byCategory, countries, categories, addedStreams, null, marks, newUntil);
        }

        /** @param addedIds the channels marked new, or null: those whose {@link Channel#added} says so */
        Data(List<Channel> all, Map<String, List<Channel>> byCountry, Map<String, List<Channel>> byCategory,
             List<Group> countries, List<Group> categories, Set<String> addedStreams, Set<String> addedIds,
             NewMarks marks, long newUntil) {
            this.marks = marks;
            this.newUntil = newUntil;
            this.all = all;
            this.byCountry = byCountry;
            this.byCategory = byCategory;
            this.countries = countries;
            this.categories = categories;
            Set<String> ids = addedIds;
            if (ids == null) {
                ids = new java.util.HashSet<>();
                for (Channel c : all) if (c.added) ids.add(c.id);
            }
            anyAdded = !ids.isEmpty();
            this.addedIds = ids;
            this.addedStreams = addedStreams;
        }

        /** When a channel that is new was added: its newest stream among those marked new; 0 for one that isn't. */
        long addedAt(Channel c) {
            long newest = 0;
            if (marks != null) for (Channel.Source s : c.sources) {
                if (addedStreams.contains(s.url)) newest = Math.max(newest, marks.at(markKey(c, s)));
            }
            return newest;
        }

        // Intersect from the smaller index. Callers check both filters in catalog order.
        List<Channel> pickerSource(String country, String category) {
            if (category != null) {
                List<Channel> categoryRows = byCategory.getOrDefault(category, Collections.emptyList());
                if (country == null) return categoryRows;
                List<Channel> countryRows = byCountry.getOrDefault(country, Collections.emptyList());
                return countryRows.size() < categoryRows.size() ? countryRows : categoryRows;
            }
            if (country != null) return byCountry.getOrDefault(country, Collections.emptyList());
            return all;
        }
    }

    private static final class Info {
        String name, country;
        String[] categories, altNames;
        boolean nsfw, closed;
    }

    private interface ObjectHandler {
        void handle(JsonReader r) throws IOException;
    }

    private volatile Data data;

    Data data() {
        return data;
    }

    /** The streams: what an update brings most of, and what Refresh channel list is dated by ({@link #updatedAt}). */
    private static final String STREAMS = "streams.json";
    static final String[] FILES = {"countries.json", "categories.json", "channels.json", "logos.json", STREAMS, "feeds.json",
            "blocklist.json", ExtraChannels.FREE_TV, ExtraChannels.FAMELACK};
    private static final String CATALOG = "catalog.bin", ADDED = "added.bin";
    /**
     * 3: each new stream, by its channel, with when it came ({@link NewMarks}); 2 had those of the last update alone,
     * its channels and their streams' addresses, still read once (dated as the file is).
     */
    static final int ADDED_FORMAT = 3, ADDED_FORMAT_LAST_ONLY = 2;
    /** Raise when the layout or what is merged into the catalog changes. */
    private static final int CATALOG_FORMAT = 4;

    /** Everything taken from the downloaded files, before anything that depends on the menu language. */
    static final class Catalog {
        final Map<String, String[]> countries = new HashMap<>(); // code → name, flag
        final Map<String, String> categoryNames = new HashMap<>();
        List<Channel> all = new ArrayList<>(); // A–Z
        /** The menu language {@code all} is A to Z in ({@link I18n#sortLanguage}); null when in none for sure. */
        String sortedIn;
        /** What is different from the catalog it took the place of; null when there was none, or it wasn't merged just now. */
        Changes changes;
        /** The addresses of the streams added within the days they are marked new for ({@link #markAdded}). */
        Set<String> addedStreams = java.util.Collections.emptySet();
        /** What updates added, as kept: from the update that made this catalog, or else read ({@link #markAdded}). */
        NewMarks marks;
        /** When one of the channels marked new stops being new. */
        long newUntil = Long.MAX_VALUE;
        /** Every list was had and read: a channel missing from it is gone, not only out of a list that failed this time. */
        boolean whole;
    }

    /** What an update of the lists changed, in channels. */
    static final class Changes {
        /** Channels that weren't there, those there with more streams than before, and those gone. */
        final int added, grown, removed;

        Changes(int added, int grown, int removed) {
            this.added = added;
            this.grown = grown;
            this.removed = removed;
        }

        /** @param ids {@link #addedIds} of the same two lists */
        static Changes between(List<Channel> before, List<Channel> now, Set<String> ids) {
            Set<String> had = idsOf(before), has = idsOf(now);
            int grown = 0, removed = 0;
            for (String id : ids) if (had.contains(id)) grown++;
            for (String id : addedIds(now, before)) if (!has.contains(id)) removed++; // the other way round: what is there no more
            return new Changes(ids.size() - grown, grown, removed);
        }

        private static Set<String> idsOf(List<Channel> channels) {
            Set<String> out = new java.util.HashSet<>();
            for (Channel c : channels) out.add(c.id);
            return out;
        }
    }

    private volatile Changes changes;
    /**
     * Refreshes in the background changed the lists since the list on screen was made: they are only for the next
     * start, so Refresh channel list, which shows them now, tells what changed from the list on screen, not "Nothing
     * new" (nor what two refreshes changed one after the other, twice).
     */
    private boolean notShownYet;

    /** What the last load that merged the lists anew changed ({@link Catalog#changes}). */
    Changes changes() {
        return changes;
    }

    /**
     * Reads the merged catalog kept from an earlier start, which takes a fraction of the time the downloaded
     * files do. Lists due for a refresh are still shown at once; see {@link #refresh}. So is a catalog made from
     * other lists than those on disk (WorldTV was closed while a refresh was putting new ones there): making it again
     * can take a while, and waits for the refresh, which is due then ({@link #due}).
     */
    synchronized void load(File dir, boolean force, Progress p) throws IOException {
        load(dir, API, force, p);
    }

    /** @param from where the lists are published */
    synchronized void load(File dir, String from, boolean force, Progress p) throws IOException {
        File merged = new File(dir, CATALOG);
        if (!force) {
            Catalog saved = null;
            boolean behind = behind(dir);
            try {
                saved = read(merged, null);
            } catch (IOException missingOrOutdated) {
                // made again below
            }
            if (saved != null) {
                String inOrderFor = saved.sortedIn;
                show(saved, dir);
                notShownYet = false; // on screen now
                // Put in order for another menu language just now: saved so, or every start did that over again
                // until a list changed. Not one behind the lists: it would pass for made from them, and the refresh
                // saves another in its place.
                if (!behind && !saved.sortedIn.equals(inOrderFor)) {
                    try {
                        write(saved, merged, signature(dir));
                    } catch (IOException e) {
                        // in order again at the next start
                    }
                }
                return;
            }
        }
        try {
            Catalog now = update(dir, from, force, p, null, notShownYet ? data.all : null);
            changes = now.changes;
            notShownYet = false;
            show(now, dir);
        } catch (IOException e) {
            if (force) { // Refresh channel list says so; what is on screen stays
                if (data == null) { // nothing is (WorldTV opened in Radio): the lists on disk, then
                    try {
                        load(dir, from, false, p);
                    } catch (IOException none) {
                        // the failure stands
                    }
                }
            }
            throw e; // no channels merged earlier either, from whatever downloads: they would have shown above
        }
    }

    /**
     * Puts a catalog on screen, marked by the days chosen in Mark as new for. Days chosen while it was being marked
     * were marked again on the lists before it ({@link #markAgain}), so it is marked again by them now.
     */
    void show(Catalog c, File dir) {
        long forMs = newForMs;
        Data d = arrange(markAdded(c, dir));
        Runnable hold = beforeMarked;
        if (hold != null) hold.run();
        data = d;
        if (newForMs != forMs) markAgain();
    }

    /**
     * Threads to read the lists on, side by side. They work at the priority of the thread that asks: the lists
     * refreshed in the background for the next start mustn't take the processor from what is playing (a pool's
     * threads would otherwise start at the normal priority, whoever made them).
     */
    static java.util.concurrent.ExecutorService readers(int threads) {
        int priority = Thread.currentThread().getPriority();
        return java.util.concurrent.Executors.newFixedThreadPool(threads,
                task -> Util.thread(task, "List reader", priority, false));
    }

    /**
     * Runs work that can wait (the lists refreshed for the next start) at the lowest priority, with the threads it
     * reads the lists on; the thread has its own priority again afterwards.
     */
    static void behindTheRest(Runnable work) {
        Thread self = Thread.currentThread();
        int priority = self.getPriority();
        self.setPriority(Thread.MIN_PRIORITY);
        try {
            work.run();
        } finally {
            self.setPriority(priority);
        }
    }

    /** Some list is older than the Refresh lists setting, or the merged catalog is behind the lists. */
    static boolean due(File dir) {
        if (behind(dir)) return true;
        for (String name : FILES) {
            if (extraList(name) && !new File(dir, "blocklist.json").exists()) continue;
            if (!fresh(new File(dir, name))) return true;
        }
        return false;
    }

    /**
     * The merged catalog on disk is whole, but was made from other lists than those there now: a refresh put new ones
     * in place and WorldTV was closed before it had merged them. Told from the catalog's start and end, not read.
     */
    private static boolean behind(File dir) {
        File merged = new File(dir, CATALOG);
        return whole(merged, null) && !whole(merged, signature(dir));
    }

    private static boolean whole(File merged, String signature) {
        return Util.succeeds(() -> DataFile.read(merged, CATALOG_FORMAT, signature,
                in -> in.skipBytes(in.available() - 4))); // up to the format it ends with
    }

    /**
     * Downloads the lists that are due and merges them for the next start; what is on screen stays as it is.
     *
     * @return the catalog that made, for {@link #showRefreshed}; null when nothing changed
     */
    synchronized Catalog refresh(File dir) throws IOException {
        return refresh(dir, API);
    }

    /**
     * @param from where the lists are published. The server is asked only for what changed: a list it says is
     *             unchanged keeps its file as it is, and when none changed the merged catalog stays as it is too,
     *             unless it is behind the lists already there.
     */
    synchronized Catalog refresh(File dir, String from) throws IOException {
        Catalog c = update(dir, from, false, m -> { }, behind(dir) ? null : signature(dir), null);
        if (c != null && data != null) notShownYet = true;
        return c;
    }

    /** What {@link #refresh} just made is on screen from now on, not only from the next start. */
    synchronized void showRefreshed(Catalog c, File dir) {
        show(c, dir);
        notShownYet = false;
    }

    /**
     * Which downloads a merged catalog was made from. A list the server found unchanged keeps its file untouched
     * (see {@link Http#download(String, File, boolean)}), so the signature changes only with new content.
     */
    static String signature(File dir) {
        StringBuilder b = new StringBuilder();
        for (String name : FILES) {
            File f = new File(dir, name);
            b.append(f.length()).append('@').append(f.lastModified()).append(' ');
        }
        return b.toString();
    }

    /** A list the catalog can do without: languages, and the lists that only add channels (with their blocklist). */
    private static boolean optional(String name) {
        return name.equals("feeds.json") || name.equals("blocklist.json") || extraList(name);
    }

    private static boolean extraList(String name) {
        return name.equals(ExtraChannels.FREE_TV) || name.equals(ExtraChannels.FAMELACK);
    }

    /** A list the catalog can do without, or null when there is none to read. */
    private static File optionalFetch(String from, String name, File dir, boolean force, Progress p, Set<String> silent) {
        try {
            File f = fetch(from, name, dir, force, p, silent);
            return f.exists() ? f : null; // asked for lately and not to be had
        } catch (IOException e) {
            return null;
        }
    }

    /** Beside an optional list: its time says when it was last asked for, had or not. */
    private static File tried(File f) {
        return new File(f.getPath() + ".tried");
    }

    /** @param shown the list on screen, when refreshes in the background have changed the lists since: told from it */
    private static Catalog update(File dir, String from, boolean force, Progress p, String before, List<Channel> shown)
            throws IOException {
        boolean hadFreeTv = hadExtra(dir, ExtraChannels.FREE_TV), hadFamelack = hadExtra(dir, ExtraChannels.FAMELACK);
        Set<String> silent = java.util.concurrent.ConcurrentHashMap.newKeySet();
        File fCountries = fetch(from, "countries.json", dir, force, p, silent);
        File fCategories = fetch(from, "categories.json", dir, force, p, silent);
        File fChannels = fetch(from, "channels.json", dir, force, p, silent);
        File fLogos = fetch(from, "logos.json", dir, force, p, silent);
        File fStreams = fetch(from, STREAMS, dir, force, p, silent);
        // Optional: without feeds, broadcast languages are unknown; without the other lists, their channels are missing.
        File fFeeds = optionalFetch(from, "feeds.json", dir, force, p, silent);
        File fBlocklist = optionalFetch(from, "blocklist.json", dir, force, p, silent);
        File fFreeTv = null, fFamelack = null;
        if (fBlocklist != null) { // only with what iptv-org took down at hand, to keep it out
            // Use one worker only when both downloads are due. Join before releasing the repository lock.
            boolean bothDue = force || (!fresh(new File(dir, ExtraChannels.FREE_TV))
                    && !fresh(new File(dir, ExtraChannels.FAMELACK)));
            java.util.concurrent.Executor executor = bothDue
                    ? task -> Util.thread(task, "Free-TV download", Thread.currentThread().getPriority(), false).start() : Runnable::run;
            java.util.concurrent.CompletableFuture<File> free = java.util.concurrent.CompletableFuture.supplyAsync(
                    () -> optionalFetch(from, ExtraChannels.FREE_TV, dir, force, p, silent), executor);
            try {
                fFamelack = optionalFetch(from, ExtraChannels.FAMELACK, dir, force, p, silent);
            } finally {
                fFreeTv = free.join();
            }
        }
        if (before != null && before.equals(signature(dir))) return null;
        p.update(I18n.t("Sorting channels…"));
        Catalog c = merge(fCountries, fCategories, fChannels, fLogos, fStreams, fFeeds, fBlocklist, fFreeTv, fFamelack);
        // A list that is there for the first time isn't what's new in the lists: told without it.
        boolean first = fFreeTv != null && !hadFreeTv || fFamelack != null && !hadFamelack;
        File freeTv = fFreeTv, famelack = fFamelack;
        List<Channel> kept = kept(dir);
        if (!force && kept != null && shrunk(kept.size(), c.all.size())) {
            // As after a list that can't be read: asked for in full the next time. Refresh takes what there is, should it stay so.
            Http.forget(fChannels);
            Http.forget(fStreams);
            throw new IOException("The new lists have only " + c.all.size() + " of " + kept.size() + " channels: the ones there stay");
        }
        noteAdded(dir, c, kept, !first ? () -> c.all : () -> merge(fCountries, fCategories, fChannels, fLogos, fStreams, fFeeds,
                fBlocklist, hadFreeTv ? freeTv : null, hadFamelack ? famelack : null).all, shown);
        try {
            write(c, new File(dir, CATALOG), signature(dir));
        } catch (IOException e) {
            Diagnostics.log("The merged channel list couldn't be kept: " + e); // the next start merges again
        }
        return c;
    }

    /** Whether this list could be in the catalog so far: it is only used with iptv-org's blocklist at hand. */
    private static boolean hadExtra(File dir, String name) {
        return new File(dir, name).exists() && new File(dir, "blocklist.json").exists();
    }

    // ------------------------------------------------------------------ what updates added

    /**
     * Keeps the streams this update brought, told from the catalog it takes the place of, with when they came, beside
     * those of the updates before (for as long as anything is kept), and notes in {@code now} what is different. The
     * very first catalog has nothing to be told from.
     *
     * @param told its channels, without those of a list that wasn't there before
     */
    static void noteAdded(File dir, Catalog now, List<Channel> told) throws IOException {
        noteAdded(dir, now, () -> told, null);
    }

    /** Channels, worked out only once they are needed. */
    interface Told {
        List<Channel> get() throws IOException;
    }

    /**
     * @param toldBy {@code told}, worked out only when there is a catalog before to tell it from (not at the very first)
     * @param shown  what Refresh channel list tells the changes from, when not the catalog before; or null
     */
    static void noteAdded(File dir, Catalog now, Told toldBy, List<Channel> shown) throws IOException {
        noteAdded(dir, now, kept(dir), toldBy, shown);
    }

    /** The channels of the catalog kept from the update before; null when there is none. */
    private static List<Channel> kept(File dir) {
        try {
            return read(new File(dir, CATALOG), null).all;
        } catch (IOException none) {
            return null;
        }
    }

    /**
     * Whether an update lost so many channels that its lists must have been published by accident, nearly empty: more
     * than half (audit, 2026-12-31: they took the place of the whole catalog, for a week). Small catalogs may change.
     */
    static boolean shrunk(int before, int now) {
        return before - now > Math.max(SHRINKS, before / 2);
    }

    /** @param before {@link #kept}: null for the very first catalog */
    private static void noteAdded(File dir, Catalog now, List<Channel> before, Told toldBy, List<Channel> shown) throws IOException {
        if (before == null) return;
        List<Channel> told = toldBy.get();
        long at = clock.getAsLong();
        // Streams left out of an update only for then (a list failed, or was cut short): not new when they are back.
        NewMarks out = readOut(dir);
        boolean outChanged = out.prune(at);
        Set<String> streams = new LinkedHashSet<>(), ids = addedIds(before, outUrls(out), told, streams);
        now.changes = shown == null ? Changes.between(before, told, ids) : Changes.between(shown, told, addedIds(shown, told));
        NewMarks marks = readMarks(dir, before);
        boolean changed = marks.prune(at);
        for (Channel c : told) {
            if (!ids.contains(c.id)) continue;
            for (Channel.Source s : c.sources) if (streams.contains(s.url)) changed |= marks.add(markKey(c, s), at);
        }
        changed |= keepMoved(before, told, streams, marks);
        // A channel gone from it is new again if it comes back; not one only out of a list that failed, nor out of one
        // read only partly (cut short), which leaves out a great many at once (Opus review, 2026-12-20).
        boolean onlyForNow = !now.whole || before.size() - now.all.size() > Math.max(SHRINKS, before.size() / 10);
        if (!onlyForNow) {
            Set<String> has = Changes.idsOf(now.all);
            changed |= marks.removeIf(key -> !has.contains(key.substring(0, key.indexOf('\n')))); // its channel's id
        }
        outChanged |= noteOut(before, told, onlyForNow, out, at);
        if (outChanged) {
            try {
                DataFile.write(new File(dir, OUT), OUT_FORMAT, "", out::write);
            } catch (IOException e) {
                Diagnostics.log("What the update left out couldn't be kept: " + e);
            }
        }
        now.marks = marks; // for markAdded, not read again
        if (!changed) return; // as it is on disk
        try {
            DataFile.write(new File(dir, ADDED), ADDED_FORMAT, "", marks::write);
        } catch (IOException e) {
            Diagnostics.log("What the update added couldn't be kept: " + e);
        }
    }

    /**
     * A new stream that only changed address (one of its channel's that is new gone, one at another address come,
     * which isn't new itself) stays new from when it came, at its new address; true when that changed anything.
     */
    private static boolean keepMoved(List<Channel> before, List<Channel> now, Set<String> newStreams, NewMarks marks) {
        Map<String, Channel> was = new HashMap<>();
        Set<String> had = new HashSet<>(); // every address there was: one that only moved to this channel didn't come new
        for (Channel b : before) {
            was.put(b.id, b);
            for (Channel.Source s : b.sources) had.add(s.url);
        }
        boolean changed = false;
        for (Channel c : now) {
            Channel b = was.get(c.id);
            if (b == null) continue;
            Set<String> urls = new HashSet<>();
            for (Channel.Source s : c.sources) urls.add(s.url);
            List<Long> gone = new ArrayList<>();
            for (Channel.Source s : b.sources) {
                long t = s.url == null || urls.contains(s.url) ? 0 : marks.at(markKey(b, s));
                if (t == 0) continue;
                gone.add(t);
                marks.remove(markKey(b, s));
            }
            if (gone.isEmpty()) continue;
            changed = true;
            Collections.sort(gone); // the earliest to the first that came
            // Those that came: first the ones that only take a place (not new themselves), then, when a new one came
            // in the same update, the new ones, which keep the earlier time (which of them moved can't be told).
            List<Channel.Source> came = new ArrayList<>();
            for (Channel.Source s : c.sources) if (!had.contains(s.url) && !newStreams.contains(s.url)) came.add(s);
            for (Channel.Source s : c.sources) if (!had.contains(s.url) && newStreams.contains(s.url)) came.add(s);
            java.util.Iterator<Long> times = gone.iterator();
            for (Channel.Source s : came) {
                if (!times.hasNext()) break;
                marks.add(markKey(c, s), times.next()); // NewMarks keeps the earlier of two times
            }
        }
        return changed;
    }

    /** Streams an update left out only for then, by {@link #markKey}, with when (kept as long as marks are). */
    private static final String OUT = "left-out.bin";
    static final int OUT_FORMAT = 1;

    private static NewMarks readOut(File dir) {
        try {
            return DataFile.read(new File(dir, OUT), OUT_FORMAT, "", NewMarks::read);
        } catch (IOException none) {
            return new NewMarks();
        }
    }

    /** The addresses of the streams left out only for then: one of those back isn't new. */
    private static Set<String> outUrls(NewMarks out) {
        Set<String> urls = new HashSet<>();
        for (String key : out.keys()) urls.add(key.substring(key.indexOf('\n') + 1));
        return urls;
    }

    /**
     * Keeps the streams of {@code before} that {@code told} hasn't when it is only for now ({@code onlyForNow}), and
     * lets go of those it has again; true when that changed anything.
     */
    private static boolean noteOut(List<Channel> before, List<Channel> told, boolean onlyForNow, NewMarks out, long at) {
        Set<String> has = new HashSet<>();
        for (Channel c : told) for (Channel.Source s : c.sources) has.add(markKey(c, s));
        boolean changed = out.size() > 0 && out.removeIf(has::contains); // back
        if (onlyForNow) for (Channel c : before) {
            for (Channel.Source s : c.sources) {
                String key = markKey(c, s);
                if (!has.contains(key)) changed |= out.add(key, at);
            }
        }
        return changed;
    }

    /** How many channels fewer an update can have and still be taken as whole: more, and a list was cut short. */
    static final int SHRINKS = 100;

    /** A stream as kept among what updates added: by its channel too, as one listed under another channel now isn't new. */
    static String markKey(Channel c, Channel.Source s) {
        return c.id + "\n" + s.url;
    }

    /**
     * What updates added, as kept; the file of a version that kept only the last update's is read once, dated as it
     * was written, by the channels it was told from.
     */
    private static NewMarks readMarks(File dir, List<Channel> channels) {
        File f = new File(dir, ADDED);
        try {
            return DataFile.read(f, ADDED_FORMAT, "", NewMarks::read);
        } catch (IOException notThisFormat) {
            Set<String> ids = new java.util.HashSet<>(), streams = new java.util.HashSet<>();
            try {
                DataFile.read(f, ADDED_FORMAT_LAST_ONLY, "", in -> {
                    for (Set<String> each : Arrays.asList(ids, streams)) for (int n = in.readInt(); n > 0; n--) each.add(DataFile.get(in, null));
                    return null;
                });
            } catch (IOException none) {
                return new NewMarks();
            }
            NewMarks marks = new NewMarks();
            for (Channel c : channels) {
                if (!ids.contains(c.id)) continue;
                for (Channel.Source s : c.sources) if (streams.contains(s.url)) marks.add(markKey(c, s), f.lastModified());
            }
            return marks;
        }
    }

    /**
     * The channels with more new streams than they lost: no source says when a stream was added, and one that only
     * took the place of another (its address changed) is nothing new. Nor is a list that wasn't there at all before
     * (it couldn't be had), or a stream that is listed under another channel now.
     */
    static Set<String> addedIds(List<Channel> before, List<Channel> now) {
        return addedIds(before, now, null);
    }

    /** @param streams gets the addresses of the new streams of those channels, or null */
    static Set<String> addedIds(List<Channel> before, List<Channel> now, Set<String> streams) {
        return addedIds(before, Collections.emptySet(), now, streams);
    }

    /** @param alsoHad addresses that were there before too, though left out of {@code before} (only for then) */
    static Set<String> addedIds(List<Channel> before, Set<String> alsoHad, List<Channel> now, Set<String> streams) {
        Set<String> had = new java.util.HashSet<>(alsoHad), has = new java.util.HashSet<>();
        Map<String, Channel> known = new HashMap<>();
        boolean freeTv = false, famelack = false;
        for (Channel c : before) {
            known.put(c.id, c);
            for (Channel.Source s : c.sources) had.add(s.url);
            freeTv |= c.id.startsWith(FREE_TV_ID);
            famelack |= c.id.startsWith(FAMELACK_ID);
        }
        for (Channel c : now) for (Channel.Source s : c.sources) has.add(s.url);
        Set<String> out = new LinkedHashSet<>();
        for (Channel c : now) {
            if (!freeTv && c.id.startsWith(FREE_TV_ID) || !famelack && c.id.startsWith(FAMELACK_ID)) continue;
            int more = 0;
            for (Channel.Source s : c.sources) if (!had.contains(s.url)) more++;
            if (more == 0) continue;
            Channel was = known.get(c.id);
            if (was != null) for (Channel.Source s : was.sources) if (!has.contains(s.url)) more--;
            if (more <= 0) continue;
            out.add(c.id);
            if (streams != null) for (Channel.Source s : c.sources) if (!had.contains(s.url)) streams.add(s.url);
        }
        return out;
    }

    /** Marks the channels updates added something for within the days that is new for ({@link Channel#added}). */
    static Catalog markAdded(Catalog catalog, File dir) {
        if (catalog.marks == null) catalog.marks = readMarks(dir, catalog.all);
        long[] until = {Long.MAX_VALUE};
        Set<Channel> added = newChannelSet();
        catalog.addedStreams = mark(catalog.all, catalog.marks, until, added);
        catalog.newUntil = until[0];
        for (Channel c : catalog.all) c.added = added.contains(c); // its own channels: no one else has them yet
        return catalog;
    }

    private static Set<Channel> newChannelSet() {
        return java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    }

    /**
     * Which of these channels are new by what updates added; the addresses of their streams that are new. The
     * channels themselves are left as they are: they can be in the lists on screen.
     *
     * @param until gets when the first of them stops being new
     * @param added gets the channels that are new
     */
    private static Set<String> mark(List<Channel> all, NewMarks marks, long[] until, Set<Channel> added) {
        long now = clock.getAsLong(), forMs = newForMs;
        Set<String> streams = new java.util.HashSet<>();
        boolean none = marks.size() == 0; // as at first: no stream to look up
        if (!none) for (Channel c : all) {
            for (Channel.Source s : c.sources) {
                long at = marks.at(markKey(c, s));
                until[0] = Math.min(until[0], NewMarks.changesAt(at, now, forMs)); // dated ahead of the clock too
                if (at == 0 || !NewMarks.shows(at, now, forMs)) continue;
                streams.add(s.url);
                added.add(c);
            }
        }
        return streams;
    }

    /** How long what an update adds is marked new (Settings, Mark as new for). */
    static volatile long newForMs = NewMarks.DEFAULT_DAYS * Util.DAY_MS;
    /** What time it is, for when updates added what; tests set their own. */
    static java.util.function.LongSupplier clock = System::currentTimeMillis;

    /**
     * Marks the channels again, for another Mark as new for or once one has stopped being new: the lists as they
     * are, not read again; true when any channel is marked otherwise. Not while lists that a refresh has just made
     * took their place (they are marked as they should be).
     */
    boolean markAgain() {
        synchronized (markLock) { // one at a time (another Mark as new for chosen at once): each marks the same channels
            while (true) {
                Data d = data;
                if (d == null || d.marks == null) return false;
                long[] until = {Long.MAX_VALUE};
                Set<Channel> added = newChannelSet();
                Set<String> streams = mark(d.all, d.marks, until, added), ids = new java.util.HashSet<>();
                for (Channel c : added) ids.add(c.id);
                if (streams.equals(d.addedStreams) && ids.equals(d.addedIds) && until[0] == d.newUntil) return false;
                Data again = new Data(d.all, d.byCountry, d.byCategory, d.countries, d.categories, streams, ids, d.marks, until[0]);
                Runnable hold = beforeMarked;
                if (hold != null) hold.run();
                if (!DATA.compareAndSet(this, d, again)) continue; // lists just made, maybe by the days chosen before
                for (Channel c : d.all) c.added = added.contains(c);
                return true;
            }
        }
    }

    private final Object markLock = new Object();
    /** Tests only: runs between working out the marks and putting them in place. */
    static volatile Runnable beforeMarked;

    /** When one of the channels marked new stops being new; never while there are no lists. */
    long newUntil() {
        Data d = data;
        return d == null ? Long.MAX_VALUE : d.newUntil;
    }

    private static final java.util.concurrent.atomic.AtomicReferenceFieldUpdater<TvRepository, Data> DATA =
            java.util.concurrent.atomic.AtomicReferenceFieldUpdater.newUpdater(TvRepository.class, Data.class, "data");

    /** What the ids of channels that only these lists have start with. */
    private static final String FREE_TV_ID = "freetv:", FAMELACK_ID = "famelack:";

    private static Catalog merge(File fCountries, File fCategories, File fChannels, File fLogos, File fStreams, File fFeeds,
                                 File fBlocklist, File fFreeTv, File fFamelack) throws IOException {
        final Catalog out = new Catalog();
        final Map<String, String[]> countries = out.countries;
        forEachObject(fCountries, r -> {
            String code = null, name = null, flag = null;
            while (r.hasNext()) {
                switch (r.nextName()) {
                    case "code": code = str(r); break;
                    case "name": name = str(r); break;
                    case "flag": flag = str(r); break;
                    default: r.skipValue();
                }
            }
            if (code != null) countries.put(code, new String[]{name != null ? name : code, flag});
        });

        final Map<String, String> categoryNames = out.categoryNames;
        forEachObject(fCategories, r -> {
            String id = null, name = null;
            while (r.hasNext()) {
                switch (r.nextName()) {
                    case "id": id = str(r); break;
                    case "name": name = str(r); break;
                    default: r.skipValue();
                }
            }
            if (id != null) categoryNames.put(id, name != null ? name : id);
        });

        final Map<String, Info> infos = new HashMap<>(60000);
        // Large files that don't depend on each other: read side by side.
        java.util.concurrent.ExecutorService readers = readers(4);
        List<java.util.concurrent.Future<?>> reading = new ArrayList<>();
        reading.add(readers.submit(parse(fChannels, r -> {
            String id = null;
            Info info = new Info();
            while (r.hasNext()) {
                switch (r.nextName()) {
                    case "id": id = str(r); break;
                    case "name": info.name = str(r); break;
                    case "country": info.country = str(r); break;
                    case "categories": info.categories = strArray(r); break;
                    case "alt_names": info.altNames = strArray(r); break;
                    case "is_nsfw": info.nsfw = bool(r); break;
                    case "closed": info.closed = str(r) != null; break;
                    default: r.skipValue();
                }
            }
            if (id != null) infos.put(id, info);
        })));

        // Prefer a channel-level (not feed-specific) logo in a format Android can decode.
        final Map<String, String> logos = new HashMap<>(60000);
        final Map<String, Boolean> logoIsFeed = new HashMap<>(60000);
        reading.add(readers.submit(parse(fLogos, r -> {
            String channel = null, feed = null, format = null, url = null;
            while (r.hasNext()) {
                switch (r.nextName()) {
                    case "channel": channel = str(r); break;
                    case "feed": feed = str(r); break;
                    case "format": format = str(r); break;
                    case "url": url = str(r); break;
                    default: r.skipValue();
                }
            }
            if (channel == null || url == null) return;
            if (format != null && (format.equalsIgnoreCase("SVG") || format.equalsIgnoreCase("AVIF"))) return;
            if (url.toLowerCase(Locale.ROOT).endsWith(".svg")) return;
            boolean isFeed = feed != null;
            Boolean prev = logoIsFeed.get(channel);
            if (prev == null || (prev && !isFeed)) {
                logos.put(channel, url);
                logoIsFeed.put(channel, isFeed);
            }
        })));

        final Map<String, Set<String>> channelLangs = new HashMap<>(30000);
        if (fFeeds != null) reading.add(readers.submit(languages(fFeeds, channelLangs)));
        // The lists that only add channels are read alongside; what they add is worked out once iptv-org's is known.
        final List<ExtraChannels.Entry> freeTv = new ArrayList<>(), famelack = new ArrayList<>();
        final Set<String> blocked = new java.util.HashSet<>();
        final java.util.concurrent.atomic.AtomicBoolean blocklistRead = new java.util.concurrent.atomic.AtomicBoolean();
        if (fBlocklist != null) reading.add(readers.submit(readOptional("iptv-org's blocklist", () -> {
            forEachObject(fBlocklist, r -> {
                while (r.hasNext()) {
                    if (r.nextName().equals("channel")) {
                        String id = str(r);
                        if (id != null) blocked.add(id);
                    } else r.skipValue();
                }
            });
            blocklistRead.set(true);
        }, blocked::clear))); // not read: nothing is added this time
        if (fFreeTv != null) reading.add(readers.submit(readOptional("Free-TV's list", () -> {
            try (java.io.Reader in = new InputStreamReader(new BufferedInputStream(new FileInputStream(fFreeTv), 65536),
                    StandardCharsets.UTF_8)) {
                freeTv.addAll(ExtraChannels.freeTv(in));
            }
        }, freeTv::clear)));
        if (fFamelack != null) reading.add(readers.submit(readOptional("Famelack's list",
                () -> forEachObject(fFamelack, r -> famelack.add(famelackEntry(r))), famelack::clear)));
        readers.shutdown();
        try {
            for (java.util.concurrent.Future<?> f : reading) f.get();
        } catch (java.util.concurrent.ExecutionException e) {
            throw e.getCause() instanceof IOException ? (IOException) e.getCause() : new IOException(e.getCause());
        } catch (InterruptedException e) {
            readers.shutdownNow();
            throw new java.io.InterruptedIOException();
        }

        // A channel iptv-org knows, as its own lists describe it, or null for one it doesn't know or WorldTV leaves out.
        java.util.function.Function<String, Channel> known = ch -> {
            Info info = infos.get(ch);
            if (info == null || info.nsfw || info.closed) return null;
            Channel c = new Channel(false, ch, info.name != null ? info.name : ch);
            c.country = info.country != null ? info.country : UNSORTED;
            c.categories = info.categories != null ? info.categories : new String[0];
            c.logo = logos.get(ch);
            Set<String> ls = channelLangs.get(ch);
            if (ls != null && !ls.isEmpty()) c.languages = ls.toArray(new String[0]);
            return c;
        };
        final Map<String, Channel> channels = new LinkedHashMap<>();
        forEachObject(fStreams, r -> {
            String ch = null, feed = null, title = null, url = null, ref = null, ua = null, quality = null;
            String[] labels = null;
            while (r.hasNext()) {
                switch (r.nextName()) {
                    case "channel": ch = str(r); break;
                    case "feed": feed = str(r); break;
                    case "title": title = str(r); break;
                    case "url": url = str(r); break;
                    case "referrer": ref = str(r); break;
                    case "user_agent": ua = str(r); break;
                    case "quality": quality = str(r); break;
                    case "labels": labels = strArray(r); break;
                    default: r.skipValue();
                }
            }
            if (url == null || !Http.isWebLink(url)) return; // rtsp, rtmp, srt: nothing here plays those
            boolean geo = false;
            if (labels != null) for (String l : labels) if (l != null && l.toLowerCase(Locale.ROOT).contains("geo")) geo = true;
            Channel c;
            if (ch != null) {
                c = channels.get(ch);
                if (c == null) {
                    c = known.apply(ch);
                    if (c == null) return;
                    channels.put(ch, c);
                }
            } else {
                if (title == null) return;
                String key = "u:" + title;
                c = channels.get(key);
                if (c == null) {
                    c = new Channel(false, key, title);
                    c.country = UNSORTED;
                    c.countryName = "";
                    channels.put(key, c);
                }
            }
            // The title names the edition ("BBC One East"); without one the feed's name has to do.
            String label = title != null && !title.equalsIgnoreCase(c.name) ? title
                    : feed != null && !PLAIN_FEED.matcher(feed).matches() ? feed : null; // "SD" says nothing, and is often wrong
            ExtraChannels.addSource(c, new Channel.Source(url, ref, ua, quality, label, geo, feed));
        });

        if (channels.isEmpty()) { // an accident of theirs: never in place of the channels there, nor the extra lists' alone
            Http.forget(fChannels);
            Http.forget(fStreams);
            throw new IOException("No channels in iptv-org's lists");
        }
        List<Channel> added = mergeExtras(blocklistRead.get(), freeTv, famelack, channels, known, countries, infos, blocked);
        // Whole with the blocklist and both lists that add channels read (one that is empty is taken as not had).
        out.whole = blocklistRead.get() && !freeTv.isEmpty() && !famelack.isEmpty();

        out.all = new ArrayList<>(channels.size() + added.size());
        out.all.addAll(channels.values());
        out.all.addAll(added);
        for (Channel c : out.all) c.countryName = countryName(countries, c.country);
        // Kept in this order, and known to be in it at the next start in the same menu language.
        String language = I18n.sortLanguage();
        I18n.sortByName(out.all);
        out.sortedIn = language;
        return out;
    }

    static List<Channel> mergeExtras(boolean blocklistRead, List<ExtraChannels.Entry> freeTv,
            List<ExtraChannels.Entry> famelack, Map<String, Channel> channels, java.util.function.Function<String, Channel> known,
            Map<String, String[]> countries, Map<String, Info> infos, Set<String> blocked) {
        if (!blocklistRead || (freeTv.isEmpty() && famelack.isEmpty())) return Collections.emptyList();
        // Free-TV's channels first, then Famelack's: each list only adds what the catalog doesn't have yet.
        ExtraChannels extra = new ExtraChannels(channels, known, countries);
        for (Map.Entry<String, Info> e : infos.entrySet()) {
            Info i = e.getValue();
            if (i.nsfw || blocked.contains(e.getKey())) {
                String code = i.country != null ? i.country : UNSORTED;
                extra.refuse(e.getKey(), code, i.name);
                if (i.altNames != null) extra.refuse(e.getKey(), code, i.altNames);
            } else if (i.closed) extra.refuse(e.getKey(), null);
        }
        List<Channel> added = new ArrayList<>();
        for (ExtraChannels.Entry e : freeTv) {
            Channel c = extra.add(e, FREE_TV_ID);
            if (c != null) added.add(c);
        }
        for (ExtraChannels.Entry e : famelack) {
            Channel c = extra.add(e, FAMELACK_ID);
            if (c != null) added.add(c);
        }
        return added;
    }

    private static String countryName(Map<String, String[]> countries, String code) {
        if (code.equals(UNSORTED)) return "";
        String[] cn = countries.get(code);
        return cn != null ? cn[0] : code;
    }

    /** One of Famelack's channels: its name, country, languages and direct streams (its YouTube pages are left out). */
    private static ExtraChannels.Entry famelackEntry(JsonReader r) throws IOException {
        ExtraChannels.Entry e = new ExtraChannels.Entry();
        while (r.hasNext()) {
            switch (r.nextName()) {
                case "nanoid": e.ownId = str(r); break;
                case "name": e.name = str(r); break;
                case "country": e.country = str(r); break;
                case "isGeoBlocked": e.geo = bool(r); break;
                case "languages": {
                    String[] codes = strArray(r);
                    List<String> iso2 = new ArrayList<>();
                    if (codes != null) for (String code : codes) {
                        String l = toIso2Language(code);
                        if (l != null && !iso2.contains(l)) iso2.add(l);
                    }
                    e.languages = iso2.toArray(new String[0]);
                    break;
                }
                case "sources": {
                    if (r.peek() != JsonToken.BEGIN_OBJECT) {
                        r.skipValue();
                        break;
                    }
                    r.beginObject();
                    while (r.hasNext()) {
                        if (r.nextName().equals("streams")) {
                            String[] urls = strArray(r);
                            if (urls != null) java.util.Collections.addAll(e.urls, urls);
                        } else r.skipValue();
                    }
                    r.endObject();
                    break;
                }
                default: r.skipValue();
            }
        }
        return e;
    }

    /**
     * The lists by country and category, named in the menu language. All of them are A to Z in its order (here, not
     * on the screen at every search), also when the catalog was merged in another language.
     */
    static Data arrange(Catalog catalog) {
        Map<String, String[]> countries = catalog.countries;
        Map<String, String> names = new HashMap<>();
        for (Map.Entry<String, String[]> e : countries.entrySet()) names.put(e.getKey(), e.getValue()[0]);
        I18n.catalogCountryNames(names);
        Map<String, String> categoryNames = catalog.categoryNames;
        List<Channel> all = catalog.all;
        // Merged in this menu language, they are in order as they are. Looking whether they are takes every name's
        // sort key, which on a TV stick takes as long as loading all the rest: only after another language.
        String language = I18n.sortLanguage();
        if (!language.equals(catalog.sortedIn)) {
            I18n.sortByName(all);
            catalog.sortedIn = language;
        }
        for (Channel c : all) {
            StringBuilder tags = new StringBuilder();
            for (String cat : c.categories) {
                if (tags.length() > 0) tags.append(Channel.BETWEEN);
                String n = categoryNames.get(cat);
                tags.append(I18n.t(n != null ? n : cat));
            }
            c.tags = tags.toString();
            c.searchName(); // worked out here, not during the first search
        }

        Map<String, List<Channel>> byCountry = new HashMap<>();
        Map<String, List<Channel>> byCategory = new HashMap<>();
        for (Channel c : all) {
            list(byCountry, c.country).add(c);
            for (String cat : c.categories) list(byCategory, cat).add(c);
        }

        List<Group> countryGroups = new ArrayList<>();
        for (Map.Entry<String, List<Channel>> e : byCountry.entrySet()) {
            String code = e.getKey();
            if (code.equals(UNSORTED)) {
                countryGroups.add(unsorted(e.getValue().size()));
                continue;
            }
            String[] cn = countries.get(code);
            String name = I18n.country(code, cn != null ? cn[0] : code);
            String flag = cn != null && cn[1] != null ? cn[1] : Util.flag(code);
            countryGroups.add(new Group(Group.COUNTRY, code, flag + "  " + name, e.getValue().size()));
        }
        Collections.sort(countryGroups, (a, b) -> I18n.compare(a.name(), b.name()));

        List<Group> categoryGroups = new ArrayList<>();
        for (Map.Entry<String, List<Channel>> e : byCategory.entrySet()) {
            String n = categoryNames.get(e.getKey());
            categoryGroups.add(new Group(Group.CATEGORY, e.getKey(), I18n.t(n != null ? n : e.getKey()), e.getValue().size()));
        }
        Collections.sort(categoryGroups, (a, b) -> I18n.compare(a.label, b.label));

        return new Data(all, byCountry, byCategory, countryGroups, categoryGroups, catalog.addedStreams, catalog.marks, catalog.newUntil);
    }

    // ------------------------------------------------------------------ the merged catalog on disk

    static void write(Catalog c, File file, String signature) throws IOException {
        DataFile.write(file, CATALOG_FORMAT, signature, out -> {
            DataFile.put(out, c.sortedIn);
            out.writeInt(c.countries.size());
            for (Map.Entry<String, String[]> e : c.countries.entrySet()) {
                DataFile.put(out, e.getKey());
                DataFile.put(out, e.getValue()[0]);
                DataFile.put(out, e.getValue()[1]);
            }
            out.writeInt(c.categoryNames.size());
            for (Map.Entry<String, String> e : c.categoryNames.entrySet()) {
                DataFile.put(out, e.getKey());
                DataFile.put(out, e.getValue());
            }
            out.writeInt(c.all.size());
            for (Channel ch : c.all) DataFile.putChannel(out, ch);
        });
    }

    /** @param signature the downloads it must have been made from, or null for any; @throws IOException when there is none, or it was made from other downloads */
    static Catalog read(File file, String signature) throws IOException {
        return DataFile.read(file, CATALOG_FORMAT, signature, in -> {
            Map<String, String> same = new HashMap<>(); // one copy of values that repeat
            Catalog c = new Catalog();
            c.sortedIn = DataFile.get(in, null);
            for (int n = in.readInt(); n > 0; n--) {
                c.countries.put(DataFile.get(in, same), new String[]{DataFile.get(in, null), DataFile.get(in, null)});
            }
            for (int n = in.readInt(); n > 0; n--) c.categoryNames.put(DataFile.get(in, same), DataFile.get(in, null));
            for (int n = in.readInt(); n > 0; n--) {
                Channel ch = DataFile.getChannel(in, false, same);
                if (keepPlayable(ch)) c.all.add(ch);
            }
            return c;
        });
    }

    /**
     * Takes the streams nothing here plays (rtsp, rtmp, srt) off a channel or station read from disk: versions up to
     * 2026.12.14 kept them, and those files are still read, so a start without a network has its lists. False when
     * it has no other stream, and isn't listed.
     */
    static boolean keepPlayable(Channel c) {
        for (int i = c.sources.size() - 1; i >= 0; i--) {
            Channel.Source s = c.sources.get(i);
            if (Http.isWebLink(s.url)) continue; // nearly every one
            String url = s.url.trim(); // they kept one with a space in front too, and it played
            if (Http.isWebLink(url)) c.sources.set(i, new Channel.Source(url, s.referrer, s.userAgent, s.quality, s.label, s.geoBlocked, s.feed));
            else c.sources.remove(i);
        }
        return !c.sources.isEmpty();
    }

    private static final java.util.regex.Pattern PLAIN_FEED = java.util.regex.Pattern.compile("[SFUH]?H?D|4K");

    private static List<Channel> list(Map<String, List<Channel>> m, String key) {
        List<Channel> l = m.get(key);
        if (l == null) {
            l = new ArrayList<>();
            m.put(key, l);
        }
        return l;
    }

    /** When the channel list was last updated: its streams downloaded, or found unchanged on the server; 0 when never. */
    static long updatedAt(File dir) {
        return Http.checkedAt(new File(dir, STREAMS));
    }

    /** Downloaded, or found unchanged on the server, within the Refresh lists interval. */
    static boolean fresh(File f) {
        long at = Http.checkedAt(f);
        // An optional list that couldn't be had is asked for again with the rest, not at every start.
        if (optional(f.getName())) at = Math.max(at, tried(f).lastModified());
        return Util.fresh(at, System.currentTimeMillis(), maxAgeMs); // not for ever when the clock was ahead then
    }

    /**
     * @param force downloaded in full in any case (Refresh channel list), which also repairs a damaged copy
     * @throws IOException when it can't be had: there is no older copy, or a list the catalog needs was forced
     */
    static File fetch(String from, String name, File dir, boolean force, Progress p) throws IOException {
        return fetch(from, name, dir, force, p, new HashSet<>());
    }

    /**
     * @param silent the servers that didn't answer during this update: their other lists aren't asked for either, or each
     *               would wait as long again for nothing, two minutes for them all (audit, 2026-12-31)
     */
    private static File fetch(String from, String name, File dir, boolean force, Progress p, Set<String> silent) throws IOException {
        File f = new File(dir, name);
        if (!force && fresh(f)) return f;
        p.update(I18n.f("Downloading the channel list (%s)…", name));
        String url = extraList(name) ? ExtraChannels.url(from, name) : from + name, server = java.net.URI.create(url).getAuthority();
        try {
            if (silent.contains(server)) throw new java.net.ConnectException(server + " didn't answer a moment ago");
            Http.download(url, f, !force);
        } catch (IOException e) {
            if (Http.isUnreachable(e)) silent.add(server);
            if (optional(name)) Util.succeeds(() -> touch(tried(f)));
            if (f.exists() && (!force || optional(name))) return f; // fall back to the stale copy
            throw e;
        }
        return f;
    }

    private static void touch(File f) throws IOException {
        if (!f.exists()) new FileOutputStream(f).close();
        if (!f.setLastModified(System.currentTimeMillis())) throw new IOException("Can't note the time on " + f);
    }

    interface Reading {
        void run() throws IOException;
    }

    /**
     * Reads a list the catalog can do without ({@link #optional}): one that can't be read is noted in the log and left
     * out, with whatever was read of it before it failed, so the catalog is made without it rather than not at all.
     */
    static java.util.concurrent.Callable<Void> readOptional(String what, Reading read, Runnable forget) {
        return () -> {
            try {
                read.run();
            } catch (IOException | RuntimeException e) {
                forget.run();
                Diagnostics.log(what + " couldn't be read: " + e);
            }
            return null;
        };
    }

    /**
     * The broadcast languages iptv-org's feeds give each channel, put into {@code into}. Without them, languages are
     * unknown: a list read only in part names them for some channels and not others, so it is left out whole.
     */
    static java.util.concurrent.Callable<Void> languages(File fFeeds, Map<String, Set<String>> into) {
        return readOptional("iptv-org's feeds (broadcast languages)", () -> forEachObject(fFeeds, r -> {
            String ch = null;
            String[] langs = null;
            while (r.hasNext()) {
                switch (r.nextName()) {
                    case "channel": ch = str(r); break;
                    case "languages": langs = strArray(r); break;
                    default: r.skipValue();
                }
            }
            if (ch == null || langs == null || langs.length == 0) return;
            Set<String> set = into.get(ch);
            for (String code : langs) {
                String iso2 = toIso2Language(code);
                if (iso2 != null) {
                    if (set == null) into.put(ch, set = new LinkedHashSet<>());
                    set.add(iso2);
                }
            }
        }), into::clear);
    }

    private static java.util.concurrent.Callable<Void> parse(File f, ObjectHandler h) {
        return () -> {
            forEachObject(f, h);
            return null;
        };
    }

    /**
     * A list that can't be read (cut short, damaged) is downloaded in full the next time; see {@link Http#forget}.
     * An optional one is kept as it came, to be asked for again with the rest: what only adds to the catalog
     * isn't downloaded and merged again at every start because its makers changed how it's written.
     */
    private static void forEachObject(File f, ObjectHandler h) throws IOException {
        try (JsonReader r = new JsonReader(new InputStreamReader(
                new BufferedInputStream(new FileInputStream(f), 65536), StandardCharsets.UTF_8))) {
            r.beginArray();
            while (r.hasNext()) {
                r.beginObject();
                h.handle(r);
                r.endObject();
            }
            r.endArray();
        } catch (IOException | RuntimeException e) {
            if (!optional(f.getName())) Http.forget(f);
            throw e instanceof IOException ? (IOException) e : new IOException("Unreadable " + f.getName(), e);
        }
    }

    private static String str(JsonReader r) throws IOException {
        JsonToken t = r.peek();
        if (t == JsonToken.STRING || t == JsonToken.NUMBER) return r.nextString();
        r.skipValue();
        return null;
    }

    private static boolean bool(JsonReader r) throws IOException {
        if (r.peek() == JsonToken.BOOLEAN) return r.nextBoolean();
        r.skipValue();
        return false;
    }

    private static String[] strArray(JsonReader r) throws IOException {
        if (r.peek() != JsonToken.BEGIN_ARRAY) {
            r.skipValue();
            return null;
        }
        List<String> out = new ArrayList<>();
        r.beginArray();
        while (r.hasNext()) {
            String s = str(r);
            if (s != null) out.add(s);
        }
        r.endArray();
        return out.toArray(new String[0]);
    }

    private static volatile Map<String, String> iso3ToIso2;

    /** Maps an ISO 639-3 (or ISO 639-1) language code to a lowercase ISO 639-1 2-letter code. */
    static String toIso2Language(String code) {
        if (code == null) return null;
        String c = code.trim().toLowerCase(Locale.ROOT);
        if (c.isEmpty()) return null;
        if (c.length() == 2) return normalizeIso2(c);
        Map<String, String> m = iso3ToIso2;
        if (m == null) {
            m = new HashMap<>(256);
            for (String iso2 : Locale.getISOLanguages()) {
                try {
                    String iso3 = new Locale(iso2).getISO3Language();
                    if (iso3 != null && !iso3.isEmpty()) m.put(iso3.toLowerCase(Locale.ROOT), normalizeIso2(iso2));
                } catch (Exception ignored) {
                }
            }
            // Common ISO 639-2B and macrolanguage codes used by iptv-org
            String[][] extra = {
                    {"cmn", "zh"}, {"yue", "zh"}, {"wuu", "zh"}, {"nan", "zh"}, {"zho", "zh"}, {"chi", "zh"},
                    {"nob", "no"}, {"nno", "no"}, {"nor", "no"},
                    {"fas", "fa"}, {"per", "fa"}, {"pes", "fa"},
                    {"msa", "ms"}, {"may", "ms"}, {"zsm", "ms"},
                    {"arb", "ar"}, {"arz", "ar"}, {"ary", "ar"}, {"apc", "ar"}, {"ars", "ar"},
                    {"ind", "id"}, {"heb", "he"}, {"yid", "yi"},
                    {"fil", "tl"}, {"fre", "fr"}, {"ger", "de"}, {"dut", "nl"}, {"gre", "el"},
                    {"cze", "cs"}, {"rum", "ro"}, {"slo", "sk"}, {"alb", "sq"}, {"arm", "hy"},
                    {"baq", "eu"}, {"bur", "my"}, {"geo", "ka"}, {"ice", "is"}, {"mac", "mk"},
                    {"mao", "mi"}, {"tib", "bo"}, {"wel", "cy"}, {"scr", "hr"}, {"scc", "sr"},
                    {"hbs", "hr"}, {"pus", "ps"}, {"kur", "ku"}, {"aze", "az"}, {"uzb", "uz"},
                    {"mon", "mn"}, {"swa", "sw"},
            };
            for (String[] p : extra) m.put(p[0], p[1]);
            iso3ToIso2 = m;
        }
        return m.get(c);
    }

    /** Normalizes legacy Java/Android ISO 639-1 codes ("in", "iw", "ji") to modern codes ("id", "he", "yi"). */
    static String normalizeIso2(String iso2) {
        if ("in".equals(iso2)) return "id";
        if ("iw".equals(iso2)) return "he";
        if ("ji".equals(iso2)) return "yi";
        return iso2;
    }
}
