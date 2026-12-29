package app.worldtv;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.BitSet;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * When a stream fails, the next one tried (MainActivity.backupStream): another of its own feed first, which shows the
 * same programs (the Guide's, played from there), then the channel's others (owner, 2026-12-21). Within each, one that
 * worked the last time first.
 */
public class BackupStreamTest {
    /** Streams 0..3: East, West, East, West, as in iptv-org's data a channel's feeds. */
    private static Channel eastWest() {
        Channel c = new Channel(false, "Test.us", "Test");
        String[] feeds = {"East", "West", "East", "West"};
        for (int i = 0; i < feeds.length; i++) c.sources.add(new Channel.Source("http://s/" + i, null, null, null, null, false, feeds[i]));
        return c;
    }

    private static int next(Channel c, int from, BitSet failedNow, Set<String> elsewhere, Set<Integer> failedBefore) {
        return MainActivity.backupStream(c, from, failedNow, () -> elsewhere, failedBefore::contains);
    }

    private static BitSet failed(int... streams) {
        BitSet b = new BitSet();
        for (int i : streams) b.set(i);
        return b;
    }

    @Test
    public void theSameFeedFirstThenTheOthers() {
        Channel c = eastWest();
        assertEquals("East failed: the other East stream, not the West one after it", 2,
                next(c, 0, failed(0), Collections.emptySet(), Collections.emptySet()));
        assertEquals("both East streams failed: West", 3, next(c, 2, failed(0, 2), Collections.emptySet(), Collections.emptySet()));
        assertEquals("West failed: the other West stream", 3, next(c, 1, failed(1), Collections.emptySet(), Collections.emptySet()));
        assertEquals("all failed: none", -1, next(c, 3, failed(0, 1, 2, 3), Collections.emptySet(), Collections.emptySet()));
    }

    @Test
    public void theSameFeedEvenIfItFailedBeforeButAWorkingOneOfEachFirst() {
        Channel c = eastWest();
        assertEquals("the East stream that failed last time before any West one", 2,
                next(c, 0, failed(0), Collections.emptySet(), new HashSet<>(Collections.singletonList(2))));
        assertEquals("of the West ones, the one that worked", 3,
                next(c, 2, failed(0, 2), Collections.emptySet(), new HashSet<>(Collections.singletonList(1))));
    }

    @Test
    public void neverOneAnotherPanePlays() {
        Channel c = eastWest();
        assertEquals("the other East stream plays in another pane: West", 1,
                next(c, 0, failed(0), new HashSet<>(Collections.singletonList("http://s/2")), Collections.emptySet()));
    }

    @Test
    public void streamsWithoutFeedsGoInTheirOrderWorkingOnesFirst() {
        Channel c = new Channel(false, "Plain.us", "Plain");
        for (int i = 0; i < 4; i++) c.sources.add(new Channel.Source("http://p/" + i, null, null, null, null, false));
        assertEquals(2, next(c, 1, failed(1), Collections.emptySet(), Collections.emptySet()));
        assertEquals("2 failed last time: 3", 3, next(c, 1, failed(1), Collections.emptySet(), new HashSet<>(Collections.singletonList(2))));
        assertEquals("all others failed last time: the next of them", 2,
                next(c, 1, failed(1), Collections.emptySet(), new HashSet<>(java.util.Arrays.asList(0, 2, 3))));
    }

    /** Looked for each second while a stream is silent (found by the review of 2026-12-29): the panes are gone through only when they decide. */
    @Test
    public void whatTheOtherPanesPlayIsAskedForOnlyWhenItDecides() {
        int[] asked = {0};
        java.util.function.Supplier<Set<String>> panes = () -> {
            asked[0]++;
            return Collections.emptySet();
        };
        Channel one = new Channel(false, "One.us", "One");
        one.sources.add(new Channel.Source("http://o/0", null, null, null, null, false));
        assertEquals(-1, MainActivity.backupStream(one, 0, failed(), panes, i -> false));
        assertEquals(-1, MainActivity.backupStream(eastWest(), 0, failed(1, 2, 3), panes, i -> false));
        assertEquals("nothing to choose from", 0, asked[0]);
        assertEquals(2, MainActivity.backupStream(eastWest(), 0, failed(0), panes, i -> false));
        assertEquals("once for all of them", 1, asked[0]);
    }
}
