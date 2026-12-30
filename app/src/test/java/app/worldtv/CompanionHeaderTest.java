package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The website's header shows the TV's whole model and address line ("Google AOSP TV on x86 · 192.168.1.20"):
 * no style that reaches that line, on its own element or inherited from the header around it, keeps it on one
 * line or cuts it off, at any width (the phone layout's @media rules included).
 */
public class CompanionHeaderTest {
    /** One element of the page: its tag, id and classes. */
    private record Element(String tag, String id, List<String> classes) {
        boolean matches(String compound) {
            Matcher part = Pattern.compile("([#.]?)([A-Za-z0-9_-]+|\\*)").matcher(compound);
            boolean any = false;
            while (part.find()) {
                any = true;
                String kind = part.group(1), name = part.group(2);
                boolean ok = kind.equals("#") ? name.equals(id)
                        : kind.equals(".") ? classes.contains(name)
                        : name.equals("*") || name.equals(tag);
                if (!ok) return false;
            }
            return any;
        }
    }

    /** The element with this id and the elements around it, outermost first, read from the page itself. */
    private static List<Element> pathTo(String id) {
        String html = CompanionPage.html();
        int at = html.indexOf("id='" + id + "'");
        assertTrue(id + " is on the page", at > 0);
        List<Element> open = new ArrayList<>();
        Matcher tag = Pattern.compile("<(/?)([a-z0-9]+)([^>]*)>").matcher(html.substring(html.indexOf("<body"), at + 1));
        while (tag.find()) {
            String name = tag.group(2), attrs = tag.group(3);
            if (tag.group(1).equals("/")) {
                for (int i = open.size() - 1; i >= 0; i--) if (open.get(i).tag().equals(name)) { open.subList(i, open.size()).clear(); break; }
            } else if (!attrs.endsWith("/") && !name.equals("img") && !name.equals("input") && !name.equals("br") && !name.equals("meta")) {
                Matcher idm = Pattern.compile("id='([^']*)'").matcher(attrs);
                Matcher cls = Pattern.compile("class='([^']*)'").matcher(attrs);
                open.add(new Element(name, idm.find() ? idm.group(1) : "",
                        cls.find() ? List.of(cls.group(1).split(" ")) : List.of()));
            }
        }
        // The last tag read is the one carrying the id (cut just after its first character, so it's open).
        if (open.isEmpty() || !open.get(open.size() - 1).id().equals(id)) {
            Matcher last = Pattern.compile("<([a-z0-9]+)[^<]*$").matcher(html.substring(0, at));
            assertTrue(last.find());
            open.add(new Element(last.group(1), id, List.of()));
        }
        return open;
    }

    /** Whether a selector such as ".brand>div small" picks the last element of path. */
    private static boolean selects(String selector, List<Element> path) {
        String[] parts = selector.trim().replace(">", " > ").trim().split("\\s+");
        int el = path.size() - 1;
        if (!path.get(el).matches(parts[parts.length - 1].replaceAll(":[a-z-]+(\\(.*\\))?", ""))) return false;
        for (int p = parts.length - 2; p >= 0; p--) {
            boolean child = parts[p].equals(">");
            if (child) p--;
            String compound = parts[p].replaceAll(":[a-z-]+(\\(.*\\))?", "");
            if (child) {
                if (--el < 0 || !path.get(el).matches(compound)) return false;
            } else {
                do { if (--el < 0) return false; } while (!path.get(el).matches(compound));
            }
        }
        return true;
    }

    /** Every style rule's selector and body, inside @media blocks too. */
    private static List<String[]> rules() {
        String html = CompanionPage.html();
        String css = html.substring(html.indexOf("<style>") + 7, html.indexOf("</style>"));
        css = css.replaceAll("@media[^{]*\\{", "");
        List<String[]> out = new ArrayList<>();
        Matcher rule = Pattern.compile("([^{}]+)\\{([^{}]*)\\}").matcher(css);
        while (rule.find()) out.add(new String[]{rule.group(1).trim(), rule.group(2)});
        return out;
    }

    @Test
    public void theModelAndAddressLineIsNeverCutOff() {
        List<Element> path = pathTo("tvModel");
        assertTrue("the line sits in the TV's tile", path.stream().anyMatch(e -> e.classes().contains("tv")));
        int reaching = 0;
        for (String[] rule : rules()) {
            for (int depth = path.size(); depth >= 1; depth--) {
                List<Element> upTo = path.subList(0, depth);
                boolean onIt = depth == path.size();
                for (String selector : rule[0].split(",")) {
                    if (!selects(selector, upTo)) continue;
                    reaching++;
                    String body = rule[1].replace(" ", "");
                    // white-space is inherited, so a nowrap on the header around the line keeps it on one line too.
                    assertFalse(selector + " keeps the line from wrapping", body.contains("white-space:nowrap") || body.contains("white-space:pre;"));
                    if (onIt) {
                        assertFalse(selector + " cuts the line off with …", body.contains("text-overflow:ellipsis"));
                        assertFalse(selector + " hides what doesn't fit", body.contains("overflow:hidden") || body.contains("-webkit-line-clamp"));
                    }
                }
            }
        }
        assertTrue("the test found the line's own style rules", reaching >= 3);
    }

    /** Owner (2026-12-29): the logo and the browser tab's icon were too dark and small: the bare lines, and the app's blue. */
    @Test
    public void theLogoIsItsLinesAndTheTabsIconIsBlue() {
        for (String page : new String[]{CompanionPage.html(), CompanionPage.offHtml()}) {
            assertFalse("a mark was left unfilled", page.contains("LOGO_SVG") || page.contains("FAVICON"));
            assertTrue("no logo", page.contains("<svg class='logo'") && page.contains(LogoDrawable.GLOBE));
            assertFalse("the dark tile is shown", page.contains("<img"));
            Matcher icon = Pattern.compile("<link rel='icon' type='image/svg\\+xml' href='data:image/svg\\+xml,([^' ]+)'>").matcher(page);
            assertTrue("no icon for the tab", icon.find());
            String svg = java.net.URLDecoder.decode(icon.group(1).replace("+", "%2B"), java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(svg, svg.startsWith("<svg ") && svg.endsWith("</svg>") && svg.contains("fill=\"#2469B0\""));
        }
    }

    /** Owner (2026-12-29): a picture of a TV beside the TV's name said nothing: the tile is its words and the dot of Connected. */
    @Test
    public void theTvsTileHasNoIcon() {
        String html = CompanionPage.html();
        Matcher tile = Pattern.compile("<div class='tv'>(.*?)<nav ", Pattern.DOTALL).matcher(html);
        assertTrue("the TV's tile isn't above the menu", tile.find());
        assertTrue(tile.group(1), tile.group(1).contains("id='tvName'") && tile.group(1).contains("id='tvModel'"));
        assertEquals("the dot is all there is beside the words", "<i class='dot'></i>",
                String.join("", Pattern.compile("<(i|svg|img)\\b[^>]*>([^<]*)</\\1>").matcher(tile.group(1)).results()
                        .map(java.util.regex.MatchResult::group).toList()));
        assertFalse("the browser is sent an icon the page never shows", html.contains("\"📺\":"));
    }

    @Test
    public void theSelectorMatcherFindsTheLinesOwnRule() {
        List<Element> path = pathTo("tvModel");
        assertTrue(selects(".tv span", path));
        assertTrue(selects("aside .tv>span", path));
        assertFalse(selects("aside>span", path));
        assertFalse(selects("nav a", path));
    }

    /** The choices beside each other had the file chooser's name too, and its spacing: they sat low in their box (2026-12-29). */
    @Test
    public void noTwoPartsShareAStyleName() {
        Matcher rule = Pattern.compile("(?m)^\\.([\\w-]+)\\{").matcher(CompanionPage.html());
        List<String> names = new ArrayList<>();
        while (rule.find()) {
            assertFalse("." + rule.group(1) + " is there twice", names.contains(rule.group(1)));
            names.add(rule.group(1));
        }
        assertTrue("the choices' and the file chooser's: " + names, names.contains("opts") && names.contains("pick"));
    }

    /** Squeezed to half the row by the rule for a setting's text, they ran out of their card on a narrow window (review, 2026-12-29). */
    @Test
    public void theChoicesKeepTheirWidthAndGoUnderTheirNameWhereThereIsNoRoom() {
        String page = CompanionPage.html();
        int text = page.indexOf(".set>div{flex:1"), choices = page.indexOf(".set>.opts{flex:none");
        assertTrue("the setting's text rule comes first: " + text + ", " + choices, text >= 0 && choices > text);
        assertTrue("no room for them below", page.contains(".set.wide{flex-wrap:wrap}") && page.contains("'set one wide'"));
    }

    /** A length in pixels out of a rule of the page: the first number after this in the rule's body. */
    private static int px(String selector, String what) {
        for (String[] rule : rules()) {
            if (!rule[0].equals(selector)) continue;
            Matcher m = Pattern.compile("(?:^|;)" + what + "(\\d+)px").matcher(rule[1]);
            if (m.find()) return Integer.parseInt(m.group(1));
        }
        throw new AssertionError(selector + " has no " + what);
    }

    /** Owner (2026-12-30): "fix the logo on the website so it lines up properly with the left pane": centered over the menu's icons, its name over their names. */
    @Test
    public void theLogoLinesUpWithTheMenuUnderIt() {
        int edge = px("nav a", "border:") + px("nav a", "padding:\\d+px "), icon = px("nav a i", "font-style:normal;width:");
        int left = px(".brand", ".*padding-left:"), logo = px(".brand .logo", "width:");
        assertEquals("the logo's middle", 2 * edge + icon, 2 * left + logo);
        assertEquals("where the names start", edge + icon + px("nav a", ".*;gap:"), left + logo + px(".brand", ".*;gap:"));
    }

    /** Owner (2026-12-30): the pages' titles have their icons, as on the TV, and what to add is chosen as every other choice is. */
    @Test
    public void titlesHaveTheirIconsAndWhatToAddIsTwoTiles() {
        String page = CompanionPage.html();
        List<String> titles = Pattern.compile("<h1[^>]*>(.*?)</h1>").matcher(page).results().map(m -> m.group(1)).toList();
        assertEquals(List.of("<i>➕</i>Add channels", "<i>📊</i>Stats", "<i id='setIcon'></i><span id='setTitle'></span>", "<i>🩺</i>Diagnostics"), titles);
        assertTrue("a section of the settings has its own", page.contains("put($('setIcon'),s.icon)"));
        Matcher kinds = Pattern.compile("<div class='opts kind' role='radiogroup' aria-label='[^']+'>(.*?)</div>").matcher(page);
        assertTrue("what to add isn't a row of choices", kinds.find());
        assertEquals(2, kinds.group(1).split("<input type='radio' name='kind'", -1).length - 1);
    }
}
