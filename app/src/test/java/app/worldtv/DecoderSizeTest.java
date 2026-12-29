package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.exoplayer.DecoderCounters;

import org.junit.Test;

import java.util.Collections;

/** Which decoders are made afresh for a pane's next stream (WholePictures.renewForSize, renewAfterInterlaced), and when one is stuck. */
public class DecoderSizeTest {
    private static Format size(int width, int height) {
        return new Format.Builder().setWidth(width).setHeight(height).build();
    }

    @Test
    public void theEmulatorsDecoderIsMadeAfreshForAnotherPictureSize() {
        // TRT World (1080p), then 24 Hour Free Movies (720p): on the emulator the 720p picture showed small, top left.
        assertTrue(WholePictures.renewForSize("c2.goldfish.h264.decoder", size(1920, 1080), size(1280, 720)));
        assertTrue(WholePictures.renewForSize("OMX.android.goldfish.h264.decoder", size(1280, 720), size(1920, 1080)));
        assertTrue("only the height changing counts too",
                WholePictures.renewForSize("c2.goldfish.h264.decoder", size(1280, 720), size(1280, 540)));
    }

    @Test
    public void theSameSizeOrARealTvsDecoderKeepsTheQuickReuse() {
        assertFalse(WholePictures.renewForSize("c2.goldfish.h264.decoder", size(1920, 1080), size(1920, 1080)));
        // Fire TV (MediaTek) and the software decoder change size by themselves.
        assertFalse(WholePictures.renewForSize("OMX.MTK.VIDEO.DECODER.AVC", size(1920, 1080), size(1280, 720)));
        assertFalse(WholePictures.renewForSize("c2.android.avc.decoder", size(1920, 1080), size(1280, 720)));
    }

    /** The settings the streams of DecoderChangeDeviceTest start with (hls/scan), as the player hands them on. */
    private static final String INTERLACED = "67640028acd94078044fde0220000003002000000643e2c5b2c0", WHOLE = "67640029acd9805005bb011000003e90000ea600f18319a0";

    private static Format h264(String settings) {
        byte[] data = new byte[3 + settings.length() / 2];
        data[2] = 1; // 00 00 01, then the settings
        for (int i = 3; i < data.length; i++) data[i] = (byte) Integer.parseInt(settings.substring(2 * (i - 3), 2 * (i - 3) + 2), 16);
        return new Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264).setInitializationData(Collections.singletonList(data)).build();
    }

    /** The Google TV Streamer's decoder gave no picture of the channel after an interlaced one (owner's log, 2026-12-28). */
    @Test
    public void theStreamersDecoderIsMadeAfreshAfterInterlacedPictures() {
        assertTrue(WholePictures.renewAfterInterlaced("c2.mtk.avc.decoder", h264(INTERLACED)));
        assertFalse("other channels keep the quick reuse", WholePictures.renewAfterInterlaced("c2.mtk.avc.decoder", h264(WHOLE)));
        assertFalse("the Fire TV's doesn't mind", WholePictures.renewAfterInterlaced("OMX.MTK.VIDEO.DECODER.AVC", h264(INTERLACED)));
        assertFalse("nothing known of the stream", WholePictures.renewAfterInterlaced("c2.mtk.avc.decoder", size(1920, 1080)));
        assertFalse("settings cut short", WholePictures.renewAfterInterlaced("c2.mtk.avc.decoder", h264(INTERLACED.substring(0, 4))));
    }

    /** A live stream's pieces keep coming while its decoder is stuck: it doesn't stand still, and was given up all the same. */
    @Test
    public void aStuckDecoderIsStartedAgainOnceThoughDataKeepsArriving() {
        StallWatch w = new StallWatch();
        w.start(0);
        for (long t = 1_000; t <= 8_000; t += 1_000) {
            assertEquals(StallWatch.Step.WAIT, w.check(t, t, 15_000)); // more is loaded each second
            assertFalse("it doesn't stand still", w.standsStill(t));
            assertEquals("no picture since the 2nd second, at " + t, t == 6_000, w.decoderStuck(t, t >= 2_000));
        }
        assertFalse("not a second time", w.decoderStuck(20_000, true) || w.decoderStuck(22_000, true) || w.decoderStuck(24_000, true));
        w.start(30_000);
        assertFalse(w.decoderStuck(31_000, true));
        assertFalse(w.decoderStuck(33_000, true));
        assertFalse("a picture came", w.decoderStuck(34_000, false));
        assertFalse("counted from there again", w.decoderStuck(35_000, true));
        assertFalse(w.decoderStuck(37_000, true));
        assertFalse("not looked at for a while: paused, or off screen", w.decoderStuck(45_000, true));
        assertFalse(w.decoderStuck(47_000, true));
        assertTrue("another stream has its own", w.decoderStuck(49_000, true));
    }

    /** All there is of the stream was loaded by the first look, a second in: its subtitles were left out before the decoder's 4 seconds were over. */
    @Test
    public void aStuckDecoderIsStartedAgainBeforeSubtitlesAreBlamed() {
        StallWatch w = new StallWatch();
        w.start(0);
        for (long t = 1_000; t <= 5_000; t += 1_000) {
            assertEquals(StallWatch.Step.WAIT, w.check(t, 18_000, 15_000));
            assertEquals("at " + t, t == 5_000, w.decoderStuck(t, true));
            if (t < 5_000) assertFalse("the subtitles are blamed at " + t, w.standsStill(t));
        }
        w.restart(5_000);
        for (long t = 6_000; t <= 9_000; t += 1_000) {
            assertEquals(StallWatch.Step.WAIT, w.check(t, 18_000, 15_000));
            assertFalse(w.decoderStuck(t, true));
            assertEquals("the new decoder gives none either: now it can be the subtitles, at " + t, t == 9_000, w.standsStill(t));
        }
    }

    @Test
    public void aDecoderIsStuckWhenItTakesPicturesAndGivesNone() {
        DecoderCounters video = new DecoderCounters();
        assertFalse("it has had nothing yet", MainActivity.givesNoPicture(video, 12_000));
        video.queuedInputBufferCount = 8;
        assertTrue(MainActivity.givesNoPicture(video, 12_000));
        assertFalse("the stream is slow, not the decoder", MainActivity.givesNoPicture(video, 500));
        video.renderedOutputBufferCount = 1;
        assertFalse("a picture came: something else holds it up", MainActivity.givesNoPicture(video, 12_000));
        assertFalse("a radio station", MainActivity.givesNoPicture(null, 12_000));
    }
}
