package app.worldtv;

import org.junit.After;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

/** The TV channels come A to Z in the menu language's order; stations land in the genres their tags name. */
public class ListOrderTest {
    @After
    public void english() {
        I18n.set("en");
    }

    private static Channel channel(String id, String name, String country) {
        Channel c = Fakes.channel(id, name);
        c.country = country;
        return c;
    }

    @Test
    public void theChannelsAreInTheMenuLanguagesOrderBeforeTheyAreShown() {
        I18n.set("en");
        TvRepository.Catalog catalog = new TvRepository.Catalog();
        // In the order a plain comparison of the letters' codes gives ("_" before "a", "É" after "z").
        for (String[] c : new String[][]{{"d.fr", "_Deejay", "FR"}, {"a.fr", "alpha", "FR"}, {"z.de", "Zeta", "DE"},
                {"e.fr", "Écran", "FR"}}) {
            catalog.all.add(channel(c[0], c[1], c[2]));
        }
        TvRepository.Data d = TvRepository.arrange(catalog);
        // Leading symbols and accents don't count, nor does case.
        assertEquals(Arrays.asList("alpha", "_Deejay", "Écran", "Zeta"), Fakes.names(d.all));
        assertEquals("a country's channels too", Arrays.asList("alpha", "_Deejay", "Écran"), Fakes.names(d.byCountry.get("FR")));
    }

    @Test
    public void theChannelsAreSortedAgainInAnotherMenuLanguage() {
        // Spanish keeps Ñ a letter of its own, after N; English files it under N.
        I18n.set("es");
        TvRepository.Catalog catalog = new TvRepository.Catalog();
        for (String name : new String[]{"Oro", "Ñandú", "Nube"}) catalog.all.add(channel(name, name, "ES"));
        assertEquals(Arrays.asList("Nube", "Ñandú", "Oro"), Fakes.names(TvRepository.arrange(catalog).all));
        I18n.set("en");
        TvRepository.Catalog again = new TvRepository.Catalog();
        for (String name : new String[]{"Oro", "Ñandú", "Nube"}) again.all.add(channel(name, name, "ES"));
        assertEquals(Arrays.asList("Ñandú", "Nube", "Oro"), Fakes.names(TvRepository.arrange(again).all));
    }

    private static boolean in(String tags, String genre) {
        return RadioGenres.matches(RadioGenres.classify(tags), genre);
    }

    /** A name's place in a list is that of its first letter or number, in any script: what is in front doesn't count. */
    @Test
    public void aNameIsSortedFromItsFirstLetterOrNumber() {
        assertEquals("Deejay", I18n.fromFirstLetter("_Deejay"));
        assertEquals("1 Hits", I18n.fromFirstLetter("  #1 Hits"));
        assertEquals("Ñandú ★", I18n.fromFirstLetter("★ Ñandú ★"));
        assertEquals("العربية)", I18n.fromFirstLetter("(العربية)"));
        assertEquals("字幕", I18n.fromFirstLetter("【字幕"));
        assertEquals("a half and a roman eight are numbers", "½ Ⅷ", I18n.fromFirstLetter("- ½ Ⅷ"));
        assertEquals("a letter beyond the first 65,536 characters", "\uD835\uDD38 TV", I18n.fromFirstLetter("\uD83C\uDF0D \uD835\uDD38 TV"));
        assertEquals("only symbols", "", I18n.fromFirstLetter("!!! ♫"));
        assertEquals("", I18n.fromFirstLetter(""));
        String plain = "Arte";
        assertSame("nothing in front: the name itself, no copy", plain, I18n.fromFirstLetter(plain));
        // Every character by itself, against what counts as a letter or number in a pattern.
        java.util.regex.Pattern symbol = java.util.regex.Pattern.compile("[^\\p{L}\\p{N}]");
        for (int c = 0; c < 0x20000; c++) {
            if (c >= 0xD800 && c <= 0xDFFF) continue; // halves of a pair, never by themselves in a name
            String one = new String(Character.toChars(c));
            assertEquals("U+" + Integer.toHexString(c), symbol.matcher(one).matches() ? "x" : one + "x", I18n.fromFirstLetter(one + "x"));
        }
    }

    @Test
    public void genreWordsInsideOtherWordsDontCount() {
        assertFalse("a state's name", in("alaska,news", "reggae"));
        assertFalse(in("nebraska", "reggae"));
        assertFalse("música popular", in("popular,folk", "pop"));
        assertFalse(in("music therapy", "hiphop"));
        assertFalse(in("paraphrase", "hiphop"));
        assertTrue("trap is hip-hop, as it was before", in("trap", "hiphop"));
        assertTrue(in("latin trap", "hiphop"));
        assertTrue("its own joined words too", in("trapsoul", "hiphop"));
        assertTrue("rap at the end of a joined word", in("deutschrap,news", "hiphop"));
        assertTrue(in("frenchrap", "hiphop"));
        assertTrue(in("rap", "hiphop"));
        assertTrue("and at the start of one", in("rapper", "hiphop"));
        // The genres themselves, also as part of a longer tag.
        assertTrue(in("ska", "reggae"));
        assertTrue(in("ska punk", "reggae"));
        assertTrue(in("pop", "pop"));
        assertTrue(in("k-pop", "pop"));
        assertTrue(in("synthpop,80s", "pop"));
        assertTrue(in("pop rock", "pop"));
        assertTrue(in("hip hop", "hiphop"));
        assertTrue(in("rap,hits", "hiphop"));
        assertTrue(in("gangsta rap", "hiphop"));
        assertTrue("stems still count", in("Symphonic", "classical"));
        assertTrue(in("1980s", "80s"));
        assertTrue(in("classicrock", "rock"));
    }
}
