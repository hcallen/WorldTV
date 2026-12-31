package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** My channels' and My stations' first row: the form that adds one of the viewer's own by its link. */
@RunWith(AndroidJUnit4.class)
public class AddChannelFormTest {
    private static final String NAME = "Added by the form";

    @Before
    public void onTheMenu() {
        Reach.startOnTheMenu();
    }

    private static boolean form(MainActivity a) {
        return (boolean) Reach.call(a, "addCustomShowing");
    }

    private static boolean focused(MainActivity a, String view) {
        return ((View) Reach.field(a, view)).isFocused();
    }

    /** Fills the form in, as the keyboard's Next goes through it, and leaves the highlight on Save. */
    private static void fill(ActivityScenario<MainActivity> scenario, String link) {
        Keys.type(scenario, "addName", NAME, EditorInfo.IME_ACTION_NEXT);
        link(scenario, link);
    }

    private static void link(ActivityScenario<MainActivity> scenario, String link) {
        Keys.type(scenario, "addLink", link, EditorInfo.IME_ACTION_DONE);
        assertTrue("the keyboard's Done should go to Save", Reach.read(scenario, a -> focused(a, "addSaveButton")));
        Keys.keyboardGone(scenario);
    }

    private static void open(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(a -> {
            Reach.channelList(a).requestFocus();
            Reach.channelList(a).setSelection(0);
        });
        Keys.ok();
        assertTrue("the first row didn't open the form", Reach.waitFor(scenario, AddChannelFormTest::form, 5_000));
        assertTrue("it doesn't start on the name", Reach.read(scenario, a -> focused(a, "addName")));
    }

    private static List<String> own(ActivityScenario<MainActivity> scenario, boolean radio) {
        return Reach.read(scenario, a -> Waits.names((List<?>) Reach.call(Reach.field(a, "customs"), "list", radio)));
    }

    /** A group's name is typed with Save in sight: the keyboard takes the lower half of the screen (found 2026-12-30: it lay over Save). */
    @Test
    public void saveOfAGroupsNameIsOverTheKeyboard() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "askGroupName", "New group", "", null, null));
            assertTrue("the form isn't laid out", Reach.waitFor(scenario, a -> form(a) && ((View) Reach.field(a, "addSaveButton")).getHeight() > 0, 5_000));
            int[] ends = Reach.read(scenario, a -> {
                View save = (View) Reach.field(a, "addSaveButton");
                int[] at = new int[2];
                save.getLocationOnScreen(at);
                return new int[]{at[1] + save.getHeight(), save.getRootView().getHeight()};
            });
            assertTrue("Save ends at " + ends[0] + " of " + ends[1], ends[0] > 0 && ends[0] <= ends[1] / 2);
            scenario.onActivity(a -> Reach.call(a, "hideAddCustom"));
        }
    }

    /** What isn't a link is told, and the form stays; BACK and Cancel add nothing; Save adds it, with the highlight on it, in TV and in Radio. */
    @Test
    public void theFormAddsAChannelByItsLink() {
        for (boolean radio : new boolean[]{false, true}) {
            String link = "https://example.invalid/form-" + radio + (radio ? ".mp3" : ".m3u8");
            try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
                Reach.tv(scenario);
                if (radio) scenario.onActivity(a -> Reach.call(a, "switchMode", true));
                assertTrue("the menu never came", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "radioMode") == radio && Reach.leftMenu(a).getCount() > 0
                        && (!radio || Reach.field(a, "radioCountries") instanceof List && !((List<?>) Reach.field(a, "radioCountries")).isEmpty()), 60_000)); // Radio's menu is made again as they come
                Keys.open(scenario, Group.CUSTOM);
                assertTrue("no row to add one", Reach.waitFor(scenario, a -> Reach.channelList(a).getCount() > 0));
                List<String> before = own(scenario, radio);
                try {
                    open(scenario);
                    String title = Reach.read(scenario, a -> ((TextView) Reach.field(a, "addTitle")).getText().toString());
                    assertTrue(title, title.endsWith(I18n.t(radio ? "Add a station" : "Add a channel")));
                    fill(scenario, "not a link");
                    List<String> said = Reach.messages(scenario, Keys::ok);
                    assertTrue("said: " + said + "; " + Reach.read(scenario, a -> "the note: " + Reach.field(Reach.field(a, "busy"), "said") + ", highlight: " + a.getCurrentFocus()
                            + ", the form's: " + form(a) + ", the window's: " + a.hasWindowFocus() + ", the link: " + ((TextView) Reach.field(a, "addLink")).getText()
                            + ", busy: " + Reach.call(Reach.field(a, "form"), "busy")), said.contains(I18n.t("Enter a link that starts with http:// or https://")));
                    assertTrue("the form should stay, on the link", Reach.read(scenario, a -> form(a) && focused(a, "addLink")));

                    link(scenario, link);
                    Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
                    assertTrue("▶ should go to Cancel", Reach.read(scenario, a -> focused(a, "addCancelButton")));
                    Keys.ok();
                    assertTrue("Cancel should close it", Reach.waitFor(scenario, a -> !form(a), 5_000));
                    open(scenario);
                    fill(scenario, link);
                    Keys.back();
                    assertTrue("BACK should close it", Reach.waitFor(scenario, a -> !form(a), 5_000));
                    assertEquals("added without Save", before, own(scenario, radio));

                    open(scenario);
                    fill(scenario, link);
                    said = Reach.messages(scenario, () -> {
                        Keys.ok();
                        assertTrue("Save should close it", Reach.waitFor(scenario, a -> !form(a), 10_000));
                    });
                    assertTrue("said: " + said, said.contains(I18n.f("Added %s", NAME)));
                    assertEquals(before.size() + 1, own(scenario, radio).size());
                    assertTrue("the highlight isn't on it", Reach.waitFor(scenario, a -> {
                        int row = Reach.channelList(a).getSelectedItemPosition() - ((List<?>) Reach.field(a, "shownCountries")).size();
                        return Reach.channelList(a).hasFocus() && row >= 0 && row < Reach.shown(a).size() && Reach.shown(a).get(row).name.equals(NAME);
                    }, 5_000));
                } finally {
                    scenario.onActivity(a -> {
                        Object customs = Reach.field(a, "customs");
                        for (Object c : new ArrayList<>((List<?>) Reach.call(customs, "list", radio))) {
                            if (((Channel) c).name.equals(NAME)) Reach.call(customs, "remove", c);
                        }
                        Reach.call(a, "switchMode", false);
                    });
                }
            }
        }
    }

    /** ▲ from Save goes back to the link, for another look at it. */
    @Test
    public void upFromSaveGoesBackToTheLink() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Keys.open(scenario, Group.CUSTOM);
            open(scenario);
            fill(scenario, "https://example.invalid/up");
            Reach.press(KeyEvent.KEYCODE_DPAD_UP);
            assertTrue("▲ should go to the link", Reach.read(scenario, a -> focused(a, "addLink")));
            assertEquals("what was typed", Arrays.asList(NAME, "https://example.invalid/up"), Reach.read(scenario, a -> Arrays.asList(
                    ((TextView) Reach.field(a, "addName")).getText().toString(), ((TextView) Reach.field(a, "addLink")).getText().toString())));
            scenario.onActivity(a -> Reach.call(a, "hideAddCustom"));
        }
    }
}
