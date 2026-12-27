package app.worldtv;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * The logos downloaded, kept on disk for a month, and which ones and which servers failed lately
 * ({@link FailedImages}), so lists show their logos without asking the network each time.
 */
final class LogoFiles {
    static final long MAX_DISK_BYTES = 30L * 1024 * 1024, KEEP_MS = 30 * Util.DAY_MS;
    /** A logo that couldn't be downloaded again is shown from its older copy, and asked for again after this. */
    static final long OLD_COPY_MS = Util.DAY_MS;
    static final int MAX_STORED_BYTES = 512 * 1024, MAX_DOWNLOAD_BYTES = 3 * 1024 * 1024;
    /** Logos are given up on sooner than lists: a server that doesn't answer mustn't hold up the others' logos. */
    static final int TIMEOUT_MS = 5000;
    /** And on one that goes on sending: a live stream's address given as a logo would take minutes to pass the size limit. */
    static final int TOTAL_MS = 15_000;
    /** Bytes written to disk since the last trim: the folder is trimmed again once they pass TRIM_EVERY_BYTES. */
    static final long TRIM_EVERY_BYTES = 10L * 1024 * 1024;

    interface Download {
        byte[] get(String url) throws IOException;
    }

    final FailedImages failed = new FailedImages();
    private final File folder;
    private final Download download;
    private final java.util.concurrent.atomic.AtomicLong storedSinceTrim = new java.util.concurrent.atomic.AtomicLong();
    /** What time it is, for how old the files are; tests set their own. */
    java.util.function.LongSupplier clock = System::currentTimeMillis;

    LogoFiles(File folder) {
        this(folder, TOTAL_MS);
    }

    /** @param totalMs how long a whole download may take; tests set a shorter one */
    LogoFiles(File folder, int totalMs) {
        this(folder, url -> Http.getBytes(url, MAX_DOWNLOAD_BYTES, TIMEOUT_MS, totalMs));
    }

    LogoFiles(File folder, Download download) {
        this.folder = folder;
        this.download = download;
    }

    /**
     * The picture's file: from disk when it was downloaded in the last month, otherwise downloaded (and kept when
     * {@code store}). One that can't be downloaded again is shown from the older copy on disk, if there is one.
     *
     * @param maxPx the size it is shown at: a download too large to keep is kept at that size instead (see
     *              {@link #needsSmallCopy})
     */
    byte[] bytes(String url, int maxPx, boolean store) throws IOException {
        long now = clock.getAsLong();
        File whole = file(url), small = small(url, maxPx);
        if (store) {
            byte[] kept = due(whole, now) ? null : read(whole);
            if (kept == null && !due(small, now)) kept = read(small);
            if (kept != null) return kept;
        }
        IOException failure;
        if (failed.paused(url, now)) {
            failure = new java.net.SocketTimeoutException("Not answering lately");
        } else {
            try {
                byte[] data = download.get(url);
                failed.reached(url, now);
                if (store && data.length > 0 && data.length <= MAX_STORED_BYTES) keep(whole, out -> out.write(data));
                return data;
            } catch (IOException e) {
                if (Http.isUnreachable(e)) failed.unreachable(url, now);
                failure = e;
            }
        }
        if (store) {
            for (File older : new File[]{whole, small}) {
                byte[] data = read(older);
                if (data == null) continue;
                // Read from disk until it is due again, rather than asked for at every look.
                //noinspection ResultOfMethodCallIgnored
                older.setLastModified(now - KEEP_MS + OLD_COPY_MS);
                return data;
            }
        }
        throw failure;
    }

    /**
     * Whether a picture of this many bytes, just shown at maxPx, should be kept at that size: it is too large to keep
     * as it came, and no copy at that size is kept yet (or that one is due).
     */
    boolean needsSmallCopy(String url, int maxPx, int bytes) {
        return bytes > MAX_STORED_BYTES && due(small(url, maxPx), clock.getAsLong());
    }

    /** Keeps a picture too large to keep as it came, at the size it is shown at, written by {@code sink}. */
    void keepSmall(String url, int maxPx, Util.Sink sink) {
        keep(small(url, maxPx), sink);
    }

    /** A picture that turned out to be none (an error page, for one): not kept for a month either. */
    void forget(String url, int maxPx) {
        //noinspection ResultOfMethodCallIgnored
        file(url).delete();
        //noinspection ResultOfMethodCallIgnored
        small(url, maxPx).delete();
    }

    private void keep(File f, Util.Sink sink) {
        try {
            Util.writeAtomically(f, sink);
            stored(f.length());
        } catch (IOException ignored) {
            // shown all the same
        }
    }

    /** Notes bytes written; trims the folder again once enough are, so a TV left on for days stays within bounds. */
    void stored(long bytes) {
        if (storedSinceTrim.addAndGet(bytes) < TRIM_EVERY_BYTES) return;
        storedSinceTrim.set(0);
        trim();
    }

    /** At start and as downloads add up: deletes the oldest downloads when they take too much space, and unfinished ones. */
    void trim() {
        Util.trim(folder, null, Integer.MAX_VALUE, MAX_DISK_BYTES, MAX_DISK_BYTES * 2 / 3, clock.getAsLong());
    }

    private File file(String url) {
        return new File(folder, Util.sha256Hex(url));
    }

    private File small(String url, int maxPx) {
        return new File(folder, Util.sha256Hex(ImageLoader.key(url, maxPx)));
    }

    /** Whether a file is missing, or older than KEEP_MS (or dated in the future, by a clock that was ahead): downloaded again. */
    private static boolean due(File f, long now) {
        return f.length() <= 0 || !Util.fresh(f.lastModified(), now, KEEP_MS);
    }

    /** The file's bytes; null when there is none or it can't be read. */
    private static byte[] read(File f) {
        if (f.length() <= 0) return null;
        try (InputStream in = new FileInputStream(f)) {
            return Util.readAll(in, MAX_DOWNLOAD_BYTES);
        } catch (IOException e) {
            return null; // downloaded again
        }
    }
}
