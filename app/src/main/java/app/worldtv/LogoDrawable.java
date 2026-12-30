package app.worldtv;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

import androidx.core.graphics.PathParser;

/**
 * WorldTV's mark over the menu, that of its icon: half a globe in white, half a signal in ice (owner, 2026-12-29).
 * tools/make_icons.py draws the app's icon and banner from the same lines.
 */
final class LogoDrawable extends Drawable {
    /** The lines, in a 192x192 box, and the square of it that holds them whole, the outer signal line included. */
    static final String GLOBE = "M88,40A56,56 0 0 0 88,152M88,40A30,56 0 0 0 88,152M88,40V152M34,96H88",
            SIGNAL = "M106,78A24,24 0 0 1 106,114M120,60A46,46 0 0 1 120,132M134,42A70,70 0 0 1 134,150";
    private static final float LEFT = 28, TOP = 28, SIDE = 136, STROKE = 8;

    private final Path globe = PathParser.createPathFromPathData(GLOBE), signal = PathParser.createPathFromPathData(SIGNAL);
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    LogoDrawable() {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(STROKE);
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        float scale = Math.min(b.width(), b.height()) / SIDE;
        canvas.save();
        canvas.translate(b.left, b.top);
        canvas.scale(scale, scale);
        canvas.translate(-LEFT, -TOP);
        paint.setColor(Palette.TEXT);
        canvas.drawPath(globe, paint);
        paint.setColor(Palette.ACCENT);
        canvas.drawPath(signal, paint);
        canvas.restore();
    }

    @Override
    public void setAlpha(int alpha) {
    }

    @Override
    public void setColorFilter(ColorFilter filter) {
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
