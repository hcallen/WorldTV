package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.function.IntBinaryOperator;

/** The colour the radio page glows in (owner, 2026-12-29): that of the station's picture or the album art. */
public class StageGlowTest {
    private static final int WHITE = 0xFFFFFFFF, BLACK = 0xFF000000;

    private static int glow(IntBinaryOperator picture) {
        return LogoShade.glow(200, 200, picture);
    }

    private static int red(int c) {
        return c >> 16 & 0xFF;
    }

    private static int green(int c) {
        return c >> 8 & 0xFF;
    }

    private static int blue(int c) {
        return c & 0xFF;
    }

    @Test
    public void aLogosOwnColourCountsNotItsWhiteLetters() {
        // Two thirds white on green, as a station's logo: the average would be a pale grey-green.
        assertEquals(0xFF339900, glow((x, y) -> x % 3 == 0 ? 0xFF339900 : WHITE));
    }

    @Test
    public void theColourThatThereIsMostOfWins() {
        int glow = glow((x, y) -> x < 140 ? 0xFFA02020 : 0xFF2020A0);
        assertTrue(Integer.toHexString(glow), red(glow) > 2 * blue(glow));
        glow = glow((x, y) -> x < 60 ? 0xFFA02020 : 0xFF2020A0);
        assertTrue(Integer.toHexString(glow), blue(glow) > 2 * red(glow));
    }

    @Test
    public void blackAndWhiteHaveNone() {
        assertEquals(0, glow((x, y) -> x < 100 ? BLACK : WHITE));
        assertEquals("a grey photograph", 0, glow((x, y) -> 0xFF000000 | (x + 20) << 16 | (x + 25) << 8 | (x + 30)));
        assertEquals("nothing drawn", 0, glow((x, y) -> 0x10FF0000));
        assertEquals("a speck of colour", 0, glow((x, y) -> x < 10 && y < 10 ? 0xFFFF0000 : WHITE));
    }

    /** White words are read on it, and a dark cover still glows. */
    @Test
    public void itIsNeitherBrightNorBlack() {
        int yellow = glow((x, y) -> 0xFFFFE000);
        assertEquals("the strongest part", 165, red(yellow));
        assertTrue(Integer.toHexString(yellow), green(yellow) < red(yellow) && blue(yellow) == 0);
        int navy = glow((x, y) -> 0xFF000040);
        assertEquals(110, blue(navy));
        assertEquals(0, red(navy));
        assertEquals("opaque", 0xFF, navy >>> 24);
    }

    /** Red is where the circle of hues starts and ends: both sides of it count as one colour. */
    @Test
    public void redsOnBothSidesOfTheCircleAreOneColour() {
        int glow = glow((x, y) -> x < 50 ? 0xFFA00004 : x < 100 ? 0xFFA00400 : x < 160 ? 0xFF2020A0 : WHITE);
        assertTrue(Integer.toHexString(glow), red(glow) > 2 * blue(glow));
    }

    @Test
    public void aPictureOfOnePixelOrNoneIsNoTrouble() {
        assertEquals(0xFF339900, LogoShade.glow(1, 1, (x, y) -> 0xFF339900));
        assertEquals(0, LogoShade.glow(0, 0, (x, y) -> WHITE));
    }
}
