package app.worldtv;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Smaller things found in the code audit of 2026-12-17, each with what went wrong before. */
public class AuditFixesTest {
    /** Random in Radio with TV's multi-view in the preview said "No stations found.": every station was left out. */
    @Test
    public void randomPicksAStationWhileMultiViewIsInThePreview() {
        Set<String> onScreen = new HashSet<>(Arrays.asList("https://a.example/1", "https://b.example/1"));
        assertTrue("a station plays alone, in multi-view's place", MainActivity.randomCanPlay(Fakes.station("jazz"), onScreen, false));
        assertFalse("but is never added to multi-view as a pane", MainActivity.randomCanPlay(Fakes.station("jazz"), onScreen, true));
        assertFalse("a channel that is on screen already", MainActivity.randomCanPlay(Fakes.channel("a", "A", "https://a.example/1"), onScreen, false));
        assertTrue("another channel", MainActivity.randomCanPlay(Fakes.channel("c", "C", "https://c.example/1"), onScreen, false));
        assertTrue("without multi-view, anything", MainActivity.randomCanPlay(Fakes.channel("a", "A", "https://a.example/1"), null, false));
    }

    /** A held ▲ or ▼ in full screen changed channel with every repeat of the key, some twenty times a second. */
    @Test
    public void aHeldChannelKeyGoesOnAtAPaceNotWithEveryRepeat() {
        long acted = 10_000;
        assertTrue("the press itself", MainActivity.heldKeyActs(0, acted + 5, acted, MainActivity.ZAP_HOLD_MS, acted + 5));
        assertFalse("a repeat 50 ms later", MainActivity.heldKeyActs(1, acted + 50, acted, MainActivity.ZAP_HOLD_MS, acted + 50));
        assertFalse("and 250 ms later", MainActivity.heldKeyActs(5, acted + 250, acted, MainActivity.ZAP_HOLD_MS, acted + 250));
        assertTrue("300 ms later it goes on", MainActivity.heldKeyActs(6, acted + 300, acted, MainActivity.ZAP_HOLD_MS, acted + 300));
        // One second of holding, a repeat every 50 ms: four channels, not twenty.
        int changes = 0;
        long last = 0;
        for (int repeat = 0; repeat < 20; repeat++) {
            long t = 50_000 + repeat * 50L;
            if (MainActivity.heldKeyActs(repeat, t, last, MainActivity.ZAP_HOLD_MS, t)) {
                changes++;
                last = t;
            }
        }
        assertEquals(4, changes);
    }

    /**
     * On a busy TV the repeats of a held key wait in the queue and were all acted on after it was let go: the globe
     * went on hopping. A repeat that has waited longer than a moment is dropped; the press itself never is.
     */
    @Test
    public void repeatsThatWaitedForABusyTvAreDropped() {
        long acted = 10_000, repeatAt = acted + 400;
        assertTrue("handled on time", MainActivity.heldKeyActs(3, repeatAt, acted, GlobeView.HOP_MS, repeatAt + 20));
        assertTrue("a little late", MainActivity.heldKeyActs(3, repeatAt, acted, GlobeView.HOP_MS, repeatAt + 150));
        assertFalse("handled 0.4 s after it was sent", MainActivity.heldKeyActs(3, repeatAt, acted, GlobeView.HOP_MS, repeatAt + 400));
        assertTrue("the press acts however late", MainActivity.heldKeyActs(0, repeatAt, acted, GlobeView.HOP_MS, repeatAt + 2_000));
    }

    /**
     * Back on screen, a sleep timer whose time passed meanwhile is told from one still running (what then happens
     * to each is AuditWiringTest's, on a device).
     */
    @Test
    public void aSleepTimerHasRunOutOnceItsTimeHasPassed() {
        assertTrue(MainActivity.sleepRanOutAway(60_000, 60_000));
        assertTrue(MainActivity.sleepRanOutAway(60_000, 3_600_000));
        assertFalse("still running", MainActivity.sleepRanOutAway(60_000, 59_999));
        assertFalse("none set", MainActivity.sleepRanOutAway(0, 3_600_000));
    }

    /** With Sound in the preview off, the silent preview still asked other apps to stop their music. */
    @Test
    public void aSilentPreviewDoesntAskOtherAppsToBeQuiet() {
        assertFalse(MainActivity.heard(true, false, false));
        assertTrue("in full screen it is heard", MainActivity.heard(true, true, false));
        assertTrue("and in the preview when its sound is on", MainActivity.heard(true, false, true));
        assertFalse("a pane without the sound never is", MainActivity.heard(false, true, true));
    }

    /** A day with a little radio and no TV got its sliver in TV's colour. */
    @Test
    public void aDayOfRadioAloneShowsARadioSliver() {
        long hour = 3_600_000;
        assertArrayEquals(new float[]{0, 4}, MainActivity.BarChart.barHeights(0, 60_000, 4 * hour, 200, 4), 0);
        assertArrayEquals("TV alone", new float[]{4, 0}, MainActivity.BarChart.barHeights(60_000, 0, 4 * hour, 200, 4), 0);
        assertArrayEquals("nothing: no bar", new float[]{0, 0}, MainActivity.BarChart.barHeights(0, 0, 4 * hour, 200, 4), 0);
        assertArrayEquals("tall enough as it is", new float[]{50, 100}, MainActivity.BarChart.barHeights(hour, 2 * hour, 4 * hour, 200, 4), 0);
        // A little of both: the sliver is all of the bar, in the colour of what there was more of. The other part,
        // a fraction of a pixel, used to leave it a gap that took most of the sliver.
        assertArrayEquals("more radio", new float[]{0, 4}, MainActivity.BarChart.barHeights(5_000, 40_000, 4 * hour, 200, 4), 0);
        assertArrayEquals("more TV", new float[]{4, 0}, MainActivity.BarChart.barHeights(40_000, 5_000, 4 * hour, 200, 4), 0);
    }

    /** Clear stats also forgets what failed: the lists that hide those have to be shown anew, but only then. */
    @Test
    public void clearingStatsSaysWhetherSomethingWasMarkedAsFailing() {
        Stats st = new Stats(new Fakes.MemoryPrefs());
        Channel ch = Fakes.channel("one", "One", "https://z.example/1");
        st.add(ch, null, null, 120_000);
        assertFalse("only watched", st.clear());
        st.tried(ch);
        st.failed(ch);
        assertTrue(st.recentlyFailed(ch));
        assertTrue("one failed", st.clear());
        assertFalse(st.recentlyFailed(ch));
        assertFalse("nothing left", st.clear());
    }

    /** Clear stats with nothing noted as failing told the Guide and the open list to look for what changed. */
    @Test
    public void clearingStatsWithNothingFailingChangesNothingThatIsHidden() {
        Stats st = new Stats(new Fakes.MemoryPrefs());
        Channel ch = Fakes.channel("one", "One", "https://z.example/1");
        st.add(ch, null, null, 120_000);
        int before = st.hiddenChanges();
        st.clear();
        assertEquals("only watched: nothing was hidden", before, st.hiddenChanges());
        st.tried(ch);
        st.failed(ch);
        before = st.hiddenChanges();
        st.clear();
        assertTrue("what failed is shown again", st.hiddenChanges() > before);
    }

    /** Every OK on a channel wrote the recent searches again, changed or not. */
    @Test
    public void aSearchThatIsAlreadyTheLatestChangesNothing() {
        List<String> list = Arrays.asList("news", "sport");
        assertSame(list, MainActivity.addRecentSearch(list, "news", 5));
        assertSame(list, MainActivity.addRecentSearch(list, " news ", 5));
        assertSame(list, MainActivity.addRecentSearch(list, "", 5));
        assertSame(list, MainActivity.addRecentSearch(list, null, 5));
        List<String> moved = MainActivity.addRecentSearch(list, "sport", 5);
        assertNotSame(list, moved);
        assertEquals(Arrays.asList("sport", "news"), moved);
        assertEquals("another spelling takes the old one's place", Arrays.asList("News", "sport"), MainActivity.addRecentSearch(list, "News", 5));
        assertEquals(Collections.singletonList("first"), MainActivity.addRecentSearch(Collections.emptyList(), "first", 5));
    }

    /** Random chosen while a list loads waits for that load, not for another one of the same list. */
    @Test
    public void randomWaitsForTheLoadItWasChosenIn() {
        LoadWait wait = new LoadWait();
        assertFalse("nothing waits", wait.arrived(7));
        wait.on(7);
        assertFalse("another load (the filters changed meanwhile)", wait.arrived(8));
        assertTrue(wait.arrived(7));
        assertFalse("only once", wait.arrived(7));
        wait.on(9);
        wait.cancel();
        assertFalse("something else was chosen meanwhile", wait.arrived(9));
    }

    /**
     * The channel lists refreshed in the background for the next start were read on threads of normal priority,
     * beside what was playing: only the thread that asked was in the background.
     */
    @Test
    public void listsRefreshedForTheNextStartAreReadBehindTheRest() throws Exception {
        int[] read = {-1, -1};
        int mine = Thread.currentThread().getPriority();
        TvRepository.behindTheRest(() -> read[0] = readersPriority());
        assertEquals("read at the lowest priority", Thread.MIN_PRIORITY, read[0]);
        assertEquals("the thread has its own priority again", mine, Thread.currentThread().getPriority());
        // Asked for at start, the lists are read as fast as ever.
        read[1] = readersPriority();
        assertEquals(mine, read[1]);
    }

    /** The priority of the threads that lists are read on, when asked for from this thread. */
    private static int readersPriority() {
        java.util.concurrent.ExecutorService readers = TvRepository.readers(2);
        try {
            return readers.submit(() -> Thread.currentThread().getPriority()).get();
        } catch (Exception e) {
            throw new AssertionError(e);
        } finally {
            readers.shutdown();
        }
    }

    /**
     * At every start the whole catalog was looked through for whether it is A to Z, which takes every name's sort
     * key: on a TV stick that doubled the time until the channels were there. It is saved in order, with the menu
     * language it is in order for, and sorted at start only after another language.
     */
    @Test
    public void aCatalogSavedInOrderIsntSortedAgainAtStart() throws Exception {
        String[] names = {"Oro", "Nube", "Arte"}; // not in order: left alone only when it is said to be
        TvRepository.Catalog saved = new TvRepository.Catalog();
        for (String name : names) saved.all.add(Fakes.channel(name, name, "https://z.example/" + name));
        saved.sortedIn = I18n.sortLanguage();
        File file = new File(Files.createTempDirectory("catalog").toFile(), "catalog.bin");
        TvRepository.write(saved, file, "made from these");
        TvRepository.Catalog read = TvRepository.read(file, "made from these");
        assertEquals("the language it is in order for is saved with it", I18n.sortLanguage(), read.sortedIn);
        assertEquals("looked through and sorted all the same", Arrays.asList(names), Fakes.names(TvRepository.arrange(read).all));

        // In order for another menu language, or for none that is known: sorted, and in order from then on.
        for (String other : new String[]{"xx", null}) {
            TvRepository.Catalog c = new TvRepository.Catalog();
            for (String name : names) c.all.add(Fakes.channel(name, name, "https://z.example/" + name));
            c.sortedIn = other;
            assertEquals("in order for " + other, Arrays.asList("Arte", "Nube", "Oro"), Fakes.names(TvRepository.arrange(c).all));
            assertEquals(I18n.sortLanguage(), c.sortedIn);
        }
    }

    /**
     * After another menu language was chosen the saved catalog was put in order at start, but stayed saved in the
     * old language's order: every start sorted it again, until a list changed and it was saved anew.
     */
    @Test
    public void aCatalogPutInOrderForAnotherLanguageIsSavedInThatOrder() throws Exception {
        File dir = Files.createTempDirectory("lists").toFile();
        File file = new File(dir, "catalog.bin");
        TvRepository.Catalog saved = new TvRepository.Catalog();
        for (String name : new String[]{"Oro", "Nube", "Arte"}) saved.all.add(Fakes.channel(name, name, "https://z.example/" + name));
        saved.sortedIn = "xx";
        TvRepository.write(saved, file, TvRepository.signature(dir));

        TvRepository repository = new TvRepository();
        repository.load(dir, "http://127.0.0.1:9/nothing-is-downloaded", false, null);
        assertEquals(Arrays.asList("Arte", "Nube", "Oro"), Fakes.names(repository.data().all));
        TvRepository.Catalog now = TvRepository.read(file, TvRepository.signature(dir));
        assertEquals("saved as in order for the language in use", I18n.sortLanguage(), now.sortedIn);
        assertEquals("and in that order", Arrays.asList("Arte", "Nube", "Oro"), Fakes.names(now.all));

        // One that is in order already is left as it is: not written again at every start.
        assertTrue(file.setLastModified(1_000_000_000_000L));
        new TvRepository().load(dir, "http://127.0.0.1:9/nothing-is-downloaded", false, null);
        assertEquals("written again with nothing changed", 1_000_000_000_000L, file.lastModified());
    }

    /**
     * Sorting a whole catalog (the lists refreshed in the background, at the lowest priority) made every name's sort
     * key while holding the lock that the screen's own sorting and comparing need: the screen waited for all of it.
     */
    @Test
    public void sortingAWholeCatalogDoesntKeepTheScreenWaiting() throws Exception {
        List<Channel> catalog = new ArrayList<>();
        for (int i = 300_000; i > 0; i--) catalog.add(new Channel(false, "sort" + i, String.format("Channel %06d", i)));
        long[] sorting = new long[2];
        Thread refresh = new Thread(() -> {
            sorting[0] = System.nanoTime();
            I18n.sortByName(catalog);
            sorting[1] = System.nanoTime();
        });
        refresh.start();
        long longest = 0;
        int compared = 0;
        while (refresh.isAlive()) {
            long asked = System.nanoTime();
            I18n.compare("Arte", "Zebra"); // the screen, wanting the same lock
            if (sorting[0] != 0 && asked > sorting[0]) {
                longest = Math.max(longest, System.nanoTime() - asked);
                compared++;
            }
            Thread.sleep(1);
        }
        refresh.join();
        assertEquals("Channel 000001", catalog.get(0).name);
        long whole = sorting[1] - sorting[0];
        assertTrue("nothing was compared while it sorted (" + whole / 1_000_000 + " ms)", compared > 0);
        assertTrue("the screen waited " + longest / 1_000_000 + " ms of the " + whole / 1_000_000 + " ms it took to sort",
                longest < whole / 3);
    }

    /** An update download that WorldTV was closed in the middle of stayed in storage. */
    @Test
    public void startingClearsAwayAnUpdateThatWasNeverInstalled() throws Exception {
        File files = Fakes.tempDir(), guide = Fakes.tempDir(), cache = Fakes.tempDir();
        long now = System.currentTimeMillis(), old = now - 3_600_000;
        File half = new File(cache, "update.apk.123" + Util.PART), whole = new File(cache, MainActivity.UPDATE_APK);
        File growing = new File(cache, "logo.456" + Util.PART), logo = new File(cache, "logo.png");
        for (File f : new File[]{half, whole, growing, logo}) Files.write(f.toPath(), new byte[]{1});
        assertTrue(half.setLastModified(old));
        assertTrue(whole.setLastModified(old));
        MainActivity.tidyAtStart(files, guide, cache, now);
        assertFalse("the half-downloaded update", half.exists());
        assertFalse("the downloaded one", whole.exists());
        assertTrue("a download that is still being written", growing.exists());
        assertTrue("anything else kept there", logo.exists());
    }

    /** After Refresh stations the categories still counted stations the directory no longer has. */
    @Test
    public void categoriesCountOnlyTheStationsThatCameAfterARefresh() {
        MainActivity.RadioBase base = new MainActivity.RadioBase();
        base.start("DE");
        base.add("DE", Arrays.asList(Fakes.station("jazz"), Fakes.station("gone")));
        base.done("DE");
        base.start("DE");
        assertEquals("the same stations, filtered another way: what is known stays", 2, base.stations.size());
        assertTrue(base.complete);
        base.makeDue();
        assertEquals("until the new ones come", 2, base.stations.size());
        base.start("DE");
        assertFalse(base.complete);
        base.add("DE", Arrays.asList(Fakes.station("jazz")));
        assertEquals(1, base.stations.size());
    }

    /** Going from TV to Radio or back, what played before is kept without the long list it played from. */
    @Test
    public void whatPlayedBeforeInTheOtherModeKeepsNoLongList() {
        java.util.List<Channel> long3000 = new java.util.ArrayList<>();
        for (int i = 0; i < 3000; i++) long3000.add(new Channel(false, "c" + i, "Channel " + i));
        MainActivity.Played near = new MainActivity.Played(long3000.get(2000), long3000, 2000).kept();
        assertEquals(1000, near.list.size());
        assertSame("the same channel at its place", long3000.get(2000), near.list.get(near.index));
        assertEquals("no longer in the list", null, new MainActivity.Played(long3000.get(0), long3000, -1).kept().list);
        java.util.List<Channel> few = long3000.subList(0, 20);
        assertSame("a short one stays", few, new MainActivity.Played(few.get(3), few, 3).kept().list);
    }
}
