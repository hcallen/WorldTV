package app.worldtv;

import java.util.HashMap;
import java.util.Map;

/**
 * Numbers counted from lists as they were shown, each good only for as long as what is hidden from such a list stays
 * the same: once a stream fails or works again (with Hide streams that failed on), none of them is known any more, and
 * a list tells its number anew when it is loaded. (Until the review of 2026-12-28 a number was taken down by one for
 * each row that left the open list: a station that failed from Recent or a group left it one too high, and one that
 * played again one too low.)
 */
final class FilteredCounts {
    private final Map<String, Integer> counts = new HashMap<>();
    private int countedWith;

    /** @param hidden what tells of a change in what is hidden ({@link Stats#hiddenChanges}); the same number while nothing is hidden */
    Integer get(String key, int hidden) {
        return hidden == countedWith ? counts.get(key) : null;
    }

    void put(String key, int count, int hidden) {
        if (hidden != countedWith) {
            counts.clear();
            countedWith = hidden;
        }
        counts.put(key, count);
    }

    void clear() {
        counts.clear();
    }
}
