package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Making, renaming, deleting and changing between groups, on the Groups page and from Hold OK on a channel. */
@RunWith(AndroidJUnit4.class)
public class GroupManageTest {
    private static final String ONE = "Manage one", TWO = "Manage two";
    private Runnable groups, state, plays;

    @Before
    public void keep() {
        groups = Reach.keep(Reach.prefs("worldtv"), "groups");
        state = Reach.keep(Reach.prefs("worldtv_state"), "group");
        plays = Reach.keepPlays();
        Reach.startOnTheMenu();
        Reach.prefs("worldtv").edit().putString("groups", "[]").commit();
        Reach.prefs("worldtv_state").edit().remove("group").commit();
    }

    @After
    public void putBack() {
        groups.run();
        state.run();
        plays.run();
    }

    private static ChannelGroups groups(MainActivity a) {
        return (ChannelGroups) Reach.field(a, "channelGroups");
    }

    private static List<String> names(ActivityScenario<MainActivity> scenario) {
        return Reach.read(scenario, a -> groups(a).names(false));
    }

    private static String openGroup(MainActivity a) {
        return (String) Reach.call(a, "openGroupName", false);
    }

    /** OK on one of the chips above the group's channels. */
    private static void chip(ActivityScenario<MainActivity> scenario, String tag) {
        assertTrue("no chip " + tag, Reach.waitFor(scenario, a -> Reach.chip(a, "browseCountryRow", tag) != null, 5_000));
        scenario.onActivity(a -> Reach.chip(a, "browseCountryRow", tag).requestFocus());
        Keys.ok();
    }

    /** Types the name the form asks for, and Done on the keyboard. */
    private static void name(ActivityScenario<MainActivity> scenario, String was, String name) {
        assertTrue("no form for the name", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "addCustomShowing"), 5_000));
        scenario.onActivity(a -> {
            assertEquals("the name it starts with", was, ((TextView) Reach.field(a, "addName")).getText().toString());
            assertFalse("a group has no link", ((View) Reach.field(a, "addLink")).isShown());
        });
        Keys.type(scenario, "addName", name, EditorInfo.IME_ACTION_DONE);
        assertTrue("Done should close the form", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "addCustomShowing"), 5_000));
        Keys.keyboardGone(scenario);
    }

    /** New group with none there yet and from the list of groups, a name that is taken, Rename, choosing another group, and Delete, which asks first. */
    @Test
    public void aGroupIsMadeRenamedChosenAndDeleted() {
        String taken = I18n.t("A group with this name already exists");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Keys.open(scenario, Group.GROUPS);
            chip(scenario, "group"); // with no group it is New group
            name(scenario, "", ONE);
            assertEquals(Collections.singletonList(ONE), names(scenario));
            chip(scenario, "group");
            Keys.choose(scenario, "new");
            name(scenario, "", TWO);
            assertEquals(Arrays.asList(ONE, TWO), names(scenario));
            assertEquals("the new one is open", TWO, Reach.read(scenario, GroupManageTest::openGroup));

            chip(scenario, "group");
            Keys.choose(scenario, "new");
            assertTrue("nothing said that the name is taken", Reach.messages(scenario, () -> name(scenario, "", ONE)).contains(taken));
            assertEquals("a second group of one name", Arrays.asList(ONE, TWO), names(scenario));

            chip(scenario, "edit");
            Keys.choose(scenario, "rename");
            assertTrue("nothing said that the name is taken", Reach.messages(scenario, () -> name(scenario, TWO, ONE)).contains(taken));
            assertEquals("renamed to a name that is taken", Arrays.asList(ONE, TWO), names(scenario));
            chip(scenario, "edit");
            Keys.choose(scenario, "rename");
            name(scenario, TWO, "Manage renamed");
            assertEquals(Arrays.asList(ONE, "Manage renamed"), names(scenario));
            assertEquals("it stays open", "Manage renamed", Reach.read(scenario, GroupManageTest::openGroup));

            chip(scenario, "group");
            Keys.choose(scenario, "0");
            assertEquals("the group chosen isn't open", ONE, Reach.read(scenario, GroupManageTest::openGroup));

            chip(scenario, "edit");
            Keys.choose(scenario, "delete");
            Keys.choose(scenario, "cancel");
            assertEquals("Cancel deleted it", Arrays.asList(ONE, "Manage renamed"), names(scenario));
            chip(scenario, "edit");
            Keys.choose(scenario, "delete");
            Keys.choose(scenario, "yes");
            assertEquals(Collections.singletonList("Manage renamed"), names(scenario));
            assertEquals("the other one is open now", "Manage renamed", Reach.read(scenario, GroupManageTest::openGroup));
        }
    }

    /** Hold OK, Menu and Bookmark on a channel open its groups at once (owner, 2026-12-29), without Watch full screen, which OK does: Favorites without typing when there are none, taking it out again, and a new one by name. */
    @Test
    public void aChannelGoesIntoItsFirstGroupsFromTheList() {
        Channel c = Customs.make(false, "Manage channel", "https://example.invalid/manage", null);
        String favorites = I18n.t("Favorites");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                Recents recents = (Recents) Reach.field(a, "recents");
                recents.clear();
                recents.add(c);
            });
            Keys.open(scenario, Group.RECENT);
            assertTrue("Recent never listed it", Reach.waitFor(scenario, a -> Reach.shown(a).size() == 1 && Reach.channelList(a).hasFocus()));

            Reach.hold(KeyEvent.KEYCODE_DPAD_CENTER);
            assertEquals("its groups", Arrays.asList("first", "new"), Reach.read(scenario, GroupManageTest::choices));
            Keys.back();
            assertTrue("BACK goes back to the list", Reach.waitFor(scenario, a -> Reach.channelList(a).hasFocus()));
            Reach.hold(KeyEvent.KEYCODE_DPAD_CENTER);
            List<String> said = Reach.messages(scenario, () -> Keys.choose(scenario, "first"));
            assertTrue("said: " + said, said.contains(c.name + "  ·  Added to " + favorites));
            assertEquals(Collections.singletonList(favorites), names(scenario));
            assertEquals(Collections.singletonList(c.name), in(scenario, favorites));
            assertTrue("the highlight isn't back in the list", Reach.read(scenario, a -> Reach.channelList(a).hasFocus()));

            Keys.give(scenario, KeyEvent.KEYCODE_MENU);
            Keys.choose(scenario, "0");
            assertTrue("it is still in " + favorites, in(scenario, favorites).isEmpty());

            Keys.give(scenario, KeyEvent.KEYCODE_BOOKMARK);
            Keys.choose(scenario, "new");
            name(scenario, "", ONE);
            assertEquals(Collections.singletonList(c.name), in(scenario, ONE));
        }
    }

    /** What the open pop-up offers. */
    private static List<String> choices(MainActivity a) {
        List<String> out = new ArrayList<>();
        for (Object item : (List<?>) Reach.field(a, "listPickerItems")) out.add(((String[]) item)[0]);
        return out;
    }

    private static List<String> in(ActivityScenario<MainActivity> scenario, String group) {
        return Reach.read(scenario, a -> Waits.names(groups(a).list(group, false)));
    }
}
