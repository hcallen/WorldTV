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
     * passes a program's start or end (another program is on), or the program on now, whose block says how long is left, has a minute less.
     *
     * @param width the time line's width in pixels, {@code span} milliseconds wide from {@code from}
     */
    static boolean nowMoved(Guide.Program[] programs, long from, long span, int width, long drawn, long now) {
        if (drawn == now) return false;
        boolean in = inView(from, span, drawn);
        if (in != inView(from, span, now)) return true;
        // Later hours in view: the program on now can reach into them, and its block says how long is left.
        if (!in && now < from && minute(drawn) != minute(now)) {
            Guide.Program on = Guide.now(programs, now);
            if (on != null && on.stop > from) return true;
        }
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

    /** A program's hours: "7:22–7:51 AM", with AM or PM once where both have the same (before the time in some languages); {@code halves}: how those are written. */
    static String hours(String start, String stop, String[] halves) {
        for (String half : halves) {
            if (half.isEmpty()) continue;
            if (start.endsWith(half) && stop.endsWith(half)) return bare(start.substring(0, start.length() - half.length())) + "–" + stop;
            if (start.startsWith(half) && stop.startsWith(half)) return start + "–" + bare(stop.substring(half.length()));
        }
        return start + "–" + stop;
    }

    /** Without the spaces at its ends, the narrow and unbreakable ones before "AM" too. */
    private static String bare(String time) {
        int from = 0, to = time.length();
        while (from < to && space(time.charAt(from))) from++;
        while (to > from && space(time.charAt(to - 1))) to--;
        return time.substring(from, to);
    }

    private static boolean space(char c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c);
    }

    /** How wide words are. */
    interface Wide {
        float of(String words);
    }

    /**
     * What a program's block says of its time (owner, 2026-12-31): its hours, and of the one on now ({@code left} isn't empty) how
     * long is left too where there is room for both, else that alone. Nothing where that doesn't fit whole.
     */
    static String time(String hours, String left, float room, Wide wide) {
        if (!left.isEmpty()) {
            String both = hours + Channel.KINDS + left;
            if (wide.of(both) <= room) return both;
            hours = left;
        }
        return wide.of(hours) <= room ? hours : "";
    }

    /** Whether any program is on the time line {@code span} milliseconds wide from {@code from}. */
    static boolean anyInView(Guide.Program[] programs, long from, long span) {
        if (Guide.now(programs, from) != null) return true;
        Guide.Program next = Guide.next(programs, from);
        return next != null && next.start < from + span;
    }

    static String timeLeft(Guide.Program p, long now) {
        return timeLeft((int) ((p.stop - now + 59_999) / 60_000));
    }

    /** "28 min left", and from an hour on "2 h 39 min left" (owner, 2026-12-30: until then "159 min left"). */
    static String timeLeft(int min) {
        return min < 60 ? I18n.f("%d min left", min) : min % 60 == 0 ? I18n.f("%d h left", min / 60) : I18n.f("%d h %d min left", min / 60, min % 60);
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
