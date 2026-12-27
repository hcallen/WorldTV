package app.worldtv;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

/** Logos: the size they are kept at in memory, what is kept on disk, and what isn't asked for again too soon. */
public class LogoLoadingTest {
    private static final long MINUTE = 60_000;

    @Test
    public void picturesAreDecodedByHalvesThenKeptNoLargerThanShown() {
        // A 1000 × 600 logo for a 160 px tile: decoded at a quarter, 250 × 150 (an eighth would be 125 px wide).
        assertEquals(4, ImageLoader.sampleSize(1000, 600, 160));
        // Then kept at 160 × 96 rather than 250 × 150 (2.4 times the memory).
        assertArrayEquals(new int[]{160, 96}, ImageLoader.fittedSize(250, 150, 160));
        // Halving stops at 319 px for a tile; kept at 160 × 100 (100.3 rounded).
        assertArrayEquals(new int[]{160, 100}, ImageLoader.fittedSize(319, 200, 160));
        // A station's 799 px square art for the 400 px picture.
        assertArrayEquals(new int[]{400, 400}, ImageLoader.fittedSize(799, 799, 400));
        // Upright: its height is the longer side.
        assertArrayEquals(new int[]{16, 160}, ImageLoader.fittedSize(100, 1000, 160));
        // A thin line keeps at least one pixel.
        assertArrayEquals(new int[]{160, 1}, ImageLoader.fittedSize(2000, 1, 160));
        // One that already fits stays as it is, never made larger.
        assertArrayEquals(new int[]{160, 90}, ImageLoader.fittedSize(160, 90, 160));
        assertArrayEquals(new int[]{40, 30}, ImageLoader.fittedSize(40, 30, 160));
        assertEquals(1, ImageLoader.sampleSize(40, 30, 160));
    }

    @Test
    public void picturesTooLargeToDecodeOnATvAreTakenAsNone() {
        assertEquals("not a picture at all", 0, ImageLoader.sampleSize(-1, -1, 160));
        assertEquals("a side over 8192 px", 0, ImageLoader.sampleSize(8193, 100, 160));
        assertEquals(0, ImageLoader.sampleSize(9000, 100, 160));
        // Over 25 megapixels: a picture saved in passes takes some three bytes for each of its pixels while it is
        // decoded, however small it is shown, and four are decoded at a time.
        assertEquals("8192 × 8192 is 67 megapixels", 0, ImageLoader.sampleSize(8192, 8192, 160));
        assertEquals("5000 × 5001 is just over", 0, ImageLoader.sampleSize(5000, 5001, 160));
        // 5000 × 5000 is 25 megapixels exactly: decoded at 1/16, 312 × 312 (1/32 would be 156 px, under 160).
        assertEquals(16, ImageLoader.sampleSize(5000, 5000, 160));
        // Long and narrow, 16.8 megapixels: 1/32 is 256 × 64.
        assertEquals(32, ImageLoader.sampleSize(8192, 2048, 160));
    }

    /** A camera's 6000 × 4000 photo (24 megapixels: some songs' art, some large logos) is shown, smaller. */
    @Test
    public void aLargePhotoIsDecodedSmaller() {
        // For a tile: 1/32 is 187 × 125 (1/64 would be 93 px wide, under 160).
        assertEquals(32, ImageLoader.sampleSize(6000, 4000, 160));
        // For the 400 px picture: 1/8 is 750 × 500 (1/16 would be 375 px wide).
        assertEquals(8, ImageLoader.sampleSize(6000, 4000, 400));
        assertEquals("over the old limit of 16 megapixels too", 16, ImageLoader.sampleSize(5000, 4000, 160));
    }

    @Test
    public void aFullListOfFailedLogosForgetsOnlyTheOldest() {
        FailedImages failed = new FailedImages();
        failed.add("dead", true, 0); // no such file: never asked for again
        for (int i = 1; i < FailedImages.MAX; i++) failed.add("u" + i, true, 0);
        assertTrue(failed.skip("dead", 0)); // looked at again, so it is the newest now
        failed.add("one more", true, 0);
        assertTrue("the failed logos were all forgotten at once", failed.skip("u2", 0));
        assertTrue("a logo still looked at was forgotten", failed.skip("dead", 0));
        assertTrue(failed.skip("one more", 0));
        assertFalse("the one looked at least recently stayed", failed.skip("u1", 0));
    }

    @Test
    public void aServerThatDoesntAnswerIsLeftAloneLongerEachTime() {
        FailedImages failed = new FailedImages();
        String dead = "https://Logos.Dead.example/a.png", other = "https://logos.dead.example/b.png";
        failed.unreachable(dead, 0);
        assertTrue("its other logos aren't asked for either", failed.paused(other, 1));
        assertFalse(failed.paused("https://elsewhere.example/c.png", 1));
        assertFalse("the first pause is a minute", failed.paused(other, MINUTE));
        // The network was down: no server answered since, so the pause doesn't grow.
        failed.unreachable(other, MINUTE);
        assertFalse(failed.paused(other, 2 * MINUTE));
        // Another server sends a picture: the network works, and this server is to blame.
        failed.reached("https://elsewhere.example/c.png", 2 * MINUTE + 1);
        failed.unreachable(dead, 2 * MINUTE + 2);
        assertTrue(failed.paused(dead, 2 * MINUTE + 2 + 5 * MINUTE - 1));
        assertFalse("the second pause is five minutes", failed.paused(dead, 2 * MINUTE + 2 + 5 * MINUTE));
        // Logos asked for before the pause began, failing as they come back, don't count again.
        failed.reached("https://elsewhere.example/c.png", 8 * MINUTE);
        failed.unreachable(dead, 8 * MINUTE + 1);
        failed.unreachable(dead, 8 * MINUTE + 2);
        failed.unreachable(dead, 8 * MINUTE + 3);
        assertFalse("thirty minutes from the first of them", failed.paused(dead, 38 * MINUTE + 1));
        failed.reached("https://elsewhere.example/c.png", 39 * MINUTE);
        failed.unreachable(dead, 39 * MINUTE);
        assertTrue("and no more than thirty", failed.paused(dead, 69 * MINUTE - 1));
        assertFalse(failed.paused(dead, 69 * MINUTE));
        // Once it answers, it starts again from a minute.
        failed.reached(dead, 70 * MINUTE);
        assertFalse(failed.paused(dead, 70 * MINUTE));
        failed.unreachable(dead, 71 * MINUTE);
        assertFalse(failed.paused(dead, 72 * MINUTE));
    }

    @Test
    public void onlyAServerThatDoesntAnswerAtAllIsLeftAlone() {
        assertTrue(Http.isUnreachable(new UnknownHostException("logos.example")));
        assertTrue(Http.isUnreachable(new SocketTimeoutException()));
        assertTrue(Http.isUnreachable(new java.net.ConnectException("refused")));
        assertFalse("it answered: only that logo is missing", Http.isUnreachable(new Http.Status(404)));
        assertFalse(Http.isUnreachable(new Http.Status(503)));
        assertFalse(Http.isUnreachable(new IOException("Too large")));
    }

    /** A picture over the 3 MB limit is as good as none, however often it is asked for: given up on, as a missing one. */
    @Test
    public void aPictureTooLargeToDownloadIsGivenUpOn() throws Exception {
        byte[] most = new byte[3 * 1024 * 1024], larger = new byte[most.length + 1];
        try (ServerSocket server = TestServer.start(r -> TestServer.reply(200, "", r.path.equals("/larger.png") ? larger : most))) {
            String base = "http://127.0.0.1:" + server.getLocalPort();
            LogoFiles files = new LogoFiles(Fakes.tempDir());
            assertEquals("3 MB exactly is let through", most.length, files.bytes(base + "/most.png", 160, true).length);
            try {
                files.bytes(base + "/larger.png", 160, true);
                fail("downloaded whole");
            } catch (IOException e) {
                assertTrue("downloaded again every minute: " + e, Http.isGone(e));
                assertFalse("its server did answer", Http.isUnreachable(e));
            }
        }
        assertFalse("any other failure may be over in a minute", Http.isGone(new IOException("Connection reset")));
    }

    private interface Ask {
        void ask(String url) throws IOException;
    }

    /**
     * How many ms asking a server that accepts the connection, then says nothing, took to give up: it must give up
     * with a timeout.
     */
    private static long msToGiveUpOnASilentServer(Ask ask) throws Exception {
        List<Socket> held = java.util.Collections.synchronizedList(new ArrayList<>()); // filled on another thread
        ServerSocket silent = new ServerSocket(0, 8, InetAddress.getLoopbackAddress());
        Thread t = new Thread(() -> {
            try {
                while (true) held.add(silent.accept());
            } catch (IOException closed) {
                // done
            }
        });
        t.setDaemon(true);
        t.start();
        try {
            long start = System.nanoTime();
            try {
                ask.ask("http://127.0.0.1:" + silent.getLocalPort() + "/logo.png");
                fail("downloaded from a server that sent nothing");
            } catch (SocketTimeoutException expected) {
                // given up
            }
            return (System.nanoTime() - start) / 1_000_000;
        } finally {
            silent.close();
            t.join(5_000); // no connection is added after this
            synchronized (held) {
                for (Socket s : held) s.close();
            }
        }
    }

    @Test
    public void aLogoDownloadGivesUpOnAServerThatDoesntAnswer() throws Exception {
        long ms = msToGiveUpOnASilentServer(url -> Http.getBytes(url, 1024, 300));
        assertTrue("waited " + ms + " ms", ms >= 250 && ms < 5_000);
    }

    /** A logo's server that doesn't answer is given up on in a few seconds, not the 30 a list may take. */
    @Test
    public void theLogosOwnDownloadGivesUpSoon() throws Exception {
        LogoFiles files = new LogoFiles(Fakes.tempDir()); // its own download, as the app has it
        long ms = msToGiveUpOnASilentServer(url -> files.bytes(url, 160, false));
        assertTrue("waited " + ms + " ms", ms < 10_000);
    }

    /** Downloads that answer with what {@code reply} holds, or throw what it holds; counting them. */
    private static final class Server implements LogoFiles.Download {
        Object reply;
        final List<String> asked = new ArrayList<>();

        @Override
        public byte[] get(String url) throws IOException {
            asked.add(url);
            if (reply instanceof IOException) throw (IOException) reply;
            return (byte[]) reply;
        }
    }

    private static final String URL = "https://logos.example/one.png";

    @Test
    public void aLogoThatCantBeDownloadedAgainIsShownFromItsOldCopy() throws Exception {
        File dir = Fakes.tempDir();
        Server server = new Server();
        LogoFiles files = new LogoFiles(dir, server);
        long[] now = {1_000_000_000_000L};
        files.clock = () -> now[0];
        byte[] logo = {1, 2, 3};
        server.reply = logo;
        assertArrayEquals(logo, files.bytes(URL, 160, true));
        File kept = only(dir);
        assertTrue("written now on the test's clock, not years later on the computer's", kept.setLastModified(now[0]));
        assertArrayEquals("read from disk", logo, files.bytes(URL, 160, true));
        assertEquals(1, server.asked.size());

        // A month later it is due, and its server is gone.
        now[0] += LogoFiles.KEEP_MS;
        server.reply = new UnknownHostException("logos.example");
        assertArrayEquals("the logo was lost although its copy was on disk", logo, files.bytes(URL, 160, true));
        assertEquals(2, server.asked.size());
        // Shown from disk for a day, without asking the server at every look.
        now[0] += LogoFiles.OLD_COPY_MS - 1;
        assertArrayEquals(logo, files.bytes(URL, 160, true));
        assertEquals(2, server.asked.size());
        now[0] += 1;
        assertArrayEquals(logo, files.bytes(URL, 160, true));
        assertEquals("due again a day later", 3, server.asked.size());

        // Without a copy on disk the failure stands.
        try {
            files.bytes("https://logos.example/two.png", 160, true);
            fail("a logo that was never downloaded came from nowhere");
        } catch (IOException expected) {
            // shown as missing
        }
    }

    /** A logo kept while the clock was ahead is downloaded again, not kept until the clock gets there. */
    @Test
    public void aLogoDatedInTheFutureIsDue() throws Exception {
        File dir = Fakes.tempDir();
        Server server = new Server();
        LogoFiles files = new LogoFiles(dir, server);
        long[] now = {1_000_000_000_000L};
        files.clock = () -> now[0];
        server.reply = new byte[]{1, 2, 3};
        files.bytes(URL, 160, true);
        assertTrue(only(dir).setLastModified(now[0] + 10L * 24 * 60 * MINUTE)); // ten days ahead
        byte[] newer = {4, 5};
        server.reply = newer;
        assertArrayEquals("kept from ten days in the future", newer, files.bytes(URL, 160, true));
        assertEquals(2, server.asked.size());
    }

    @Test
    public void aServerThatDidntAnswerIsntAskedAgainDuringItsPause() throws Exception {
        File dir = Fakes.tempDir();
        Server server = new Server();
        LogoFiles files = new LogoFiles(dir, server);
        long[] now = {1_000_000_000_000L};
        files.clock = () -> now[0];
        server.reply = new SocketTimeoutException("connect timed out");
        for (String name : new String[]{"a", "b", "c", "d"}) {
            try {
                files.bytes("https://slow.example/" + name + ".png", 160, true);
                fail();
            } catch (SocketTimeoutException expected) {
                // missing for now
            }
        }
        assertEquals("a page of its logos tied up the downloads", 1, server.asked.size());
        now[0] += FailedImages.PAUSES_MS[0];
        try {
            files.bytes("https://slow.example/b.png", 160, true);
            fail();
        } catch (SocketTimeoutException expected) {
            // still not answering
        }
        assertEquals("asked again once its pause was over", 2, server.asked.size());
    }

    @Test
    public void aLogoTooLargeToKeepIsKeptAtTheSizeItIsShown() throws Exception {
        File dir = Fakes.tempDir();
        Server server = new Server();
        LogoFiles files = new LogoFiles(dir, server);
        byte[] huge = new byte[LogoFiles.MAX_STORED_BYTES + 1];
        huge[0] = 7;
        server.reply = huge;
        assertArrayEquals(huge, files.bytes(URL, 160, true));
        assertEquals("kept as it came", 0, dir.listFiles().length);
        assertTrue(files.needsSmallCopy(URL, 160, huge.length));
        assertFalse("small enough to keep as it came", files.needsSmallCopy(URL, 160, LogoFiles.MAX_STORED_BYTES));
        byte[] small = {9, 8, 7};
        files.keepSmall(URL, 160, out -> out.write(small));
        assertFalse("kept already", files.needsSmallCopy(URL, 160, huge.length));
        assertTrue("another size has its own", files.needsSmallCopy(URL, 400, huge.length));
        assertArrayEquals("the small copy, not 512 KB downloaded again", small, files.bytes(URL, 160, true));
        assertEquals(1, server.asked.size());
        // A picture that turns out to be none is forgotten, in both sizes.
        files.forget(URL, 160);
        assertEquals(0, dir.listFiles().length);
        // Song art is never kept.
        server.reply = new byte[]{1};
        files.bytes("https://art.example/song.jpg", 400, false);
        assertEquals(0, dir.listFiles().length);
    }

    private static File only(File dir) {
        File[] in = dir.listFiles();
        assertNotNull(in);
        assertEquals(Arrays.toString(in), 1, in.length);
        return in[0];
    }

    /** A server whose replies go out 1000 bytes at a time, 50 ms apart, as a live stream's do. */
    private static ServerSocket slowServer(java.util.concurrent.atomic.AtomicInteger asked, int bytes) throws IOException {
        ServerSocket slow = new ServerSocket(0, 8, InetAddress.getLoopbackAddress()) {
            @Override
            public Socket accept() throws IOException {
                Socket s = new Socket() {
                    @Override
                    public java.io.OutputStream getOutputStream() throws IOException {
                        return new java.io.FilterOutputStream(super.getOutputStream()) {
                            @Override
                            public void write(byte[] b, int off, int len) throws IOException {
                                for (int at = 0; at < len; at += 1000) {
                                    out.write(b, off + at, Math.min(1000, len - at));
                                    TestServer.pause(50);
                                }
                            }
                        };
                    }
                };
                implAccept(s);
                return s;
            }
        };
        return TestServer.start(slow, r -> {
            asked.incrementAndGet();
            return TestServer.reply(200, "", new byte[bytes]);
        }, Runnable::run);
    }

    /**
     * A logo's address that is really a live stream sends a little all the time, so no read of it ever times out: it is
     * given up on once the whole download took too long, for good, as one that is too large is. Its server answered,
     * so its other logos aren't kept waiting for it (found by the review of this change: they were, for up to half an
     * hour).
     */
    @Test
    public void aLogoThatNeverStopsArrivingIsGivenUpOn() throws Exception {
        java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
        try (ServerSocket server = slowServer(asked, 100_000)) { // five seconds of it
            String base = "http://127.0.0.1:" + server.getLocalPort();
            LogoFiles files = new LogoFiles(Fakes.tempDir(), 400);
            long start = System.nanoTime();
            try {
                files.bytes(base + "/live", 160, true);
                fail("downloaded it whole");
            } catch (Http.TooLong expected) {
                assertTrue("it would be asked for again", Http.isGone(expected));
                assertFalse("taken for a server that doesn't answer", Http.isUnreachable(expected));
            }
            long ms = (System.nanoTime() - start) / 1_000_000;
            assertTrue("gave up after " + ms + " ms", ms >= 350 && ms < 3_000);
            assertFalse("its server's other logos wait for it", files.failed.paused(base + "/other.png", System.currentTimeMillis()));
            assertEquals(1, asked.get());
        }
    }

    /** Only a logo's download has a limit on the whole of it: others may take as long as something keeps arriving. */
    @Test
    public void otherDownloadsMayTakeLongerThanEachPartOfThem() throws Exception {
        try (ServerSocket server = slowServer(new java.util.concurrent.atomic.AtomicInteger(), 20_000)) { // a second of it
            assertEquals(20_000, Http.getBytes("http://127.0.0.1:" + server.getLocalPort() + "/list", 100_000, 500).length);
        }
    }
}
