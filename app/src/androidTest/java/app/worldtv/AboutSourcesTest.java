package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Owner (2026-12-18): About & updates' box of sources was one long title that wrapped. Now it is a heading, Sources,
 * over a card with a line to each list (its name, then where it comes from), and what WorldTV doesn't do is a card of
 * its own. The website shows the same rows, from the same definition.
 */
@RunWith(AndroidJUnit4.class)
public class AboutSourcesTest {
    @Test
    public void theSourcesHaveAHeadingAndALineEach() {
        Reach.startOnTheMenu();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            String rows = Reach.read(scenario, a -> {
                try {
                    JSONArray sections = (JSONArray) Reach.call(Reach.field(a, "settingsModel"), "json");
                    JSONObject about = sections.getJSONObject(sections.length() - 1);
                    assertEquals("About & updates", about.getString("title"));
                    StringBuilder b = new StringBuilder();
                    JSONArray r = about.getJSONArray("rows");
                    for (int i = 0; i < r.length(); i++) {
                        JSONObject o = r.getJSONObject(i);
                        b.append(o.getString("type")).append(':');
                        if (o.has("notes")) b.append(o.getJSONArray("notes"));
                        else b.append(o.optString("title"));
                        b.append('\n');
                    }
                    return b.toString();
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            });
            assertTrue("the rows: " + rows, rows.contains("heading:Sources\n"
                    + "notes:[[\"TV channels\",\"iptv-org, Free-TV and Famelack\"],[\"Radio\",\"radio-browser.info\"]]\n"
                    + "notes:[[\"WorldTV hosts no video or audio\",\"It only plays publicly listed streams.\"]]\n"));
        }
    }
}
