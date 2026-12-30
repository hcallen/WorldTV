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
 * The companion website goes together with the app's new look (owner, 2026-12-29): slate surfaces, ice accents, teal for
 * radio. Each colour is named once.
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

    /** The colours of the owner's new look (2026-12-29), written out here: a change to the app's shows up as well. */
    @Test
    public void itsColoursAreTheAppsSlateAndIce() {
        Map<String, String> vars = variables();
        String[][] colours = {{"--bg", "#0A0C0F"}, {"--panel", "#10141A"}, {"--card", "#161B21"}, {"--card2", "#222A35"},
                {"--line", "#2A323D"}, {"--text", "#F2F4F5"}, {"--muted", "#98A2AE"}, {"--acc", "#74BEFF"}, {"--ice", "#A3D4FF"},
                {"--btn", "#2469B0"}};
        for (String[] colour : colours) assertEquals(colour[0], colour[1], vars.get(colour[0]));
        for (String page : new String[]{PAGE, CompanionPage.offHtml()}) {
            assertTrue("the browser's own bar", page.contains("<meta name='theme-color' content='#0A0C0F'>"));
            assertTrue("the arrow of a list of choices", page.contains("stroke='%2398A2AE'"));
        }
    }

    /** No gold or amber, radio's colour until 2026-12-29, in either page: no colour that is mostly red and green. */
    @Test
    public void noGoldIsLeft() {
        for (String page : new String[]{PAGE, CompanionPage.offHtml()}) {
            Matcher m = Pattern.compile("(?:#|%23)([0-9A-Fa-f]{6})\\b").matcher(page);
            int seen = 0;
            while (m.find()) {
                int c = Integer.parseInt(m.group(1), 16), r = c >> 16, g = c >> 8 & 0xFF, b = c & 0xFF;
                seen++;
                assertFalse(m.group() + " is a gold", r > b + 40 && g > b + 40);
            }
            assertTrue("colours found: " + seen, seen > 15);
        }
    }

    /** TV and radio in the charts are the app's Stats' colours, in the bars and in the words under them. */
    @Test
    public void theChartsHaveTheColoursOfTheAppsStats() {
        assertTrue("the bars", PAGE.contains("'linear-gradient(to top,#4A9FE3 '+100*a/(a+b)+'%,#5CC9B5 0)'"));
        assertEquals("color:#4A9FE3", style(".reading span:first-of-type"));
        assertEquals("color:#5CC9B5", style(".reading span:last-of-type"));
    }

    /** As in the app: the open entry shaded with an ice bar at its left, its text white, and a thin edge at the menu's right. */
    @Test
    public void theMenuAndSwitchesLookLikeTheApps() {
        String on = style("nav a.on");
        assertTrue(on, on.contains("var(--acc)") && on.contains("0/3px ") && on.endsWith("var(--card2)"));
        assertFalse(on, on.contains("color:"));
        assertTrue("an entry's text", style("nav a").contains(";color:var(--text)"));
        assertTrue("the menu's edge", style("aside").contains("box-shadow:1px 0 var(--line)"));
        assertTrue("a card's edge", style(".card").contains("box-shadow:0 0 0 1px var(--edge)"));
        assertEquals("a switch that is on", "background:var(--btn)", style("input[type=checkbox].sw:checked"));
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
            assertEquals(var + " is written only in :root", 2, STYLES.split(Pattern.quote(var.getValue()), -1).length);
            assertTrue(var.getKey() + " is used", STYLES.contains("var(" + var.getKey() + ")"));
        }
        // No other colour is written out: every one in the styles is a variable's, but for TV's and radio's in the charts.
        Matcher written = Pattern.compile("#[0-9A-Fa-f]{6}\\b").matcher(STYLES);
        while (written.find()) {
            assertTrue(written.group() + " has no name", vars.containsValue(written.group())
                    || written.group().equals("#4A9FE3") || written.group().equals("#5CC9B5"));
        }
        Matcher used = Pattern.compile("var\\((--[a-z0-9]+)\\)").matcher(STYLES);
        while (used.find()) assertTrue(used.group(1) + " is set", vars.containsKey(used.group(1)));
        assertFalse("a colour's name was left in the page", Pattern.compile("[A-Z]+_COLOR|[A-Z]#").matcher(PAGE).find());
    }

    /** 4.5 is WCAG's mark for small text. */
    @Test
    public void everyTextStandsOutOnWhatItIsWrittenOn() {
        String[][] pairs = {{"--text", "--bg"}, {"--text", "--panel"}, {"--text", "--card"}, {"--text", "--card2"}, {"--text", "--field"},
                {"--muted", "--bg"}, {"--muted", "--panel"}, {"--muted", "--card"}, {"--muted", "--inset"},
                {"--ice", "--bg"}, {"--ice", "--card"}, {"--ice", "--inset"}, {"#4A9FE3", "--card"}, {"#5CC9B5", "--card"},
                {"--text", "--btn"}, {"--text", "--ink"}, {"--soft", "--bg"}, {"--bad", "--card"}, {"--bad", "--inset"}};
        for (String[] pair : pairs) {
            double contrast = PaletteTest.contrast(colour(pair[0]), colour(pair[1]));
            assertTrue(pair[0] + " on " + pair[1] + ": " + contrast, contrast >= 4.5);
        }
    }

    /** @param name a variable's, or a colour written out */
    private static int colour(String name) {
        return 0xFF000000 | Integer.parseInt((name.startsWith("#") ? name : variables().get(name)).substring(1), 16);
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
