package app.worldtv;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * What ExoPlayer is given to read for each playlist that comes in, byte for byte, and what working it out costs: a
 * live stream's playlist is read again every few seconds, in each of up to four panes, on a TV with little memory.
 */
public class PlaylistCopiesTest {

    private static byte[] given(PlaylistRepair repair, String playlist, String track) throws IOException {
        try (InputStream in = repair.repaired(new ByteArrayInputStream(playlist.getBytes(StandardCharsets.UTF_8)), track)) {
            return Util.readAll(in, Integer.MAX_VALUE);
        }
    }

    private static void assertGiven(String expected, PlaylistRepair repair, String playlist, String track) throws IOException {
        byte[] out = given(repair, playlist, track);
        assertEquals(expected, new String(out, StandardCharsets.UTF_8));
        assertArrayEquals(expected.getBytes(StandardCharsets.UTF_8), out);
    }

    @Test
    public void eachKindOfPlaylistIsGivenAsItAlwaysWas() throws IOException {
        PlaylistRepair repair = new PlaylistRepair();
        // Stamps left out, wherever they are (spaces before one, the last line without its line end); spaces kept
        // where they were; no count, as the stream gives none and none was seen before.
        assertGiven("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:50\n#EXTINF:2.0,\na50.ts\n"
                        + "#EXTINF:2.0,\na51.ts  \n\t#EXT-X-DISCONTINUITY\n#EXTINF:2.0,\na52.ts\n#EXTINF:2.0,\na53.ts\n",
                repair, "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:50\n"
                        + "#EXT-X-PROGRAM-DATE-TIME:2026-12-21T10:00:00Z\n#EXTINF:2.0,\na50.ts\n"
                        + "  #EXT-X-PROGRAM-DATE-TIME:2026-12-21T10:00:02Z\n#EXTINF:2.0,\na51.ts  \n"
                        + "\t#EXT-X-DISCONTINUITY\n#EXTINF:2.0,\na52.ts\n#EXTINF:2.0,\na53.ts\n"
                        + "#EXT-X-PROGRAM-DATE-TIME:2026-12-21T10:00:08Z", "");

        // The window moved past the discontinuity: its count, 1, goes right after the header, which follows a byte
        // order mark and a blank line here; a name in other alphabets comes through whole.
        assertGiven("\uFEFF\n#EXTM3U\n#EXT-X-DISCONTINUITY-SEQUENCE:1\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:52\n"
                        + "#EXTINF:2.0,\na52.ts\n#EXTINF:2.0,\na53.ts\n#EXT-X-DISCONTINUITY\n#EXTINF:2.0,Ünïcødé ✓\na54.ts\n"
                        + "#EXTINF:2.0,\na55.ts\n",
                repair, "\uFEFF\n#EXTM3U\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:52\n#EXTINF:2.0,\na52.ts\n"
                        + "#EXTINF:2.0,\na53.ts\n#EXT-X-DISCONTINUITY\n#EXTINF:2.0,Ünïcødé ✓\na54.ts\n#EXTINF:2.0,\na55.ts\n", "");

        // Lines ending in CR LF, the stream's own count written again in its place (with its CR), and a window of
        // 12 s, too short for three target durations and a segment: a start 6 s back goes right after the header.
        assertGiven("#EXTM3U\r\n#EXT-X-START:TIME-OFFSET=-6.000\n#EXT-X-TARGETDURATION:6\r\n#EXT-X-MEDIA-SEQUENCE:100\r\n"
                        + "#EXT-X-DISCONTINUITY-SEQUENCE:7\r\n#EXTINF:6.000,\r\ns100.ts\r\n#EXT-X-DISCONTINUITY\r\n"
                        + "#EXTINF:6.000,Ünïcødé ✓\r\ns101.ts\r\n",
                repair, "#EXTM3U\r\n#EXT-X-TARGETDURATION:6\r\n#EXT-X-MEDIA-SEQUENCE:100\r\n#EXT-X-DISCONTINUITY-SEQUENCE:7\r\n"
                        + "#EXT-X-PROGRAM-DATE-TIME:2026-12-21T10:00:00.000Z\r\n#EXTINF:6.000,\r\ns100.ts\r\n#EXT-X-DISCONTINUITY\r\n"
                        + "#EXT-X-PROGRAM-DATE-TIME:2026-12-21T10:00:06.000Z\r\n#EXTINF:6.000,Ünïcødé ✓\r\ns101.ts\r\n", "audio");

        // Nothing to repair: as it came.
        String ended = "#EXTM3U\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:0\n#EXTINF:2.0,\nb0.ts\n#EXTINF:2.0,\nb1.ts\n"
                + "#EXT-X-ENDLIST\n";
        assertGiven(ended, repair, ended, "vod");
        String delta = "#EXTM3U\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:60\n#EXT-X-SKIP:SKIPPED-SEGMENTS=3\n"
                + "#EXTINF:2.0,\na63.ts\n";
        assertGiven(delta, repair, delta, "");

        // A list of qualities: the codecs of a picture alone are left out, those with sound stay.
        assertGiven("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=800000\nlow.m3u8\n"
                        + "#EXT-X-STREAM-INF:BANDWIDTH=2000000,CODECS=\"avc1.640028,mp4a.40.2\",RESOLUTION=1280x720\nhigh.m3u8\n",
                repair, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=800000,CODECS=\"avc1.4d401e\"\nlow.m3u8\n"
                        + "#EXT-X-STREAM-INF:BANDWIDTH=2000000,CODECS=\"avc1.640028,mp4a.40.2\",RESOLUTION=1280x720\nhigh.m3u8\n", "");
    }

    /** A segment's length is the number Java's own parse makes of it, to the last bit, however it is written. */
    @Test
    public void segmentLengthsAreReadAsJavaReadsThem() {
        java.util.List<String> written = new java.util.ArrayList<>(java.util.Arrays.asList("6", "6.000", "5.005", "10.010",
                "2.002002", "0.1", "0.3", "1.", ".5", " 6.0 ", "\t4.004\r", "123456789012345", "12345678901234.5",
                "0.000000000000001", "1234567890123456", "9007199254740993", "1e3", "-1", "+2.5", "6.0f", "NaN", "0x1p3"));
        java.util.Random random = new java.util.Random(42);
        for (int i = 0; i < 20_000; i++) {
            StringBuilder b = new StringBuilder();
            int digits = 1 + random.nextInt(18), dot = random.nextInt(digits + 1);
            for (int d = 0; d < digits; d++) b.append(d == dot ? "." : "").append((char) ('0' + random.nextInt(10)));
            written.add(b.toString());
        }
        for (String w : written) {
            String line = "#EXTINF:" + w + ",";
            assertEquals(w, Double.doubleToRawLongBits(Double.parseDouble(w.trim())),
                    Double.doubleToRawLongBits(PlaylistRepair.seconds(line, 8, line.length() - 1)));
        }
        for (String notOne : new String[]{"", " ", ".", "6.0.1", "six"}) {
            try {
                PlaylistRepair.seconds(notOne, 0, notOne.length());
                throw new AssertionError("read as a number: " + notOne);
            } catch (NumberFormatException expected) {
                // as Double.parseDouble
            }
        }
    }

    /** A live window of 1,200 six-second segments, each with its stamp, as some streams keep for two hours back. */
    private static byte[] longWindow() {
        StringBuilder b = new StringBuilder("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:6\n#EXT-X-MEDIA-SEQUENCE:5000\n");
        for (int i = 0; i < 1200; i++) {
            b.append("#EXT-X-PROGRAM-DATE-TIME:2026-12-21T").append(String.format(java.util.Locale.ROOT, "%02d:%02d:%02d", i / 600, i / 10 % 60, i % 10 * 6))
                    .append(".000Z\n#EXTINF:6.000,\nhttps://cdn.example.org/live/channel/1080p/segment_").append(5000 + i).append(".ts\n");
        }
        return b.toString().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * The bytes this thread has allocated so far, as the JVM counts them (com.sun.management.ThreadMXBean), or
     * null where it can't. Reached by reflection: unit tests compile against Android's classes, which have no
     * java.lang.management.
     */
    private static java.util.function.LongSupplier allocated() {
        try {
            Object bean = Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null);
            Class<?> counting = Class.forName("com.sun.management.ThreadMXBean");
            if (!counting.isInstance(bean) || !(Boolean) counting.getMethod("isThreadAllocatedMemorySupported").invoke(bean)) return null;
            counting.getMethod("setThreadAllocatedMemoryEnabled", boolean.class).invoke(bean, true);
            java.lang.reflect.Method bytes = counting.getMethod("getThreadAllocatedBytes", long.class);
            long tid = Thread.currentThread().getId();
            return () -> {
                try {
                    return (Long) bytes.invoke(bean, tid);
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            };
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    /**
     * Allocation for each long playlist, counted by the JVM for this thread. Reading, repairing and handing it on
     * took 11.6 times its size (copies of the whole text, an object for every line and every segment's length); now
     * it takes about 6, and it is checked against 8.5, well clear of both.
     */
    @Test
    public void aLongPlaylistIsntCopiedOverAndOver() throws IOException {
        java.util.function.LongSupplier allocated = allocated();
        assumeTrue("this JVM counts allocation by thread", allocated != null);
        byte[] playlist = longWindow();
        assertTrue("about 150 KB: " + playlist.length, playlist.length > 140_000 && playlist.length < 160_000);
        PlaylistRepair repair = new PlaylistRepair();
        long least = Long.MAX_VALUE;
        for (int round = 0; round < 5; round++) {
            for (int i = 0; i < 20; i++) repair.repaired(new ByteArrayInputStream(playlist), "").close(); // warmed up
            long before = allocated.getAsLong();
            for (int i = 0; i < 20; i++) repair.repaired(new ByteArrayInputStream(playlist), "").close();
            least = Math.min(least, (allocated.getAsLong() - before) / 20);
        }
        double times = (double) least / playlist.length;
        System.out.println("PlaylistCopiesTest: " + least + " bytes allocated for a playlist of " + playlist.length
                + " (" + String.format(java.util.Locale.ROOT, "%.1f", times) + " times)");
        assertTrue(String.format(java.util.Locale.ROOT, "%.1f times the playlist's size", times), times < 8.5);
    }
}
