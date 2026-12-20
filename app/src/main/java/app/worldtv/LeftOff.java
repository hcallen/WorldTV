package app.worldtv;

import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.List;

/** Snapshot of the resume fields. Pane channels are replaced, not edited, during playback. */
record LeftOff(String list, boolean radio, boolean full, boolean guide, boolean playing,
               String search, String guideSearch, String row, List<Channel> panes, List<String> streams, int active, int large) {
    void save(SharedPreferences prefs, LeftOff previous) throws JSONException {
        if (equals(previous)) return;
        JSONObject o = new JSONObject().put("list", list).put("radio", radio).put("full", full)
                .put("guide", guide).put("playing", playing).putOpt("search", search).putOpt("row", row);
        if (!guideSearch.isEmpty()) o.put("guideSearch", guideSearch);
        if (!panes.isEmpty()) {
            JSONArray others = new JSONArray();
            for (Channel c : panes) others.put(c.toJsonWithStream());
            o.put("panes", others).put("streams", new JSONArray(streams)).put("active", active).put("large", large);
        }
        prefs.edit().putString("leftOff", o.toString()).apply();
    }
}
