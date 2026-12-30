package app.worldtv;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Minimal logo loader: background download, downsampling, memory cache, and the downloads kept on disk. */
final class ImageLoader {
    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }

        @Override
        protected void entryRemoved(boolean evicted, String key, Bitmap old, Bitmap now) {
            if (now == null) tiles.remove(key); // worked out again if the picture is loaded again
        }
    };
    /**
     * A song's album art: only the few shown last, kept apart so the art of song after song never pushes the
     * lists' logos out, and never written to disk (a new picture every few minutes).
     */
    private final LruCache<String, Bitmap> art = new LruCache<>(ART_KEPT);
    static final int ART_KEPT = 4;
    /** What each view would fall back to: a picture is kept while the next one loads when that's the same. */
    private final java.util.Map<ImageView, String> fallbacks = new java.util.WeakHashMap<>();
    /** The size logos are loaded at for the tiles in lists: only these are trimmed and looked at for the tile they need. */
    static final int TILE_PX = 160;
    /** The longest side and the most pixels a picture may have to be decoded at all: a larger one is taken as none. */
    static final int MAX_SIDE = 8192, MAX_PIXELS = 25_000_000;
    private final LogoFiles files;
    private final FailedImages failed;
    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    private final PendingImages<ImageView> pending = new PendingImages<>();
    private final Handler main = new Handler(Looper.getMainLooper());

    /**
     * Told each time a picture (or none) is shown, with the tile it needs behind it ({@link LogoShade#tile}): the
     * dark one for a white or cyan logo on a see-through background, the deep one for a logo in pale and middling
     * colours alike, a tile in its own colour for one that brings a ground with it ({@link LogoShade#ground}, a colour and so
     * below 0), worked out once per picture as it is loaded; the dark one for the light icon or the initials in place of a
     * missing logo; otherwise the light one.
     */
    volatile java.util.function.BiConsumer<ImageView, Integer> onShown;
    /** The tile each loaded logo needs, where it isn't the light one. */
    private final java.util.Map<String, Integer> tiles = new java.util.concurrent.ConcurrentHashMap<>();

    ImageLoader(File folder) {
        files = new LogoFiles(folder);
        failed = files.failed;
        pool.execute(files::trim);
    }

    /**
     * The inSampleSize a picture of {@code w} × {@code h} is decoded at for {@code maxPx}: the largest power of two
     * that still leaves its longer side at least maxPx. 0 when it can't be shown at all: no picture, or one too
     * large to decode on a TV.
     */
    static int sampleSize(int w, int h, int maxPx) {
        if (w <= 0 || h <= 0 || Math.max(w, h) > MAX_SIDE || (long) w * h > MAX_PIXELS) return 0;
        int sample = 1;
        while (w / (sample * 2) >= maxPx || h / (sample * 2) >= maxPx) sample *= 2;
        return sample;
    }

    /**
     * The size a decoded picture is kept at: its longer side at most {@code maxPx}, in the same shape. Decoding only
     * halves, which can leave it up to twice that; kept at that size, it would take up to four times the memory.
     */
    static int[] fittedSize(int w, int h, int maxPx) {
        int longer = Math.max(w, h);
        if (longer <= maxPx) return new int[]{w, h};
        return new int[]{fitted(w, longer, maxPx), fitted(h, longer, maxPx)};
    }

    private static int fitted(int side, int longer, int maxPx) {
        return (int) Math.max(1, ((long) side * maxPx + longer / 2) / longer);
    }

    /** What a picture is known by, in the cache and as the tag of the view showing it. */
    static String key(String url, int maxPx) {
        return url + "@" + maxPx;
    }

    void load(final String url, final ImageView iv, final int maxPx) {
        load(url, iv, maxPx, null);
    }

    /** @param none what shows when there's no picture or it can't be loaded (an emoji, drawn as its icon: {@link GlyphDrawable}), or null */
    void load(final String url, final ImageView iv, final int maxPx, final String none) {
        load(url, iv, maxPx, none, null);
    }

    /**
     * Loads {@code url} into {@code iv}; if {@code url} is absent or fails to load and {@code fallbackUrl} is
     * provided, falls back to loading {@code fallbackUrl} before showing {@code none}.
     */
    void load(final String url, final ImageView iv, final int maxPx, final String none, final String fallbackUrl) {
        load(url, iv, maxPx, none, fallbackUrl, true);
    }

    /** A song's album art, falling back to {@code fallbackUrl} (the station's logo): kept in memory only, and few. */
    void loadArt(final String url, final ImageView iv, final int maxPx, final String none, final String fallbackUrl) {
        load(url, iv, maxPx, none, fallbackUrl, false);
    }

    private void load(final String url, final ImageView iv, final int maxPx, final String none, final String fallbackUrl, final boolean store) {
        final String alt = fallbackUrl != null && !fallbackUrl.isEmpty() && !fallbackUrl.equals(url) ? fallbackUrl : null;
        // The picture the view showed for the same station (its logo or a song's art) stays until the next one lands;
        // anything else is cleared at once.
        String wasAlt = fallbacks.get(iv);
        boolean sameStation = wasAlt != null && (wasAlt.equals(alt) || wasAlt.equals(url)); // next song, or back to the logo
        if (alt != null) fallbacks.put(iv, alt);
        else if (wasAlt != null) fallbacks.remove(iv);
        boolean missing = url == null || url.isEmpty() || failed.skip(url, System.currentTimeMillis());
        if (missing && alt != null) {
            load(alt, iv, maxPx, none, null);
            return;
        }
        final String key = key(url, maxPx);
        Object previous = iv.getTag();
        boolean sameKey = key.equals(previous);
        final LruCache<String, Bitmap> memory = store ? cache : art;
        Bitmap hit = missing ? null : memory.get(key);
        // Unchanged row while its logo is still downloading: keep the existing subscription without detaching.
        if (!missing && hit == null && sameKey && pending.keep(key, iv, none, alt)) return;
        if (!sameKey) {
            if (previous instanceof String) pending.detach((String) previous, iv);
            iv.setTag(key);
        }
        if (missing) {
            showNone(iv, none);
            return;
        }
        if (hit != null) {
            // A row bound again (or a failed artwork falling back to an already-shown cached logo) avoids re-setting the bitmap.
            if (!showing(iv, hit)) iv.setImageBitmap(hit);
            shown(iv, tiles.getOrDefault(key, LogoShade.LIGHT_TILE));
            return;
        }
        // From this station's logo to a song's art, or from one song's art to the next: the picture stays until the
        // new one lands. Another station's picture is cleared at once.
        boolean keepStationLogo = sameStation || (alt != null && key(alt, maxPx).equals(previous));
        if (!keepStationLogo) {
            if (iv.getDrawable() != null) iv.setImageDrawable(null);
            shown(iv, LogoShade.LIGHT_TILE); // a reused row: the light tile while the next picture loads
        }
        if (pool.isShutdown()) return; // the screen is closing
        if (!pending.attach(key, iv, none, alt)) return;
        try {
            pool.execute(() -> {
                if (!pending.start(key)) return;
                Bitmap bmp = null;
                // Only a picture that can't be shown at all is given up on: the network may be back in a minute.
                boolean forGood = false;
                try {
                    byte[] data = files.bytes(url, maxPx, store);
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(data, 0, data.length, o);
                    int sample = sampleSize(o.outWidth, o.outHeight, maxPx);
                    if (sample > 0) {
                        o = new BitmapFactory.Options();
                        o.inSampleSize = sample;
                        bmp = BitmapFactory.decodeByteArray(data, 0, data.length, o);
                    }
                    boolean keepSmall = bmp != null && store && files.needsSmallCopy(url, maxPx, data.length);
                    if (bmp != null && maxPx <= TILE_PX) {
                        // Kept with its margins: cut to its drawing, a logo that touches an edge had no ground of its own when it was read again (review of 2026-12-30).
                        if (keepSmall) keepSmall(url, maxPx, bmp);
                        int w = bmp.getWidth(), h = bmp.getHeight(); // each under 2 * TILE_PX, so 400 KB at most, for a moment
                        int[] px = new int[w * h];
                        bmp.getPixels(px, 0, w, 0, 0, w, h);
                        int ground = LogoShade.ground(px, w, h);
                        int[] box = ground != 0 ? LogoShade.drawing(px, w, h, ground) : LogoShade.drawing(px, w, h);
                        int tile = LogoShade.LIGHT_TILE;
                        if (ground == 0) {
                            if (bmp.hasAlpha()) tile = LogoShade.tile(px, w, box);
                        } else if (LogoShade.white(ground)) {
                            LogoShade.onLight(px, ground);
                            Bitmap light = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888); // first: without the memory for it the one there is stays
                            bmp.recycle();
                            bmp = light;
                        } else {
                            tile = ground;
                        }
                        if (tile != LogoShade.LIGHT_TILE) tiles.put(key, tile);
                        bmp = trimmed(bmp, box);
                    }
                    if (bmp == null) { // not a picture (an error page, for one): not kept for a month either
                        forGood = true;
                        files.forget(url, maxPx);
                    } else {
                        bmp = fitted(bmp, maxPx);
                        if (keepSmall && maxPx > TILE_PX) keepSmall(url, maxPx, bmp);
                    }
                } catch (IOException e) {
                    forGood = Http.isGone(e);
                } catch (Exception | OutOfMemoryError ignored) {
                }
                final Bitmap result = bmp;
                if (result == null) {
                    failed.add(url, forGood, System.currentTimeMillis());
                } else {
                    memory.put(key, result);
                }
                main.post(() -> {
                    java.util.Map<ImageView, PendingImages.Options> targets = pending.finishWithOptions(key);
                    if (targets == null || pool.isShutdown()) return;
                    for (java.util.Map.Entry<ImageView, PendingImages.Options> entry : targets.entrySet()) {
                        ImageView target = entry.getKey();
                        if (!key.equals(target.getTag())) continue;
                        PendingImages.Options opt = entry.getValue();
                        if (result == null) {
                            if (opt.fallbackUrl != null) load(opt.fallbackUrl, target, maxPx, opt.none, null);
                            else showNone(target, opt.none);
                        } else {
                            if (!showing(target, result)) target.setImageBitmap(result);
                            shown(target, tiles.getOrDefault(key, LogoShade.LIGHT_TILE));
                        }
                    }
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            pending.finish(key);
        }
    }

    /** Without loss, see-through parts and all. */
    private void keepSmall(String url, int maxPx, Bitmap small) {
        files.keepSmall(url, maxPx, out -> {
            if (!small.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new IOException("Not kept");
        });
    }

    /** The picture at {@link #fittedSize}: the picture itself when it is no larger. */
    private static Bitmap fitted(Bitmap bmp, int maxPx) {
        int[] size = fittedSize(bmp.getWidth(), bmp.getHeight(), maxPx);
        if (size[0] == bmp.getWidth() && size[1] == bmp.getHeight()) return bmp;
        Bitmap small = Bitmap.createScaledBitmap(bmp, size[0], size[1], true);
        if (small != bmp) bmp.recycle();
        return small;
    }

    /** The picture without its see-through margins, so the logo fills its tile: the picture itself when it has none. */
    private static Bitmap trimmed(Bitmap bmp, int[] box) {
        if (box[2] == bmp.getWidth() && box[3] == bmp.getHeight()) return bmp;
        Bitmap cut = Bitmap.createBitmap(bmp, box[0], box[1], box[2], box[3]);
        bmp.recycle();
        return cut;
    }

    private static boolean showing(ImageView iv, Bitmap bmp) {
        Drawable d = iv.getDrawable();
        return d instanceof BitmapDrawable && ((BitmapDrawable) d).getBitmap() == bmp;
    }

    private void shown(ImageView iv, int tile) {
        java.util.function.BiConsumer<ImageView, Integer> tell = onShown;
        if (tell != null) tell.accept(iv, tile);
    }

    /** The icon for no picture, made only when one is missing; the same one already showing is kept. */
    private void showNone(ImageView iv, String none) {
        if (none == null) {
            if (iv.getDrawable() != null) iv.setImageDrawable(null);
        } else if (!(iv.getDrawable() instanceof GlyphDrawable) || !((GlyphDrawable) iv.getDrawable()).glyph.equals(none)) {
            iv.setImageDrawable(new GlyphDrawable(none));
        }
        shown(iv, none != null ? LogoShade.DARK_TILE : LogoShade.LIGHT_TILE); // after the icon is in: whoever is told looks at what the view shows now
    }

    void clearCache() {
        cache.evictAll();
        art.evictAll();
        tiles.clear(); // which logos failed is kept: they aren't downloaded again because the memory was needed
    }

    void shutdown() {
        pool.shutdownNow();
    }
}
