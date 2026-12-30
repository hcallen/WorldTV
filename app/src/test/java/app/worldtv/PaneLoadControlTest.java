package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.media3.common.C;
import androidx.media3.common.Timeline;
import androidx.media3.common.TrackGroup;
import androidx.media3.exoplayer.LoadControl;
import androidx.media3.exoplayer.analytics.PlayerId;
import androidx.media3.exoplayer.source.TrackGroupArray;
import androidx.media3.exoplayer.trackselection.ExoTrackSelection;
import androidx.media3.exoplayer.upstream.Allocation;
import androidx.media3.exoplayer.upstream.DefaultAllocator;

import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayDeque;

/** Low memory mode's buffering: how much is loaded ahead, and how much memory the app holds for it. */
public class PaneLoadControlTest {
    private static final int MB = 1 << 20;
    private static final PlayerId ID = PlayerId.UNSET;

    private final PaneLoadControl control = new PaneLoadControl();
    private final DefaultAllocator allocator = (DefaultAllocator) control.getAllocator();
    /** Loaded and not played yet, oldest first. */
    private final ArrayDeque<Allocation> samples = new ArrayDeque<>();

    @Test
    public void soundAloneStopsWhereItWouldWithoutLowMemoryMode() throws Exception {
        play(C.TRACK_TYPE_AUDIO);
        load(12);
        assertTrue(loadsOn());
        control.lowMemory = true;
        assertTrue(loadsOn());
        load(2);
        assertFalse("low memory mode loads more", loadsOn());
        control.lowMemory = false;
        assertFalse(loadsOn());
    }

    @Test
    public void videoStopsAt64MbInLowMemoryModeOnly() throws Exception {
        play(C.TRACK_TYPE_VIDEO);
        control.lowMemory = true;
        load(63);
        assertTrue("stops too soon", loadsOn());
        load(1);
        assertFalse("goes on past 64 MB", loadsOn());
        control.lowMemory = false;
        assertTrue(loadsOn());
        load(60); // 124 MB: media3's own limit for video is 125
        assertTrue(loadsOn());
        load(1);
        assertFalse(loadsOn());
    }

    @Test
    public void turnedOnWhilePlayingItGivesBackWhatWasPlayedAndKeepsTheRest() throws Exception {
        play(C.TRACK_TYPE_VIDEO);
        load(80);
        assertTrue(loadsOn());
        control.lowMemory = true;
        assertFalse(loadsOn());
        assertEquals("nothing played yet: all of it stays", 80 * MB, held());
        played(10);
        assertFalse(loadsOn());
        assertEquals("70 MB still to play", 70 * MB, held());
        played(40);
        assertTrue(loadsOn());
        assertEquals("30 MB to play, the rest to load into", 30 * MB, allocator.getTotalBytesAllocated());
        assertEquals(64 * MB, held());
        // The samples left are the ones loaded last, untouched.
        int n = 50 * MB / C.DEFAULT_BUFFER_SEGMENT_SIZE;
        for (Allocation a : samples) assertEquals((byte) n++, a.data[a.offset]);
    }

    /** Android says it runs low while nothing is asked of the loading (a paused stream): the memory goes back at once. */
    @Test
    public void whatWasPlayedBeforeItCameOnGoesBackAtOnce() throws Exception {
        play(C.TRACK_TYPE_VIDEO);
        load(80);
        played(80);
        assertEquals(80 * MB, held());
        control.lowMemory = true;
        control.keepToTarget();
        assertEquals(64 * MB, held());
    }

    @Test
    public void newTracksInLowMemoryModeKeepNoMoreThanItsLimit() throws Exception {
        control.lowMemory = true;
        play(C.TRACK_TYPE_VIDEO);
        load(80);
        played(80);
        allocator.trim(); // as media3 does when it empties a stream's samples
        assertEquals(64 * MB, held());
    }

    @Test
    public void backFromMultiViewItKeepsToItsLimitAgain() throws Exception {
        control.lowMemory = true;
        control.multiView = true;
        play(C.TRACK_TYPE_VIDEO);
        load(80);
        played(70);
        loadsOn();
        assertEquals("multi-view's own buffers decide", 80 * MB, held());
        control.multiView = false;
        assertTrue(loadsOn());
        assertEquals(64 * MB, held());
        load(54);
        assertFalse(loadsOn());
    }

    @Test
    public void withoutLowMemoryModeWhatWasPlayedIsKeptToLoadInto() throws Exception {
        play(C.TRACK_TYPE_VIDEO);
        load(80);
        played(80);
        assertTrue(loadsOn());
        assertEquals(80 * MB, held());
        control.lowMemory = true;
        assertTrue(loadsOn());
        control.lowMemory = false; // off again: up to media3's own 125 MB as before
        assertTrue(loadsOn());
        load(130);
        played(130);
        assertTrue(loadsOn());
        assertEquals("media3 itself gives nothing back while playing", 130 * MB, held());
        allocator.trim();
        assertEquals(125 * MB, held());
    }

    @Test
    public void aStoppedStreamHoldsNothingWhateverTheMode() throws Exception {
        play(C.TRACK_TYPE_VIDEO);
        load(20);
        played(20);
        control.onStopped(ID);
        assertEquals(0, held());
        for (boolean low : new boolean[]{true, false}) {
            control.lowMemory = low;
            control.keepToTarget();
            load(1);
            played(1);
            allocator.trim();
            assertEquals("low memory mode " + low, 0, held());
        }
    }

    /** The player chooses its tracks again while it plays (captions turned on, another level): the same picture as before. */
    @Test
    public void theSameTracksChosenAgainKeepTheMemoryAsTheModeHasIt() throws Exception {
        play(C.TRACK_TYPE_VIDEO);
        load(80);
        played(60);
        choose(C.TRACK_TYPE_VIDEO);
        assertEquals("media3 itself gives nothing back here", 80 * MB, held());
        control.lowMemory = true;
        choose(C.TRACK_TYPE_VIDEO);
        assertEquals("low memory mode keeps to its limit", 64 * MB, held());
        assertEquals("what is still to be played stays", 20 * MB, allocator.getTotalBytesAllocated());
        int n = 60 * MB / C.DEFAULT_BUFFER_SEGMENT_SIZE;
        for (Allocation a : samples) assertEquals((byte) n++, a.data[a.offset]);
        control.lowMemory = false;
        control.multiView = true;
        load(80);
        played(80);
        choose(C.TRACK_TYPE_VIDEO);
        assertEquals("nor in multi-view", 100 * MB, held());
    }

    /** Low memory mode stops at its limit: a stream so big that this is less than the second it waits for starts with that. */
    @Test
    public void whatFillsLowMemoryModeStartsToPlay() throws Exception {
        play(C.TRACK_TYPE_VIDEO);
        load(64);
        assertFalse(control.shouldStartPlayback(with(500_000)));
        control.lowMemory = true;
        assertFalse(control.shouldContinueLoading(with(500_000)));
        assertTrue("it waits for more, and no more is loaded", control.shouldStartPlayback(with(500_000)));
    }

    /** A stream with one track of this type starts. Android's own classes aren't there to make its format with, so only the type is set. */
    private void play(int type) throws Exception {
        control.onPrepared(ID);
        choose(type);
    }

    private void choose(int type) throws Exception {
        Field unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
        unsafe.setAccessible(true);
        TrackGroup group = (TrackGroup) unsafe.getType().getMethod("allocateInstance", Class.class).invoke(unsafe.get(null), TrackGroup.class);
        Field typeField = TrackGroup.class.getField("type");
        typeField.setAccessible(true);
        typeField.setInt(group, type);
        ExoTrackSelection track = (ExoTrackSelection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{ExoTrackSelection.class}, (self, method, args) -> {
            if (method.getName().equals("getTrackGroup")) return group;
            throw new UnsupportedOperationException(method.getName());
        });
        control.onTracksSelected(with(0), new TrackGroupArray(), new ExoTrackSelection[]{track});
    }

    /** Loads this much more; each piece starts with its number. */
    private void load(int mb) {
        for (int i = 0; i < mb * MB / C.DEFAULT_BUFFER_SEGMENT_SIZE; i++) {
            Allocation a = allocator.allocate();
            a.data[a.offset] = (byte) samples.size();
            samples.add(a);
        }
    }

    private void played(int mb) {
        for (int i = 0; i < mb * MB / C.DEFAULT_BUFFER_SEGMENT_SIZE; i++) allocator.release(samples.remove());
    }

    /** Whether the player goes on loading with 20 s ahead: less than any time limit of one stream alone, so memory decides. */
    private boolean loadsOn() {
        return control.shouldContinueLoading(with(20_000_000));
    }

    private static LoadControl.Parameters with(long bufferedUs) {
        return new LoadControl.Parameters(ID, Timeline.EMPTY, LoadControl.EMPTY_MEDIA_PERIOD_ID, 0, bufferedUs, 1f, true, false, C.TIME_UNSET, C.TIME_UNSET);
    }

    /** All the memory held: what is loaded, and what was played and is kept to load into. */
    private int held() throws Exception {
        Field spare = DefaultAllocator.class.getDeclaredField("availableCount");
        spare.setAccessible(true);
        return allocator.getTotalBytesAllocated() + spare.getInt(allocator) * allocator.getIndividualAllocationLength();
    }
}
