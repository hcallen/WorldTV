package app.worldtv;

import android.animation.ArgbEvaluator;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * The radio page's background: the app's black with a soft glow in the picture's own colour behind it (owner,
 * 2026-12-29: "the gray background is drab"). One opaque layer, drawn only when the colour or the size changes.
 */
final class StageGlow extends Drawable {
    /** The glow of a picture without a colour of its own: the app's blue. */
    static final int PLAIN = 0xFF1C4F80;
    /** Where it shines from, as parts of the page's width and height, and how far it reaches, as parts of its width. */
    private static final float X = 0.27f, Y = 0.5f, ACROSS = 0.68f, DOWN = 0.52f;
    private static final float[] STOPS = {0, 0.45f, 0.8f, 1};

    private final Paint paint = new Paint(Paint.DITHER_FLAG); // no rings in the dark shades
    private int color = PLAIN;

    int color() {
        return color;
    }

    void show(int next) {
        if (next == color) return;
        color = next;
        fill();
        invalidateSelf();
    }

    /** Part of the way from one colour to another, as the pictures fade. */
    void between(int from, int to, float part) {
        show((int) new ArgbEvaluator().evaluate(part, from, to));
    }

    private void fill() {
        Rect at = getBounds();
        if (at.isEmpty()) return;
        int near = Palette.over(Palette.alpha(color, 0x80), Palette.BG), far = Palette.over(Palette.alpha(color, 0x26), Palette.BG);
        paint.setShader(ellipse(at.left + at.width() * X, at.top + at.height() * Y, at.width() * ACROSS, at.width() * DOWN,
                new int[]{near, far, Palette.BG, Palette.BG}, STOPS));
    }

    /** A glow around x, y that reaches this far across and down. */
    private static Shader ellipse(float x, float y, float across, float down, int[] colors, float[] stops) {
        Shader glow = new RadialGradient(0, 0, 1, colors, stops, Shader.TileMode.CLAMP);
        Matrix place = new Matrix();
        place.setScale(across, down);
        place.postTranslate(x, y);
        glow.setLocalMatrix(place);
        return glow;
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        fill();
    }

    @Override
    public void draw(Canvas canvas) {
        canvas.drawRect(getBounds(), paint);
    }

    @Override
    public void setAlpha(int alpha) {
    }

    @Override
    public void setColorFilter(ColorFilter filter) {
    }

    @Override
    public int getOpacity() {
        return PixelFormat.OPAQUE;
    }
}
