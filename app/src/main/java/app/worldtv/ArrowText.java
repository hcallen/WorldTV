package app.worldtv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.MetricAffectingSpan;
import android.text.TextUtils;
import android.text.style.ReplacementSpan;
import android.widget.TextView;

/**
 * The TextView of every label. It draws an emoji as its one-colour icon (Icons), in the text's own colour; the text
 * itself stays as it was set. And its key triangles (▲ ▼ ◀ ▶) and arrows (← → ↑ ↓) line up with the words around
 * them: they come from a symbol font with other vertical metrics, so on some TVs they sit low or high; each one is
 * moved to the middle of the x-height.
 */
final class ArrowText extends TextView {
    /**
     * How many times a long title scrolls by before it rests at its start. Highlighting it again, showing it again
     * or a new title starts it over.
     */
    static final int MARQUEE_REPEATS = 3;

    private float drift;
    private boolean drifting;

    /** Draws its words this far to the right of their place, without another layout (a filter gliding along its row). */
    void drift(float x) {
        if (drift == x) return;
        drift = x;
        invalidate();
    }

    @Override
    protected void onDraw(android.graphics.Canvas canvas) {
        if (drift == 0) {
            super.onDraw(canvas);
            return;
        }
        canvas.save();
        canvas.translate(drift, 0);
        drifting = true;
        super.onDraw(canvas);
        drifting = false;
        canvas.restore();
    }

    /** Words off their place are cut as far from the right edge as they start from the left one, not where they will be in the end. */
    @Override
    public int getCompoundPaddingRight() {
        return drifting ? getCompoundPaddingLeft() + Math.round(2 * drift) : super.getCompoundPaddingRight();
    }

    /** Scrolls whenever it can be seen, not only while its row is highlighted. */
    private boolean alwaysScroll;

    ArrowText(Context context) {
        super(context);
    }

    /** Its icons' size for text of size 1 (0: Icons.EM, as while TextView's own constructor sets its first text), and the room added after one, in pixels. */
    private float iconEm;
    private int iconRoom;

    /** Icons of another size than the text's usual ones, further from the words: set before the text. */
    void icons(float em, int room) {
        iconEm = em;
        iconRoom = room;
    }

    /**
     * A line as high whatever it is written in: Japanese, Thai or Arabic letters come from other fonts, whose taller lines moved
     * all that is under them (owner, 2026-12-30). Before Android 9 every line is as high as its own font's.
     */
    static void sameHeight(TextView line) {
        if (android.os.Build.VERSION.SDK_INT >= 28) line.setFallbackLineSpacing(false);
    }

    /**
     * A title too long for its space scrolls instead of ending in "…": always (while it can be seen), or, in a
     * list, while its row is highlighted (focus selects the row, and so the title).
     */
    void scroll(boolean always) {
        setSingleLine(true);
        sameHeight(this);
        setEllipsize(TextUtils.TruncateAt.MARQUEE);
        setMarqueeRepeatLimit(MARQUEE_REPEATS);
        setHorizontalFadingEdgeEnabled(true);
        alwaysScroll = always;
        if (always) setSelected(true);
    }

    /** What Android waits before a title moves; it can't be set. */
    private static final long MARQUEE_MS = 1200;
    /** How long a text that always scrolls stands still first, where that is longer than usual; 0: as usual. */
    private long firstWait;
    /** Off now, if it is too long: one that fits isn't drawn again for nothing. */
    private final Runnable setOff = () -> {
        if (isShown() && getLayout() != null && getLayout().getLineWidth(0) > getWidth() - getCompoundPaddingLeft() - getCompoundPaddingRight()) setSelected(true);
    };

    /**
     * Longer than usual at its start before it moves the first time, so that can be read (owner, 2026-12-31, for the Guide's panel):
     * a title ({@link #scroll}) and a text of several lines ({@link #scrollLines}) alike.
     */
    void waitsFirst(long ms) {
        firstWait = ms;
        lines.waitsFirst(ms);
        if (alwaysScroll) standStill();
    }

    /** At its start until its wait is over. */
    private void standStill() {
        removeCallbacks(setOff);
        setSelected(false); // Android moves only a selected title
        if (isShown() && getWindowVisibility() == VISIBLE) postDelayed(setOff, firstWait - MARQUEE_MS); // not behind the home screen
    }

    @Override
    protected void onSizeChanged(int w, int h, int wasW, int wasH) {
        super.onSizeChanged(w, h, wasW, wasH);
        if (w != wasW && alwaysScroll && firstWait > 0) standStill(); // more or less room beside it: maybe too long only now
    }

    /** How many lines a longer text moves through (scrollLines); 0 for a text that never does. */
    private int window;
    private final LineMover lines = new LineMover(this) {
        @Override
        int over() {
            android.text.Layout text = getLayout();
            if (text == null || isLayoutRequested()) return NOT_YET;
            return text.getHeight() - (getHeight() - getCompoundPaddingTop() - getCompoundPaddingBottom());
        }

        @Override
        int line() {
            return getLineHeight();
        }

        @Override
        void rests(boolean tooLong) {
            if (tooLong) setEllipsize(TextUtils.TruncateAt.END);
        }
    };

    /**
     * At most this many lines high. A text with more moves up through them (LineScroll) and then rests at its start,
     * ending in "…". A new text, another height or showing it again starts it over; hidden, it stops.
     */
    void scrollLines(int lines) {
        if (window == lines) return;
        if (window == 0) { // the lines coming in and going out fade at the edge, as a scrolling title's letters do
            setVerticalFadingEdgeEnabled(true);
            setFadingEdgeLength(getLineHeight() / 2);
        }
        window = lines;
        setMaxLines(lines);
        restartLines();
    }

    /** Whole lines are never dimmed, only one on its way in or out: the text stands still for seconds at its start and its end. */
    @Override
    protected float getTopFadingEdgeStrength() {
        return window > 0 ? lineCut(getScrollY()) : super.getTopFadingEdgeStrength();
    }

    @Override
    protected float getBottomFadingEdgeStrength() {
        return window > 0 ? lineCut(getScrollY() + getHeight() - getCompoundPaddingTop() - getCompoundPaddingBottom()) : super.getBottomFadingEdgeStrength();
    }

    /** How much of a line this height of the text goes through: 0 between two lines (or a pixel off), 1 in the middle of one. */
    private float lineCut(int y) {
        android.text.Layout text = getLayout();
        if (text == null || y <= 0 || y >= text.getHeight()) return 0;
        int line = text.getLineForVertical(y), into = Math.min(y - text.getLineTop(line), text.getLineBottom(line) - y);
        return into <= 1 ? 0 : Math.min(1, 2f * into / getLineHeight());
    }

    private void restartLines() {
        if (getEllipsize() != null) setEllipsize(null); // whole again: the lines it moves to have to be there
        lines.restart();
    }

    /** A scrolling text stops while its screen is hidden, and starts over when it comes back. */
    @Override
    public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        if (alwaysScroll) {
            if (firstWait > 0 && visible) standStill();
            else {
                removeCallbacks(setOff);
                setSelected(visible);
            }
        }
        if (window <= 0) return;
        if (visible) restartLines();
        else lines.stop();
    }

    @Override
    public void setText(CharSequence text, BufferType type) {
        super.setText(decorate(text, iconEm > 0 ? iconEm : Icons.EM, iconRoom), type);
        if (alwaysScroll && firstWait > 0) standStill();
        if (window > 0) restartLines(); // 0 too while TextView's own constructor sets its first text
    }

    /** Between two parts of a badge: drawn as a thin, dim line. */
    static final char RULE = '│';

    static boolean isArrow(char c) {
        return c >= '←' && c <= '↓' || c == '▲' || c == '▶' || c == '▼' || c == '◀';
    }

    /** The text with its emojis as icons and its arrows in line; one with neither comes back as it is, not copied. */
    static CharSequence decorate(CharSequence text) {
        return decorate(text, Icons.EM, 0);
    }

    private static CharSequence decorate(CharSequence text, float em, int room) {
        if (text == null) return null;
        SpannableString out = null;
        for (int i = 0, end; i < text.length(); i = end) {
            end = i + 1;
            char c = text.charAt(i);
            boolean arrow = isArrow(c), rule = c == RULE;
            int icon = arrow || rule ? -1 : Icons.find(text, i);
            if (!arrow && !rule && icon < 0) continue;
            if (icon >= 0) end = Icons.end(text, i);
            // A glyph drawn by a span of its own already places itself.
            if (text instanceof Spanned && ((Spanned) text).getSpans(i, end, ReplacementSpan.class).length > 0) continue;
            if (out == null) out = new SpannableString(text);
            out.setSpan(arrow ? new Raise(c) : rule ? new Rule() : new Icon(icon, em, end < text.length() ? room : 0), i, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return out == null ? text : out;
    }

    /** An emoji drawn as its icon, each as wide as any other, in the paint's colour: it follows the text's by itself. */
    private static final class Icon extends ReplacementSpan implements UiWrites.Decoration {
        private static final Rect CAPITAL = new Rect();
        private final int icon, room;
        private final float em;

        Icon(int icon, float em, int room) {
            this.icon = icon;
            this.em = em;
            this.room = room;
        }

        @Override
        public int getSize(Paint p, CharSequence text, int start, int end, Paint.FontMetricsInt fm) {
            if (fm != null) p.getFontMetricsInt(fm); // a line of only an icon is as high as one of words
            return Math.round(p.getTextSize() * em) + room;
        }

        @Override
        public void draw(Canvas canvas, CharSequence text, int start, int end, float x, int top, int y, int bottom, Paint p) {
            float size = p.getTextSize() * em, middle;
            if (end - start == text.length()) {
                middle = (top + bottom) / 2f; // alone (a folded menu's, a chip's): in the middle of its line
            } else {
                p.getTextBounds("H", 0, 1, CAPITAL);
                middle = y + CAPITAL.exactCenterY(); // level with the words beside it
            }
            Icons.draw(canvas, p, icon, x + size / 2, middle, size);
        }
    }

    /** RULE as a line as high as the icons beside it, in the text's colour but dimmer. */
    private static final class Rule extends ReplacementSpan implements UiWrites.Decoration {
        @Override
        public int getSize(Paint p, CharSequence text, int start, int end, Paint.FontMetricsInt fm) {
            if (fm != null) p.getFontMetricsInt(fm);
            return Math.max(1, Math.round(p.getTextSize() / 13));
        }

        @Override
        public void draw(Canvas canvas, CharSequence text, int start, int end, float x, int top, int y, int bottom, Paint p) {
            int color = p.getColor();
            float high = p.getTextSize() * 0.9f, middle = y - p.getTextSize() * 0.36f;
            p.setColor(Palette.alpha(color, 0x60));
            canvas.drawRect(x, middle - high / 2, x + getSize(p, text, start, end, null), middle + high / 2, p);
            p.setColor(color);
        }
    }

    /** Moves one arrow so its middle meets the middle of an "x" in the same paint. */
    private static final class Raise extends MetricAffectingSpan implements UiWrites.Decoration {
        private static final Rect ARROW = new Rect(), X = new Rect();
        private final String glyph;

        Raise(char c) {
            glyph = String.valueOf(c);
        }

        @Override
        public void updateDrawState(TextPaint p) {
            shift(p);
        }

        @Override
        public void updateMeasureState(TextPaint p) {
            shift(p);
        }

        private void shift(TextPaint p) {
            p.getTextBounds(glyph, 0, 1, ARROW);
            p.getTextBounds("x", 0, 1, X);
            if (ARROW.isEmpty() || X.isEmpty()) return;
            p.baselineShift += Math.round(X.exactCenterY() - ARROW.exactCenterY());
        }
    }
}
