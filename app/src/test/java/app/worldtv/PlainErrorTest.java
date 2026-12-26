package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.media3.common.PlaybackException;

import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HashSet;
import java.util.Set;

/**
 * The line in plain words that Diagnostics gets with every player error (owner, 2026-12-26: a stream whose server
 * sent an error page as its playlist left only "Error ERROR_CODE_PARSING_MANIFEST_MALFORMED, ParserException").
 */
public class PlainErrorTest {
    @Test
    public void anErrorPageSentAsAPlaylistIsSaidSo() {
        assertEquals("The stream's server sent something that isn't a playlist, often an error page: the stream is probably off at its source",
                Diagnostics.inPlainWords(PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED, 0));
    }

    @Test
    public void aRefusalByTheServerGoesByItsStatus() {
        int refused = PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS;
        assertEquals("The stream is no longer at its address (HTTP 404)", Diagnostics.inPlainWords(refused, 404));
        assertEquals("The stream is no longer at its address (HTTP 410)", Diagnostics.inPlainWords(refused, 410));
        assertEquals("The stream's server refuses to send it (HTTP 403): often limited to a region, or it wants a sign-in", Diagnostics.inPlainWords(refused, 403));
        assertEquals("The stream's server is turning requests away for now (HTTP 429)", Diagnostics.inPlainWords(refused, 429));
        assertEquals("The stream's server has a fault of its own (HTTP 503)", Diagnostics.inPlainWords(refused, 503));
        assertEquals("The stream's server answered with an error (HTTP 400)", Diagnostics.inPlainWords(refused, 400));
        assertEquals("no status known", "The stream's server answered with an error", Diagnostics.inPlainWords(refused, 0));
    }

    @Test
    public void theNetworkTheDataAndTheTvAreToldApart() {
        assertEquals("The stream's server didn't answer in time", Diagnostics.inPlainWords(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT, 0));
        assertEquals("The stream's server couldn't be reached: no connection, or the server is down",
                Diagnostics.inPlainWords(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, 0));
        assertEquals("The stream's data is damaged or cut short", Diagnostics.inPlainWords(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED, 0));
        assertEquals("This TV couldn't start a decoder for the stream's picture or sound", Diagnostics.inPlainWords(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, 0));
        assertEquals("This TV's sound output failed", Diagnostics.inPlainWords(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED, 0));
        assertEquals("The stream is copy-protected and can't be played here", Diagnostics.inPlainWords(PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED, 0));
        assertEquals("Playback fell too far behind the live stream", Diagnostics.inPlainWords(PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW, 0));
        assertEquals("The player waited too long for the stream or for this TV", Diagnostics.inPlainWords(PlaybackException.ERROR_CODE_TIMEOUT, 0));
    }

    /**
     * The TV's decoder failing on a stream that hasn't played yet isn't taken as the stream not working at once
     * (found in a TV's diagnostics, 2026-12-26): it is started once more, and only once; a stream that played goes
     * by the usual reloads.
     */
    @Test
    public void aDecoderFailureBeforeAnythingPlayedGetsOneMoreStart() {
        StallWatch watch = new StallWatch();
        watch.start(0);
        assertEquals("any other error at the start gives up at once", -1, watch.retryAfterError(100));
        assertEquals(StallWatch.DECODER_RETRY_MS, watch.retryAfterDecoderError(200));
        assertEquals("only once", -1, watch.retryAfterDecoderError(1_000));
        watch.start(2_000); // the next stream has a start of its own
        assertEquals(StallWatch.DECODER_RETRY_MS, watch.retryAfterDecoderError(2_100));
        watch.ready(); // it played: the usual pauses, counted in the usual budget
        assertEquals(StallWatch.RETRY_STEP_MS, watch.retryAfterDecoderError(10_000));
        assertEquals(2 * StallWatch.RETRY_STEP_MS, watch.retryAfterError(11_000));
        assertTrue("the extra start comes sooner than a reload", StallWatch.DECODER_RETRY_MS < StallWatch.RETRY_STEP_MS);
    }

    /** Which failures are worth that start: the decoder's own, not a format the TV can't play or no decoder being free. */
    @Test
    public void onlyADecodersOwnStumbleIsTriedAgain() {
        Throwable broke = new IllegalStateException("the decoder was in the wrong state");
        assertTrue(MainActivity.decoderStumbled(PlaybackException.ERROR_CODE_DECODING_FAILED, broke));
        assertTrue(MainActivity.decoderStumbled(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, broke));
        assertTrue(MainActivity.decoderStumbled(PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED, null));
        assertFalse("none free: asking again only keeps every pane asking",
                MainActivity.decoderStumbled(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, new RuntimeException("NO_MEMORY")));
        assertFalse(MainActivity.decoderStumbled(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, broke));
        assertFalse(MainActivity.decoderStumbled(PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES, broke));
        assertFalse("the server's answer", MainActivity.decoderStumbled(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, broke));
        assertFalse(MainActivity.decoderStumbled(PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED, broke));
    }

    /** Every error the player can name gets a sentence, and only those it can't place get the last resort. */
    @Test
    public void everyErrorThePlayerNamesHasWords() throws Exception {
        String lastResort = "The player stopped without saying more";
        Set<String> placed = new HashSet<>();
        int seen = 0;
        for (Field f : PlaybackException.class.getFields()) {
            if (!f.getName().startsWith("ERROR_CODE_") || !Modifier.isStatic(f.getModifiers()) || f.getType() != int.class) continue;
            int code = f.getInt(null);
            if (code >= PlaybackException.CUSTOM_ERROR_CODE_BASE) continue;
            seen++;
            String words = Diagnostics.inPlainWords(code, 0);
            assertFalse(f.getName(), words.isEmpty());
            assertTrue(f.getName() + ": " + words, Character.isUpperCase(words.charAt(0)) && !words.endsWith("."));
            assertFalse(f.getName() + " reads as the player's own name: " + words, words.contains("ERROR") || words.contains("Exception"));
            if (code >= 2000 && code < 7000) assertFalse(f.getName() + " has only the last resort", words.equals(lastResort));
            if (!words.equals(lastResort)) placed.add(words);
        }
        assertTrue("hardly any error looked at: " + seen, seen > 30);
        assertTrue("too few different sentences: " + placed.size(), placed.size() >= 20);
        assertEquals("one the player doesn't have", lastResort, Diagnostics.inPlainWords(999, 0));
    }
}
