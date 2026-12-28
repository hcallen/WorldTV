package app.worldtv;

import java.util.Locale;

/** Classify each directory record on the download thread, before the list reaches the UI. */
final class RadioGenres {
    /** Radio genre buckets: key, label, then tag fragments that belong to it. */
    static final String[][] RADIO_GENRES = {
            {"news", "News", "news"},
            {"talk", "Talk", "talk", "podcast", "comedy"},
            {"sports", "Sports", "sport", "football", "soccer"},
            {"pop", "Pop", "pop"},
            {"hits", "Hits & top 40", "hits", "top 40", "top40", "chart", "contemporary"},
            {"rock", "Rock", "rock", "alternative", "indie", "grunge"},
            {"metal", "Metal", "metal"},
            {"country", "Country music", "country", "bluegrass", "americana"},
            {"oldies", "Oldies & classics", "oldies", "50s", "60s", "70s", "classic hits", "golden"},
            {"80s", "80s", "80s", "80er"},
            {"90s", "90s", "90s", "90er"},
            {"dance", "Dance & electronic", "dance", "electronic", "edm", "house", "techno", "trance", "dubstep", "electro"},
            {"hiphop", "Hip-hop & rap", "hip hop", "hiphop", "hip-hop", "rap", "trap"},
            {"rnb", "R&B & soul", "r&b", "rnb", "soul", "funk", "motown"},
            {"jazz", "Jazz", "jazz", "swing", "big band"},
            {"blues", "Blues", "blues"},
            {"classical", "Classical", "classical", "opera", "baroque", "symphon"},
            {"latin", "Latin", "latin", "salsa", "bachata", "reggaeton", "cumbia", "tejano", "mexican", "banda", "merengue"},
            {"reggae", "Reggae", "reggae", "dancehall", "ska"},
            {"christian", "Christian & gospel", "christian", "gospel", "worship", "catholic", "praise", "religio"},
            {"chill", "Chill & lounge", "chill", "lounge", "ambient", "relax", "easy listening", "smooth"},
            {"world", "World & folk", "world", "folk", "celtic", "african", "traditional"},
            {"kids", "Kids", "kids", "children"},
    };

    /** Fragments that count only at the start of a word: "ska punk", not "alaska"; "trapsoul", not "strap". */
    private static final java.util.List<String> WORD_START = java.util.Arrays.asList("ska", "trap");
    /** Fragments that count only at the end of a word: "k-pop" and "synthpop", not "popular". */
    private static final java.util.List<String> WORD_END = java.util.Collections.singletonList("pop");
    /**
     * Fragments that count at either end of a word, not in its middle: "rapper", "deutschrap" and "trap", not
     * "therapy" or "paraphrase".
     */
    private static final java.util.List<String> WORD_EDGE = java.util.Collections.singletonList("rap");

    /**
     * What the directory is asked for so that every station of a genre comes: it finds the tags that hold a text, so a
     * fragment that holds another one ("electronic", "electro") finds nothing more. None for a genre there isn't.
     */
    static java.util.List<String> searches(String key) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String[] genre : RADIO_GENRES) {
            if (!genre[0].equals(key)) continue;
            java.util.List<String> all = java.util.Arrays.asList(genre).subList(2, genre.length);
            for (String one : all) if (all.stream().noneMatch(other -> !other.equals(one) && one.contains(other))) out.add(one);
        }
        return out;
    }

    static int classify(String tags) {
        if (tags.isEmpty()) return 0;
        String lower = tags.toLowerCase(Locale.ROOT);
        int mask = 0;
        // No fragment contains a comma, so matches cannot cross tag boundaries.
        for (int i = 0; i < RADIO_GENRES.length; i++) {
            String[] genre = RADIO_GENRES[i];
            for (int j = 2; j < genre.length; j++) {
                if (has(lower, genre[j])) {
                    mask |= 1 << i;
                    break;
                }
            }
        }
        return mask;
    }

    /** Whether the tags hold the fragment, where it may be in a word (see WORD_START, WORD_END and WORD_EDGE). */
    private static boolean has(String tags, String fragment) {
        boolean start = WORD_START.contains(fragment), end = WORD_END.contains(fragment), edge = WORD_EDGE.contains(fragment);
        for (int at = tags.indexOf(fragment); at >= 0; at = tags.indexOf(fragment, at + 1)) {
            int after = at + fragment.length();
            boolean atStart = at == 0 || !Character.isLetter(tags.charAt(at - 1));
            boolean atEnd = after == tags.length() || !Character.isLetter(tags.charAt(after));
            if (start && !atStart || end && !atEnd || edge && !atStart && !atEnd) continue;
            return true;
        }
        return false;
    }

    /** Each matching station counts once in every genre it belongs to. */
    static int[] count(Iterable<Channel> stations) {
        int[] counts = new int[RADIO_GENRES.length];
        for (Channel station : stations) countInto(counts, station);
        return counts;
    }

    /** Adds one station to {@code counts} without allocating a filtered list. */
    static void countInto(int[] counts, Channel station) {
        for (int mask = station.genreMask; mask != 0; mask &= mask - 1) {
            counts[Integer.numberOfTrailingZeros(mask)]++;
        }
    }

    static boolean matches(int mask, String key) {
        if (key.isEmpty()) return mask == 0;
        while (mask != 0) {
            if (RADIO_GENRES[Integer.numberOfTrailingZeros(mask)][0].equals(key)) return true;
            mask &= mask - 1;
        }
        return false;
    }
}
