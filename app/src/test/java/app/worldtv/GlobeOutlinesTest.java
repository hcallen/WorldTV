package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import app.worldtv.GlobeView.Country;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The globe's outlines, as countries.json lists them (see GlobeView.setOutline()): worked out here from the countries'
 * rings, so that the globe, now drawing every country's fill first and then all the outlines in one go, looks as it did
 * drawing them one by one (each filled, then outlined, a later neighbour's fill hiding an earlier one's outline where
 * their simplified borders differ). If the shapes change, this test writes countries.json with its outlines worked
 * out again to build/countries.json, to copy over the asset.
 */
public class GlobeOutlinesTest {

    private static final File ASSET = new File("src/main/assets/countries.json");

    private static String asset() throws Exception {
        return new String(Files.readAllBytes(ASSET.toPath()), StandardCharsets.UTF_8);
    }

    private static List<Country> countries(JSONArray a) throws Exception {
        List<Country> all = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) all.add(GlobeView.country(a.getJSONObject(i)));
        return all;
    }

    /** countries.json's outlines and enclaves are those worked out from its rings. */
    @Test
    public void theOutlinesListedAreUpToDate() throws Exception {
        String text = asset();
        JSONArray a = new JSONArray(text);
        List<Country> all = countries(a);
        Outliner o = new Outliner(all);
        o.run();
        List<String> wrong = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject entry = a.getJSONObject(i);
            Country c = all.get(i);
            String host = c.host == null ? null : c.host.code;
            if (!java.util.Objects.equals(host, entry.optString("e", null))) wrong.add(c.code + " enclave of " + host);
            JSONArray listed = entry.optJSONArray("o");
            List<int[]> want = o.lines.get(c);
            if (!same(want, listed)) wrong.add(c.code + " outline");
        }
        if (!wrong.isEmpty()) {
            File out = new File("build/countries.json");
            Files.write(out.toPath(), written(text, a, all, o).getBytes(StandardCharsets.UTF_8));
            fail("countries.json's outlines are out of date (" + wrong.size() + ": " + wrong.subList(0, Math.min(5, wrong.size()))
                    + "): copy " + out.getAbsolutePath() + " over " + ASSET.getPath());
        }
    }

    /** While the globe shows times, countries with a border between them and another time have another colour, summer and winter. */
    @Test
    public void neighboursWithAnotherTimeHaveAnotherColour() throws Exception {
        Map<String, java.util.Set<String>> at = new HashMap<>(); // the countries at each point of a ring: neighbours share their border's
        Map<String, java.util.Set<String>> inside = new HashMap<>(); // the same for the time zones inside countries, "RU GMT+08:00"
        JSONArray a = new JSONArray(asset()), zoned = new JSONArray(new String(Files.readAllBytes(new File("src/main/assets/timezones.json").toPath()), StandardCharsets.UTF_8));
        Map<String, JSONArray> rings = new HashMap<>();
        for (int i = 0; i < a.length(); i++) {
            String code = a.getJSONObject(i).getString("c");
            rings.put(code, a.getJSONObject(i).getJSONArray("p"));
            for (int r = 0; r < rings.get(code).length(); r++) note(at, rings.get(code).getJSONArray(r), code);
        }
        for (int i = 0; i < zoned.length(); i++) {
            String code = zoned.getJSONObject(i).getString("c");
            JSONArray zones = zoned.getJSONObject(i).getJSONArray("z");
            for (int z = 1; z < zones.length(); z++) {
                JSONArray land = zones.getJSONObject(z).getJSONArray("p");
                for (int r = 0; r < land.length(); r++) {
                    JSONArray own = land.optJSONArray(r);
                    note(inside, own != null ? own : rings.get(code).getJSONArray(land.getInt(r)), code + " " + zones.getJSONObject(z).getString("z"));
                }
            }
        }
        java.util.Set<String> pairs = new java.util.TreeSet<>(), wrong = new java.util.TreeSet<>();
        for (Map.Entry<String, java.util.Set<String>> e : at.entrySet()) {
            java.util.Set<String> there = new java.util.TreeSet<>();
            for (String code : e.getValue()) {
                java.util.Set<String> zones = new java.util.TreeSet<>();
                for (String zone : inside.getOrDefault(e.getKey(), java.util.Collections.emptySet())) if (zone.startsWith(code)) zones.add(zone);
                if (zones.isEmpty() && PrimeTime.zone(code) != null) zones.add(code + " " + PrimeTime.zone(code));
                there.addAll(zones);
            }
            for (String one : there) for (String two : there) if (one.compareTo(two) < 0) pairs.add(one + " " + two);
        }
        for (String pair : new String[]{"AF IR", "IN NP", "IN MM", "CN IN", "ES PT"}) {
            String[] c = pair.split(" ");
            assertTrue(pair, pairs.contains(c[0] + " " + PrimeTime.zone(c[0]) + " " + c[1] + " " + PrimeTime.zone(c[1])));
        }
        assertTrue("China by Vladivostok's zone", pairs.contains("CN Asia/Shanghai RU GMT+10:00"));
        for (String pair : pairs) for (String day : new String[]{"2026-12-19T12:00:00Z", "2026-07-01T12:00:00Z"}) {
            String[] p = pair.split(" ");
            int one = minutes(p[1], day), two = minutes(p[3], day);
            if (one != two && GlobeView.zoneFill(one) == GlobeView.zoneFill(two)) wrong.add(pair + " " + one + " " + two);
        }
        assertEquals(java.util.Collections.emptySet(), wrong);
    }

    private static void note(Map<String, java.util.Set<String>> at, JSONArray ring, String what) throws Exception {
        for (int k = 0; k < ring.length(); k += 2) at.computeIfAbsent(ring.getInt(k) + "," + ring.getInt(k + 1), x -> new java.util.TreeSet<>()).add(what);
    }

    private static int minutes(String zone, String day) {
        return java.util.TimeZone.getTimeZone(zone).getOffset(java.time.Instant.parse(day).toEpochMilli()) / 60_000;
    }

    /** Lesotho (in South Africa), San Marino and the Vatican (in Italy) and Monaco (by France) are drawn over them. */
    @Test
    public void enclavesAreFound() throws Exception {
        Map<String, String> hosts = new HashMap<>();
        JSONArray a = new JSONArray(asset());
        for (int i = 0; i < a.length(); i++) {
            String e = a.getJSONObject(i).optString("e", null);
            if (e != null) hosts.put(a.getJSONObject(i).getString("c"), e);
        }
        Map<String, String> want = new HashMap<>();
        want.put("LS", "ZA");
        want.put("SM", "IT");
        want.put("VA", "IT");
        want.put("MC", "FR");
        assertEquals(want, hosts);
    }

    /**
     * Read back as the globe does, each country's outline runs wherever no country drawn after it covers its rings, and
     * nowhere they do (Germany's borders with its neighbours, where their simplified borders differ, are cut).
     */
    @Test
    public void outlinesLeaveOutWhatLaterCountriesCover() throws Exception {
        JSONArray a = new JSONArray(asset());
        List<Country> all = countries(a);
        Outliner o = new Outliner(all);
        o.run(); // only for coveredBy(); the outlines checked are those read from countries.json
        int shown = 0, hidden = 0;
        for (int ci = 0; ci < all.size(); ci++) {
            Country c = all.get(ci);
            for (int r = 0; r < c.px.length; r++) {
                float[] xs = c.px[r], ys = c.py[r], zs = c.pz[r];
                for (int k = 0; k < xs.length; k++) {
                    int k1 = (k + 1) % xs.length;
                    // A quarter of the way along each edge, and a hair (about 600 m) to either side of it: a later
                    // country covering both sides is over it; one covering neither leaves it showing. (Along a border
                    // they share, a neighbour covers one side, and either one's outline can draw it.)
                    double x = 0.75 * xs[k] + 0.25 * xs[k1], y = 0.75 * ys[k] + 0.25 * ys[k1], z = 0.75 * zs[k] + 0.25 * zs[k1];
                    double nx = ys[k] * zs[k1] - zs[k] * ys[k1], ny = zs[k] * xs[k1] - xs[k] * zs[k1], nz = xs[k] * ys[k1] - ys[k] * xs[k1];
                    double len = Math.sqrt(x * x + y * y + z * z), nlen = Math.sqrt(nx * nx + ny * ny + nz * nz);
                    if (nlen < 1e-12) continue;
                    java.util.Set<Integer> both = null;
                    boolean either = false;
                    for (int side = -1; side <= 1; side += 2) {
                        double px = x / len + side * 1e-4 * nx / nlen, py = y / len + side * 1e-4 * ny / nlen, pz = z / len + side * 1e-4 * nz / nlen;
                        double plen = Math.sqrt(px * px + py * py + pz * pz);
                        java.util.Set<Integer> by = o.coveredBy(ci, px / plen, py / plen, pz / plen);
                        either |= !by.isEmpty();
                        if (both == null) both = by;
                        else both.retainAll(by);
                    }
                    String where = c.code + " ring " + r + " edge " + k + " at " + Math.round(Math.toDegrees(Math.atan2(y, x)) * 100) / 100.0
                            + ", " + Math.round(Math.toDegrees(Math.asin(z / len)) * 100) / 100.0;
                    if (!both.isEmpty()) {
                        hidden++;
                        if (onOutline(c, x, y, z)) fail(where + ": the outline runs under a country drawn after it");
                    } else if (!either) {
                        shown++;
                        if (!onOutline(c, x, y, z)) fail(where + ": the outline is missing");
                    }
                }
            }
        }
        assertTrue(shown + " points shown", shown > 20_000);
        assertTrue(hidden + " points hidden", hidden > 100);
        Country de = null;
        for (Country c : all) if (c.code.equals("DE")) de = c;
        assertNotNull(de);
        int open = 0;
        for (boolean closed : de.oClosed) if (!closed) open++;
        assertTrue("Germany's outline is cut where its neighbours cover it: " + open + " lines", open >= 5);
    }

    /** Whether the point (on one of c's rings) is on c's outline as read back. */
    private static boolean onOutline(Country c, double x, double y, double z) {
        for (int l = 0; l < c.ox.length; l++) {
            float[] xs = c.ox[l], ys = c.oy[l], zs = c.oz[l];
            for (int q = 0, edges = c.oClosed[l] ? xs.length : xs.length - 1; q < edges; q++) {
                int q1 = (q + 1) % xs.length;
                double dx = xs[q1] - xs[q], dy = ys[q1] - ys[q], dz = zs[q1] - zs[q], dd = dx * dx + dy * dy + dz * dz;
                double t = dd < 1e-20 ? 0 : ((x - xs[q]) * dx + (y - ys[q]) * dy + (z - zs[q]) * dz) / dd;
                if (t < -1e-6 || t > 1 + 1e-6) continue;
                double ex = xs[q] + t * dx - x, ey = ys[q] + t * dy - y, ez = zs[q] + t * dz - z;
                if (ex * ex + ey * ey + ez * ez < 1e-12) return true;
            }
        }
        return false;
    }

    /**
     * setOutline() reads the lines back: from along one edge, round the ring's points, to along another, past the
     * ring's first point if need be; a ring listed alone is left out, and one not listed is drawn whole.
     */
    @Test
    public void outlinesAreReadBackAsListed() throws Exception {
        // A ring of four points (as unit vectors) round 10°E 10°N, and a second one.
        JSONObject o = new JSONObject("{\"c\":\"XX\",\"n\":\"X\",\"x\":10,\"y\":10,\"r\":2,\"p\":["
                + "[900,900,1100,900,1100,1100,900,1100],[2000,2000,2100,2000,2100,2100]],"
                + "\"o\":[[0,1,2500,3,5000],[0,3,7500,1,0]]}");
        Country c = GlobeView.country(o);
        assertEquals("two lines, the second ring whole", 3, c.ox.length);
        assertTrue(c.oClosed[0]);
        assertEquals(3, c.ox[0].length);
        // From a quarter along edge 1 (point 1 to 2), through points 2 and 3, to halfway along edge 3 (3 to 0).
        float[][] ring = {c.px[0], c.py[0], c.pz[0]};
        float[][] first = {c.ox[1], c.oy[1], c.oz[1]};
        assertEquals(4, first[0].length);
        for (int d = 0; d < 3; d++) {
            assertEquals(ring[d][1] + 0.25f * (ring[d][2] - ring[d][1]), first[d][0], 1e-6);
            assertEquals(ring[d][2], first[d][1], 0);
            assertEquals(ring[d][3], first[d][2], 0);
            assertEquals(ring[d][3] + 0.5f * (ring[d][0] - ring[d][3]), first[d][3], 1e-6);
        }
        // From three quarters along edge 3, past the first point, to point 1 (the start of edge 1).
        float[][] second = {c.ox[2], c.oy[2], c.oz[2]};
        assertEquals(3, second[0].length);
        for (int d = 0; d < 3; d++) {
            assertEquals(ring[d][3] + 0.75f * (ring[d][0] - ring[d][3]), second[d][0], 1e-6);
            assertEquals(ring[d][0], second[d][1], 0);
            assertEquals(ring[d][1], second[d][2], 0);
        }
        assertTrue(!c.oClosed[1] && !c.oClosed[2]);
        // From halfway along edge 2 all the way round, past the first point, to a quarter along edge 2 again.
        o.put("o", new JSONArray("[[0,2,5000,2,2500]]"));
        c = GlobeView.country(o);
        float[][] round = {c.ox[1], c.oy[1], c.oz[1]};
        assertEquals(6, round[0].length);
        for (int d = 0; d < 3; d++) {
            assertEquals(ring[d][2] + 0.5f * (ring[d][3] - ring[d][2]), round[d][0], 1e-6);
            assertEquals(ring[d][3], round[d][1], 0);
            assertEquals(ring[d][0], round[d][2], 0);
            assertEquals(ring[d][2], round[d][4], 0);
            assertEquals(ring[d][2] + 0.25f * (ring[d][3] - ring[d][2]), round[d][5], 1e-6);
        }
        // A ring listed alone is all covered.
        o.put("o", new JSONArray("[[1]]"));
        c = GlobeView.country(o);
        assertEquals(1, c.ox.length);
        assertEquals(4, c.ox[0].length);
        assertTrue(c.oClosed[0]);
    }

    private static boolean same(List<int[]> want, JSONArray listed) throws Exception {
        if (want == null || want.isEmpty()) return listed == null || listed.length() == 0;
        if (listed == null || listed.length() != want.size()) return false;
        for (int i = 0; i < want.size(); i++) {
            JSONArray l = listed.getJSONArray(i);
            int[] w = want.get(i);
            if (l.length() != w.length) return false;
            for (int j = 0; j < w.length; j++) {
                // Along an edge, a hair either way is the same (rounding can differ from one computer to another).
                int slack = j == 2 || j == 4 ? 2 : 0;
                if (Math.abs(l.getInt(j) - w[j]) > slack) return false;
            }
        }
        return true;
    }

    /** countries.json with each country's "e" (its host, for an enclave) and "o" (its outline) worked out anew. */
    private static String written(String text, JSONArray a, List<Country> all, Outliner o) {
        StringBuilder out = new StringBuilder();
        int depth = 0, start = -1, i = 0, last = 0;
        boolean inString = false;
        for (int p = 0; p < text.length(); p++) {
            char ch = text.charAt(p);
            if (inString) {
                if (ch == '\\') p++;
                else if (ch == '"') inString = false;
                continue;
            }
            if (ch == '"') inString = true;
            else if (ch == '[' || ch == '{') {
                if (ch == '{' && depth == 1) start = p;
                depth++;
            } else if (ch == ']' || ch == '}') {
                depth--;
                if (ch == '}' && depth == 1) {
                    String entry = text.substring(start, p);
                    int cut = entry.indexOf(",\"e\":");
                    if (cut < 0) cut = entry.indexOf(",\"o\":");
                    if (cut >= 0) entry = entry.substring(0, cut);
                    out.append(text, last, start).append(entry);
                    Country c = all.get(i++);
                    if (c.host != null) out.append(",\"e\":\"").append(c.host.code).append('"');
                    List<int[]> lines = o.lines.get(c);
                    if (lines != null && !lines.isEmpty()) {
                        out.append(",\"o\":[");
                        for (int l = 0; l < lines.size(); l++) {
                            if (l > 0) out.append(',');
                            out.append('[');
                            for (int j = 0; j < lines.get(l).length; j++) out.append(j > 0 ? "," : "").append(lines.get(l)[j]);
                            out.append(']');
                        }
                        out.append(']');
                    }
                    out.append('}');
                    last = p + 1;
                }
            }
        }
        return out.append(text.substring(last)).toString();
    }

    /**
     * Where, as a fraction of the way along the chord from p to q, the edge from a to b crosses it (both short arcs of
     * great circles); NaN when they don't cross.
     */
    static double crossing(double px, double py, double pz, double qx, double qy, double qz,
                                   double ax, double ay, double az, double bx, double by, double bz) {
        // The ends of each are on either side of the other's great circle...
        double nx = py * qz - pz * qy, ny = pz * qx - px * qz, nz = px * qy - py * qx;
        if ((nx * ax + ny * ay + nz * az > 0) == (nx * bx + ny * by + nz * bz > 0)) return Double.NaN;
        double mx = ay * bz - az * by, my = az * bx - ax * bz, mz = ax * by - ay * bx;
        double dP = mx * px + my * py + mz * pz, dQ = mx * qx + my * qy + mz * qz;
        if ((dP > 0) == (dQ > 0)) return Double.NaN;
        // ...and they cross here, not on the far side of the globe.
        if ((px + qx) * (ax + bx) + (py + qy) * (ay + by) + (pz + qz) * (az + bz) <= 0) return Double.NaN;
        return dP / (dP - dQ);
    }

    /**
     * Finds enclaves' hosts, and works out what of each country's outline shows (Country.ox…). Drawn one by one in the
     * list's order, each filled then outlined, a later neighbour's fill hid an earlier one's outline wherever their
     * simplified borders differ. Now all the fills are drawn first and then all the outlines in one go, so those parts
     * are cut out of the outlines instead, and the globe looks as it did. Enclaves count as drawn after the country
     * around them (Lesotho after South Africa), which they're drawn over.
     */
    static final class Outliner {
        /** Cells of the globe a degree across, for finding the edges near a point or an edge. */
        private static final int ROUND = 360, DOWN = 180;
        private final List<Country> all;
        /** Each country's place in the drawing order. */
        private final int[] place;
        private final int[] edgeCountry, edgeRing, edgePoint, seen;
        private int seenMark;
        /** Each cell's edges (those whose box, a cell bigger all round, takes it in), and the countries covering its centre. */
        private final int[][] cells = new int[ROUND * DOWN][], covering = new int[ROUND * DOWN][];
        private final int[] cellSize = new int[ROUND * DOWN];
        private final float[][][] lon, lat;
        /** Per country, whether an odd number of its edges has been crossed, as of the mark; and the countries crossed. */
        private final boolean[] odd;
        private final int[] oddMark, crossed;
        private int crossMark, crossedCount;
        private double[] cuts = new double[16];
        private int[] box = new int[64];

        final Map<Country, List<int[]>> lines = new HashMap<>();

        Outliner(List<Country> all) {
            this.all = all;
            int n = all.size(), total = 0;
            for (Country c : all) for (float[] ring : c.px) total += ring.length;
            place = new int[n];
            edgeCountry = new int[total];
            edgeRing = new int[total];
            edgePoint = new int[total];
            seen = new int[total];
            odd = new boolean[n];
            oddMark = new int[n];
            crossed = new int[n];
            lon = new float[n][][];
            lat = new float[n][][];
        }

        void run() {
            int n = all.size(), id = 0;
            for (int ci = 0; ci < n; ci++) {
                Country c = all.get(ci);
                lon[ci] = new float[c.px.length][];
                lat[ci] = new float[c.px.length][];
                for (int r = 0; r < c.px.length; r++) {
                    int m = c.px[r].length;
                    lon[ci][r] = new float[m];
                    lat[ci][r] = new float[m];
                    for (int k = 0; k < m; k++) {
                        lon[ci][r][k] = (float) Math.toDegrees(Math.atan2(c.py[r][k], c.px[r][k]));
                        lat[ci][r][k] = (float) Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, c.pz[r][k]))));
                    }
                    for (int k = 0; k < m; k++, id++) {
                        edgeCountry[id] = ci;
                        edgeRing[id] = r;
                        edgePoint[id] = k;
                        int cn = box(ci, r, k, 1);
                        for (int b = 0; b < cn; b++) {
                            int cell = box[b];
                            if (cells[cell] == null) cells[cell] = new int[16];
                            else if (cellSize[cell] == cells[cell].length) cells[cell] = java.util.Arrays.copyOf(cells[cell], cellSize[cell] * 2);
                            cells[cell][cellSize[cell]++] = id;
                        }
                    }
                }
            }
            coverCentres();
            // Enclaves: countries whose label point another one covers. They're drawn after all the rest.
            for (int ci = 0; ci < n; ci++) {
                Country c = all.get(ci);
                c.host = null;
                coverAt(c.lx, c.ly, c.lz);
                for (int i = 0; i < crossedCount && c.host == null; i++) if (odd[crossed[i]] && crossed[i] != ci) c.host = all.get(crossed[i]);
            }
            int at = 0;
            for (int ci = 0; ci < n; ci++) if (all.get(ci).host == null) place[ci] = at++;
            for (int ci = 0; ci < n; ci++) if (all.get(ci).host != null) place[ci] = at++;
            for (int ci = 0; ci < n; ci++) outline(ci);
        }

        private static double[] centre(int cell) {
            double lo = Math.toRadians(cell % ROUND - 180 + 0.5), la = Math.toRadians(cell / ROUND - 90 + 0.5);
            return new double[]{Math.cos(la) * Math.cos(lo), Math.cos(la) * Math.sin(lo), Math.sin(la)};
        }

        /** Starts counting crossings anew. */
        private void startCrossing() {
            crossMark++;
            crossedCount = 0;
        }

        private void cross(int country) {
            if (oddMark[country] != crossMark) {
                oddMark[country] = crossMark;
                odd[country] = false;
                crossed[crossedCount++] = country;
            }
            odd[country] = !odd[country];
        }

        /** Crosses the countries with an edge in the cell that crosses the arc from p to q (both in or next to it). */
        private void crossAlong(int cell, double[] p, double[] q) {
            int[] here = cells[cell];
            for (int i = 0, size = cellSize[cell]; i < size; i++) {
                int e = here[i];
                float[] dx = all.get(edgeCountry[e]).px[edgeRing[e]], dy = all.get(edgeCountry[e]).py[edgeRing[e]], dz = all.get(edgeCountry[e]).pz[edgeRing[e]];
                int a = edgePoint[e], a1 = (a + 1) % dx.length;
                if (!Double.isNaN(crossing(p[0], p[1], p[2], q[0], q[1], q[2], dx[a], dy[a], dz[a], dx[a1], dy[a1], dz[a1]))) cross(edgeCountry[e]);
            }
        }

        /**
         * Which countries cover each cell's centre: down each column of cells from the north pole (which none covers),
         * a country covers a centre when the way there has crossed an odd number of its edges (its rings don't overlap).
         */
        private void coverCentres() {
            for (int x = 0; x < ROUND; x++) {
                startCrossing();
                double[] from = {0, 0, 1};
                for (int y = DOWN - 1; y >= 0; y--) {
                    int cell = y * ROUND + x;
                    double[] to = centre(cell);
                    crossAlong(cell, from, to);
                    int count = 0;
                    for (int i = 0; i < crossedCount; i++) if (odd[crossed[i]]) count++;
                    if (count > 0) {
                        int[] list = new int[count];
                        for (int i = 0, j = 0; i < crossedCount; i++) if (odd[crossed[i]]) list[j++] = crossed[i];
                        covering[cell] = list;
                    }
                    from = to;
                }
            }
        }

        /** The countries covering the point, a unit vector: those of odd[] among crossed[]. From its cell's centre's. */
        private void coverAt(double x, double y, double z) {
            int column = Math.floorMod((int) Math.floor(Math.toDegrees(Math.atan2(y, x)) + 180), ROUND);
            int row = Math.max(0, Math.min(DOWN - 1, (int) Math.floor(Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, z)))) + 90)));
            int cell = row * ROUND + column;
            startCrossing();
            if (covering[cell] != null) for (int d : covering[cell]) cross(d);
            crossAlong(cell, centre(cell), new double[]{x, y, z});
        }

        /** The cells (into box) of the box round edge k of ring r of country ci, grown by grow cells; how many. */
        private int box(int ci, int r, int k, int grow) {
            float[] lo = lon[ci][r], la = lat[ci][r];
            int k1 = (k + 1) % lo.length;
            double west = Math.min(lo[k], lo[k1]), east = Math.max(lo[k], lo[k1]);
            if (east - west > 180) { // across the date line: from the eastern end, east round to the western one
                double w = east;
                east = west + 360;
                west = w;
            }
            int x0 = (int) Math.floor(west + 180) - grow, x1 = (int) Math.floor(east + 180) + grow;
            int y0 = Math.max(0, (int) Math.floor(Math.min(la[k], la[k1]) + 90) - grow);
            int y1 = Math.min(DOWN - 1, (int) Math.floor(Math.max(la[k], la[k1]) + 90) + grow);
            // Near a pole a cell takes in all the cells round it.
            if (x1 - x0 >= ROUND || y0 == 0 || y1 == DOWN - 1) {
                x0 = 0;
                x1 = ROUND - 1;
            }
            int count = (x1 - x0 + 1) * (y1 - y0 + 1);
            if (box.length < count) box = new int[count];
            int b = 0;
            for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) box[b++] = y * ROUND + Math.floorMod(x, ROUND);
            return b;
        }

        /** Where (as a fraction along it) edge k of ring r of country ci crosses later countries' edges, into cuts; how many, or -1 when none is near. */
        private int cuts(int ci, int r, int k) {
            Country c = all.get(ci);
            float[] xs = c.px[r], ys = c.py[r], zs = c.pz[r];
            int k1 = (k + 1) % xs.length;
            int cn = box(ci, r, k, 0), found = 0;
            boolean near = false;
            seenMark++;
            for (int b = 0; b < cn; b++) {
                int[] here = cells[box[b]];
                for (int i = 0, size = cellSize[box[b]]; i < size; i++) {
                    int e = here[i];
                    if (place[edgeCountry[e]] <= place[ci] || seen[e] == seenMark) continue;
                    seen[e] = seenMark;
                    near = true;
                    Country d = all.get(edgeCountry[e]);
                    float[] dx = d.px[edgeRing[e]], dy = d.py[edgeRing[e]], dz = d.pz[edgeRing[e]];
                    int a = edgePoint[e], a1 = (a + 1) % dx.length;
                    double s = crossing(xs[k], ys[k], zs[k], xs[k1], ys[k1], zs[k1], dx[a], dy[a], dz[a], dx[a1], dy[a1], dz[a1]);
                    if (!(s > 1e-7 && s < 1 - 1e-7)) continue;
                    if (found == cuts.length) cuts = java.util.Arrays.copyOf(cuts, found * 2);
                    cuts[found++] = s;
                }
            }
            if (!near) return -1;
            if (found > 1) java.util.Arrays.sort(cuts, 0, found);
            return found;
        }

        /** Whether a country drawn after ci covers the point, a unit vector. */
        private boolean covered(int ci, double x, double y, double z) {
            return !coveredBy(ci, x, y, z).isEmpty();
        }

        /** The countries drawn after ci that cover the point, a unit vector. */
        private java.util.Set<Integer> coveredBy(int ci, double x, double y, double z) {
            coverAt(x, y, z);
            java.util.Set<Integer> by = new java.util.HashSet<>();
            for (int i = 0; i < crossedCount; i++) if (odd[crossed[i]] && place[crossed[i]] > place[ci]) by.add(crossed[i]);
            return by;
        }

        /** Where (edge, along it) a line of an outline starts or ends. */
        private static final class Line {
            int k0, s0, k1, s1;
            boolean fromStart, toEnd;
        }

        private static int along(double s) {
            return (int) Math.round(s * GlobeView.ALONG);
        }

        /** Works out what of country ci's outline shows, into lines: see GlobeView.setOutline(). */
        private void outline(int ci) {
            Country c = all.get(ci);
            List<int[]> out = new ArrayList<>();
            for (int r = 0; r < c.px.length; r++) {
                float[] px = c.px[r], py = c.py[r], pz = c.pz[r];
                int m = px.length;
                boolean whole = true;
                int status = -1; // whether the edge so far is covered: unknown, no (0) or yes (1)
                List<Line> lines = new ArrayList<>();
                Line line = null;
                for (int k = 0; k < m; k++) {
                    int k1 = (k + 1) % m, found = cuts(ci, r, k);
                    for (int piece = 0; piece <= Math.max(found, 0); piece++) {
                        double a = piece == 0 ? 0 : cuts[piece - 1], b = piece >= found ? 1 : cuts[piece];
                        if (b - a < 1e-9) continue;
                        // No later edge near: the edge goes on as covered or not as it was.
                        if (found >= 0 || status < 0) {
                            double s = (a + b) / 2;
                            double x = px[k] + s * (px[k1] - px[k]), y = py[k] + s * (py[k1] - py[k]), z = pz[k] + s * (pz[k1] - pz[k]);
                            double len = Math.sqrt(x * x + y * y + z * z);
                            status = covered(ci, x / len, y / len, z / len) ? 1 : 0;
                        }
                        if (status == 1) {
                            whole = false;
                            line = null;
                            continue;
                        }
                        if (line == null) {
                            line = new Line();
                            line.fromStart = k == 0 && a == 0;
                            line.k0 = k;
                            line.s0 = along(a);
                            if (line.s0 == GlobeView.ALONG) {
                                line.k0 = k1;
                                line.s0 = 0;
                            }
                            lines.add(line);
                        }
                        line.k1 = k;
                        line.s1 = along(b);
                        line.toEnd = k == m - 1 && b == 1;
                    }
                }
                if (whole) continue;
                // A line through the ring's first point goes on from the last one.
                if (lines.size() > 1 && lines.get(0).fromStart && lines.get(lines.size() - 1).toEnd) {
                    Line first = lines.remove(0), last = lines.get(lines.size() - 1);
                    last.k1 = first.k1;
                    last.s1 = first.s1;
                }
                int kept = 0;
                for (Line l : lines) {
                    if (l.k0 == l.k1 && l.s1 >= l.s0 && l.s1 - l.s0 < 2) continue; // a speck (not a line all round but a bit)
                    out.add(new int[]{r, l.k0, l.s0, l.k1, l.s1});
                    kept++;
                }
                if (kept == 0) out.add(new int[]{r});
            }
            lines.put(c, out);
        }
    }
}
