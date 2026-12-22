package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Collections;
import java.util.List;

/**
 * A group holds streams, each added and removed by itself (owner, 2026-12-16). An update of the lists can give a
 * channel more streams, or fewer, after one of them went into a group: the entry is still that stream. Found in the
 * 2026-12-21 audit: the group then showed as not holding it, and choosing it added the stream twice, or took out
 * another stream than the one asked for.
 */
public class GroupStreamCountTest {
    private static final String A = "https://tv.example/a", B = "https://tv.example/b";

    private static ChannelGroups groups() {
        ChannelGroups g = new ChannelGroups(new Fakes.MemoryPrefs(), "Favorites");
        assertTrue(g.add("Evening", false));
        return g;
    }

    @Test
    public void aStreamAddedByItselfIsStillInItsGroupOnceItIsTheChannelsOnlyStream() {
        ChannelGroups g = groups();
        Channel two = Fakes.channel("x", "X", A, B);
        assertTrue(g.toggle("Evening", two, 0)); // stream A, of two

        Channel one = Fakes.channel("x", "X", A); // the lists now have only A
        assertEquals("the group no longer shows as holding it", Collections.singletonList("Evening"), g.namesWith(one, -1));
        assertFalse("choosing the group takes it out", g.toggle("Evening", one, -1));
        assertTrue("it was added a second time instead", g.list("Evening", false).isEmpty());
    }

    @Test
    public void aStreamThatIsGoneIsNotTheOneThatIsLeft() {
        ChannelGroups g = groups();
        assertTrue(g.toggle("Evening", Fakes.channel("x", "X", A, B), 1)); // stream B, of two

        Channel one = Fakes.channel("x", "X", A); // only A is left: not the one in the group
        assertTrue(g.namesWith(one, -1).isEmpty());
    }

    @Test
    public void aChannelAddedWithOneStreamIsThatStreamOnceItHasMore() {
        ChannelGroups g = groups();
        assertTrue(g.toggle("Evening", Fakes.channel("x", "X", A), -1)); // its only stream then

        Channel two = Fakes.channel("x", "X", A, B); // B came with an update
        assertEquals(Collections.singletonList("Evening"), g.namesWith(two, 0));
        assertTrue("B isn't in the group: only A was added", g.namesWith(two, 1).isEmpty());

        assertTrue("choosing the group for B adds B", g.toggle("Evening", two, 1));
        List<Channel> now = g.list("Evening", false);
        assertEquals("A stays, B joins it", 2, now.size());
        assertEquals(B, now.get(1).groupStreamUrl());

        assertFalse("choosing it for A takes A out", g.toggle("Evening", two, 0));
        now = g.list("Evening", false);
        assertEquals(1, now.size());
        assertEquals("B is the one that stays", B, now.get(0).groupStreamUrl());
    }

    @Test
    public void aChannelAnOlderVersionAddedWholeStillCountsForEachOfItsStreams() {
        // Older versions saved the channel without saying which stream: both of its streams show the group.
        Fakes.MemoryPrefs prefs = new Fakes.MemoryPrefs();
        ChannelGroups g = new ChannelGroups(prefs, "Favorites");
        assertTrue(g.add("Evening", false));
        Channel two = Fakes.channel("x", "X", A, B);
        assertTrue(g.toggle("Evening", two.withStream(null), -1)); // whole, as they saved it
        assertEquals(Collections.singletonList("Evening"), g.namesWith(two, 0));
        assertEquals(Collections.singletonList("Evening"), g.namesWith(two, 1));
    }
}
