package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The slate of the TV's pages and panels, its ice and teal, and what is read on them (owner, 2026-12-29). */
public class PaletteTest {
    /** Each surface is a step lighter than the one it lies on: the page, the menu, a card, Settings' sections, the open entry, the highlight. */
    @Test
    public void theSurfacesGetLighterStepByStep() {
        int[] steps = {Palette.BG, Palette.MENU, Palette.PANEL, Palette.PANEL2, Palette.FOCUS_FILL, Palette.FOCUS_EDGE};
        for (int i = 1; i < steps.length; i++) {
            assertTrue(Palette.css(steps[i]) + " over " + Palette.css(steps[i - 1]), contrast(steps[i], steps[i - 1]) >= 1.04 && luminance(steps[i]) > luminance(steps[i - 1]));
        }
        assertTrue("the highlighted row against the page around it", contrast(Palette.FOCUS_FILL, Palette.BG) >= 1.4);
        assertTrue("the sections beside the menu", luminance(Palette.POPUP) > luminance(Palette.MENU));
    }

    /** Slate, not blue: its blue is over its red, but only by a little. */
    @Test
    public void theSurfacesAreSlate() {
        for (int c : new int[]{Palette.BG, Palette.MENU, Palette.PANEL, Palette.POPUP, Palette.PANEL2, Palette.FOCUS_FILL}) {
            int over = (c & 0xFF) - (c >> 16 & 0xFF);
            assertTrue(Palette.css(c), over >= 4 && over <= 30);
        }
    }

    /** 4.5 is WCAG's mark for small text, 7 its stricter one. */
    @Test
    public void textAndIconsStandOutOnEverySurface() {
        for (int c : new int[]{Palette.BG, Palette.MENU, Palette.PANEL, Palette.POPUP, Palette.PANEL2, Palette.FOCUS_FILL}) {
            assertTrue("text on " + Palette.css(c), contrast(Palette.TEXT, c) >= 7);
            assertTrue("a value on " + Palette.css(c), contrast(Palette.VALUE, c) >= 7);
            assertTrue("small text on " + Palette.css(c), contrast(Palette.MUTED, c) >= 4.5);
        }
        assertTrue("on the chosen pill", contrast(Palette.TEXT, Palette.PILL_ON) >= 4.5);
    }

    /** TV and radio are told apart in the charts, and both from the card they are on. */
    @Test
    public void tvAndRadioAreToldApart() {
        assertTrue("TV on a card", contrast(Palette.TV, Palette.PANEL) >= 4.5);
        assertTrue("radio on a card", contrast(Palette.RADIO, Palette.PANEL) >= 4.5);
        assertTrue("radio is teal: more green than blue", (Palette.RADIO >> 8 & 0xFF) > (Palette.RADIO & 0xFF));
        assertTrue("TV is blue: more blue than green", (Palette.TV & 0xFF) > (Palette.TV >> 8 & 0xFF) + 40);
    }

    /** A switch's knob against it, on and off, and the switch that is off against a setting, highlighted or not. */
    @Test
    public void aSwitchStandsOut() {
        assertTrue("on: its knob", contrast(Palette.TEXT, Palette.PILL_ON) >= 4.5);
        assertTrue("off: its knob", contrast(Palette.TEXT, Palette.FOCUS_EDGE) >= 4.5);
        assertTrue("off, on a card", contrast(Palette.FOCUS_EDGE, Palette.PANEL) >= 2);
        assertTrue("off, highlighted", contrast(Palette.FOCUS_EDGE, Palette.FOCUS_FILL) >= 1.6);
    }

    /** Owner (2026-12-30): "the blue pop-ups is too blue, just put them back": slate, a step lighter than the page, their highlight too. */
    @Test
    public void popUpsAreSlate() {
        for (int c : new int[]{Palette.POPUP, Palette.FOCUS_FILL}) assertTrue(Palette.css(c), (c & 0xFF) - (c >> 16 & 0xFF) <= 24);
        assertTrue("against the page", luminance(Palette.POPUP) > luminance(Palette.BG));
        assertTrue("its highlight", contrast(Palette.FOCUS_FILL, Palette.POPUP) >= 1.2);
    }

    /** What is written on the highlight reads as well as elsewhere, from its brightest end to its last, and on a pop-up's. */
    @Test
    public void wordsStandOutOnTheHighlight() {
        for (int c : new int[]{Palette.GLOW, Palette.GLOW_MID, Palette.GLOW_END, Palette.FOCUS_FILL}) {
            for (int words : new int[]{Palette.TEXT, Palette.GLOW_NOTE, Palette.GLOW_VALUE}) {
                assertTrue(Palette.css(words) + " on " + Palette.css(c), contrast(words, c) >= 4.5);
            }
        }
    }

    /** Full screen's words on the fade under them, over the brightest picture there can be. */
    @Test
    public void theInfoReadsOverAWhitePicture() {
        for (int fade : new int[]{Palette.INFO_NAME, Palette.INFO_LOW}) {
            assertTrue(Palette.css(fade), contrast(Palette.TEXT, Palette.over(fade, 0xFFFFFFFF)) >= 4.5);
        }
    }

    /** Nothing of the screen behind a pop-up shows between its words. */
    @Test
    public void popUpsAreOpaque() {
        assertEquals(0xFF, Palette.POPUP >>> 24);
    }

    /** WCAG's contrast ratio between two opaque colours: 1 (the same) to 21 (black and white). */
    static double contrast(int a, int b) {
        double la = luminance(a), lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static double luminance(int c) {
        double[] weight = {0.0722, 0.7152, 0.2126};
        double sum = 0;
        for (int i = 0; i < 3; i++) {
            double v = (c >> 8 * i & 0xFF) / 255.0;
            sum += weight[i] * (v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4));
        }
        return sum;
    }
}
