package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Owner (2026-12-28): "translate the companion website too". The TV sends the page written in its menu language. */
public class CompanionLanguageTest {
    @After
    public void english() {
        I18n.set("en");
    }

    @Test
    public void thePageIsInTheMenuLanguage() {
        for (String[] want : new String[][]{{"en", "en", "Add channels"}, {"de", "de", "Sender hinzufügen"}, {"el", "el", "Προσθήκη καναλιών"},
                {"ja", "ja", "チャンネルを追加"}, {"zh", "zh-CN", "添加频道"}}) {
            I18n.set(want[0]);
            String page = CompanionPage.html();
            assertTrue(want[0] + ": the page's language", page.contains("<html lang='" + want[1] + "'>"));
            assertTrue(want[0] + ": its script's", page.contains("const LANG='" + want[1] + "'"));
            assertTrue(want[0] + ": the heading", page.contains("</i>" + want[2] + "</h1>"));
            assertFalse(want[0] + ": a text not filled in", page.contains("{{"));
            assertEquals(want[0], want[0].equals("en"), page.contains("Reconnecting to the TV"));
        }
    }

    /** Quotes in a translation mustn't end the script's strings or the page's attributes. */
    @Test
    public void quotesInATranslationAreKeptAsText() {
        I18n.set("fr");
        String page = CompanionPage.html();
        assertTrue("in the script", page.contains("FAILED=\"Cela n\\'a pas fonctionné.\""));
        assertTrue("on the page", page.contains("l&#39;autre TV"));
        assertFalse("a bare quote on the page", page.substring(0, page.indexOf("<script>")).contains("l'autre TV"));
    }

    /** Where the TV shows its address is told by the names its own Settings have. */
    @Test
    public void whereToFindTheAddressIsNamedAsInSettings() {
        I18n.set("es");
        String where = I18n.t("Settings") + " → " + I18n.t("Companion website") + " → " + I18n.t("Open on a phone or computer");
        assertTrue(CompanionPage.html().contains("Consulta <b>" + where.replace("&", "&amp;") + "</b> en el televisor</li>"));
    }

    /** What a button is about to do is asked with each language's own question marks (found 2026-12-31: always an English "?"). */
    @Test
    public void whatAButtonDoesIsAskedAsEachLanguageDoes() {
        for (String[] want : new String[][]{{"en", "%s?"}, {"es", "¿%s?"}, {"fr", "%s ?"}, {"de", "%s?"}, {"el", "%s;"}, {"zh", "%s？"}, {"ja", "%s？"}}) {
            I18n.set(want[0]);
            assertTrue(want[0], CompanionPage.html().contains("confirm(f('" + want[1] + "',r.title))"));
        }
    }

    /** Nothing is left that would stay English: on the page only the app's name, and in the script no sentence. */
    @Test
    public void everyTextOfThePageIsMarkedForTranslation() {
        String page = CompanionPage.TEXT.matcher(CompanionPage.TEMPLATE).replaceAll("");
        int script = page.indexOf("<script>");
        String body = page.substring(page.indexOf("<body>"), script);
        String shown = body.replaceAll("<[^>]*>", " ").replace("WorldTV", "").replaceAll("\\s+", " ");
        assertFalse("English on the page: " + shown, Pattern.compile("\\p{L}").matcher(shown).find());
        Matcher spoken = Pattern.compile("(?:aria-label|placeholder|title|alt)='([^']*\\p{L}[^']*)'").matcher(body.replace("https://…", ""));
        assertFalse(spoken.find() ? "English for screen readers: " + spoken.group(1) : "", spoken.reset().find());
        Matcher said = Pattern.compile("(['\"])([ ·]*[A-Z][a-z]+[ .…'\"][^'\"]*)\\1?").matcher(page.substring(script).replaceAll("(?m)^\\s*//.*$|\\s// .*$", ""));
        StringBuilder left = new StringBuilder();
        while (said.find()) if (!said.group(2).matches("WorldTV.*|Sync with another TV.*|Content.*|Escape.*|Enter'?.*")) left.append(said.group(2)).append('\n');
        assertEquals("English in the script", "", left.toString());
        Matcher joined = Pattern.compile("['\"] [a-z]+ ?['\"]").matcher(page.substring(script)); // n+' of '+m
        assertFalse(joined.find() ? "English joined on: " + joined.group() : "", joined.reset().find());
    }

    /** Owner (2026-12-29): "instructions with steps". Like Sidestream's: they name the TV's menus as the TV does, in its language and in order. */
    @Test
    public void theStepsNameTheTvsMenusInEveryLanguage() {
        try {
            for (String lang : new String[]{"en", "es", "fr", "de", "pt", "it", "zh", "ja", "ko", "hi", "vi", "th", "id", "el"}) {
                I18n.set(lang);
                String page = CompanionPage.html(), off = CompanionPage.offHtml();
                String code = page.substring(page.indexOf("<div id='lock'>"), page.indexOf("<script>"));
                assertEquals(lang, java.util.Arrays.asList(I18n.t("Settings"), I18n.t("Companion website")), bold(code));
                assertEquals(lang, java.util.Arrays.asList(I18n.t("Settings"), I18n.t("Companion website"), I18n.t("Enable the companion website")),
                        bold(off.substring(off.indexOf("<ol>"))));
                assertEquals(lang, 5, off.substring(off.indexOf("<ol>")).split("<li>", -1).length - 1);
            }
        } finally {
            I18n.set("en");
        }
    }

    private static java.util.List<String> bold(String html) {
        java.util.List<String> out = new java.util.ArrayList<>();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("<b>(.*?)</b>").matcher(html);
        while (m.find()) out.add(m.group(1));
        return out;
    }
}
