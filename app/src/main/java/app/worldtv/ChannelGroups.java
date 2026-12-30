package app.worldtv;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Named groups of channels and stations; one can be in several. Channels are stored whole (name, logo, stream
 * URLs) so groups work even before the channel list loads. What is added is a stream: a channel with several is
 * tied to the one that was added, because streams can have different content, and several of its streams can be
 * in one group, each an entry of its own (owner, 2026-12-16).
 */
final class ChannelGroups {
    private static final class Entry {
        String name;
        /** A group is TV's or Radio's, as the mode it was made in (owner, 2026-12-17): it holds only those. */
        boolean radio;
        /** By {@link #entryKey}: the channel, and the stream it is tied to. In the group's own order. */
        final LinkedHashMap<String, Channel> channels = new LinkedHashMap<>();
        /** The order this group is listed in ({@link GroupSort}): its own, whatever the others have. */
        String sort = GroupSort.OWN;
    }

    /** An entry's key: the channel's, and the address of the stream it is tied to, if any. */
    static String entryKey(Channel c) {
        return c.groupStream() < 0 ? c.key() : streamKey(c, c.groupStreamUrl());
    }

    /** The key of one stream of a channel, by its address. */
    private static String streamKey(Channel c, String url) {
        return c.key() + "\n" + url;
    }

    /** The key of this stream of the channel (-1, or a channel with one stream: the channel). */
    private static String entryKey(Channel c, int stream) {
        return stream < 0 || stream >= c.sources.size() || c.sources.size() < 2 ? c.key()
                : streamKey(c, c.sources.get(stream).url);
    }

    private final SharedPreferences prefs;
    private final List<Entry> all = new ArrayList<>();
    private final Set<String> keys = new HashSet<>(); // of every channel in a group

    /** @param favoritesName what the group with the favorites of older versions is called */
    ChannelGroups(SharedPreferences prefs, String favoritesName) {
        this.prefs = prefs;
        boolean older = false;
        if (prefs.contains("groups")) {
            JSONArray a = Util.array(prefs.getString("groups", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                String name = o == null ? "" : o.optString("name").trim();
                if (name.isEmpty()) continue;
                if (o.has("radio")) {
                    boolean radio = o.optBoolean("radio");
                    if (find(name, radio) == null) {
                        Entry e = create(name, radio);
                        read(e, o.optJSONArray("channels"));
                        e.sort = GroupSort.of(o.optString("sort"));
                    }
                } else {
                    older |= adopt(name, o.optJSONArray("channels"));
                }
            }
        } else {
            JSONArray favorites = Util.array(prefs.getString("favorites", "[]"));
            older = favorites.length() > 0 && adopt(favoritesName, favorites);
        }
        if (older) save(); // which mode each is in, from now on
        index();
    }

    /**
     * A group from a version before groups were TV's or Radio's: its channels go to a TV group, its stations to a
     * Radio one of the same name; one that is empty is TV's.
     *
     * @return whether one was taken in
     */
    private boolean adopt(String name, JSONArray channels) {
        Entry both = new Entry();
        read(both, channels);
        boolean taken = false;
        for (boolean radio : new boolean[]{false, true}) {
            List<Channel> kind = list(both, radio);
            if (kind.isEmpty() && (radio || !both.channels.isEmpty()) || find(name, radio) != null) continue;
            Entry e = create(name, radio);
            for (Channel c : kind) e.channels.put(entryKey(c), c);
            taken = true;
        }
        return taken;
    }

    // Local reads salvage what they can. A restore must reject damaged data before replacing good groups.
    static void validateBackup(JSONArray groups) throws JSONException {
        Set<String> names = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (int i = 0; i < groups.length(); i++) {
            JSONObject group = groups.getJSONObject(i);
            Object raw = group.get("name");
            String name = raw instanceof String ? ((String) raw).trim() : "";
            // One name once in TV and once in Radio; an older backup's groups, once.
            String mode = !group.has("radio") ? "" : group.getBoolean("radio") ? "radio\n" : "tv\n";
            if (name.isEmpty() || !names.add(mode + name)) throw new JSONException("Invalid group name");
            JSONArray channels = group.getJSONArray("channels");
            for (int j = 0; j < channels.length(); j++) validChannel(channels.getJSONObject(j)); // one twice: see once()
        }
    }

    /**
     * A stored list of channels ("groups": each group's) with every entry in it once, in the place it first has: an
     * own channel saved under two ids has one from now on ({@link Customs#fixIds}), and a group or Recent that held
     * both held the same entry twice. Of two the later counts, as where they are read; in Recent the first, the newest.
     */
    static JSONArray once(String key, JSONArray list) throws JSONException {
        if ("groups".equals(key)) {
            for (int i = 0; i < list.length(); i++) {
                JSONObject group = list.optJSONObject(i);
                JSONArray channels = group == null ? null : group.optJSONArray("channels");
                if (channels != null) group.put("channels", once("", channels));
            }
            return list;
        }
        LinkedHashMap<String, Object> kept = new LinkedHashMap<>();
        for (int i = 0; i < list.length(); i++) {
            Object item = list.get(i);
            String entry;
            try {
                entry = entryKey(Channel.fromJsonWithStream((JSONObject) item));
            } catch (JSONException | ClassCastException e) {
                entry = "\n" + i; // unreadable: left as it is
            }
            if ("recents".equals(key)) kept.putIfAbsent(entry, item);
            else kept.put(entry, item);
        }
        return kept.size() == list.length() ? list : new JSONArray(kept.values());
    }

    /**
     * A channel as a backup holds it, in a group, among the own channels or in Recent: with an id, a name and an
     * address for every stream it lists, or the backup is refused.
     */
    static Channel validChannel(JSONObject item) throws JSONException {
        requireText(item, "id");
        requireText(item, "name");
        JSONArray sources = item.getJSONArray("sources");
        // Migrated favorites can have an empty source list. Validate every stream present.
        for (int k = 0; k < sources.length(); k++) requireText(sources.getJSONObject(k), "url");
        return Channel.fromJsonWithStream(item);
    }

    private static void requireText(JSONObject item, String key) throws JSONException {
        Object value = item.get(key);
        if (!(value instanceof String) || ((String) value).trim().isEmpty())
            throw new JSONException("Missing channel " + key);
    }

    private static void read(Entry e, JSONArray channels) {
        for (int i = 0; channels != null && i < channels.length(); i++) {
            try {
                Channel c = Channel.fromJsonWithStream(channels.getJSONObject(i));
                e.channels.put(entryKey(c), c);
            } catch (JSONException ignored) {
            }
        }
    }

    private Entry create(String name, boolean radio) {
        Entry e = new Entry();
        e.name = name;
        e.radio = radio;
        all.add(e);
        return e;
    }

    private Entry find(String name, boolean radio) {
        for (Entry e : all) if (e.radio == radio && e.name.equalsIgnoreCase(name)) return e;
        return null;
    }

    private void index() {
        keys.clear();
        for (Entry e : all) for (Channel c : e.channels.values()) keys.add(c.key());
    }

    /** Whether the channel (any of its streams) is in any group. */
    boolean contains(String key) {
        return keys.contains(key);
    }

    int size() {
        return all.size();
    }

    /** TV's groups, or Radio's. */
    List<String> names(boolean radio) {
        List<String> out = new ArrayList<>();
        for (Entry e : all) if (e.radio == radio) out.add(e.name);
        return out;
    }

    /** The groups this stream of the channel is in (stream -1: a channel with one stream). */
    List<String> namesWith(Channel c, int stream) {
        List<String> out = new ArrayList<>();
        for (Entry e : all) if (e.radio == c.radio && find(e, c, stream) != null) out.add(e.name);
        return out;
    }

    /**
     * The entry of this stream, or one an older version added without saying which stream. An update of the lists
     * may have given the channel more streams or fewer since it was added: a stream added by itself is still that
     * one once it is the channel's only stream, and a channel added while it had one stream is that stream, not the
     * ones that came later.
     */
    private static Channel find(Entry e, Channel c, int stream) {
        Channel tied = e.channels.get(entryKey(c, stream));
        if (tied != null) return tied;
        int n = c.sources.size();
        String url = stream >= 0 && stream < n ? c.sources.get(stream).url : n == 1 ? c.sources.get(0).url : null;
        if (n == 1 && (tied = e.channels.get(streamKey(c, url))) != null) return tied;
        Channel whole = e.channels.get(c.key());
        boolean another = whole != null && n > 1 && url != null && whole.sources.size() == 1 && !url.equals(whole.sources.get(0).url);
        return another ? null : whole;
    }

    List<Channel> list(String name, boolean radio) {
        Entry e = name == null ? null : find(name, radio);
        return e == null ? new ArrayList<>() : list(e, radio);
    }

    private static List<Channel> list(Entry e, boolean radio) {
        List<Channel> out = new ArrayList<>();
        for (Channel c : e.channels.values()) if (c.radio == radio) out.add(c);
        return out;
    }

    /** The order the group is listed in, one of {@link GroupSort#ALL}. */
    String sort(String name, boolean radio) {
        Entry e = name == null ? null : find(name, radio);
        return e == null ? GroupSort.OWN : e.sort;
    }

    /** Lists this group, and only this one, in another order. @return whether that changed anything */
    boolean setSort(String name, boolean radio, String sort) {
        Entry e = find(name, radio);
        if (e == null || e.sort.equals(GroupSort.of(sort))) return false;
        e.sort = GroupSort.of(sort);
        save();
        return true;
    }

    /**
     * Puts the group's entries in this order: its own order from now on. Entries the list leaves out stay, after
     * the others. @return whether the order changed
     */
    boolean reorder(String name, boolean radio, List<Channel> order) {
        Entry e = find(name, radio);
        if (e == null) return false;
        LinkedHashMap<String, Channel> now = new LinkedHashMap<>();
        for (Channel c : order) {
            Channel there = e.channels.get(entryKey(c));
            if (there != null) now.put(entryKey(c), there);
        }
        now.putAll(e.channels); // the ones left out; those there already keep their place
        if (new ArrayList<>(now.keySet()).equals(new ArrayList<>(e.channels.keySet()))) return false;
        e.channels.clear();
        e.channels.putAll(now);
        save();
        return true;
    }

    /** Every channel (or station) in a group, once. */
    List<Channel> everything(boolean radio) {
        LinkedHashMap<String, Channel> out = new LinkedHashMap<>();
        for (Entry e : all) if (e.radio == radio) for (Channel c : list(e, radio)) out.put(c.key(), c.withStream(null));
        return new ArrayList<>(out.values());
    }

    /** @return false when there is one with this name already, or the name is empty */
    boolean add(String name, boolean radio) {
        String n = name.trim();
        if (n.isEmpty() || find(n, radio) != null) return false;
        create(n, radio);
        save();
        return true;
    }

    boolean rename(String from, String to, boolean radio) {
        Entry e = find(from, radio), other = find(to.trim(), radio);
        if (e == null || to.trim().isEmpty() || (other != null && other != e)) return false;
        e.name = to.trim();
        save();
        return true;
    }

    /** This stream of the channel as it is in the group, or null. */
    Channel get(String name, Channel c, int stream) {
        Entry e = find(name, c.radio);
        return e == null ? null : find(e, c, stream);
    }

    /**
     * Adds this stream of the channel to the group, or takes it out; its other streams stay as they are.
     *
     * @param stream which of the channel's streams, or -1 when it has only one
     * @return true if the stream is now in the group
     */
    boolean toggle(String name, Channel c, int stream) {
        Entry e = find(name, c.radio);
        if (e == null) return false;
        Channel there = find(e, c, stream);
        if (there != null) {
            e.channels.remove(entryKey(there));
        } else {
            Channel tied = c.withStream(stream < 0 || c.sources.size() < 2 ? null : c.sources.get(stream).url);
            e.channels.put(entryKey(tied), tied);
        }
        index();
        save();
        return there == null;
    }

    /**
     * Ties a channel that was added without saying which of its streams (by an older version) to one.
     *
     * @return the channel as it is in the group now, or null if it isn't there
     */
    Channel setStream(String name, boolean radio, String key, String url) {
        Entry e = find(name, radio);
        Channel c = e == null ? null : e.channels.get(key);
        if (c == null) return null;
        Channel tied = c.withStream(url);
        if (tied.groupStream() < 0) return c;
        replace(e, Collections.singletonMap(key, tied));
        save();
        return tied;
    }

    /** The same for every such channel whose stream is known from before, written in one save. */
    void setStreams(java.util.function.Function<String, String> known) {
        boolean changed = false;
        for (Entry e : all) {
            Map<String, Channel> updates = null;
            for (Map.Entry<String, Channel> x : e.channels.entrySet()) {
                Channel c = x.getValue();
                if (c.sources.size() < 2 || c.groupStream() >= 0) continue;
                String url = known.apply(c.key());
                if (url == null || url.isEmpty()) continue;
                Channel tied = c.withStream(url);
                if (tied.groupStream() < 0) continue;
                if (updates == null) updates = new HashMap<>();
                updates.put(x.getKey(), tied);
            }
            if (updates != null) {
                replace(e, updates);
                changed = true;
            }
        }
        if (changed) save();
    }

    /** Rebuilds a group's map once with tied channels in place (deduplicating if a stream was already listed). */
    private static void replace(Entry e, Map<String, Channel> updates) {
        LinkedHashMap<String, Channel> next = new LinkedHashMap<>(e.channels.size());
        for (Map.Entry<String, Channel> x : e.channels.entrySet()) {
            Channel tied = updates.get(x.getKey());
            if (tied != null) next.put(entryKey(tied), tied);
            else next.put(x.getKey(), x.getValue());
        }
        e.channels.clear();
        e.channels.putAll(next);
    }

    void delete(String name, boolean radio) {
        all.remove(find(name, radio));
        index();
        save();
    }

    void clear() {
        all.clear();
        index();
        save();
    }

    private void save() {
        if (PrefWrites.stale(prefs, "groups")) return; // a backup was just restored: these groups are the ones from before
        JSONArray a = new JSONArray();
        try {
            for (Entry e : all) {
                JSONArray channels = new JSONArray();
                for (Channel c : e.channels.values()) channels.put(c.toJsonWithStream());
                JSONObject group = new JSONObject().put("name", e.name).put("radio", e.radio).put("channels", channels);
                // Only when it isn't the group's own order: a group nobody sorted is saved as it always was.
                if (!e.sort.equals(GroupSort.OWN)) group.put("sort", e.sort);
                a.put(group);
            }
        } catch (JSONException ignored) {
        }
        prefs.edit().putString("groups", a.toString()).remove("favorites").apply();
    }
}
