package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.view.ViewGroup;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Calendar;
import java.util.List;

/** What Stats and the year's recap tell, from times made up for the test. */
@RunWith(AndroidJUnit4.class)
public class StatsPageTest {
    private Runnable plays;

    @Before
    public void keep() {
        plays = Reach.keepPlays();
        Reach.startOnTheMenu(); // nothing plays, so nothing is added meanwhile
    }

    @After
    public void putBack() {
        plays.run();
    }

    /** What the row with this title says at its end. */
    private static String value(MainActivity a, String title) {
        ViewGroup col = (ViewGroup) Reach.field(a, "statsCol");
        for (int i = 0; i < col.getChildCount(); i++) {
            List<String> texts = Reach.texts(col.getChildAt(i));
            if (texts.size() > 1 && texts.get(0).equals(I18n.t(title))) return texts.get(texts.size() - 1);
        }
        throw new AssertionError("no row " + title + " in " + Reach.texts(col));
    }

    private static boolean recap(MainActivity a) {
        return (boolean) Reach.call(a, "statsShowing") && (boolean) Reach.field(a, "statsRecap");
    }

    /** Three hours of TV on two channels and one of radio, today: Stats adds them up, OK on its first row opens the recap, and BACK goes back. */
    @Test
    public void statsAndTheRecapTellWhatWasPlayed() {
        Reach.statsPrefs().edit().remove(Stores.STATS).commit();
        String year = I18n.f("Your %d in WorldTV", Calendar.getInstance().get(Calendar.YEAR));
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                Stats stats = (Stats) Reach.field(a, "stats");
                assertEquals("the test starts from nothing", 0, stats.total(false) + stats.total(true));
                stats.add(new Channel(false, "stats-page-long", "Stats long"), null, null, 2 * 3_600_000L);
                stats.add(new Channel(false, "stats-page-short", "Stats short"), null, null, 3_600_000L);
                stats.add(new Channel(true, "stats-page-radio", "Stats radio"), null, null, 3_600_000L);
                stats.addBytes(false, 5_000_000L);
                Reach.call(a, "showStats");
                assertEquals(I18n.f("%d h %d min", 3, 0), value(a, "Watched in total"));
                assertEquals(I18n.f("%d h %d min", 1, 0), value(a, "Listened in total"));
                assertEquals("2", value(a, "Channels watched"));
                assertEquals("1", value(a, "Stations listened to"));
                assertEquals(I18n.t("1 day"), value(a, "Current streak"));
                assertEquals("5.0 MB", value(a, "Total"));
                assertEquals("the longest first", I18n.f("%d h %d min", 2, 0), value(a, "1.  Stats long"));
                assertEquals(I18n.f("%d h %d min", 1, 0), value(a, "2.  Stats short"));
                assertEquals(I18n.f("%d h %d min", 1, 0), value(a, "1.  Stats radio"));
            });
            assertTrue("the highlight never came to the recap's row", Reach.waitFor(scenario, a -> {
                View f = a.getCurrentFocus();
                return f != null && Reach.texts(f).get(0).endsWith(year);
            }, 5_000));
            Keys.ok();
            assertTrue("OK should open the recap", Reach.waitFor(scenario, StatsPageTest::recap, 5_000));
            scenario.onActivity(a -> {
                assertEquals("TV and radio together", I18n.f("%d h %d min", 4, 0), value(a, "Time tuned in"));
                assertEquals(I18n.t("1 day"), value(a, "Days you tuned in"));
                assertEquals("5.0 MB", value(a, "Data used"));
                assertEquals(I18n.f("%d h %d min", 4, 0), value(a, "Busiest month"));
                assertEquals(I18n.f("%d h %d min", 4, 0), value(a, "Busiest day"));
                assertEquals(I18n.f("%d h %d min", 2, 0), value(a, "1.  Stats long"));
            });
            Keys.back();
            assertTrue("BACK should go back to Stats", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "statsShowing") && !recap(a), 5_000));
        }
    }

    /** Under each of the last 14 days' bars stands its date (owner, 2026-12-31), whole and clear of its neighbours, today's last, in every language. */
    @Test
    public void everyDaysBarHasItsDate() {
        Runnable language = Reach.keep(Reach.prefs("worldtv"), "set_lang");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            try {
                for (String lang : I18n.CODES) {
                    if (lang.equals("auto")) continue;
                    scenario.onActivity(a -> {
                        I18n.set(lang);
                        Reach.call(a, "showStats");
                    });
                    // Laid out: which labels there is room for is known then.
                    assertTrue(lang + ": no chart", Reach.waitFor(scenario, a -> chart(a) != null && chart(a).getWidth() > 0, 5_000));
                    scenario.onActivity(a -> {
                        View chart = chart(a);
                        String[] labels = (String[]) Reach.field(chart, "labels");
                        assertEquals(lang, 14, labels.length);
                        Calendar day = Calendar.getInstance();
                        if (lang.equals("en")) assertEquals(new java.text.SimpleDateFormat("MMM d", java.util.Locale.US).format(day.getTime()), labels[13]);
                        android.graphics.Paint paint = (android.graphics.Paint) Reach.field(chart, "paint");
                        float slot = (float) Reach.call(chart, "slot");
                        for (int i = 13; i >= 0; i--, day.add(Calendar.DAY_OF_YEAR, -1)) {
                            assertTrue(lang + " " + i + ": " + labels[i], labels[i].matches(".*(?<!\\d)0?" + day.get(Calendar.DAY_OF_MONTH) + "(?!\\d).*"));
                            float wide = paint.measureText(labels[i]);
                            assertTrue(lang + ": " + labels[i] + " is " + wide + " in " + slot, wide < slot);
                        }
                    });
                }
            } finally {
                scenario.onActivity(a -> I18n.set("en"));
            }
        } finally {
            language.run();
        }
    }

    private static View chart(MainActivity a) {
        ViewGroup col = (ViewGroup) Reach.field(a, "statsCol");
        for (int i = 0; i < col.getChildCount(); i++) if (col.getChildAt(i) instanceof MainActivity.BarChart) return col.getChildAt(i);
        return null;
    }
}
