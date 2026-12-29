package app.worldtv;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.net.ServerSocket;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

import static org.junit.Assert.*;

/**
 * A station whose name the directory lost the letters of shows the name its stream tells (owner, 2026-12-28), on a TV:
 * Android reads the lines of a server's answer in its own way, not as the computer the other tests run on does.
 */
@RunWith(AndroidJUnit4.class)
public class RadioNamesDeviceTest {
    private ServerSocket server;

    @Before
    public void start() throws Exception {
        RadioNames.keepIn(null);
        server = TestServer.start(r -> TestServer.reply(200, "Content-Type: audio/mpeg\r\nicy-name: "
                + (r.path.equals("/slavic") ? "Первое Славянское" : r.path.equals("/barcelos") ? "Rádio Barcelos na NET" : "Radio \uFFFD\uFFFD")
                + "\r\n", "sound"), r -> new Thread(r).start());
    }

    @After
    public void stop() throws Exception {
        server.close();
        RadioNames.keepIn(null); // WorldTV reads its own again when it starts
    }

    private JSONObject row(String id, String name, String path) throws Exception {
        return new JSONObject().put("stationuuid", id).put("name", name)
                .put("url_resolved", new java.net.URL("http", server.getInetAddress().getHostAddress(), server.getLocalPort(), path).toString());
    }

    @Test
    public void theNamesStreamsTellAreReadWithTheirLetters() throws Exception {
        JSONArray rows = new JSONArray().put(row("5e20e1ac-de2f-4093-9605-eec6c24bcfda", "?????? ??????????", "/slavic"))
                .put(row("5ac41e74-1541-4759-86a3-b97e95ea5df1", "R\uFFFDdio Barcelos na NET", "/barcelos"))
                .put(row("0", "Radio ??", "/unreadable"));
        assertEquals("asked by itself", "Первое Славянское", RadioNames.ask(rows.getJSONObject(0).getString("url_resolved")));
        List<Channel> list = RadioRepository.stations(rows, new HashSet<>(), new HashMap<>());
        assertEquals(3, list.size());
        assertEquals("Cyrillic letters", "Первое Славянское", list.get(0).name);
        assertEquals("a letter with an accent", "Rádio Barcelos na NET", list.get(1).name);
        assertEquals("a stream whose own name can't be read either: as the directory has it", "Radio ??", list.get(2).name);
    }

    /**
     * A country's stations can hold two entries of a stream, one of which was told its name later: it is listed once,
     * so the categories count it once (found by the review of 2026-12-29).
     */
    @Test
    public void aStreamWithTwoEntriesIsCountedOnceInACountry() {
        Channel one = twin("one"), two = twin("two");
        MainActivity.RadioBase base = new MainActivity.RadioBase();
        base.start("c:DE");
        base.add("c:DE", java.util.Arrays.asList(one, two));
        base.done("c:DE");
        android.content.SharedPreferences state = Reach.prefs("worldtv_state");
        java.util.Map<String, ?> all = state.getAll();
        state.edit().remove("addedOnly").remove("primeOnly").commit(); // neither filter: they count another way
        try (androidx.test.core.app.ActivityScenario<MainActivity> scenario = androidx.test.core.app.ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                int[] count = {0};
                ((MainActivity.Channels) Reach.call(a, "radioStations", "DE", null, "", "any", base)).forEach(c -> count[0]++);
                assertEquals(1, count[0]);
            });
        } finally {
            for (String key : new String[]{"addedOnly", "primeOnly"}) {
                if (all.containsKey(key)) state.edit().putString(key, (String) all.get(key)).commit();
            }
        }
    }

    private static Channel twin(String id) {
        Channel c = new Channel(true, id, "Radio " + id);
        c.country = "DE";
        c.sources.add(new Channel.Source("http://s.example/same", null, null, null, null, false));
        return c;
    }
}
