package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.text.Spanned;
import android.text.style.ReplacementSpan;
import android.util.TypedValue;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Labels show one-colour icons in place of their emojis, as Rewind does (owner, 2026-12-17): drawn in the text's
 * colour whatever it is, all as wide, level with the capitals beside them, and without changing the text itself.
 */
@RunWith(AndroidJUnit4.class)
public class IconLookTest {
    /** A label made as WorldTV makes them, laid out. */
    private static TextView label(String text, int color) {
        Context c = InstrumentationRegistry.getInstrumentation().getTargetContext();
        TextView t = new ArrowText(c);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, 80); // large, so that edges count for little
        t.setTextColor(color);
        t.setSingleLine(true);
        t.setText(text);
        t.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        t.layout(0, 0, t.getMeasuredWidth(), t.getMeasuredHeight());
        return t;
    }

    private static Bitmap draw(View v) {
        Bitmap b = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(b));
        return b;
    }

    /** The edges of what is drawn (at least half opaque) between two columns. */
    private static Rect drawn(Bitmap b, int from, int to) {
        Rect r = new Rect(to, b.getHeight(), from, 0);
        for (int x = from; x < to; x++) {
            for (int y = 0; y < b.getHeight(); y++) {
                if (Color.alpha(b.getPixel(x, y)) < 128) continue;
                r.union(x, y, x + 1, y + 1);
            }
        }
        assertTrue("nothing drawn from " + from + " to " + to, r.width() > 0 && r.height() > 0);
        return r;
    }

    /**
     * An icon's lines are worked out once for its size and not again for each frame (found 2026-12-30: a quarter of the drawing
     * thread's work while going through a list), whatever its colour; a large one, drawn once, isn't kept.
     */
    @Test
    public void anIconsLinesAreWorkedOutOnlyOnce() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            int[] paths = {0}, stamps = {0};
            Canvas counting = new Canvas(Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)) {
                @Override
                public void drawPath(android.graphics.Path path, android.graphics.Paint paint) {
                    paths[0]++;
                }

                @Override
                public void drawBitmap(Bitmap b, float left, float top, android.graphics.Paint paint) {
                    assertEquals("on whole pixels", 0, (left - (int) left) + (top - (int) top), 0);
                    stamps[0]++;
                }
            };
            android.graphics.Paint paint = new android.graphics.Paint();
            for (int icon = 0; icon < Icons.TABLE.length; icon++) {
                paint.setColor(icon % 2 == 0 ? Palette.TEXT : Palette.MUTED);
                Icons.draw(counting, paint, icon, 100.3f, 100.7f, 51.25f);
            }
            assertEquals("drawn from their lines", 0, paths[0]);
            assertTrue("pictures: " + stamps[0], stamps[0] > Icons.TABLE.length);
            Icons.draw(counting, paint, Icons.find("📺", 0), 150, 150, 200);
            assertEquals("a large one: its lines and its detail", 2, paths[0]);
        });
    }

    /** Every solid pixel of an icon has the text's colour, its detail's or, where they meet, one between; a new colour recolours it. */
    @Test
    public void everyIconIsDrawnInTheTextsColourWithItsDetail() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            for (String[] icon : Icons.TABLE) {
                TextView t = label(icon[0], Color.RED);
                for (int color : new int[]{Color.RED, 0xFF3B82F6}) {
                    t.setTextColor(color);
                    Bitmap b = draw(t);
                    int solid = 0, blue = 0, detail = Icons.detail(color);
                    for (int x = 0; x < b.getWidth(); x++) {
                        for (int y = 0; y < b.getHeight(); y++) {
                            int p = b.getPixel(x, y);
                            if (Color.alpha(p) < 255) continue;
                            solid++;
                            if (p == detail) blue++;
                            for (int shift = 0; shift < 24; shift += 8) {
                                int one = color >> shift & 0xFF, other = detail >> shift & 0xFF, is = p >> shift & 0xFF;
                                assertTrue(icon[0] + " at " + x + "," + y + ": " + Integer.toHexString(p), is >= Math.min(one, other) - 2 && is <= Math.max(one, other) + 2);
                            }
                        }
                    }
                    assertTrue(icon[0] + " is drawn: " + solid + " solid pixels", solid > 100);
                    assertEquals(icon[0] + " has its detail: " + blue, !icon[2].isEmpty(), blue > 5);
                }
            }
        });
    }

    @Test
    public void iconsAreAsWideAsEachOtherAndLevelWithTheCapitals() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            float first = -1;
            for (String[] icon : Icons.TABLE) {
                TextView t = label(icon[0] + "\uFE0F  H", Color.WHITE);
                assertEquals("the text stays the emoji", icon[0] + "\uFE0F  H", t.getText().toString());
                float name = t.getLayout().getPrimaryHorizontal(t.length() - 1);
                if (first < 0) first = name;
                assertEquals(icon[0] + ": where its name starts", first, name, 0.5f);
            }
            // ➕ is as tall above its middle as below it.
            TextView t = label("➕  H", Color.WHITE);
            int name = (int) t.getLayout().getPrimaryHorizontal(t.length() - 1);
            Bitmap b = draw(t);
            assertEquals("the middle of ➕ and of H", drawn(b, name, b.getWidth()).exactCenterY(), drawn(b, 0, name).exactCenterY(), 1.5f);
        });
    }

    /** Flags and plain glyphs are the font's own, and such a text isn't copied. */
    @Test
    public void flagsAreLeftAlone() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            String flag = "🇫🇷  France  ✓ ♪";
            assertSame(flag, ArrowText.decorate(flag));
            Spanned mixed = (Spanned) ArrowText.decorate("📺  " + flag);
            ReplacementSpan[] icons = mixed.getSpans(0, mixed.length(), ReplacementSpan.class);
            assertEquals("only 📺 is drawn as an icon", 1, icons.length);
            assertEquals("from its start", 0, mixed.getSpanStart(icons[0]));
            assertEquals("to its end", 2, mixed.getSpanEnd(icons[0]));
        });
    }

    /** A channel without a logo: its light icon on the dark tile, as a white logo has, so that it can be seen. */
    @Test
    public void theIconInPlaceOfALogoShowsOnItsTile() {
        Reach.startOnTheMenu();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                ImageView logo = (ImageView) Reach.call(a, "rowLogo");
                ((ImageLoader) Reach.field(a, "images")).load(null, logo, ImageLoader.TILE_PX, MainActivity.kindIcon(false));
                int tile = ((GradientDrawable) logo.getBackground()).getColor().getDefaultColor();
                logo.layout(0, 0, 240, 144);
                Bitmap b = draw(logo);
                int lightest = tile;
                for (int x = 0; x < b.getWidth(); x++) {
                    for (int y = 0; y < b.getHeight(); y++) {
                        int p = b.getPixel(x, y);
                        if (Color.alpha(p) == 255 && Color.luminance(p) > Color.luminance(lightest)) lightest = p;
                    }
                }
                float contrast = (Color.luminance(lightest) + 0.05f) / (Color.luminance(tile) + 0.05f);
                assertTrue("the icon against its tile: " + contrast + " to 1", contrast > 4.5f);
            });
        }
    }
}
