package app.worldtv;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Multi-view's layouts: where each stream goes, which the arrows reach, and the choices with their icons. */
public class MultiLayoutTest {
    private static final int UP = 0, RIGHT = 1, DOWN = 2, LEFT = 3;

    /** Two streams share the screen in halves: left and right, or top and bottom when one is above the other. */
    @Test
    public void twoStreamsSitSideBySideOrOneAboveTheOther() {
        MultiLayout l = new MultiLayout();
        assertArrayEquals(new int[][]{{0, 0, 960, 1080}, {960, 0, 960, 1080}}, l.rects(1920, 1080, 2));
        l.stack(true);
        assertArrayEquals(new int[][]{{0, 0, 1920, 540}, {0, 540, 1920, 540}}, l.rects(1920, 1080, 2));
        // A height that doesn't halve: the two still fill it, with no line left over.
        assertArrayEquals(new int[][]{{0, 0, 321, 90}, {0, 90, 321, 91}}, l.rects(321, 181, 2));
    }

    /** One above the other is for two streams only: three and four are the same grid whichever way two would sit. */
    @Test
    public void threeAndFourStreamsAreAGridEitherWay() {
        MultiLayout l = new MultiLayout();
        l.stack(true);
        assertArrayEquals(new int[][]{{0, 0, 960, 540}, {960, 0, 960, 540}, {480, 540, 960, 540}}, l.rects(1920, 1080, 3));
        assertArrayEquals(new int[][]{{0, 0, 960, 540}, {960, 0, 960, 540}, {0, 540, 960, 540}, {960, 540, 960, 540}}, l.rects(1920, 1080, 4));
        assertEquals("Grid", l.name(3));
        assertEquals("Grid", l.name(4));
        assertEquals("Vertical", l.name(2));
    }

    /** The arrows go where the other stream is: ▶ ◀ side by side, ▼ ▲ one above the other, and nowhere otherwise. */
    @Test
    public void theArrowsFollowWhereTheStreamsAre() {
        MultiLayout l = new MultiLayout();
        assertEquals(1, l.move(2, 0, RIGHT));
        assertEquals(0, l.move(2, 1, LEFT));
        assertEquals(0, l.move(2, 0, DOWN));
        assertEquals(1, l.move(2, 1, UP));
        l.stack(true);
        assertEquals(1, l.move(2, 0, DOWN));
        assertEquals(0, l.move(2, 1, UP));
        assertEquals(0, l.move(2, 0, RIGHT));
        assertEquals(1, l.move(2, 1, LEFT));
        assertEquals("the edge", 1, l.move(2, 1, DOWN));
        // In a grid of four the arrows are the grid's, as they were.
        assertEquals(2, l.move(4, 0, DOWN));
        assertEquals(1, l.move(4, 0, RIGHT));
    }

    /** Either way a stream's picture is as large: worth the same quality. */
    @Test
    public void aStreamIsWorthTheSameQualityEitherWay() {
        MultiLayout l = new MultiLayout();
        int side = MultiLayout.videoHeight(l.rects(1920, 1080, 2)[0], 1920, 2);
        l.stack(true);
        assertEquals(729, side); // 540 lines shown, and a little over
        assertEquals(side, MultiLayout.videoHeight(l.rects(1920, 1080, 2)[1], 1920, 2));
    }

    /**
     * Captions go by how wide the picture is, not its pane: one above the other, a pane is as wide as the screen but
     * its picture as wide as side by side, so the captions are as large (18, not a whole screen's 26).
     */
    @Test
    public void captionsAreAsLargeEitherWay() {
        MultiLayout l = new MultiLayout();
        assertEquals(960, MultiLayout.pictureWidth(l.rects(1920, 1080, 2)[0]));
        l.stack(true);
        int[] above = l.rects(1920, 1080, 2)[0];
        assertEquals("the pane is the screen's width", 1920, above[2]);
        assertEquals(960, MultiLayout.pictureWidth(above));
        assertEquals(18, MainActivity.captionSize(MultiLayout.pictureWidth(above), 1920));
        // The layouts there were keep their sizes: a pane no wider than its picture goes by its own width.
        assertEquals(960, MultiLayout.pictureWidth(l.rects(1920, 1080, 4)[3]));
        l.select(0);
        assertEquals(1382, MultiLayout.pictureWidth(l.rects(1920, 1080, 4)[0]));
        assertEquals(538, MultiLayout.pictureWidth(l.rects(1920, 1080, 4)[2]));
        assertEquals(538, MultiLayout.pictureWidth(l.rects(1920, 1080, 2)[1]));
    }

    /** Two streams choose between three layouts, more between two. */
    @Test
    public void theChoicesGoByHowManyStreamsThereAre() {
        assertArrayEquals(new String[]{"Side by side", "Vertical", "Focus"}, MultiLayout.choices(2));
        assertArrayEquals(new String[]{"Grid", "Focus"}, MultiLayout.choices(3));
        assertArrayEquals(new String[]{"Grid", "Focus"}, MultiLayout.choices(4));
    }

    /** A choice is taken once: the layout the streams are in already changes nothing. */
    @Test
    public void aChoiceIsTakenAndTheSameOneAgainChangesNothing() {
        MultiLayout l = new MultiLayout();
        assertEquals("Side by side", l.name(2));
        assertFalse(l.choose("Side by side", 2, 1));
        assertTrue(l.choose("Vertical", 2, 1));
        assertEquals("Vertical", l.name(2));
        assertTrue(l.stacked());
        assertFalse(l.focus());
        assertFalse(l.choose("Vertical", 2, 0));

        assertTrue("Focus makes the active stream the large one", l.choose("Focus", 2, 1));
        assertEquals(1, l.largeSlot());
        assertEquals("Focus", l.name(2));
        assertFalse(l.choose("Focus", 2, 0));
        assertEquals("the large one stays", 1, l.largeSlot());
        assertTrue("one above the other is remembered under Focus", l.stacked());

        assertTrue(l.choose("Side by side", 2, 1));
        assertFalse(l.focus());
        assertFalse(l.stacked());
        assertArrayEquals(new int[][]{{0, 0, 960, 1080}, {960, 0, 960, 1080}}, l.rects(1920, 1080, 2));
    }

    /** With three streams, Grid and Focus leave how two would sit as it was: back at two, they sit that way again. */
    @Test
    public void aGridOfThreeKeepsHowTwoWouldSit() {
        MultiLayout l = new MultiLayout();
        l.choose("Vertical", 2, 0);
        assertFalse("three are in a grid already", l.choose("Grid", 3, 2));
        assertTrue(l.choose("Focus", 3, 2));
        assertEquals(2, l.largeSlot());
        assertTrue(l.choose("Grid", 3, 2));
        assertFalse(l.focus());
        assertEquals("Vertical", l.name(2));
    }

    /**
     * Every layout and every place on the screen has an icon of its own that WorldTV can draw, in front of its
     * name: the layouts, the corners of the tiles of readings and where captions go (owner, 2026-12-28: "all of
     * the options that have to do with positions have icons in front of the options").
     */
    @Test
    public void everyLayoutAndPlaceHasAnIconOfItsOwnInFront() {
        List<String> names = new ArrayList<>(Arrays.asList(MultiLayout.choices(2)));
        names.addAll(Arrays.asList(MultiLayout.choices(4)));
        names.addAll(Arrays.asList(StreamHealth.CORNER_NAMES));
        names.addAll(Arrays.asList(MainActivity.CaptionChoice.POSITION.labels));
        Set<String> icons = new HashSet<>(), pictures = new HashSet<>(), distinct = new HashSet<>(names);
        assertEquals("four layouts, four corners and three places for captions", 11, distinct.size());
        for (String name : distinct) {
            String label = MainActivity.choiceLabel(name);
            assertTrue(label, label.endsWith("  " + name));
            String icon = label.substring(0, label.length() - name.length() - 2);
            assertTrue(name + " has a picture: " + icon, Icons.find(icon, 0) >= 0 && Icons.end(icon, 0) == icon.length());
            assertTrue(name + " shares " + icon, icons.add(icon));
            assertTrue(name + " is drawn as another is", pictures.add(Icons.TABLE[Icons.find(icon, 0)][1] + " " + Icons.TABLE[Icons.find(icon, 0)][2]));
        }
        assertEquals(MainActivity.CHOICE_ICONS.length, icons.size()); // and no icon is kept for a choice that isn't offered
        assertEquals("a choice without an icon is its name alone", "Off", MainActivity.choiceLabel("Off"));
        assertEquals("a size is no place", "100%", MainActivity.choiceLabel("100%"));
    }
}
