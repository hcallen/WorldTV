package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.media3.common.Player;

import org.junit.Test;

/** What the 2026-12-26 review found in playback: the rules behind its fixes. */
public class PlaybackReviewTest {
    /**
     * The player stops by itself when another app takes the sound for good, or when what it was heard through goes
     * away: WorldTV shows that as a pause. Whatever WorldTV asks for itself, and the end of a stream, are not that.
     */
    @Test
    public void onlyThePlayerStoppingByItselfCountsAsAPause() {
        assertTrue(MainActivity.pausedItself(false, Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS));
        assertTrue(MainActivity.pausedItself(false, Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY));
        assertFalse(MainActivity.pausedItself(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST));
        assertFalse(MainActivity.pausedItself(false, Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM));
        assertFalse(MainActivity.pausedItself(false, Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE));
        // Playing again, for whatever reason, is no pause.
        assertFalse(MainActivity.pausedItself(true, Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS));
        assertFalse(MainActivity.pausedItself(true, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST));
    }

    /** The choice is the stream's: it stays while that stream is loaded again, and goes with another stream. */
    @Test
    public void theAudioChoiceLastsAsLongAsItsStream() {
        StreamOptions options = new StreamOptions();
        options.tune("https://tv.example/a.m3u8");
        options.audio = "fr|Français|2|audio/mp4a-latm|a2";
        assertFalse("the same stream counted as another", options.tune("https://tv.example/a.m3u8"));
        assertEquals("fr|Français|2|audio/mp4a-latm|a2", options.audio);
        assertTrue(options.tune("https://tv.example/b.m3u8"));
        assertNull("kept for another stream", options.audio);
        options.audio = "x";
        options.newStream(); // another of the channel's streams
        assertNull(options.audio);
    }

    /**
     * WholePictures.forgetTextError finds a field of Media3's text renderer by its name: 1.6.1 keeps a subtitle
     * stream's first error there for good, which held later streams up. When this fails after a Media3 update, the
     * field is gone (Media3 1.8 keeps no such error): then forgetTextError, its two calls, this test,
     * SubtitlesHoldUpDeviceTest's kept-error test and the rule in proguard-rules.pro can go.
     */
    @Test
    public void theTextRenderersKeptErrorIsFoundByItsName() {
        org.junit.Assert.assertNotNull("Media3's text renderer has no streamError any more", WholePictures.KEPT_TEXT_ERROR);
        org.junit.Assert.assertEquals(java.io.IOException.class, WholePictures.KEPT_TEXT_ERROR.getType());
    }
}
