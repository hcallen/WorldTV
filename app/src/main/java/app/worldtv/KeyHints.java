package app.worldtv;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ReplacementSpan;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The lines that say what the remote's keys do. Each key is drawn as a small outlined keycap, so it can't be
 * mistaken for part of its description. Texts are written as "OK  open   ·   BACK  close" or "OK  ·  open"; what a key does
 * is shown starting with a capital, "OK  Open", in every language that has them (owner, 2026-12-26), however it is written.
 */
final class KeyHints {
    /** The key's outline, seen on the page and over a picture, and its name: lighter than what it does, so it stands out without being bold (owner, 2026-12-29). */
    private static final int CAP = 0x55FFFFFF, KEY = 0xFFD5DAE0;
    /** From the key's outline to its name at each side, and the line's width, for text of size 1. */
    private static final float SIDE = 0.45f, LINE = 0.09f;

    /**
     * Up to Android 9 a line can end before the last letter of what a span draws in one piece: a key was cut in two, "O" at the
     * end of a line and "K" on the next (found 2026-12-30 on a Fire TV with Android 9). There a key's span has what it does too,
     * which fits on a line whole or goes to the next.
     */
    private static final boolean CUTS_KEYS = android.os.Build.VERSION.SDK_INT < 29;

    private KeyHints() {
    }

    /** Settings, General, Key hints (owner, 2026-12-30): off, nothing is told of the keys but {@link #needed}. */
    static boolean shown = true;

    /**
     * For a view that shows a {@link #row}: a line ends after the gap between two keys, where it isn't seen. Android's own way, which evens
     * the lines out, could end it before the gap on Android 9, and the next line began with it (found 2026-12-31 on a Fire TV).
     */
    @android.annotation.SuppressLint("InlinedApi") // the constant is compiled in, so older Android never looks for it
    static void breakAfterGaps(android.widget.TextView keys) {
        keys.setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE);
    }

    /** All in one row, wrapping between the keys where needed. */
    static CharSequence row(String... texts) {
        return shown ? needed(texts) : "";
    }

    /** As {@link #row}, also with the hints turned off: how to put down or cancel what is being moved, which nothing else tells. */
    static CharSequence needed(String... texts) {
        return build("  ", false, texts);
    }

    /** Every key on a line of its own, never broken inside: for a narrow card (the globe's). */
    static CharSequence stacked(String... texts) {
        return shown ? build("\n", true, texts) : "";
    }

    /** @param between what goes between the keys; each keeps its description and remark on one line
     * @param column lines the descriptions up, past the widest key */
    private static CharSequence build(String between, boolean column, String... texts) {
        SpannableStringBuilder b = new SpannableStringBuilder();
        List<List<String[]>> parsed = new ArrayList<>();
        for (String text : texts) if (text != null && !text.isEmpty()) parsed.add(parse(text));
        Keycap starts = new Keycap(column ? columnKeys(parsed) : NONE, 0);
        for (List<String[]> items : parsed) {
            for (String[] item : items) {
                if (b.length() > 0) b.append(between);
                if (item[0] != null) {
                    int at = b.length();
                    b.append(item[0]);
                    int key = b.length();
                    b.append("\u00A0\u00A0").append(unbroken(item[1])); // what it does stays with its key
                    int with = CUTS_KEYS ? b.length() - key : 0;
                    b.setSpan(at == 0 || b.charAt(at - 1) == '\n' ? new Keycap(starts, with) : new Keycap(NONE, with), at, key + with, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    continue;
                }
                b.append(unbroken(item[1]));
            }
        }
        return b;
    }

    /**
     * Kept on one line: no space, slash or hyphen of it is a place to go on to the next ("TV/Radio"), nor is there one between
     * the letters of Chinese, Japanese, Korean and Thai, which are written without spaces.
     */
    static String unbroken(String text) {
        StringBuilder b = new StringBuilder(text.length() + 8);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i), before = i == 0 ? ' ' : text.charAt(i - 1);
            if (before == '/' || before == '-' || before != ' ' && c != ' ' && (spaceless(before) || spaceless(c)) && !mark(c)) b.append(JOINER);
            b.append(c == ' ' ? '\u00A0' : c);
        }
        return b.toString();
    }

    private static final char JOINER = '\u2060';

    /** Of a script written without spaces, where a line can go on to the next at almost any letter. */
    private static boolean spaceless(char c) {
        return c >= 0x0E00 && (c <= 0x0E7F || Character.isIdeographic(c) || c >= 0x3000 && c <= 0x30FF || c >= 0xAC00 && c <= 0xD7A3);
    }

    /** A Thai mark written over, under or into the letter before it: nothing may come between the two. */
    private static boolean mark(char c) {
        return Character.getType(c) == Character.NON_SPACING_MARK || c == 0x0E33;
    }

    private static final String[] NONE = {};

    /** All the keys: each starts a line. */
    static String[] columnKeys(List<List<String[]>> texts) {
        List<String> keys = new ArrayList<>();
        for (List<String[]> text : texts) for (String[] item : text) if (item[0] != null) keys.add(item[0]);
        return keys.toArray(NONE);
    }

    /** The {key, description} pairs in a text, each description as it is shown; the key is null for a plain remark. */
    static List<String[]> parse(String text) {
        List<String[]> out = new ArrayList<>();
        String[] parts = text.trim().split("\\s+·\\s+|\\s{3,}");
        for (int i = 0; i < parts.length; i++) {
            int gap = parts[i].indexOf("  ");
            if (gap > 0) out.add(new String[]{parts[i].substring(0, gap), I18n.capital(parts[i].substring(gap).trim())});
            else if (i + 1 < parts.length && !parts[i + 1].contains("  ")) out.add(new String[]{parts[i], I18n.capital(parts[++i])});
            else out.add(new String[]{null, I18n.capital(parts[i])});
        }
        return out;
    }

    /**
     * A key's name in an outlined keycap. Any two for the same column look alike: equal, so a hint built again is seen
     * as the same text (UiWrites) and not drawn anew (box and the measured column are scratch, not settings).
     */
    static final class Keycap extends ReplacementSpan {
        private static final Rect GLYPH = new Rect();
        /** Filled in by each draw rather than made anew: keycaps are only drawn on the UI thread, as GLYPH is used. */
        private static final Paint.FontMetrics METRICS = new Paint.FontMetrics();
        private final RectF box = new RectF();
        /** The keys at the starts of the lines this one is in: it takes the room of the widest, so what they do lines up. */
        private final String[] column;
        /** The width of the widest of them and the text size it is for: measured once for all of a column's. */
        private final float[] widest;

        /** How many characters at its end are what the key does, drawn as the text around it, not in the outline. */
        private final int with;

        Keycap(String[] column, int with) {
            this.column = column;
            this.with = with;
            widest = new float[2];
        }

        /** Another one for the same column. */
        Keycap(Keycap other, int with) {
            column = other.column;
            widest = other.widest;
            this.with = with;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Keycap && with == ((Keycap) o).with && Arrays.equals(column, ((Keycap) o).column);
        }

        @Override
        public int hashCode() {
            return Arrays.hashCode(column);
        }

        @Override
        public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt fm) {
            float size = paint.getTextSize();
            if (fm != null) {
                paint.getFontMetricsInt(fm);
                int room = Math.round(size * 0.16f);
                fm.ascent -= room;
                fm.top = Math.min(fm.top, fm.ascent);
                fm.descent += room;
                fm.bottom = Math.max(fm.bottom, fm.descent);
            }
            return Math.round(room(paint, text, start, end - with) + (with > 0 ? paint.measureText(text, end - with, end) : 0));
        }

        /** The key's own room, its outline with it. */
        private float room(Paint paint, CharSequence text, int start, int end) {
            float size = paint.getTextSize(), own = width(paint, text, start, end);
            if (column.length > 0 && widest[1] != size) {
                widest[0] = 0;
                for (String key : column) widest[0] = Math.max(widest[0], width(paint, key, 0, key.length()));
                widest[1] = size;
            }
            return Math.max(own, widest[0]) + 2 * SIDE * size;
        }

        private static float width(Paint paint, CharSequence text, int start, int end) {
            Typeface before = paint.getTypeface();
            paint.setTypeface(Typeface.DEFAULT);
            float width = paint.measureText(text, start, end);
            paint.setTypeface(before);
            return width;
        }

        private static float middle(Paint paint, String glyph) {
            paint.getTextBounds(glyph, 0, 1, GLYPH);
            return GLYPH.exactCenterY();
        }

        @Override
        public void draw(Canvas canvas, CharSequence text, int start, int to, float x, int top, int y, int bottom, Paint paint) {
            int end = to - with;
            if (with > 0) canvas.drawText(text, end, to, x + room(paint, text, start, end), y, paint);
            int color = paint.getColor();
            Typeface before = paint.getTypeface();
            Paint.Style style = paint.getStyle();
            float stroke = paint.getStrokeWidth(), size = paint.getTextSize();
            float width = width(paint, text, start, end) + 2 * SIDE * size, line = Math.max(1, size * LINE), half = line / 2;
            Paint.FontMetrics fm = METRICS;
            paint.getFontMetrics(fm);
            box.set(x + half, y + fm.ascent - size * 0.04f + half, x + width - half, y + fm.descent + size * 0.04f - half);
            paint.setColor(CAP);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(line);
            canvas.drawRoundRect(box, size * 0.35f, size * 0.35f, paint);
            paint.setStyle(style);
            paint.setStrokeWidth(stroke);
            paint.setColor(KEY);
            paint.setTypeface(Typeface.DEFAULT);
            // Arrows come from another font, and would sit low: each is put in the middle of the cap.
            float at = x + SIDE * size, middle = box.centerY() - y;
            for (int from = start; from < end; ) {
                int next = from + 1;
                boolean arrow = ArrowText.isArrow(text.charAt(from));
                while (!arrow && next < end && !ArrowText.isArrow(text.charAt(next))) next++;
                float shift = arrow ? middle - middle(paint, String.valueOf(text.charAt(from))) : 0;
                canvas.drawText(text, from, next, at, y + shift, paint);
                at += paint.measureText(text, from, next);
                from = next;
            }
            paint.setTypeface(before);
            paint.setColor(color);
        }
    }
}
