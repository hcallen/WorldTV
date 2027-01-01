package app.worldtv;

/**
 * How a text of several lines that is too long for its window moves through it (owner, 2026-12-23, for the program
 * under the preview, which would push the keys off the screen): it waits at its start, moves up at reading pace until
 * its last line shows, waits there and starts over. After PASSES times it rests at its start. Only times and
 * distances are worked out here; LineMover does the moving (ArrowText.scrollLines, the update pop-up's release notes).
 */
final class LineScroll {
    /** As often as a long title scrolls by. */
    static final int PASSES = ArrowText.MARQUEE_REPEATS;
    /**
     * The wait at the start, the time to move up one line, and the wait at the end: long enough there to read the
     * last lines before it starts over (owner, 2026-12-28; 2.5 s until then, which was too short).
     */
    static final long START_MS = 3000, LINE_MS = 2500, END_MS = 6000;

    private LineScroll() {
    }

    private static long travelMs(int overPx, int linePx) {
        return overPx * LINE_MS / Math.max(1, linePx);
    }

    /** One time through: for a text overPx taller than its window, with lines linePx high. */
    static long passMs(int overPx, int linePx) {
        return START_MS + travelMs(overPx, linePx) + END_MS;
    }

    /** How far up the text is after elapsedMs (below 0: before it sets off, at its start), 0 to overPx; -1 when it fits, or has gone by PASSES times and rests. */
    static int offset(long elapsedMs, int overPx, int linePx) {
        if (overPx <= 0) return -1;
        long pass = passMs(overPx, linePx);
        if (elapsedMs >= PASSES * pass) return -1;
        long moving = elapsedMs % pass - START_MS;
        // At the end by the same clock as untilNextMs: rounded, it could stand a pixel short there through the whole wait.
        if (moving >= travelMs(overPx, linePx)) return overPx;
        return moving <= 0 ? 0 : (int) (moving * Math.max(1, linePx) / LINE_MS);
    }

    /** How long from elapsedMs until the offset next changes: nothing needs drawing before then. */
    static long untilNextMs(long elapsedMs, int overPx, int linePx) {
        long pass = passMs(overPx, linePx), in = elapsedMs % pass;
        if (in < START_MS) return START_MS - in;
        if (in >= START_MS + travelMs(overPx, linePx)) return pass - in;
        return Math.max(16, LINE_MS / Math.max(1, linePx)); // the next pixel, and never faster than the screen draws
    }
}
