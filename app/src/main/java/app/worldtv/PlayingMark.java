package app.worldtv;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.widget.TextView;

/**
 * What marks the channel that plays, in the lists and the Guide: a small ice blue ▶ at the right end of its name's line (owner,
 * 2026-12-31; in a blue disc on its logo for a day before that). It is the name's own end drawable, so a long name scrolls by
 * beside it, never under it, and the names stay in line with each other.
 */
final class PlayingMark extends Drawable {
    private static final float WIDE_DP = 10, HIGH_DP = 12, AFTER_DP = 4, BEFORE_DP = 6;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrow = new Path();
    private final float dp;

    private PlayingMark(float dp) {
        this.dp = dp;
        paint.setColor(Palette.ACCENT);
        paint.setStyle(Paint.Style.FILL_AND_STROKE); // its corners a little round, as the icons' are
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(2 * dp);
    }

    /** Puts the mark on a name or takes it off. @return whether that changed anything; nothing is laid out again when it didn't */
    static boolean show(TextView name, boolean playing) {
        if (on(name) == playing) return false;
        float dp = name.getResources().getDisplayMetrics().density;
        name.setCompoundDrawablePadding(playing ? Math.round(BEFORE_DP * dp) : 0);
        name.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, playing ? new PlayingMark(dp) : null, null);
        return true;
    }

    static boolean on(TextView name) {
        return name.getCompoundDrawablesRelative()[2] instanceof PlayingMark;
    }

    /** The room it takes from a name's line; 0 without it. */
    static int room(TextView name) {
        return on(name) ? name.getCompoundDrawablePadding() + name.getCompoundDrawablesRelative()[2].getIntrinsicWidth() : 0;
    }

    @Override public int getIntrinsicWidth() { return Math.round((WIDE_DP + AFTER_DP) * dp); }
    @Override public int getIntrinsicHeight() { return Math.round(HIGH_DP * dp); }

    @Override
    public void draw(Canvas c) {
        float x = getBounds().left + dp, y = getBounds().top + dp; // half the stroke lies outside the path
        arrow.rewind();
        arrow.moveTo(x, y);
        arrow.lineTo(x + (WIDE_DP - 2) * dp, y + (HIGH_DP - 2) * dp / 2);
        arrow.lineTo(x, y + (HIGH_DP - 2) * dp);
        arrow.close();
        c.drawPath(arrow, paint);
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter filter) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
