package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorSpace;
import android.graphics.HardwareRenderer;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RecordingCanvas;
import android.graphics.RenderNode;
import android.hardware.HardwareBuffer;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Drawing the globe, on the real map at a TV's 1920×1080: a few dozen path draws a frame at most, every kind of
 * country keeps its own colour, and enclaves (Lesotho inside South Africa, the Vatican inside Italy) show.
 *
 * The screen's GPU renderer draws every scene as the software canvas the other checks read does.
 *
 * With the instrumentation argument globeBench=<tag> it also times frames in each scene (software and with the GPU
 * renderer) and saves each scene as a PNG named after the tag, to compare the looks before and after a change;
 * globeScene=<name> keeps to one scene.
 */
@RunWith(AndroidJUnit4.class)
public class GlobeDrawTest {

    private static final int W = 1920, H = 1080;
    /** Countries left dark (no channels) in these scenes: Lesotho and the Vatican are enclaves of lit countries. */
    private static final List<String> EMPTY = Arrays.asList("AQ", "LS", "VA", "GL", "EH", "TF", "FK", "SJ", "KP", "TD", "MN");
    /** The countries you've tuned in to, most first, as Stats opens the globe with them. */
    private static final List<String> EXPLORED = Arrays.asList("FR", "BR", "JP", "DE", "IN", "CA", "AU", "ZA", "MX", "IT", "NG", "SE");

    /** A scene: a chosen country (or none), or a free view (lon, lat, zoom) as in the middle of a hop. */
    private static final class Scene {
        final String name, code;
        final double lon, lat, zoom;
        final boolean ranks;

        Scene(String name, String code, boolean ranks) {
            this(name, code, 0, 0, 0, ranks);
        }

        Scene(String name, String code, double lon, double lat, double zoom, boolean ranks) {
            this.name = name;
            this.code = code;
            this.lon = lon;
            this.lat = lat;
            this.zoom = zoom;
            this.ranks = ranks;
        }
    }

    private static final Scene[] SCENES = {
            new Scene("us-zoomed-out", "US", false),
            new Scene("luxembourg-zoomed-in", "LU", false),
            new Scene("switzerland", "CH", false),
            new Scene("horizon-asia", "CN", 100, 30, 1, false),
            new Scene("mid-hop-europe-africa", "IT", 15, 25, 2.5, false),
            new Scene("explored-from-stats", "FR", true),
            new Scene("lesotho-enclave", "ZA", 28, -29.5, 7, false),
            new Scene("lesotho-beside-botswana", "BW", 28, -29.5, 7, false),
    };

    private static GlobeView globe(Scene s) throws Exception {
        GlobeView g = new GlobeView(InstrumentationRegistry.getInstrumentation().getTargetContext());
        long t0 = SystemClock.elapsedRealtimeNanos();
        g.load();
        Log.i("GlobeDraw", String.format(java.util.Locale.ROOT, "load %.1f ms", (SystemClock.elapsedRealtimeNanos() - t0) / 1e6));
        Map<String, Group> lit = new HashMap<>();
        @SuppressWarnings("unchecked")
        List<GlobeView.Country> all = (List<GlobeView.Country>) Reach.field(g, "countries");
        for (GlobeView.Country c : all) {
            if (!EMPTY.contains(c.code)) lit.put(c.code, new Group(Group.COUNTRY, c.code, c.name, 1));
        }
        g.setGroups(lit);
        if (s.ranks) {
            List<Map.Entry<String, Long>> ranking = new ArrayList<>();
            for (int i = 0; i < EXPLORED.size(); i++) ranking.add(new java.util.AbstractMap.SimpleEntry<>(EXPLORED.get(i), 3_600_000L * (20 - i)));
            g.setRanking(ranking);
        }
        g.measure(View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(H, View.MeasureSpec.EXACTLY));
        g.layout(0, 0, W, H);
        g.selectCode(s.code, false);
        if (s.zoom > 0) {
            Reach.set(g, "viewLon", s.lon);
            Reach.set(g, "viewLat", s.lat);
            Reach.set(g, "zoom", s.zoom);
        }
        return g;
    }

    private static Bitmap drawn(GlobeView g) {
        Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        g.draw(new Canvas(b));
        return b;
    }

    /** Where a country's label point is drawn, from the view's own projection. */
    private static float[] at(GlobeView g, String code) {
        @SuppressWarnings("unchecked")
        Map<String, GlobeView.Country> byCode = (Map<String, GlobeView.Country>) Reach.field(g, "byCode");
        double l0 = Math.toRadians((double) Reach.field(g, "viewLon")), p0 = Math.toRadians((double) Reach.field(g, "viewLat"));
        float R = (float) (Math.min(W, H) * 0.44 * (double) Reach.field(g, "zoom"));
        float cx = W / 2f + (float) Reach.field(g, "shiftX"), cy = H / 2f + (float) Reach.field(g, "shiftY");
        GlobeView.Country c = byCode.get(code);
        return ((float[]) Reach.call(g, "onScreen", c, cx, cy, R, (float) Math.cos(l0), (float) Math.sin(l0),
                (float) Math.cos(p0), (float) Math.sin(p0))).clone();
    }

    private static String hex(int c) {
        return String.format("#%08X", c);
    }

    /**
     * Each frame fills and outlines the countries with a few dozen path draws at most, not two per outline (over 800
     * zoomed out, each rasterized on its own; zoomed in, every neighbour's covered the screen: too slow on a TV).
     */
    @Test
    public void aFrameTakesAFewDozenPathDrawsAtMost() throws Exception {
        for (Scene s : SCENES) {
            int paths = Reach.onMain(() -> {
                GlobeView g = globe(s);
                int[] n = {0};
                Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
                g.draw(new Canvas(b) {
                    @Override
                    public void drawPath(Path path, Paint paint) {
                        n[0]++;
                        super.drawPath(path, paint);
                    }
                });
                return n[0];
            });
            // The graticule; each layer's countries, a colour at a time, and their outlines; the chosen one and its outline.
            Log.i("GlobeDraw", s.name + ": " + paths + " path draws");
            assertTrue(s.name + ": " + paths + " path draws", paths <= 40);
        }
        // Zoomed in on Luxembourg the ocean covers the whole screen: the stars and glow it would hide aren't drawn.
        int circles = Reach.onMain(() -> {
            GlobeView g = globe(SCENES[1]);
            int[] n = {0};
            Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            g.draw(new Canvas(b) {
                @Override
                public void drawCircle(float cx, float cy, float radius, Paint paint) {
                    n[0]++;
                    super.drawCircle(cx, cy, radius, paint);
                }
            });
            return n[0];
        });
        // The ocean, and the ring that marks a country as small as Luxembourg.
        assertTrue(circles + " circles", circles <= 2);
    }

    /**
     * The chosen country, lit ones, dark ones (no channels) and explored ones (opened from Stats) are each filled in their
     * own colour; enclaves (Lesotho in South Africa, the Vatican in Italy) are drawn over the country around them.
     */
    @Test
    public void everyCountryKeepsItsColour() throws Exception {
        Reach.onMain(() -> {
            // Zoomed in on South Africa, chosen: Lesotho (dark) lies inside it.
            GlobeView g = globe(SCENES[6]);
            Bitmap b = drawn(g);
            float[] ls = at(g, "LS");
            assertEquals("Lesotho, dark, inside South Africa (chosen)", hex(0xFF22303F), hex(b.getPixel(Math.round(ls[0]), Math.round(ls[1]))));
            float[] za = at(g, "ZA");
            assertEquals("South Africa, chosen", hex(Palette.ACCENT), hex(b.getPixel(Math.round(za[0]), Math.round(za[1]))));
            // The same with Botswana chosen: South Africa is lit, and Lesotho still shows inside it.
            g = globe(SCENES[7]);
            b = drawn(g);
            ls = at(g, "LS");
            assertEquals("Lesotho, dark, inside South Africa (lit)", hex(0xFF22303F), hex(b.getPixel(Math.round(ls[0]), Math.round(ls[1]))));
            za = at(g, "ZA");
            assertEquals("South Africa, lit", hex(0xFF4F7CA8), hex(b.getPixel(Math.round(za[0]), Math.round(za[1]))));

            g = globe(SCENES[0]);
            b = drawn(g);
            // Zoomed out, the sky shows round the globe.
            assertEquals("the sky", hex(0xFF05080F), hex(b.getPixel(2, 2)));
            float[] us = at(g, "US");
            assertEquals("the United States, chosen", hex(Palette.ACCENT), hex(b.getPixel(Math.round(us[0]), Math.round(us[1]))));
            float[] br = at(g, "BR");
            assertEquals("Brazil, lit", hex(0xFF4F7CA8), hex(b.getPixel(Math.round(br[0]), Math.round(br[1]))));
            float[] gl = at(g, "GL");
            assertEquals("Greenland, dark", hex(0xFF22303F), hex(b.getPixel(Math.round(gl[0]), Math.round(gl[1]))));

            g = globe(SCENES[5]);
            b = drawn(g);
            // Germany's middle carries its rank pin: just below it, outside the pin, it's in the explored colour.
            float[] de = at(g, "DE");
            float pin = 13 * g.getResources().getDisplayMetrics().density;
            assertEquals("Germany, explored", hex(Palette.RADIO), hex(b.getPixel(Math.round(de[0]), Math.round(de[1] + pin + 12))));
            float[] fr = at(g, "FR");
            assertEquals("France, chosen and explored", hex(Palette.ACCENT), hex(b.getPixel(Math.round(fr[0] + pin + 10), Math.round(fr[1]))));
            return null;
        });
    }

    /**
     * The screen draws with the GPU renderer, the checks above with a software canvas: both draw every scene alike (but
     * for anti-aliasing along a few edges), so nothing is left out or drawn otherwise on screen. With globeBench=<tag>
     * it also saves both and times frames (see the class comment).
     */
    @Test
    public void theScreenDrawsEverySceneAsTheChecksSeeIt() throws Exception {
        Assume.assumeTrue("the GPU renderer can be driven off screen from Android 10", Build.VERSION.SDK_INT >= 29);
        String tag = InstrumentationRegistry.getArguments().getString("globeBench");
        File dir = InstrumentationRegistry.getInstrumentation().getTargetContext().getExternalMediaDirs()[0];
        if (tag != null) dir.mkdirs();
        StringBuilder report = new StringBuilder("globe draw " + tag + " (median ms/frame: record on the UI thread, whole GPU frame, software)\n");
        String only = InstrumentationRegistry.getArguments().getString("globeScene");
        for (Scene s : SCENES) {
            if (only != null && !only.equals(s.name)) continue;
            GlobeView g = Reach.onMain(() -> globe(s));
            // The looks: software and GPU, at exactly the scene.
            Bitmap soft = Reach.onMain(() -> drawn(g));
            Bitmap gpu = gpuFrames(g, 1, null);
            int[] a = new int[W * H], b = new int[W * H];
            soft.getPixels(a, 0, W, 0, 0, W, H);
            gpu.getPixels(b, 0, W, 0, 0, W, H);
            int differ = 0;
            for (int i = 0; i < a.length; i++) {
                int d = 0;
                for (int shift = 0; shift <= 16; shift += 8) d = Math.max(d, Math.abs((a[i] >> shift & 0xFF) - (b[i] >> shift & 0xFF)));
                if (d > 64) differ++;
            }
            Log.i("GlobeDraw", s.name + ": " + differ + " pixels differ on the GPU");
            assertTrue(s.name + ": " + differ + " pixels differ on the GPU", differ <= 100);
            if (tag == null) continue;
            save(soft, new File(dir, tag + "-soft-" + s.name + ".png"));
            save(gpu, new File(dir, tag + "-gpu-" + s.name + ".png"));
            // The speed: turning a little every frame, as in a hop, so nothing drawn can be cached.
            double lon0 = (double) Reach.field(g, "viewLon");
            long[] record = new long[40], frame = new long[40], software = new long[40];
            gpuFrames(g, 10, null); // warm up
            Canvas c = new Canvas(soft);
            for (int i = 0; i < software.length; i++) {
                Reach.set(g, "viewLon", lon0 + 0.02 * i);
                software[i] = Reach.onMain(() -> {
                    long t0 = SystemClock.elapsedRealtimeNanos();
                    g.draw(c);
                    return SystemClock.elapsedRealtimeNanos() - t0;
                });
            }
            Reach.set(g, "viewLon", lon0);
            gpuFrames(g, frame.length, new long[][]{record, frame});
            report.append(String.format(java.util.Locale.ROOT, "%-24s record %6.2f  gpu frame %6.2f  software %6.2f%n",
                    s.name, median(record), median(frame), median(software)));
        }
        if (tag == null) return;
        Log.i("GlobeDraw", report.toString());
        try (FileOutputStream out = new FileOutputStream(new File(dir, tag + "-timings.txt"))) {
            out.write(report.toString().getBytes("UTF-8"));
        }
    }

    private static double median(long[] ns) {
        long[] s = ns.clone();
        Arrays.sort(s);
        return s[s.length / 2] / 1e6;
    }

    private static void save(Bitmap b, File f) throws Exception {
        try (FileOutputStream out = new FileOutputStream(f)) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    /**
     * Draws n frames with the GPU renderer, as the screen does, into an off-screen surface, turning a little each
     * frame. Times each frame's recording (the view's onDraw) and the whole frame into times[0] and times[1] when
     * given; returns the last frame.
     */
    private static Bitmap gpuFrames(GlobeView g, int n, long[][] times) throws Exception {
        double lon0 = (double) Reach.field(g, "viewLon");
        ImageReader reader = ImageReader.newInstance(W, H, PixelFormat.RGBA_8888, 3,
                HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE | HardwareBuffer.USAGE_GPU_COLOR_OUTPUT);
        HardwareRenderer renderer = new HardwareRenderer();
        RenderNode node = new RenderNode("globe");
        node.setPosition(0, 0, W, H);
        renderer.setSurface(reader.getSurface());
        renderer.setContentRoot(node);
        renderer.setOpaque(true);
        renderer.start();
        Bitmap last = null;
        try {
            for (int i = 0; i < n; i++) {
                if (times != null) Reach.set(g, "viewLon", lon0 + 0.02 * i);
                long t0 = SystemClock.elapsedRealtimeNanos();
                long rec = Reach.onMain(() -> {
                    long r0 = SystemClock.elapsedRealtimeNanos();
                    RecordingCanvas rc = node.beginRecording(W, H);
                    g.draw(rc);
                    node.endRecording();
                    return SystemClock.elapsedRealtimeNanos() - r0;
                });
                renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw();
                Image img = null;
                for (int tries = 0; img == null && tries < 200; tries++) {
                    img = reader.acquireLatestImage();
                    if (img == null) SystemClock.sleep(1);
                }
                if (times != null) {
                    times[0][i] = rec;
                    times[1][i] = SystemClock.elapsedRealtimeNanos() - t0;
                }
                if (img == null) throw new AssertionError("no frame");
                if (i == n - 1 && times == null) {
                    Bitmap hw = Bitmap.wrapHardwareBuffer(img.getHardwareBuffer(), ColorSpace.get(ColorSpace.Named.SRGB));
                    last = hw.copy(Bitmap.Config.ARGB_8888, false);
                    hw.recycle();
                }
                img.close();
            }
        } finally {
            if (times != null) Reach.set(g, "viewLon", lon0);
            renderer.destroy();
            reader.close();
        }
        return last;
    }
}
