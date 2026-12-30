package app.worldtv;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.widget.ImageView;

/**
 * What marks the channel that plays in a list: a small ▶ in the corner of its logo (owner, 2026-12-30). In front of its name,
 * as it was until then, it pushed the name out of line with the others.
 */
final class PlayingMark extends Drawable {
    private static final float SIDE_DP = 17, IN_DP = 2;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrow = new Path();
    private final float dp;

    private PlayingMark(float dp) {
        this.dp = dp;
    }

    /** Puts the mark on a logo or takes it off; nothing is drawn again when it is as it was. */
    static void show(ImageView logo, boolean playing) {
        if (on(logo) != playing) logo.setForeground(playing ? new PlayingMark(logo.getResources().getDisplayMetrics().density) : null);
    }

    static boolean on(ImageView logo) {
        return logo.getForeground() instanceof PlayingMark;
    }

    @Override
    public void draw(Canvas c) {
        float r = SIDE_DP * dp / 2, x = getBounds().right - IN_DP * dp - r, y = getBounds().bottom - IN_DP * dp - r;
        paint.setColor(Palette.BG);
        c.drawCircle(x, y, r, paint); // a rim, so it stands apart from a blue logo
        paint.setColor(Palette.PILL_ON);
        c.drawCircle(x, y, r - 1.5f * dp, paint);
        arrow.rewind();
        arrow.moveTo(x - 2.2f * dp, y - 3.6f * dp);
        arrow.lineTo(x + 3.8f * dp, y);
        arrow.lineTo(x - 2.2f * dp, y + 3.6f * dp);
        arrow.close();
        paint.setColor(0xFFFFFFFF);
        c.drawPath(arrow, paint);
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter filter) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
