package app.worldtv;

import static org.junit.Assert.assertEquals;

import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** A list's place is kept with stations that have no stream, as favorites of older versions can (found by the review of 2026-12-29: it crashed). */
public class ListCursorTest {
    private static Channel station(String id, String url) throws Exception {
        String sources = url == null ? "[]" : "[{\"url\":\"" + url + "\"}]";
        return ChannelGroups.validChannel(new JSONObject("{\"radio\":true,\"id\":\"" + id + "\",\"name\":\"" + id + "\",\"sources\":" + sources + "}"));
    }

    private static int find(List<Channel> before, int row, List<Channel> after) {
        return new ListCursor(Collections.emptyList(), before, row).find(Collections.emptyList(), after);
    }

    @Test
    public void aStationWithoutAStreamHasItsPlaceToo() throws Exception {
        Channel old = station("old", null), other = station("other", null), good = station("good", "http://s/good");
        assertEquals("on it", 1, find(Arrays.asList(old, good), 0, Arrays.asList(good, old)));
        assertEquals("gone, and the other one isn't taken for it", -1, find(Arrays.asList(old, good), 0, Arrays.asList(good, other)));
        assertEquals("past it, by the stream", 1, find(Arrays.asList(old, good), 1, Arrays.asList(old, station("again", "http://s/good"))));
        assertEquals("past it, gone", -1, find(Arrays.asList(old, good), 1, Collections.singletonList(old)));
    }
}
