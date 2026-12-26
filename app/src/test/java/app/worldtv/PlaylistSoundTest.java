package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import org.junit.Test;

/**
 * A list of qualities that names only the picture's codec, though its segments carry sound, plays silent:
 * ExoPlayer believes the list and leaves the sound out (owner, 2026-12-20: a US cartoon channel, heard on no TV).
 * PlaylistRepair.soundUndeclared takes such codecs away, so the sound is found in the segments.
 */
public class PlaylistSoundTest {
    /** The channel's own list of qualities, as its server sent it on 2026-12-20. */
    private static final String PICTURE_ONLY = "#EXTM3U\n"
            + "#EXT-X-STREAM-INF:AVERAGE-BANDWIDTH=6250000,BANDWIDTH=7800000,RESOLUTION=1920x1080,FRAME-RATE=25.000,CODECS=\"avc1.640028\",CLOSED-CAPTIONS=NONE\n"
            + "tracks-v1a1/mono.ts.m3u8\n";

    @Test
    public void codecsThatNameOnlyThePictureAreTakenAway() {
        assertEquals("#EXTM3U\n"
                        + "#EXT-X-STREAM-INF:AVERAGE-BANDWIDTH=6250000,BANDWIDTH=7800000,RESOLUTION=1920x1080,FRAME-RATE=25.000,CLOSED-CAPTIONS=NONE\n"
                        + "tracks-v1a1/mono.ts.m3u8\n",
                PlaylistRepair.soundUndeclared(PICTURE_ONLY));
    }

    @Test
    public void codecsLastOnTheLineLeaveNoCommaBehind() {
        assertEquals("#EXTM3U\r\n#EXT-X-STREAM-INF:BANDWIDTH=800000\r\nlow.m3u8\r\n"
                        + "#EXT-X-STREAM-INF:BANDWIDTH=2000000\r\nhigh.m3u8\r\n",
                PlaylistRepair.soundUndeclared("#EXTM3U\r\n#EXT-X-STREAM-INF:BANDWIDTH=800000,CODECS=\"avc1.4d401e\"\r\nlow.m3u8\r\n"
                        + "#EXT-X-STREAM-INF:BANDWIDTH=2000000,CODECS=\"hvc1.1.6.L93.B0\"\r\nhigh.m3u8\r\n"));
    }

    @Test
    public void onlyCodecsItselfGoesNotSupplementalCodecs() {
        assertEquals("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1,SUPPLEMENTAL-CODECS=\"dvh1.08.07/db4h\",RESOLUTION=3840x2160\nuhd.m3u8\n",
                PlaylistRepair.soundUndeclared("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1,SUPPLEMENTAL-CODECS=\"dvh1.08.07/db4h\","
                        + "CODECS=\"hvc1.2.4.L150\",RESOLUTION=3840x2160\nuhd.m3u8\n"));
    }

    /**
     * A channel's list of qualities as its server sent it on 2026-12-26 (addresses shortened): every quality names
     * its sound, but the list of key pictures comes first, and ExoPlayer read the stream's codecs from that.
     */
    private static final String KEY_PICTURES_FIRST = "#EXTM3U\n#EXT-X-VERSION:6\n"
            + "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"aac\",LANGUAGE=\"en\",NAME=\"English\",DEFAULT=YES,AUTOSELECT=YES\n"
            + "#EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=28849,CODECS=\"avc1.4d001f\",RESOLUTION=960x540,URI=\"keys.m3u8\"\n"
            + "#EXT-X-STREAM-INF:BANDWIDTH=2112014,AVERAGE-BANDWIDTH=1645386,CODECS=\"mp4a.40.5,avc1.4d001f\",RESOLUTION=960x540,AUDIO=\"aac\",FRAME-RATE=30.000\n"
            + "540.m3u8\n"
            + "#EXT-X-STREAM-INF:BANDWIDTH=3473226,AVERAGE-BANDWIDTH=2577359,CODECS=\"mp4a.40.5,avc1.64001f\",RESOLUTION=1280x720,AUDIO=\"aac\",FRAME-RATE=30.000\n"
            + "720.m3u8\n";

    @Test
    public void aListOfKeyPicturesIsTakenOutWhereverItStands() {
        String keys = "#EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=28849,CODECS=\"avc1.4d001f\",RESOLUTION=960x540,URI=\"keys.m3u8\"\n";
        String repaired = PlaylistRepair.withoutKeyPictureLists(KEY_PICTURES_FIRST);
        assertEquals(KEY_PICTURES_FIRST.replace(keys, ""), repaired);
        // What is left starts with a quality that names its sound, and still has the sound's own line.
        assertEquals("#EXT-X-STREAM-INF:BANDWIDTH=2112014,AVERAGE-BANDWIDTH=1645386,CODECS=\"mp4a.40.5,avc1.4d001f\",RESOLUTION=960x540,AUDIO=\"aac\",FRAME-RATE=30.000",
                repaired.split("\n")[3]);
        assertSame("the sound's codecs stay, they are right", repaired, PlaylistRepair.soundUndeclared(repaired));
        // Several of them, with Windows line ends, the last line without one, and spaces before the tag.
        assertEquals("#EXTM3U\r\n#EXT-X-STREAM-INF:BANDWIDTH=1,CODECS=\"mp4a.40.2,avc1.64000b\"\r\nv.m3u8\r\n",
                PlaylistRepair.withoutKeyPictureLists("#EXTM3U\r\n  #EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=1,URI=\"a.m3u8\"\r\n"
                        + "#EXT-X-STREAM-INF:BANDWIDTH=1,CODECS=\"mp4a.40.2,avc1.64000b\"\r\nv.m3u8\r\n#EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=2,URI=\"b.m3u8\""));
    }

    /** The player is handed the list without them: taking them out is part of what every playlist goes through. */
    @Test
    public void thePlayerReadsTheListWithoutItsKeyPictures() throws Exception {
        String given = new String(PlaylistCopiesTest.given(new PlaylistRepair(), KEY_PICTURES_FIRST, ""),
                java.nio.charset.StandardCharsets.UTF_8);
        assertEquals("the first entry is a quality that names its sound",
                "#EXT-X-STREAM-INF:BANDWIDTH=2112014,AVERAGE-BANDWIDTH=1645386,CODECS=\"mp4a.40.5,avc1.4d001f\",RESOLUTION=960x540,AUDIO=\"aac\",FRAME-RATE=30.000",
                given.split("\n")[3]);
        assertEquals("nothing else went: eight lines, less the one", 7, given.split("\n").length);
    }

    @Test
    public void listsWithoutKeyPicturesStayAsTheyCame() {
        for (String same : new String[]{PICTURE_ONLY, "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6,\na.ts\n", "",
                "#EXTM3U\n#EXT-X-I-FRAMES-ONLY\n#EXT-X-TARGETDURATION:6\n#EXTINF:6,\na.ts\n"}) { // a media playlist of key pictures itself
            assertSame(same, PlaylistRepair.withoutKeyPictureLists(same));
        }
    }

    @Test
    public void listsThatNameTheSoundStayAsTheyCame() {
        String named = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1,CODECS=\"avc1.640028,mp4a.40.2\"\nv.m3u8\n";
        assertSame(named, PlaylistRepair.soundUndeclared(named));
        String soundOnly = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1,CODECS=\"mp4a.40.2\"\na.m3u8\n";
        assertSame(soundOnly, PlaylistRepair.soundUndeclared(soundOnly));
        // The sound has playlists of its own: the codecs are right that the segments hold the picture only.
        String separate = "#EXTM3U\n#EXT-X-MEDIA:GROUP-ID=\"aud\",TYPE=AUDIO,NAME=\"English\",URI=\"en.m3u8\"\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=1,CODECS=\"avc1.640028\",AUDIO=\"aud\"\nv.m3u8\n";
        assertSame(separate, PlaylistRepair.soundUndeclared(separate));
        String media = "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6,\na.ts\n";
        assertSame(media, PlaylistRepair.soundUndeclared(media));
    }
}
