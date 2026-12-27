package app.worldtv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;

import java.util.Calendar;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** What a save of the stats writes, and what working it out costs. */
public class StatsSaveTest {
    private final LongSupplier clock = Stats.clock;

    @After
    public void putClockBack() {
        Stats.clock = clock;
    }

    /** Mid-June 2026, on the TV's own clock. */
    private static long june2026() {
        Calendar c = Calendar.getInstance();
        c.clear();
        c.set(2026, Calendar.JUNE, 15, 12, 0, 0);
        return c.getTimeInMillis();
    }

    /** A saved channel with two streams, its times in 2024, 2025 and 2026; failing, so that playing it changes the stats. */
    private static String channel(String id) {
        return "{\"k\":\"tv:" + id + "\",\"n\":\"Name " + id + "\",\"c\":\"FR\",\"r\":false,\"ms\":21600000,"
                + "\"y\":{\"2024\":3600000,\"2025\":7200000,\"2026\":10800000},"
                + "\"s\":[{\"u\":\"low\",\"n\":\"Low\",\"ms\":3600000,\"y\":{\"2024\":3600000}},"
                + "{\"u\":\"high\",\"n\":\"High\",\"ms\":10800000,\"y\":{\"2024\":3600000,\"2026\":7200000},\"o\":2}],"
                + "\"p\":4,\"t\":3,\"f\":1,\"fs\":2,\"lf\":5}";
    }

    private static Stats loaded(Fakes.MemoryPrefs prefs, int channels) {
        StringBuilder ch = new StringBuilder();
        for (int i = 0; i < channels; i++) ch.append(i == 0 ? "" : ",").append(channel("c" + i));
        prefs.edit().putString("stats", "{\"ch\":[" + ch + "],\"lifetime\":[18000000,0],"
                + "\"days\":{\"2024-01-01\":[3600000,0]," + WEEK + "}}").apply();
        return new Stats(prefs);
    }

    /**
     * A week of days in June 2026, as saved: as many as bear out that the clock is right, so that what is too old by
     * it goes (with fewer, nothing does: StatsDaysTest).
     */
    private static final String WEEK = "\"2026-06-04\":[600000,0],\"2026-06-05\":[600000,0],\"2026-06-06\":[600000,0],"
            + "\"2026-06-07\":[600000,0],\"2026-06-08\":[600000,0],\"2026-06-09\":[600000,0],\"2026-06-10\":[3600000,0]";

    /**
     * JSON with each object's names in alphabetical order: the JSON library of the unit tests keeps them in no
     * particular order (Android's keeps the order they were put in), so texts are compared in this form.
     */
    private static String sorted(Object json) throws JSONException {
        if (json instanceof JSONObject) {
            JSONObject o = (JSONObject) json;
            java.util.TreeMap<String, String> names = new java.util.TreeMap<>();
            for (java.util.Iterator<String> it = o.keys(); it.hasNext(); ) {
                String name = it.next();
                names.put(name, sorted(o.get(name)));
            }
            StringBuilder b = new StringBuilder("{");
            for (java.util.Map.Entry<String, String> e : names.entrySet())
                b.append(b.length() > 1 ? "," : "").append(JSONObject.quote(e.getKey())).append(':').append(e.getValue());
            return b.append('}').toString();
        }
        if (json instanceof JSONArray) {
            JSONArray a = (JSONArray) json;
            StringBuilder b = new StringBuilder("[");
            for (int i = 0; i < a.length(); i++) b.append(i > 0 ? "," : "").append(sorted(a.get(i)));
            return b.append(']').toString();
        }
        return json instanceof String ? JSONObject.quote((String) json) : String.valueOf(json);
    }

    /**
     * Only this year's and last year's times are written; a channel's are left out when there are none, a stream's
     * written empty; days over 400 days old are dropped. Written out by hand, as WorldTV 2026.12.4 saved it.
     */
    @Test
    public void aSaveKeepsThisYearAndLastAsItAlwaysHas() throws JSONException {
        Stats.clock = StatsSaveTest::june2026;
        Fakes.MemoryPrefs prefs = new Fakes.MemoryPrefs();
        Stats st = loaded(prefs, 1);
        st.worked(Fakes.channel("c0", "Name c0", "high", "low"), -1); // no longer failing in a row: something to save
        st.save();
        assertEquals(sorted(new JSONObject("{\"ch\":[{\"k\":\"tv:c0\",\"n\":\"Name c0\",\"c\":\"FR\",\"r\":false,\"ms\":21600000,"
                        + "\"y\":{\"2025\":7200000,\"2026\":10800000},"
                        + "\"s\":[{\"u\":\"high\",\"n\":\"High\",\"ms\":10800000,\"y\":{\"2026\":7200000},\"o\":2},"
                        + "{\"u\":\"low\",\"n\":\"Low\",\"ms\":3600000,\"y\":{}}],"
                        + "\"p\":4,\"t\":3,\"f\":1,\"fs\":0,\"lf\":5}],"
                        + "\"lifetime\":[18000000,0],\"days\":{" + WEEK + "}}")),
                sorted(new JSONObject(prefs.getString("stats", null))));
    }

    /** The year is worked out once for a save, not again for every channel and every stream in it. */
    @Test
    public void aSaveReadsTheClockAsOftenHoweverManyChannelsThereAre() {
        AtomicInteger reads = new AtomicInteger();
        Stats.clock = () -> {
            reads.incrementAndGet();
            return june2026();
        };
        int[] perSave = new int[2];
        int[] sizes = {1, 40};
        for (int k = 0; k < sizes.length; k++) {
            Fakes.MemoryPrefs prefs = new Fakes.MemoryPrefs();
            Stats st = loaded(prefs, sizes[k]);
            st.worked(Fakes.channel("c0", "Name c0", "high", "low"), -1);
            reads.set(0);
            st.save();
            perSave[k] = reads.get();
            assertTrue("saved", prefs.getString("stats", "").contains("\"tv:c" + (sizes[k] - 1) + "\""));
        }
        assertEquals("the clock read for 1 channel and for 40", perSave[0], perSave[1]);
    }
}
