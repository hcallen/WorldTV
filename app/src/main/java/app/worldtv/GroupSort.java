package app.worldtv;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The order a group's channels are listed in. Each group has its own (GitHub issue 3; owner, 2026-12-18): the
 * order they were put in, which can be changed by hand, A to Z, or by how often or how long they were watched.
 */
final class GroupSort {
    private GroupSort() {
    }

    /** As saved with the group. OWN is the order of the group itself: as added, or as moved since. */
    static final String OWN = "own", A_TO_Z = "az", OFTEN = "often", LONGEST = "longest";
    /** In the order they are offered in. */
    static final List<String> ALL = Arrays.asList(OWN, A_TO_Z, OFTEN, LONGEST);

    /** The order saved, or the group's own when none or one this version doesn't know was. */
    static String of(String saved) {
        return ALL.contains(saved) ? saved : OWN;
    }

    /** Whether it is an order that what is watched changes: the group is listed anew as it is. */
    static boolean byWatching(String sort) {
        return sort.equals(OFTEN) || sort.equals(LONGEST);
    }

    /** What the order is called, for TV or for Radio. */
    static String label(String sort, boolean radio) {
        switch (sort) {
            case A_TO_Z:
                return "A to Z";
            case OFTEN:
                return radio ? "Played most often" : "Watched most often";
            case LONGEST:
                return radio ? "Played longest" : "Watched longest";
            default:
                return "Your own order";
        }
    }

    /**
     * The group's entries in that order, in a new list. By how often or how long: the most first; entries that are
     * level stay A to Z among themselves, so the order never depends on the one they were added in.
     *
     * @param entries in the group's own order
     */
    static List<Channel> sorted(List<Channel> entries, String sort, Stats stats) {
        List<Channel> out = new ArrayList<>(entries);
        if (sort.equals(OWN) || out.size() < 2) return out;
        I18n.sortByName(out);
        if (sort.equals(A_TO_Z)) return out;
        // Looked up once for each entry, not at every comparison.
        long[][] watched = new long[out.size()][];
        Integer[] order = new Integer[out.size()];
        for (int i = 0; i < order.length; i++) {
            Channel c = out.get(i);
            order[i] = i;
            watched[i] = sort.equals(OFTEN) ? new long[]{stats.timesWatched(c), stats.timeWatched(c)}
                    : new long[]{stats.timeWatched(c), 0};
        }
        // Watched as often: the one watched longer first. A stable sort: what is still level stays A to Z.
        Arrays.sort(order, (a, b) -> watched[a][0] != watched[b][0] ? Long.compare(watched[b][0], watched[a][0])
                : Long.compare(watched[b][1], watched[a][1]));
        List<Channel> byName = new ArrayList<>(out);
        for (int i = 0; i < order.length; i++) out.set(i, byName.get(order[i]));
        return out;
    }
}
