package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNotNull;

import org.json.JSONArray;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Where the globe's arrows lead, on the real map (assets/countries.json). */
public class GlobeArrowsTest {

    private static final int UP = 0, RIGHT = 1, DOWN = 2, LEFT = 3;
    private static final String[] ARROWS = {"▲", "▶", "▼", "◀"};
    private static List<GlobeView.Country> map;
    private static final Map<String, GlobeView.Country> byCode = new HashMap<>();

    @BeforeClass
    public static void loadTheMap() throws Exception {
        JSONArray a = new JSONArray(new String(Files.readAllBytes(new File("src/main/assets/countries.json").toPath()), StandardCharsets.UTF_8));
        map = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) map.add(GlobeView.country(a.getJSONObject(i)));
        for (GlobeView.Country c : map) byCode.put(c.code, c);
        assertEquals("countries on the map", 246, map.size());
    }

    /** Every country lit, as when every one has channels. */
    private static void lightAll() {
        for (GlobeView.Country c : map) c.group = new Group(Group.COUNTRY, c.code, c.code, 0);
    }

    private static void hop(String from, int dir, String to) {
        GlobeView.Country next = GlobeView.next(map, byCode.get(from), dir);
        assertNotNull(from + " " + ARROWS[dir] + " leads nowhere", next);
        assertEquals(byCode.get(from).name + " " + ARROWS[dir] + " led to " + next.name, to, next.code);
    }

    /** A big neighbour is reached where its land lies beside the country shown, though its centre lies far off. */
    @Test
    public void bigNeighboursAreWhereTheirLandIs() {
        lightAll();
        hop("MN", UP, "RU"); // not Sweden, beyond Russia: Russia's centre is far west, in Europe
        hop("JP", UP, "RU"); // not Mongolia, behind Russia's Far East
        hop("KG", RIGHT, "CN"); // not Mongolia, beyond China
        hop("PK", RIGHT, "IN"); // not Nepal, beyond India
        hop("CH", UP, "DE"); // not Luxembourg, off to the side
        hop("ES", UP, "FR"); // not Jersey, beyond France
    }

    /** The country right beside comes before a speck of land beyond it or off to the side. */
    @Test
    public void neighboursComeBeforeSpecksOfLand() {
        lightAll();
        hop("IE", RIGHT, "GB"); // not the Isle of Man
        hop("TW", RIGHT, "JP"); // not the Northern Marianas, far out in the Pacific
        hop("TL", LEFT, "ID"); // not Christmas Island, beyond Indonesia
        hop("BY", DOWN, "UA"); // not Moldova, beyond Ukraine
        hop("SK", RIGHT, "UA"); // not Moldova, beyond Ukraine
    }

    /** A hop goes the arrow's way: the globe turns towards the next country's centre, which lies that way. */
    @Test
    public void hopsFollowTheArrow() {
        lightAll();
        hop("AZ", UP, "RU"); // not Georgia, 60° off to the left
        hop("TH", DOWN, "ID"); // not Cambodia, 50° off to the left
        hop("RO", UP, "BY"); // not Moldova, 54° off to the right
        hop("GI", LEFT, "PT"); // though Portugal lies 57° off: straight that way is only Antigua, across the ocean
    }

    /** ▼ from New Zealand reaches Antarctica, whose centre lies on the other side of the pole. */
    @Test
    public void downFromNewZealandIsAntarctica() {
        lightAll();
        hop("NZ", DOWN, "AQ"); // its land lies right below; before, its centre, south of Africa, ruled it out
    }

    /** Pressing the same arrow again never leads back to where it started. */
    @Test
    public void theSameArrowNeverComesBack() {
        lightAll();
        for (GlobeView.Country c : map) {
            for (int dir = 0; dir < 4; dir++) {
                GlobeView.Country next = GlobeView.next(map, c, dir);
                if (next == null) continue;
                assertNotSame(c.name + " " + ARROWS[dir] + " " + next.name + " " + ARROWS[dir], c, GlobeView.next(map, next, dir));
            }
        }
    }

    /** The arrows lead to every lit country, with all lit and with every other one dark; dark ones are never chosen. */
    @Test
    public void theArrowsReachEveryLitCountry() {
        lightAll();
        assertEquals("[]", unreached().toString());
        for (int i = 0; i < map.size(); i++) if (i % 2 == 1) map.get(i).group = null;
        assertEquals("[]", unreached().toString());
        for (int i = 0; i < map.size(); i++) if (i % 3 == 0) map.get(i).group = null;
        assertEquals("[]", unreached().toString());
    }

    /** The lit countries no arrows lead to from the first lit one. */
    private static TreeSet<String> unreached() {
        List<GlobeView.Country> lit = new ArrayList<>();
        for (GlobeView.Country c : map) if (c.group != null) lit.add(c);
        Set<GlobeView.Country> seen = new HashSet<>();
        Deque<GlobeView.Country> todo = new ArrayDeque<>();
        seen.add(lit.get(0));
        todo.add(lit.get(0));
        while (!todo.isEmpty()) {
            GlobeView.Country c = todo.poll();
            for (int dir = 0; dir < 4; dir++) {
                GlobeView.Country next = GlobeView.next(map, c, dir);
                if (next == null) continue;
                assertNotNull("a dark country was chosen: " + next.name, next.group);
                if (seen.add(next)) todo.add(next);
            }
        }
        TreeSet<String> left = new TreeSet<>();
        for (GlobeView.Country c : lit) if (!seen.contains(c)) left.add(c.code);
        return left;
    }
}
