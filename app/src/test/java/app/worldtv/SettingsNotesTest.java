package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.json.JSONArray;
import org.junit.Test;

/** A card to read in Settings shows on the website as it is when the website asks: This TV's address changes. */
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
}
