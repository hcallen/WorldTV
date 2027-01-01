package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Rect;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;

/** What is seen first when WorldTV opens (owner, 2026-12-29: "the empty list showing for a split second isn't great"). */
@RunWith(AndroidJUnit4.class)
public class FirstPictureDeviceTest {
    /** The time of the first drawing after a start of the kind each test sets up, and how many rows the list had then. */
    private final long[] drawn = new long[2];

    /** Whether the start's cover was on that first drawing, and the last one seen. */
    private boolean drawnCovered;
    private View coverSeen;

    /** Full screen, where a TV may have been left, has no list to wait for. */
    @Before
    public void startOnTheMenu() {
        Reach.startOnTheMenu();
    }

    /** Nothing is drawn until the saved list is read, and then the page with its rows. */
    @Test
    public void theFirstPictureHasTheList() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            long[] from = new long[1];
            scenario.onActivity(a -> {
                Reach.set(Reach.field(a, "tv"), "data", null); // as on a start: read from the TV's storage again
                Reach.call(a, "startTvLoad", false);
                assertEquals("the list isn't empty", 0, Reach.channelList(a).getCount());
                drawFrom(a);
                from[0] = SystemClock.uptimeMillis();
            });
            assertTrue("never drawn", Reach.waitFor(scenario, a -> drawn[0] > 0, 10_000));
            assertTrue("drawn with an empty list, though it came within the time there is", drawn[1] > 0 || drawn[0] - from[0] > 2_500);
            assertEquals("a cover over the list, or none where there is no list yet", drawn[1] == 0, drawnCovered);
        }
    }

    /** A list that doesn't come isn't waited for: the screen says that it is loading. One that is empty for good is shown at once. */
    @Test
    public void itNeverWaitsLong() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            for (String says : new String[]{I18n.t("Loading…"), I18n.t("No channels here.")}) {
                long[] from = new long[1];
                scenario.onActivity(a -> {
                    Reach.call(a, "setChannels", new ArrayList<Channel>(), says);
                    drawFrom(a);
                    from[0] = SystemClock.uptimeMillis();
                });
                assertTrue(says + ": never drawn", Reach.waitFor(scenario, a -> drawn[0] > 0, 10_000));
                long after = drawn[0] - from[0];
                if (says.equals(I18n.t("Loading…"))) assertTrue("drawn after " + after + " ms", after >= 2_000 && after < 6_000);
                else assertTrue("drawn after " + after + " ms", after < 1_000);
                assertEquals(says + ": under the start's cover", says.equals(I18n.t("Loading…")), drawnCovered);
            }
        }
    }

    /** What the empty list says was under the open menu: its words are beside it, and in the middle again once it folds. */
    @Test
    public void theOpenMenuDoesntCoverWhatAnEmptyListSays() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            for (boolean open : new boolean[]{true, false}) {
                scenario.onActivity(a -> {
                    Reach.call(a, "setChannels", new ArrayList<Channel>(), I18n.t("Loading the channel list…\nThe first launch takes a little longer."));
                    ((View) Reach.field(a, open ? "leftList" : "emptyText")).requestFocus();
                });
                assertTrue("the menu never " + (open ? "opened" : "folded"), Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "leftCollapsed") != open
                        && !((View) Reach.field(a, "emptyText")).isLayoutRequested() && !((View) Reach.field(a, "leftPane")).isLayoutRequested()));
                scenario.onActivity(a -> {
                    TextView text = (TextView) Reach.field(a, "emptyText");
                    Rect at = new Rect(), menu = new Rect();
                    text.getGlobalVisibleRect(at);
                    ((View) Reach.field(a, "leftPane")).getGlobalVisibleRect(menu);
                    float left = Float.MAX_VALUE, right = 0;
                    for (int i = 0; i < text.getLineCount(); i++) {
                        left = Math.min(left, text.getLayout().getLineLeft(i));
                        right = Math.max(right, text.getLayout().getLineRight(i));
                    }
                    left += at.left + text.getTotalPaddingLeft();
                    right += at.left + text.getTotalPaddingLeft();
                    assertTrue("its words start at " + left + ", under the menu that ends at " + menu.right, left >= menu.right);
                    if (!open) assertEquals("not in the middle", at.exactCenterX(), (left + right) / 2, 3);
                });
            }
        }
    }

    /**
     * Owner (2026-12-30, about the first start, which downloads the list: "a splash screen like sidestream has until the
     * channels are downloaded"): the page is drawn under a cover that says what is awaited, takes the remote meanwhile,
     * and is gone with the drawing that has the list.
     */
    @Test
    public void theFirstListIsAwaitedUnderACover() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            List<Channel> list = new ArrayList<>();
            scenario.onActivity(a -> list.addAll(((TvRepository) Reach.field(a, "tv")).data().all.subList(0, 20)));
            long from = awaitFirstList(scenario);
            assertTrue("never drawn", Reach.waitFor(scenario, a -> drawn[0] > 0, 10_000));
            assertTrue("drawn after " + (drawn[0] - from) + " ms, though no list is saved to wait for", drawn[0] - from < 1_500);
            assertTrue("the empty page was drawn without the cover", drawnCovered);
            scenario.onActivity(a -> {
                View cover = (View) Reach.field(a, "startCover"), root = (View) Reach.field(a, "root");
                assertEquals("as wide as the screen", root.getWidth(), cover.getWidth());
                assertEquals("as high as the screen", root.getHeight(), cover.getHeight());
                View logo = ((android.view.ViewGroup) cover).getChildAt(0);
                assertEquals("the logo isn't where Android's start picture has it", root.getHeight() / 2f, (logo.getTop() + logo.getBottom()) / 2f, 1);
                assertEquals("the logo isn't where Android's start picture has it", root.getWidth() / 2f, (logo.getLeft() + logo.getRight()) / 2f, 1);
                ArrayList<View> says = new ArrayList<>();
                cover.findViewsWithText(says, I18n.t("Loading the channel list…\nThe first launch takes a little longer."), View.FIND_VIEWS_WITH_TEXT);
                assertEquals("it doesn't say what is awaited", 1, says.size());
                assertTrue("what it says isn't on screen", says.get(0).isShown() && says.get(0).getHeight() > 0);
            });

            View[] focus = new View[1];
            scenario.onActivity(a -> focus[0] = a.getCurrentFocus());
            int lit = Reach.read(scenario, a -> ((android.widget.ListView) Reach.field(a, "leftList")).getSelectedItemPosition());
            for (int key : new int[]{KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_MENU}) Reach.press(key);
            Keys.back();
            scenario.onActivity(a -> {
                assertEquals("a key moved the highlight under the cover", focus[0], a.getCurrentFocus());
                assertTrue("a key opened something under the cover", !Keys.optionsOpen(a) && !Keys.choicesOpen(a) && Reach.field(a, "startCover") != null);
                assertEquals("a key chose an entry of the menu under the cover", null, Reach.field(a, "chosenWhileLoading"));
                assertEquals("a key moved in the menu under the cover", lit, ((android.widget.ListView) Reach.field(a, "leftList")).getSelectedItemPosition());
                assertTrue("one BACK left WorldTV", !a.isFinishing() && a.hasWindowFocus());
                giveBack(a, KeyEvent.ACTION_DOWN); // let go of when the page is there
                Reach.set(a, "tvLoadingShown", false);
                Reach.call(a, "setChannels", list, "");
                noteFirstDrawing(a);
            });
            assertTrue("never drawn", Reach.waitFor(scenario, a -> drawn[0] > 0, 10_000));
            assertTrue("the cover is still on the picture that has the list", !drawnCovered && drawn[1] == 20);
            assertTrue("the cover is still held", Reach.waitFor(scenario, a -> Reach.field(a, "startCover") == null
                    && ((android.view.ViewGroup) Reach.field(a, "root")).indexOfChild(coverSeen) < 0, 3_000));
            scenario.onActivity(a -> {
                assertTrue("the menu is open already", (boolean) Reach.field(a, "leftCollapsed"));
                giveBack(a, KeyEvent.ACTION_UP);
            });
            SystemClock.sleep(500);
            scenario.onActivity(a -> assertTrue("a BACK pressed under the cover opened the menu", (boolean) Reach.field(a, "leftCollapsed")));
            Keys.back();
            SystemClock.sleep(500);
            scenario.onActivity(a -> assertTrue("BACK for the cover and one for the page left WorldTV", !a.isFinishing() && a.hasWindowFocus()));
        }
    }

    /** A real first start without a network: no list is saved, every download is refused, and the page says so instead of the cover. */
    @Test
    public void withoutANetworkTheCoverGivesWayToWhatIsWrong() {
        javax.net.ssl.SSLSocketFactory before = javax.net.ssl.HttpsURLConnection.getDefaultSSLSocketFactory();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            java.io.File files = Reach.read(scenario, MainActivity::getFilesDir), aside = new java.io.File(files, "aside");
            assertTrue(aside.mkdir() || aside.isDirectory());
            javax.net.ssl.HttpsURLConnection.setDefaultSSLSocketFactory(new Refused());
            try {
                move(files, aside);
                scenario.onActivity(a -> {
                    Reach.set(Reach.field(a, "tv"), "data", null);
                    Reach.call(a, "startTvLoad", false);
                    drawFrom(a);
                });
                assertTrue("never drawn", Reach.waitFor(scenario, a -> drawn[0] > 0, 10_000));
                boolean covered = drawnCovered;
                assertTrue("still loading", Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "tvLoading"), 60_000));
                assertTrue("the cover hides that there is no list", Reach.waitFor(scenario, a -> Reach.field(a, "startCover") == null, 3_000));
                scenario.onActivity(a -> {
                    assertNull("the list was downloaded after all", Reach.call(Reach.field(a, "tv"), "data"));
                    TextView text = (TextView) Reach.field(a, "emptyText");
                    assertTrue(text.getText().toString(), text.getText().toString().startsWith(I18n.t("Couldn't load the channel list.")) && text.isShown());
                });
                assertTrue("the empty page was drawn before that", covered);
            } finally {
                move(aside, files);
                assertTrue(aside.delete());
            }
        } finally {
            javax.net.ssl.HttpsURLConnection.setDefaultSSLSocketFactory(before);
        }
    }

    /** No secure connection comes about, as without a network. Not a proxy that refuses: Android goes on without it. */
    private static final class Refused extends javax.net.ssl.SSLSocketFactory {
        final java.util.concurrent.CountDownLatch until;

        Refused() {
            this(new java.util.concurrent.CountDownLatch(0));
        }

        /** @param until nothing is said before this, as by a server that hangs */
        Refused(java.util.concurrent.CountDownLatch until) {
            this.until = until;
        }

        /** How many connections hang right now. */
        final java.util.concurrent.atomic.AtomicInteger waiting = new java.util.concurrent.atomic.AtomicInteger();

        private java.net.Socket refuse() throws java.io.IOException {
            waiting.incrementAndGet();
            try {
                until.await();
            } catch (InterruptedException e) {
                throw new java.io.InterruptedIOException();
            } finally {
                waiting.decrementAndGet();
            }
            throw new java.net.ConnectException("no network in this test");
        }

        @Override public String[] getDefaultCipherSuites() { return new String[0]; }
        @Override public String[] getSupportedCipherSuites() { return new String[0]; }
        @Override public java.net.Socket createSocket(java.net.Socket s, String host, int port, boolean close) throws java.io.IOException { return refuse(); }
        @Override public java.net.Socket createSocket(String host, int port) throws java.io.IOException { return refuse(); }
        @Override public java.net.Socket createSocket(String host, int port, java.net.InetAddress from, int fromPort) throws java.io.IOException { return refuse(); }
        @Override public java.net.Socket createSocket(java.net.InetAddress host, int port) throws java.io.IOException { return refuse(); }
        @Override public java.net.Socket createSocket(java.net.InetAddress host, int port, java.net.InetAddress from, int fromPort) throws java.io.IOException { return refuse(); }
    }

    /** The saved lists, from one folder to the other. */
    private static void move(java.io.File from, java.io.File to) {
        for (java.io.File f : from.listFiles(java.io.File::isFile)) assertTrue(f.getName(), f.renameTo(new java.io.File(to, f.getName())));
    }

    /** BACK twice leaves, as from the menu, and a list that can't be had is said on the page, not under the cover. */
    @Test
    public void theCoverIsNoDeadEnd() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            awaitFirstList(scenario);
            assertTrue("no cover", Reach.waitFor(scenario, a -> Reach.field(a, "startCover") != null, 5_000));
            scenario.onActivity(a -> {
                Reach.set(a, "tvLoadingShown", false);
                Reach.call(a, "setChannels", new ArrayList<Channel>(), I18n.t("Couldn't load the channel list."));
            });
            assertTrue("the cover hides that there is no list", Reach.waitFor(scenario, a -> Reach.field(a, "startCover") == null, 5_000));

            awaitFirstList(scenario);
            assertTrue("no cover", Reach.waitFor(scenario, a -> Reach.field(a, "startCover") != null, 5_000));
            MainActivity[] left = new MainActivity[1];
            scenario.onActivity(a -> left[0] = a);
            Keys.back();
            Keys.back();
            long until = SystemClock.uptimeMillis() + 5_000;
            while (!left[0].isFinishing() && left[0].hasWindowFocus() && SystemClock.uptimeMillis() < until) SystemClock.sleep(50);
            assertTrue("BACK twice doesn't leave", left[0].isFinishing() || !left[0].hasWindowFocus());
        }
    }

    /** The screen is made anew when the menu language changes: the one before no longer watches the window, which both have. */
    @Test
    public void aScreenMadeAnewIsntHeldUpByTheOneBefore() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            awaitFirstList(scenario);
            MainActivity[] before = new MainActivity[1];
            scenario.onActivity(a -> {
                before[0] = a;
                assertTrue("it doesn't watch", Reach.field(a, "startWatch") != null);
            });
            scenario.recreate();
            assertEquals("the screen before still watches every drawing", null, Reach.field(before[0], "startWatch"));
        }
    }

    /** In Radio the cover is there until the menu is, not while a list of stations is looked through, nor over what plays. */
    @Test
    public void theCoverLeavesRadioUsable() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            for (boolean stations : new boolean[]{false, true}) {
                scenario.onActivity(a -> {
                    Reach.set(a, "radioMode", true);
                    Reach.call(a, "setChannels", new ArrayList<Channel>(), I18n.t(stations ? "Loading…" : "Loading radio stations…"));
                    drawFrom(a);
                });
                assertTrue("never drawn", Reach.waitFor(scenario, a -> drawn[0] > 0, 10_000));
                assertEquals(stations ? "the menu is there, but can't be reached" : "the empty page was drawn", !stations, drawnCovered);
            }
            scenario.onActivity(a -> {
                Object pane = Reach.call(a, "active");
                Reach.call(a, "setChannels", new ArrayList<Channel>(), I18n.t("Loading radio stations…"));
                Reach.set(pane, "channel", new Channel(true, "cover-test", "Cover test"));
                drawFrom(a);
            });
            assertTrue("never drawn", Reach.waitFor(scenario, a -> drawn[0] > 0, 10_000));
            boolean covered = drawnCovered;
            scenario.onActivity(a -> {
                Reach.set(Reach.call(a, "active"), "channel", null);
                Reach.set(a, "radioMode", false);
            });
            assertTrue("the cover is over a station that plays", !covered);
        }
    }

    private static void giveBack(MainActivity a, int action) {
        long now = SystemClock.uptimeMillis();
        a.dispatchKeyEvent(new KeyEvent(now, now, action, KeyEvent.KEYCODE_BACK, 0));
    }

    /** As a start with nothing saved: the page is empty while the list is downloaded. @return since when */
    private long awaitFirstList(ActivityScenario<MainActivity> scenario) {
        long[] from = new long[1];
        scenario.onActivity(a -> {
            Reach.call(a, "showTvLoading");
            ((View) Reach.field(a, "emptyText")).requestFocus(); // the menu folded, as with a start on the list: there BACK opens it
            ((TextView) Reach.field(a, "emptyText")).setText("Downloading"); // as the download goes on, and not the words of a saved list
            drawFrom(a);
            from[0] = SystemClock.uptimeMillis();
        });
        return from[0];
    }

    private void browse(ActivityScenario<MainActivity> scenario) {
        Reach.tv(scenario);
        assertTrue("no list", Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "tvLoading") && Reach.channelList(a).getCount() > 0));
        Keys.open(scenario, Group.SEARCH);
        assertTrue("no list", Reach.waitFor(scenario, a -> Reach.channelList(a).getCount() > 0));
    }

    /** Waits for the list as a start does, and notes the first drawing after that. */
    private void drawFrom(MainActivity a) {
        Reach.call(a, "drawOnceListed");
        noteFirstDrawing(a);
        ((View) Reach.field(a, "root")).invalidate();
    }

    private void noteFirstDrawing(MainActivity a) {
        drawn[0] = drawn[1] = 0;
        ((View) Reach.field(a, "root")).getViewTreeObserver().addOnDrawListener(() -> {
            if (drawn[0] > 0) return;
            drawn[1] = Reach.channelList(a).getCount();
            View cover = (View) Reach.field(a, "startCover");
            if (cover != null) coverSeen = cover;
            drawnCovered = cover != null && cover.isShown();
            drawn[0] = SystemClock.uptimeMillis();
        });
    }

    /**
     * The same from a real start, with nothing of it set going by the test (review of 2026-12-30: with the call left out of
     * onCreate the tests still passed): the first drawing of a screen just started has the saved list, or came once it had
     * been waited for.
     */
    @Test
    public void aStartDrawsNothingBeforeTheList() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario); // so that a list is saved
        }
        android.app.Application app = (android.app.Application) androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext().getApplicationContext();
        long[] created = new long[1];
        Started watch = new Started(a -> {
            created[0] = SystemClock.uptimeMillis();
            noteFirstDrawing(a);
        });
        app.registerActivityLifecycleCallbacks(watch);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            assertTrue("never drawn", Reach.waitFor(scenario, a -> drawn[0] > 0, 20_000));
            assertTrue("drawn with an empty list " + (drawn[0] - created[0]) + " ms after it was made", drawn[1] > 0 || drawn[0] - created[0] > 2_500);
        } finally {
            app.unregisterActivityLifecycleCallbacks(watch);
        }
    }

    /**
     * Owner (2026-12-31, of the note over the page that the list was being updated): "is it possible to just hide the channel
     * refresh with the splash screen", "give the user some note that it's downloading the latest channel and station list". Lists
     * that are due are downloaded under the cover, which says so, and WorldTV opens with them.
     */
    @Test
    public void listsThatAreDueComeUnderTheCover() {
        Due due = new Due(null);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            assertTrue("the cover doesn't say it", waits(scenario));
            scenario.onActivity(a -> assertEquals("a list is there already", 0, Reach.channelList(a).getCount()));
            boolean[] noted = new boolean[1];
            assertTrue("it never opened", Reach.waitFor(scenario, a -> {
                noted[0] |= !((java.util.Map<?, ?>) Reach.field(Reach.field(a, "busy"), "jobs")).isEmpty();
                return opened(a);
            }, 120_000));
            assertFalse("a note over the page says it as well", noted[0]);
            scenario.onActivity(a -> {
                assertFalse("the lists are still due", TvRepository.due(a.getFilesDir()));
                assertFalse("it opened with the old list", (boolean) Reach.field(Reach.field(a, "tv"), "notShownYet"));
            });
        } finally {
            due.putBack();
        }
    }

    /** Owner (2026-12-31): "make sure it advances if channel list refresh fails": with the list there is; the next start, the same day, doesn't wait for it again. */
    @Test
    public void listsThatCantBeHadDontHoldUpTheStart() {
        Due due = new Due(new Refused());
        try {
            try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
                assertTrue("it is held up", Reach.waitFor(scenario, FirstPictureDeviceTest::opened, 60_000));
                assertTrue("they weren't asked for", due.askedAt() > 0);
                scenario.onActivity(a -> {
                    assertTrue("they came after all", TvRepository.due(a.getFilesDir()));
                    assertFalse("another list was made of the old ones", (boolean) Reach.field(Reach.field(a, "tv"), "notShownYet"));
                });
            }
            long asked = due.askedAt();
            try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
                assertTrue("the next one is held up", Reach.waitFor(scenario, FirstPictureDeviceTest::opened, 60_000));
                assertEquals("it waited for them again", asked, due.askedAt());
            }
        } finally {
            due.putBack();
        }
    }

    /**
     * The same when the server takes the connection and never says anything: after a while the list there is will do. Closed before
     * that, WorldTV still opens where it was left (review of 2026-12-31).
     */
    @Test
    public void aDownloadThatHangsDoesntHoldUpTheStart() {
        Refused hangs = new Refused(new java.util.concurrent.CountDownLatch(1));
        Due due = new Due(hangs);
        String left = "{\"list\":\"search\",\"radio\":false,\"row\":\"none\"}";
        Reach.prefs("worldtv_state").edit().putString("leftOff", left).commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            assertTrue("it doesn't wait", waits(scenario));
            assertTrue("nothing hangs", Reach.waitFor(scenario, a -> hangs.waiting.get() > 0, 10_000));
            assertEquals("closed now, where it was left is forgotten", left, Reach.prefs("worldtv_state").getString("leftOff", null));
            SystemClock.sleep(1_000);
            scenario.onActivity(a -> {
                assertFalse("it opened by itself", opened(a));
                View root = (View) Reach.field(a, "root");
                Runnable open = (Runnable) Reach.field(a, "openNow");
                root.removeCallbacks(open);
                root.postDelayed(open, 1); // the time is up
            });
            assertTrue("it is held up", Reach.waitFor(scenario, FirstPictureDeviceTest::opened, 30_000));
            assertTrue("the download was over already", hangs.waiting.get() > 0);
            assertEquals("where it was left would be used twice", null, Reach.prefs("worldtv_state").getString("leftOff", null));
        } finally {
            hangs.until.countDown();
            due.putBack();
        }
    }

    /** The time is set going with the wait: nobody has to do anything for it. */
    @Test
    public void theWaitEndsByItself() {
        Refused hangs = new Refused(new java.util.concurrent.CountDownLatch(1));
        Due due = new Due(hangs);
        MainActivity.startUpdateMs = 3_000;
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            assertTrue("it is held up", Reach.waitFor(scenario, FirstPictureDeviceTest::opened, 30_000));
            assertTrue("nothing hung", hangs.waiting.get() > 0);
        } finally {
            hangs.until.countDown();
            due.putBack();
        }
    }

    /**
     * Review of 2026-12-31: an app update on offer came over the cover, which went for good, and the list came under the person's hands
     * when the download ended. The offer waits; a question from another TV, which can't, has the page with its list under it at once.
     */
    @Test
    public void whatComesOverTheCoverEndsTheWait() {
        Refused hangs = new Refused(new java.util.concurrent.CountDownLatch(1));
        Due due = new Due(hangs);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            assertTrue("it doesn't wait", waits(scenario));
            scenario.onActivity(a -> {
                Reach.set(a, "updateRelease", Reach.release("2999.1.1", "Test"));
                Reach.set(a, "updateState", Reach.field(a, "UPDATE_AVAILABLE"));
                Reach.set(a, "updateOffered", false);
                Reach.call(a, "offerUpdate");
                assertFalse("the update is offered over the cover", (boolean) Reach.call(a, "anyOverlayShowing"));
                Reach.set(a, "updateState", Reach.field(a, "UPDATE_IDLE"));
                Reach.set(a, "updateRelease", null);
                Reach.call(a, "showSettings"); // any page or pop-up will do
            });
            assertTrue("no list under it", Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "updatingAtStart") && Reach.channelList(a).getCount() > 5000, 20_000));
            assertTrue("the download was over already", hangs.waiting.get() > 0);
            Object shown = Reach.read(scenario, Reach::shown);
            hangs.until.countDown();
            assertTrue("the download never ended", Reach.waitFor(scenario, a -> hangs.waiting.get() == 0, 20_000));
            SystemClock.sleep(3_000);
            scenario.onActivity(a -> org.junit.Assert.assertSame("the list was made again after it opened", shown, Reach.shown(a)));
        } finally {
            hangs.until.countDown();
            due.putBack();
        }
    }

    /** The cover is there and says what is downloaded. */
    private static boolean waits(ActivityScenario<MainActivity> scenario) {
        return Reach.waitFor(scenario, a -> {
            View cover = (View) Reach.field(a, "startCover");
            ArrayList<View> says = new ArrayList<>();
            if (cover != null) cover.findViewsWithText(says, I18n.t("Downloading the latest channel and station lists…"), View.FIND_VIEWS_WITH_TEXT);
            return !says.isEmpty() && says.get(0).isShown() && says.get(0).getHeight() > 0;
        }, 20_000);
    }

    private static boolean opened(MainActivity a) {
        return Reach.field(a, "startCover") == null && !(boolean) Reach.field(a, "updatingAtStart")
                && Reach.channelList(a).isShown() && Reach.channelList(a).getCount() > 5000;
    }

    /** A TV whose saved lists are a year old, and which hasn't waited for new ones today. Only the download ends the wait, unless a test says otherwise. */
    private final class Due {
        private final javax.net.ssl.SSLSocketFactory before = javax.net.ssl.HttpsURLConnection.getDefaultSSLSocketFactory();
        private final java.util.Map<java.io.File, Long> times = new java.util.HashMap<>();
        private final long old = System.currentTimeMillis() - 365 * 24 * 3_600_000L, waits = MainActivity.startUpdateMs;

        /** @param network what every connection is made with from now on, or null for the real one */
        Due(Refused network) {
            java.io.File dir;
            try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
                browse(scenario); // so that a list is saved
                dir = Reach.read(scenario, MainActivity::getFilesDir);
            }
            for (java.io.File f : dir.listFiles(java.io.File::isFile)) times.put(f, f.lastModified());
            try {
                age(dir, network);
            } catch (RuntimeException | Error e) { // no test has it yet, to put it back
                putBack();
                throw e;
            }
        }

        private void age(java.io.File dir, Refused network) {
            for (java.io.File f : times.keySet()) assertTrue(f.getName(), f.setLastModified(old));
            if (network != null) { // merged again from the files with their new times, as they would be: else there is always something new
                javax.net.ssl.HttpsURLConnection.setDefaultSSLSocketFactory(new Refused());
                try {
                    new TvRepository().refresh(dir);
                } catch (java.io.IOException e) {
                    throw new AssertionError(e);
                }
                assertTrue("not due", TvRepository.due(dir));
                javax.net.ssl.HttpsURLConnection.setDefaultSSLSocketFactory(network);
            }
            MainActivity.startUpdateMs = 600_000;
            Reach.prefs("worldtv_state").edit().remove("startUpdate").commit();
        }

        long askedAt() {
            return Reach.prefs("worldtv_state").getLong("startUpdate", 0);
        }

        void putBack() {
            javax.net.ssl.HttpsURLConnection.setDefaultSSLSocketFactory(before);
            MainActivity.startUpdateMs = waits;
            Reach.startOnTheMenu();
            times.forEach((f, at) -> { // those that came meanwhile have their own
                if (f.lastModified() / 1000 == old / 1000) assertTrue(f.getName(), f.setLastModified(at));
            });
        }
    }

    /** Tells of WorldTV's screen as soon as it is made, before its first picture. */
    private static final class Started implements android.app.Application.ActivityLifecycleCallbacks {
        private final java.util.function.Consumer<MainActivity> then;

        Started(java.util.function.Consumer<MainActivity> then) {
            this.then = then;
        }

        @Override public void onActivityCreated(android.app.Activity a, android.os.Bundle state) { }
        @Override public void onActivityStarted(android.app.Activity a) {
            if (a instanceof MainActivity) then.accept((MainActivity) a);
        }
        @Override public void onActivityResumed(android.app.Activity a) { }
        @Override public void onActivityPaused(android.app.Activity a) { }
        @Override public void onActivityStopped(android.app.Activity a) { }
        @Override public void onActivitySaveInstanceState(android.app.Activity a, android.os.Bundle state) { }
        @Override public void onActivityDestroyed(android.app.Activity a) { }
    }
}
