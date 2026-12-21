package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DecoderCounters;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo;
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

/**
 * Streams with MP2 sound (MPEG-1 Layer II, common in broadcast TV) are heard on every TV (owner, 2026-12-20).
 * Some TVs have no MP2 decoder of their own (Google TV, Fire TV): there WorldTV's own FFmpeg one plays it. A TV
 * that has one (the TiVo) keeps using its own. A short test stream with MP2 sound plays as a pane plays: by itself,
 * and behind a list of qualities that names only the picture's codec, as that channel's does (PlaylistRepair).
 *
 * Run on the gumtv_test emulator (no MP2 decoder: FFmpeg's) and the TiVo (its own): connectedDebugAndroidTest.
 */
@UnstableApi
@RunWith(AndroidJUnit4.class)
public class Mp2SoundTest {
    private static final String TAG = "Mp2SoundTest";
    private final HandlerThread thread = new HandlerThread("player");
    private ExoPlayer player;
    private Handler handler;
    private volatile String decoder = "";

    @Test
    public void mp2SoundIsDecodedByTheTvsOwnDecoderElseByWorldTVs() throws Exception {
        heard(PanePlayers.copy("hls/mp2", "index.m3u8"));
    }

    @Test
    public void soundIsHeardWhenTheQualitiesNameOnlyThePicturesCodec() throws Exception {
        heard(PanePlayers.copy("hls/mp2", "master.m3u8"));
    }

    private void heard(String uri) throws Exception {
        List<MediaCodecInfo> own = MediaCodecUtil.getDecoderInfos(MimeTypes.AUDIO_MPEG_L2, false, false);
        thread.start();
        handler = new Handler(thread.getLooper());
        player = Reach.on(handler, () -> PanePlayers.start(handler, new PaneSelection.Limit(), uri, new AnalyticsListener() {
            @Override
            public void onAudioDecoderInitialized(EventTime time, String name, long initializedTimestampMs, long initializationDurationMs) {
                decoder = name;
            }
        }));
        PanePlayers.waitFor(handler, "sound to be decoded", 20_000, () -> {
            DecoderCounters counters = player.getAudioDecoderCounters();
            return counters != null && counters.renderedOutputBufferCount > 20 && player.getCurrentPosition() > 1500;
        }, () -> " decoder " + decoder + ", state " + player.getPlaybackState() + ", error " + player.getPlayerError());
        Log.i(TAG, "own MP2 decoders " + own.size() + ", sound decoded by " + decoder);
        if (own.isEmpty()) {
            assertTrue("a TV without an MP2 decoder didn't use WorldTV's: " + decoder, decoder.startsWith("ffmpeg"));
        } else {
            assertEquals("a TV with its own MP2 decoder didn't use it", own.get(0).name, decoder);
        }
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
