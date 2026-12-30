package app.worldtv;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ReplacementSpan;

import java.util.Arrays;

/**
 * Draws a setting's few short choices beside each other in a tray, the one in use on a blue tile (owner, 2026-12-29).
 * The text stays the name of the one in use, for a screen reader, and no view is added for it. Two that show the same are
 * equal, so UiWrites doesn't draw the same ones anew.
 */
final class ChoicesSpan extends ReplacementSpan {
    /** For text of size 1: the tray's height, the room around its tiles, that beside each name, and how round both are. */
    private static final float HEIGHT = 2f, ROOM = 0.18f, SIDE = 0.7f, TRAY_ROUND = 0.62f, TILE_ROUND = 0.48f;
    /** Filled in by each draw rather than made anew: only used on the UI thread. */
    private static final RectF BOX = new RectF();
    private static final Paint.FontMetrics METRICS = new Paint.FontMetrics();

    /** Each choice's name, or its icon's emoji alone (Icons). */
    private final String[] choices;
    private final int now;

    ChoicesSpan(String[] choices, int now) {
        this.choices = choices;
        this.now = now;
    }

    /** The name of the choice in use, drawn as all of them. */
    static CharSequence of(String name, String[] choices, int now) {
        SpannableString s = new SpannableString(name);
        s.setSpan(new ChoicesSpan(choices, now), 0, name.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ChoicesSpan && ((ChoicesSpan) o).now == now && Arrays.equals(((ChoicesSpan) o).choices, choices);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(choices) * 31 + now;
    }

    private static int iconOf(String choice) {
        int icon = Icons.find(choice, 0);
        return icon >= 0 && Icons.end(choice, 0) == choice.length() ? icon : -1;
    }

    private static float tile(Paint paint, String choice) {
        float size = paint.getTextSize();
        return (iconOf(choice) >= 0 ? Icons.EM * size : paint.measureText(choice)) + 2 * SIDE * size;
    }

    /** How wide the choices are beside each other in this text. */
    static float width(Paint paint, String[] choices) {
        float width = 2 * ROOM * paint.getTextSize();
        for (String choice : choices) width += tile(paint, choice);
        return width;
    }

    @Override
    public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt fm) {
        SwitchSpan.tall(paint, fm, HEIGHT);
        return (int) Math.ceil(width(paint, choices));
    }

    @Override
    public void draw(Canvas canvas, CharSequence text, int start, int end, float x, int top, int y, int bottom, Paint paint) {
        int color = paint.getColor();
        Paint.Style style = paint.getStyle();
        float size = paint.getTextSize(), half = HEIGHT * size / 2, room = ROOM * size;
        paint.getFontMetrics(METRICS);
        float middle = y + (METRICS.ascent + METRICS.descent) / 2;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Palette.BG);
        BOX.set(x, middle - half, x + width(paint, choices), middle + half);
        canvas.drawRoundRect(BOX, TRAY_ROUND * size, TRAY_ROUND * size, paint);
        float at = x + room;
        for (int i = 0; i < choices.length; i++) {
            float wide = tile(paint, choices[i]);
            if (i == now) {
                paint.setColor(Palette.PILL_ON);
                BOX.set(at, middle - half + room, at + wide, middle + half - room);
                canvas.drawRoundRect(BOX, TILE_ROUND * size, TILE_ROUND * size, paint);
            }
            paint.setColor(i == now ? Color.WHITE : Palette.MUTED);
            int icon = iconOf(choices[i]);
            if (icon >= 0) Icons.draw(canvas, paint, icon, at + wide / 2, middle, Icons.EM * size);
            else canvas.drawText(choices[i], at + SIDE * size, y, paint);
            at += wide;
        }
        paint.setStyle(style);
        paint.setColor(color);
    }
}
