package app.worldtv;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;

/**
 * Matching logo tiles (owner, 2026-12-30: "do everything except the short welcome"): a logo that brings a ground of its own has
 * its whole tile in that colour, all white grounds are the light tile's shade, and a channel without a logo has its initials.
 */
public class LogoTileTest {
    private static final int RED = 0xFFC8102E, WHITE = 0xFFFFFFFF, BLUE = 0xFF1144AA;

    /** A picture 40 by 20 in one colour with a drawing in another from (10, 6) to (24, 13). */
    private static int[] card(int ground, int drawing) {
        int[] px = new int[40 * 20];
        Arrays.fill(px, ground);
        for (int y = 6; y <= 13; y++) for (int x = 10; x <= 24; x++) px[y * 40 + x] = drawing;
        return px;
    }

    @Test
    public void aLogoOnItsOwnGroundIsKnownByIt() {
        assertEquals("a red card", RED, LogoShade.ground(card(RED, WHITE), 40, 20));
        assertEquals("a scan", WHITE, LogoShade.ground(card(WHITE, BLUE), 40, 20));
        assertEquals("black", 0xFF000000, LogoShade.ground(card(0xFF000000, WHITE), 40, 20));
        assertEquals("see-through", 0, LogoShade.ground(card(0, BLUE), 40, 20));
        assertEquals("half see-through", 0, LogoShade.ground(card(0x80FFFFFF, BLUE), 40, 20));
        int[] uneven = card(WHITE, BLUE); // as a JPEG has it
        for (int i = 0; i < uneven.length; i += 3) if (uneven[i] == WHITE) uneven[i] = 0xFFF4F6F3;
        assertEquals("nearly even", 0xFFF4F6F3, LogoShade.ground(uneven, 40, 20));
        int[] photo = new int[40 * 20];
        for (int i = 0; i < photo.length; i++) photo[i] = 0xFF000000 | (i * 7919 & 0xFFFFFF);
        assertEquals("a photo", 0, LogoShade.ground(photo, 40, 20));
        int[] half = card(RED, WHITE);
        for (int y = 0; y < 20; y++) for (int x = 6; x < 34; x++) half[y * 40 + x] = BLUE; // red at the ends only
        assertEquals("two colours at the rim", 0, LogoShade.ground(half, 40, 20));
    }

    /** What is around the drawing goes, but for a thin rim: the picture kept on disk is read again and has to tell the same. */
    @Test
    public void theCutLogoStillHasItsGround() {
        int[] px = card(RED, WHITE), box = LogoShade.drawing(px, 40, 20, RED);
        assertArrayEquals(new int[]{8, 4, 19, 12}, box);
        int[] cut = new int[box[2] * box[3]];
        for (int y = 0; y < box[3]; y++) System.arraycopy(px, (box[1] + y) * 40 + box[0], cut, y * box[2], box[2]);
        assertEquals("read again", RED, LogoShade.ground(cut, box[2], box[3]));
        assertArrayEquals("and cut no further", new int[]{0, 0, 19, 12}, LogoShade.drawing(cut, 19, 12, RED));
        int[] plain = new int[40 * 20];
        Arrays.fill(plain, RED);
        assertArrayEquals("nothing on it: the whole picture", new int[]{0, 0, 40, 20}, LogoShade.drawing(plain, 40, 20, RED));
    }

    /** A white ground becomes the light tile's shade and black stays black; done again it is no longer white, so it isn't dimmed twice. */
    @Test
    public void whiteGroundsAreTheLightTilesShade() {
        assertTrue(LogoShade.white(WHITE));
        assertTrue(LogoShade.white(0xFFF4F6F3));
        assertFalse(LogoShade.white(RED));
        assertFalse("the tile's own shade", LogoShade.white(Palette.LOGO_BG));
        int[] px = {WHITE, 0xFF000000, 0};
        LogoShade.onLight(px, WHITE);
        assertArrayEquals(new int[]{Palette.LOGO_BG, 0xFF000000, 0}, px);
        int[] grey = {0xFFECEEF0, WHITE, 0xFF000000};
        LogoShade.onLight(grey, 0xFFECEEF0);
        assertArrayEquals("a ground that is nearly white has the tile's shade too, and nothing is brighter", new int[]{Palette.LOGO_BG, Palette.LOGO_BG, 0xFF000000}, grey);
        assertFalse(LogoShade.white(LogoShade.ground(new int[]{px[0], px[0], px[0], px[0], px[0], px[0], px[0], px[0], px[0]}, 3, 3)));
    }

    @Test
    public void initialsStandForAMissingLogo() {
        assertEquals("DC", LogoShade.initials("Disney Channel"));
        assertEquals("TN", LogoShade.initials("the news"));
        assertEquals("T", LogoShade.initials("Telemundo"));
        assertEquals("a short name in capitals whole", "GSTV", LogoShade.initials("GSTV"));
        assertEquals("a number whole", "50", LogoShade.initials("50 Cent Action"));
        assertEquals("one word with an apostrophe", "WG", LogoShade.initials("Women's Golf"));
        assertEquals("WG", LogoShade.initials("Women\u2019s Golf"));
        assertEquals("L", LogoShade.initials("L'\u00C9quipe"));
        assertEquals("not what is in brackets", "A", LogoShade.initials("Arte (Germany)"));
        assertEquals("\u4E2D", LogoShade.initials("\u4E2D\u56FD"));
        assertEquals("\u0420\u041A", LogoShade.initials("\u0420\u043E\u0441\u0441\u0438\u044F \u043A\u0443\u043B\u044C\u0442\u0443\u0440\u0430"));
        assertEquals("no letters: the icon stands there", "", LogoShade.initials("*** !"));
    }
}
