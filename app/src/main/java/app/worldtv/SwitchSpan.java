package app.worldtv;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ReplacementSpan;

/**
 * Draws a setting's "On" or "Off" as a switch (owner, 2026-12-29). The word stays the text, for a screen reader, and
 * no view is added for it. Two that are both on, or both off, are equal, so UiWrites doesn't draw the same one anew.
 */
final class SwitchSpan extends ReplacementSpan {
    /**
     * The switch's width and height, the room around its knob, and how round the two are, for text of size 1: squarish, as
     * the choices beside each other are (ChoicesSpan; owner, 2026-12-29).
     */
    private static final float WIDTH = 2.7f, HEIGHT = 1.44f, ROOM = 0.15f, ROUND = 0.45f, KNOB_ROUND = 0.32f;
    /** Filled in by each draw rather than made anew: only used on the UI thread. */
    private static final RectF TRACK = new RectF();
    private static final Paint.FontMetrics METRICS = new Paint.FontMetrics();

    private final boolean on;

    SwitchSpan(boolean on) {
        this.on = on;
    }

    /** The word, drawn as a switch. */
    static CharSequence of(String word, boolean on) {
        SpannableString s = new SpannableString(word);
        s.setSpan(new SwitchSpan(on), 0, word.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof SwitchSpan && ((SwitchSpan) o).on == on;
    }

    @Override
    public int hashCode() {
        return on ? 1 : 0;
    }

    /** Makes a line as high as something drawn in it, so many times the letters' size, needs: around their middle. */
    static void tall(Paint paint, Paint.FontMetricsInt fm, float height) {
        if (fm == null) return;
        paint.getFontMetricsInt(fm);
        int past = (int) Math.ceil(Math.max(0, (height * paint.getTextSize() - (fm.descent - fm.ascent)) / 2));
        fm.ascent -= past;
        fm.top = Math.min(fm.top, fm.ascent);
        fm.descent += past;
        fm.bottom = Math.max(fm.bottom, fm.descent);
    }

    @Override
    public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt fm) {
        tall(paint, fm, HEIGHT);
        return Math.round(WIDTH * paint.getTextSize());
    }

    @Override
    public void draw(Canvas canvas, CharSequence text, int start, int end, float x, int top, int y, int bottom, Paint paint) {
        int color = paint.getColor();
        Paint.Style style = paint.getStyle();
        float size = paint.getTextSize(), radius = HEIGHT * size / 2;
        paint.getFontMetrics(METRICS);
        float middle = y + (METRICS.ascent + METRICS.descent) / 2;
        TRACK.set(x, middle - radius, x + WIDTH * size, middle + radius);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(on ? Palette.PILL_ON : Palette.FOCUS_EDGE);
        canvas.drawRoundRect(TRACK, ROUND * size, ROUND * size, paint);
        paint.setColor(Palette.TEXT);
        float room = ROOM * size, knob = 2 * radius - 2 * room, left = on ? TRACK.right - room - knob : TRACK.left + room;
        TRACK.set(left, middle - knob / 2, left + knob, middle + knob / 2);
        canvas.drawRoundRect(TRACK, KNOB_ROUND * size, KNOB_ROUND * size, paint);
        paint.setStyle(style);
        paint.setColor(color);
    }
}
