package app.worldtv;

import android.content.SharedPreferences;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Shared by Search & browse and Change station: the country and the genre, one for every country, as TV's category. */
final class RadioBrowse {
    private final SharedPreferences state;
    private String country;

    RadioBrowse(SharedPreferences state) {
        this.state = state;
        country = state.getString("radioCountry", null);
        if ("".equals(country)) country = null;
        leaveGenresPerCountry();
    }

    private static final String GENRE = "radioGenre", PER_COUNTRY = "genre.";

    /**
     * Until 1.4.10 each country kept a genre of its own, so choosing another country changed the genre too; now one
     * goes for all, so the other filters can follow it (owner, 2026-12-20). The country's in use stays.
     */
    private void leaveGenresPerCountry() {
        List<String> old = new ArrayList<>();
        for (String key : state.getAll().keySet()) if (key.startsWith(PER_COUNTRY)) old.add(key);
        if (old.isEmpty()) return;
        String kept = state.getString(PER_COUNTRY + (country == null ? "*" : country), null);
        SharedPreferences.Editor e = state.edit();
        for (String key : old) e.remove(key);
        if (kept != null) e.putString(GENRE, kept);
        e.apply();
    }

    String country() { return country; }
    String genre() { return state.getString(GENRE, null); }

    void country(String code) {
        country = code;
        PrefWrites.putIfChanged(state, "radioCountry", code == null ? "" : code);
    }

    void genre(String key) {
        PrefWrites.putIfChanged(state, GENRE, key);
    }

    void clear() {
        country(null);
        genre(null);
    }

    /** Snapshot the controls on the UI thread before starting a directory request. */
    Query query(String search, String language, boolean prime, boolean added) {
        return new Query(country, genre(), search, language, prime, added);
    }

    static final class Query {
        final String country, genre, search, language;
        /** Only countries in prime time will be shown: more stations worldwide, so that each has some. */
        private final boolean prime;
        /** Only the stations added last: they are one list, which the country and the search are applied to here. */
        private final boolean added;
        private final String normalized;

        Query(String country, String genre, String search, String language, boolean prime, boolean added) {
            this.country = country;
            this.genre = genre;
            this.search = search;
            this.language = language;
            this.prime = prime;
            this.added = added;
            normalized = Channel.norm(search);
        }

        boolean matches(Channel station) {
            if (added && country != null && !country.equals(station.country)) return false;
            if (byName() && !station.searchName().contains(normalized)) return false;
            return genre == null || RadioGenres.matches(station.genreMask, genre);
        }

        /** Whether the search is applied here: the directory searches worldwide only. */
        private boolean byName() {
            return (country != null || added) && !normalized.isEmpty();
        }

        List<Channel> filter(List<Channel> stations) {
            if (!byName() && genre == null && !(added && country != null)) return stations;
            List<Channel> out = new ArrayList<>();
            for (Channel station : stations) if (matches(station)) out.add(station);
            return out;
        }

        /** The same search, country and language with another genre (null: all). */
        Query withGenre(String other) {
            return new Query(country, other, search, language, prime, added);
        }

        /** What the directory is asked for: the genre and a search within a country are applied here. */
        String source() {
            return added ? "a:" : country != null ? "c:" + country : !search.isEmpty() ? "s:" + search : (prime ? "p:" : "l:") + language;
        }

        void load(RadioRepository radio, RadioRepository.PageListener listener) throws IOException {
            load(radio, listener, added -> { });
        }

        /** {@code raw} also gets each page before the genre and name are applied, for the genre counts. */
        void load(RadioRepository radio, RadioRepository.PageListener listener,
                  java.util.function.Consumer<List<Channel>> raw) throws IOException {
            RadioRepository.PageListener page = added -> {
                raw.accept(added);
                List<Channel> left = filter(added);
                // What their names are sorted by is made here, on the thread that reads the directory: the screen's
                // own thread puts each page into its list A to Z, and making 2,000 of them there held it up while
                // something played.
                I18n.sortKeysAhead(left);
                return listener.onPage(left);
            };
            if (added) page.onPage(radio.added());
            else if (country != null) radio.byCountry(country, page);
            else if (!search.isEmpty()) radio.search(search, page);
            else if (prime) page.onPage(radio.widely(language));
            else page.onPage(language.equals("any") ? radio.popular() : radio.byLanguage(language));
        }
    }
}
