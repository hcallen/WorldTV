package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.ArrayList;

import java.util.List;

/** A card to read in Settings shows on the website as it is when the website asks: its text can change. */
public class SettingsNotesTest {
    private static JSONArray notes(SettingsModel m) throws Exception {
        JSONArray rows = m.json().getJSONObject(0).getJSONArray("rows");
        assertEquals("heading", rows.getJSONObject(0).getString("type"));
        assertEquals("This TV", rows.getJSONObject(0).getString("title"));
        assertEquals("notes", rows.getJSONObject(1).getString("type"));
        return rows.getJSONObject(1).getJSONArray("notes");
    }

    @Test
    public void notesAreReadWheneverTheWebsiteAsks() throws Exception {
        SettingsModel m = new SettingsModel();
        String[] tv = {"Living room", "Google Chromecast  ·  Android 12", "Companion website", "Not connected to a network"};
        m.section("ℹ️", "About & updates");
        m.heading("This TV");
        m.notes(() -> tv.clone());
        JSONArray before = notes(m);
        assertEquals(2, before.length());
        assertEquals("Living room", before.getJSONArray(0).getString(0));
        assertEquals("Google Chromecast  ·  Android 12", before.getJSONArray(0).getString(1));
        assertEquals("Not connected to a network", before.getJSONArray(1).getString(1));

        tv[3] = "http://192.168.1.20:8765/worldtv"; // the TV joined the home network
        JSONArray after = notes(m);
        assertEquals("Companion website", after.getJSONArray(1).getString(0));
        assertEquals("http://192.168.1.20:8765/worldtv", after.getJSONArray(1).getString(1));
    }

    /** The companion website's own section is only on the TV (owner, 2026-12-29): the website doesn't show an empty one. */
    @Test
    public void aSectionOnlyForTheTvIsntOnTheWebsite() throws Exception {
        SettingsModel m = new SettingsModel();
        m.section("", "Companion website");
        m.action("Use", "Use", () -> "", () -> "On", () -> { }).appOnly();
        m.section("", "Shared");
        m.action("Row", "Row", () -> "", () -> "", () -> { });
        assertEquals(1, m.json().length());
        assertEquals("Shared", m.json().getJSONObject(0).getString("title"));
        assertFalse("the website turned itself on", m.run("Use"));
    }

    /** Owner (2026-12-29): the website lists what the app does. A page of its own is opened there, not on the TV. */
    @Test
    public void aRowAboutAPageOfTheWebsiteIsThereButNotRunOnTheTv() throws Exception {
        SettingsModel m = new SettingsModel();
        int[] runs = {0};
        m.section("", "History & storage");
        m.action("View", "View", () -> "See them", () -> "›", () -> runs[0]++).page("#diagnostics");
        JSONObject row = m.json().getJSONObject(0).getJSONArray("rows").getJSONObject(0);
        assertEquals("page #diagnostics See them", row.getString("type") + " " + row.getString("page") + " " + row.getString("desc"));
        assertFalse("the TV opened its own page", m.run("View"));
        assertEquals(0, runs[0]);
    }

    /** A page of the website from before a setting went can't change it any more (audit of 2026-12-29). */
    @Test
    public void whatTheWebsiteDoesntShowItCantChange() {
        SettingsModel m = new SettingsModel();
        String[] kept = {"small"};
        boolean[] on = {false};
        int[] runs = {0};
        m.section("", "Closed captions");
        m.row("size", "Size", () -> "").choices(() -> java.util.Arrays.asList(new String[]{"small", "Small"}, new String[]{"large", "Large"}),
                () -> kept[0], v -> kept[0] = v).onlyWhile(() -> on[0]);
        m.action("go", "Go", () -> "", () -> "", () -> runs[0]++).onlyWhile(() -> on[0]);
        m.row("tv", "Only here", () -> "").choices(() -> java.util.Arrays.asList(new String[]{"a", "A"}, new String[]{"b", "B"}),
                () -> "a", v -> kept[0] = v).appOnly();
        assertFalse("a setting only for the TV", m.set("tv", "b"));
        assertFalse(m.set("size", "large"));
        assertFalse(m.run("go"));
        assertEquals("small", kept[0]);
        assertEquals(0, runs[0]);
        on[0] = true;
        assertTrue(m.set("size", "large"));
        assertTrue(m.run("go"));
        assertEquals("large", kept[0]);
        assertEquals(1, runs[0]);
    }

    /** Guide details on the website: each is a switch by itself, its id the setting's, a dot and its own. */
    @Test
    public void theWebsiteTurnsEachDetailByItself() throws Exception {
        java.util.Set<String> on = new java.util.TreeSet<>(java.util.Collections.singleton("quality"));
        int[] turned = {0};
        SettingsModel m = new SettingsModel();
        m.section("", "Browsing");
        m.row("guideDetails", "Guide details", () -> "").each(() -> java.util.Arrays.asList(new String[]{"flag", "Flag"}, new String[]{"quality", "Quality"}),
                on::contains, (key, value) -> {
                    turned[0]++;
                    if (value.equals("on")) on.add(key);
                    else on.remove(key);
                });
        org.json.JSONObject row = m.json().getJSONObject(0).getJSONArray("rows").getJSONObject(0);
        assertEquals("switches", row.getString("type"));
        assertEquals("[\"guideDetails.flag\",\"Flag\",false]", row.getJSONArray("options").getJSONArray(0).toString());
        assertEquals("[\"guideDetails.quality\",\"Quality\",true]", row.getJSONArray("options").getJSONArray(1).toString());
        assertTrue(m.set("guideDetails.flag", "on"));
        assertTrue("already on: taken, and nothing done twice", m.set("guideDetails.flag", "on"));
        assertEquals(1, turned[0]);
        assertTrue(m.set("guideDetails.quality", "off"));
        assertEquals("[flag]", on.toString());
        assertFalse("not one of them", m.set("guideDetails.xxx", "on"));
        assertFalse("neither on nor off", m.set("guideDetails.flag", "maybe"));
        assertFalse("they have no order of their own to change", row.getBoolean("ordered") || m.set("guideDetails.flag", "up"));
        assertFalse("the setting itself has no value", m.set("guideDetails", "flag"));
        assertFalse(m.set("nothing.flag", "on"));
        assertEquals("[flag]", on.toString());
    }

    /** Owner (2026-12-30): "allow you to change their order": each goes one place up or down. */
    @Test
    public void theWebsiteMovesEachDetail() throws Exception {
        List<String> order = new ArrayList<>(java.util.Arrays.asList("flag", "quality"));
        SettingsModel m = new SettingsModel();
        m.section("", "Browsing");
        m.row("rowBadge", "Channel badge", () -> "").each(() -> {
            List<String[]> out = new ArrayList<>();
            for (String key : order) out.add(new String[]{key, key});
            return out;
        }, key -> true, (key, to) -> {
            assertEquals("quality up", key + " " + to);
            java.util.Collections.reverse(order);
        }).ordered();
        assertTrue(m.json().getJSONObject(0).getJSONArray("rows").getJSONObject(0).getBoolean("ordered"));
        assertTrue(m.set("rowBadge.quality", "up"));
        assertEquals("[quality, flag]", order.toString());
        assertEquals("rowBadge.quality", m.json().getJSONObject(0).getJSONArray("rows").getJSONObject(0).getJSONArray("options").getJSONArray(0).getString(0));
        assertFalse(m.set("rowBadge.quality", "left"));
    }
}
