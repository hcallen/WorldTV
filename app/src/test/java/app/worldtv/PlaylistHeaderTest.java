package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.TreeMap;

/**
 * A playlist may begin with blank lines or a byte order mark (ExoPlayer skips them, and so does
 * PlaylistRepair.read). What the repair adds goes after the header all the same: a tag above "#EXTM3U" makes
 * ExoPlayer refuse the playlist, and the stream stops at its next refresh (found in the code audit of 2026-12-17).
 */
public class PlaylistHeaderTest {
    private static final String BODY_FROM_10 = "#EXT-X-TARGETDURATION:6\n#EXT-X-MEDIA-SEQUENCE:10\n#EXTINF:6,\na10.ts\n"
            + "#EXT-X-DISCONTINUITY\n#EXTINF:6,\na11.ts\n#EXTINF:6,\na12.ts\n";
    /** The window has moved past the discontinuity: one came before what is listed now. */
    private static final String BODY_FROM_11 = "#EXT-X-TARGETDURATION:6\n#EXT-X-MEDIA-SEQUENCE:11\n#EXTINF:6,\na11.ts\n"
            + "#EXTINF:6,\na12.ts\n#EXTINF:6,\na13.ts\n";

    private static String afterTheWindowMoved(String before) {
        TreeMap<Long, Long> counts = new TreeMap<>();
        PlaylistRepair.repair(before + "#EXTM3U\n" + BODY_FROM_10, counts);
        return PlaylistRepair.repair(before + "#EXTM3U\n" + BODY_FROM_11, counts).text;
    }

    @Test
    public void theDiscontinuityCountGoesRightAfterTheHeader() {
        assertEquals("#EXTM3U\n" + PlaylistRepair.DISC_SEQ + ":1\n" + BODY_FROM_11, afterTheWindowMoved(""));
    }

    @Test
    public void neverAboveAHeaderThatComesAfterBlankLinesOrAByteOrderMark() {
        for (String before : new String[]{"\n", "\r\n", "  \n\t", "\uFEFF\n", "\uFEFF"}) {
            String out = afterTheWindowMoved(before);
            assertEquals("what came before the header stays, and the count follows the header",
                    before + "#EXTM3U\n" + PlaylistRepair.DISC_SEQ + ":1\n" + BODY_FROM_11, out);
        }
    }

    /** A short live window gets a start in its middle, also when the header isn't the first line. */
    @Test
    public void aShortWindowGetsItsStartAfterTheHeaderToo() {
        for (String before : new String[]{"", "\n", "\uFEFF", "\uFEFF\n"}) {
            PlaylistRepair.Repaired r = PlaylistRepair.repair(before + "#EXTM3U\n" + BODY_FROM_11, new TreeMap<>());
            assertFalse("says nothing of where to start", r.startGiven);
            String out = PlaylistRepair.startInsideWindow(r);
            assertTrue(out, out.startsWith(before + "#EXTM3U\n" + PlaylistRepair.START + ":TIME-OFFSET=-9.000\n#EXT-X-TARGETDURATION"));
        }
    }
}
