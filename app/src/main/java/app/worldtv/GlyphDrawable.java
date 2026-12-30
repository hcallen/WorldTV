package app.worldtv;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/**
 * An emoji's icon (Icons) centred in its box, in place of a logo that is missing or can't be loaded (📺 for TV, 📻 for
 * radio), or in a list's tile the channel's initials (owner, 2026-12-30). Light, for a dark tile or the black of the player.
 */
final class GlyphDrawable extends Drawable {
    /** Of the box's shorter side, how much the icon takes. */
    static final float SHARE = 0.6f;
    /** Initials' size, of the box's height, and the most of its width they take. */
    private static final float LETTERS = 0.55f, WIDEST = 0.86f;

    final String glyph;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int icon;

    GlyphDrawable(String glyph) {
        this.glyph = glyph;
        icon = Icons.find(glyph, 0);
        paint.setColor(Palette.TEXT);
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        if (icon < 0) {
            paint.setTypeface(Palette.Type.STRONG);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(b.height() * LETTERS);
            float wide = paint.measureText(glyph);
            if (wide > b.width() * WIDEST) paint.setTextSize(paint.getTextSize() * b.width() * WIDEST / wide);
            canvas.drawText(glyph, b.exactCenterX(), b.exactCenterY() - (paint.ascent() + paint.descent()) / 2, paint);
            return;
        }
        Icons.draw(canvas, paint, icon, b.exactCenterX(), b.exactCenterY(), Math.min(b.width(), b.height()) * SHARE);
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(ColorFilter filter) {
        paint.setColorFilter(filter);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
