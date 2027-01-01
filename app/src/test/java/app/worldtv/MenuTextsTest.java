package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Every menu text in every language: none missing, and each keeps what the code relies on. */
public class MenuTextsTest {
    /** What String.format fills in: the next value (%d), or one by its number (%2$d). */
    private static final Pattern PLACEHOLDER = Pattern.compile("%(?:(\\d)\\$)?([a-z])");
    /** Line breaks, the double and triple spaces and the dots between them that KeyHints tells keys apart by. */
    private static final Pattern SEPARATORS = Pattern.compile("\n| {2,}(?:· {2,})?");
    /** The keys drawn as signs. */
    private static final Pattern KEY_SIGNS = Pattern.compile("[▲▼◀▶✓]");
    private static final Pattern WORD = Pattern.compile("\\p{L}+");

    private interface Check {
        /** What is wrong with a translation, or null. */
        String problem(String lang, String en, String translation);
    }

    /** Every translated text: the app's, and the companion website's own (owner, 2026-12-28). */
    private static Map<String, String[]> tables() {
        Map<String, String[]> out = new TreeMap<>(I18n.T);
        for (Map.Entry<String, String[]> e : I18nWebsite.T.entrySet()) assertEquals("in both tables: " + e.getKey(), null, out.put(e.getKey(), e.getValue()));
        return out;
    }

    private static List<String> problems(Check check) {
        assertTrue("the texts are loaded", I18n.T.size() > 400);
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, String[]> e : tables().entrySet()) {
            for (int i = 0; i < I18n.COLUMNS.length; i++) {
                String text = e.getValue()[i];
                String problem = text == null ? null : check.problem(I18n.COLUMNS[i], e.getKey(), text);
                if (problem != null) out.add(I18n.COLUMNS[i] + ": " + e.getKey() + " → " + text + ": " + problem);
            }
        }
        return out;
    }

    private static void assertNone(Check check) {
        assertEquals("", String.join("\n", problems(check)));
    }

    private static List<String> all(Pattern p, String s) {
        List<String> out = new ArrayList<>();
        Matcher m = p.matcher(s);
        while (m.find()) out.add(m.group());
        return out;
    }

    private static String kept(Pattern p, String what, String en, String translation) {
        List<String> want = all(p, en), got = all(p, translation);
        return want.equals(got) ? null : what + " " + got + " instead of " + want;
    }

    @After
    public void english() {
        I18n.set("en");
    }

    /** The marks around words shown in bold (owner, 2026-12-29): a missing one would show the others as they are. */
    @Test
    public void theSameNumberOfWordsIsBoldInEveryLanguage() {
        Pattern bold = Pattern.compile("\\*\\*");
        long marked = tables().keySet().stream().filter(en -> bold.matcher(en).find()).count();
        assertTrue("no text has bold words", marked > 0);
        assertNone((lang, en, text) -> kept(bold, "bold marks", en, text));
        for (String en : tables().keySet()) assertEquals("a mark without its other half: " + en, 0, all(bold, en).size() % 2);
    }

    /** Settings' General isn't the category of general-interest channels, which has another word in many languages. */
    @Test
    public void settingsGeneralIsAWordOfItsOwn() {
        assertEquals("General", I18n.t(I18n.GENERAL_SETTINGS));
        try {
            I18n.set("es");
            assertEquals("General", I18n.t(I18n.GENERAL_SETTINGS));
            assertEquals("Generalistas", I18n.t("General"));
            I18n.set("zh");
            assertEquals("通用", I18n.t(I18n.GENERAL_SETTINGS));
        } finally {
            I18n.set("en");
        }
    }

    /** Start in names a side and a page the same way each time, in every language (owner, 2026-12-29: "uniformly named"). */
    @Test
    public void startInNamesItsPlacesAlike() {
        for (String lang : I18n.COLUMNS) {
            I18n.set(lang);
            for (String side : new String[]{"TV", "Radio"}) {
                String browse = I18n.t(side + " - Search & browse"), groups = I18n.t(side + " - Groups");
                String start = browse.substring(0, browse.indexOf(" - ") + 3);
                assertEquals(lang, start + I18n.t("Groups"), groups);
            }
            assertEquals(lang, I18n.t("TV - Groups").split(" - ")[0], I18n.t("TV - Guide").split(" - ")[0]);
        }
    }

    /**
     * What a setting says only at times (an update that waits, streams that failed, something to clear) is one sentence
     * too, with no colon, semicolon or dot between parts (owner, 2026-12-29); SettingsLayoutTest reads those on screen.
     */
    @Test
    public void whatSettingsSayOnlyAtTimesIsOneSentenceToo() {
        for (String en : new String[]{"Version %s is installed and %s is available", "No groups", "No failed streams",
                "Brings back channels and stations that were skipped or hidden because they failed", "Nothing played yet",
                "Clears all recently played channels and stations", "No recent searches", "Clears all recent TV and radio searches"}) {
            String[] texts = tables().get(en);
            assertNotNull("no longer a text: " + en, texts);
            for (int i = 0; i < texts.length; i++) {
                assertFalse(I18n.COLUMNS[i] + ": " + texts[i], texts[i].matches("(?s).*([:;：；·।]|[.。](?=.*\\S)).*"));
            }
        }
    }

    @Test
    public void everyTextIsInEveryLanguage() {
        List<String> missing = new ArrayList<>();
        for (Map.Entry<String, String[]> e : tables().entrySet()) {
            assertEquals(e.getKey(), I18n.COLUMNS.length, e.getValue().length);
            for (int i = 0; i < I18n.COLUMNS.length; i++) {
                String text = e.getValue()[i];
                if (text == null || text.trim().isEmpty()) missing.add(I18n.COLUMNS[i] + ": " + e.getKey());
            }
        }
        assertEquals(Collections.emptyList(), missing);
    }

    /** What the source translates without writing it there: where it comes from (see {@link SourceTexts#unknown}). */
    private static Map<String, String[]> elsewhere() {
        List<String> genres = new ArrayList<>(), states = new ArrayList<>(), captions = new ArrayList<>();
        for (String[] genre : RadioGenres.RADIO_GENRES) genres.add(genre[1]);
        for (StreamHealth.State state : StreamHealth.State.values()) states.add(state.label);
        List<String> titles = new ArrayList<>(), descriptions = new ArrayList<>();
        for (MainActivity.CaptionChoice c : MainActivity.CaptionChoice.values()) {
            titles.add(c.title);
            descriptions.add(c.description);
            for (String label : c.labels) if (!label.endsWith("%")) captions.add(label);
        }
        Map<String, String[]> out = new TreeMap<>();
        for (String category : new String[]{"arrange: n", "arrange: cat", "arrange: e.getKey", "savedCategory: en"}) out.put(category, I18n.CATEGORIES);
        for (String genre : new String[]{"categoryLabel: g", "radioGenreItems: genre"}) out.put(genre, genres.toArray(new String[0]));
        for (String corner : new String[]{"readingsSettings: StreamHealth.CORNER_NAMES", "chooseCorner: name", "addReadingsRows: StreamHealth.cornerName"}) {
            out.put(corner, StreamHealth.CORNER_NAMES);
        }
        List<String> deviceStates = new ArrayList<>(), heats = new ArrayList<>();
        for (DeviceStatus.State state : DeviceStatus.State.values()) deviceStates.add(state.label);
        for (int thermal = 0; thermal <= 6; thermal++) if (!heats.contains(DeviceStatus.heat(thermal))) heats.add(DeviceStatus.heat(thermal));
        out.put("sampleDevice: device.state.label", deviceStates.toArray(new String[0]));
        out.put("sample: heat", heats.toArray(new String[0]));
        for (String label : new String[]{"captionSettings: c.labels", "addCaptionRows: c.labels", "addCaptionRows: label"}) out.put(label, captions.toArray(new String[0]));
        for (String title : new String[]{"captionSettings: c.title", "captionRow: c.title"}) out.put(title, titles.toArray(new String[0]));
        List<String> sections = new ArrayList<>();
        for (String[] section : MainActivity.SETTINGS_ICONS) sections.add(section[0]);
        List<String> details = new ArrayList<>(), pages = new ArrayList<>(), abouts = new ArrayList<>();
        for (MainActivity.Details d : new MainActivity.Details[]{MainActivity.channelDetails(), MainActivity.badgeDetails(), MainActivity.stationDetails(), MainActivity.stationBadge(), MainActivity.guideDetails()}) {
            pages.add(d.title);
            abouts.add(d.about);
            for (Object[] e : d.each) details.add(d.name(e));
        }
        for (String title : new String[]{"detailsSetting: d.title", "showDetails: d.title"}) out.put(title, pages.toArray(new String[0]));
        out.put("detailsSetting: d.about", abouts.toArray(new String[0]));
        for (String name : new String[]{"detailsSetting: d.name", "detailItems: d.name", "startDetailMove: detailsOpen.name"}) out.put(name, details.toArray(new String[0]));
        out.put("kinds: genre", genres.toArray(new String[0]));
        out.put("kinds: category", I18n.CATEGORIES);
        out.put("longestMenuName: section", sections.toArray(new String[0]));
        out.put("captionSettings: c.description", descriptions.toArray(new String[0]));
        out.put("sampleHealth: state.label", states.toArray(new String[0]));
        out.put("generalSettings: I18n.GENERAL_SETTINGS", new String[]{I18n.GENERAL_SETTINGS});
        out.put("generalSettings: I18n.NAMES", new String[]{I18n.NAMES[0]}); // the others are each in their own language
        out.put("playbackSettings: secs", new String[0]); // translated already
        out.put("historySettings: Diagnostics.KEEP_LABELS", new String[]{"Off"}); // the others are numbers
        out.put("browsingSettings: newLabels", new String[0]); // translated already ("%d days")
        out.put("browsingSettings: primeTimes", new String[0]); // times of day, written as in the menu language
        for (String sync : new String[]{"showSync: TvSync.VPN_ON", "startSync: TvSync.VPN_ON"}) out.put(sync, new String[]{TvSync.VPN_ON});
        for (String row : new String[]{"fillOptions: TRACK_ROWS", "tracksChanged: TRACK_ROWS"}) out.put(row, MainActivity.TRACK_ROWS);
        String[] fullHints = {MainActivity.FULL_HERE, MainActivity.FULL_PLAYING};
        for (String full : new String[]{"fitGuide: FULL_HERE", "fitGuide: FULL_PLAYING", "showGuideKeys: guideFullHint", "guideRowKeys: full"}) out.put(full, fullHints);
        Set<String> layouts = new java.util.TreeSet<>(Arrays.asList(MultiLayout.choices(2)));
        layouts.addAll(Arrays.asList(MultiLayout.choices(4)));
        for (String layout : new String[]{"chooseLayout: name", "fillOptions: multiLayout.name"}) out.put(layout, layouts.toArray(new String[0]));
        Set<String> orders = new java.util.TreeSet<>();
        for (String sort : GroupSort.ALL) for (boolean radio : new boolean[]{false, true}) orders.add(GroupSort.label(sort, radio));
        for (String order : new String[]{"fillGroupRow: GroupSort.label", "sortGroup: GroupSort.label"}) out.put(order, orders.toArray(new String[0]));
        return out;
    }

    /**
     * Every text the app translates is in the tables; one that isn't would be shown in English, whatever the menu
     * language is.
     */
    @Test
    public void everyTextTheAppTranslatesIsInTheTables() throws Exception {
        List<String> missing = new ArrayList<>();
        for (Map.Entry<String, Set<String>> e : translatedTexts().entrySet()) {
            if (!tables().containsKey(e.getKey())) missing.add(e.getKey() + " " + e.getValue());
        }
        assertEquals("texts without a translation into every language", "", String.join("\n", missing));
        // The app itself can't read the website's own table: Delete session logs was in English in every language (found 2026-12-29).
        for (Map.Entry<String, Set<String>> e : translatedTexts().entrySet()) {
            Set<String> inTheApp = new TreeSet<>(e.getValue());
            inTheApp.remove("CompanionPage");
            if (!inTheApp.isEmpty() && !I18n.T.containsKey(e.getKey())) missing.add(e.getKey() + " " + inTheApp);
        }
        assertEquals("the app's texts that only the website's table has", "", String.join("\n", missing));
    }

    /** And nothing in the tables is left over from a text the app no longer has. */
    @Test
    public void everyTextInTheTablesIsUsed() throws Exception {
        Set<String> left = new TreeSet<>(tables().keySet());
        left.removeAll(translatedTexts().keySet());
        assertEquals("texts nothing shows", Collections.emptySet(), left);
    }

    /** Each text the app translates, with the places it does. */
    private static Map<String, Set<String>> translatedTexts() throws Exception {
        SourceTexts source = SourceTexts.read();
        Map<String, Set<String>> out = new TreeMap<>(source.texts);
        Map<String, String[]> elsewhere = elsewhere();
        for (Map.Entry<String, Set<String>> e : source.unknown.entrySet()) {
            String[] texts = elsewhere.get(e.getKey());
            assertNotNull("add to elsewhere() which texts this can be: " + e, texts);
            for (String text : texts) out.computeIfAbsent(text, t -> new TreeSet<>()).addAll(e.getValue());
        }
        Matcher website = CompanionPage.TEXT.matcher(CompanionPage.TEMPLATE + CompanionPage.OFF_TEMPLATE);
        while (website.find()) out.computeIfAbsent(website.group(1), t -> new TreeSet<>()).add("CompanionPage");
        Map<String, Set<String>> found = out;
        found.remove("WorldTV"); // its name, the same in every language
        return found;
    }

    /** The tests above are worth what the source reader finds: every way a text reaches I18n, and only texts shown. */
    @Test
    public void textsAreReadFromTheSourceHoweverTheyAreTranslated() {
        SourceTexts s = new SourceTexts();
        s.read("Page", "class Page {\n"
                + "  void build(boolean on, java.util.Map<String, Integer> m) {\n"
                + "    set(I18n.t(\"Plain\")); set(I18n.f(\"%d left\", 3)); // I18n.t(\"a remark\")\n"
                + "    set(I18n.t(on ? \"Joined \" + \"text\" : mode.equals(\"key\") ? \"Second\" : \"Third\"));\n"
                + "    heading(\"Heading\");\n"
                + "    choice(\"id\", \"Title\", new String[]{\"First one\", \"50%\", I18n.f(\"Every %d\", 2)}, () -> run(\"not shown\"));\n"
                + "    notes(\"One\", \"Two (2)\");\n"
                + "    List<String> h = new ArrayList<>(); h.add(\"Hint\");\n"
                + "    set(I18n.t(h.get(0))); set(I18n.t(genre[1]));\n"
                + "  }\n"
                + "  private void choice(String id, String title, String[] labels, Runnable r) { heading(title); set(I18n.t(labels[0])); }\n"
                + "  private void heading(String label) { small(label); }\n"
                + "  private void small(String label) { if (label != null) set(I18n.upper(label)); }\n"
                + "  private void notes(String... all) { for (int i = 0; i < 2; i++) set(I18n.t(all[i])); }\n"
                + "}\n");
        assertEquals(new TreeSet<>(Arrays.asList("Plain", "%d left", "Joined text", "Second", "Third", "Heading", "Title", "First one",
                "Every %d", "One", "Two (2)", "Hint")), s.texts.keySet());
        assertEquals(Collections.singleton("Page:4"), s.texts.get("Third"));
        assertEquals(Collections.singleton("build: genre"), s.unknown.keySet());
    }

    /**
     * A station's genres start with a capital wherever its line shows them (owner, 2026-12-28), though the radio
     * directory writes them small; what is kept and searched stays as it came. A TV channel's categories and the
     * words of your own stations (a playlist's group, a server's name) are left as they are.
     */
    @Test
    public void aStationsGenresStartWithACapital() {
        Channel station = new Channel(true, "r", "Radio C");
        station.tags = "arts / classical";
        assertEquals("Arts / Classical", station.meta());
        assertEquals("Arts / Classical", station.playbackDescription(-1));
        assertEquals("as it came", "arts / classical", station.tags);
        assertEquals("80s / Hip-hop", Channel.genres("80s / hip-hop"));
        assertEquals("only the first letter of each", "Classic rock / BBC", Channel.genres("classic rock / BBC"));
        assertEquals("Ελληνικά / Élan", Channel.genres("ελληνικά, élan"));
        assertEquals("", Channel.genres(""));
        Channel mine = new Channel(true, "custom:1", "My station");
        mine.tags = "ice2.somafm.com";
        assertEquals("ice2.somafm.com", mine.meta());
        Channel tv = new Channel(false, "a.es", "A");
        tv.tags = "iPlayer extras";
        assertEquals("iPlayer extras", tv.meta());
    }

    /** Recent and groups keep a channel's categories in words, in the menu language they were saved in. */
    @Test
    public void savedCategoriesFollowTheMenuLanguage() throws Exception {
        I18n.set("es");
        Channel c = new Channel(false, "a.es", "A");
        c.tags = I18n.t("News") + Channel.BETWEEN + I18n.t("Woman");
        Channel mine = new Channel(false, "custom:1", "B"), station = new Channel(true, "r", "C");
        mine.tags = station.tags = "Noticias";
        String saved = Channel.listToJson(Arrays.asList(c, mine, station));
        assertEquals("Noticias / Mujer", Channel.listFromJson(saved).get(0).tags);
        I18n.set("de");
        List<Channel> read = Channel.listFromJson(saved);
        assertEquals("Nachrichten / Frauen", read.get(0).tags);
        assertEquals("the name given in the playlist", "Noticias", read.get(1).tags);
        assertEquals("the station's own words", "Noticias", read.get(2).tags);
        I18n.set("en");
        assertEquals("News / Woman", Channel.listFromJson(saved).get(0).tags);
        assertEquals("as older versions saved them", "News / Sports / Something else", I18n.savedCategories("Notizie, Sport, Something else"));
        assertEquals("the word for Classic was another one until 2026.12.14", "News / Classic / Classic", I18n.savedCategories("ニュース / クラシック / 클래식"));
        assertEquals("", I18n.savedCategories(""));
    }

    /** Else a saved channel could come back in another category. */
    @Test
    public void noTwoCategoriesShareAName() {
        Map<String, String> of = new TreeMap<>();
        for (String en : I18n.CATEGORIES) {
            Set<String> names = new TreeSet<>(Arrays.asList(I18n.T.get(en)));
            names.add(en);
            for (String name : names) assertEquals(name, null, of.put(name, en));
        }
    }

    @Test
    public void liveDelayIsInTheMenuLanguage() {
        I18n.set("de");
        assertEquals("3 Std.", StreamHealth.delay(3 * 3_600_000L));
        assertEquals("5 Min.", StreamHealth.delay(5 * 60_000));
        I18n.set("zh");
        assertEquals("4.5 秒", StreamHealth.delay(4_500));
        assertEquals("366 天", StreamHealth.delay(366L * 86_400_000));
    }

    /** Owner (2026-12-29): a page the QR code opens is told in two short lists, and only the typed address needs the menu. */
    @Test
    public void howToGetToAPageOfTheWebsiteIsToldInSteps() {
        String address = "http://192.0.2.7:8765/worldtv";
        assertEquals(java.util.Arrays.asList("**With a phone**", "1.  Scan the QR code to open Diagnostics", "2.  Enter the code **1234**",
                "**With a computer**", "1.  Open **" + address + "** in a web browser", "2.  Enter the code **1234**", "3.  Select “Diagnostics” in the menu"),
                MainActivity.websiteSteps("Diagnostics", address, "1234"));
        assertEquals("no code to enter, and nothing about the page's own buttons", java.util.Arrays.asList("**With a phone**", "Scan the QR code to open Backup & sync",
                "**With a computer**", "1.  Open **" + address + "** in a web browser", "2.  Select “Backup & sync” in the menu"),
                MainActivity.websiteSteps("Backup & sync", address, null));
        assertEquals("the website itself: no page to select", java.util.Arrays.asList("**With a phone**", "1.  Scan the QR code to open Companion website", "2.  Enter the code **1234**",
                "**With a computer**", "1.  Open **" + address + "** in a web browser", "2.  Enter the code **1234**"),
                MainActivity.websiteSteps(null, address, "1234"));
        for (String code : I18n.CODES) {
            I18n.set(code);
            for (String entry : new String[]{"Diagnostics", "Backup & sync"}) {
                List<String> told = MainActivity.websiteSteps(entry, address, "1234");
                assertEquals(code, 7, told.size());
                assertTrue(code + ": " + told, told.get(1).contains(I18n.t(entry)) && told.get(6).contains(I18n.t(entry)));
                assertTrue(code + ": " + told, told.get(4).contains("**" + address + "**") && told.get(2).contains("**1234**") && told.get(5).contains("**1234**"));
                for (String step : told) {
                    assertFalse(code + ": " + step, step.replace(address, "").matches(".*[,;:،，、].*") || step.contains("%"));
                }
            }
        }
    }

    /** Owner (2026-12-29): the open menu takes the room its longest name needs and no more, within limits. */
    @Test
    public void theMenuIsAsWideAsItsLongestName() {
        assertEquals("short names", 236, MainActivity.leftOpenDp(120));
        assertEquals("the name, 26 dp at each side and 4 to spare", 256, MainActivity.leftOpenDp(199.4f));
        assertEquals("a very long name scrolls by", 298, MainActivity.leftOpenDp(300));
    }

    /**
     * What is said of a channel that can't be played goes by why (owner, 2026-12-28): one that failed may be offline
     * or blocked; one given up at the limit took too long, with where to give it longer, named as Settings names it
     * (not when that is at its longest). With no network neither is said.
     */
    @Test
    public void aChannelThatFailsTellsWhy() {
        String path = "⚙ Settings → Playback → Give up on a stream after", next = "\n\nPress ▲ or ▼ for another one.",
                still = "\n\nIt still may not work after adjusting your settings.";
        assertEquals("given up by an error: nothing about waiting", "This channel isn't working right now.\nIt may be offline or blocked in your region.",
                MainActivity.failedText(false, false, false, 15, false));
        assertEquals("This station isn't working right now.\nIt may be offline or blocked in your region." + next,
                MainActivity.failedText(true, false, false, 15, true));
        assertEquals("given up at the limit: nothing about being offline", "This channel took too long to load.\nSee " + path + " to wait longer" + still,
                MainActivity.failedText(false, false, true, 15, false));
        assertEquals("This station took too long to load.\nSee " + path + " to wait longer" + still + next, MainActivity.failedText(true, false, true, 25, true));
        assertEquals("at its longest there is nothing longer to choose", "This channel took too long to load." + next,
                MainActivity.failedText(false, false, true, 40, true));
        for (boolean slow : new boolean[]{false, true}) {
            assertEquals("Network issues detected.\nPlayback resumes when the network is back.", MainActivity.failedText(false, true, slow, 15, true));
        }
        I18n.set("de");
        assertEquals("Dieser Sender hat zu lange zum Laden gebraucht.\n"
                + "Längere Wartezeit unter ⚙ Einstellungen → Wiedergabe → Stream aufgeben nach\n\n"
                + "Auch nach dem Anpassen der Einstellungen funktioniert es evtl. nicht.", MainActivity.failedText(false, false, true, 10, false));
    }

    /** "2 of 4 streams": Hindi names the whole first. */
    @Test
    public void hindiCountsStreamsOutOfTheMost() {
        I18n.set("hi");
        assertEquals("4 में से 2 स्ट्रीम", I18n.f("%d of %d streams", 2, 4));
    }

    @Test
    public void everyLanguageOfferedHasItsNameAndItsTexts() {
        assertEquals(I18n.CODES.length, I18n.NAMES.length);
        List<String> offered = new ArrayList<>(Arrays.asList(I18n.CODES)), translated = new ArrayList<>(Arrays.asList(I18n.COLUMNS));
        offered.removeAll(Arrays.asList("auto", "en")); // English is what the code is written in
        Collections.sort(offered);
        Collections.sort(translated);
        assertEquals(translated, offered);

        assertEquals("Ελληνικά", I18n.NAMES[Arrays.asList(I18n.CODES).indexOf("el")]);
        I18n.set("el");
        assertEquals("el", I18n.locale().getLanguage());
        assertEquals("Ρυθμίσεις", I18n.t("Settings"));
        I18n.set("id"); // the last language before Greek was added
        assertEquals("Setelan", I18n.t("Settings"));
    }

    @Test
    public void everyTextIsFilledInWithTheSameValues() {
        assertNone((lang, en, text) -> {
            List<String> want = filledIn(en), got = filledIn(text);
            return want.equals(got) ? null : "filled in with " + got + " instead of " + want;
        });
        // A % that isn't one of them would make String.format fail.
        assertNone((lang, en, text) -> PLACEHOLDER.matcher(text).replaceAll("").contains("%") ? "a stray %" : null);
    }

    /** The values a text takes: "1d", "2s"… by their place among the arguments, whatever order the text has them in. */
    private static List<String> filledIn(String text) {
        List<String> out = new ArrayList<>();
        Matcher m = PLACEHOLDER.matcher(text);
        int next = 1;
        while (m.find()) out.add((m.group(1) != null ? m.group(1) : String.valueOf(next++)) + m.group(2));
        Collections.sort(out);
        return out;
    }

    @Test
    public void lineBreaksAndSpacesBetweenKeysAreKept() {
        assertNone((lang, en, text) -> kept(SEPARATORS, "separators", en, text));
        assertNone((lang, en, text) -> text.equals(text.trim()) ? null : "spaces around it");
    }

    @Test
    public void keySignsAreKept() {
        assertNone((lang, en, text) -> kept(KEY_SIGNS, "signs", en, text));
    }

    /** Each hint has as many keys as in English, and OK is in its keycap wherever it is in the English one. */
    @Test
    public void keyHintsHaveTheSameKeys() {
        assertNone((lang, en, text) -> {
            if (!en.contains("  ")) return null;
            List<String[]> want = KeyHints.parse(en), got = KeyHints.parse(text);
            if (want.size() != got.size()) return got.size() + " parts instead of " + want.size();
            for (int i = 0; i < want.size(); i++) {
                String wantKey = want.get(i)[0], key = got.get(i)[0];
                if ((wantKey == null) != (key == null)) return "part " + i + " has the key " + key + " instead of " + wantKey;
                if (wantKey != null && all(WORD, wantKey).contains("OK") != all(WORD, key).contains("OK")) return "the key " + key;
            }
            return null;
        });
    }

    /**
     * In every language, what each key does is shown starting with a capital where the writing has them (owner,
     * 2026-12-26), and so is what to press in the messages that aren't lists of keys (paused, the sleep timer).
     */
    @Test
    public void whatAKeyDoesStartsWithACapitalInEveryLanguage() {
        int[] seen = {0};
        assertNone((lang, en, text) -> {
            if (!en.contains("  ")) return null;
            for (String[] item : KeyHints.parse(text)) {
                seen[0]++;
                if (Character.isLowerCase(item[1].codePointAt(0))) return "shown as: " + item[1];
            }
            return null;
        });
        assertTrue("hardly a key looked at: " + seen[0], seen[0] > 400);
        List<String> messages = Arrays.asList("Paused  ·  Press OK or Play to resume", "Paused  ·  Press Play to resume",
                "Sleep timer ended  ·  Press OK or Play to resume");
        int[] found = {0};
        assertNone((lang, en, text) -> {
            if (!messages.contains(en)) return null;
            found[0]++;
            String press = text.substring(text.indexOf("  ·  ") + 5); // shown as written, not through KeyHints
            return Character.isLowerCase(press.codePointAt(0)) ? "as written: " + press : null;
        });
        assertEquals("each of them in every language", messages.size() * I18n.COLUMNS.length, found[0]);
    }

    /**
     * Two keys that do the same thing are joined by "or", in each language's own word, never by "/" (owner, 2026-12-23:
     * the hints had both). A "/" that isn't between keys, as in "the TV / Radio switch", stays.
     */
    @Test
    public void twoKeysForOneActionAreJoinedByOr() {
        Map<String, String> or = new TreeMap<>();
        String[] words = {"es", "o", "fr", "ou", "de", "oder", "pt", "ou", "it", "o", "el", "ή", "zh", "或", "ja", "または", "ko", "또는",
                "hi", "या", "vi", "hoặc", "th", "หรือ", "id", "atau"};
        for (int i = 0; i < words.length; i += 2) or.put(words[i], words[i + 1]);
        assertEquals("a word for every language", I18n.COLUMNS.length, or.size());
        Pattern slashed = Pattern.compile("[▲▼◀▶] / | / [▲▼◀▶]");
        assertTrue(slashed.matcher("◀ ▶ / hold ▲ ▼  jump by letter").find());
        assertTrue(slashed.matcher("with ▲ / ▼, automatically").find());
        assertFalse(slashed.matcher("▲ at the top  ·  go to TV/Radio switch").find());
        int[] joined = {0};
        assertNone((lang, en, text) -> {
            if (slashed.matcher(en).find() || slashed.matcher(text).find()) return "keys joined by /";
            if (!en.contains("  ")) return null;
            List<String[]> want = KeyHints.parse(en), got = KeyHints.parse(text);
            for (int i = 0; i < want.size() && i < got.size(); i++) {
                String wantKey = want.get(i)[0], key = got.get(i)[0];
                if (wantKey == null || key == null) continue;
                if (wantKey.contains("/") || key.contains("/")) return "the key " + key + " has a /";
                if (!wantKey.contains(" or ")) continue;
                joined[0]++;
                // Chinese, Japanese and Thai write no space after their word when a word of theirs follows.
                String word = " " + or.get(lang) + (Arrays.asList("zh", "ja", "th").contains(lang) ? "" : " ");
                if (!key.contains(word)) return "the key " + key + " without" + word;
            }
            return null;
        });
        assertTrue("the hints with two keys were looked at: " + joined[0], joined[0] >= 2 * I18n.COLUMNS.length);
    }

    /** OK is what the remote says: in Latin letters everywhere, not the Greek or Russian ones that look the same. */
    @Test
    public void okIsInLatinLetters() {
        assertNone((lang, en, text) -> {
            for (String word : all(WORD, text)) if (word.matches("[OΟО][KΚК]") && !word.equals("OK")) return "OK in other letters";
            return all(Pattern.compile("\\bOK\\b"), en).size() <= all(Pattern.compile("OK"), text).size() ? null : "OK is missing";
        });
    }

    /** A letter of another alphabet that looks the same breaks searching, spoken menus and the font. */
    @Test
    public void noWordMixesAlphabets() {
        assertNone((lang, en, text) -> {
            for (String word : all(WORD, text)) {
                boolean latin = false, greek = false;
                for (int i = 0; i < word.length(); i++) {
                    Character.UnicodeScript script = Character.UnicodeScript.of(word.charAt(i));
                    latin |= script == Character.UnicodeScript.LATIN;
                    greek |= script == Character.UnicodeScript.GREEK;
                    if (script == Character.UnicodeScript.CYRILLIC) return "Cyrillic letters in " + word;
                }
                if (greek && !lang.equals("el")) return "Greek letters in " + word;
                if (greek && latin) return "Greek and Latin letters in " + word;
            }
            return null;
        });
    }

    /** Greek asks with ; and quotes with «». */
    @Test
    public void greekHasItsOwnPunctuation() {
        assertNone((lang, en, text) -> {
            if (!lang.equals("el")) return null;
            if (text.contains("?")) return "a Latin question mark";
            if (en.endsWith("?") != text.endsWith(";")) return en.endsWith("?") ? "not a question" : "a question";
            return all(Pattern.compile("[“”„\"]"), text).isEmpty() ? null : "other quotes";
        });
    }

    /** The viewer is spoken to as a friend, not formally: no -στε / -ετε / -άτε verbs, no σας. */
    @Test
    public void greekSpeaksInformally() {
        Pattern formal = Pattern.compile("(?<!\\p{L})(?:\\p{L}+(?:στε|ξτε|ψτε|ετε|είτε|άτε)|σας|εσάς)(?!\\p{L})");
        assertTrue(formal.matcher("Δοκιμάστε ξανά").find());
        assertNone((lang, en, text) -> lang.equals("el") && formal.matcher(text).find() ? "formal" : null);
    }

    @Test
    public void greekKeysAreNamedInTheirKeycaps() {
        I18n.set("el");
        assertEquals("[OK ή ΠΙΣΩ]Κλείσιμο πληροφοριών", keys("OK or BACK  ·  close overlay"));
        assertEquals("[OK]Προβολή καναλιών", keys("OK  ·  view channels"));
        assertEquals("[Κράτα OK]Άνοιγμα επιλογών", keys("Hold OK  open options"));
        assertEquals("[Κράτα ◀]Μετάβαση στα φίλτρα", keys("Hold ◀  ·  jump to filters"));
        assertEquals("[▲ στην κορυφή]Μετάβαση στις καρτέλες", keys("▲ at the top  ·  go to tabs"));
        // The key BACK is always ΠΙΣΩ.
        assertNone((lang, en, text) -> lang.equals("el") && en.contains("BACK") != text.contains("ΠΙΣΩ") ? "the key BACK" : null);
    }

    private static String keys(String en) {
        return KeyHintsTest.shown(I18n.t(en));
    }

    /** Greek capitals have no accents, except Ή ("or"); a diaeresis stays. Other languages keep theirs. */
    @Test
    public void headingsAreInProperCapitals() {
        I18n.set("el");
        assertEquals("ΣΥΝΗΘΕΙΕΣ", I18n.upper("Habits"));
        assertEquals("ΧΩΡΕΣ ΠΟΥ ΕΧΕΙΣ ΕΞΕΡΕΥΝΗΣΕΙ", I18n.upper("Countries you've tuned in to"));
        assertEquals("ΔΙΑΓΡΑΦΗ", I18n.upper("Delete"));
        assertEquals("OK Ή ΠΙΣΩ  ·  ΚΛΕΙΣΙΜΟ ΠΛΗΡΟΦΟΡΙΩΝ", I18n.upper("OK or BACK  ·  close overlay"));
        assertEquals("ΠΡΟΣΦΑΤΑ", I18n.upper("Recent"));
        assertEquals("a text without a translation, with ΐ and ϊ", "ΤΑΪΛΑΝΔΗ ΠΡΩΪΜΟ", I18n.upper("Ταϊλάνδη πρωΐμο"));
        I18n.set("es");
        assertEquals("HÁBITOS", I18n.upper("Habits"));
    }

    @Test
    public void greekNamesAreFoundSortedAndJumpedToWithoutAccents() {
        // Σ at the end of a word is written ς: either finds the other, in the middle of a word too.
        assertEquals(Channel.norm("ΕΛΛΑΣ"), Channel.norm("Ελλάς"));
        assertTrue(Channel.norm("Κόσμος").contains(Channel.norm("ΚΟΣ")));
        assertEquals("ειδησεισ", Channel.norm("Ειδήσεις"));
        I18n.set("el");
        assertTrue(I18n.countryMatches("GR", I18n.country("GR", "Greece"), Channel.norm("ΕΛΛΑΔΑ")));
        assertTrue("the English name still works", I18n.countryMatches("GR", I18n.country("GR", "Greece"), Channel.norm("greece")));
        assertEquals('Ε', LetterJump.letter("Έψιλον"));
        assertEquals('Ω', LetterJump.letter("ώρα"));
        List<Channel> list = new ArrayList<>();
        for (String n : new String[]{"Ωμέγα", "Έψιλον", "Άλφα", "Ζήτα", "άνεμος", "Εκκλησία"}) list.add(new Channel(false, n, n));
        I18n.sortByName(list);
        List<String> names = new ArrayList<>();
        for (Channel c : list) names.add(c.name);
        assertEquals(Arrays.asList("Άλφα", "άνεμος", "Εκκλησία", "Έψιλον", "Ζήτα", "Ωμέγα"), names);
    }

    /** The sync setting says beforehand that the other TV has to allow it (owner, 2026-12-29), by the name its button has. */
    @Test
    public void syncSaysToSelectAllowOnTheOtherTvInEveryLanguage() {
        try {
            for (String code : I18n.CODES) {
                if (code.equals("auto")) continue;
                I18n.set(code);
                String text = I18n.t("Copy your setup to or from another TV on your home network. Turn on the other TV and open WorldTV. Select Allow on that TV when asked.");
                assertTrue(code + ": " + text, text.contains(I18n.t("Allow")) && text.contains("WorldTV")); // and that WorldTV is open there (owner, the same day)
            }
        } finally {
            I18n.set("en");
        }
    }

    /**
     * Owner (2026-12-29): "don't use commas in settings descriptions or instructions", then "worry about all of them if they
     * don't need a comma": German, Greek and Chinese keep the few their grammar asks for. SettingsLayoutTest reads those on screen.
     */
    @Test
    public void instructionsHaveNoCommas() {
        Map<String, String[]> all = tables();
        for (String en : new String[]{
                "Enable the companion website on this TV:",
                "Copy your setup to or from another TV on your home network. Turn on the other TV and open WorldTV. Select Allow on that TV when asked.",
                "Check the internet connection and select “Refresh channel list”.",
                "Choose which setup to keep and select Allow on the other TV.",
                "Enable it on the TV:",
                "Too many wrong codes. Wait a minute and try again.",
                "It only works when WorldTV is open on this TV",
                "The companion website will load automatically once it's on",
                "The TV's address may have changed if it still doesn't connect. See %s on the TV",
                "No other TVs found. Open WorldTV on both TVs and scan again.",
                "VPN detected. Turn off your VPN before attempting to sync.",
                "See %s to wait longer",
                "Saves your settings and groups and your own channels and stations. Recent and stats are saved too. Keep the file somewhere safe. It includes your own channels' links and what was watched. Links from paid services can contain your password."}) {
            assertNotNull(en, all.get(en));
            assertFalse(en, en.contains(","));
            for (String text : all.get(en)) assertFalse(text, text.matches("(?s).*[,，、].*"));
        }
    }

    /** An empty page of groups says what a group is, between what it said before (owner, 2026-12-30), in every language; an empty group doesn't. */
    @Test
    public void anEmptyGroupsPageSaysWhatAGroupIs() {
        try {
            I18n.set("en");
            assertEquals("No groups yet.\nA group is a list of your own, such as Favorites or News.\nHold OK on a channel to add it to one.", MainActivity.nothingInGroup(null, false));
            assertFalse(MainActivity.nothingInGroup("News", false).contains("list of your own"));
            for (String lang : I18n.CODES) {
                I18n.set(lang);
                for (boolean radio : new boolean[]{false, true}) {
                    String[] lines = MainActivity.nothingInGroup(null, radio).split("\n"), group = MainActivity.nothingInGroup("News", radio).split("\n");
                    assertEquals(lang, 3, lines.length);
                    assertEquals(lang, 2, group.length);
                    assertTrue(lang + ": not a word on Favorites: " + lines[1], lines[1].contains(I18n.t("Favorites")));
                    assertTrue(lang + ": the last line tells what to do: " + lines[2], lines[2].contains("OK") && !lines[1].contains("OK"));
                }
            }
        } finally {
            I18n.set("en");
        }
    }

    /** A filter's counts say of what (owner, 2026-12-31); "In this group" stays as it is, and nothing stays nothing. */
    @Test
    public void aChoicesCountSaysOfWhat() {
        assertEquals("19 channels", MainActivity.countInWords("19", false));
        assertEquals("1 station", MainActivity.countInWords("1", true));
        assertEquals("In this group", MainActivity.countInWords("In this group", false));
        assertEquals("", MainActivity.countInWords("", true));
    }

    /** "3 of 30002 channels" beside a title: both numbers in every language, and as Chinese, Japanese and Korean write a place in a list (owner, 2026-12-30: "going to translate well?"). */
    @Test
    public void thePlaceInAListIsToldAsEachLanguageDoes() {
        try {
            for (String lang : I18n.CODES) {
                I18n.set(lang);
                for (String of : new String[]{"channels", "stations", "countries"}) {
                    String told = I18n.f("%1$d of %2$d " + of, 3, 30002);
                    assertTrue(lang + ": " + told, told.matches(".*\\b3\\b.*") && told.contains("30002"));
                    if (Arrays.asList("zh", "ja", "ko").contains(lang)) assertTrue(lang + ": " + told, told.matches("3 / 30002.+"));
                }
            }
            I18n.set("de");
            assertEquals("3 von 30002 Sendern", I18n.f("%1$d of %2$d channels", 3, 30002));
        } finally {
            I18n.set("en");
        }
    }

    /** Every filter's list says that its first choice has what the lists don't tell this of (owner, 2026-12-31), by that choice's own name, in every language. */
    @Test
    public void everyFilterSaysWhatItsFirstChoiceIncludes() {
        String[][] filters = {{"Country", "All countries"}, {"Category", "All categories"}, {"Broadcast language", "All languages"}, {"Quality", "All qualities"}};
        try {
            I18n.set("en");
            assertEquals("All countries includes channels without a listed country", MainActivity.allIncludes("Country", false));
            assertEquals("All countries includes stations without a listed country", MainActivity.allIncludes("Country", true));
            java.util.Map<String, String> english = new java.util.HashMap<>();
            for (String[] f : filters) for (boolean radio : new boolean[]{false, true}) english.put(f[0] + radio, MainActivity.allIncludes(f[0], radio));
            for (String code : I18n.CODES) {
                if (code.equals("auto")) continue;
                I18n.set(code);
                for (String[] f : filters) for (boolean radio : new boolean[]{false, true}) {
                    String told = MainActivity.allIncludes(f[0], radio);
                    assertTrue(code + " doesn't name the choice: " + told, told.contains(I18n.t(f[1])));
                    if (!code.equals("en")) assertFalse(code + " has no words for " + told, told.equals(english.get(f[0] + radio)));
                    if (!f[0].equals("Quality")) assertFalse(code + " says the same of TV and Radio: " + told, told.equals(MainActivity.allIncludes(f[0], !radio)));
                }
            }
        } finally {
            I18n.set("en");
        }
    }
}
