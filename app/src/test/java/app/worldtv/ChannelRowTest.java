package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/** What a row of the lists tells (owner, 2026-12-29, "D3"): its country under the name, the rest in one badge, its kind first (owner, 2026-12-30). */
public class ChannelRowTest {
    /** Most of what a badge can tell. */
    private static final int IN_BADGE = Channel.Row.KIND | Channel.Row.LOCK | Channel.Row.GROUP | Channel.Row.QUALITY | Channel.Row.STREAMS;
    private static final int FROM = Channel.Row.FLAG | Channel.Row.PLACE;
    /** The same as in the badge for a channel in no group. */
    private static final int ALONE = IN_BADGE & ~Channel.Row.GROUP;
    private Channel.Hidden hidden;

    @Before
    public void english() {
        hidden = Channel.hidden;
        I18n.set("en");
        I18n.catalogCountryNames(java.util.Collections.singletonMap("CA", "Canada"));
    }

    @After
    public void restore() {
        Channel.hidden = hidden;
    }

    private static Channel channel(Channel.Source... sources) {
        Channel c = new Channel(false, "lake.ca", "Lake");
        c.country = "CA";
        c.countryName = "Canada";
        c.tags = "Documentary, Nature";
        c.sources.addAll(java.util.Arrays.asList(sources));
        return c;
    }

    private static Channel.Source stream(int n, String quality, String label, boolean locked) {
        return new Channel.Source("https://tv.example/" + n + ".m3u8", null, null, quality, label, locked);
    }

    private static final String ABOUT = Util.flag("CA") + " Canada";

    @Test
    public void oneStreamHasOnlyItsQualityInTheBadge() {
        Channel.Row row = channel(stream(1, "720p", null, false)).row();
        assertEquals(ABOUT, row.line(FROM));
        assertEquals("720p", row.badge("", "", "", ALONE));
        assertEquals("720p  │  📁", row.badge("", "", "", IN_BADGE));
    }

    /**
     * Two streams of one channel in a group are told apart by the number that is added to the usual line (owner, 2026-12-30: "show
     * the stream number on just those rows"), and only a channel that is in the list more than once is found for it.
     */
    @Test
    public void twoStreamsOfOneChannelAreToldApart() {
        Channel lake = channel(stream(1, "720p", null, false), stream(2, "1080p", "Lake East", false), stream(3, "720p", null, false));
        Channel first = lake.withStream("https://tv.example/1.m3u8"), second = lake.withStream("https://tv.example/2.m3u8");
        Channel other = new Channel(false, "river.ca", "River");
        java.util.Set<String> both = new java.util.HashSet<>(java.util.Arrays.asList("https://tv.example/1.m3u8", "https://tv.example/2.m3u8"));
        assertEquals(java.util.Collections.singletonMap(lake.key(), both), Channel.severalStreams(java.util.Arrays.asList(first, other, second)));
        assertTrue(Channel.severalStreams(java.util.Arrays.asList(first, other)).isEmpty());

        int[] usual = Channel.Row.usual(FROM), more = Channel.Row.with(usual, Channel.Row.STREAMS);
        assertEquals("alike until then", first.row().line(usual), second.row().line(usual));
        assertEquals(ABOUT + "  ·  Stream 1 of 3", first.row().line(more));
        assertEquals(ABOUT + "  ·  Stream 2 of 3  ·  Lake East", second.row().line(more));
        assertEquals("what is chosen stays as it was", 2, usual.length);
    }

    /** Found by the review of 2026-12-30: with Hide streams that failed on, two that failed were both "Stream 2 of 3", in the badge too. */
    @Test
    public void twoStreamsThatFailedHaveNumbersOfTheirOwn() {
        Channel lake = channel(stream(1, "720p", null, false), stream(2, "720p", null, false), stream(3, "720p", null, false), stream(4, "720p", null, false));
        Channel second = lake.withStream("https://tv.example/2.m3u8"), third = lake.withStream("https://tv.example/3.m3u8");
        java.util.Set<String> streams = Channel.severalStreams(java.util.Arrays.asList(second, third)).get(lake.key());
        Channel.hidden = (c, stream) -> stream == 1 || stream == 2;
        assertEquals("Stream 2 of 4", second.rowBeside(streams).line(Channel.Row.STREAMS));
        assertEquals("Stream 3 of 4", third.rowBeside(streams).line(Channel.Row.STREAMS));
        assertEquals("📡 2 / 4", second.rowBeside(streams).badge("", "", "", Channel.Row.STREAMS));
        assertEquals("📡 3 / 4", third.rowBeside(streams).badge("", "", "", Channel.Row.STREAMS));
        Channel.hidden = Channel.NONE;
        assertEquals("Stream 3 of 4", third.rowBeside(streams).line(Channel.Row.STREAMS));
    }

    /** Found 2026-12-30 in Chinese: a kind cut right after its first value kept the line between the two. */
    @Test
    public void aKindCutBetweenTwoValuesEndsWithTheFirst() {
        for (String cut : new String[]{"News…", "News …", "News /…", "News / …", "News / Mo…"}) assertEquals(cut, "News…", Channel.neatCut(cut));
        assertEquals("News / Movi…", Channel.neatCut("News / Movi…"));
        assertEquals("News / Movies", Channel.neatCut("News / Movies"));
        assertEquals("…", Channel.neatCut("…"));
        assertEquals("", Channel.neatCut(""));
    }

    /** Owner (2026-12-30): "customize what appears in those badges": each part by itself, and no line or gap left of what is out. */
    @Test
    public void theBadgeTellsOnlyWhatIsChosen() {
        Channel.Row row = channel(stream(1, "720p", "West", true), stream(2, "1080p", "East", true)).row();
        assertEquals("News  │  📡 2  │  1080p / 720p  │  📁  🔒", row.badge("", "", "News", IN_BADGE));
        assertEquals("News  │  📡 2  │  1080p / 720p  │  📁  🆕  🔒", row.badge("", "", "News", IN_BADGE | Channel.Row.ADDED));
        assertEquals("News", row.badge("", "", "News", Channel.Row.KIND));
        assertEquals("🔒", row.badge("", "", "News", Channel.Row.LOCK));
        assertEquals("📡 2", row.badge("", "", "News", Channel.Row.STREAMS));
        assertEquals("📁", row.badge("", "", "News", Channel.Row.GROUP));
        assertEquals("🆕", row.badge("", "", "News", Channel.Row.ADDED));
        assertEquals("1080p / 720p", row.badge("", "", "News", Channel.Row.QUALITY));
        assertEquals("News  │  1080p / 720p", row.badge("", "", "News", Channel.Row.KIND | Channel.Row.QUALITY));
        assertEquals("", row.badge("", "", "News", 0));
    }

    /** Owner (2026-12-30): "hide the flag and country, add the flag and country to the tags": each place by itself. */
    @Test
    public void theCountryIsWhereItIsChosen() {
        Channel.Row row = channel(stream(1, "720p", "West", false)).row();
        String place = row.place;
        assertTrue("no flag and country: " + place, place.startsWith(row.flag() + " ") && place.length() > row.flag().length() + 1);
        assertEquals(place, row.line(FROM));
        assertEquals("", row.line(FROM & ~Channel.Row.PLACE & ~Channel.Row.FLAG));
        // Owner, the same day: "separate the Country Name and Flag".
        assertEquals(Util.flag("CA"), row.line(Channel.Row.FLAG));
        assertEquals("Canada", row.line(Channel.Row.PLACE));
        assertEquals("one in each place", "Canada  │  News", row.badge(row.country(), "", "News", Channel.Row.KIND | Channel.Row.PLACE));
        assertEquals("the flag alone", Util.flag("CA") + "  │  News", row.badge(row.country(), "", "News", Channel.Row.KIND | Channel.Row.FLAG));
        assertEquals("both", place + "  │  News", row.badge(row.country(), "", "News", Channel.Row.KIND | FROM));
        Channel nowhere = new Channel(false, "bare.ca", "Bare");
        nowhere.sources.add(stream(1, null, null, false));
        for (int tells : new int[]{Channel.Row.FLAG, Channel.Row.PLACE, FROM}) {
            assertEquals("", nowhere.row().line(tells));
            assertEquals("", nowhere.row().badge(nowhere.row().country(), "", "", tells));
        }
    }

    /** Owner (2026-12-30): "allow you to choose if it shows up in a badge or underneath the title": each under it by itself, in words, in a set order. */
    @Test
    public void eachCanBeUnderTheTitleToo() {
        Channel c = channel(stream(1, "720p", "West", true), stream(2, "1080p", "East", true));
        c.languages = new String[]{"en", "fr"};
        Channel.Row row = c.row();
        assertEquals("English / French", row.line(Channel.Row.LANGUAGE));
        assertEquals("Documentary / Nature", row.line(Channel.Row.KIND));
        assertEquals("2 streams", row.line(Channel.Row.STREAMS));
        assertEquals("1080p / 720p", row.line(Channel.Row.QUALITY));
        assertEquals(Channel.lockedText(), row.line(Channel.Row.LOCK));
        assertEquals("📁", row.line(Channel.Row.GROUP));
        assertEquals("🆕", row.line(Channel.Row.ADDED));
        assertEquals(ABOUT + "  ·  English / French  ·  Documentary / Nature  ·  2 streams  ·  1080p / 720p  ·  📁  ·  🆕  ·  " + Channel.lockedText(),
                row.line(FROM | Channel.Row.LANGUAGE | Channel.Row.ADDED | IN_BADGE));
        assertEquals("one stream isn't counted", "", channel(stream(1, null, null, false)).row().line(Channel.Row.STREAMS));
    }

    @Test
    public void aRowWithNothingToTellHasNoBadge() {
        Channel.Row row = channel(stream(1, null, null, false)).row();
        assertEquals("", row.badge("", "", "", ALONE));
        assertEquals("📁", row.badge("", "", "", IN_BADGE));
    }

    @Test
    public void severalStreamsAreCountedWithEveryQualityBestFirst() {
        Channel.Row row = channel(stream(1, "720p", "West", false), stream(2, "1080p", "East", true), stream(3, "720p", null, false)).row();
        assertEquals("not locked: two of them work anywhere", "📡 3  │  1080p / 720p", row.badge("", "", "", ALONE));
        assertEquals(ABOUT, row.line(FROM));
    }

    @Test
    public void theLockIsForAChannelWithNoStreamThatWorksEverywhere() {
        assertEquals("📡 2  │  1080p  │  📁  🔒", channel(stream(1, "1080p", null, true), stream(2, "1080p", null, true)).row().badge("", "", "", IN_BADGE));
        assertEquals("🔒", channel(stream(1, null, null, true)).row().badge("", "", "", ALONE));
    }

    @Test
    public void streamsHiddenBecauseTheyFailedAreNotCounted() {
        Channel c = channel(stream(1, "1080p", null, false), stream(2, "720p", null, false), stream(3, "480p", null, false));
        assertEquals("📡 3  │  1080p / 720p / 480p", c.row().badge("", "", "", ALONE));
        Channel.hidden = (of, stream) -> stream == 0;
        assertEquals("📡 2  │  720p / 480p", c.row().badge("", "", "", ALONE));
    }

    @Test
    public void aGroupsStreamSaysWhichOneItIsWithItsOwnQualityAndLock() {
        Channel.Row row = channel(stream(1, "720p", "West", false), stream(2, "1080p", "East", true)).withStream("https://tv.example/2.m3u8").row();
        assertEquals(ABOUT + "  ·  Stream 2 of 2  ·  East", row.line(FROM | Channel.Row.STREAMS));
        assertEquals("told of though it isn't chosen", ABOUT, row.line(FROM));
        // Each place by itself (review of 2026-12-30: chosen for the badge, it stood under the name).
        assertEquals("📡 2 / 2  │  1080p  │  🔒", row.badge("", "", "", ALONE));
        assertEquals("told of though it isn't chosen", "1080p  │  🔒", row.badge("", "", "", ALONE & ~Channel.Row.STREAMS));
        assertEquals("a channel's only stream has no number", "1080p", channel(stream(1, "1080p", "East", false)).withStream("https://tv.example/1.m3u8").row().badge("", "", "", ALONE));
    }

    @Test
    public void itsKindComesFirstInTheBadge() {
        Channel.Row row = channel(stream(1, "720p", null, true)).row();
        assertEquals("Documentary / Nature", row.kind);
        assertEquals("Documentary / Nature  │  720p  │  📁  🔒", row.badge("", "", row.kind, IN_BADGE));
        assertEquals("cut short, the rest stays whole", "Docu…  │  720p  │  🔒", row.badge("", "", "Docu…", ALONE));
        assertEquals("alone", "Documentary / Nature", channel(stream(1, null, null, false)).row().badge("", "", "Documentary / Nature", ALONE));
        assertEquals("a group's stream too", "Documentary / Nature", channel(stream(1, null, null, false), stream(2, null, null, false)).withStream("https://tv.example/2.m3u8").row().kind);
        Channel plain = channel(stream(1, null, null, false));
        plain.tags = "";
        assertEquals("", plain.row().kind);
        assertEquals("under the preview and in the Guide it stays in the line", ABOUT + "  ·  Documentary / Nature  ·  720p", channel(stream(1, "720p", null, false)).meta());
    }

    @Test
    public void aStationsGenresStartWithACapitalThereToo() {
        Channel c = new Channel(true, "0123", "Lake FM");
        c.tags = "arts, classical";
        c.sources.add(stream(1, null, null, false));
        assertEquals("Arts / Classical", c.row().kind);
    }

    /** Owner (2026-12-30): "add … language in badge", "display the actual language": by name, never by code; where there is no room for all, the first and how many more. */
    @Test
    public void itsLanguagesComeBetweenTheCountryAndTheCategory() {
        Channel c = channel(stream(1, "720p", null, false));
        c.languages = new String[]{"en", "fr"};
        Channel.Row row = c.row();
        assertEquals("English / French", row.language(true));
        assertEquals("English +1", row.language(false));
        Channel one = channel(stream(1, "720p", null, false)), more = channel(stream(1, "720p", null, false)); // a channel's row is made once
        one.languages = new String[]{"es"};
        assertEquals("Spanish", one.row().language(false));
        more.languages = new String[]{"en", "", "fr", "de"};
        assertEquals("English +2", more.row().language(false));
        assertEquals("", channel(stream(1, "720p", null, false)).row().language(true));
        int all = IN_BADGE | Channel.Row.LANGUAGE | Channel.Row.PLACE;
        assertEquals("Canada  │  English +1  │  News  │  720p", row.badge("Canada", "English +1", "News", all & ~Channel.Row.GROUP));
        assertEquals("not until it is chosen", "News  │  720p", row.badge("Canada", "English +1", "News", ALONE));
    }

    /** Owner (2026-12-30): "add settings to change what appears in the guide rows too", "have the defaults be how they are right now". */
    @Test
    public void theGuidesLineIsAsItWasButForTheQuality() {
        Channel one = channel(stream(1, "720p", null, true)), several = channel(stream(1, "720p", "West", false), stream(2, "1080p", null, true), stream(3, "720p", "Lake", false));
        Channel bare = new Channel(false, "bare.ca", "Bare");
        bare.sources.add(stream(1, null, null, false));
        for (Channel c : new Channel[]{one, channel(stream(1, null, "Lake", false)), channel(stream(1, null, "West", false)).withStream("https://tv.example/1.m3u8"), several, bare,
                several.withStream("https://tv.example/1.m3u8"), several.withStream("https://tv.example/2.m3u8"), several.withStream("https://tv.example/3.m3u8")}) {
            assertEquals(c.meta(), c.guideLine(Channel.Row.USUAL_IN_GUIDE | Channel.Row.QUALITY));
        }
        assertEquals("mock-up 9 has no quality", ABOUT + "  ·  Documentary / Nature  ·  " + Channel.lockedText(), one.guideLine(Channel.Row.USUAL_IN_GUIDE));
        assertEquals("", bare.guideLine(Channel.Row.USUAL_IN_GUIDE));
    }

    @Test
    public void theGuidesLineTellsOnlyWhatIsChosen() {
        Channel c = channel(stream(1, "720p", "West", false), stream(2, "1080p", "East", true)).withStream("https://tv.example/2.m3u8");
        c.languages = new String[]{"en", "fr"};
        assertEquals(Util.flag("CA") + "  ·  Documentary / Nature", c.guideLine(Channel.Row.FLAG | Channel.Row.KIND));
        assertEquals("Canada", c.guideLine(Channel.Row.PLACE));
        assertEquals(ABOUT, c.guideLine(Channel.Row.PLACE | Channel.Row.FLAG));
        assertEquals("English / French", c.guideLine(Channel.Row.LANGUAGE));
        assertEquals("Stream 2 of 2  ·  East", c.guideLine(Channel.Row.STREAMS));
        assertEquals("1080p  ·  " + Channel.lockedText(), c.guideLine(Channel.Row.QUALITY | Channel.Row.LOCK));
        assertEquals("📁  ·  🆕", c.guideLine(Channel.Row.GROUP | Channel.Row.ADDED));
        assertEquals("", c.guideLine(0));
    }

    /** Under the preview (owner, 2026-12-30: "show the quality badge instead" of the category). */
    @Test
    public void thePanelTellsItsCountryAndQuality() {
        Channel c = channel(stream(1, "720p", null, true), stream(2, "1080p", "West", false));
        assertEquals(ABOUT, c.inCard(1).place);
        assertEquals("nor its lock", "720p", inBadge(c.inCard(0)));
        assertEquals("nor its stream's name or number", "1080p", inBadge(c.inCard(1)));
        assertEquals("no stream chosen", "1080p / 720p", inBadge(c.inCard(-1)));
        assertEquals("a stream that doesn't say", "", inBadge(channel(stream(1, null, null, false)).inCard(0)));
    }

    /** Under the preview (owner, 2026-12-30: "do your recommendation"): which of its streams is on, by its place among the ones to choose from. */
    @Test
    public void theBadgeUnderThePreviewSaysWhichStreamIsOn() {
        Channel c = channel(stream(1, "720p", null, false), stream(2, "1080p", "West", false), stream(3, null, null, false));
        assertEquals("1 / 3", c.streamPlace(0));
        assertEquals("3 / 3", c.streamPlace(2));
        assertEquals("not known yet", "", c.streamPlace(-1));
        assertEquals("its only one", "", channel(stream(1, null, null, false)).streamPlace(0));
        Channel.hidden = (of, at) -> at == 0;
        assertEquals("the first is left out, as in Switch stream", "2 / 2", c.streamPlace(2));
    }

    private static String inBadge(Channel.Row row) {
        return row.badge("", "", row.kind, Channel.Row.KIND | Channel.Row.QUALITY);
    }

    /** Owner (2026-12-30): the flag is under the title, before its country's name, until someone chooses, and the number of streams nowhere; in the badge both are among the icons. */
    @Test
    public void theFlagIsUnderTheTitleAndNoStreamsAreCountedUntilSomeoneChooses() {
        Channel.Row row = channel(stream(1, "720p", null, true), stream(2, "720p", null, true)).row();
        assertEquals(ABOUT, row.line(Channel.Row.USUAL));
        assertEquals("the badge has the category and the region lock", "News  │  🔒", row.badge("", "", "News", "", MainActivity.badgeDetails().tells));
        int alone = ALONE | Channel.Row.FLAG;
        assertEquals(row.flag() + "  │  News  │  📡 2  │  720p  │  🔒", row.badge("", "", "News", alone));
        assertEquals("with its name beside it", ABOUT + "  │  News  │  📡 2  │  720p  │  🔒", row.badge("Canada", "", "News", alone | Channel.Row.PLACE));
    }

    /** Owner (2026-12-30): "allow you to change their order": told in the order chosen, a line only beside words, and flag and name together only where they stand together. */
    @Test
    public void theDetailsComeInTheOrderChosen() {
        Channel.Row row = channel(stream(1, "720p", null, true), stream(2, "720p", null, true)).row();
        int flag = Channel.Row.FLAG, place = Channel.Row.PLACE, kind = Channel.Row.KIND, quality = Channel.Row.QUALITY, lock = Channel.Row.LOCK, streams = Channel.Row.STREAMS;
        assertEquals("🔒  📡 2  │  720p  │  News", row.badge("", "", "News", "720p", new int[]{lock, streams, quality, kind}));
        assertEquals("Canada " + row.flag() + "  🔒", row.badge("Canada", "", "", "", new int[]{place, flag, lock}));
        assertEquals(row.flag() + "  🔒  │  Canada", row.badge("Canada", "", "", "", new int[]{flag, lock, place}));
        assertEquals("what there is nothing of leaves no gap", "🔒  📡 2", row.badge("", "", "", "", new int[]{lock, kind, streams}));
        assertEquals("720p  ·  Canada " + row.flag() + "  ·  2 streams", row.line(new int[]{quality, place, flag, streams}));
        assertEquals(row.flag() + "  ·  720p  ·  Canada", row.line(new int[]{flag, quality, place}));
        assertEquals("720p  ·  Canada", channel(stream(1, "720p", null, false)).guideLine(new int[]{quality, streams, place}));
    }

    /** What is saved: every detail in its order, and which are off. What a saved text doesn't name, or isn't a detail, does no harm. */
    @Test
    public void theDetailsAreKeptInTheirOrder() {
        MainActivity.Details d = MainActivity.badgeDetails();
        assertEquals("the category and the region lock (owner, 2026-12-30)", "-flag,-country,-language,category,-streams,-quality,-group,-new,lock", d.saved());
        org.junit.Assert.assertArrayEquals(new int[]{Channel.Row.KIND, Channel.Row.LOCK}, d.tells);
        d.read("-flag,-country,-language,category,-streams,quality,group,-new,lock");
        org.junit.Assert.assertArrayEquals(Channel.Row.usual(Channel.Row.USUAL), MainActivity.channelDetails().tells);
        org.junit.Assert.assertArrayEquals(Channel.Row.usual(Channel.Row.USUAL_IN_GUIDE), MainActivity.guideDetails().tells);
        // The stations' own (owner, 2026-12-30: "I only want a genre badge for radio stations and not the quality"): no region lock, which none has.
        assertEquals("-flag,-country,-language,category,-streams,-quality,-group,-new", MainActivity.stationBadge().saved());
        assertEquals("flag,country,-language,-category,-streams,-quality,-group,-new", MainActivity.stationDetails().saved());
        MainActivity.Details station = MainActivity.stationBadge();
        station.read("lock,quality");
        assertEquals("a region lock from elsewhere", "quality,-flag,-country,-language,category,-streams,-group,-new", station.saved());
        assertTrue(d.set("quality", "up"));
        assertTrue(d.set("quality", "up"));
        assertTrue(d.set("streams", "on"));
        assertFalse("on already", d.set("streams", "on"));
        assertFalse("the first", d.set("flag", "up"));
        assertFalse("the last", d.set("lock", "down"));
        assertTrue(d.set("category", "off"));
        assertEquals("-flag,-country,-language,quality,-category,streams,group,-new,lock", d.saved());
        org.junit.Assert.assertArrayEquals(new int[]{Channel.Row.QUALITY, Channel.Row.STREAMS, Channel.Row.GROUP, Channel.Row.LOCK}, d.tells);
        MainActivity.Details again = MainActivity.badgeDetails();
        again.read(d.saved());
        assertEquals(d.saved(), again.saved());
        org.junit.Assert.assertArrayEquals(d.tells, again.tells);
        again.read("lock,xxx,-quality,lock,,-");
        assertEquals("the rest after them, as they usually are", "lock,-quality,-flag,-country,-language,category,-streams,-group,-new", again.saved());
    }
}
