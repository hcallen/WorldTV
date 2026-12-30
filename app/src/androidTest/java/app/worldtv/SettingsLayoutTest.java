package app.worldtv;

import static org.junit.Assert.*;

import android.view.View;
import android.view.KeyEvent;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Where each setting is, on the TV and so on the website, and the order of the options pop-up in full screen (owner,
 * 2026-12-29: "do all the settings reorganization", "make sure the pop-options also make sense").
 */
@RunWith(AndroidJUnit4.class)
public class SettingsLayoutTest {
    private Runnable putBack;

    @Before
    public void keep() {
        putBack = Reach.keepPlays();
    }

    @After
    public void restore() {
        putBack.run();
    }

    /** A section of the website's settings: its name, then "[heading]" and its settings in order. */
    private static List<String> section(JSONObject s) throws JSONException {
        List<String> out = new ArrayList<>();
        out.add(s.getString("title"));
        JSONArray rows = s.getJSONArray("rows");
        for (int r = 0; r < rows.length(); r++) {
            JSONObject row = rows.getJSONObject(r);
            if (row.getString("type").equals("notes")) continue;
            out.add(row.getString("type").equals("heading") ? "[" + row.getString("title") + "]" : row.getString("title"));
        }
        return out;
    }

    @Test
    public void eachSettingIsWhereOneLooksForIt() {
        Runnable set = Reach.keep(Reach.prefs("worldtv"), "set_health", "set_device", "set_captions"); // on: with those that depend on them
        Reach.prefs("worldtv").edit().putString("set_health", "on").putString("set_device", "on").putString("set_captions", "on").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                List<String> names = new ArrayList<>();
                for (Object item : (List<?>) Reach.field(a, "settingsNavItems")) names.add(((TextView) item).getContentDescription().toString().replaceAll("^\\S+\\s+", ""));
                assertEquals(Arrays.asList("General", "Browsing", "Playback", "Channels & stations", "Closed captions", "Backup & sync", "History & storage", "Companion website", "About & updates"), names);
                try {
                    JSONArray website = ((SettingsModel) Reach.field(a, "settingsModel")).json();
                    assertEquals(Arrays.asList("General", "[Language]", "Menu language", "[Start-up]", "Start in", "Play the preview at start"),
                            section(website.getJSONObject(0)));
                    assertEquals(Arrays.asList("Browsing", "[Lists]", "Recently played", "Mark as new for", "Hide region-locked TV channels",
                            "[Prime time]", "Prime time starts", "Prime time ends"), section(website.getJSONObject(1)));
                    assertEquals(Arrays.asList("Playback", "[Watching]", "Sound in the preview", "Even volume", "Sleep timer", "Low memory mode",
                            "[Streams that don't work]", "Give up on a stream after", "Skip broken channels while surfing", "Skip failed streams for",
                            "Hide streams that failed", "Restore failed streams", "[On-screen details]", "Channel info in full screen",
                            "Stream health", "Stream health position", "Device status", "Device status position"), section(website.getJSONObject(2)));
                    assertEquals(Arrays.asList("Closed captions", "Show captions", "Size", "Placement"), section(website.getJSONObject(4)));
                    // Owner (2026-12-29): "have a Backup & Sync section …", then "move the channel lists settings … to their own new section" and "rename data".
                    assertEquals(Arrays.asList("Channels & stations", "Refresh lists", "Refresh lists now", "Download the guide ahead"), section(website.getJSONObject(3)));
                    assertEquals(Arrays.asList("Backup & sync"), section(website.getJSONObject(5))); // the website's own syncing and backups are there
                    List<String> data = section(website.getJSONObject(6));
                    assertEquals(Arrays.asList("History & storage", "[Clear data]", "Delete all groups", "Clear stats", "Clear recently played", "Clear recent searches",
                            "[Diagnostics]", "Session logs to keep", "Delete session logs", "Crash reports to keep", "Delete crash reports", "View diagnostics"), data);
                    // The website draws a card for each heading (owner, 2026-12-29: "separate these two into separate named sections").
                    assertEquals(Arrays.asList("About & updates", "[Updates]", "Check for updates", "Check for updates automatically",
                            "[Feedback]", "WorldTV on GitHub", "[Sources]", "[Privacy]", "[License]", "Read the licenses"), section(website.getJSONObject(website.length() - 1)));
                } catch (JSONException e) {
                    throw new AssertionError(e);
                }
            });
        } finally {
            set.run();
        }
    }

    /** The number of session logs goes by a setup that was restored too, once the screen is made anew for it, and Off by the setting itself. */
    @Test
    public void asManySessionLogsStayAsARestoredSetupSays() {
        Runnable logsBack = Reach.ownLogs();
        java.io.File dir = Reach.logFolder();
        java.util.function.IntSupplier logs = () -> {
            java.io.File[] f = dir.listFiles((d, n) -> n.startsWith("session-"));
            return f == null ? 0 : f.length;
        };
        Reach.prefs("worldtv").edit().putString("set_keepSessions", "10").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            assertTrue("no log yet", Reach.waitUntil(() -> logs.getAsInt() == 1, 15_000)); // the folder is there
            for (int i = 1; i <= 8; i++) { // of long ago, so they are the oldest
                try (java.io.FileOutputStream out = new java.io.FileOutputStream(new java.io.File(dir, "session-" + i + ".txt"))) {
                    out.write("WorldTV\ttest\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                } catch (java.io.IOException e) {
                    throw new AssertionError(e);
                }
            }
            assertTrue("too few to tell", logs.getAsInt() > 5);
            Reach.prefs("worldtv").edit().putString("set_keepSessions", "5").commit(); // as a restore writes it
            scenario.recreate();
            assertTrue("still " + logs.getAsInt(), Reach.waitUntil(() -> logs.getAsInt() == 5, 15_000));
            scenario.onActivity(a -> assertTrue(((SettingsModel) Reach.field(a, "settingsModel")).set("keepSessions", "0")));
            assertTrue("Off left " + logs.getAsInt(), Reach.waitUntil(() -> logs.getAsInt() == 0, 15_000));
        } finally {
            logsBack.run();
        }
    }

    /** Owner (2026-12-29): the logs of each kind can be deleted in Settings, by a second press, and the other kind stays. */
    @Test
    public void sessionLogsAndCrashReportsAreDeletedApart() throws Exception {
        Runnable logsBack = Reach.ownLogs();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            Diagnostics.saveCrash("main", new IllegalStateException("test"));
            assertTrue("no session log", Reach.waitUntil(() -> Diagnostics.count(true) > 0, 15_000));
            scenario.onActivity(a -> {
                Reach.call(a, "showSettings");
                List<String> rows = shown(a, 6);
                assertEquals(rows.toString(), Arrays.asList("Session logs to keep", "Delete session logs", "Crash reports to keep", "Delete crash reports", "View diagnostics"),
                        rows.subList(4, 9));
                assertEquals("the website's rows", rows, onWebsite(a, "History & storage"));
            });
            press(scenario, 7); // Delete crash reports
            assertTrue("gone at the first press", Diagnostics.count(false) > 0);
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("still there after the second press", Reach.waitUntil(() -> Diagnostics.count(false) == 0, 10_000));
            assertTrue("the session logs went too", Diagnostics.count(true) > 0);
            assertTrue("the row didn't follow", Reach.waitFor(scenario, a -> description(a).endsWith("(0)")));
            // Another one while Settings is open (owner's audit, 2026-12-29): the row and the website follow by themselves.
            long before = Reach.read(scenario, a -> revision(a));
            Diagnostics.saveCrash("main", new IllegalStateException("another"));
            assertTrue("the row didn't follow", Reach.waitFor(scenario, a -> description(a).endsWith("(1)")));
            assertTrue("the website isn't told", Reach.read(scenario, a -> revision(a)) > before);
            assertTrue(Diagnostics.clear(false)); // from the website's Diagnostics page
            assertTrue("the row didn't follow", Reach.waitFor(scenario, a -> description(a).endsWith("(0)")));
            scenario.onActivity(a -> {
                Reach.call(a, "focusSettingsRow", 5); // Delete session logs
                assertFalse(description(a), description(a).endsWith("(0)"));
                ((SettingsModel) Reach.field(a, "settingsModel")).set("keepSessions", "0");
                assertTrue("Off, but it says " + description(a), description(a).endsWith("(0)"));
                ((SettingsModel) Reach.field(a, "settingsModel")).set("keepSessions", "5");
            });
        } finally {
            logsBack.run();
        }
    }

    /** The number by which the website knows its settings are out of date. */
    private static long revision(MainActivity a) {
        return ((BackupServer.Revisions) Reach.field(Reach.field(a, "site"), "revisions")).settings();
    }

    /** What the grammar asks a comma of: two in Chinese, a subordinate clause in German, and the Greek word for "whatever". */
    private static boolean needsItsComma(String d) {
        for (String en : new String[]{"How far ahead the Guide lists programs though some channels publish less",
                "A new browser has to enter the code shown on this TV but the website **isn't encrypted** so someone on your network **could still get the code**"}) {
            String text = I18n.t(en).replace("**", "");
            if (d.equals(text) && (text.contains("，") || text.contains(", auch wenn "))) return true;
        }
        String updated = I18n.t("Last updated (%s)"); // a day before today is written with the language's own comma, but TV and Radio are apart by a slash
        if (d.startsWith(updated.substring(0, updated.indexOf('%'))) && !d.contains(", " + I18n.t("Radio"))) return true;
        return !d.replace("ό,τι", "").contains(",") && !d.matches("(?s).*[，、].*");
    }

    /** The settings the website lists in a section, without its headings. */
    private static List<String> onWebsite(MainActivity a, String section) {
        List<String> titles = new java.util.ArrayList<>();
        try {
            org.json.JSONArray sections = ((SettingsModel) Reach.field(a, "settingsModel")).json();
            for (int i = 0; i < sections.length(); i++) {
                if (!sections.getJSONObject(i).getString("title").equals(section)) continue;
                org.json.JSONArray rows = sections.getJSONObject(i).getJSONArray("rows");
                for (int j = 0; j < rows.length(); j++) {
                    if (!rows.getJSONObject(j).getString("type").equals("heading")) titles.add(rows.getJSONObject(j).getString("title"));
                }
            }
        } catch (org.json.JSONException e) {
            throw new AssertionError(e);
        }
        return titles;
    }

    /** Owner (2026-12-29): links to the website's backups and its Diagnostics page, which say where to turn the website on while it is off. */
    @Test
    public void whatIsDoneOnTheWebsiteShowsItsPageOrWhereToTurnItOn() {
        android.content.SharedPreferences prefs = Reach.prefs("worldtv");
        boolean site = WebAccess.siteOn(prefs);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            scenario.onActivity(a -> {
                Reach.call(a, "showSettings");
                assertEquals(Arrays.asList("Sync with another TV", "Save or restore a backup"), shown(a, 5));
            });
            for (String[] page : new String[][]{{"5", "Save or restore a backup", "Backup & sync"}, {"6", "View diagnostics", "Diagnostics"}}) {
                int row = Reach.read(scenario, a -> shown(a, Integer.parseInt(page[0])).indexOf(page[1]));
                WebAccess.turnSite(prefs, false);
                press(scenario, row);
                scenario.onActivity(a -> {
                    String title = ((TextView[]) Reach.field(a, "backupTexts"))[0].getText().toString();
                    assertTrue("the page's title: " + title, title.endsWith(page[1]));
                    assertEquals("Settings → Companion website", ((TextView) Reach.field(a, "backupUrlText")).getText().toString());
                    assertTrue("a QR code that opens nothing", !((android.view.View) Reach.field(a, "backupQrBox")).isShown());
                    assertFalse("nothing to do there yet", ((TextView) Reach.field(a, "backupSteps")).isShown());
                    Reach.call(a, "hideBackup");
                });
                WebAccess.turnSite(prefs, true);
                press(scenario, row);
                scenario.onActivity(a -> {
                    String address = ((TextView) Reach.field(a, "backupUrlText")).getText().toString();
                    assertTrue(address, address.endsWith("/worldtv")); // typed in: the page is in the QR code
                    assertTrue("no QR code", ((android.view.View) Reach.field(a, "backupQrBox")).isShown());
                    TextView steps = (TextView) Reach.field(a, "backupSteps");
                    assertTrue("no steps", steps.isShown());
                    assertTrue(steps.getText().toString(), steps.getText().toString().contains("Select “" + page[2] + "” in the website's menu"));
                    Reach.call(a, "hideBackup");
                });
            }
            scenario.onActivity(a -> {
                Reach.call(a, "showBackup");
                assertFalse("the website itself has no page to find", ((TextView) Reach.field(a, "backupSteps")).isShown());
                Reach.call(a, "hideBackup");
            });
        } finally {
            WebAccess.turnSite(prefs, site);
        }
    }

    /** Owner (2026-12-29): back from the sections, View diagnostics, the last setting, was "slightly cut off" at times. */
    @Test
    public void theSettingComeBackToIsAllInSight() {
        Runnable back = Reach.keep(Reach.prefs("worldtv"), "set_lang");
        Reach.startOnTheMenu(); // put back after the test (keepPlays)
        List<String> cut = new ArrayList<>();
        try {
            for (String language : new String[]{"en", "de", "ja"}) {
                Reach.prefs("worldtv").edit().putString("set_lang", language).commit();
                try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
                    Reach.opened(scenario);
                    scenario.onActivity(a -> {
                        Reach.call(a, "showSettings");
                        shown(a, 6);
                    });
                    int last = Reach.read(scenario, a -> ((List<?>) Reach.call(a, "sectionRows")).size()) - 1;
                    for (int from : new int[]{last, last - 1, last - 3}) {
                        scenario.onActivity(a -> Reach.call(a, "focusSettingsRow", from));
                        for (int round = 0; round < 3; round++) {
                            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
                            assertTrue("◀ to the sections", Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "settingsFolded")));
                            android.os.SystemClock.sleep(300);
                            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
                            assertTrue("▶ to the setting", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "settingsFolded")));
                            android.os.SystemClock.sleep(500); // a scroll takes a moment
                            scenario.onActivity(a -> {
                                android.view.View row = (android.view.View) ((List<?>) Reach.call(a, "sectionRows")).get(from), scroll = (android.view.View) Reach.field(a, "settingsScroll");
                                assertTrue("the highlight went elsewhere", row.isFocused());
                                int side = ((android.view.ViewGroup.MarginLayoutParams) row.getLayoutParams()).leftMargin;
                                float grown = (row.getScaleX() - 1) * row.getWidth() / 2;
                                if (grown < 1 || grown > side + 0.5f) cut.add(language + " setting " + from + ": grown by " + grown + " at each side, with room for " + side);
                                int top = (int) Reach.call(a, "settingsY", row) - scroll.getScrollY(), room = scroll.getHeight() - scroll.getPaddingBottom(); // both from the page's own top edge, over its padding
                                if (top < scroll.getPaddingTop() || top + row.getHeight() > room) cut.add(language + " setting " + from + ": " + top + " to " + (top + row.getHeight()) + " of " + room);
                            });
                        }
                    }
                }
            }
        } finally {
            back.run();
        }
        assertEquals("settings that are cut off", "", String.join("\n", cut));
    }

    /** The highlight on that setting of the open section, and OK on the remote. */
    private static void press(ActivityScenario<MainActivity> scenario, int row) {
        scenario.onActivity(a -> Reach.call(a, "focusSettingsRow", row));
        assertTrue("setting " + row + " hasn't the highlight", Reach.waitFor(scenario, a -> ((List<?>) Reach.call(a, "sectionRows")).get(row) == a.getCurrentFocus()));
        Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
    }

    /** The second line of the setting with the highlight. */
    private static String description(MainActivity a) {
        List<TextView> texts = new ArrayList<>();
        texts((android.view.ViewGroup) a.getCurrentFocus(), texts);
        return texts.get(1).getText().toString();
    }

    /** The titles of a section's settings that are in sight on the TV. */
    private static List<String> shown(MainActivity a, int section) {
        ((android.view.View) ((List<?>) Reach.field(a, "settingsNavItems")).get(section)).requestFocus();
        List<String> out = new ArrayList<>();
        for (Object row : (List<?>) Reach.call(a, "sectionRows")) {
            List<TextView> texts = new ArrayList<>();
            texts((android.view.ViewGroup) row, texts);
            out.add(texts.get(0).getText().toString());
        }
        return out;
    }

    /**
     * The same with the offer of an update, or another TV's question, over the setting: that keeps the highlight, and closed it goes to the
     * setting above. And coming back to a section goes to the setting it was left on, though one above it has gone.
     */
    @Test
    public void aSettingThatGoesUnderAPopUpLeavesTheHighlightInOrder() {
        Runnable set = Reach.keep(Reach.prefs("worldtv"), "set_health", "set_device");
        Reach.prefs("worldtv").edit().putString("set_health", "on").putString("set_device", "on").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            scenario.onActivity(a -> Reach.call(a, "showSettings"));
            for (boolean sync : new boolean[]{false, true}) for (boolean open : new boolean[]{false, true}) {
                scenario.onActivity(a -> {
                    ((SettingsModel) Reach.field(a, "settingsModel")).set("health", "on");
                    shown(a, 2);
                });
                assertTrue("the position never had the highlight", Reach.waitFor(scenario, a -> {
                    Reach.call(a, "focusSettingsRow", shown(a, 2).indexOf("Stream health position"));
                    return title(a).equals("Stream health position");
                }));
                scenario.onActivity(a -> {
                    if (open) a.getCurrentFocus().dispatchKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DPAD_CENTER));
                    if (sync) {
                        Reach.call(a, "showSyncQuestion", new TvSync.Question(false, "Test TV"));
                        return;
                    }
                    Reach.set(a, "manualUpdateCheck", true);
                    Reach.call(a, "finishUpdateCheck", (Object) Reach.release("2999.1.1", "Test"));
                    if (!(boolean) Reach.call(a, "updatePopupShowing")) Reach.call(a, "showUpdatePopup");
                });
                assertTrue("the offer never had the highlight", Reach.waitFor(scenario,
                        a -> (boolean) Reach.call(a, "isInside", a.getCurrentFocus(), Reach.field(a, sync ? "syncOverlay" : "updatePopup"))));
                scenario.onActivity(a -> {
                    android.view.View on = a.getCurrentFocus();
                    ((SettingsModel) Reach.field(a, "settingsModel")).set("health", "off");
                    assertSame("the offer lost the highlight", on, a.getCurrentFocus());
                    assertFalse("its choices are still open", (boolean) Reach.call(a, "listPickerShowing"));
                    if (sync) Reach.call(a, "hideSyncQuestion", (Object) null);
                    else Reach.call(a, "hideUpdatePopup");
                    assertEquals("Stream health", title(a));
                });
            }
            scenario.onActivity(a -> ((SettingsModel) Reach.field(a, "settingsModel")).set("health", "on"));
            assertTrue("Device status never had the highlight", Reach.waitFor(scenario, a -> {
                Reach.call(a, "focusSettingsRow", shown(a, 2).indexOf("Device status"));
                return title(a).equals("Device status");
            }));
            scenario.onActivity(a -> {
                shown(a, 3);
                ((SettingsModel) Reach.field(a, "settingsModel")).set("health", "off");
                List<String> titles = shown(a, 2);
                assertEquals("back in Playback", "Device status", titles.get((int) Reach.field(a, "settingsFocusIndex")));
                ((SettingsModel) Reach.field(a, "settingsModel")).set("health", "on");
                titles = shown(a, 2);
                assertEquals("with its section open", "Device status", titles.get((int) Reach.field(a, "settingsFocusIndex")));
            });
        } finally {
            set.run();
        }
    }

    /** The title of the setting that has the highlight. */
    private static String title(MainActivity a) {
        List<TextView> texts = new ArrayList<>();
        if (a.getCurrentFocus() instanceof android.view.ViewGroup) texts((android.view.ViewGroup) a.getCurrentFocus(), texts);
        return texts.isEmpty() ? "" : texts.get(0).getText().toString();
    }

    /**
     * Owner (2026-12-29): "have expand and collapse settings that rely on each other, like the stream health visibility
     * needs to be on to set the stream health position". On the TV and the website, at once, and the highlight and an
     * open list of choices never stay with a setting that has gone.
     */
    @Test
    public void aSettingThatDependsOnAnotherIsOnlyThereWhileThatIsOn() {
        Runnable set = Reach.keep(Reach.prefs("worldtv"), "set_health", "set_device", "set_captions");
        Reach.prefs("worldtv").edit().putString("set_health", "off").putString("set_device", "off").putString("set_captions", "off").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            scenario.onActivity(a -> {
                Reach.call(a, "showSettings");
                SettingsModel m = (SettingsModel) Reach.field(a, "settingsModel");
                String[][] on = {{"health", "on", "2", "Stream health position"}, {"device", "on", "2", "Device status position"},
                        {"captions", "system", "4", "Size"}, {"captions", "on", "4", "Placement"}};
                try {
                    for (String[] o : on) {
                        int section = Integer.parseInt(o[2]);
                        assertTrue(m.set(o[0], "off"));
                        assertFalse(o[3] + " while off", shown(a, section).contains(o[3]));
                        assertFalse(o[3] + " on the website while off", section(m.json().getJSONObject(section)).contains(o[3]));
                        assertTrue(m.set(o[0], o[1]));
                        assertTrue(o[3] + " while " + o[1], shown(a, section).contains(o[3]));
                        assertTrue(o[3] + " on the website while " + o[1], section(m.json().getJSONObject(section)).contains(o[3]));
                    }
                } catch (JSONException e) {
                    throw new AssertionError(e);
                }
            });
            // The highlight is on Stream health position (or on Placement, with Size above it gone too), then its
            // choices are open, when the website turns off what it depends on.
            for (String[] o : new String[][]{{"health", "2", "Stream health position", "Stream health"}, {"captions", "4", "Placement", "Show captions"}}) for (boolean open : new boolean[]{false, true}) {
                int section = Integer.parseInt(o[1]);
                scenario.onActivity(a -> {
                    ((SettingsModel) Reach.field(a, "settingsModel")).set(o[0], "on");
                    shown(a, section);
                });
                assertTrue("the position never had the highlight", Reach.waitFor(scenario, a -> { // once it is laid out
                    Reach.call(a, "focusSettingsRow", shown(a, section).indexOf(o[2]));
                    return title(a).equals(o[2]);
                }));
                scenario.onActivity(a -> {
                    if (open) {
                        a.getCurrentFocus().dispatchKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DPAD_CENTER));
                        assertTrue("its choices didn't open", (boolean) Reach.call(a, "listPickerShowing"));
                    }
                    ((SettingsModel) Reach.field(a, "settingsModel")).set(o[0], "off");
                    assertFalse("its choices are still open", (boolean) Reach.call(a, "listPickerShowing"));
                    assertEquals("the highlight goes to the one above", o[3], title(a));
                });
            }
        } finally {
            set.run();
        }
    }

    /** Every setting's description on the TV, in the menu language now: its row's second line. */
    private static List<String> descriptions(MainActivity a) {
        List<String> out = new ArrayList<>();
        int sections = ((List<?>) Reach.field(a, "settingsNavItems")).size();
        for (int i = 0; i < sections; i++) {
            ((android.view.View) ((List<?>) Reach.field(a, "settingsNavItems")).get(i)).requestFocus();
            for (Object row : (List<?>) Reach.call(a, "sectionRows")) {
                List<TextView> texts = new ArrayList<>();
                texts((android.view.ViewGroup) row, texts);
                if (texts.size() > 2) out.add(texts.get(1).getText().toString());
            }
        }
        return out;
    }

    private static void texts(android.view.ViewGroup in, List<TextView> out) {
        for (int i = 0; i < in.getChildCount(); i++) {
            if (in.getChildAt(i) instanceof TextView) out.add((TextView) in.getChildAt(i));
            else if (in.getChildAt(i) instanceof android.view.ViewGroup) texts((android.view.ViewGroup) in.getChildAt(i), out);
        }
    }

    /**
     * Owner (2026-12-29): "don't use colons or semi-colons in settings descriptions. Also don't use dots to separate
     * sentences". In every menu language; a time (8:00) and a version (2026.12.15) keep theirs.
     * Only syncing's says what it needs in a sentence of its own, Low memory mode's when it turns on, and the backup's is worded as Sidestream's (owner, the same day).
     */
    @Test
    public void aDescriptionIsOneSentenceWithoutColons() {
        Runnable set = Reach.keep(Reach.prefs("worldtv"), "set_lang", "set_health", "set_device", "set_captions");
        boolean site = WebAccess.siteOn(Reach.prefs("worldtv")), code = WebAccess.codeOn(Reach.prefs("worldtv"));
        List<String> wrong = new ArrayList<>();
        try {
            for (int i = 1; i < I18n.CODES.length; i++) { // the first is the TV's own
                String lang = I18n.CODES[i];
                Reach.prefs("worldtv").edit().putString("set_lang", lang).putString("set_health", "on").putString("set_device", "on").putString("set_captions", "on").commit();
                WebAccess.turnSite(Reach.prefs("worldtv"), true);
                WebAccess.turnCode(Reach.prefs("worldtv"), true);
                try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
                    Reach.opened(scenario);
                    List<String> all = Reach.read(scenario, a -> {
                        Reach.call(a, "showSettings");
                        List<String> both = descriptions(a);
                        WebAccess.turnCode(Reach.prefs("worldtv"), false); // the code's setting says something else then
                        Reach.call(a, "showSettingsAsTheyAre");
                        List<String> off = descriptions(a);
                        assertEquals(lang + ": the code's text", both.size(), off.size());
                        assertNotEquals(lang + ": the code's text", both, off);
                        both.addAll(off);
                        return both;
                    });
                    assertTrue(lang + ": only " + all, all.size() > 50);
                    for (String d : all) {
                        if (d.matches("(?s).*[,，、].*") && !needsItsComma(d)) wrong.add(lang + ": a comma: " + d);
                        String bare = d.replaceAll("[0-9]+([:.][0-9]+)+", "").replaceAll("[ap]\\.[ \u00a0\u202f]?m\\.|(vorm|nachm)\\.|\\p{L}\\.\\p{L}\\.", "");
                        if (d.equals(I18n.t("Use your phone or computer. Press OK to see how"))) continue;
                        if (d.equals(I18n.t("Helps a TV run smoothly by loading less of a stream ahead but it may pause more often on a slow connection. Turns on automatically when the TV runs low on memory."))) continue;
                        if (d.equals(I18n.t("Copy your setup to or from another TV on your home network. Turn on the other TV and open WorldTV. Select Allow on that TV when asked."))) continue;
                        if (bare.matches("(?s).*([:;：；·।]|[.。](?=.*\\S)).*")) wrong.add(lang + ": " + d);
                    }
                }
            }
        } finally {
            set.run();
            WebAccess.turnCode(Reach.prefs("worldtv"), code);
            WebAccess.turnSite(Reach.prefs("worldtv"), site);
            I18n.set("en"); // else the last one stays for the tests after this
        }
        assertEquals("", String.join("\n", wrong));
    }

    /** Owner (2026-12-29): Recently played remembers 10 unless told otherwise, and Settings shows that. */
    @Test
    public void tenRecentlyPlayedAreKeptByDefault() {
        Runnable set = Reach.keep(Reach.prefs("worldtv"), "set_recentCount");
        Reach.prefs("worldtv").edit().remove("set_recentCount").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            scenario.onActivity(a -> {
                assertEquals(10, (int) Reach.call(a, "recentLimit"));
                Reach.call(a, "showSettings");
                ((android.view.View) ((List<?>) Reach.field(a, "settingsNavItems")).get(1)).requestFocus(); // Browsing
                for (Object row : (List<?>) Reach.call(a, "sectionRows")) {
                    List<TextView> texts = new ArrayList<>();
                    texts((android.view.ViewGroup) row, texts);
                    if (texts.get(0).getText().toString().equals("Recently played")) {
                        assertEquals("10  ›", texts.get(texts.size() - 1).getText().toString());
                        return;
                    }
                }
                fail("no Recently played in Browsing");
            });
        } finally {
            set.run();
        }
    }

    /** Refresh lists: nothing sooner than daily, and an older version's 6 or 12 hours are that now, shown and done. */
    @Test
    public void listsAreRefreshedDailyAtMost() {
        Runnable set = Reach.keep(Reach.prefs("worldtv"), "set_refreshHours");
        long was = TvRepository.maxAgeMs;
        try {
            Reach.prefs("worldtv").edit().putString("set_refreshHours", "6").commit();
            try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
                Reach.opened(scenario);
                assertEquals(24 * 3_600_000L, TvRepository.maxAgeMs);
                String page = Reach.read(scenario, a -> {
                    try {
                        return ((SettingsModel) Reach.field(a, "settingsModel")).json().getJSONObject(3).toString();
                    } catch (JSONException e) {
                        throw new AssertionError(e);
                    }
                });
                for (String choice : new String[]{"Daily", "Every 3 days", "Weekly", "Every 14 days", "Every 30 days"}) assertTrue(choice, page.contains("\"" + choice + "\""));
                assertEquals("shown as Daily, so that Weekly can be chosen", "24", Reach.prefs("worldtv").getString("set_refreshHours", null));
                assertTrue("in " + page, !page.contains("Every 6 hours") && !page.contains("Every 12 hours"));
            }
        } finally {
            set.run();
            TvRepository.maxAgeMs = was;
        }
    }

    private static int at(List<String> titles, String title) {
        for (int i = 0; i < titles.size(); i++) if (titles.get(i).endsWith("  " + title)) return i;
        return -1;
    }

    /** Previous channel is right below Change channel; in multi-view the layout comes first and what takes a stream away last. */
    @Test
    public void theOptionsAreInASensibleOrder() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> three = Reach.playFullScreen(scenario, 3);
            scenario.onActivity(a -> {
                Reach.call(a, "play", three, 2, true);
                Reach.call(a, "showQuickMenu");
                List<String> one = Reach.optionTitles(a);
                int change = at(one, "Change channel");
                assertTrue(one.toString(), change >= 0);
                assertEquals(one.toString(), change + 1, at(one, "Previous channel"));
                Reach.call(a, "hideQuickMenu");
                Reach.call(a, "addMultiViewStream", three, 1);
            });
            assertTrue("multi-view didn't start", Reach.waitFor(scenario, a -> (int) Reach.field(a, "splitCount") == 2));
            scenario.onActivity(a -> {
                Reach.call(a, "showQuickMenu");
                List<String> two = Reach.optionTitles(a);
                int layout = at(two, "Layout"), full = at(two, "Watch this one full screen");
                assertEquals("right after Groups: " + two, at(two, "Groups") + 1, layout);
                assertTrue(two.toString(), full > layout);
                assertEquals(two.toString(), full + 1, at(two, "Remove this stream"));
                assertEquals(two.toString(), full + 2, at(two, "Sleep timer"));
                assertEquals("each once: " + two, new java.util.HashSet<>(two).size(), two.size());
                Reach.call(a, "hideQuickMenu");
                Reach.call(a, "exitSplitScreen", true);
                PanePlayers.stop(a);
            });
        }
    }
}
