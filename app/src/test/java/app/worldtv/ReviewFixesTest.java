package app.worldtv;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.*;

/** What the review of the whole app found (owner, 2026-12-28: "perform a deep code review for bugs and performance issues"). */
public class ReviewFixesTest {
    // ------------------------------------------------------------------ updates

    /**
     * WorldTV stays in memory for days: an update on offer is looked for again once GitHub's last answer is old, so a
     * newer one replaces it (it went on offering the first one it had found, also when that download was gone).
     */
    @Test
    public void anUpdateOnOfferIsLookedForAgain() {
        long now = 1_800_000_000_000L, hour = 3_600_000L;
        for (int offered : new int[]{MainActivity.UPDATE_AVAILABLE, MainActivity.UPDATE_INSTALL_FAILED}) {
            assertTrue("found seven hours ago", MainActivity.updateCheckDue(offered, now - 7 * hour, now));
            assertFalse("found an hour ago", MainActivity.updateCheckDue(offered, now - hour, now));
        }
        for (int busy : new int[]{MainActivity.UPDATE_CHECKING, MainActivity.UPDATE_DOWNLOADING}) {
            assertFalse("never over a check or a download", MainActivity.updateCheckDue(busy, 0, now));
        }
    }

    @Test
    public void whatAnAnswerMakesOfTheUpdateOnOffer() {
        int available = MainActivity.UPDATE_AVAILABLE;
        assertArrayEquals("the first one found is told of", new int[]{available, 1}, MainActivity.updateFound(null, "2026.12.13", true, "2026.12.12"));
        assertArrayEquals("the same one again isn't told of again", new int[]{available, 0}, MainActivity.updateFound("2026.12.13", "2026.12.13", true, "2026.12.12"));
        assertArrayEquals("a newer one is", new int[]{available, 1}, MainActivity.updateFound("2026.12.13", "2027.1.1", true, "2026.12.12"));
        assertArrayEquals("no answer: the one on offer stays", new int[]{available, 0}, MainActivity.updateFound("2026.12.13", null, false, "2026.12.12"));
        assertArrayEquals("no answer and none on offer", new int[]{MainActivity.UPDATE_CHECK_FAILED, 0}, MainActivity.updateFound(null, null, false, "2026.12.12"));
        assertArrayEquals("no answer, and the one that was on offer is installed by now", new int[]{MainActivity.UPDATE_CHECK_FAILED, 0},
                MainActivity.updateFound("2026.12.13", null, false, "2026.12.13"));
        assertArrayEquals("installed already", new int[]{MainActivity.UPDATE_CURRENT, 0}, MainActivity.updateFound("2026.12.13", "2026.12.13", true, "2026.12.13"));
        assertArrayEquals("nothing to download for it", new int[]{MainActivity.UPDATE_CHECK_FAILED, 0}, MainActivity.updateFound(null, "2026.12.13", false, "2026.12.12"));
    }

    /** Android can refuse an update before the download is seen to: Settings then says "Try again", not "Install now". */
    @Test
    public void anUpdateRefusedAtOnceStaysRefused() {
        assertEquals(MainActivity.UPDATE_INSTALL_FAILED, MainActivity.afterDownload(true, MainActivity.UPDATE_INSTALL_FAILED));
        assertEquals("on offer, if it is cancelled", MainActivity.UPDATE_AVAILABLE, MainActivity.afterDownload(true, MainActivity.UPDATE_DOWNLOADING));
        assertEquals("never downloaded", MainActivity.UPDATE_INSTALL_FAILED, MainActivity.afterDownload(false, MainActivity.UPDATE_DOWNLOADING));
    }

    /** Random over the other mode's page said "No stations found." of channels. */
    @Test
    public void nothingLeftToPlayIsSaidOfWhatWasPickedFrom() {
        List<Channel> channels = java.util.Collections.singletonList(new Channel(false, "a", "A")), stations = java.util.Collections.singletonList(new Channel(true, "b", "B"));
        assertEquals("No channels here.", MainActivity.nothingToPlay(channels, true));
        assertEquals("No stations found.", MainActivity.nothingToPlay(stations, false));
        assertEquals("No stations found.", MainActivity.nothingToPlay(java.util.Collections.emptyList(), true));
    }

    /** Cancel in Android's own question is no failure: the update stays on offer, with nothing said. */
    @Test
    public void anInstallThatWasCancelledIsNoFailure() {
        assertEquals(MainActivity.UPDATE_AVAILABLE, MainActivity.afterInstall(android.content.pm.PackageInstaller.STATUS_FAILURE_ABORTED));
        for (int failed : new int[]{android.content.pm.PackageInstaller.STATUS_FAILURE, android.content.pm.PackageInstaller.STATUS_FAILURE_STORAGE,
                android.content.pm.PackageInstaller.STATUS_FAILURE_INVALID, android.content.pm.PackageInstaller.STATUS_FAILURE_CONFLICT}) {
            assertEquals(MainActivity.UPDATE_INSTALL_FAILED, MainActivity.afterInstall(failed));
        }
    }

    // ------------------------------------------------------------------ lists and what is kept

    /**
     * A country's number counted from its list is good only while what is hidden stays the same: a station that fails
     * anywhere else (Recent, a group), or plays again, changes what that list would show.
     */
    @Test
    public void aCountedNumberIsGoneOnceWhatIsHiddenChanges() {
        FilteredCounts counts = new FilteredCounts();
        counts.put("DE|any|true", 40, 7);
        counts.put("FR|any|true", 12, 7);
        assertEquals(Integer.valueOf(40), counts.get("DE|any|true", 7));
        assertNull("a station failed since: it isn't known any more", counts.get("DE|any|true", 8));
        counts.put("DE|any|true", 39, 8); // its list was loaded again
        assertEquals(Integer.valueOf(39), counts.get("DE|any|true", 8));
        assertNull("counted before that", counts.get("FR|any|true", 8));
        counts.clear();
        assertNull(counts.get("DE|any|true", 8));
    }

    /** The channel played again (WorldTV opened where it was left, another of its streams) writes nothing: Recent is as it was. */
    @Test
    public void recentIsntWrittenWhenNothingChanged() {
        Fakes.MemoryPrefs prefs = new Fakes.MemoryPrefs();
        Recents recents = new Recents(prefs);
        Channel one = Fakes.channel("one", "One", "http://s.example/1"), two = Fakes.channel("two", "Two", "http://s.example/2");
        recents.add(one);
        recents.add(two);
        int writes = prefs.writes;
        assertEquals(2, writes);
        recents.add(two);
        assertEquals("the newest one played again", writes, prefs.writes);
        recents.add(one);
        assertEquals("another order is written", writes + 1, prefs.writes);
        assertEquals(Arrays.asList("One", "Two"), Fakes.names(recents.list(false, 10)));
    }

    /** Syncing sends no stats any more: starting, allowing or preparing one doesn't save them first, on the screen's own thread. */
    @Test
    public void syncingBetweenTvsSavesNoStatsFirst() throws IOException {
        String source = new String(Files.readAllBytes(new File("src/main/java/app/worldtv/MainActivity.java").toPath()), StandardCharsets.UTF_8);
        for (String method : new String[]{"void startSync(TvSync.Peer peer, boolean send, View row) {", "public boolean prepareCopy() throws IOException {",
                "syncAllowButton.setOnClickListener(v -> {"}) {
            int at = source.indexOf(method);
            assertTrue(method, at > 0);
            String body = source.substring(at, source.indexOf("\n    }", at));
            assertFalse(method + " saves the stats", body.contains("saveStatsNow"));
        }
        int tvs = source.indexOf("public List<TvSync.Peer> findTvs() {");
        String found = source.substring(tvs, source.indexOf("return found;", tvs));
        assertTrue("the TVs found are written only when they are other ones", found.contains("PrefWrites.putIfChanged(statePrefs, \"syncRecent\""));
        assertFalse(found.contains(".edit()"));
    }

    // ------------------------------------------------------------------ the player's looks

    /** One place says how much of a pane's logo shows; a message and Radio's now-playing page no longer undo each other. */
    @Test
    public void aLogoIsDimBehindAMessageAndUnseenUnderTheNowPlayingPage() {
        assertEquals(1f, MainActivity.logoAlpha(false, false), 0);
        assertEquals("behind \"Paused\"", 0.25f, MainActivity.logoAlpha(false, true), 0);
        assertEquals("the page is opaque: nothing of it is drawn", 0f, MainActivity.logoAlpha(true, false), 0);
        assertEquals(0f, MainActivity.logoAlpha(true, true), 0);
    }

    // ------------------------------------------------------------------ the companion website and other TVs

    /** A playlist file's bytes are read as a playlist from a link is: UTF-8, and line by line Windows' letters where it isn't. */
    @Test
    public void aPlaylistFileThatIsntUtf8KeepsItsLetters() {
        byte[] old = "#EXTM3U\n#EXTINF:-1,Télé Nature\nhttp://s.example/a\n".getBytes(StandardCharsets.ISO_8859_1);
        byte[] modern = "#EXTM3U\n#EXTINF:-1,Télé 日本\nhttp://s.example/b\n".getBytes(StandardCharsets.UTF_8);
        // As the page sends them: each byte a character.
        assertEquals("#EXTM3U\n#EXTINF:-1,Télé Nature\nhttp://s.example/a\n", Customs.fileText(new String(old, StandardCharsets.ISO_8859_1)));
        assertEquals("#EXTM3U\n#EXTINF:-1,Télé 日本\nhttp://s.example/b\n", Customs.fileText(new String(modern, StandardCharsets.ISO_8859_1)));
        List<Channel> found = Customs.parsePlaylist(false, "", "", Customs.fileText(new String(old, StandardCharsets.ISO_8859_1)));
        assertEquals(Collections.singletonList("Télé Nature"), Fakes.names(found));
    }

    /** Asking which video formats the TV decodes takes a while: not under the lock that every logged line waits for. */
    @Test
    public void theDecodersArentAskedUnderTheLogsLock() throws Exception {
        assertFalse(Modifier.isSynchronized(Diagnostics.class.getDeclaredMethod("decoders").getModifiers()));
        assertFalse(Modifier.isSynchronized(Diagnostics.class.getDeclaredMethod("askedDecoders").getModifiers()));
        assertTrue("what the screen's thread tells it does take that lock", Modifier.isSynchronized(Diagnostics.class.getDeclaredMethod("onScreen").getModifiers()));
    }

    private static List<String[]> addresses(String... namesAndAddresses) {
        List<String[]> out = new ArrayList<>();
        for (int i = 0; i < namesAndAddresses.length; i += 2) out.add(new String[]{namesAndAddresses[i], namesAndAddresses[i + 1]});
        return out;
    }

    /**
     * A TV is on a network by an IPv6 address alone too (found by the review of 2026-12-28: only IPv4 counted, so on
     * such a network every stream that failed was told as "no network", and nothing else was tried).
     */
    @Test
    public void aNetworkWithIpv6AloneIsANetwork() throws Exception {
        assertTrue(BackupServer.reaches(java.net.InetAddress.getByName("192.168.1.20")));
        assertTrue("IPv6 alone", BackupServer.reaches(java.net.InetAddress.getByName("2001:db8::20")));
        assertTrue("IPv6 of a home's own", BackupServer.reaches(java.net.InetAddress.getByName("fd12:3456::20")));
        assertFalse("the one every interface gives itself", BackupServer.reaches(java.net.InetAddress.getByName("fe80::1")));
        assertFalse(BackupServer.reaches(java.net.InetAddress.getByName("::1")));
        assertFalse(BackupServer.reaches(java.net.InetAddress.getByName("127.0.0.1")));
    }

    /** The website's address and where other TVs are looked for: the home network's, not a network the TV makes itself. */
    @Test
    public void theHomeNetworksAddressIsTheOneShown() {
        assertEquals("192.168.1.20", BackupServer.homeAddress(addresses("wlan0", "192.168.1.20")));
        assertEquals("a Wi-Fi Direct group isn't the home network", "10.0.0.7", BackupServer.homeAddress(addresses("p2p-wlan0-0", "192.168.49.1", "wlan0", "10.0.0.7")));
        assertEquals("192.168.1.20", BackupServer.homeAddress(addresses("tun0", "10.8.0.2", "eth0", "192.168.1.20")));
        for (String vpn : new String[]{"wg0", "ppp0", "tap0", "ipsec0"}) {
            assertEquals(vpn, "10.0.0.7", BackupServer.homeAddress(addresses(vpn, "192.168.9.2", "eth0", "10.0.0.7")));
        }
        assertEquals("192.168 first, as before", "192.168.1.20", BackupServer.homeAddress(addresses("eth0", "10.0.0.7", "wlan0", "192.168.1.20")));
        assertEquals("nothing else: better than none", "192.168.43.1", BackupServer.homeAddress(addresses("ap0", "192.168.43.1")));
        assertNull("neither the website nor other TVs are there on a VPN alone", BackupServer.homeAddress(addresses("tun0", "10.8.0.2")));
        assertEquals("10.0.0.7", BackupServer.homeAddress(addresses("tun0", "192.168.9.2", "eth0", "10.0.0.7")));
        assertNull(BackupServer.homeAddress(addresses()));
    }

    /** A change from the website that is being made isn't told as failed: it is only given up on while it hasn't started. */
    @Test
    public void workThatHasStartedIsWaitedFor() throws Exception {
        Executor later = work -> new Thread(() -> {
            sleep(150);
            work.run();
        }).start();
        assertEquals("started in time, and slow", "done", Util.doneBy(w -> new Thread(w).start(), () -> {
            sleep(400);
            return "done";
        }, 100, 5_000));

        AtomicBoolean ran = new AtomicBoolean();
        CountDownLatch over = new CountDownLatch(1);
        Executor tooLate = work -> new Thread(() -> {
            sleep(400);
            work.run();
            over.countDown();
        }).start();
        try {
            Util.doneBy(tooLate, () -> {
                ran.set(true);
                return "done";
            }, 100, 5_000);
            fail("it hadn't started in time");
        } catch (IOException expected) {
            // told as not done
        }
        assertTrue(over.await(5, TimeUnit.SECONDS));
        assertFalse("told as not done, it mustn't be done after all", ran.get());

        assertEquals("a little late is in time", "done", Util.doneBy(later, () -> "done", 2_000, 5_000));
        try {
            Util.doneBy(Runnable::run, () -> {
                throw new IllegalStateException("broken");
            }, 100, 100);
            fail("what it threw was lost");
        } catch (IOException expected) {
            assertTrue(String.valueOf(expected.getCause()), expected.getCause().getCause() instanceof IllegalStateException);
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The TV that asks waits longer than the other one may take: the question, its turn behind an upload, and putting the setup in place. */
    @Test
    public void theAskingTvWaitsLongerThanTheOtherMayTake() {
        assertTrue(TvSync.WAIT_MS >= TvSync.ANSWER_SECONDS * 1000 + BackupServer.RESTORE_TURN_MS + 20_000);
    }

    // ------------------------------------------------------------------ the Guide

    /** A guide's hours from UTC count with or without a space before them. */
    @Test
    public void aGuidesTimeZoneCountsWithoutASpaceToo() {
        long utc = Guide.time("20261213190000 +0000");
        assertTrue(utc > 0);
        assertEquals(utc, Guide.time("20261213200000 +0100"));
        assertEquals("no space before it", utc, Guide.time("20261213200000+0100"));
        assertEquals(utc, Guide.time("20261213143000-0430"));
        assertEquals("without seconds", utc, Guide.time("202612132000+0100"));
        assertEquals("none given: UTC", utc, Guide.time("20261213190000"));
        assertEquals(utc, Guide.time("20261213190000 "));
    }
}
