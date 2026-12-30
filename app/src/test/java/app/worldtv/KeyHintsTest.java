package app.worldtv;

import static app.worldtv.FakeSpanned.EXCLUSIVE;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * Key hints are built anew each time a screen asks for them; written with UiWrites.setIfChanged, the same hint is
 * not drawn again. Each key's keycap is a new span every time, so keycaps must count as alike.
 */
public class KeyHintsTest {
    /** "OK  open" as KeyHints builds it: the key OK in a keycap. */
    private static FakeSpanned hint(String text, int keyEnd) {
        return new FakeSpanned(text).span(new KeyHints.Keycap(new String[0], 0), 0, keyEnd, EXCLUSIVE);
    }

    @Test
    public void theSameHintBuiltAgainIsNotWrittenAgain() {
        assertTrue(UiWrites.same(hint("OK  open", 2), hint("OK  open", 2)));
        FakeSpanned two = new FakeSpanned("OK  open  BACK  close").span(new KeyHints.Keycap(new String[0], 0), 0, 2, EXCLUSIVE)
                .span(new KeyHints.Keycap(new String[0], 0), 10, 14, EXCLUSIVE);
        FakeSpanned twoAgain = new FakeSpanned("OK  open  BACK  close").span(new KeyHints.Keycap(new String[0], 0), 10, 14, EXCLUSIVE)
                .span(new KeyHints.Keycap(new String[0], 0), 0, 2, EXCLUSIVE);
        assertTrue("two keys, made in another order", UiWrites.same(two, twoAgain));
    }

    /** The keys that start a line share a column as wide as the widest, so each has to know them all. */
    @Test
    public void theKeysOfAColumnAreThoseThatStartALine() {
        List<List<String[]>> texts = new ArrayList<>();
        for (String text : new String[]{"OK  ·  open", "OK  open   ·   BACK  close", "Only a remark.", "▲ at the top  ·  go to filters"}) texts.add(KeyHints.parse(text));
        assertArrayEquals("each key on a line of its own", new String[]{"OK", "OK", "BACK", "▲ at the top"}, KeyHints.columnKeys(texts));
    }

    /** "TV/Radio" stays on one line, as all a key does: no space, slash or hyphen in it is a place to break. */
    @Test
    public void whatAKeyDoesHasNoPlaceToBreak() {
        assertEquals("Go\u00A0to\u00A0TV/\u2060Radio-\u2060Schalter", KeyHints.unbroken("Go to TV/Radio-Schalter"));
        assertEquals("打\u2060开\u2060菜\u2060单", KeyHints.unbroken("打开菜单"));
        assertEquals("TV\u00A0メ\u2060ニ\u2060ュ\u2060ー", KeyHints.unbroken("TV メニュー"));
        // Nor between such a letter and a Latin one or a digit beside it.
        assertEquals("WorldTV\u2060を\u2060終\u2060了", KeyHints.unbroken("WorldTVを終了"));
        assertEquals("退\u2060出\u00A0WorldTV", KeyHints.unbroken("退出 WorldTV"));
        assertEquals("메\u2060뉴\u00A0열\u2060기", KeyHints.unbroken("메뉴 열기"));
        // Never between a Thai letter and its marks, or they come apart: ที่ is one letter with two marks, ำ is written into the one before.
        assertEquals("ที่\u2060น", KeyHints.unbroken("ที่น"));
        assertEquals("ทำ", KeyHints.unbroken("ทำ"));
        assertEquals("मेनू\u00A0खोलें", KeyHints.unbroken("मेनू खोलें"));
    }

    /** A setting shown again as it is isn't drawn anew; flipped it is, even in a language where both words are the same. */
    @Test
    public void aSwitchIsDrawnAnewOnlyWhenFlipped() {
        FakeSpanned on = new FakeSpanned("On").span(new SwitchSpan(true), 0, 2, EXCLUSIVE);
        assertTrue(UiWrites.same(on, new FakeSpanned("On").span(new SwitchSpan(true), 0, 2, EXCLUSIVE)));
        assertFalse(UiWrites.same(on, new FakeSpanned("On").span(new SwitchSpan(false), 0, 2, EXCLUSIVE)));
    }

    /** Settings' choices beside each other are drawn anew only when another one is chosen (or named differently). */
    @Test
    public void choicesAreDrawnAnewOnlyWhenAnotherIsChosen() {
        FakeSpanned top = new FakeSpanned("Top").span(new ChoicesSpan(new String[]{"Top", "Bottom"}, 0), 0, 3, EXCLUSIVE);
        assertTrue(UiWrites.same(top, new FakeSpanned("Top").span(new ChoicesSpan(new String[]{"Top", "Bottom"}, 0), 0, 3, EXCLUSIVE)));
        assertFalse(UiWrites.same(top, new FakeSpanned("Top").span(new ChoicesSpan(new String[]{"Top", "Bottom"}, 1), 0, 3, EXCLUSIVE)));
        assertFalse(UiWrites.same(top, new FakeSpanned("Top").span(new ChoicesSpan(new String[]{"Top", "Below"}, 0), 0, 3, EXCLUSIVE)));
    }

    /** Another column is another width: the same words with it have to be drawn anew. */
    @Test
    public void aHintInAnotherColumnIsAnotherHint() {
        FakeSpanned narrow = new FakeSpanned("OK  open").span(new KeyHints.Keycap(new String[]{"OK", "BACK"}, 0), 0, 2, EXCLUSIVE);
        FakeSpanned again = new FakeSpanned("OK  open").span(new KeyHints.Keycap(new String[]{"OK", "BACK"}, 0), 0, 2, EXCLUSIVE);
        FakeSpanned wide = new FakeSpanned("OK  open").span(new KeyHints.Keycap(new String[]{"OK", "▲ at the top"}, 0), 0, 2, EXCLUSIVE);
        assertTrue(UiWrites.same(narrow, again));
        assertFalse(UiWrites.same(narrow, wide));
        // On Android 9 the span has what the key does too: no longer the same as one of the key alone.
        assertNotEquals(new KeyHints.Keycap(new String[0], 6), new KeyHints.Keycap(new String[0], 0));
        assertEquals(new KeyHints.Keycap(new String[0], 6), new KeyHints.Keycap(new String[0], 6));
    }

    /** A text's keys in brackets, each with what it does, as they are shown; a remark has no brackets. */
    static String shown(String text) {
        List<String> out = new ArrayList<>();
        for (String[] item : KeyHints.parse(text)) out.add((item[0] == null ? "" : "[" + item[0] + "]") + item[1]);
        return String.join(" ", out);
    }

    @Test
    public void keysAreToldFromWhatTheyDo() {
        assertEquals("[OK]Open", shown("OK  ·  open"));
        assertEquals("[OK]Open [BACK]Close", shown("OK  open   ·   BACK  close"));
        assertEquals("[◀ ▶]Switch tab [OK]Select [BACK]Go back", shown("◀ ▶  switch tab  ·  OK  select  ·  BACK  go back"));
        assertEquals("[▲ at the top]Go to filters", shown("▲ at the top  ·  go to filters"));
        assertEquals("a remark, with no key", "Channels added in the last 7 days.", shown("Channels added in the last 7 days."));
    }

    /**
     * What a key does is shown starting with a capital, however its text is written (owner, 2026-12-26: "capitalize
     * the helper text"). Only its first letter; the key itself and the words after stay as they are.
     */
    @Test
    public void whatAKeyDoesStartsWithACapital() {
        assertEquals("[OK]Select [BACK]Cancel", shown("OK  select  ·  BACK  cancel"));
        assertEquals("[OK]Open", shown("OK  ·  open"));
        assertEquals("[◀ ▶ or Hold ▲ ▼]Jump by letter", shown("◀ ▶ or Hold ▲ ▼  jump by letter"));
        assertEquals("[Hold OK]Add or remove from group", shown("Hold OK  ·  add or remove from group"));
        assertEquals("the key's own words stay small", "[▲ at the top]Go to filters", shown("▲ at the top  ·  go to filters"));
        assertEquals("one that has its capital", "[◀]Go to TV", shown("◀  ·  Go to TV"));
        assertEquals("a remark between the keys too", "[OK]Select The list is loading", shown("OK  select   the list is loading"));
        assertEquals("German", "[OK]Öffnen [ZURÜCK]Schließen", shown("OK  öffnen   ·   ZURÜCK  schließen"));
        assertEquals("Greek keeps its accent", "[OK]Άνοιγμα [ΠΙΣΩ]Κλείσιμο", shown("OK  άνοιγμα   ·   ΠΙΣΩ  κλείσιμο"));
        assertEquals("Vietnamese", "[OK]Chọn", shown("OK  chọn"));
        assertEquals("writing without capitals stays", "[OK]选择 [返回]取消", shown("OK  选择  ·  返回  取消"));
        assertEquals("[▲ ▼]स्क्रॉल करें", shown("▲ ▼  स्क्रॉल करें"));
    }

    @Test
    public void aCapitalIsOnlyTheFirstLetters() {
        assertEquals("Once", I18n.capital("once"));
        assertEquals("Juillet", I18n.capital("juillet"));
        assertEquals("Ιούλιος", I18n.capital("ιούλιος"));
        assertEquals("Άνοιγμα", I18n.capital("άνοιγμα"));
        assertEquals("3 times", I18n.capital("3 times"));
        assertEquals("…more", I18n.capital("…more"));
        assertEquals("", I18n.capital(""));
        assertNull(I18n.capital(null));
        String has = "Already";
        assertSame("nothing made anew for one that has it", has, I18n.capital(has));
        // A letter outside the first 65,536 (Deseret's small long I): two chars, one letter.
        assertEquals(new String(Character.toChars(0x10400)) + "x", I18n.capital(new String(Character.toChars(0x10428)) + "x"));
    }

    @Test
    public void anotherHintIsWritten() {
        assertFalse("other words", UiWrites.same(hint("OK  open", 2), hint("OK  play", 2)));
        assertFalse("another key in the cap", UiWrites.same(hint("OK  open", 2), hint("OK  open", 1)));
        assertFalse("the key without its cap", UiWrites.same(hint("OK  open", 2), "OK  open"));
        assertFalse("another kind of span in its place", UiWrites.same(hint("OK  open", 2),
                new FakeSpanned("OK  open").span(new Object(), 0, 2, EXCLUSIVE)));
    }
}
