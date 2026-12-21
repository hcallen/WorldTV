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
