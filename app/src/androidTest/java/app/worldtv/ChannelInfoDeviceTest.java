package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

/**
 * Full screen's channel info names the channel by its name alone: no number of its entry in the list in front
 * (owner, 2026-12-28: "you can remove the entry number from the screen overlay"; until then "2    Name" for the
 * second of the list it was started from).
 */
@RunWith(AndroidJUnit4.class)
public class ChannelInfoDeviceTest {
    /** What the info's first line says, without the mark of a channel that is in a group. */
    private static String named(MainActivity a) {
        assertTrue("the channel's info isn't up", ((View) Reach.field(a, "infoBar")).isShown());
        return ((TextView) Reach.field(a, "infoName")).getText().toString().replace("   📁", "");
    }

    @Test
    public void theChannelsNameHasNoEntryNumberInFront() {
        Runnable putBack = Reach.keepPlays(), settings = Reach.keep(Reach.prefs("worldtv"), "set_infoSecs");
        Reach.prefs("worldtv").edit().putString("set_infoSecs", "10").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> three = Reach.playFullScreen(scenario, 3); // the first of a list of three
            scenario.onActivity(a -> {
                Reach.call(a, "showInfo");
                assertEquals(three.get(0).name, named(a));
            });
            scenario.onActivity(a -> Reach.call(Reach.call(a, "active"), "zap", 1)); // ▼: the second
            assertTrue("the next channel never came", Reach.waitFor(scenario, a -> ((Channel) Reach.field(Reach.call(a, "active"), "channel")) == three.get(1)));
            scenario.onActivity(a -> {
                Reach.call(a, "showInfo");
                assertEquals(three.get(1).name, named(a));
            });
            Reach.exitFullScreen(scenario);
        } finally {
            settings.run();
            putBack.run();
        }
    }

    private static View view(MainActivity a, String field) {
        return (View) Reach.field(a, field);
    }

    /** Owner (2026-12-30): "remove the blue behind the overlay": a grey picture only gets darker under it, from no edge at its top to nearly black. */
    @Test
    public void theInfoLiesOnAFadeWithoutAColour() {
        android.graphics.drawable.Drawable fade = MainActivity.infoFade();
        fade.setBounds(0, 0, 1920, 400);
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(1920, 400, android.graphics.Bitmap.Config.ARGB_8888);
        b.eraseColor(0xFF808080);
        fade.draw(new android.graphics.Canvas(b));
        for (int x : new int[]{330, 960, 1800}) {
            for (int y : new int[]{0, 100, 200, 300, 399}) {
                int c = b.getPixel(x, y);
                assertEquals(x + ", " + y + ": " + Integer.toHexString(c), android.graphics.Color.red(c), android.graphics.Color.blue(c), 2);
            }
            assertTrue("an edge over the picture", android.graphics.Color.red(b.getPixel(x, 0)) > 122);
            assertTrue("the words' background is too light", android.graphics.Color.red(b.getPixel(x, 300)) < 30);
        }
        b.recycle();
    }

    private static int cardHeight(MainActivity a) {
        View card = view(a, "infoCard");
        card.measure(View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
        return card.getMeasuredHeight();
    }

    private static String said(MainActivity a, String field) {
        return ((TextView) Reach.field(a, field)).getText().toString();
    }

    /**
     * The card (owner, 2026-12-29): the logo, the name, and the program on now with how far it is and how long is left;
     * small, without its description or the next one ("it's too big", "I don't need to know what's next"). Without a
     * program that takes no room, and the card is lower.
     */
    @Test
    public void theCardIsLowAndCenteredAndLowerWithoutAProgram() {
        Runnable putBack = Reach.keepPlays(), settings = Reach.keep(Reach.prefs("worldtv"), "set_infoSecs");
        Reach.prefs("worldtv").edit().putString("set_infoSecs", "10").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.playFullScreen(scenario, 1);
            long now = System.currentTimeMillis(), min = 60_000;
            Guide.Program on = new Guide.Program(now - 30 * min, now + 30 * min, "Hot Day", "Cheetahs look for shade.");
            scenario.onActivity(a -> {
                Reach.call(a, "showInfo");
                Reach.call(a, "showInfoProgram", on, now);
                assertTrue("a channel has its logo", view(a, "infoLogo").isShown());
                assertTrue("a box over the picture", view(a, "infoCard").getBackground() == null); // owner, 2026-12-29: slate there is "kinda ugly"
                assertEquals("Hot Day", said(a, "infoProgram"));
                assertTrue(said(a, "infoTime"), said(a, "infoTime").endsWith("30 min left"));
                assertEquals("half of it is over", 5_000, ((android.graphics.drawable.Drawable) Reach.field(a, "infoProgress")).getLevel());
                int full = cardHeight(a); // all in one go: what really plays may bring its own program any moment
                Reach.call(a, "showInfoProgram", null, now);
                assertEquals("the program keeps its room", View.GONE, view(a, "infoNow").getVisibility());
                float dp = a.getResources().getDisplayMetrics().density;
                assertTrue("the card is " + full / dp + " dp high", full <= 105 * dp);
                assertTrue("the card is as high without a program: " + cardHeight(a) + ", with one " + full, cardHeight(a) < full);
            });
            // Along most of the bottom, with the same room at both sides (owner, 2026-12-29).
            assertTrue("the card never got its place", Reach.waitFor(scenario, a -> view(a, "infoCard").getWidth() > 0));
            scenario.onActivity(a -> {
                View card = view(a, "infoCard");
                int[] at = new int[2];
                card.getLocationInWindow(at);
                int screen = a.getWindow().getDecorView().getWidth();
                assertEquals("the card isn't centered", at[0], screen - at[0] - card.getWidth(), 2);
                assertTrue("the card is " + card.getWidth() + " of " + screen, card.getWidth() >= screen * 0.85f && card.getWidth() < screen);
            });
            Reach.exitFullScreen(scenario);
        } finally {
            settings.run();
            putBack.run();
        }
    }

    /** It closes when Settings says, however long the program's description is (owner, 2026-12-29: it "doesn't auto close"). */
    @Test
    public void theInfoClosesByItselfWithALongDescriptionToo() {
        Runnable putBack = Reach.keepPlays(), settings = Reach.keep(Reach.prefs("worldtv"), "set_infoSecs");
        Reach.prefs("worldtv").edit().putString("set_infoSecs", "3").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.playFullScreen(scenario, 1);
            StringBuilder words = new StringBuilder();
            for (int i = 0; i < 80; i++) words.append("word ");
            long now = System.currentTimeMillis();
            scenario.onActivity(a -> {
                Reach.call(a, "showInfo");
                Reach.call(a, "showInfoProgram", new Guide.Program(now - 60_000, now + 60_000, "Hot Day", words.toString()), now);
                assertTrue(view(a, "infoBar").isShown());
            });
            assertTrue("still open after twice its 3 seconds", Reach.waitFor(scenario, a -> !view(a, "infoBar").isShown(), 6_000));
            Reach.exitFullScreen(scenario);
        } finally {
            settings.run();
            putBack.run();
        }
    }
}
