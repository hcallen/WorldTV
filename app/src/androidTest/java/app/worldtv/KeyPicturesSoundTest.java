package app.worldtv;

import static org.junit.Assert.assertTrue;

import android.os.Handler;
import android.os.HandlerThread;

import androidx.media3.common.C;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * A channel played its picture with no sound on every TV (owner, 2026-12-26): its list of qualities starts with a
 * list of key pictures, and ExoPlayer took that entry's codecs, the picture's alone, for the whole stream's.
 * Played here as WorldTV plays it: the tests' own stream with sound, behind such a list (assets hls/muxed,
 * keys-first.m3u8).
 */
@UnstableApi
@RunWith(AndroidJUnit4.class)
public class KeyPicturesSoundTest {
    private final HandlerThread thread = new HandlerThread("player");
    private ExoPlayer player;
    private Handler handler;
    private volatile String decoder = "none";

    @Test
    public void soundIsHeardWhenAListOfKeyPicturesComesFirst() throws Exception {
        String uri = PanePlayers.copy("hls/muxed", "keys-first.m3u8");
        thread.start();
        handler = new Handler(thread.getLooper());
        player = Reach.on(handler, () -> PanePlayers.start(handler, new PaneSelection.Limit(), uri, new AnalyticsListener() {
            @Override
            public void onAudioDecoderInitialized(EventTime time, String name, long initializedTimestampMs, long initializationDurationMs) {
                decoder = name;
            }
        }));
        PanePlayers.waitForSound(handler, player, () -> " sound decoder " + decoder + ", tracks " + kinds(player.getCurrentTracks()));
        String tracks = Reach.on(handler, () -> kinds(player.getCurrentTracks()));
        assertTrue("picture and sound should both play: " + tracks, tracks.contains("picture") && tracks.contains("sound"));
    }

    /** The kinds of track being played. */
    private static String kinds(Tracks tracks) {
        StringBuilder out = new StringBuilder();
        for (Tracks.Group g : tracks.getGroups()) {
            if (g.isSelected()) out.append(g.getType() == C.TRACK_TYPE_AUDIO ? "sound " : g.getType() == C.TRACK_TYPE_VIDEO ? "picture " : "");
        }
        return out.toString().trim();
    }

    @After
    public void release() throws Exception {
        if (player != null) Reach.on(handler, () -> {
            player.release();
            return null;
        });
        thread.quitSafely();
    }
}
