package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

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
    /**
     * Owner (2026-12-28): "Add a link to the github repo on the about page in the settings". OK on its row shows the
     * address and a QR code of it, in the page Companion website has, which still tells its own; BACK goes back to
     * the row. The website gets the address to link to, and can't open the page on the TV.
     */
    @Test
    public void gitHubsRowShowsItsAddressAndTheWebsiteLinksToIt() {
        String repo = "https://github.com/hcallen/WorldTV";
        Reach.startOnTheMenu();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                Reach.call(a, "showSettings");
                int about = ((java.util.List<?>) Reach.field(a, "settingsSections")).size() - 1;
                ((View) ((java.util.List<?>) Reach.field(a, "settingsNavItems")).get(about)).requestFocus();
                java.util.List<?> rows = (java.util.List<?>) Reach.call(a, "sectionRows");
                Reach.call(a, "focusSettingsRow", rows.size() - 1);
            });
            View row = Reach.read(scenario, a -> a.getCurrentFocus());
            java.util.ArrayList<View> named = new java.util.ArrayList<>();
            row.findViewsWithText(named, "WorldTV on GitHub", View.FIND_VIEWS_WITH_TEXT);
            assertEquals("the last setting of About & updates isn't GitHub's", 1, named.size());
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("its page didn't open", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "backupOverlay")).isShown()));
            scenario.onActivity(a -> {
                assertEquals("github.com/hcallen/WorldTV", ((TextView) Reach.field(a, "backupUrlText")).getText().toString());
                assertTrue(title(a), title(a).endsWith("WorldTV on GitHub"));
                ImageView qr = (ImageView) Reach.field(a, "backupQr");
                assertTrue("no QR code", qr.isShown());
                Bitmap code = ((BitmapDrawable) qr.getDrawable()).getBitmap();
                assertTrue("the QR code is of another address", code.sameAs(Qr.bitmap(repo, qr.getLayoutParams().width)));
            });
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK didn't go back to the row", Reach.waitFor(scenario,
                    a -> !((View) Reach.field(a, "backupOverlay")).isShown() && a.getCurrentFocus() == row));
            scenario.onActivity(a -> {
                Reach.call(a, "showBackup");
                assertTrue(title(a), title(a).endsWith("Companion website"));
                assertTrue("Companion website shows GitHub's address",
                        !((TextView) Reach.field(a, "backupUrlText")).getText().toString().contains("github"));
                Reach.call(a, "hideBackup");
                SettingsModel model = (SettingsModel) Reach.field(a, "settingsModel");
                try {
                    JSONArray sections = model.json(), rows = sections.getJSONObject(sections.length() - 1).getJSONArray("rows");
                    JSONObject link = null;
                    for (int i = 0; i < rows.length(); i++) if ("link".equals(rows.getJSONObject(i).getString("type"))) link = rows.getJSONObject(i);
                    assertEquals(repo, link == null ? null : link.getString("url"));
                    assertEquals("WorldTV on GitHub", link.getString("title"));
                    assertEquals("the website opened the TV's page", false, model.run(link.getString("id")));
                } catch (org.json.JSONException e) {
                    throw new AssertionError(e);
                }
            });
        }
    }

    /**
     * Owner (2026-12-28): "move everything … under "Backup & sync" to be under "Data" and rename "Data" back to "Sync &
     * data"": one section on the website, the one its own syncing and backups are shown in, so the app's row that
     * finds other TVs isn't there as well.
     */
    @Test
    public void theWebsiteHasSyncingAndBackupsInSyncAndData() {
        Reach.startOnTheMenu();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                SettingsModel model = (SettingsModel) Reach.field(a, "settingsModel");
                try {
                    JSONArray sections = model.json();
                    JSONObject data = sections.getJSONObject(sections.length() - 2);
                    assertEquals("Sync & data", data.getString("title"));
                    for (int i = 0; i < sections.length(); i++) {
                        assertEquals("section " + i, i == sections.length() - 2, sections.getJSONObject(i).getBoolean("setup"));
                    }
                    JSONArray rows = data.getJSONArray("rows");
                    assertEquals("Channel lists", rows.getJSONObject(0).getString("title")); // no Other TVs above it
                    assertTrue(rows.toString(), !rows.toString().contains("Sync"));
                    assertEquals("the website started a sync on the TV", false, model.run("Sync with another TV"));
                } catch (org.json.JSONException e) {
                    throw new AssertionError(e);
                }
                java.util.List<?> names = (java.util.List<?>) Reach.field(a, "settingsNavItems");
                assertTrue(((TextView) names.get(names.size() - 2)).getContentDescription().toString().endsWith("Sync & data"));
                java.util.ArrayList<View> row = new java.util.ArrayList<>();
                ((View) ((java.util.List<?>) Reach.field(a, "settingsSections")).get(names.size() - 2))
                        .findViewsWithText(row, "Sync with another TV", View.FIND_VIEWS_WITH_TEXT);
                assertEquals("the app's own row", 1, row.size());
            });
        }
    }

    private static String title(MainActivity a) {
        return ((TextView[]) Reach.field(a, "backupTexts"))[0].getText().toString();
    }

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
