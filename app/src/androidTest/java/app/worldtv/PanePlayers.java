package app.worldtv;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.os.Build;
import android.net.Uri;
import android.os.Handler;
import android.util.Log;

import androidx.media3.common.MediaItem;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.test.platform.app.InstrumentationRegistry;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/** Multi-view panes' players for device tests, made and fed as WorldTV makes and feeds its own. */
@UnstableApi
final class PanePlayers {
    private PanePlayers() {
    }

    /**
     * The test's streams (androidTest assets/dir), copied where the player reads them: its asset reader only
     * sees the app's own. Returns the address of the playlist.
     */
    static String copy(String dir, String playlist) throws IOException {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Context fixtures = InstrumentationRegistry.getInstrumentation().getContext();
        File to = new File(app.getCacheDir(), dir);
        if (!to.isDirectory() && !to.mkdirs()) throw new IOException("can't make " + to);
        for (String name : fixtures.getAssets().list(dir)) {
            try (InputStream in = fixtures.getAssets().open(dir + "/" + name);
                 OutputStream out = new FileOutputStream(new File(to, name))) {
                byte[] buf = new byte[16384];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            }
        }
        return Uri.fromFile(new File(to, playlist)).toString();
    }

    /** A file of the tests' own (androidTest assets), such as "hls/muxed/s00.ts": 1 MB at most. */
    static byte[] asset(String path) throws IOException {
        try (InputStream in = InstrumentationRegistry.getInstrumentation().getContext().getAssets().open(path)) {
            return Util.readAll(in, 1024 * 1024);
        }
    }

    /** The same for a text file, such as a playlist. */
    static String text(String path) throws IOException {
        return new String(asset(path), java.nio.charset.StandardCharsets.UTF_8);
    }

    /**
     * A web server on this device with one folder of the tests' own files (such as "hls/muxed"): WorldTV itself
     * plays streams from the web only.
     */
    static java.net.ServerSocket serve(String dir, java.util.concurrent.ExecutorService workers) throws IOException {
        return serve(dir, workers, path -> true);
    }

    /** @param there asked for each file as it is requested (its path): false answers that there is no such file */
    static java.net.ServerSocket serve(String dir, java.util.concurrent.ExecutorService workers,
                                       java.util.function.Predicate<String> there) throws IOException {
        return serve(dir, workers, there, name -> null);
    }

    /** @param made a playlist written as it is asked for (a live one, by its name), or null for a file of the folder */
    static java.net.ServerSocket serve(String dir, java.util.concurrent.ExecutorService workers,
                                       java.util.function.Predicate<String> there,
                                       java.util.function.Function<String, String> made) throws IOException {
        return TestServer.start(r -> {
            if (!there.test(r.path)) return TestServer.reply(404, "", "");
            String name = r.path.substring(r.path.lastIndexOf('/') + 1);
            String written = made.apply(name);
            if (written != null) return TestServer.reply(200, "Content-Type: application/vnd.apple.mpegurl\r\n", written);
            try (InputStream in = InstrumentationRegistry.getInstrumentation().getContext().getAssets().open(dir + "/" + name)) {
                String type = name.endsWith(".m3u8") ? "application/vnd.apple.mpegurl" : name.endsWith(".vtt") ? "text/vtt" : "video/mp2t";
                return TestServer.reply(200, "Content-Type: " + type + "\r\n", Util.readAll(in, 16 * 1024 * 1024));
            } catch (IOException none) {
                return TestServer.reply(404, "", "");
            }
        }, workers);
    }

    /**
     * The tests' stream (hls/muxed) as a live one: its six pieces of 2 seconds over and over, four listed at a time and one more
     * every 2 seconds, with a break (a discontinuity) before each round's first piece.
     *
     * @param at    how long the server has been up, in ms
     * @param apart how many breaks more than there were this playlist says it has had
     * @param video the picture's playlist, or else the subtitles' (the same empty piece each time)
     */
    static String live(long at, int apart, boolean video) {
        long first = at / 2000;
        StringBuilder b = new StringBuilder("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:" + first
                + "\n#EXT-X-DISCONTINUITY-SEQUENCE:" + (first / 6 + apart) + "\n");
        for (long i = first; i < first + 4; i++) {
            if (i > first && i % 6 == 0) b.append("#EXT-X-DISCONTINUITY\n");
            b.append("#EXTINF:2.000000,\n").append(video ? "s0" + i % 6 + ".ts" : "none.vtt").append('\n');
        }
        return b.toString();
    }

    /** A server that takes a call and never answers: what is played from it goes on loading, until it is closed. */
    static java.net.ServerSocket silent() throws IOException {
        return new java.net.ServerSocket(0, 50, java.net.InetAddress.getLoopbackAddress());
    }

    /**
     * Serves the tests' stream as a live one, at "live.m3u8" ({@link #live}): for a test that needs something to play
     * on, whatever it is. A public channel's server can be slow for an evening (2026-12-28), which says nothing of WorldTV.
     */
    static java.net.ServerSocket serveLive(java.util.concurrent.ExecutorService workers) throws IOException {
        return serveLive(workers, new java.util.concurrent.CountDownLatch(0));
    }

    /** @param starts nothing is answered before this is let go: until then the stream goes on loading */
    static java.net.ServerSocket serveLive(java.util.concurrent.ExecutorService workers, java.util.concurrent.CountDownLatch starts) throws IOException {
        long began = android.os.SystemClock.elapsedRealtime();
        return serve("hls/muxed", workers, path -> {
            try {
                starts.await();
                return true;
            } catch (InterruptedException over) {
                return false;
            }
        }, name -> name.endsWith("live.m3u8") ? live(android.os.SystemClock.elapsedRealtime() - began, 0, true) : null);
    }

    /**
     * Serves the tests' stream with its sound apart, told as one in two qualities (96p and 48p) and two languages
     * (English and Deutsch), with captions, at "every-row.m3u8": one that has each of the options' rows about a stream.
     */
    static java.net.ServerSocket serveEveryRow(java.util.concurrent.ExecutorService workers) throws IOException {
        String everyRow = "#EXTM3U\n#EXT-X-VERSION:3\n"
                + "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",NAME=\"English\",LANGUAGE=\"en\",DEFAULT=YES,AUTOSELECT=YES,URI=\"1.m3u8\"\n"
                + "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",NAME=\"Deutsch\",LANGUAGE=\"de\",DEFAULT=NO,AUTOSELECT=YES,URI=\"other-sound.m3u8\"\n"
                + "#EXT-X-MEDIA:TYPE=CLOSED-CAPTIONS,GROUP-ID=\"cc\",NAME=\"English\",LANGUAGE=\"en\",INSTREAM-ID=\"CC1\"\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=79200,RESOLUTION=160x96,CODECS=\"avc1.42c00b,mp4a.40.2\",AUDIO=\"a\",CLOSED-CAPTIONS=\"cc\"\n0.m3u8\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=40000,RESOLUTION=80x48,CODECS=\"avc1.42c00b,mp4a.40.2\",AUDIO=\"a\",CLOSED-CAPTIONS=\"cc\"\nsmaller.m3u8\n";
        // The player takes two playlists at one address for one: each again under a name of its own.
        java.util.Map<String, String> written = new java.util.HashMap<>();
        written.put("every-row.m3u8", everyRow);
        written.put("smaller.m3u8", text("hls/separate/0.m3u8"));
        written.put("other-sound.m3u8", text("hls/separate/1.m3u8"));
        return serve("hls/separate", workers, path -> true, written::get);
    }

    /** A channel of that server's with two streams, the first with every row the options have about a stream. */
    static Channel everyRow(java.net.ServerSocket server, String id, String name) throws IOException {
        Channel c = channel(server, id, name, "every-row.m3u8");
        c.sources.add(channel(server, "other", "other", "index.m3u8").sources.get(0));
        return c;
    }

    /** A channel whose one stream is this file of that server's. */
    static Channel channel(java.net.ServerSocket server, String id, String name, String file) throws IOException {
        Channel c = new Channel(false, id, name);
        // The address the server listens on: the device's own, which is ::1 on Android and 127.0.0.1 elsewhere.
        String link = new java.net.URL("http", server.getInetAddress().getHostAddress(), server.getLocalPort(), "/" + file).toString();
        c.sources.add(new Channel.Source(link, null, null, null, null, false));
        return c;
    }

    /** The player of the pane that has the sound in WorldTV itself; null before anything played there. */
    static ExoPlayer player(MainActivity a) {
        return (ExoPlayer) Reach.field(Reach.call(a, "active"), "player");
    }

    /** Whether that pane is playing right now. */
    static boolean playing(MainActivity a) {
        ExoPlayer p = player(a);
        return p != null && p.isPlaying();
    }

    /** Leaves full screen and stops what plays there, so that nothing plays on after a test. Call on the main thread. */
    static void stop(MainActivity a) {
        if ((boolean) Reach.field(a, "fullscreen")) Reach.call(a, "exitFullscreen");
        Reach.call(Reach.call(a, "active"), "halt", new Object[]{null});
    }

    /** A multi-view pane's player, silent (a TV someone may be near), playing uri. Call on handler's thread. */
    static ExoPlayer start(Handler handler, PaneSelection.Limit limit, String uri, AnalyticsListener listener) {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        ExoPlayer p = MainActivity.panePlayer(context, new WholePictures(context), limit, new PaneLoadControl(), true)
                .setLooper(handler.getLooper())
                .build();
        p.setVolume(0f);
        p.addAnalyticsListener(listener);
        p.setMediaSource(MainActivity.repairedHls(new DefaultDataSource.Factory(context), new MediaItem.Builder().setUri(uri)));
        p.prepare();
        p.play();
        return p;
    }

    /** Waits until done (checked on the players' thread); fails naming what, with the state when it gave up. */
    static void waitFor(Handler handler, String what, long ms, Callable<Boolean> done, Callable<String> state) {
        if (!Reach.waitUntil(() -> Reach.on(handler, done), ms, 20)) {
            throw new AssertionError("timed out waiting for " + what + Reach.on(handler, state));
        }
    }

    /**
     * Waits until the player has decoded sound and played it for a moment; fails saying what it was doing, and
     * what the test adds.
     */
    static void waitForSound(Handler handler, ExoPlayer player, Callable<String> more) {
        waitFor(handler, "sound to be decoded", 20_000, () -> {
            androidx.media3.exoplayer.DecoderCounters counters = player.getAudioDecoderCounters();
            return counters != null && counters.renderedOutputBufferCount > 20 && player.getCurrentPosition() > 1500;
        }, () -> more.call() + ", state " + player.getPlaybackState() + ", error " + player.getPlayerError());
    }

    private static final String TAG = "PanePlayers";
    /** More than any TV has: when this many start, the decoders never ran out and a test proves nothing. */
    private static final int MOST = 32;

    /** The first hardware H.264 decoder, the one the player asks for first. */
    static String hardwareAvcDecoder() {
        for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
            if (info.isEncoder() || !supports(info, MediaFormat.MIMETYPE_VIDEO_AVC)) continue;
            boolean hardware = Build.VERSION.SDK_INT >= 29 ? info.isHardwareAccelerated() && !info.isAlias()
                    : !Diagnostics.softwareDecoder(info.getName());
            if (hardware && !info.getName().endsWith(".secure")) return info.getName();
        }
        return null;
    }

    private static boolean supports(MediaCodecInfo info, String mime) {
        for (String type : info.getSupportedTypes()) if (type.equalsIgnoreCase(mime)) return true;
        return false;
    }

    /**
     * Takes the device's hardware H.264 decoders until it refuses one, then gives back all but free of them.
     * Returns those it keeps, for the caller to release.
     */
    static List<MediaCodec> leaveFree(int free) {
        String name = hardwareAvcDecoder();
        assertNotNull("no hardware H.264 decoder on this device", name);
        List<MediaCodec> taken = new ArrayList<>();
        boolean ranOut = false;
        while (!ranOut && taken.size() < MOST) {
            MediaCodec codec = null;
            try {
                codec = MediaCodec.createByCodecName(name);
                codec.configure(MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, 1280, 720), null, null, 0);
                codec.start();
                taken.add(codec);
            } catch (Exception | Error refused) {
                Log.i(TAG, "refused: " + refused);
                if (codec != null) codec.release();
                ranOut = true;
            }
        }
        Log.i(TAG, "took " + taken.size() + " of " + name + ", leaving " + free + " free");
        boolean enough = taken.size() >= free;
        if (!ranOut || !enough) for (MediaCodec codec : taken) codec.release(); // before failing: later tests need them
        assertTrue(name + " never ran out after " + MOST, ranOut);
        assertTrue("fewer than " + free + " free to begin with", enough);
        for (int i = 0; i < free; i++) taken.remove(taken.size() - 1).release();
        return taken;
    }
}
