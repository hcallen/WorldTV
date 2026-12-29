package app.worldtv;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A radio directory of the test's own that answers as radio-browser.info does (the unit tests' and the device tests' alike). */
final class RadioDirectory {
    private final ServerSocket server;
    /** Its address, for a {@link RadioRepository}. */
    final String base;
    /** Its stations, the most popular first. */
    final List<Station> stations = Collections.synchronizedList(new ArrayList<>());
    /** The stations its log says were just added. */
    final List<String> added = Collections.synchronizedList(new ArrayList<>());
    /** What each request for stations asked for. */
    final List<Map<String, String>> asked = Collections.synchronizedList(new ArrayList<>());
    /** The country of each request for one country's stations. */
    final List<String> askedCountries = Collections.synchronizedList(new ArrayList<>());
    /** The countries whose stations it can't give. */
    final Set<String> failing = Collections.synchronizedSet(new HashSet<>());
    volatile boolean unreachable;
    /** The paths of the requests that came while it was {@link #unreachable}. */
    final List<String> refused = Collections.synchronizedList(new ArrayList<>());
    /**
     * Told of a request for stations before it is answered: one that waits here makes a slow directory. A request for
     * one country's stations has that country as "countrycode".
     */
    volatile Slow slow = params -> { };

    /** Run when the list of countries is asked for, before it is answered. */
    volatile Runnable beforeCountries = () -> { };

    interface Slow {
        void before(Map<String, String> params) throws IOException;
    }

    static final class Station {
        final String id, name, tags, language, code;
        /** Where it plays from: two entries of the directory can have the same. */
        String url;
        /** Its country: Germany's unless the test says another. */
        String country = "DE";

        Station(String id, String name, String tags, String language, String code) {
            this.id = id;
            url = "http://s.example/" + id;
            this.name = name;
            this.tags = tags;
            this.language = language;
            this.code = code;
        }

        String json() {
            return "{\"stationuuid\":\"" + id + "\",\"name\":\"" + name + "\",\"url_resolved\":\"" + url
                    + "\",\"countrycode\":\"" + country + "\",\"country\":\"" + named(country) + "\",\"tags\":\"" + tags + "\",\"language\":\"" + language
                    + "\",\"languagecodes\":\"" + code + "\",\"lastcheckok\":1}";
        }
    }

    private static String named(String country) {
        return "DE".equals(country) ? "Germany" : "Country " + country;
    }

    RadioDirectory() throws IOException {
        server = TestServer.start(this::answer, r -> new Thread(r).start());
        base = new java.net.URL("http", server.getInetAddress().getHostAddress(), server.getLocalPort(), "").toString();
    }

    void close() throws IOException {
        server.close();
    }

    Station station(String id, String name, String tags, String language, String code) {
        Station s = new Station(id, name, tags, language, code);
        stations.add(s);
        return s;
    }

    private byte[] answer(TestServer.Request r) throws IOException {
        if (unreachable) {
            refused.add(r.path);
            return TestServer.reply(503, "", "");
        }
        Map<String, String> params = new HashMap<>();
        for (String p : r.path.substring(r.path.indexOf('?') + 1).split("&")) {
            int is = p.indexOf('=');
            if (is > 0) params.put(p.substring(0, is), URLDecoder.decode(p.substring(is + 1), "UTF-8"));
        }
        List<String> out = new ArrayList<>();
        String byCountry = "/json/stations/bycountrycodeexact/";
        if (r.path.startsWith("/json/countries")) {
            beforeCountries.run();
            Map<String, Integer> counts = new LinkedHashMap<>();
            for (Station s : new ArrayList<>(stations)) counts.merge(s.country, 1, Integer::sum);
            for (Map.Entry<String, Integer> c : counts.entrySet()) {
                out.add("{\"name\":\"" + named(c.getKey()) + "\",\"iso_3166_1\":\"" + c.getKey() + "\",\"stationcount\":" + c.getValue() + "}");
            }
        } else if (r.path.startsWith("/json/stations/changed")) {
            for (String id : added) out.add("{\"changeuuid\":\"c" + id + "\",\"stationuuid\":\"" + id + "\",\"source\":\"new\"}");
        } else if (r.path.startsWith("/json/stations/search") || r.path.startsWith(byCountry)) {
            String country = r.path.startsWith(byCountry) ? r.path.substring(byCountry.length(), r.path.indexOf('?')) : null;
            if (country != null) {
                params.put("countrycode", country);
                askedCountries.add(country);
            }
            asked.add(params);
            slow.before(params);
            if (failing.contains(country)) return TestServer.reply(503, "", "");
            List<Station> found = new ArrayList<>();
            for (Station s : new ArrayList<>(stations)) {
                if (country != null && !country.equals(s.country)) continue;
                // As the directory looks: a tag or a language that holds the text.
                if (s.tags.contains(params.getOrDefault("tag", "")) && s.language.contains(params.getOrDefault("language", ""))) found.add(s);
            }
            if ("name".equals(params.get("order"))) {
                found.sort((a, b) -> a.name.compareToIgnoreCase(b.name)); // signs and spaces first, as its database sorts
                if ("true".equals(params.get("reverse"))) Collections.reverse(found);
            }
            int from = Math.min(found.size(), Integer.parseInt(params.getOrDefault("offset", "0")));
            for (Station s : found.subList(from, Math.min(found.size(), from + Integer.parseInt(params.get("limit"))))) out.add(s.json());
        } else return TestServer.reply(404, "", "");
        return TestServer.reply(200, "Content-Type: application/json\r\n", "[" + String.join(",", out) + "]");
    }
}
