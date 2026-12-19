package app.worldtv;

import android.content.SharedPreferences;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Shared by Search & browse and Change station. Keep the selected genre per country. */
final class RadioBrowse {
    private final SharedPreferences state;
    private String country;

    RadioBrowse(SharedPreferences state) {
        this.state = state;
        country = state.getString("radioCountry", null);
        if ("".equals(country)) country = null;
    }

    String country() { return country; }
    private static String genreKey(String country) { return "genre." + (country == null ? "*" : country); }
    String genre() { return genreOf(country); }
    /** The genre kept for a country (null = worldwide), as the globe shows it for the highlighted one. */
    String genreOf(String country) { return state.getString(genreKey(country), null); }

    void country(String code) {
        country = code;
        PrefWrites.putIfChanged(state, "radioCountry", code == null ? "" : code);
    }

    void genre(String key) { genre(country, key); }

    void genre(String country, String key) {
        PrefWrites.putIfChanged(state, genreKey(country), key);
    }

    void clear() {
        genre(null);
        country(null);
        genre(null);
    }

    /** Snapshot the controls on the UI thread before starting a directory request. */
    Query query(String search, String language, boolean prime) {
        return new Query(country, genre(), search, language, prime);
    }

    static final class Query {
        final String country, genre, search, language;
        /** Only countries in prime time will be shown: more stations worldwide, so that each has some. */
        private final boolean prime;
        private final String normalized;

        Query(String country, String genre, String search, String language, boolean prime) {
            this.country = country;
            this.genre = genre;
            this.search = search;
            this.language = language;
            this.prime = prime;
            normalized = Channel.norm(search);
        }

        boolean matches(Channel station) {
            if (country != null && !normalized.isEmpty() && !station.searchName().contains(normalized)) return false;
            return genre == null || RadioGenres.matches(station.genreMask, genre);
        }

        List<Channel> filter(List<Channel> stations) {
            boolean byName = country != null && !normalized.isEmpty();
            if (!byName && genre == null) return stations;
            List<Channel> out = new ArrayList<>();
            for (Channel station : stations) if (matches(station)) out.add(station);
            return out;
        }

        /** The same search, country and language with another genre (null: all). */
        Query withGenre(String other) {
            return new Query(country, other, search, language, prime);
        }

        /** What the directory is asked for: the genre and a search within a country are applied here. */
        String source() {
            return country != null ? "c:" + country : !search.isEmpty() ? "s:" + search : (prime ? "p:" : "l:") + language;
        }

        void load(RadioRepository radio, RadioRepository.PageListener listener) throws IOException {
            load(radio, listener, added -> { });
        }

        /** {@code raw} also gets each page before the genre and name are applied, for the genre counts. */
        void load(RadioRepository radio, RadioRepository.PageListener listener,
                  java.util.function.Consumer<List<Channel>> raw) throws IOException {
            RadioRepository.PageListener page = added -> {
                raw.accept(added);
                return listener.onPage(filter(added));
            };
            if (country != null) radio.byCountry(country, page);
            else if (!search.isEmpty()) radio.search(search, page);
            else if (prime) page.onPage(radio.widely(language));
            else page.onPage(language.equals("any") ? radio.popular() : radio.byLanguage(language));
        }
    }
}
