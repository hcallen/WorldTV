package app.worldtv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Every section, heading and row of Settings in order, written down while the app builds its own screen from
 * them. The companion website is drawn from this, so the two always match. Used on the UI thread only.
 */
final class SettingsModel {
    static final class Row {
        final String id, title;
        final Supplier<String> desc;
        private final boolean heading;
        private Supplier<List<String[]>> options; // {value, label}
        private Supplier<String> get, value;
        private Consumer<String> set;
        private java.util.function.Predicate<String> each;
        private java.util.function.BiConsumer<String, String> put;
        private Runnable run;
        private Supplier<Boolean> available = () -> true;
        private Supplier<Boolean> work;
        private Supplier<Boolean> onTv = () -> false;
        private Supplier<Boolean> shown = () -> true;
        private boolean confirm, appOnly, beside, ordered;
        private String link, page;
        private Supplier<String[]> notes; // title, text, title, text…: read as they are now

        private Row(String id, String title, Supplier<String> desc, boolean heading) {
            this.id = id;
            this.title = title;
            this.desc = desc;
            this.heading = heading;
        }

        /** A list to choose from. */
        Row choices(Supplier<List<String[]>> options, Supplier<String> get, Consumer<String> set) {
            this.options = options;
            this.get = get;
            this.set = set;
            return this;
        }

        /** Several switches in one setting. Each one's id is the setting's, a dot and its own. */
        Row each(Supplier<List<String[]>> options, java.util.function.Predicate<String> on, java.util.function.BiConsumer<String, String> put) {
            this.options = options;
            this.each = on;
            this.put = put;
            return this;
        }

        /** They have an order that can be changed: one is put "up" or "down" as it is put "on" or "off". */
        void ordered() {
            ordered = true;
        }

        /** Few and short choices: shown beside each other rather than in a list. */
        Row beside() {
            beside = true;
            return this;
        }

        /** What the website runs instead, away from the screen's thread. @param work tells whether it was done */
        Row works(Supplier<Boolean> work) {
            this.work = work;
            return this;
        }

        /** Asks first, and can't be pressed while there is nothing to clear. */
        Row clears(Supplier<Boolean> available, Runnable clear) {
            this.available = available;
            run = clear;
            confirm = true;
            return this;
        }

        /** Carries on on the TV's screen, when this says so. */
        Row onTv(Supplier<Boolean> when) {
            onTv = when;
            return this;
        }

        /** Only there while the setting it is about is on. */
        void onlyWhile(Supplier<Boolean> on) {
            shown = on;
        }

        /** Of no use on the website itself, or there already. */
        Row appOnly() {
            appOnly = true;
            return this;
        }

        /** A page on the internet: the TV shows its address, the website links to it. */
        void link(String url) {
            link = url;
        }

        /** A page of the website: the TV shows how to open it, the website goes there itself. */
        void page(String hash) {
            page = hash;
        }

        private JSONObject json() throws JSONException {
            if (notes != null) {
                JSONArray a = new JSONArray();
                String[] n = notes.get();
                for (int i = 0; i + 1 < n.length; i += 2) a.put(new JSONArray().put(n[i]).put(n[i + 1]));
                return new JSONObject().put("type", "notes").put("notes", a);
            }
            JSONObject o = new JSONObject().put("title", title);
            if (heading) return o.put("type", "heading");
            o.put("id", id).put("desc", desc.get());
            if (link != null) return o.put("type", "link").put("url", link);
            if (page != null) return o.put("type", "page").put("page", page);
            if (value != null) o.put("value", clean(value.get()));
            if (options == null) {
                return o.put("type", "action").put("confirm", confirm).put("onTv", onTv.get()).put("available", available.get());
            }
            JSONArray a = new JSONArray();
            if (each != null) {
                for (String[] i : options.get()) a.put(new JSONArray().put(id + "." + i[0]).put(i[1]).put(each.test(i[0])));
                return o.put("type", "switches").put("ordered", ordered).put("options", a);
            }
            for (String[] i : options.get()) a.put(new JSONArray().put(i[0]).put(i[1]));
            if (beside) o.put("beside", true);
            return o.put("type", "choice").put("options", a).put("now", get.get());
        }

        /** Without the arrows that say a row opens something on the TV. */
        private static String clean(String s) {
            return s.replace("‹", "").replace("›", "").trim();
        }
    }

    private static final class Section {
        final String icon, title;
        boolean setup;
        final List<Row> rows = new ArrayList<>();

        Section(String icon, String title) {
            this.icon = icon;
            this.title = title;
        }
    }

    private final List<Section> sections = new ArrayList<>();

    void section(String icon, String title) {
        sections.add(new Section(icon, title));
    }

    Row heading(String title) {
        return add(new Row("", title, () -> "", true));
    }

    /** The website shows syncing and backups, which are its own, in the section just started. */
    void withSetup() {
        sections.get(sections.size() - 1).setup = true;
    }

    /** Something to read: titles with their text, as they are whenever asked (some can change). */
    void notes(Supplier<String[]> notes) {
        add(new Row("", "", () -> "", true)).notes = notes;
    }

    Row row(String id, String title, Supplier<String> desc) {
        return add(new Row(id, title, desc, false));
    }

    Row action(String id, String title, Supplier<String> desc, Supplier<String> value, Runnable run) {
        Row r = row(id, title, desc);
        r.value = value;
        r.run = run;
        return r;
    }

    private Row add(Row r) {
        sections.get(sections.size() - 1).rows.add(r);
        return r;
    }

    private Row find(String id) {
        for (Section s : sections) for (Row r : s.rows) if (!r.heading && r.id.equals(id)) return r;
        return null;
    }

    JSONArray json() throws JSONException {
        JSONArray out = new JSONArray();
        for (Section s : sections) {
            JSONArray rows = new JSONArray();
            for (Row r : s.rows) if (!r.appOnly && r.shown.get()) rows.put(r.json());
            if (rows.length() == 0 && !s.setup) continue; // all of it is only for the TV
            out.put(new JSONObject().put("icon", s.icon).put("title", s.title).put("setup", s.setup).put("rows", rows));
        }
        return out;
    }

    /** @return false for a setting or value that isn't offered */
    boolean set(String id, String value) {
        int dot = id.indexOf('.');
        if (dot > 0) return turn(find(id.substring(0, dot)), id.substring(dot + 1), value);
        Row r = find(id);
        if (r == null || r.appOnly || r.options == null || r.each != null || !r.shown.get()) return false; // as json() lists them
        for (String[] o : r.options.get()) {
            if (!o[0].equals(value)) continue;
            if (!value.equals(r.get.get())) r.set.accept(value);
            return true;
        }
        return false;
    }

    private static boolean turn(Row r, String option, String value) {
        if (r == null || r.appOnly || r.each == null || !r.shown.get()) return false;
        boolean move = r.ordered && (value.equals("up") || value.equals("down"));
        if (!move && !value.equals("on") && !value.equals("off")) return false;
        for (String[] o : r.options.get()) {
            if (!o[0].equals(option)) continue;
            if (move || value.equals("on") != r.each.test(option)) r.put.accept(option, value);
            return true;
        }
        return false;
    }

    boolean run(String id) {
        Row r = runnable(id);
        if (r == null) return false;
        r.run.run();
        return true;
    }

    /** What an action does that takes files ({@link Row#works}), or null: it is run as the others are. */
    Supplier<Boolean> work(String id) {
        Row r = runnable(id);
        return r == null ? null : r.work;
    }

    private Row runnable(String id) {
        Row r = find(id);
        return r == null || r.run == null || r.appOnly || r.link != null || r.page != null || r.options != null || !r.shown.get() || !r.available.get() ? null : r;
    }
}
