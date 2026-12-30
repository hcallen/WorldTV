package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The companion website has the app's blue for its highlights and buttons, on near-black surfaces and in a layout that are
 * Rewind's website's (owner, 2026-12-17). Each colour is named once.
 */
public class CompanionColoursTest {
    private static final String PAGE = CompanionPage.html(),
            STYLES = PAGE.substring(PAGE.indexOf("<style>"), PAGE.indexOf("</style>"));

    /** The page's CSS variables, as its :root block sets them. */
    private static Map<String, String> variables() {
        Matcher root = Pattern.compile(":root\\{([^}]*)\\}").matcher(STYLES);
        assertTrue("the page has a :root block", root.find());
        Map<String, String> vars = new HashMap<>();
        Matcher v = Pattern.compile("(--[a-z0-9]+):([^;}]+)").matcher(root.group(1));
        while (v.find()) vars.put(v.group(1), v.group(2).trim());
        return vars;
    }

    /** The surfaces and text read off Rewind 1.4.0's website; the highlights and buttons in WorldTV's blues, as on the TV. */
    @Test
    public void itsHighlightsAreTheAppsBlueOnRewindsSurfaces() {
        Map<String, String> vars = variables();
        String[][] colours = {{"--bg", "#0E1012"}, {"--panel", "#0A0C0D"}, {"--card", "#1B1F22"}, {"--card2", "#2A3035"},
                {"--line", "#262C31"}, {"--text", "#F2F4F5"}, {"--muted", "#9AA3A8"}, {"--acc", "#3B82F6"}, {"--btn", "#2563EB"}};
        for (String[] colour : colours) assertEquals(colour[0], colour[1], vars.get(colour[0]));
        assertFalse("Rewind's green is still in the page", PAGE.toUpperCase().contains("5EE37A"));
        assertEquals("the app's highlight and chosen pill", "#3B82F6 #2563EB", Palette.css(Palette.ACCENT) + " " + Palette.css(Palette.PILL_ON));
    }

    /** Owner (2026-12-29): the same lettering as Sidestream's. A setting's name is as bold as the menu's, what it does is not. */
    @Test
    public void theNamesOfTheSettingsAreAsBoldAsTheMenu() {
        assertTrue("the menu", style("nav a").contains("font-weight:700") && style("nav a").contains("font-size:17px"));
        assertTrue("a setting's row", style(".set").contains("font-size:16px"));
        assertTrue("a switch's name", style(".set>div").contains("font-weight:700") && !style(".set>div").contains("var(--muted)"));
        String chosen = style(".set .lbl"); // over a list's: a label, grey elsewhere
        assertTrue(chosen, chosen.contains("font-weight:700") && chosen.contains("font-size:16px") && chosen.contains("color:var(--text)"));
        assertTrue("what a setting does", style(".set p").contains("font-weight:400"));
    }

    /** The declarations of one rule. */
    private static String style(String selector) {
        Matcher rule = Pattern.compile("(?:^|[}\\n>])" + Pattern.quote(selector) + "\\{([^}]*)\\}").matcher(STYLES);
        assertTrue(selector + " has a style", rule.find());
        return rule.group(1);
    }

    @Test
    public void eachColourIsWrittenOnceAndUsedByName() {
        Map<String, String> vars = variables();
        for (Map.Entry<String, String> var : vars.entrySet()) {
            assertEquals(var + " is written only in :root", 2, STYLES.split(var.getValue(), -1).length);
            assertTrue(var.getKey() + " is used", STYLES.contains("var(" + var.getKey() + ")"));
        }
        // No other colour is written out: every one in the styles is a variable's, but for radio's in the charts.
        Matcher written = Pattern.compile("#[0-9A-Fa-f]{6}\\b").matcher(STYLES);
        while (written.find()) {
            assertTrue(written.group() + " has no name", vars.containsValue(written.group())
                    || written.group().equals(Palette.css(Palette.RADIO)));
        }
        Matcher used = Pattern.compile("var\\((--[a-z0-9]+)\\)").matcher(STYLES);
        while (used.find()) assertTrue(used.group(1) + " is set", vars.containsKey(used.group(1)));
        assertFalse("a colour's name was left in the page", Pattern.compile("[A-Z]+_COLOR|[A-Z]#").matcher(PAGE).find());
    }

    /** 4.5 is WCAG's mark for small text. */
    @Test
    public void everyTextStandsOutOnWhatItIsWrittenOn() {
        String[][] pairs = {{"--text", "--bg"}, {"--text", "--panel"}, {"--text", "--card"}, {"--text", "--card2"}, {"--text", "--field"},
                {"--muted", "--bg"}, {"--muted", "--panel"}, {"--muted", "--card"}, {"--acc", "--bg"}, {"--acc", "--card"},
                {"--acc", "--inset"}, {"--text", "--btn"}, {"--bad", "--card"}};
        for (String[] pair : pairs) {
            double contrast = PaletteTest.contrast(colour(pair[0]), colour(pair[1]));
            assertTrue(pair[0] + " on " + pair[1] + ": " + contrast, contrast >= 4.5);
        }
    }

    private static int colour(String name) {
        return 0xFF000000 | Integer.parseInt(variables().get(name).substring(1), 16);
    }

    /** Every kind of element the page's script makes by class has a style, so none is left looking like plain text. */
    @Test
    public void everyClassThePageUsesHasAStyle() {
        Matcher m = Pattern.compile("el\\('[a-z0-9]+',[^;]*?,'([a-z]+)'\\)|class='([a-z]+)'").matcher(PAGE);
        int seen = 0;
        while (m.find()) {
            String name = m.group(1) != null ? m.group(1) : m.group(2);
            seen++;
            if (name.equals("s")) continue; // marks the menu's Settings entries for the script
            assertTrue("." + name + " has no style", Pattern.compile("\\." + name + "\\b").matcher(STYLES).find());
        }
        assertTrue("classes found: " + seen, seen > 30);
    }
}
