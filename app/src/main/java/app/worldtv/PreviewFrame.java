package app.worldtv;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * The preview's frame (owner, 2026-12-30: "something around the preview box to make it not look so flat", then "rounded"):
 * slate, with a thin edge that catches a little light at the top. It lies over the picture, whose square corners it covers:
 * the picture is a layer of its own that can't be rounded on every TV. Drawn once; the picture moves without it.
 */
final class PreviewFrame extends Drawable {
    /** How wide it is around the picture, its edge included, and how round the picture's corners look, in dp. */
    static final int WIDE = 7, PICTURE_RADIUS = Palette.RADIUS_LG - WIDE;
    static final int FILL = Palette.GLOW_END, EDGE = 0xFF3A4657;
    /** The light on the edge: at the top, a good third of the way down, and where it has gone. */
    private static final int LIGHT = 0xCDE6FF;
    private static final float[] STOPS = {0, 0.38f, 0.6f};

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), edge = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final float dp;

    PreviewFrame(float dp) {
        this.dp = dp;
        fill.setStyle(Paint.Style.STROKE);
        fill.setStrokeWidth(WIDE * dp);
        fill.setColor(FILL);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(dp);
    }

    @Override
    protected void onBoundsChange(Rect at) {
        edge.setShader(new LinearGradient(0, at.top, 0, at.bottom, new int[]{Palette.over(Palette.alpha(LIGHT, 0xD9), EDGE),
                Palette.over(Palette.alpha(LIGHT, 0x1F), EDGE), EDGE}, STOPS, Shader.TileMode.CLAMP));
    }

    @Override
    public void draw(Canvas canvas) {
        ring(canvas, WIDE * dp, fill);
        ring(canvas, dp, edge);
    }

    /** A line this wide along the inside of the frame's outer edge. */
    private void ring(Canvas canvas, float wide, Paint paint) {
        Rect at = getBounds();
        float in = wide / 2, round = Palette.RADIUS_LG * dp - in;
        canvas.drawRoundRect(at.left + in, at.top + in, at.right - in, at.bottom - in, round, round, paint);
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
