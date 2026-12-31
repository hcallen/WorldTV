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
    /** The website off again, as at first: never left open to the network. */
    @org.junit.After
    public void websiteOff() {
        Reach.prefs("worldtv").edit().remove("webSite").remove("webCode").remove("webBrowsers").commit();
    }

    /** Owner (2026-12-29): the website is off at first and its code on, and the warning's important words are bold. */
    @Test
    public void theWebsiteIsOffAtFirstAndItsCodeAndAddressComeWithIt() {
        String text = "Adds a little extra security by asking new browsers for the code shown on this TV. The website isn't encrypted and someone on your network could still get the code.";
        Reach.prefs("worldtv").edit().remove("webSite").remove("webCode").commit();
        Reach.startOnTheMenu();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                Reach.call(a, "showSettings");
                int website = ((java.util.List<?>) Reach.field(a, "settingsSections")).size() - 2;
                ((View) ((java.util.List<?>) Reach.field(a, "settingsNavItems")).get(website)).requestFocus();
                java.util.List<?> rows = (java.util.List<?>) Reach.call(a, "sectionRows");
                assertEquals("its code and address show while it is off", 1, rows.size());
                java.util.List<TextView> site = texts((View) rows.get(0));
                assertEquals("Enable the companion website", site.get(0).getText().toString());
                assertEquals("Off", site.get(2).getText().toString());
                android.text.Spanned warning = (android.text.Spanned) site.get(1).getText();
                java.util.List<String> bold = new java.util.ArrayList<>();
                for (android.text.style.StyleSpan b : warning.getSpans(0, warning.length(), android.text.style.StyleSpan.class)) {
                    bold.add(warning.subSequence(warning.getSpanStart(b), warning.getSpanEnd(b)).toString());
                }
                assertEquals(java.util.Arrays.asList("People on your network", "change your settings", "see your viewing history", "strongly recommended", "shared or public Wi-Fi"), bold);
                assertEquals("People on your network may be able to change your settings and see your viewing history while it's on unless you require a code."
                        + " Keeping it off is strongly recommended on shared or public Wi-Fi.", warning.toString());
                assertTrue("the marks show: " + warning, !warning.toString().contains("*"));
                Reach.call(a, "focusSettingsRow", 0);
            });
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            Reach.waitFor(scenario, a -> ((java.util.List<?>) Reach.call(a, "sectionRows")).size() == 3); // a busy TV takes the key a little later
            scenario.onActivity(a -> {
                java.util.List<?> rows = (java.util.List<?>) Reach.call(a, "sectionRows");
                assertEquals("turned on, its code and address are there", 3, rows.size());
                for (Object row : rows) assertTrue(((View) row).isShown());
                assertEquals("Require a code to access the website", texts((View) rows.get(1)).get(0).getText().toString());
                assertEquals("On", texts((View) rows.get(1)).get(2).getText().toString());
                assertEquals(text, texts((View) rows.get(1)).get(1).getText().toString());
                assertEquals("Open on a phone or computer", texts((View) rows.get(2)).get(0).getText().toString());
                TextView[] code = (TextView[]) Reach.field(a, "websiteCode");
                assertEquals("Code", code[0].getText().toString());
                android.widget.LinearLayout tiles = (android.widget.LinearLayout) Reach.field(a, "websiteDigits");
                StringBuilder digits = new StringBuilder();
                for (int i = 0; i < tiles.getChildCount(); i++) digits.append(((TextView) tiles.getChildAt(i)).getText());
                assertEquals("a tile for each digit", ((BackupServer) Reach.field(a, "backupServer")).webAccess.code, digits.toString());
                assertEquals("The code changes every time WorldTV starts", code[1].getText().toString());
                assertTrue("the code isn't under its setting", code[0].isShown() && top(code[0]) > top((View) rows.get(1))
                        && top(code[0]) < top((View) rows.get(2)));
                Reach.call(a, "focusSettingsRow", 1);
            });
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            scenario.onActivity(a -> {
                assertTrue("the code of a setting that is off", !((TextView[]) Reach.field(a, "websiteCode"))[0].isShown());
                String open = texts((View) ((java.util.List<?>) Reach.call(a, "sectionRows")).get(1)).get(1).getText().toString();
                assertEquals("off, it says the same as on", text, open); // owner, 2026-12-31
                Reach.call(a, "focusSettingsRow", 0);
            });
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            scenario.onActivity(a -> assertEquals("turned off again", 1, ((java.util.List<?>) Reach.call(a, "sectionRows")).size()));
        }
    }

    private static int top(View v) {
        int[] at = new int[2];
        v.getLocationInWindow(at);
        return at[1];
    }

    private static java.util.List<TextView> texts(View v) {
        java.util.List<TextView> out = new java.util.ArrayList<>();
        if (v instanceof TextView) out.add((TextView) v);
        else if (v instanceof android.view.ViewGroup) {
            for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) out.addAll(texts(((android.view.ViewGroup) v).getChildAt(i)));
        }
        return out;
    }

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
                Reach.call(a, "focusSettingsRow", rows.size() - 2); // Read the licenses is after it
            });
            View row = Reach.read(scenario, a -> a.getCurrentFocus());
            java.util.ArrayList<View> named = new java.util.ArrayList<>();
            row.findViewsWithText(named, "WorldTV on GitHub", View.FIND_VIEWS_WITH_TEXT);
            assertEquals("the setting above the notes isn't GitHub's", 1, named.size());
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("its page didn't open", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "backupOverlay")).isShown()));
            scenario.onActivity(a -> {
                assertEquals("github.com/hcallen/WorldTV", ((TextView) Reach.field(a, "backupUrlText")).getText().toString());
                assertTrue(title(a), title(a).endsWith("WorldTV on GitHub"));
                // The menu's icons are beside it, as beside every page, with Settings' lit (owner, 2026-12-30).
                View page = (View) Reach.field(a, "backupOverlay"), menu = (View) Reach.field(a, "menuLayer");
                assertTrue("no menu beside it", menu.isShown());
                assertEquals("where the page starts", ((View) Reach.field(a, "settingsOverlay")).getLeft(), page.getLeft());
                assertTrue("it lies under the menu's icons", page.getLeft() > 0);
                assertEquals("the lit entry", Group.SETTINGS, ((Group) Reach.leftMenu(a).getItemAtPosition(Reach.leftMenu(a).getCheckedItemPosition())).type);
                ImageView qr = (ImageView) Reach.field(a, "backupQr");
                assertTrue("no QR code", qr.isShown());
                Bitmap code = ((BitmapDrawable) qr.getDrawable()).getBitmap();
                assertTrue("the QR code is of another address", code.sameAs(Qr.bitmap(repo, qr.getLayoutParams().width)));
            });
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK didn't go back to the row", Reach.waitFor(scenario,
                    a -> !((View) Reach.field(a, "backupOverlay")).isShown() && a.getCurrentFocus() == row));
            scenario.onActivity(a -> {
                android.content.SharedPreferences prefs = Reach.prefs("worldtv");
                TextView code = (TextView) Reach.field(a, "backupSteps");
                WebAccess.turnCode(prefs, true);
                WebAccess.turnSite(prefs, true);
                Reach.call(a, "showBackup");
                assertTrue(code.getText().toString(), code.isShown() && code.getText().toString().matches("(?s).*Enter the code [0-9]{6}\n.*Enter the code [0-9]{6}"));
                Reach.call(a, "hideBackup");
                WebAccess.turnCode(prefs, false);
                Reach.call(a, "showBackup");
                assertTrue("a code none is asked for: " + code.getText(), code.isShown() && !code.getText().toString().contains("Enter the code"));
                assertTrue(title(a), title(a).endsWith("Companion website"));
                assertTrue("Companion website shows GitHub's address",
                        !((TextView) Reach.field(a, "backupUrlText")).getText().toString().contains("github"));
                Reach.call(a, "hideBackup");
                SettingsModel model = (SettingsModel) Reach.field(a, "settingsModel");
                try {
                    JSONArray sections = model.json(), rows = sections.getJSONObject(sections.length() - 1).getJSONArray("rows");
                    java.util.Map<String, String> links = new java.util.LinkedHashMap<>();
                    for (int i = 0; i < rows.length(); i++) {
                        JSONObject link = rows.getJSONObject(i);
                        if (!"link".equals(link.getString("type"))) continue;
                        links.put(link.getString("title"), link.getString("url"));
                        assertEquals("the website opened the TV's page", false, model.run(link.getString("id")));
                    }
                    assertEquals("{WorldTV on GitHub=" + repo + ", Read the licenses=/worldtv/licenses}", links.toString());
                } catch (org.json.JSONException e) {
                    throw new AssertionError(e);
                }
            });
        }
    }

    /**
     * Owner (2026-12-29): a Backup & sync section. The website shows its own syncing and
     * backups in the first, so the app's row that finds other TVs isn't there as well.
     */
    @Test
    public void theWebsiteHasSyncingAndBackupsInASectionOfTheirOwn() {
        Reach.startOnTheMenu();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                SettingsModel model = (SettingsModel) Reach.field(a, "settingsModel");
                try {
                    JSONArray sections = model.json();
                    JSONObject data = sections.getJSONObject(sections.length() - 2), backup = sections.getJSONObject(sections.length() - 3);
                    assertEquals("History & storage", data.getString("title"));
                    assertEquals("Backup & sync", backup.getString("title"));
                    assertEquals("the app's own row", 0, backup.getJSONArray("rows").length());
                    for (int i = 0; i < sections.length(); i++) {
                        assertEquals("section " + i, i == sections.length() - 3, sections.getJSONObject(i).getBoolean("setup"));
                    }
                    JSONArray rows = data.getJSONArray("rows");
                    assertEquals("Clear data", rows.getJSONObject(0).getString("title"));
                    assertTrue(rows.toString(), !rows.toString().contains("Sync"));
                    assertEquals("the website started a sync on the TV", false, model.run("Sync with another TV"));
                } catch (org.json.JSONException e) {
                    throw new AssertionError(e);
                }
                java.util.List<?> names = (java.util.List<?>) Reach.field(a, "settingsNavItems");
                assertTrue(((TextView) names.get(names.size() - 4)).getContentDescription().toString().endsWith("Backup & sync"));
                java.util.ArrayList<View> row = new java.util.ArrayList<>();
                ((View) ((java.util.List<?>) Reach.field(a, "settingsSections")).get(names.size() - 4))
                        .findViewsWithText(row, "Sync with another TV", View.FIND_VIEWS_WITH_TEXT);
                assertEquals("the app's own row", 1, row.size());
                assertTrue("the website's section isn't between them",
                        ((TextView) names.get(names.size() - 2)).getContentDescription().toString().endsWith("Companion website"));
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
