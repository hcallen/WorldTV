package app.worldtv;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;
import android.widget.TextView;

/**
 * What marks the channel that plays, in the lists and the Guide: a small ice blue ▶ at the right end of its name's line (owner,
 * 2026-12-31; in a blue disc on its logo for a day before that). It is the name's own end drawable, so a long name scrolls by
 * beside it, never under it, and the names stay in line with each other. Until its stream has started it is a turning circle of the
 * same size (owner, the same day: "during the loading phase have a blue spinning refresh thing"), so nothing moves when that becomes the ▶.
 */
final class PlayingMark extends Drawable {
    private static final float WIDE_DP = 10, HIGH_DP = 12, AFTER_DP = 4, BEFORE_DP = 6;
    /** How long a turn of the circle takes, and the time between two pictures of it. */
    private static final int TURN_MS = 1000, STEP_MS = 32;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrow = new Path();
    private final Runnable turn = this::invalidateSelf;
    private final float dp;
    private boolean loading;

    private PlayingMark(float dp, boolean loading) {
        this.dp = dp;
        this.loading = loading;
        paint.setColor(Palette.ACCENT);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(2 * dp);
    }

    /**
     * Puts the mark on a name or takes it off.
     * @param loading whether it is the turning circle, until the stream has started
     * @return whether the name has more room or less now; nothing is laid out again when it hasn't
     */
    static boolean show(TextView name, boolean playing, boolean loading) {
        if (on(name) == playing) {
            if (playing && turns(name) != loading) {
                PlayingMark mark = (PlayingMark) name.getCompoundDrawablesRelative()[2];
                mark.loading = loading;
                mark.invalidateSelf();
            }
            return false;
        }
        float dp = name.getResources().getDisplayMetrics().density;
        name.setCompoundDrawablePadding(playing ? Math.round(BEFORE_DP * dp) : 0);
        name.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, playing ? new PlayingMark(dp, loading) : null, null);
        return true;
    }

    /** Whether the name has the mark, as the ▶ or as the circle. */
    static boolean on(TextView name) {
        return name.getCompoundDrawablesRelative()[2] instanceof PlayingMark;
    }

    /** Whether it has the circle of what still loads. */
    static boolean turns(TextView name) {
        return on(name) && ((PlayingMark) name.getCompoundDrawablesRelative()[2]).loading;
    }

    /** The room it takes from a name's line; 0 without it. */
    static int room(TextView name) {
        return on(name) ? name.getCompoundDrawablePadding() + name.getCompoundDrawablesRelative()[2].getIntrinsicWidth() : 0;
    }

    @Override public int getIntrinsicWidth() { return Math.round((WIDE_DP + AFTER_DP) * dp); }
    @Override public int getIntrinsicHeight() { return Math.round(HIGH_DP * dp); }

    @Override
    public void draw(Canvas c) {
        float from = getBounds().left + (getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? AFTER_DP * dp : 0); // the gap is on the badge's side
        if (loading) {
            float left = from + dp, top = getBounds().top + (HIGH_DP - WIDE_DP) / 2 * dp + dp, wide = (WIDE_DP - 2) * dp;
            paint.setStyle(Paint.Style.STROKE);
            c.drawArc(left, top, left + wide, top + wide, SystemClock.uptimeMillis() % TURN_MS * 360f / TURN_MS, 270, false, paint);
            // Asked for as it is drawn, so it stands still, and costs nothing, wherever the row can't be seen.
            unscheduleSelf(turn);
            scheduleSelf(turn, SystemClock.uptimeMillis() + STEP_MS);
            return;
        }
        paint.setStyle(Paint.Style.FILL_AND_STROKE); // its corners a little round, as the icons' are
        float x = from + dp, y = getBounds().top + dp; // half the stroke lies outside the path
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
