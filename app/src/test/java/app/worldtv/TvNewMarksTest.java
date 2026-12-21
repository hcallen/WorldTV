package app.worldtv;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/** How TV's Recently added marks hold up: days chosen while marking, refreshes told once, clocks, the first list, channels that go. */
public class TvNewMarksTest {
    private static final long DAY = 24 * 60 * 60_000L, T = 1_800_000_000_000L;
    private final long[] now = {T};
    private java.util.function.LongSupplier clock;
    private long newFor;

    @Before
    public void setClock() {
        clock = TvRepository.clock;
        newFor = TvRepository.newForMs;
        TvRepository.clock = () -> now[0];
        TvRepository.newForMs = 7 * DAY;
    }

    @After
    public void putClockBack() {
        TvRepository.clock = clock;
        TvRepository.newForMs = newFor;
        TvRepository.beforeMarked = null;
    }

    private static Set<String> ids(String... ids) {
        return new HashSet<>(Arrays.asList(ids));
    }

    private static TvRepository.Catalog catalog(Channel... channels) {
        TvRepository.Catalog c = new TvRepository.Catalog();
        c.all = new ArrayList<>(Arrays.asList(channels));
        c.sortedIn = I18n.sortLanguage();
        return c;
    }

    /** An update of the lists: what it added is noted against the catalog before it, which it then takes the place of. */
    private static TvRepository.Catalog update(File dir, boolean whole, Channel... channels) throws IOException {
        TvRepository.Catalog now = catalog(channels);
        now.whole = whole;
        TvRepository.noteAdded(dir, now, now.all);
        TvRepository.write(now, new File(dir, "catalog.bin"), TvRepository.signature(dir));
        return now;
    }

    private static TvRepository.Catalog update(File dir, Channel... channels) throws IOException {
        return update(dir, true, channels);
    }

    private static String changes(TvRepository.Catalog c) {
        return c.changes.added + " " + c.changes.grown + " " + c.changes.removed;
    }

    /**
     * Mark as new for chosen while a load marks the lists it is about to show: marked again on the lists still on screen,
     * the new ones are marked by those days too, not by the days before (Codex review 8).
     */
    @Test
    public void listsShownAfterDaysWereChosenAreMarkedByThem() throws Exception {
        File dir = Fakes.tempDir();
        update(dir, Fakes.channel("a", "A", "http://s/a"));
        update(dir, Fakes.channel("a", "A", "http://s/a"), Fakes.channel("b", "B", "http://s/b"));
        now[0] += 10 * DAY;
        TvRepository tv = new TvRepository();
        tv.load(dir, "http://127.0.0.1:9/", false, m -> { }); // the catalog kept: nothing is downloaded
        assertEquals("10 days ago, for 7 days", Collections.emptySet(), tv.data().addedStreams);

        // Loaded again; held between its marks and showing them, 30 days is chosen meanwhile.
        AtomicBoolean once = new AtomicBoolean();
        TvRepository.beforeMarked = () -> {
            if (!once.compareAndSet(false, true)) return;
            TvRepository.newForMs = 30 * DAY;
            tv.markAgain();
        };
        tv.load(dir, "http://127.0.0.1:9/", false, m -> { });
        assertTrue("held", once.get());
        assertEquals("marked by the 30 days", ids("http://s/b"), tv.data().addedStreams);
        assertTrue(tv.data().addedIds.contains("b"));
        assertEquals(T + 30 * DAY, tv.newUntil());
    }

    /**
     * Refresh channel list after refreshes in the background: told from the list on screen, so a channel that grew in
     * each isn't told twice, and one that came and went again is no news (Codex review 9).
     */
    @Test
    public void refreshTellsWhatChangedFromTheListOnScreen() throws IOException {
        File dir = Fakes.tempDir();
        List<Channel> shown = update(dir, Fakes.channel("a", "A", "http://s/a1"), Fakes.channel("b", "B", "http://s/b1")).all;
        update(dir, Fakes.channel("a", "A", "http://s/a1", "http://s/a2"), Fakes.channel("b", "B", "http://s/b1"),
                Fakes.channel("n", "N", "http://s/n")); // in the background
        TvRepository.Catalog manual = catalog(Fakes.channel("a", "A", "http://s/a1", "http://s/a2", "http://s/a3"),
                Fakes.channel("b", "B", "http://s/b1"));
        TvRepository.noteAdded(dir, manual, () -> manual.all, shown);
        assertEquals("A grew, once; N came and went", "0 1 0", changes(manual));

        TvRepository.Catalog other = catalog(Fakes.channel("a", "A", "http://s/a1", "http://s/a2"),
                Fakes.channel("b", "B", "http://s/b1", "http://s/b2"), Fakes.channel("n", "N", "http://s/n"));
        TvRepository.noteAdded(dir, other, () -> other.all, shown);
        assertEquals("N new, A and B grown, one in each refresh", "1 2 0", changes(other));
        TvRepository.noteAdded(dir, other, () -> other.all, null);
        assertEquals("without refreshes in between: from the catalog before", "0 1 0", changes(other));
    }

    /** A stream dated ahead of the clock (set right since) is marked new once the clock gets there (Codex review 10). */
    @Test
    public void aStreamDatedAheadIsMarkedNewWhenTheClockGetsThere() throws IOException {
        File dir = Fakes.tempDir();
        now[0] = T + 2 * DAY;
        update(dir, Fakes.channel("a", "A", "http://s/a1"));
        TvRepository.Catalog last = update(dir, Fakes.channel("a", "A", "http://s/a1", "http://s/a2"));
        now[0] = T;
        last.marks = null; // read, as at a start
        TvRepository tv = new TvRepository();
        tv.show(last, dir);
        assertEquals("not new yet", Collections.emptySet(), tv.data().addedStreams);
        assertEquals("looked at again when it becomes new", T + 2 * DAY, tv.newUntil());
        now[0] = T + 2 * DAY;
        assertTrue(tv.markAgain());
        assertEquals(ids("http://s/a2"), tv.data().addedStreams);
        assertEquals(T + 9 * DAY, tv.newUntil());
    }

    /** The very first catalog has nothing to be told from: what it would be told without isn't merged (Codex review 11). */
    @Test
    public void whatTheFirstCatalogIsToldWithoutIsntWorkedOut() throws IOException {
        File dir = Fakes.tempDir();
        AtomicInteger merged = new AtomicInteger();
        TvRepository.Catalog first = catalog(Fakes.channel("a", "A", "http://s/a1"));
        TvRepository.noteAdded(dir, first, () -> {
            merged.incrementAndGet();
            return first.all;
        }, null);
        assertEquals("merged for nothing", 0, merged.get());
        assertNull(first.changes);
        TvRepository.write(first, new File(dir, "catalog.bin"), "test");
        TvRepository.Catalog next = catalog(Fakes.channel("a", "A", "http://s/a1", "http://s/a2"));
        TvRepository.noteAdded(dir, next, () -> {
            merged.incrementAndGet();
            return next.all;
        }, null);
        assertEquals("with a catalog before, once", 1, merged.get());
        assertEquals("0 1 0", changes(next));
    }

    /**
     * A channel gone from lists that were all had is new from when it comes back, not from when it first came; one only
     * out of a list that failed keeps its time (Opus review O4).
     */
    @Test
    public void aChannelThatWasGoneIsNewFromWhenItIsBack() throws IOException {
        File dir = Fakes.tempDir();
        update(dir, Fakes.channel("a", "A", "http://s/a"));
        now[0] += DAY;
        update(dir, Fakes.channel("a", "A", "http://s/a"), Fakes.channel("n", "N", "http://s/n"));
        now[0] += DAY;
        update(dir, Fakes.channel("a", "A", "http://s/a")); // gone
        now[0] += DAY;
        TvRepository.Catalog back = update(dir, Fakes.channel("a", "A", "http://s/a"), Fakes.channel("n", "N", "http://s/n"));
        TvRepository.markAdded(back, dir);
        assertEquals(ids("http://s/n"), back.addedStreams);
        assertEquals("from when it came back", T + 3 * DAY + 7 * DAY, back.newUntil);

        // Out of an update a list failed in: when it is back, it is as new as it was.
        File other = Fakes.tempDir();
        now[0] = T;
        update(other, Fakes.channel("a", "A", "http://s/a"));
        now[0] += DAY;
        update(other, Fakes.channel("a", "A", "http://s/a"), Fakes.channel("n", "N", "http://s/n"));
        now[0] += DAY;
        update(other, false, Fakes.channel("a", "A", "http://s/a"));
        now[0] += DAY;
        back = update(other, Fakes.channel("a", "A", "http://s/a"), Fakes.channel("n", "N", "http://s/n"));
        TvRepository.markAdded(back, other);
        assertEquals("from when it first came", T + DAY + 7 * DAY, back.newUntil);

        // Nothing gone: what is kept isn't written again.
        File added = new File(other, "added.bin");
        assertTrue(added.setLastModified(1000_000));
        now[0] += DAY;
        update(other, Fakes.channel("a", "A", "http://s/a"), Fakes.channel("n", "N", "http://s/n"));
        assertEquals(1000_000, added.lastModified());
    }

    /**
     * What the lists, counts and marks on screen go by (MainActivity.isNew, by one look at the marks) agrees with what
     * the channels are marked: a channel whose stream came is new, and a copy tied to its older stream isn't (Opus
     * review, 2026-12-20: the tests that read the channels' marks have to tell of what the screen does).
     */
    @Test
    public void whatTheScreenGoesByAgreesWithTheMarks() throws IOException {
        File dir = Fakes.tempDir();
        update(dir, Fakes.channel("a", "A", "http://s/a"), Fakes.channel("b", "B", "http://s/b1"));
        now[0] += DAY;
        TvRepository.Catalog c = update(dir, Fakes.channel("a", "A", "http://s/a"),
                Fakes.channel("b", "B", "http://s/b1", "http://s/b2"), Fakes.channel("n", "N", "http://s/n"));
        TvRepository.Data d = TvRepository.arrange(TvRepository.markAdded(c, dir));
        Set<String> isNew = new HashSet<>();
        for (Channel ch : d.all) {
            assertEquals(ch.id, ch.added, MainActivity.isNew(ch, d));
            if (MainActivity.isNew(ch, d)) isNew.add(ch.id);
        }
        assertEquals(new HashSet<>(Arrays.asList("b", "n")), isNew);
        Channel b = null;
        for (Channel ch : d.all) if (ch.id.equals("b")) b = ch;
        assertTrue("tied to the stream that came", MainActivity.isNew(b.withStream("http://s/b2"), d));
        assertFalse("tied to the one it had", MainActivity.isNew(b.withStream("http://s/b1"), d));
    }

    /**
     * A list read only partly (cut short) leaves out a great many channels at once, though every list was had: their
     * marks stay, as for a list that failed (Opus review, 2026-12-20); a few gone are let go of as before.
     */
    @Test
    public void manyChannelsGoneAtOnceKeepTheirMarks() throws IOException {
        File dir = Fakes.tempDir();
        List<Channel> all = new java.util.ArrayList<>();
        for (int i = 0; i < 1000; i++) all.add(Fakes.channel("c" + i, "C" + i, "http://s/c" + i));
        update(dir, all.toArray(new Channel[0]));
        now[0] += DAY;
        all.add(Fakes.channel("n", "N", "http://s/n"));
        update(dir, all.toArray(new Channel[0]));
        now[0] += DAY;
        update(dir, all.subList(0, 500).toArray(new Channel[0])); // cut short: N and 500 others out
        now[0] += DAY;
        TvRepository.Catalog back = update(dir, all.toArray(new Channel[0]));
        TvRepository.markAdded(back, dir);
        assertEquals("only N, as new as it was: those back aren't new (owner, 2026-12-20)", ids("http://s/n"), back.addedStreams);
        assertEquals("N as new as it was", T + DAY + 7 * DAY, back.newUntil);
        assertEquals("nothing came, nothing grew", "0 0", back.changes.added + " " + back.changes.grown);

        // Back for good: a stream that is truly new later on is new, and what was left out is let go of.
        now[0] += DAY;
        all.add(Fakes.channel("m", "M", "http://s/m"));
        TvRepository.Catalog later = update(dir, all.toArray(new Channel[0]));
        TvRepository.markAdded(later, dir);
        assertTrue(later.addedStreams.contains("http://s/m"));
        assertEquals(2, later.addedStreams.size());
    }

    /** A list that failed leaves its channels out only for then: back, they aren't new either (owner, 2026-12-20). */
    @Test
    public void channelsOutOfAListThatFailedArentNewWhenBack() throws IOException {
        File dir = Fakes.tempDir();
        update(dir, Fakes.channel("a", "A", "http://s/a"), Fakes.channel("x", "X", "http://s/x"));
        now[0] += DAY;
        update(dir, false, Fakes.channel("a", "A", "http://s/a")); // X's list failed
        now[0] += DAY;
        TvRepository.Catalog back = update(dir, Fakes.channel("a", "A", "http://s/a"), Fakes.channel("x", "X", "http://s/x"));
        TvRepository.markAdded(back, dir);
        assertEquals(Collections.emptySet(), back.addedStreams);
        // Nothing left out any more: nothing kept about it, the file not written again.
        File out = new File(dir, "left-out.bin");
        assertTrue(out.setLastModified(1000_000));
        now[0] += DAY;
        update(dir, Fakes.channel("a", "A", "http://s/a"), Fakes.channel("x", "X", "http://s/x"));
        assertEquals(1000_000, out.lastModified());
    }
}
