package app.worldtv;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The Quality filter (owner, 2026-12-31): "build it only for tv and include an option for below 720p". */
public class QualityFilterTest {
    private static Channel channel(String name, String... qualities) {
        Channel c = new Channel(false, name, name);
        for (String q : qualities) c.sources.add(new Channel.Source("https://tv.example/" + name + c.sources.size(), null, null, q, null, false));
        return c;
    }

    /** Which of 4K, 1080p or better, 720p or better and below 720p a channel is listed under. */
    private static String under(Channel c) {
        List<String> in = new ArrayList<>();
        for (String each : new String[]{"2160", "1080", "720", "below"}) if (c.inQuality(each)) in.add(each);
        return String.join(" ", in);
    }

    @Test
    public void aBetterPictureIsUnderEveryChoiceItReaches() {
        assertEquals("2160 1080 720", under(channel("a", "2160p")));
        assertEquals("1080 720", under(channel("b", "1440p")));
        assertEquals("1080 720", under(channel("c", "1080i")));
        assertEquals("720", under(channel("d", "720p")));
        assertEquals("below", under(channel("e", "719p")));
        assertEquals("below", under(channel("f", "576i")));
    }

    /** What the lists don't tell isn't guessed: neither good nor below 720p. */
    @Test
    public void anUnknownQualityIsUnderNone() {
        assertEquals("", under(channel("a", (String) null)));
        assertEquals("", under(channel("b", "")));
        assertEquals("", under(channel("c")));
        assertEquals("720", under(channel("d", null, "720p")));
    }

    /** Any of its streams will do, but a row tied to one, as the Guide's, goes by that one. */
    @Test
    public void oneOfSeveralStreamsIsEnough() {
        Channel c = channel("a", "480p", "1080p");
        assertEquals("1080 720 below", under(c));
        assertEquals("below", under(c.withStream(c.sources.get(0).url)));
        assertEquals("1080 720", under(c.withStream(c.sources.get(1).url)));
    }

    @Test
    public void theListCountsEachChoiceAndLeavesOutEmptyOnes() {
        List<Channel> channels = Arrays.asList(channel("a", "1080p"), channel("b", "720p", "480p"), channel("c", (String) null), channel("d", "576p"));
        List<String[]> items = MainActivity.qualityItems(channels::forEach, null);
        assertEquals(4, items.size());
        assertArrayEquals(new String[]{"*", "📶  All qualities", "", "4"}, items.get(0));
        assertArrayEquals(new String[]{"1080", "1080p or better", "", "1"}, items.get(1));
        assertArrayEquals(new String[]{"720", "720p or better", "", "2"}, items.get(2));
        assertArrayEquals(new String[]{"below", "Below 720p", "", "2"}, items.get(3));
        items = MainActivity.qualityItems(channels::forEach, "2160"); // the one chosen stays
        assertArrayEquals(new String[]{"2160", "4K", "", "0"}, items.get(1));
        assertEquals(5, items.size());
    }
}
