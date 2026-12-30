package app.worldtv;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * What a side panel, or a page beside one, lies on: its plain surface, the shadow the panel at its left throws on it and
 * the light its own right edge catches (owner, 2026-12-29: a bit of depth, as in Sidestream). Drawn with the view as
 * part of its background, so nothing moves or is drawn again for it.
 */
final class SidePanel extends Drawable {
    private static final int SHADE = 0x80000000;

    private final Paint paint = new Paint(), shade = new Paint();
    private final int fill, edge, edgeWidth, shadeFrom, shadeWidth;

    /**
     * @param edge the colour of the right edge, edgeWidth pixels wide (0: none)
     * @param shadeFrom how far in the shadow starts, where the panel at the left ends; shadeWidth pixels wide (0: none)
     */
    SidePanel(int fill, int edge, int edgeWidth, int shadeFrom, int shadeWidth) {
        this.fill = fill;
        this.edge = edge;
        this.edgeWidth = edgeWidth;
        this.shadeFrom = shadeFrom;
        this.shadeWidth = shadeWidth;
    }

    @Override
    protected void onBoundsChange(Rect b) {
        if (shadeWidth > 0) {
            shade.setShader(new LinearGradient(b.left + shadeFrom, 0, b.left + shadeFrom + shadeWidth, 0, SHADE, 0, Shader.TileMode.CLAMP));
        }
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        if (fill != 0) {
            paint.setColor(fill);
            canvas.drawRect(b, paint);
        }
        if (shadeWidth > 0) canvas.drawRect(b.left + shadeFrom, b.top, b.left + shadeFrom + shadeWidth, b.bottom, shade);
        if (edgeWidth > 0) {
            paint.setColor(edge);
            canvas.drawRect(b.right - edgeWidth, b.top, b.right, b.bottom, paint);
        }
    }

    @Override
    public void setAlpha(int alpha) {
    }

    @Override
    public void setColorFilter(ColorFilter filter) {
    }

    /** Its surface covers all that is behind it; with none (0) it is only the shadow. */
    @Override
    public int getOpacity() {
        return fill != 0 ? PixelFormat.OPAQUE : PixelFormat.TRANSLUCENT;
    }

    /** What a raised panel (the open menu) throws its own shadow by: without it Android draws none. */
    @Override
    public void getOutline(Outline outline) {
        outline.setRect(getBounds());
        outline.setAlpha(fill != 0 ? 1 : 0);
    }
}
