package app.worldtv;

import static org.junit.Assert.assertEquals;

import org.junit.After;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Device status' readings, as they are worked out and written, and where its tile goes beside Stream health's. */
public class DeviceStatusTest {
    @After
    public void english() {
        I18n.set("en");
    }

    /** The first line tells the worst thing: too hot before low on memory, that before warm. */
    @Test
    public void theStateIsTheWorstThingTheTvTells() {
        assertEquals(DeviceStatus.State.NORMAL, DeviceStatus.state(false, 0));
        assertEquals("a TV that can't tell its heat", DeviceStatus.State.NORMAL, DeviceStatus.state(false, -1));
        assertEquals(DeviceStatus.State.WARM, DeviceStatus.state(false, 1));
        assertEquals(DeviceStatus.State.LOW_MEMORY, DeviceStatus.state(true, 0));
        assertEquals("low on memory counts for more than warm", DeviceStatus.State.LOW_MEMORY, DeviceStatus.state(true, 1));
        assertEquals(DeviceStatus.State.HOT, DeviceStatus.state(false, 2));
        assertEquals("hot counts for more than low on memory", DeviceStatus.State.HOT, DeviceStatus.state(true, 5));
    }

    @Test
    public void heatIsToldInWords() {
        assertEquals("Normal", DeviceStatus.heat(0));
        assertEquals("Warm", DeviceStatus.heat(1));
        assertEquals("Hot", DeviceStatus.heat(2));
        assertEquals("Very hot", DeviceStatus.heat(3));
        assertEquals("Too hot", DeviceStatus.heat(4));
        assertEquals("Too hot", DeviceStatus.heat(6));
    }

    @Test
    public void howNearTheTvIsToSlowingDownIsAShareOfItsLimit() {
        assertEquals("48% of its limit", DeviceStatus.nearLimit(0.48f));
        assertEquals("past it", "130% of its limit", DeviceStatus.nearLimit(1.3f));
        assertEquals("999% of its limit", DeviceStatus.nearLimit(50f));
        assertEquals("a TV that can't tell", "", DeviceStatus.nearLimit(Float.NaN));
        assertEquals("", DeviceStatus.nearLimit(0f));
    }

    /** One core kept busy for the whole span on a TV with four is a quarter of them. */
    @Test
    public void cpuIsWorldTvsShareOfAllTheCores() {
        assertEquals(25, DeviceStatus.cpuPercent(2000, 2000, 4));
        assertEquals(6, DeviceStatus.cpuPercent(500, 2000, 4)); // 6.25
        assertEquals(50, DeviceStatus.cpuPercent(1000, 2000, 1));
        assertEquals("never more than all of them", 100, DeviceStatus.cpuPercent(9000, 2000, 4));
        assertEquals("no span yet", -1, DeviceStatus.cpuPercent(100, 0, 4));
        assertEquals(-1, DeviceStatus.cpuPercent(-1, 2000, 4));
    }

    @Test
    public void theLoadIsTheLastMinutesFromTheTvsOwnFile() {
        assertEquals("Load 6.7", DeviceStatus.load("6.72 5.10 4.00 3/900 12345\n"));
        assertEquals("Load 12.0", DeviceStatus.load("12 9.5 8.1 1/2 3\n"));
        assertEquals("a TV that keeps it to itself", "", DeviceStatus.load(null));
        assertEquals("", DeviceStatus.load("no numbers here"));
    }

    @Test
    public void theMemoryWorldTvHoldsIsReadFromItsStatus() {
        String status = "Name:\tapp.worldtv\nVmPeak:\t 1900000 kB\nVmRSS:\t  182340 kB\nRssAnon:\t   90000 kB\n";
        assertEquals(182340L * 1024, DeviceStatus.vmRss(status));
        assertEquals(0, DeviceStatus.vmRss("Name:\tapp.worldtv\n"));
        assertEquals(0, DeviceStatus.vmRss(null));
    }

    /** 1.6 MB in two seconds is 6.4 megabits a second; a small rate is written in kbps, as a stream's sound is. */
    @Test
    public void whatComesInIsARate() {
        assertEquals("6.40 Mbps down", DeviceStatus.down(1_600_000, 2000));
        assertEquals("320 kbps down", DeviceStatus.down(80_000, 2000));
        assertEquals("0 kbps down", DeviceStatus.down(0, 2000));
        assertEquals("no span yet", "", DeviceStatus.down(1000, 0));
        assertEquals("a count that went back", "", DeviceStatus.down(-5, 2000));
        assertEquals("1.00 Mbps", StreamHealth.rate(1_000_000));
        assertEquals("128 kbps", StreamHealth.rate(128_000));
        // Stream health's own lines are written as before.
        assertEquals("1920×1080 · 50 fps · 0.80 Mbps", StreamHealth.video(1920, 1080, 50, 800_000));
        assertEquals("mp4a.40.2 · 48 kHz · 2 ch · 128 kbps", StreamHealth.audio("mp4a.40.2", 48_000, 2, 128_000));
    }

    @Test
    public void theNetworkIsNamedOrSaidToBeMissing() {
        assertEquals("Ethernet", DeviceStatus.network(Collections.singletonList("Ethernet")));
        assertEquals("Wi-Fi / VPN", DeviceStatus.network(Arrays.asList("Wi-Fi", "VPN")));
        assertEquals("Not connected", DeviceStatus.network(Collections.emptyList()));
        assertEquals("a TV that can't tell", "", DeviceStatus.network(null));
        assertEquals("a network of a kind it has no name for isn't called missing", "", DeviceStatus.network(Collections.singletonList(Diagnostics.OTHER_NETWORK)));
        assertEquals("Ethernet", DeviceStatus.network(Arrays.asList(Diagnostics.OTHER_NETWORK, "Ethernet")));
        // What an interface stands for: Android's dummy0, up with a link-local address alone, is no network to be on.
        assertEquals(null, Diagnostics.networkKind("dummy0", false));
        assertEquals(null, Diagnostics.networkKind("dummy0", true));
        assertEquals(null, Diagnostics.networkKind("p2p0", false));
        assertEquals(Diagnostics.OTHER_NETWORK, Diagnostics.networkKind("rmnet0", true));
        assertEquals("the ones told by name, as before", "Wi-Fi", Diagnostics.networkKind("wlan0", false));
        assertEquals("Ethernet", Diagnostics.networkKind("eth0", true));
        assertEquals("VPN", Diagnostics.networkKind("tun0", false));
        I18n.set("es");
        assertEquals("Sin conexión", DeviceStatus.network(Collections.emptyList()));
    }

    @Test
    public void onlyThePartsThatHaveSomethingAreJoined() {
        assertEquals("12% · 4 cores", DeviceStatus.join("12%", "", "4 cores"));
        assertEquals("4 cores", DeviceStatus.join(null, "", "4 cores"));
        assertEquals("", DeviceStatus.join("", null));
    }

    private static float[] at(float left, float top, float right, float bottom) {
        return new float[]{left, top, right, bottom};
    }

    private static float[] other(float left, float top, float right, float bottom, float gap) {
        return new float[]{left, top, right, bottom, gap};
    }

    /**
     * In Stream health's corner, Device status goes past it and a gap: below it at the top, above it at the
     * bottom. Stream health isn't asked to move: only how far Device status does is worked out.
     */
    @Test
    public void inStreamHealthsCornerItGoesPastIt() {
        float[] health = other(600, 14, 946, 164, 8);
        // Top right, laid out at the corner too: its top goes from 14 to 164 + 8.
        assertEquals(158f, DeviceStatus.clear(at(560, 14, 946, 174), 0, false, Collections.singletonList(health), true), 0);
        // Bottom right, on a screen 540 high: its bottom goes from 526 to 376 - 8.
        float[] low = other(600, 376, 946, 526, 8);
        assertEquals(-158f, DeviceStatus.clear(at(560, 366, 946, 526), 0, true, Collections.singletonList(low), true), 0);
        // In a corner of its own, on the other side or the other row, it stays.
        assertEquals(0f, DeviceStatus.clear(at(14, 14, 400, 174), 0, false, Collections.singletonList(health), true), 0);
        assertEquals(0f, DeviceStatus.clear(at(560, 366, 946, 526), 0, true, Collections.singletonList(health), true), 0);
        assertEquals(0f, DeviceStatus.clear(at(14, 14, 400, 174), 0, false, Collections.emptyList(), true), 0);
    }

    /** What it lands on after a step is stepped past as well: a stream's name under Stream health, a second name. */
    @Test
    public void itStepsPastEverythingInItsWay() {
        float[] name = other(10, 10, 200, 40, 6), health = other(14, 46, 324, 196, 8), lower = other(10, 280, 200, 310, 6);
        // Top left in multi-view: below the name is Stream health, below that it would cover the lower stream's name.
        assertEquals(316f - 14, DeviceStatus.clear(at(14, 14, 300, 154), 0, false, Arrays.asList(name, health, lower), true), 0);
        assertEquals("in whatever order they are told", 316f - 14, DeviceStatus.clear(at(14, 14, 300, 154), 0, false, Arrays.asList(lower, health, name), true), 0);
        // Coming up from the bottom left over the bar (200 high): past the lower name, and nearer than its gap counts as covering.
        float[] tile = at(14, 386, 300, 526);
        // Lifted, it is from 186 to 326: a name that ends 6 above it is clear, one that ends nearer isn't.
        assertEquals(-200f, DeviceStatus.clear(tile, -200, true, Collections.singletonList(other(10, 150, 200, 180, 6)), true), 0);
        assertEquals(150f - 6 - 526, DeviceStatus.clear(tile, -200, true, Collections.singletonList(other(10, 150, 200, 181, 6)), true), 0);
    }

    /**
     * Stream health at the bottom, between two streams' names with a little less room than its height and both
     * gaps: it steps over the name it would cover and stays there, near the one above, which it doesn't cover.
     * Device status, which keeps its gaps, finds no room between any two of them.
     */
    @Test
    public void streamHealthStepsOnlyPastWhatItWouldCover() {
        float[] tile = at(636, 334, 946, 475);
        List<float[]> names = Arrays.asList(other(700, 10, 825, 41, 6), other(700, 190, 825, 221, 6), other(700, 370, 825, 401, 6));
        assertEquals("above the last name, 2 under the one before", 370f - 6 - 475, DeviceStatus.clear(tile, 0, true, names, false), 0);
        // With its gaps kept there is room neither there nor under the first name (47 to 184 for 141): past all three.
        assertEquals(10f - 6 - 475, DeviceStatus.clear(tile, 0, true, names, true), 0);
        assertEquals("nothing it would cover: it stays", 0f, DeviceStatus.clear(at(636, 402, 946, 475), 0, true, names, false), 0);
    }

    /**
     * The channel's bar lifts it from a bottom corner; what it then meets it steps over, upward. With Stream health
     * at the top of the same side there can be no room left: the place worked out is off the screen, which
     * {@code fits} tells, and the tile then waits unseen instead of covering Stream health.
     */
    @Test
    public void withNoRoomLeftItIsToldNotToFit() {
        float[] tile = at(14, 386, 300, 526), health = other(14, 14, 324, 164, 8);
        float move = DeviceStatus.clear(tile, -250, true, Collections.singletonList(health), true); // 136 to 276: on Stream health
        assertEquals(14f - 8 - 526, move, 0);
        assertEquals(false, DeviceStatus.fits(tile, move, 0, 290));
        // A lower bar leaves it room right above the bar.
        move = DeviceStatus.clear(tile, -100, true, Collections.singletonList(health), true);
        assertEquals(-100f, move, 0);
        assertEquals(true, DeviceStatus.fits(tile, move, 0, 440));
        assertEquals("under the bar's top", false, DeviceStatus.fits(tile, 0, 0, 440));
        assertEquals("at the screen's very edges", true, DeviceStatus.fits(at(0, 0, 10, 540), 0, 0, 540));
    }

    /**
     * Multi-view's column of three small streams on the right, each with its name up, and Stream health under the
     * first: below it there is no room for Device status before the next name, nor after. It goes beside the
     * column, left of Stream health (the widest thing in it), at the top; and at the left side, right of it.
     */
    @Test
    public void withNoRoomInItsColumnItGoesBesideIt() {
        float[] room = {0, 0, 960, 540};
        List<float[]> column = Arrays.asList(other(700, 10, 800, 40, 6), other(637, 48, 946, 188, 8),
                other(700, 192, 915, 222, 6), other(700, 372, 865, 402, 6));
        float[] to = DeviceStatus.place(at(672, 14, 946, 154), 0, false, true, column, 8, room);
        assertEquals("its right edge a gap left of Stream health", 637f - 8 - 946, to[0], 0);
        assertEquals("at the top there, with nothing in its way", 0f, to[1], 0);
        // With room in its own column it stays there, moved up or down only.
        to = DeviceStatus.place(at(672, 14, 946, 154), 0, false, true, column.subList(0, 3), 8, room);
        assertEquals(0f, to[0], 0);
        assertEquals(222f + 6 - 14, to[1], 0);
        // On the left the same, the other way; and what is in its way beside the column is stepped past there too.
        List<float[]> left = Arrays.asList(other(14, 386, 324, 526, 8), other(10, 200, 200, 300, 6), other(10, 20, 200, 60, 6), other(330, 400, 500, 430, 6));
        to = DeviceStatus.place(at(14, 386, 288, 526), 0, true, false, left, 8, room);
        assertEquals("a gap right of Stream health", 324f + 8 - 14, to[0], 0);
        assertEquals("above the name in its way there", 400f - 6 - 526, to[1], 0);
        // No room beside the column either: none at all.
        assertEquals(null, DeviceStatus.place(at(14, 386, 288, 526), 0, true, false, left, 8, new float[]{0, 0, 600, 540}));
        assertEquals(null, DeviceStatus.place(at(14, 386, 288, 526), -400, true, false, Collections.emptyList(), 8, room));
    }

    /** Two tiles in the two corners of one row, each with its gap to the edge and one between them, fit the screen. */
    @Test
    public void itIsNeverWiderThanHalfTheScreen() {
        assertEquals(924, DeviceStatus.maxWidth(1920, 28, 16));
        assertEquals(1920, 2 * DeviceStatus.maxWidth(1920, 28, 16) + 2 * 28 + 16);
        assertEquals(0, DeviceStatus.maxWidth(0, 28, 16));
    }

    /** A pop-up covers the right side: what is chosen for a right corner shows in the left one of its row meanwhile. */
    @Test
    public void aTileOnTheCoveredSideShowsAcrossFromIt() {
        assertEquals("top-left", StreamHealth.shownCorner("top-right", true));
        assertEquals("bottom-left", StreamHealth.shownCorner("bottom-right", true));
        assertEquals("bottom-left", StreamHealth.shownCorner("bottom-left", true));
        assertEquals("top-right", StreamHealth.shownCorner("top-right", false));
    }

    /** Each tile falls back to its own corner: Stream health's top right, Device status' bottom left. */
    @Test
    public void aCornerThatIsntOneFallsBackToTheTilesOwn() {
        assertEquals("bottom-left", StreamHealth.corner("middle", DeviceStatus.DEFAULT_CORNER));
        assertEquals("top-left", StreamHealth.corner("top-left", DeviceStatus.DEFAULT_CORNER));
        assertEquals("top-right", StreamHealth.corner(null));
    }
}
