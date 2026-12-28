package app.worldtv;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

import static org.junit.Assert.*;

/**
 * Start in has TV groups and Radio groups (owner, 2026-12-28: "add startup options from TV Groups and Radio Groups"):
 * WorldTV opens in that mode, on its Groups page.
 */
@RunWith(AndroidJUnit4.class)
public class StartInGroupsDeviceTest {
    private Runnable putBack;

    @Before
    public void startOnTheMenu() {
        Runnable played = Reach.keepPlays(), set = Reach.keep(Reach.prefs("worldtv"), "set_startMode");
        boolean radio = Reach.prefs("worldtv").getBoolean("radioMode", false);
        putBack = () -> {
            played.run();
            set.run();
            Reach.prefs("worldtv").edit().putBoolean("radioMode", radio).commit();
        };
        Reach.startOnTheMenu();
    }

    @After
    public void restore() {
        putBack.run();
    }

    /** Starts WorldTV as it was left in the other mode, and says where it opened: its mode and the open list's kind. */
    private static int[] opensIn(String startIn, boolean leftInRadio) {
        Reach.prefs("worldtv").edit().putString("set_startMode", startIn).putBoolean("radioMode", leftInRadio).commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            return Reach.read(scenario, a -> {
                Group open = (Group) Reach.field(a, "currentGroup");
                Group lit = ((List<Group>) Reach.field(a, "groups")).get(Reach.leftMenu(a).getSelectedItemPosition());
                assertSame("the menu's entry of the open list", open, lit);
                return new int[]{(boolean) Reach.field(a, "radioMode") ? 1 : 0, open.type};
            });
        }
    }

    @Test
    public void tvGroupsOpensOnTvsGroupsPage() {
        int[] at = opensIn("tvGroups", true);
        assertEquals("in TV, though it was left in Radio", 0, at[0]);
        assertEquals("on the Groups page", Group.GROUPS, at[1]);
    }

    @Test
    public void radioGroupsOpensOnRadiosGroupsPage() {
        int[] at = opensIn("radioGroups", false);
        assertEquals("in Radio, though it was left in TV", 1, at[0]);
        assertEquals("on the Groups page", Group.GROUPS, at[1]);
    }

    @Test
    public void tvAndRadioStillOpenOnSearchAndBrowse() {
        int[] tv = opensIn("tv", true), radio = opensIn("radio", false);
        assertArrayEquals(new int[]{0, Group.SEARCH}, tv);
        assertArrayEquals(new int[]{1, Group.SEARCH}, radio);
    }

    /** A screen that Android only builds anew (another language, a restored backup) stays on the list it showed. */
    @Test
    public void aScreenBuiltAnewStaysOnItsList() {
        Reach.prefs("worldtv").edit().putString("set_startMode", "tvGroups").putBoolean("radioMode", false).commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            scenario.onActivity(a -> {
                for (Group g : (List<Group>) Reach.field(a, "groups")) if (g.type == Group.RECENT) Reach.call(a, "openGroup", g);
            });
            assertEquals(Group.RECENT, (int) Reach.read(scenario, a -> ((Group) Reach.field(a, "currentGroup")).type));
            scenario.recreate();
            Reach.opened(scenario);
            assertEquals("back on Recent, not on Groups", Group.RECENT,
                    (int) Reach.read(scenario, a -> ((Group) Reach.field(a, "currentGroup")).type));
        }
    }

    /** Settings lists the two after TV and Radio, and so does the website: one definition for both. */
    @Test
    public void startInListsBoth() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            String page;
            try {
                page = Reach.page(Reach.websitePort(scenario), "/settings.json", null);
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            }
            int tv = page.indexOf("\"TV groups\""), radio = page.indexOf("\"Radio groups\""), left = page.indexOf("\"Where you left off\"");
            assertTrue("in the settings the website shows: " + (page.length() > 300 ? page.substring(0, 300) : page), left >= 0 && tv > left && radio > tv);
        }
    }
}
