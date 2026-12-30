package app.worldtv;

import java.io.File;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

/**
 * The names of stations whose letters the radio directory has lost (owner, 2026-12-28: the first stations of Ukraine,
 * Russia and Bulgaria were rows of question marks). Whoever added them sent their letters in a way the directory
 * couldn't read, and it kept a "?" or the sign for "unreadable" (U+FFFD) in place of each one: nothing in such a name
 * tells which letters they were. So the station's stream is asked what it calls itself (its "icy-name"), once, when
 * the station first comes in a list, and that name is shown from then on (owner, the same day: "don't add a table to
 * get the name, just try to read it from the stream"). A station whose stream tells none isn't listed ({@link #listed}:
 * owner, 2026-12-29, "just dont list the stations"), but keeps the directory's name where it was saved, and is
 * asked again a day later; one that couldn't be asked (not reached, no answer in time) an hour later; and when the
 * list's loading is stopped meanwhile, nothing is noted for those that hadn't answered yet.
 */
final class RadioNames {
    private RadioNames() { }

    /** The sign a name has where a letter couldn't be read. */
    private static final char UNREAD = '\uFFFD';
    /** A stream without a name is asked again after this long: about once for each time its list is updated. */
    static final long AGAIN_MS = Util.DAY_MS;
    /** One that couldn't be asked, sooner: its server or the network may only have been busy. */
    static final long RETRY_MS = Util.HOUR_MS;
    /** How long a stream has to answer, and all those of one list together. */
    private static final int ANSWER_MS = 4000, ALL_MS = 6000;
    /** At most this many streams are asked for one list, and this many at once. */
    private static final int MAX_ASKED = 40, AT_ONCE = 8;
    /** At most this many names are kept: a few dozen stations have such a name. */
    static final int MAX_KEPT = 500;
    /** A longer name is one that goes on to describe the station: only what comes before that is its name. */
    static final int MAX_LENGTH = 60;
    private static final int FORMAT = 1;
    /** What servers send for a stream nobody gave a name. */
    private static final String[] NO_NAMES = {"no name", "unspecified name", "this is my server name", "stream", "default", "n/a", "(null)", "null"};

    /** What a stream told: for which of the directory's names, its own ("" for none) and when to ask one without again. */
    private static final class Told {
        final String lost, name;
        final long again;

        Told(String lost, String name, long again) {
            this.lost = lost;
            this.name = name;
            this.again = again;
        }
    }

    /** By station, the last asked last. */
    private static final Map<String, Told> TOLD = new LinkedHashMap<>();
    private static File file;
    static LongSupplier clock = System::currentTimeMillis;

    /**
     * Starts with the names kept in this file, and keeps what streams tell there; null for none of either. The file
     * already in use is left alone: a screen that is built anew while a list still loads loses nothing of it.
     */
    static synchronized void keepIn(File f) {
        if (f != null && f.equals(file)) return;
        file = f;
        TOLD.clear();
        if (f == null || !f.exists()) return;
        try {
            DataFile.read(f, FORMAT, "", in -> {
                for (int n = in.readInt(); n > 0; n--) TOLD.put(in.readUTF(), new Told(in.readUTF(), in.readUTF(), in.readLong()));
                return null;
            });
        } catch (IOException unreadable) {
            TOLD.clear(); // asked again
        }
    }

    /** Whether a name has letters the directory couldn't read. */
    static boolean unreadable(String name) {
        return name.indexOf(UNREAD) >= 0 || name.contains("??");
    }

    /**
     * A station's name as it is shown: what its stream told, where the directory's has lost letters. A name that reads
     * well is left as it is, also for a station that was asked: the directory may have had it put right since.
     */
    static String readable(String id, String name) {
        if (name == null || !unreadable(name)) return name;
        synchronized (RadioNames.class) {
            Told told = TOLD.get(id);
            return told == null || told.name.isEmpty() || !told.lost.equals(name) ? name : told.name;
        }
    }

    /**
     * These stations with the names their streams tell, for those whose names the directory lost: asked now where
     * they weren't yet (never on the main thread: it waits for the answers, {@link #ALL_MS} at most).
     */
    static List<Channel> named(List<Channel> stations) {
        return askThoseDue(stations) ? told(stations, true, false) : stations; // also one made before its stream told, for another list that was loading meanwhile
    }

    /** A list kept in memory is being gone through already ({@link #askAgain}). */
    private static final AtomicBoolean ASKING = new AtomicBoolean();

    /**
     * Asks the streams of a list kept in memory that are due again, on a thread of its own: the list comes at once and
     * stays as it is, and a station whose stream tells its name now is in it the next time it is opened (found by the
     * review of 2026-12-29: a list kept for a week never asked again).
     */
    static void askAgain(List<Channel> stations) {
        boolean any = false;
        for (Channel c : stations) if (any = asks(c)) break;
        if (!any || !ASKING.compareAndSet(false, true)) return; // nearly every list; one at a time: the others the next time
        Util.thread(() -> {
            try {
                askThoseDue(stations);
            } finally {
                ASKING.set(false);
            }
        }, "station-names-again", Thread.MIN_PRIORITY, true).start();
    }

    /** Whether a station's stream is to be asked now. */
    private static boolean asks(Channel c) {
        return !listed(c) && !c.sources.isEmpty() && due(c);
    }

    /** Asks for the names not known yet, or due again. @return whether the list has any the directory lost */
    private static boolean askThoseDue(List<Channel> stations) {
        boolean any = false;
        List<Channel> ask = null;
        for (Channel c : stations) {
            if (listed(c)) continue;
            any = true;
            if (!asks(c)) continue;
            if (ask == null) ask = new ArrayList<>();
            if (ask.size() < MAX_ASKED) ask.add(c);
        }
        if (ask != null) {
            synchronized (TOLD) { // one list at a time: a station in two lists is asked once
                List<Channel> still = new ArrayList<>();
                for (Channel c : ask) if (due(c)) still.add(c);
                if (!still.isEmpty()) askAll(still);
            }
        }
        return any; // hardly any list has one
    }

    /**
     * These stations under the names told by now. One whose stream is in the list already, under a name that could be
     * read, is left out once its own is told: the directory lists some streams more than once.
     *
     * @param unreadable whether those whose name still can't be read stay
     * @param copies     whether every entry of a stream stays
     */
    private static List<Channel> told(List<Channel> stations, boolean unreadable, boolean copies) {
        List<Channel> out = null;
        java.util.Set<String> links = null;
        for (int i = 0; i < stations.size(); i++) {
            Channel c = stations.get(i), now = c;
            boolean stays = true;
            if (!listed(c)) {
                now = c.named();
                stays = listed(now) || unreadable;
            }
            if (stays && now != c && !copies && now.url() != null) {
                if (links == null) links = links(stations);
                stays = links.add(now.url());
            }
            if (out == null && (now != c || !stays)) out = new ArrayList<>(stations.subList(0, i));
            if (out != null && stays) out.add(now);
        }
        return out == null ? stations : out; // nearly every list
    }

    /** The streams of those whose name can be read. */
    private static java.util.Set<String> links(List<Channel> stations) {
        java.util.Set<String> links = new java.util.HashSet<>();
        for (Channel c : stations) if (listed(c) && c.url() != null) links.add(c.url());
        return links;
    }

    /** Whether a station is shown in the lists, and counted. */
    static boolean listed(Channel c) {
        return !c.radio || !unreadable(c.name);
    }

    /**
     * Those of a list that are shown: all but the stations whose name still can't be read. The kept lists have them
     * all, and one whose stream told its name since the list was kept is shown under that. Nothing is asked here.
     */
    static List<Channel> listed(List<Channel> stations) {
        return listed(stations, false);
    }

    /**
     * @param copies whether every entry of a stream stays: whoever asks filters them, then lists it once
     *               ({@link RadioBrowse.Query.Once}). Left out before that, a country's or genre's own entry went for
     *               another's, which the filter then took out (found by the review of 2026-12-29).
     */
    static List<Channel> listed(List<Channel> stations, boolean copies) {
        return told(stations, false, copies);
    }

    private static synchronized boolean due(Channel c) {
        Told told = TOLD.get(c.id);
        return told == null || !told.lost.equals(c.name) || told.name.isEmpty() && clock.getAsLong() >= told.again;
    }

    private static void askAll(List<Channel> stations) {
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(AT_ONCE, stations.size()),
                r -> Util.thread(r, "station-names", Thread.NORM_PRIORITY, true));
        List<Future<String>> answers = new ArrayList<>();
        for (Channel c : stations) answers.add(pool.submit(() -> ask(c.sources.get(0).url)));
        pool.shutdown();
        long until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(ALL_MS);
        int asked = 0, told = 0;
        for (; asked < stations.size(); asked++) {
            String name = "";
            long again = AGAIN_MS;
            try {
                name = answers.get(asked).get(Math.max(0, until - System.nanoTime()), TimeUnit.NANOSECONDS);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt(); // the list isn't wanted any more: the rest are asked with the next one
                break;
            } catch (Exception noAnswer) {
                again = RETRY_MS; // not reached, not in time or not a server that can be asked
            }
            Channel c = stations.get(asked);
            if (!name.isEmpty()) told++;
            synchronized (RadioNames.class) {
                Told had = TOLD.remove(c.id); // the last asked last
                boolean keep = name.isEmpty() && had != null && !had.name.isEmpty() && had.lost.equals(c.name); // never lost again
                TOLD.put(c.id, keep ? had : new Told(c.name, name, clock.getAsLong() + again));
            }
        }
        pool.shutdownNow();
        if (asked == 0) return;
        Diagnostics.log("Radio: " + asked + " stations with unreadable names asked for theirs, " + told + " told one");
        save();
    }

    private static synchronized void save() {
        java.util.Iterator<String> oldest = TOLD.keySet().iterator();
        while (TOLD.size() > MAX_KEPT && oldest.hasNext()) {
            oldest.next();
            oldest.remove();
        }
        if (file == null) return;
        try {
            DataFile.write(file, FORMAT, "", out -> {
                out.writeInt(TOLD.size());
                for (Map.Entry<String, Told> e : TOLD.entrySet()) {
                    out.writeUTF(e.getKey());
                    out.writeUTF(e.getValue().lost);
                    out.writeUTF(e.getValue().name);
                    out.writeLong(e.getValue().again);
                }
            });
        } catch (IOException notKept) {
            // asked again the next time WorldTV starts
        }
    }

    /** The name a stream tells of itself, "" for none. Only its answer's first lines are read, none of its sound. */
    static String ask(String url) throws IOException {
        HttpURLConnection c = Http.open(url, ANSWER_MS, ANSWER_MS);
        try {
            return name(c.getHeaderField("icy-name"));
        } finally {
            c.disconnect();
        }
    }

    /** A name as a stream's answer has it, made fit to show; "" for one that says nothing. */
    static String name(String sent) {
        if (sent == null) return "";
        String name = utf8(sent).trim().replaceAll("\\s+", " ");
        if (unreadable(name) || !name.codePoints().anyMatch(Character::isLetterOrDigit)) return "";
        for (String none : NO_NAMES) if (name.equalsIgnoreCase(none)) return "";
        if (name.length() > MAX_LENGTH) {
            int end = -1;
            for (String then : new String[]{" - ", " – ", " | ", ", "}) {
                int at = name.indexOf(then);
                if (at >= 3 && (end < 0 || at < end)) end = at;
            }
            name = end > 0 ? name.substring(0, end) : name.substring(0, MAX_LENGTH).trim() + "…";
        }
        return name;
    }

    /**
     * A header whose bytes were taken for one letter each, read as the UTF-8 it was sent in: "RÃ¡dio" is "Rádio".
     * One that isn't UTF-8 (a lone "á"), or that was read as it already, is left as it is.
     */
    private static String utf8(String sent) {
        boolean bytes = false;
        for (int i = 0; i < sent.length(); i++) {
            char ch = sent.charAt(i);
            if (ch > 0xFF) return sent;
            bytes |= ch >= 0x80;
        }
        if (!bytes) return sent;
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(sent.getBytes(StandardCharsets.ISO_8859_1))).toString();
        } catch (CharacterCodingException notUtf8) {
            return sent;
        }
    }
}
