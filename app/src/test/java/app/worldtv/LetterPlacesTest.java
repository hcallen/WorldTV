package app.worldtv;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

/**
 * A held ▲ or ▼ in the list of all the radio stations, of which only parts are loaded (owner, 2026-12-28: "see if the
 * letter jump can work smoothly for radio when all stations are present"): within what is loaded it goes to a row,
 * beyond it to a letter whose part is then loaded. Until then every part on the way was loaded, over a minute to Z.
 */
public class LetterPlacesTest {
    @Before
    public void english() {
        I18n.set("en");
    }

    /** A list of names: so many under each of these letters, in this order. */
    private static LetterJump.Index list(String letters, int each) {
        List<String> names = new ArrayList<>();
        for (char c : letters.toCharArray()) for (int i = 0; i < each; i++) names.add(c == '#' ? "10" + i + " FM" : c + " station " + i);
        return new LetterJump.Index(names.size(), 0, names::get);
    }

    private static char beyond(int step) {
        return LetterJump.beyond(step);
    }

    @Test
    public void downThroughWhatIsLoadedThenOnToTheNextLetter() {
        LetterJump.Index l = list("#ABC", 10); // the start of all the stations; C goes on in the next part
        assertEquals("A's first row", 10, l.stepInPart(3, 1, false, true));
        assertEquals(20, l.stepInPart(10, 1, false, true));
        assertEquals("C is the last letter loaded but its first row is there", 30, l.stepInPart(25, 1, false, true));
        assertEquals("from C on, D isn't loaded: a letter, not a row", 'D', beyond(l.stepInPart(30, 1, false, true)));
        assertEquals('D', beyond(l.stepInPart(39, 1, false, true)));
        assertEquals("with nothing more to load it stops at the last row, as in any list", 39, l.stepInPart(30, 1, false, false));
        assertEquals(-1, l.stepInPart(39, 1, false, false));
        assertEquals("a row is no letter beyond", LetterJump.NONE, beyond(30));
        assertEquals("nor is nowhere", LetterJump.NONE, beyond(-1));
    }

    @Test
    public void upThroughWhatIsLoadedThenBackToALettersStart() {
        LetterJump.Index l = list("MNO", 10); // after a jump to N: the end of M above it
        assertEquals("N's first row is its first: M is above it", 10, l.stepInPart(15, -1, true, true));
        assertEquals("from N's first row, M's start isn't loaded", 'M', beyond(l.stepInPart(10, -1, true, true)));
        assertEquals("nor from within M", 'M', beyond(l.stepInPart(5, -1, true, true)));
        assertEquals('M', beyond(l.stepInPart(0, -1, true, true)));
        assertEquals("O's first row, then N's", 20, l.stepInPart(25, -1, true, true));
        assertEquals(10, l.stepInPart(20, -1, true, true));
        // The same rows with nothing before them: M's first row is the list's first.
        assertEquals(0, l.stepInPart(5, -1, false, true));
        assertEquals(0, l.stepInPart(10, -1, false, true));
        assertEquals(-1, l.stepInPart(0, -1, false, true));
    }

    /** Names in other letters are at the directory's end, where there is no letter to jump to: they come part by part. */
    @Test
    public void otherLettersAreGoneThroughAsTheyLoad() {
        List<String> names = new ArrayList<>();
        for (String start : new String[]{"Zoo", "Дом", "Радио"}) for (int i = 0; i < 5; i++) names.add(start + " " + i);
        LetterJump.Index l = new LetterJump.Index(names.size(), 0, names::get);
        assertEquals(5, l.stepInPart(0, 1, true, true));
        assertEquals(10, l.stepInPart(5, 1, true, true));
        assertEquals("the last row, where the next part comes", 14, l.stepInPart(10, 1, true, true));
        assertEquals("Z's start is before these", 'Z', beyond(l.stepInPart(5, -1, true, true)));
        List<String> cyrillic = names.subList(5, 15);
        LetterJump.Index later = new LetterJump.Index(cyrillic.size(), 0, cyrillic::get);
        assertEquals("up to the top, where the part before comes", 0, later.stepInPart(3, -1, true, true));
        assertEquals(-1, later.stepInPart(0, -1, true, true));
    }

    @Test
    public void aHeldKeyGoesThroughTheLettersBeyondWhatIsLoaded() {
        assertEquals('A', LetterJump.next(LetterJump.DIGITS, 1));
        assertEquals('B', LetterJump.next('A', 1));
        assertEquals('Z', LetterJump.next('Y', 1));
        assertEquals("it stays on Z", LetterJump.NONE, LetterJump.next('Z', 1));
        assertEquals('Y', LetterJump.next('Z', -1));
        assertEquals("before A, the names with a digit in front", LetterJump.DIGITS, LetterJump.next('A', -1));
        assertEquals(LetterJump.NONE, LetterJump.next(LetterJump.DIGITS, -1));
        assertEquals(LetterJump.NONE, LetterJump.next('Д', 1));
        // Menus in Greek, where Greek names come before A: AllStationsDeviceTest (this computer sorts them after Z).
    }

    @Test
    public void whereALetterIsInAList() {
        LetterJump.Index l = list("KMN", 4);
        assertEquals(4, l.rowOf('M'));
        assertEquals("none under L: the first after it", 4, l.rowOf('L'));
        assertEquals(0, l.rowOf('A'));
        assertEquals("none after it: the last row", 11, l.rowOf('P'));
        assertEquals(-1, new LetterJump.Index(0, 0, i -> "").rowOf('A'));
    }

    /** The name at every 2,000th place tells which part of the directory a letter starts in. */
    @Test
    public void theMarksTellWhichPartALetterStartsIn() {
        List<String> marks = Arrays.asList("\tBrass Band Radio", "113 Alt", "97 Rock", "Andes FM", "Blue Hits", "Cello", "City 89", "Dance",
                "Écoute", "Folk", "Galaxy", "Kiss", "Penedo", "R2 Chill", "Radio Blake", "Radio Morning", "Radio Uganda", "Rock Bayern", "Sky", "Zoo", "中廣", "辽宁");
        assertEquals("A starts among the last digits", 2, RadioRepository.partFor(marks, 'A'));
        assertEquals(3, RadioRepository.partFor(marks, 'B'));
        assertEquals(4, RadioRepository.partFor(marks, 'C'));
        assertEquals("the last part that starts with a C", 6, RadioRepository.partFor(marks, 'D'));
        assertEquals(7, RadioRepository.partFor(marks, 'E'));
        assertEquals("É is under E", 8, RadioRepository.partFor(marks, 'F'));
        assertEquals("no part starts with H, I or J: where G's does", 10, RadioRepository.partFor(marks, 'H'));
        assertEquals(10, RadioRepository.partFor(marks, 'K'));
        assertEquals("R starts in the part that starts with a P", 12, RadioRepository.partFor(marks, 'R'));
        assertEquals("S after five parts of R", 17, RadioRepository.partFor(marks, 'S'));
        assertEquals(18, RadioRepository.partFor(marks, 'Z'));
        assertEquals("the digits are the start", 0, RadioRepository.partFor(marks, LetterJump.DIGITS));
        assertEquals(0, RadioRepository.partFor(new ArrayList<>(), 'M'));
    }

    /**
     * The directory has names with a sign in front after Z too, among the other alphabets ("[", "~", a star): such a
     * mark is no start of the list, and no letter is looked for there (found by the review of 2026-12-28: one of them
     * took every letter to the directory's end).
     */
    @Test
    public void aSignAfterTheLettersIsNoStart() {
        List<String> marks = Arrays.asList(" Dark Radio", "97 Rock", "Andes FM", "Cello", "Kiss", "Sky", "Zoo", "[Bracket] FM", "~Tilde", "\u2605 Star", "\u4e2d\u5ee3", "\uD83C\uDFB5 Notes");
        assertEquals("A among the last digits", 1, RadioRepository.partFor(marks, 'A'));
        assertEquals(2, RadioRepository.partFor(marks, 'C'));
        assertEquals(3, RadioRepository.partFor(marks, 'D'));
        assertEquals(4, RadioRepository.partFor(marks, 'M'));
        assertEquals(5, RadioRepository.partFor(marks, 'Z'));
        // One in between the letters (a server that sorts its signs elsewhere) is no start either.
        assertEquals(2, RadioRepository.partFor(Arrays.asList("1 FM", "Andes", "Blue", "(Radio) One", "Sky"), 'C'));
    }
}
