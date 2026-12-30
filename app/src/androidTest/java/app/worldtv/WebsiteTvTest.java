package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.os.Build;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicReference;

/**
 * The companion website names the TV it belongs to, as Rewind's does, beside its title, and its privacy notice says so.
 */
@RunWith(AndroidJUnit4.class)
public class WebsiteTvTest {

    @Before
    public void startOnTheMenu() {
        Reach.startOnTheMenu();
    }

    @Test
    public void theWebsiteShowsThisTvsNameModelAndAddress() throws Exception {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            AtomicReference<Object> site = new AtomicReference<>(), name = new AtomicReference<>(), page = new AtomicReference<>();
            Reach.websitePort(scenario);
            scenario.onActivity(a -> {
                site.set(Reach.field(a, "site"));
                name.set(Reach.call(a, "deviceName"));
                page.set(Reach.call(Reach.field(a, "backupServer"), "address"));
            });
            // As the website asks for it (off the UI thread).
            JSONObject d = new JSONObject((String) Reach.call(site.get(), "settings"));
            JSONObject tv = d.getJSONObject("tv");
            assertEquals(name.get(), tv.getString("name"));
            assertTrue("the model names its maker: " + tv.getString("model"),
                    tv.getString("model").toLowerCase().contains(Build.MANUFACTURER.toLowerCase()));
            assertTrue("and the model: " + tv.getString("model"), tv.getString("model").contains(Build.MODEL));
            assertEquals("Android " + Build.VERSION.RELEASE, tv.getString("android"));
            assertTrue("the address is the page's: " + tv.getString("ip"), ((String) page.get()).startsWith("http://" + tv.getString("ip") + ":"));

            // About & updates no longer has This TV (owner, 2026-12-29: "you can remove this tv from about & updates").
            JSONArray sections = d.getJSONArray("sections");
            JSONArray last = sections.getJSONObject(sections.length() - 1).getJSONArray("rows");
            for (int i = 0; i < last.length(); i++) assertNotEquals("This TV", last.getJSONObject(i).optString("title"));

            // The privacy notice (the same text as the TV's About) says the website shows all of that; and the one
            // note with the app's name is its license, not its version any more.
            String homeNetwork = null;
            for (int s = 0; s < sections.length(); s++) {
                JSONArray r = sections.getJSONObject(s).getJSONArray("rows");
                for (int i = 0; i < r.length(); i++) {
                    JSONArray n = r.getJSONObject(i).optJSONArray("notes");
                    for (int k = 0; n != null && k < n.length(); k++) {
                        String title = n.getJSONArray(k).getString(0);
                        if (title.equals("WorldTV")) assertTrue("a note titled WorldTV that isn't its license", n.getJSONArray(k).getString(1).startsWith("Copyright "));
                        if (title.equals("On your home network")) homeNetwork = n.getJSONArray(k).getString(1);
                    }
                }
            }
            assertTrue("no privacy note about the home network", homeNetwork != null);
            for (String shown : new String[] {"name", "model", "Android version", "address"})
                assertTrue("the privacy notice leaves out this TV's " + shown + ": " + homeNetwork, homeNetwork.contains(shown));
        }
    }

    /**
     * The website is told the language its settings are written in, so that the browser writes their headings' capitals
     * as that language does (Greek without its accents).
     */
    @Test
    public void theWebsiteKnowsTheLanguageOfItsSettings() throws Exception {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            AtomicReference<Object> site = new AtomicReference<>();
            scenario.onActivity(a -> site.set(Reach.field(a, "site")));
            try {
                for (String lang : new String[]{"el", "id"}) {
                    I18n.set(lang);
                    assertEquals(lang, new JSONObject((String) Reach.call(site.get(), "settings")).getString("lang"));
                }
            } finally {
                I18n.set("en");
            }
        }
    }
}
