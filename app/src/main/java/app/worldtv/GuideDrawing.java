package app.worldtv;

/**
 * What the Guide's time line ({@link GuideTimeline}) works out once and keeps between frames, rather than again
 * each time it is drawn. Plain Java, so it can be tested.
 */
final class GuideDrawing {
    /** In dp, of a channel's card and the programs' blocks. */
    static final int CARD_RADIUS = 8;

    /** Works out one item's words for this much room (shortened to fit). */
    interface Fit {
        String fit(int item, float room);
    }

    /** The items the words are for (compared by identity), each one's words and the room they were fitted to. */
    private Object items;
    private String[] words;
    private float[] rooms;

    /**
     * The item's words fitted to this room: worked out again only when the room or the items change. Holds one
     * entry per item of the latest items, never more.
     */
    String fitted(Object items, int count, int item, float room, Fit fit) {
        if (items != this.items || words == null || words.length != count) {
            this.items = items;
            words = new String[count];
            rooms = new float[count];
        }
        if (words[item] == null || rooms[item] != room) {
            words[item] = fit.fit(item, room);
            rooms[item] = room;
        }
        return words[item];
    }

    /** The time the labels are for, and the labels (labels()). */
    private long labelsFrom;
    private String[] labels;

    /**
     * Labels for {@code count} times {@code step} apart from {@code from} (the clock times along the header): made
     * again only when {@code from} or the count changes, not for every frame.
     */
    String[] labels(long from, int count, long step, java.util.function.LongFunction<String> label) {
        if (labels == null || labels.length != count || labelsFrom != from) {
            String[] made = new String[count];
            for (int i = 0; i < count; i++) made[i] = label.apply(from + i * step);
            labels = made;
            labelsFrom = from;
        }
        return labels;
    }

    /** Lets go of the items and their words, and of the labels (they have changed). */
    void forget() {
        labels = null;
        items = null;
        words = null;
        rooms = null;
    }

    /**
     * Whether the time line looks different with the time now moved from {@code drawn} (the one last drawn) to
     * {@code now}: when the now line, which stands at whole minutes, moves by a whole pixel or more, comes into view or leaves it, or the time
     * passes a program's start or end (another program is on).
     *
     * @param width the time line's width in pixels, {@code span} milliseconds wide from {@code from}
     */
    static boolean nowMoved(Guide.Program[] programs, long from, long span, int width, long drawn, long now) {
        if (drawn == now) return false;
        boolean in = inView(from, span, drawn);
        if (in != inView(from, span, now)) return true;
        // On the time line, worked out in whole numbers: a float's rounding could make a whole pixel a little less.
        if (in ? Math.abs(minute(now) - minute(drawn)) * width >= span : x(from, span, width, drawn) != x(from, span, width, now)) return true;
        return passesProgram(programs, drawn, now);
    }

    /**
     * Whether the highlighted time moving from {@code drawn} to {@code cursor} moves the highlight: only in the
     * selected row, the only one with the highlight (a row is drawn again when it becomes selected), and only when
     * it passes a program's start or end, as the highlight goes round the program on then (or the gap between two).
     */
    static boolean cursorMoved(Guide.Program[] programs, boolean selected, long drawn, long cursor) {
        return selected && drawn != cursor && passesProgram(programs, drawn, cursor);
    }

    /**
     * Whether so little is left of a title in a narrow block that it tells nothing: "P…" (owner, 2026-12-30). A Chinese, Japanese
     * or Korean character says as much as two letters.
     */
    static boolean stub(String title, String fitted) {
        if (fitted.equals(title)) return false;
        int says = 0;
        for (int i = 0, c; i < fitted.length(); i += Character.charCount(c)) { // some of them take two chars
            c = fitted.codePointAt(i);
            if (Character.isLetterOrDigit(c)) says += c >= 0x2E80 ? 2 : 1;
        }
        return says < 4;
    }

    /** Whether any program is on the time line {@code span} milliseconds wide from {@code from}. */
    static boolean anyInView(Guide.Program[] programs, long from, long span) {
        if (Guide.now(programs, from) != null) return true;
        Guide.Program next = Guide.next(programs, from);
        return next != null && next.start < from + span;
    }

    /** Where the line for a time stands: at the start of its minute. */
    static long minute(long t) {
        return t - t % 60_000;
    }

    /** Where the line for the time now begins, on a whole pixel: never before the start of the rows, which would cut half of it off. */
    static int nowLeft(long from, long span, int width, long now, float dp) {
        return Math.max(0, Math.round(x(from, span, width, minute(now)) - dp));
    }

    /** Whether that line runs through words, or right beside them. */
    static boolean nowCrosses(int left, float wordsLeft, float wordsRight, float dp) {
        return left + nowWide(dp) + 2 * dp >= wordsLeft && left - 2 * dp <= wordsRight;
    }

    static int nowWide(float dp) {
        return Math.round(2 * dp);
    }

    private static boolean inView(long from, long span, long t) {
        return t >= from && t < from + span;
    }

    /** Where a time is on the time line: at the edge when it is off it. */
    static float x(long from, long span, int width, long t) {
        return Math.max(0, Math.min(width, (t - from) / (float) span * width));
    }

    /** Whether a program starts or ends after the earlier time and no later than the later one. */
    private static boolean passesProgram(Guide.Program[] programs, long a, long b) {
        if (programs == null) return false;
        long lo = Math.min(a, b), hi = Math.max(a, b);
        for (Guide.Program p : programs) { // by start time, so each later one ends later than it starts
            if (p.start > hi) break;
            if (p.start > lo && p.start <= hi || p.stop > lo && p.stop <= hi) return true;
        }
        return false;
    }
}
