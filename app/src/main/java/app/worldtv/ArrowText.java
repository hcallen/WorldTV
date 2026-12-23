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

    /** Scrolls whenever it can be seen, not only while its row is highlighted. */
    private boolean alwaysScroll;

    ArrowText(Context context) {
        super(context);
    }

    /**
     * A title too long for its space scrolls instead of ending in "…": always (while it can be seen), or, in a
     * list, while its row is highlighted (focus selects the row, and so the title).
     */
    void scroll(boolean always) {
        setSingleLine(true);
        setEllipsize(TextUtils.TruncateAt.MARQUEE);
        setMarqueeRepeatLimit(MARQUEE_REPEATS);
        setHorizontalFadingEdgeEnabled(true);
        alwaysScroll = always;
        if (always) setSelected(true);
    }

    /** How many lines a longer text moves through (scrollLines); 0 for a text that never does. */
    private int window;
    /** When the text set off, in uptime; -1 before it has. */
    private long linesFrom = -1;
    private final Runnable linesTick = this::moveLines;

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

    private void restartLines() {
        removeCallbacks(linesTick);
        linesFrom = -1;
        if (getScrollY() != 0) scrollTo(0, 0);
        if (getEllipsize() != null) setEllipsize(null); // whole again: the lines it moves to have to be there
        if (isShown()) post(linesTick);
    }

    private void moveLines() {
        android.text.Layout text = getLayout();
        if (window <= 0 || !isShown()) return;
        if (text == null || isLayoutRequested()) { // not laid out yet: once it is
            postOnAnimation(linesTick);
            return;
        }
        int over = text.getHeight() - (getHeight() - getCompoundPaddingTop() - getCompoundPaddingBottom());
        long now = android.os.SystemClock.uptimeMillis();
        if (linesFrom < 0) linesFrom = now;
        int at = LineScroll.offset(now - linesFrom, over, getLineHeight());
        if (at < 0) { // it fits, or has gone by often enough
            if (getScrollY() != 0) scrollTo(0, 0);
            if (over > 0) setEllipsize(TextUtils.TruncateAt.END);
            return;
        }
        if (at != getScrollY()) scrollTo(0, at);
        postDelayed(linesTick, LineScroll.untilNextMs(now - linesFrom, over, getLineHeight()));
    }

    /** A scrolling text stops while its screen is hidden, and starts over when it comes back. */
    @Override
    public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        if (alwaysScroll) setSelected(visible);
        if (window <= 0) return;
        if (visible) restartLines();
        else removeCallbacks(linesTick);
    }

    @Override
    public void setText(CharSequence text, BufferType type) {
        super.setText(decorate(text), type);
        if (window > 0) restartLines(); // 0 too while TextView's own constructor sets its first text
    }

    static boolean isArrow(char c) {
        return c >= '←' && c <= '↓' || c == '▲' || c == '▶' || c == '▼' || c == '◀';
    }

    /** The text with its emojis as icons and its arrows in line; one with neither comes back as it is, not copied. */
    static CharSequence decorate(CharSequence text) {
        if (text == null) return null;
        SpannableString out = null;
        for (int i = 0, end; i < text.length(); i = end) {
            end = i + 1;
            char c = text.charAt(i);
            boolean arrow = isArrow(c);
            int icon = arrow ? -1 : Icons.find(text, i);
            if (!arrow && icon < 0) continue;
            if (!arrow) end = Icons.end(text, i);
            // A glyph drawn by a span of its own already places itself.
            if (text instanceof Spanned && ((Spanned) text).getSpans(i, end, ReplacementSpan.class).length > 0) continue;
            if (out == null) out = new SpannableString(text);
            out.setSpan(arrow ? new Raise(c) : new Icon(icon), i, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return out == null ? text : out;
    }

    /** An emoji drawn as its icon, each as wide as any other, in the paint's colour: it follows the text's by itself. */
    private static final class Icon extends ReplacementSpan implements UiWrites.Decoration {
        private static final Rect CAPITAL = new Rect();
        private final int icon;

        Icon(int icon) {
            this.icon = icon;
        }

        @Override
        public int getSize(Paint p, CharSequence text, int start, int end, Paint.FontMetricsInt fm) {
            if (fm != null) p.getFontMetricsInt(fm); // a line of only an icon is as high as one of words
            return Math.round(p.getTextSize() * Icons.EM);
        }

        @Override
        public void draw(Canvas canvas, CharSequence text, int start, int end, float x, int top, int y, int bottom, Paint p) {
            float size = p.getTextSize() * Icons.EM, middle;
            if (end - start == text.length()) {
                middle = (top + bottom) / 2f; // alone (a folded menu's, a chip's): in the middle of its line
            } else {
                p.getTextBounds("H", 0, 1, CAPITAL);
                middle = y + CAPITAL.exactCenterY(); // level with the words beside it
            }
            Icons.draw(canvas, p, icon, x + size / 2, middle, size);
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
