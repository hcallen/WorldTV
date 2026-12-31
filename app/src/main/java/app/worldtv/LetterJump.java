package app.worldtv;

import java.util.Arrays;
import java.util.function.IntFunction;

/**
 * Jumping through a list by first letter, as the Roku build does: holding ▲ or ▼ moves row by row for a moment,
 * then one letter at a time until the key is let go, stopping at the ends. In a pop-up list
 * of choices a press of ◀ or ▶ takes one such step too (MainActivity.listPickerJumpLetter). Only lists sorted A to Z offer it (MainActivity.jumpsByLetter, lettersFrom); each step
 * goes to the first row with the next letter.
 */
final class LetterJump {
    /** How long a key is held before it steps by letter, and the time between steps. */
    static final long HOLD_MS = 700, STEP_MS = 250;
    /** What a ▲ or ▼ key down does: move a row as usual, wait for the next step, or step a letter. */
    static final int MOVE = 0, WAIT = 1, STEP = 2;
    /** The letter of names starting with a digit: one stop before A, not one per digit. */
    static final char DIGITS = '#';
    /** Rows without a letter: the folders above a list's channels. */
    static final char NONE = 0;

    private long down = -1, last = -1;

    /**
     * Where a ▲ or ▼ key down is in a hold: before {@link #HOLD_MS} it moves a row, then it steps a letter
     * every {@link #STEP_MS} and waits in between.
     */
    int key(long downTime, long eventTime, int repeat) {
        if (repeat == 0 || downTime != down) {
            down = downTime;
            last = -1;
        }
        if (repeat == 0 || eventTime - downTime < HOLD_MS) return MOVE;
        if (last >= 0 && eventTime - last < STEP_MS) return WAIT;
        last = eventTime;
        return STEP;
    }

    /**
     * The letter a name is listed under, the way lists sort names: leading signs don't count ("_DEEJAY" under
     * D), accents don't either where the menu language sorts them as the plain letter ("Österreich" under O in
     * English), and names starting with a digit are all under {@link #DIGITS}.
     */
    static char letter(String name) {
        return letter(name, null);
    }

    /** The same, with each accented letter's plain letter worked out once per list (folds: the ones so far). */
    private static char letter(String name, java.util.Map<Character, Character> folds) {
        if (name == null) return DIGITS;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (!Character.isLetter(c)) {
                int type = Character.getType(c);
                if (type == Character.DECIMAL_DIGIT_NUMBER || type == Character.OTHER_NUMBER
                        || type == Character.LETTER_NUMBER) return DIGITS;
                continue;
            }
            char u = Character.toUpperCase(c);
            return u < 128 || folds == null ? fold(u) : folds.computeIfAbsent(u, LetterJump::fold);
        }
        return DIGITS;
    }

    private static char fold(char c) {
        if (c < 128) return c;
        String plain = Channel.norm(String.valueOf(c));
        if (plain.length() != 1) return c;
        char base = Character.toUpperCase(plain.charAt(0));
        return base != c && I18n.compare(String.valueOf(c), String.valueOf(base)) == 0 ? base : c;
    }

    /** Whether letter a sorts before letter b in the menu language ({@link #DIGITS} before every letter). */
    static boolean before(char a, char b) {
        if (a == DIGITS || b == DIGITS) return a == DIGITS && b != DIGITS;
        if (a < 128 && b < 128) return a < b;
        return I18n.compare(String.valueOf(a), String.valueOf(b)) < 0;
    }

    /**
     * A list's letters, read once per version of the list: each row's letter, and the letters it has in A–Z
     * order with the first row of each, so a step looks at a few dozen letters, not thousands of rows.
     */
    static final class Index {
        final char[] rows;
        /** The letters in the list, A–Z, and the first row with each. */
        final char[] letters;
        final int[] first;

        /** @param floor rows above the names (folders), without a letter */
        Index(int n, int floor, IntFunction<String> name) {
            rows = new char[n];
            char[] seen = new char[16];
            int[] at = new int[16];
            int count = 0;
            java.util.Map<Character, Character> folds = new java.util.HashMap<>();
            for (int i = Math.max(0, floor); i < n; i++) {
                char c = LetterJump.letter(name.apply(i), folds);
                rows[i] = c;
                // Rows of one letter mostly come together: the last letter seen is checked first.
                if (count > 0 && seen[count - 1] == c) continue;
                int j = count - 2;
                while (j >= 0 && seen[j] != c) j--;
                if (j >= 0) continue;
                if (count == seen.length) {
                    seen = Arrays.copyOf(seen, count * 2);
                    at = Arrays.copyOf(at, count * 2);
                }
                seen[count] = c;
                at[count++] = i;
            }
            // A few dozen letters at most: sorted in place, by the menu language.
            for (int i = 1; i < count; i++) {
                char c = seen[i];
                int r = at[i], j = i - 1;
                while (j >= 0 && before(c, seen[j])) {
                    seen[j + 1] = seen[j];
                    at[j + 1] = at[j];
                    j--;
                }
                seen[j + 1] = c;
                at[j + 1] = r;
            }
            letters = Arrays.copyOf(seen, count);
            first = Arrays.copyOf(at, count);
        }

        int size() {
            return rows.length;
        }

        /** The letter shown for a row. */
        char letter(int row) {
            return row >= 0 && row < rows.length ? rows[row] : NONE;
        }

        /**
         * The row a letter on from row from, in A–Z order: dir 1 the first row with the next letter (the last row
         * after the last letter, when it has that letter), dir -1 the first row with this letter, or from there
         * the first row with the letter before (the folders above, before the first letter). -1 when there is
         * nowhere to go: each step moves on in A–Z order, so a held key stops at the ends even where the list
         * isn't A–Z (Recent, groups), never going back and forth.
         */
        int step(int from, int dir) {
            int n = rows.length;
            if (from < 0 || from >= n) return -1;
            char cur = rows[from];
            int k = place(cur);
            int target;
            if (dir > 0) {
                target = k + 1 < letters.length ? first[k + 1] : rows[n - 1] == cur ? n - 1 : -1;
            } else if (k >= 0 && first[k] < from) {
                target = first[k];
            } else {
                target = k > 0 ? first[k - 1] : rows[0] == NONE ? 0 : -1;
            }
            return target == from ? -1 : target;
        }

        /** Where a row's letter is in the A–Z letters; -1 above them (a folder). */
        private int place(char letter) {
            for (int i = 0; i < letters.length && letter != NONE; i++) if (letters[i] == letter) return i;
            return -1;
        }

        /** The first row with a letter, or with the first letter after it that the list has; its last row else. -1 in an empty list. */
        int rowOf(char letter) {
            for (int i = 0; i < letters.length; i++) if (!before(letters[i], letter)) return first[i];
            return rows.length - 1;
        }

        /**
         * As {@link #step}, in a list that is a part of a longer one (every radio station, loaded in parts): the row
         * to go to, or {@link LetterJump#beyond a letter beyond} what is loaded, to be loaded and gone to.
         *
         * @param before stations come before the ones loaded: the first of them need not be its letter's first
         * @param more   and more after them
         */
        int stepInPart(int from, int dir, boolean before, boolean more) {
            int n = rows.length;
            if (from < 0 || from >= n) return -1;
            char cur = rows[from];
            int k = place(cur);
            if (dir > 0) {
                char next = k + 1 < letters.length || !more ? NONE : LetterJump.next(cur, 1);
                return next == NONE ? step(from, dir) : beyondAt(next);
            }
            if (!before || k < 0) return step(from, dir);
            // The first letter loaded starts before what is loaded. Other letters than A to Z have no place to
            // jump to: there the parts before come as the highlight nears the top.
            if (k == 0) return latin(cur) ? beyondAt(cur) : from > 0 ? 0 : -1;
            // Else the rows above are of an earlier letter: this one's first row here is its first.
            if (first[k] < from) return first[k];
            return k == 1 && latin(letters[0]) ? beyondAt(letters[0]) : first[k - 1];
        }
    }

    /** Whether it is one of A to Z, which every long list has. */
    static boolean latin(char letter) {
        return letter >= 'A' && letter <= 'Z';
    }

    private static int beyondAt(char letter) {
        return -2 - letter;
    }

    /** The letter a {@link Index#stepInPart step} goes to beyond what is loaded, or {@link #NONE} when it is a row (or nowhere). */
    static char beyond(int step) {
        return step <= -2 ? (char) (-2 - step) : NONE;
    }

    /**
     * The next stop of a held key among the letters every long list has, loaded or not: the digits, then A to Z.
     * {@link #NONE} past either end, and from any other letter (those are gone through as they are loaded); after
     * the digits too where the menu language's own letters come before A.
     */
    static char next(char letter, int dir) {
        if (letter == DIGITS) return dir > 0 && !I18n.ownLettersFirst() ? 'A' : NONE;
        if (!latin(letter)) return NONE;
        if (dir > 0) return letter == 'Z' ? NONE : (char) (letter + 1);
        return letter == 'A' ? DIGITS : (char) (letter - 1);
    }
}
