package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

/** What counts as a stream that works, and what may still start to play (found by the release review of 2026-12-29). */
public class PlaybackChoicesTest {
    private static final String ONE = "https://tv.example/p-1", TWO = "https://tv.example/p-2", THREE = "https://tv.example/p-3";

    // ------------------------------------------------------------------ a stream that stands still

    /** A pane's stream, looked at once a second as MainActivity does. */
    private static final class Playing {
        final Channel channel = Fakes.channel("p", "Freezes", ONE, TWO);
        final Stats stats = new Stats(new Fakes.MemoryPrefs());
        final PlayCounter counter = new PlayCounter();
        final PlayClock clock = new PlayClock();
        final StallWatch watch = new StallWatch();
        long now = 1_000_000, position;
        int pictures, reloads;

        Playing() {
            stats.tried(channel);
            counter.chosen();
            watch.start(now);
            watch.ready();
            clock.begin();
            clock.playing(true, now);
            counter.record(stats, now, channel, ONE, "1", true);
            watch.playing(now, pictures, position);
        }

        /** So many seconds, with the picture and the sound going on or not, or until it is reloaded or given up. */
        StallWatch.Step seconds(int n, boolean picture, boolean sound) {
            for (int i = 0; i < n; i++) {
                now += 1_000;
                if (picture) pictures += 25;
                if (sound) position += 1_000;
                StallWatch.Step step = watch.playing(now, pictures, position);
                if (step == StallWatch.Step.WAIT) continue;
                counter.stoodStill(ONE, clock.stoodStill(watch.stoodStillMs(), now));
                if (step == StallWatch.Step.RELOAD) {
                    reloads++;
                    watch.playing(now, pictures, position); // plays on at once
                }
                return step;
            }
            return StallWatch.Step.WAIT;
        }

        boolean failed() {
            counter.record(stats, now, channel, ONE, "1", true);
            return counter.failed(stats, channel, ONE);
        }
    }

    /** Ten seconds of playing and eight of nothing, four times over: 40 seconds played, though it took 72. */
    @Test
    public void aStreamThatKeepsFreezingWasNotWatched() {
        Playing p = new Playing();
        StallWatch.Step step = StallWatch.Step.WAIT;
        for (int i = 0; i < 4; i++) {
            assertEquals(StallWatch.Step.WAIT, p.seconds(10, true, true));
            step = p.seconds(8, false, false);
        }
        assertEquals(3, p.reloads);
        assertEquals(StallWatch.Step.FAIL, step);
        assertEquals("only what moved is time played", 40_000, p.clock.playedMs(p.now));
        assertTrue("it counts as one that works", p.failed());
        assertEquals(0, p.stats.timesWatched(p.channel));
        assertEquals(0, p.stats.timeWatched(p.channel));
        assertEquals("the time tuned in stays (owner, 2026-12-28)", 72_000, p.stats.total(false));
    }

    /** With a minute of real playing it did work, whatever stood still in between; the time people see has it all. */
    @Test
    public void aMinuteThatReallyPlayedStaysWatched() {
        Playing p = new Playing();
        for (int i = 0; i < 4; i++) {
            p.seconds(15, true, true);
            p.seconds(8, false, false);
        }
        assertEquals(60_000, p.clock.playedMs(p.now));
        assertFalse("a minute of it is taken back", p.failed());
        assertEquals(1, p.stats.timesWatched(p.channel));
        assertEquals(92_000, p.stats.timeWatched(p.channel));
        assertEquals(92_000, p.stats.total(false));
    }

    /** Sound that goes on behind a picture that stands still is something to listen to: all of it counts. */
    @Test
    public void soundBehindAStillPictureIsTimePlayed() {
        Playing p = new Playing();
        p.seconds(10, true, true);
        for (int i = 0; i < 55; i++) p.seconds(1, false, true);
        assertTrue("the picture was never noticed", p.reloads > 0);
        assertEquals(65_000, p.clock.playedMs(p.now));
        assertFalse(p.failed());
        assertEquals(65_000, p.stats.timeWatched(p.channel));
    }

    /** What stood still before a pause has nothing to do with what plays after it. */
    @Test
    public void whatStoodStillIsForgottenOnAnotherStart() {
        Playing p = new Playing();
        p.seconds(10, true, true);
        p.seconds(8, false, false);
        p.counter.record(p.stats, p.now, p.channel, ONE, "1", true);
        p.counter.settle();
        for (int i = 0; i < 62; i++) p.seconds(1, true, true);
        assertFalse("62 seconds since", p.failed());
    }

    /** The freeze is timed from the last movement, which may be before the player went on: only what counted is left out. */
    @Test
    public void noMoreIsLeftOutThanWasCounted() {
        PlayClock clock = new PlayClock();
        clock.playing(true, 0);
        clock.playing(false, 5_000);
        clock.playing(true, 7_000);
        assertEquals(3_000, clock.stoodStill(8_000, 10_000));
        assertEquals(5_000, clock.playedMs(10_000));
        clock.playing(false, 10_000);
        assertEquals("it stands still for all to see", 0, clock.stoodStill(8_000, 20_000));
        assertEquals(5_000, clock.playedMs(20_000));
    }

    // ------------------------------------------------------------------ Switch stream

    /** The other pane's stream fails while the list is open, and it falls back to one of those listed. */
    @Test
    public void aStreamAnotherPaneTookMeanwhileIsNotSwitchedTo() {
        Channel c = Fakes.channel("p", "Three streams", ONE, TWO, THREE);
        List<Integer> listed = MainActivity.freeStreams(c, 0, Collections.singleton(TWO));
        assertEquals(Arrays.asList(0, 2), listed);
        for (int i : listed) assertTrue(MainActivity.canSwitchTo(c, i, c, Collections.singleton(TWO)));
        BitSet failed = new BitSet();
        failed.set(1);
        int other = MainActivity.backupStream(c, 1, failed, () -> Collections.singleton(ONE), i -> false);
        assertEquals(2, other);
        java.util.Set<String> now = Collections.singleton(c.sources.get(other).url);
        assertFalse("the same stream in two panes", MainActivity.canSwitchTo(c, 2, c, now));
        assertTrue("its own, started over", MainActivity.canSwitchTo(c, 0, c, now));
    }

    @Test
    public void aStreamOfAChannelNoLongerPlayingIsNotSwitchedTo() {
        Channel c = Fakes.channel("p", "Listed", ONE, TWO), other = Fakes.channel("q", "Another", ONE, TWO);
        assertFalse(MainActivity.canSwitchTo(c, 1, other, new HashSet<>()));
        assertFalse(MainActivity.canSwitchTo(c, 1, null, new HashSet<>()));
        // The same channel from a list loaded since, its streams in another order, or fewer.
        assertFalse(MainActivity.canSwitchTo(c, 1, Fakes.channel("p", "Listed", TWO, ONE), new HashSet<>()));
        assertFalse(MainActivity.canSwitchTo(c, 1, Fakes.channel("p", "Listed", ONE), new HashSet<>()));
        assertTrue(MainActivity.canSwitchTo(c, 1, Fakes.channel("p", "Listed", ONE, TWO), new HashSet<>()));
    }

    // ------------------------------------------------------------------ Random's answer that comes later

    /** Something else chosen, a pause (the sleep timer's is the same) and the Pause key with nothing playing: Random waits no longer. */
    @Test
    public void whatRandomStillLooksForNoLongerCounts() throws Exception {
        for (String what : new String[]{"somethingChosen", "pauseAsked", "togglePause"}) {
            Object a = screen();
            LoadWait browse = (LoadWait) field("randomWait").get(a), picker = (LoadWait) field("pickerRandomWait").get(a);
            browse.on(3);
            picker.on(4);
            int before = field("choices").getInt(a); // as playRandomStation notes it
            if (what.equals("togglePause")) {
                Method m = MainActivity.class.getDeclaredMethod(what, int.class);
                m.setAccessible(true);
                m.invoke(a, android.view.KeyEvent.KEYCODE_MEDIA_PAUSE);
            } else {
                Method m = MainActivity.class.getDeclaredMethod(what);
                m.setAccessible(true);
                m.invoke(a);
            }
            assertTrue(what + ": a station asked for still plays", before != field("choices").getInt(a));
            assertFalse(what + ": Search & browse still waits", browse.arrived(3));
            assertFalse(what + ": the pop-up still waits", picker.arrived(4));
        }
    }

    /** The screen without Android under it: only what these methods use. */
    private static Object screen() throws Exception {
        Field unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
        unsafe.setAccessible(true);
        Object a = unsafe.getType().getMethod("allocateInstance", Class.class).invoke(unsafe.get(null), MainActivity.class);
        field("randomWait").set(a, new LoadWait());
        field("pickerRandomWait").set(a, new LoadWait());
        Field panes = field("panes");
        panes.set(a, java.lang.reflect.Array.newInstance(panes.getType().getComponentType(), 0));
        return a;
    }

    private static Field field(String name) throws Exception {
        Field f = MainActivity.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
}
