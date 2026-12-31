package app.worldtv;

import static app.worldtv.Palette.*;
import static app.worldtv.Channel.norm;
import static app.worldtv.RadioGenres.RADIO_GENRES;

import android.media.MediaCodec;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.database.DataSetObserver;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.ViewPropertyAnimator;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.common.C;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import androidx.media3.common.text.Cue;
import androidx.media3.common.text.CueGroup;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.TransferListener;
import androidx.media3.exoplayer.DecoderCounters;
import androidx.media3.exoplayer.ExoPlaybackException;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.source.MediaSource;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntFunction;

/**
 * WorldTV: a remote-friendly live TV + radio guide for Google TV / Android TV and Fire TV.
 * Left: TV/Radio switch and countries/categories. Middle: channels. Right: live preview.
 */
@androidx.media3.common.util.UnstableApi
public class MainActivity extends Activity {

    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    static final String PLAYER_UA = "WorldTV/1.0 (Linux; Android TV) Media3";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newFixedThreadPool(3);
    private final Random random = new Random();

    private SharedPreferences prefs, statePrefs;
    private Stores stores;
    private TvRepository tv;
    private RadioRepository radio;
    private ChannelGroups channelGroups;
    private Recents recents;
    private Customs customs;
    private Stats stats;
    private ImageLoader images;
    private Guide guide;
    private boolean radioMode, fullscreen, tvLoading, stopped, paused, resumedLast;
    private BackupRestore backupRestore;
    private BroadcastReceiver installReceiver;
    private int activeInstallSessionId = -1;
    private List<Group> groups = new ArrayList<>();
    private List<Channel> shown = new ArrayList<>();
    // Countries listed above the channels in search results. Channel rows in channelList
    // start after these, so list positions are offset by shownCountries.size().
    private List<Group> shownCountries = new ArrayList<>();
    private boolean focusChannelsWhenLoaded;
    private Group currentGroup;
    private RadioBrowse radioBrowse;
    private List<Group> radioCountries = Collections.emptyList();
    private boolean loadingMore, globeLoading, globeNextZones;
    private Runnable globeNext; // the globe to open once the map has loaded
    private volatile int loadToken;

    // Sleep timer
    private long sleepEndAt;
    private boolean sleepWarned;

    // Radio full-screen Now Playing stage
    private FrameLayout radioStage;
    private FrameLayout radioStageBody;
    private ImageView radioStageLogo;
    private TextView radioStageName, radioStageMeta, radioStageWatched, radioStageTrack, radioStageArtist, radioStageClock;
    private View radioStageLine;
    private StageGlow radioStageGlow;
    /** The colour of the picture on the radio page, which its glow has or is fading to. */
    private int stageColor = StageGlow.PLAIN;
    private int radioDriftStep;
    /** Where the radio page drifts to, one step a minute, in dp: at most 8 either way. */
    static final int[][] STAGE_DRIFT_DP = {{0, 0}, {6, -3}, {8, 4}, {-5, 4}, {-8, -2}, {3, -4}};
    static final long STAGE_DRIFT_MS = 4000;

    // Full-screen quick menu (Hold OK in full screen)
    private FrameLayout quickMenuOverlay;
    private LinearLayout quickMenuRows;
    private TextView quickMenuTitle;
    private int choiceReturnRow = -1, subMenuReturnRow = -1;
    /** The options submenu open (Closed captions, Stream health), to go back to from one of its choices. */
    private java.util.function.IntConsumer subMenu;

    // Multi-view (2 to 4 channels playing simultaneously)
    private static final int MAX_SPLIT = 4;
    /** What is on screen. The first is also the guide's preview; the rest are used in multi-view only. */
    private final Pane[] panes = new Pane[MAX_SPLIT];
    private static final AudioAttributes AUDIO = new AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build();

    private boolean multiView() { return splitCount > 1; }
    private int splitCount = 1; // 1 = normal, 2 = side-by-side, 3 = 3-pane, 4 = 2x2 quad
    private int splitActive;    // which of the panes the remote and the sound belong to
    private final MultiLayout multiLayout = new MultiLayout();
    private LinearLayout splitBar;
    private TextView splitHint;
    private final PressOrHold fullscreenOk = new PressOrHold();
    private SplitOutline splitOutline;

    // Multi-view channel picker (OK on any pane to quickly swap its stream)
    private FrameLayout splitPickerOverlay;
    private TextView splitPickerTitle;
    private LinearLayout splitPickerTabs;
    private TextView splitPickerCount;
    private final PressOrHold pickerOk = new PressOrHold();
    private EditText splitPickerSearch;
    private TextView splitPickerSearchChip;
    private LinearLayout splitPickerSearchRow;
    private ListView splitPickerList;
    private TextView splitPickerEmpty;
    private boolean splitPickerAdding;
    private int splitPickerMenuRow = -1; // the options row the picker was opened from, or -1
    /** 0 = Search & browse (radio: the current list and search), 1 = Groups, 2 = Recent, 3 = By country (radio). */
    private int splitPickerTab;
    private final List<Channel> splitPickerChannels = new ArrayList<>();
    private final List<Group> splitPickerCountries = new ArrayList<>();
    private ChannelAdapter splitPickerAdapter;
    private LinearLayout splitPickerFilterRow;
    /** The picker's own copy of Search & browse's filters, which it starts with (null = all). */
    private String pickCountry, pickCategory;
    /** Broadcast language: a code, "any", "device" or "menu". */
    private String pickLang = "any";
    /** The picker lists radio stations (Change station): no country, category or language filter. */
    private boolean splitPickerRadio;
    /** Counts radio lookups, so only the newest one fills the picker. */
    private volatile int splitPickerLoad;
    private final Map<Integer, ListCursor> pickerPositions = new HashMap<>();
    // Companion website overlay
    private FrameLayout backupOverlay;
    private TextView backupUrlText, backupScan, backupSteps, backupCloseButton;
    /** The page's title, what it is for, where from and how: Companion website's or GitHub's (showAddress). */
    private TextView[] backupTexts;
    /** The address as a QR code, beside it, while there is one to show. */
    private LinearLayout backupQrBox;
    private ImageView backupQr;
    private volatile BackupServer backupServer;

    private FrameLayout root;
    private BusyNote busy;
    private View playerFocus; // holds the highlight in full screen
    private FrameLayout browse;
    /** The left menu's own layer, over the browse screen and over Stats. */
    private FrameLayout menuLayer;
    private LinearLayout infoBar, infoBadges, infoCard, infoNow;
    private ImageView infoLogo;
    /** What is under the preview, its tags (all but the first), the line over the program or song, and the row with the program's times. */
    private LinearLayout nowPanel;
    private View nowRule;
    private ChannelHead nowHead;
    private TimedLine nowLine, guideTop, guideLine;
    /** The station that named a song: the song's place is kept from then on. */
    private String songOf = "";
    private Drawable infoProgress;
    private TextView infoTime, infoWatched;
    private ListView leftList, channelList;
    private TextView middleTitle, middleCount;
    private LinearLayout leftPane, midPane, rightPane;
    /** What is left free in the right column, between what plays and the keys. */
    private View previewRoom;
    private boolean leftCollapsed;
    private LinearLayout menuHeader;
    private TextView menuTitle, modeTv, modeRadio, globeName, globeMeta, emptyText, nowName, nowMeta, nowTitle, nowWhen, nowProgram, nowTrack, nowArtist, nowWatched, infoName, infoMeta, infoProgram, infoHint;
    private EditText searchBox;
    private TextView searchChip;
    // Search & browse: single row of 🔍 (expands to searchBox on highlight) + filter chips + Random.
    private LinearLayout browseBar, recentSearchRow, browseCountryRow;
    /** 🔍 and its search box on the filter rows of Search & browse, the channel pop-up and the Guide. */
    private SearchPill browsePill, pickerPill, guidePill;
    private String browseCountry, browseCategory;
    private static final int MAX_RECENT_SEARCHES = 8;
    /**
     * The preview picture, 16:9, and the margins of the corner it sits in: one size and place on the browse screen
     * and in the Guide (owner, 2026-12-17).
     */
    static final int PREVIEW_W = 320, PREVIEW_H = 180, PREVIEW_TOP = 24, PREVIEW_RIGHT = 40;
    /** The left menu's width folded (a rail of icons, as in Rewind), and its padding. */
    static final int RAIL_DP = 76, MENU_SIDE = 14, MENU_TOP = 24, MENU_BOTTOM = 12; // less room below: Refresh's note keeps some free there
    /**
     * How wide the open menu can be, and is, the section list in Settings with it: as wide as the longest name in the menu's
     * language needs (owner, 2026-12-29: it took too much room), and a longer one scrolls by while it is highlighted.
     */
    static final int LEFT_OPEN_MIN_DP = 236, LEFT_OPEN_MAX_DP = 298;
    private int leftOpenDp;
    /** The room a list keeps around its rows for the highlight's ring. */
    private static final int LIST_SIDE = 2;
    /** How far in the logo over the open menu starts, its size, and the height of the row it is in. */
    private static final int MENU_LOGO_IN = 9, MENU_LOGO_DP = 30, MENU_HEAD_DP = 36;
    /** The left menu's row height in px, shared out by {@link #fitMenu()}; 0 before the menu is laid out. */
    private int menuRowPx;
    private FrameLayout globeOverlay;
    private GlobeView globe;
    private View previewSlot;
    private GroupAdapter groupAdapter;
    private ChannelAdapter channelAdapter;

    private final Runnable hideInfo = () -> setInfoVisible(false);

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle state) {
        Diagnostics.install(this);
        super.onCreate(state);
        stores = Stores.open(this);
        prefs = stores.main;
        // Read anew from here on: after a backup was restored, nothing held from before was saved any more.
        for (SharedPreferences file : stores.files()) PrefWrites.readAnew(file);
        statePrefs = getSharedPreferences("worldtv_state", MODE_PRIVATE);
        Customs.fixStored(stores.custom, prefs, statePrefs, stores.stats);
        I18n.set(setting("lang", "auto"));
        KeyHints.shown = on("keyHints", true);
        leavePrimeSetting();
        leaveGlobeTimesSetting();
        loadBrowse();
        radioBrowse = new RadioBrowse(statePrefs);
        tv = new TvRepository();
        radio = new RadioRepository(new File(getCacheDir(), "radio")); // its own folder, which it keeps within limits
        applyNewFor();
        runBg(() -> { // when the stations were last updated, for Refresh's note, before they are loaded
            radio.readUpdatedAt();
            postUi(this::showRefreshNote);
        });
        applyRefreshInterval();
        channelGroups = new ChannelGroups(prefs, I18n.t("Favorites"));
        Map<String, String> choices = streamChoices();
        channelGroups.setStreams(key -> choices.getOrDefault(key, ""));
        recents = new Recents(prefs);
        customs = new Customs(stores.custom);
        stats = new Stats(stores.stats);
        applySkipFailed();
        syncHiddenStreams();
        backupRestore = new BackupRestore(stores, stats);
        Diagnostics.onCount(logsCounted);
        prefsWatch.changed = this::prefChanged;
        prefs.registerOnSharedPreferenceChangeListener(prefsWatch);
        stores.custom.registerOnSharedPreferenceChangeListener(prefsWatch); // the website lists the own channels
        statePrefs.registerOnSharedPreferenceChangeListener(prefsWatch);
        images = new ImageLoader(new File(getCacheDir(), "logos"));
        images.onShown = (iv, tile) -> {
            shadeLogoTile(iv, tile);
            if (iv == radioStageLogo) fitStageArt();
        };
        File guideDir = new File(getFilesDir(), "guide");
        //noinspection ResultOfMethodCallIgnored
        guideDir.mkdirs();
        guide = new Guide(guideDir);
        applyGuideAhead();
        // Downloads that a closed WorldTV left half-written would otherwise stay in storage for good.
        File filesDir = getFilesDir();
        File cacheDir = getCacheDir();
        bg.execute(() -> tidyAtStart(filesDir, guideDir, cacheDir, System.currentTimeMillis()));
        buildUi();
        setContentView(root);
        // The root paints every pixel (pageBackground), so the window's own background would only be drawn over.
        getWindow().setBackgroundDrawable(null);
        Object before = getLastNonConfigurationInstance();
        rebuilt = before != null;
        if (rebuilt && lastSaid != null && SystemClock.uptimeMillis() < lastSaidUntil) toast(lastSaid); // a backup restored, a setup taken over
        pausedBefore = PAUSED.equals(before);
        leftOff = takeLeftOff();
        radioMode = comesBack() ? prefs.getBoolean("radioMode", false) : setting("startMode", "left").startsWith("radio");
        panes[0].status(notPlaying()); // a channel or a station
        if (prefs.getBoolean("reopenSettings", false)) {
            settingsFrom = prefs.getInt("reopenSettingsFrom", -1);
            prefs.edit().remove("reopenSettings").remove("reopenSettingsFrom").apply();
            reopeningSettings = true;
            if (settingsFrom == Group.GLOBE) whenGlobeLoaded(globeHasTimes(), GLOBE_PRELOAD); // for BACK, which goes to it
        }
        showMode();
        drawOnceListed();
        ui.postDelayed(settingsAhead, settingsAheadMs);
        registerInstallReceiver();
        if (state != null) {
            long savedSleep = state.getLong("sleepEndAt", 0);
            if (savedSleep > SystemClock.elapsedRealtime()) {
                sleepEndAt = savedSleep;
                sleepWarned = state.getBoolean("sleepWarned", false);
                ui.postDelayed(sleepTick, 15_000);
            }
        }
        if (reopeningSettings) showSettings();
        else looksForUpdates = true; // once it is on screen: onStart
    }

    /** A check for updates is to be made once WorldTV is on screen: not right after Settings opened again (a change of language). */
    private boolean looksForUpdates;
    private final Runnable updateCheckAtStart = this::checkForUpdateAtStart;

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (sleepEndAt > SystemClock.elapsedRealtime()) {
            outState.putLong("sleepEndAt", sleepEndAt);
            outState.putBoolean("sleepWarned", sleepWarned);
        }
    }

    /** The update's download is kept here until it is installed. */
    static final String UPDATE_APK = "update.apk";

    /**
     * At start: deletes what a closed WorldTV left half-written (lists, guide files, an update), and an update that
     * was downloaded but never handed over for installing. They would otherwise stay in storage for good.
     */
    static void tidyAtStart(File filesDir, File guideDir, File cacheDir, long now) {
        Util.deleteUnfinished(filesDir, now);
        Util.deleteUnfinished(guideDir, now);
        Util.deleteUnfinished(cacheDir, now);
        //noinspection ResultOfMethodCallIgnored
        new File(cacheDir, UPDATE_APK).delete();
    }

    @Override
    protected void onStart() {
        super.onStart();
        Diagnostics.onScreen();
        boolean back = stopped;
        stopped = false; // first: a pane loads nothing while WorldTV is off screen (Pane.load)
        // A pause nobody asked for ends with the time away: a TV switched off takes what the sound went to with it
        // just before the box sleeps, and WorldTV plays when it wakes, as it always did.
        if (back && pausedByPlayer) playOn();
        // Coming back is a start too, on a TV that keeps WorldTV in memory: the preview says what it says at one
        // (owner, 2026-12-29), and OK or Play carries on.
        if (back && !paused && !fullscreen && current() != null && !on("startPreview", true)) {
            pause(notPlaying());
            updateHints(getCurrentFocus()); // ▶ has nowhere to go
        }
        if (back && !paused) {
            for (Pane p : panes) p.resume();
        }
        lookForNetwork(); // a pane that gave up without one: it may be back
        resumeSleepTimer();
        tellClock();
        updateRadioStageClock(); // a paused station gets no player-ready callback
        startBackupServer();
        syncReadings();
        followPrimeTime();
        primeTimeMoved();
        markNewIfDue(); // after days away
        addedDayMoved();
        // A new version, each time WorldTV comes to the screen: a TV keeps it in memory for days, so it is seldom
        // started anew.
        ui.removeCallbacks(updateCheckAtStart);
        if (looksForUpdates) ui.postDelayed(updateCheckAtStart, 4000);
        looksForUpdates = true;
        tellGlobeTimes(); // the clock may be another one (tellClock)
        ui.removeCallbacks(statsTick);
        ui.postDelayed(statsTick, 30_000);
        if (guideShowing()) {
            fillGuide(); // resume background checks; programs have moved on while WorldTV was away
            scheduleGuideTick();
        }
        showPreviewProgram(); // under the preview too: its own timer stopped with the screen (found 2026-12-26)
    }

    @Override
    protected void onStop() {
        super.onStop();
        endMove(false); // a row left in mid-move goes back where it was
        endDetailMove(false);
        Diagnostics.offScreen();
        saveLeftOff();
        stopped = true;
        ui.removeCallbacks(previewProgramBoundary); // looked at again on the way back (onStart)
        stopRadioStageTick();
        ui.removeCallbacks(hideInfo);
        setInfoVisible(false);
        ui.removeCallbacks(hideSplitBar);
        splitOutline.clear();
        hideSplitHud();
        syncReadings();
        saveStatsNow();
        for (Pane p : panes) p.halt(null);
        for (Pane p : panes) p.playTime.stop(); // nothing to count until it plays again
        ui.removeCallbacks(statsTick);
        ui.removeCallbacks(updateCheckAtStart);
        ui.removeCallbacks(guideTick);
        ui.removeCallbacks(primeTick);
        ui.removeCallbacks(networkWatch);
        ui.removeCallbacks(sleepTick); // nothing plays while WorldTV is off screen: see resumeSleepTimer
        keepScreenOn(false);
        if (backupShowing()) hideBackup();
        hideSyncQuestion(null);
        if (syncCall != null) {
            cancelSyncCall();
            hideListPicker(); // "Waiting for…"
        }
        if (backupServer != null) backupServer.stop();
    }

    /** Network bytes streamed since the last stats drain: [0] TV, [1] Radio. */
    private final java.util.concurrent.atomic.AtomicLong[] pendingBytes = {
            new java.util.concurrent.atomic.AtomicLong(), new java.util.concurrent.atomic.AtomicLong()
    };
    private final TransferListener tvBytes = byteCounter(0), radioBytes = byteCounter(1);

    private TransferListener byteCounter(int idx) {
        return new TransferListener() {
            @Override public void onTransferInitializing(DataSource source, DataSpec dataSpec, boolean isNetwork) { }
            @Override public void onTransferStart(DataSource source, DataSpec dataSpec, boolean isNetwork) { }
            @Override public void onBytesTransferred(DataSource source, DataSpec dataSpec, boolean isNetwork, int bytesTransferred) {
                if (isNetwork && bytesTransferred > 0) pendingBytes[idx].addAndGet(bytesTransferred);
            }
            @Override public void onTransferEnd(DataSource source, DataSpec dataSpec, boolean isNetwork) { }
        };
    }

    private void drainPendingBytes() {
        long tvB = pendingBytes[0].getAndSet(0);
        if (tvB > 0) stats.addBytes(false, tvB);
        long radioB = pendingBytes[1].getAndSet(0);
        if (radioB > 0) stats.addBytes(true, radioB);
    }

    /** Saves stats with what plays up to now: for leaving WorldTV, and before a backup or a sync reads what is stored. */
    private void saveStatsNow() {
        recordPlayTime();
        stats.save();
    }

    /**
     * Adds the time since the last call to whatever was playing, in every pane, then starts counting again what
     * still plays. The time tuned in counts once, from the pane heard.
     */
    private void recordPlayTime() {
        long now = SystemClock.elapsedRealtime();
        boolean[] playing = new boolean[panes.length];
        for (int i = 0; i < panes.length; i++) {
            Pane p = panes[i];
            playing[i] = p.channel != null && p.player != null && p.player.isPlaying();
        }
        int total = PlayCounter.totalFrom(playing, Arrays.asList(panes).indexOf(active()));
        for (int i = 0; i < panes.length; i++) {
            Pane p = panes[i];
            String stream = playing[i] ? p.streamUrl() : null;
            p.playTime.record(stats, now, playing[i] ? p.channel : null, stream,
                    stream != null ? p.channel.streamDescription(p.sourceIndex) : null, i == total);
        }
        drainPendingBytes();
        // Under the preview. Out of sight (full screen, a page over the browse screen, WorldTV left) it is left alone,
        // and brought up to date when the browse screen shows again (coverBrowse) or with the next half-minute note.
        // The Guide's line for the highlighted channel likewise, while the Guide is what shows.
        if (stopped || nowName == null) return;
        if (nowName.isShown()) showWatched();
        else if (guideShowing() && !fullscreen) showWatched(guideWatched, guideChannel(), View.GONE);
    }

    private void postUi(Runnable r) {
        ui.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            r.run();
        });
    }

    private void updateKeepScreenOn() {
        boolean anyPlaying = false;
        for (Pane p : panes) anyPlaying |= p.player != null && p.player.isPlaying();
        keepScreenOn(anyPlaying);
    }

    private boolean keepingScreenOn;

    /**
     * The screen stays on while something plays. Asked at every pause, rebuffer and channel change of every pane:
     * the window is only told when it changes, as each time it is told it is laid out again.
     */
    private void keepScreenOn(boolean on) {
        if (on == keepingScreenOn) return;
        keepingScreenOn = on;
        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private int statsTicks;
    private final Runnable statsTick = new Runnable() {
        @Override
        public void run() {
            recordPlayTime();
            // Leaving the screen saves too.
            if (++statsTicks % 4 == 0) stats.saveSoon();
            saveLeftOff(); // in case the power goes
            ui.postDelayed(this, 30_000);
        }
    };

    /**
     * Runs work off the UI thread. Once the screen is being torn down (for example when the menu language
     * changes and the screen is rebuilt), late callbacks from earlier work may still ask for more; that
     * request is dropped instead of crashing on the closed worker pool.
     */
    private void runBg(Runnable r) {
        if (bg.isShutdown()) return;
        try {
            bg.execute(r);
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
        }
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_LOW && images != null) images.clearCache();
        if (guide != null && dropsGuideSchedules(stopped, level, guideShowing() || guideReturn)) guide.clearSchedules();
        if (level >= TRIM_MEMORY_RUNNING_LOW && level < TRIM_MEMORY_UI_HIDDEN) {
            memoryRanLow("level " + level);
        }
    }

    /**
     * Whether the guides' programs may go while WorldTV is out of sight. Not while the Guide is open, or there to go
     * back to from full screen, unless the TV is about to run out of memory: it needs every schedule to decide which
     * channels have listings, and coming back to it would find it empty, the highlight gone from its row.
     */
    static boolean dropsGuideSchedules(boolean stopped, int level, boolean guideOpen) {
        return stopped && (level >= TRIM_MEMORY_COMPLETE || level >= TRIM_MEMORY_UI_HIDDEN && !guideOpen);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (installReceiver != null) {
            try {
                unregisterReceiver(installReceiver);
            } catch (IllegalArgumentException ignored) {
            }
            installReceiver = null;
        }
        prefs.unregisterOnSharedPreferenceChangeListener(prefsWatch);
        stores.custom.unregisterOnSharedPreferenceChangeListener(prefsWatch);
        statePrefs.unregisterOnSharedPreferenceChangeListener(prefsWatch);
        prefsWatch.changed = null;
        Diagnostics.offCount(logsCounted);
        root.getViewTreeObserver().removeOnGlobalFocusChangeListener(focusWatch);
        endStartWatch();
        ui.removeCallbacksAndMessages(null);
        bg.shutdownNow();
        guide.shutdown();
        images.shutdown();
        for (Pane p : panes) p.release();
        if (backupServer != null) backupServer.stop();
    }

    // ------------------------------------------------------------------ UI construction

    /**
     * Follows the highlight. Taken off in onDestroy: recreate() (another menu language, a backup restored, a sync)
     * keeps the window, and with it whatever listens there. Each time, the whole screen before stayed in memory and
     * went on following every key press (found 2026-12-28).
     */
    private ViewTreeObserver.OnGlobalFocusChangeListener focusWatch;

    /** The open menu's width for these names in dp, each the entry's text as it is drawn. */
    static int leftOpenDp(float longestName) {
        return Math.max(LEFT_OPEN_MIN_DP, Math.min(LEFT_OPEN_MAX_DP, (int) Math.ceil(longestName) + 2 * (MENU_SIDE + LIST_SIDE + MENU_ROW_SIDE) + 4));
    }

    /** The longest name in the menu, for TV and Radio alike, and in Settings' section list, in dp. */
    private float longestMenuName() {
        TextView t = menuText();
        List<String> names = new ArrayList<>();
        for (boolean radio : new boolean[]{false, true}) for (Group g : Group.menu(radio)) names.add(g.label);
        for (String[] section : SETTINGS_ICONS) names.add(iconLabel(section[1], section[0]));
        float longest = 0;
        for (String name : names) {
            t.setText(name);
            longest = Math.max(longest, wide(t));
        }
        return longest / getResources().getDisplayMetrics().density;
    }

    /** How wide a text is on one line, its icons too. */
    private static float wide(TextView t) {
        return android.text.Layout.getDesiredWidth(t.getText(), t.getPaint());
    }

    private void buildUi() {
        leftOpenDp = leftOpenDp(longestMenuName());
        root = new FrameLayout(this);
        rootBackground = new SidePanel(BG, 0, 0, dp(RAIL_DP), dp(SHADE_DP)); // beside the folded menu
        root.setBackground(rootBackground);

        // The list and the preview keep their place; the left menu lies over them, a rail of icons while folded
        // (like Rewind's), so folding and unfolding it never lays them out again and the preview keeps its size.
        browse = new FrameLayout(this);
        root.addView(browse, new FrameLayout.LayoutParams(MATCH, MATCH));
        LinearLayout columns = hbox();
        columns.setOrientation(LinearLayout.HORIZONTAL);
        columns.setPadding(dp(RAIL_DP + 22), dp(PREVIEW_TOP), dp(PREVIEW_RIGHT), dp(24));
        browse.addView(columns, new FrameLayout.LayoutParams(MATCH, MATCH));
        busy = new BusyNote(this, PILL_ON);
        FrameLayout.LayoutParams note = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        note.bottomMargin = dp(14); // clear of the key hints: placeBusyNote
        root.addView(busy, note);
        busy.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> placeBusyNote());

        // Left column: title, the TV / Radio switch, then the menu
        LinearLayout left = vbox();
        left.setBackground(new SidePanel(MENU, MENU_EDGE, dp(1), 0, 0));
        left.setElevation(dp(12)); // it starts open, over the list
        left.setPadding(dp(MENU_SIDE), dp(MENU_TOP), dp(MENU_SIDE), dp(MENU_BOTTOM));
        LinearLayout header = hbox();
        header.setGravity(Gravity.CENTER_VERTICAL);
        // The mark of the app's icon, half a globe and half a signal (owner, 2026-12-29), then the name: each in line
        // with the entries' icons and names.
        View logo = new View(this);
        logo.setBackground(new LogoDrawable());
        header.setPadding(dp(MENU_LOGO_IN), 0, 0, 0);
        header.setMinimumHeight(dp(MENU_HEAD_DP));
        header.addView(logo, new LinearLayout.LayoutParams(dp(MENU_LOGO_DP), dp(MENU_LOGO_DP)));
        menuHeader = header;
        menuTitle = text(TITLE_SP, TEXT, true);
        menuTitle.setText("WorldTV");
        menuTitle.setSingleLine(true);
        menuTitle.setPadding(dp(13), 0, 0, 0); // the logo reaches the edge of its box; 10 was too close (owner, 2026-12-29)
        header.addView(menuTitle, new LinearLayout.LayoutParams(0, WRAP, 1));
        left.addView(header);

        // TV / Radio sit on their own row, in one tray, so they read as a switch rather than more buttons.
        LinearLayout modes = modeTray = hbox();
        modes.setPadding(dp(MODE_IN_DP), dp(MODE_IN_DP), dp(MODE_IN_DP), dp(MODE_IN_DP));
        modes.setClipToPadding(false); // room for the highlighted one to lift
        modes.setBackground(modeWell = round(BG, MENU_EDGE, dp(1))); // a well in the menu's panel, as wide as its entries
        modeTv = modeButton(kindIcon(false) + " " + I18n.t("TV"));
        modeRadio = modeButton(kindIcon(true) + " " + I18n.t("Radio"));
        // Both a little smaller where a name needs more than its half: Greek's "Ραδιόφωνο" was cut off.
        float half = dp(leftOpenDp - 2 * (MENU_SIDE + LIST_SIDE + MODE_IN_DP)) / 2f - modeTv.getPaddingLeft() - modeTv.getPaddingRight() - 1;
        for (int sp = 15; sp >= 13 && Math.max(wide(modeTv), wide(modeRadio)) > half; sp--) {
            for (TextView b : new TextView[]{modeTv, modeRadio}) b.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        }
        modes.addView(modeTv, new LinearLayout.LayoutParams(0, MATCH, 1));
        modes.addView(modeRadio, new LinearLayout.LayoutParams(0, MATCH, 1));
        LinearLayout.LayoutParams mlpModes = new LinearLayout.LayoutParams(MATCH, dp(MODE_DP));
        mlpModes.setMargins(dp(LIST_SIDE), dp(15), dp(LIST_SIDE), 0); // in line with the entries' own shapes
        left.addView(modes, mlpModes);

        leftList = list();
        leftList.setDividerHeight(dp(MENU_GAP_DP));
        groupAdapter = new GroupAdapter();
        leftList.setAdapter(groupAdapter);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(MATCH, 0, 1);
        llp.topMargin = dp(MENU_GAP_DP - LIST_SIDE - 1); // the switch is as far from the first entry as the entries are apart (owner, 2026-12-29); it is 2 dp higher than they are
        left.addView(leftList, llp);
        leftList.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) v.post(this::fitMenu);
            if (t != ot) v.post(this::alignSettingsNav); // not while this pass is laying out
        });
        menuLayer = new FrameLayout(this);
        menuLayer.addView(left, new FrameLayout.LayoutParams(dp(leftOpenDp), MATCH));
        leftPane = left;

        // Middle column: channel list
        LinearLayout mid = vbox();
        mid.addView(titled(middleTitle = pageTitle(""), middleCount = countText()));
        LinearLayout browseChipsWrap = searchRow(false, SEARCH_DP);
        browseBar.setVisibility(View.GONE);
        recentSearchRow = browseChipRow(browseChipsWrap);
        browseCountryRow = browseChipRow(browseChipsWrap);
        ((ChipRow) recentSearchRow).lead = ((ChipRow) browseCountryRow).lead = browsePill.chip;
        LinearLayout.LayoutParams bblp = new LinearLayout.LayoutParams(MATCH, WRAP);
        bblp.bottomMargin = dp(6);
        mid.addView(browseBar, bblp);

        FrameLayout listFrame = new FrameLayout(this);
        channelList = list();
        fadeEdges(channelList, 40);
        channelAdapter = new ChannelAdapter(false);
        channelList.setAdapter(channelAdapter);
        channelAdapter.registerDataSetObserver(new DataSetObserver() {
            private boolean empty = true;

            @Override public void onChanged() {
                if (channelAdapter.getCount() == 0 == empty) return;
                empty = !empty;
                updateHints(getCurrentFocus()); // whether ▼ has a list to go to
            }
        });
        emptyText = text(ROW_SP, MUTED, false);
        emptyText.setGravity(Gravity.CENTER);
        emptyClearOfMenu();
        emptyText.setFocusable(true);
        if (Build.VERSION.SDK_INT >= 26) emptyText.setDefaultFocusHighlightEnabled(false);
        listFrame.addView(channelList, new FrameLayout.LayoutParams(MATCH, MATCH));
        listFrame.addView(emptyText, new FrameLayout.LayoutParams(MATCH, MATCH));
        channelList.setEmptyView(emptyText);
        mid.addView(listFrame, new LinearLayout.LayoutParams(MATCH, 0, 1));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, MATCH, 1);
        mlp.rightMargin = dp(18);
        columns.addView(mid, mlp);
        midPane = mid;

        // Right column: preview + now playing + remote hints
        LinearLayout right = vbox();
        previewSlot = new View(this);
        right.addView(previewSlot, new LinearLayout.LayoutParams(dp(PREVIEW_W), dp(PREVIEW_H)));
        buildNowPanel();
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(MATCH, WRAP);
        nlp.topMargin = dp(15); // clear of the preview's frame
        right.addView(nowPanel, nlp);
        hintsView = text(HINT_SP, MUTED, false);
        hintsView.setLineSpacing(dp(3), 1f);
        right.addView(previewRoom = new View(this), new LinearLayout.LayoutParams(MATCH, 0, 1)); // the keys stay at the bottom (owner, 2026-12-29: mock-up 2)
        right.addView(hintsView, keysBox(hintsView, 14, 0));
        // The data sources and disclaimer are on the Settings page; here they would run off the bottom.
        columns.addView(right, new LinearLayout.LayoutParams(dp(PREVIEW_W), MATCH));
        rightPane = right;
        right.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> fitPreviewProgram());
        // The menu folds to its rail of icons while browsing a list.
        focusWatch = (before, now) -> {
            // When the highlight goes from a row to the page around it (Stats, scrolled on), Android names the page as
            // the view before too; and when what had it was hidden (a page closing), it names none.
            View was = before != null && before != now ? before : lastFocus != now ? lastFocus : null;
            lastFocus = now;
            updateCountOf(was);
            updateCountOf(now);
            if ((was == leftList) != (now == leftList)) showRefreshNote(); // into or out of the menu
            coverBrowse(); // a page that just opened has taken the focus from the browse screen under it
            if (was != null && marqueeRows.containsKey(was)) was.setSelected(false);
            if (now != null && marqueeRows.containsKey(now)) now.setSelected(true);
            if (was != null && liftable.contains(was) && was.isAttachedToWindow()) lift(was, false); // not a chip just replaced
            if (now != null && liftable.contains(now)) lift(now, true);
            if (was != null && iconChips.contains(was)) showName(was, false);
            if (now != null && iconChips.contains(now)) showName(now, true);
            // Each screen's keys follow the highlight inside it, not into a pop-up over it.
            for (SearchPill pill : new SearchPill[]{pickerPill, guidePill}) {
                if (pill == null) continue; // still being built
                if (now != null && now == pill.chip) {
                    pill.focus();
                    return;
                }
                pill.foldLeft(was, now);
            }
            if (isInside(now, splitPickerOverlay)) {
                if (pickerListOld && now != splitPickerList) refreshSplitPickerList();
                showSplitPickerKeys(now);
            }
            if (globeFromStats) showExploredKeys(now);
            if (isInside(now, guidePage)) showGuideKeys(now);
            if (isInside(now, settingsOverlay)) {
                boolean inSection = now.getParent() != settingsNav;
                foldSettingsSide(inSection); // a rail of icons beside a section's settings
                showSettingsKeys(now);
            }
            if (fullscreen) return;
            if (now == searchChip) {
                browsePill.focus();
                return;
            }
            browsePill.foldLeft(was, now);
            if (isInside(now, midPane)) {
                if (now != channelList) refreshClockLists();
                setLeftCollapsed(true);
            } else if (isInside(now, leftPane)) {
                refreshPlayedOrder();
                refreshClockLists();
                setLeftCollapsed(false);
            } else if (isInside(now, statsOverlay)) {
                setLeftCollapsed(true);
                showStatsKeys(now); // OK only on what opens; as Android names it: none when one was hidden
                return;
            } else if (isInside(now, settingsOverlay) || isInside(now, guidePage)) {
                if (isInside(now, guidePill.row)) refreshClockLists();
                setLeftCollapsed(true); // its keys are shown above
                return;
            } else if (isInside(now, globeOverlay)) {
                setLeftCollapsed(true);
                // The filters' keys whichever way a chip gets the highlight (Hold ▲, back from a drop-down, ◀ ▶).
                if (isInside(now, globeFilterRow)) {
                    refreshClockLists();
                    showGlobeKeys(true);
                }
                else if (now == globe && !globeFromStats) showGlobeKeys(false); // BACK goes to the menu, or leaves
                return;
            } else {
                return;
            }
            showMenuKeys(now);
        };
        root.getViewTreeObserver().addOnGlobalFocusChangeListener(focusWatch);

        for (int i = 0; i < panes.length; i++) panes[i] = new Pane();
        previewFrame = new View(this);
        previewFrame.setBackground(new PreviewFrame(getResources().getDisplayMetrics().density));
        // The preview is in the same place in the lists and in the Guide: so is its frame, over the picture.
        FrameLayout.LayoutParams around = new FrameLayout.LayoutParams(dp(PREVIEW_W + 2 * PreviewFrame.WIDE), dp(PREVIEW_H + 2 * PreviewFrame.WIDE),
                Gravity.TOP | Gravity.RIGHT);
        around.setMargins(0, dp(PREVIEW_TOP - PreviewFrame.WIDE), dp(PREVIEW_RIGHT - PreviewFrame.WIDE), 0);
        root.addView(previewFrame, around);
        buildStats();
        root.addView(menuLayer, new FrameLayout.LayoutParams(MATCH, MATCH)); // over the lists and over Stats
        buildHealthTile();
        playerFocus = new View(this);
        playerFocus.setVisibility(View.GONE);
        playerFocus.setFocusable(true);
        if (Build.VERSION.SDK_INT >= 26) playerFocus.setDefaultFocusHighlightEnabled(false);
        root.addView(playerFocus, new FrameLayout.LayoutParams(MATCH, MATCH));
        buildRadioStage();
        buildSplitScreen();

        buildInfoBar();
        buildQuickMenu();

        // Behaviour
        modeTv.setOnClickListener(v -> switchMode(false));
        modeRadio.setOnClickListener(v -> switchMode(true));

        // Moving through the menu only highlights entries; OK opens one.
        leftList.setOnItemClickListener((parent, view, position, id) -> chooseMenuEntry(position));

        channelList.setOnItemClickListener((parent, view, position, id) -> {
            int nc = shownCountries.size();
            if (position < nc) {
                Group g = shownCountries.get(position);
                // A country or category found by searching is a search too: keep its name in Recent searches.
                if (g.type != Group.ADD_CUSTOM && onSearchPage()
                        && !searchBox.getText().toString().trim().isEmpty()) {
                    rememberSearch(g.type == Group.CATEGORY ? categoryLabel(g.id) : g.name(), false);
                }
                if (g.type == Group.ADD_CUSTOM) showAddCustom();
                else if (g.type == Group.CATEGORY) chooseBrowseCategory(g.id, true);
                else openCountry(g);
            } else {
                onChannelClicked(position - nc);
            }
        });
        leftList.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                showRefreshNote(); // under Refresh while it has the highlight
                leftList.removeCallbacks(preloadGlobeSoon);
                if (!globe.isLoaded(globeHasTimes()) && position < groups.size() && groups.get(position).type == Group.GLOBE) {
                    leftList.postDelayed(preloadGlobeSoon, GLOBE_PRELOAD_REST_MS);
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        channelList.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (channelList.hasFocus() && (onFolder() != hintsForFolder || onPlayingRow() != hintsForPlaying)) updateHints(channelList);
                updateCount();
                loadFurther(false, position);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        channelList.setOnItemLongClickListener((parent, view, position, id) -> {
            longPressRow(position);
            return true;
        });

        browsePill.onTyped(this::onSearchPage, () -> radioMode ? 900 : 300, () -> runSearch(searchBox.getText().toString()));
        // A search counts once you move on to its results, not only when ✓ is pressed on the keyboard.
        searchBox.setOnFocusChangeListener((v, has) -> {
            if (has || currentGroup == null || currentGroup.type != Group.SEARCH) return;
            String q = searchBox.getText().toString().trim();
            if (!shown.isEmpty()) rememberTyped(q, false);
        });

        buildGuide();
        buildGlobe();
        buildSettings();
        buildAddCustom();
        buildUpdatePopup();

        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if ((r - l != or - ol || b - t != ob - ot) && multiView()) v.post(this::layoutPlayer);
        });
        previewSlot.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (!fullscreen) v.post(this::layoutPlayer);
        });
    }

    /**
     * OK on a row of a list: pressed, the row is chosen as it is let go; held, what holding does there. Handled here rather
     * than by the list itself, which misses the hold on some remotes (seen on Fire TV) and takes the second of two quick
     * presses for one: its half second runs on from the first (a switch picked up to be moved, found 2026-12-30).
     */
    private void okOnRow(KeyEvent e, ListView list, PressOrHold ok, java.util.function.IntConsumer held) {
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (!down && e.getAction() != KeyEvent.ACTION_UP) return;
        int pos = list.getSelectedItemPosition(), act = ok.key(down, e.getRepeatCount(), e.isLongPress());
        if (act == PressOrHold.HOLD) held.accept(pos);
        else if (act == PressOrHold.PRESS && pos != AdapterView.INVALID_POSITION) list.performItemClick(list.getSelectedView(), pos, list.getItemIdAtPosition(pos));
    }

    private final PressOrHold listOk = new PressOrHold(), choiceOk = new PressOrHold(); // of the lists of choices
    private final PressOrHold listSides = new PressOrHold(); // ◀ ▶ in a list or the Guide: the menu, a tab or a program, ◀ held to the filters
    /** The key whose hold went from a list to its filters, until it is let go: the rest of it would run on along them. */
    private int heldAway = -1;

    /** Hold OK, Menu or Bookmark on a row of the list: the channel's groups (owner, 2026-12-29). */
    private void longPressRow(int position) {
        int i = position - shownCountries.size();
        if (i < 0 || i >= shown.size()) return;
        Channel c = shown.get(i);
        showGroupsOf(c, c.groupStream(), channelList, null);
    }

    private static boolean isArrow(int k) {
        return k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN
                || k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT;
    }

    private TextView hintsView;

    /** The remote keys under the preview, for wherever focus is right now. */
    private void updateHints(View f) {
        if (hintsView == null) return;
        List<String> h = new ArrayList<>();
        if (movingRow >= 0 && f == channelList) {
            Collections.addAll(h, moveHints(I18n.t(radioMode ? "▲ ▼  ·  move station" : "▲ ▼  ·  move channel")));
        } else if (menuKeys(f, h)) {
            // all there is to say
        } else if (f == emptyText || f == searchBox || f == searchChip || f != null && (f.getParent() == recentSearchRow || f.getParent() == browseCountryRow)) {
            // Nothing there that one wouldn't guess; ▼ to the list was told of for a day (owner, 2026-12-30: "it's obvious").
        } else if (hintsForFolder = f == channelList && onFolder()) {
            // A country or category found by searching, or My channels' "Add a channel": nothing to play or to hold.
            listHints(h);
        } else {
            // The channel / station list (also the default before anything has focus).
            // Only what one wouldn't guess (owner, 2026-12-30, mock-up B of the quieter hints): not OK, BACK or the letters.
            h.add(I18n.t("Hold OK  ·  add or remove from group"));
            listHints(h);
            // ↑ ↓ to change channel is shown on the full-screen info bar itself.
        }
        String[] keys = h.toArray(new String[0]);
        UiWrites.setIfChanged(hintsView, movingRow >= 0 && f == channelList ? KeyHints.needed(keys) : KeyHints.row(keys)); // beside each other, to leave the panel over them its room (mock-up 6); the same words aren't drawn anew
        showKeysBox(hintsView);
    }

    /** The open menu's keys, or those of the TV / Radio switch over it; false where the highlight is in neither. */
    private boolean menuKeys(View f, List<String> h) {
        if (f == leftList) {
            h.add(I18n.t("▲ at the top  ·  go to TV/Radio switch"));
        } else if (f != modeTv && f != modeRadio) {
            return false;
        }
        h.add(I18n.t("BACK  ·  close menu"));
        return true;
    }

    /** The menu's keys, open over whatever page shows (menuKeys). */
    private void showMenuKeys(View f) {
        if (statsShowing()) showStatsKeys(f);
        else if (guideShowing()) showGuideKeys(f);
        else if (globeShowing()) showGlobeMenuKeys(f);
        else updateHints(f);
    }


    /**
     * When the TV's or the radio's list was last updated, for the menu's Refresh (owner,
     * 2026-12-20); null when it never was.
     * @param apart its date and time on a line of their own, under the words
     */
    private String updatedLine(boolean radioList, boolean apart) {
        long at = updatedAt(radioList);
        return at > 0 ? I18n.f("Last updated: %s", (apart ? "\n" : "") + when(at)).replace(" \n", "\n") : null;
    }

    /** When the TV's or the radio's list was last updated; 0 when it never was. */
    private long updatedAt(boolean radioList) {
        return radioList ? radio.updatedAt() : TvRepository.updatedAt(getFilesDir());
    }

    /** A time today; before that its day too; and after most of a year, when a day alone could be either year's, the day with its year and no time. */
    private String when(long at) {
        java.util.Date then = new java.util.Date(at);
        if (System.currentTimeMillis() - at > 300 * android.text.format.DateUtils.DAY_IN_MILLIS) return menuFormat("yMMMd").format(then);
        return clockFormat(android.text.format.DateUtils.isToday(at) ? "" : "MMMd").format(then);
    }

    /** The keys of every row in the list. */
    private void listHints(List<String> h) {
        // With one entry there is nothing to sort: the group's row has no Sort.
        if (onSearchPage() || onGroupPage()) h.add(toFilters(onSearchPage()));
        // Owner, 2026-12-30: "some hints about how to enter full screen", then "the ok button would also": it does on the row that plays.
        hintsForPlaying = onPlayingRow();
        if (previewPlays()) h.add(I18n.t(hintsForPlaying ? "OK or ▶  ·  open full screen" : "▶  ·  open full screen"));
    }

    /** Whether the hints are those of a row that opens something, so that they change only between such rows and channels. */
    private boolean hintsForFolder;

    /** Whether the hints are those of the row that plays, where OK opens full screen: they change only between it and the others. */
    private boolean hintsForPlaying;

    /** Whether the highlighted row of the list plays in the preview, so that OK opens full screen. */
    private boolean onPlayingRow() {
        Channel c = selectedChannel();
        return c != null && okOpensFull(c);
    }

    /**
     * Whether OK on this channel's row opens full screen, as {@link #resumePreview} decides: paused, it plays on; failed, it is
     * tried again; and a group's row of another of its streams plays that one (found by the review of 2026-12-30).
     */
    private boolean okOpensFull(Channel c) {
        return !paused && paneWith(c) >= 0;
    }

    /** What plays has paused, failed or gone on: whether OK opens full screen, which the keys of the lists and the Guide tell. */
    private void playingChanged() {
        if (fullscreen || hintsView == null) return; // leaving it brings them up to date; or there is no screen yet
        updateHints(getCurrentFocus());
        checkGuideKeys();
    }

    /** Whether the highlighted row of the list opens something, rather than being a channel. */
    private boolean onFolder() {
        int at = channelList.getSelectedItemPosition();
        return at >= 0 && at < shownCountries.size();
    }

    private boolean onGroupPage() {
        return currentGroup != null && currentGroup.type == Group.GROUPS;
    }

    /** Whether a group is what is listed: on the Groups page, or on the pop-up's Groups tab. */
    private boolean groupListed(boolean pop) {
        return pop ? splitPickerTab == TAB_GROUPS : onGroupPage();
    }

    /**
     * What a row tells besides its name (Channel.Row): under it, and in the badge at the end of its line, whose room
     * the name leaves. Without the country there (Settings), a row with nothing to say under its name is a line lower.
     * In a group with several streams of one channel those rows always say which stream they are, or they would look
     * the same (owner, 2026-12-30: "show the stream number on just those rows").
     */
    private void showRowDetails(ChannelHolder h, Channel c, boolean pop) {
        java.util.Set<String> streams = groupListed(pop) ? rowsOf(pop).severalStreams().get(c.key()) : null;
        Channel.Row row = streams == null ? c.row() : c.rowBeside(streams);
        Details under = c.radio ? stationDetails : rowDetails, inBadge = c.radio ? stationBadge : badgeDetails;
        int[] tells = under.tells;
        if (streams != null && !under.tell(Channel.Row.STREAMS) && !inBadge.tell(Channel.Row.STREAMS)) {
            tells = Channel.Row.with(tells, Channel.Row.STREAMS);
        }
        String line = row.line(trueOf(c, tells, groupListed(pop)));
        UiWrites.setIfChanged(h.meta, line);
        show(h.meta, under.tell(Channel.Row.FLAG | Channel.Row.PLACE) || !line.isEmpty());
        String told = fitBadge(h, row, trueOf(c, inBadge.tells, groupListed(pop)), pop ? splitPickerList : channelList);
        UiWrites.setIfChanged(h.badge, told);
        h.badge.setVisibility(told.isEmpty() ? View.GONE : View.VISIBLE);
        String added = addedText(c, pop);
        UiWrites.setIfChanged(h.added, added);
        show(h.added, !added.isEmpty());
    }

    /** Of what is chosen, what is true of this one: 📁 not where a group is listed, as every row there is in one (owner, 2026-12-29). */
    private int[] trueOf(Channel c, int[] tells, boolean groupListed) {
        int all = Channel.Row.all(tells), not = 0;
        if ((all & Channel.Row.GROUP) != 0 && (groupListed || !channelGroups.contains(c.key()))) not |= Channel.Row.GROUP;
        if ((all & Channel.Row.ADDED) != 0 && !isNewInLists(c)) not |= Channel.Row.ADDED;
        return Channel.Row.without(tells, not);
    }

    /**
     * What is told in one place: under a row's name in the lists, in its badge, or in the Guide (owner, 2026-12-30: "customize
     * what appears in those badges", "add settings to change what appears in the guide rows too"). Each place has a setting of
     * its own, all three alike, so a detail can be in several ("don't limit it"), and an order of its own ("allow you to change
     * their order"). It is saved as one text: the details in their order, "-" before those that are off.
     */
    static final class Details {
        /** Each: its name in what is saved, what it is of (Channel.Row), its icon, its name; in the usual order. */
        private static final Object[][] ALL = {
                {"flag", Channel.Row.FLAG, "🚩", "Flag"}, {"country", Channel.Row.PLACE, "🌍", "Country"}, {"language", Channel.Row.LANGUAGE, "🗣", "Language"},
                {"category", Channel.Row.KIND, "🏷", "Category"}, {"streams", Channel.Row.STREAMS, "📡", "Number of streams"},
                {"quality", Channel.Row.QUALITY, "📶", "Quality"}, {"group", Channel.Row.GROUP, "📁", "In a group"},
                {"new", Channel.Row.ADDED, "🆕", "Recently added"}, {"lock", Channel.Row.LOCK, "🔒", "Region lock"}}; // at the end (owner, 2026-12-30)
        final String id, title, about;
        /** Of the stations, which have no region lock: the radio directory tells of none. */
        final boolean radio;
        private final int usual;
        /** All of them, on or off, in the order chosen; and which are on. */
        final List<Object[]> each = new ArrayList<>();
        private int on;
        /** What is told of, in that order. */
        int[] tells;

        private Details(boolean radio, String id, String title, String about, int usual) {
            this.radio = radio;
            this.id = id;
            this.title = title;
            this.about = about;
            this.usual = usual;
            read("");
        }

        /** What isn't in it, as in one of an older or newer WorldTV, comes last, as it usually is. */
        void read(String saved) {
            List<Object[]> left = new ArrayList<>(Arrays.asList(ALL));
            if (radio) left.remove(find(left, "lock"));
            each.clear();
            on = usual;
            for (String key : saved.split(",")) {
                boolean off = key.startsWith("-");
                Object[] e = find(left, off ? key.substring(1) : key);
                if (e == null) continue;
                left.remove(e);
                each.add(e);
                on = off ? on & ~(int) e[1] : on | (int) e[1];
            }
            each.addAll(left);
            tells = of(each);
        }

        String saved() {
            StringBuilder out = new StringBuilder();
            for (Object[] e : each) out.append(out.length() > 0 ? "," : "").append(on((String) e[0]) ? "" : "-").append(e[0]);
            return out.toString();
        }

        private static Object[] find(List<Object[]> in, String key) {
            for (Object[] e : in) if (e[0].equals(key)) return e;
            return null;
        }

        /** Of these, what is told, in their order. */
        private int[] of(List<Object[]> order) {
            int[] all = new int[order.size()];
            for (int i = 0; i < all.length; i++) all[i] = (int) order.get(i)[1];
            return Channel.Row.without(all, ~on);
        }

        /** The same with the details in this order, which one moving through them isn't kept in yet. */
        int[] inOrder(List<String> keys) {
            return of(sorted(keys));
        }

        private List<Object[]> sorted(List<String> keys) {
            List<Object[]> order = new ArrayList<>();
            for (String key : keys) order.add(find(each, key));
            return order;
        }

        void reorder(List<String> keys) {
            List<Object[]> order = sorted(keys);
            each.clear();
            each.addAll(order);
            tells = of(each);
        }

        /** Where a row can be of one of its channel's streams, as most of the Guide's are, it says which one. */
        String name(Object[] e) {
            return id.equals("guideDetails") && (int) e[1] == Channel.Row.STREAMS ? "Stream" : (String) e[3];
        }

        /** Whether it is of the badges, rather than of a line under the names. */
        boolean badge() {
            return id.endsWith("Badge");
        }

        /** Whether it tells of any of these. */
        boolean tell(int of) {
            return (on & of) != 0;
        }

        boolean on(String key) {
            return tell((int) find(each, key)[1]);
        }

        /** @param to on or off, or up or down for its place. @return whether that changed anything */
        boolean set(String key, String to) {
            Object[] e = find(each, key);
            int at = each.indexOf(e), next = to.equals("up") ? at - 1 : to.equals("down") ? at + 1 : at;
            if (next != at) {
                if (next < 0 || next >= each.size()) return false;
                Collections.swap(each, at, next);
            } else {
                if (to.equals("on") == on(key)) return false;
                on ^= (int) e[1];
            }
            tells = of(each);
            return true;
        }
    }

    static Details channelDetails() {
        return new Details(false, "rowDetails", "Channel details", "Which details to show under the name of each TV channel in the lists", Channel.Row.USUAL);
    }

    /** The category, and the lock of a channel that may not play here (owner, 2026-12-30: "add region lock as a default"). */
    static Details badgeDetails() {
        return new Details(false, "rowBadge", "Channel badge", "Which details to show in the badge of each TV channel in the lists", Channel.Row.KIND | Channel.Row.LOCK);
    }

    /** The stations' own two (owner, 2026-12-30: "can it be separated"). */
    static Details stationDetails() {
        return new Details(true, "stationDetails", "Station details", "Which details to show under the name of each radio station in the lists", Channel.Row.USUAL);
    }

    /** The category alone (owner, the same day: "set the default for channel and station badges to just be category/genre"). */
    static Details stationBadge() {
        return new Details(true, "stationBadge", "Station badge", "Which details to show in the badge of each radio station in the lists", Channel.Row.KIND);
    }

    static Details guideDetails() {
        return new Details(false, "guideDetails", "Guide details", "Which details to show under the name of each TV channel in the Guide", Channel.Row.USUAL_IN_GUIDE);
    }

    private final Details rowDetails = channelDetails(), badgeDetails = badgeDetails(), stationDetails = stationDetails(), stationBadge = stationBadge(),
            guideRowDetails = guideDetails();
    /** As Settings lists them: the channels', the Guide's too, then the stations' (owner, 2026-12-30). */
    private final Details[] allDetails = {rowDetails, badgeDetails, guideRowDetails, stationDetails, stationBadge};
    /** Those whose list is open, or null. */
    private Details detailsOpen;

    /** Whether the rows of TV's lists or Radio's tell of this, in either place. */
    private boolean rowsTell(boolean stations, int of) {
        return stations ? stationDetails.tell(of) || stationBadge.tell(of) : rowDetails.tell(of) || badgeDetails.tell(of);
    }

    /** One of them turned or moved, on the TV or the website. */
    private void setDetail(Details d, String key, String to) {
        if (movingDetail >= 0) endDetailMove(false);
        if (d.set(key, to)) keepDetails(d);
    }

    /** The rows on screen follow; the others are written as they come. */
    private void keepDetails(Details d) {
        prefs.edit().putString("set_" + d.id, d.saved()).apply();
        if (d == guideRowDetails) guideAdapter.notifyDataSetChanged();
        else refreshRowBadges();
        if (settingsShowing()) showSettingsAsTheyAre(); // how many are shown
        if (switchesShowing() && detailsOpen == d) listDetails();
    }

    /** Whether a list of switches is open. */
    private boolean switchesShowing() {
        return listPickerSwitch != null && listPickerShowing();
    }

    /** Over the details' switches, what they make of a row that has everything to tell: "Example", a thin line, and its line or its badge. */
    private LinearLayout sample;
    private TextView sampleLine, sampleBadge;
    private Drawable sampleEdge;

    /** Made as the rows' own are, so it looks as they do (owner, 2026-12-30: "render what the badge would actually look like"). */
    private void buildSample(LinearLayout col) {
        sample = new LinearLayout(this);
        sample.setGravity(Gravity.CENTER_VERTICAL);
        TextView says = text(SUB_SP, MUTED, false); // owner, the same day: "prefix the examples … to indicate they're examples"
        says.setText(I18n.t("Example"));
        sample.addView(says);
        View line = new View(this); // "have some sort of separation" (owner)
        line.setBackgroundColor(PANEL_EDGE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(1), dp(14));
        lp.setMargins(dp(12), 0, dp(12), 0);
        sample.addView(line, lp);
        sampleLine = marquee(text(SUB_SP, TEXT, false), true);
        sample.addView(sampleLine, new LinearLayout.LayoutParams(0, WRAP, 1));
        sampleBadge = rowBadge();
        sampleEdge = sampleBadge.getBackground();
        sample.addView(sampleBadge);
        sample.setMinimumHeight(dp(26)); // a badge's, so that the list under it never moves
        sample.setPadding(0, 0, 0, dp(6));
        sample.setVisibility(View.GONE);
        col.addView(sample);
    }

    /** With nothing chosen a line stands for it, and a badge has no outline. */
    private void fillSample(int[] tells) {
        boolean radio = detailsOpen.radio;
        Channel c = new Channel(radio, "", "");
        c.country = "US";
        c.countryName = "United States";
        c.languages = new String[]{"en", "es"};
        c.tags = radio ? "jazz" : I18n.t("News"); // a genre as the directory has it, which isn't translated
        for (String quality : radio ? new String[]{"AAC 128 kbps", "MP3 64 kbps"} : new String[]{"1080p", "720p"}) c.sources.add(new Channel.Source(quality, null, null, quality, null, true));
        boolean badge = detailsOpen.badge();
        TextView at = badge ? sampleBadge : sampleLine;
        Channel.Row row = c.row();
        String says = !badge ? c.guideLine(tells) : row.badge(row.country(), row.language(true), row.kind, row.quality(true), tells);
        UiWrites.setIfChanged(at, says.isEmpty() ? "–" : says);
        Drawable edge = says.isEmpty() ? null : sampleEdge;
        if (badge && sampleBadge.getBackground() != edge) sampleBadge.setBackground(edge);
        show(sampleBadge, badge);
        show(sampleLine, !badge);
    }

    /** All of them in one pop-up in their order, each turned with OK and moved with Hold OK, under a row's own line or badge that shows what they do. */
    private void showDetails(Details d, View returnTo) {
        detailsOpen = d;
        listPickerSwitch = key -> onOff(d.on(key));
        showListPicker(popupTitle(d.title, icon(SETTINGS_ICONS, "Browsing")), detailItems(d), 0, null, key -> setDetail(d, key, d.on(key) ? "off" : "on"), returnTo);
        fillSample(d.tells);
        show(sample, true);
        listPickerOnHide = () -> {
            movingDetail = -1; // one on its way stays where it was
            detailsOpen = null;
            show(sample, false);
        };
    }

    private List<String[]> detailItems(Details d) {
        List<String[]> items = new ArrayList<>();
        for (Object[] e : d.each) items.add(new String[]{(String) e[0], iconLabel((String) e[2], d.name(e)), ""});
        return items;
    }

    /** The open pop-up's rows and what is over them, as they are kept. */
    private void listDetails() {
        listPickerItems.clear();
        listPickerItems.addAll(detailItems(detailsOpen));
        fillSample(detailsOpen.tells);
        for (int i = 0; i < listPickerItems.size(); i++) rebind(listPickerList, i); // as many as before: only what changed is written
    }

    /** The row of the open details being moved, or -1. */
    private int movingDetail = -1;

    private void startDetailMove(int row) {
        movingDetail = row;
        moveEndKey = 0;
        Object[] e = detailsOpen.each.get(row);
        listPickerItems.set(row, new String[]{(String) e[0], iconLabel(MOVE_ICON, detailsOpen.name(e)), ""});
        rebind(listPickerList, row);
        UiWrites.setIfChanged(listPickerHint, KeyHints.needed(moveHints(I18n.t("▲ ▼  ·  move detail"))));
        show(listPickerHint, true);
    }

    /** What is over the list follows on the way; the rows of the lists once it has its place. */
    private boolean moveDetailTo(int row) {
        if (row < 0 || row >= listPickerItems.size()) return false;
        int from = movingDetail;
        Collections.swap(listPickerItems, from, row);
        movingDetail = row;
        rebind(listPickerList, from);
        rebind(listPickerList, row);
        fillSample(detailsOpen.inOrder(detailKeys()));
        return true;
    }

    private List<String> detailKeys() {
        List<String> keys = new ArrayList<>();
        for (String[] item : listPickerItems) keys.add(item[0]);
        return keys;
    }

    /** @param keep it stays where it is now, or goes back to where it was */
    private void endDetailMove(boolean keep) {
        if (movingDetail < 0) return;
        Details d = detailsOpen;
        String moved = listPickerItems.get(movingDetail)[0];
        movingDetail = -1;
        showListPickerKeys(false, null, listPickerLow);
        String before = d.saved();
        if (keep) d.reorder(detailKeys());
        if (!d.saved().equals(before)) keepDetails(d);
        else listDetails();
        int at = detailKeys().indexOf(moved);
        if (listPickerList.getSelectedItemPosition() != at) listPickerList.setSelection(at);
    }

    private LinearLayout.LayoutParams badgePlace() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        lp.leftMargin = dp(10);
        return lp;
    }

    /** One row of Settings for each place's details, on the TV and the website alike. */
    private void detailsSetting(Details d) {
        View[] row = {null};
        action(d.title, () -> I18n.t(d.about), () -> d.tells.length + " / " + d.each.size() + "  ›", () -> showDetails(d, row[0]), () -> { }).appOnly();
        row[0] = actionRow;
        settingsModel.row(d.id, I18n.t(d.title), () -> I18n.t(d.about)).each(() -> {
            List<String[]> names = new ArrayList<>();
            for (Object[] e : d.each) names.add(new String[]{(String) e[0], I18n.t(d.name(e))});
            return names;
        }, d::on, (key, to) -> setDetail(d, key, to)).ordered();
    }

    /**
     * Whether a row's badge has 🆕. A station goes by when it was added, for only those kept as new are marked themselves;
     * they are loaded once a row asks.
     */
    private boolean isNewInLists(Channel c) {
        if (!c.radio) return isNew(c, tv.data());
        if (radio.addedDue()) loadAdded();
        return radio.isNew(c.id);
    }

    private void refreshRowBadges() {
        refreshVisibleChannelRows(channelList, shownCountries, shown, ROW_META, null);
        if (splitPickerShowing()) refreshVisibleChannelRows(splitPickerList, splitPickerCountries, splitPickerChannels, ROW_META, null);
    }

    /**
     * A row's badge, which goes before a long name (owner, 2026-12-31: "have the badges take precedence"): it is told whole, and
     * the name has the room it leaves, moving along while its row is highlighted. Only where that would be less than
     * ROW_NAME_DP (a channel in five qualities had lost its name, found 2026-12-30) is the badge shortened, its kind last.
     */
    private String fitBadge(ChannelHolder h, Channel.Row row, int[] tells, ListView list) {
        int all = Channel.Row.all(tells);
        String country = (all & Channel.Row.PLACE) == 0 ? "" : row.country(), language = (all & Channel.Row.LANGUAGE) == 0 ? "" : row.language(true);
        float wide = (all & Channel.Row.KIND) == 0 ? 0 : h.badge.getPaint().measureText(row.kind);
        String quality = (all & Channel.Row.QUALITY) == 0 ? "" : row.quality(true), best = quality.isEmpty() ? "" : row.quality(false);
        if (country.isEmpty() && language.isEmpty() && wide <= dp(ROW_KIND_DP) && best.equals(quality)) return row.badge("", "", row.kind, quality, tells);
        String cut = wide == 0 ? "" : "…"; // in the kind's place below: its own width is the kind's too
        float name = Math.min(dp(ROW_NAME_DP), android.text.Layout.getDesiredWidth(h.name.getText(), h.name.getPaint()));
        float free = list.getWidth() - list.getPaddingLeft() - list.getPaddingRight() - dp(ROW_FIXED_DP)
                - h.badge.getPaddingLeft() - h.badge.getPaddingRight() - name - PlayingMark.room(h.name) + h.badge.getPaint().measureText(cut);
        // Where even that isn't left for the name: the flag alone (or the country cut short, with no flag chosen), then
        // the first language and how many more, then the best quality and how many more.
        float room = free - badgeWidth(h.badge, row.badge(country, language, cut, quality, tells)), least = wide;
        if (!country.isEmpty() && room < least) {
            country = (all & Channel.Row.FLAG) != 0 ? "" : TextUtils.ellipsize(country, h.badge.getPaint(),
                    Math.max(h.badge.getPaint().measureText(country) + room - least, dp(ROW_KIND_DP)), TextUtils.TruncateAt.END).toString();
            room = free - badgeWidth(h.badge, row.badge(country, language, cut, quality, tells));
        }
        if (!language.isEmpty() && room < least) {
            language = row.language(false);
            room = free - badgeWidth(h.badge, row.badge(country, language, cut, quality, tells));
        }
        if (!best.equals(quality) && room < least) {
            quality = best;
            room = free - badgeWidth(h.badge, row.badge(country, language, cut, quality, tells));
        }
        return row.badge(country, language, cutKind(row.kind, h.badge, room), quality, tells);
    }

    /** As much of a kind as there is room for in a badge, ROW_KIND_DP at the least. */
    private String cutKind(String kind, TextView badge, float room) {
        float most = Math.max(room, dp(ROW_KIND_DP));
        return badge.getPaint().measureText(kind) <= most ? kind
                : Channel.neatCut(TextUtils.ellipsize(kind, badge.getPaint(), most, TextUtils.TruncateAt.END).toString());
    }

    /** With its icons. */
    private static float badgeWidth(TextView in, String badge) {
        return android.text.Layout.getDesiredWidth(ArrowText.decorate(badge), in.getPaint());
    }

    private static boolean isInside(View v, View parent) {
        for (View p = v; p != null; p = p.getParent() instanceof View ? (View) p.getParent() : null) {
            if (p == parent) return true;
        }
        return false;
    }

    /**
     * Folds the left menu to a rail of its icons, or opens it out over the list with its names. Only the menu
     * changes: the list and the preview stay where they are, at their size.
     */
    private void setLeftCollapsed(boolean collapsed) {
        if (collapsed == leftCollapsed) return;
        leftCollapsed = collapsed;
        setWidth(leftPane, dp(collapsed ? RAIL_DP : leftOpenDp));
        leftPane.setElevation(collapsed ? 0 : dp(12)); // open, it casts a shadow on the list it covers
        // The globe's card and its keys would be under the open menu: they go beside it meanwhile, and the globe stays still.
        if (globeShowing()) putGlobePanes(collapsed ? 0 : dp(leftOpenDp - RAIL_DP));
        menuTitle.setVisibility(collapsed ? View.GONE : View.VISIBLE);
        menuHeader.setGravity(collapsed ? Gravity.CENTER : Gravity.CENTER_VERTICAL); // the logo over the icons
        menuHeader.setPadding(collapsed ? 0 : dp(MENU_LOGO_IN), 0, 0, 0);
        emptyClearOfMenu();
        showModeButtons();
        groupAdapter.notifyDataSetChanged(); // the rows' names, or only their icons
    }

    /** What an empty list says is in the middle of what is seen of it: the open menu lay over its first words (2026-12-29). */
    private void emptyClearOfMenu() {
        emptyText.setPadding(dp(24) + (leftCollapsed ? 0 : dp(leftOpenDp - RAIL_DP)), dp(24), dp(24), dp(24));
    }

    /** How long the first picture waits for the saved list at most: then, and at once with none saved, the start's cover says what is awaited. */
    private static final long FIRST_LIST_MS = 3_000;

    /**
     * The first picture is the page with its list (owner, 2026-12-29: "the empty list showing for a split second isn't
     * great"): the saved lists are read in one to three seconds, and Android keeps the start picture (values/themes.xml) up
     * until something is drawn. A list that has to be downloaded, or takes longer, is waited for under a cover with that
     * same logo (owner, 2026-12-30: "a splash screen like sidestream has until the channels are downloaded"): the TV is
     * so busy with it that the page stood still again and again. The cover goes with the drawing that has the list, or
     * says why there is none, or has another page.
     */
    private void drawOnceListed() {
        endStartWatch();
        root.getViewTreeObserver().addOnPreDrawListener(startWatch = new ViewTreeObserver.OnPreDrawListener() {
            private long since; // from the first picture there could be: building the screen takes seconds on a slow TV

            @Override
            public boolean onPreDraw() {
                if (since == 0) since = SystemClock.uptimeMillis();
                boolean saved = listOnItsWay();
                if (startCover == null && saved && SystemClock.uptimeMillis() - since < FIRST_LIST_MS) return false;
                if (coversStart(saved)) {
                    if (startCover != null) return true;
                    coverStart(saved);
                    return false; // drawn with the cover, once that is laid out
                }
                endStartWatch();
                uncoverStart();
                return true;
            }
        });
    }

    /** Taken off in onDestroy too: recreate() keeps the window and what listens there ({@link #focusWatch}), and a closed screen's list never comes. */
    private ViewTreeObserver.OnPreDrawListener startWatch;

    private void endStartWatch() {
        if (startWatch != null) root.getViewTreeObserver().removeOnPreDrawListener(startWatch);
        startWatch = null;
    }

    /**
     * Whether the start's list is still awaited with nothing else to use. Not once something plays, and in Radio only
     * until its menu is there: a list of stations through rare filters can take minutes, which its page says.
     */
    private boolean coversStart(boolean saved) {
        if (current() != null) return false;
        return firstListOnItsWay() || saved && !(radioMode && says(I18n.t("Loading…")));
    }

    /** What lies over the page while the start's list is awaited, or null. */
    private View startCover;

    /** @param saved the list is only read; else it is downloaded, which it says takes longer this once (not which file: that is for the page's own list) */
    private void coverStart(boolean saved) {
        FrameLayout cover = new FrameLayout(this);
        cover.setBackgroundColor(BG);
        cover.setClickable(true); // nothing under it can be reached
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.start_logo); // where Android's start picture has it (drawable/start.xml), so nothing jumps
        cover.addView(logo, new FrameLayout.LayoutParams(dp(START_LOGO_DP), dp(START_LOGO_DP), Gravity.CENTER));
        LinearLayout under = vbox();
        under.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView name = text(TITLE_SP, TEXT, true);
        name.setText("WorldTV");
        under.addView(name, new LinearLayout.LayoutParams(WRAP, WRAP));
        LinearLayout.LayoutParams around = new LinearLayout.LayoutParams(dp(36), dp(36));
        around.topMargin = around.bottomMargin = dp(14);
        under.addView(spinner(), around);
        TextView says = text(ROW_SP, MUTED, false);
        says.setGravity(Gravity.CENTER);
        says.setText(saved ? emptyText.getText() : loadingTvText(true));
        under.addView(says, new LinearLayout.LayoutParams(WRAP, WRAP));
        FrameLayout.LayoutParams below = new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP);
        below.topMargin = root.getHeight() / 2 + dp(START_LOGO_DP / 2);
        cover.addView(under, below);
        root.addView(startCover = cover, new FrameLayout.LayoutParams(MATCH, MATCH));
    }

    /** The turning circle of what is loading, in the app's blue. */
    private ProgressBar spinner() {
        ProgressBar spinner = new ProgressBar(this);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(ACCENT));
        return spinner;
    }

    /** As high and wide as the logo in drawable/start.xml. */
    private static final int START_LOGO_DP = 96;

    /** Without fading: that would run while the list is laid out, and stutter. */
    private void uncoverStart() {
        if (startCover == null) return;
        View cover = startCover;
        startCover = null;
        stay(); // a BACK for the cover isn't one for the page
        root.post(() -> root.removeView(cover)); // not while a drawing is under way
        cover.setVisibility(View.INVISIBLE); // already gone from this one
    }

    /** Whether an empty list is all there is to see, and the first one ever is being downloaded for it. */
    private boolean firstListOnItsWay() {
        return tvLoadingShown && !radioMode && !fullscreen && !anyOverlayShowing() && channelAdapter.getCount() == 0;
    }

    /** The remote while the start's cover is there: BACK twice leaves WorldTV, as from its menu, and the volume is the TV's. */
    private boolean coveredKey(KeyEvent e) {
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN || k == KeyEvent.KEYCODE_VOLUME_MUTE) return super.dispatchKeyEvent(e);
        heldAway = e.getAction() == KeyEvent.ACTION_DOWN ? k : -1; // still held once the page is there: nothing of that press is the page's
        if (k != KeyEvent.KEYCODE_BACK || e.getAction() != KeyEvent.ACTION_UP || e.isCanceled()) return true;
        if (leaving()) onBackPressed();
        else backLeaves();
        return true;
    }

    /** Whether an empty list is all there is to see, and a saved one is being read for it. */
    private boolean listOnItsWay() {
        if (fullscreen || anyOverlayShowing() || channelAdapter.getCount() > 0) return false;
        return says(loadingTvText(false)) || says(I18n.t("Loading radio stations…")) || says(I18n.t("Loading…"));
    }

    /** Whether this is what the empty list says. */
    private boolean says(String text) {
        return text.contentEquals(emptyText.getText());
    }

    /** @param first with no list saved yet: that it takes longer this once */
    private static String loadingTvText(boolean first) {
        String text = I18n.t("Loading the channel list…\nThe first launch takes a little longer.");
        return first ? text : text.substring(0, text.indexOf('\n'));
    }

    private LinearLayout modeTray;
    /** The TV / Radio switch's height, which is an entry's on a TV's 540 dp, and the room around its two halves in the open menu. */
    private static final int MODE_DP = 40, MODE_IN_DP = 3;
    /** What its two halves lie in, in the open menu. */
    private Drawable modeWell;

    /** TV and Radio, by name; folded, only the one in use, by its icon, in a tile like the entries' (owner, 2026-12-29). */
    private void showModeButtons() {
        for (TextView b : new TextView[]{modeTv, modeRadio}) {
            b.setVisibility(!leftCollapsed || b.isSelected() ? View.VISIBLE : View.GONE);
            showName(b, !leftCollapsed);
        }
        int in = leftCollapsed ? 0 : dp(MODE_IN_DP);
        // Folded, the tile is as high as the entries, which give up some of theirs to Refresh's note (found 2026-12-30), and stays in its place.
        int less = leftCollapsed && menuRowPx > 0 ? Math.max(0, dp(MODE_DP) - menuRowPx) : 0;
        modeTray.setPadding(in, in + less / 2, in, in + less - less / 2); // asks for a new layout only when it changes
        Drawable well = leftCollapsed ? null : modeWell;
        if (modeTray.getBackground() != well) modeTray.setBackground(well);
    }

    // A horizontal round trip should preserve the cursor, even if a different channel is playing.
    private Group menuCursor, returnGroup;
    private View returnControl;
    private String previewKey;
    private ListCursor returnCursor;

    private void rememberGuideFocus() {
        returnGroup = currentGroup;
        returnControl = getCurrentFocus();
        returnCursor = new ListCursor(shownCountries, shown, channelList.getSelectedItemPosition());
    }

    private boolean restoreGuideFocus() {
        if (returnGroup != currentGroup || returnControl == null) return false;
        if (returnControl != channelList) {
            if (returnControl == searchBox) {
                browsePill.focus();
                return searchBox.hasFocus();
            }
            return isInside(returnControl, midPane) && returnControl.isShown() && returnControl.requestFocus();
        }
        if (channelAdapter.getCount() == 0) return false;
        int row = returnCursor.resolve(shownCountries, shown);
        channelList.requestFocus();
        selectInPlace(channelList, row);
        return true;
    }

    /**
     * From the menu into the list (or Stats) that is showing, where the highlight was before, which folds the menu. An
     * empty list (nothing in Recent yet, say) keeps it in the menu.
     */
    private void enterList() {
        if (statsShowing()) {
            focusStats();
            return;
        }
        if (guideShowing()) {
            if (backToFilter(guideFilters)) return;
            if (guideChannels.isEmpty()) focusGuideFilters(); // an empty list can't have the highlight
            else guideList.requestFocus(); // on the row it was on
            return;
        }
        if (globeShowing()) {
            if (globeFromStats) globe.requestFocus();
            else if (!backToFilter(globeFilterRow)) focusGlobe();
            return;
        }
        int pos = leftList.getSelectedItemPosition();
        if (pos >= 0 && pos < groups.size()) menuCursor = groups.get(pos);
        if (restoreGuideFocus()) return;
        if (onSearchPage()) {
            enterBrowse();
        } else if (channelAdapter.getCount() > 0) {
            channelList.requestFocus();
        } else if (onGroupPage()) {
            browseFilterTarget().requestFocus();
        }
    }

    /**
     * BACK in the open menu: it folds, and the highlight goes back to where it was on the page, whichever entry it was on in
     * the menu (owner, 2026-12-30: "I want the main menu to collapse if I have it expanded and press return"). While the
     * first list loads there is no page to go back to yet, and it stays open.
     */
    private void foldMenu() {
        if (settingsShowing()) focusSettingsNav();
        else enterList();
        // Over an empty list nothing was remembered of (TV and Radio switched in the menu): onto the text that says so.
        if (menuHasFocus() && !pageShowing() && !groups.isEmpty()) emptyText.requestFocus();
        menuCursor = currentGroup; // the menu opens on the page's own entry again
    }

    /** BACK from any page opens the menu; BACK there folds it, and once more leaves WorldTV (mayLeave). */
    private void backToMenu() {
        focusChannelsWhenLoaded = false; // stations still on their way leave the highlight in the menu
        if (pageShowing()) {
            if (statsShowing()) statsFocus = getCurrentFocus();
            pageFilterAt = guideShowing() ? guidePill.box.hasFocus() ? ON_SEARCH : indexInside(guideFilters, getCurrentFocus())
                    : globeShowing() ? indexInside(globeFilterRow, getCurrentFocus()) : -1; // ◀ from a filter
            guideToList = false; // the Guide's rows, filled again meanwhile, leave the highlight in the menu
            openMenu();
            leftList.setSelection(menuRowShown());
            return;
        }
        rememberGuideFocus();
        int pos = groups.indexOf(menuCursor);
        if (pos < 0) pos = groups.indexOf(currentGroup);
        focusLeft();
        if (pos >= 0) leftList.setSelection(pos);
    }

    /** Back to the filter of the Guide or the globe the menu was opened from (owner, 2026-12-18). @return false if it wasn't from one */
    private boolean backToFilter(ViewGroup filters) {
        if (pageFilterAt == ON_SEARCH) {
            pageFilterAt = -1;
            guidePill.focus();
            return true;
        }
        View chip = pageFilterAt < 0 ? null : filters.getChildAt(pageFilterAt);
        pageFilterAt = -1;
        return chip != null && chip.requestFocus();
    }

    /**
     * ◀ ▶ along the filters of the Guide or the globe, stopping at both ends.
     *
     * @param pill the search before the filters, or null for none
     */
    private void alongFilters(KeyEvent e, SearchPill pill) {
        boolean right = e.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT, search = pill != null && pill.box.hasFocus();
        guideToList = false; // the highlight was moved: rows that arrive later leave it there
        View next = !search ? besideAlongRow(getCurrentFocus(), right) : right ? guideFilters.getChildAt(0) : null;
        if (next != null) next.requestFocus();
        else if (!right && pill != null && !search) pill.focus();
        else if (!right) leftToMenu(e);
    }

    /** Which child of row holds v, or -1. */
    private static int indexInside(ViewGroup row, View v) {
        for (View c = v; c != null && c.getParent() instanceof View; c = (View) c.getParent()) {
            if (c.getParent() == row) return row.indexOfChild(c);
        }
        return -1;
    }

    private boolean anyOverlayShowing() {
        return pageShowing() || overlayOverPage();
    }

    /** Stats, Settings, the Guide or the globe: a page beside the menu, like a list. One at a time. */
    private boolean pageShowing() {
        return statsShowing() || settingsShowing() || guideShowing() || globeShowing();
    }

    /** Closes the page beside the menu, if one is open, for another place. */
    private void closePage() {
        if (statsShowing()) closeStats();
        else if (settingsShowing()) closeSettings();
        else if (guideShowing()) closeGuide();
        else if (globeShowing()) closeGlobe();
    }

    /** Any overlay but the pages beside the menu. */
    private boolean overlayOverPage() {
        return updatePopupShowing()
                || addCustomShowing() || backupShowing() || listPickerShowing()
                || quickMenuShowing() || splitPickerShowing() || syncQuestionShowing();
    }

    /** Moves focus to the left menu, opening it out first if it is folded to its rail. */
    private void focusLeft() {
        // Don't pull focus out from under an overlay. The menu opens over Stats and Settings, though, and moves on there.
        if (anyOverlayShowing() && !(pageShowing() && menuHasFocus())) return;
        openMenu();
    }

    private void openMenu() {
        if (!leftList.requestFocus()) focusSwitch(); // empty while the lists are downloaded again
        setLeftCollapsed(false);
    }

    /** To the TV / Radio switch, on the mode in use. */
    private void focusSwitch() {
        (radioMode ? modeRadio : modeTv).requestFocus();
    }

    /** The menu's entry for what is on screen: a page (Stats' own globe is Stats'), or the list. */
    private int menuRowShown() {
        if (!pageShowing()) return groups.indexOf(currentGroup);
        int page = pageType();
        for (int i = 0; i < groups.size(); i++) if (groups.get(i).type == page) return i;
        return -1;
    }

    /** The kind of the page showing over the list. */
    private int pageType() {
        return statsShowing() || globeShowing() && globeFromStats ? Group.STATS : settingsShowing() ? Group.SETTINGS
                : guideShowing() ? Group.GUIDE : Group.GLOBE;
    }

    private void markMenu() {
        int pos = menuRowShown();
        if (pos >= 0) leftList.setItemChecked(pos, true);
        else if (leftList.getCheckedItemPosition() >= 0) leftList.setItemChecked(leftList.getCheckedItemPosition(), false);
    }

    // ------------------------------------------------------------------ settings

    private FrameLayout settingsOverlay;
    private ScrollView settingsScroll;
    private LinearLayout settingsRows, settingsNav, settingsSection;
    /** The column with Settings' name and its sections. */
    private LinearLayout settingsSide;
    private TextView settingsTitle; // over the sections
    private FrameLayout settingsSideRoom; // what it lies in, against the settings
    /** Its shadow on the settings beside it. */
    private View settingsShade;
    /** One section of Settings shows at a time, like Rewind: its name on the left, its settings on the right. */
    private final List<LinearLayout> settingsSections = new ArrayList<>();
    private final List<TextView> settingsNavItems = new ArrayList<>();
    /** Rows where ← and → change the value. */
    private int settingsSectionIndex;
    private final List<View> settingsFocusRows = new ArrayList<>();
    private int settingsFocusIndex;
    private final List<Runnable> settingsRefreshers = new ArrayList<>();
    /** The same rows for the companion website. */
    private final SettingsModel settingsModel = new SettingsModel();

    private String setting(String key, String def) {
        return prefs.getString("set_" + key, def);
    }

    private static boolean ranLow; // the TV, since WorldTV was opened, also when its screen is made anew
    private boolean lowMemory; // on now, as last told in the session log

    private boolean on(String key, boolean def) {
        return setting(key, def ? "on" : "off").equals("on");
    }

    private int settingInt(String key, int def) {
        try {
            return Integer.parseInt(setting(key, String.valueOf(def)));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /** Settings, Skip failed streams for: days, or 0 for until they are restored. */
    static final String[] SKIP_FAILED_DAYS = {"7", "30", "90", "0"};

    /** @return whether what is skipped changed */
    private boolean applySkipFailed() {
        return stats.skipFailedFor(settingInt("skipFailedDays", Stats.DEFAULT_SKIP_DAYS));
    }

    /** Settings, Clear stats: the times go, and with them what was noted as failing. */
    private void clearStats() {
        pendingBytes[0].set(0);
        pendingBytes[1].set(0);
        boolean hadFailing = stats.clear();
        for (Pane p : panes) p.playTime.startOver();
        recordPlayTime(); // start counting what plays again from zero
        toast(I18n.t("Stats cleared"));
        if (hadFailing) showListsAnew(); // what was skipped or hidden because it failed is back
    }

    /** What the lists show changed (streams that failed, lists downloaded again): the lists on screen show it. */
    private void showListsAnew() {
        radioCounts.clear(); // counted again
        refill(this::reopenCurrentGroup);
        updateNowPlaying(); // counts the streams
        if (guideShowing()) fillGuide();
        refreshGlobe();
    }

    /** The row the list had the highlight on, while refill() fills it again; null otherwise. */
    private ListCursor refilling;

    /**
     * Fills the list on screen again; the highlight stays on the channel it was on. Stations that have to be loaded
     * take the place of the rows there once they come (loadPaged).
     */
    private void refill(Runnable fill) {
        boolean inList = channelList.hasFocus();
        ListCursor at = new ListCursor(shownCountries, shown, channelList.getSelectedItemPosition());
        refilling = at;
        refillingFrom = allLists[0].from;
        int base = allLists[0].missed ? refillingFrom.low() : allLists[0].base; // all it has read is listed now
        fill.run();
        if (allLists[0].from != null && allLists[0].from == refillingFrom) allLists[0].base = base; // the same part: numbered as it was
        refilling = null;
        refillingFrom = null;
        backToRow(at, inList);
    }

    /** The part of all the stations the list showed (after a jump to a letter), while refill() fills it again. */
    private RadioRepository.AllStations refillingFrom;

    /** The channel or station the list is on, or null: a country's row, or an empty list. */
    private Channel selectedChannel() {
        int at = channelList.getSelectedItemPosition() - shownCountries.size();
        return at >= 0 && at < shown.size() ? shown.get(at) : null;
    }

    private void backToRow(ListCursor at, boolean inList) {
        if (channelAdapter.getCount() > 0) selectInPlace(channelList, at.resolve(shownCountries, shown));
        else if (inList) (onGroupPage() ? browseFilterTarget() : emptyText).requestFocus(); // an empty list can't hold it
    }

    /** Daily, the least Refresh lists can be set to (owner, 2026-12-29: "some others that aren't so soon"). */
    static final int LEAST_REFRESH_HOURS = 24;

    /** Settings, Refresh lists: hours between downloads of the TV and radio lists (default weekly). */
    private void applyRefreshInterval() {
        // 6 and 12 hours, to choose until 2026.12.14 (a backup or another TV can still bring them), are Daily now.
        if (settingInt("refreshHours", 168) < LEAST_REFRESH_HOURS)
            prefs.edit().putString("set_refreshHours", String.valueOf(LEAST_REFRESH_HOURS)).apply();
        long ms = settingInt("refreshHours", 168) * Util.HOUR_MS;
        TvRepository.maxAgeMs = ms;
        radio.setMaxAge(ms);
    }


    private static final int DEFAULT_RECENT = 10; // owner, 2026-12-29 (5 before)
    /** "Give up on a stream after": slow streams often need more than 10 s to start. */
    static final int DEFAULT_STALL_SECS = 15;
    /** The longest it can be set to. */
    static final int LONGEST_STALL_SECS = 40;

    /**
     * What a pane says of a channel or station that can't be played, by why it was given up (owner, 2026-12-28: "one
     * for the channel being offline/not available in your region and another for when the stream reaches the give up
     * after limit"). One that took too long also says where to let it take longer, and that this may not help
     * (owner: "It still may not work after adjusting your settings"), unless that is at its longest
     * already. With no network it only says so.
     *
     * @param slow      it, or one of its streams, was given up at "Give up on a stream after"
     * @param stallSecs what that is set to
     * @param another   in full screen, where ▲ and ▼ go to another one
     */
    static String failedText(boolean radio, boolean offline, boolean slow, int stallSecs, boolean another) {
        if (offline) return I18n.t("Network issues detected.\nPlayback resumes when the network is back.");
        String says;
        if (slow) {
            says = I18n.t(radio ? "This station took too long to load." : "This channel took too long to load.");
            if (stallSecs < LONGEST_STALL_SECS) {
                says += "\n" + I18n.f("See %s to wait longer", settingsPath("Playback", "Give up on a stream after"))
                        + "\n\n" + I18n.t("It still may not work after adjusting your settings.");
            }
        } else {
            says = I18n.t(radio ? "This station isn't working right now.\nIt may be offline or blocked in your region."
                    : "This channel isn't working right now.\nIt may be offline or blocked in your region.");
        }
        return says + (another ? "\n\n" + I18n.t("Press ▲ or ▼ for another one.") : "");
    }

    private int recentLimit() {
        return settingInt("recentCount", DEFAULT_RECENT);
    }

    private int recentShown() {
        return recents.count(recentLimit());
    }

    private static String secs(int n) {
        return I18n.f("%d seconds", n);
    }

    private boolean reopeningSettings;

    /** Settings is open, or will be in a moment: nothing that was left opens over it (a first list may come from Refresh lists now). */
    private boolean staysInSettings() {
        return reopeningSettings || settingsShowing();
    }

    /** Rebuilds the whole screen in the new language, then comes back to Settings if it was still open. */
    private final Runnable applyLanguage = () -> {
        keepSettingsOpen();
        recreate();
    };

    /** The screen built next has Settings open again where it is open now, and over the same page. */
    private void keepSettingsOpen() {
        if (settingsShowing()) prefs.edit().putBoolean("reopenSettings", true).putInt("reopenSettingsFrom", settingsFrom).apply();
    }

    /** Waits for the remote to settle, so stepping through several languages doesn't rebuild each one. */
    private void changeLanguage() {
        ui.removeCallbacks(applyLanguage);
        ui.postDelayed(applyLanguage, 1200);
    }

    /** Settings → Closed captions: "same as the TV" follows the TV's own caption switch. */
    private boolean captionsOn() {
        String v = setting("captions", "system");
        if (v.equals("system")) {
            android.view.accessibility.CaptioningManager cm =
                    (android.view.accessibility.CaptioningManager) getSystemService(Context.CAPTIONING_SERVICE);
            return cm != null && cm.isEnabled();
        }
        return v.equals("on");
    }

    private Pane active() {
        return panes[splitActive];
    }

    /** The channel in the active pane, or null. */
    private Channel current() {
        Pane p = active();
        return p == null ? null : p.channel; // null while the screen is being built
    }

    enum CaptionChoice {
        SIZE("captionSize", "Caption size", "How large captions are", "100",
                new String[]{"50", "75", "100", "125", "150"}, new String[]{"50%", "75%", "100%", "125%", "150%"}),
        POSITION("captionPosition", "Caption placement", "Where captions appear", "bottom",
                new String[]{"top", "center", "bottom"}, new String[]{"Top", "Middle", "Bottom"});

        final String key, title, description, def;
        final String[] values, labels;

        CaptionChoice(String key, String title, String description, String def, String[] values, String[] labels) {
            this.key = key;
            this.title = title;
            this.description = description;
            this.def = def;
            this.values = values;
            this.labels = labels;
        }

        int index(String value) {
            int i = Arrays.asList(values).indexOf(value);
            return i < 0 ? Arrays.asList(values).indexOf(def) : i;
        }
    }

    private int captionChoice(CaptionChoice c) {
        return c.index(setting(c.key, c.def));
    }

    private void applyCaptionStyle() {
        for (Pane pane : panes) pane.styleCaptions();
        liftCaptions();
    }

    /**
     * Captions at the bottom move up while the info (one pane) or the multi-view hints cover them; at the top, down
     * while a stream's name shows there in multi-view.
     */
    private void liftCaptions() {
        View bar = multiView() ? splitBar : infoBar;
        boolean up = bar != null && bar.isShown() && bar.getHeight() > 0;
        int[] at = new int[2];
        int barTop = 0;
        if (up) {
            bar.getLocationInWindow(at);
            barTop = at[1];
        }
        for (Pane pane : panes) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) pane.captions.getLayoutParams();
            int vertical = lp.gravity & Gravity.VERTICAL_GRAVITY_MASK;
            int lift = 0;
            if (up && vertical == Gravity.BOTTOM && pane.box.isShown() && (multiView() || pane == active())) {
                pane.box.getLocationInWindow(at);
                int captionBottom = at[1] + pane.box.getHeight() - lp.bottomMargin;
                lift = Math.max(0, captionBottom + dp(10) - barTop); // dp(10) clear of the bar
            } else if (vertical == Gravity.TOP && pane.badge.getVisibility() == View.VISIBLE) {
                lift = -Math.max(0, pane.badge.getBottom() + dp(6) - lp.topMargin); // below the stream's name
            }
            pane.captions.setTranslationY(-lift);
        }
    }

    private void applyCaptions() {
        boolean on = captionsOn();
        for (Pane p : panes) p.setCaptions(p.options.captions(on));
    }

    private void applyVolume() {
        Pane heard = active();
        for (Pane p : panes) if (p != heard) p.setAudible(false); // first, so two never ask for the sound at once
        heard.setAudible(true);
    }

    private static final String[] ON_OFF = {"on", "off"};

    /** Low memory mode: as chosen, else off until Android says the TV runs low. */
    private void applyLowMemory() {
        boolean low = on("lowMemory", ranLow);
        for (Pane p : panes) {
            if (p == null || p.buffering == null) continue;
            p.buffering.lowMemory = low;
            p.buffering.keepToTarget();
        }
        if (low == lowMemory) return;
        lowMemory = low;
        Diagnostics.log(!low ? "Low memory mode is off" : "Low memory mode is on: " + (prefs.contains("set_lowMemory") ? "turned on in Settings"
                : "the TV ran low on memory")
                + Channel.KINDS_TIGHT + "Free memory: " + Diagnostics.mb(Util.memory(this).availMem));
    }

    /** The TV ran low on memory: streams load less ahead until WorldTV is opened anew (owner, 2026-12-29), unless that is turned off. */
    private void memoryRanLow(String how) {
        Diagnostics.log("The TV is low on memory (" + how + ")");
        if (ranLow) return;
        ranLow = true;
        applyLowMemory();
        if (prefs.contains("set_lowMemory")) return;
        showSettingsAsTheyAre(); // the setting says On now
        site.revisions.settingsChanged();
    }

    /** Even volume: every player's leveler follows the setting at once, easing to or from as sent. */
    private void applyEvenVolume() {
        VolumeLeveler.enabled = on("evenVolume", false);
        placeHealth();
    }

    /** Every half hour of a day, as the TV writes times: what prime time can start and end at. */
    private final String[] primeTimes = new String[2 * 24];

    private void writePrimeTimes() {
        java.text.SimpleDateFormat clock = clockFormat();
        clock.setTimeZone(java.util.TimeZone.getTimeZone("UTC")); // these are times of day, not moments here
        for (int i = 0; i < primeTimes.length; i++) primeTimes[i] = clock.format(new java.util.Date(i * 30 * 60_000L));
    }

    /**
     * What is still to be made of Settings, a step for each section. Made with the rest of the screen, its some fifty rows took
     * half of that time at every start, on the TiVo 0.75 s (owner, 2026-12-30: "yes" to making them later).
     */
    private final java.util.ArrayDeque<Runnable> settingsSteps = new java.util.ArrayDeque<>();
    /** When the first step is made, how long no key was pressed for one, and the time between two. */
    static int settingsAheadMs = 3000;
    private static final int SETTINGS_QUIET_MS = 1000, SETTINGS_STEP_MS = 250;

    /** Settings' empty page; its contents follow in steps ({@link #settingsAhead}), or at once where they are asked for ({@link #finishSettings}). */
    private void buildSettings() {
        settingsOverlay = new Page();
        settingsOverlay.setBackground(pageBackground());
        settingsOverlay.setVisibility(View.GONE);
        for (Details d : allDetails) d.read(setting(d.id, "")); // the lists' rows go by them from the start
        settingsSteps.addAll(Arrays.asList(this::settingsFrame, this::generalSettings, this::browsingSettings, this::playbackSettings,
                this::channelSettings, this::captionSettings, this::backupSettings, this::historySettings, this::websiteSettings,
                this::aboutSettings, this::settingsTogether));
        // Beside the folded menu and under the open one, as Stats and the lists are (owner, 2026-12-18).
        root.addView(settingsOverlay, root.indexOfChild(menuLayer), besideTheRail());
        buildListPicker();
        buildBackupOverlay();
    }

    /** Makes Settings a step at a time once the list is there, so that it opens at once; never while the remote is in use. */
    private final Runnable settingsAhead = new Runnable() {
        @Override
        public void run() {
            // Also behind full screen or a page, which hide that the list is still being read.
            boolean wait = startCover != null || listOnItsWay() || tvLoading && tv.data() == null || SystemClock.uptimeMillis() - lastKeyAt < SETTINGS_QUIET_MS;
            if (!wait && !settingsSteps.isEmpty()) settingsSteps.remove().run();
            if (!settingsSteps.isEmpty()) ui.postDelayed(this, wait ? SETTINGS_QUIET_MS : SETTINGS_STEP_MS);
        }
    };
    private long lastKeyAt;

    /** All that is still missing of Settings, now: it opens, or the website asks for its rows. */
    private void finishSettings() {
        ui.removeCallbacks(settingsAhead);
        while (!settingsSteps.isEmpty()) settingsSteps.remove().run();
    }

    /** Settings' rows as the companion website has them, every one of them. */
    private SettingsModel wholeSettings() {
        finishSettings();
        return settingsModel;
    }

    private void settingsFrame() {
        settingsScroll = new ScrollView(this);
        // It takes the highlight itself while what follows a section's last setting is read (moveSettingsFocus).
        settingsScroll.setFocusable(true);
        settingsScroll.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        settingsScroll.setVerticalScrollBarEnabled(false);
        // Keeps the focused row clear of the screen edges (and fades rows scrolling out of view).
        fadeEdges(settingsScroll, 56);
        settingsScroll.setClipToPadding(true); // drawing into the padding misplaced the edge fade
        settingsScroll.setPadding(0, 0, 0, dp(28));
        settingsRows = vbox();

        LinearLayout nav = settingsSide = vbox();
        settingsFolded = false; // built anew (another language): open, as its rows are made
        // The keys are under the settings, not the sections: the open menu lies over the sections, and its keys show here too.
        settingsKeys = hintText();
        // Settings' own name over its sections, as every page has (owner, 2026-12-29): beside the logo, level with the open section's.
        String settings = "⚙️  " + I18n.t("Settings");
        settingsTitle = pageTitle(settings);
        settingsTitle.setEllipsize(TextUtils.TruncateAt.END); // still: scrolling, it would start out as the sections open
        settingsTitle.setContentDescription(settings); // showName: its icon alone in the rail
        settingsTitle.setPadding(dp(LIST_SIDE + MENU_ROW_SIDE), 0, dp(LIST_SIDE), dp(5));
        settingsTitle.setGravity(Gravity.CENTER_VERTICAL);
        nav.addView(settingsTitle, new LinearLayout.LayoutParams(MATCH, dp(MENU_HEAD_DP)));
        settingsNav = vbox();
        settingsNav.setPadding(dp(LIST_SIDE), 0, dp(LIST_SIDE), 0); // alignSettingsNav; as the left menu's list, so both panes' entries are as wide and as far in
        nav.addView(settingsNav);
        showSettingsKeys(null);
    }

    private void generalSettings() {
        // Settings by where one looks for them (owner, 2026-12-29: "do all the settings reorganization").
        header(I18n.GENERAL_SETTINGS);
        subheader("Language");
        choice("lang", "Menu language", "Language for menus and messages", I18n.CODES, I18n.NAMES, "auto",
                this::changeLanguage);
        subheader("Start-up");
        choice("startMode", "Start in", "Which page WorldTV opens on", START_IN,
                new String[]{"Where you left off", "TV - Search & browse", "TV - Guide", "TV - Groups", "Radio - Search & browse", "Radio - Groups"}, "left", null);
        choice("startPreview", "Play the preview at start", "Plays your last channel or station in the preview when WorldTV opens",
                ON_OFF, new String[]{"On", "Off"}, "on", null);
        subheader("Help");
        choice("keyHints", "Key hints", "Shows what the remote's keys do on each page", ON_OFF, new String[]{"On", "Off"}, "on", this::keyHintsSet);
    }

    private void browsingSettings() {
        header("Browsing");
        subheader("What to list"); // "broken up into smaller subsections" (owner, 2026-12-30)
        choice("recentCount", "Recently played", "How many recently played channels or stations to remember",
                new String[]{"0", "5", "10", "20", "50"}, new String[]{"Off", "5", "10", "20", "50"}, String.valueOf(DEFAULT_RECENT), () -> {
                    if (recentList()) reopenCurrentGroup();
                });
        String[] newDays = new String[NewMarks.DAYS.length], newLabels = new String[NewMarks.DAYS.length];
        for (int i = 0; i < newDays.length; i++) {
            newDays[i] = String.valueOf(NewMarks.DAYS[i]);
            newLabels[i] = I18n.f("%d days", NewMarks.DAYS[i]);
        }
        choice("newDays", "Mark as new for", "How long new channels and stations stay marked as new and under Recently added",
                newDays, newLabels, String.valueOf(NewMarks.DEFAULT_DAYS), this::newForChanged);
        choice("hideGeo", "Hide region-locked TV channels", "Hides channels marked as working only in some countries",
                ON_OFF, new String[]{"On", "Off"}, "off", () -> {
                    if (!radioMode) refill(this::reopenCurrentGroup);
                    if (guideShowing()) fillGuide();
                    refreshGlobe();
                });

        subheader("Row appearance");
        for (Details d : allDetails) detailsSetting(d);

        subheader("Prime time");
        String[] minutes = new String[primeTimes.length];
        for (int i = 0; i < minutes.length; i++) minutes[i] = String.valueOf(i * 30);
        writePrimeTimes();
        choice("primeFrom", "Prime time start", "When prime time starts in each country's local time", minutes, primeTimes,
                String.valueOf(PrimeTime.DEFAULT_FROM), this::primeTimeChanged);
        choice("primeTo", "Prime time end", "When prime time ends in each country's local time", minutes, primeTimes,
                String.valueOf(PrimeTime.DEFAULT_TO), this::primeTimeChanged);
    }

    private void playbackSettings() {
        header("Playback");
        subheader("Watching");
        choice("previewSound", "Sound in the preview", "Plays sound in the preview as well as in full screen",
                ON_OFF, new String[]{"On", "Off"}, "on", this::applyVolume);
        choice("evenVolume", "Even volume", "Evens out loud and quiet channels and stations",
                ON_OFF, new String[]{"On", "Off"}, "off", this::applyEvenVolume);
        final View[] sleepRow = {null};
        action("Sleep timer", () -> I18n.t("Stops playback after a set time"),
                this::sleepTimerValueLabel, () -> showSleepTimerList(sleepRow[0]), () -> { })
                .choices(this::sleepChoices, this::sleepChoice, val -> setSleepTimer(Integer.parseInt(val)));
        sleepRow[0] = actionRow;
        sleepRowRefresh = actionRefresh;
        choice("lowMemory", "Low memory mode", "Helps a TV run smoothly by loading less of a stream ahead but it may pause more often on a slow connection. Turns on automatically when the TV runs low on memory.",
                ON_OFF, new String[]{"On", "Off"}, () -> ranLow ? "on" : "off", this::applyLowMemory);

        subheader("Streams that don't work");
        choice("stallSecs", "Give up on a stream after", "How long to wait for a stream before trying its backup",
                new String[]{"10", "15", "25", String.valueOf(LONGEST_STALL_SECS)},
                new String[]{secs(10), secs(15), secs(25), secs(LONGEST_STALL_SECS)}, String.valueOf(DEFAULT_STALL_SECS), null);
        choice("skipBrokenZap", "Skip channels that fail", "Tries the next channel when a stream fails while you change channels with ▲ or ▼",
                ON_OFF, new String[]{"On", "Off"}, "on", null);
        choice("skipFailedDays", "Skip failed streams for", "How long to skip a channel or station that didn't play before trying it again",
                SKIP_FAILED_DAYS, new String[]{I18n.f("%d days", 7), I18n.f("%d days", 30), I18n.f("%d days", 90), "Forever"},
                String.valueOf(Stats.DEFAULT_SKIP_DAYS), () -> {
                    if (applySkipFailed()) showListsAnew(); // the same choice again changes nothing
                });
        choice("hideFailed", "Hide streams that failed", "Hides channels and stations that didn't play the last time",
                ON_OFF, new String[]{"On", "Off"}, "off", () -> {
                    syncHiddenStreams();
                    showListsAnew();
                });
        clearAction("Restore failed streams", "Restore", () -> I18n.t(stats.hasFailing() ? "Brings back channels and stations that were skipped or hidden because they failed"
                : "No failed streams"), stats::hasFailing, () -> {
                    stats.forgetFailing();
                    toast(I18n.t("Failed streams restored"));
                    showListsAnew(); // also when restored from the website
                });

        subheader("On-screen details");
        choice("infoSecs", "Channel info in full screen", "How long the channel info overlay stays on screen",
                new String[]{"3", "5", "10"}, new String[]{secs(3), secs(5), secs(10)}, "5", null);
        choice("showWatched", "Time watched", "Shows how long and how often you played a channel or station",
                ON_OFF, new String[]{"On", "Off"}, "off", this::watchedSet);
        readingsSettings("health", "Stream health", "Shows playback details in a corner of the screen",
                "Stream health position", "Where stream health appears on the screen", StreamHealth.DEFAULT_CORNER, this::syncHealth);
        readingsSettings("device", "Device status", "Shows details about the TV such as memory use and heat in a corner of the screen",
                "Device status position", "Where device status appears on the screen", DeviceStatus.DEFAULT_CORNER, this::syncDevice);
    }

    private void channelSettings() {
        header("Channels & stations"); // a section of its own (owner, 2026-12-29)
        choice("refreshHours", "Refresh lists", "How often the TV and radio lists are downloaded again",
                new String[]{String.valueOf(LEAST_REFRESH_HOURS), "72", "168", "336", "720"},
                new String[]{I18n.t("Daily"), I18n.f("Every %d days", 3), I18n.t("Weekly"), I18n.f("Every %d days", 14),
                        I18n.f("Every %d days", 30)}, "168", this::applyRefreshInterval);
        action("Refresh lists now", () -> I18n.t("Downloads the latest TV channels and radio stations"),
                () -> I18n.t("Refresh"), this::refreshAllNow, () -> { }); // Settings stays open (owner, 2026-12-29): the note at the bottom says so
        choice("guideHours", "Download the guide ahead", "How far ahead the Guide lists programs though some channels publish less",
                new String[]{"6", "12", "24", "48", "72"},
                new String[]{I18n.f("%d hours", 6), I18n.f("%d hours", 12), I18n.t("1 day"), I18n.f("%d days", 2), I18n.f("%d days", 3)},
                String.valueOf(Guide.DEFAULT_AHEAD_HOURS), this::applyGuideAhead);
    }

    private void captionSettings() {
        header("Closed captions");
        choice("captions", "Show captions", "Shows captions when a channel includes them",
                new String[]{"system", "on", "off"}, new String[]{"Same as the TV", "On", "Off"}, "system",
                () -> {
                    for (Pane p : panes) p.options.useDefaultCaptions();
                    applyCaptions();
                });
        for (CaptionChoice c : CaptionChoice.values()) {
            onlyWhile(choice(c.key, c.title, c.description, c.values, c.labels, c.def, this::applyCaptionStyle),
                    () -> !setting("captions", "system").equals("off"));
        }
    }

    private void backupSettings() {
        header("Backup & sync"); // a section of its own (owner, 2026-12-29)
        settingsModel.withSetup(); // the website's own syncing and backups
        final View[] syncRow = {null};
        action("Sync with another TV", () -> I18n.t("Copy your setup to or from another TV on your home network. Turn on the other TV and open WorldTV. Select Allow on that TV when asked."),
                () -> "›", () -> showSync(syncRow[0]), () -> { }).appOnly();
        syncRow[0] = actionRow;
        // As Sidestream says it (owner, 2026-12-29).
        action("Save or restore a backup", () -> I18n.t("Saves or restores your WorldTV setup with a phone or computer"), () -> "›",
                () -> showWebsitePage("Save or restore a backup", "Set up and back up WorldTV with a phone or computer", "#backup", "Backup & sync"), () -> { }).appOnly();
    }

    private void historySettings() {
        header("History & storage"); // as in Sidestream (owner, 2026-12-29)
        subheader("Clear data");
        clearAction("Delete all groups", () -> channelGroups.size() == 0 ? I18n.t("No groups")
                : I18n.t("Groups") + " (" + channelGroups.size() + ")", () -> channelGroups.size() > 0, () -> {
                    channelGroups.clear();
                    toast(I18n.t("All groups deleted"));
                    groupsChanged();
                });
        clearAction("Clear stats", () -> I18n.t("Clears all watching and listening times"), () -> true, this::clearStats);
        clearAction("Clear recently played", () -> recentShown() == 0 ? I18n.t("Nothing played yet")
                : I18n.t("Clears all recently played channels and stations"), () -> recentShown() > 0, () -> {
                    recents.clear();
                    toast(I18n.t("Recently played cleared"));
                    if (recentList()) reopenCurrentGroup();
                });
        clearAction("Clear recent searches", () -> recentSearchCount() == 0 ? I18n.t("No recent searches")
                : I18n.t("Clears all recent TV and radio searches"), () -> recentSearchCount() > 0, () -> {
                    statePrefs.edit().remove("recentSearchesTv").remove("recentSearchesRadio").apply();
                    toast(I18n.t("Recent searches cleared"));
                    if (recentSearchRow != null && searchBox != null) refreshRecentSearches(false);
                });
        subheader("Diagnostics");
        choice("keepSessions", "Session logs to keep", "How many session logs to keep before older ones are deleted",
                Diagnostics.KEEP_CHOICES, Diagnostics.KEEP_LABELS, String.valueOf(Diagnostics.KEEP), this::keepLogs);
        clearLogsAction(true);
        choice("keepCrashes", "Crash reports to keep", "How many crash reports to keep before older ones are deleted",
                Diagnostics.KEEP_CHOICES, Diagnostics.KEEP_LABELS, String.valueOf(Diagnostics.KEEP), this::keepLogs);
        clearLogsAction(false);
        // Also while the website is off: it says where to turn it on (owner, 2026-12-29).
        action("View diagnostics", () -> I18n.t("See and download the session logs and crash reports with a phone or computer"), () -> "›",
                () -> showWebsitePage("View diagnostics", "See and download the session logs and crash reports with a phone or computer", "#diagnostics", "Diagnostics"), () -> { }).page("#diagnostics");
    }

    private void websiteSettings() {
        // Only here, never on the website; a section of its own (owner, 2026-12-29).
        header("Companion website");
        action("Enable the companion website", () -> I18n.t("**People on your network** may be able to **change your settings** and **see your viewing history** while it's on unless you require a code. Keeping it off is **strongly recommended** on **shared or public Wi-Fi**."),
                () -> onOff(WebAccess.siteOn(prefs)), () -> {
                    WebAccess.turnSite(prefs, !WebAccess.siteOn(prefs));
                    websiteAccessChanged();
                    showDependentRows();
                }, () -> { }).appOnly();
        onlyWhile(action("Require a code to access the website", () -> I18n.t("Adds a little extra security by asking new browsers for the code shown on this TV. The website **isn't encrypted** and someone on your network **could still get the code**."),
                () -> onOff(WebAccess.codeOn(prefs)), () -> {
                    WebAccess.turnCode(prefs, !WebAccess.codeOn(prefs));
                    websiteAccessChanged();
                    showDependentRows();
                }, () -> { }).appOnly(), () -> WebAccess.siteOn(prefs));
        LinearLayout codeRow = cardRow(); // only to read: the highlight passes it by
        websiteCode = rowTexts(codeRow, MUTED);
        websiteDigits = new LinearLayout(this);
        codeRow.addView(websiteDigits);
        settingsSection.addView(codeRow, cardGap());
        onlyWhile(action("Open on a phone or computer", () -> I18n.t("Manage your settings and channels or view your stats and diagnostics"),
                () -> "›", this::showBackup, () -> { }).appOnly(), () -> WebAccess.siteOn(prefs));
        showDependentRows();
        settingsRefreshers.add(this::showDependentRows);
    }

    private void aboutSettings() {
        header("About & updates");
        subheader("Updates"); // apart from GitHub's link, on the website too (owner, 2026-12-29)
        action("Check for updates", this::updateSays, this::updateLabel, this::checkOrInstallUpdate, () -> { })
                .onTv(() -> updateState == UPDATE_AVAILABLE || updateState == UPDATE_INSTALL_FAILED);
        // Off, WorldTV asks GitHub only when Check for updates is chosen (owner, 2026-12-18).
        choice("autoUpdates", "Check for updates automatically", "Looks for a new version of WorldTV each time it starts",
                ON_OFF, new String[]{"On", "Off"}, "on", null);
        subheader("Feedback");
        // Owner, 2026-12-28. A TV has no web browser: the address and its QR code there, a link on the website.
        action("WorldTV on GitHub", () -> I18n.t("Report a problem or suggest a feature"),
                () -> "›", this::showGitHub, () -> { }).link(REPO);

        // Where the lists come from, a name to each line, then what WorldTV doesn't do (owner, 2026-12-18: one long
        // title that wrapped). Here and on the website alike.
        subheader("Sources");
        notes("TV channels", "iptv-org, Free-TV and Famelack", "Radio", "radio-browser.info");
        notes("WorldTV hosts no video or audio", "It only plays publicly listed streams.");
        subheader("Privacy");
        notes("No accounts, ads or tracking", "WorldTV collects no data about you.",
                "Kept on this TV", "Your settings, groups, own channels, Recent, stats and diagnostics stay here unless you back up, sync or download them.",
                "Over the internet", "Channel lists come from iptv-org, Free-TV and Famelack (on GitHub) and radio-browser.info, which also receives your radio searches. Streams, logos and song artwork come from their own servers, program guides from GitHub and epg.kanya.io, updates from GitHub. Like any website, they can see your internet address.",
                "Program guide", "WorldTV downloads listings from iptv-org, i.mjh.nz (on GitHub) and epg.kanya.io for the Guide and full-screen channel info.",
                "On your home network", "While WorldTV is open and the companion website is turned on, any device on this TV's network can use it: see this TV's name, model, Android version and home network address, see stats, change settings, add channels and download backups. If you require a code, only browsers where it was entered can.",
                "Other TVs", "Other TVs with WorldTV at home can see this TV's name, model and number of groups. They get or replace its setup only after you select Allow on this TV.");
        // As Sidestream has it, with the parts WorldTV has in it (owner, 2026-12-29).
        subheader("License");
        notes("WorldTV", "Copyright 2026 hcallen. Free to use, change and share for noncommercial purposes under the PolyForm Noncommercial License 1.0.0.",
                "Open-source parts", "AndroidX and Media3, Guava, Kotlin and JSpecify (Apache 2.0), FFmpeg (LGPL 2.1) and Project Nayuki's QR Code generator (MIT).");
        action("Read the licenses", () -> I18n.t("The full text of each license"), () -> "›", () -> showLicenses(0), () -> { }).link(BackupServer.LICENSES);
    }

    /** The sections and the settings beside each other, once all are there. */
    private void settingsTogether() {
        LinearLayout col = vbox(), nav = settingsSide;
        col.addView(settingsRows);
        settingsScroll.addView(col);
        LinearLayout split = hbox();
        split.setPadding(0, 0, dp(40), 0);
        // As wide as the browse screen's open menu, with its entries in the same place, on a panel a
        // step lighter than the menu beside it, so the two are told apart at a glance (owner, 2026-12-18).
        nav.setBackground(new SidePanel(POPUP, PANEL_EDGE, dp(1), 0, dp(SHADE_DP)));
        nav.setPadding(dp(MENU_SIDE), dp(MENU_TOP), dp(MENU_SIDE), 0);
        FrameLayout room = settingsSideRoom = new FrameLayout(this);
        room.addView(nav, new FrameLayout.LayoutParams(dp(leftOpenDp), MATCH, Gravity.END));
        split.addView(room, new LinearLayout.LayoutParams(dp(leftOpenDp), MATCH));
        LinearLayout side = vbox();
        side.addView(settingsScroll, new LinearLayout.LayoutParams(MATCH, 0, 1));
        side.addView(settingsKeys, keysBox(settingsKeys, 8, 24));
        noteClearOf(settingsKeys);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, MATCH, 1);
        plp.leftMargin = dp(18 - SHADE_DP);
        plp.topMargin = dp(MENU_TOP);
        settingsShade = new View(this);
        settingsShade.setBackground(new SidePanel(0, 0, 0, 0, dp(SHADE_DP)));
        split.addView(settingsShade, new LinearLayout.LayoutParams(dp(SHADE_DP), MATCH));
        split.addView(side, plp);
        settingsOverlay.addView(split, new FrameLayout.LayoutParams(MATCH, MATCH));
        selectSettingsSection(0);
        alignSettingsNav();
    }

    // ------------------------------------------------------------------ updates

    /** WorldTV's own page on GitHub. */
    static final String REPO = "https://github.com/hcallen/WorldTV";
    /** The newest release of this app on GitHub (the same place the download link points to). */
    private static final String UPDATE_API = REPO.replace("github.com/", "api.github.com/repos/") + "/releases/latest";
    private static final String UPDATE_PAGE = REPO + "/releases/latest";
    private static final String ACTION_INSTALL_STATUS = "app.worldtv.INSTALL_STATUS";
    static final int UPDATE_IDLE = 0, UPDATE_CHECKING = 1, UPDATE_CURRENT = 2, UPDATE_AVAILABLE = 3,
            UPDATE_DOWNLOADING = 4, UPDATE_CHECK_FAILED = 5, UPDATE_INSTALL_FAILED = 6;
    private int updateState = UPDATE_IDLE;
    private UpdateRelease updateRelease;
    private boolean manualUpdateCheck, updateOffered;

    private String installedVersion() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    /** Compares dotted versions numerically: 1.1.10 is newer than 1.1.9. */
    static int compareVersions(String a, String b) {
        if (a == null) a = "";
        if (b == null) b = "";
        String[] x = a.split("\\D+"), y = b.split("\\D+");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            long p = parseVersionPart(i < x.length ? x[i] : "");
            long q = parseVersionPart(i < y.length ? y[i] : "");
            if (p != q) return Long.compare(p, q);
        }
        return 0;
    }

    private static long parseVersionPart(String s) {
        if (s == null || s.isEmpty()) return 0;
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return Long.MAX_VALUE;
        }
    }

    /** The line under Check for updates: what is installed, and what came of the last check. */
    private String updateSays() {
        String installed = installedVersion();
        switch (updateState) {
            case UPDATE_AVAILABLE: return I18n.f("Version %s is installed and %s is available", installed, updateRelease.version);
            case UPDATE_CURRENT: return I18n.f("Version %s is up to date", installed);
            case UPDATE_CHECK_FAILED: return I18n.f("Version %s is installed but the check for a newer one failed", installed);
            default: return I18n.f("Version %s is installed", installed);
        }
    }

    /** Its button: what OK does, or what is being done. What a check found is in the line under the name, so no hint has to say that OK checks again (owner, 2026-12-30). */
    private String updateLabel() {
        switch (updateState) {
            case UPDATE_CHECKING: return I18n.t("Checking…");
            case UPDATE_AVAILABLE: return I18n.t(updateRelease.notes.isEmpty() ? "Install now" : "Release notes");
            case UPDATE_DOWNLOADING: return I18n.t("Downloading…");
            case UPDATE_INSTALL_FAILED: return I18n.t("Try again");
            default: return I18n.t("Check");
        }
    }

    private void showSettingsAsTheyAre() {
        for (Runnable r : settingsRefreshers) r.run();
    }

    private void refreshSettingsRows() {
        site.revisions.settingsChanged();
        showSettingsAsTheyAre();
    }

    /** What the Check for updates row said when the website was last told of it. */
    private String updateShown;

    /**
     * What Settings says of the update, when it may have changed: its rows only with Settings open (it reads
     * everything again when it opens), and the website, which has the row too, only when the row says something
     * else than it did. Every check at a start refreshed all of Settings twice, hidden or not, and had the website
     * load its settings again whatever came of it (found 2026-12-26).
     */
    private void showUpdateState() {
        String says = updateLabel() + "\n" + updateSays();
        if (!says.equals(updateShown)) {
            if (updateShown != null || updateState != UPDATE_IDLE) site.revisions.settingsChanged();
            updateShown = says;
        }
        if (settingsShowing()) showSettingsAsTheyAre();
    }

    private void checkForUpdateAtStart() {
        if (updateCheckDue(updateState, statePrefs.getLong("updateChecked", 0), System.currentTimeMillis()) && on("autoUpdates", true)) checkUpdate(false);
        else offerUpdate(); // one that couldn't be offered before (see there)
    }

    /**
     * Whether WorldTV, coming to the screen, looks for a new version by itself: the first time, and later once
     * GitHub's last answer is older than {@link #UPDATE_EVERY} (sooner, nothing would be asked and nothing new shown).
     * Never over a check or a download. An update that is on offer is looked for again as well (found in the review of
     * 2026-12-28: WorldTV stays in memory for days, and went on offering the version it had found first, also once
     * that one's download was gone).
     */
    static boolean updateCheckDue(int state, long lastAnswer, long now) {
        if (state == UPDATE_IDLE) return true;
        return state != UPDATE_CHECKING && state != UPDATE_DOWNLOADING && !Util.fresh(lastAnswer, now, UPDATE_EVERY);
    }

    private void checkOrInstallUpdate() {
        if (updateState == UPDATE_DOWNLOADING) return;
        if (updateState == UPDATE_AVAILABLE) {
            showUpdatePopup();
            return;
        }
        checkUpdate(true); // also after an install that failed: the newest version is the one tried again
    }

    /**
     * What an answer about the newest version makes of the update on offer.
     *
     * @param offered the version on offer before, or null
     * @param found   the newest version's number, or null when it couldn't be asked
     * @param hasApk  whether that version can be downloaded
     * @return {UPDATE_ state, 1 when another version than before is on offer now: it is told of anew}
     */
    static int[] updateFound(String offered, String found, boolean hasApk, String installed) {
        boolean newer = found != null && compareVersions(found, installed) > 0;
        if (newer && hasApk) return new int[]{UPDATE_AVAILABLE, found.equals(offered) ? 0 : 1};
        // No answer: the one on offer stays. (An answer that it is installed, or that nothing newer is, ends the offer.)
        if (found == null && offered != null && compareVersions(offered, installed) > 0) return new int[]{UPDATE_AVAILABLE, 0};
        return new int[]{found != null && !newer ? UPDATE_CURRENT : UPDATE_CHECK_FAILED, 0};
    }

    /**
     * Tells of an update that is there and wasn't told of yet, whenever nothing is watched in full screen or
     * multi-view (owner, 2026-12-28: "update pop-up should appear whenenever user isn't watching in full screen or
     * multistream mode"): over a list and over a page (the Guide, Stats, Settings, the globe) alike; another pop-up
     * is let finish first, and it comes when that closes. (Found in the review of 2026-12-28: someone who starts in
     * the Guide and comes back to it from full screen was never told.)
     */
    private void offerUpdate() {
        if (updateWaits() && !fullscreen && !multiView() && !stopped && !overlayOverPage()) showUpdatePopup();
    }

    private boolean updateWaits() {
        return updateState == UPDATE_AVAILABLE && !updateOffered;
    }

    /** Once what is being closed or left is gone. */
    private void offerUpdateSoon(long ms) {
        if (updateWaits()) ui.postDelayed(offerUpdate, ms);
    }

    private final Runnable offerUpdate = this::offerUpdate;

    /** Starting WorldTV asks GitHub at most this often; in between it uses the last answer. */
    private static final long UPDATE_EVERY = 6 * Util.HOUR_MS;

    private UpdateRelease latestRelease(boolean now) throws Exception {
        String last = statePrefs.getString("updateRelease", null);
        if (!now && last != null && Util.fresh(statePrefs.getLong("updateChecked", 0), System.currentTimeMillis(), UPDATE_EVERY)) {
            return UpdateRelease.parse(new JSONObject(last));
        }
        JSONObject found;
        try {
            found = new JSONObject(Http.getStringHttps(UPDATE_API));
        } catch (IOException e) {
            // GitHub answers only 60 of these an hour for a whole home. Its release page has no such limit.
            java.net.HttpURLConnection c = Http.openHttps(UPDATE_PAGE);
            String page = c.getURL().toString();
            c.disconnect();
            found = UpdateRelease.fromPage(page);
        }
        UpdateRelease release = UpdateRelease.parse(found);
        if (release != null) statePrefs.edit().putLong("updateChecked", System.currentTimeMillis()).putString("updateRelease", found.toString()).apply();
        return release;
    }

    /** An update on offer is being looked for again, by itself: it stays on offer meanwhile. */
    private boolean updateRechecking;

    private void checkUpdate(boolean manual) {
        if (updateState == UPDATE_CHECKING || updateRechecking) return;
        manualUpdateCheck = manual;
        if (!manual && updateState == UPDATE_AVAILABLE) {
            // Nothing says so: Settings and the website would go to "Checking…" and back for an answer that, as a
            // rule, changes nothing (found in the audit of 2026-12-28).
            updateRechecking = true;
        } else {
            updateState = UPDATE_CHECKING;
            if (manual) busy.start("update", I18n.t("Checking for updates…")); // at the start it stays quiet
            showUpdateState();
        }
        runBg(() -> {
            try {
                UpdateRelease release = latestRelease(manual);
                postUi(() -> finishUpdateCheck(release));
            } catch (Exception e) {
                postUi(() -> finishUpdateCheck(null));
            }
        });
    }

    private void finishUpdateCheck(UpdateRelease release) {
        // Install was chosen while it was looked for again (the pop-up of the version on offer stays up meanwhile):
        // the answer is of no use now, and neither the download's note nor its state are its to end (found by the
        // review of 2026-12-28: "Downloading the update…" went, and Settings offered to install it a second time).
        boolean again = updateRechecking;
        updateRechecking = false;
        if (updateState == UPDATE_DOWNLOADING) return;
        if (!again) busy.done("update");
        int[] now = updateFound(updateRelease == null ? null : updateRelease.version, release == null ? null : release.version,
                release != null && release.apk != null, installedVersion());
        boolean same = again && now[0] == updateState && now[1] == 0; // the same version still on offer: nothing to show anew
        updateState = now[0];
        if (now[1] != 0) updateOffered = false;
        if (updateState == UPDATE_AVAILABLE && release != null) updateRelease = release;
        if (!same) showUpdateState();
        if (updatePopupShowing()) { // it says what Install would install: another version now, or none
            if (updateState != UPDATE_AVAILABLE) hideUpdatePopup();
            else if (now[1] != 0) fillUpdatePopup();
        }
        if (updateState != UPDATE_AVAILABLE || stopped || fullscreen) return; // exitFullscreen() offers it then
        // Asked for in Settings, it comes again though it was offered; from the website, or with Settings left meanwhile, as ever.
        if (manualUpdateCheck && settingsShowing() && !backupShowing() && !listPickerShowing()) showUpdatePopup();
        else offerUpdate();
    }

    // ------------------------------------------------------------------ my channels / my stations

    private FrameLayout addCustomOverlay;
    private TextView addTitle, addHint, addSaveButton, addCancelButton;
    private EditText addName, addLink;
    private final FormState form = new FormState();

    /** A text field, alike everywhere: the forms and both search boxes. */
    private EditText formField(String hint, boolean url) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setHint(hint);
        e.setTextColor(TEXT);
        e.setHintTextColor(MUTED);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, ROW_SP);
        e.setPadding(dp(14), dp(10), dp(14), dp(10));
        if (url) e.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused}, round(PANEL2, ACCENT, dp(2)));
        bg.addState(new int[]{}, round(PANEL2, 0, 0));
        e.setBackground(bg);
        return e;
    }

    private void buildAddCustom() {
        addCustomOverlay = new FrameLayout(this);
        addCustomOverlay.setBackgroundColor(SCRIM);
        addCustomOverlay.setVisibility(View.GONE);
        LinearLayout card = dialogCard();
        TextView[] heading = titleBlock(card, "", "", true);
        addTitle = heading[0];
        addHint = heading[1];
        addName = formField(I18n.t("Name (optional)"), false);
        addName.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        LinearLayout.LayoutParams f1 = new LinearLayout.LayoutParams(MATCH, WRAP);
        f1.bottomMargin = dp(10);
        card.addView(addName, f1);
        addLink = formField(I18n.t("Link (http:// or https://)"), true);
        addLink.setImeOptions(EditorInfo.IME_ACTION_DONE);
        LinearLayout.LayoutParams f2 = new LinearLayout.LayoutParams(MATCH, WRAP);
        f2.bottomMargin = dp(18);
        card.addView(addLink, f2);
        addName.setOnEditorActionListener((v, id, ev) -> {
            if (formDone != null) saveCustom();
            else focusField(addLink);
            return true;
        });
        addLink.setOnEditorActionListener((v, id, ev) -> {
            hideKeyboard();
            addSaveButton.requestFocus();
            return true;
        });
        TextView[] buttons = dialogButtons(card, I18n.t("Save"), I18n.t("Cancel"), true);
        addSaveButton = buttons[0];
        addCancelButton = buttons[1];
        addSaveButton.setOnClickListener(v -> saveCustom());
        addCancelButton.setOnClickListener(v -> hideAddCustom());
        // Near the top, not in the middle: the keyboard, which opens with the form, lay over Save there.
        FrameLayout.LayoutParams high = new FrameLayout.LayoutParams(dp(DIALOG_DP), WRAP, Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        high.topMargin = dp(40);
        addCustomOverlay.addView(card, high);
        root.addView(addCustomOverlay, new FrameLayout.LayoutParams(MATCH, MATCH));
    }

    /** A pop-up's card, in the middle of the screen over a dimmed one: add a channel, an update, a sync question. */
    private LinearLayout dialogCard() {
        return panel(vbox(), PANEL_OPAQUE);
    }

    /** The two buttons at the bottom of a pop-up's card, side by side. @param firstIsMain shows the first one as the main choice */
    private TextView[] dialogButtons(LinearLayout card, String first, String second, boolean firstIsMain) {
        LinearLayout row = new LinearLayout(this);
        TextView a = modeButton(first), b = modeButton(second);
        a.setSelected(firstIsMain);
        for (TextView t : new TextView[]{a, b}) {
            t.setPadding(dp(22), dp(10), dp(22), dp(10));
            row.addView(t, liftRoom(new LinearLayout.LayoutParams(WRAP, WRAP)));
        }
        // The buttons' room to lift reaches into the card's own, so they still line up with its text.
        card.setClipToPadding(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        lp.leftMargin = -dp(LIFT_ROOM_DP);
        card.addView(row, lp);
        return new TextView[]{a, b};
    }

    private boolean addCustomShowing() {
        return addCustomOverlay != null && addCustomOverlay.getVisibility() == View.VISIBLE;
    }

    /**
     * Focuses a text field and brings up the on-screen keyboard. Fire TV ignores an implicit request made while
     * focus is still moving, so it is asked again once the field has focus; Google TV's is already up by then.
     */
    private void focusField(EditText e) {
        e.requestFocus();
        e.setSelection(e.getText().length());
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(e, InputMethodManager.SHOW_IMPLICIT);
            ui.postDelayed(() -> { if (e.hasFocus()) imm.showSoftInput(e, 0); }, 150);
        }
    }

    /** Search pressed on the keyboard: the search counts, and the highlight goes to its results, also when they arrive later. */
    private void searchDone(boolean pop) {
        hideKeyboard();
        String q = filterBox(pop).getText().toString();
        rememberSearch(q, pop);
        if (pop) {
            refreshSplitPickerList();
        } else {
            browsePill.cancel();
            runSearch(q);
        }
        if (pop) focusPickerList();
        else if (channelAdapter.getCount() > 0) channelList.requestFocus();
        else focusChannelsWhenLoaded = loadingMore; // TV's results are there at once
    }

    private boolean pickerFocusWhenLoaded;

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(root.getWindowToken(), 0);
    }

    private void showAddCustom() {
        openForm("➕  " + I18n.t(radioMode ? "Add a station" : "Add a channel"), addCustomHint(), I18n.t("Name (optional)"), "", channelList);
    }

    /** What an own channel or station can be added from. */
    private String addCustomHint() {
        return I18n.t(radioMode ? "A stream link (.mp3, .aac, .m3u8, .pls, .m3u)"
                : "A stream link or an .m3u playlist to add many at once");
    }

    /** Gets the name when the form asks for a group's, instead of a channel's name and link. */
    private java.util.function.Consumer<String> formDone;
    private View formReturn;

    /** @param hint shown with a field for a link; null for a name only */
    private void openForm(String title, String hint, String nameHint, String name, View returnTo) {
        formDone = null;
        formReturn = returnTo;
        addTitle.setText(title);
        addHint.setText(hint);
        addHint.setVisibility(hint == null ? View.GONE : View.VISIBLE);
        addTitle.setPadding(0, 0, 0, hint == null ? dp(14) : 0);
        addLink.setVisibility(hint == null ? View.GONE : View.VISIBLE);
        addName.setHint(nameHint);
        addName.setText(name);
        addName.setImeOptions(hint == null ? EditorInfo.IME_ACTION_DONE : EditorInfo.IME_ACTION_NEXT);
        addLink.setText("");
        form.open();
        addSaveButton.setText(I18n.t("Save"));
        addCustomOverlay.setVisibility(View.VISIBLE);
        toFront(addCustomOverlay); // also opens from the options and the channel pop-up
        focusField(addName);
    }

    private void hideAddCustom() {
        hideKeyboard();
        closeBackTo(addCustomOverlay, formReturn);
        form.close();
        formDone = null;
        refillOldOptions();
        if (formReturn != null && formReturn.isAttachedToWindow()) return;
        if (channelAdapter.getCount() > 0) channelList.requestFocus();
        else focusLeft();
    }

    private void saveCustom() {
        if (form.busy()) return;
        final String name = addName.getText().toString().trim();
        if (formDone != null) {
            java.util.function.Consumer<String> done = formDone;
            if (name.isEmpty()) {
                focusField(addName);
                return;
            }
            hideAddCustom();
            done.accept(name);
            return;
        }
        final String link = addLink.getText().toString().trim();
        if (!Customs.isLink(link)) {
            toast(I18n.t("Enter a link that starts with http:// or https://"));
            focusField(addLink);
            return;
        }
        final int ticket = form.begin();
        addSaveButton.setText(I18n.t("Adding…"));
        final boolean radio = radioMode;
        runBg(() -> {
            List<Channel> found;
            try {
                found = Customs.resolve(radio, name, link);
            } catch (Exception e) {
                found = null;
            }
            final List<Channel> result = found;
            postUi(() -> {
                if (!form.finish(ticket)) return; // cancelled meanwhile
                addSaveButton.setText(I18n.t("Save"));
                if (result == null || result.isEmpty()) {
                    toast(I18n.t("Couldn't read that link"));
                    return;
                }
                List<Channel> added = customs.addAll(result);
                toast(added.isEmpty() ? I18n.t("Nothing new") : addedText(radio, added));
                hideAddCustom();
                if (radio == radioMode && currentGroup != null && currentGroup.type == Group.CUSTOM) {
                    if (!added.isEmpty()) reopenCurrentGroup();
                    // Land on the one just added (the first of several), wherever its name puts it.
                    channelList.setSelection(new ListCursor(new ArrayList<>(), result, 0).resolve(shownCountries, shown));
                    channelList.requestFocus();
                }
            });
        });
    }

    private static String addedText(boolean radio, List<Channel> added) {
        return added.size() == 1 ? I18n.f("Added %s", added.get(0).name)
                : I18n.f(radio ? "Added %d stations" : "Added %d channels", added.size());
    }

    private void removeCustom(Channel c) {
        if (!customs.contains(c)) return; // only your own: what the catalogs have can't be deleted
        customs.remove(c);
        toast(I18n.f("Removed %s", c.name));
        int sel = channelList.getSelectedItemPosition();
        reopenCurrentGroup();
        if (sel >= 0) selectInPlace(channelList, Math.min(sel, channelAdapter.getCount() - 1));
        channelList.requestFocus();
    }

    // Both startup and Settings use the same update confirmation.
    private FrameLayout updatePopup;
    private ScrollView updateNotesScroll;
    private TextView updateNotesTitle, updateNotes;
    /**
     * Release notes too long for the pop-up move up through it by themselves, three times at most, as a long program
     * does under the preview (owner, 2026-12-25); ▲ and ▼ still move them by hand, and then they stay where they are put.
     */
    private LineMover updateNotesMover;
    /** ▲ or ▼ has moved the notes since the pop-up opened. */
    private boolean updateNotesByHand;
    private TextView updatePopupText, updateInstallButton, updateLaterButton;

    private void buildUpdatePopup() {
        updatePopup = new FrameLayout(this);
        updatePopup.setBackgroundColor(SCRIM);
        updatePopup.setVisibility(View.GONE);
        LinearLayout card = dialogCard();
        updatePopupText = titleBlock(card, I18n.t("Update available"), "", true)[1];
        updateNotesTitle = text(VALUE_SP, VALUE, true);
        updateNotesTitle.setText(I18n.t("Release notes"));
        card.addView(updateNotesTitle);
        updateNotesScroll = new ScrollView(this) {
            /** From their start when they come into sight, unless moved by hand, and never while hidden. */
            @Override
            public void onVisibilityAggregated(boolean visible) {
                super.onVisibilityAggregated(visible);
                if (updateNotesMover == null) return;
                if (!visible) updateNotesMover.stop();
                else if (!updateNotesByHand) updateNotesMover.restart();
            }
        };
        updateNotesMover = new LineMover(updateNotesScroll) {
            @Override
            int over() {
                if (updateNotes.getLayout() == null || updateNotesScroll.isLayoutRequested()) return NOT_YET;
                return updateNotes.getHeight() - updateNotesScroll.getHeight();
            }

            @Override
            int line() {
                return updateNotes.getLineHeight();
            }
        };
        updateNotesScroll.setFocusable(false);
        updateNotesScroll.setScrollbarFadingEnabled(false);
        updateNotes = text(VALUE_SP, TEXT, false);
        updateNotes.setLineSpacing(dp(3), 1f);
        updateNotes.setPadding(0, dp(6), dp(14), dp(6));
        updateNotesScroll.addView(updateNotes, new ScrollView.LayoutParams(MATCH, WRAP));
        // Only the notes shrink when the card reaches the available screen height.
        LinearLayout.LayoutParams notesParams = new LinearLayout.LayoutParams(MATCH, WRAP, 1f);
        notesParams.bottomMargin = dp(16);
        card.addView(updateNotesScroll, notesParams);
        updateNotesScroll.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            boolean scrollable = updateNotes.getHeight() > b - t;
            UiWrites.setIfChanged(updateNotesTitle, I18n.t("Release notes") + (scrollable ? "   ▲ ▼" : ""));
        });
        TextView[] buttons = dialogButtons(card, I18n.t("Install now"), I18n.t("Later"), true);
        updateInstallButton = buttons[0];
        updateLaterButton = buttons[1];
        updateInstallButton.setOnClickListener(v -> {
            hideUpdatePopup();
            downloadAndInstall();
        });
        updateLaterButton.setOnClickListener(v -> hideUpdatePopup());
        FrameLayout.LayoutParams bounds = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER);
        bounds.setMargins(dp(24), dp(24), dp(24), dp(24));
        updatePopup.addView(card, bounds);
        root.addView(updatePopup, new FrameLayout.LayoutParams(MATCH, MATCH));
    }

    /** A pop-up over whatever is open; only another TV's question whether to sync is over it. */
    private void toFront(View overlay) {
        overlay.bringToFront();
        if (syncOverlay != null) syncOverlay.bringToFront();
    }

    private boolean updatePopupShowing() {
        return updatePopup != null && updatePopup.getVisibility() == View.VISIBLE;
    }

    private View focusBeforePopup;

    private void showUpdatePopup() {
        if (updateRelease == null || updatePopupShowing()) return;
        hideKeyboard(); // one open for the search box would take the keys meant for the pop-up
        fillUpdatePopup();
        focusBeforePopup = getCurrentFocus();
        updatePopup.setVisibility(View.VISIBLE);
        toFront(updatePopup); // chosen on the website, it opens over the Guide, the globe or any other page
        updateInstallButton.requestFocus();
    }

    /** The pop-up tells of the version that Install now installs. */
    private void fillUpdatePopup() {
        updateOffered = true;
        boolean hasNotes = !updateRelease.notes.isEmpty();
        updatePopupText.setText(I18n.f("WorldTV %s is ready to install. You have %s.",
                updateRelease.version, installedVersion()));
        View card = updatePopup.getChildAt(0);
        card.getLayoutParams().width = Math.min(dp(DIALOG_DP), root.getWidth() - dp(48));
        updateNotesTitle.setVisibility(hasNotes ? View.VISIBLE : View.GONE);
        updateNotesScroll.setVisibility(hasNotes ? View.VISIBLE : View.GONE);
        updateNotes.setText(updateRelease.notes);
        updateNotesByHand = false;
        updateNotesMover.restart(); // other notes than it was moving through
    }

    private void hideUpdatePopup() {
        boolean back = focusBeforePopup != null && focusBeforePopup.isShown();
        closeBackTo(updatePopup, back ? focusBeforePopup : null);
        if (!back) focusLeft();
        refillOldOptions(); // the options under it, if what they show changed meanwhile
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private void registerInstallReceiver() {
        installReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null || !ACTION_INSTALL_STATUS.equals(intent.getAction())) return;
                int sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1);
                if (activeInstallSessionId != -1 && sessionId != activeInstallSessionId) return;
                int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
                if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                    if (confirm != null) {
                        confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(confirm);
                    }
                } else if (status != PackageInstaller.STATUS_SUCCESS) {
                    activeInstallSessionId = -1;
                    updateState = afterInstall(status);
                    // The screen was built anew meanwhile (another language): it holds no update to offer again.
                    if (updateState == UPDATE_AVAILABLE && updateRelease == null) updateState = UPDATE_IDLE;
                    showUpdateState();
                    String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                    Diagnostics.log("Update not installed: " + msg); // Android's own words, always in English
                    if (updateState == UPDATE_INSTALL_FAILED) toast(I18n.t("Couldn't install the update"));
                } else {
                    activeInstallSessionId = -1;
                }
            }
        };
        IntentFilter filter = new IntentFilter(ACTION_INSTALL_STATUS);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(installReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            // Other apps can reach it here: the permission, which only WorldTV itself has, keeps them out.
            registerReceiver(installReceiver, filter, getPackageName() + ".INSTALL_STATUS", null);
        }
    }

    /**
     * What an install that didn't go through leaves: one that was cancelled in Android's own question is no failure,
     * and the update stays on offer as it was (it said "Couldn't install the update" and "Try again", found in the
     * review of 2026-12-28).
     */
    static int afterInstall(int status) {
        return status == PackageInstaller.STATUS_FAILURE_ABORTED ? UPDATE_AVAILABLE : UPDATE_INSTALL_FAILED;
    }

    /**
     * What a download leaves: the update still on offer, in case its install is cancelled. Android may have refused it
     * already, which stays said (review of 2026-12-31).
     */
    static int afterDownload(boolean ok, int state) {
        return !ok ? UPDATE_INSTALL_FAILED : state == UPDATE_DOWNLOADING ? UPDATE_AVAILABLE : state;
    }

    private void downloadAndInstall() {
        if (updateRelease == null || !UpdateRelease.isAllowedUpdateUrl(updateRelease.apk)) {
            updateState = UPDATE_INSTALL_FAILED;
            toast(I18n.t("Couldn't install the update"));
            showUpdateState();
            return;
        }
        final String url = updateRelease.apk;
        updateState = UPDATE_DOWNLOADING;
        busy.start("update", I18n.t("Downloading the update…"));
        showUpdateState();
        runBg(() -> {
            File apk = new File(getCacheDir(), UPDATE_APK);
            boolean ok = Util.succeeds(() -> {
                Http.downloadHttps(url, apk, 80L * 1024 * 1024);
                verifyUpdateApk(apk);
                installApk(apk);
            });
            //noinspection ResultOfMethodCallIgnored
            apk.delete();
            postUi(() -> {
                busy.done("update");
                updateState = afterDownload(ok, updateState);
                if (!ok) toast(I18n.t("Couldn't install the update"));
                showUpdateState();
            });
        });
    }

    /** Verifies the downloaded APK has the same applicationId and signing certificate as the running app. */
    @SuppressWarnings("deprecation")
    private void verifyUpdateApk(File apk) throws IOException {
        PackageManager pm = getPackageManager();
        int sigFlag = Build.VERSION.SDK_INT >= 28
                ? PackageManager.GET_SIGNING_CERTIFICATES
                : PackageManager.GET_SIGNATURES;
        PackageInfo archive = pm.getPackageArchiveInfo(apk.getAbsolutePath(), sigFlag);
        if (archive == null || !getPackageName().equals(archive.packageName)) {
            throw new IOException("APK package mismatch");
        }
        PackageInfo installed;
        try {
            installed = pm.getPackageInfo(getPackageName(), sigFlag);
        } catch (PackageManager.NameNotFoundException e) {
            throw new IOException("Current package info unavailable", e);
        }
        android.content.pm.Signature[] archSigs = extractSignatures(archive);
        android.content.pm.Signature[] instSigs = extractSignatures(installed);
        if (archSigs == null || instSigs == null || archSigs.length == 0 || instSigs.length == 0) {
            throw new IOException("APK signature missing");
        }
        boolean matched = false;
        for (android.content.pm.Signature a : archSigs) {
            for (android.content.pm.Signature b : instSigs) {
                if (a != null && a.equals(b)) {
                    matched = true;
                    break;
                }
            }
            if (matched) break;
        }
        if (!matched) throw new IOException("APK signature mismatch");
    }

    @SuppressWarnings("deprecation")
    private static android.content.pm.Signature[] extractSignatures(PackageInfo info) {
        if (Build.VERSION.SDK_INT >= 28 && info.signingInfo != null) {
            return info.signingInfo.hasMultipleSigners()
                    ? info.signingInfo.getApkContentsSigners()
                    : info.signingInfo.getSigningCertificateHistory();
        }
        return info.signatures;
    }

    /** Hands the APK to Android's installer off the UI thread; Android asks the viewer to confirm. */
    private void installApk(File apk) throws IOException {
        PackageInstaller pi = getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(getPackageName());
        int id = pi.createSession(params);
        activeInstallSessionId = id;
        PackageInstaller.Session session;
        try {
            session = pi.openSession(id);
        } catch (IOException | RuntimeException e) {
            activeInstallSessionId = -1;
            pi.abandonSession(id);
            throw e;
        }
        try {
            try (OutputStream out = session.openWrite("WorldTV.apk", 0, apk.length());
                 InputStream in = new FileInputStream(apk)) {
                Util.copy(in, out, apk.length());
                session.fsync(out);
            }
            Intent status = new Intent(ACTION_INSTALL_STATUS).setPackage(getPackageName());
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            session.commit(PendingIntent.getBroadcast(this, id, status, flags).getIntentSender());
        } catch (IOException | RuntimeException e) {
            activeInstallSessionId = -1;
            session.abandon();
            throw e instanceof IOException ? (IOException) e : new IOException(e);
        } finally {
            session.close();
        }
    }

    static final String[][] SETTINGS_ICONS = {
            {I18n.GENERAL_SETTINGS, "🎚"}, {"Browsing", "📋"}, {"Playback", "🎬"}, {"Channels & stations", "📡"},
            {"Closed captions", "💬"}, {"Backup & sync", "💾"}, {"History & storage", "🗄"}, {"Companion website", "💻"}, {"About & updates", "ℹ️"}};

    /**
     * The options pop-up's rows, and the pop-ups they open, and their icons. Each is an emoji that Icons has a
     * picture for (like Settings'), never a text symbol such as ▤ or ★, which some TVs draw narrow, pulling its name
     * out of line.
     */
    static final String[][] OPTION_ICONS = {
            {"Add stream", "➕️"}, {"Change channel", kindIcon(false)}, {"Change station", kindIcon(true)}, {"Quality", "📶"},
            {"Closed captions", "💬"}, {"Switch stream", "📡"}, {"Groups", "📁"}, {"Watch this one full screen", "🎦"},
            {"Remove this stream", "➖"}, {"Layout", "🔲"}, {"Put in main view", "⭐"}, {"Previous channel", "🔙"},
            {"Previous station", "🔙"}, {"Audio track", "🔊"}, {"Sleep timer", "🌙"}, {"Stream health", "📊"},
            {"Stream health position", "📍"}, {"Prime time", "🌇"}, {"Device status", "🖥"},
            {"Device status position", "📍"}};

    /**
     * The choices that have an icon in front, wherever they are listed (the options pop-up and Settings): a layout
     * or a place on the screen is told quicker by its picture than by its name. Every choice of a position has one
     * (owner, 2026-12-28): the tiles' corners and where captions go.
     */
    static final String[][] CHOICE_ICONS = {
            {MultiLayout.SIDE, "◫"}, {MultiLayout.VERTICAL, "⬒"}, {MultiLayout.GRID, "🔲"}, {MultiLayout.FOCUS, "◧"},
            {"Top left", "◰"}, {"Top right", "◳"}, {"Bottom left", "◱"}, {"Bottom right", "◲"},
            {"Top", "▀"}, {"Middle", "▬"}, {"Bottom", "▄"}};

    /** What icon() gives for a label that isn't in its table. */
    private static final String NO_ICON = "•";

    /** A label as every menu writes it: an icon, then its translated name. */
    private static String iconLabel(String icon, String label) {
        return icon + "  " + I18n.t(label);
    }

    /** A choice's translated name, after its icon when it has one. */
    static String choiceLabel(String name) {
        String icon = icon(CHOICE_ICONS, name);
        return icon.equals(NO_ICON) ? I18n.t(name) : iconLabel(icon, name);
    }

    /** The icon for label in one of the tables above, or a dot. */
    static String icon(String[][] table, String label) {
        for (String[] i : table) if (i[0].equals(label)) return i[1];
        return NO_ICON;
    }

    /** An options row's title, and the title of the pop-up it opens: its icon, then its translated name. */
    private static String option(String label) {
        return popupTitle(label, NO_ICON);
    }

    /**
     * A pop-up's title: its icon, then its translated name. The icon is label's own in OPTION_ICONS, so a pop-up has
     * the same one wherever it opens from; one that has none (Placement, Menu language) takes inside's, the icon of what
     * it belongs to (Closed captions, a Settings section).
     */
    static String popupTitle(String label, String inside) {
        String icon = icon(OPTION_ICONS, label);
        return iconLabel(icon.equals(NO_ICON) ? inside : icon, label);
    }

    /** While Settings is built: the icon of the section, and of the part of it, the rows go in (for their pop-ups' titles). */
    private String settingsSectionIcon = NO_ICON, settingsPartIcon = NO_ICON;

    /** Starts a Settings section: an entry in the list on the left and a page of rows on the right. */
    private void header(String label) {
        String icon = icon(SETTINGS_ICONS, label);
        settingsSectionIcon = settingsPartIcon = icon;
        settingsModel.section(icon, I18n.t(label));
        final int index = settingsSections.size();
        // An entry like the left menu's: the same text, row, highlight and gap.
        TextView item = menuText();
        item.setText(iconLabel(icon, label));
        item.setContentDescription(iconLabel(icon, label)); // showName: all of it, or its icon alone in the rail
        marquee(item, false);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setBackground(menuItemBackground());
        settingsNavRow(item);
        item.setFocusable(true);
        item.setClickable(true);
        item.setOnFocusChangeListener((v, has) -> {
            if (has) selectSettingsSection(index);
            styleSettingsNav();
        });
        item.setOnClickListener(v -> focusSettingsRow(0)); // a section starts at its top (owner, 2026-12-29)
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.bottomMargin = dp(MENU_GAP_DP);
        settingsNav.addView(item, lp);
        settingsNavItems.add(item);

        settingsSection = vbox();
        settingsSection.addView(pageTitle(settingsSectionIcon + "  " + I18n.t(label)));
        settingsSection.setVisibility(View.GONE);
        settingsRows.addView(settingsSection, new LinearLayout.LayoutParams(MATCH, WRAP));
        settingsSections.add(settingsSection);
    }

    /** A tile of readings' part of Settings (Stream health, Device status): on or off, and its corner. */
    private void readingsSettings(String key, String name, String about, String position, String where, String corner,
                                  Runnable sync) {
        settingsPartIcon = icon(OPTION_ICONS, name); // their lists' titles, as in the options pop-up
        choice(key, name, about, ON_OFF, new String[]{"On", "Off"}, "off", sync);
        onlyWhile(choice(key + "Corner", position, where, StreamHealth.CORNERS, StreamHealth.CORNER_NAMES, corner, sync),
                () -> setting(key, "off").equals("on"));
    }

    /** A small heading inside a long Settings section. */
    private SettingsModel.Row subheader(String label) {
        String icon = icon(OPTION_ICONS, label); // Prime time: as elsewhere
        settingsPartIcon = icon.equals(NO_ICON) ? settingsSectionIcon : icon;
        SettingsModel.Row heading = settingsModel.heading(I18n.t(label));
        settingsSection.addView(sectionHeading(label, settingsSection.getChildCount() == 1));
        return heading;
    }

    private TextView sectionHeading(String label, boolean first) {
        TextView t = overline(label);
        t.setPadding(dp(6), first ? dp(2) : dp(14), 0, dp(6));
        return t;
    }

    /**
     * A card to read: titles, each with its text. Only to read, like Stats' lists (owner, 2026-12-26: "don't have
     * entries in sources and privacy selectable"): it never has the highlight, and ▲ ▼ scroll through it from the
     * section's last setting (moveSettingsFocus).
     */
    private void notes(String... titlesAndTexts) {
        String[] shown = new String[titlesAndTexts.length];
        for (int i = 0; i < shown.length; i++) shown[i] = I18n.t(titlesAndTexts[i]);
        notes(() -> shown);
    }

    /**
     * The same, for texts that can change (title, text, title, text…, always as many); the website reads them as
     * they are whenever it asks. @return what shows them again as they are now, writing only what changed
     */
    private Runnable notes(java.util.function.Supplier<String[]> titlesAndTexts) {
        LinearLayout card = cardRow();
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(PANEL, 0, 0));
        TextView[] views = new TextView[titlesAndTexts.get().length];
        for (int i = 0; i + 1 < views.length; i += 2) {
            TextView title = rowTitle(), about = text(SUB_SP, MUTED, false);
            title.setPadding(0, i == 0 ? 0 : dp(9), 0, dp(1));
            about.setLineSpacing(dp(1), 1);
            card.addView(views[i] = title);
            card.addView(views[i + 1] = about);
        }
        Runnable show = () -> {
            String[] now = titlesAndTexts.get();
            for (int i = 0; i < views.length; i++) if (views[i] != null) UiWrites.setIfChanged(views[i], now[i]);
        };
        show.run();
        settingsSection.addView(card, cardGap());
        settingsModel.notes(titlesAndTexts);
        return show;
    }

    /** The highlighted row of a pop-up's options and choices: a lighter slate in a thin ring. */
    private GradientDrawable highlight() {
        return round(Palette.FOCUS_FILL, Palette.FOCUS_EDGE, dp(1));
    }

    /** The highlighted row on the pages, in the menu and in every list of channels: ice fading into slate (Palette.GLOW). */
    private GradientDrawable glow() {
        GradientDrawable d = round(Palette.GLOW, Palette.GLOW_EDGE, dp(1));
        d.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
        d.setColors(new int[]{Palette.GLOW, Palette.GLOW_MID, Palette.GLOW_END});
        return d;
    }

    /** A row's words in this colour, lighter while it has the highlight, whose blue they would sink into. */
    private static ColorStateList rowColours(int color, int lit) {
        return new ColorStateList(new int[][]{{android.R.attr.state_selected}, {}}, new int[]{lit, color});
    }

    private static ColorStateList rowColours(int color) {
        return rowColours(color, color == VALUE ? Palette.GLOW_VALUE : Palette.GLOW_NOTE);
    }

    /** What a channel's row has at its right end (Channel.Row.badge): icons and quality in one thin outline. */
    private TextView rowBadge() {
        TextView b = text(SUB_SP, MUTED, true);
        b.setSingleLine(true);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setPadding(dp(7), dp(3), dp(7), dp(3));
        inRow(b);
        return b;
    }

    /** A badge in a row's look: its words and its outline can be read on the highlight too. */
    private void inRow(TextView badge) {
        badge.setTextColor(rowColours(MUTED, TEXT));
        StateListDrawable edge = new StateListDrawable();
        edge.addState(new int[]{android.R.attr.state_selected}, round(0, Palette.alpha(TEXT, 0x66), dp(1), BADGE_RADIUS));
        edge.addState(new int[]{}, round(0, PANEL_EDGE, dp(1), BADGE_RADIUS));
        badge.setBackground(edge);
    }

    /** The room a row's kind has in its badge at the least, its name's beside a badge, and what a row has besides the two: logo and paddings. */
    private static final int ROW_KIND_DP = 72, ROW_NAME_DP = 100, ROW_FIXED_DP = 10 + 70 + 13 + 10 + 12, ROW_WORDS_DP = 12;

    /** Gives a card row that takes the highlight its look (settingBackground) and lets it lift. */
    private void cardHighlight(View row) {
        row.setBackground(settingBackground());
        liftable.add(row);
    }

    /**
     * The background of a row that can be chosen, in Settings, Stats and the options: lit up while highlighted, as
     * a list's card row is under the list's highlight, and lifted ({@link #lift}).
     */
    private StateListDrawable settingBackground() {
        return litCard(android.R.attr.state_focused, glow());
    }

    /**
     * A card row's PANEL surface, lit up in the given state: focused for a row that takes the
     * focus itself, selected for a card row in a list. A list draws its highlight behind its rows (list()), where
     * a card's own surface would hide it, so a card in a list shows the highlight itself.
     * @param lit how it looks then: glow(), or highlight() in a pop-up
     */
    private StateListDrawable litCard(int state, Drawable lit) {
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{state}, lit);
        bg.addState(new int[]{}, round(PANEL, 0, 0));
        return bg;
    }

    private void selectSettingsSection(int index) {
        if (index < 0 || index >= settingsSections.size()) return;
        boolean other = index != settingsSectionIndex || settingsSections.get(index).getVisibility() != View.VISIBLE;
        settingsSectionIndex = index;
        if (other) {
            settingsFocusIndex = 0;
            settingsScroll.scrollTo(0, 0);
        }
        for (int i = 0; i < settingsSections.size(); i++) {
            settingsSections.get(i).setVisibility(i == index ? View.VISIBLE : View.GONE);
        }
        styleSettingsNav();
    }

    /** Whether Settings' sections are folded to a rail of their icons: in a section's settings. */
    private boolean settingsFolded;

    /**
     * Folds Settings' sections to a rail of their icons, as the left menu folds, or opens them out again with their
     * names (owner, 2026-12-26, and again 2026-12-29 after a day without): folded in a section's settings, which get
     * the room.
     */
    private void foldSettingsSide(boolean fold) {
        setWidth(settingsSideRoom, dp(fold ? RAIL_DP : leftOpenDp));
        if (fold == settingsFolded) return;
        settingsFolded = fold;
        setWidth(settingsSide, dp(fold ? RAIL_DP : leftOpenDp));
        showName(settingsTitle, !fold);
        settingsTitle.setGravity(fold ? Gravity.CENTER : Gravity.CENTER_VERTICAL);
        settingsTitle.setPadding(dp(fold ? LIST_SIDE : LIST_SIDE + MENU_ROW_SIDE), 0, dp(LIST_SIDE), dp(5));
        for (TextView item : settingsNavItems) {
            showName(item, !fold);
            item.setGravity(fold ? Gravity.CENTER : Gravity.CENTER_VERTICAL);
            settingsNavRow(item);
        }
    }

    /** A view's width; laid out again only when it is another one. */
    private static void setWidth(View v, int width) {
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp.width == width) return;
        lp.width = width;
        v.setLayoutParams(lp);
    }

    /** A row of Settings' section list: the left menu's height, and its padding, none in the rail (fitMenuRow). */
    private void settingsNavRow(TextView item) {
        menuRow(item, settingsFolded ? 0 : dp(MENU_ROW_SIDE));
    }

    /**
     * Settings' sections stand level with the left menu, so the icons of the two rails line up row by row (owner,
     * 2026-12-26): the first one beside the TV / Radio switch (owner, 2026-12-29), the others each beside an entry,
     * as far apart as the entries are. Over them, beside the logo, is Settings' title. Measured with
     * the menu folded, as it is whenever the sections are in sight.
     */
    private void alignSettingsNav() {
        if (settingsNavItems.isEmpty() || menuRowPx <= 0 || !leftCollapsed || leftList.getTop() <= 0) return;
        // The menu's first row starts a little inside its list: the room the list keeps for its highlight's ring.
        int entries = leftList.getTop() + leftList.getListPaddingTop() - leftPane.getPaddingTop();
        int first = modeTray.getTop() + (modeTray.getHeight() - menuRowPx) / 2 - leftPane.getPaddingTop(), under = Math.max(0, first - dp(MENU_HEAD_DP));
        if (settingsNav.getPaddingTop() != under) settingsNav.setPadding(settingsNav.getPaddingLeft(), under, settingsNav.getPaddingRight(), 0);
        LinearLayout.LayoutParams general = (LinearLayout.LayoutParams) settingsNavItems.get(0).getLayoutParams();
        int gap = Math.max(0, entries - first - menuRowPx);
        if (general.bottomMargin == gap) return;
        general.bottomMargin = gap;
        settingsNavItems.get(0).setLayoutParams(general);
    }

    /** The chosen section: filled while the list has focus, outlined while you're in its settings. */
    private void styleSettingsNav() {
        for (int i = 0; i < settingsNavItems.size(); i++) {
            // Like the left menu: the open section shaded, the highlighted one ringed (menuItemBackground).
            settingsNavItems.get(i).setActivated(i == settingsSectionIndex);
        }
    }

    /** The rows of the section that is showing, without hidden ones. */
    private List<View> sectionRows() {
        List<View> out = new ArrayList<>();
        if (settingsSections.isEmpty()) return out;
        LinearLayout section = settingsSections.get(settingsSectionIndex);
        for (View row : settingsFocusRows) if (row.getParent() == section && row.getVisibility() == View.VISIBLE) out.add(row);
        return out;
    }

    private View settingAt(int index) {
        List<View> rows = sectionRows();
        return index >= 0 && index < rows.size() ? rows.get(index) : null;
    }

    private void focusSettingsRow(int index) {
        List<View> rows = sectionRows();
        if (rows.isEmpty()) return;
        settingsFocusIndex = Math.max(0, Math.min(index, rows.size() - 1));
        View row = rows.get(settingsFocusIndex);
        row.requestFocus();
        styleSettingsNav();
        // Where ▲ and ▼ put it, once the sections have folded beside it: the page's own scrolling to the highlight overlooks
        // its padding, and cut the last setting off (owner, 2026-12-29).
        ViewTreeObserver seen = settingsScroll.getViewTreeObserver();
        seen.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                settingsScroll.getViewTreeObserver().removeOnPreDrawListener(this);
                if (row.isFocused()) {
                    settingsScroll.scrollTo(0, settingsScrollFor(row));
                    lift(row, true); // by its room now: wider, it grew past it, and its ring was cut off at both sides
                }
                return true;
            }
        });
    }

    /** How far Settings' page is scrolled with the highlight on this setting: in the middle; the first one at the top, the last one as far as the page goes. */
    private int settingsScrollFor(View row) {
        if (row == settingAt(0)) return 0;
        int room = settingsScroll.getHeight() - settingsScroll.getPaddingTop() - settingsScroll.getPaddingBottom();
        return Math.max(0, settingsY(row) - (room - row.getHeight()) / 2);
    }

    private TextView settingsKeys;

    /** Settings' keys: a section's settings, the list of sections (also before anything has the highlight), or the menu open over them. */
    private void showSettingsKeys(View f) {
        if (settingsKeys == null) return; // Settings isn't made yet
        List<String> h = new ArrayList<>();
        if (!menuKeys(f, h)) {
            if (f != null && f.getParent() != settingsNav && isInside(f, settingsOverlay)) {
                h.add(okOnSetting(f));
            }
        }
        showKeys(settingsKeys, KeyHints.row(h.toArray(new String[0])));
    }

    /**
     * What OK does on this setting where one might not expect it (owner, 2026-12-29: "remove it everywhere except when ok
     * does something you might not expect"): choices beside each other go to the next. Null on the others: a switch turns,
     * a list shows and a button does what it says.
     */
    private String okOnSetting(View row) {
        View value = row instanceof ViewGroup ? ((ViewGroup) row).getChildAt(((ViewGroup) row).getChildCount() - 1) : null;
        if (!(value instanceof TextView)) return null;
        CharSequence says = ((TextView) value).getText();
        return says instanceof Spanned && ((Spanned) says).getSpans(0, says.length(), ChoicesSpan.class).length > 0 ? I18n.t("OK  ·  next choice") : null;
    }

    /** The hints, when what the highlighted setting's value says has changed. */
    private void settingChanged(View row) {
        if (row.isFocused()) showSettingsKeys(row);
    }

    private void focusSettingsNav() {
        if (settingsNavItems.isEmpty()) return;
        settingsNavItems.get(settingsSectionIndex).requestFocus(); // the menu folds as the highlight arrives
    }

    /** Whether the highlight is in Settings' list of sections. */
    private boolean settingsNavHasFocus() {
        View f = getCurrentFocus();
        return f != null && f.getParent() == settingsNav;
    }

    private LinearLayout settingRow(TextView[] out) {
        LinearLayout row = cardRow();
        cardHighlight(row);
        row.setFocusable(true);
        TextView[] texts = rowTexts(row, MUTED);
        marquee(texts[0], false);
        marqueeRows.put(row, true);
        settingsSection.addView(row, cardGap());
        settingsFocusRows.add(row);
        out[0] = texts[0];
        out[1] = texts[1];
        out[2] = rowValue(row, VALUE);
        return row;
    }

    /**
     * Moves Settings focus explicitly by ±1 row and keeps it centered inside the ScrollView. What is only to read
     * (About's sources, privacy notice and license; owner, 2026-12-26) stands between two settings or after a
     * section's last: ▲ ▼ scroll on through it, as in Stats, with no row highlighted, until the setting beyond it, or
     * the one before it, is near, which then has the highlight. While reading, settingsFocusIndex is the setting above.
     */
    private void moveSettingsFocus(int delta) {
        List<View> rows = sectionRows();
        if (rows.isEmpty()) return;
        View cur = getCurrentFocus();
        boolean reading = cur == settingsScroll;
        int idx = rows.indexOf(cur);
        if (idx < 0) idx = Math.max(0, Math.min(settingsFocusIndex, rows.size() - 1));
        int step = dp(140), at = settingsScroll.getScrollY();
        // The room for the rows: the page's own padding isn't part of it, which canScrollVertically overlooks.
        int vh = settingsScroll.getHeight() - settingsScroll.getPaddingTop() - settingsScroll.getPaddingBottom();
        int next = reading && delta < 0 ? idx : idx + delta;
        View target = next >= 0 && next < rows.size() ? rows.get(next) : null;
        boolean read;
        if (target == null) read = reading || delta > 0;
        else if (reading) read = delta > 0 ? settingsY(target) + target.getHeight() > at + vh + step : settingsY(target) + target.getHeight() < at - step;
        else read = Math.abs(settingsY(target) - settingsY(rows.get(idx))) > vh; // a page to read between the two
        if (read) {
            int end = Math.max(0, settingsScroll.getChildAt(0).getHeight() - vh);
            if (delta > 0 ? at >= end : at <= 0) return; // nothing more to read that way
            if (!reading) {
                settingsFocusIndex = delta > 0 ? idx : next;
                settingsScroll.requestFocus();
            }
            settingsScroll.smoothScrollBy(0, delta * step);
            return;
        }
        settingsFocusIndex = target == null ? idx : next;
        View row = rows.get(settingsFocusIndex);
        row.requestFocus();
        settingsScroll.smoothScrollTo(0, settingsScrollFor(row));
    }

    /** How far down Settings' page a row starts. */
    private int settingsY(View row) {
        int y = row.getTop();
        for (android.view.ViewParent p = row.getParent(); p instanceof View && p != settingsScroll; p = p.getParent()) {
            y += ((View) p).getTop();
        }
        return y;
    }

    private static boolean isOk(int code) {
        return code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
                || code == KeyEvent.KEYCODE_NUMPAD_ENTER;
    }

    /**
     * A setting with a fixed set of values. With two, always "on" and "off", it is a switch that OK flips; with more, OK opens a list of
     * them all, as in Rewind. ← and → never change anything.
     */
    private SettingsModel.Row choice(String key, String title, String desc, String[] values, String[] labels, String def,
                        Runnable onChange) {
        return choice(key, title, desc, values, labels, () -> def, onChange);
    }

    /** @param def what counts until someone chooses: it can change meanwhile */
    private SettingsModel.Row choice(String key, String title, String desc, String[] values, String[] labels,
                        java.util.function.Supplier<String> def, Runnable onChange) {
        TextView[] t = new TextView[3];
        LinearLayout row = settingRow(t);
        t[0].setText(I18n.t(title));
        java.util.function.Supplier<String> about = () -> I18n.t(key.equals("startMode") && startsWhereLeft()
                ? "Opens everything as you left it" : desc);
        String[] beside = besideEachOther(t[2], key, labels);
        boolean list = values.length > 2 && beside == null;
        String popup = popupTitle(title, settingsPartIcon); // its list's title, with the icon of where it is
        Runnable refresh = () -> {
            UiWrites.setIfChanged(t[1], about.get());
            int i = Arrays.asList(values).indexOf(setting(key, def.get()));
            String label = choiceLabel(labels[Math.max(i, 0)]);
            UiWrites.setIfChanged(t[2], list ? label + "  ›" : beside != null ? ChoicesSpan.of(I18n.t(labels[Math.max(i, 0)]), beside, Math.max(i, 0))
                    : SwitchSpan.of(label, values[Math.max(i, 0)].equals("on")));
            settingChanged(row);
        };
        refresh.run();
        settingsRefreshers.add(refresh);
        java.util.function.Consumer<String> set = val -> {
            prefs.edit().putString("set_" + key, val).apply();
            refresh.run();
            showDependentRows();
            if (onChange != null) onChange.run();
            optionsFollow(key);
        };
        java.util.function.Supplier<String> now = () -> Arrays.asList(values).contains(setting(key, def.get())) ? setting(key, def.get()) : def.get();
        // On the TV a choice has its icon in front; the website's list is the browser's own, of names alone.
        java.util.function.Function<Boolean, List<String[]>> items = icons -> {
            List<String[]> out = new ArrayList<>();
            for (int i = 0; i < values.length; i++) {
                String l = I18n.t(labels[i]);
                out.add(new String[]{values[i], icons ? choiceLabel(labels[i]) : l, l});
            }
            return out;
        };
        SettingsModel.Row model = settingsModel.row(key, I18n.t(title), about).choices(() -> items.apply(false), now, set);
        if (beside != null && !key.endsWith("Corner")) model.beside(); // there the corners have only their names, too long for it
        row.setOnKeyListener((v, code, ev) -> {
            if (code == KeyEvent.KEYCODE_DPAD_RIGHT) return true; // nor does ◀: see dispatchKeyEvent
            if (!isOk(code)) return false;
            if (ev.getAction() != KeyEvent.ACTION_DOWN || ev.getRepeatCount() > 0) return true;
            if (list) {
                showListPicker(popup, items.apply(true), 0, now.get(), val -> {
                    if (!val.equals(now.get())) set.accept(val);
                }, row);
            } else { // the next one: of two, the other
                set.accept(values[(Math.max(Arrays.asList(values).indexOf(now.get()), 0) + 1) % values.length]);
            }
            return true;
        });
        actionRow = row;
        return model;
    }

    /**
     * The settings whose choices all show beside each other, OK going to the next (owner, 2026-12-29): few and short, and
     * nothing is lost or loaded again by passing one on the way. (Recently played and the logs to keep delete what is over
     * the number chosen: those stay lists.)
     */
    private static final java.util.Set<String> BESIDE_EACH_OTHER = new java.util.HashSet<>(Arrays.asList(
            "captions", CaptionChoice.SIZE.key, CaptionChoice.POSITION.key, "infoSecs", "healthCorner", "deviceCorner"));
    /** The most room they take; wider in the menu's language, the setting has a list as others do. */
    private static final int CHOICES_MAX_DP = 330;

    /** What to show beside each other for this setting, corners as their icons; null when it has a list or a switch. */
    private String[] besideEachOther(TextView value, String key, String[] labels) {
        if (!BESIDE_EACH_OTHER.contains(key)) return null;
        String[] out = new String[labels.length];
        for (int i = 0; i < out.length; i++) out[i] = key.endsWith("Corner") ? icon(CHOICE_ICONS, labels[i]) : I18n.t(labels[i]);
        return ChoicesSpan.width(value.getPaint(), out) <= dp(CHOICES_MAX_DP) ? out : null;
    }

    /** The settings that depend on another one, and whether that one is on. */
    private final Map<View, java.util.function.Supplier<Boolean>> dependentRows = new java.util.LinkedHashMap<>();

    /**
     * The setting just made is only there while the one it depends on is on (owner, 2026-12-29: "have expand and
     * collapse settings that rely on each other"), here and on the website; the options pop-up's rows do the same.
     */
    private void onlyWhile(SettingsModel.Row setting, java.util.function.Supplier<Boolean> on) {
        setting.onlyWhile(on);
        dependentRows.put(actionRow, on);
    }

    /** The nearest setting above this one that stays: others that depend on the same one go with it. */
    private View settingThatStays(View row) {
        int i = settingsFocusRows.indexOf(row);
        while (i > 0 && dependentRows.containsKey(settingsFocusRows.get(i)) && !dependentRows.get(settingsFocusRows.get(i)).get()) i--;
        return settingsFocusRows.get(Math.max(0, i));
    }

    /**
     * A setting is about to go (the one it depends on was turned off on the website): its choices close, and the
     * highlight goes to the setting above it; at once, or when the pop-up that is over it now closes.
     */
    private void leaveSetting(View row) {
        View above = settingThatStays(row);
        View on = getCurrentFocus();
        boolean choices = row == listPickerReturn && listPickerShowing(), covered = updatePopupShowing() || syncQuestionShowing();
        if (updatePopupShowing() && (choices || focusBeforePopup == row)) focusBeforePopup = above;
        if (syncQuestionShowing() && (choices || focusBeforeSync == row)) focusBeforeSync = above;
        if (choices) {
            listPickerReturn = above;
            hideListPicker();
            if (covered && on != null) on.requestFocus();
        }
        if (row.hasFocus()) above.requestFocus();
    }

    /** Brings the settings that depend on another one in or out of sight, as that one is now. */
    private void showDependentRows() {
        View at = settingAt(settingsFocusIndex);
        for (Map.Entry<View, java.util.function.Supplier<Boolean>> e : dependentRows.entrySet()) {
            View row = e.getKey();
            boolean show = e.getValue().get();
            if (!show && row.getVisibility() == View.VISIBLE) leaveSetting(row);
            setVisible(row, show);
        }
        showWebsiteCode();
        if (at != null && at != settingAt(settingsFocusIndex)) settingsFocusIndex = Math.max(0, sectionRows().indexOf(settingThatStays(at)));
    }

    /** A text with what is between ** and ** in bold; one without comes back as it is. */
    static CharSequence bold(String text) {
        String[] parts = text.split("\\*\\*", -1);
        if (parts.length == 1) return text;
        android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i % 2 == 0) b.append(parts[i]);
            else b.append(parts[i], new android.text.style.StyleSpan(Typeface.BOLD), 0);
        }
        return b;
    }

    /** On or Off, as every setting shows it. */
    private static CharSequence onOff(boolean on) {
        return SwitchSpan.of(I18n.t(on ? "On" : "Off"), on);
    }

    /** A button-like row: OK runs the action. */
    private SettingsModel.Row action(String title, java.util.function.Supplier<String> desc, java.util.function.Supplier<? extends CharSequence> value,
                        Runnable run, Runnable onLeave) {
        TextView[] t = new TextView[3];
        LinearLayout row = settingRow(t);
        t[0].setText(I18n.t(title));
        Runnable refresh = () -> {
            UiWrites.setIfChanged(t[1], bold(desc.get()));
            UiWrites.setIfChanged(t[2], value.get());
        };
        refresh.run();
        settingsRefreshers.add(refresh);
        row.setOnFocusChangeListener((v, has) -> {
            if (!has) {
                onLeave.run();
                refresh.run();
            }
        });
        row.setOnKeyListener((v, code, ev) -> {
            if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) return true;
            if (!isOk(code)) return false;
            if (ev.getAction() == KeyEvent.ACTION_DOWN && ev.getRepeatCount() == 0) {
                run.run();
                refresh.run();
            }
            return true;
        });
        actionRow = row;
        actionRefresh = refresh;
        return settingsModel.action(title, I18n.t(title), desc, () -> value.get().toString(), run);
    }

    /** The row the last call to choice() or action() made, and what brings the texts of the last action() up to date. */
    private View actionRow;
    private Runnable actionRefresh;

    /** Another number of logs to keep: the rows that delete them say how many there are now. */
    private void keepLogs() {
        Diagnostics.keep(prefs);
        showSettingsAsTheyAre();
    }

    /** There are more or fewer logs than Settings says, here (when open) and on the website. */
    private void showLogCounts() {
        site.revisions.settingsChanged();
        if (settingsShowing()) showSettingsAsTheyAre();
    }

    private final Runnable logsCounted = () -> postUi(this::showLogCounts);

    /** Deletes the session logs, or the crash reports (owner, 2026-12-29). On the website too, whose Diagnostics page also has a button for each. */
    private void clearLogsAction(boolean sessions) {
        clearAction(sessions ? "Delete session logs" : "Delete crash reports", "Clear",
                () -> I18n.t(sessions ? "Session logs" : "Crash reports") + " (" + Diagnostics.count(sessions) + ")",
                () -> Diagnostics.count(sessions) > 0, () -> Diagnostics.clearLater(sessions, gone -> postUi(() ->
                        toast(I18n.t(!gone ? "Couldn't delete the files" : sessions ? "Session logs deleted" : "Crash reports deleted")))),
                this::showSettingsAsTheyAre) // how many there are now follows by logsCounted
                .works(() -> Diagnostics.clear(sessions));
    }

    /** A row that clears something after a second press. */
    private void clearAction(String title, java.util.function.Supplier<String> desc, java.util.function.Supplier<Boolean> available, Runnable clear) {
        clearAction(title, "Clear", desc, available, clear);
    }

    /** @param verb what pressing it does, shown at the row's end ("Clear", "Restore") */
    private SettingsModel.Row clearAction(String title, String verb, java.util.function.Supplier<String> desc, java.util.function.Supplier<Boolean> available, Runnable clear) {
        return clearAction(title, verb, desc, available, clear, this::refreshSettingsRows);
    }

    /** @param after brings the rows up to date */
    private SettingsModel.Row clearAction(String title, String verb, java.util.function.Supplier<String> desc, java.util.function.Supplier<Boolean> available, Runnable clear, Runnable after) {
        final int[] presses = {0};
        // Other rows can tell of what was cleared (Restore failed streams, after Clear stats): all are brought up to date.
        Runnable cleared = () -> {
            clear.run();
            after.run();
        };
        return action(title, desc, () -> presses[0] == 1 ? I18n.t("Press OK again") : available.get() ? I18n.t(verb) : "", () -> {
            if (!available.get() || ++presses[0] < 2) return;
            presses[0] = 0;
            cleared.run();
        }, () -> presses[0] = 0).clears(available, cleared);
    }

    /** A full-page list to choose one value from: Settings rows with several choices, the browse language. */
    private FrameLayout listPickerOverlay;
    /** The list's title, a note under it where there is something to say, and its keys along the bottom. */
    private TextView listPickerTitle, listPickerSays, listPickerHint;
    private LinearLayout listPickerPanel;
    /** The list's looks as a pop-up and as a page, made once. */
    private Drawable listPickerCard, listPickerScrim, listPickerPage, listPickerBeside;
    /** Leading rows that aren't in alphabetical order (Any, All countries…): ← → letter jumps skip them. */
    private int listPickerFixed;
    private String listPickerCurrent;
    private java.util.function.Consumer<String> listPickerPick;
    /** Hold OK on a row, when the list offers it (set just before showing the list). */
    private java.util.function.Consumer<String> listPickerLongPick;
    /** The row of the list that Hold OK does nothing more for than OK does, or null. */
    private String listPickerNoHold;
    /** What Hold OK does in the list of choices, as its keys say it (null: remove). */
    private String listPickerHoldKey;
    /** A line above the rows, instead of the key hints (set just before showing the list). */
    private CharSequence listPickerNote;
    private boolean listPickerPopup; // the open list is a pop-up, not a page
    /** Start on the current row without marking it ✓ (set just before showing the list): the stream question. */
    private boolean listPickerUnmarked;
    /** The list open is the Groups page's list of groups, as a page: the left menu is beside it, and BACK opens it (owner, 2026-12-19). */
    private boolean listPickerMenu;
    /** Runs when the list closes, by choice or BACK (set just after showing it). */
    private Runnable listPickerOnHide;
    /** Rows with less room over and under their words: a pop-up of settings, which are all in sight at once. */
    private boolean listPickerLow;
    /** As many as either kind of details has: their list is a pop-up, a longer one a page. */
    private static final int SWITCHES_IN_POPUP = 9;
    /** What a row has at its end, when each row of the list is a setting of its own: OK turns it and the list stays (set just before showing it). */
    private java.util.function.Function<String, CharSequence> listPickerSwitch;
    /**
     * What BACK shows in place of this list, when it was opened from another one: a stream's groups go back to the
     * channel's streams (owner, 2026-12-28). A choice made in the list closes it for good, as ever.
     */
    private Runnable listPickerBack;
    /** Goes up each time a list opens, so slow work can tell whether its list is still the one showing. */
    private int listPickerSerial;
    private View listPickerReturn;
    private ListView listPickerList;
    private final List<String[]> listPickerItems = new ArrayList<>();
    private BaseAdapter listPickerAdapter;

    private void buildListPicker() {
        listPickerOverlay = new Page();
        listPickerOverlay.setVisibility(View.GONE);
        listPickerPage = pageBackground();
        listPickerBeside = new SidePanel(BG, 0, 0, 0, dp(SHADE_DP)); // beside the folded menu, in its shadow
        listPickerScrim = new ColorDrawable(SCRIM);
        LinearLayout col = vbox();
        listPickerPanel = col;
        listPickerCard = panel(col, PANEL_OPAQUE).getBackground();
        TextView[] heading = titleBlock(col, "", "", false); // a pop-up's title while it shows as one
        listPickerTitle = marquee(heading[0], false);
        listPickerTitle.setPadding(0, 0, 0, dp(POPUP_HEAD_DP - 8)); // with the list's own room over its first row, as under every pop-up's title
        listPickerSays = heading[1];
        buildSample(col);

        listPickerList = list();
        listPickerList.setChoiceMode(ListView.CHOICE_MODE_NONE);
        listPickerList.setDividerHeight(dp(4)); // the gap between card rows
        // Its rows light up themselves (litCard): no second highlight behind them.
        listPickerList.setSelector(new ColorDrawable(Color.TRANSPARENT));
        fadeEdges(listPickerList, 40);
        listPickerList.setClipToPadding(true);
        listPickerAdapter = new BaseAdapter() {
            @Override public int getCount() { return listPickerItems.size(); }
            @Override public Object getItem(int i) { return listPickerItems.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override
            public View getView(int pos, View convert, ViewGroup parent) {
                LinearLayout row;
                TextView label, check, count;
                if (convert == null) {
                    row = cardRow();
                    row.setBackground(litCard(android.R.attr.state_selected, highlight()));
                    label = marquee(rowTitle(), false);
                    check = checkMark();
                    count = countText(); // as beside a title, at the row's right end (owner, 2026-12-30)
                    inRow(count);
                    row.addView(label, new LinearLayout.LayoutParams(0, WRAP, 1));
                    row.addView(check);
                    row.addView(count, countPlace());
                    row.setTag(new TextView[]{label, check, count});
                } else {
                    row = (LinearLayout) convert;
                    TextView[] views = (TextView[]) row.getTag();
                    label = views[0];
                    check = views[1];
                    count = views[2];
                }
                int room = dp(listPickerLow ? 3 : CARD_ROOM_DP);
                if (row.getPaddingTop() != room) row.setPadding(row.getPaddingLeft(), room, row.getPaddingRight(), room);
                String[] item = listPickerItems.get(pos);
                UiWrites.setIfChanged(label, item[1]);
                boolean active = item[0].equals(listPickerCurrent);
                UiWrites.setIfChanged(check, listPickerSwitch != null ? listPickerSwitch.apply(item[0]) : active ? "✓" : "");
                showCount(count, item.length > 3 ? countInWords(item[3], listPickerRadio) : "");
                return row;
            }
        };
        listPickerList.setAdapter(listPickerAdapter);
        listPickerList.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= listPickerItems.size()) return;
            java.util.function.Consumer<String> pick = listPickerPick;
            String val = listPickerItems.get(position)[0];
            if (listPickerSwitch != null) {
                pick.accept(val);
                return;
            }
            // Settings rows show the new value at once; elsewhere they are read again when Settings opens. The
            // companion website hears of what changed from the preferences themselves, or from the sleep timer.
            boolean fromSettings = settingsShowing();
            hideListPicker();
            if (pick != null) pick.accept(val);
            if (fromSettings) showSettingsAsTheyAre();
        });
        listPickerList.setOnItemLongClickListener((parent, view, position, id) -> holdChoice(position));
        col.addView(listPickerList, new LinearLayout.LayoutParams(MATCH, 0, 1));
        listPickerHint = hintText();
        col.addView(listPickerHint, keysBox(listPickerHint, 10, 0));
        noteClearOf(listPickerHint);
        listPickerOverlay.addView(col);
        root.addView(listPickerOverlay, new FrameLayout.LayoutParams(MATCH, MATCH));
    }

    /** Whether holding OK does something on this row of the open list; else it is a press, when it is let go. */
    private boolean holdsChoice(int row) {
        return row >= 0 && row < listPickerItems.size()
                && (listPickerSwitch != null || listPickerLongPick != null && !listPickerItems.get(row)[0].equals(listPickerNoHold));
    }

    private boolean holdChoice(int row) {
        if (!holdsChoice(row)) return false;
        if (listPickerSwitch != null) {
            startDetailMove(row);
            return true;
        }
        java.util.function.Consumer<String> hold = listPickerLongPick;
        String val = listPickerItems.get(row)[0];
        hideListPicker();
        hold.accept(val);
        return true;
    }

    /** The list's keys, and the note under its title; written only when they change. */
    private void showListPickerKeys(boolean letters, CharSequence note, boolean popup) {
        String hold = listPickerSwitch != null ? I18n.t("Hold OK  ·  move up or down") : listPickerLongPick == null ? null : listPickerHoldKey != null ? listPickerHoldKey : I18n.t("Hold OK  ·  remove");
        CharSequence keys = KeyHints.row(!letters ? null : I18n.t("◀ ▶ or Hold ▲ ▼  jump by letter"),
                hold);
        UiWrites.setIfChanged(listPickerHint, keys);
        // Nothing to tell of: a pop-up has no box; a page keeps its place, where the updating note goes over it.
        int box = keys.length() > 0 ? View.VISIBLE : popup || !KeyHints.shown ? View.GONE : View.INVISIBLE;
        if (listPickerHint.getVisibility() != box) listPickerHint.setVisibility(box);
        UiWrites.setIfChanged(listPickerSays, note == null ? "" : note);
        show(listPickerSays, note != null);
    }

    /** Focus the active filter without adding a check mark beside it. */
    private void showFilterPicker(String title, List<String[]> items, int fixed, String current,
                                  java.util.function.Consumer<String> pick, View returnTo) {
        listPickerUnmarked = true;
        showListPicker(title, items, fixed, current, pick, returnTo);
    }

    /**
     * The country filter's list, alike everywhere: All countries, the TV's own, then each country. No prime time icon on its entries
     * (owner, 2026-12-26; they had it since 2026-12-19), nor on a country's row in a list: the pill and the globe show it.
     */
    private void showCountryPicker(List<String[]> items, String current, java.util.function.Consumer<String> pick, View returnTo) {
        withDeviceCountry(items, deviceCountry());
        String device = ofDeviceCountry(items);
        showFilterPicker("🌍  " + I18n.t("Country"), items, countriesFrom(items),
                current == null ? "*" : current.equals(device) ? DEVICE_COUNTRY : current,
                // By the rows as they are then: the Guide's can get the TV's own while they are open (review of 2026-12-31).
                val -> pick.accept(val.equals(DEVICE_COUNTRY) ? ofDeviceCountry(listPickerItems) : val), returnTo);
    }

    /** The value of the row for the TV's own country: its own, as the country has a row among the others too. */
    static final String DEVICE_COUNTRY = "device";

    /**
     * Puts the TV's own country right after All countries, as the languages have Device language (owner, 2026-12-31):
     * the same choice as the country's own row, with its number, and only there while the filters leave it something: that
     * row stays with 0 while it is the one chosen, this one doesn't. Without a number the directory can't tell, and it stays.
     *
     * @param device the TV's country as Android has it ("GB", where the TV lists say "UK")
     */
    static void withDeviceCountry(List<String[]> items, String device) {
        if (device.isEmpty()) return; // the TV doesn't tell: no such row, and never a country without a code
        for (int i = 1; i < items.size(); i++) {
            String[] c = items.get(i);
            if (!Util.isoCode(c[0]).equals(Util.isoCode(device))) continue;
            if (c[3].equals("0")) return;
            items.add(1, new String[]{DEVICE_COUNTRY, Util.flag(c[0]) + "  " + I18n.t("Device country") + Channel.KINDS + c[2], "", c[3], c[0]});
            return;
        }
    }

    /** The value of the country that the TV's own row stands for, which that row has last; null without such a row. */
    static String ofDeviceCountry(List<String[]> items) {
        return countriesFrom(items) == 2 ? items.get(1)[4] : null;
    }

    /** Where the countries from A to Z start in the list. */
    static int countriesFrom(List<String[]> items) {
        return items.size() > 1 && items.get(1)[0].equals(DEVICE_COUNTRY) ? 2 : 1;
    }

    /** A choice's count as its row shows it; nothing where the directory can't tell. */
    private static String known(int count) {
        return count > 0 ? String.valueOf(count) : "";
    }

    /** A choice's count with what it is of: "19 channels" (owner, 2026-12-31); what isn't a number ("In this group") as it is. */
    static String countInWords(String count, boolean radio) {
        return count.isEmpty() || !Character.isDigit(count.charAt(0)) ? count : I18n.count(Integer.parseInt(count), radio);
    }

    /** The list of choices counts stations, not channels. */
    private boolean listPickerRadio;

    private boolean listPickerShowing() {
        return listPickerOverlay != null && listPickerOverlay.getVisibility() == View.VISIBLE;
    }

    /**
     * Opens the list selector.
     *
     * @param items {value, label, name used for ← → letter jumps} and, for a filter or a group, how many it lists
     * @param fixed leading items outside the alphabetical order
     * @param returnTo focused again when the list closes
     */
    private void showListPicker(String title, List<String[]> items, int fixed, String current,
                                java.util.function.Consumer<String> pick, View returnTo) {
        showListPicker(title, items, fixed, current, pick, returnTo, false);
    }

    /** @param menu see {@link #listPickerMenu} */
    private void showListPicker(String title, List<String[]> items, int fixed, String current,
                                java.util.function.Consumer<String> pick, View returnTo, boolean menu) {
        giveUpJumps();
        // A few choices show as a pop-up over the screen; a long list gets the whole page.
        boolean popup = items.size() <= (listPickerSwitch != null ? SWITCHES_IN_POPUP : 8) && !(guideShowing() && checkingGuides);
        listPickerTitle.setText(title);
        listPickerLow = popup && listPickerSwitch != null;
        listPickerMenu = menu && !popup; // the menu never opens from a pop-up (owner, 2026-12-29)
        listPickerFixed = lettersFrom(items, fixed);
        listPickerPopup = popup;
        showListPickerKeys(listPickerFixed >= 0, listPickerNote, popup);
        listPickerNote = null;
        guidePicker = null;
        listPickerSerial++;
        choiceOk.reset(); // OK that went down on the list before isn't a press on this one
        listPickerItems.clear();
        listPickerItems.addAll(items);
        listPickerRadio = splitPickerShowing() ? splitPickerRadio : radioMode && !guideShowing();
        listPickerCurrent = listPickerUnmarked ? null : current;
        listPickerUnmarked = false;
        listPickerPick = pick;
        listPickerReturn = returnTo;
        listPickerOverlay.setBackground(popup ? listPickerScrim : menu ? listPickerBeside : listPickerPage);
        FrameLayout.LayoutParams place = menu && !popup ? besideTheRail() : new FrameLayout.LayoutParams(MATCH, MATCH);
        if (((FrameLayout.LayoutParams) listPickerOverlay.getLayoutParams()).leftMargin != place.leftMargin) listPickerOverlay.setLayoutParams(place);
        listPickerTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, popup ? POPUP_TITLE_SP : TITLE_SP);
        if (popup) {
            listPickerPanel.setBackground(listPickerCard);
            panelRoom(listPickerPanel); // the same room under its last row as any panel's
            listPickerList.setPadding(0, dp(8), 0, 0);
        } else {
            listPickerPanel.setBackground(null);
            listPickerPanel.setPadding(0, dp(24), 0, 0); // where every page's title starts
            listPickerList.setPadding(0, dp(8), 0, dp(20)); // room below the last row, clear of the edge's fade
        }
        listPickerPanel.setLayoutParams(new FrameLayout.LayoutParams(dp(620), popup ? WRAP : MATCH,
                popup ? Gravity.CENTER : Gravity.CENTER_HORIZONTAL));
        listPickerList.setLayoutParams(new LinearLayout.LayoutParams(MATCH, popup ? WRAP : 0, 1)); // a pop-up's gives way to the keys under it when the screen is too low
        LinearLayout.LayoutParams keys = (LinearLayout.LayoutParams) listPickerHint.getLayoutParams();
        keys.bottomMargin = popup ? 0 : dp(24); // a page's keys are where every page's are
        listPickerHint.setLayoutParams(keys);
        listPickerAdapter.notifyDataSetChanged();
        int sel = 0;
        for (int i = 0; i < items.size(); i++) if (items.get(i)[0].equals(current)) sel = i;
        listPickerOverlay.setVisibility(View.VISIBLE);
        toFront(listPickerOverlay); // also opens from the channel pop-up, over full screen
        listPickerList.setSelectionFromTop(sel, dp(120));
        listPickerList.requestFocus();
    }

    /**
     * Closes what is in front and puts the highlight back on the view it came from, before anything is hidden: Android
     * would put it on the first view of the screen meanwhile, which in Settings opens the first section, and in the
     * browse screen the menu.
     */
    private void closeBackTo(View overlay, View from) {
        for (SearchPill pill : new SearchPill[]{browsePill, pickerPill, guidePill}) if (pill != null && from == pill.box) pill.open(true);
        if (from != null) from.requestFocus();
        overlay.setVisibility(View.GONE);
        if (from != null && !from.hasFocus()) from.requestFocus();
        offerUpdateSoon(0); // one that waited for this pop-up
    }

    private void hideListPicker() {
        closeBackTo(listPickerOverlay, listPickerReturn);
        guidePicker = null;
        listPickerPick = null;
        listPickerSwitch = null;
        listPickerLongPick = null;
        listPickerNoHold = null;
        listPickerHoldKey = null;
        listPickerReturn = null;
        listPickerBack = null;
        Runnable onHide = listPickerOnHide;
        listPickerOnHide = null;
        if (onHide != null) onHide.run();
        refillOldOptions();
    }

    /** ← / → inside a list of choices: the start of the previous or next letter. */
    private void listPickerJumpLetter(int dir) {
        if (listPickerFixed < 0) return;
        LetterJump.Index l = listPickerLetters();
        jumpToLetter(listPickerList, l, l.step(Math.max(0, listPickerList.getSelectedItemPosition()), dir));
    }

    private LetterJump.Index listPickerLetters() {
        return letterIndex(listPickerList, listPickerItems.size(), listPickerFixed, i -> listPickerItems.get(i)[2]);
    }

    // ------------------------------------------------------------------ holding ▲ ▼ jumps by letter

    private final LetterJump letterHold = new LetterJump();
    /** Each list's letters, read on its first jump and dropped when its rows change. */
    private final Map<ListView, LetterJump.Index> letterIndexes = new HashMap<>();
    private TextView letterBadge;
    private final Runnable hideLetterBadge = () -> {
        if (letterBadge != null) letterBadge.setVisibility(View.GONE);
    };

    private LetterJump.Index letterIndex(ListView list, int n, int floor, IntFunction<String> name) {
        LetterJump.Index l = letterIndexes.get(list);
        if (l != null && l.size() == n) return l;
        if (!letterIndexes.containsKey(list)) {
            DataSetObserver changed = new DataSetObserver() {
                @Override public void onChanged() { letterIndexes.put(list, null); }
                @Override public void onInvalidated() { letterIndexes.put(list, null); }
            };
            list.getAdapter().registerDataSetObserver(changed);
        }
        l = new LetterJump.Index(n, floor, name);
        letterIndexes.put(list, l);
        return l;
    }

    /** ▲ or ▼ in a list of folders above channels: see {@link #holdLetterKey(KeyEvent, ListView, java.util.function.Supplier, int)}. */
    private boolean holdLetterKey(KeyEvent e, ListView list, List<Group> folders, List<Channel> channels) {
        return holdLetterKey(e, list, !jumpsByLetter(list) ? null : () -> channelLetters(list, folders, channels), folders.size() + channels.size());
    }

    /** The letters of a list of folders above channels. */
    private LetterJump.Index channelLetters(ListView list, List<Group> folders, List<Channel> channels) {
        int floor = folders.size();
        return letterIndex(list, floor + channels.size(), floor, i -> i >= floor && i - floor < channels.size() ? channels.get(i - floor).name : null);
    }

    /**
     * Only a list from A to Z jumps by letter (owner, 2026-12-17). In the others a held key moves row by row: Popular
     * worldwide goes by listeners, Recent and Recently added from the newest to the oldest, and a group keeps its own order.
     */
    private boolean jumpsByLetter(ListView list) {
        if (list == channelList && addedIn[0] != null || list == splitPickerList && addedIn[1] != null) return false;
        if (list == splitPickerList) return splitPickerTab == TAB_BROWSE || groupListed(true) && groupFromAToZ[1];
        return list != channelList || !popularList() && !recentList() && (!onGroupPage() || groupFromAToZ[0]);
    }

    /**
     * Where the names to jump through start in a list of choices, or -1: a short list, one that isn't from A to Z,
     * or one with a single letter (the times of a 24-hour clock), where a jump would go straight to its end.
     */
    static int lettersFrom(List<String[]> items, int fixed) {
        if (items.size() - fixed <= 12) return -1;
        for (int i = fixed + 1; i < items.size(); i++) if (I18n.compare(items.get(i - 1)[2], items.get(i)[2]) > 0) return -1;
        return LetterJump.letter(items.get(fixed)[2]) == LetterJump.letter(items.get(items.size() - 1)[2]) ? -1 : fixed;
    }

    /**
     * ▲ or ▼ in a list: once held for a moment, a letter at a time in A–Z order (see {@link LetterJump}). A held
     * key stops at the ends of the list instead of leaving it. True when handled here, false when the list moves
     * a row itself. The letters are only read when the first jump comes; without them (null) a held key only
     * moves rows.
     */
    private boolean holdLetterKey(KeyEvent e, ListView list, java.util.function.Supplier<LetterJump.Index> letters, int n) {
        int k = e.getKeyCode();
        if (e.getAction() != KeyEvent.ACTION_DOWN || (k != KeyEvent.KEYCODE_DPAD_UP && k != KeyEvent.KEYCODE_DPAD_DOWN)) return false;
        int dir = k == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1, at = list.getSelectedItemPosition();
        // A held key stays in the list: it never runs on into the filters above it.
        boolean end = dir < 0 ? at <= 0 : at >= n - 1;
        int act = letters == null ? LetterJump.MOVE : letterHold.key(e.getDownTime(), e.getEventTime(), e.getRepeatCount());
        if (act == LetterJump.MOVE) return e.getRepeatCount() > 0 && end;
        if (act == LetterJump.STEP) stepLetter(list, letters.get(), at, dir);
        return true;
    }

    private void stepLetter(ListView list, LetterJump.Index l, int at, int dir) {
        AllList all = partOfAll(list);
        if (all == null) jumpToLetter(list, l, l.step(at, dir));
        else stepInAll(all, list, l, at, dir);
    }

    /**
     * ◀ or ▶ in a list. ◀ pressed opens the menu beside it, and held goes to its filters or its group's row from however far
     * down, from where ▼ comes back to the same row; ▶ pressed goes to full screen, to what plays in the preview, and held does
     * nothing (owner, 2026-12-30: "add the using left and right to enter/exit the menus, remove the letter jump for left and right
     * on lists", then "what if i re-added the right for fullscreen"). In the pop-up, which has no menu beside it, a
     * press goes to the tab before or after. A press counts as it is let go, so a hold never opens the menu first.
     */
    private void sideArrow(KeyEvent e, ListView list) {
        int act = listSides.key(e.getAction() == KeyEvent.ACTION_DOWN, e.getRepeatCount(), e.isLongPress());
        boolean pop = list == splitPickerList, right = e.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT;
        if (act == PressOrHold.HOLD) {
            if (right || !pop && browseBar.getVisibility() != View.VISIBLE) return;
            heldAway = e.getKeyCode();
            (pop ? pickerFilterTarget(splitPickerSearch) : browseFilterTarget()).requestFocus();
        } else if (act == PressOrHold.PRESS) {
            if (pop) selectSplitPickerTab(nextSplitPickerTab(splitPickerTab, right));
            else if (right) {
                if (!previewPlays()) return;
                enterFullscreen();
                rowKeptFor = current().key();
            }
            else backToMenu();
        }
    }

    /** ◀ where nothing is further left on a page: the menu beside it, on a new press only, so that a held ◀ stops there. */
    private void leftToMenu(KeyEvent e) {
        if (e.getAction() != KeyEvent.ACTION_DOWN || e.getRepeatCount() > 0) return;
        if (globeShowing() && globeFromStats) return; // Stats' own globe: Stats is what BACK goes to, and the menu is beside that
        heldAway = e.getKeyCode();
        backToMenu();
    }

    /** All the stations, when this list shows a part of them; null for any other list. */
    private AllList partOfAll(ListView list) {
        AllList all = list == channelList ? allLists[0] : list == splitPickerList ? allLists[1] : null;
        return all != null && all.from != null && (list != channelList || everyStation) ? all : null;
    }

    /** Once a held key has rested on a letter beyond what is loaded for this long, that letter's stations are loaded. */
    static final long JUMP_AFTER_MS = 350;
    private final Runnable[] jumpsToPlace = {() -> jumpToPlace(false), () -> jumpToPlace(true)};

    /**
     * A letter on in the list of all the stations, of which only parts are loaded (owner, 2026-12-28: "see if the
     * letter jump can work smoothly for radio when all stations are present"; it loaded every part on the way, a
     * minute and more to the end). Within what is loaded it goes to the letter's row as in any list. Beyond that only
     * the letter shows, and a held key goes on through A to Z at its own pace; where it comes to rest, that letter's
     * part of the directory is loaded and takes the list's place ({@link #jumpToPlace}).
     */
    private void stepInAll(AllList all, ListView list, LetterJump.Index l, int at, int dir) {
        char to;
        if (all.pending != LetterJump.NONE) {
            to = LetterJump.next(all.pending, dir);
            if (to == LetterJump.NONE) return; // the end of A to Z: it stays on the letter it has
        } else {
            int step = l.stepInPart(at, dir, all.from.before(), all.more());
            to = LetterJump.beyond(step);
            if (to == LetterJump.NONE) {
                jumpToLetter(list, l, step);
                return;
            }
        }
        all.pending = to;
        all.jump++; // the stations of a letter gone past, still on their way, are no longer wanted
        showLetter(list, to, false); // until its stations are there
        Runnable jump = jumpsToPlace[all == allLists[1] ? 1 : 0];
        ui.removeCallbacks(jump);
        ui.postDelayed(jump, JUMP_AFTER_MS);
    }

    /** Loads the part of all the stations in which a letter starts, puts it in the list's place and the highlight on the letter's first station. */
    private void jumpToPlace(boolean pop) {
        AllList all = allLists[pop ? 1 : 0];
        ListView list = pop ? splitPickerList : channelList;
        char letter = all.pending;
        if (letter == LetterJump.NONE || partOfAll(list) != all) { // another list by now
            all.pending = LetterJump.NONE;
            hideLetterBadge.run();
            return;
        }
        int token = pop ? ++splitPickerLoad : ++loadToken; // whatever was on its way for the list is left
        int jump = all.jump;
        java.util.function.BooleanSupplier current = stillWanted(pop, token), wanted = () -> jump == all.jump && current.getAsBoolean();
        all.missed |= all.loading && !all.jumping;
        all.loading = all.jumping = true;
        showLoadingFurther(pop, true);
        runBg(() -> {
            List<Channel> stations = new ArrayList<>();
            RadioRepository.AllStations found = null;
            try {
                RadioRepository.AllStations from = radio.allStations(radio.startFor(letter, wanted));
                if (wanted.getAsBoolean()) {
                    from.reach(letter, wanted);
                    from.load(0, 1, RadioRepository.whileWanted(wanted, stations::addAll));
                    found = from;
                }
            } catch (IOException e) {
                if (wanted.getAsBoolean()) Diagnostics.log("A letter's stations couldn't be loaded: " + e);
            }
            RadioRepository.AllStations landed = found;
            postUi(() -> {
                if (!wanted.getAsBoolean()) {
                    if (all.pending == LetterJump.NONE) hideLetterBadge.run(); // not for a letter chosen since
                    return;
                }
                all.loading = all.jumping = false;
                all.pending = LetterJump.NONE;
                showLoadingFurther(pop, false);
                if (landed == null || stations.isEmpty() || partOfAll(list) != all) {
                    hideLetterBadge.run();
                    if (landed == null) toast(I18n.t("Couldn't load the rest of this list"));
                    return;
                }
                // Where the list is now, before its rows are made: they are numbered by it, and told of once.
                Runnable placed = () -> {
                    all.from = landed;
                    all.told = stations.size();
                    all.failedAt = 0;
                    all.missed = false;
                    all.base = landed.low();
                };
                LetterJump.Index l;
                if (pop) {
                    // Not told of while it is empty: a list without rows gives up the highlight.
                    List<Channel> had = new ArrayList<>(splitPickerChannels);
                    int numberedFrom = all.base;
                    all.base = landed.low();
                    splitPickerChannels.clear();
                    addPickerPage(stations, "");
                    if (splitPickerChannels.isEmpty()) { // none of that part get through the filters: the list stays as it was
                        all.base = numberedFrom;
                        splitPickerChannels.addAll(had);
                        hideLetterBadge.run();
                        return;
                    }
                    placed.run();
                    l = channelLetters(list, splitPickerCountries, splitPickerChannels);
                } else {
                    List<Channel> listed = filterDisplayChannels(stations);
                    if (listed.isEmpty()) {
                        hideLetterBadge.run();
                        return;
                    }
                    keepNear(shown); // what plays from the part before goes on with its neighbours
                    placed.run();
                    setResults(shownCountries, listed, String.valueOf(emptyText.getText()), true);
                    l = channelLetters(list, shownCountries, shown);
                }
                jumpToLetter(list, l, l.rowOf(letter));
                loadFurther(pop); // the part before, when the letter starts near the top of this one
            });
        });
    }

    /**
     * The letters whose stations are still on their way are given up, as choices open that are about one of the rows there
     * are: the stations would take that row's place, and the letter lie over the choices (review of 2026-12-30).
     */
    private void giveUpJumps() {
        for (int i = 0; i < allLists.length; i++) {
            AllList all = allLists[i];
            if (all.pending == LetterJump.NONE) continue;
            all.pending = LetterJump.NONE;
            all.jump++;
            ui.removeCallbacks(jumpsToPlace[i]);
            hideLetterBadge.run();
            if (!all.jumping) continue;
            all.loading = all.jumping = false;
            showLoadingFurther(i == 1, false);
        }
    }

    /**
     * Moves a list's highlight to a row without the rows jumping (found in a run through the remote's keys,
     * 2026-12-18: ListView.setSelection puts the row at the top, so coming back from full screen or from the menu
     * scrolled the rows above the highlight out of sight). A row on screen stays where it is; one that isn't comes
     * where the highlight was, or to the top; always whole.
     */
    static void selectInPlace(ListView list, int row) {
        if (row < 0) return;
        int first = list.getFirstVisiblePosition();
        View at = row >= first && row - first < list.getChildCount() ? list.getChildAt(row - first) : list.getSelectedView();
        if (at == null) {
            list.setSelection(row);
            return;
        }
        int room = list.getHeight() - list.getPaddingTop() - list.getPaddingBottom() - at.getHeight();
        list.setSelectionFromTop(row, Math.max(0, Math.min(at.getTop() - list.getPaddingTop(), room)));
    }

    /** Moves a list's highlight to a row a letter jump reached and shows its letter big over the list for a moment. */
    private void jumpToLetter(ListView list, LetterJump.Index l, int row) {
        if (row < 0) return;
        // A few rows down from the top, on a row's edge (the Guide shows only whole rows).
        View first = list.getChildAt(0);
        int step = first != null ? first.getHeight() + list.getDividerHeight() : 0, top = Math.min(dp(120), list.getHeight() / 3);
        list.setSelectionFromTop(row, step > 0 ? top / step * step : top);
        char c = l.letter(row);
        if (c == LetterJump.NONE) return; // a folder at the top
        showLetter(list, c, true);
    }

    /** A letter, big over a list: for a moment, or ({@code briefly} false) until it is hidden or shown again. */
    private void showLetter(ListView list, char c, boolean briefly) {
        // Not over what lies over the list by now: full screen or a page opened while a letter's stations loaded
        // (found in the audit of 2026-12-28).
        if (!list.isShown()) {
            hideLetterBadge.run();
            return;
        }
        if (letterBadge == null) {
            letterBadge = text(44, Color.WHITE, true);
            letterBadge.setGravity(Gravity.CENTER);
            letterBadge.setBackground(round(PILL_ON, 0, 0));
            letterBadge.setVisibility(View.GONE);
            root.addView(letterBadge, new FrameLayout.LayoutParams(dp(76), dp(64)));
        }
        UiWrites.setIfChanged(letterBadge, String.valueOf(c));
        int[] at = new int[2], origin = new int[2];
        list.getLocationInWindow(at);
        root.getLocationInWindow(origin);
        letterBadge.setTranslationX(at[0] - origin[0] + (list.getWidth() - dp(76)) / 2f);
        letterBadge.setTranslationY(at[1] - origin[1] + (list.getHeight() - dp(64)) / 2f);
        letterBadge.setVisibility(View.VISIBLE);
        if (root.getChildAt(root.getChildCount() - 1) != letterBadge) letterBadge.bringToFront(); // which lays out anew
        root.removeCallbacks(hideLetterBadge);
        if (briefly) root.postDelayed(hideLetterBadge, 800);
    }

    // ------------------------------------------------------------------ companion website

    private void buildBackupOverlay() {
        backupOverlay = new Page();
        backupOverlay.setBackground(pageBackground());
        backupOverlay.setVisibility(View.GONE);

        LinearLayout col = vbox();
        col.setPadding(0, dp(24), 0, dp(28));
        TextView[] heading = titleBlock(col, "", "", false);

        LinearLayout card1 = new LinearLayout(this);
        card1.setOrientation(LinearLayout.HORIZONTAL);
        card1.setGravity(Gravity.CENTER_VERTICAL);
        card1.setBackground(round(PANEL, 0, 0));
        card1.setPadding(dp(18), dp(14), dp(18), dp(16));
        LinearLayout words = vbox();
        card1.addView(words, new LinearLayout.LayoutParams(0, WRAP, 1f));
        TextView h1 = rowTitle();
        words.addView(h1);
        TextView d1 = text(HINT_SP, MUTED, false);
        d1.setPadding(0, dp(4), 0, dp(10));
        words.addView(d1);
        backupTexts = new TextView[]{heading[0], heading[1], h1, d1};
        backupUrlText = text(POPUP_TITLE_SP, VALUE, true);
        words.addView(backupUrlText);
        backupSteps = text(VALUE_SP, TEXT, false);
        backupSteps.setLineSpacing(dp(5), 1);
        words.addView(backupSteps);
        backupQrBox = vbox();
        backupQrBox.setGravity(Gravity.CENTER_HORIZONTAL);
        backupQr = new ImageView(this);
        backupQr.setScaleType(ImageView.ScaleType.CENTER); // drawn to whole pixels a square: rescaling would blur it
        backupQrBox.addView(backupQr, new LinearLayout.LayoutParams(dp(QR_DP), dp(QR_DP)));
        TextView scan = backupScan = text(SUB_SP, MUTED, false);
        scan.setText(I18n.t("Or scan with a phone"));
        scan.setGravity(Gravity.CENTER_HORIZONTAL);
        scan.setPadding(0, dp(6), 0, 0);
        backupQrBox.addView(scan, new LinearLayout.LayoutParams(dp(QR_DP), WRAP));
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(WRAP, WRAP);
        qlp.leftMargin = dp(18);
        card1.addView(backupQrBox, qlp);
        LinearLayout.LayoutParams c1lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        c1lp.bottomMargin = dp(16);
        col.addView(card1, c1lp);

        backupCloseButton = modeButton(I18n.t("Close"));
        backupCloseButton.setPadding(dp(28), dp(10), dp(28), dp(10));
        backupCloseButton.setOnClickListener(v -> hideBackup());
        col.addView(backupCloseButton, liftRoom(new LinearLayout.LayoutParams(WRAP, WRAP)));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(620), MATCH, Gravity.CENTER_HORIZONTAL);
        backupOverlay.addView(col, lp);
        buildLicenses();
        root.addView(backupOverlay, root.indexOfChild(menuLayer), besideTheRail()); // over Settings, with the menu's icons beside it (owner, 2026-12-30)
    }

    /** The page of the licenses: in the same place over everything as the address's, one of the two at a time. */
    private LinearLayout licensePage;
    private TextView licenseHeading;
    private TextView licenseName, licenseText;
    private ScrollView licenseScroll;
    private int licenseShown;

    private void buildLicenses() {
        licensePage = vbox();
        licensePage.setPadding(0, dp(24), 0, 0);
        licensePage.setVisibility(View.GONE);
        licenseHeading = titleText(false);
        licensePage.addView(licenseHeading);
        licenseName = rowTitle();
        licenseName.setPadding(0, dp(12), 0, dp(6));
        licensePage.addView(licenseName);
        licenseText = text(HINT_SP, TEXT, false);
        licenseText.setPadding(0, 0, 0, dp(28));
        licenseScroll = new ScrollView(this);
        licenseScroll.setFocusable(true);
        licenseScroll.setVerticalScrollBarEnabled(false);
        fadeEdges(licenseScroll, 28);
        licenseScroll.addView(licenseText);
        LinearLayout.LayoutParams rest = new LinearLayout.LayoutParams(MATCH, 0, 1);
        rest.bottomMargin = dp(24);
        licensePage.addView(licenseScroll, rest);
        backupOverlay.addView(licensePage, new FrameLayout.LayoutParams(dp(800), MATCH, Gravity.CENTER_HORIZONTAL));
    }

    /**
     * Settings → About & updates → Read the licenses: a pop-up with their names, as Sidestream has it (owner,
     * 2026-12-29); OK opens one, and BACK there leads back to the list. @param at the one the highlight starts on
     */
    private void showLicenses(int at) {
        List<String[]> items = new ArrayList<>();
        for (int i = 0; i < Licenses.ALL.length; i++) items.add(new String[]{String.valueOf(i), Licenses.ALL[i][0], Licenses.ALL[i][0]});
        listPickerUnmarked = true; // none of them is chosen
        listPickerBack = () -> { }; // to Settings: "go back", there is nothing to cancel
        showListPicker("ℹ️  " + I18n.t("Licenses"), items, items.size(), String.valueOf(at), i -> showLicense(Integer.parseInt(i)), getCurrentFocus());
    }

    private void showLicense(int which) {
        licenseShown = which;
        UiWrites.setIfChanged(licenseHeading, "ℹ️  " + I18n.t("Licenses"));
        UiWrites.setIfChanged(licenseName, Licenses.ALL[which][0]);
        try {
            if (which == 0) {
                List<int[]> headings = new ArrayList<>();
                android.text.SpannableString own = new android.text.SpannableString(Licenses.own(getAssets()::open, headings));
                for (int[] h : headings) own.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), h[0], h[1], 0);
                licenseText.setText(own);
            } else {
                licenseText.setText(Licenses.text(getAssets()::open, which));
            }
        } catch (IOException e) { // a file of the app itself
            Diagnostics.log("A license couldn't be read: " + e);
        }
        licenseScroll.scrollTo(0, 0);
        licenseScroll.fling(0); // ends a scroll of the one read before, which would go on in this one
        backupOverlay.getChildAt(0).setVisibility(View.GONE);
        licensePage.setVisibility(View.VISIBLE);
        backupOverlay.setVisibility(View.VISIBLE);
        licenseScroll.requestFocus();
    }

    private boolean licensesShowing() {
        return backupShowing() && licensePage.getVisibility() == View.VISIBLE;
    }

    /** The QR code's width: big enough for a phone across the room to read, beside the address. */
    private static final int QR_DP = 150;

    private boolean backupShowing() {
        return backupOverlay != null && backupOverlay.getVisibility() == View.VISIBLE;
    }

    /** Runs while WorldTV is on screen, so another TV on the home network can find this one. */
    @SuppressLint("ResourceType") // the launcher icon, read as a file
    private void startBackupServer() {
        if (backupServer == null) {
            backupServer = new BackupServer(stores, backupRestore, syncHost, () -> postUi(() -> {
                toast(I18n.t("Backup restored"));
                hideBackup();
                recreate();
            }));
            backupServer.site = site;
            backupServer.icon = () -> getResources().openRawResource(R.mipmap.ic_launcher);
            backupServer.files = getAssets()::open;
            showWebsiteCode(); // it is known now
        }
        if (backupServer.running()) return;
        try {
            backupServer.start();
        } catch (IOException e) { // tried again when the companion website is opened
            Diagnostics.log("The companion website couldn't start: " + e);
        }
    }

    private void showBackup() {
        showWebsite("Companion website", "Manage your settings and channels or view your stats and diagnostics", "", null);
    }

    /** The address of a page of the website, or, with the website off, where to turn it on. */
    private void showWebsitePage(String title, String about, String page, String entry) {
        if (WebAccess.siteOn(prefs)) showWebsite(title, about, page, entry);
        else showAddress(title, about, "From a phone or computer on your home network", I18n.t("Enable the companion website on this TV:"),
                I18n.t("Settings") + " → " + I18n.t("Companion website"), null, null);
    }

    /** @param page opens one of the website's pages: only in the QR code, for the address shown is typed in (owner, 2026-12-29: "I don't want users to have to type in # symbols")
     *  @param entry that page's name in the website's menu, to find it by after typing the address (owner, the same day); null for the website itself */
    private void showWebsite(String title, String about, String page, String entry) {
        // Stats aren't saved here: a backup and a sync each save them before they read what is stored.
        startBackupServer();
        String ip = BackupServer.syncIp(), base = backupServer.address(ip);
        showAddress(title, about, "From a phone or computer on your home network", I18n.t("It only works when WorldTV is open on this TV"),
                addressText(ip, base), base == null ? null : base + page,
                base == null ? null : websiteSteps(entry, addressText(ip, base), WebAccess.codeOn(prefs) ? backupServer.webAccess.code : null));
    }

    /**
     * What to do for one of the website's pages, with a phone and with a computer (owner, 2026-12-29): the headings, in
     * bold, and the numbered steps, the address and the code in bold too. The QR code opens the page itself, so only
     * someone typing the address looks for it in the menu.
     * @param entry the page's name in the website's menu; null for the website itself @param code what the website asks a new browser for, or null
     */
    static List<String> websiteSteps(String entry, String address, String code) {
        String page = I18n.t(entry == null ? "Companion website" : entry), enter = code == null ? null : I18n.f("Enter the code %s", "**" + code + "**");
        List<String> steps = new ArrayList<>();
        numbered(steps, I18n.t("With a phone"), I18n.f("Scan the QR code to open %s", page), enter);
        numbered(steps, I18n.t("With a computer"), I18n.f("Open %s in a web browser", "**" + address + "**"), enter, entry == null ? null : I18n.f("Select “%s” in the menu", page));
        return steps;
    }

    /** One step alone has no number (owner, 2026-12-30). */
    private static void numbered(List<String> out, String heading, String... steps) {
        out.add("**" + heading + "**");
        int n = 0, all = 0;
        for (String step : steps) if (step != null) all++;
        for (String step : steps) if (step != null) out.add((all > 1 ? ++n + ".  " : "") + step);
    }

    /** Under the code's setting while it is on, the code and a note (owner, the same day). */
    private TextView[] websiteCode;
    /** The code's digits at the row's right, a tile each, to be read from across the room (owner, 2026-12-29). */
    private LinearLayout websiteDigits;

    private void showWebsiteCode() {
        if (websiteCode == null) return; // Settings isn't made yet, and reads it then
        boolean code = WebAccess.siteOn(prefs) && WebAccess.codeOn(prefs) && backupServer != null;
        if (code) {
            UiWrites.setIfChanged(websiteCode[0], I18n.t("Code"));
            showDigits(backupServer.webAccess.code);
            UiWrites.setIfChanged(websiteCode[1], I18n.t("The code changes every time WorldTV starts"));
        }
        setVisible((View) websiteCode[0].getParent().getParent(), code);
    }

    private void showDigits(String code) {
        while (websiteDigits.getChildCount() < code.length()) {
            TextView digit = text(POPUP_TITLE_SP, VALUE, true);
            digit.setGravity(Gravity.CENTER);
            digit.setBackground(round(PANEL2, MENU_EDGE, dp(1), BADGE_RADIUS));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(36), dp(42));
            lp.setMarginStart(dp(8));
            websiteDigits.addView(digit, lp);
        }
        for (int i = 0; i < code.length(); i++) UiWrites.setIfChanged((TextView) websiteDigits.getChildAt(i), code.substring(i, i + 1));
        websiteDigits.setContentDescription(code);
    }

    /** The website or its code was turned on or off. */
    private void websiteAccessChanged() {
        if (backupServer != null) backupServer.cancelCopy(); // one the website started couldn't be cancelled there any more
    }

    private void showGitHub() {
        showAddress("WorldTV on GitHub", "Report a problem or suggest a feature",
                "From a phone or computer", I18n.t("Open this address in a web browser:"), REPO.substring("https://".length()), REPO, null);
    }

    /** The page of an address to open on another device. @param address what the QR code opens; null for none, shown says why. @param how in the menu language. @param steps what to do, with the address and the code in them; null to show the address by itself */
    private void showAddress(String title, String about, String where, String how, String shown, String address, List<String> steps) {
        String[] texts = {(title.equals("WorldTV on GitHub") ? "ℹ️  " : "💻  ") + I18n.t(title), I18n.t(about), I18n.t(where), how};
        for (int i = 0; i < texts.length; i++) UiWrites.setIfChanged(backupTexts[i], texts[i]);
        UiWrites.setIfChanged(backupUrlText, shown);
        backupUrlText.setVisibility(steps == null ? View.VISIBLE : View.GONE);
        backupScan.setVisibility(steps == null ? View.VISIBLE : View.GONE); // the steps say it
        android.text.SpannableStringBuilder list = new android.text.SpannableStringBuilder();
        for (int i = 0; steps != null && i < steps.size(); i++) {
            if (i > 0) list.append(steps.get(i).startsWith("**") ? "\n\n" : "\n"); // a line between the two lists
            list.append(bold(steps.get(i)));
        }
        list.setSpan(new android.text.style.LeadingMarginSpan.Standard(0, dp(22)), 0, list.length(), 0); // a second line starts under the first one's words
        UiWrites.setIfChanged(backupSteps, list);
        backupSteps.setVisibility(steps == null ? View.GONE : View.VISIBLE);
        backupOverlay.getChildAt(0).getLayoutParams().width = dp(steps == null ? 620 : 800); // most steps on one line
        backupQr.setImageBitmap(address == null ? null : Qr.bitmap(address, dp(QR_DP)));
        backupQrBox.setVisibility(address == null ? View.GONE : View.VISIBLE);
        licensePage.setVisibility(View.GONE);
        backupOverlay.getChildAt(0).setVisibility(View.VISIBLE);
        backupOverlay.setVisibility(View.VISIBLE);
        backupCloseButton.requestFocus();
    }

    private void hideBackup() {
        if (!backupShowing()) return;
        if (settingsShowing()) focusSettingsRow(settingsFocusIndex);
        closeBackTo(backupOverlay, settingsShowing() ? settingAt(settingsFocusIndex) : null);
        backupQr.setImageBitmap(null); // made again, for the address then, next time
        licenseText.setText(""); // long, and read again next time
    }

    // ------------------------------------------------------------------ sync with another TV

    /** The call that is waiting for the other TV's answer. */
    private TvSync.Call syncCall;

    /** The companion website's address, or why there is none. @param ip this TV's (BackupServer.syncIp()) */
    private String addressText(String ip, String address) {
        return !WebAccess.siteOn(prefs) ? I18n.t("Turned off in Settings") : address != null ? address : I18n.t(ip == null ? "Not connected to a network" : "Couldn't start local backup server");
    }

    /** This TV, for the website's header. Off the UI thread: it lists the network and reads the TV's name. */
    private JSONObject lookUpThisTv() throws JSONException {
        String ip = BackupServer.syncIp();
        return new JSONObject().put("name", deviceName()).put("model", Diagnostics.model()).put("android", Diagnostics.android())
                .put("ip", ip != null ? ip : "");
    }

    /** The name given to this TV in its own settings, or its model. */
    private String deviceName() {
        String name = Build.VERSION.SDK_INT >= 25
                ? android.provider.Settings.Global.getString(getContentResolver(), android.provider.Settings.Global.DEVICE_NAME) : null;
        return TvSync.cleanName(name, TvSync.cleanName(Build.MODEL, "WorldTV"));
    }

    /** Settings → Sync with another TV: looks for TVs, then offers to copy either way. */
    private void showSync(View row) {
        List<String[]> items = new ArrayList<>();
        items.add(cancelItem());
        listPickerNote = I18n.t("Looking for other TVs…");
        showListPicker("📺  " + I18n.t("Sync with another TV"), items, 0, "", val -> { }, row);
        final int serial = listPickerSerial;
        runBg(() -> {
            List<TvSync.Peer> found = syncHost.findTvs();
            String why = !found.isEmpty() ? null : TvSync.vpnInTheWay() ? I18n.t(TvSync.VPN_ON)
                    : I18n.t(BackupServer.syncIp() != null ? "No other TVs found" : "Not connected to a network") + "\n"
                            + I18n.t("Open WorldTV on the other TV on your home network.");
            postUi(() -> {
                if (!listPickerShowing() || serial != listPickerSerial) return; // closed in the meantime
                showSyncPeers(found, why, row);
            });
        });
    }

    /** @param why what to say when there are none, or null */
    private void showSyncPeers(List<TvSync.Peer> found, String why, View row) {
        List<String[]> items = new ArrayList<>();
        for (int i = 0; i < found.size(); i++) {
            TvSync.Peer p = found.get(i);
            items.add(new String[]{String.valueOf(i), "📺  " + p.name
                    + (p.model.isEmpty() || p.model.equals(p.name) ? "" : Channel.KINDS + p.model)
                    + Channel.KINDS + "📁 " + p.groups + Channel.KINDS + p.ip, ""});
        }
        items.add(new String[]{"again", "🔄  " + I18n.t("Scan again"), ""});
        listPickerNote = why;
        showListPicker("📺  " + I18n.t("Sync with another TV"), items, 0, "", val -> {
            if (val.equals("again")) showSync(row);
            else showSyncDirections(found.get(Integer.parseInt(val)), row);
        }, row);
    }

    private void showSyncDirections(TvSync.Peer peer, View row) {
        List<String[]> items = new ArrayList<>();
        items.add(new String[]{"copy", "📥  " + I18n.f("Copy from %s to this TV", peer.name), ""});
        items.add(new String[]{"send", "📤  " + I18n.f("Send this TV's setup to %s", peer.name), ""});
        items.add(cancelItem());
        listPickerNote = I18n.t("The TV that receives it gets the other one's settings, groups and own channels in place of its own.");
        showListPicker("📺  " + peer.name, items, 0, "", val -> {
            if (!val.equals("cancel")) startSync(peer, val.equals("send"), row);
        }, row);
        listPickerList.setSelection(items.size() - 1); // a second quick OK must not start anything
    }

    void startSync(TvSync.Peer peer, boolean send, View row) {
        if (syncCall != null || (backupServer != null && backupServer.copying())) {
            toast(I18n.f("%s is busy. Try again in a minute.", deviceName()));
            return;
        }
        TvSync.Call call = new TvSync.Call();
        syncCall = call;
        List<String[]> items = new ArrayList<>();
        items.add(cancelItem());
        listPickerNote = I18n.t("Select Allow on that TV.");
        showListPicker(I18n.f("Waiting for %s…", peer.name), items, 0, "", val -> { }, row);
        listPickerOnHide = this::cancelSyncCall;
        String name = deviceName();
        // Its own thread: this can wait most of a minute, and the shared ones load lists and logos.
        new Thread(() -> {
            TvSync.Result result;
            try {
                // From all of this TV's files: its own channels are kept in a file of their own (Stores).
                result = call.send(peer, name, send ? new JSONObject(BackupServer.exportSetup(stores)) : null);
            } catch (JSONException e) {
                result = TvSync.Result.FAILED;
            }
            final TvSync.Result r = result;
            postUi(() -> {
                if (syncCall != call) return; // cancelled
                syncCall = null;
                hideListPicker();
                if (r == TvSync.Result.DONE && !send) {
                    applySyncedBackup(call.backup, peer.name);
                    return;
                }
                toast(I18n.f(r == TvSync.Result.DONE ? "Synced with %s"
                        : r == TvSync.Result.DECLINED ? "%s declined"
                        : r == TvSync.Result.NO_ANSWER ? "No answer from %s"
                        : r == TvSync.Result.BUSY ? "%s is busy. Try again in a minute."
                        : r == TvSync.Result.VPN ? TvSync.VPN_ON
                        : "Couldn't sync with %s", peer.name));
            });
        }, "wtv-sync").start();
    }

    private void applySyncedBackup(String backup, String from) {
        runBg(() -> {
            final boolean done = backupRestore.appliedSetup(backup);
            postUi(() -> {
                toast(I18n.f(done ? "Synced with %s" : "Couldn't sync with %s", from));
                if (done) recreate();
            });
        });
    }

    private void cancelSyncCall() {
        TvSync.Call call = syncCall;
        syncCall = null;
        if (call != null) runBg(call::cancel);
    }

    private FrameLayout syncOverlay;
    private TextView syncAllowButton, syncDeclineButton;
    private TvSync.Question syncQuestion;
    private View focusBeforeSync;

    /** Settings and My channels, for the companion website. It calls on the server's threads. */
    private final WebSite site = new WebSite();

    /** Keeps {@link Channel#hidden} pointed at {@link Stats} only while hiding failed streams is on. */
    private void syncHiddenStreams() {
        Stats failures = stats; // static from here on: without holding on to this screen
        Channel.hidden = on("hideFailed", false) ? failures::streamFailing : Channel.NONE;
    }

    /**
     * Android keeps the last write, and with it whoever listened, until the next one: a closed screen lets go of this
     * (changed is null), so it isn't kept as well (found 2026-12-28).
     */
    private static final class PrefsWatch implements android.content.SharedPreferences.OnSharedPreferenceChangeListener {
        java.util.function.Consumer<String> changed;

        @Override
        public void onSharedPreferenceChanged(android.content.SharedPreferences p, String key) {
            if (changed != null) changed.accept(key);
        }
    }

    private final PrefsWatch prefsWatch = new PrefsWatch();

    /** Called on the UI thread, whichever thread wrote. */
    private void prefChanged(String key) {
        if ("set_hideFailed".equals(key) || key == null) syncHiddenStreams();
        boolean counted = "recents".equals(key) || "groups".equals(key); // only worked out when they can have changed
        site.revisions.stored(key, counted ? recentShown() : -1, counted ? channelGroups.size() : -1);
        if (key != null && key.startsWith("recentSearches")) site.revisions.searches(recentSearchCount());
    }

    private final class WebSite implements BackupServer.Site {
        final BackupServer.Revisions revisions = new BackupServer.Revisions(System.currentTimeMillis());

        @Override
        public BackupServer.Revisions revisions() {
            return revisions;
        }

        private <T> T onUi(java.util.concurrent.Callable<T> work) throws IOException {
            return Util.doneBy(MainActivity.this::postUi, work, 5_000, 30_000);
        }

        @Override
        public void saveStats() throws IOException {
            onUi(() -> {
                saveStatsNow();
                return null;
            });
        }

        @Override
        public String stats() throws IOException {
            JSONObject snapshot = onUi(() -> {
                recordPlayTime();
                return stats.summary(year());
            });
            return snapshot.toString();
        }

        /** With the revision it is at, read first: a change while it is put together makes the page ask again. */
        @Override
        public String settings() throws IOException {
            JSONObject tv;
            try {
                tv = lookUpThisTv();
            } catch (JSONException e) {
                throw new IOException(e);
            }
            long rev = revisions.settings();
            JSONObject shown = onUi(() -> {
                // The counts of Recent and groups shown now: a later write that leaves them as they are changes
                // nothing the page shows (before this, the first write after starting always looked like a change).
                revisions.counts(recentShown(), channelGroups.size());
                revisions.clearable(recentSearchCount(), stats.hasFailing());
                return new JSONObject().put("sections", wholeSettings().json());
            });
            try {
                return shown.put("tv", tv).put("rev", rev)
                        .put("lang", I18n.locale().toLanguageTag()).toString();
            } catch (JSONException e) {
                throw new IOException(e);
            }
        }

        @Override
        public boolean set(String id, String value) throws IOException {
            return onUi(() -> wholeSettings().set(id, value));
        }

        @Override
        public boolean run(String id) throws IOException {
            java.util.function.Supplier<Boolean> work = onUi(() -> wholeSettings().work(id));
            return work != null ? work.get() : onUi(() -> wholeSettings().run(id));
        }

        @Override
        public String channels() throws IOException {
            long rev = revisions.channels();
            return onUi(() -> new JSONObject().put("tv", list(false)).put("radio", list(true)).put("rev", rev).toString());
        }

        /** Never the links: they can be private. */
        private org.json.JSONArray list(boolean radioList) throws org.json.JSONException {
            org.json.JSONArray out = new org.json.JSONArray();
            for (Channel c : customs.list(radioList)) {
                out.put(new JSONObject().put("key", c.key()).put("name", c.name).put("about", c.tags));
            }
            return out;
        }

        @Override
        public List<Channel> add(boolean radioList, List<Channel> found) throws IOException {
            return onUi(() -> {
                List<Channel> added = customs.addAll(found);
                if (added.isEmpty()) return added; // the website says so
                toast(addedText(radioList, added));
                customsChanged(radioList);
                return added;
            });
        }

        @Override
        public boolean remove(String key) throws IOException {
            return onUi(() -> {
                for (boolean radioList : new boolean[]{false, true}) {
                    for (Channel c : customs.list(radioList)) {
                        if (!c.key().equals(key)) continue;
                        customs.remove(c);
                        customsChanged(radioList);
                        return true;
                    }
                }
                return false;
            });
        }
    }

    /** Shows My channels again after a change made on the website. */
    private void customsChanged(boolean radioList) {
        if (radioList != radioMode || currentGroup == null || currentGroup.type != Group.CUSTOM) return;
        refill(this::reopenCurrentGroup); // the same channel, also when one came before it
    }

    private final BackupServer.SyncHost syncHost = new BackupServer.SyncHost() {
        @Override public String name() { return deviceName(); }

        @Override public String model() { return Build.MODEL; }

        @Override public String version() { return installedVersion(); }

        @Override public List<TvSync.Peer> findTvs() {
            List<String> recent = stringList(statePrefs.getString("syncRecent", null));
            List<TvSync.Peer> found = TvSync.scan(BackupServer.syncIp(), recent, BackupServer.DEFAULT_PORT);
            if (!found.isEmpty()) {
                JSONArray addresses = new JSONArray();
                for (TvSync.Peer p : found) addresses.put(p.ip);
                PrefWrites.putIfChanged(statePrefs, "syncRecent", addresses.toString());
            }
            return found;
        }

        @Override public boolean prepareCopy() throws IOException {
            return site.onUi(() -> !stopped && syncCall == null && !syncQuestionShowing());
        }

        @Override public void ask(TvSync.Question q) { postUi(() -> showSyncQuestion(q)); }

        @Override public void dismiss(TvSync.Question q) { postUi(() -> hideSyncQuestion(q)); }
    };

    private boolean syncQuestionShowing() {
        return syncOverlay != null;
    }

    /** Another TV wants this one's setup, or wants to replace it: shown over anything, even full screen. */
    private void showSyncQuestion(TvSync.Question q) {
        if (stopped || q.settled()) {
            q.close();
            return;
        }
        hideSyncQuestion(null);
        syncQuestion = q;
        hideKeyboard();
        focusBeforeSync = getCurrentFocus();
        syncOverlay = new FrameLayout(this);
        syncOverlay.setBackgroundColor(SCRIM);
        syncOverlay.setClickable(true);
        LinearLayout card = dialogCard();
        titleBlock(card, I18n.f(q.offer ? "Replace this TV's setup with the one from %s?" : "Copy this TV's setup to %s?", q.from),
                I18n.t(q.offer ? "This TV's settings, groups and own channels are replaced."
                        : "Its settings, groups and own channels are sent. Nothing changes on this TV."), true);
        // Neither is shown as the main choice: replacing a setup is the other TV's owner's call.
        TextView[] buttons = dialogButtons(card, I18n.t("Allow"), I18n.t("Decline"), false);
        syncAllowButton = buttons[0];
        syncDeclineButton = buttons[1];
        syncAllowButton.setOnClickListener(v -> {
            q.settle(true);
            hideSyncQuestion(q);
        });
        syncDeclineButton.setOnClickListener(v -> declineSync());
        syncOverlay.addView(card, new FrameLayout.LayoutParams(dp(DIALOG_DP), WRAP, Gravity.CENTER));
        root.addView(syncOverlay, new FrameLayout.LayoutParams(MATCH, MATCH));
        // Decline has the highlight: someone pressing OK for something else must not replace a setup.
        syncDeclineButton.requestFocus();
    }

    private void declineSync() {
        TvSync.Question q = syncQuestion;
        if (q != null) q.settle(false);
        hideSyncQuestion(q);
    }

    /** Takes the question off the screen (any question when q is null) and ends it if it is still open. */
    private void hideSyncQuestion(TvSync.Question q) {
        if (syncOverlay == null || (q != null && q != syncQuestion)) return;
        syncQuestion.close();
        syncQuestion = null;
        closeBackTo(syncOverlay, focusBeforeSync != null && focusBeforeSync.isShown() ? focusBeforeSync : null);
        root.removeView(syncOverlay);
        syncOverlay = null;
        focusBeforeSync = null;
        refillOldOptions(); // the options under it, if what they show changed meanwhile
    }

    // ------------------------------------------------------------------ stats

    private boolean globeFromStats; // the globe was opened from Stats to show the countries you've explored
    private LinearLayout globeFilterRow; // the filters in use, at the top of the globe's card
    private View globeCard;
    // From Stats: the countries you've tuned in to as a list on the left, ↑ ↓ turning the globe.
    private LinearLayout exploredPanel, exploredRows;
    private ScrollView exploredScroll;
    private TextView exploredTitle;
    private List<Map.Entry<String, Long>> explored = Collections.emptyList();
    private int exploredIndex, exploredYear;
    private LinearLayout exploredFilterRow; // TV and radio / TV / Radio, at the top of the list
    private TextView globeKeys;
    /** When a held arrow last hopped to another country on the globe: hops are GlobeView.HOP_MS apart. */
    private long globeHoppedAt;
    /** The globe's card is never wider (its text wraps): the globe keeps clear of that much, whatever the card says. */
    // Room for its six filter chips side by side, Recently added and ✕ too, each whole.
    static final int GLOBE_CARD_RESERVE_DP = 400;
    /** A filter chip's room left and right of its text, and the least it closes in to where a row is short of room. */
    static final int CHIP_SIDE_DP = 14, TIGHT_SIDE_DP = 4;
    /** The room around each filter in its tray. */
    private static final int CHIP_GAP_DP = 3;
    /** How high every filter and tab is, and with the room around it every row of them, whatever its flag, icon or letters need (owner, 2026-12-30). */
    static final int CHIP_HIGH_DP = 36, TRAY_HIGH_DP = CHIP_HIGH_DP + 2 * CHIP_GAP_DP;

    /**
     * A held ▲, ▼ or CH± in full screen goes on to the next channel this often, not with every repeat of the key
     * (some twenty a second): each channel passed starts a stream, a connection and a line in Stats.
     */
    static final int ZAP_HOLD_MS = 300;
    private long zappedAt;

    /** Repeats of a held key that waited longer than this for a busy TV are dropped: they'd go on after it was let go. */
    static final int STALE_REPEAT_MS = 150;

    /**
     * A key that is held acts when it is pressed, then once every paceMs however fast it repeats. A repeat that has
     * waited in the queue (now is when it is handled) is left out, so a slow TV doesn't go on once the key is up.
     */
    static boolean heldKeyActs(int repeat, long eventTime, long actedAt, long paceMs, long now) {
        if (repeat == 0) return true;
        return now - eventTime <= STALE_REPEAT_MS && eventTime - actedAt >= paceMs;
    }

    private boolean zapKeyActs(KeyEvent e) {
        if (!heldKeyActsAt(e, zappedAt, ZAP_HOLD_MS)) return false;
        zappedAt = e.getEventTime();
        return true;
    }

    /** heldKeyActs for this key, now. */
    private static boolean heldKeyActsAt(KeyEvent e, long actedAt, long paceMs) {
        return heldKeyActs(e.getRepeatCount(), e.getEventTime(), actedAt, paceMs, SystemClock.uptimeMillis());
    }
    private final PressOrHold globeToFilters = new PressOrHold(); // holding ◀ or ▲ on the globe goes to the filters
    private final PressOrHold globeOk = new PressOrHold(); // holding OK on the globe zooms in or out
    /** The filter of the Guide or the globe the menu was opened from, by its place in the row, or -1: none of them. */
    private int pageFilterAt = -1;
    /** {@link #pageFilterAt} for the Guide's search box. */
    private static final int ON_SEARCH = -2;
    /** The countries lit on the globe, by ISO code. */
    private Map<String, Group> globeLit = new HashMap<>();
    /** TV: channels per country with the category and language in use. */
    private final Map<String, Integer> globeCounts = new HashMap<>();
    /** TV: all the channels those filters show, every country together (All countries). */
    private int globeTvTotal;
    private FrameLayout statsOverlay;
    private ScrollView statsScroll;
    private LinearLayout statsCol;
    /** The rows on the Stats page that do something with OK, top to bottom. */
    private final List<View> statsActions = new ArrayList<>();
    private boolean statsRecap; // showing the yearly recap instead of the main page
    /** The row last selected, so ↑ ↓ continue from it after scrolling instead of landing on it again. */
    private View lastStatsRow;
    private int statsLeaveDir; // which way the page was going when it scrolled away from lastStatsRow

    /** Rows scrolling out of a list fade at its top and bottom edges, over lengthDp, rather than being cut off. */
    private void fadeEdges(View list, int lengthDp) {
        list.setVerticalFadingEdgeEnabled(true);
        list.setFadingEdgeLength(dp(lengthDp));
    }

    private void buildStats() {
        statsOverlay = new Page();
        statsOverlay.setBackground(new SidePanel(BG, 0, 0, 0, dp(SHADE_DP)));
        statsOverlay.setVisibility(View.GONE);
        statsScroll = new ScrollView(this);
        statsScroll.setVerticalScrollBarEnabled(false);
        fadeEdges(statsScroll, 56);
        // The page itself holds focus while you scroll; only rows that do something take it.
        statsScroll.setFocusable(true);
        statsScroll.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        statsCol = vbox();
        statsScroll.addView(statsCol);
        // Margins, not padding: a page scrolls its highlighted row clear of the edge's fade, but doesn't count its padding.
        LinearLayout page = vbox();
        page.addView(statsTitle = pageTitle(""));
        page.addView(statsScroll, new LinearLayout.LayoutParams(MATCH, 0, 1));
        statsKeys = text(HINT_SP, MUTED, false); // at the bottom, in sight however far the page is scrolled; the keys come with the rows: statsShown()
        statsKeys.setLineSpacing(dp(2), 1f);
        page.addView(statsKeys, keysBox(statsKeys, 8, 0));
        noteClearOf(statsKeys);
        FrameLayout.LayoutParams in = new FrameLayout.LayoutParams(dp(620), MATCH, Gravity.CENTER_HORIZONTAL);
        in.topMargin = in.bottomMargin = dp(24);
        statsOverlay.addView(page, in);
        root.addView(statsOverlay, besideTheRail());
    }

    /** Where a page beside the menu goes: all of the screen but the folded menu's rail, as the lists are (owner). */
    private FrameLayout.LayoutParams besideTheRail() {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(MATCH, MATCH);
        lp.leftMargin = dp(RAIL_DP);
        return lp;
    }

    private boolean statsShowing() {
        return statsOverlay != null && statsOverlay.getVisibility() == View.VISIBLE;
    }

    /** "2 h 5 min", "12 min", "under a minute". */
    static String duration(long ms) {
        long min = ms / 60_000;
        if (min < 1) return ms > 0 ? I18n.t("under a minute") : I18n.f("%d min", 0);
        return min >= 60 ? I18n.f("%d h %d min", min / 60, min % 60) : I18n.f("%d min", min);
    }

    private static String days(int n) {
        return n == 1 ? I18n.t("1 day") : I18n.f("%d days", n);
    }

    private void statsHeader(String label) {
        statsCol.addView(statsHeading(I18n.t(label)));
    }

    /** A small heading over rows of Stats; the first on the page has no gap over it. */
    private TextView statsHeading(String text) {
        TextView t = overline(null);
        t.setText(I18n.upper(text));
        t.setPadding(dp(4), dp(statsCol.getChildCount() == 0 ? 0 : 16), 0, dp(4));
        return t;
    }

    /** One line of the stats page. With an action, the row can be selected and OK runs it. */
    private View statsRow(CharSequence title, String desc, String value, float share, Runnable action) {
        LinearLayout row = cardRow();
        if (action != null) {
            cardHighlight(row);
            row.setFocusable(true);
            row.setTag(action);
            statsActions.add(row);
        } else {
            row.setBackground(round(PANEL, 0, 0));
        }
        TextView[] words = rowTexts(row, MUTED);
        LinearLayout texts = (LinearLayout) words[0].getParent();
        marquee(words[0], action == null).setText(title);
        if (action != null) marqueeRows.put(row, true);
        if (desc != null && !desc.isEmpty()) marquee(words[1], action == null).setText(desc);
        else words[1].setVisibility(View.GONE);
        if (share > 0) {
            // A thin bar showing this entry's share of the top entry's time.
            FrameLayout track = new FrameLayout(this);
            View bar = new View(this);
            bar.setBackground(round(Palette.TV, 0, 0));
            track.addView(bar, new FrameLayout.LayoutParams(Math.max(dp(4), Math.round(dp(300) * share)), dp(4)));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(MATCH, dp(4));
            tlp.topMargin = dp(5);
            texts.addView(track, tlp);
        }
        rowValue(row, VALUE).setText(value);
        statsCol.addView(row, cardGap());
        return row;
    }

    /**
     * A stacked bar chart (TV below, radio on top) with a label under each bar, and a time scale beside the bars
     * (owner, 2026-12-17: without one, a bar's height said nothing). The scale is worked out once, not at each draw.
     */
    static final class BarChart extends View {
        private final List<long[]> data;
        private final String[] labels;
        private final int highlight;
        /** The time at the top of the scale, and its marks' labels from 0 up. */
        private final long top;
        private final String[] marks;
        /** How wide the widest mark's label is. */
        private final float scaleW;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF r = new android.graphics.RectF();

        BarChart(Context ctx, List<long[]> data, String[] labels, int highlight) {
            super(ctx);
            this.data = data;
            this.labels = labels;
            this.highlight = highlight;
            long step = Stats.chartStep(data), tallest = 0;
            for (long[] v : data) tallest = Math.max(tallest, v[0] + v[1]);
            int n = (int) Math.max(1, (tallest + step - 1) / step);
            top = n * step;
            marks = new String[n + 1];
            for (int i = 0; i <= n; i++) marks[i] = scaleLabel(i * step);
            paint.setTextSize(11 * ctx.getResources().getDisplayMetrics().density);
            float widest = 0;
            for (String m : marks) widest = Math.max(widest, paint.measureText(m));
            scaleW = widest;
        }

        /**
         * How high a bar's TV and radio parts are drawn. A day with only a little still shows a sliver, in the colour
         * of what there was more of: a day of radio alone isn't drawn as TV.
         *
         * @param top the time at the top of the scale; span its height; sliver the least a day with any time gets
         */
        static float[] barHeights(long tv, long radio, long top, float span, float sliver) {
            float hTv = span * tv / top, hRadio = span * radio / top;
            if (tv + radio > 0 && hTv + hRadio < sliver) {
                // The sliver is all there is room for: the lesser part, a fraction of it, isn't drawn beside it.
                hRadio = radio > tv ? sliver : 0;
                hTv = radio > tv ? 0 : sliver;
            }
            return new float[]{hTv, hRadio};
        }

        /** "0", "30 min", "2 h": a mark is always a round amount of time. */
        static String scaleLabel(long ms) {
            long min = ms / 60_000;
            if (min == 0) return "0";
            return min % 60 == 0 ? I18n.f("%d h", min / 60) : duration(ms);
        }

        @Override
        protected void onDraw(Canvas c) {
            float d = getResources().getDisplayMetrics().density;
            float w = getWidth() - getPaddingRight(), h = getHeight();
            float labelH = 22 * d, top = 14 * d, base = h - labelH;
            float scaleX = getPaddingLeft() + scaleW, left = scaleX + 10 * d;
            paint.setTextAlign(Paint.Align.RIGHT);
            for (int i = 0; i < marks.length; i++) {
                float y = base - (base - top) * i / (marks.length - 1);
                paint.setColor(i == 0 ? 0x22FFFFFF : 0x14FFFFFF);
                c.drawRect(left, y, w, y + Math.max(1, d), paint);
                paint.setColor(MUTED);
                c.drawText(marks[i], scaleX, y + 4 * d, paint);
            }
            int n = data.size();
            float slot = (w - left) / n, bw = Math.min(slot * 0.62f, 26 * d), rad = 3 * d;
            paint.setTextAlign(Paint.Align.CENTER);
            for (int i = 0; i < n; i++) {
                float cx = left + slot * i + slot / 2, x0 = cx - bw / 2, x1 = cx + bw / 2;
                long tv = data.get(i)[0], radio = data.get(i)[1];
                float[] bar = barHeights(tv, radio, this.top, base - top, 2 * d);
                float hTv = bar[0], hRadio = bar[1];
                if (hTv > 0) {
                    paint.setColor(Palette.TV);
                    r.set(x0, base - hTv, x1, base);
                    c.drawRoundRect(r, rad, rad, paint);
                }
                if (hRadio > 0) {
                    paint.setColor(RADIO);
                    r.set(x0, base - hTv - hRadio, x1, base - hTv - (hTv > 0 ? 1.5f * d : 0));
                    c.drawRoundRect(r, rad, rad, paint);
                }
                paint.setColor(i == highlight ? TEXT : MUTED);
                c.drawText(labels[i], cx, h - 6 * d, paint);
            }
        }
    }

    private void statsChart(List<long[]> data, String[] labels, int highlight) {
        BarChart chart = new BarChart(this, data, labels, highlight);
        chart.setBackground(round(PANEL, 0, 0));
        chart.setPadding(dp(8), dp(8), dp(8), dp(8));
        statsCol.addView(chart, liftRoom(new LinearLayout.LayoutParams(MATCH, dp(150)))); // as wide as the rows
        TextView legend = text(SUB_SP, MUTED, false);
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
        appendSwatch(sb, Palette.TV);
        sb.append(I18n.t("Live TV")).append("      ");
        appendSwatch(sb, RADIO);
        sb.append(I18n.t("Radio"));
        legend.setText(sb);
        legend.setPadding(dp(4), dp(6), 0, dp(4));
        statsCol.addView(legend);
    }

    private static void appendSwatch(android.text.SpannableStringBuilder sb, int color) {
        int s = sb.length();
        sb.append("■  ");
        sb.setSpan(new android.text.style.ForegroundColorSpan(color), s, s + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    /** "70% TV · 30% radio" as a row with a two-colour bar. */
    private void statsSplit(long tv, long radio) {
        long sum = tv + radio;
        if (sum <= 0) return;
        int pTv = Math.round(100f * tv / sum), pRadio = 100 - pTv;
        LinearLayout row = cardRow();
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackground(round(PANEL, 0, 0));
        LinearLayout line = new LinearLayout(this);
        TextView name = rowTitle();
        name.setText(I18n.t("TV and radio"));
        line.addView(name, new LinearLayout.LayoutParams(0, WRAP, 1));
        TextView v = text(VALUE_SP, TEXT, true);
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
        int s = sb.length();
        sb.append(I18n.t("TV")).append(" ").append(String.valueOf(pTv)).append("%");
        sb.setSpan(new android.text.style.ForegroundColorSpan(Palette.TV), s, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.append("   ·   ");
        s = sb.length();
        sb.append(I18n.t("Radio")).append(" ").append(String.valueOf(pRadio)).append("%");
        sb.setSpan(new android.text.style.ForegroundColorSpan(RADIO), s, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        v.setText(sb);
        line.addView(v);
        row.addView(line);
        LinearLayout bar = new LinearLayout(this);
        bar.setClipToOutline(true);
        bar.setBackground(round(0x22FFFFFF, 0, 0));
        View a = new View(this);
        a.setBackgroundColor(Palette.TV);
        View b = new View(this);
        b.setBackgroundColor(RADIO);
        bar.addView(a, new LinearLayout.LayoutParams(0, MATCH, Math.max(pTv, 0)));
        bar.addView(b, new LinearLayout.LayoutParams(0, MATCH, Math.max(pRadio, 0)));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(MATCH, dp(8));
        blp.topMargin = dp(8);
        row.addView(bar, blp);
        statsCol.addView(row, cardGap());
    }

    /** "🇺🇸  United States", or "" when the country isn't known. */
    private static String place(String code) {
        return code != null && code.length() == 2 && !code.equals(TvRepository.UNSORTED) ? Util.flag(code) + "  " + I18n.country(code, I18n.countryEnglish(code)) : "";
    }

    /** Where it's from, and which of its streams when there are several. */
    private static String statsPlace(Stats.Entry en, Stats.Stream s, Channel c) {
        String place = place(en.country);
        if (s == null) return place;
        int at = c == null ? -1 : c.groupStream();
        String stream = at < 0 ? s.name : c.streamNumber(at) + Channel.KINDS + c.nameAndQuality(at);
        return place.isEmpty() ? stream : place + Channel.KINDS + stream;
    }

    /** Ranked channel or station rows: only to read, so ▲ ▼ scroll past them (owner, 2026-12-17). */
    private void statsTopList(List<Stats.Play> top) {
        if (top.isEmpty()) {
            statsRow(I18n.t("Nothing yet"), null, "", 0, null);
            return;
        }
        for (int i = 0; i < top.size(); i++) {
            Stats.Play p = top.get(i);
            statsRow((i + 1) + ".  " + p.entry.name, statsPlace(p.entry, p.stream, statsChannel(p.entry, p.url)), duration(p.ms),
                    (float) p.ms / Math.max(1, top.get(0).ms), null);
        }
    }

    /** The channel behind a row, tied to the stream the row is about (if any). */
    private Channel statsChannel(Stats.Entry en, String stream) {
        Channel c = statsChannel(en);
        return c == null ? null : c.withStream(stream);
    }

    /**
     * The channel for a stats entry. Entries recorded before Stats kept the channel itself are looked up
     * in the TV list, Recent, your groups and your own channels.
     */
    private Channel statsChannel(Stats.Entry en) {
        Channel c = stats.channel(en);
        if (c != null) return c;
        List<List<Channel>> sources = new ArrayList<>();
        if (!en.radio) {
            TvRepository.Data d = tv.data();
            if (d != null) sources.add(d.all);
        }
        sources.add(recents.list(en.radio, 50));
        sources.add(channelGroups.everything(en.radio));
        sources.add(customs.list(en.radio));
        for (List<Channel> l : sources) {
            int i = indexOfKey(l, en.key);
            if (i >= 0) return l.get(i);
        }
        return null;
    }

    private static int indexOfKey(List<Channel> list, String key) {
        for (int i = 0; i < list.size(); i++) if (list.get(i).key().equals(key)) return i;
        return -1;
    }

    /** @param close hides the screen the channel was chosen on, once a stream is picked */
    private void playFromStats(List<Channel> list, int index, View returnTo, Runnable close) {
        TvRepository.Data d = list.get(index).radio ? null : tv.data(); // stations have no list of them all
        if (d != null) list.set(index, latest(list.get(index), d.all));
        chooseStream(list.get(index), returnTo, () -> {
            close.run();
            play(list, index, true);
        });
    }

    /**
     * A channel saved with the stats, as the list has it today: the addresses of its streams change over time,
     * and the saved ones may no longer work. It stays tied to the stream it was tied to, if that still exists.
     */
    static Channel latest(Channel saved, List<Channel> all) {
        int i = indexOfKey(all, saved.key()); // a station's key is never a TV channel's
        return i < 0 ? saved : all.get(i).withStream(saved.groupStreamUrl());
    }

    /** Starts Stats or its yearly recap. */
    private void startStats(boolean recap, String title) {
        if (statsShowing()) statsScroll.requestFocus(); // taking away the highlighted row would put the highlight in the menu
        statsRecap = recap;
        UiWrites.setIfChanged(statsTitle, title);
        emptyStats();
    }

    /** Takes Stats' rows away: before it is filled, and when it closes (it is filled anew each time it opens, so none is kept meanwhile). */
    private void emptyStats() {
        statsCol.removeAllViews();
        statsActions.clear();
        lastStatsRow = null;
        statsFocus = null;
    }

    private TextView statsTitle, statsKeys;
    /** Where the highlight was in Stats when the menu opened over it. */
    private View statsFocus;

    /** The keys for where the highlight is: in Stats, or in the menu open over it. */
    private void showStatsKeys(View f) {
        List<String> h = new ArrayList<>();
        boolean menu = menuKeys(f, h);
        CharSequence keys = KeyHints.row(h.toArray(new String[0]));
        showKeysBeside(statsKeys, keys, menu);
    }

    /** A page's keys: while the open menu lies over the start of their line, they start beside it. */
    private void showKeysBeside(TextView view, CharSequence keys, boolean menu) {
        int covered = 0;
        if (menu) {
            int[] at = new int[2], from = new int[2];
            view.getLocationInWindow(at);
            root.getLocationInWindow(from);
            covered = Math.max(0, dp(leftOpenDp + 16) - (at[0] - from[0]));
        }
        covered = Math.max(covered, dp(KEYS_SIDE));
        if (view.getPaddingLeft() != covered) view.setPadding(covered, view.getPaddingTop(), view.getPaddingRight(), view.getPaddingBottom());
        showKeys(view, keys);
    }

    /** Back into Stats from the menu or the globe, where the highlight was. */
    private void focusStats() {
        View to = isInside(statsFocus, statsCol) || statsFocus == statsScroll ? statsFocus
                : lastStatsRow != null && statsActions.contains(lastStatsRow) ? lastStatsRow : statsScroll;
        statsFocus = null;
        to.requestFocus();
    }

    private static int year() {
        return java.util.Calendar.getInstance().get(java.util.Calendar.YEAR);
    }

    private void showStats() {
        if (fullscreen) return;
        if (!statsShowing()) closePage(); // one page beside the menu at a time
        recordPlayTime(); // include what's playing right now
        startStats(false, "📊  " + I18n.t("Stats"));
        int y = year();
        statsRow("✨  " + I18n.f("Your %d in WorldTV", y), I18n.t("Time, busiest month, top channels and more"), "›", 0,
                this::showRecap);

        // The last two weeks, as a chart.
        statsHeader("Last 14 days");
        List<long[]> series = stats.dailySeries(14);
        String[] labels = new String[14];
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.add(java.util.Calendar.DAY_OF_YEAR, -13);
        java.text.SimpleDateFormat dow = new java.text.SimpleDateFormat("EEEEE", I18n.locale());
        for (int i = 0; i < 14; i++) {
            labels[i] = dow.format(cal.getTime());
            cal.add(java.util.Calendar.DAY_OF_YEAR, 1);
        }
        statsChart(series, labels, 13);

        statsHeader("Habits");
        statsRow(I18n.t("Current streak"), null, days(stats.currentStreak()), 0, null);
        statsRow(I18n.t("Longest streak"), null, days(stats.longestStreak(0)), 0, null);
        statsRow(I18n.t("Daily average"), I18n.t("on days you tune in"), duration(stats.averagePerActiveDay(30)), 0, null);
        statsSplit(stats.total(false), stats.total(true));

        statsHeader("Data used");
        statsRow(I18n.t("Today"), null, Stats.formatBytes(stats.lastDaysBytes(1)), 0, null);
        statsRow(I18n.t("Last 7 days"), null, Stats.formatBytes(stats.lastDaysBytes(7)), 0, null);
        statsRow(I18n.t("This month"), null, Stats.formatBytes(stats.thisMonthBytes()), 0, null);
        statsRow(I18n.t("Total"), dataSplitSub(stats.totalBytes(false), stats.totalBytes(true)),
                Stats.formatBytes(stats.totalBytes()), 0, null);

        for (boolean radio : new boolean[]{false, true}) {
            statsHeader(radio ? "Radio" : "Live TV");
            statsRow(I18n.t(radio ? "Listened in total" : "Watched in total"), null, duration(stats.total(radio)), 0, null);
            statsRow(I18n.t("Last 7 days"), null, duration(stats.lastDays(7, radio)), 0, null);
            statsRow(I18n.t(radio ? "Stations listened to" : "Channels watched"), null,
                    String.valueOf(stats.count(radio)), 0, null);
            statsHeader(radio ? "Most played stations" : "Most watched channels");
            statsTopList(stats.plays(radio, 0, Stats.TOP));
        }

        List<Map.Entry<String, Long>> explored = stats.countriesBy(0, 0);
        if (!explored.isEmpty()) {
            statsHeader("Top countries");
            statsRow("🌍  " + I18n.t("Countries explored"), I18n.t("OK to see them on the globe"),
                    String.valueOf(explored.size()), 0, this::showExploredGlobe);
            List<Map.Entry<String, Long>> top = explored.size() > Stats.TOP ? explored.subList(0, Stats.TOP) : explored;
            for (Map.Entry<String, Long> c : top) {
                statsRow(place(c.getKey()), null, duration(c.getValue()), (float) c.getValue() / top.get(0).getValue(), null);
            }
        }

        statsOverlay.setVisibility(View.VISIBLE);
        markMenu();
        statsShown();
    }

    private static String dataSplitSub(long tvB, long radioB) {
        if (tvB <= 0 || radioB <= 0) return null;
        return I18n.t("Live TV") + " " + Stats.formatBytes(tvB) + Channel.KINDS + I18n.t("Radio") + " " + Stats.formatBytes(radioB);
    }

    /** The yearly recap: time, days, streak, month by month, busiest month and day, favourites. */
    private void showRecap() {
        int y = year();
        startStats(true, "✨  " + I18n.f("Your %d in WorldTV", y)); // which year it is
        long tv = stats.yearTotal(y, false), radio = stats.yearTotal(y, true);
        statsRow(I18n.t("Time tuned in"), null, duration(tv + radio), 0, null);
        statsSplit(tv, radio);
        statsRow(I18n.t("Data used"), dataSplitSub(stats.yearBytes(y, false), stats.yearBytes(y, true)),
                Stats.formatBytes(stats.yearBytes(y)), 0, null);
        statsRow(I18n.t("Days you tuned in"), null, days(stats.activeDays(y)), 0, null);
        statsRow(I18n.t("Longest streak"), null, days(stats.longestStreak(y)), 0, null);
        List<Map.Entry<String, Long>> countries = stats.countriesBy(y, 0);
        statsRow("🌍  " + I18n.t("Countries explored"), countries.isEmpty() ? null : I18n.t("OK to see them on the globe"),
                String.valueOf(countries.size()), 0, countries.isEmpty() ? null : this::showExploredGlobe);

        statsHeader("Month by month");
        List<long[]> months = stats.monthlySeries(y);
        String[] labels = new String[12];
        java.text.SimpleDateFormat mf = new java.text.SimpleDateFormat("LLLLL", I18n.locale());
        java.util.Calendar cal = java.util.Calendar.getInstance();
        int thisMonth = cal.get(java.util.Calendar.MONTH);
        for (int m = 0; m < 12; m++) {
            cal.set(y, m, 1);
            labels[m] = mf.format(cal.getTime());
        }
        statsChart(months, labels, thisMonth);
        int best = -1;
        long bestMs = 0;
        for (int m = 0; m < 12; m++) {
            long t = months.get(m)[0] + months.get(m)[1];
            if (t > bestMs) {
                bestMs = t;
                best = m;
            }
        }
        if (best >= 0) {
            cal.set(y, best, 1);
            String name = new java.text.SimpleDateFormat("LLLL", I18n.locale()).format(cal.getTime());
            statsRow(I18n.t("Busiest month"), I18n.capital(name),
                    duration(bestMs), 0, null);
        }
        String day = stats.busiestDay(y);
        if (day != null) {
            String label = day;
            try {
                java.util.Date d = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).parse(day);
                label = java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG, I18n.locale()).format(d);
            } catch (java.text.ParseException ignored) {
            }
            statsRow(I18n.t("Busiest day"), label, duration(stats.dayTotal(day)), 0, null);
        }

        statsHeader("Most watched channels");
        statsTopList(stats.plays(false, y, Stats.TOP));
        statsHeader("Most played stations");
        statsTopList(stats.plays(true, y, Stats.TOP));

        statsShown();
    }

    /** Ends a Stats page: its keys and the note under it, then back to its top. */
    private void statsShown() {
        showStatsKeys(null);
        TextView note = text(SUB_SP, MUTED, false);
        note.setPadding(dp(4), dp(20), 0, 0);
        note.setText(I18n.t("Stats are kept only on this TV."));
        statsCol.addView(note);
        statsScroll.scrollTo(0, 0);
        focusFirstStatsRow();
    }

    /**
     * Selects the first row that does something when it's on screen, so the first OK isn't lost (the recap
     * row on Stats). Otherwise the page itself has focus and ▼ scrolls to the rows.
     */
    private void focusFirstStatsRow() {
        statsScroll.requestFocus();
        lastStatsRow = null;
        statsScroll.post(() -> {
            if (statsOverlay.getVisibility() != View.VISIBLE || statsActions.isEmpty() || !statsScroll.isFocused()) return;
            View first = statsActions.get(0);
            if (first.getBottom() > statsScroll.getScrollY() + statsScroll.getHeight()) return;
            lastStatsRow = first;
            first.requestFocus();
        });
    }

    /**
     * ↑ / ↓ on the Stats page: move to the next row that does something if it's on screen (or just past
     * the edge); otherwise scroll the page. So you can read everything, and still pick a row.
     */
    private void statsMove(int dir) {
        View cur = getCurrentFocus();
        boolean onRow = cur != null && statsActions.contains(cur);
        View anchor = onRow ? cur : lastStatsRow != null && statsActions.contains(lastStatsRow) ? lastStatsRow : null;
        // Turning back after scrolling past a row picks that row again first.
        boolean anchorIsNext = !onRow && anchor != null && dir != statsLeaveDir;
        int top = statsScroll.getScrollY();
        int bottom = top + statsScroll.getHeight();
        int step = dp(140);
        View target = null;
        if (dir > 0) {
            // Rows below the last one selected (or below the top of the screen, if none was).
            int from = anchor == null ? top - 1 : anchorIsNext ? anchor.getTop() : anchor.getBottom();
            for (View r : statsActions) {
                if (r.getTop() >= from) {
                    target = r;
                    break;
                }
            }
            if (target != null && target.getBottom() > bottom + step) target = null;
        } else {
            int from = anchor == null ? bottom + 1 : anchorIsNext ? anchor.getBottom() : anchor.getTop();
            for (int i = statsActions.size() - 1; i >= 0; i--) {
                View r = statsActions.get(i);
                if (r.getBottom() <= from) {
                    target = r;
                    break;
                }
            }
            if (target != null && target.getTop() < top - step) target = null;
        }
        if (target != null) {
            lastStatsRow = target;
            target.requestFocus(); // the page scrolls to show it
        } else {
            if (!statsScroll.canScrollVertically(dir)) return; // nothing more to read that way: the row keeps the highlight
            if (onRow) {
                statsScroll.requestFocus();
                statsLeaveDir = dir;
            }
            statsScroll.smoothScrollBy(0, dir * step);
        }
    }

    private void hideStats() {
        closeStats();
        focusLeft();
    }

    /** Closes Stats for another place: the list under it is what the menu and its keys are about again. */
    private void closeStats() {
        statsOverlay.setVisibility(View.GONE);
        emptyStats();
        statsRecap = false;
        markMenu();
        updateHints(getCurrentFocus());
    }

    /** Opens the globe from Stats, with every country you've tuned in to highlighted. */
    private void showExploredGlobe() {
        whenGlobeLoaded(false, () -> {
            if (statsShowing() && !overlayOverPage()) showExploredGlobeLoaded();
        });
    }

    private void showExploredGlobeLoaded() {
        exploredYear = statsRecap ? year() : 0;
        int kind = exploredKind();
        List<Map.Entry<String, Long>> list = stats.countriesBy(exploredYear, 0, exploredRadio(kind));
        if (list.isEmpty()) { // nothing of that kind (yet): show both, and say so with the tab that's open
            list = stats.countriesBy(exploredYear, 0);
            kind = 0;
        }
        if (list.isEmpty()) return;
        exploredShownKind = kind;
        globeFromStats = true;
        explored = list;
        exploredIndex = 0;
        globe.setRanking(list);
        exploredTitle.setText(I18n.upper("Countries you've tuned in to") + Channel.KINDS + list.size());
        fillExploredRows();
        fillExploredFilters();
        globeCard.setVisibility(View.GONE);
        globeKeys.setVisibility(View.GONE); // the list there has its keys under it
        exploredPanel.setVisibility(View.VISIBLE);
        showGlobeLoaded(list.get(0).getKey());
    }

    private void buildExploredPanel() {
        exploredPanel = panel(vbox(), PANEL_SEE_THROUGH);
        exploredPanel.setVisibility(View.GONE);
        // TV and radio, TV, Radio: tabs, so the three fit in the panel's width in every language.
        exploredFilterRow = tabRow(exploredPanel, new String[]{kindIcon(false) + kindIcon(true) + " " + I18n.t("TV and radio"),
                kindIcon(false) + " " + I18n.t("TV"), kindIcon(true) + " " + I18n.t("Radio")}, this::setExploredKind);
        exploredTitle = overline(null);
        exploredTitle.setPadding(dp(4), 0, 0, dp(8));
        exploredPanel.addView(exploredTitle);
        exploredScroll = new ScrollView(this);
        exploredScroll.setVerticalScrollBarEnabled(false);
        exploredScroll.setFocusable(false);
        fadeEdges(exploredScroll, 40); // the row cut by the bottom fades out, as in the other lists
        exploredRows = vbox();
        exploredScroll.addView(exploredRows);
        exploredPanel.addView(exploredScroll, new LinearLayout.LayoutParams(MATCH, 0, 1));
        exploredKeysText = text(HINT_SP, MUTED, false);
        exploredKeysText.setPadding(dp(4), dp(10), 0, 0);
        exploredKeysText.setLineSpacing(dp(2), 1f);
        showExploredKeys(null);
        exploredPanel.addView(exploredKeysText);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(330), MATCH, Gravity.START);
        lp.setMargins(dp(20), dp(18), dp(20), dp(18));
        globeOverlay.addView(exploredPanel, lp);
    }

    private TextView exploredKeysText;

    /**
     * The keys under the countries you explored, or of the tabs over them while one has the highlight: a closed
     * one's name (only its icon shows; the open one names itself).
     */
    private void showExploredKeys(View f) {
        String tab = tabName(f, exploredFilterRow);
        boolean onTab = f != null && f.getParent() == exploredFilterRow;
        if (!onTab) globeKeysForNone = globe.selected() == null;
        UiWrites.setIfChanged(exploredKeysText, KeyHints.stacked(!onTab ? exploredKeys(globeZoomKey()) : new String[]{tab}));
        int lines = KeyHints.shown ? 5 : 0;
        if (exploredKeysText.getMinLines() != lines) exploredKeysText.setMinLines(lines); // the most its keys take (Hold OK's too): the list above never moves
        showKeysBox(exploredKeysText);
    }

    /** Which countries the list counts: 0 TV and radio, 1 TV, 2 radio. Kept between sessions, like other filters. */
    private int exploredKind() {
        return statePrefs.getInt("exploredKind", 0);
    }

    /** What countriesBy() and playsIn() are asked for, for a kind: null both, else whether radio. */
    private static Boolean exploredRadio(int kind) {
        return kind == 0 ? null : kind == 2;
    }

    private void fillExploredFilters() {
        openTab(exploredFilterRow, exploredShownKind);
        if (exploredFilterRow.hasFocus()) showExploredKeys(getCurrentFocus()); // the one now open names itself
    }

    /** The kind the list shows now (exploredKind(), unless there was nothing of that kind to show). */
    private int exploredShownKind;

    /** TV, radio or both: the list, the ranks and the lit countries follow; the highlighted country stays if it can. */
    private void setExploredKind(int kind) {
        if (kind == exploredShownKind) return; // already showing
        exploredShownKind = kind;
        if (kind != exploredKind()) statePrefs.edit().putInt("exploredKind", kind).apply();
        String keep = exploredIndex < explored.size() ? explored.get(exploredIndex).getKey() : null;
        explored = stats.countriesBy(exploredYear, 0, exploredRadio(kind));
        exploredIndex = 0;
        for (int i = 0; i < explored.size(); i++) if (explored.get(i).getKey().equals(keep)) exploredIndex = i;
        exploredTitle.setText(I18n.upper("Countries you've tuned in to") + Channel.KINDS + explored.size());
        fillExploredRows();
        fillExploredFilters();
        globe.setRanking(explored);
        lightGlobe();
        if (!explored.isEmpty()) globe.selectCode(explored.get(exploredIndex).getKey(), true);
    }

    private void focusExploredFilters() {
        View target = selectedChip(exploredFilterRow);
        (target != null ? target : exploredFilterRow.getChildAt(0)).requestFocus();
    }

    private void fillExploredRows() {
        exploredRows.removeAllViews();
        if (explored.isEmpty()) {
            TextView none = text(ROW_SP, MUTED, false);
            none.setText(I18n.t("Nothing yet"));
            none.setPadding(dp(14), dp(10), dp(14), dp(10));
            exploredRows.addView(none);
            return;
        }
        for (int i = 0; i < explored.size(); i++) {
            Map.Entry<String, Long> e = explored.get(i);
            LinearLayout row = cardRow();
            row.setPadding(row.getPaddingLeft(), dp(4), row.getPaddingRight(), dp(4)); // a long list in a short panel: rows closer
            TextView name = marquee(rowTitle(), false);
            name.setText((i + 1) + ".  " + place(e.getKey()));
            row.addView(name, new LinearLayout.LayoutParams(0, WRAP, 1));
            TextView time = text(SUB_SP, MUTED, false);
            time.setText(duration(e.getValue()));
            time.setPadding(dp(10), 0, 0, 0);
            row.addView(time);
            exploredRows.addView(row);
        }
        markExploredRow();
    }

    /** Highlights the country chosen in the list and keeps it in view: only the rows that change are touched. */
    private void markExploredRow() {
        View on = exploredRows.getChildAt(exploredIndex);
        if (on != exploredMarked) {
            if (exploredMarked != null) markExplored(exploredMarked, false);
            if (on != null) markExplored(on, true);
            exploredMarked = on;
        }
        exploredRows.post(() -> {
            View row = exploredRows.getChildAt(exploredIndex);
            if (row == null) return;
            int h = exploredScroll.getHeight(), y = exploredScroll.getScrollY();
            if (row.getTop() < y) exploredScroll.scrollTo(0, row.getTop());
            else if (row.getBottom() > y + h) exploredScroll.scrollTo(0, row.getBottom() - h);
        });
    }

    /** The explored list's highlighted row, and its highlight, made once and handed from row to row. */
    private View exploredMarked;
    private Drawable exploredHighlight;

    private void markExplored(View row, boolean on) {
        if (exploredHighlight == null) exploredHighlight = highlight();
        row.setBackground(on ? exploredHighlight : null); // as the highlighted row of every list
        ((TextView) ((LinearLayout) row).getChildAt(0)).setSelected(on); // a long name scrolls
        ((TextView) ((LinearLayout) row).getChildAt(1)).setTextColor(on ? Palette.GLOW_NOTE : MUTED);
    }

    /** ↑ ↓ in the list: the next country, and the globe turns to it. */
    private void moveExplored(int delta) {
        int i = Math.max(0, Math.min(explored.size() - 1, exploredIndex + delta));
        if (i == exploredIndex) return;
        exploredIndex = i;
        markExploredRow();
        globe.selectCode(explored.get(i).getKey(), true);
    }

    /** OK on a country you've explored: the channels and stations, stream by stream, you played there. */
    private void showExploredPlays() {
        if (exploredIndex >= explored.size()) return;
        String code = explored.get(exploredIndex).getKey();
        List<Stats.Play> plays = stats.playsIn(code, exploredYear, exploredRadio(exploredShownKind)); // as the list counts them
        List<Channel> playable = new ArrayList<>();
        List<String[]> items = new ArrayList<>();
        for (Stats.Play p : plays) {
            Channel c = statsChannel(p.entry, p.url);
            String value = c == null ? "" : String.valueOf(playable.size());
            if (c != null) playable.add(c);
            int at = c == null ? -1 : c.groupStream();
            String stream = p.stream == null ? "" : at < 0 ? p.stream.name : c.streamText(at);
            String label = kindIcon(p.entry.radio) + "  " + p.entry.name
                    + (stream == null || stream.isEmpty() || stream.equals(p.entry.name) ? "" : Channel.KINDS + stream)
                    + Channel.KINDS + duration(p.ms);
            items.add(new String[]{value, label, p.entry.name});
        }
        if (items.isEmpty()) return;
        showListPicker(place(code), items, items.size(), "\u0000", value -> { // nothing ticked
            if (value.isEmpty()) return; // no longer in any list
            playFromStats(playable, Integer.parseInt(value), globe, () -> {
                globeOverlay.setVisibility(View.GONE);
                leaveExploredGlobe(false);
            });
        }, globe);
    }

    /** Clears the Stats highlight from the globe; back to Stats unless a country was opened. */
    private void leaveExploredGlobe(boolean backToStats) {
        globeFromStats = false;
        explored = Collections.emptyList();
        exploredRows.removeAllViews();
        exploredPanel.setVisibility(View.GONE);
        globeCard.setVisibility(View.VISIBLE);
        globe.setRanking(java.util.Collections.emptyList());
        if (backToStats) {
            statsOverlay.setVisibility(View.VISIBLE);
            markMenu(); // a list may have been opened again under the globe
            focusStats();
        } else {
            closeStats();
        }
    }

    private boolean settingsShowing() {
        return settingsOverlay != null && settingsOverlay.getVisibility() == View.VISIBLE;
    }

    private void showSettings() {
        if (fullscreen) return;
        if (!settingsShowing()) closePage(); // one page beside the menu at a time
        finishSettings();
        showSettingsAsTheyAre();
        settingsOverlay.setVisibility(View.VISIBLE);
        markMenu();
        settingsScroll.scrollTo(0, 0);
        settingsFocusIndex = 0;
        selectSettingsSection(0); // always from the top, not where it was left (owner, 2026-12-29)
        focusSettingsNav();
        // After a change of language the screen isn't up yet, and older TVs don't tell the focus listener then.
        setLeftCollapsed(true);
        foldSettingsSide(false);
        alignSettingsNav();
        showSettingsKeys(getCurrentFocus());
    }

    /** Where the Guide was when Settings was opened from it; null when it wasn't. */
    private GuidePlace guidePlace;

    /** A row of the Guide, how far down it is, and the times in view and highlighted. */
    private final class GuidePlace {
        private final Channel row = guideChannel();
        private final int top = guideList.getSelectedView() == null ? 0 : guideList.getSelectedView().getTop();
        private final long from = guideFrom, cursor = guideCursor;

        /** The Guide, opened again, is there once more, as far as it still lists that channel and that time. */
        void goBack() {
            int at = row == null ? -1 : indexOfKey(guideChannels, row.key());
            if (at < 0) return;
            guideFrom = from;
            guideCursor = Math.min(cursor, System.currentTimeMillis() + guide.aheadMs());
            guideAimed = row.key(); // a search doesn't aim at its program anew
            guideList.setSelectionFromTop(at, top);
            refreshGuide();
        }
    }

    /** The page Settings was opened from (the Guide, the globe or Stats), or -1: a list, which is still there under it. */
    private int settingsFrom = -1;

    /**
     * BACK from Settings' sections: Settings goes away and the menu is there, on its entry (owner, 2026-12-29: "it should
     * just disappear"), over the page Settings was opened from. Only a list was still there: from the Guide it was always the
     * last list opened, whichever that was (owner, the same day: "always takes you to my channels").
     */
    private void leaveSettings() {
        int entry = menuRowShown();
        openMenu(); // first: hiding what has the highlight would send it anywhere
        leftList.setSelection(entry);
        closeSettings();
        if (settingsFrom == Group.STATS) showStats();
        else if (settingsFrom == Group.GUIDE && !radioMode) {
            showGuide();
            if (guidePlace != null) guidePlace.goBack();
        }
        else if (settingsFrom == Group.GLOBE && globe.isLoaded(globeHasTimes())) showGlobe();
        if (!pageShowing()) return;
        backToMenu(); // the page took the highlight
        pageFilterAt = -1; // from the menu into its rows, not a filter
        leftList.setSelection(entry);
    }

    /** Closes Settings for another place: the list under it is what the menu and its keys are about again. */
    private void closeSettings() {
        settingsOverlay.setVisibility(View.GONE);
        markMenu();
        updateHints(getCurrentFocus());
    }

    private void buildGlobe() {
        globeOverlay = new Page();
        globeOverlay.setVisibility(View.GONE);
        globe = new GlobeView(this);
        globeOverlay.addView(globe, new FrameLayout.LayoutParams(MATCH, MATCH));
        // With its filters it is as wide as the room the globe keeps clear for it, whichever of them shows its name (owner,
        // 2026-12-29: "stays the same size when moving through all the filters"). Never wider, in any language: its text
        // wraps instead of moving the globe.
        LinearLayout info = panel(new LinearLayout(this) {
            @Override
            protected void onMeasure(int widthSpec, int heightSpec) {
                int most = dp(GLOBE_CARD_RESERVE_DP);
                if (MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED || MeasureSpec.getSize(widthSpec) > most) {
                    widthSpec = MeasureSpec.makeMeasureSpec(most, globeFromStats ? MeasureSpec.AT_MOST : MeasureSpec.EXACTLY);
                }
                super.onMeasure(widthSpec, heightSpec);
            }
        }, PANEL_SEE_THROUGH);
        info.setOrientation(LinearLayout.VERTICAL);
        globeName = marquee(text(HEADING_SP, TEXT, true), true);
        globeMeta = text(SUB_SP, MUTED, false); // keeps its place with nothing to say, so the card stays as high
        globeKeys = text(HINT_SP, MUTED, false);
        globeKeys.setLineSpacing(dp(2), 1f);
        globeFilterRow = new ChipRow(); // the card is narrow: its chips are always seen whole (owner, 2026-12-18)
        Tray globeTray = new Tray();
        globeTray.addView(globeFilterRow, new LinearLayout.LayoutParams(0, WRAP, 1));
        globeTray.outline.setColor(BG); // a well in the card, as the TV / Radio switch is in the menu: as dark as the other pages' filters lie (owner, 2026-12-29)
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(MATCH, WRAP);
        tlp.bottomMargin = dp(12);
        info.addView(globeTray, tlp); // at the top, so holding ▲ reaches them
        globeName.setPadding(0, dp(3), 0, dp(3));
        info.addView(globeName);
        info.addView(globeMeta);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP | Gravity.START);
        ilp.setMargins(dp(20), dp(18), dp(20), dp(18));
        globeOverlay.addView(info, ilp);
        globeCard = info;
        // Its keys have a pane of their own in the corner under it, as wide as they need (owner, 2026-12-30: "move them to their
        // own pane in the bottom left so the other pane is smaller"), with the outline all keys have, on the pages' black as the
        // others lie (owner, 2026-12-31: "don't have a black background like all the other hints"; as see-through as the card until then).
        keysBox(globeKeys, 0, 0);
        globeKeys.setBackground(round(BG, MENU_EDGE, dp(1), TRAY_RADIUS));
        globeKeys.setMaxWidth(dp(GLOBE_CARD_RESERVE_DP)); // no wider than the globe keeps clear on this side
        FrameLayout.LayoutParams klp = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM | Gravity.START);
        klp.setMargins(dp(20), dp(18), dp(20), dp(18));
        globeOverlay.addView(globeKeys, klp);
        buildExploredPanel();
        // The chosen country is centred beside whichever shows, clear of the card at its widest (a filter's name shown).
        globe.setCovers(dp(GLOBE_CARD_RESERVE_DP), globeCard, exploredPanel);
        globe.setListener(c -> {
            // Hold OK zooms only with a country chosen: its key comes and goes with that, not on every hop.
            if ((c == null) != globeKeysForNone) {
                if (globeFromStats) showExploredKeys(getCurrentFocus());
                else if (globe.hasFocus()) showGlobeKeys(false);
            }
            if (c == null) { // All countries
                // Only then "Select a country": beside a chosen one it read as if there were none (owner, 2026-12-31, mock-up 2).
                UiWrites.setIfChanged(globeName, "🌍  " + I18n.t("Select a country"));
                int total = globeTotal();
                UiWrites.setIfChanged(globeMeta, total > 0 ? I18n.f("%s in all countries", globeHas(total))
                        : total == 0 && globeFiltered() ? I18n.t(radioMode ? "No stations found." : "No channels match these filters") : "");
                fillGlobeFilters();
                return;
            }
            Group g = c.group;
            UiWrites.setIfChanged(globeName, g != null ? g.label : c.name);
            int n = g == null ? 0 : globeCount(g);
            String has = n > 0 ? globeHas(n) : g == null || globeFromStats ? ""
                    : radioMode ? radioLeavesOut(g, "") ? I18n.t("No stations found.") : ""
                    : globeFiltered() ? I18n.t("No channels match these filters") : "";
            int rank = globe.rank(c.code);
            String time = rank > 0 ? "#" + rank + Channel.KINDS + duration(globe.timeAt(rank)) : "";
            UiWrites.setIfChanged(globeMeta, time.isEmpty() ? has : time); // times are only on Stats' globe, which has no such remark
            fillGlobeFilters(); // the country chip follows the globe
        });
        root.addView(globeOverlay, root.indexOfChild(menuLayer), besideTheRail()); // beside the menu too (owner, 2026-12-18)
    }

    /** What the number of a country's channels or stations is, in words: "10 channels", "10 new channels" with Recently added on. */
    private String globeHas(int n) {
        return addedOnly(radioMode) ? I18n.countNew(n, radioMode) : I18n.count(n, radioMode);
    }

    private boolean globeShowing() {
        return globeOverlay != null && globeOverlay.getVisibility() == View.VISIBLE;
    }

    /**
     * The map is loaded ahead once the highlight has rested on the Globe in the menu this long, so OK on it opens the
     * globe sooner on a slow TV; passing over it on the way elsewhere (or the menu's own highlight) loads nothing.
     */
    static final int GLOBE_PRELOAD_REST_MS = 300;
    private static final Runnable GLOBE_PRELOAD = () -> { };
    private final Runnable preloadGlobeSoon = () -> {
        int at = leftList.getSelectedItemPosition();
        if (leftList.hasFocus() && at >= 0 && at < groups.size() && groups.get(at).type == Group.GLOBE
                && !globe.isLoaded(globeHasTimes()) && !globeLoading) {
            whenGlobeLoaded(globeHasTimes(), GLOBE_PRELOAD);
        }
    };

    /** Opens the globe on the current country (or this TV's country), for whichever mode is active. */
    private void showGlobe() {
        showGlobe(null);
    }

    private void showGlobe(String startCode) {
        whenGlobeLoaded(globeHasTimes(), () -> {
            if (!fullscreen && !anyOverlayShowing()) showGlobeLoaded(startCode);
        });
    }

    /**
     * Opens a globe once the map is there (it loads the first time). Until then nothing on screen changes, and the last
     * one asked for counts; open itself checks that nothing it would cover has been opened meanwhile.
     *
     * @param zones with the time zones inside countries too, for a globe with times
     */
    private void whenGlobeLoaded(boolean zones, Runnable open) {
        if (globe.isLoaded(zones)) {
            open.run();
            return;
        }
        globeNext = open;
        globeNextZones = zones;
        if (open != GLOBE_PRELOAD) busy.start("globe", I18n.t("Loading…")); // asked for: it says so if it takes a while
        if (globeLoading) return;
        globeLoading = true;
        runBg(() -> {
            boolean ok = true;
            try {
                globe.load(zones);
            } catch (Exception e) {
                ok = false;
            }
            final boolean loadedOk = ok;
            postUi(() -> {
                globeLoading = false;
                busy.done("globe");
                Runnable next = globeNext;
                globeNext = null;
                if (loadedOk) whenGlobeLoaded(globeNextZones, next); // again for the time zones, if they were asked for meanwhile
                else if (next != GLOBE_PRELOAD) toast(I18n.t("Couldn't load the map")); // ahead of time, it says nothing
            });
        });
    }

    /** Something else was chosen while the globe somebody asked for was still loading: it doesn't open over that. */
    private void leaveGlobeLoading() {
        if (globeNext == null || globeNext == GLOBE_PRELOAD) return;
        globeNext = GLOBE_PRELOAD;
        busy.done("globe");
    }

    /** Lights the globe's countries, with the time in each while its Time zones pill is on (owner, 2026-12-19). */
    private void lightGlobe() {
        globeLit = globeGroups();
        globe.setPrimeTimesOnly(primeOnly()); // with the Prime time filter on, only its times
        globe.setGroups(globeLit, globeTimes());
    }

    /** The globe's Time zones pill; not on Stats' globe, which has ranks. */
    private boolean globeHasTimes() {
        return globeZones() && !globeFromStats;
    }

    /** How the globe writes the time in each country; null while it shows none, or hasn't loaded the time zones inside them yet. */
    private java.text.SimpleDateFormat globeTimes() {
        if (!globeHasTimes() || !globe.isLoaded(true)) return null;
        tellHome();
        return clockFormat();
    }

    /** Whether the globe shows times, how they are written or prime time may have changed while it is open. */
    private void tellGlobeTimes() {
        if (!globeShowing()) return;
        if (globe.isLoaded(globeHasTimes())) globe.setTimes(globeTimes());
        else whenGlobeLoaded(true, this::tellGlobeTimes); // the time zones inside countries aren't there yet
    }

    private void showGlobeLoaded(String startCode) {
        lightGlobe();
        if (!globe.hasAnyCountry()) {
            toast(radioMode ? I18n.t("The station list is still loading") : noTvListLine());
            if (globeFromStats) leaveExploredGlobe(true);
            return;
        }
        focusChannelsWhenLoaded = false;
        hideKeyboard();
        String start = startCode != null ? startCode
                : radioMode && radioBrowse.country() != null ? radioBrowse.country()
                : !radioMode && browseCountry != null ? browseCountry : deviceCountry();
        globeToFilters.reset();
        globeOk.reset();
        globe.farView(); // a close-up lasts until the globe closes
        showGlobeKeys(false);
        globeOverlay.setVisibility(View.VISIBLE);
        globe.requestFocus();
        if (globeFromStats) statsOverlay.setVisibility(View.GONE); // only now, so the list under it never shows
        markMenu();
        // With no country chosen in Search & browse the globe turns to the TV's own (owner, 2026-12-30; to none until then).
        // One without anything for the filters: All countries, no other country in its place (owner, the same day).
        String code = Util.isoCode(start);
        if (startCode == null && !globeFromStats && !globe.selectable(code)) globe.selectNone(false);
        else globe.selectCode(globeStart(code), false);
    }

    /** The countries to light up, by ISO code: on TV only those with channels for the filters in use. */
    private Map<String, Group> globeGroups() {
        globeCounts.clear();
        globeTvTotal = 0;
        Map<String, Group> byCode = new HashMap<>();
        if (globeFromStats) { // the countries you've tuned in to, TV and radio alike; no filters there
            for (Map.Entry<String, Long> e : explored) {
                byCode.put(e.getKey(), new Group(Group.COUNTRY, e.getKey(), place(e.getKey()), 0));
            }
            return byCode;
        }
        TvRepository.Data d = radioMode ? null : tv.data();
        if (d != null) {
            String cat = browseCategory;
            if (cat != null && !cat.isEmpty() && !d.byCategory.containsKey(cat)) cat = null; // gone since the last download
            forEachTvFiltered(d, null, cat, "", broadcastLang(), null, c -> {
                globeTvTotal++;
                if (c.country != null) globeCounts.merge(c.country, 1, Integer::sum);
            });
        }
        // If nothing matches the filters, the globe still lights every country (the count says so).
        boolean filtered = d != null && !globeCounts.isEmpty(), prime = false;
        Map<String, Integer> added = globeNewCounts();
        if (radioMode && toggled(true)) for (Group g : radioCountries) prime |= g.type == Group.COUNTRY && !radioLeavesOut(g, added);
        for (Group g : radioMode ? radioCountries : d != null ? d.countries : Collections.<Group>emptyList()) {
            if (g.type != Group.COUNTRY || filtered && !globeCounts.containsKey(g.id) || prime && radioLeavesOut(g, added)) continue;
            byCode.put(Util.isoCode(g.id), g);
        }
        return byCode;
    }

    /** The country to turn to: this one if it is lit, else the one with the most channels for the filters. */
    private String globeStart(String code) {
        if (globe.selectable(code)) return code;
        String best = code;
        int most = 0;
        Map<String, Integer> added = globeNewCounts();
        for (Map.Entry<String, Group> e : globeLit.entrySet()) {
            int n = radioMode ? addedOnly(true) ? globeCount(e.getValue(), added) : countOf(e.getValue(), true) : globeCounts.getOrDefault(e.getValue().id, 0);
            if (n > most && globe.selectable(e.getKey())) {
                most = n;
                best = e.getKey();
            }
        }
        return best;
    }

    /** The All countries row and chip, the same in every country filter. */
    static String allCountries() {
        return "🌍  " + I18n.t("All countries");
    }

    /** A country's number on the globe; for radio none with a genre set, which the directory's number knows nothing of. */
    private int globeCount(Group g) {
        return globeCount(g, globeNewCounts());
    }

    /** The same, with the new stations' counts got once for all the globe's countries. */
    private int globeCount(Group g, Map<String, Integer> added) {
        if (!radioMode) return globeCounts.getOrDefault(g.id, 0);
        return radioCountryCount(g, "", added);
    }

    private Map<String, Integer> globeNewCounts() {
        return radioMode ? newCounts("") : null;
    }

    /**
     * How many stations choosing a radio country shows. The directory only gives a country's total, so with a
     * genre or a search (fewer would show) there is no number; what was added last is all here.
     */
    private int radioCountryCount(Group g, String query) {
        return radioCountryCount(g, query, newCounts(query));
    }

    private int radioCountryCount(Group g, String query, Map<String, Integer> added) {
        if (radioLeavesOut(g, added)) return 0;
        if (addedOnly(true)) return added == null ? 0 : added.getOrDefault(g.id, 0);
        return radioCountShown(radioBrowse.genre(), query, countOf(g, true));
    }

    /** The same as a row of a country filter shows it: 0 where the filters leave nothing of it, nothing where the directory can't tell. */
    private String radioCount(Group g, String query, Map<String, Integer> added) {
        return radioLeavesOut(g, added) ? "0" : known(radioCountryCount(g, query, added));
    }

    static int radioCountShown(String genre, String query, int total) {
        return genre == null && query.trim().isEmpty() ? total : 0;
    }

    private Group globeCountry() {
        GlobeView.Country c = globe.selected();
        return c != null ? c.group : null;
    }

    /** The highlighted country's id, or null for All countries. */
    private String globeCountryId() {
        Group g = globeCountry();
        return g != null ? g.id : null;
    }

    /** The category on the globe: Search & browse's. */
    private String globeCategory() {
        return radioMode ? radioBrowse.genre() : browseCategory;
    }

    private boolean globeFiltered() {
        return globeCategory() != null || !broadcastLang().equals("any") || toggled(radioMode);
    }

    private void showGlobeKeys(boolean filters) {
        if (globeFromStats) return; // the list there has its own, showExploredKeys
        if (!filters) globeKeysForNone = globe.selected() == null;
        UiWrites.setIfChanged(globeKeys, filters ? KeyHints.stacked(I18n.t("▼  go to globe"))
                : KeyHints.stacked(globeKeysForNone ? "◀ ▲ ▼ ▶  ·  " + I18n.t("Select a country") // "confusing what to do when you start on all countries" (owner, 2026-12-30)
                                : I18n.t("◀ ▲ ▼ ▶  change country"), // asked for again on 2026-12-31
                        I18n.t("Hold ◀  ·  jump to filters"), I18n.t(radioMode ? "OK  ·  view stations" : "OK  ·  view channels"), globeZoomKey()));
        showKeysBox(globeKeys);
    }

    /**
     * OK on the globe, its own or Stats': held, three times as close to the country or back out again (owner, 2026-12-21),
     * then its keys say what Hold OK does next; a press does what OK does when it is let go.
     */
    private void globeOkKey(KeyEvent e, boolean down, boolean up, Runnable keys, Runnable press) {
        if (!down && !up) return;
        int ok = globeOk.key(down, e.getRepeatCount(), e.isLongPress());
        if (ok == PressOrHold.HOLD) {
            if (globe.toggleCloseUp()) keys.run();
        } else if (ok == PressOrHold.PRESS) press.run();
    }

    /** Whether the globe's own keys (or Stats' list's) were last put up for no country chosen, without Hold OK's. */
    private boolean globeKeysForNone;

    /** What Hold OK does on the globe next; nothing with no country chosen (All countries), where it does nothing. */
    private String globeZoomKey() {
        return globe.selected() == null ? null : I18n.t(globe.closeUp() ? "Hold OK  ·  zoom out" : "Hold OK  ·  zoom in");
    }

    /** The keys of the menu open over the globe, in the pane of its keys, which moves beside the menu meanwhile. */
    private void showGlobeMenuKeys(View f) {
        List<String> h = new ArrayList<>();
        if (!menuKeys(f, h)) return;
        UiWrites.setIfChanged(globeKeys, KeyHints.stacked(h.toArray(new String[0])));
        showKeysBox(globeKeys);
    }

    /**
     * The filters at the top of the globe's card, as in Search & browse: the country follows the globe and
     * choosing one turns the globe to it; category and language light up only the countries that have some.
     */
    private void fillGlobeFilters() {
        setVisible(globeFilterRow, !globeFromStats);
        setVisible((View) globeFilterRow.getParent(), !globeFromStats); // with its tray
        if (globeFromStats) return;
        Group country = globeCountry();
        String lang = broadcastLang(), category = globeCategory();
        // ✕ is there whenever one is chosen, the country too (All countries is none), as in Search & browse.
        filterChips(globeFilterRow, country != null ? country.label : null, country != null, this::showGlobeCountries,
                category == null ? null : categoryLabel(category), this::showGlobeCategories,
                lang, this::showGlobeLanguages, this::showGlobeQualities,
                country != null || category != null || !lang.equals("any") || toggled(radioMode) ? this::clearGlobeFilters : null, null, null);
    }

    /**
     * The filters over a list (Search & browse, the pop-up, the globe, the Guide), alike everywhere: country,
     * category, broadcast language, quality (TV only), Recently added and Prime time, then Clear when {@code clear} is given,
     * then recent searches, then Random when {@code random} is given. Each shows only its icon (the country's flag
     * once chosen) until highlighted; the ones in use are lit.
     *
     * @param country  the country chip's text, or null for All countries
     * @param category the category chosen, or null for All categories
     * @param qualities opens the qualities to choose from; not for Radio, which has no pictures
     * @param recentOf whose recent searches to offer (the pop-up's or Search & browse's), or null for none
     * @param random   action for the 🎲 Random chip after Recent searches, or null for none (globe, Guide)
     */
    private void filterChips(LinearLayout row, String country, boolean countrySet, java.util.function.Consumer<View> countries,
            String category, java.util.function.Consumer<View> categories, String lang, java.util.function.Consumer<View> languages,
            java.util.function.Consumer<View> qualities, Runnable clear, Boolean recentOf, Runnable random) {
        String countryLabel = (country != null ? country : allCountries()) + "  ▾";
        String categoryLabel = "🏷  " + (category != null ? category : I18n.t("All categories")) + "  ▾";
        String langLabel = "🗣  " + (lang.equals("any") ? I18n.t("All languages") : broadcastLangName(lang)) + "  ▾";
        boolean recent = recentOf != null && !recentSearches(recentOf).isEmpty();
        boolean pop = row == splitPickerFilterRow, radioList = row != guideFilters && isRadioList(pop);
        String quality = radioList ? null : quality(), qualityLabel = radioList ? "" : "📶  " + qualityLabel(quality) + "  ▾";
        FilterChips now = new FilterChips(filterChipsShow(countryLabel, countrySet, categoryLabel, category != null,
                langLabel, !lang.equals("any"), primeOnly(), showsAdded(radioList), addedOnly(radioList), clear != null, recent, random != null,
                qualityLabel, quality != null), countries, categories, languages, qualities, clear, random);
        FilterChips before = row.getTag() instanceof FilterChips ? (FilterChips) row.getTag() : null;
        if (before != null && row.getChildCount() > 0 && sameChips(before.shows, now.shows)) {
            // The same chips: they stay, with the highlight. What they open may have changed (the results a
            // category counts), what they say (the country's name at each hop on the globe) and which are lit.
            row.setTag(now);
            if (before.shows.equals(now.shows)) return;
            showChip(row, "country", countryLabel, countrySet);
            showChip(row, "category", categoryLabel, category != null);
            showChip(row, "lang", langLabel, !lang.equals("any"));
            showChip(row, "quality", qualityLabel, quality != null);
            showChip(row, "added", null, addedOnly(radioList));
            showChip(row, "prime", null, primeOnly());
            return;
        }
        rebuildChips(row, () -> {
            row.setTag(now); // before the chips can take the focus
            View[] chips = new View[4];
            chips[0] = iconChip(row, "country", countryLabel, countrySet, () -> chipsOf(row).countries.accept(chips[0]));
            chips[1] = iconChip(row, "category", categoryLabel, category != null, () -> chipsOf(row).categories.accept(chips[1]));
            chips[2] = iconChip(row, "lang", langLabel, !lang.equals("any"), () -> chipsOf(row).languages.accept(chips[2]));
            if (!radioList) { // right after language (owner, 2026-12-31)
                chips[3] = iconChip(row, "quality", qualityLabel, quality != null, () -> chipsOf(row).qualities.accept(chips[3]));
            }
            if (showsAdded(radioList)) { // right before Prime time (owner, 2026-12-20)
                iconChip(row, "added", "🆕  " + I18n.t("Recently added"), addedOnly(radioList), () -> {
                    setAddedOnly(!addedOnly(radioList));
                    toggleChanged(pop);
                });
            }
            iconChip(row, "prime", "🌇  " + I18n.t("Prime time"), primeOnly(), () -> {
                setPrimeOnly(!primeOnly());
                toggleChanged(pop);
            });
            if (clear != null) iconChip(row, "clear", "✕  " + I18n.t("Clear"), false, () -> chipsOf(row).clear.run());
            if (recent) addRecentSearchesChip(row, recentOf);
            if (random != null) randomChip(row, () -> chipsOf(row).random.run());
            if (row == globeFilterRow) { // how the globe is drawn, not a filter: at the very end, after Clear, which leaves it (owner, 2026-12-20)
                View[] zones = new View[1];
                zones[0] = iconChip(row, "zones", "🕒  " + I18n.t("Time zones"), globeZones(), () -> toggleGlobeZones(zones[0]));
            }
        });
    }

    /** 🎲 Random, the last icon of its row: plays something from the list under it. */
    private void randomChip(LinearLayout row, Runnable play) {
        iconChip(row, "random", "🎲  " + I18n.t("Random"), false, play);
    }

    /**
     * What a row of filter chips shows, and what its chips do: filterChips() builds the chips again only when what
     * they show changes. The latest call's actions are used, so chips kept from an earlier call act on what is
     * listed now. A row's tag; any other rebuild of the row (rebuildChips) drops it.
     */
    private static final class FilterChips {
        final String shows;
        final java.util.function.Consumer<View> countries, categories, languages, qualities;
        final Runnable clear, random;

        FilterChips(String shows, java.util.function.Consumer<View> countries, java.util.function.Consumer<View> categories,
                    java.util.function.Consumer<View> languages, java.util.function.Consumer<View> qualities, Runnable clear, Runnable random) {
            this.shows = shows;
            this.countries = countries;
            this.categories = categories;
            this.languages = languages;
            this.qualities = qualities;
            this.clear = clear;
            this.random = random;
        }

        /** The same chips with nothing to do, and nothing held on to: for a row out of sight until it is filled again. */
        FilterChips idle() {
            return new FilterChips(shows, v -> { }, v -> { }, v -> { }, v -> { }, () -> { }, () -> { });
        }
    }

    private static FilterChips chipsOf(LinearLayout row) {
        return (FilterChips) row.getTag();
    }

    /** Everything filter chips show: their labels (that of quality empty where it isn't there), which are lit, and whether Recently added, Clear, Recent searches and Random are there. */
    static String filterChipsShow(String country, boolean countrySet, String category, boolean categorySet,
                                  String lang, boolean langSet, boolean primeSet, boolean added, boolean addedSet,
                                  boolean clear, boolean recent, boolean random, String quality, boolean qualitySet) {
        char gap = '\0'; // in no label
        return country + gap + countrySet + gap + category + gap + categorySet + gap + lang + gap + langSet
                + gap + primeSet + gap + added + gap + addedSet + gap + clear + gap + recent + gap + random
                + gap + quality + gap + qualitySet;
    }

    /** Whether two rows of filter chips ({@link #filterChipsShow}) have the same chips: Quality, Recently added, Clear, Recent searches and Random there or not. */
    static boolean sameChips(String shows, String other) {
        String[] a = shows.split("\0"), b = other.split("\0");
        return a.length == b.length && a[7].equals(b[7]) && a[9].equals(b[9]) && a[10].equals(b[10]) && a[11].equals(b[11])
                && a[12].isEmpty() == b[12].isEmpty();
    }

    /** Brings a filter chip that stays up to date: what it says (null: as before) and whether it is lit. */
    private static void showChip(LinearLayout row, String tag, String label, boolean lit) {
        View chip = row.findViewWithTag(tag);
        if (chip == null) return;
        if (label != null && !label.contentEquals(chip.getContentDescription())) {
            chip.setContentDescription(label);
            showName(chip, chip.isFocused());
        }
        if (chip.isSelected() != lit) chip.setSelected(lit);
    }

    /** Holding ▲ on the globe: to the filter that is set, else the country. */
    private void focusGlobeFilters() {
        if (globeFilterRow.getVisibility() != View.VISIBLE || globeFilterRow.getChildCount() == 0) return;
        View target = globeFilterRow.getChildAt(0);
        for (int i = 1; i < globeFilterRow.getChildCount(); i++) {
            // Time zones lit isn't a filter that is set.
            if (globeFilterRow.getChildAt(i).isSelected() && !"zones".equals(globeFilterRow.getChildAt(i).getTag())) {
                target = globeFilterRow.getChildAt(i);
                break;
            }
        }
        target.requestFocus(); // the focus listener shows the filters' keys
    }

    private void focusGlobe() {
        globe.requestFocus(); // the focus listener shows its keys
    }

    /** The country drop-down: All countries (the whole earth), then the lit countries; choosing one turns the globe to it. */
    private void showGlobeCountries(View chip) {
        List<String[]> items = new ArrayList<>();
        Map<String, Integer> added = globeNewCounts();
        for (Map.Entry<String, Group> e : globeLit.entrySet()) {
            if (!globe.selectable(e.getKey())) continue;
            Group g = e.getValue();
            items.add(new String[]{e.getKey(), g.label, g.name(), radioMode ? radioCount(g, "", added) : String.valueOf(globeCount(g, added))});
        }
        items.sort((a, b) -> I18n.compare(a[2], b[2]));
        items.add(0, new String[]{"*", allCountries(), "", totalKnown(globeTotal())});
        GlobeView.Country now = globe.selected();
        showCountryPicker(items, now != null ? now.code : null, this::chooseGlobeCountry, chip);
    }

    /** How many All countries shows, as Search & browse would, with the filters in use; -1 when radio's directory can't tell. */
    private int globeTotal() {
        return radioMode ? radioTotal("", globeNewCounts()) : globeTvTotal;
    }

    /** How many stations All countries shows, on the globe and in Radio's country filters, with this search and the filters in use; -1 when the directory can't tell. */
    private int radioTotal(String query, Map<String, Integer> added) {
        if (added != null) return added.getOrDefault(ALL, 0);
        if (toggled(true) || radioBrowse.genre() != null || !broadcastLang().equals("any") || !query.trim().isEmpty() || radioCountries.isEmpty()) return -1;
        // Every station, unless some are hidden, which the directory's number knows nothing of (as countOf).
        boolean hidden = on("hideFailed", false) && stats.hasFailing() && !stats.radioFailedIn().isEmpty();
        return hidden ? -1 : stationsIn(radioCountries);
    }

    /** All countries' count as its row shows it: 0 too, nothing where the directory can't tell. */
    private static String totalKnown(int total) {
        return total < 0 ? "" : String.valueOf(total);
    }

    /**
     * The country drop-down on the globe: turns to it, and it becomes Search & browse's country, like its other filters.
     * All countries zooms out to the whole earth, with none chosen, and Search & browse shows every country.
     */
    private void chooseGlobeCountry(String code) {
        if (code.equals("*")) globe.selectNone(true);
        else globe.selectCode(code, true);
        browseGlobeCountry();
        if (onSearchPage()) reopenCurrentGroup();
    }

    /** The category drop-down on the globe: the highlighted country's, which Search & browse then shows with it. */
    private void chooseGlobeCategory(String value) {
        String v = value.equals("*") ? null : value;
        browseGlobeCountry(); // the country first, so it can't drop the new category as one it lacks
        if (radioMode) {
            radioBrowse.genre(v);
        } else {
            browseCategory = v;
            saveBrowse();
        }
        if (onSearchPage()) reopenCurrentGroup();
        refreshGlobe();
    }

    /**
     * A filter chosen on the globe is the highlighted country's: Search & browse gets that country too, TV and radio
     * alike; All countries (none highlighted) for every one.
     */
    private void browseGlobeCountry() {
        String id = globeCountryId();
        if (radioMode) radioBrowse.country(id);
        else setBrowseCountry(id);
    }

    /** The category drop-down: what the highlighted country has, TV and radio alike, with numbers where they are known. */
    private void showGlobeCategories(View chip) {
        String country = globeCountryId(); // null: All countries
        if (radioMode) {
            String now = radioBrowse.genre();
            showFilterPicker("🏷  " + I18n.t("Category"), radioGenreItems(now,
                    radioStations(country, null, "", broadcastLang(), browseRadioBase)), 1, now == null ? "*" : now,
                    this::chooseGlobeCategory, chip);
            return;
        }
        TvRepository.Data d = tv.data();
        if (d == null) return;
        BrowseResult found = new BrowseResult();
        forEachTvFiltered(d, country, null, "", broadcastLang(), null, c -> countCategories(found, c));
        showFilterPicker("🏷  " + I18n.t("Category"), categoryItems(found, browseCategory), 1,
                browseCategory == null ? "*" : browseCategory, this::chooseGlobeCategory, chip);
    }

    /** The language drop-down on the globe: those of the highlighted country's channels or stations in the category chosen. */
    private void showGlobeLanguages(View chip) {
        String in = globeCountryId(), category = globeCategory();
        TvRepository.Data d = tv.data();
        showBroadcastLanguages(chip, radioMode ? radioLanguages(in, category, "", browseRadioBase)
                : d == null ? null : each -> forEachTvFiltered(d, in, category, "", "any", null, each), false);
    }

    private void showGlobeQualities(View chip) {
        TvRepository.Data d = tv.data();
        if (d != null) showQualities(chip, each -> forEachTvFiltered(d, globeCountryId(), browseCategory, "", broadcastLang(), null, null, each), false);
    }

    /** ✕ on the globe: every filter cleared, as ✕ in Search & browse does; the globe zooms out to All countries. */
    private void clearGlobeFilters() {
        clearBrowseFilters(radioMode);
        if (onSearchPage()) reopenCurrentGroup(); // the other lists have no filters
        refreshGlobe(true); // the countries lit for no filters, none picked: its listener draws the chips again, without ✕
        if (globeFilterRow.getChildCount() > 0) globeFilterRow.getChildAt(0).requestFocus(); // as Search & browse's ✕
    }

    /** After a filter changed on the globe: light up the countries that have something, keep the one highlighted. */
    private void refreshGlobe() {
        refreshGlobe(false);
    }

    /**
     * @param none zoom out to no country picked (the ✕): once, as turning back to the old country first drew the card
     *             and its chips twice
     */
    private void refreshGlobe(boolean none) {
        if (!globeShowing()) return;
        GlobeView.Country sel = globe.selected();
        lightGlobe();
        if ((none || sel == null) && globe.hasAnyCountry()) globe.selectNone(none); // All countries stays so, with the new count
        else globe.selectCode(globeStart(sel != null ? sel.code : Util.isoCode(deviceCountry())), false);
    }

    /**
     * A page that covers the whole screen (Settings, Stats, the companion website's, a long list to choose from,
     * the globe). While one is up the browse screen under it isn't drawn: coverBrowse().
     */
    private final class Page extends FrameLayout {
        Page() {
            super(MainActivity.this);
        }

        @Override
        public void setVisibility(int visibility) {
            if (visibility != VISIBLE && getVisibility() == VISIBLE && browse != null) {
                // The browse screen is back before the focus leaves this page, so it can go there as it always has.
                closingPage = this;
                coverBrowse();
                closingPage = null;
            }
            super.setVisibility(visibility);
            if (browse != null) coverBrowse(); // also when only its look changed (the list picker's)
        }
    }

    /** The Page on its way out, counted as gone already (Page.setVisibility). */
    private Page closingPage;

    /** Whether something covers the whole browse screen: full screen, the Guide, or a page that hides it all. */
    private boolean browseCovered() {
        return menuCovered() || longListShowing() || up(backupOverlay) || up(statsOverlay) || up(settingsOverlay) || guideShowing() || up(globeOverlay);
    }

    /** The same for the left menu, which stays beside the pages: Stats, Settings and what it opens, the Guide, the globe and the list of groups. */
    private boolean menuCovered() {
        return fullscreen || longListShowing() && !listPickerMenu;
    }

    /** A list of choices is open as a page, not as a pop-up over one. */
    private boolean longListShowing() {
        return up(listPickerOverlay) && listPickerOverlay.getBackground() != listPickerScrim;
    }

    private boolean up(View page) {
        return page != null && page != closingPage && page.getVisibility() == View.VISIBLE;
    }

    /**
     * Draws the browse screen only while nothing covers it. INVISIBLE, not GONE: it keeps its layout, so the
     * preview's place, the lists' positions and the rows to focus again stay as they are. A page hides it once
     * the page has the focus (the focus listener calls this again), so focus is never pulled from under a page
     * that is still opening; full screen and the Guide hide it at once, as they always have.
     */
    private void coverBrowse() {
        placeBusyNote(); // another page, with its keys elsewhere
        if (globe != null) globe.setCovered(longListShowing() || up(backupOverlay));
        boolean cover = browseCovered(), noMenu = menuCovered(), page = cover && !fullscreen && !guideShowing();
        if (page && (browse.hasFocus() || noMenu && menuLayer.hasFocus())) return;
        // The one with the focus goes last, so the focus moves on to the page and not to the other one.
        boolean menuLast = menuLayer.hasFocus();
        if (!menuLast) menuLayer.setVisibility(noMenu ? View.INVISIBLE : View.VISIBLE);
        boolean wasCovered = browse.getVisibility() != View.VISIBLE;
        browse.setVisibility(cover ? View.INVISIBLE : View.VISIBLE);
        if (cover && !wasCovered && !splitPickerShowing()) hideLetterBadge.run(); // the list's letter, shown until its stations come
        if (wasCovered && !cover) { // what was watched, and what is on now, while it was out of sight
            showWatched();
            showPreviewProgram();
        }
        if (menuLast) menuLayer.setVisibility(noMenu ? View.INVISIBLE : View.VISIBLE);
        // A page has its own background, and one stream in full screen covers the screen with its box: the screen's
        // would be painted for nothing. Multi-view keeps it, for the gaps its grid leaves.
        root.setBackground(page || fullscreen && !multiView() ? null : rootBackground);
        previewFrame.setVisibility(page || fullscreen ? View.GONE : View.VISIBLE);
        // Captions under a page would draw the screen again with each one, for nobody to see. (The Guide shows the preview.)
        boolean hidden = longListShowing() || up(backupOverlay) || !fullscreen && (up(statsOverlay) || up(settingsOverlay) || up(globeOverlay));
        if (hidden == captionsCovered) return;
        captionsCovered = hidden;
        for (Pane p : panes) if (p != null) p.coverCaptions();
    }

    /** A page covers what is playing: its captions wait until it is in sight again. */
    private boolean captionsCovered;

    /** The screen's background, under the browse screen and the Guide: black, with no glow behind the preview (owner, 2026-12-30: "remove the blue glow behind the preview frame too"). */
    private Drawable rootBackground;
    /** The frame around the preview, there only while the preview is in sight. */
    private View previewFrame;

    /** Back from the globe: to Stats, for its own globe, or to the list. */
    private void hideGlobe() {
        boolean fromStats = globeFromStats;
        closeGlobe(true);
        if (!fromStats) focusLeft();
    }

    /** The globe's card and the pane with its keys, moved to the right by this much. */
    private void putGlobePanes(float aside) {
        for (View pane : new View[]{globeCard, globeKeys}) if (pane.getTranslationX() != aside) pane.setTranslationX(aside);
    }

    /** Closes the globe for another place: Stats' globe closes Stats with it. */
    private void closeGlobe() {
        closeGlobe(false);
    }

    private void closeGlobe(boolean backToStats) {
        pageFilterAt = -1;
        // Stats first, when its globe goes back to it: with neither there for a moment, the list under them was
        // shown and filled for nothing.
        if (globeFromStats && backToStats) statsOverlay.setVisibility(View.VISIBLE);
        globeOverlay.setVisibility(View.GONE);
        putGlobePanes(0);
        if (globeFromStats) leaveExploredGlobe(backToStats);
        else markMenu();
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    /** What had the highlight last, as the focus listener in buildUi saw it. */
    private View lastFocus;

    /** Focusable rows whose long titles scroll while the row has focus (focus selects them). */
    private final Map<View, Boolean> marqueeRows = new java.util.WeakHashMap<>();

    /**
     * The cards, chips and buttons that grow a little while highlighted (rows inside a list don't: the list's
     * highlight marks them). Forgotten with their screens.
     */
    private final java.util.Set<View> liftable = Collections.newSetFromMap(new java.util.WeakHashMap<>());
    /** How much a highlighted card, chip or button grows, and how fast. */
    private static final float LIFT = 1.03f;
    private static final int LIFT_MS = 120;
    /** The room card rows and chips leave at their sides for that growth (cardGap, browseChip). */
    private static final int LIFT_ROOM_DP = 4;

    /**
     * Grows a highlighted card, chip or button, or settles it back, by animating its scale alone: drawn larger, no
     * new layout. It grows no further than the room around it in its parent, so its ring is never cut off. Starts
     * nothing when the view is already where it should be, and replaces a running animation instead of adding one.
     */
    private void lift(View v, boolean up) {
        if (up && v.getWidth() == 0) {
            liftOnceLaidOut(v); // highlighted before its first layout (a pop-up's button): its room isn't known yet
            return;
        }
        float to = up ? liftScale(v) : 1f;
        ViewPropertyAnimator anim = v.animate();
        anim.cancel(); // stops at the scale reached, to go on from there
        if (v.getScaleX() == to && v.getScaleY() == to) return;
        if (Build.VERSION.SDK_INT >= 26 && !android.animation.ValueAnimator.areAnimatorsEnabled()) {
            v.setScaleX(to); // animations are off on this TV: straight there
            v.setScaleY(to);
            return;
        }
        anim.scaleX(to).scaleY(to).setDuration(LIFT_MS).start();
    }

    /** The views waiting for their first layout to lift (liftOnceLaidOut), each only once. */
    private final java.util.Set<View> liftWhenLaidOut = Collections.newSetFromMap(new java.util.WeakHashMap<>());

    /** Lifts {@code v} after its next layout if it still has the highlight then; tried once, never again by itself. */
    private void liftOnceLaidOut(View v) {
        if (!liftWhenLaidOut.add(v)) return;
        v.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View view, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                view.removeOnLayoutChangeListener(this);
                liftWhenLaidOut.remove(view);
                if (view.isFocused() && view.getWidth() > 0) lift(view, true);
            }
        });
    }

    /** LIFT, or less where the view's parent (inside its padding, when it clips there) leaves less room around it. */
    private static float liftScale(View v) {
        if (!(v.getParent() instanceof ViewGroup) || v.getWidth() == 0 || v.getHeight() == 0) return 1f;
        ViewGroup p = (ViewGroup) v.getParent();
        boolean pad = p.getClipToPadding();
        int x = Math.min(v.getLeft() - (pad ? p.getPaddingLeft() : 0), p.getWidth() - (pad ? p.getPaddingRight() : 0) - v.getRight());
        int y = Math.min(v.getTop() - (pad ? p.getPaddingTop() : 0), p.getHeight() - (pad ? p.getPaddingBottom() : 0) - v.getBottom());
        float most = Math.min(1f + 2f * x / v.getWidth(), 1f + 2f * y / v.getHeight());
        return Math.max(1f, Math.min(LIFT, most));
    }

    /** A title too long for its space scrolls instead of ending in "…" (ArrowText.scroll). @param t made by text() */
    private static TextView marquee(TextView t, boolean always) {
        ((ArrowText) t).scroll(always);
        return t;
    }

    /**
     * A row whose parts sit in its middle or fill its height. Not lined up by their letters, which measures a part that
     * takes the room left twice: the list in such a column made and measured its first row anew at every key press
     * (found 2026-12-30).
     */
    private LinearLayout hbox() {
        LinearLayout l = new LinearLayout(this);
        l.setBaselineAligned(false);
        return l;
    }

    private LinearLayout vbox() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    /**
     * What a page is, over all of it: the name it has in the menu (or in Settings' list of sections) with its icon, alike on
     * every page (owner, 2026-12-29, after an evening without: "the pages look weird without titles").
     */
    private TextView pageTitle(String iconAndName) {
        TextView t = marquee(text(TITLE_SP, TEXT, true), true);
        t.setText(iconAndName);
        t.setPadding(dp(6), 0, 0, dp(8));
        return t;
    }

    /** A page's title with its count at the right edge, level with it. */
    private TitleRow titled(TextView title, TextView count) {
        TitleRow row = new TitleRow(title, count, true);
        row.setPadding(title.getPaddingLeft(), 0, 0, title.getPaddingBottom());
        title.setPadding(0, 0, 0, 0);
        return row;
    }

    /** @param strong a title's, heading's, row title's or menu entry's weight (bold); else body text (regular) */
    private TextView text(float sp, int color, boolean strong) {
        TextView t = new ArrowText(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (strong) t.setTypeface(Palette.Type.STRONG);
        return t;
    }

    /** Without the room a font keeps over and under its letters, but for a little: Hindi's reach lower than Latin ones, Vietnamese accents higher. */
    private void tight(TextView t) {
        t.setIncludeFontPadding(false);
        t.setPadding(0, dp(2), 0, dp(1));
    }

    /** A card's, row's, tile's or field's shape (Palette.RADIUS). */
    private GradientDrawable round(int fill, int stroke, int strokeWidth) {
        return round(fill, stroke, strokeWidth, RADIUS);
    }

    /** @param radiusDp RADIUS, RADIUS_LG for a panel, or PILL for a fully round chip or button */
    private GradientDrawable round(int fill, int stroke, int strokeWidth, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radiusDp)); // a pill's is cut to half its height
        if (strokeWidth > 0) g.setStroke(strokeWidth, stroke);
        return g;
    }

    /** A full page's background (the browse screen, Settings, Stats…): plain, the cheapest there is to draw. */
    private static Drawable pageBackground() {
        return new ColorDrawable(BG);
    }

    /** How far the shadow of a side panel reaches over what is beside it. */
    private static final int SHADE_DP = 14;

    /** The full opacity of a panel; the globe's cards let more of the globe through. */
    private static final int PANEL_OPAQUE = POPUP >>> 24, PANEL_SEE_THROUGH = 0xD9;
    /** The width of a pop-up's card in the middle of the screen. */
    private static final int DIALOG_DP = 560;

    /** The shade under the hints at the bottom of full screen, so they read over any picture. */
    private static GradientDrawable bottomShade() {
        return new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xE6000000, 0x00000000});
    }

    /** Every panel's look, its surface and the room inside it: pop-ups, side panels, the globe's cards. */
    private <T extends View> T panel(T v, int alpha) {
        v.setBackground(round(Palette.alpha(POPUP, alpha), 0, 0, RADIUS_LG));
        panelRoom(v);
        return v;
    }

    /** The room inside every panel. */
    private void panelRoom(View v) {
        v.setPadding(dp(22), dp(20), dp(22), dp(20));
    }

    /** A title, as on every page (or, with popup, every pop-up and side panel). */
    private TextView titleText(boolean popup) {
        return text(popup ? POPUP_TITLE_SP : TITLE_SP, TEXT, true);
    }

    /** The hint under a title, with the gap to what follows. */
    private TextView hintText() {
        TextView h = text(HINT_SP, MUTED, false);
        h.setLineSpacing(dp(2), 1f);
        h.setPadding(0, dp(4), 0, dp(14));
        return h;
    }

    /** Between the title of a side panel over full screen and what is under it. */
    private static final int POPUP_HEAD_DP = 14;

    /** The room between a page's keys and the outline around them. */
    private static final int KEYS_SIDE = 12;

    /**
     * Puts the thin outline of the filters' row around a page's keys and the globe's (owner, 2026-12-29), at the bottom of
     * Change channel too (owner, the same day); every other pop-up too (owner, the same day). Only a line, nothing filled under the text. @return its place in a column, this far from what is over and under it
     */
    private LinearLayout.LayoutParams keysBox(TextView keys, int over, int under) {
        keys.setBackground(round(Color.TRANSPARENT, MENU_EDGE, dp(1), TRAY_RADIUS));
        keys.setPadding(dp(KEYS_SIDE), dp(7), dp(KEYS_SIDE), dp(7));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.setMargins(0, dp(over), 0, dp(under));
        return lp;
    }

    /** A screen's title with its hint under it, alike on every page and pop-up. @return {title, hint} */
    private TextView[] titleBlock(LinearLayout parent, CharSequence title, CharSequence hint, boolean popup) {
        TextView t = titleText(popup), h = hintText();
        t.setText(title);
        h.setText(hint);
        parent.addView(t);
        parent.addView(h);
        return new TextView[]{t, h};
    }

    /** A small upper-case heading over rows: Settings' groups, Stats' sections, the countries beside its globe. */
    private TextView overline(String label) {
        TextView t = text(SUB_SP, MUTED, true);
        t.setLetterSpacing(0.1f);
        if (label != null) t.setText(I18n.upper(label));
        return t;
    }

    /** A card row (Settings, the options, Stats, a list to choose from, a country found): one padding everywhere. */
    private LinearLayout cardRow() {
        LinearLayout row = hbox();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(CARD_ROOM_DP), dp(14), dp(CARD_ROOM_DP));
        return row;
    }

    /** The room over and under a card row's words. */
    private static final int CARD_ROOM_DP = 10;

    /**
     * How a card row sits in its column: 4 dp between rows, and room at its sides and ends for the highlighted
     * row to grow into ({@link #lift}).
     */
    private LinearLayout.LayoutParams cardGap() {
        return liftRoom(new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    /** Margins that leave a card, chip or button room to lift into: LIFT_ROOM_DP at its sides, 2 dp above and below. */
    private LinearLayout.LayoutParams liftRoom(LinearLayout.LayoutParams lp) {
        lp.setMargins(dp(LIFT_ROOM_DP), dp(2), dp(LIFT_ROOM_DP), dp(2));
        return lp;
    }

    /** A card row's title. */
    private TextView rowTitle() {
        return text(ROW_SP, TEXT, true);
    }

    /** A card row's title and the line under it, filling the row up to its value. @return {title, line} */
    private TextView[] rowTexts(LinearLayout row, int subColor) {
        LinearLayout texts = vbox();
        TextView title = rowTitle(), sub = text(SUB_SP, subColor, false);
        sub.setTextColor(rowColours(subColor));
        texts.addView(title);
        texts.addView(sub);
        row.addView(texts, new LinearLayout.LayoutParams(0, WRAP, 1));
        return new TextView[]{title, sub};
    }

    /** The value at a card row's right. */
    private TextView rowValue(LinearLayout row, int color) {
        TextView v = text(VALUE_SP, color, true);
        v.setTextColor(rowColours(color));
        v.setPadding(dp(12), 0, 0, 0);
        row.addView(v);
        return v;
    }

    /**
     * A label over the picture: the full-screen info's stream and quality, a multi-view pane's channel. While
     * activated (the pane you hear) it is ringed in ACCENT with white text; else it has a faint edge.
     */
    private TextView badge(int maxWidthDp) {
        TextView b = text(NOTE_SP, Color.WHITE, true);
        b.setSingleLine(true);
        b.setMaxWidth(dp(maxWidthDp));
        b.setPadding(dp(12), dp(6), dp(12), dp(6));
        b.setBackground(badgeBackground());
        b.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_activated}, {}}, new int[]{Color.WHITE, TEXT}));
        return b;
    }

    /** Squarish like the filters and switches (owner's walkthrough, 2026-12-29): a row's corners made a pill of anything this low. */
    private static final int BADGE_RADIUS = 7;

    /** A badge's background, its own (badges differ in size): the surface over the picture, ringed while activated. */
    private Drawable badgeBackground() {
        int fill = Palette.alpha(POPUP, 0xE0);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_activated}, round(fill, ACCENT, dp(1), BADGE_RADIUS));
        s.addState(new int[]{}, round(fill, EDGE, dp(1), BADGE_RADIUS));
        return s;
    }

    private TextView modeButton(String label) {
        TextView b = text(VALUE_SP, TEXT, true);
        ((ArrowText) b).icons(24f / 16, dp(4)); // as large as the entries' icons
        b.setText(label);
        b.setContentDescription(label); // its whole name, also while the folded menu shows only its icon
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(2), 0, dp(2), 0); // Greek's "Ραδιόφωνο" needs nearly all of its half
        b.setSingleLine(true);
        b.setFocusable(true);
        b.setClickable(true);
        styleInTray(b, RADIUS);
        return b;
    }

    /**
     * The look of what lies in a tray, the TV / Radio switch's halves and the filters and tabs alike (owner, 2026-12-29):
     * the one in use is solid blue (ringed white with the highlight on it), the highlighted one is lit in slate
     * and lifted, the rest lie plain.
     */
    private void styleInTray(TextView b, int radiusDp) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_selected, android.R.attr.state_focused}, round(PILL_ON, Color.WHITE, dp(2), radiusDp));
        s.addState(new int[]{android.R.attr.state_selected}, round(PILL_ON, 0, 0, radiusDp));
        s.addState(new int[]{android.R.attr.state_focused}, round(Palette.FOCUS_FILL, Palette.FOCUS_EDGE, dp(1), radiusDp)); // slate, not the blue of the one in use
        s.addState(new int[]{}, new ColorDrawable(Color.TRANSPARENT));
        b.setBackground(s);
        b.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_selected}, {android.R.attr.state_focused}, {}}, new int[]{Color.WHITE, TEXT, MUTED})); // pure white: its icon is all white on the blue (Icons.detail)
        liftable.add(b);
    }

    /** How round a filter in its tray is, and the tray: as far apart as the room between the two. */
    private static final int CHIP_RADIUS = 10, TRAY_RADIUS = 13;

    /**
     * What a row of filters or tabs lies in: one outline around all of them, as around the TV / Radio switch (owner,
     * 2026-12-29). It ends where they do, however wide the row's own room is, and is drawn again only when that changes.
     */
    private final class Tray extends LinearLayout {
        private final GradientDrawable outline = round(Color.TRANSPARENT, MENU_EDGE, dp(1), TRAY_RADIUS);
        private int end;
        /** A chip all alone has the outline at its own edge, not one more around it. */
        private final android.graphics.Rect alone = new android.graphics.Rect();
        private View only;
        private int chips;

        Tray() {
            super(MainActivity.this);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(dp(TRAY_HIGH_DP));
            setWillNotDraw(false);
        }

        /**
         * Gives 🔍 the room its row's chips came out with; that leaves theirs as it is, so once more is enough. Only a 🔍
         * that left the chips no room at all, sized for a far wider row, needs it twice (found 2026-12-30: beside a
         * program with a long description the Guide's filters ended short of the panel under them).
         */
        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            super.onMeasure(widthSpec, heightSpec);
            ChipRow row = led(this);
            if (row == null || row.lead.getVisibility() != VISIBLE) return;
            for (int more = 0; more < 2 && row.lead.getPaddingLeft() != row.side; more++) {
                row.lead.setPadding(row.side, row.lead.getPaddingTop(), row.side, row.lead.getPaddingBottom());
                super.onMeasure(widthSpec, heightSpec);
            }
        }

        /** The row of chips in v that shows and has 🔍 in front of it; null for none. */
        private ChipRow led(ViewGroup v) {
            for (int i = 0; i < v.getChildCount(); i++) {
                View c = v.getChildAt(i);
                if (c.getVisibility() == GONE || !(c instanceof ViewGroup)) continue;
                if (c instanceof ChipRow && ((ChipRow) c).lead != null) return (ChipRow) c;
                ChipRow in = led((ViewGroup) c);
                if (in != null) return in;
            }
            return null;
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            super.onLayout(changed, l, t, r, b);
            chips = 0;
            int now = endOf(this), left = alone.left, right = alone.right;
            if (chips == 1) {
                alone.set(0, 0, only.getWidth(), only.getHeight());
                offsetDescendantRectToMyCoords(only, alone);
            } else {
                alone.setEmpty();
            }
            only = null;
            if (now == end && alone.left == left && alone.right == right) return;
            end = now;
            outline.setCornerRadius(dp(alone.isEmpty() ? TRAY_RADIUS : CHIP_RADIUS));
            invalidate();
        }

        /** Where what shows in v ends, within v; 0 for nothing. */
        private int endOf(ViewGroup v) {
            int most = 0;
            for (int i = 0; i < v.getChildCount(); i++) {
                View c = v.getChildAt(i);
                if (c.getVisibility() == GONE) continue;
                if (c instanceof ChipRow && ((ChipRow) c).ends > 0) { // where its chips end up, wherever they glide from
                    chips += 2;
                    most = Math.max(most, c.getLeft() + ((ChipRow) c).ends);
                    continue;
                }
                boolean chip = !(c instanceof ViewGroup);
                if (chip) {
                    chips++;
                    only = c;
                }
                int in = chip ? c.getWidth() + ((MarginLayoutParams) c.getLayoutParams()).rightMargin : Math.min(c.getWidth(), endOf((ViewGroup) c));
                if (in > 0) most = Math.max(most, c.getLeft() + in);
            }
            return most;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (end == 0) return;
            if (alone.isEmpty()) outline.setBounds(0, 0, end, getHeight());
            else outline.setBounds(alone);
            outline.draw(canvas);
        }
    }

    private ListView list() {
        // An edge the highlighted row is at doesn't fade (fadeEdges): a list that opens further down has it at the very top.
        ListView lv = new ListView(this) {
            @Override protected float getTopFadingEdgeStrength() {
                View row = getSelectedView();
                return row != null && row.getTop() < getPaddingTop() + getVerticalFadingEdgeLength() ? 0 : super.getTopFadingEdgeStrength();
            }

            @Override protected float getBottomFadingEdgeStrength() {
                View row = getSelectedView();
                return row != null && row.getBottom() > getHeight() - getPaddingBottom() - getVerticalFadingEdgeLength() ? 0
                        : super.getBottomFadingEdgeStrength();
            }

            /**
             * A row cut off by the list's edge comes in whole before ▲ or ▼ moves on from it: Android only scrolled it in, so the
             * first press did nothing (found 2026-12-30: a chosen row's ✓ made it a pixel taller than its place at the bottom).
             */
            @Override public boolean onKeyDown(int k, KeyEvent e) {
                View row = k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN ? getSelectedView() : null;
                if (row != null) {
                    int out = k == KeyEvent.KEYCODE_DPAD_UP ? Math.min(0, row.getTop() - getListPaddingTop())
                            : Math.max(0, row.getBottom() - (getHeight() - getListPaddingBottom()));
                    if (out != 0) scrollListBy(out);
                }
                return super.onKeyDown(k, e);
            }
        };
        lv.setDivider(new ColorDrawable(Color.TRANSPARENT));
        lv.setDividerHeight(dp(3));
        lv.setSelector(focusRing(glow()));
        // Behind the rows: drawn over them, its fill would hide the logos and text. A row with a
        // surface of its own (a card, the row playing) shows the highlight itself: litCard(), itemBackground().
        lv.setDrawSelectorOnTop(false);
        lv.setChoiceMode(ListView.CHOICE_MODE_SINGLE);
        lv.setCacheColorHint(Color.TRANSPARENT);
        lv.setItemsCanFocus(false);
        lv.setFocusable(true);
        lv.setVerticalScrollBarEnabled(false);
        lv.setPadding(dp(LIST_SIDE), dp(LIST_SIDE), dp(LIST_SIDE), dp(LIST_SIDE));
        lv.setClipToPadding(false);
        return lv;
    }

    /** Only the list that has focus shows the highlight, so there is never more than one focus mark. */
    private Drawable focusRing(Drawable lit) {
        StateListDrawable sel = new StateListDrawable();
        sel.addState(new int[]{android.R.attr.state_focused}, lit);
        sel.addState(new int[]{}, new ColorDrawable(Color.TRANSPARENT));
        return sel;
    }

    /**
     * A Settings section entry's background, the left menu's look without its list: shaded while open and ringed
     * while highlighted, both at once as the menu's open entry is (shadedRow), the highlight alone otherwise (the
     * menu's focusRing).
     */
    private Drawable menuItemBackground() {
        return shadedRow(android.R.attr.state_focused, glow(), glow(), PANEL2, true);
    }

    /** A row of a channel list: shaded while it is playing (activated), a step lighter while highlighted as well. */
    private Drawable itemBackground() {
        return shadedRow(android.R.attr.state_selected, glow(), null, PANEL2, false);
    }

    /**
     * A row that is shaded while activated (the open entry, or the one playing) and, as its list draws the highlight
     * behind the rows (list()), shows that itself then.
     * @param highlighted the state a highlighted row is in
     * @param both how it looks shaded and highlighted at once
     * @param ring the highlight when it isn't shaded; null where the list draws it (focusRing)
     * @param shade its surface while shaded
     * @param bar with a bar of ice at the left while shaded: the menu's open entry and Settings' (owner, 2026-12-29)
     */
    private Drawable shadedRow(int highlighted, Drawable both, Drawable ring, int shade, boolean bar) {
        Drawable shaded = round(shade, 0, 0);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{highlighted, android.R.attr.state_activated}, bar ? barred(both) : both);
        if (ring != null) s.addState(new int[]{highlighted}, ring);
        s.addState(new int[]{android.R.attr.state_activated}, bar ? barred(shaded) : shaded);
        s.addState(new int[]{}, new ColorDrawable(Color.TRANSPARENT));
        return s;
    }

    private Drawable barred(Drawable fill) {
        LayerDrawable d = new LayerDrawable(new Drawable[]{fill, round(ACCENT, 0, 0, 2)});
        d.setLayerGravity(1, Gravity.LEFT | Gravity.FILL_VERTICAL);
        d.setLayerWidth(1, dp(3));
        d.setLayerInset(1, 0, dp(9), 0, dp(9));
        return d;
    }

    // ------------------------------------------------------------------ modes & groups

    private void switchMode(boolean toRadio) {
        if (toRadio == radioMode) {
            focusLeft();
            return;
        }
        closePage();
        leaveGlobeLoading();
        focusChannelsWhenLoaded = false; // it waited for the other mode's list
        active().random.cancel();
        String asked = notPlaying();
        radioMode = toRadio;
        for (int i = 0; i < splitCount; i++) { // a station now, or a channel again: every stream of the preview
            if (asked.contentEquals(panes[i].status.getText())) panes[i].status(notPlaying());
        }
        prefs.edit().putBoolean("radioMode", radioMode).apply();
        if (!toRadio) {
            radio.letGoOfSeveral(); // as with Prime time turned off
            browseRadioBase.clear();
        }
        clockListOld = false; // the other mode's lists are all made anew
        showMode();
        focusLeft();
    }

    private void showMode() {
        modeTv.setSelected(!radioMode);
        modeRadio.setSelected(radioMode);
        showModeButtons();
        currentGroup = null;
        browsePill.open = false;
        searchBox.setText("");
        applySearchRowVisibility(false);
        if (radioMode) buildRadioGroups();
        else {
            if (tv.data() != null) buildTvGroups(); // also when it is due to be downloaded again: the old list stays till then
            if (tv.data() == null) startTvLoad(false);
        }
    }

    /** OK on an entry of the left menu. */
    private void chooseMenuEntry(int position) {
        if (position < 0 || position >= groups.size()) return;
        Group g = groups.get(position);
        if (g.type != Group.REFRESH) leaveGlobeLoading();
        if (tvLoadingShown) {
            // Settings can be open meanwhile (opened again after a change of language): its own entry goes back into
            // it, and any other closes it, as it would with the list there.
            if (g.type == Group.SETTINGS && settingsShowing()) {
                focusSettingsNav();
                return;
            }
            // The first channel list is still on its way, so Refresh has nothing to add: what is showing stays.
            if (g.type == Group.REFRESH) {
                chosenWhileLoading = null;
                markMenu();
                return;
            }
            closePage();
            // The entry is opened once the list is there.
            chosenWhileLoading = g.id;
            // Lit, so that OK is seen to have done something: the entry that opens when the list is there.
            int lit = leftList.getCheckedItemPosition(), now = chosenWhileLoading == null ? -1 : position;
            if (lit != now && lit >= 0) leftList.setItemChecked(lit, false);
            if (lit != now && now >= 0) leftList.setItemChecked(now, true);
            return;
        }
        if (g.type == Group.STATS) {
            if (statsShowing() && !statsRecap) focusStats(); // where it was left, as a list is
            else showStats();
            return;
        }
        if (g.type == Group.GUIDE && guideShowing()
                || g.type == Group.GLOBE && globeShowing() && !globeFromStats) {
            enterList(); // the same
            return;
        }
        menuCursor = currentGroup;
        if (g.type == Group.REFRESH) { // the list is updated where it is: the Guide, the globe or a list stays showing
            markMenu();
            refresh();
            return;
        }
        if (g.type == Group.SETTINGS) {
            settingsFrom = pageShowing() ? pageType() : -1;
            guidePlace = guideShowing() ? new GuidePlace() : null;
        }
        if (pageShowing()) closePage();
        else markMenu(); // not the entry chosen: a page that covers the menu is gone when the menu is back (openGroup marks a list)
        if (g.type == Group.GUIDE) { showGuide(); return; }
        if (g.type == Group.GLOBE) { showGlobe(); return; }
        if (g.type == Group.SETTINGS) { showSettings(); return; }
        if (g != currentGroup) openGroup(g);
        else if (restoreGuideFocus()) return;
        if (g.type == Group.SEARCH) {
            enterBrowse();
        } else if (channelAdapter.getCount() > 0) {
            channelList.requestFocus();
        } else if (g.type == Group.POPULAR) {
            focusChannelsWhenLoaded = true; // the stations arrive a moment later
        } else if (g.type == Group.GROUPS) {
            browseFilterTarget().requestFocus(); // New group
        }
    }

    /**
     * Whether the screen says the first channel list is loading: the menu is there with its entries, as Radio's is
     * while its stations load (found by the owner, 2026-12-18: it was empty, so most of its icons were missing), and
     * none is open yet.
     */
    private boolean tvLoadingShown;
    /** The id of the menu entry chosen while {@link #tvLoadingShown}, or null: opened when the list is there. */
    private String chosenWhileLoading;

    /** The menu, with no entry open, and a list that says the channel list is loading. Whatever was loading for the screen before is dropped. */
    private void showTvLoading() {
        currentGroup = null; // another mode's entry, if any, isn't open here
        menuCursor = null;
        setGroups(Group.menu(false), null, false);
        tvLoadingShown = true;
        chosenWhileLoading = null;
        newLoad();
        setChannels(new ArrayList<>(), loadingTvText(updatedAt(false) == 0));
    }

    /** Whether the load under way downloads the lists in any case, and whether one that does is to follow it. */
    private boolean tvForced, tvAgain;

    private void startTvLoad(boolean force) {
        if (tvLoading) {
            // Back in TV while its first list is still on its way (TV, Radio, then TV again): the screen says so again,
            // in place of Radio's menu and stations. Unless it says so already.
            if (!radioMode && tv.data() == null && !tvLoadingShown) showTvLoading();
            if (force && !tvForced) tvAgain = true; // it may only read the lists kept
            return;
        }
        tvLoading = true;
        tvForced = force;
        if (force && bothRefreshed == null) busy.start("tv", I18n.t("Updating the channel list…")); // the first time, the list itself says so
        // Downloaded again while a list is there (Refresh channel list): the menu and the list stay as they are,
        // the highlight too, until the new list takes the old one's place (owner, 2026-12-17).
        final boolean inPlace = force && tv.data() != null && !groups.isEmpty();
        if (!inPlace && !radioMode) showTvLoading(); // in Radio, once TV is opened
        runBg(() -> {
            String err = null;
            long started = SystemClock.elapsedRealtime();
            try {
                // What is being downloaded, on the screen that says the list is loading. Not in a list that is open
                // (Refresh with the channels there): an empty one would say so in place of its own words, for good
                // when the download failed.
                tv.load(getFilesDir(), force, msg -> postUi(() -> {
                    if (!radioMode && tvLoading && tvLoadingShown) UiWrites.setIfChanged(emptyText, msg);
                }));
                TvRepository.Data loaded = tv.data();
                Diagnostics.log("Channel list loaded in " + (SystemClock.elapsedRealtime() - started) + " ms"
                        + (loaded == null ? "" : ": " + loaded.all.size() + " channels"));
            } catch (Exception e) {
                Diagnostics.log("Channel list failed: " + e);
                err = e.getMessage() != null ? e.getMessage() : e.toString();
            }
            final String error = err;
            final boolean due = error == null && TvRepository.due(getFilesDir());
            postUi(() -> {
                tvLoading = false;
                busy.done("tv");
                if (tvAgain) {
                    tvAgain = false;
                    ui.post(() -> startTvLoad(true)); // once this one is on screen
                }
                TvRepository.Data lists = tv.data();
                if (lists != null) guide.channels(lists.all); // programs are kept for the channels there are, no others
                String chosen = chosenWhileLoading;
                chosenWhileLoading = null;
                if (force) tellRefreshed(false, error == null ? tvUpdated(tv.changes(), tv.data().all.size()) : null);
                if (force) showRefreshNote();
                // After start-up has settled; the new lists are there the next time WorldTV opens.
                if (due) ui.postDelayed(() -> runBg(this::refreshListsForNextStart), 20_000);
                // Radio's countries take the names the TV list gives them, also when radio's came first.
                List<Group> named = radioCountries.isEmpty() ? null : radio.cachedCountries();
                if (named != null) radioCountries = named;
                if (radioMode) return;
                if (inPlace) {
                    if (error == null) showListsAnew();
                    return;
                }
                buildTvGroups();
                if (error != null && tv.data() == null) {
                    newLoad();
                    setChannels(new ArrayList<>(), noTvListText());
                } else if (chosen != null && !fullscreen && !anyOverlayShowing()) {
                    // What was chosen in the menu while the list loaded, now that it can be opened. Not over what
                    // WorldTV opened again by itself (full screen, the Guide, Settings…): that is where it was left.
                    for (int i = 0; i < groups.size(); i++) {
                        if (!groups.get(i).id.equals(chosen)) continue;
                        leftList.setSelection(i);
                        chooseMenuEntry(i);
                        break;
                    }
                }
            });
            // Once the list is on screen (so after it: the list's own sorting isn't done twice), what every channel
            // is sorted by is made, behind the rest: Search & browse lists them all, and made at that moment on the
            // screen's thread it held the screen up.
            TvRepository.Data all = tv.data();
            if (all != null) postUi(() -> runBg(() -> TvRepository.behindTheRest(() -> I18n.sortKeysAhead(all.all))));
        });
    }

    /** What a list says while there is no channel list to fill it from: on its way, or it couldn't be had. */
    private String noTvListText() {
        return tvLoading ? I18n.t("Loading…") : I18n.t("Couldn't load the channel list.")
                + "\n\n" + I18n.t("Check the internet connection and select “Refresh channel list”.");
    }

    /** The same in a line, for a toast. */
    private String noTvListLine() {
        return I18n.t(tvLoading ? "The channel list is still loading" : "Couldn't load the channel list.");
    }

    private void refreshListsForNextStart() {
        // Behind whatever plays: this thread, and the ones the lists are read on (Android's own setting is this
        // thread's alone).
        TvRepository.behindTheRest(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            try {
                long started = SystemClock.elapsedRealtime();
                // A note of its own: Refresh pressed meanwhile has its note until its own download is done.
                postUi(() -> busy.start("tvAhead", I18n.t("Updating the channel list…")));
                tv.refresh(getFilesDir());
                Diagnostics.log("Channel list refreshed for the next start in " + (SystemClock.elapsedRealtime() - started) + " ms");
            } catch (Exception e) {
                Diagnostics.log("Channel list refresh failed: " + e);
            } finally {
                postUi(() -> {
                    busy.done("tvAhead");
                    showRefreshNote(); // downloaded for the next start: Refresh's note says so now
                });
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DEFAULT);
            }
        });
    }

    private void buildTvGroups() {
        TvRepository.Data d = tv.data();
        List<Group> g = Group.menu(false);
        if (d != null && browseCountry == null && !statePrefs.contains("browseCountry")) {
            String country = deviceCountry();
            if (country.equals("GB")) country = "UK";
            if (d.byCountry.containsKey(country)) browseCountry = country;
        }
        setGroups(g, d != null ? "search" : null, d != null);
    }

    private void buildRadioGroups() {
        List<Group> countries = radio.cachedCountries();
        if (countries != null) {
            setRadioGroups(countries);
            return;
        }
        setGroups(Group.menu(true), null, false);
        int request = newLoad();
        setChannels(new ArrayList<>(), I18n.t("Loading radio stations…"));
        askForRadioCountries(came -> {
            if (!radioMode) return;
            List<Group> newer = radio.cachedCountries(); // a refresh meanwhile may have brought them
            List<Group> fr = newer != null ? newer : came;
            if (request == loadToken) setRadioGroups(fr);
            else if (!fr.isEmpty()) radioCountriesCameLate(fr);
        });
    }

    /** Asks the directory for radio's countries, off this thread. @param then gets them here; none when it couldn't say */
    private void askForRadioCountries(java.util.function.Consumer<List<Group>> then) {
        askingRadioCountries = true;
        radioAsks++;
        runBg(() -> {
            List<Group> result;
            try {
                result = radio.countries();
            } catch (Exception e) {
                Diagnostics.log("Radio countries failed: " + e);
                result = new ArrayList<>();
            }
            final List<Group> fr = result;
            postUi(() -> {
                askingRadioCountries = --radioAsks > 0;
                then.accept(fr);
            });
        });
    }

    /** The countries came after the screen they are for was up: its filter has them from now on. */
    private void radioCountriesCameLate(List<Group> countries) {
        radioCountries = countries;
        if (!radioMode || !onSearchPage()) return; // TV's page meanwhile: its filters are its own
        fillRecentSearches("");
    }

    /** They are being asked for right now ({@link #askForRadioCountries}): not a second time meanwhile. */
    private boolean askingRadioCountries;
    private int radioAsks;
    private long askedRadioCountriesAt;

    /**
     * The radio's countries never came (a first start without a network): asked for again when their filter is
     * opened, at most once a minute, so it isn't left with All countries alone until Refresh (found 2026-12-26).
     */
    private void askForRadioCountriesIfNone() {
        long now = SystemClock.elapsedRealtime();
        if (!radioCountries.isEmpty() || askingRadioCountries || (askedRadioCountriesAt != 0 && now - askedRadioCountriesAt < 60_000)) return;
        askedRadioCountriesAt = now;
        askForRadioCountries(came -> {
            if (!came.isEmpty() && radioCountries.isEmpty()) radioCountriesCameLate(came);
        });
    }

    private void setRadioGroups(List<Group> countries) {
        takeRadioCountries(countries);
        setGroups(Group.menu(true), "search", true);
    }

    private void takeRadioCountries(List<Group> countries) {
        radioCountries = countries;
        if (!statePrefs.contains("radioCountry") && leftOff != null && leftOff.optBoolean("radio")) {
            for (Group g : countries) if (g.id.equals(leftOff.optString("list"))) radioBrowse.country(g.id);
        }
        if (!countries.isEmpty() && radioBrowse.country() != null && radioCountry() == null) radioBrowse.country(null);
    }

    /**
     * Refresh stations: their countries come again, then the list on screen, which stays as it is until then.
     *
     * @param before the countries there were when it was asked for
     */
    private void refreshRadioInPlace(List<Group> before) {
        runBg(() -> {
            List<Group> found;
            try {
                radio.countries();
                found = radio.cachedCountries(); // null when only the older ones could be had
            } catch (Exception e) {
                Diagnostics.log("Radio countries failed: " + e);
                found = null;
            }
            final List<Group> fr = found;
            postUi(() -> {
                radioRefreshing = false;
                busy.done("radio");
                tellRefreshed(true, fr == null ? null : radioUpdated(before, fr));
                if (fr == null) return; // the menu and the list stay as they are
                showRefreshNote();
                if (radioMode && currentGroup == null) setRadioGroups(fr); // its first list was still on its way
                else {
                    takeRadioCountries(fr);
                    if (radioMode) showListsAnew();
                }
            });
        });
    }

    /**
     * What Refresh lists now brought (owner, 2026-12-20): what was updated on a row of its own, then what changed, as
     * many rows as that takes, in the note that said it was updating ({@link BusyNote#tell}).
     *
     * @param changed  null when there was no list before
     * @param channels how many there are now
     */
    static String tvUpdated(TvRepository.Changes changed, int channels) {
        List<String> what = new ArrayList<>();
        if (changed == null) what.add(I18n.count(channels, false));
        else {
            if (changed.added > 0) what.add(I18n.f("New channels: %d", changed.added));
            if (changed.grown > 0) what.add(I18n.f("With new streams: %d", changed.grown));
            if (changed.removed > 0) what.add(I18n.f("Removed: %d", changed.removed));
            if (what.isEmpty()) what.add(I18n.t("Nothing new"));
        }
        return I18n.t("Channel list updated") + "\n" + String.join(Channel.KINDS_TIGHT, what);
    }

    /** The same for the stations: how many there are, and how many more or fewer than before. */
    static String radioUpdated(List<Group> before, List<Group> now) {
        int stations = stationsIn(now), more = stations - stationsIn(before);
        // As many as before can still be others: "Nothing new" only when no country's number changed.
        return I18n.t("Stations updated") + "\n" + (sameCounts(before, now) ? I18n.t("Nothing new") + Channel.KINDS_TIGHT : "")
                + I18n.count(stations, true) + (more == 0 || before.isEmpty() ? "" : more > 0 ? " (+" + more + ")" : " (−" + -more + ")");
    }

    /** What Refresh lists now has brought so far, while either list is on its way; null when one is refreshed alone. */
    private BothRefreshed bothRefreshed;

    /** @param brought what a refresh brought, or null when the lists couldn't be had */
    private void tellRefreshed(boolean radioList, String brought) {
        String text = brought != null ? brought : I18n.t(radioList ? "Couldn't update the stations" : "Couldn't update the channel list");
        if (bothRefreshed != null) {
            text = bothRefreshed.done(radioList, text);
            if (text == null) return;
            bothRefreshed = null;
            busy.done("lists");
            busy.tell(text);
        } else if (brought != null) {
            busy.tell(text);
        } else toast(text);
    }

    private static boolean sameCounts(List<Group> before, List<Group> now) {
        Map<String, Integer> had = new HashMap<>();
        for (Group g : before) had.put(g.id, g.count);
        if (had.size() != now.size()) return false;
        for (Group g : now) if (!Integer.valueOf(g.count).equals(had.get(g.id))) return false;
        return true;
    }

    private static int stationsIn(List<Group> countries) {
        int n = 0;
        for (Group g : countries) n += g.count;
        return n;
    }

    /** The country the TV is in, as far as it tells: "" when nothing does ({@link #deviceCountry(String, String)}). */
    private String deviceCountry() {
        return deviceCountry(deviceLocale().getCountry(), zoneCountry(java.util.TimeZone.getDefault().getID()));
    }

    /**
     * The country of the TV's language and region; where that names none, its time zone's. Not every language has a
     * country: "Español (Latinoamérica)" is of the region 419, others tell nothing at all (owner, 2026-12-31).
     */
    static String deviceCountry(String ofLanguage, String ofZone) {
        String c = aCountry(ofLanguage);
        return c.isEmpty() ? aCountry(ofZone) : c;
    }

    /** A country's two letters, or "" for what is none: a part of the world ("419", "001"), or the sign for unknown. */
    private static String aCountry(String code) {
        return code != null && code.matches("[A-Za-z]{2}") && !code.equalsIgnoreCase("ZZ") ? code.toUpperCase(Locale.ROOT) : "";
    }

    /** The country a time zone is in, as Android has it ("001", the world, for UTC and the like); "" for a zone it doesn't know. */
    static String zoneCountry(String zone) {
        try {
            return android.icu.util.TimeZone.getRegion(zone);
        } catch (IllegalArgumentException e) { // such as "GMT-03:00", set by hand
            return "";
        }
    }

    /**
     * The menu's entries have come: the highlight goes to them, unless it is on the TV / Radio switch, about to be
     * pressed. (While WorldTV starts, Android puts it on the switch by itself: there it does go to the menu.)
     */
    private void menuFilled() {
        // On the text that says the list is loading: the list takes the highlight from it (focusLoaded).
        if (goesToList() && emptyText.requestFocus()) {
            setLeftCollapsed(true); // the screen isn't up yet, and older TVs don't tell the focus listener then
            return;
        }
        boolean onSwitch = (resumedLast || keyPressed) && (modeTv.hasFocus() || modeRadio.hasFocus());
        if (!fullscreen && !onSwitch) focusLeft();
    }

    /**
     * The menu goes by the highlight (focusWatch), but Android tells of none given before the screen is up, as when the
     * lists come from the TV itself: it stood open over the list the highlight was in (found 2026-12-30).
     */
    private void foldUnlessIn() {
        if (!fullscreen && !menuHasFocus()) setLeftCollapsed(true);
    }

    /** Replaces the left menu and opens the preferred entry. */
    private void setGroups(List<Group> list, String preferredId, boolean open) {
        boolean toList = goesToList(); // before the entries change under the highlight
        tvLoadingShown = false; // showTvLoading says so again after this
        // In the menu over a page, or once a key moved it, the highlight stays on its entry: it jumped to the list's as that
        // came, and OK opened another one (found 2026-12-30).
        int in = leftList.hasFocus() && (pageShowing() || keyPressed) ? leftList.getSelectedItemPosition() : -1;
        String cursor = in >= 0 && in < groups.size() ? groups.get(in).id : null;
        if (list.isEmpty() && pageShowing() && leftList.hasFocus()) focusSwitch(); // the menu stays open over a page
        groups = list;
        refitMenu();
        groupAdapter.notifyDataSetChanged();
        leftList.clearChoices();
        if (list.isEmpty()) return;
        if (!open) {
            if (pageShowing()) markMenu(); // the page beside it is still the one that is open
            menuFilled();
            return;
        }
        JSONObject left = resumedLast ? null : leftOff;
        if (left != null && left.optBoolean("radio") == radioMode) {
            for (Group g : list) if (g.id != null && g.id.equals(left.optString("list")) && g.type != Group.GUIDE) preferredId = g.id;
            if ("search".equals(preferredId)) {
                searchBox.setText(left.optString("search"));
                browsePill.cancel(); // openGroup searches at once
                if (!recentSearches(false).contains(browsePill.text())) browsePill.forgotten = browsePill.text(); // taken off them before
            }
        } else if (!resumedLast && startsInGroups()) {
            for (Group g : list) if (g.type == Group.GROUPS) preferredId = g.id;
        }
        int idx = -1;
        for (int i = 0; i < list.size(); i++) if (list.get(i).id.equals(preferredId)) { idx = i; break; }
        if (idx < 0) idx = 0;
        int to = idx;
        for (int i = 0; i < list.size() && cursor != null; i++) if (cursor.equals(list.get(i).id)) to = i;
        leftList.setSelection(to);
        openGroup(list.get(idx));
        boolean onGuide = toList && !radioMode && setting("startMode", "left").equals(GUIDE_START);
        if (toList) {
            if (!onGuide) enterList(); // else the Guide takes the highlight, below
        } else menuFilled();
        boolean guideWaits = guideShowing(); // opened before there was a list
        if (!resumedLast) {
            resumedLast = true;
            resumeLastChannel();
            if (left != null && left.optBoolean("guide") && !radioMode) {
                guidePill.set(left.optString("guideSearch"));
                if (fullscreen) guideReturn = true;
                else if (!staysInSettings()) showGuide();
            } else if (left != null) {
                reopenRow(left);
            } else if (onGuide) {
                showGuide();
            }
            leftOff = null;
            foldUnlessIn();
        }
        if (guideWaits && guideShowing()) fillGuide(); // the channel list has arrived
    }

    /** Shows the single compact icon row on Search & browse / Groups without redundant visibility writes. */
    private void applySearchRowVisibility(boolean pop) {
        SearchPill pill = pill(pop);
        if (pill == null) return;
        boolean searching = onSearchTab(pop), groups = groupListed(pop);
        setVisible(pill.row, searching || groups);
        pill.show(searching);
        if (pop && splitPickerFilterRow != null) {
            setChipRowVisible(splitPickerFilterRow, groups || (searching && (splitPickerRadio || tv.data() != null)));
        }
    }

    private SearchPill pill(boolean pop) { return pop ? pickerPill : browsePill; }

    private static void setVisible(View v, boolean show) {
        int visibility = show ? View.VISIBLE : View.GONE;
        if (v.getVisibility() != visibility) v.setVisibility(visibility);
    }

    /**
     * 🔍 at the start of a row of filters. Highlighted, it opens into its search box, without the keyboard (OK opens
     * that); the box folds back to 🔍 as soon as the highlight goes to a pill beside it or leaves the row (owner,
     * 2026-12-19). Search & browse, the Change channel / Add stream pop-up and the Guide each have one.
     */
    private final class SearchPill {
        /** The whole row, and the column beside the box that its filters go in. */
        final LinearLayout row, chips;
        final TextView chip;
        final EditText box;
        /** Whether the box is open rather than 🔍; and whether the row has a search at all now (a group's row has none). */
        private boolean open, here;
        /** What was typed is searched for once typing pauses. */
        private Runnable pending;
        /** What was in the box when it was taken off the recent searches, until something else is: typed again on purpose it counts. */
        private String forgotten;

        /**
         * @param name what 🔍 is called, for a screen reader
         * @param type OK on the box (or 🔍): to typing
         * @param done ✓ on the keyboard
         */
        SearchPill(int boxWidthDp, String hint, String name, Runnable type, Runnable done) {
            row = new Tray();
            chip = browseChip(row, "search", "🔍", false, type);
            liftable.remove(chip); // highlighting opens the box at once instead of lifting the icon
            chip.setContentDescription("🔍  " + name);
            chip.setVisibility(View.GONE);
            box = formField(hint, false);
            box.setTextSize(TypedValue.COMPLEX_UNIT_SP, NOTE_SP);
            box.setPadding(dp(12), 0, dp(12), 0);
            box.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
            box.setShowSoftInputOnFocus(false);
            box.setOnClickListener(v -> type.run());
            box.setOnEditorActionListener((v, actionId, event) -> {
                done.run();
                return true;
            });
            box.setVisibility(View.GONE);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(boxWidthDp), dp(CHIP_HIGH_DP));
            blp.setMargins(dp(CHIP_GAP_DP), dp(CHIP_GAP_DP), dp(CHIP_GAP_DP), dp(CHIP_GAP_DP));
            row.addView(box, blp);
            chips = vbox();
            row.addView(chips, new LinearLayout.LayoutParams(0, WRAP, 1));
        }

        /** Searches a moment after the last letter typed, while {@code here}. */
        void onTyped(java.util.function.BooleanSupplier here, java.util.function.LongSupplier waitMs, Runnable search) {
            box.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                @Override public void afterTextChanged(Editable s) {
                    light();
                    if (!text().equals(forgotten)) forgotten = null;
                    if (!here.getAsBoolean()) return;
                    cancel();
                    pending = () -> {
                        pending = null;
                        if (here.getAsBoolean()) search.run();
                    };
                    ui.postDelayed(pending, waitMs.getAsLong());
                }
            });
        }

        /** No search for what was just typed: it is searched for at once, or no longer wanted. */
        void cancel() {
            if (pending != null) ui.removeCallbacks(pending);
            pending = null;
        }

        String text() {
            return box.getText().toString().trim();
        }

        /** Sets the search text without starting another search. */
        void set(String q) {
            box.setText(q);
            box.setSelection(q.length());
            cancel();
        }

        /** Shows 🔍 or its open box, or neither where there is nothing to search; only what changes is written. */
        void show(boolean searching) {
            here = searching;
            setVisible(box, searching && open);
            setVisible(chip, searching && !open);
            light();
        }

        /** 🔍 is lit while a search is in use. */
        private void light() {
            boolean lit = !text().isEmpty();
            if (chip.isSelected() != lit) chip.setSelected(lit);
        }

        void open(boolean now) {
            if (open == now) return;
            open = now;
            show(here);
        }

        /**
         * Opens the box and gives it the highlight. The box takes it before 🔍 goes: hiding 🔍 with the highlight on it
         * would drop it elsewhere a moment, and the highlight leaving the row folds the box again.
         */
        void focus() {
            open = true;
            setVisible(box, here);
            box.requestFocus();
            show(here);
        }

        /**
         * To typing, with the keyboard. A new search starts empty (TV keyboards ignore a selection, so typing appended
         * to the old one): what was searched for before is given to dropped, which lists everything again.
         */
        void type(java.util.function.Consumer<String> dropped) {
            focus(); // before the filters are made anew: with the highlight on one of them the box folded again (found 2026-12-30)
            String old = text();
            if (!old.isEmpty()) {
                boolean remembered = !old.equals(forgotten);
                set("");
                dropped.accept(remembered ? old : "");
            }
            focusField(box);
        }

        /** The highlight went from was to now: the box is open only while it has it. */
        void foldLeft(View was, View now) {
            if (now != null && now != box && isInside(was, row)) open(false);
        }

        /** Whether ◀ or ▶ still moves the caret through what was typed, rather than on to what is beside the box. */
        boolean caretMoves(boolean right) {
            return right ? box.getSelectionEnd() < box.length() : box.getSelectionStart() > 0 || box.getSelectionEnd() > 0;
        }
    }

    private void openGroup(Group g) {
        if (g != currentGroup) {
            returnGroup = null;
            returnControl = null;
            browsePill.open = false;
        }
        menuCursor = g;
        currentGroup = g;
        UiWrites.setIfChanged(middleTitle, g.label);
        markMenu();
        // Hiding a focused view lets Android pick any focusable (often the 🔍 button), so hand focus over first.
        boolean filters = g.type == Group.SEARCH || g.type == Group.GROUPS;
        if (g.type != Group.SEARCH && (searchBox.hasFocus() || searchChip.hasFocus())
                || !filters && isInside(getCurrentFocus(), browseBar)) focusLeft();
        applySearchRowVisibility(false);
        final int token = newLoad();
        String nothingHere = I18n.t(radioMode ? "No stations here." : "No channels here.");
        switch (g.type) {
            case Group.CUSTOM: {
                List<Group> add = new ArrayList<>();
                add.add(new Group(Group.ADD_CUSTOM, "add", "➕  " + I18n.t(radioMode ? "Add a station" : "Add a channel"), 0));
                setResults(add, customs.list(radioMode), "");
                break;
            }
            case Group.RECENT:
                showRecent();
                break;
            case Group.GROUPS:
                showGroupPage();
                break;
            case Group.SEARCH:
                runSearch(searchBox.getText().toString());
                break;
            case Group.POPULAR:
                // The directory's most listened-to stations, in its order, whatever the filters in Search & browse.
                loadPaged(token, ArrayList::new, RadioBrowse.Query.popular(),
                        I18n.t("No stations found."));
                break;
            default:
                break;
        }
    }

    /**
     * Lists are always A to Z (owner, 2026-12-17), which holding ▲ or ▼ to jump by letter needs, but for Recently added's
     * ({@link #newestFirst(boolean)}). Only groups and Recent keep their own order, and Popular worldwide the directory's (most
     * listened to first); My channels comes sorted (Customs).
     */
    private boolean sortableGroup() {
        return !userList() && !popularList();
    }

    /** Whether a list has the newest first: Search & browse's and the pop-up's, with Recently added on (owner, 2026-12-31). */
    private boolean newestFirst(boolean pop) {
        return pop ? splitPickerTab == TAB_BROWSE && addedOnly(splitPickerRadio) : sortableGroup() && addedOnly(radioMode);
    }

    /**
     * When what the page's list (0) and the pop-up's (1) hold was added, while the newest come first in them; else null. Kept
     * as they were listed: one that stops being new meanwhile, under the highlight, keeps its place and its date.
     */
    @SuppressWarnings("unchecked")
    private final Map<Channel, Long>[] addedIn = new Map[2];

    /**
     * Puts a list the filters made in the order it is shown in: A to Z, or the newest first ({@link #newestFirst(boolean)}).
     *
     * @return for {@link #addedIn}, if it is one of those two lists
     */
    private Map<Channel, Long> sortListed(List<Channel> list, boolean newest) {
        if (!newest) {
            I18n.sortByName(list);
            return null;
        }
        TvRepository.Data d = tv.data();
        return NewMarks.newestFirst(list, c -> c.radio ? radio.addedAt(c.id) : d == null ? 0 : d.addedAt(c));
    }

    /** The date a channel was added, in the menu language: "Dec 28". */
    private java.text.SimpleDateFormat addedDates;
    /** The day each of the two lists' "Today" is of, and the time zone its days are in. */
    private final long[] addedDay = new long[2];
    private final java.util.TimeZone[] addedZone = new java.util.TimeZone[2];

    /** What {@link #sortListed} told of the page's list or the pop-up's, just made: null for one from A to Z. */
    private void keepAdded(boolean pop, Map<Channel, Long> times) {
        int in = pop ? 1 : 0;
        addedIn[in] = times;
        if (times == null) return;
        addedDay[in] = NewMarks.day(System.currentTimeMillis());
        addedZone[in] = java.util.TimeZone.getDefault();
    }

    /** When a row's channel was added, while the list is in that order (owner, 2026-12-31: "show the date they were added"). */
    private String addedText(Channel c, boolean pop) {
        Map<Channel, Long> times = addedIn[pop ? 1 : 0];
        Long at = times == null ? null : times.get(c);
        if (at == null) return "";
        if (addedDates == null) addedDates = menuFormat("MMMd");
        return NewMarks.dayName(at, System.currentTimeMillis(), addedDates);
    }

    /**
     * Past midnight, what was added today was added yesterday: the rows in sight say so. In another time zone the days are
     * others: the lists are put in order again too, once the highlight isn't in them.
     */
    private void addedDayMoved() {
        long today = NewMarks.day(System.currentTimeMillis());
        java.util.TimeZone zone = java.util.TimeZone.getDefault();
        boolean moved = false;
        boolean[] zoned = new boolean[2];
        for (int in = 0; in < 2; in++) {
            if (addedIn[in] == null) continue;
            zoned[in] = !zone.equals(addedZone[in]);
            moved |= zoned[in] || addedDay[in] != today;
            addedDay[in] = today;
            addedZone[in] = zone;
        }
        if (moved) refreshRowBadges();
        if (zoned[0] || zoned[1]) clockListsOld(zoned[0], zoned[1]);
    }

    private boolean recentList() {
        return currentGroup != null && currentGroup.type == Group.RECENT;
    }

    private void showRecent() {
        setChannels(recents.list(radioMode, recentLimit()), nothingRecent(radioMode));
    }

    /**
     * A list in an order that playing changes is put in that order again: Recent (what was played since goes to its
     * top) and a group listed by what was watched most often or longest. Not while the highlight is in the list, so
     * nothing moves under it: on the way back from full screen, and when the menu opens.
     * @return whether the list was made anew
     */
    private boolean refreshPlayedOrder() {
        boolean recent = recentList();
        String group = recent || !onGroupPage() ? null : openGroupName(false);
        if (!recent && !GroupSort.byWatching(channelGroups.sort(group, radioMode))) return false;
        if (sameEntries(recent ? recents.list(radioMode, recentLimit()) : groupChannels(group, false), shown)) return false;
        refill(recent ? this::showRecent : this::showGroupPage);
        return true;
    }

    /** Radio's Popular worldwide: the directory's ranking, whatever the filters. */
    private boolean popularList() {
        return currentGroup != null && currentGroup.type == Group.POPULAR;
    }

    /** The list with another page of it, in the order shown; a new list, as a pane may be playing from the old one. */
    private List<Channel> withPage(List<Channel> list, List<Channel> page) {
        if (!sortableGroup()) {
            List<Channel> out = new ArrayList<>(list.size() + page.size());
            out.addAll(list);
            out.addAll(page);
            return out;
        }
        return withPageSorted(list, page, false);
    }

    /** A list the filters made with another page, in any order, merged in; a new list. */
    private List<Channel> withPageSorted(List<Channel> list, List<Channel> page, boolean pop) {
        List<Channel> add = new ArrayList<>(page);
        if (newestFirst(pop)) { // these come all at once: nothing is sorted again and again
            add.addAll(list);
            keepAdded(pop, sortListed(add, true));
            return add;
        }
        I18n.sortByName(add);
        return mergeSorted(list, add, I18n::compareNames);
    }

    /** Both sorted lists in one new sorted list; neither is changed. */
    static <T> List<T> mergeSorted(List<T> sorted, List<T> add, java.util.Comparator<? super T> order) {
        List<T> out = new ArrayList<>(sorted.size() + add.size());
        // Everything before the first one's place stays as it is: all of it, when the page goes at the end.
        int i = add.isEmpty() ? sorted.size() : Collections.binarySearch(sorted, add.get(0), (x, y) -> order.compare(x, y) <= 0 ? -1 : 1), j = 0;
        if (i < 0) i = -i - 1;
        out.addAll(sorted.subList(0, i));
        while (i < sorted.size() && j < add.size()) {
            out.add(order.compare(add.get(j), sorted.get(i)) < 0 ? add.get(j++) : sorted.get(i++));
        }
        while (i < sorted.size()) out.add(sorted.get(i++));
        while (j < add.size()) out.add(add.get(j++));
        return out;
    }

    /** The menu entry whose list {@link #shown} is. */
    private Group shownGroup;
    /** Search & browse's results before the ones still loading: what plays from them moves on once they come. */
    private List<Channel> followFrom;

    /**
     * Shows another list in place of {@link #shown}, which is never changed in place: panes may be playing from
     * it (and it can be the repository's own list). Panes that were go on with the new one, at their channel's
     * row there, so channel up and down and the row marks stay right.
     */
    private void replaceShown(List<Channel> next) {
        follow(shown, next);
        if (followFrom != null && !next.isEmpty()) {
            follow(followFrom, next);
            followFrom = null;
        }
        show(next);
    }

    /** Another list is the one on screen: what was only known of the one before goes with it, and nothing keeps that one. */
    private void show(List<Channel> next) {
        shown = next;
        if (failedScanList != next) failedScanList = null;
        countedCountry = null;
    }

    private boolean playingFrom(List<Channel> list) {
        for (Pane p : panes) if (p.playlist == list) return true;
        return false;
    }

    /** What plays from one list changes channel through the other from now on. */
    private void follow(List<Channel> from, List<Channel> next) {
        for (Pane p : panes) {
            if (p.playlist == from) {
                p.playlist = next;
                p.playIndex = indexOf(next, p.channel);
            }
            // The list the channel before played from as well: else it kept the whole list before alive (every
            // part of all the stations is a new list), and Previous channel went on through that old one.
            if (p.randomPool == from) p.randomPool = next; // Random goes on there when its pick fails (review of 2026-12-31)
            if (p.prevPlaylist == from) {
                p.prevPlaylist = next;
                p.prevPlayIndex = p.prevChannel == null ? -1 : indexOf(next, p.prevChannel);
            }
        }
    }

    /**
     * Lists made by the filters that streams play from, besides the one Search & browse shows now, each with which of Prime
     * time, Recently added and Quality were on ({@link #togglesOn}). Of Radio's only those they left short.
     */
    private final Map<List<Channel>, Integer> primeLists = new java.util.IdentityHashMap<>();

    /** Which of those filter a list like this one; each quality is one of its own, as another lets others through. */
    private int togglesOn(List<Channel> list) {
        String quality = list.isEmpty() || list.get(0).radio ? null : quality();
        return (primeOnly() ? 1 : 0) | (!list.isEmpty() && addedOnly(list.get(0).radio) ? 2 : 0)
                | (quality == null ? 0 : 4 << Arrays.asList(Channel.QUALITIES).indexOf(quality));
    }

    /** Notes a list about to be played from, if it was made by the filters ({@code filtered}); returns it. */
    private List<Channel> notePrimeList(List<Channel> list, boolean filtered) {
        primeLists.keySet().removeIf(l -> !playingFrom(l));
        if (filtered && !list.isEmpty() && (!list.get(0).radio || togglesOn(list) != 0)) primeLists.put(list, togglesOn(list));
        return list;
    }

    /**
     * With such a filter turned on or off, or another quality chosen, what plays from a list made before changes channel through
     * Search & browse's as it is now, also when that was done in the pop-up and no channel picked there (reviews of 2026-12-31).
     */
    private void leavePrimeLists() {
        primeLists.keySet().removeIf(l -> !playingFrom(l)); // a refresh's old list went on taking memory (review of 2026-12-31)
        List<List<Channel>> left = new ArrayList<>();
        for (Map.Entry<List<Channel>, Integer> e : primeLists.entrySet()) if (e.getValue() != togglesOn(e.getKey())) left.add(e.getKey());
        if (left.isEmpty()) return;
        boolean listed = onSearchPage() && !shown.isEmpty() && !pickerFiltersChanged; // what it shows is up to date
        List<Channel> channels = listed && !radioMode ? shown : null;
        for (List<Channel> from : left) {
            if (from.isEmpty() || !playingFrom(from) || guideShowing() && from == guideChannels) continue; // listGuide sees to its own
            if (from.get(0).radio) {
                if (listed && radioMode) follow(from, shown); // or once its stations have come
                continue;
            }
            if (channels == null && tv.data() != null) {
                channels = browseResult(tv.data(), radioMode ? "" : filterQuery(false), false).channels;
                sortListed(channels, addedOnly(false));
            }
            if (channels != null && !channels.isEmpty()) follow(from, channels);
        }
        if (channels != null && channels != shown && playingFrom(channels)) {
            notePrimeList(channels, true); // for the next change
            // The page lists itself again on the way back from full screen: what plays goes on with it then, as from its own list.
            if (onSearchPage() && !radioMode && pickerFiltersChanged) followFrom = channels;
        }
        primeLists.keySet().removeIf(l -> !playingFrom(l));
    }

    /** Marks the row of what plays in the active pane, if the open list has it; returns that row, or -1. */
    private int checkPlayingRow() {
        int row = playingIndex(shown);
        int next = row >= 0 ? row + shownCountries.size() : ListView.INVALID_POSITION;
        int prev = channelList.getCheckedItemPosition();
        if (prev != next) {
            if (next >= 0) channelList.setItemChecked(next, true);
            else if (prev >= 0) channelList.setItemChecked(prev, false);
        }
        checkGuideKeys();
        return row;
    }

    private static final int ROW_PLAYING = 1, ROW_GROUP = 2, ROW_META = 4;

    /** Updates only the visible rows affected by a playback, group or stream-status change, without rebuilding the list. */
    private void refreshVisibleChannelRows(ListView list, List<Group> countries, List<Channel> channels,
                                           int fields, String onlyKey) {
        if (list == null) return;
        int first = list.getFirstVisiblePosition(), nc = countries.size();
        for (int i = 0, n = list.getChildCount(); i < n; i++) {
            int idx = first + i - nc;
            Object tag = list.getChildAt(i).getTag();
            if (idx < 0 && idx >= -nc && (fields & ROW_META) != 0 && onlyKey == null && tag instanceof TextView[]) {
                UiWrites.setIfChanged(((TextView[]) tag)[1], countryLine(countries.get(idx + nc), list == splitPickerList));
            }
            if (idx < 0 || idx >= channels.size() || !(tag instanceof ChannelHolder)) continue;
            Channel c = channels.get(idx);
            if (onlyKey != null && !onlyKey.equals(c.key())) continue;
            ChannelHolder h = (ChannelHolder) tag;
            boolean marked = false; // the mark came or went: the badge has less room beside the name, or more
            if ((fields & ROW_PLAYING) != 0) {
                UiWrites.setIfChanged(h.name, rowName(c, list == channelList && idx == movingRow));
                marked = PlayingMark.show(h.name, playingRow(c));
            }
            if (marked || (fields & (ROW_GROUP | ROW_META)) != 0) showRowDetails(h, c, list == splitPickerList);
        }
    }

    /** What a country or category found by a search is and how many it has, under its name, or the note of Add a channel. */
    private String countryLine(Group g, boolean pop) {
        if (g.type == Group.ADD_CUSTOM) return addCustomHint();
        boolean radioList = isRadioList(pop), category = g.type == Group.CATEGORY;
        // As in the list of countries: for radio none with a genre or Hide failed the directory can't count by.
        int n = radioList && !category ? radioCountryCount(g, "") : countOf(g, radioList);
        return I18n.t(category ? "Category" : "Country") + (n > 0 ? Channel.KINDS + I18n.count(n, radioList) : ""); // no prime time icon at its end (owner, 2026-12-26; it had one since 2026-12-19)
    }

    // ------------------------------------------------------------------ prime time (owner, 2026-12-19)

    /** The setting that showed prime time until 1.4.10 (a backup can bring it back): a filter left on while it was off stays off. */
    private void leavePrimeSetting() {
        if (!prefs.contains("set_primeTime")) return;
        if (!on("primeTime", false)) PrefWrites.putIfChanged(statePrefs, "primeOnly", null);
        PrefWrites.putIfChanged(prefs, "set_primeTime", null);
    }

    /**
     * Time zones on the globe was a setting until it became a pill of the globe's (owner, 2026-12-20): whoever had
     * it on has the pill on.
     */
    private void leaveGlobeTimesSetting() {
        if (!prefs.contains("set_globeTimes")) return;
        if (on("globeTimes", false)) PrefWrites.putIfChanged(statePrefs, "globeZones", "on");
        PrefWrites.putIfChanged(prefs, "set_globeTimes", null);
    }

    /** The globe's Time zones pill: the globe drawn as a map of time zones, with local times. */
    private boolean globeZones() {
        return statePrefs.contains("globeZones");
    }

    /** The Time zones pill chosen: lit or not in place, and the globe drawn again; nothing else changes. */
    private void toggleGlobeZones(View chip) {
        boolean on = !globeZones();
        PrefWrites.putIfChanged(statePrefs, "globeZones", on ? "on" : null);
        chip.setSelected(on);
        tellGlobeTimes();
        if (chip.hasFocus()) showGlobeKeys(true); // what OK does now
    }

    /** The Prime time filter, one for every list, TV and radio. */
    private boolean primeOnly() {
        return statePrefs.contains("primeOnly");
    }

    private void setPrimeOnly(boolean only) {
        setToggle("primeOnly", only);
        if (!only) radio.letGoOfSeveral(); // Radio's stations of the countries in prime time: no list shows them now
    }

    /**
     * The Recently added filter (owner, 2026-12-20), one for every list, TV and radio: only what updates of
     * the lists added a stream for.
     */
    private boolean addedOnly(boolean radioList) {
        return showsAdded(radioList) && statePrefs.contains("addedOnly");
    }

    /** For TV, no update may have added anything yet: then there is nothing to filter. Radio's directory says what is new. */
    private boolean showsAdded(boolean radioList) {
        TvRepository.Data d = radioList ? null : tv.data();
        return radioList || d != null && d.anyAdded;
    }

    private void setAddedOnly(boolean only) {
        setToggle("addedOnly", only);
    }

    private void setToggle(String key, boolean only) {
        PrefWrites.putIfChanged(statePrefs, key, only ? "on" : null);
        if (!primeLists.isEmpty()) ui.post(this::leavePrimeLists); // once the open page has listed itself again
    }

    /** The Quality filter (owner, 2026-12-31), one of {@link Channel#QUALITIES} for every list of TV channels; null for any. Radio has none. */
    private String quality() {
        String chosen = statePrefs.getString("quality", null);
        return chosen != null && Arrays.asList(Channel.QUALITIES).contains(chosen) ? chosen : null;
    }

    private void setQuality(String quality) {
        PrefWrites.putIfChanged(statePrefs, "quality", quality);
        if (!primeLists.isEmpty()) ui.post(this::leavePrimeLists); // as setToggle
    }

    private static String qualityLabel(String quality) {
        if (quality == null) return I18n.t("All qualities");
        switch (quality) {
            case "2160": return "4K";
            case "1080": return I18n.t("1080p or better");
            case "720": return I18n.t("720p or better");
            default: return I18n.t("Below 720p");
        }
    }

    /**
     * {value, label, name, count}: All qualities, then each that some of {@code channels} (what the other filters let through)
     * come in; the one chosen stays, with 0. A channel in several counts in each.
     */
    static List<String[]> qualityItems(Channels channels, String now) {
        int[] counts = new int[Channel.QUALITIES.length + 1]; // the last: all of them
        channels.forEach(c -> {
            counts[Channel.QUALITIES.length]++;
            for (int i = 0; i < Channel.QUALITIES.length; i++) if (c.inQuality(Channel.QUALITIES[i])) counts[i]++;
        });
        List<String[]> items = new ArrayList<>();
        items.add(new String[]{"*", "📶  " + qualityLabel(null), "", String.valueOf(counts[Channel.QUALITIES.length])});
        for (int i = 0; i < Channel.QUALITIES.length; i++) {
            String each = Channel.QUALITIES[i];
            if (counts[i] > 0 || each.equals(now)) items.add(new String[]{each, qualityLabel(each), "", String.valueOf(counts[i])});
        }
        return items;
    }

    /** The quality drop-down, alike everywhere. @param channels what the other filters let through; pop: from the channel pop-up */
    private void showQualities(View chip, Channels channels, boolean pop) {
        String now = quality();
        List<String[]> items = qualityItems(channels, now);
        showFilterPicker("📶  " + I18n.t("Quality"), items, items.size(), now == null ? "*" : now, val -> {
            if (val.equals(now == null ? "*" : now)) return;
            setQuality(val.equals("*") ? null : val);
            toggleChanged(pop);
        }, chip);
    }

    /** Whether a filter that every page shares, besides the language, is on: Prime time, Recently added or, for TV, Quality. */
    private boolean toggled(boolean radioList) {
        return primeOnly() || addedOnly(radioList) || !radioList && quality() != null;
    }

    /** @param radioList cleared in Radio, which leaves TV's quality alone: it isn't shown there */
    private void clearToggles(boolean radioList) {
        setPrimeOnly(false);
        setAddedOnly(false);
        if (!radioList) setQuality(null);
    }

    /** What Recently added lists, in place of an empty list; not in any hint (owner, 2026-12-29). */
    private static String addedNote() {
        return I18n.f("Only streams added in the last %d days", newForDays);
    }

    /** Mark as new for, in days (Settings): what Recently added lists and 🆕 marks, TV and Radio. */
    private static int newForDays = NewMarks.DEFAULT_DAYS;

    /** Gives TV and Radio the Mark as new for setting. */
    private void applyNewFor() {
        newForDays = settingInt("newDays", NewMarks.DEFAULT_DAYS);
        long ms = newForDays * Util.DAY_MS;
        TvRepository.newForMs = ms;
        radio.setNewFor(ms);
    }

    /** Mark as new for changed: the channels marked again (the lists as they are), and what is shown made again. */
    private void newForChanged() {
        if (settingInt("newDays", NewMarks.DEFAULT_DAYS) == newForDays) return; // chosen again: nothing to mark anew
        applyNewFor();
        runBg(() -> {
            boolean tvMoved = tv.markAgain();
            postUi(() -> newMarksMoved(tvMoved, true)); // Radio's are listed for the days when next asked for
        });
    }

    /** In place of an empty list: with Recently added on, what it lists. */
    private String nothingListed(boolean radioList, String otherwise) {
        return addedOnly(radioList) ? addedNote() : I18n.t(otherwise);
    }

    /**
     * Whether an update of the lists added this channel within the days chosen, as Recently added lets it through: one tied to one of
     * its streams (in a group, or a Guide row of the stream that plays) goes by that stream; a station by the stations kept new.
     * As one look at what is new has it: a whole list goes by one, never partly by the one before (a mark run out meanwhile).
     */
    static boolean isNew(Channel c, TvRepository.Data d) {
        if (c.radio) return c.added;
        if (d == null) return false;
        int stream = c.groupStream();
        return stream >= 0 ? d.addedStreams.contains(c.sources.get(stream).url) : d.addedIds.contains(c.id);
    }

    /** Recently added's test, by one look at what is new ({@link #isNew(Channel, TvRepository.Data)}). */
    private static java.util.function.Predicate<Channel> newTest(TvRepository.Data d) {
        return c -> isNew(c, d);
    }

    /** What Recently added ({@code added}) and Quality let through of TV's channels, in one test; null with neither on. */
    private static java.util.function.Predicate<Channel> tvTest(TvRepository.Data d, boolean added, String quality) {
        java.util.function.Predicate<Channel> isNew = added ? newTest(d) : null;
        if (quality == null) return isNew;
        java.util.function.Predicate<Channel> fits = c -> c.inQuality(quality);
        return isNew == null ? fits : isNew.and(fits);
    }

    /**
     * Whether a stream has 🆕 in its channel's list of streams: one of several that came with an update within the days chosen,
     * while Channel details, or in the Guide its own, tell of what is new (owner, 2026-12-30: "always controlled by the channel /
     * guide details", whatever the filter; for some hours before that it went by the filter).
     */
    private boolean isNewStream(Channel c, int stream) {
        TvRepository.Data d = c.radio || !(guideShowing() ? guideRowDetails.tell(Channel.Row.ADDED) : rowsTell(false, Channel.Row.ADDED)) ? null : tv.data();
        return d != null && c.sources.size() > 1 && d.addedStreams.contains(c.sources.get(stream).url);
    }

    /** OK turned Prime time or Recently added on or off, or chose a quality, in the pop-up or on the page showing. */
    private void toggleChanged(boolean pop) {
        if (pop) {
            pickerFiltersChanged = true;
            refreshSplitPickerList();
        } else {
            filtersChanged();
        }
    }

    /** Settings changed from when to when prime time is. */
    private void primeTimeChanged() {
        followPrimeTime();
        primeShown = PrimeTime.countries();
        clockListOld = false;
        if (primeOnly()) { // the filter lets others through
            filtersChanged();
            if (splitPickerShowing()) refreshSplitPickerList();
        } else {
            tellGlobeTimes(); // marked by these hours
        }
    }

    /** The countries in prime time that the lists show. */
    private java.util.Set<String> primeShown = Collections.emptySet();
    /** What the Prime time or Recently added filter lists has changed by the clock: listed again once the highlight isn't in it. */
    private boolean clockListOld;
    /** The same for the Change channel / Add stream pop-up's list. */
    private boolean pickerListOld;

    private final Runnable primeTick = () -> {
        primeTimeMoved();
        markNewIfDue();
        addedDayMoved();
        followPrimeTime();
    };

    /**
     * Once a channel or station marked new has stopped being new (Mark as new for): marked again, and the lists with
     * it; on each prime time step, and on coming back to WorldTV.
     */
    private void markNewIfDue() {
        long now = System.currentTimeMillis();
        boolean tvDue = now >= tv.newUntil(), radioDue = now >= radio.newUntil();
        if (!tvDue && !radioDue) return;
        runBg(() -> {
            boolean tvMoved = tvDue && tv.markAgain(), radioMoved = radioDue && radio.markAgain();
            if (tvMoved || radioMoved) postUi(() -> newMarksMoved(tvMoved, radioMoved));
        });
    }

    /** Looks again whenever a country may enter or leave prime time, only while WorldTV is on screen. */
    private void followPrimeTime() {
        ui.removeCallbacks(primeTick);
        PrimeTime.range(minuteOfDay("primeFrom", PrimeTime.DEFAULT_FROM), minuteOfDay("primeTo", PrimeTime.DEFAULT_TO));
        tellHome();
        if (!stopped) ui.postDelayed(primeTick, PrimeTime.untilNextStep());
    }

    /** The TV's own country goes by the TV's time zone. */
    private static void tellHome() {
        String zone = java.util.TimeZone.getDefault().getID();
        PrimeTime.home(zoneCountry(zone), zone); // a zone of no country, such as GMT+3: as for the other countries
    }

    private int minuteOfDay(String key, int def) {
        return Math.floorMod(settingInt(key, def), PrimeTime.DAY);
    }

    /** Other countries are in prime time now: what the filter lists is made again. No row says where it is prime time (owner, 2026-12-26). */
    private void primeTimeMoved() {
        java.util.Set<String> now = PrimeTime.countries();
        if (now.equals(primeShown)) return;
        primeShown = now;
        clockListsOld(primeOnly(), primeOnly());
    }

    /**
     * What is new has changed (one stopped being new, one dated ahead became new, or Mark as new for changed): as when
     * prime time moves, what Recently added lists is made again once the highlight has left it (no row of a list is marked).
     * Nothing else is made again: not a group being put in order, nor counts that don't go by it (Codex, 2026-12-20).
     */
    private void newMarksMoved(boolean tvMoved, boolean radioMoved) {
        // The page's mode, and the pop-up's, which can be the other (a station that plays while in TV).
        boolean page = radioMode ? radioMoved : tvMoved, pop = splitPickerShowing() && (splitPickerRadio ? radioMoved : tvMoved);
        if (tvMoved && guideRowDetails.tell(Channel.Row.ADDED)) refreshVisibleGuideRows();
        if (!page && !pop) return; // the other's lists are made anew when it is switched to
        if (tvMoved && rowsTell(false, Channel.Row.ADDED) || radioMoved && rowsTell(true, Channel.Row.ADDED)) refreshRowBadges();
        // The pill chosen, not addedOnly(): with the last new channel run out, TV's is no longer there, and the list
        // has to be made without it (Opus review, 2026-12-20).
        boolean chosen = statePrefs.contains("addedOnly");
        clockListsOld(chosen && page, chosen && pop);
    }

    /**
     * The lists a filter that goes by the clock makes (Prime time, Recently added) are old: the page's, Guide's and
     * globe's if {@code lists}, the pop-up's if {@code picker}; listed again now where the highlight isn't in them, else
     * once it has left them (the focus listener).
     */
    private void clockListsOld(boolean lists, boolean picker) {
        clockListOld |= lists;
        pickerListOld |= picker && splitPickerShowing() && splitPickerTab == TAB_BROWSE;
        if (pickerListOld && !splitPickerList.hasFocus() && !listPickerShowing()) refreshSplitPickerList();
        // Nothing moves under the highlight, or under a pop-up about one of the rows: the focus listener does it later.
        if (clockListOld && !fullscreen && !overlayOverPage() && !channelList.hasFocus() && !guideList.hasFocus() && !globe.hasFocus()) refreshClockLists();
    }

    /** Lists again what Prime time or Recently added lets through, if that has changed: the highlight has left the list. */
    private void refreshClockLists() {
        if (!clockListOld) return;
        clockListOld = false;
        if (onSearchPage()) refill(this::reopenCurrentGroup);
        refreshGlobe();
        if (guideShowing()) listGuide();
    }

    /** What visible Guide rows tell of their channels, and the ▶, without notifying the adapter. */
    private void refreshVisibleGuideRows() {
        if (guideList == null) return;
        Channel now = current();
        int first = guideList.getFirstVisiblePosition();
        for (int i = 0, n = guideList.getChildCount(); i < n; i++) {
            int idx = first + i;
            if (idx < 0 || idx >= guideChannels.size()) continue;
            Object tag = guideList.getChildAt(i).getTag();
            if (!(tag instanceof GuideHolder)) continue;
            Channel c = guideChannels.get(idx);
            GuideHolder h = (GuideHolder) tag;
            bindGuideChannel(h, c, now);
        }
    }

    /**
     * A Guide row's channel. Each guide that arrives binds the rows again: the same text set again would start it
     * scrolling over. No icons at the end of its line, neither prime time's nor 🆕 (owner, 2026-12-21).
     */
    private void bindGuideChannel(GuideHolder h, Channel c, Channel now) {
        UiWrites.setIfChanged(h.name, c.name);
        PlayingMark.show(h.name, now != null && c.key().equals(now.key()));
        String line = c.guideLine(trueOf(c, guideRowDetails.tells, false));
        UiWrites.setIfChanged(h.meta, line);
        show(h.meta, !line.isEmpty()); // with nothing chosen the name stands alone, in the middle of its row
    }

    /**
     * Whether this row is what plays in the active pane: the channel, and the stream when the row is tied to one
     * (a group can hold several streams of a channel).
     */
    private boolean playingRow(Channel row) {
        Pane p = active();
        if (p.channel == null || !row.key().equals(p.channel.key())) return false;
        // By address: the row's copy may have its streams in another order than the one playing.
        String tied = row.groupStream() < 0 ? null : row.groupStreamUrl();
        return tied == null || p.sourceIndex >= 0 && p.sourceIndex < p.channel.sources.size()
                && tied.equals(p.channel.sources.get(p.sourceIndex).url);
    }

    /** The row of what plays in the active pane: the one with its stream, else exact/first match; or -1. */
    private int playingIndex(List<Channel> list) {
        Channel now = current();
        if (now == null || list == null) return -1;
        String key = now.key();
        int first = -1, exact = -1;
        for (int i = 0; i < list.size(); i++) {
            Channel c = list.get(i);
            if (!c.key().equals(key)) continue;
            if (first < 0) first = i;
            if (c.groupStream() >= 0 && playingRow(c)) return i;
            if (exact < 0 && (c == now || c.groupStream() < 0 && now.groupStream() < 0)) exact = i;
        }
        return exact >= 0 ? exact : first;
    }

    /** Where a setting is, as a message tells it: "⚙ Settings → Browsing → Recently played". */
    static String settingsPath(String section, String setting) {
        return "⚙ " + I18n.t("Settings") + " → " + I18n.t(section) + " → " + I18n.t(setting);
    }

    private String nothingRecent(boolean radioList) {
        if (recentLimit() == 0) {
            return I18n.f("Recent is off.\nTurn it on in %s.", settingsPath("Browsing", "Recently played"));
        }
        return I18n.t(radioList ? "Nothing here yet.\nStations you listen to show up here." : "Nothing here yet.\nChannels you watch show up here.");
    }

    /** An empty page of groups says what a group is, for someone who opens it without knowing (owner, 2026-12-30). */
    static String nothingInGroup(String group, boolean radioList) {
        return I18n.t(group == null
                ? radioList ? "No groups yet.\nA group is a list of your own, such as Favorites or News.\nHold OK on a station to add it to one." : "No groups yet.\nA group is a list of your own, such as Favorites or News.\nHold OK on a channel to add it to one."
                : radioList ? "This group is empty.\nHold OK on a station to add it to a group." : "This group is empty.\nHold OK on a channel to add it to a group.");
    }

    private void runSearch(String query) {
        final int token = newLoad();
        final String q = query.trim();
        fillRecentSearches(q);
        if (!radioMode) {
            browseTv(q);
            return;
        }
        setChipRowVisible(browseCountryRow, false);
        RadioBrowse.Query stations = radioBrowse.query(q, broadcastLang(), primeOnly(), addedOnly(true));
        loadPaged(token, () -> matchCountries(q), stations, q.isEmpty() ? nothingListed(true, "No stations found.")
                : I18n.f("No stations match “%s”.", q));
    }

    // ------------------------------------------------------------------ search & browse (TV)

    /** The query, the chosen country and the chosen category all narrow the same list. */
    private void browseTv(String q) {
        TvRepository.Data d = tv.data();
        setChipRowVisible(browseCountryRow, d != null);
        if (d == null) {
            setChannels(new ArrayList<>(), noTvListText());
            return;
        }
        BrowseResult found = browseResult(d, q, false);
        fillBrowseChips(d, found, false);
        // Filtered already (browseResult): not gone through a second time.
        setResults(found.rows, found.channels, q.isEmpty() ? nothingListed(false, "No channels here.")
                : I18n.f("No channels or countries match “%s”.", q), true);
    }

    /** What a query and the filters give, for Search & browse and for the channel pop-up alike. */
    private static final class BrowseResult {
        final List<Channel> channels = new ArrayList<>();
        /** Countries and categories whose name matches the query: OK makes one the filter. */
        final List<Group> rows = new ArrayList<>();
        /** Channels per category before the category filter, "" for those without one. */
        final Map<String, Integer> categoryCounts = new HashMap<>();
        int total;
    }

    // Search & browse's filters and the channel pop-up's own copy of them (pop = the pop-up's).
    private String filterCountry(boolean pop) { return pop ? pickCountry : browseCountry; }

    private String filterCategory(boolean pop) { return pop ? pickCategory : browseCategory; }

    private String filterLang(boolean pop) { return pop ? resolveBroadcastLang(pickLang) : broadcastLang(); }

    private EditText filterBox(boolean pop) { return pop ? splitPickerSearch : searchBox; }

    private LinearLayout filterRow(boolean pop) { return pop ? splitPickerFilterRow : browseCountryRow; }

    private BrowseResult browseResult(TvRepository.Data d, String q, boolean pop) {
        String country = filterCountry(pop), category = filterCategory(pop);
        // The lists may have been downloaded again since the filters were chosen.
        if (country != null && !d.byCountry.containsKey(country)) country = null;
        if (category != null && !category.isEmpty() && !d.byCategory.containsKey(category)) category = null;
        if (pop) {
            pickCountry = country;
            pickCategory = category;
        } else {
            browseCountry = country;
            browseCategory = category;
        }
        BrowseResult out = new BrowseResult();
        String lang = filterLang(pop);
        java.util.Set<String> playing = playingToExclude(pop);
        final String chosenCategory = category;
        // Every category is counted, so the category list can tell how many choosing each would show.
        forEachTvFiltered(d, country, null, q, lang, playing, c -> {
            countCategories(out, c);
            if (inCategory(c, chosenCategory)) out.channels.add(c);
        });
        String nq = norm(q);
        if (nq.isEmpty()) return out;
        // A search keeps to the filters in use: no other countries or categories offered once one is chosen (owner).
        for (Group g : country != null ? Collections.<Group>emptyList() : d.countries) {
            if (I18n.countryMatches(g.id, g.name(), nq)) {
                addCounted(out.rows, g, countTvFiltered(d, g.id, categoryFor(g.id, chosenCategory), "", lang, playing));
            }
        }
        for (Group g : chosenCategory != null ? Collections.<Group>emptyList() : d.categories) {
            if (norm(g.label).contains(nq) || g.id.contains(nq)) {
                addCounted(out.rows, g, countTvFiltered(d, country, g.id, "", lang, playing));
            }
        }
        return out;
    }

    /** Counts a channel in the total and under each of its categories ("" for none). */
    private static void countCategories(BrowseResult out, Channel c) {
        out.total++;
        boolean any = false;
        for (String id : c.categories) {
            if (id == null || id.isEmpty()) continue;
            out.categoryCounts.merge(id, 1, Integer::sum);
            any = true;
        }
        if (!any) out.categoryCounts.merge("", 1, Integer::sum);
    }

    /** A country or category with as many channels as choosing it would show; left out when that's none. */
    private static void addCounted(List<Group> rows, Group g, int count) {
        if (count > 0) rows.add(new Group(g.type, g.id, g.label, count));
    }

    /** The streams the pop-up can't give a pane, as another one plays them; null when there is nothing to leave out. */
    private java.util.Set<String> playingToExclude(boolean pop) {
        return pop && (splitPickerAdding || multiView()) ? streamsOnScreen(splitPickerAdding ? null : active()) : null;
    }

    /** Counts matching TV channels without allocating temporary channel lists. */
    private int countTvFiltered(TvRepository.Data d, String country, String category,
                                String q, String lang, java.util.Set<String> playing) {
        int[] count = {0};
        forEachTvFiltered(d, country, category, q, lang, playing, c -> count[0]++);
        return count[0];
    }

    /**
     * The TV channels that filters let through, for every list, count and filter choice alike, given to
     * {@code action} without a list in between: hidden ones left out, then the country (null: any), category
     * (null: any; "": none), search, broadcast language ("any"), the quality chosen, prime time and what was added last. The add-a-stream pop-up leaves out what can't
     * be added ({@code playing}). The channel playing stays, if it is from where the filters say.
     */
    private void forEachTvFiltered(TvRepository.Data d, String country, String category,
                                   String q, String lang, java.util.Set<String> playing,
                                   java.util.function.Consumer<Channel> action) {
        forEachTvFiltered(d, country, category, q, lang, quality(), playing, action);
    }

    /** The same with another quality than the one chosen (null: any), for the list of qualities. */
    private void forEachTvFiltered(TvRepository.Data d, String country, String category,
                                   String q, String lang, String quality, java.util.Set<String> playing,
                                   java.util.function.Consumer<Channel> action) {
        String nq = norm(q);
        boolean hideGeo = on("hideGeo", false);
        boolean hideFailed = on("hideFailed", false);
        boolean language = !"any".equals(lang), prime = primeOnly();
        java.util.function.Predicate<Channel> also = tvTest(d, addedOnly(false), quality);
        Channel keep = current();
        List<Channel> source = d.pickerSource(country, category == null || category.isEmpty() ? null : category);
        for (Channel c : source) {
            if (!passesFilters(c, hideGeo, hideFailed, language, lang, prime, also, keep)) continue;
            if (country != null && !country.equals(c.country)) continue;
            if (!inCategory(c, category)) continue;
            if (!nq.isEmpty() && !c.searchName().contains(nq)) continue;
            if (playing == null || canAddStream(c, playing)) action.accept(c);
        }
    }

    /** Stations per country, counted when its list was open: the directory's own numbers know nothing of the filters. */
    private final FilteredCounts radioCounts = new FilteredCounts();
    /** The country's list whose number is kept there, while it is the one on screen: it tells it again when rows leave it. */
    private String countedCountry;

    /** What {@link #radioCounts} are good for: nothing is hidden with Hide streams that failed off. */
    private int hiddenNow() {
        return on("hideFailed", false) ? stats.hiddenChanges() : 0;
    }

    private String radioCountKey(String country) {
        return country + "|" + broadcastLang() + "|" + on("hideFailed", false);
    }

    /** A country's number in the menu, on the globe and in lists; 0 when it isn't known with the language chosen. */
    private int countOf(Group g, boolean radioList) {
        if (g.type != Group.COUNTRY || !radioList) return g.count;
        Integer n = radioCounts.get(radioCountKey(g.id), hiddenNow());
        if (n != null) return n;
        // The directory's number, unless Hide failed may leave some of them out.
        boolean whole = broadcastLang().equals("any") && (!on("hideFailed", false) || !stats.radioFailedIn().contains(g.id));
        return whole ? g.count : 0;
    }

    private static String browseCountryLabel(TvRepository.Data d, String code) {
        for (Group g : d.countries) if (g.id.equals(code)) return g.label;
        return code;
    }

    /**
     * The one row of 🔍, its search box (folded) and the filter chips beside them, on Search & browse and in the
     * pop-up alike. @return the column the chip rows go in
     */
    private LinearLayout searchRow(boolean pop, int boxWidthDp) {
        // Typing again: results of the last search that arrive now mustn't take the highlight from the box.
        SearchPill pill = new SearchPill(boxWidthDp, I18n.t("Type a name…"), I18n.t("Search & browse"), () -> {
            if (pop) {
                pickerFocusWhenLoaded = false;
                focusPickerSearch();
            } else {
                focusChannelsWhenLoaded = false;
                focusSearchBox();
            }
        }, () -> searchDone(pop));
        if (pop) {
            pickerPill = pill;
            splitPickerSearchRow = pill.row;
            splitPickerSearchChip = pill.chip;
            splitPickerSearch = pill.box;
        } else {
            browsePill = pill;
            browseBar = pill.row;
            searchChip = pill.chip;
            searchBox = pill.box;
        }
        return pill.chips;
    }

    /** A row of filters that scrolls when it must, for a {@link Tray}. */
    private LinearLayout browseChipRow(LinearLayout parent) {
        ChipRow row = new ChipRow();
        row.setGravity(Gravity.CENTER_VERTICAL);
        HorizontalScrollView hs = new HorizontalScrollView(this) {
            @Override
            protected void onMeasure(int widthSpec, int heightSpec) {
                // The chips close in when they would scroll: the room they have is this one's.
                row.scrollRoom = MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED ? 0
                        : MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        hs.setHorizontalScrollBarEnabled(false);
        hs.setClipToPadding(false);
        hs.addView(row);
        hs.setVisibility(View.GONE);
        parent.addView(hs, new LinearLayout.LayoutParams(MATCH, WRAP));
        return row;
    }

    static final int GLIDE_MS = 160;
    /** Measures names not shown now, and how wide each came out. */
    private TextView nameMeasure;
    private final Map<String, Integer> nameWidths = new HashMap<>();

    /** How wide a chip's whole name is, its icon too, without the chip's sides. */
    private int nameWidth(String name) {
        Integer known = nameWidths.get(name);
        if (known != null) return known;
        if (nameMeasure == null) {
            nameMeasure = text(NOTE_SP, TEXT, true);
            nameMeasure.setSingleLine(true);
            nameMeasure.setLayoutParams(new ViewGroup.LayoutParams(WRAP, WRAP)); // a second text looks at them
        }
        nameMeasure.setText(name);
        nameMeasure.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        if (nameWidths.size() > 400) nameWidths.clear();
        nameWidths.put(name, nameMeasure.getMeasuredWidth());
        return nameMeasure.getMeasuredWidth();
    }

    /**
     * A row of filter chips. Short of room, the chips showing only their icon close in around it first (down to
     * {@link #TIGHT_SIDE_DP} each side), so the one showing its name has as much of it as can be. Then a row that
     * scrolls ({@link #scrollRoom}) scrolls; one with a width of its own (the globe's card) cuts the widest short, so
     * the others, ✕ at the end too, are always seen whole (owner, 2026-12-18).
     */
    private final class ChipRow extends LinearLayout {
        /** For a row in a scroll view, the scroll view's room; 0 when not known. */
        int scrollRoom;
        /** 🔍 in front of the row, which has as much room around it as the chips have; null for none. */
        View lead;
        /** The room each chip has at each side now. */
        int side;
        /** Where the last of several chips ends, its margin too; 0 for a chip alone. */
        int ends;

        ChipRow() {
            super(MainActivity.this);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int n = getChildCount(), full = dp(CHIP_SIDE_DP);
            boolean scrolls = MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED;
            int room = (scrolls ? scrollRoom : MeasureSpec.getSize(widthSpec)) - getPaddingLeft() - getPaddingRight();
            // 🔍 in front shares in it all: what it has beyond a chip's usual room counts as the row's, so the same comes
            // out whatever 🔍 has from the time before.
            boolean led = scrolls && room > 0 && lead != null && lead.getVisibility() == VISIBLE;
            if (led) room += 2 * (lead.getPaddingLeft() - full);
            // Each chip's room is worked out first and set once: a change lays the row out again.
            int[] natural = new int[n];
            int used = measureWhole(natural, full), others = 0, widest = -1;
            for (int i = 0; i < n; i++) {
                if (getChildAt(i).getVisibility() == GONE) continue;
                others++;
                if (widest < 0 || natural[i] > natural[widest]) widest = i;
            }
            // The one showing its name is as wide as the row's longest name, as far as there is room: whichever has the
            // highlight, only the two that change move, and the rest stay where they are (owner, 2026-12-29: "they twitch").
            int open = openChip(), wider = 0;
            if (open >= 0 && room > 0) {
                int most = room - (used - natural[open] - 2 * (full - dp(TIGHT_SIDE_DP)) * (others - 1 + (led ? 1 : 0)));
                wider = Math.max(0, Math.min(longestName() + 2 * full, most) - natural[open]);
                natural[open] += wider;
                used += wider;
                if (natural[open] > natural[widest]) widest = open;
            }
            int each = 0, left = 0; // left: pixels over, one for each side of the first few, so the row ends where it should
            boolean named = false;
            if (room > 0 && used > room && widest >= 0) {
                // One showing its name keeps its room; with none (all much alike), all close in. Each gives up as much
                // on both sides, in whole pixels.
                int next = 0;
                for (int i = 0; i < n; i++) if (i != widest && getChildAt(i).getVisibility() != GONE) next = Math.max(next, natural[i]);
                named = natural[widest] - next > full;
                int give = Math.max(1, (named ? others - 1 : others) + (led ? 1 : 0)) * 2;
                each = Math.min(full - dp(TIGHT_SIDE_DP), (used - room + give - 1) / give);
                left = Math.max(0, room - (used - each * give));
            }
            // With the others as close in as they go and still too little room, the one showing its name gives up
            // some of its own sides before any of its name (seven pills on the globe's narrow card). Worked out here,
            // once, so a measure never sets them back and forth.
            int namedSide = full;
            if (named) {
                int over = used - 2 * each * (others - 1 + (led ? 1 : 0)) - room;
                if (over > 0) namedSide = Math.max(dp(TIGHT_SIDE_DP), full - (over + 1) / 2);
            }
            // With room to spare, the chips share it, so the row is as wide as what is under it (owner, 2026-12-29). One
            // alone stays as it is.
            int more = 0;
            if ((scrolls || MeasureSpec.getMode(widthSpec) == MeasureSpec.EXACTLY) && each == 0 && room > used && others > 1) {
                int spare = room - used, sides = 2 * (led ? others + 1 : others);
                more = Math.max(0, spare / sides);
                left = Math.max(0, spare % sides);
            }
            side = full - each + more;
            for (int i = 0; i < n; i++) {
                View c = getChildAt(i);
                if (c.getVisibility() == GONE) continue;
                int s = i == widest && named ? namedSide : side;
                if (i == open) sides(c, s + wider / 2 + (left > 0 ? 1 : 0), s + wider - wider / 2 + (left > 1 ? 1 : 0));
                else sides(c, s + (left > 0 ? 1 : 0), s + (left > 1 ? 1 : 0));
                left -= 2;
            }
            super.onMeasure(widthSpec, heightSpec);
            if (scrolls || each == 0) return; // in a row that scrolls, what still doesn't fit scrolls into view
            used = measureWhole(natural, -1); // as they are now: an icon's chip has a width it keeps at least
            if (used <= room) return;
            View w = getChildAt(widest); // the widest gets what is left
            w.measure(MeasureSpec.makeMeasureSpec(Math.max(0, natural[widest] - (used - room)), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(w.getMeasuredHeight(), MeasureSpec.EXACTLY));
        }

        /**
         * A row that scrolls brings the chip with the highlight into view as it gets it, before it grows to show its
         * name: all of it is brought into view once laid out wider.
         */
        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            super.onLayout(changed, l, t, r, b);
            bringIntoView(getFocusedChild());
            int chips = 0, end = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View c = getChildAt(i);
                if (c.getVisibility() == GONE) continue;
                chips++;
                end = c.getRight() + ((MarginLayoutParams) c.getLayoutParams()).rightMargin;
            }
            ends = chips > 1 ? end : 0;
            glide(chips > 1);
        }

        private void bringIntoView(View f) {
            if (f == null || !(getParent() instanceof HorizontalScrollView)) return;
            HorizontalScrollView hs = (HorizontalScrollView) getParent();
            int seen = hs.getWidth() - hs.getPaddingLeft() - hs.getPaddingRight(), x = hs.getScrollX();
            MarginLayoutParams lp = (MarginLayoutParams) f.getLayoutParams();
            int left = f.getLeft() - lp.leftMargin, right = f.getRight() + lp.rightMargin; // with its lift's room
            if (seen <= 0) return;
            if (right > x + seen) hs.scrollTo(right - seen, 0);
            else if (left < x) hs.scrollTo(left, 0);
        }

        /** Whether a chip shows its name only at times: a filter while it has the highlight, a tab while it is open. */
        private boolean opens(View c) {
            return c.getVisibility() != GONE && (iconChips.contains(c) || String.valueOf(c.getTag()).startsWith("tab"));
        }

        /** The one of them showing its name now, or -1. */
        private int openChip() {
            for (int i = 0; i < getChildCount(); i++) {
                View c = getChildAt(i);
                if (opens(c) && ((TextView) c).length() == c.getContentDescription().length()) return i;
            }
            return -1;
        }

        private int longestName() {
            int most = 0;
            for (int i = 0; i < getChildCount(); i++) if (opens(getChildAt(i))) most = Math.max(most, nameWidth(getChildAt(i).getContentDescription().toString()));
            return most;
        }

        /** Where each chip is seen, its left, its right and its words' start in the tray, as it was last placed. */
        private final Map<View, int[]> seen = new java.util.IdentityHashMap<>();
        /** The chips on their way, from where and to where in the row: three numbers each. */
        private View[] going = {};
        private int[] from = {}, to = {};
        /** Where the row starts in the tray: 🔍 before it can take another width. */
        private int start;
        private android.animation.ValueAnimator glider;

        /**
         * The chips glide from where they were seen to where they were just laid out, their edges moved without another
         * layout. Nothing moves in a row that has only now come on screen, and nothing runs once they are there.
         */
        private void glide(boolean several) {
            int at = 0;
            for (View v = this; !(v instanceof Tray) && v.getParent() instanceof View; v = (View) v.getParent()) {
                at += v.getLeft() - ((View) v.getParent()).getScrollX();
            }
            int n = getChildCount();
            View[] chips = new View[n];
            int[] was = new int[3 * n], will = new int[3 * n];
            boolean moves = false;
            for (int i = 0; i < n; i++) {
                View c = chips[i] = getChildAt(i);
                int[] before = c.getVisibility() == GONE ? null : seen.get(c);
                if (before != null && before[1] <= before[0]) before = null; // laid out before there was room: never seen
                will[3 * i] = c.getLeft();
                will[3 * i + 1] = c.getRight();
                will[3 * i + 2] = c.getLeft() + c.getPaddingLeft();
                for (int k = 3 * i; k < 3 * i + 3; k++) {
                    was[k] = before == null ? will[k] : before[k - 3 * i] - at;
                    if (was[k] != will[k]) moves = true;
                }
            }
            boolean same = at == start && Arrays.equals(chips, going) && Arrays.equals(will, to);
            start = at;
            if (glider != null && glider.isStarted() && same) { // laid out again on the way: on from where it is
                place(glider.getAnimatedFraction());
                return;
            }
            stopGlide();
            seen.clear();
            going = chips;
            from = was;
            to = will;
            if (!several || !moves || !isShown()) {
                place(1);
                return;
            }
            if (glider == null) {
                glider = android.animation.ValueAnimator.ofFloat(0, 1).setDuration(GLIDE_MS);
                glider.setInterpolator(new android.view.animation.DecelerateInterpolator());
                glider.addUpdateListener(a -> place((float) a.getAnimatedValue()));
            }
            glider.start();
        }

        private void place(float part) {
            for (int i = 0; i < going.length; i++) {
                View c = going[i];
                if (c.getVisibility() == GONE) continue;
                int l = between(3 * i, part), r = between(3 * i + 1, part), words = between(3 * i + 2, part);
                // Its far edge first when it goes past where it was: without a width for a moment, Android takes the
                // highlight off it, and 🔍 got it (found 2026-12-29: ▶ never left the open search box).
                if (l >= c.getRight()) c.setRight(r);
                if (c.getLeft() != l) c.setLeft(l);
                if (c.getRight() != r) c.setRight(r);
                if (c instanceof ArrowText) ((ArrowText) c).drift(words - l - c.getPaddingLeft());
                int[] at = seen.get(c);
                if (at == null) seen.put(c, at = new int[3]);
                at[0] = l + start;
                at[1] = r + start;
                at[2] = words + start;
            }
        }

        private int between(int k, float part) {
            return Math.round(from[k] + (to[k] - from[k]) * part);
        }

        private void stopGlide() {
            if (glider != null) glider.cancel();
        }

        /** Out of sight it is at once where it was going, and starts from nowhere when it is back. */
        @Override
        public void onVisibilityAggregated(boolean visible) {
            super.onVisibilityAggregated(visible);
            if (visible) return;
            stopGlide();
            place(1);
            seen.clear();
        }

        /**
         * Measures each chip at its whole width, with {@code side} each side of its text (or, with -1, the room it has
         * now); @return the row's, margins too
         */
        private int measureWhole(int[] widths, int side) {
            int used = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View c = getChildAt(i);
                if (c.getVisibility() == GONE) continue;
                MarginLayoutParams lp = (MarginLayoutParams) c.getLayoutParams();
                // As high as it is laid out: the last one to measure it decides (found 2026-12-30: flat tiles on the globe).
                c.measure(MeasureSpec.UNSPECIFIED, getChildMeasureSpec(MeasureSpec.UNSPECIFIED, 0, lp.height));
                widths[i] = c.getMeasuredWidth() + (side < 0 ? 0 : 2 * side - c.getPaddingLeft() - c.getPaddingRight());
                used += widths[i] + lp.leftMargin + lp.rightMargin;
            }
            return used;
        }

        /** A chip's room left and right of its text; set only when it changes, as it lays the row out again. */
        private void sides(View c, int left, int right) {
            if (c.getPaddingLeft() != left || c.getPaddingRight() != right) c.setPadding(left, c.getPaddingTop(), right, c.getPaddingBottom());
        }
    }

    private static void setChipRowVisible(LinearLayout row, boolean show) {
        setVisible((View) row.getParent(), show);
    }

    private static View selectedChip(LinearLayout row) {
        if (((View) row.getParent()).getVisibility() != View.VISIBLE) return null;
        for (int i = 0; i < row.getChildCount(); i++) if (row.getChildAt(i).isSelected()) return row.getChildAt(i);
        return null;
    }

    /** Whether Search & browse is the page open. */
    private boolean onSearchPage() {
        return currentGroup != null && currentGroup.type == Group.SEARCH;
    }

    /** Whether the search and its filters show: Search & browse, or the pop-up's Search tab. */
    private boolean onSearchTab(boolean pop) {
        return pop ? splitPickerTab == TAB_BROWSE : onSearchPage();
    }

    /** The first filter chip beside the search box, where ▶ from the box's end goes; null when none shows. */
    private View firstFilterChip(boolean pop) {
        LinearLayout row = pop ? splitPickerFilterRow : activeBrowseFilterRow();
        return row != null && ((View) row.getParent()).getVisibility() == View.VISIBLE && row.getChildCount() > 0 ? row.getChildAt(0) : null;
    }

    private LinearLayout activeBrowseFilterRow() {
        for (LinearLayout row : new LinearLayout[]{browseCountryRow, recentSearchRow}) {
            if (((View) row.getParent()).getVisibility() == View.VISIBLE && row.getChildCount() > 0) return row;
        }
        return null;
    }

    /** Where ↑ from the first result and ◀ held on any land: the lit filter chip, else the search box (expanded on Search & browse) or first group chip. */
    private View filterBarTarget(boolean pop, View otherwise) {
        LinearLayout row = pop ? splitPickerFilterRow : activeBrowseFilterRow();
        View chip = row != null ? selectedChip(row) : null;
        if (chip != null) return chip;
        boolean searching = onSearchTab(pop);
        if (searching) {
            pill(pop).open(true);
            return filterBox(pop);
        }
        if (row != null && ((View) row.getParent()).getVisibility() == View.VISIBLE && row.getChildCount() > 0) {
            return row.getChildAt(0);
        }
        return otherwise;
    }

    private View browseFilterTarget() {
        return filterBarTarget(false, searchBox);
    }

    /** The chips that show their name only while they have the highlight (iconChip). */
    private final java.util.Set<View> iconChips = Collections.newSetFromMap(new java.util.WeakHashMap<>());

    /** A chip showing only its icon (the label's part before its first space); with the highlight, its whole label. */
    private TextView iconChip(LinearLayout row, String tag, String label, boolean selected, Runnable onClick) {
        TextView b = browseChip(row, tag, iconOf(label), selected, onClick);
        b.setContentDescription(label);
        iconChips.add(b);
        return b;
    }

    private static String iconOf(String label) {
        return label.substring(0, label.indexOf(' '));
    }

    /** Shows a chip's or tab's whole name (its description), or only the icon in front of it. */
    private static void showName(View chip, boolean whole) {
        String name = chip.getContentDescription().toString();
        UiWrites.setIfChanged((TextView) chip, whole ? name : iconOf(name));
    }

    private TextView browseChip(LinearLayout row, String tag, String label, boolean selected, Runnable onClick) {
        TextView b = text(NOTE_SP, TEXT, true);
        b.setText(label);
        b.setTag(tag);
        b.setSingleLine(true);
        b.setEllipsize(TextUtils.TruncateAt.END); // only where it must be cut short: the globe's narrow card
        // In the middle by its equal sides: centred text scrolls itself while its chip is wider or narrower on the way (glide).
        b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        b.setPadding(dp(CHIP_SIDE_DP), 0, dp(CHIP_SIDE_DP), 0);
        b.setFocusable(true);
        b.setClickable(true);
        styleInTray(b, CHIP_RADIUS);
        b.setSelected(selected);
        b.setOnClickListener(v -> onClick.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, dp(CHIP_HIGH_DP));
        lp.setMargins(dp(CHIP_GAP_DP), dp(CHIP_GAP_DP), dp(CHIP_GAP_DP), dp(CHIP_GAP_DP)); // to the tray's edge, and room to lift into
        row.addView(b, lp);
        return b;
    }

    /** Rebuilds a chip row, keeping focus on the chip with the same tag. */
    private void rebuildChips(LinearLayout row, Runnable fill) {
        View f = getCurrentFocus();
        Object focusedTag = f != null && f.getParent() == row ? f.getTag() : null;
        boolean hadFocus = f != null && f.getParent() == row;
        row.setTag(null); // whatever filterChips() knew of the chips goes with them
        row.removeAllViews();
        fill.run();
        if (!hadFocus) {
            // Keep the chosen chip in view (News can sit far to the right).
            row.post(() -> {
                View chosen = selectedChip(row);
                if (chosen == null || !(row.getParent() instanceof HorizontalScrollView)) return;
                HorizontalScrollView hs = (HorizontalScrollView) row.getParent();
                int w = hs.getWidth() - hs.getPaddingLeft() - hs.getPaddingRight();
                if (w <= 0 || chosen.getWidth() == 0) return; // not laid out yet
                if (chosen.getLeft() < hs.getScrollX() || chosen.getRight() > hs.getScrollX() + w) {
                    hs.scrollTo(Math.max(0, chosen.getRight() - w + dp(8)), 0);
                }
            });
            return;
        }
        for (int i = 0; i < row.getChildCount(); i++) {
            if (java.util.Objects.equals(row.getChildAt(i).getTag(), focusedTag)) {
                row.getChildAt(i).requestFocus();
                return;
            }
        }
        for (int i = 0; i < row.getChildCount(); i++) {
            if (row.getChildAt(i).isFocusable()) {
                row.getChildAt(i).requestFocus();
                return;
            }
        }
        (row == splitPickerFilterRow ? pickerPill : row == guideFilters ? guidePill : browsePill).focus();
    }

    /**
     * The filters: one row of drop-downs (country, category, language, quality, recent searches), each
     * opening a list to choose from, and Recently added and Prime time, on or off.
     */
    private void fillBrowseChips(TvRepository.Data d, BrowseResult found, boolean pop) {
        LinearLayout row = filterRow(pop);
        String country = filterCountry(pop), category = filterCategory(pop), lang = filterLang(pop);
        boolean set = country != null || category != null || !lang.equals("any") || toggled(false) || !filterQuery(pop).isEmpty();
        filterChips(row, country != null ? browseCountryLabel(d, country) : null, country != null, chip -> showBrowseCountries(chip, pop),
                category == null ? null : categoryLabel(category, false), chip -> showBrowseCategories(chip, found, pop),
                lang, chip -> showBroadcastLanguages(chip, each -> forEachTvFiltered(d, filterCountry(pop), filterCategory(pop),
                        filterQuery(pop), "any", playingToExclude(pop), each), pop),
                chip -> showQualities(chip, each -> forEachTvFiltered(d, filterCountry(pop), filterCategory(pop),
                        filterQuery(pop), filterLang(pop), null, playingToExclude(pop), each), pop), set ? () -> clearSearch(pop, row) : null, pop,
                pop ? this::playRandomFromPicker : this::playRandomHere);
    }

    private String filterQuery(boolean pop) { return filterBox(pop).getText().toString().trim(); }

    /**
     * Search & browse's filters back to none, as ✕ there and on the globe do: All countries, any category (radio: no
     * genre, worldwide or kept for the country), any language.
     */
    private void clearBrowseFilters(boolean radio) {
        if (radio) {
            radioBrowse.clear();
        } else {
            browseCountry = browseCategory = null;
            saveBrowse();
        }
        PrefWrites.putIfChanged(prefs, "set_broadcastLang", "any");
        clearToggles(radio);
    }

    /**
     * Clear: the search term and every filter, in Search & browse or the pop-up, TV or radio alike. Focus
     * goes back to the first filter of {@code row}.
     */
    private void clearSearch(boolean pop, LinearLayout row) {
        pill(pop).set(""); // without the box's own delayed search
        if (isRadioList(pop)) {
            clearBrowseFilters(true);
            if (pop) pickLang = "any";
            changeRadioFilter(pop);
        } else if (pop) {
            pickCountry = pickCategory = null;
            pickLang = "any";
            clearToggles(false);
            savePickerFilters();
            refreshSplitPickerList();
        } else {
            clearBrowseFilters(false);
            runSearch("");
        }
        if (row.getChildCount() > 0) row.getChildAt(0).requestFocus();
        else pill(pop).focus();
        row.post(() -> ((View) row.getParent()).scrollTo(0, 0));
    }

    private void addRecentSearchesChip(LinearLayout row, boolean pop) {
        if (recentSearches(pop).isEmpty()) return;
        final TextView[] chip = {null};
        chip[0] = iconChip(row, "recent", "🕘  " + I18n.t("Recent searches") + "  ▾", false,
                () -> showRecentSearches(chip[0], pop));
    }

    /** The country drop-down: All countries, then every country with its channel count. */
    private void showBrowseCountries(View chip, boolean pop) {
        TvRepository.Data d = tv.data();
        if (d == null) return;
        String now = filterCountry(pop);
        List<String[]> items = countedCountries(each -> forEachTvFiltered(d, null, filterCategory(pop), filterQuery(pop),
                filterLang(pop), playingToExclude(pop), each), now);
        showCountryPicker(items, now, val -> {
            String code = val.equals("*") ? null : val;
            if (pop) choosePickerCountry(code, false);
            else chooseBrowseCountry(code, false);
        }, chip);
    }

    /** Hands each channel a list's filters let through to {@code each}: Search & browse's, the pop-up's or the Guide's. */
    interface Channels {
        void forEach(java.util.function.Consumer<Channel> each);

        /** Whether a channel just handed over is {@code keep}, or stands for it. */
        default boolean is(Channel given, Channel keep) {
            return given == keep;
        }
    }

    /**
     * The stations {@code shown} lets through, a stream the directory has in several countries as one, with the genres
     * and languages of all its copies.
     */
    static final class EachStreamOnce implements Channels {
        private final java.util.Collection<Channel> stations;
        private final Set<String> copies;
        private final java.util.function.Predicate<Channel> shown;
        private final Channel keep;
        private Channel keptAs;

        /** @param copies the addresses that more than one of the stations have: only those are put together */
        EachStreamOnce(java.util.Collection<Channel> stations, Set<String> copies, java.util.function.Predicate<Channel> shown, Channel keep) {
            this.stations = stations;
            this.copies = copies;
            this.shown = shown;
            this.keep = keptAs = keep;
        }

        @Override public void forEach(java.util.function.Consumer<Channel> each) {
            keptAs = keep;
            Map<String, Channel> once = new java.util.LinkedHashMap<>();
            String kept = null;
            for (Channel c : stations) {
                if (!shown.test(c)) continue;
                String url = c.url();
                if (!copies.contains(url)) {
                    each.accept(c);
                    continue;
                }
                once.merge(url, c, Channel::with);
                if (c == keep) kept = url;
            }
            if (kept != null) keptAs = once.get(kept);
            once.values().forEach(each);
        }

        /** What plays may be one of the copies put together (found by the audit of 2026-12-29: it wasn't known any more, and its languages counted one too few). */
        @Override public boolean is(Channel given, Channel keep) {
            return given == keptAs;
        }
    }

    /** The country choices with how many of {@code channels} each has (Search & browse, the pop-up and the Guide). */
    private List<String[]> countedCountries(Channels channels, String now) {
        Map<String, Integer> counts = new HashMap<>();
        int[] total = {0};
        channels.forEach(c -> {
            counts.merge(c.country, 1, Integer::sum);
            total[0]++;
        });
        return countryItems(tv.data(), counts, total[0], now);
    }

    /**
     * Channels per lowercase language code among {@code channels}; {@code total} gets how many there are. {@code keep},
     * what plays, if among them, is listed whatever language is chosen, so it counts in each (Codex, 2026-12-20).
     */
    static Map<String, Integer> languageCounts(Channels channels, int[] total, Channel keep) {
        Map<String, Integer> counts = new HashMap<>();
        Channel[] kept = {null};
        channels.forEach(c -> {
            total[0]++;
            if (channels.is(c, keep)) kept[0] = c;
            for (String l : c.languages) if (l != null && !l.isEmpty()) counts.merge(l.toLowerCase(Locale.ROOT), 1, Integer::sum);
        });
        if (kept[0] != null) for (Map.Entry<String, Integer> e : counts.entrySet()) if (!kept[0].hasLanguage(e.getKey())) e.setValue(e.getValue() + 1);
        return counts;
    }

    /** The category drop-down, with how many of the current results each category has. */
    private void showBrowseCategories(View chip, BrowseResult found, boolean pop) {
        String now = filterCategory(pop);
        showFilterPicker("🏷  " + I18n.t("Category"), categoryItems(found, now), 1, now == null ? "*" : now, val -> {
            String id = val.equals("*") ? null : val;
            if (pop) choosePickerCategory(id, false);
            else chooseBrowseCategory(id, false);
        }, chip);
    }

    /** {value, label, name}: All categories, then each category with its count. */
    private List<String[]> categoryItems(BrowseResult found, String now) {
        List<String> ids = new ArrayList<>(found.categoryCounts.keySet());
        if (now != null && !ids.contains(now)) ids.add(now);
        Collections.sort(ids, (a, b) -> I18n.compare(categoryLabel(a, false), categoryLabel(b, false))); // "Other" under O
        List<String[]> items = new ArrayList<>();
        items.add(new String[]{"*", "🏷  " + I18n.t("All categories"), "", String.valueOf(found.total)});
        for (String id : ids) {
            Integer n = found.categoryCounts.get(id);
            String label = categoryLabel(id, false);
            items.add(new String[]{id, label, label, String.valueOf(n == null ? 0 : n)});
        }
        return items;
    }

    /** The recent-searches drop-down: OK searches again, Hold OK removes one (after asking). */
    private void showRecentSearches(View chip, boolean pop) {
        List<String[]> items = new ArrayList<>();
        for (String q : recentSearches(pop)) items.add(new String[]{q, "🕘  " + q, q});
        if (items.isEmpty()) return;
        final String clearAll = "\u0000clear";
        items.add(new String[]{clearAll, "🗑  " + I18n.t("Clear all"), ""});
        listPickerLongPick = q -> confirmRemoveRecentSearch(q, chip, pop);
        listPickerNoHold = clearAll; // nothing to remove there: holding OK on it just closed the list
        showListPicker("🕘  " + I18n.t("Recent searches"), items, 0, "", q -> {
            if (q.equals(clearAll)) {
                confirmClearRecentSearches(chip, pop);
                return;
            }
            rememberSearch(q, pop);
            if (pop) {
                pickerPill.set(q);
                refreshSplitPickerList();
                if (splitPickerAdapter.getCount() > 0) splitPickerList.requestFocus();
                return;
            }
            browsePill.set(q);
            runSearch(q);
            if (channelAdapter.getCount() > 0) channelList.requestFocus();
        }, chip);
    }

    /** Keeps the category when the country changes (Sports, then Japan), unless that country has nothing in it. */
    private String categoryFor(String country, String category) {
        TvRepository.Data d = tv.data();
        if (category == null || d == null) return category;
        for (Channel c : d.pickerSource(country, null)) if (inCategory(c, category)) return category;
        return null;
    }

    /** @param fromList chosen from the results (or the globe): the query is cleared and focus goes to the channels */
    private void chooseBrowseCountry(String code, boolean fromList) {
        setBrowseCountry(code);
        openBrowse(fromList);
    }

    /** Search & browse's country, keeping its category if the country has any of it. */
    private void setBrowseCountry(String code) {
        browseCountry = code;
        browseCategory = categoryFor(code, browseCategory);
        saveBrowse();
    }

    private void chooseBrowseCategory(String id, boolean fromList) {
        browseCategory = id;
        saveBrowse();
        openBrowse(fromList);
    }

    private void openBrowse(boolean focusResults) {
        if (focusResults) browsePill.set("");
        if (currentGroup == null || currentGroup.type != Group.SEARCH) {
            for (int i = 0; i < groups.size(); i++) {
                if (groups.get(i).type != Group.SEARCH) continue;
                leftList.setSelection(i);
                openGroup(groups.get(i));
            }
        } else {
            runSearch(searchBox.getText().toString());
        }
        if (focusResults) {
            hideKeyboard();
            if (channelAdapter.getCount() > 0) {
                channelList.requestFocus();
                selectInPlace(channelList, Math.max(0, playingIndex(shown) + shownCountries.size()));
            } else {
                browseFilterTarget().requestFocus();
            }
        }
    }

    private boolean pickerFiltersChanged;

    private void savePickerFilters() {
        if (!splitPickerRadio) {
            browseCountry = pickCountry;
            browseCategory = pickCategory;
            saveBrowse();
        }
        PrefWrites.putIfChanged(prefs, "set_broadcastLang", pickLang);
        pickerFiltersChanged = true;
    }

    private void saveBrowse() {
        PrefWrites.putIfChanged(statePrefs, "browseCountry", browseCountry == null ? "" : browseCountry);
        PrefWrites.putIfChanged(statePrefs, "browseCategory", browseCategory == null ? "-" : browseCategory);
    }

    private void loadBrowse() {
        String country = statePrefs.getString("browseCountry", null);
        browseCountry = country == null || country.isEmpty() ? null : country;
        String category = statePrefs.getString("browseCategory", "-");
        browseCategory = "-".equals(category) ? null : category;
    }

    private static List<String> stringList(String json) {
        List<String> out = new ArrayList<>();
        if (json == null) return out;
        try {
            JSONArray a = new JSONArray(json);
            for (int i = 0; i < a.length(); i++) if (!a.optString(i).isEmpty()) out.add(a.optString(i));
        } catch (JSONException ignored) {
        }
        return out;
    }

    /** Recent searches kept for TV and radio together. */
    private int recentSearchCount() {
        return stringList(statePrefs.getString("recentSearchesTv", null)).size()
                + stringList(statePrefs.getString("recentSearchesRadio", null)).size();
    }

    private String recentSearchKey(boolean pop) {
        return isRadioList(pop) ? "recentSearchesRadio" : "recentSearchesTv";
    }

    private List<String> recentSearches(boolean pop) {
        return stringList(statePrefs.getString(recentSearchKey(pop), null));
    }

    /** Recent searches, newest first, so a search can be repeated with OK instead of typing it again. */
    static List<String> addRecentSearch(List<String> list, String query, int max) {
        String q = query == null ? "" : query.trim();
        if (q.isEmpty() || (!list.isEmpty() && list.get(0).equals(q))) return list; // nothing to add: the same list
        List<String> out = new ArrayList<>();
        out.add(q);
        for (String s : list) if (!s.equalsIgnoreCase(q) && out.size() < max) out.add(s);
        return out;
    }

    /** Leaving a search box remembers what is in it, but not what was just taken off the recent searches: it is still in the box then. */
    private void rememberTyped(String typed, boolean pop) {
        String q = typed.trim();
        if (!q.isEmpty() && !q.equals(pill(pop).forgotten)) rememberSearch(q, pop);
    }

    private void rememberSearch(String query, boolean pop) {
        if (query == null || query.trim().isEmpty()) return; // every OK on a channel comes by here
        List<String> before = recentSearches(pop), list = addRecentSearch(before, query, MAX_RECENT_SEARCHES);
        if (list == before) return;
        statePrefs.edit().putString(recentSearchKey(pop), new JSONArray(list).toString()).apply();
    }

    private void fillRecentSearches(String q) {
        // TV keeps its recent searches in the filter row (a drop-down there); radio has a row of its own.
        boolean show = radioMode;
        if (!show && recentSearchRow.findFocus() != null) browsePill.focus();
        setChipRowVisible(recentSearchRow, show);
        if (!show) return;
        radioFilterChips(recentSearchRow, false);
    }

    /** Prime time or Recently added leaves nothing of a radio country with this search; TV's are left out by their count. */
    private boolean radioLeavesOut(Group g, String query) {
        return radioLeavesOut(g, newCounts(query));
    }

    /** The same, with the new stations' counts got once for a whole list of countries ({@link #newCounts}). */
    private boolean radioLeavesOut(Group g, Map<String, Integer> added) {
        return primeOnly() && !PrimeTime.now(g.id) || added != null && !added.containsKey(g.id);
    }

    /**
     * With Recently added on, how many new stations each radio country shows (null while they aren't there yet); null
     * with it off. Got once for a whole list of countries, not once for each.
     */
    private Map<String, Integer> newCounts(String query) {
        return addedOnly(true) ? addedCounts(query) : null;
    }

    /** All countries, among the counts of each. */
    private static final String ALL = "*";
    /** New stations in each country, and in all; what they were counted for, to count again only when that changes. */
    private Map<String, Integer> addedCounts;
    private List<Object> addedCountedFor;
    /** The list they were counted from, not kept alive by them. */
    private java.lang.ref.WeakReference<List<Channel>> addedCountedList = new java.lang.ref.WeakReference<>(null);
    private boolean addedLoading;
    private boolean addedToldFailing;

    /**
     * How many new stations each country shows when chosen, and All countries does. Null while they aren't there
     * yet: they are loaded, and the globe, which needs them, is lit again then.
     */
    private Map<String, Integer> addedCounts(String query) {
        List<Channel> stations = radio.addedNow();
        if (stations == null || radio.addedDue()) loadAdded(); // those kept meanwhile, if any
        if (stations == null) {
            return null;
        }
        List<Object> countedFor = Arrays.asList(query, broadcastLang(), on("hideFailed", false),
                stats.hiddenChanges(), String.valueOf(radioBrowse.genre()), primeOnly() ? primeShown : null, current());
        if (addedCountedList.get() == stations && countedFor.equals(addedCountedFor)) return addedCounts; // the same list, not alike
        Channels each = radioStations(null, radioBrowse.genre(), query, broadcastLang(), null);
        if (each == null) return null; // let go of just now (a refresh, or the interval is over): loaded again when asked again
        Map<String, Integer> counts = new HashMap<>();
        each.forEach(c -> {
            counts.merge(ALL, 1, Integer::sum);
            counts.merge(c.country, 1, Integer::sum);
        });
        addedCounts = counts;
        addedCountedList = new java.lang.ref.WeakReference<>(stations);
        addedCountedFor = countedFor;
        return counts;
    }

    /**
     * The stations a radio list would show with these filters and Prime time and Recently added as they are, to count
     * what the other filters have to offer; null when not all of them are known: the directory can't count by filters,
     * so only what was added last, or the list that {@code base} has loaded, can be gone through.
     *
     * @param base the stations of the list in use, or null
     */
    private Channels radioStations(String country, String genre, String query, String lang, RadioBase base) {
        boolean added = addedOnly(true), prime = primeOnly();
        RadioBrowse.Query q = new RadioBrowse.Query(country, genre, query, lang, prime, added);
        java.util.Collection<Channel> stations = added ? radio.addedNow()
                : base != null && base.complete && q.source().equals(base.source) ? base.stations.values() : null;
        if (stations == null) return null;
        boolean hideFailed = on("hideFailed", false), language = !"any".equals(lang);
        Channel keep = current();
        // Not asked whether it is new: they all are then. A stream is listed once, so counted once.
        return new EachStreamOnce(stations, added ? Collections.emptySet() : base.copies(),
                c -> q.matches(c) && passesFilters(c, false, hideFailed, language, lang, prime, null, keep), keep);
    }

    /** The same in every language, to count those; null when the list in use was asked for in one language. */
    private Channels radioLanguages(String country, String genre, String query, RadioBase base) {
        boolean one = new RadioBrowse.Query(country, genre, query, broadcastLang(), primeOnly(), addedOnly(true)).inOneLanguage();
        return one ? null : radioStations(country, genre, query, "any", base);
    }

    private void loadAdded() {
        if (addedLoading || radio.addedHeldBack()) return; // couldn't be had: not asked again at every hop on the globe
        addedLoading = true;
        runBg(() -> {
            boolean loaded = false;
            // What is listed new before (by the clock too, told by markAgain), and the stations kept: other stations
            // kept, other listed, and only then, are the lists made again here.
            List<Channel> before = radio.addedNow(), kept = radio.keptNow();
            try {
                radio.added();
                loaded = radio.addedNow() != null; // those kept also when the log couldn't be had
            } catch (IOException e) {
                Diagnostics.log("The new stations couldn't be loaded: " + e);
            }
            boolean there = loaded, other = loaded && before != null && radio.keptNow() != kept && radio.addedNow() != before;
            postUi(() -> {
                addedLoading = false;
                boolean tell = !there && !addedToldFailing; // once, not at every try
                addedToldFailing = !there;
                if (there && !other && rowsTell(true, Channel.Row.ADDED)) refreshRowBadges();
                if (other) newMarksMoved(false, true); // the lists with them, the pop-up's and the globe's counts
                if (!radioMode || !addedOnly(true)) return;
                if (there && !other) refreshGlobe();
                else if (tell) toast(I18n.t("Couldn't update the stations")); // every country stays lit
            });
        });
    }

    private Group radioCountry() {
        for (Group g : radioCountries) if (g.id.equals(radioBrowse.country())) return g;
        return null;
    }

    private void changeRadioFilter(boolean pop) {
        if (pop) {
            pickerFiltersChanged = true;
            refreshSplitPickerList();
        } else runSearch(searchBox.getText().toString());
    }

    private void radioFilterChips(LinearLayout row, boolean pop) {
        String lang = filterLang(pop), genre = radioBrowse.genre();
        Group country = radioCountry();
        boolean set = country != null || genre != null || !lang.equals("any") || toggled(true) || !filterQuery(pop).isEmpty();
        filterChips(row, country == null ? null : country.label, country != null, chip -> showRadioCountries(chip, pop),
                genre == null ? null : categoryLabel(genre, true), chip -> showRadioGenres(chip, pop),
                lang, chip -> showBroadcastLanguages(chip, radioLanguages(radioBrowse.country(), radioBrowse.genre(), filterQuery(pop),
                        radioBase(pop)), pop), null, set ? () -> clearSearch(pop, row) : null, pop,
                pop ? this::playRandomFromPicker : this::playRandomHere);
    }

    private void showRadioCountries(View chip, boolean pop) {
        askForRadioCountriesIfNone(); // there the next time it opens
        List<String[]> items = new ArrayList<>();
        String query = filterQuery(pop);
        Map<String, Integer> added = newCounts(query);
        items.add(new String[]{"*", allCountries(), "", totalKnown(radioTotal(query, added))});
        String now = radioBrowse.country();
        for (Group g : radioCountries) {
            if (radioLeavesOut(g, added) && !g.id.equals(now)) continue;
            items.add(new String[]{g.id, g.label, g.name(), radioCount(g, query, added)});
        }
        showCountryPicker(items, now, value -> {
            radioBrowse.country(value.equals("*") ? null : value);
            changeRadioFilter(pop);
        }, chip);
    }

    private void showRadioGenres(View chip, boolean pop) {
        String now = radioBrowse.genre();
        List<String[]> items = radioGenreItems(now, radioStations(radioBrowse.country(), null, filterQuery(pop), broadcastLang(), radioBase(pop)));
        showFilterPicker("🏷  " + I18n.t("Category"), items, 1, now == null ? "*" : now, value -> {
            radioBrowse.genre(value.equals("*") ? null : value);
            changeRadioFilter(pop);
        }, chip);
    }

    /**
     * The stations a radio list has loaded before its genre and name search are applied, so the genre
     * picker can count what each genre would show. One for Search & browse and one for the pop-up.
     */
    static final class RadioBase {
        String source = "";
        boolean complete;
        private boolean due;
        final Map<String, Channel> stations = new java.util.LinkedHashMap<>();

        void start(String from) {
            if (from.equals(source) && !due) return; // a reload of the same stations keeps what is known
            due = false;
            source = from;
            stations.clear();
            copies = null;
            complete = false;
        }

        /** The stations are to be downloaded again: the next load starts over, as some may be gone. */
        void makeDue() {
            due = true;
        }

        void add(String from, List<Channel> page) {
            if (!from.equals(source)) return;
            for (Channel c : page) if (stations.putIfAbsent(c.key(), c) == null) copies = null;
        }

        private Set<String> copies;

        /** The streams more than one of the stations have: gone through once for all the times a list of choices opens. */
        Set<String> copies() {
            if (copies != null) return copies;
            Set<String> once = new HashSet<>(), again = new HashSet<>();
            for (Channel c : stations.values()) {
                String url = c.url();
                if (!once.add(url)) again.add(url);
            }
            return copies = again;
        }

        void done(String from) {
            if (from.equals(source)) complete = true;
        }

        /** No list shows them any more: they are let go of, every page that was loaded. */
        void clear() {
            source = "";
            stations.clear();
            copies = null;
            complete = due = false;
        }
    }

    private final RadioBase browseRadioBase = new RadioBase(), pickerRadioBase = new RadioBase();

    private RadioBase radioBase(boolean pop) {
        return pop ? pickerRadioBase : browseRadioBase;
    }

    private java.util.function.Consumer<List<Channel>> feed(RadioBase base, String from) {
        return added -> {
            List<Channel> copy = new ArrayList<>(added);
            postUi(() -> base.add(from, copy));
        };
    }

    /**
     * {value, label, name}: All categories, then the genres A to Z. With the stations known, each genre shows how many
     * it would list, and genres with none are left out.
     *
     * @param now      the genre chosen, or null
     * @param stations what the other filters let through, or null when that isn't known
     */
    private List<String[]> radioGenreItems(String now, Channels stations) {
        boolean counted = stations != null;
        int[] counts = new int[RADIO_GENRES.length], total = {0};
        if (counted) stations.forEach(c -> {
            RadioGenres.countInto(counts, c);
            total[0]++;
        });
        List<String[]> items = new ArrayList<>();
        for (int i = 0; i < RADIO_GENRES.length; i++) {
            String[] genre = RADIO_GENRES[i];
            String label = I18n.t(genre[1]);
            if (!counted) {
                items.add(new String[]{genre[0], label, label});
                continue;
            }
            int n = counts[i];
            if (n == 0 && !genre[0].equals(now)) continue;
            items.add(new String[]{genre[0], label, label, String.valueOf(n)});
        }
        items.sort((a, b) -> I18n.compare(a[2], b[2]));
        items.add(0, new String[]{"*", "🏷  " + I18n.t("All categories"), "", counted ? String.valueOf(total[0]) : ""});
        return items;
    }

    /** Shows the recent searches again after one was added or removed. */
    private void refreshRecentSearches(boolean pop) {
        if (pop) {
            refreshSplitPickerList();
            return;
        }
        String q = searchBox.getText().toString().trim();
        TvRepository.Data d = tv.data();
        if (radioMode) fillRecentSearches(q);
        else if (onSearchPage() && d != null) fillBrowseChips(d, browseResult(d, q, false), false); // the list has none of them: it stays where it is
    }

    /** The Cancel row at the bottom of a pop-up list. */
    private static String[] cancelItem() {
        return new String[]{"cancel", "✕  " + I18n.t("Cancel"), ""};
    }

    /** Asks before something that can't be undone: the action, or Cancel. */
    private void confirm(String question, String action, View from, Runnable then) {
        List<String[]> items = new ArrayList<>();
        items.add(new String[]{"yes", "🗑  " + action, ""});
        items.add(cancelItem());
        showListPicker(question, items, 0, "", val -> {
            if (val.equals("yes")) then.run();
        }, from);
    }

    /** Clear all, at the bottom of the recent searches: asks first. */
    private void confirmClearRecentSearches(View chip, boolean pop) {
        confirm(I18n.t("Clear all recent searches?"), I18n.t("Clear all"), chip, () -> {
            statePrefs.edit().remove(recentSearchKey(pop)).apply();
            pill(pop).forgotten = pill(pop).text();
            refreshRecentSearches(pop);
            if (chip.getParent() == null) filterBox(pop).requestFocus();
        });
    }

    /** Hold OK on a recent search: asks first, then removes it. */
    private void confirmRemoveRecentSearch(String s, View chip, boolean pop) {
        confirm(I18n.f("Remove “%s” from recent searches?", s), I18n.t("Remove"), chip, () -> {
            List<String> left = recentSearches(pop);
            left.remove(s);
            if (s.equals(pill(pop).text())) pill(pop).forgotten = s;
            statePrefs.edit().putString(recentSearchKey(pop), new JSONArray(left).toString()).apply();
            refreshRecentSearches(pop);
        });
    }

    /** Countries in the current menu whose name contains the query, or whose code equals it (e.g. "uk"). */
    private List<Group> matchCountries(String q) {
        String nq = norm(q);
        List<Group> out = new ArrayList<>();
        if (nq.isEmpty() || radioBrowse.country() != null) return out; // a search keeps to the country chosen
        if (addedOnly(true) && radio.addedNow() == null) return out; // they come with the new stations
        Map<String, Integer> added = newCounts("");
        for (Group g : radioCountries) {
            // The shown (possibly translated) name, the English name, or the code all match.
            if (!radioLeavesOut(g, added) && I18n.countryMatches(g.id, g.name(), nq)) {
                out.add(g);
            }
        }
        return out;
    }

    private void setChannels(List<Channel> list, String emptyMessage) {
        setResults(null, list, emptyMessage);
    }

    /** Groups, Recent and your own channels: they always show everything. */
    private boolean userList() {
        return onGroupPage() || recentList() || currentGroup != null && currentGroup.type == Group.CUSTOM;
    }

    private List<Channel> filterDisplayChannels(List<Channel> list) {
        if (list == null) return null;
        if (userList()) return list;
        boolean all = popularList(); // worldwide: no filters
        return filterChannels(list, radioMode, all ? "any" : broadcastLang(), !all && primeOnly(), !all && addedOnly(radioMode), current());
    }

    /** A part of a radio list without the streams listed already ({@link RadioBrowse.Query.Once}). */
    private List<Channel> eachOnce(boolean pop, List<Channel> part) {
        RadioBrowse.Query.Once once = allLists[pop ? 1 : 0].once;
        return once == null || part == null ? part : once.of(part, current());
    }

    /** Single predicate for visibility filters, shared by list filtering and zero-allocation counting. */
    private boolean passesFilters(Channel c, boolean hideGeo, boolean hideFailed, boolean language, String bLang, boolean prime,
                                  java.util.function.Predicate<Channel> also, Channel keep) {
        if (also != null && !also.test(c)) return false; // new, and in the quality chosen: keep too, as with prime time; by its stream as its 🆕 goes (the Guide's rows)
        if (hideGeo && c.allGeoBlocked()) return false;
        if (prime && !PrimeTime.now(c.country)) return false; // keep too, as with a country chosen: it is about countries
        return c == keep || (!language || c.hasLanguage(bLang)) && (!hideFailed || !stats.recentlyFailed(c));
    }

    /** How many lists were gone through for the filters: the tests see by it that none is gone through twice. */
    static int listsFiltered;

    /** Leaves out what Settings hides, other languages, for {@code prime} countries not in prime time, for {@code added} what isn't new, and TV's not in the quality chosen; keep is shown whatever the settings and the language say. */
    private List<Channel> filterChannels(List<Channel> list, boolean radioList, String bLang, boolean prime, boolean added, Channel keep) {
        boolean hideGeo = !radioList && on("hideGeo", false);
        boolean hideFailed = on("hideFailed", false);
        boolean language = !"any".equals(bLang);
        java.util.function.Predicate<Channel> also = tvTest(tv.data(), added, radioList ? null : quality()); // one look at what is new for the whole list
        if (!hideGeo && !hideFailed && !language && !prime && also == null) return list;
        listsFiltered++;
        List<Channel> matching = new ArrayList<>();
        for (Channel c : list) {
            if (passesFilters(c, hideGeo, hideFailed, language, bLang, prime, also, keep)) matching.add(c);
        }
        return matching;
    }

    private void setResults(List<Group> countries, List<Channel> list, String emptyMessage) {
        setResults(countries, list, emptyMessage, false);
    }

    /** @param filtered the list has been through the filters in use already */
    private void setResults(List<Group> countries, List<Channel> list, String emptyMessage, boolean filtered) {
        if (movingRow >= 0) { // the list is filled again under a row being moved: it goes back first, as with BACK
            shown = orderBeforeMove; // what plays from it follows from there
            movingRow = -1;
            orderBeforeMove = null;
        }
        if (!filtered) list = filterDisplayChannels(list);
        addedIn[0] = null;
        if (list != null && sortableGroup()) {
            list = new ArrayList<>(list); // never reorder the repository's own list
            keepAdded(false, sortListed(list, newestFirst(false)));
        }
        shownCountries = countries != null ? countries : new ArrayList<>();
        // Search & browse again (another search or filter): what plays from it changes channel through the new
        // results, once there are some; a list still loading, or another list, leaves it where it was.
        List<Channel> next = list != null ? list : new ArrayList<>();
        boolean again = currentGroup != null && currentGroup == shownGroup && currentGroup.type == Group.SEARCH;
        boolean left = !again && shownGroup != null && shownGroup.type == Group.SEARCH && playingFrom(shown);
        shownGroup = currentGroup;
        if (!again) {
            followFrom = null;
            if (left) notePrimeList(shown, true);
            if (everyStation) keepNear(shown); // also when only the channel before played from it
            show(next);
        } else if (next.isEmpty()) {
            boolean plays = playingFrom(shown);
            if (everyStation) keepNear(shown);
            // Kept only while something plays from it; of every station those near it (only a station plays from those,
            // so one pane): else all of them were kept, and what plays never went on to the new list.
            if (followFrom == null && plays) followFrom = everyStation ? active().playlist : shown;
            show(next);
        } else {
            replaceShown(next);
        }
        leavePrimeLists();
        everyStation = allLists[0].from != null;
        loadingMore = false;
        int nc = shownCountries.size();
        updateCount();
        UiWrites.setIfChanged(emptyText, emptyMessage);
        boolean emptyHadFocus = emptyText.hasFocus(); // read first: the list hides it as soon as it hears of the rows
        channelAdapter.notifyDataSetChanged();
        applySearchRowVisibility(false);
        // Another search or filter starts at the top; the row that plays, however far down, is for a list that opens (found
        // 2026-12-30: ✕ went to where the names in other letters are, as the channel playing was one of them).
        int idx = checkPlayingRow();
        channelList.setSelection(idx >= 0 && !(again && isInside(getCurrentFocus(), browseBar)) ? idx + nc : 0);
        updateHints(getCurrentFocus());
        focusLoaded(emptyHadFocus);
    }

    /** The highlight goes to the list once it has rows, if it was waiting for them. */
    private void focusLoaded(boolean emptyHadFocus) {
        if ((focusChannelsWhenLoaded || emptyHadFocus) && channelAdapter.getCount() > 0 && !fullscreen && !anyOverlayShowing()) {
            focusChannelsWhenLoaded = false;
            channelList.requestFocus();
        }
    }

    /**
     * How many a list holds, a badge at the right of its page or pop-up title;
     * with the highlight in the list, which of them has it too: "3 of 877 channels" (owner, 2026-12-29), as its rows have no numbers.
     */
    private TextView countText() {
        TextView t = text(HINT_SP, MUTED, false);
        t.setSingleLine(true);
        t.setPadding(dp(7), dp(1), dp(7), dp(1));
        t.setBackground(round(Color.TRANSPARENT, MENU_EDGE, dp(1), BADGE_RADIUS));
        t.setVisibility(View.GONE); // until there is something to count
        return t;
    }

    /** A badge's count, or another text that has no place while it is empty. */
    private static void showCount(TextView badge, String count) {
        UiWrites.setIfChanged(badge, count);
        int now = count.isEmpty() ? View.GONE : View.VISIBLE;
        if (badge.getVisibility() != now) badge.setVisibility(now);
    }

    /**
     * A {@link #countText} badge's number, as wide as it is written: from row to row it mostly stays as wide ("3 of 877 channels",
     * "4 of 877 channels"), and then nothing is laid out again.
     */
    private static void showNumber(TextView badge, String number) {
        ViewGroup.LayoutParams lp = badge.getLayoutParams();
        int wide = (int) Math.ceil(badge.getPaint().measureText(number)) + badge.getPaddingLeft() + badge.getPaddingRight();
        if (!number.isEmpty() && lp.width != wide) {
            lp.width = wide;
            badge.setLayoutParams(lp);
        }
        showCount(badge, number);
    }

    private LinearLayout.LayoutParams countPlace() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        lp.leftMargin = dp(10);
        return lp;
    }

    /** A title and its count, together or at opposite ends; a long title leaves room for the count. */
    private final class TitleRow extends LinearLayout {
        private final View title, count;
        private final boolean countAtEnd;

        TitleRow(View title, View count) {
            this(title, count, false);
        }

        TitleRow(View title, View count, boolean countAtEnd) {
            super(MainActivity.this);
            this.title = title;
            this.count = count;
            this.countAtEnd = countAtEnd;
            // Words stand on the title's line: centred, their smaller letters looked higher (owner, 2026-12-30). A row lines them up only from the top.
            setGravity(count instanceof TextView ? Gravity.TOP : Gravity.CENTER_VERTICAL);
            addView(title, countAtEnd ? new LayoutParams(0, WRAP, 1) : new LayoutParams(WRAP, WRAP));
            addView(count, countPlace());
        }

        @Override
        protected void measureChildWithMargins(View child, int widthSpec, int used, int heightSpec, int usedHeight) {
            if (!countAtEnd && child == title && count.getVisibility() != GONE) {
                super.measureChildWithMargins(count, widthSpec, used, heightSpec, usedHeight);
                used += count.getMeasuredWidth() + ((LayoutParams) count.getLayoutParams()).leftMargin;
            }
            super.measureChildWithMargins(child, widthSpec, used, heightSpec, usedHeight);
        }
    }

    /**
     * Kept short so a long count never squeezes the title down to "…".
     *
     * @param total how many the list has, those not loaded yet too; 0 when that isn't known
     */
    private static String listCount(List<Group> rows, List<Channel> channels, int total, boolean radio) {
        int countries = 0;
        for (Group g : rows) if (g.type == Group.COUNTRY) countries++;
        String count = countries == 0 ? "" : countries == 1 ? I18n.t("1 country") : I18n.f("%d countries", countries);
        if (channels.isEmpty()) return count;
        if (total > 0) count += (count.isEmpty() ? "" : Channel.KINDS_TIGHT) + I18n.count(total, radio);
        return count;
    }

    /**
     * @param base  how many come before the first row loaded (a list of every station)
     * @param total see listCount
     * @return "3 of 877 channels" (owner, 2026-12-31: "so it's clear what the count is of") while a channel or country of the
     *         list has the highlight, countries and channels each by themselves, else how many it holds
     */
    private static String placeAndCount(ListView list, List<Group> rows, List<Channel> channels, int base, int total, boolean radio) {
        String count = listCount(rows, channels, total, radio);
        if (!list.hasFocus() || total == 0 && !channels.isEmpty()) return count;
        int at = list.getSelectedItemPosition(), countries = 0, over = 0; // of the rows over the channels only countries count, not Add a channel or a category
        if (at < 0 || at < rows.size() && rows.get(at).type != Group.COUNTRY) return count;
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).type != Group.COUNTRY) continue;
            countries++;
            if (i <= at) over++;
        }
        boolean country = at < rows.size();
        int place = country ? over : base + at + 1 - rows.size(), of = country ? countries : total;
        if (place > of || of == 1) return count; // "1 channel", never "1 of 1 channels"
        return I18n.f(country ? "%1$d of %2$d countries" : radio ? "%1$d of %2$d stations" : "%1$d of %2$d channels", place, of);
    }

    /**
     * A list's count beside its title. That more of it is on its way is said only where it leaves the title its room, which it
     * doesn't in every language since the count says of what it is (found 2026-12-31).
     */
    private void showCountBeside(TextView title, TextView badge, String count, boolean loading) {
        if (loading) {
            String more = count + (count.isEmpty() ? "" : Channel.KINDS) + I18n.t("loading more…");
            View row = (View) title.getParent();
            float room = row.getWidth() - row.getPaddingLeft() - row.getPaddingRight() - countPlace().leftMargin
                    - badge.getPaddingLeft() - badge.getPaddingRight() - title.getPaddingLeft() - title.getPaddingRight();
            if (count.isEmpty() || android.text.Layout.getDesiredWidth(title.getText(), title.getPaint()) + badge.getPaint().measureText(more) <= room) count = more;
        }
        showNumber(badge, count);
    }

    private void updateCount() {
        showCountBeside(middleTitle, middleCount, placeAndCount(channelList, shownCountries, shown, allLists[0].base, listTotal(false), radioMode),
                loadingMore && !shown.isEmpty());
    }

    private void updatePickerCount() {
        showCountBeside(splitPickerTitle, splitPickerCount, placeAndCount(splitPickerList, splitPickerCountries, splitPickerChannels, allLists[1].base,
                listTotal(true), splitPickerRadio), pickerLoading && !splitPickerChannels.isEmpty());
    }

    private void updateGuideCount() {
        showNumber(guideCount, placeAndCount(guideList, Collections.emptyList(), guideChannels, 0, guideChannels.size(), false));
    }

    /** The count of the list v is, if it is one, as the highlight comes to it or leaves it. */
    private void updateCountOf(View v) {
        if (v == null) return;
        if (v == channelList) updateCount();
        else if (v == guideList) updateGuideCount();
        else if (v == splitPickerList) updatePickerCount();
    }

    /** How far a list has come in all the stations there are ({@link RadioRepository.AllStations}). */
    private static final class AllList {
        /** Null for any other list. */
        RadioRepository.AllStations from;
        int told;
        boolean loading;
        long failedAt;
        /** The letter a held key has come to beyond what is loaded ({@link #stepInAll}), or {@link LetterJump#NONE}. */
        char pending;
        /** Goes up with each letter a held key comes to: only the last one's stations are put in the list. */
        volatile int jump;
        /** What {@link #loading} is about: a letter's stations, and not the next part of the list. */
        boolean jumping;
        /**
         * A part on its way was left for a jump: the directory's stations have it, the list wasn't told. Should the jump come to
         * nothing, they come with the next part, and {@link #base} has to be looked up then (review of 2026-12-30).
         */
        boolean missed;
        /**
         * How many stations come before the first one loaded, after a jump to a letter: the rows are numbered from
         * there, so a station keeps its number when the part before it comes (and it is its place among them all,
         * give or take the few the directory sorts differently).
         */
        int base;

        /** For Prime time's list, of several countries: each stream once. Null for any other. */
        RadioBrowse.Query.Once once;

        void start(RadioRepository.AllStations from) {
            start(from, null);
        }

        void start(RadioRepository.AllStations from, RadioBrowse.Query.Once once) {
            this.once = once;
            this.from = from;
            told = 0;
            loading = from != null;
            jumping = missed = false;
            failedAt = 0;
            pending = LetterJump.NONE;
            base = from == null ? 0 : from.low();
        }


        boolean more() {
            return from != null && from.more(told);
        }

        /** Stations come before the ones loaded: after a jump to a letter. */
        boolean before() {
            return from != null && from.before();
        }
    }

    /** Search & browse's and the pop-up's. */
    private final AllList[] allLists = {new AllList(), new AllList()};
    /** {@link #shown} is of all the stations. */
    private boolean everyStation;
    /** So many rows before the end of what is loaded, the next part is asked for: a held key goes through them meanwhile. */
    static final int NEAR_END = 100;
    /**
     * And so many rows after the start of what is loaded, the part before: fewer, as a jump to a letter lands about a
     * hundred rows below it, and most go on down from there.
     */
    static final int NEAR_START = 40;
    private static final long FURTHER_RETRY_MS = 10_000;

    /** Another list is loaded, whatever was on its way for the one before. @return its number */
    private int newLoad() {
        allLists[0].start(null);
        return ++loadToken;
    }

    /** The rows of Search & browse, or of the Change channel pop-up. */
    private ChannelAdapter rowsOf(boolean pop) {
        return pop ? splitPickerAdapter : channelAdapter;
    }

    /** How many a list has in all: the directory's number (as Refresh tells it) while only parts of it are loaded; 0 if not known. */
    private int listTotal(boolean pop) {
        int loaded = rowsOf(pop).channels().size();
        if (!allLists[pop ? 1 : 0].more() && !allLists[pop ? 1 : 0].before()) return loaded;
        int all = stationsIn(radioCountries);
        return all == 0 ? 0 : Math.max(all, loaded);
    }

    /** Whether what was started for a list (Search & browse's, or the pop-up's) is still what that list waits for. */
    private java.util.function.BooleanSupplier stillWanted(boolean pop, int token) {
        return () -> token == (pop ? splitPickerLoad : loadToken);
    }

    /**
     * With every station listed and the highlight near the end of those loaded, the next part comes; near their start,
     * after a jump to a letter, the part before.
     */
    private void loadFurther(boolean pop, int row) {
        AllList list = allLists[pop ? 1 : 0];
        if (list.loading || list.failedAt != 0 && SystemClock.elapsedRealtime() - list.failedAt < FURTHER_RETRY_MS) return;
        boolean before = (list.before() || list.missed) && row < NEAR_START; // what was missed may have been the first of them all
        if (!before && (!list.more() || row < rowsOf(pop).getCount() - NEAR_END)) return;
        RadioRepository.AllStations from = list.from;
        int token = pop ? splitPickerLoad : loadToken, told = list.told;
        java.util.function.BooleanSupplier wanted = stillWanted(pop, token);
        list.loading = true;
        showLoadingFurther(pop, true);
        runBg(() -> {
            boolean loaded = false;
            try {
                RadioRepository.PageListener pages = RadioRepository.whileWanted(wanted, page -> {
                    int low = from.low();
                    postUi(() -> {
                        if (!wanted.getAsBoolean()) return;
                        list.told += page.size();
                        int had = rowsOf(pop).channels().size();
                        boolean anew = list.missed;
                        list.missed = false;
                        if (anew) list.base = low;
                        else if (before) list.base = Math.max(0, list.base - page.size()); // before its rows are numbered anew
                        if (pop) addPickerPage(page, "");
                        else addPage(page);
                        int left = page.size() - (rowsOf(pop).channels().size() - had);
                        if (before && !anew && left != 0) { // those the filters left out don't count
                            list.base += left;
                            rowsOf(pop).notifyDataSetChanged();
                        }
                    });
                    return true;
                });
                if (before) from.loadBefore(told, pages);
                else from.load(told, told + 1, pages);
                loaded = true;
            } catch (IOException e) {
                if (wanted.getAsBoolean()) Diagnostics.log("More stations couldn't be loaded: " + e);
            }
            boolean ok = loaded;
            postUi(() -> {
                if (!wanted.getAsBoolean()) return;
                list.loading = false;
                if (ok) list.missed = false; // nothing was, after all
                if (before && ok && !list.before() && list.base != 0) { // the start: numbered from 1 again
                    list.base = 0;
                    rowsOf(pop).notifyDataSetChanged();
                }
                if (!ok && list.failedAt == 0) toast(I18n.t("Couldn't load the rest of this list")); // once, not at every try
                list.failedAt = ok ? 0 : SystemClock.elapsedRealtime();
                showLoadingFurther(pop, false);
                loadFurther(pop); // a letter jump may have reached the end again
            });
        });
    }

    private void loadFurther(boolean pop) {
        loadFurther(pop, (pop ? splitPickerList : channelList).getSelectedItemPosition());
    }

    /**
     * Where each letter starts among all the stations, asked for while their list is open so a jump to a letter needn't
     * wait for it (a dozen seconds, once per refresh interval). A job of its own: nothing waits for it.
     */
    private void marksAhead() {
        try {
            radio.marksAhead();
        } catch (IOException e) {
            Diagnostics.log("Where the letters start among all the stations couldn't be asked: " + e);
        }
    }

    private void showLoadingFurther(boolean pop, boolean loading) {
        if (pop) {
            pickerLoading = loading;
            updatePickerCount();
        } else {
            loadingMore = loading;
            updateCount();
        }
    }

    /** What plays from all the stations goes on with those near it once their list closes: they aren't all kept for it. */
    private void keepNear(List<Channel> all) {
        for (Pane p : panes) {
            if (p.playlist == all) {
                int from = nearFrom(p.playIndex);
                p.playlist = near(all, from);
                if (p.playIndex >= 0) p.playIndex -= from;
            }
            if (p.prevPlaylist == all) {
                int from = nearFrom(p.prevPlayIndex);
                p.prevPlaylist = near(all, from);
                if (p.prevPlayIndex >= 0) p.prevPlayIndex -= from;
            }
        }
    }

    private static final int NEAR = 500;

    /** A channel that played, and where in which list. */
    static final class Played {
        final Channel channel;
        final List<Channel> list;
        final int index;

        Played(Channel channel, List<Channel> list, int index) {
            this.channel = channel;
            this.list = list;
            this.index = index;
        }

        /** For later: of a long list only what is near it, or it would keep all of it in memory. */
        Played kept() {
            if (list == null || list.size() <= 2 * NEAR) return this;
            if (index < 0) return new Played(channel, null, -1); // no longer in it
            int from = nearFrom(index);
            return new Played(channel, near(list, from), index - from);
        }
    }

    private static int nearFrom(int index) {
        return Math.max(0, index - NEAR);
    }

    /** A list of its own of the stations from {@link #nearFrom} on, as many after the one it is for as before it. */
    private static List<Channel> near(List<Channel> all, int from) {
        return new ArrayList<>(all.subList(from, Math.min(all.size(), from + 2 * NEAR)));
    }

    /**
     * Another page of the list on screen: merged into it A to Z, as sorting thousands of stations again on every page
     * froze the screen while a video was playing. The highlight stays on its station.
     *
     * @return whether the filters let any of it through
     */
    private boolean addPage(List<Channel> page) {
        List<Channel> filtered = eachOnce(false, filterDisplayChannels(page));
        if (filtered == null || filtered.isEmpty()) return false;
        RadioBrowse.Query.Once once = allLists[0].once;
        Channel keep = once == null ? selectedChannel() : once.now(selectedChannel());
        replaceShown(withPage(once == null ? shown : once.left(shown), filtered));
        if (sortableGroup()) {
            int idx = keep != null ? shown.indexOf(keep) : -1;
            if (idx >= 0) selectInPlace(channelList, idx + shownCountries.size());
        }
        checkPlayingRow();
        boolean emptyHadFocus = emptyText.hasFocus();
        channelAdapter.notifyDataSetChanged();
        updateCount();
        focusLoaded(emptyHadFocus); // the pages before can have held nothing the filters let through
        return true;
    }

    /**
     * Show radio pages as they arrive and retain the selected station across sorted merges.
     *
     * @param countries the rows above the stations, asked for again once those have come: which countries Recently added
     *                  leaves isn't known before
     */
    private void loadPaged(int token, java.util.function.Supplier<List<Group>> countries, RadioBrowse.Query job,
                           String emptyMessage) {
        // Filled again (refill): the rows stay until the new ones come, and the highlight then goes back to its row.
        final ListCursor place = channelAdapter.getCount() > 0 ? refilling : null;
        // Of all the stations as many as it takes to get to the highlight's row again, else the first part.
        final int want = place == null ? 1 : Math.max(1, channelList.getSelectedItemPosition() + 1);
        final AllList all = allLists[0];
        // Filled again, it stays in the part of them it was in: not back at the start, as many rows down.
        final RadioRepository.AllStations every = !job.everything() ? null : place != null ? radio.again(refillingFrom) : radio.allStations();
        all.start(every, job.once());
        if (place == null) setResults(countries.get(), new ArrayList<>(), I18n.t("Loading…"));
        loadingMore = true;
        final boolean[] first = {true}; // touched only on the UI thread
        // The row to go back to while its station hasn't come yet, and the station that has the highlight until then.
        final ListCursor[] back = {null};
        final Channel[] meanwhile = {null};
        runBg(() -> {
            String err = null;
            try {
                String from = job.source();
                postUi(() -> {
                    if (token == loadToken) browseRadioBase.start(from); // not a list that was left meanwhile: nothing lets go of its stations
                });
                // Not once the user moved on: downloading stops, and what is on its way is no longer asked for.
                RadioRepository.PageListener pages = RadioRepository.whileWanted(() -> token == loadToken, added -> {
                    final List<Channel> page = added;
                    postUi(() -> {
                        if (token != loadToken) return;
                        all.told += page.size();
                        if (first[0]) {
                            // A part with nothing the filters let through says nothing yet: more may come, and
                            // "Loading…" stays until some does, or all have (found in the review of 2026-12-28: it said
                            // "No stations match" while the rest still loaded, and Random gave up or never played).
                            List<Channel> listed = eachOnce(false, filterDisplayChannels(page));
                            if (listed.isEmpty()) return;
                            first[0] = false;
                            boolean inList = channelList.hasFocus();
                            ListCursor now = place == null ? null : new ListCursor(shownCountries, shown, channelList.getSelectedItemPosition());
                            setResults(countries.get(), listed, emptyMessage, true);
                            if (now != null) {
                                backToRow(now, inList);
                                if (now.find(shownCountries, shown) < 0) back[0] = now;
                                meanwhile[0] = selectedChannel();
                            }
                            loadingMore = true;
                            updateCount();
                            randomOnceLoaded(token);
                        } else if (!page.isEmpty()) {
                            Channel keep = selectedChannel();
                            boolean moved = keep != meanwhile[0]; // the viewer has moved on
                            if (!addPage(page)) return;
                            if (moved) back[0] = null;
                            else meanwhile[0] = selectedChannel(); // the row can hold the copy that plays now (Once)
                            int row = back[0] == null ? -1 : back[0].find(shownCountries, shown);
                            if (row >= 0) {
                                selectInPlace(channelList, row);
                                back[0] = null;
                            }
                        }
                    });
                    return true;
                });
                if (every != null) every.load(0, want, pages); // not into the base: no picker can count by a part of them
                else job.load(radio, pages, feed(browseRadioBase, from));
                if (every != null && token == loadToken) runBg(this::marksAhead);
            } catch (Exception e) {
                if (token == loadToken) Diagnostics.log("Stations couldn't be loaded: " + e);
                err = I18n.t("Couldn't load this list.\nCheck the internet connection and try again.");
            }
            final String fe = err;
            postUi(() -> {
                if (token != loadToken) return;
                all.loading = false;
                all.once = null; // nothing more comes
                if (fe == null && every == null) browseRadioBase.done(job.source());
                if (first[0] && place != null && fe != null) { // what was listed stays
                    first[0] = loadingMore = false;
                    all.start(null); // nor does more of it come: the next part would be the first again
                    updateCount();
                    toast(I18n.t("Couldn't load the rest of this list"));
                } else if (first[0]) {
                    first[0] = false;
                    boolean inList = channelList.hasFocus();
                    setResults(countries.get(), new ArrayList<>(), fe != null ? fe : emptyMessage);
                    // Its message says so: not asked for again right away, with a second message when that fails too.
                    if (fe != null && every != null) all.failedAt = SystemClock.elapsedRealtime();
                    if (inList) emptyText.requestFocus(); // the rows it was on are gone
                    randomOnceLoaded(token); // says nothing was found
                } else {
                    loadingMore = false;
                    updateCount();
                    if (fe == null && job.country != null && job.search.isEmpty() && job.genre == null && !toggled(true)) {
                        radioCounts.put(radioCountKey(job.country), shown.size(), hiddenNow());
                        countedCountry = job.country;
                    }
                    if (fe != null) toast(I18n.t("Couldn't load the rest of this list"));
                }
                focusChannelsWhenLoaded = false; // nothing more comes to wait for
                loadFurther(false);
            });
        });
    }

    // ------------------------------------------------------------------ category filter

    private static final String[] BROADCAST_LANG_CODES = {
            "ar", "bn", "zh", "cs", "da", "nl", "en", "fa", "fi", "fr", "de", "el", "he", "hi",
            "hu", "id", "it", "ja", "ko", "ms", "no", "pl", "pt", "ro", "ru", "es", "sv", "ta",
            "te", "th", "tr", "uk", "ur", "vi",
    };

    private static String broadcastLangName(String code) {
        if (code == null || code.equals("any")) return I18n.t("Any");
        String name = I18n.languageName(code);
        return name.isEmpty() ? code : name;
    }

    /**
     * The language filter in Search & browse, as an ISO 639-1 code, or "any". "device" and "menu" follow the TV's
     * language and WorldTV's menu language.
     */
    private String broadcastLang() {
        return resolveBroadcastLang(setting("broadcastLang", "any"));
    }

    private static String resolveBroadcastLang(String value) {
        return resolveBroadcastLang(value, deviceLanguage(), I18n.locale().getLanguage());
    }

    static String resolveBroadcastLang(String value, String device, String menu) {
        String code = "device".equals(value) ? device : "menu".equals(value) ? menu : value;
        if (code == null || code.isEmpty()) return "any";
        code = code.toLowerCase(Locale.ROOT);
        // Java's old codes for Hebrew, Indonesian and Yiddish.
        return code.equals("iw") ? "he" : code.equals("in") ? "id" : code.equals("ji") ? "yi" : code;
    }

    /** The TV's own language, whatever WorldTV's menus are set to. */
    private static String deviceLanguage() {
        return deviceLocale().getLanguage();
    }

    /** The TV's own language and region: the first of its list, which Android may put in another order for an app. */
    private static Locale deviceLocale() {
        android.os.LocaleList l = android.content.res.Resources.getSystem().getConfiguration().getLocales();
        return l.isEmpty() ? Locale.getDefault() : l.get(0);
    }

    private String broadcastLangLabel(String value) {
        if ("device".equals(value) || "menu".equals(value)) {
            return I18n.t("device".equals(value) ? "Device language" : "Same as the menus")
                    + Channel.KINDS + broadcastLangName(resolveBroadcastLang(value));
        }
        return "any".equals(value) ? I18n.t("All languages") : broadcastLangName(value);
    }

    /**
     * Language choices for both guides and their playback pickers.
     *
     * @param channels what the other filters let through in every language: each language then shows how many it has,
     *                 and those without any are left out; null when that isn't known
     * @param pop      from the channel pop-up, whose choice is its own
     */
    private void showBroadcastLanguages(View returnTo, Channels channels, boolean pop) {
        String value = pop ? pickLang : setting("broadcastLang", "any");
        showFilterPicker("🗣  " + I18n.t("Broadcast language"), broadcastLanguages(channels, value), 3, value, val -> {
            if (val.equals(value)) return;
            if (pop) {
                pickLang = val;
                savePickerFilters();
                refreshSplitPickerList();
                return;
            }
            setBroadcastLanguage(val);
        }, returnTo);
    }

    private void setBroadcastLanguage(String val) {
        prefs.edit().putString("set_broadcastLang", val).apply();
        filtersChanged();
    }

    /** A filter that every page shares changed: the one showing lists again what it lets through. */
    private void filtersChanged() {
        if (onSearchPage()) reopenCurrentGroup(); // the other lists have no filters
        refreshGlobe();
        if (guideShowing()) listGuide();
    }

    /** {value, label, name}: any, the TV's, the menu's, then every language. */
    private List<String[]> broadcastLanguages(Channels channels, String value) {
        if (channels == null) return languageItems(null, 0, false, value);
        int[] total = {0}; // every language is counted: the one chosen is what this list changes
        Map<String, Integer> counts = languageCounts(channels, total, current());
        return languageItems(counts, total[0], true, value);
    }

    /** @param counts channels per lowercase ISO code when {@code browse} is true; null for all languages without counts */
    private List<String[]> languageItems(Map<String, Integer> counts, int total, boolean browse, String value) {
        java.util.Set<String> codes = new java.util.HashSet<>(browse && counts != null ? counts.keySet() : Collections.emptySet());
        if (!browse) codes.addAll(Arrays.asList(BROADCAST_LANG_CODES));
        String resolved = resolveBroadcastLang(value);
        if (!resolved.equals("any")) codes.add(resolved);
        List<String[]> langs = new ArrayList<>();
        for (String code : codes) {
            String name = broadcastLangName(code);
            Integer n = counts != null ? counts.get(code) : null;
            langs.add(new String[]{code, name, name, browse ? String.valueOf(n == null ? 0 : n) : ""});
        }
        Collections.sort(langs, (x, y) -> I18n.compare(x[2], y[2]));
        List<String[]> items = new ArrayList<>();
        items.add(new String[]{"any", "🌐  " + I18n.t("All languages"), "", browse ? String.valueOf(total) : ""});
        items.add(new String[]{"device", "📺  " + broadcastLangLabel("device"), ""});
        items.add(new String[]{"menu", "💬  " + broadcastLangLabel("menu"), ""});
        items.addAll(langs);
        return items;
    }

    /** Shows the current list again after a filter setting changed. */
    private void reopenCurrentGroup() {
        if (currentGroup == null) return;
        if (currentGroup.type == Group.SEARCH) {
            runSearch(searchBox.getText().toString());
            return;
        }
        Group g = currentGroup;
        currentGroup = null;
        openGroup(g);
    }

    private boolean inCategory(Channel c, String key) {
        if (key == null) return true;
        if (c.radio) return RadioGenres.matches(c.genreMask, key);
        boolean other = true;
        for (String id : c.categories) {
            if (id == null || id.isEmpty()) continue;
            if (id.equals(key)) return true;
            other = false;
        }
        return other && key.isEmpty();
    }

    /** Whether the filters are a radio list's: the pop-up's follow what plays in it, not the mode browsed. */
    private boolean isRadioList(boolean pop) {
        return pop ? splitPickerRadio : radioMode;
    }

    private String categoryLabel(String key) {
        return categoryLabel(key, radioMode);
    }

    private String categoryLabel(String key, boolean radioList) {
        TvRepository.Data d = radioList ? null : tv.data();
        return categoryLabel(key, radioList, d == null ? Collections.emptyList() : d.categories);
    }

    /** A category's name: a radio genre's, or a TV category's from the channel list. */
    static String categoryLabel(String key, boolean radioList, List<Group> tvCategories) {
        if (key.isEmpty()) return I18n.t("Other");
        if (radioList) {
            for (String[] g : RADIO_GENRES) if (g[0].equals(key)) return I18n.t(g[1]);
        } else {
            for (Group g : tvCategories) if (g.id.equals(key)) return g.label;
        }
        return key.substring(0, 1).toUpperCase(Locale.ROOT) + key.substring(1);
    }

    /** Into Search & browse without the keyboard: the results first, else the chips, else the box. */
    private void enterBrowse() {
        if (channelAdapter.getCount() > 0) {
            channelList.requestFocus();
            return;
        }
        View chip = selectedChip(browseCountryRow);
        if (radioMode) browseFilterTarget().requestFocus();
        else if (chip != null) chip.requestFocus();
        else if (onSearchPage()) browsePill.focus(); else focusLeft();
        if (radioMode && channelAdapter.getCount() == 0 && loadingMore) {
            focusChannelsWhenLoaded = true; // radio results arrive later
        }
    }

    /** @param keyboard the remote's Search key: straight to typing. The 🔍 button just opens the page. */
    private void openSearch(boolean keyboard) {
        if (fullscreen) return;
        leaveGlobeLoading();
        focusChannelsWhenLoaded = false;
        for (int i = 0; i < groups.size(); i++) {
            Group g = groups.get(i);
            if (g.type != Group.SEARCH) continue;
            leftList.setSelection(i);
            if (tvLoadingShown) { chooseMenuEntry(i); return; } // opened once the channel list is there, as OK on it is
            if (g != currentGroup) openGroup(g);
            else leftList.setItemChecked(i, true);
            if (keyboard) focusSearchBox();
            else enterBrowse();
            return;
        }
    }

    /** The previous search stays a press away in Recent searches. */
    private void focusSearchBox() {
        browsePill.type(old -> {
            rememberTyped(old, false);
            runSearch("");
        });
    }

    /** Search & browse with this country, or every one for null: search results and the globe feed the same country drop-down. */
    private void openCountry(Group g) {
        String id = g != null ? g.id : null;
        if (!radioMode) {
            chooseBrowseCountry(id, true);
            return;
        }
        radioBrowse.country(id);
        focusChannelsWhenLoaded = true;
        openBrowse(true);
    }

    /** The channel's row: the one tied to the same stream if there is one (a group can hold several), else its first. */
    private static int indexOf(List<Channel> list, Channel c) {
        if (c == null || list == null) return -1;
        String key = c.key(), exact = ChannelGroups.entryKey(c);
        int first = -1;
        for (int i = 0; i < list.size(); i++) {
            Channel x = list.get(i);
            if (!x.key().equals(key)) continue;
            if (first < 0) first = i;
            if (x == c || ChannelGroups.entryKey(x).equals(exact)) return i;
        }
        return first;
    }

    /**
     * Settings, Refresh lists now: fresh TV and radio lists, ignoring the refresh interval, both at once whichever is on
     * screen (owner, 2026-12-29: until then the other one waited until it was opened).
     */
    private void refreshAllNow() {
        if (bothRefreshed != null) return; // they are on their way, and the note says so
        if (!(tvLoading && (tvForced || tvAgain)) && !radioRefreshing) { // else each tells for itself
            bothRefreshed = new BothRefreshed();
            busy.start("lists", I18n.t("Updating channels and stations lists…")); // shown for the two (owner, 2026-12-29)
        }
        refreshRadio();
        startTvLoad(true);
    }

    /**
     * Makes the radio lists due, in memory and on disk, away from the UI thread (it goes through their files); then
     * runs {@code then} on the UI thread, when not null.
     */
    private void makeRadioDue(Runnable then) {
        browseRadioBase.makeDue();
        pickerRadioBase.makeDue();
        runBg(() -> {
            radio.makeDue();
            if (then != null) postUi(then);
        });
    }

    private void refresh() {
        if (radioMode) refreshRadio();
        else startTvLoad(true);
    }

    /** The stations are being refreshed: not a second time meanwhile, as with {@link #tvLoading}. */
    private boolean radioRefreshing;

    private void refreshRadio() {
        if (radioRefreshing) return;
        radioRefreshing = true;
        if (bothRefreshed == null) busy.start("radio", I18n.t("Updating the stations…"));
        List<Group> before = radioCountries;
        makeRadioDue(() -> refreshRadioInPlace(before));
    }

    /** A random index, skipping the ones tried, recent failures, hidden region-locked ones and what is on screen already. */
    private int randomPick(List<Channel> l, java.util.Set<String> tried) {
        List<Integer> fresh = new ArrayList<>();
        List<Integer> untried = new ArrayList<>();
        boolean hideGeo = on("hideGeo", false);
        boolean adding = splitPickerAdding && splitPickerShowing();
        java.util.Set<String> onScreen = multiView() || adding ? streamsOnScreen(null) : null;
        for (int i = 0; i < l.size(); i++) {
            Channel c = l.get(i);
            if (tried.contains(c.key()) || !randomCanPlay(c, onScreen, adding)) continue;
            if (hideGeo && c.allGeoBlocked()) continue;
            untried.add(i);
            if (!stats.recentlyFailed(c)) fresh.add(i);
        }
        if (!fresh.isEmpty()) return fresh.get(random.nextInt(fresh.size()));
        // With Hide streams that failed on, a recent failure is never picked.
        if (!untried.isEmpty() && !on("hideFailed", false)) return untried.get(random.nextInt(untried.size()));
        return -1;
    }

    /**
     * Whether Random may land on c.
     *
     * @param onScreen the streams in multi-view (and, while one is being added, the one that plays), or null without it
     * @param adding   the pick becomes a new pane of multi-view
     */
    static boolean randomCanPlay(Channel c, java.util.Set<String> onScreen, boolean adding) {
        if (onScreen == null) return true;
        if (c.radio) return !adding; // a station plays alone, in multi-view's place: what is on screen doesn't hold it back
        return canAddStream(c, onScreen);
    }

    /** A radio station plays alone, and so does a channel shown in the preview while multi-view is in it. */
    private void leaveMultiViewFor(boolean radio, boolean goFullscreen) {
        if (multiView() && (radio || (!fullscreen && !goFullscreen))) exitSplitScreen(true);
    }

    /** Random: plays something from these, the list on screen, and keeps picking until a stream actually plays. */
    private void playRandom(List<Channel> from) {
        boolean radio = from.isEmpty() ? radioMode : from.get(0).radio;
        String problem = randomProblem(from, radio);
        if (problem != null) {
            toast(problem);
            return;
        }
        leaveMultiViewFor(radio, true);
        active().playRandom(from);
        if (!fullscreen) enterFullscreen();
    }

    /**
     * Whether Random in Search & browse or the pop-up picks from every station there is: when the list in use is all
     * of them (Radio's with no search and no filter), of which only a part is loaded. Otherwise it picks from the list
     * in use: a group's Random plays something from the group.
     */
    private boolean randomFromAll(boolean pop) {
        return allLists[pop ? 1 : 0].from != null;
    }

    /** Why Random can't play anything from these, or null when it can. */
    private String randomProblem(List<Channel> from, boolean radio) {
        if (from.isEmpty()) {
            return radio ? I18n.t("No stations found.") : tv.data() == null ? noTvListLine() : I18n.t("No channels here.");
        }
        if (randomPick(from, Collections.emptySet()) < 0) return I18n.t(radio ? "No stations found." : "No more channels available");
        return null;
    }

    /** Random for radio with no filter: one of all the stations, or of those listed when the directory can't be reached. */
    private void playRandomStation(boolean pop) {
        List<Channel> listed = pop ? new ArrayList<>(splitPickerChannels) : shown;
        int token = loadToken, total = stationsIn(radioCountries), before = choices;
        Pane pane = active();
        runBg(() -> {
            List<Channel> found = Collections.emptyList();
            try {
                if (total > 0) found = radio.someOfAll(total, random);
            } catch (IOException e) {
                Diagnostics.log("Random couldn't ask for a station: " + e);
            }
            List<Channel> result = found.isEmpty() ? listed : found;
            postUi(() -> { // unless the viewer moved on meanwhile
                if (stopped || choices != before || active() != pane || (pop ? !fullscreen : fullscreen || !radioMode || token != loadToken) || anyOverlayShowing()) return;
                if (result.isEmpty()) toast(I18n.t("Couldn't reach the radio directory"));
                else playRandom(result);
            });
        });
    }

    private void resumeLastChannel() {
        String json = statePrefs.getString("last", null);
        if (json == null) json = prefs.getString("last", null);
        if (json == null || (leftOff != null && !leftOff.optBoolean("playing"))) return;
        boolean full = leftOff != null && leftOff.optBoolean("full") && !staysInSettings();
        try {
            Channel c = Channel.fromJsonWithStream(new JSONObject(json));
            if (c.sources.isEmpty()) return;
            if (c.radio != radioMode && !comesBack()) return;
            // A start in full screen shows no preview. A screen built anew carries on, unless it was still starting, or
            // paused: with the setting off nothing starts by itself (found by the review of 2026-12-29: another menu
            // language started the preview that coming back had left paused).
            if (!full && !(rebuilt && leftOff != null && !pausedBefore) && !on("startPreview", true)) {
                keptQuiet = true;
                return;
            }
            int idx = c.radio == radioMode ? indexOf(shown, c) : -1;
            if (leftOff != null) reopening = leftOff.optJSONArray("streams");
            if (idx >= 0) play(shown, idx, full);
            else play(Collections.singletonList(c), 0, full);
            if (leftOff != null) reopenPanes(leftOff); // multi-view, in full screen or the preview
        } catch (Exception ignored) {
        } finally {
            reopening = null;
        }
    }

    /** The addresses of the streams multi-view's panes played when WorldTV was left, while they are opened again; or null. */
    private org.json.JSONArray reopening;

    /**
     * Start in's choices: where it was left, a mode (on Search & browse), a mode's Groups page (owner, 2026-12-28:
     * "add startup options from TV Groups and Radio Groups"), or the Guide (owner, 2026-12-29).
     */
    private static final String GUIDE_START = "tvGuide";
    private static final String[] START_IN = {"left", "tv", GUIDE_START, "tvGroups", "radio", "radioGroups"};

    private boolean startsWhereLeft() {
        String mode = setting("startMode", "left");
        return mode.equals("left") || !Arrays.asList(START_IN).contains(mode); // "last" of older versions too
    }

    /**
     * Whether this start goes to the list, with the menu folded: with a mode or a mode's groups chosen in Start in
     * (owner, 2026-12-29: "can the left menu not be expanded and you end up on the channel list").
     */
    private boolean startsOnList() {
        return !comesBack();
    }

    /** A key was pressed since the screen was made: where the highlight is now, someone took it. */
    private boolean keyPressed;

    /**
     * Whether what has loaded takes the highlight to the list, as this start is to: not once someone went to the menu
     * or opened a page while it loaded, nor from under a pop-up, such as the offer of an update (found by the review
     * of 2026-12-29).
     */
    private boolean goesToList() {
        return !resumedLast && startsOnList() && !overlayOverPage() && !pageShowing() && !(keyPressed && menuHasFocus());
    }

    /** Whether this start opens on the Groups page, as Start in says: never a screen that is only built anew. */
    private boolean startsInGroups() {
        return !comesBack() && setting("startMode", "left").endsWith("Groups");
    }

    /**
     * Whether WorldTV opens where it was: as Start in says, and always when Android only builds the screen anew (another
     * language, a restored backup, a sync), whatever Start in says.
     */
    private boolean comesBack() {
        return rebuilt || startsWhereLeft();
    }

    /** Noted at once: Android forgets it as soon as the screen is up, and the lists load after that. */
    private boolean rebuilt;
    /** The preview was paused then, whoever paused it: with Play the preview at start off it stays so. */
    private boolean pausedBefore;
    private static final String PAUSED = "paused";
    /**
     * Only Play the preview at start kept the last channel from playing, and nothing has played since: it is noted as
     * playing still, or the setting turned on again did nothing at the next start (found by the review of 2026-12-29).
     */
    private boolean keptQuiet;

    /** Only there when the screen is built anew, never for a start: see comesBack(). */
    @Override
    public Object onRetainNonConfigurationInstance() {
        return paused || keptQuiet ? PAUSED : "";
    }

    /** What was on screen when WorldTV was left, while it starts again; null otherwise. */
    private JSONObject leftOff;
    private LeftOff lastSaved;

    /** Notes the open list, full screen and the panes, for Start in → Where you left off. The channel and mode are kept anyway. */
    private void saveLeftOff() {
        if (currentGroup == null || !resumedLast) return; // still starting: there is nothing new to note
        String search = currentGroup.type == Group.SEARCH ? searchBox.getText().toString().trim() : null;
        String selected = null;
        if (channelList.hasFocus()) {
            Channel at = selectedChannel();
            selected = at != null ? ChannelGroups.entryKey(at) : "";
        }
        List<Channel> others = multiView() ? new ArrayList<>(splitCount - 1) : Collections.emptyList();
        for (int i = 1; i < splitCount; i++) others.add(panes[i].channel);
        List<String> streams = new ArrayList<>(); // a channel can be in several panes, each with another of its streams
        for (int i = 0; multiView() && i < splitCount; i++) streams.add(panes[i].address());
        LeftOff snapshot = new LeftOff(currentGroup.id, radioMode, fullscreen, guideShowing() || guideReturn,
                current() != null || keptQuiet, search, guideShowing() || guideReturn ? guidePill.text() : "", selected, others, streams, multiView() ? splitActive : 0,
                multiView() ? multiLayout.largeSlot() : -1);
        try {
            snapshot.save(statePrefs, lastSaved);
            lastSaved = snapshot;
        } catch (JSONException ignored) {
        }
    }

    /** Used once: if it should ever keep WorldTV from starting, the next start is a plain one. */
    private JSONObject takeLeftOff() {
        String json = statePrefs.getString("leftOff", null);
        if (json == null) return null;
        statePrefs.edit().remove("leftOff").apply();
        if (!comesBack()) return null;
        try {
            return new JSONObject(json);
        } catch (JSONException e) {
            return null;
        }
    }

    private void reopenPanes(JSONObject left) throws JSONException {
        org.json.JSONArray others = left.optJSONArray("panes");
        for (int i = 0; others != null && i < others.length(); i++) {
            Channel c = Channel.fromJsonWithStream(others.getJSONObject(i));
            int at = indexOf(shown, c);
            if (at >= 0 && java.util.Objects.equals(shown.get(at).groupStreamUrl(), c.groupStreamUrl())) addMultiViewStream(shown, at);
            else addMultiViewStream(Collections.singletonList(c), 0);
        }
        if (!multiView()) return;
        int large = left.optInt("large", -1);
        layoutAsLeft(large < splitCount ? large : -1);
        splitActive = Math.max(0, Math.min(left.optInt("active"), splitCount - 1));
        layoutPlayer();
        applyVolume();
        showSplitBar();
        updateNowPlaying(); // the preview names the pane that is heard
        checkPlayingRow();
    }

    /** Puts the highlight back on the row it was on. */
    private void reopenRow(JSONObject left) {
        if (fullscreen || pageShowing() || staysInSettings() || !left.has("row")) return; // a page opened while the list came stays, with the highlight
        if (channelAdapter.getCount() == 0) {
            focusChannelsWhenLoaded = true; // radio lists arrive a moment later
            return;
        }
        // The channel, and in a group the stream the row was (older versions saved only the channel).
        String saved = left.optString("row");
        int row = -1;
        for (int i = 0; i < shown.size() && row < 0; i++) if (ChannelGroups.entryKey(shown.get(i)).equals(saved)) row = i;
        if (row < 0) row = indexOfKey(shown, saved.split("\n", 2)[0]);
        channelList.requestFocus();
        channelList.setSelection(row < 0 ? 0 : row + shownCountries.size());
    }

    // ------------------------------------------------------------------ groups

    /** The group open in the Groups tab, on the main page and in the pop-up. */
    private String pageGroup, pickGroup;

    /** The one open, or the first when it's gone; null when there are none. */
    private String openGroupName(boolean pop) {
        List<String> names = channelGroups.names(isRadioList(pop));
        String name = pop ? pickGroup : pageGroup != null ? pageGroup : statePrefs.getString("group", null);
        return name != null && names.contains(name) ? name : names.isEmpty() ? null : names.get(0);
    }

    /** The group's channels that the page or the pop-up shows, in the order that group is listed in. */
    private List<Channel> groupChannels(String name, boolean pop) {
        boolean radio = isRadioList(pop);
        String sort = channelGroups.sort(name, radio);
        groupFromAToZ[pop ? 1 : 0] = GroupSort.A_TO_Z.equals(sort);
        if (GroupSort.byWatching(sort)) recordPlayTime(); // what plays right now counts too
        return GroupSort.sorted(groupEntries(name, pop), sort, stats);
    }

    /** What the page or the pop-up lists of a group (the pop-up leaves out what plays already), in the group's own order. */
    private List<Channel> groupEntries(String name, boolean pop) {
        List<Channel> all = channelGroups.list(name, isRadioList(pop));
        if (pop) leaveOutPlaying(all);
        return all;
    }

    /** Whether the group on the page {0} and the one in the pop-up {1} are listed from A to Z: those jump by letter. */
    private final boolean[] groupFromAToZ = new boolean[2];

    /** A group's channels in the order it is listed in: its own, whatever the other groups have (see {@link GroupSort}). */
    private List<Channel> groupInOrder(String name, boolean radio) {
        return GroupSort.sorted(channelGroups.list(name, radio), channelGroups.sort(name, radio), stats);
    }

    private void chooseGroup(String name, boolean pop) {
        if (pop) {
            pickGroup = name;
            refreshSplitPickerList();
            // The Groups page under the pop-up: shown anew only when the group it has open is another one now (its
            // own was renamed, or it had none and the first was just made). Choosing among the groups here changes
            // nothing on it.
            if (splitPickerRadio == radioMode && onGroupPage()
                    && !java.util.Objects.equals(groupOnPage, openGroupName(false))) showGroupPage();
        } else {
            pageGroup = name;
            statePrefs.edit().putString("group", name).apply();
            showGroupPage();
        }
    }

    // ------------------------------------------------------------------ the program guide

    /**
     * The Guide is a page of its own: channels down the side, their programs along a time line, what's highlighted
     * at the top and what's playing in the corner (the panes lie behind this page, which has no background there).
     */
    private LinearLayout guidePage, guideFilters;
    private TextView guideCount;
    private View guideSlot;
    /** The panel that tells of the highlighted program. */
    private LinearLayout guideDetails;
    private TextView guideProgram, guideWhen, guideWatched, guideDescription, guideDay, guideEmpty;
    private GuideTimeline guideTimes;
    private ListView guideList;
    private List<Channel> guideChannels = new ArrayList<>();
    /** The last rows before it listed nothing, while something may be playing from them. */
    private List<Channel> guideFollowed;
    /** Every channel with a guide, before the filters (keyed by {@link Channel#key()} for O(1) incremental updates). */
    private final java.util.LinkedHashMap<String, Channel> guideAll = new java.util.LinkedHashMap<>();
    /** Snapshot of what {@link #guideAll} was built from, so program arrivals can update it incrementally. */
    private List<Channel> guideBuiltFrom;
    private Object guideBuiltIndex;
    private int guideBuiltScheduleReset = -1;
    private boolean guideBuiltHideFailed;
    private final int[] guideNextFileCursor = {0};
    /**
     * The Guide's own country and category, kept between sessions: with Search & browse's it would be empty
     * after browsing a country without guides. The language is the one chosen everywhere.
     */
    private String guideCountry, guideCategory;
    /** The Guide's rows → the guide of the stream each one plays. */
    private final java.util.IdentityHashMap<Channel, Guide.Ref> guideRefs = new java.util.IdentityHashMap<>();
    private java.text.SimpleDateFormat guideClock, guideDate;
    /** The time at the left edge, and the one whose programs are highlighted (never in the past). */
    private long guideFrom, guideCursor;
    /** Leaving full screen goes back to the Guide, where the channel was chosen. */
    private boolean guideReturn;
    private boolean guideToList; // just opened: the highlight goes to the list, not to a filter
    /** OK went down on this page, so letting go of it counts. */
    private final PressOrHold guideOk = new PressOrHold();
    private java.util.function.Supplier<List<String[]>> guidePicker;
    private boolean checkingGuides;
    private final Runnable guideLoaded = () -> postUi(() -> {
        if (stopped) return;
        if (guideShowing()) fillGuideSoon();
        else if (infoBar.isShown()) updateInfoProgram();
        else showPreviewProgram();
    });
    /** Guides arrive in bursts (the rows on screen ask for theirs): the Guide is filled again at most this often. */
    private final Throttle guideFills = new Throttle(150);
    private final Runnable guideFill = () -> {
        guideFills.ran(SystemClock.uptimeMillis());
        if (guideShowing() && !stopped) onGuideDataArrived();
    };

    private void fillGuideSoon() {
        long wait = guideFills.request(SystemClock.uptimeMillis());
        if (wait == 0) guideFill.run();
        else if (wait > 0) ui.postDelayed(guideFill, wait);
    }
    /** When the open Guide asks for its index again after it couldn't be loaded: it kept saying so with the network back. */
    private long retryGuideIndex;
    /** Moves the time on while the Guide is open. */
    private final Runnable guideTick = new Runnable() {
        @Override
        public void run() {
            ui.removeCallbacks(this);
            if (!guideShowing() || stopped) return;
            long now = System.currentTimeMillis();
            int work = guideTickWork(guide, guideRefs, now);
            if (work == GUIDE_REFILL || !guide.hasIndex() && SystemClock.elapsedRealtime() >= retryGuideIndex) {
                fillGuide();
            } else {
                refreshGuide();
                TvRepository.Data d = tv.data();
                if (work == GUIDE_CHECK && d != null) { // the rows stay: what arrives updates them
                    guideNextFileCursor[0] = 0;
                    checkNextGuideFile(d, now, on("hideFailed", false), current());
                }
            }
            ui.postDelayed(this, GUIDE_TICK_MS);
        }
    };
    private static final long GUIDE_TICK_MS = 30_000;
    /** What the Guide's tick has to do besides moving the time on: nothing, download a file again, or fill it again. */
    static final int GUIDE_REDRAW = 0, GUIDE_CHECK = 1, GUIDE_REFILL = 2;

    /**
     * What the Guide's tick has to do for the guides of its rows: fill it again only when a row's listings ran out
     * (it leaves the list), or its guide has come to a gap in which another of the channel's guides has a program on;
     * a file that is merely due to be downloaded again keeps its rows meanwhile.
     */
    static int guideTickWork(Guide guide, Map<Channel, Guide.Ref> rows, long now) {
        int work = GUIDE_REDRAW;
        for (Map.Entry<Channel, Guide.Ref> row : rows.entrySet()) {
            Guide.Ref ref = row.getValue();
            if (!guide.confirmed(ref, now)) return GUIDE_REFILL;
            if (work == GUIDE_REDRAW && guide.fileNeedsCheck(ref.file, now)) work = GUIDE_CHECK;
            if (guide.on(ref, now)) continue;
            for (Guide.Ref other : guide.refs(row.getKey().id)) {
                if (other == ref || !other.feed.equals(ref.feed)) continue;
                if (guide.on(other, now)) return GUIDE_REFILL;
                if (work == GUIDE_REDRAW && guide.needsCheck(other, now)) work = GUIDE_CHECK;
            }
        }
        return work;
    }

    /** The Guide was just filled: its time moves on from the next tick. */
    private void scheduleGuideTick() {
        ui.removeCallbacks(guideTick);
        ui.postDelayed(guideTick, GUIDE_TICK_MS);
    }

    private static final class GuideHolder {
        ImageView logo;
        TextView name, meta;
        GuideTimeline programs;
        Guide.Ref ref;
    }

    private final BaseAdapter guideAdapter = new BaseAdapter() {
        @Override public int getCount() { return guideChannels.size(); }
        @Override public Object getItem(int position) { return guideChannels.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View row, ViewGroup parent) {
            if (row == null) row = guideRow();
            GuideHolder h = (GuideHolder) row.getTag();
            Channel c = guideChannels.get(position), now = current();
            h.ref = guideRefs.get(c);
            bindGuideChannel(h, c, now);
            images.load(c.logo, h.logo, ImageLoader.TILE_PX, noLogo(c));
            bindGuide(h);
            return row;
        }
    };

    private boolean guideShowing() {
        return guidePage != null && guidePage.getVisibility() == View.VISIBLE;
    }

    private boolean anyOverlayOverGuide() {
        return listPickerShowing() || addCustomShowing() || syncQuestionShowing() || updatePopupShowing();
    }

    private static final int GUIDE_NAMES = 232; // dp, the channel column (owner, 2026-12-30: "pull the programs a bit more closer to the channels")

    /** A Guide row: five whole rows fit under the preview. */
    static final int GUIDE_ROW = 48, GUIDE_ROW_LOW = 45;
    /** The rows' height, in dp: five whole ones over the keys, lower in a language whose keys take two lines (see fitGuide). */
    private int guideRowDp;

    /** Dates and times written as in the menu language. @param parts which ones, such as "EEEdMMM" */
    private static java.text.SimpleDateFormat menuFormat(String parts) {
        return new java.text.SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(I18n.locale(), parts), I18n.locale());
    }

    /** Times of day: 12 or 24 hours as the TV is set, but AM / PM in the menu language. */
    private java.text.SimpleDateFormat clockFormat() {
        return clockFormat("");
    }

    /** A time of day as clockFormat(), after the parts of a date ("MMMd"…) when given. */
    private java.text.SimpleDateFormat clockFormat(String day) {
        return menuFormat(day + (android.text.format.DateFormat.is24HourFormat(this) ? "Hm" : "hm"));
    }

    /**
     * The TV may be set to 12 or 24 hours, or to another time zone, since WorldTV was last on screen: the Guide's times,
     * the radio clock and the choices for prime time follow, which are otherwise written only once.
     */
    private void tellClock() {
        java.text.SimpleDateFormat now = clockFormat();
        if (now.toPattern().equals(guideClock.toPattern()) && now.getTimeZone().equals(guideClock.getTimeZone())) return;
        guideClock.applyPattern(now.toPattern());
        guideClock.setTimeZone(now.getTimeZone());
        guideDate.setTimeZone(now.getTimeZone());
        GuideTimeline.clockChanged();
        guideTimes.invalidate();
        guideList.invalidateViews();
        writePrimeTimes();
        refreshSettingsRows();
    }

    /** The open search box of Search & browse and of the Guide: the filters' icons share its row. */
    private static final int SEARCH_DP = 230;

    private void buildGuide() {
        guideClock = clockFormat();
        guideDate = menuFormat("EEEdMMM");
        guidePage = vbox();
        guidePage.setPadding(dp(40), dp(PREVIEW_TOP), dp(PREVIEW_RIGHT), dp(10));
        guidePage.setVisibility(View.GONE);

        LinearLayout top = new LinearLayout(this);
        top.setBaselineAligned(false); // else the column is measured twice more, first as wide as the description on one line
        LinearLayout info = vbox();
        String searchHint = I18n.t("Program or channel…");
        guidePill = new SearchPill(SEARCH_DP, searchHint, searchHint, this::focusGuideSearch, this::guideSearchDone);
        guidePill.onTyped(this::guideShowing, () -> 300, this::searchGuide);
        guidePill.show(true);
        guideFilters = browseChipRow(guidePill.chips);
        ((ChipRow) guideFilters).lead = guidePill.chip;
        setChipRowVisible(guideFilters, true);
        info.addView(titled(pageTitle("📅  " + I18n.t("Guide")), guideCount = countText()));
        info.addView(guidePill.row);
        guideCountry = statePrefs.getString("guideCountry", null);
        guideCategory = statePrefs.getString("guideCategory", null);
        // The program's title with its hours at the right (owner, 2026-12-30: "look better if the time info was in the top-right?"), then
        // in one quiet line its channel's country and category with how long is left under the hours, then what it is about (owner, 2026-12-30: "eye pleasing and not a bunch of
        // junk jammed in a box"). The channel's name is in its row ("remove the channel name for extra room").
        guideDetails = vbox();
        guideDetails.setPadding(dp(16), dp(8), dp(16), dp(8)); // "proper padding around the box" (the same night)
        guideDetails.setBackground(barred(round(PANEL, PANEL2, dp(1))));
        guideTop = new TimedLine(text(HEADING_SP, TEXT, true));
        guideProgram = guideTop.title;
        guideWhen = guideTop.when;
        guideDetails.addView(guideTop.box, new LinearLayout.LayoutParams(MATCH, WRAP));
        guideLine = new TimedLine(text(HINT_SP, MUTED, false));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(MATCH, WRAP);
        guideDetails.addView(guideLine.box, glp);
        // How often and how long the highlighted channel was watched, as under the preview (owner, 2026-12-18). No
        // line at all for one never watched: the description has that room then.
        guideWatched = marquee(text(HINT_SP, MUTED, false), true);
        guideWatched.setVisibility(View.GONE);
        guideDetails.addView(guideWatched);
        // The description has the rest: whole lines, and one with more of them moves up through them as under the preview.
        // What one reads here is larger than the quiet line over it (owner, 2026-12-30: "review the placing and the font sizes").
        guideDescription = text(NOTE_SP, TEXT, false);
        guideDescription.setIncludeFontPadding(false);
        guideDescription.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (!guideDescriptionUnfitted) return;
            guideDescriptionUnfitted = false;
            v.post(this::fitGuideDescription);
        });
        FrameLayout room = new FrameLayout(this);
        room.addView(guideDescription, new FrameLayout.LayoutParams(MATCH, WRAP));
        room.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (b - t != ob - ot) v.post(this::fitGuideDescription);
        });
        LinearLayout.LayoutParams roomLp = new LinearLayout.LayoutParams(MATCH, 0, 1);
        roomLp.topMargin = dp(6);
        guideDetails.addView(room, roomLp);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(MATCH, 0, 1);
        dlp.topMargin = dp(5);
        info.addView(guideDetails, dlp);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, MATCH, 1);
        ilp.rightMargin = dp(24);
        top.addView(info, ilp);
        guideSlot = new View(this);
        top.addView(guideSlot, new LinearLayout.LayoutParams(dp(PREVIEW_W), dp(PREVIEW_H))); // the browse screen's size
        guideSlot.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (guideShowing() && !fullscreen) v.post(this::layoutPlayer);
        });
        // A little lower than the preview, towards its frame's edge: the panel has room around its words then, and five rows still fit.
        guidePage.addView(top, new LinearLayout.LayoutParams(MATCH, dp(PREVIEW_H + 6)));

        LinearLayout times = new LinearLayout(this);
        times.setGravity(Gravity.CENTER_VERTICAL);
        guideDay = text(HINT_SP, MUTED, true);
        times.addView(guideDay, new LinearLayout.LayoutParams(dp(GUIDE_NAMES + 6), WRAP));
        guideTimes = new GuideTimeline(this, true, guideClock);
        times.addView(guideTimes, new LinearLayout.LayoutParams(0, dp(24), 1)); // down to the first row, so the line for now has no gap there
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(MATCH, WRAP);
        tlp.topMargin = dp(4);
        guidePage.addView(times, tlp);

        FrameLayout rows = new FrameLayout(this);
        guideList = list();
        guideList.setPadding(0, 0, 0, 0);
        guideList.setSelector(new ColorDrawable(Color.TRANSPARENT)); // the program has the highlight, not the row
        int between = guideList.getDividerHeight();
        guideList.setDivider(new ColorDrawable(Color.TRANSPARENT) { // the line for now goes on between the rows
            @Override public void draw(android.graphics.Canvas c) {
                guideTimes.drawNowBetween(c, guideTimes.getLeft(), getBounds().top, getBounds().bottom);
            }
        });
        guideList.setDividerHeight(between);
        guideList.setChoiceMode(ListView.CHOICE_MODE_NONE);
        guideList.setAdapter(guideAdapter);
        guideList.setOnItemClickListener((parent, view, position, id) -> playFromGuide(position));
        guideList.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                updateGuideCount();
                if (aimAtFound()) refreshGuide(); // after a jump by letter: ▲ ▼ have done so already
                else showGuideDetails();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { showGuideDetails(); }
        });
        rows.addView(guideList, new FrameLayout.LayoutParams(MATCH, MATCH, Gravity.TOP));
        // As many whole rows as fit, so the bottom one is never cut off; what's left stays empty below them.
        rows.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int step = guideRowStep(), whole = Math.max(step, (b - t + guideList.getDividerHeight()) / step * step - guideList.getDividerHeight());
            if (guideList.getLayoutParams().height != whole) {
                guideList.getLayoutParams().height = whole;
                v.post(guideList::requestLayout);
            }
        });
        guideEmpty = text(ROW_SP, MUTED, false);
        guideEmpty.setGravity(Gravity.CENTER);
        rows.addView(guideEmpty, new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER));
        guideList.setEmptyView(guideEmpty);
        guidePage.addView(rows, new LinearLayout.LayoutParams(MATCH, 0, 1));

        guideKeys = text(HINT_SP, MUTED, false);
        guideKeys.setLineSpacing(dp(2), 1f); // see fitGuide
        showGuideKeys(null);
        guidePage.addView(guideKeys, keysBox(guideKeys, 4, 0));
        noteClearOf(guideKeys);
        guideKeys.setPadding(dp(KEYS_SIDE), dp(5), dp(KEYS_SIDE), dp(5));
        // Beside the folded menu and under the open one, as the lists, Stats and Settings are (owner, 2026-12-18). The
        // preview keeps its place: it is at the right.
        root.addView(guidePage, root.indexOfChild(menuLayer), besideTheRail());
    }

    /**
     * ▲ ▼ in the Guide: the next row, scrolling a whole row at a time, so no row is ever cut off (the list's own
     * scrolling leaves a sliver of the row beyond in view).
     */
    private void moveGuideRow(int dir) {
        int at = guideList.getSelectedItemPosition(), next = at + dir;
        if (at < 0 || next < 0 || next >= guideAdapter.getCount()) return;
        View row = guideList.getSelectedView();
        int top = (row != null ? row.getTop() : 0) + dir * guideRowStep();
        guideList.setSelectionFromTop(next, Math.max(0, Math.min(top, guideList.getHeight() - dp(guideRowDp))));
        if (aimAtFound()) refreshGuide();
    }

    /**
     * The room for the keys, once for as long as the screen is there: one line, or two where a language needs them, the
     * same whatever has the highlight, so the rows never move.
     */
    private void fitGuide() {
        if (guideRowDp != 0) return;
        int room = getResources().getDisplayMetrics().widthPixels - dp(RAIL_DP) - guidePage.getPaddingLeft() - guidePage.getPaddingRight() - 2 * dp(KEYS_SIDE);
        boolean oneLine = android.text.Layout.getDesiredWidth(KeyHints.needed(guideRowKeys(true)), guideKeys.getPaint()) <= room;
        guideKeys.setLines(oneLine ? 1 : 2);
        guideRowDp = oneLine ? GUIDE_ROW : GUIDE_ROW_LOW;
    }

    /** From one Guide row to the next, in pixels. */
    private int guideRowStep() {
        return dp(guideRowDp) + guideList.getDividerHeight();
    }

    private View guideRow() {
        GuideHolder h = new GuideHolder();
        LinearLayout row = hbox();
        row.setLayoutParams(new android.widget.AbsListView.LayoutParams(MATCH, dp(guideRowDp)));
        LinearLayout channel = hbox();
        // One card, its start filled by the logo's tile: black in a light grey outline, also while a program of its row has the
        // highlight (owner, 2026-12-30: the names were "in a sea of black"; deep blue, then lit with the program, for some hours each). The page is black already, so only the outline is
        // drawn, over the logo too, and nothing lies under the logo.
        float round = dp(GuideDrawing.CARD_RADIUS);
        h.logo = rowLogo();
        h.logo.setPadding(dp(8), dp(8), dp(8), dp(8));
        ((GradientDrawable) h.logo.getBackground()).setCornerRadii(new float[]{round, round, 0, 0, 0, 0, round, round});
        channel.addView(h.logo, new LinearLayout.LayoutParams(dp(60), MATCH));
        LinearLayout names = vbox();
        names.setGravity(Gravity.CENTER_VERTICAL);
        names.setPadding(dp(8), 0, dp(3), 0);
        channel.setForeground(round(Color.TRANSPARENT, Palette.GUIDE_EDGE, dp(1), GuideDrawing.CARD_RADIUS));
        h.name = marquee(text(NOTE_SP, TEXT, true), false);
        h.meta = marquee(text(SUB_SP, MUTED, false), false);
        names.addView(h.name);
        names.addView(h.meta);
        channel.addView(names, new LinearLayout.LayoutParams(0, MATCH, 1));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(GUIDE_NAMES + 2), MATCH);
        clp.rightMargin = dp(4);
        row.addView(channel, clp);
        h.programs = new GuideTimeline(this, false, guideClock);
        row.addView(h.programs, new LinearLayout.LayoutParams(0, MATCH, 1));
        row.setTag(h);
        return row;
    }

    /**
     * What is being updated is said clear of the keys: above them in the Guide, Settings, Stats and a long list, where they are along
     * the bottom, and beside a list left of the column that has them. Guides being downloaded aren't announced: the
     * Guide's own rows say so.
     */
    private void placeBusyNote() {
        if (rightPane == null || busy.getVisibility() == View.GONE) return; // still being built; it is placed when it shows
        TextView keys = longListShowing() ? listPickerHint : guideShowing() ? guideKeys : settingsShowing() ? settingsKeys : statsShowing() ? statsKeys : null;
        float up = 0, aside = 0;
        if (fullscreen) {
            View bar = barBelow();
            if (bar != null) up = Math.max(0, bar.getHeight() - bar.getPaddingTop());
        } else if (up(listPickerOverlay) && !longListShowing()) { // under a pop-up where there is room, else over its keys
            View card = (View) listPickerHint.getParent();
            if (root.getHeight() - topInRoot(card) - card.getHeight() < busy.getHeight() + dp(20) && listPickerHint.getHeight() > 0) {
                up = root.getHeight() - topInRoot(listPickerHint) - dp(8);
            }
        } else if (keys != null && keys.getHeight() > 0 && keys.getVisibility() != View.GONE) {
            up = root.getHeight() - topInRoot(keys) - dp(8);
        } else if (keys == null && !globeShowing() && rightPane.getWidth() > 0) {
            aside = Math.max(0, busy.getRight() + dp(8) - (rightPane.getLeft() + ((View) rightPane.getParent()).getLeft()));
        }
        root.getWindowVisibleDisplayFrame(seen);
        if (seen.height() > 0) up = Math.max(up, root.getHeight() - seen.bottom); // over the keyboard
        busy.setTranslationY(-up);
        busy.setTranslationX(-aside);
    }

    private final Rect seen = new Rect();

    /** Keys along the bottom of a page: the note goes along when they move or take another line. */
    private void noteClearOf(View keys) {
        keys.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> placeBusyNote());
    }

    private int topInRoot(View v) {
        int[] at = new int[2], from = new int[2];
        v.getLocationInWindow(at);
        root.getLocationInWindow(from);
        return at[1] - from[1];
    }

    private void showGuide() {
        if (!guideShowing()) closePage(); // one page beside the menu at a time
        guideOk.reset();
        int row = guideList.getSelectedItemPosition();
        // Back from full screen on the same channel: the same row, program and scroll position.
        boolean same = guideReturn && current() != null && row >= 0 && row < guideChannels.size()
                && guideChannels.get(row).key().equals(current().key());
        if (!same) guideFromNow();
        // However it was opened, BACK goes to the menu, never straight out of WorldTV; back from full screen, as it was.
        guideReturn = false;
        guideToList = true;
        fitGuide();
        guidePage.setVisibility(View.VISIBLE);
        // Until its rows are there the filters have the highlight, not the menu or the list under it. Before that list
        // is hidden, which would send the highlight to the Guide's search and open it (audit of 2026-12-29).
        if (getCurrentFocus() == null || menuHasFocus() || isInside(getCurrentFocus(), midPane)) {
            fillGuideFilters();
            focusGuideFilters();
        }
        markMenu();
        placeBusyNote();
        coverBrowse(); // this page is see-through, for the picture in its corner: not over the browse screen
        if (guide.hasIndex()) guide.loadIndex(() -> postUi(() -> {
            if (guideShowing() && !stopped) fillGuide();
        }), e -> { });
        if (!same) guideChannels = new ArrayList<>(); // the highlight starts on what's playing
        fillGuide();
        layoutPlayer();
        scheduleGuideTick();
    }

    private void hideGuide() {
        closeGuide();
        focusLeft();
    }

    /** Closes the Guide for another place: the list under it is what the menu is about again. */
    private void closeGuide() {
        ui.removeCallbacks(guideTick);
        ui.removeCallbacks(guideFill);
        guideFills.cancel();
        guidePage.setVisibility(View.GONE);
        // Showing it again builds these anew: thousands of channels need not stay meanwhile.
        guideRefs.clear();
        guide.forgetChannels();
        guideAll.clear();
        guideBuiltFrom = null;
        guideBuiltIndex = null;
        guideBuiltScheduleReset = -1;
        guideNextFileCursor[0] = 0;
        guideChannels = new ArrayList<>(); // not emptied: a pane may be playing from it
        guideFollowed = null;
        pageFilterAt = -1;
        updateGuideCount(); // none until it is listed anew
        guideAdapter.notifyDataSetChanged();
        placeBusyNote();
        coverBrowse();
        layoutPlayer();
        checkPlayingRow();
        refreshVisibleChannelRows(channelList, shownCountries, shown, ROW_PLAYING | ROW_GROUP | ROW_META, null);
        markMenu();
    }

    /** Chosen stream/ref for one Guide channel and the first unchecked ref encountered while evaluating it. */
    private static final class GuidePick {
        final int stream;
        final Guide.Ref ref, nextCheck;

        GuidePick(int stream, Guide.Ref ref, Guide.Ref nextCheck) {
            this.stream = stream;
            this.ref = ref;
            this.nextCheck = nextCheck;
        }
    }

    /**
     * Picks one stream/guide ref for a channel: its first stream with a confirmed guide that didn't fail last time.
     * Shared by full {@link #fillGuide()} and incremental {@link #onGuideDataArrived()}.
     */
    private GuidePick pickGuideRow(Channel c, long now, boolean hideFailed, Channel playing) {
        List<Guide.Ref> refs = guide.refs(c.id);
        int stream = -1;
        Guide.Ref streamRef = null, next = null;
        for (int i = 0; i < c.sources.size(); i++) {
            boolean failing = stats.oneOfSeveralFailing(c, i);
            if (failing && (streamRef != null || hideFailed && !(playing != null && c.key().equals(playing.key())))) continue;
            String feed = c.sources.get(i).feed;
            String want = feed != null ? feed : "";
            if (next == null) next = guide.toCheck(refs, want, now);
            Guide.Ref ref = guide.showing(refs, want, now);
            if (ref == null) continue;
            stream = i;
            streamRef = ref;
            if (!failing) break;
        }
        return new GuidePick(stream, streamRef, next);
    }

    private static boolean sameGuideStream(Channel row, Channel base, int stream) {
        if (base.sources.size() <= 1) return row == base;
        return row.groupStreamUrl() != null && row.groupStreamUrl().equals(base.sources.get(stream).url);
    }

    /**
     * Scans forward from {@code cursor[0]} for the next unchecked guide file needed by any channel.
     * Returns a higher-priority needed file without advancing past {@code file}, so fallback files are never skipped.
     */
    static String nextGuideFile(Guide guide, List<Channel> all, int[] cursor,
                                java.util.function.Function<Channel, Guide.Ref> nextCheckOf, long now) {
        List<String> files = guide.filesFor(all);
        while (cursor[0] < files.size()) {
            String file = files.get(cursor[0]);
            if (guide.fileNeedsCheck(file, now)) {
                for (Channel c : guide.channelsInFile(all, file)) {
                    Guide.Ref needed = nextCheckOf.apply(c);
                    if (needed != null) return needed.file;
                }
            }
            cursor[0]++;
        }
        return null;
    }

    private String guideEmptyMessage() {
        return I18n.t(checkingGuides ? "Loading the guide…" : guideFiltered() ? "No channels match these filters" : "No channels with a guide right now.");
    }

    /** What the Guide is searched for, as {@link Channel#norm} writes it; empty for nothing. */
    private String guideQuery() {
        return Channel.norm(guidePill.text());
    }

    /** Whether the search has found the channel: by its name, or by a program of its that isn't over. */
    private boolean guideFinds(Channel c, String query, long now) {
        return query.isEmpty() || c.searchName().contains(query) || guide.find(guideRefs.get(c), query, now) != null;
    }

    /** The row {@link #aimAtFound} last went by, so moving along its programs isn't undone. */
    private String guideAimed;

    /** The Guide starts from now again. */
    private void guideFromNow() {
        guideCursor = guideFrom = 0;
        guideAimed = null;
    }

    /**
     * While searching, coming to a row goes to the program found there, which can be hours ahead; to what's on now for
     * a channel found by its name. @return whether the time highlighted changed, so that the rows are to be drawn again
     */
    private boolean aimAtFound() {
        String query = guideQuery();
        Channel c = query.isEmpty() ? null : guideChannel();
        if (c == null || c.key().equals(guideAimed)) return false;
        guideAimed = c.key();
        long now = System.currentTimeMillis();
        Guide.Program found = c.searchName().contains(query) ? null : guide.find(guideRefs.get(c), query, now);
        long to = found == null ? now : Math.max(now, found.start);
        if (to == guideCursor || to == now && guideCursor <= now) return false;
        guideCursor = to;
        return true;
    }

    /** What the Guide was last listed for, so the same search isn't made again, nor the highlight moved by it. */
    private String guideListedFor = "";

    /** Lists what the search finds, if that isn't listed already. */
    private void searchGuide() {
        guidePill.cancel();
        if (!guideQuery().equals(guideListedFor)) listGuide();
    }

    /** OK on the Guide's 🔍, or the remote's Search key there. */
    private void focusGuideSearch() {
        guideToList = false; // rows that arrive now leave the highlight in the box
        guidePill.type(old -> searchGuide());
    }

    /** ✓ on the keyboard: the highlight goes to what was found, also when it arrives later. */
    private void guideSearchDone() {
        hideKeyboard();
        searchGuide();
        if (!guideChannels.isEmpty()) guideList.requestFocus();
        else guideToList = checkingGuides;
    }

    private boolean matchesGuide(Channel c, boolean hideGeo, boolean hideFailed, boolean language, String lang,
                                 boolean prime, java.util.function.Predicate<Channel> also, String country, String category) {
        if (!passesFilters(c, hideGeo, hideFailed, language, lang, prime, also, null)) return false;
        return (country == null || country.equals(c.country)) && inCategory(c, category);
    }

    /** Verify one file at a time. Rows and all the filters share the confirmed set. */
    private void fillGuide() {
        TvRepository.Data d = tv.data();
        if (d == null || !guide.hasIndex()) { // else listGuide() says, and refreshGuide() places the time line
            UiWrites.setIfChanged(guideEmpty, I18n.t("Loading the guide…"));
            if (guideShowing()) placeGuideWindow(); // the time line shows now meanwhile, not 1970's
        }
        if (d == null) return; // filled when the channel list is ready
        if (!guide.hasIndex()) {
            retryGuideIndex = Long.MAX_VALUE; // on its way
            guide.loadIndex(() -> postUi(() -> {
                if (guideShowing()) fillGuide();
            }), e -> postUi(() -> {
                Diagnostics.log("The guide index couldn't be loaded: " + e);
                retryGuideIndex = SystemClock.elapsedRealtime() + 60_000;
                UiWrites.setIfChanged(guideEmpty, I18n.t("Couldn't load this list.\nCheck the internet connection and try again."));
            }));
            return;
        }
        long now = System.currentTimeMillis();
        Guide.Ref next = null;
        guideRefs.clear();
        guideAll.clear();
        guide.clearArrivedFiles();
        boolean hideFailed = on("hideFailed", false);
        Channel playing = current();
        guideFillCount++;
        guideFilledChanges = stats.hiddenChanges();
        guideFilledPlaying = playing;
        guideBuiltFrom = d.all;
        guideBuiltIndex = guide.indexToken();
        guideBuiltScheduleReset = guide.scheduleReset();
        guideBuiltHideFailed = hideFailed;
        guideNextFileCursor[0] = 0;
        for (Channel c : guide.withGuides(d.all)) {
            GuidePick pick = pickGuideRow(c, now, hideFailed, playing);
            if (next == null && pick.nextCheck != null) next = pick.nextCheck;
            if (pick.ref == null) continue;
            Channel row = c.sources.size() > 1 ? c.withStream(c.sources.get(pick.stream).url) : c;
            guideRefs.put(row, pick.ref);
            guideAll.put(c.key(), row);
        }
        checkingGuides = next != null;
        if (checkingGuides && guideShowing() && !stopped) guide.programs(next, guideLoaded);
        listGuide();
        if (guidePicker != null) updateGuidePicker();
    }

    /**
     * Processes arriving guide files incrementally instead of rebuilding {@link #guideAll} from scratch.
     * Falls back to {@link #fillGuide()} if the catalog, index, reset generation or hide-failed inputs changed.
     */
    private void onGuideDataArrived() {
        TvRepository.Data d = tv.data();
        boolean hideFailed = on("hideFailed", false);
        if (d == null || !guide.hasIndex()
                || guideBuiltFrom != d.all
                || guideBuiltIndex != guide.indexToken()
                || guideBuiltScheduleReset != guide.scheduleReset()
                || guideBuiltHideFailed != hideFailed
                || guideNeedsFill()) {
            fillGuide();
            return;
        }
        java.util.Set<String> arrived = guide.drainArrivedFiles();
        if (arrived.isEmpty()) return;
        long now = System.currentTimeMillis();
        Channel playing = current();
        boolean hideGeo = on("hideGeo", false);
        String lang = broadcastLang();
        boolean language = !"any".equals(lang), prime = primeOnly();
        java.util.function.Predicate<Channel> also = tvTest(tv.data(), addedOnly(false), quality());
        String query = guideQuery();
        java.util.function.Predicate<Channel> passes = c -> matchesGuide(c, hideGeo, hideFailed, language, lang, prime, also, guideCountry, guideCategory)
                && guideFinds(c, query, now);
        java.util.LinkedHashSet<Channel> affected = new java.util.LinkedHashSet<>();
        for (String file : arrived) affected.addAll(guide.channelsInFile(d.all, file));
        boolean rowsChanged = false, visibleFilterAffected = false;
        for (Channel c : affected) {
            GuidePick pick = pickGuideRow(c, now, hideFailed, playing);
            Channel existing = guideAll.get(c.key());
            if (pick.ref == null) {
                if (existing != null) {
                    guideAll.remove(c.key());
                    guideRefs.remove(existing);
                    rowsChanged = true;
                    if (passes.test(existing)) {
                        visibleFilterAffected = true;
                    }
                }
                continue;
            }
            if (existing != null && sameGuideStream(existing, c, pick.stream)) {
                if (guideRefs.get(existing) != pick.ref) {
                    guideRefs.put(existing, pick.ref);
                    rowsChanged = true;
                    if (passes.test(existing)) {
                        visibleFilterAffected = true;
                    }
                }
                continue;
            }
            Channel row = c.sources.size() > 1 ? c.withStream(c.sources.get(pick.stream).url) : c;
            if (existing != null) guideRefs.remove(existing);
            guideAll.put(c.key(), row);
            guideRefs.put(row, pick.ref);
            rowsChanged = true;
            if (passes.test(row)
                    || existing != null && passes.test(existing)) {
                visibleFilterAffected = true;
            }
        }
        // Its programs may be what is searched for, or no longer be.
        if (!query.isEmpty() && !visibleFilterAffected) {
            java.util.Set<String> listed = new java.util.HashSet<>();
            for (Channel c : guideChannels) listed.add(c.key());
            for (Channel c : affected) {
                Channel row = guideAll.get(c.key());
                if (listed.contains(c.key()) != (row != null && passes.test(row))) {
                    visibleFilterAffected = true;
                    break;
                }
            }
        }
        checkNextGuideFile(d, now, hideFailed, playing);
        if (visibleFilterAffected) {
            listGuide();
        } else {
            boolean visibleTimelineArrived = false;
            for (int i = 0, n = guideList.getChildCount(); i < n; i++) {
                Object tag = guideList.getChildAt(i).getTag();
                if (tag instanceof GuideHolder) {
                    Guide.Ref ref = ((GuideHolder) tag).ref;
                    if (ref != null && arrived.contains(ref.file)) {
                        visibleTimelineArrived = true;
                        break;
                    }
                }
            }
            if (visibleTimelineArrived) refreshGuide();
        }
        if (!checkingGuides) guideToList = false; // nothing more is on its way
        if (rowsChanged && guidePicker != null) updateGuidePicker();
    }

    /** Asks for the next guide file the Guide's channels need checked, from {@link #guideNextFileCursor} on. */
    private void checkNextGuideFile(TvRepository.Data d, long now, boolean hideFailed, Channel playing) {
        boolean wasChecking = checkingGuides;
        String nextFile = nextGuideFile(guide, d.all, guideNextFileCursor,
                ch -> pickGuideRow(ch, now, hideFailed, playing).nextCheck, now);
        checkingGuides = nextFile != null;
        if (checkingGuides && guideShowing() && !stopped) guide.requestFile(nextFile, guideLoaded);
        if (wasChecking != checkingGuides) UiWrites.setIfChanged(guideEmpty, guideEmptyMessage());
    }

    private boolean guideFiltered() {
        return guideCountry != null || guideCategory != null || !broadcastLang().equals("any") || toggled(false) || !guideQuery().isEmpty();
    }

    /** Streams Guide channels matching the search and country/category/language without allocating temporary filtered lists. */
    private void forEachGuideMatching(String country, String category, String lang, java.util.function.Consumer<Channel> action) {
        forEachGuideMatching(country, category, lang, quality(), action);
    }

    /** The same with another quality than the one chosen (null: any), for the list of qualities. */
    private void forEachGuideMatching(String country, String category, String lang, String quality, java.util.function.Consumer<Channel> action) {
        boolean hideGeo = on("hideGeo", false);
        boolean hideFailed = on("hideFailed", false);
        boolean language = !"any".equals(lang), prime = primeOnly();
        java.util.function.Predicate<Channel> also = tvTest(tv.data(), addedOnly(false), quality);
        String query = guideQuery();
        long now = System.currentTimeMillis();
        for (Channel c : guideAll.values()) {
            if (matchesGuide(c, hideGeo, hideFailed, language, lang, prime, also, country, category) && guideFinds(c, query, now)) action.accept(c);
        }
    }

    /** The Guide's channels in a country and category (null = all), with the other filters as given. */
    private List<Channel> guideMatching(String country, String category, String lang) {
        List<Channel> out = new ArrayList<>();
        forEachGuideMatching(country, category, lang, out::add);
        return out;
    }

    /**
     * Finds where the Guide's highlight should land in {@code list}: the same channel, or the next channel from
     * {@code before} that is still listed (or what's playing when {@code before} was empty). Avoids O(N^2) scans.
     */
    static int preserveGuideSelection(List<Channel> before, int row, List<Channel> list, Channel playing) {
        if (list == null || list.isEmpty()) return -1;
        if (before == null || before.isEmpty()) return indexOf(list, playing);
        int start = Math.max(0, row);
        if (start >= before.size()) return -1;
        String wanted = before.get(start).key();
        if (start < list.size() && list.get(start).key().equals(wanted)) return start;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).key().equals(wanted)) return i;
        }
        if (start + 1 >= before.size()) return -1;
        Map<String, Integer> positions = new HashMap<>(list.size() * 2);
        for (int i = 0; i < list.size(); i++) positions.putIfAbsent(list.get(i).key(), i);
        for (int i = start + 1; i < before.size(); i++) {
            Integer found = positions.get(before.get(i).key());
            if (found != null) return found;
        }
        return -1;
    }

    /** Lists what the filters leave. The highlight stays on its channel, or the next one that is still listed. */
    private void listGuide() {
        String query = guideQuery();
        boolean searched = !query.equals(guideListedFor); // a new search starts from its first row; none, from now
        if (searched) guideFromNow();
        guideListedFor = query;
        List<Channel> list = guideMatching(guideCountry, guideCategory, broadcastLang()), before = guideChannels;
        I18n.sortByName(list);
        int row = guideList.getSelectedItemPosition();
        View line = guideList.getSelectedView();
        int top = line != null ? line.getTop() : 0;
        int at = searched && !query.isEmpty() ? 0 : preserveGuideSelection(before, row, list, current());
        if (at <= 0) top = 0;
        else if (before.isEmpty() || top < guideRowStep()) top = guideRowStep(); // with the one before in view
        guideChannels = list;
        // What plays from the Guide changes channel through what it lists now, also after a search that found nothing.
        if (!before.isEmpty()) guideFollowed = before;
        if (!list.isEmpty() && guideFollowed != null) {
            follow(guideFollowed, list);
            guideFollowed = null;
        }
        if (playingFrom(list)) notePrimeList(list, true);
        UiWrites.setIfChanged(guideEmpty, guideEmptyMessage());
        guideAdapter.notifyDataSetChanged();
        guideList.setSelectionFromTop(Math.max(0, at), top);
        updateGuideCount();
        fillGuideFilters();
        boolean onFilters = isInside(getCurrentFocus(), guidePill.row);
        if (!anyOverlayOverGuide() && (guideToList || !onFilters && !menuHasFocus())) {
            if (list.isEmpty()) {
                if (!onFilters) focusGuideFilters(); // an empty list can't have the highlight
            }
            else guideList.requestFocus();
        }
        if (!list.isEmpty() || !checkingGuides) guideToList = false;
        View f = getCurrentFocus();
        if (isInside(f, guidePage)) showGuideKeys(f); // with rows to go to, or none
        aimAtFound();
        refreshGuide();
    }

    private void applyGuideAhead() {
        try {
            guide.ahead(Integer.parseInt(setting("guideHours", String.valueOf(Guide.DEFAULT_AHEAD_HOURS))));
        } catch (NumberFormatException ignored) { // a damaged backup
        }
        if (guideShowing()) fillGuide();
    }

    private void fillGuideFilters() {
        TvRepository.Data d = tv.data();
        String lang = broadcastLang();
        String country = guideCountry == null || d == null ? null : browseCountryLabel(d, guideCountry);
        String category = guideCategory == null ? null : categoryLabel(guideCategory);
        // Built again only when what they show changes (filterChips), not each time a file arrives.
        filterChips(guideFilters, country, guideCountry != null,
                this::showGuideCountries, category, this::showGuideCategories,
                lang, this::showGuideLanguages, this::showGuideQualities, !guideFiltered() ? null : () -> {
                    guidePill.set("");
                    setGuideFilters(null, null);
                    // The language and the filters that are on or off are every page's: only when one of them was
                    // set do the other pages list again. The Guide's own leave them as they are.
                    boolean shared = toggled(false) || !broadcastLang().equals("any");
                    clearToggles(false);
                    if (shared) setBroadcastLanguage("any"); // lists the Guide again
                    else listGuide();
                }, null, null);
    }

    private void setGuideFilters(String country, String category) {
        guideCountry = country;
        guideCategory = category;
        statePrefs.edit().putString("guideCountry", country).putString("guideCategory", category).apply();
    }

    /** Keep focus on the same choice as new schedules add countries, categories or languages; skip if unchanged. */
    private void updateGuidePicker() {
        List<String[]> items = guidePicker.get();
        if (samePickerItems(listPickerItems, items)) return;
        int pos = listPickerList.getSelectedItemPosition();
        String key = pos >= 0 && pos < listPickerItems.size() ? listPickerItems.get(pos)[0] : null;
        View row = listPickerList.getSelectedView();
        int top = row == null ? 0 : row.getTop();
        listPickerItems.clear();
        listPickerItems.addAll(items);
        listPickerFixed = lettersFrom(items, guidePickerFixed);
        showListPickerKeys(listPickerFixed >= 0, null, !longListShowing());
        listPickerAdapter.notifyDataSetChanged();
        for (int i = 0; i < items.size(); i++) if (items.get(i)[0].equals(key)) {
            listPickerList.setSelectionFromTop(i, top);
            break;
        }
    }

    private static boolean samePickerItems(List<String[]> a, List<String[]> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            String[] x = a.get(i), y = b.get(i);
            if (x.length != y.length) return false;
            for (int j = 0; j < x.length; j++) if (!java.util.Objects.equals(x[j], y[j])) return false;
        }
        return true;
    }

    private int guidePickerFixed;

    private List<String[]> guideCountries() {
        return countedCountries(each -> forEachGuideMatching(null, guideCategory, broadcastLang(), each), guideCountry);
    }

    /**
     * {value, label, name}: All countries, then each country with how many of {@code matching} it has. Countries
     * without any are left out, as in the category and language lists; the one chosen stays, with 0.
     */
    static List<String[]> countryItems(TvRepository.Data d, List<Channel> matching, String now) {
        Map<String, Integer> counts = new HashMap<>();
        for (Channel c : matching) counts.merge(c.country, 1, Integer::sum);
        return countryItems(d, counts, matching.size(), now);
    }

    private static List<String[]> countryItems(TvRepository.Data d, Map<String, Integer> counts, int total, String now) {
        List<String[]> items = new ArrayList<>();
        items.add(new String[]{"*", allCountries(), "", String.valueOf(total)});
        for (Group g : d.countries) {
            Integer n = counts.get(g.id);
            if (n != null || g.id.equals(now)) items.add(new String[]{g.id, g.label, g.name(), String.valueOf(n == null ? 0 : n)});
        }
        return items;
    }

    private void showGuideCountries(View chip) {
        if (tv.data() == null) return;
        showCountryPicker(guideCountries(), guideCountry, val -> {
            setGuideFilters(val.equals("*") ? null : val, guideCategory);
            listGuide();
        }, chip);
        guidePicker = () -> {
            List<String[]> items = guideCountries();
            withDeviceCountry(items, deviceCountry());
            guidePickerFixed = countriesFrom(items); // the TV's own can come with a schedule that arrives
            return items;
        };
    }

    private List<String[]> guideCategories() {
        BrowseResult found = new BrowseResult();
        forEachGuideMatching(guideCountry, null, broadcastLang(), c -> countCategories(found, c));
        return categoryItems(found, guideCategory); // the one chosen stays, with 0, as a country does
    }

    private void showGuideCategories(View chip) {
        showFilterPicker("🏷  " + I18n.t("Category"), guideCategories(), 1, guideCategory == null ? "*" : guideCategory, val -> {
            setGuideFilters(guideCountry, val.equals("*") ? null : val);
            listGuide();
        }, chip);
        guidePicker = this::guideCategories;
        guidePickerFixed = 1;
    }

    private List<String[]> guideLanguages() {
        int[] total = {0};
        Map<String, Integer> counts = languageCounts(each -> forEachGuideMatching(guideCountry, guideCategory, "any", each), total, null); // the Guide keeps nothing
        List<String[]> items = languageItems(counts, total[0], true, "any");
        guidePickerFixed = 3;
        for (int i = 2; i >= 1; i--) {
            String lang = resolveBroadcastLang(items.get(i)[0]);
            boolean found = lang.isEmpty() || "any".equals(lang)
                    ? total[0] > 0
                    : counts.containsKey(lang.toLowerCase(Locale.ROOT));
            if (!found) {
                items.remove(i);
                guidePickerFixed--;
            }
        }
        return items;
    }

    private void showGuideLanguages(View chip) {
        String value = setting("broadcastLang", "any");
        List<String[]> items = guideLanguages();
        showFilterPicker("🗣  " + I18n.t("Broadcast language"), items, guidePickerFixed, value, val -> {
            if (!val.equals(value)) setBroadcastLanguage(val);
        }, chip);
        guidePicker = this::guideLanguages;
    }

    private void showGuideQualities(View chip) {
        Channels others = each -> forEachGuideMatching(guideCountry, guideCategory, broadcastLang(), null, each);
        showQualities(chip, others, false);
        guidePicker = () -> {
            List<String[]> items = qualityItems(others, quality());
            guidePickerFixed = items.size();
            return items;
        };
    }

    private TextView guideKeys;

    /** The Guide's keys: of its list, or of the filters over it while one has the highlight. */
    private void showGuideKeys(View f) {
        List<String> h = new ArrayList<>();
        if (menuKeys(f, h)) { // the menu open over the Guide
            showKeysBeside(guideKeys, KeyHints.row(h.toArray(new String[0])), true);
            return;
        }
        if (f != null && isInside(f, guidePill.row)) {
            showKeysBeside(guideKeys, KeyHints.row(), false);
            return;
        }
        hintsForProgram = onPlayingProgram();
        showKeysBeside(guideKeys, KeyHints.row(guideRowKeys(hintsForProgram)), false);
    }

    /** Whether the Guide's keys are those of the program that plays: they change only between it and the others. */
    private boolean hintsForProgram;

    /** The Guide's keys anew if the highlight, or what plays, came to or left the program playing in the preview. */
    private void checkGuideKeys() {
        if (guideShowing() && guideList.hasFocus() && onPlayingProgram() != hintsForProgram) showGuideKeys(guideList);
    }

    /** Whether the Guide's highlighted program is the one on now that plays in the preview, where OK opens full screen (resumePreview). */
    private boolean onPlayingProgram() {
        int row = guideList.getSelectedItemPosition();
        Channel c = guideChannel();
        if (c == null || !okOpensFull(c)) return false;
        Guide.Program p = Guide.now(guidePrograms(row), guideCursor);
        return (p == null ? guideCursor : p.start) <= System.currentTimeMillis();
    }

    /** The keys while a row of the Guide has the highlight; with the one for full screen on the program that plays (owner, 2026-12-30). */
    private static String[] guideRowKeys(boolean playing) {
        // Only what one wouldn't guess, as in the lists (owner, 2026-12-29: "remove some of the obvious ones to make some more
        // space", and 2026-12-30, mock-up B). Two lines at most in every language.
        String groups = I18n.t("Hold OK  ·  add or remove from group"), filters = I18n.t("Hold ◀  ·  jump to filters");
        return playing ? new String[]{groups, filters, I18n.t("OK  ·  open full screen")} : new String[]{groups, filters};
    }

    /** To the filter that is lit, else the search, as from Search & browse's list. */
    private void focusGuideFilters() {
        View chip = selectedChip(guideFilters);
        // Just opened, its rows still on their way: not the search, whose box would only open and fold again.
        if (chip == null && guideToList && guidePill.text().isEmpty()) chip = guideFilters.getChildAt(0);
        if (chip != null) chip.requestFocus();
        else guidePill.focus();
    }

    /** The time every row and the times over them were last given: a row that comes in later has its line in line with theirs. */
    private long guideNow;

    /** The hours the Guide shows, from now or the highlighted program: its time line and day, rows or not. */
    private void placeGuideWindow() {
        long now = guideNow = System.currentTimeMillis();
        boolean live = guideCursor <= now;
        if (live) guideCursor = now;
        guideFrom = Guide.window(guideFrom, live ? now : guideCursor, now, GuideTimeline.SPAN, java.util.TimeZone.getDefault().getOffset(now));
        if (guideTimes.times(guideFrom, now, guideCursor)) guideList.invalidate(); // its line between the rows
        UiWrites.setIfChanged(guideDay, guideDate.format(new java.util.Date(guideFrom)));
    }

    /** The time has moved on, the highlight has, or programs have arrived: the rows on screen are drawn again. */
    private void refreshGuide() {
        if (!guideShowing()) return;
        placeGuideWindow();
        for (int i = 0; i < guideList.getChildCount(); i++) bindGuide((GuideHolder) guideList.getChildAt(i).getTag());
        showGuideDetails();
    }

    private void bindGuide(GuideHolder h) {
        h.programs.times(guideFrom, guideNow, guideCursor);
        Guide.Program[] p = h.ref != null ? guide.programs(h.ref, guideLoaded) : null;
        // What follows the gap is worked out only for a row with nothing in view: only then is it shown.
        h.programs.programs(p, p == null ? I18n.t("Loading the guide…")
                : GuideDrawing.anyInView(p, guideFrom, GuideTimeline.SPAN) ? "" : guideGap(p, guideFrom));
    }

    private Guide.Program[] guidePrograms(int row) {
        Guide.Ref ref = row >= 0 && row < guideChannels.size() ? guideRefs.get(guideChannels.get(row)) : null;
        return ref != null ? guide.programs(ref, guideLoaded) : null;
    }

    /** The highlighted row's channel; null when there is none. */
    private Channel guideChannel() {
        int row = guideList.getSelectedItemPosition();
        return row >= 0 && row < guideChannels.size() ? guideChannels.get(row) : null;
    }

    /** The highlighted program, at the top: its title, when it is on and what it is about; and how much its channel was watched. */
    private void showGuideDetails() {
        int row = guideList.getSelectedItemPosition();
        Channel c = guideChannel();
        Guide.Program[] all = guidePrograms(row);
        Guide.Program p = Guide.now(all, guideCursor);
        // In a gap the next one has its place, with an arrow before it and when it starts, as that may be past what is in view.
        Guide.Program next = p == null && all != null ? Guide.next(all, guideCursor) : null, told = p != null ? p : next;
        long now = System.currentTimeMillis();
        guideTop.show(c == null ? "" : next != null ? "→ " + next.title : p != null ? p.title
                : all == null ? I18n.t("Loading the guide…") : guideGap(all, guideCursor),
                told == null ? "" : next != null && !guideDate.format(next.start).equals(guideDate.format(guideCursor)) ? guideStart(next) : programHours(told));
        guideLine.show(c == null ? "" : c.guideLine(Channel.Row.FLAG | Channel.Row.PLACE | Channel.Row.KIND),
                told != null && told.start <= now && told.stop > now ? timeLeft(told, now) : "");
        int panel = c == null ? View.INVISIBLE : View.VISIBLE; // nothing listed: no empty panel, its place kept
        if (guideDetails.getVisibility() != panel) guideDetails.setVisibility(panel);
        showWatched(guideWatched, c, View.GONE);
        if (UiWrites.setIfChanged(guideDescription, told == null ? "" : told.description)) fitGuideDescription();
        checkGuideKeys();
    }

    private boolean guideDescriptionUnfitted;

    /** As many lines of the description as fit whole: by its tallest line, as some scripts' are taller than others'. */
    private void fitGuideDescription() {
        android.text.Layout text = guideDescription.getLayout();
        int room = ((View) guideDescription.getParent()).getHeight(), tallest = 0;
        if (text == null) guideDescriptionUnfitted = true; // a new text after one that moved: not laid out yet
        if (text == null || room <= 0) return;
        for (int i = 0; i < text.getLineCount(); i++) tallest = Math.max(tallest, text.getLineBottom(i) - text.getLineTop(i));
        ((ArrowText) guideDescription).scrollLines(Math.max(1, room / Math.max(1, tallest)));
    }

    private String guideGap(Guide.Program[] programs, long time) {
        if (Guide.now(programs, time) != null) return "";
        Guide.Program next = Guide.next(programs, time);
        if (next == null) {
            if (programs.length == 0) return "";
            long end = programs[programs.length - 1].stop;
            return I18n.t("Listings end") + Channel.KINDS + guideDate.format(new java.util.Date(end)) + "  " + clock(end);
        }
        return "→ " + guideStart(next) + Channel.KINDS + next.title;
    }

    private String guideStart(Guide.Program p) {
        return guideDate.format(new java.util.Date(p.start)) + "  " + clock(p.start);
    }

    private String clock(long t) {
        return guideClock.format(new java.util.Date(t));
    }

    private void moveGuide(int dir) {
        long now = System.currentTimeMillis();
        guideCursor = Guide.move(guidePrograms(guideList.getSelectedItemPosition()), guideCursor, dir, now, now + guide.aheadMs());
        refreshGuide();
    }

    /**
     * ◀ in the Guide: the program before, or the menu once nothing is further left. That is also where the time is a later one,
     * chosen in another row, but this row has the same program on now, or nothing listed either: going back changes nothing there.
     */
    private void guideLeft() {
        Guide.Program[] row = guidePrograms(guideList.getSelectedItemPosition());
        Guide.Program on = Guide.now(row, guideCursor);
        long from = guideFrom;
        boolean now = guideCursor <= System.currentTimeMillis();
        if (!now) moveGuide(-1);
        if (now || on == Guide.now(row, guideCursor) && from == guideFrom) backToMenu();
    }

    /**
     * Plays the channel in the corner (what's on now, whichever program is highlighted). OK again, on the one
     * that's playing, opens it full screen; BACK returns to the Guide.
     */
    private void playFromGuide(int at) {
        if (at < 0 || at >= guideChannels.size()) return;
        if (endPause(guideChannels.get(at))) return;
        if (!resumePreview(notePrimeList(guideChannels, true), at)) {
            play(guideChannels, at, false);
            return;
        }
        guideReturn = true;
        ui.removeCallbacks(guideTick);
        guidePage.setVisibility(View.GONE);
        enterFullscreen();
    }

    /** Hold OK or Menu on a row of the Guide: the channel's groups, as in a list. */
    private void guideRowOptions(int at) {
        if (at < 0 || at >= guideChannels.size()) return;
        Channel c = guideChannels.get(at);
        showGroupsOf(c, c.groupStream(), guideList, null);
    }

    /** Hold OK or Menu on a row of the Change channel / Add stream pop-up: the channel's groups. */
    private void pickerRowOptions() {
        int i = splitPickerList.getSelectedItemPosition() - splitPickerCountries.size();
        if (i < 0 || i >= splitPickerChannels.size()) return;
        Channel c = splitPickerChannels.get(i);
        showGroupsOf(c, c.groupStream(), splitPickerList, null);
    }

    /** The group the Groups page was last shown with; null for none. */
    private String groupOnPage;

    private void showGroupPage() {
        if (movingRow >= 0) endMove(false); // a row being moved goes back first: the group is listed anew
        String name = openGroupName(false);
        // The same group again, in another order or with something added or taken out: what plays from it changes
        // channel through the list as it is now.
        List<Channel> before = shownGroup == currentGroup && name != null && name.equals(groupOnPage) ? shown : null;
        groupOnPage = name;
        setChipRowVisible(recentSearchRow, false);
        setChipRowVisible(browseCountryRow, true);
        fillGroupRow(name, false); // names the group
        setChannels(groupChannels(name, false), nothingInGroup(name, radioMode));
        if (before != null && before != shown) {
            follow(before, shown);
            checkPlayingRow();
        }
    }

    /** Under the Groups tab, where Search & browse has its filters: the group, then what can be done with it. */
    private void fillGroupRow(String name, boolean pop) {
        LinearLayout row = filterRow(pop);
        boolean radioList = isRadioList(pop);
        List<Channel> in = name == null ? Collections.<Channel>emptyList() : channelGroups.list(name, radioList);
        String sort = name == null ? GroupSort.OWN : channelGroups.sort(name, radioList);
        // With one entry there is nothing to put in order or to pick at random; multi-view is for two to four channels.
        // Random needs two channels to pick from: two streams of one channel are one to it.
        boolean several = in.size() > 1, multi = !radioList && fitsMultiView(in), random = channelCount(in) > 1;
        String groupLabel = name == null ? "➕  " + I18n.t("New group") : "📁  " + name + "  ▾";
        String sortLabel = SORT_ICON + "  " + I18n.f("Sort: %s", I18n.t(GroupSort.label(sort, radioList))) + "  ▾";
        String editLabel = "✏️  " + I18n.t("Edit") + "  ▾";
        // All the row shows. The same again (a channel added to the group or taken out of it changes none of it):
        // its icons stay as they are, the highlight with them.
        char gap = '\0'; // in no label
        String shows = groupLabel + gap + (name != null) + gap + radioList + gap + (several ? sortLabel : "") + gap + editLabel + gap + multi + gap + random;
        if (shows.equals(row.getTag()) && row.getChildCount() > 0) return;
        rebuildChips(row, () -> {
            final View[] chips = new View[3];
            if (name == null) {
                chips[0] = browseChip(row, "group", groupLabel, false,
                        () -> askGroupName(I18n.t("New group"), "", chips[0], n -> newGroup(n, pop)));
                return;
            }
            chips[0] = browseChip(row, "group", groupLabel, true, () -> showGroups(chips[0], name, pop));
            // Like the filters: only their icons, the highlighted one with its name (owner, 2026-12-17). In this
            // order: Sort, Edit, Open in multi-view, and Random at the very end (owner, 2026-12-18).
            // Sort is lit when the order isn't the group's own.
            if (several) chips[2] = iconChip(row, "sort", sortLabel, !sort.equals(GroupSort.OWN), () -> sortGroup(chips[2], name, pop));
            chips[1] = iconChip(row, "edit", editLabel, false, () -> editGroup(chips[1], name, pop));
            if (multi) {
                iconChip(row, "multi", iconLabel(icon(OPTION_ICONS, "Layout"), "Open in multi-view"), false,
                        () -> openInMultiView(groupInOrder(name, radioList))); // as the group is listed when it is chosen
            }
            // Something from this group, as in Search & browse.
            if (random) randomChip(row, pop ? this::playRandomFromPicker : this::playRandomHere);
        });
        row.setTag(shows);
    }

    /** The group drop-down: every group with how many channels it has, then New group. */
    private void showGroups(View chip, String now, boolean pop) {
        boolean radioList = isRadioList(pop);
        List<String> names = channelGroups.names(radioList);
        List<String[]> items = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            items.add(new String[]{String.valueOf(i), "📁  " + names.get(i), names.get(i), String.valueOf(groupEntries(names.get(i), pop).size())});
        }
        items.add(new String[]{"new", "➕  " + I18n.t("New group"), ""});
        showListPicker("📁  " + I18n.t("Groups"), items, 0, String.valueOf(names.indexOf(now)), val -> {
            if (val.equals("new")) askGroupName(I18n.t("New group"), "", chip, n -> newGroup(n, pop));
            else chooseGroup(names.get(Integer.parseInt(val)), pop);
        }, chip, !pop);
    }

    static final String SORT_ICON = "🔃", MOVE_ICON = "🔀";

    /** The orders this group can be listed in: it is chosen for this group alone. */
    private void sortGroup(View chip, String name, boolean pop) {
        boolean radioList = isRadioList(pop);
        List<String[]> items = new ArrayList<>();
        for (String sort : GroupSort.ALL) items.add(new String[]{sort, I18n.t(GroupSort.label(sort, radioList)), ""});
        showListPicker("📁  " + name, items, 0, channelGroups.sort(name, radioList), val -> {
            if (channelGroups.setSort(name, radioList, val)) groupsChanged();
        }, chip);
    }

    /**
     * Whether a group's channels can all be on screen together: at least two, and no more than there are panes
     * (owner, 2026-12-18). Several streams of one channel each have a pane of their own (owner, 2026-12-19).
     */
    static boolean fitsMultiView(List<Channel> channels) {
        return channels.size() > 1 && channels.size() <= MAX_SPLIT;
    }

    // ---- moving a row in a group that is in its own order

    /** The row being moved, or -1; the list as it was before, to put it back; and the key that is ending the move. */
    private int movingRow = -1;
    private List<Channel> orderBeforeMove;
    private int moveEndKey;

    /** Whether this row's options offer to move it: in a group listed in its own order, on its page. */
    private boolean canMove(Channel c, View list) {
        if (list != channelList || !onGroupPage() || fullscreen || guideShowing() || splitPickerShowing()) return false;
        return shown.size() > 1 && shown.indexOf(c) >= 0 && GroupSort.OWN.equals(channelGroups.sort(openGroupName(false), radioMode));
    }

    private void startMove(int row) {
        if (row < 0 || row >= shown.size()) return;
        orderBeforeMove = shown;
        shown = new ArrayList<>(shown); // what plays from the list goes on through the list it was started from
        movingRow = row;
        moveEndKey = 0;
        channelList.requestFocus();
        rebindRow(row);
        updateHints(channelList);
    }

    /** The keys while something is moved: which ones move it is told by what it is. */
    private static String[] moveHints(String move) {
        return new String[]{move, I18n.t("OK  ·  place here"), I18n.t("BACK  ·  cancel move")};
    }

    /** @return false at the end of the list */
    private boolean moveRowTo(int to) {
        if (to < 0 || to >= shown.size()) return false;
        Collections.swap(shown, movingRow, to);
        int from = movingRow;
        movingRow = to;
        rebindRow(from);
        rebindRow(to);
        checkPlayingRow(); // the shade of the row that plays goes with it
        return true;
    }

    /**
     * ▲ ▼ take a row along, OK leaves it there, BACK puts it back: a channel in its group, or a detail in its setting.
     *
     * @param at where the row is now
     * @param to takes it to another place, if there is one
     * @param end what is done when it is let go: whether it stays there
     */
    private boolean moveKey(KeyEvent e, int k, boolean down, boolean up, ListView list, int at, java.util.function.IntPredicate to, java.util.function.Consumer<Boolean> end) {
        if (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) {
            int next = at + (k == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1);
            if (down && !to.test(next)) return true; // the end of the list
            boolean handled = super.dispatchKeyEvent(e); // the list takes its highlight along
            if (down && list.getSelectedItemPosition() != next) list.setSelection(next);
            return handled;
        }
        if (isOk(k) || k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
            // Only a press that began here: OK is still held from choosing Move.
            if (down && e.getRepeatCount() == 0) {
                moveEndKey = k;
            } else if (up && moveEndKey == k) {
                moveEndKey = 0;
                end.accept(isOk(k));
            }
            return true;
        }
        return isArrow(k) || k == KeyEvent.KEYCODE_MENU || k == KeyEvent.KEYCODE_BOOKMARK || super.dispatchKeyEvent(e);
    }

    /** @param keep the row stays where it is now, as the group's own order from here on; or everything goes back */
    private void endMove(boolean keep) {
        int row = movingRow;
        if (row < 0) return;
        Channel moved = row < shown.size() ? shown.get(row) : null;
        List<Channel> before = orderBeforeMove;
        movingRow = -1;
        orderBeforeMove = null;
        if (keep) {
            channelGroups.reorder(openGroupName(false), radioMode, shown);
            follow(before, shown); // channel up and down go through the new order
            rebindRow(row);
        } else {
            boolean moves = !shown.equals(before);
            shown = before;
            if (moves) {
                channelAdapter.notifyDataSetChanged();
                channelList.setSelection(Math.max(0, shown.indexOf(moved)));
                checkPlayingRow();
            } else {
                rebindRow(row);
            }
        }
        updateHints(getCurrentFocus()); // the keys of wherever the highlight is: it may have left the list
    }

    /** Fills one row of the list again, if it is on screen: its number and name, for one. */
    private void rebindRow(int position) {
        rebind(channelList, position + shownCountries.size());
    }

    private static void rebind(ListView list, int position) {
        View row = list.getChildAt(position - list.getFirstVisiblePosition());
        if (row != null) list.getAdapter().getView(position, row, list);
    }

    /** A row's name, with what marks it while it is being moved; the one playing has its mark at the end of its line (PlayingMark). */
    private String rowName(Channel c, boolean moving) {
        return moving ? MOVE_ICON + "  " + c.name : c.name;
    }

    private void editGroup(View chip, String name, boolean pop) {
        List<String[]> items = new ArrayList<>();
        items.add(new String[]{"rename", "✏️  " + I18n.t("Rename"), ""});
        items.add(new String[]{"delete", "🗑  " + I18n.t("Delete"), ""});
        showListPicker("📁  " + name, items, 0, "", val -> {
            if (val.equals("delete")) {
                confirmDeleteGroup(chip, name, isRadioList(pop));
                return;
            }
            askGroupName(I18n.t("Rename"), name, chip, n -> {
                if (!renameGroup(name, n, pop)) toast(I18n.t("A group with this name already exists"));
            });
        }, chip);
    }

    /** Renames a group, on the Groups page or in the pop-up, and shows it under its new name. @return false when the name is taken */
    private boolean renameGroup(String name, String to, boolean pop) {
        // Renamed in the pop-up while the Groups page under it has it open: the page goes on showing it.
        boolean onPage = pop && splitPickerRadio == radioMode && name.equals(openGroupName(false));
        if (!channelGroups.rename(name, to, isRadioList(pop))) return false;
        if (onPage) {
            pageGroup = to.trim();
            statePrefs.edit().putString("group", pageGroup).apply();
        }
        chooseGroup(to.trim(), pop);
        return true;
    }

    private void confirmDeleteGroup(View chip, String name, boolean radio) {
        confirm(I18n.f("Delete the group “%s”?", name), I18n.t("Delete"), chip, () -> {
            channelGroups.delete(name, radio);
            groupsChanged();
        });
    }

    /** A new group, TV's or Radio's: the mode it is made in. */
    private boolean createGroup(String name, boolean radio) {
        if (channelGroups.add(name, radio)) return true;
        toast(I18n.t("A group with this name already exists"));
        return false;
    }

    private void newGroup(String name, boolean pop) {
        if (createGroup(name, isRadioList(pop))) chooseGroup(name.trim(), pop);
    }

    /**
     * Which of a channel's streams, then that stream's groups. BACK in the groups shows the streams again, on the one
     * that was chosen, and only BACK there closes it all (owner, 2026-12-28: "it should take you back to the stream
     * selection pop-up, not close the pop-up all together").
     */
    private void streamThenGroups(Channel c, List<Integer> streams, int at, View returnTo, Runnable after) {
        Runnable before = listPickerBack; // the channel's options, when they led here
        pickStream(c, streams, at, returnTo, chosen -> {
            listPickerBack = () -> { // before its keys are written
                listPickerBack = before;
                streamThenGroups(c, streams, chosen, returnTo, after);
            };
            showGroupsOf(c, chosen, returnTo, after);
        });
    }

    /** What a pop-up is about: the channel's name as a name, and under it, quietly, its country and which of its streams (owner, 2026-12-30). */
    private static CharSequence channelNote(Channel c, int stream) {
        android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder(c.name);
        b.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), 0, b.length(), 0);
        b.setSpan(new android.text.style.ForegroundColorSpan(TEXT), 0, b.length(), 0);
        b.setSpan(new android.text.style.RelativeSizeSpan(ROW_SP / (float) HINT_SP), 0, b.length(), 0);
        String place = c.inCard(stream).place, which = stream >= 0 && c.sources.size() > 1 ? c.streamNumber(stream) : "";
        String under = place + (place.isEmpty() || which.isEmpty() ? "" : Channel.KINDS) + which;
        return under.isEmpty() ? b : b.append("\n").append(under);
    }

    /**
     * The groups a channel is and can be in. Below them what else its row in the list can do: move in a group in its own
     * order, and leave My channels.
     *
     * @param stream the one to add, or -1 to ask when there are several
     * @param after  runs when something changed
     */
    private void showGroupsOf(Channel c, int stream, View returnTo, Runnable after) {
        // A group holds a stream, not the channel (owner): with several, which one first, then its groups.
        if (stream < 0 && c.sources.size() > 1) {
            List<Integer> streams = c.streams(-1);
            if (streams.size() != 1) {
                streamThenGroups(c, streams, chosenStream(c), returnTo, after);
                return;
            }
            stream = streams.get(0);
        }
        final int s = stream;
        List<String> names = channelGroups.names(c.radio), in = channelGroups.namesWith(c, s); // its own mode's
        List<String[]> items = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            String name = names.get(i), label = "☐  " + name;
            if (in.contains(name)) {
                Channel added = channelGroups.get(name, c, s);
                label = "☑  " + name + (added.groupStream() < 0 ? ""
                        : Channel.KINDS + added.streamNumber(added.groupStream()));
            }
            items.add(new String[]{String.valueOf(i), label, name, in.contains(name) ? I18n.t("In this group") : ""}); // what the ☑ means, in words
        }
        // A first group without typing.
        if (names.isEmpty()) items.add(new String[]{"first", "➕  " + I18n.t("Favorites"), ""});
        items.add(new String[]{"new", "➕  " + I18n.t("New group"), ""});
        if (canMove(c, returnTo)) items.add(new String[]{"move", iconLabel(MOVE_ICON, "Move up or down"), ""});
        // Only your own can leave My channels / My stations, never what comes from the catalogs (owner, 2026-12-18).
        if (returnTo == channelList && currentGroup != null && currentGroup.type == Group.CUSTOM && customs.contains(c)) {
            items.add(new String[]{"forget", "✕  " + I18n.f("Remove from %s", I18n.t(c.radio ? "My stations" : "My channels")), ""});
        }
        Runnable done = after == null ? () -> { } : after;
        // Inside a group it starts on that one.
        String open = splitPickerShowing() ? splitPickerTab == TAB_GROUPS ? openGroupName(true) : null
                : onGroupPage() && !guideShowing() && !fullscreen ? openGroupName(false) : null;
        listPickerUnmarked = true; // ☑ says which ones it is in
        // What it is for, in the words of the hint that leads here: named after the channel alone it told nothing to someone who
        // came upon it (owner, 2026-12-30: "doesn't say what it is"). The channel is under it, and nothing on what a choice does (tried
        // for some hours: "doesn't make sense"); no "Remove" in a row, which would read as deleting the group.
        listPickerNote = channelNote(c, s);
        showListPicker("📁  " + KeyHints.parse(I18n.t("Hold OK  ·  add or remove from group")).get(0)[1], items, 0, String.valueOf(names.indexOf(open)), val -> {
            if (val.equals("move")) {
                startMove(shown.indexOf(c));
                return;
            }
            if (val.equals("forget")) {
                removeCustom(c);
                return;
            }
            String name = val.equals("first") ? I18n.t("Favorites") : val.equals("new") ? null : names.get(Integer.parseInt(val));
            if (name != null && in.contains(name)) {
                channelGroups.toggle(name, c, s);
                toast(c.name + Channel.KINDS + I18n.f("Removed from %s", name));
                groupsChanged(c.key());
                done.run();
                return;
            }
            if (name == null) {
                askGroupName(I18n.t("New group"), "", returnTo, n -> {
                    if (createGroup(n, c.radio)) addToGroup(n.trim(), c, s);
                    done.run();
                });
                return;
            }
            if (val.equals("first") && !createGroup(name, c.radio)) return;
            addToGroup(name, c, s);
            done.run();
        }, returnTo);
    }

    private void addToGroup(String name, Channel c, int stream) {
        channelGroups.toggle(name, c, stream);
        toast(c.name + Channel.KINDS + I18n.f("Added to %s", name));
        groupsChanged(c.key());
    }

    private void groupsChanged() {
        groupsChanged(null);
    }

    /** Whether two lists hold the very same entries in the same order. */
    static boolean sameEntries(List<Channel> a, List<Channel> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (a.get(i) != b.get(i)) return false;
        return true;
    }

    /** Shows the change wherever a group or the 📁 mark is on screen, refreshing only affected rows when list order is unchanged. */
    private void groupsChanged(String onlyKey) {
        showHead(); // its 📁
        if (guideRowDetails.tell(Channel.Row.GROUP)) refreshVisibleGuideRows(); // its line alone, where it is another one now
        if (splitPickerShowing()) {
            if (splitPickerTab == TAB_GROUPS) {
                boolean inList = splitPickerList.hasFocus();
                // By the entry, not the row: a group listed by what was watched can come back in another order.
                ListCursor at = new ListCursor(splitPickerCountries, splitPickerChannels, splitPickerList.getSelectedItemPosition());
                refreshSplitPickerList();
                if (inList && splitPickerAdapter.getCount() == 0) pickerFilterTarget(splitPickerTabs.getChildAt(TAB_GROUPS)).requestFocus();
                else if (inList) splitPickerList.setSelection(at.resolve(splitPickerCountries, splitPickerChannels));
            } else {
                refreshVisibleChannelRows(splitPickerList, splitPickerCountries, splitPickerChannels, ROW_GROUP, onlyKey);
            }
        }
        if (onGroupPage()) {
            String name = openGroupName(false);
            if (name != null && name.equals(groupOnPage) && shownGroup == currentGroup && sameEntries(shown, groupChannels(name, false))) {
                // The open group lists what it did, in the same order (a channel of it went into another group,
                // or out of one): its rows have no 📁, and its row of icons says so itself.
                fillGroupRow(name, false);
                updateHints(getCurrentFocus()); // an order that happens to list it the same can still jump by letter
            } else {
                refill(this::showGroupPage);
            }
        } else if (!fullscreen) {
            refreshVisibleChannelRows(channelList, shownCountries, shown, ROW_GROUP, onlyKey);
        }
        if (fullscreen) {
            updateRadioStage();
            if (!multiView() && !quickMenuShowing() && !splitPickerShowing()) showInfo();
        }
    }

    /** Plays a group's channels side by side: as many as fit, from the top of the list. */
    private void openInMultiView(List<Channel> channels) {
        hideSplitPicker();
        exitSplitScreen(false);
        List<Channel> list = new ArrayList<>(channels);
        play(list, 0, true);
        for (int i = 1; i < list.size() && splitCount < MAX_SPLIT; i++) addMultiViewStream(list, i);
    }

    /** How many channels the list has, counting several streams of one as one. */
    static int channelCount(List<Channel> list) {
        java.util.Set<String> keys = new java.util.HashSet<>();
        for (Channel c : list) keys.add(c.key());
        return keys.size();
    }

    /** Asks for a group's name with the form of My channels. */
    private void askGroupName(String title, String name, View returnTo, java.util.function.Consumer<String> done) {
        openForm("📁  " + title, null, I18n.t("Group name"), name, returnTo);
        formDone = done;
    }

    private void toast(String msg) {
        if (stopped || busy == null) { // not on screen: Android's own
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
            return;
        }
        lastSaid = msg;
        lastSaidUntil = SystemClock.uptimeMillis() + 2 * BusyNote.sayMs(msg); // building it anew takes a slow TV seconds
        busy.say(msg);
        busy.post(this::placeBusyNote); // once a pop-up that closes with it has gone
    }

    /** What was said last and until when, for a screen built anew right after it (a backup restored, a setup taken over). */
    private static String lastSaid;
    private static long lastSaidUntil;

    // ------------------------------------------------------------------ playback

    private static String sanitizeHeaderValue(String v) {
        if (v == null) return null;
        return v.replace("\r", "").replace("\n", "").trim();
    }

    /**
     * Streams taken for HLS playlists though their address doesn't say so: no ".m3u8" in its path, as in
     * ".../streams/3/hls" (found 2026-12-27: a channel of the owner's failed as ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
     * while its address answered a good playlist). Read as a media file such a stream isn't recognized; it is then
     * loaded again as a playlist (Pane.playlistAfterAll) and noted here, so every later start, in any pane, takes it
     * for one at once. The 64 used most recently, for as long as WorldTV runs.
     */
    static final Map<String, Boolean> UNNAMED_PLAYLISTS = Util.recent(64);

    private static MediaSource buildMediaSource(Channel.Source s, TransferListener listener) {
        String ua = sanitizeHeaderValue(s.userAgent);
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent(ua != null && !ua.isEmpty() ? ua : PLAYER_UA)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(12000)
                .setReadTimeoutMs(20000);
        if (listener != null) http.setTransferListener(listener);
        String ref = sanitizeHeaderValue(s.referrer);
        if (ref != null && !ref.isEmpty()) {
            Map<String, String> headers = new HashMap<>();
            headers.put("Referer", ref);
            http.setDefaultRequestProperties(headers);
        }
        MediaItem.Builder item = new MediaItem.Builder().setUri(s.url);
        String path = Uri.parse(s.url).getPath();
        String p = path != null ? path.toLowerCase(Locale.ROOT) : "";
        if (p.endsWith(".m3u8") || p.contains(".m3u8/") || UNNAMED_PLAYLISTS.get(s.url) != null) {
            return repairedHls(http, item);
        }
        if (p.endsWith(".mpd") || p.contains(".mpd/")) item.setMimeType(MimeTypes.APPLICATION_MPD);
        int kind = androidx.media3.common.util.Util.inferContentType(Uri.parse(s.url));
        if (kind == C.CONTENT_TYPE_RTSP || kind == C.CONTENT_TYPE_SS) {
            // Media3 would look for a part WorldTV is built without, and throw: the app closed (audit of 2026-12-29).
            // Read as a media file such a stream fails like any other, and the next one is tried.
            return new androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory(http).createMediaSource(item.build());
        }
        return new DefaultMediaSourceFactory(http).createMediaSource(item.build());
    }

    /** The pane that plays this channel, the one with the sound first; -1 for none. */
    private int paneWith(Channel c) {
        if (active().plays(c)) return splitActive;
        for (int i = 0; i < splitCount; i++) if (panes[i].plays(c)) return i;
        return -1;
    }

    /** Both the Guide and browse lists open a second OK without restarting playback.
     * Keep the selected list for channel up/down. A group may specify a different stream. */
    private boolean resumePreview(List<Channel> list, int position) {
        Channel c = list.get(position);
        int with = paneWith(c);
        if (with >= 0 && panes[with] != active()) { // one of the other streams in the preview: it gets the sound
            splitActive = with;
            applyVolume();
        }
        Pane pane = active();
        if (pane.channel == null || pane.failed || paused || !c.key().equals(pane.channel.key())) return false;
        int tied = c.groupStream();
        if (tied >= 0 && tied != pane.sourceIndex && !stats.streamFailing(c, tied)) return false;
        pane.playlist = list;
        pane.playIndex = position;
        return true;
    }

    /** In the preview, and full screen once it plays there. */
    private void onChannelClicked(int position) {
        if (position < 0 || position >= shown.size()) return;
        if (onSearchPage()) rememberTyped(searchBox.getText().toString(), false);
        List<Channel> list = shown;
        if (endPause(list.get(position))) return;
        if (resumePreview(list, position)) {
            previewFullscreen();
            return;
        }
        // The list marks the row it was clicked on; until something else plays (the stream question can be
        // cancelled), the mark stays on the channel that is playing.
        markPlayingRow();
        chooseStream(list.get(position), channelList, () -> {
            tieToGroup(list, position, false);
            play(list, position, false);
        });
    }

    private void markPlayingRow() {
        checkPlayingRow();
        channelList.requestLayout();
    }

    /**
     * Plays a channel in the active pane. A radio station plays alone: multi-view is for TV. So does a channel
     * chosen in a list or the Guide while multi-view is in the preview (owner, 2026-12-17): the preview shows it alone.
     */
    private void play(List<Channel> list, int index, boolean goFullscreen) {
        leaveMultiViewFor(list.get(index).radio, goFullscreen);
        active().play(list, index);
        if (goFullscreen && !fullscreen) enterFullscreen();
    }

    /** A pane went on to another channel, because somebody chose it or because the last one didn't work. */
    private void paneChanged(Pane p) {
        keptQuiet = false;
        boolean dropped = dropFailedRows();
        if (p == panes[0]) saveLast();
        if (multiView() && (p == active() || p.badge.getVisibility() == View.VISIBLE)) showSplitBar(); // the names are up, with the keys or without
        if (p != active()) return;
        closeOptions(); // they were the last channel's
        boolean info = fullscreen && !multiView(); // showInfo() at the end brings the info bar up to date, once
        if (info) showNowPlaying();
        else updateNowPlaying();
        updateRadioStage();
        if (!fullscreen) { // hidden in full screen: exitFullscreen() brings them up to date
            if (!dropped) {
                checkPlayingRow();
                refreshVisibleChannelRows(channelList, shownCountries, shown, ROW_PLAYING, null);
            }
            updateHints(getCurrentFocus()); // after the row that plays is marked
        }
        if (guideShowing()) { // the ▶ moves, and what failed leaves the list
            if (guideNeedsFill()) fillGuide();
            else refreshVisibleGuideRows();
        }
        if (info) showInfo();
    }

    /** What the Guide's rows were last worked out from: {@link Stats#hiddenChanges} and what was playing. */
    private int guideFilledChanges = -1;
    private Channel guideFilledPlaying;
    /** How many times the Guide's rows were worked out, for tests. */
    int guideFillCount;

    /**
     * Whether another channel playing changes the Guide's rows: only when something was noted as failing or
     * working since, or, with Hide streams that failed on, when what played or plays now has a stream that
     * failed (it stays listed only while it plays).
     */
    private boolean guideNeedsFill() {
        if (stats.hiddenChanges() != guideFilledChanges) return true;
        Channel now = current();
        if (!on("hideFailed", false) || now == guideFilledPlaying
                || now != null && guideFilledPlaying != null && now.key().equals(guideFilledPlaying.key())) return false;
        return anyStreamFailing(now) || anyStreamFailing(guideFilledPlaying);
    }

    /** Whether a stream of the channel counts as failing as fillGuide() counts it. */
    private boolean anyStreamFailing(Channel c) {
        if (c == null) return false;
        for (int i = 0; i < c.sources.size(); i++) if (stats.oneOfSeveralFailing(c, i)) return true;
        return false;
    }

    /** What dropFailedRows() last looked at; nothing more can leave the list while it stays the same. */
    private List<Channel> failedScanList;
    private int failedScanSize, failedScanChanges;
    /** Whether a row that failed stayed only because it was in focus or on screen. */
    private boolean failedScanKept;

    /**
     * With Hide streams that failed on, what failed leaves the open list as soon as something else plays. The
     * row in focus stays, and so does everything on screen.
     */
    private boolean dropFailedRows() {
        if (!on("hideFailed", false) || shown.isEmpty() || userList()) return false;
        int changes = stats.hiddenChanges();
        if (shown == failedScanList && shown.size() == failedScanSize && changes == failedScanChanges && !failedScanKept) return false;
        int countries = shownCountries.size();
        Channel focused = selectedChannel();
        java.util.Set<String> onScreen = channelsOnScreen();
        List<Channel> left = new ArrayList<>(shown.size());
        boolean kept = false;
        int focusedAt = -1;
        for (Channel c : shown) {
            if (!stats.recentlyFailed(c)) {
                if (focusedAt < 0 && c == focused) focusedAt = left.size();
                left.add(c);
            } else if (c == focused || onScreen.contains(c.key())) {
                if (focusedAt < 0 && c == focused) focusedAt = left.size();
                left.add(c);
                kept = true;
            }
        }
        failedScanChanges = changes;
        failedScanKept = kept;
        if (left.size() == shown.size()) {
            failedScanList = shown;
            failedScanSize = shown.size();
            return false;
        }
        failedScanList = left;
        failedScanSize = left.size();
        View row = channelList.getSelectedView();
        int top = row != null ? row.getTop() - channelList.getPaddingTop() : 0;
        // A country's own list tells its number again; not with a row that stays only while it is on screen.
        if (countedCountry != null && !kept) radioCounts.put(radioCountKey(countedCountry), left.size(), hiddenNow());
        String counted = countedCountry;
        replaceShown(left);
        countedCountry = counted; // still that list
        updateCount();
        channelAdapter.notifyDataSetChanged();
        if (focusedAt >= 0) channelList.setSelectionFromTop(focusedAt + countries, top);
        checkPlayingRow();
        return true;
    }

    /** The channel to start with the next time. */
    private void saveLast() {
        if (panes[0].channel == null) return;
        try {
            // With the stream it is tied to in a group (a group can hold several of the channel's).
            statePrefs.edit().putString("last", panes[0].channel.toJsonWithStream().toString()).apply();
        } catch (JSONException ignored) {
        }
    }

    /**
     * A live playlist whose own clock is this far behind has stopped updating; reloading won't help. A day,
     * because many encoders' clocks are off by hours (time zones), and those streams still deserve reloads.
     */
    static final long FROZEN_LIVE_MS = Util.DAY_MS;

    /**
     * How far playback is behind the newest part of a live stream, from the stream's own segment list.
     * ExoPlayer's live offset compares the TV's clock with the broadcaster's timestamps, which are often wrong.
     */
    private static long behindLiveEdge(ExoPlayer p) {
        if (!p.isCurrentMediaItemLive()) return C.TIME_UNSET;
        androidx.media3.common.Timeline t = p.getCurrentTimeline();
        int index = p.getCurrentMediaItemIndex();
        if (t.isEmpty() || index >= t.getWindowCount()) return C.TIME_UNSET;
        long window = t.getWindow(index, new androidx.media3.common.Timeline.Window()).getDurationMs();
        return window == C.TIME_UNSET ? C.TIME_UNSET : Math.max(0, window - p.getCurrentPosition());
    }

    /**
     * True when a live HLS stream's newest segment is long past by its own clock (seen on a feed that
     * stopped a year earlier but still served its last two minutes as "live").
     */
    private static boolean frozenLive(ExoPlayer p) {
        MediaItem item = p.getCurrentMediaItem();
        Object tag = item != null && item.localConfiguration != null ? item.localConfiguration.tag : null;
        if (!(tag instanceof PlaylistRepair) || !p.isCurrentMediaItemLive()) return false;
        long end = ((PlaylistRepair) tag).newestEndMs;
        return end != C.TIME_UNSET && frozenLive(end, System.currentTimeMillis());
    }

    static boolean frozenLive(long newestSegmentEndMs, long nowMs) {
        return nowMs - newestSegmentEndMs > FROZEN_LIVE_MS;
    }

    /** Loads the same stream again; a live one starts at the live edge, and one that came to its end at its start. */
    private static void reloadAtLiveEdge(ExoPlayer p) {
        boolean anew = p.isCurrentMediaItemLive() || p.getPlaybackState() == Player.STATE_ENDED;
        p.stop();
        if (anew) p.seekToDefaultPosition();
        p.prepare();
    }

    /** Without a network nothing plays, and that isn't the channel's fault. */
    private static boolean online() {
        return network.getAsBoolean();
    }

    /** The rows count the streams, without the failed ones when those are hidden. */
    private void showFailedMarks(Channel c) {
        if (!fullscreen && on("hideFailed", false)) {
            refreshVisibleChannelRows(channelList, shownCountries, shown, ROW_META, c != null ? c.key() : null);
        }
    }

    private void noteStreamFailed(Channel c, int stream) {
        if (c.sources.size() < 2 || !online()) return;
        stats.streamFailed(c, stream, c.streamDescription(stream));
        site.revisions.failing(stats.hasFailing());
    }

    private void togglePause(int keyCode) {
        boolean playing = false;
        for (Pane p : panes) playing |= !paused && p.running();
        if (keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE || (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE && playing)) {
            if (!playing) {
                somethingChosen(); // nor does Random start what it still looks for
                return;
            }
            pause();
        } else if (!playing) {
            playOn();
            for (Pane p : panes) p.unpause();
        }
        if (fullscreen && infoBar.isShown()) updateInfo(); // what OK does
    }

    /** The pause on now is one the player made by itself ({@link #pausedByItself}), not one somebody asked for. */
    private boolean pausedByPlayer;

    /**
     * A pause somebody asked for, or the sleep timer's: it stays when the TV wakes up again. Whatever the player did by
     * itself before no longer counts (found in the review of 2026-12-28: after another app had taken the sound once,
     * a sleep timer's pause ended when the TV woke, and WorldTV played again).
     */
    private void pauseAsked() {
        somethingChosen(); // Random's answer, still on its way, doesn't end it
        paused = true;
        pausedByPlayer = false;
        playingChanged();
    }

    /** Playing again: no pause is left, whoever made it. */
    private void playOn() {
        paused = false;
        pausedByPlayer = false;
        playingChanged(); // ▶ has somewhere to go again (previewPlays)
    }

    private void pause() {
        pause(I18n.t(multiView() ? "Paused  ·  Press Play to resume" : "Paused  ·  Press OK or Play to resume"));
    }

    private void pause(String message) {
        pauseAsked();
        for (int i = 0; i < splitCount; i++) panes[i].halt(message);
    }

    /** In the preview while nothing was chosen to play. */
    private String notPlaying() {
        return I18n.t(radioMode ? "Select a station" : "Select a channel");
    }

    /**
     * Whether the player stopped playing of its own accord: another app took the sound for good, or what it was heard
     * through (headphones, a speaker) went away. Nothing else stops it without WorldTV asking.
     */
    static boolean pausedItself(boolean playWhenReady, int reason) {
        return !playWhenReady && (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS
                || reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY);
    }

    /** How much of a pane's logo shows: none under Radio's now-playing page, a quarter behind a message, else all. */
    static float logoAlpha(boolean staged, boolean message) {
        return staged ? 0f : message ? 0.25f : 1f;
    }

    /** WorldTV is the app in front: between onResume and onPause. */
    private boolean inFront;

    @Override
    protected void onResume() {
        super.onResume();
        inFront = true;
        // What stopped by itself while something lay over WorldTV plays on; in front, it is a pause (pausedByItself).
        if (!paused && !stopped) for (Pane p : panes) p.playAgain();
    }

    @Override
    protected void onPause() {
        inFront = false;
        super.onPause();
    }

    /**
     * The player stopped by itself (pausedItself): a pause like one from the remote, with its message and its way
     * back (found 2026-12-26: the picture stood still with nothing said, and OK didn't bring it back). Not while
     * WorldTV is being left: the app that takes over takes the sound first, and WorldTV plays on when it is back.
     */
    private void pausedByItself() {
        if (paused || stopped || !inFront) return;
        pause();
        pausedByPlayer = true;
        if (fullscreen && infoBar.isShown()) updateInfo(); // what OK does
    }

    /** What tells whether a TV has a network: an address of its own on one, IPv6 alone too. A test's own answer in tests. */
    static java.util.function.BooleanSupplier network = BackupServer::hasNetwork;
    /** How often it is looked for while a pane waits for it. No permission to be told by Android is asked for this. */
    static long networkLookMs = 5_000;
    private final Runnable networkWatch = this::lookForNetwork;

    /**
     * A pane that gave up while the TV had no network plays again when it is back (found 2026-12-26: it took a key
     * press, however long the message had stood there). Looked for only while such a pane waits and WorldTV is on
     * screen, and not during a pause.
     */
    private void lookForNetwork() {
        ui.removeCallbacks(networkWatch);
        boolean waiting = false;
        for (Pane p : panes) waiting |= p.failed && p.failedOffline;
        // Not during a pause: playing on starts every pane again anyway (unpause), as coming back does (onStart).
        if (!waiting || stopped || paused) return;
        if (!online()) {
            lookForNetworkLater();
            return;
        }
        for (Pane p : panes) if (p.failed && p.failedOffline) p.retry();
    }

    private void lookForNetworkLater() {
        ui.removeCallbacks(networkWatch);
        ui.postDelayed(networkWatch, networkLookMs);
    }

    /** OK on the channel that is paused plays on, as the message over the picture says. */
    private boolean endPause(Channel row) {
        if (!paused || !playingRow(row)) return false;
        somethingChosen();
        togglePause(KeyEvent.KEYCODE_MEDIA_PLAY);
        return true;
    }

    /**
     * The stream a pane plays when a pause ends: the one it was on, which is a backup when the chosen stream had
     * stopped working (going back to the chosen one would fail all over again). A pane that had given up on all of
     * its streams starts over from the chosen one.
     */
    static int streamAfterPause(boolean failed, int playing, int chosen) {
        return failed ? chosen : playing;
    }

    private void updateNowPlaying() {
        if (!showNowPlaying()) return;
        if (fullscreen && infoBar.isShown()) updateInfo();
    }

    /** What plays, under the preview. @return false when nothing does */
    private boolean showNowPlaying() {
        Pane p = active();
        if (p.channel == null) return false;
        nowName.setGravity(Gravity.START);
        showHead();
        showWatched();
        showPreviewProgram();
        showSong(p);
        return true;
    }

    private void showHead() {
        Pane p = active();
        if (p != null && p.channel != null) nowHead.show(p.channel, p.sourceIndex, streamIcons(p));
    }

    /**
     * What there is to know of the stream that plays before going to full screen (owner, 2026-12-30: "think of some stuff to
     * add to the badge", then "do your recommendation"): which of its streams it is, in a group. Captions and a choice of sound
     * were there for a day (owner, the same day: "remove cc and speaker icon"): known only once it plays, they came in late.
     */
    private String streamIcons(Pane p) {
        List<String> icons = new ArrayList<>();
        String place = p.channel.radio ? "" : p.channel.streamPlace(p.sourceIndex); // not for a station (owner, the same day: "sans the stream position")
        if (!place.isEmpty()) icons.add("📡 " + place);
        if (channelGroups.contains(p.channel.key())) icons.add("📁");
        return String.join(Channel.Row.GAP, icons);
    }

    /**
     * Under the preview: how many times and for how long what plays was watched (owner, 2026-12-18). Of a channel
     * with several streams, the stream that plays: each is counted by itself. Nothing until it was watched once.
     */
    private void showWatched() {
        Pane p = active();
        if (p == null || p.channel == null) return; // nothing plays, or the screen is still being built
        showWatched(nowWatched, p.channel, View.INVISIBLE); // its place kept: the lines below it stay where they are
        if (radioStage != null && radioStage.getVisibility() == View.VISIBLE) showWatched(radioStageWatched, p.channel, View.INVISIBLE);
    }

    /** Time watched was turned on or off: every line that says it, and the song's places, which go by it. */
    private void watchedSet() {
        showWatched();
        Pane p = active();
        if (p != null && p.channel != null) showSong(p);
        if (guideShowing()) showWatched(guideWatched, guideChannel(), View.GONE);
    }

    /**
     * Says in a line how many times and for how long a channel was watched, the same way under the preview and in
     * the Guide. What plays right now is counted by the stream that plays, as under the preview.
     *
     * @param unwatched what the line is when there is nothing to say: INVISIBLE keeps its place, GONE gives it up
     */
    private void showWatched(TextView line, Channel c, int unwatched) {
        String says = "";
        if (!setting("showWatched", "off").equals("on")) {
            unwatched = View.GONE; // never anything to say: no place kept for it (owner, 2026-12-29)
        } else if (c != null) {
            Pane p = active();
            boolean plays = p != null && p.channel != null && p.channel.key().equals(c.key());
            long[] watched = stats.watched(c, plays ? p.streamUrl() : null);
            says = watchedLine(c.radio, (int) watched[0], watched[1]);
            if (!says.isEmpty()) says = WATCHED_MARK + says; // Recent's icon: told apart from the lines above it
        }
        UiWrites.setIfChanged(line, says);
        int show = says.isEmpty() ? unwatched : View.VISIBLE;
        if (line.getVisibility() != show) line.setVisibility(show);
    }

    /**
     * "Watched 3 h 20 min  ·  12 times", "Listened …" for a station (owner, 2026-12-18: the time first, said what it
     * is); "" for what was never watched. Each has the same threshold, ten seconds: a time watched is a visit that
     * played that long, and the time is said once it adds up to that. So either can stand alone: the time, for what
     * was watched before times were counted or only in visits shorter than that; the times, before the time adds up.
     */
    static String watchedLine(boolean radio, int times, long ms) {
        String often = times < 1 ? "" : times == 1 ? I18n.t("once") : I18n.f("%d times", times);
        if (ms < Stats.WATCHED) return I18n.capital(often);
        String time = I18n.f(radio ? "Listened %s" : "Watched %s", duration(ms));
        return often.isEmpty() ? time : time + Channel.KINDS + often;
    }

    /**
     * A line for the song a station plays: one line, scrolling when long (showSong). As high for every song: a line
     * of Japanese or Arabic, say, would be taller than one of Latin letters.
     */
    private TextView songLine(float sp, int padDp) {
        TextView t = marquee(text(sp, Color.WHITE, false), true);
        t.setPadding(dp(2 * padDp), dp(padDp), dp(2 * padDp), dp(padDp));
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setHeight(Math.round(t.getTextSize() * 1.5f) + 2 * dp(padDp));
        t.setVisibility(View.GONE);
        return t;
    }

    /**
     * The song a station plays, under the preview: the song, and its artist under it. Once it has named one their places
     * stay, so nothing moves when songs change, start or end (owner, 2026-12-17); from the start where the "Listened …" line is
     * under them. A station that never names a song has no empty room there, nor has a TV channel.
     */
    private void showSong(Pane p) {
        if (!p.channel.radio) {
            for (View v : new View[]{nowTrack, nowArtist}) show(v, false);
            return;
        }
        String[] song = TextUtils.isEmpty(p.track) ? null : p.song;
        if (song != null) songOf = p.channel.key();
        int none = songOf.equals(p.channel.key()) || nowWatched.getVisibility() != View.GONE ? View.INVISIBLE : View.GONE;
        if (song != null) UiWrites.setIfChanged(nowTrack, "♪  " + song[0]);
        if (song != null && song[1] != null) UiWrites.setIfChanged(nowArtist, song[1]);
        int shown = song != null ? View.VISIBLE : none;
        for (View v : new View[]{nowRule, nowTrack}) if (v.getVisibility() != shown) v.setVisibility(shown);
        int artist = song != null && song[1] == null ? View.INVISIBLE : shown;
        if (nowArtist.getVisibility() != artist) nowArtist.setVisibility(artist);
    }

    // ------------------------------------------------------------------ radio stage & sleep timer

    /** The radio page's song, its artist under it, and the line that parts them from the station; their places stay while there is none. */
    private void showStageSong(Pane p) {
        String[] song = TextUtils.isEmpty(p.track) ? null : p.song;
        if (song != null) UiWrites.setIfChanged(radioStageTrack, song[0]);
        if (song != null && song[1] != null) UiWrites.setIfChanged(radioStageArtist, song[1]);
        radioStageTrack.setVisibility(song != null ? View.VISIBLE : View.INVISIBLE);
        radioStageArtist.setVisibility(song != null && song[1] != null ? View.VISIBLE : View.INVISIBLE);
        radioStageLine.setVisibility(song != null ? View.VISIBLE : View.INVISIBLE);
    }

    /** Loads album artwork when a song provides one, falling back to the station logo and then the mode icon. */
    private void loadRadioArt(ImageView iv, Channel c, String artwork) {
        if (iv == radioStageLogo) stageArtwork = artwork;
        if (artwork != null) images.loadArt(artwork, iv, RADIO_ART_PX, kindIcon(c.radio), c.logo);
        // A TV channel's logo is small here: the picture its row in the lists shows, kept once. A station's is the
        // radio page's, larger.
        else images.load(c.logo, iv, c.radio ? RADIO_ART_PX : ImageLoader.TILE_PX, kindIcon(c.radio));
    }

    /** The side of a station's picture: that of the radio page's on a TV, STAGE_ART_DP, so it needs no scaling there. */
    static final int RADIO_ART_PX = 560;
    private static final int STAGE_ART_DP = 280;
    /** The song's album art the radio page asked for, or null for the station's logo. */
    private String stageArtwork;

    /**
     * The radio page's picture: album art fills its whole box, to the rounded corners, and so does a station's
     * picture that is a square solid to its edges, a cover of its own; any other logo (or the icon in place of one)
     * sits on the box's tile with a margin.
     */
    private void fitStageArt() {
        Drawable now = radioStageLogo.getDrawable();
        boolean art = now == stageShown ? stageShownArt // the same picture again: looked at already
                // A song's art that came: when it can't be had and the station has no picture, its place is taken
                // by the icon, which is no art.
                : stageArtwork != null && now instanceof BitmapDrawable && ImageLoader.key(stageArtwork, RADIO_ART_PX).equals(radioStageLogo.getTag())
                || fillsSquare(now);
        if (now != stageShown) stageColor = glowOf(now);
        if (now != stageShown && stageShown != null && now != null && radioStage.isShown()) {
            // The picture before stays on top, as it looked, and fades away over the new one, the glow going along.
            styleStageArt(radioStageLogoBefore, stageShownArt);
            radioStageLogoBefore.setImageDrawable(stageShown);
            radioStageLogoBefore.animate().cancel();
            radioStageLogoBefore.setAlpha(1f);
            radioStageLogoBefore.setVisibility(View.VISIBLE);
            int from = radioStageGlow.color(), to = stageColor;
            radioStageLogoBefore.animate().alpha(0f).setDuration(STAGE_ART_FADE_MS).withEndAction(this::endStageArtFade)
                    .setUpdateListener(from == to ? null : fade -> radioStageGlow.between(from, to, fade.getAnimatedFraction()));
        } else if (radioStageLogoBefore.getVisibility() != View.VISIBLE) {
            radioStageGlow.show(stageColor);
        }
        stageShown = now;
        stageShownArt = art;
        styleStageArt(radioStageLogo, art);
    }

    /** Whether a picture is a square solid to its edges ({@link LogoShade#fillsSquare}); an icon never is. */
    private static boolean fillsSquare(Drawable d) {
        if (!(d instanceof BitmapDrawable)) return false;
        Bitmap b = ((BitmapDrawable) d).getBitmap();
        if (b == null || b.isRecycled()) return false;
        return !b.hasAlpha() ? LogoShade.fillsSquare(b.getWidth(), b.getHeight(), (x, y) -> 0xFF000000)
                : LogoShade.fillsSquare(b.getWidth(), b.getHeight(), b::getPixel);
    }

    /** The colour a picture glows in; the app's blue for the icon in place of one, and for one in black and white. */
    private static int glowOf(Drawable d) {
        Bitmap b = d instanceof BitmapDrawable ? ((BitmapDrawable) d).getBitmap() : null;
        int glow = b == null || b.isRecycled() ? 0 : LogoShade.glow(b.getWidth(), b.getHeight(), b::getPixel);
        return glow != 0 ? glow : StageGlow.PLAIN;
    }

    static final long STAGE_ART_FADE_MS = 450;
    /** What the radio page's picture showed last, and whether it was album art: what fades away when it changes. */
    private Drawable stageShown;
    private boolean stageShownArt;
    private ImageView radioStageLogoBefore;

    private void endStageArtFade() {
        radioStageLogoBefore.setVisibility(View.GONE);
        radioStageLogoBefore.setImageDrawable(null); // the bitmap isn't held for nothing
        radioStageGlow.show(stageColor); // also when the fade was cut short
    }

    private void styleStageArt(ImageView iv, boolean art) {
        int pad = art ? 0 : dp(16);
        iv.setPadding(pad, pad, pad, pad); // nothing happens when they are the same
        iv.setScaleType(art ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_CENTER);
    }

    private void buildRadioStage() {
        radioStage = new FrameLayout(this);
        radioStage.setBackground(radioStageGlow = new StageGlow());
        radioStage.setVisibility(View.GONE);

        // Owner (2026-12-29, of five mock-ups): a glow in the picture's colour, the picture, and beside it the song first,
        // then the station; the clock in a corner. All of it shifts together each minute.
        radioStageBody = new FrameLayout(this);
        LinearLayout row = hbox();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(90), 0, dp(90), 0);

        FrameLayout artBox = new FrameLayout(this);
        artBox.setBackground(round(PANEL, 0, 0));
        artBox.setClipToOutline(true); // album art is cut to the box's rounded corners
        artBox.setElevation(dp(12));
        radioStageLogo = new ImageView(this);
        styleStageArt(radioStageLogo, false);
        artBox.addView(radioStageLogo, new FrameLayout.LayoutParams(MATCH, MATCH));
        radioStageLogoBefore = new ImageView(this); // the picture before, fading out over the new one
        radioStageLogoBefore.setVisibility(View.GONE);
        artBox.addView(radioStageLogoBefore, new FrameLayout.LayoutParams(MATCH, MATCH));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(STAGE_ART_DP), dp(STAGE_ART_DP));
        alp.rightMargin = dp(50);
        row.addView(artBox, alp);

        // The song, its artist and the line under them keep their places while a station names none (owner, 2026-12-17).
        LinearLayout words = vbox();
        radioStageTrack = songLine(SONG_SP, 0);
        radioStageTrack.setTypeface(Palette.Type.STRONG);
        words.addView(radioStageTrack, new LinearLayout.LayoutParams(MATCH, WRAP)); // as wide for every song
        radioStageArtist = songLine(HEADING_SP, 0);
        radioStageArtist.setTextColor(TEXT);
        words.addView(radioStageArtist, new LinearLayout.LayoutParams(MATCH, WRAP));
        radioStageLine = new View(this);
        radioStageLine.setBackgroundColor(0x29FFFFFF);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(MATCH, dp(1));
        llp.topMargin = llp.bottomMargin = dp(18);
        words.addView(radioStageLine, llp);
        radioStageName = marquee(text(POPUP_TITLE_SP, TEXT, true), true);
        words.addView(radioStageName);
        radioStageMeta = marquee(text(VALUE_SP, STAGE_MUTED, false), true); // one line: nothing below it moves
        radioStageMeta.setPadding(0, dp(6), 0, 0);
        words.addView(radioStageMeta);
        radioStageWatched = text(NOTE_SP, STAGE_MUTED, false);
        radioStageWatched.setSingleLine(true);
        radioStageWatched.setPadding(0, dp(6), 0, 0);
        radioStageWatched.setVisibility(View.GONE);
        words.addView(radioStageWatched);
        row.addView(words, new LinearLayout.LayoutParams(0, WRAP, 1));
        radioStageBody.addView(row, new FrameLayout.LayoutParams(MATCH, MATCH));

        radioStageClock = text(VALUE_SP, STAGE_MUTED, false);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(WRAP, WRAP, StreamHealth.gravity(stageClockCorner()));
        clp.setMargins(dp(40), dp(32), dp(40), dp(32));
        radioStageBody.addView(radioStageClock, clp);
        radioStage.addView(radioStageBody, new FrameLayout.LayoutParams(MATCH, MATCH));
    }

    /** The quieter words on the radio page: paler than MUTED, to be read on its glow too. */
    private static final int STAGE_MUTED = 0xFFB4BDC8;

    /** The corner of the radio page's clock: the first that no tile of readings shows in. */
    private String stageClockCorner() {
        for (String corner : new String[]{"top-right", "top-left"}) if (!readingsIn(corner)) return corner;
        return "bottom-right";
    }

    /** The clock goes out of the way of Stream health and Device status, and back when they leave its corner. */
    private void placeStageClock() {
        if (radioStageClock == null) return; // still being built
        int gravity = StreamHealth.gravity(stageClockCorner());
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) radioStageClock.getLayoutParams();
        if (lp.gravity == gravity) return;
        lp.gravity = gravity;
        radioStageClock.setLayoutParams(lp);
    }

    /** Whether radioStageTick is waiting to run: a stage updated more often than each minute must not put it off. */
    private boolean radioStageTickPending;

    private void stopRadioStageTick() {
        if (!radioStageTickPending) return;
        ui.removeCallbacks(radioStageTick);
        if (radioStageBody != null) radioStageBody.animate().cancel();
        radioStageTickPending = false;
    }

    private final Runnable radioStageTick = new Runnable() {
        @Override
        public void run() {
            radioStageTickPending = false;
            if (stopped || radioStage == null || radioStage.getVisibility() != View.VISIBLE) return;
            updateRadioStageClock();
            // A shift every minute against OLED burn-in on long listening, too small and slow to notice (owner, 2026-12-17).
            int[] o = STAGE_DRIFT_DP[(++radioDriftStep) % STAGE_DRIFT_DP.length];
            radioStageBody.animate().translationX(dp(o[0])).translationY(dp(o[1])).setDuration(STAGE_DRIFT_MS).start();
        }
    };

    private void updateRadioStageClock() {
        if (stopped || radioStageClock == null || radioStage.getVisibility() != View.VISIBLE) return; // updateRadioStage() catches up
        String clock = clock(System.currentTimeMillis()); // as the Guide shows it: 12 or 24 hours, as the TV is set
        String sleep = sleepBadge();
        UiWrites.setIfChanged(radioStageClock, sleep != null ? clock + "   ·   " + sleep : clock);
        if (!radioStageTickPending) { // already on its way: a new track doesn't put off the minute's shift
            ui.postDelayed(radioStageTick, Util.untilNext(System.currentTimeMillis(), Util.MINUTE_MS)); // the clock turns with the minute
            radioStageTickPending = true;
        }
    }

    private void updateRadioStage() {
        if (radioStage == null) return;
        Pane p = active();
        Channel current = p.channel;
        boolean show = fullscreen && !multiView() && current != null && current.radio && !p.failed;
        radioStage.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show && radioStageLogoBefore.getVisibility() == View.VISIBLE) { // no fading on a hidden page
            radioStageLogoBefore.animate().cancel();
            endStageArtFade();
        }
        for (Pane each : panes) {
            boolean staged = show && each == p;
            each.status.setTranslationY(staged ? root.getHeight() * 0.4f : 0); // below the details
            // The stage is opaque: nothing of the pane under it is drawn (its black, its cover, its logo). Fully see-through
            // views are skipped when drawing; their own showing and hiding stays as it is.
            each.box.setBackground(staged ? null : each.black);
            each.cover.setAlpha(staged ? 0f : 1f);
            each.staged = staged;
            each.dimLogo();
        }
        if (!show) {
            stopRadioStageTick();
            radioStageBody.setTranslationX(0);
            radioStageBody.setTranslationY(0);
            return;
        }
        if (radioStage.getParent() != p.box) { // above the pane's picture and logo, below its messages
            if (radioStage.getParent() != null) ((ViewGroup) radioStage.getParent()).removeView(radioStage);
            p.box.addView(radioStage, p.box.indexOfChild(p.spinner), new FrameLayout.LayoutParams(MATCH, MATCH));
        }
        UiWrites.setIfChanged(radioStageName, current.name + (channelGroups.contains(current.key()) ? "  📁" : ""));
        UiWrites.setIfChanged(radioStageMeta, current.meta(p.sourceIndex));
        loadRadioArt(radioStageLogo, current, p.trackArtwork);
        showWatched(radioStageWatched, current, View.INVISIBLE); // full screen's info has none for a station
        showStageSong(p);
        updateRadioStageClock();
    }

    private static final int[] SLEEP_PRESETS = {0, 15, 30, 45, 60, 90};

    private int sleepMinutesLeft() {
        if (sleepEndAt <= 0) return 0;
        long rem = sleepEndAt - SystemClock.elapsedRealtime();
        return rem <= 0 ? 0 : (int) Math.ceil(rem / 60_000.0);
    }

    private String sleepBadge() {
        int left = sleepMinutesLeft();
        return left > 0 ? "🌙 " + duration(left * 60_000L) : null;
    }

    private String sleepTimerValueLabel() {
        int left = sleepMinutesLeft();
        return (left > 0 ? timeLeft(left) : I18n.t("Off")) + "  ›";
    }

    private void setSleepTimer(int minutes) {
        if (minutes <= 0 && sleepEndAt <= 0) { // off as it was: nothing to show anew, or to tell the website
            toast(I18n.t("Sleep timer off"));
            return;
        }
        ui.removeCallbacks(sleepTick);
        sleepWarned = false;
        if (minutes <= 0) {
            sleepEndAt = 0;
            toast(I18n.t("Sleep timer off"));
        } else {
            sleepEndAt = SystemClock.elapsedRealtime() + minutes * 60_000L;
            ui.postDelayed(sleepTick, 15_000);
            toast(I18n.f("Sleep timer: %d min", minutes));
        }
        sleepShown = SLEEP_NOT_SHOWN;
        showSleepLeft();
    }

    /** The minutes left that the screens and the website last showed (SLEEP_NOT_SHOWN: none yet). */
    private int sleepShown = SLEEP_NOT_SHOWN;
    private static final int SLEEP_NOT_SHOWN = -1;
    /** Brings the Sleep timer row in Settings up to date. */
    private Runnable sleepRowRefresh;

    /**
     * Shows the minutes the sleep timer has left, in its Settings row, on the website and under the radio clock.
     * Does nothing while they still show it: the timer ticks more often than the minute turns.
     */
    private void showSleepLeft() {
        int left = sleepMinutesLeft();
        if (left == sleepShown) return;
        sleepShown = left;
        if (sleepRowRefresh != null) sleepRowRefresh.run();
        site.revisions.settingsChanged();
        updateRadioStageClock();
    }

    /** Settings → Sleep timer: the presets as a list, the one running ticked. */
    private void showSleepTimerList(View row) {
        showListPicker(option("Sleep timer"), sleepChoices(), 0, sleepChoice(), val -> setSleepTimer(Integer.parseInt(val)), row);
    }

    private List<String[]> sleepChoices() {
        List<String[]> items = new ArrayList<>();
        for (int m : SLEEP_PRESETS) {
            String l = m == 0 ? I18n.t("Off") : I18n.f("%d min", m);
            items.add(new String[]{String.valueOf(m), l, l});
        }
        return items;
    }

    /** The shortest choice that is at least as long as what is left. */
    private String sleepChoice() {
        int left = sleepMinutesLeft();
        for (int m : SLEEP_PRESETS) if (left > 0 && left <= m) return String.valueOf(m);
        return "0";
    }

    /** Whether a sleep timer set to end at endAt (0: none) ran out while WorldTV was off screen. */
    static boolean sleepRanOutAway(long endAt, long now) {
        return endAt > 0 && endAt <= now;
    }

    /**
     * Back on screen. The sleep timer doesn't run while WorldTV is away: nothing plays then. One that ran out
     * meanwhile is simply over (whoever opens WorldTV again finds it as it was left, multi-view too); one that
     * hasn't goes on counting.
     */
    private void resumeSleepTimer() {
        if (sleepEndAt <= 0) return;
        ui.removeCallbacks(sleepTick);
        if (sleepRanOutAway(sleepEndAt, SystemClock.elapsedRealtime())) {
            sleepEndAt = 0;
            sleepWarned = false;
            showSleepLeft();
            refreshSettingsRows();
        } else ui.post(sleepTick);
    }

    private final Runnable sleepTick = new Runnable() {
        @Override
        public void run() {
            if (sleepEndAt <= 0) return;
            long rem = sleepEndAt - SystemClock.elapsedRealtime();
            if (rem <= 0) {
                sleepEndAt = 0;
                sleepWarned = false;
                pauseAsked();
                if (multiView()) exitSplitScreen(true);
                active().halt(I18n.t("Sleep timer ended  ·  Press OK or Play to resume"));
                updateKeepScreenOn();
                refreshSettingsRows();
                updateRadioStage();
                return;
            }
            if (rem <= 60_000 && !sleepWarned) {
                sleepWarned = true;
                toast(I18n.t("Sleep timer: stopping in 1 minute"));
            }
            showSleepLeft();
            ui.postDelayed(this, Math.min(15_000, Math.max(1000, rem)));
        }
    };

    // ------------------------------------------------------------------ layout of the player

    /**
     * Caption text size (sp) for a pane this wide: 26 across the whole screen. Smaller panes get smaller text, but
     * by the square root of their share, not in step with it, so captions stay readable from the sofa in
     * multi-view (half the screen: 18, a side stream: 15, never less).
     */
    static int captionSize(int width, int screenWidth) {
        return captionSize(width, screenWidth, 26, 15);
    }

    /** The same for a pane {@code width} wide out of {@code whole}, whose captions take {@code fullSp} at full width. */
    static int captionSize(int width, int whole, int fullSp, int minSp) {
        return Math.max(minSp, Math.round(fullSp * (float) Math.sqrt((float) width / Math.max(1, whole))));
    }

    /**
     * How far captions at the top or bottom sit from that edge of their pane. {@code band} is the black band the
     * picture leaves on that side. When it holds a two-line caption ({@code block}) with a {@code gap} either side,
     * the captions go there, just past the picture, covering none of it; otherwise they sit {@code inset} inside
     * the picture's edge, not over the band.
     */
    static int captionMargin(int band, int block, int gap, int inset) {
        return band >= block + 2 * gap ? band - gap - block : band + inset;
    }

    /** Captions' size in the preview: one stream there, or each of several. */
    private static final int PREVIEW_CAPTION_SP = 15;

    /** Multi-view's layout, made small: where each stream goes inside the preview (or the Guide's corner). */
    private View previewSlot() {
        return guideShowing() ? guideSlot : previewSlot;
    }

    private int previewWidth() {
        return Math.max(2, previewSlot().getWidth());
    }

    private int[][] previewRects() {
        int[] a = new int[2], b = new int[2];
        View slot = previewSlot();
        slot.getLocationInWindow(a);
        root.getLocationInWindow(b);
        int[][] r = multiLayout.rects(Math.max(2, slot.getWidth()), Math.max(2, slot.getHeight()), splitCount);
        for (int[] one : r) {
            one[0] += a[0] - b[0];
            one[1] += a[1] - b[1];
        }
        return r;
    }

    private void layoutPlayer() {
        int rw = Math.max(2, root.getWidth()), rh = Math.max(2, root.getHeight());
        int[][] rects = fullscreen && multiView() ? multiLayout.rects(rw, rh, splitCount) : null;
        int[][] small = !fullscreen && multiView() ? previewRects() : null;
        for (int i = 0; i < panes.length; i++) {
            Pane p = panes[i];
            if (i >= splitCount) {
                p.box.setVisibility(View.GONE);
                continue;
            }
            int[] tile = rects != null ? rects[i] : small != null ? small[i] : null;
            p.limitTo(tile == null ? 0 : MultiLayout.videoHeight(tile, rw, splitCount));
            if (rects != null) {
                int[] r = rects[i];
                p.place(r[0], r[1], r[2], r[3], captionSize(MultiLayout.pictureWidth(r), rw));
            } else if (small != null) {
                int[] r = small[i];
                p.place(r[0], r[1], r[2], r[3], captionSize(MultiLayout.pictureWidth(r), previewWidth(), PREVIEW_CAPTION_SP, 10));
            } else if (fullscreen) {
                p.place(0, 0, MATCH, MATCH, 26);
            } else {
                int[] a = new int[2], b = new int[2];
                View slot = previewSlot();
                slot.getLocationInWindow(a);
                root.getLocationInWindow(b);
                p.place(a[0] - b[0], a[1] - b[1], Math.max(1, slot.getWidth()), Math.max(1, slot.getHeight()), PREVIEW_CAPTION_SP);
            }
        }
        syncReadings();
    }

    // ------------------------------------------------------------------ stream health

    /**
     * Stream health is one tile for the whole screen, in the chosen corner of it. In multi-view it shows the
     * readings of the highlighted stream and moves on with the highlight.
     */
    private TextView healthTile;
    /** Minimum lines held steady in multi-view so switching panes never changes the tile's height. */
    private int healthMinLines;
    /** The pane whose readings the tile shows; null while it is hidden. */
    private Pane healthPane;

    private final Runnable healthTick = new Runnable() {
        @Override
        public void run() {
            if (healthPane != null) healthPane.sampleHealth();
            ui.postDelayed(this, 1000);
        }
    };

    private boolean healthShown() {
        return on("health", false);
    }

    private String healthCorner() {
        return StreamHealth.corner(setting("healthCorner", StreamHealth.DEFAULT_CORNER));
    }

    /** The gap (dp) between a tile of readings and the screen's edges, and between two tiles in one corner. */
    private static final int READINGS_MARGIN_DP = 14, READINGS_GAP_DP = 8;

    /** A tile of readings in a corner of the screen, hidden until it is asked for: Stream health's and Device status' look. */
    private TextView readingsTile(String corner) {
        TextView tile = text(12, TEXT, false);
        tile.setBackground(round(Palette.alpha(BG, 0xB3), 0x33FFFFFF, dp(1)));
        tile.setPadding(dp(10), dp(6), dp(10), dp(6));
        tile.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(WRAP, WRAP, StreamHealth.gravity(corner));
        int margin = dp(READINGS_MARGIN_DP);
        lp.setMargins(margin, margin, margin, margin);
        root.addView(tile, lp);
        return tile;
    }

    private void buildHealthTile() {
        healthTile = readingsTile(StreamHealth.DEFAULT_CORNER);
        // Its size follows the readings: it moves out of the way of what is near it again.
        healthTile.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (multiView() && healthTile.getLineCount() > healthMinLines) {
                healthMinLines = healthTile.getLineCount();
                healthTile.setMinLines(healthMinLines);
            }
            liftReadings();
        });
        deviceTile = readingsTile(DeviceStatus.DEFAULT_CORNER);
        deviceTile.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            // As wide as it has been: a reading that gets a digit shorter doesn't make it jump.
            if (deviceShowing && r - l > deviceTile.getMinWidth()) deviceTile.setMinWidth(r - l);
            liftReadings();
        });
    }

    /** Both tiles of readings follow the screen: they show only in full screen while WorldTV is on screen. */
    private void syncReadings() {
        syncHealth();
        syncDevice();
    }

    /** Readings show, and are sampled, only in full screen while WorldTV is on screen: for the highlighted stream. */
    private void syncHealth() {
        ui.removeCallbacks(healthTick);
        Pane shown = healthShown() && fullscreen && !stopped && current() != null ? active() : null;
        if (healthPane != null && healthPane != shown) healthPane.health.suspend(); // its next sample starts anew
        healthPane = shown;
        if (shown == null) {
            healthTile.setVisibility(View.GONE);
            liftReadings(); // Device status, when it was beside these, goes back to its corner
            return;
        }
        placeHealth();
        healthTile.setVisibility(View.VISIBLE);
        healthTick.run();
        liftReadings();
    }

    // ------------------------------------------------------------------ device status

    /**
     * Device status is a tile like Stream health's, for the TV itself (CPU, memory, network, storage, heat): one for
     * the whole screen, in its own corner. Stream health never moves for it: in the same corner, Device status goes
     * below it at the top and above it at the bottom.
     */
    private TextView deviceTile;
    private final DeviceStatus device = new DeviceStatus();
    /** The tile shows and is being sampled; it is in Stream health's corner, where it is at least as wide. */
    private boolean deviceShowing, deviceShared;

    private final Runnable deviceTick = new Runnable() {
        @Override
        public void run() {
            sampleDevice();
            ui.postDelayed(this, DeviceStatus.EVERY_MS);
        }
    };

    private boolean deviceShown() {
        return on("device", false);
    }

    private String deviceCorner() {
        return StreamHealth.corner(setting("deviceCorner", DeviceStatus.DEFAULT_CORNER), DeviceStatus.DEFAULT_CORNER);
    }

    /** Device status shows, and is sampled, only in full screen while WorldTV is on screen: it is the TV's, whatever plays. */
    private void syncDevice() {
        boolean show = deviceShown() && fullscreen && !stopped;
        if (show != deviceShowing) {
            deviceShowing = show;
            ui.removeCallbacks(deviceTick);
            if (!show) {
                deviceTile.setVisibility(View.GONE);
                deviceTile.setMinWidth(0);
                device.suspend(); // its next sample starts anew
                liftReadings(); // the radio page's clock may have its corner
                return;
            }
            deviceTile.setVisibility(View.VISIBLE);
            deviceTick.run();
        }
        placeDevice();
    }

    /** Reads the TV once, into the Device status tile. Called only while it shows. */
    private void sampleDevice() {
        device.sample(this);
        android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder();
        readingsTitle(b, "Device status", device.state.label, device.state.color);
        for (Map.Entry<String, String> row : device.rows.entrySet()) readingsRow(b, row.getKey(), row.getValue());
        UiWrites.setIfChanged(deviceTile, b);
    }

    /** Its corner, or the one across from it while a pop-up covers the right side; never wider than half the screen. */
    private void placeDevice() {
        if (!deviceShowing) return;
        int screen = root.getWidth() > 0 ? root.getWidth() : getResources().getDisplayMetrics().widthPixels;
        int widest = DeviceStatus.maxWidth(screen, dp(READINGS_MARGIN_DP), dp(READINGS_GAP_DP));
        if (deviceTile.getMaxWidth() != widest) {
            deviceTile.setMinWidth(0);
            deviceTile.setMaxWidth(widest);
        }
        int gravity = StreamHealth.gravity(StreamHealth.shownCorner(deviceCorner(), rightCovered()));
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) deviceTile.getLayoutParams();
        if (lp.gravity != gravity) {
            lp.gravity = gravity;
            deviceTile.setMinWidth(0); // another corner: as wide as its own readings again
            deviceTile.setLayoutParams(lp);
        }
        liftReadings();
    }

    /** A tile's first line: what it is, in bold, then how things are, in that state's colour. */
    private static void readingsTitle(android.text.SpannableStringBuilder b, String name, String state, int color) {
        b.append(I18n.t(name), new android.text.style.StyleSpan(Typeface.BOLD), 0);
        b.append("  ");
        b.append("● " + I18n.t(state), new android.text.style.ForegroundColorSpan(color), 0);
    }

    /** A reading on a line of its own: its name (already in the menu language), muted, then its value. Nothing for no value. */
    private static void readingsRow(android.text.SpannableStringBuilder b, String name, String value) {
        if (value == null || value.isEmpty()) return;
        b.append('\n');
        b.append(name, new android.text.style.ForegroundColorSpan(MUTED), 0);
        b.append("  ").append(value);
    }

    /** The options or the channel pop-up cover the right side: tiles of readings there show across from it meanwhile. */
    private boolean rightCovered() {
        return quickMenuShowing() || splitPickerShowing();
    }

    /** How far from its left the screen is free for readings: all of it, or up to the pop-up on the right while one is open. */
    private int freeWidth() {
        FrameLayout over = quickMenuShowing() ? quickMenuOverlay : splitPickerShowing() ? splitPickerOverlay : null;
        if (over == null) return root.getWidth();
        FrameLayout.LayoutParams panel = (FrameLayout.LayoutParams) over.getChildAt(0).getLayoutParams(); // sidePanel's
        return root.getWidth() - panel.width - panel.rightMargin;
    }

    /** A tile of readings is chosen for this corner. */
    private boolean readingsIn(String corner) {
        return healthShown() && StreamHealth.shownCorner(healthCorner(), rightCovered()).equals(corner)
                || deviceShown() && StreamHealth.shownCorner(deviceCorner(), rightCovered()).equals(corner);
    }

    /** A pop-up came to cover the right side, or left it: both tiles go to where they show now. */
    private void placeReadings() {
        placeHealth();
        placeDevice();
    }

    /** The readings' corner, or the one across from it while the options or the channel pop-up cover the right side. */
    private void placeHealth() {
        if (healthPane == null) return; // not showing
        int gravity = StreamHealth.gravity(StreamHealth.shownCorner(healthCorner(), rightCovered()));
        boolean multi = multiView();
        int width = multi ? Math.min(dp(StreamHealth.MULTI_VIEW_WIDTH_DP),
                root.getWidth() > 0 ? Math.max(dp(200), root.getWidth() * 2 / 5) : dp(StreamHealth.MULTI_VIEW_WIDTH_DP)) : WRAP;
        int lines = multi ? Math.max(healthMinLines, StreamHealth.multiViewLines(VolumeLeveler.enabled) + maxExtraPaneNameLines(width)) : 0;
        healthMinLines = lines;
        if (healthTile.getMinLines() != lines) healthTile.setMinLines(lines);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) healthTile.getLayoutParams();
        if (lp.gravity == gravity && lp.width == width) return;
        lp.gravity = gravity;
        lp.width = width;
        healthTile.setLayoutParams(lp);
    }

    /** Extra wrapped lines beyond 1 needed by the longest channel name currently in multi-view. */
    private int maxExtraPaneNameLines(int tileWidth) {
        int inner = Math.max(1, tileWidth - healthTile.getPaddingLeft() - healthTile.getPaddingRight());
        android.text.TextPaint paint = healthTile.getPaint();
        int extra = 0;
        for (int i = 0; i < splitCount; i++) {
            Channel c = panes[i].channel;
            if (c == null || c.name == null || c.name.isEmpty()) continue;
            float w = paint.measureText(c.name) * 1.15f;
            extra = Math.max(extra, Math.max(1, (int) Math.ceil(w / inner)) - 1);
        }
        return extra;
    }

    /** Captions and readings move out of the way of the bars that come and go. */
    private void liftOverlays() {
        liftCaptions();
        liftReadings();
        placeBusyNote();
    }

    /**
     * Readings stay in their corner of the screen, moved only out of the way of what comes and goes there:
     * the info bar below, and in multi-view the streams' names at their top left. Stream health first, as if it
     * were alone: Device status never moves it.
     */
    private void liftReadings() {
        if (healthTile == null || deviceTile == null) return; // still being built
        placeStageClock();
        float shift = 0;
        if (healthTile.getVisibility() == View.VISIBLE) {
            if (healthCorner().startsWith("bottom")) {
                View below = barBelow();
                if (below != null) shift = -below.getHeight();
                // Over the name of a stream it would cover there (multi-view's small streams), when there is room above it.
                beside.clear();
                namesShown();
                float[] tile = {healthTile.getLeft(), healthTile.getTop(), healthTile.getRight(), healthTile.getBottom()};
                float over = DeviceStatus.clear(tile, shift, true, beside, false);
                if (DeviceStatus.fits(tile, over, 0, root.getHeight())) shift = over;
            } else {
                beside.clear();
                namesShown();
                for (float[] name : beside) {
                    if (name[0] < healthTile.getRight() && name[2] > healthTile.getLeft()
                            && name[1] < healthTile.getBottom() && name[3] > healthTile.getTop()) {
                        shift = Math.max(shift, name[3] + name[4] - healthTile.getTop());
                    }
                }
            }
        }
        if (healthTile.getTranslationY() != shift) healthTile.setTranslationY(shift);
        liftDevice();
    }

    /** The bar along the bottom of full screen while it is up (the channel's, or multi-view's keys); null otherwise. */
    private View barBelow() {
        View below = multiView() ? splitBar : infoBar;
        return below != null && below.getVisibility() == View.VISIBLE ? below : null;
    }

    /** What a tile of readings may not cover, each {left, top, right, bottom, the gap to keep}; filled anew for each. */
    private final List<float[]> beside = new ArrayList<>();

    private void keepClearOf(View v, float x, float y, int gap) {
        if (v.getVisibility() == View.VISIBLE && v.getWidth() > 0) beside.add(new float[]{x, y, x + v.getWidth(), y + v.getHeight(), gap});
    }

    /** Multi-view's names of its streams, those that show, are kept clear of. */
    private void namesShown() {
        for (int i = 0; i < splitCount && multiView(); i++) {
            View box = panes[i].box, name = panes[i].badge;
            keepClearOf(name, box.getX() + name.getLeft(), box.getY() + name.getTop(), dp(6));
        }
    }

    /**
     * Device status goes where Stream health, the streams' names and the bar along the bottom
     * leave it room: from its corner it steps past whatever it would cover (down from a top corner, up from a
     * bottom one), and where that column has no room for it, beside the column (DeviceStatus.place). With no room
     * there either it waits unseen, still read, and is back as soon as there is room. In Stream health's corner it
     * is at least as wide.
     */
    private void liftDevice() {
        if (!deviceShowing) return;
        String at = StreamHealth.shownCorner(deviceCorner(), rightCovered());
        boolean bottom = at.startsWith("bottom"), health = healthTile.getVisibility() == View.VISIBLE;
        beside.clear();
        if (health) keepClearOf(healthTile, healthTile.getX(), healthTile.getY(), dp(READINGS_GAP_DP));
        namesShown();
        View below = barBelow();
        float[] tile = {deviceTile.getLeft(), deviceTile.getTop(), deviceTile.getRight(), deviceTile.getBottom()};
        float start = bottom && below != null ? -below.getHeight() : 0;
        float[] to = DeviceStatus.place(tile, start, bottom, at.endsWith("right"), beside, dp(READINGS_GAP_DP),
                new float[]{0, 0, freeWidth(), below != null ? below.getY() : root.getHeight()});
        float sideways = to == null ? 0 : to[0], down = to == null ? start : to[1];
        if (deviceTile.getTranslationX() != sideways) deviceTile.setTranslationX(sideways);
        if (deviceTile.getTranslationY() != down) deviceTile.setTranslationY(down);
        int see = to != null ? View.VISIBLE : View.INVISIBLE;
        if (deviceTile.getVisibility() != see) deviceTile.setVisibility(see);
        boolean shared = health && at.equals(StreamHealth.shownCorner(healthCorner(), rightCovered()));
        int was = deviceTile.getMinWidth();
        if (deviceShared && !shared) deviceTile.setMinWidth(0); // by itself again: as wide as its own readings
        deviceShared = shared;
        int least = shared ? Math.min(healthTile.getWidth(), deviceTile.getMaxWidth()) : 0;
        if (deviceTile.getMinWidth() < least) deviceTile.setMinWidth(least);
        // Set while the screen is being laid out, a width waits for the next layout, which only the next reading would bring.
        if (deviceTile.getMinWidth() != was && root.isInLayout()) deviceTile.post(deviceTile::requestLayout);
    }

    /** A tile of readings' row in the options: whether it shows; OK opens its own rows. */
    private void addReadingsRow(String name, boolean shown, Runnable open) {
        quickRow(option(name), I18n.t(shown ? "On" : "Off"), open);
    }

    /** Stream health's own submenu, like Closed captions: the same rows as in Settings. */
    private void showHealthMenu(int focus) {
        showReadingsMenu("Stream health", "Stream health position", "health", healthShown(), healthCorner(),
                this::syncHealth, this::showHealthMenu, this::chooseHealthCorner, focus);
    }

    /** Device status' own submenu, as Stream health's. */
    private void showDeviceMenu(int focus) {
        showReadingsMenu("Device status", "Device status position", "device", deviceShown(), deviceCorner(),
                this::syncDevice, this::showDeviceMenu, this::chooseDeviceCorner, focus);
    }

    /** A tile of readings' rows in the options: on or off (kept as {@code key}), and its corner. */
    private void showReadingsMenu(String name, String position, String key, boolean shown, String corner, Runnable sync,
                                  java.util.function.IntConsumer reopen, Runnable chooseCorner, int focus) {
        openSubMenu(option(name), key, reopen);
        quickRow(I18n.t(name), I18n.t(shown ? "On" : "Off"), () -> {
            prefs.edit().putString("set_" + key, shown ? "off" : "on").apply();
            sync.run();
            refreshSettingsRows();
            reopen.accept(0);
        });
        if (shown) quickRow(I18n.t(position), choiceLabel(StreamHealth.cornerName(corner)), chooseCorner); // as in Settings (owner, 2026-12-29)
        quickMenuRows.getChildAt(Math.min(focus, quickMenuRows.getChildCount() - 1)).requestFocus();
    }

    /** What the keys of the settings start with that the options' open submenu is about. */
    private String subMenuOf;

    /**
     * A setting was changed on the website: the options say so where they show it, their own rows, the submenu it is
     * in, or that submenu's list of choices, which goes back to it (its setting can be gone). No other setting makes
     * them again.
     */
    private void optionsFollow(String key) {
        if (!quickMenuShowing()) return;
        if (subMenuReturnRow < 0) {
            if (key.equals("health") || key.equals("device") || key.equals("captions")) optionsChanged();
        } else if (key.startsWith(subMenuOf)) {
            optionsOld = anyOverlayOverGuide(); // what is over them keeps the highlight: when it closes, then
            if (!optionsOld) refillSubMenu();
        }
    }

    /** Makes the open submenu again, with the highlight on the row it was on, or that its list of choices came from. */
    private void refillSubMenu() {
        subMenu.accept(Math.max(0, choiceReturnRow >= 0 ? choiceReturnRow : quickMenuRows.indexOfChild(getCurrentFocus())));
    }

    /** Opens a submenu of the options pop-up; BACK goes back to the row it was opened from. */
    private void openSubMenu(String title, String of, java.util.function.IntConsumer reopen) {
        if (subMenuReturnRow < 0) subMenuReturnRow = Math.max(0, quickMenuRows.indexOfChild(getCurrentFocus()));
        choiceReturnRow = -1;
        subMenu = reopen;
        subMenuOf = of;
        quickMenuHead(title);
        quickMenuRows.removeAllViews();
    }

    private void previewFullscreen() {
        rememberGuideFocus();
        enterFullscreen();
        previewKey = current().key();
    }

    /** What played when ▶ went to full screen from a list: with that still on, leaving goes back to the row that was lit, not to the one that plays. */
    private String rowKeptFor;

    /** Whether the preview has something to go to full screen with: not before anything was chosen, nor while it asks for a channel again (Play the preview at start off). */
    private boolean previewPlays() {
        return current() != null && !(paused && notPlaying().contentEquals(active().status.getText()));
    }

    private void enterFullscreen() {
        if (current() == null) return;
        rowKeptFor = null;
        browsePill.open(false); // BACK finds the box folded
        previewKey = null;
        fullscreen = true;
        busy.allow(false);
        applyVolume();
        coverBrowse();
        layoutPlayer();
        updateRadioStage();
        playerFocus.setVisibility(View.VISIBLE);
        playerFocus.requestFocus();
        for (int i = 0; i < splitCount; i++) panes[i].screenChanged();
        if (multiView()) showSplitBar(); // back from the preview: which one has the sound
        else showInfo();
    }

    private void exitFullscreen() {
        if (multiView()) { // the streams stay, in the preview; their names, outline and keys are full screen's
            hideSplitPicker();
            ui.removeCallbacks(hideSplitBar);
            splitOutline.clear();
            hideSplitHud();
        }
        hideQuickMenu();
        fullscreen = false;
        busy.allow(true);
        applyVolume();
        ui.removeCallbacks(hideInfo);
        setInfoVisible(false);
        updateRadioStage();
        for (int i = 0; i < splitCount; i++) panes[i].screenChanged();
        coverBrowse();
        boolean stay = rowKeptFor != null && current() != null && rowKeptFor.equals(current().key());
        // Only the page: the Guide is listed again as it comes back (showGuide), and the globe as it opens.
        if (pickerFiltersChanged || clockListOld) {
            stay = false;
            pickerFiltersChanged = clockListOld = false;
            if (onSearchPage()) reopenCurrentGroup();
        }
        layoutPlayer();
        // The ▶ and marks left alone in full screen. A list put in order again has just made its rows anew.
        if (refreshPlayedOrder()) stay = false;
        else refreshVisibleChannelRows(channelList, shownCountries, shown, ROW_PLAYING | ROW_GROUP | ROW_META, null);
        updateNowPlaying(); // another pane can be heard than when multi-view opened
        int playingRow = checkPlayingRow();
        if (playingRow >= 0 && !stay) selectInPlace(channelList, playingRow + shownCountries.size());
        boolean restored = previewKey != null && current() != null && previewKey.equals(current().key()) && restoreGuideFocus();
        previewKey = null;
        if (!restored) {
            if (channelAdapter.getCount() > 0) {
                channelList.requestFocus();
            } else if (loadingMore) { // a filter changed in full screen: the stations arrive a moment later
                if (onSearchPage()) {
                    browseFilterTarget().requestFocus();
                } else {
                    emptyText.requestFocus();
                }
                focusChannelsWhenLoaded = true;
            } else {
                focusLeft();
            }
        }
        playerFocus.setVisibility(View.GONE);
        updateHints(getCurrentFocus()); // also when the focus came back to where it was
        if (guideReturn) showGuide();
        offerUpdateSoon(1000);
    }

    /** A thin line that tells how far a program is. @return what its level is set on, 0 to 10000: drawn only when that changes */
    private Drawable progressLine(LinearLayout in, LinearLayout.LayoutParams place) {
        View line = new View(this);
        Drawable done = new android.graphics.drawable.ClipDrawable(round(ACCENT, 0, 0, 2), Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL);
        line.setBackground(new LayerDrawable(new Drawable[]{round(Palette.alpha(Color.WHITE, 0x40), 0, 0, 2), done}));
        in.addView(line, place);
        return done;
    }

    /**
     * What the channel under the preview is: its name with a line to itself, and under it its country, with the quality of the
     * stream watched at the right in a badge (owner, 2026-12-30: "show the quality badge instead" of the category, which the rows'
     * badges tell), and which of its streams it is and whether it is in a group. No logo.
     */
    private final class ChannelHead {
        final LinearLayout box = vbox();
        private final LinearLayout line = new LinearLayout(MainActivity.this);
        final TextView badge = rowBadge();
        private Channel.Row told;
        private String icons = "";
        // One line each: too long, it scrolls by (three times), not onto more lines (owner, 2026-12-18).
        final TextView name = marquee(text(HEADING_SP, TEXT, true), true), meta = marquee(text(HINT_SP, MUTED, false), true);

        ChannelHead() {
            tight(name);
            box.addView(name);
            tight(meta);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.addView(meta, new LinearLayout.LayoutParams(0, WRAP, 1)); // keeps the badge at the right, also with no country
            line.addView(badge, badgePlace());
            line.setVisibility(View.GONE);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
            lp.topMargin = dp(1);
            box.addView(line, lp);
            box.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (r - l != or - ol) box.post(this::fit);
            });
        }

        /** @param icons what else the badge tells of the stream */
        void show(Channel c, int stream, String icons) {
            told = c.inCard(stream);
            this.icons = icons;
            UiWrites.setIfChanged(name, c.name);
            fit();
            MainActivity.this.show(line, meta.length() > 0 || badge.length() > 0);
        }

        /** Its flag alone where its country's name would take the badge's room. */
        private void fit() {
            if (told == null) return;
            UiWrites.setIfChanged(badge, Channel.Row.beside(told.badge("", "", "", Channel.Row.QUALITY), icons));
            float room = box.getWidth() - dp(ROW_WORDS_DP) - badge.getPaddingLeft() - badge.getPaddingRight() - badgeWidth(badge, badge.getText().toString());
            boolean whole = box.getWidth() == 0 || android.text.Layout.getDesiredWidth(told.place, meta.getPaint()) <= room;
            UiWrites.setIfChanged(meta, whole ? told.place : told.flag());
            // Its height is kept without one: from channel to channel the panel stays as high (owner, 2026-12-30: "the panels size just twitches").
            int seen = badge.length() > 0 ? View.VISIBLE : View.INVISIBLE;
            if (badge.getVisibility() != seen) badge.setVisibility(seen);
        }
    }

    /**
     * Words with a time at the right: a program's title with its hours, under the preview and in the Guide, and there its channel's
     * country and category with how long is left.
     */
    private final class TimedLine {
        final LinearLayout box = new LinearLayout(MainActivity.this);
        final TextView title, when = text(HINT_SP, MUTED, false);

        TimedLine(TextView words) {
            title = marquee(words, true); // its letters and the hours stand on one line: the box's own way
            tight(title);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WRAP, 1);
            lp.rightMargin = dp(ROW_WORDS_DP);
            box.addView(title, lp);
            when.setSingleLine();
            when.setIncludeFontPadding(false);
            box.addView(when);
        }

        void show(String says, String hours) {
            UiWrites.setIfChanged(title, says);
            showCount(when, hours);
        }
    }

    /**
     * What is under the preview (owner, 2026-12-30, of nine mock-ups: "do 6"): one panel as the Guide's, with the channel's
     * name, what it is, and under a line the program on now or a station's song. What there is nothing to tell of takes no room.
     */
    private void buildNowPanel() {
        nowPanel = vbox();
        nowPanel.setBackground(barred(round(PANEL, PANEL2, dp(1))));
        nowPanel.setPadding(dp(14), dp(6), dp(12), dp(9)); // and the 2 over the name

        nowHead = new ChannelHead();
        nowName = nowHead.name;
        nowName.setText(I18n.t("Nothing playing"));
        nowName.setGravity(Gravity.CENTER_HORIZONTAL); // a channel's name isn't (owner, 2026-12-30)
        nowMeta = nowHead.meta;
        nowPanel.addView(nowHead.box);

        nowRule = new View(this);
        nowRule.setBackgroundColor(PANEL2);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(MATCH, dp(1));
        rlp.setMargins(0, dp(6), 0, dp(3));
        nowPanel.addView(nowRule, rlp);
        // The program on now: its title with its hours, and its description over as many lines as it takes (owner, 2026-12-20). One so long that it would push the keys off the screen keeps to the lines there are and
        // moves up through them, three times at most (owner, 2026-12-23; fitPreviewProgram).
        nowLine = new TimedLine(text(NOTE_SP, TEXT, true));
        nowTitle = nowLine.title;
        nowWhen = nowLine.when;
        nowPanel.addView(nowLine.box);
        nowProgram = text(HINT_SP, TEXT, false);
        nowProgram.setPadding(0, dp(3), 0, 0);
        nowPanel.addView(nowProgram);
        // A station's song and its artist, above its "Listened …" line (owner, 2026-12-28). A channel has no such lines.
        nowTrack = songLine(ROW_SP, 0);
        nowTrack.setTypeface(nowTitle.getTypeface());
        nowPanel.addView(nowTrack);
        nowArtist = songLine(HINT_SP, 0);
        nowArtist.setTextColor(MUTED);
        nowPanel.addView(nowArtist);
        nowWatched = marquee(text(HINT_SP, MUTED, false), true);
        nowWatched.setPadding(0, dp(5), 0, 0);
        nowPanel.addView(nowWatched);
        for (View v : new View[]{nowRule, nowLine.box, nowProgram, nowWatched}) v.setVisibility(View.GONE);
    }

    /**
     * What full screen's info lies on: the picture fading to black, with no box (owner, 2026-12-29: slate there is "kinda
     * ugly") and no colour of its own (owner, 2026-12-30: "remove the blue behind the overlay").
     */
    static Drawable infoFade() {
        return new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{Palette.INFO_LOW, Palette.INFO_NAME, 0});
    }

    /**
     * Full screen's info: a low strip along the bottom, without a box, with the channel's logo, its name and badges, what it is, and the
     * program on now with how far it is (owner, 2026-12-29). Most channels aren't in the Guide: without a program the
     * card is as low as what it holds. A station has only the keys: its page
     * shows the rest (owner, the same day: the card there is "duplicative").
     */
    private void buildInfoBar() {
        infoBar = vbox();
        infoBar.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> liftOverlays());
        infoBar.setPadding(dp(INFO_SIDE), dp(72), dp(INFO_SIDE), dp(24));
        infoBar.setBackground(infoFade());

        infoCard = new LinearLayout(this);
        infoCard.setGravity(Gravity.CENTER_VERTICAL);
        infoLogo = rowLogo();
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(dp(68), dp(42));
        llp.rightMargin = dp(14);
        infoCard.addView(infoLogo, llp);

        LinearLayout words = vbox();
        infoName = marquee(text(HEADING_SP, Color.WHITE, true), true);
        infoBadges = new LinearLayout(this);
        words.addView(new TitleRow(infoName, infoBadges));
        infoMeta = marquee(text(HINT_SP, TEXT, false), true);
        infoWatched = text(HINT_SP, TEXT, false);
        infoWatched.setSingleLine(true);
        infoWatched.setVisibility(View.GONE);
        words.addView(new TitleRow(infoMeta, infoWatched));
        infoNow = vbox();
        infoNow.setVisibility(View.GONE);
        infoProgram = marquee(text(NOTE_SP, Color.WHITE, true), true);
        infoTime = text(HINT_SP, TEXT, false);
        infoTime.setSingleLine(true);
        TitleRow on = new TitleRow(infoProgram, infoTime);
        on.setPadding(0, dp(5), 0, dp(5));
        infoNow.addView(on);
        infoProgress = progressLine(infoNow, new LinearLayout.LayoutParams(MATCH, dp(3)));
        words.addView(infoNow);
        infoCard.addView(words, new LinearLayout.LayoutParams(0, WRAP, 1));
        infoBar.addView(infoCard, new LinearLayout.LayoutParams(MATCH, WRAP));

        infoHint = text(HINT_SP, TEXT, false); // over the picture: as bright as the text above it
        infoBar.addView(infoHint);
        infoHint.setPadding(0, dp(16), 0, 0);
        setInfoVisible(false);
        root.addView(infoBar, new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM));
    }

    /**
     * The room at the sides of full screen's info, the same on both: it is centered and takes up most of the
     * bottom (owner, 2026-12-29).
     */
    private static final int INFO_SIDE = 48;

    private void setInfoVisible(boolean show) {
        infoBar.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) ui.removeCallbacks(programBoundary);
        liftOverlays();
    }

    /** How many of infoBadges' badges updateInfo() has used so far; the rest are hidden, kept for the next time. */
    private int infoBadgesUsed;

    private void infoBadge(String label) {
        if (TextUtils.isEmpty(label)) return;
        TextView badge;
        if (infoBadgesUsed < infoBadges.getChildCount()) {
            badge = (TextView) infoBadges.getChildAt(infoBadgesUsed);
        } else {
            badge = badge(180);
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, HINT_SP);
            badge.setPadding(dp(8), dp(2), dp(8), dp(2));
            badge.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
            lp.setMarginEnd(dp(8));
            infoBadges.addView(badge, lp);
        }
        infoBadgesUsed++;
        UiWrites.setIfChanged(badge, label);
        badge.setVisibility(View.VISIBLE);
    }

    /** A station's info is its keys alone: with the hints off there is nothing to put up a bar for (found in review, 2026-12-30: an empty dark strip). */
    private static boolean infoSaysNothing(Channel c) {
        return c.radio && !KeyHints.shown;
    }

    private void showInfo() {
        if (current() == null || multiView() || !fullscreen || stopped || infoSaysNothing(current())) return;
        ui.removeCallbacks(hideInfo);
        ui.postDelayed(hideInfo, settingInt("infoSecs", 5) * 1000L); // whatever it says (owner, 2026-12-29: it "doesn't auto close")
        setInfoVisible(true);
        updateInfo();
    }

    /** Metadata changes should never extend the overlay timeout. */
    private void updateInfo() {
        Pane p = active();
        Channel current = p.channel;
        if (current == null) return;
        if (infoSaysNothing(current)) {
            if (infoBar.getVisibility() == View.VISIBLE) setInfoVisible(false);
            return;
        }
        show(infoCard, !current.radio);
        infoHint.setGravity(current.radio ? Gravity.CENTER_HORIZONTAL : Gravity.START);
        String options = I18n.t("Hold OK  open options");
        if (current.radio) { // its page says everything the card would (owner, 2026-12-29: "duplicative"): the keys alone
            ui.removeCallbacks(programBoundary);
            UiWrites.setIfChanged(infoHint, KeyHints.row(I18n.t("▲ ▼  change station"), options));
            showKeysBox(infoHint);
            return;
        }
        // The name alone: no number of its entry in the list in front (owner, 2026-12-28).
        UiWrites.setIfChanged(infoName, current.name + (channelGroups.contains(current.key()) ? "   📁" : ""));
        infoBadgesUsed = 0;
        if (p.sourceIndex >= 0 && p.sourceIndex < current.sources.size()) {
            Channel.Source source = current.sources.get(p.sourceIndex);
            if (current.sources.size() > 1) infoBadge(current.streamNumber(p.sourceIndex));
            Format format = p.player == null ? null : p.player.getVideoFormat();
            int height = format != null && format.height > 0 ? format.height : p.videoH;
            infoBadge(height > 0 ? height + "p" : source.quality);
            if (source.geoBlocked) infoBadge(Channel.lockedText());
        }
        infoBadge(sleepBadge());
        for (int i = infoBadgesUsed; i < infoBadges.getChildCount(); i++) infoBadges.getChildAt(i).setVisibility(View.GONE);
        infoBadges.setVisibility(infoBadgesUsed == 0 ? View.GONE : View.VISIBLE);
        images.load(current.logo, infoLogo, ImageLoader.TILE_PX, noLogo(current));
        String meta = current.playbackDescription(p.sourceIndex);
        // A stream's song goes last, so nothing before it moves.
        if (!TextUtils.isEmpty(p.track)) meta += (meta.isEmpty() ? "" : "   ·   ") + "♪  " + p.track;
        UiWrites.setIfChanged(infoMeta, meta);
        infoMeta.setVisibility(meta.isEmpty() ? View.GONE : View.VISIBLE);
        updateInfoProgram();
        UiWrites.setIfChanged(infoHint, KeyHints.row(I18n.t("▲ ▼  change channel"),
                I18n.t(paused || p.failed ? "BACK  ·  close overlay" : "OK or BACK  ·  close overlay"), options));
        showKeysBox(infoHint);
    }

    private boolean infoIndexLoading;
    private long retryInfoIndex;
    private final Runnable programBoundary = this::updateInfoProgram;

    /**
     * How long until what is on has to be looked up again, for the info bar and under the preview: until it changes
     * ({@link #programChange}), however far off that is. -1 with nothing to wait for: nothing listed from now on, or the line out of sight.
     */
    static long untilNextProgram(long changesAt, long now, boolean inSight) {
        return changesAt <= 0 || !inSight ? -1 : Math.max(0, changesAt - now) + 1;
    }

    /**
     * When what is on in a schedule changes: as the program on now ends, or, with none on (a gap in the listings),
     * as the next one starts: the line stayed away for good after a gap, waiting only for a program to end. 0 with
     * nothing listed from now on.
     */
    static long programChange(Guide.Program[] schedule, long now) {
        Guide.Program on = Guide.now(schedule, now);
        if (on != null) return on.stop;
        Guide.Program next = Guide.next(schedule, now);
        return next == null ? 0 : next.start;
    }

    /** When what {@link #programNow} last gave changes (see {@link #programChange}); 0 if nothing says. */
    private long programChangesAt;

    /** Read the playing feed at wall-clock time, never the highlighted time in the Guide.
     * Downloads may finish after a channel change, so always look up the active pane again. */
    private void updateInfoProgram() {
        ui.removeCallbacks(programBoundary);
        boolean single = fullscreen && !multiView();
        Guide.Program shown = single ? programNow(active()) : null;
        long now = System.currentTimeMillis();
        long next = untilNextProgram(single ? programChangesAt : 0, now, infoBar.isShown());
        if (next >= 0) ui.postDelayed(programBoundary, shown == null ? next : Math.min(next, untilNextMinute(shown, now)));
        showInfoProgram(shown, now);
    }

    /** What is on in full screen's info; beside what the channel is, how much it was watched. */
    private void showInfoProgram(Guide.Program shown, long now) {
        if (shown != null) {
            UiWrites.setIfChanged(infoProgram, shown.title);
            infoProgress.setLevel(progress(shown, now)); // draws only when it has changed
            UiWrites.setIfChanged(infoTime, programTime(shown, now));
        }
        show(infoNow, shown != null);
        if (active().channel != null) showWatched(infoWatched, active().channel, View.GONE);
    }

    private static void show(View v, boolean shown) {
        int now = shown ? View.VISIBLE : View.GONE;
        if (v.getVisibility() != now) v.setVisibility(now);
    }

    /** How far a program is, out of 10000. */
    static int progress(Guide.Program p, long now) {
        if (p.stop <= p.start) return 0;
        return (int) (Math.max(0, Math.min(now, p.stop) - p.start) * 10_000 / (p.stop - p.start));
    }

    /** How long until a program has a minute less left than it says. */
    static long untilNextMinute(Guide.Program p, long now) {
        return Math.max(0, p.stop - now - 1) % 60_000 + 1;
    }

    /** "9:07 PM–10:09 PM  ·  28 min left"; how long is left only of the one on now. */
    private String programTime(Guide.Program p, long now) {
        return p.start <= now && p.stop > now ? programHours(p) + Channel.KINDS + timeLeft(p, now) : programHours(p);
    }

    private String programHours(Guide.Program p) {
        return clock(p.start) + "–" + clock(p.stop);
    }

    private static String timeLeft(Guide.Program p, long now) {
        return timeLeft((int) ((p.stop - now + 59_999) / 60_000));
    }

    /** "28 min left", and from an hour on "2 h 39 min left" (owner, 2026-12-30: until then "159 min left"). */
    static String timeLeft(int min) {
        return min < 60 ? I18n.f("%d min left", min) : min % 60 == 0 ? I18n.f("%d h left", min / 60) : I18n.f("%d h %d min left", min / 60, min % 60);
    }

    /**
     * The program on now in what a pane plays, from its stream's own guide, by the clock (never the Guide's highlighted
     * time); null without one, or until it has come (guideLoaded asks again then).
     */
    private Guide.Program programNow(Pane pane) {
        Channel c = pane.channel;
        programChangesAt = 0;
        if (c == null || c.radio || TextUtils.isEmpty(c.id) || pane.sourceIndex < 0 || pane.sourceIndex >= c.sources.size()) return null;
        if (!guide.hasIndex() && !infoIndexLoading && SystemClock.elapsedRealtime() >= retryInfoIndex) {
            infoIndexLoading = true;
            guide.loadIndex(() -> postUi(() -> {
                infoIndexLoading = false;
                guideLoaded.run();
            }), e -> postUi(() -> {
                infoIndexLoading = false;
                retryInfoIndex = SystemClock.elapsedRealtime() + 60_000;
            }));
        }
        String feed = c.sources.get(pane.sourceIndex).feed;
        long now = System.currentTimeMillis();
        for (Guide.Ref ref : guide.refs(c.id)) {
            if (!ref.feed.equals(feed == null ? "" : feed)) continue;
            Guide.Program[] schedule = guide.programs(ref, guideLoaded);
            if (schedule == null) return null; // try alternate files one at a time
            long changesAt = programChange(schedule, now);
            Guide.Program program = Guide.now(schedule, now);
            if (program != null) {
                programChangesAt = changesAt;
                return program;
            }
            // In a gap: whichever of its guides lists something first.
            if (changesAt > 0 && (programChangesAt == 0 || changesAt < programChangesAt)) {
                programChangesAt = changesAt;
            }
        }
        return null;
    }

    private final Runnable previewProgramBoundary = this::showPreviewProgram;

    /**
     * Under the preview, below the stream's info: the program on now, its title and description, whole (owner,
     * 2026-12-20). Without one it takes no room (owner, 2026-12-21); a station has its song line instead. Left alone
     * in full screen: coverBrowse() brings it up to date when the browse screen shows again.
     */
    private void showPreviewProgram() {
        ui.removeCallbacks(previewProgramBoundary);
        Pane p = active();
        if (nowProgram == null || stopped || fullscreen || p == null || p.channel == null) return;
        Guide.Program program = programNow(p);
        boolean on = program != null && !p.channel.radio;
        long now = System.currentTimeMillis();
        if (on) {
            nowLine.show(program.title, programHours(program));
            UiWrites.setIfChanged(nowProgram, program.description);
        }
        // No room kept for it when there is none (owner, 2026-12-21).
        if (!p.channel.radio) show(nowRule, on); // a station's is its song's: showSong
        show(nowLine.box, on);
        show(nowProgram, on && !program.description.isEmpty());
        // The next one, as this one ends or a gap in the listings does: only while it is in sight.
        long next = untilNextProgram(programChangesAt, now, nowName.isShown());
        if (next >= 0) ui.postDelayed(previewProgramBoundary, next);
    }

    /**
     * As many lines for the program as the column has room for under everything else in it, the keys included: they
     * don't depend on it, so this settles after one more layout. A program that fits shows whole; a longer one moves
     * up through those lines (ArrowText.scrollLines).
     */
    private void fitPreviewProgram() {
        if (nowProgram.getVisibility() == View.GONE || rightPane.getHeight() <= 0) return;
        int room = rightPane.getHeight() - besideProgram(rightPane)
                - nowProgram.getPaddingTop() - nowProgram.getPaddingBottom() - roomAroundLines(nowProgram);
        int lines = Math.max(1, room / Math.max(1, nowProgram.getLineHeight()));
        ((ArrowText) nowProgram).scrollLines(lines);
    }

    /** The height all in a column asks for but the program's description, which is in the panel in it. */
    private int besideProgram(ViewGroup column) {
        int high = column.getPaddingTop() + column.getPaddingBottom();
        for (int i = 0; i < column.getChildCount(); i++) {
            View child = column.getChildAt(i);
            if (child == nowProgram || child == previewRoom || child.getVisibility() == View.GONE) continue;
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) child.getLayoutParams();
            high += (child == nowPanel ? besideProgram(nowPanel) : wantedHeight(child)) + lp.topMargin + lp.bottomMargin;
        }
        return high;
    }

    /** What a text has above its first line and under its last, beside the lines' own height. */
    private static int roomAroundLines(TextView t) {
        Paint.FontMetricsInt font = t.getPaint().getFontMetricsInt();
        return t.getIncludeFontPadding() ? font.ascent - font.top + font.bottom - font.descent : 0;
    }

    /**
     * The height a view asks for, also where its column had less left to give it: a text that was cut short still
     * holds all its lines. The keys are last in the column, so they are what a long program would cut.
     */
    private static int wantedHeight(View v) {
        android.text.Layout text = v instanceof TextView ? ((TextView) v).getLayout() : null;
        if (text == null) return v.getHeight();
        TextView t = (TextView) v;
        return Math.max(v.getHeight(), text.getHeight() + t.getCompoundPaddingTop() + t.getCompoundPaddingBottom());
    }

    /** In front of the watched line under the preview and in the Guide: Recent's icon. */
    static final String WATCHED_MARK = "🕘  ";

    // ------------------------------------------------------------------ full-screen quick menu

    private void buildQuickMenu() {
        quickMenuOverlay = new FrameLayout(this);
        LinearLayout panel = sidePanel(quickMenuOverlay, 370);

        quickMenuTitle = marquee(titleText(true), true); // see quickMenuHead
        quickMenuTitle.setPadding(0, 0, 0, dp(POPUP_HEAD_DP));
        panel.addView(quickMenuTitle);

        quickMenuRows = vbox();
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        fadeEdges(sv, 40);
        sv.addView(quickMenuRows);
        panel.addView(sv, new LinearLayout.LayoutParams(MATCH, 0, 1));
    }

    /** A channel's logo at the start of a row, on a light tile so dark logos show. */
    private ImageView rowLogo() {
        ImageView logo = new ImageView(this);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setPadding(dp(4), dp(4), dp(4), dp(4)); // the same around every logo, which come without margins of their own (ImageLoader)
        GradientDrawable bg = round(LOGO_BG, 0, 0);
        bg.setCornerRadius(dp(6));
        logo.setBackground(bg);
        logoTiles.put(logo, LogoShade.LIGHT_TILE);
        return logo;
    }

    /** The logo tiles in rows, and the tile each shows now (LogoShade's); forgotten with their rows. */
    private final Map<ImageView, Integer> logoTiles = new java.util.WeakHashMap<>();

    /** The colour of each of LogoShade's tiles: light, dark and deep. */
    private static final int[] LOGO_TILES = {LOGO_BG, Palette.LOGO_DARK_BG, Palette.LOGO_DEEP_BG};

    /**
     * A logo too pale for the light tile, and the light icon in place of a missing logo, get the dark tile, a logo
     * in pale and middling colours alike the deep one, one with a ground of its own that ground's colour (below 0); any
     * other logo the light one (ImageLoader.onShown).
     */
    private void shadeLogoTile(ImageView logo, int tile) {
        Integer now = logoTiles.get(logo);
        if (now == null || now == tile) return;
        logoTiles.put(logo, tile);
        ((GradientDrawable) logo.getBackground()).setColor(tile < 0 ? tile : LOGO_TILES[tile]);
    }

    /** A panel on the right over full screen (the options, Change channel), with the picture still in view beside it. */
    private LinearLayout sidePanel(FrameLayout overlay, int widthDp) {
        overlay.setBackgroundColor(0x55000000);
        overlay.setVisibility(View.GONE);
        LinearLayout panel = panel(vbox(), PANEL_OPAQUE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(widthDp), MATCH, Gravity.END);
        lp.setMargins(dp(24), dp(22), dp(24), dp(22));
        overlay.addView(panel, lp);
        root.addView(overlay, new FrameLayout.LayoutParams(MATCH, MATCH));
        return panel;
    }

    private boolean quickMenuShowing() {
        return quickMenuOverlay != null && quickMenuOverlay.getVisibility() == View.VISIBLE;
    }

    /** The ✓ at the right of a list's chosen row: the same in Settings' choices and the options pop-up's. */
    private TextView checkMark() {
        TextView check = text(ROW_SP, VALUE, true);
        check.setPadding(dp(12), 0, 0, 0);
        return check;
    }

    /** What is under this row's title tells what it does, and isn't a value: as a setting's description, not in the values' blue. */
    private static void explains(View row) {
        TextView about = row.findViewWithTag(ROW_VALUE);
        about.setTextColor(rowColours(MUTED));
        about.setTypeface(android.graphics.Typeface.DEFAULT);
    }

    private View quickRow(String title, String value, Runnable onClick) {
        return quickRow(title, value, false, onClick);
    }

    /** @param checked a ✓ at the right, for the chosen row of a list of choices */
    private View quickRow(String title, String value, boolean checked, Runnable onClick) {
        LinearLayout row = cardRow();
        liftable.add(row);
        row.setBackground(litCard(android.R.attr.state_focused, highlight()));
        row.setFocusable(true);
        // The highlighted row's long title and value scroll.
        row.setOnFocusChangeListener((view, has) -> view.setSelected(has));
        TextView[] texts = rowTexts(row, VALUE); // the value under the title, where a long one has room
        marquee(texts[0], false).setText(title);
        if (value != null && !value.isEmpty()) {
            marquee(texts[1], false).setText(value);
            texts[1].setTypeface(Palette.Type.STRONG);
        } else {
            texts[1].setVisibility(View.GONE);
        }
        if (checked) {
            TextView check = checkMark();
            check.setText("✓");
            row.addView(check);
        }
        if (fillingOptions) {
            row.setTag(title);
            texts[1].setTag(ROW_VALUE);
        }
        Runnable chosen = () -> {
            if (row.getTag() instanceof String) optionsRow = (String) row.getTag(); // where the highlight comes back to
            onClick.run();
        };
        row.setOnClickListener(v -> chosen.run());
        final boolean[] okDown = {false};
        row.setOnKeyListener((v, code, ev) -> {
            if (isOk(code)) {
                if (ev.getAction() == KeyEvent.ACTION_DOWN && ev.getRepeatCount() == 0) {
                    okDown[0] = true;
                } else if (ev.getAction() == KeyEvent.ACTION_UP && okDown[0]) {
                    okDown[0] = false;
                    chosen.run();
                }
                return true;
            }
            return false;
        });
        quickMenuRows.addView(row, cardGap());
        return row;
    }

    private static final class AudioOption {
        final Tracks.Group group;
        final int trackIndex;
        final String label;
        final boolean selected;

        AudioOption(Tracks.Group group, int trackIndex, String label, boolean selected) {
            this.group = group;
            this.trackIndex = trackIndex;
            this.label = label;
            this.selected = selected;
        }
    }

    private List<AudioOption> audioOptions() {
        ExoPlayer player = active().player;
        List<AudioOption> out = new ArrayList<>();
        if (player == null) return out;
        int n = 0;
        for (Tracks.Group g : player.getCurrentTracks().getGroups()) {
            if (g.getType() != C.TRACK_TYPE_AUDIO) continue;
            for (int i = 0; i < g.length; i++) {
                if (!g.isTrackSupported(i)) continue;
                n++;
                Format f = g.getTrackFormat(i);
                String name = I18n.languageName(f.language);
                if (name.isEmpty()) {
                    name = f.label != null && !f.label.isEmpty() ? f.label : I18n.f("Track %d", n);
                }
                if (f.channelCount > 2) name += " (" + f.channelCount + "ch)";
                out.add(new AudioOption(g, i, name, g.isTrackSelected(i)));
            }
        }
        return out;
    }

    /** Some HLS masters publish BANDWIDTH but omit RESOLUTION. Keep bitrate choices
     * distinct from pixel heights so a bitrate can never become a pane size limit. */
    private static final class VideoLevels {
        final Map<Integer, TrackSelectionOverride> heights = new java.util.TreeMap<>(Collections.reverseOrder());
        final Map<Integer, TrackSelectionOverride> rates = new java.util.TreeMap<>(Collections.reverseOrder());
        boolean missingHeight;

        boolean byRate() {
            return rates.size() > 1 && (missingHeight || heights.size() < 2);
        }

        Map<Integer, TrackSelectionOverride> choices() {
            return byRate() ? rates : heights;
        }

        int selected(StreamOptions options) {
            return byRate() ? options.bitrate : options.height;
        }

        String label(int level) {
            if (level == 0) return I18n.t("Automatic");
            return byRate() ? StreamHealth.video(0, 0, 0, level) : level + "p";
        }
    }

    private static VideoLevels videoTracks(ExoPlayer output) {
        VideoLevels levels = new VideoLevels();
        if (output == null) return levels;
        for (Tracks.Group group : output.getCurrentTracks().getGroups()) {
            if (group.getType() != C.TRACK_TYPE_VIDEO) continue;
            for (int i = 0; i < group.length; i++) {
                if (!group.isTrackSupported(i)) continue;
                Format format = group.getTrackFormat(i);
                TrackSelectionOverride track = new TrackSelectionOverride(group.getMediaTrackGroup(), i);
                if (format.height > 0) levels.heights.putIfAbsent(format.height, track);
                else levels.missingHeight = true;
                if (format.bitrate > 0) levels.rates.putIfAbsent(format.bitrate, track);
            }
        }
        return levels;
    }

    /** BACK, left or a choice returns to the same row in the options. */
    private void showQuickChoices(String title, List<String> labels, int selected, java.util.function.IntConsumer pick) {
        showQuickChoices(title, labels, selected, true, false, pick);
    }

    /**
     * @param mark ✓ on the selected row; without it the list only starts there (Switch stream)
     * @param again the ticked row is acted on too, as it starts something over (Sleep timer: the time left again)
     */
    private void showQuickChoices(String title, List<String> labels, int selected, boolean mark, boolean again,
                                  java.util.function.IntConsumer pick) {
        choiceReturnRow = Math.max(0, quickMenuRows.indexOfChild(getCurrentFocus()));
        quickMenuHead(title);
        quickMenuRows.removeAllViews();
        for (int i = 0; i < labels.size(); i++) {
            final int index = i;
            quickRow(labels.get(i), null, mark && i == selected, () -> {
                if (again || !(mark && index == selected)) pick.accept(index); // else the ticked one again: nothing changes
                backFromQuickMenu();
            });
        }
        quickMenuRows.getChildAt(Math.max(0, Math.min(selected, labels.size() - 1))).requestFocus();
    }

    private void showQualityMenu() {
        Pane pane = active();
        VideoLevels levels = videoTracks(pane.player);
        if (levels.choices().size() < 2) { populateQuickMenu(-1); return; }
        List<Integer> values = new ArrayList<>(levels.choices().keySet());
        values.add(0, 0);
        List<String> labels = new ArrayList<>();
        for (int value : values) labels.add(levels.label(value));
        showQuickChoices(option("Quality"), labels, values.indexOf(levels.selected(pane.options)), i -> {
            int value = values.get(i);
            VideoLevels current = videoTracks(pane.player);
            if (value != 0 && current.byRate() != levels.byRate()) return;
            TrackSelectionOverride selected = current.choices().get(value);
            if (value == 0 || selected != null) {
                pane.options.quality(value, levels.byRate());
                pane.applyQuality(selected);
            }
        });
    }

    private void chooseAudioTrack() {
        List<AudioOption> opts = audioOptions();
        if (opts.size() <= 2) {
            cycleAudioTrack();
            return;
        }
        List<String> labels = new ArrayList<>();
        for (AudioOption o : opts) labels.add(o.label);
        showQuickChoices(option("Audio track"), labels, selectedAudio(opts), i -> selectAudioTrack(opts.get(i)));
    }

    /** Which of the audio tracks plays: the first, when the player doesn't say. */
    private static int selectedAudio(List<AudioOption> opts) {
        for (int i = 0; i < opts.size(); i++) if (opts.get(i).selected) return i;
        return 0;
    }

    /** What tells an audio track from the others of its stream, to find it again when the stream is loaded anew. */
    static String audioKey(Format f) {
        return f.language + "|" + f.label + "|" + f.channelCount + "|" + f.sampleMimeType + "|" + f.id;
    }

    /**
     * The audio track chosen by hand for a stream ({@link StreamOptions#audio}), among the tracks it has now; null
     * with none chosen, or when it isn't among them.
     */
    static TrackSelectionOverride chosenAudio(Tracks tracks, String key) {
        if (key == null) return null;
        for (Tracks.Group g : tracks.getGroups()) {
            if (g.getType() != C.TRACK_TYPE_AUDIO) continue;
            for (int i = 0; i < g.length; i++) {
                if (g.isTrackSupported(i) && key.equals(audioKey(g.getTrackFormat(i)))) return new TrackSelectionOverride(g.getMediaTrackGroup(), i);
            }
        }
        return null;
    }

    private void selectAudioTrack(AudioOption option) {
        ExoPlayer player = active().player;
        if (player == null) return;
        // Kept for as long as this stream is: it loads again after a stall, a pause or time off screen.
        active().options.audio = audioKey(option.group.getTrackFormat(option.trackIndex));
        active().changeTracks(player.getTrackSelectionParameters().buildUpon()
                .setOverrideForType(new TrackSelectionOverride(option.group.getMediaTrackGroup(), option.trackIndex))
                .build());
        toast(I18n.t("Audio track") + ": " + option.label);
    }

    /** A stream in a list to choose from, with the number it has among all of them ("Stream 2 of 5"); listed is that list. */
    private String streamRow(Channel ch, int i, java.util.SortedSet<Integer> numbered) {
        return Channel.streamNumberAmong(numbered, i) + Channel.KINDS + ch.streamDescription(i) + (stats.streamFailing(ch, i) ? Channel.KINDS + "⚠ " + I18n.t("didn't work last time") : "")
                + (isNewStream(ch, i) ? Channel.KINDS + "🆕" : ""); // the ones updates added
    }

    private void chooseStreamSource() {
        Channel ch = current();
        if (ch == null || ch.sources.size() < 2) return;
        // Always a list, even for two: the description shows what a stream is before switching to it.
        List<String> labels = new ArrayList<>();
        List<Integer> streams = freeStreams(ch, active().sourceIndex, streamsOnScreen(active()));
        java.util.SortedSet<Integer> numbered = ch.streamsNumbered(streams);
        for (int i : streams) labels.add(streamRow(ch, i, numbered));
        showQuickChoices(option("Switch stream"), labels, Math.max(0, streams.indexOf(active().sourceIndex)), false, false,
                at -> {
                    if (canSwitchTo(ch, streams.get(at), current(), streamsOnScreen(active()))) selectStreamSource(streams.get(at));
                });
    }

    /**
     * Whether a stream of the list Switch stream opened can still be played: another pane may have fallen back to it
     * while the list was open, or this pane gone on to another channel.
     *
     * @param now     what this pane plays now
     * @param playing the addresses the other panes play now
     */
    static boolean canSwitchTo(Channel listed, int stream, Channel now, java.util.Set<String> playing) {
        String url = listed.sources.get(stream).url;
        return now != null && now.key().equals(listed.key()) && stream < now.sources.size() && now.sources.get(stream).url.equals(url)
                && !playing.contains(url);
    }

    private void chooseSleepTimer() {
        List<String> labels = new ArrayList<>();
        String now = sleepChoice();
        int cur = 0;
        for (String[] choice : sleepChoices()) {
            if (choice[0].equals(now)) cur = labels.size();
            labels.add(choice[1]);
        }
        showQuickChoices(option("Sleep timer"), labels, cur, true, true, i -> setSleepTimer(SLEEP_PRESETS[i]));
    }

    /** The layouts this many streams can have, each after its icon. The pop-up closes on a choice, to show it. */
    private void chooseLayout() {
        String[] names = MultiLayout.choices(splitCount);
        List<String> labels = new ArrayList<>();
        for (String name : names) labels.add(choiceLabel(name));
        showQuickChoices(option("Layout"), labels, Arrays.asList(names).indexOf(multiLayout.name(splitCount)), i -> {
            hideQuickMenu();
            if (!multiLayout.choose(names[i], splitCount, splitActive)) return;
            PrefWrites.putIfChanged(prefs, "set_multiFocus", multiLayout.focus() ? "on" : "off");
            PrefWrites.putIfChanged(prefs, "set_multiVertical", multiLayout.stacked() ? "on" : "off");
            layoutPlayer();
            showSplitBar();
        });
    }

    /** The layout as it was left: with a large stream or none, and two streams side by side or one above the other. */
    private void layoutAsLeft(int large) {
        multiLayout.select(large);
        multiLayout.stack(on("multiVertical", false));
    }

    private void chooseHealthCorner() {
        chooseCorner("Stream health position", "healthCorner", healthCorner(), this::syncHealth);
    }

    private void chooseDeviceCorner() {
        chooseCorner("Device status position", "deviceCorner", deviceCorner(), this::syncDevice);
    }

    /** The list of corners for a tile of readings, kept as {@code key}. */
    private void chooseCorner(String title, String key, String corner, Runnable sync) {
        List<String> labels = new ArrayList<>();
        for (String name : StreamHealth.CORNER_NAMES) labels.add(choiceLabel(name));
        showQuickChoices(option(title), labels, Arrays.asList(StreamHealth.CORNERS).indexOf(corner), i -> {
            prefs.edit().putString("set_" + key, StreamHealth.CORNERS[i]).apply();
            sync.run();
            refreshSettingsRows();
        });
    }

    /** The pop-up's title. It has no keys to tell of: OK selects and BACK goes back, as everywhere (owner, 2026-12-29). */
    private void quickMenuHead(String title) {
        UiWrites.setIfChanged(quickMenuTitle, title);
    }

    private void backFromQuickMenu() {
        if (subMenuReturnRow >= 0 && choiceReturnRow >= 0 && subMenu != null) subMenu.accept(choiceReturnRow);
        else if (subMenuReturnRow >= 0) populateQuickMenu(subMenuReturnRow);
        else if (choiceReturnRow >= 0) populateQuickMenu(choiceReturnRow);
        else hideQuickMenu();
    }

    private void cycleAudioTrack() {
        List<AudioOption> opts = audioOptions();
        if (opts.size() < 2) return;
        selectAudioTrack(opts.get((selectedAudio(opts) + 1) % opts.size())); // its row says so once the player has it (tracksChanged)
    }

    private void selectStreamSource(int index) {
        Channel ch = current();
        if (ch == null || index < 0 || index >= ch.sources.size()) return;
        somethingChosen();
        rememberStream(ch, index, true);
        recordPlayTime(); // what the stream being left played belongs to the time that ends here
        active().playTime.chosen(); // chosen by hand: another time watched (a stream WorldTV falls back to isn't)
        active().switchTo(index);
        toast(streamSourceLabel());
    }

    private String streamSourceLabel() {
        Channel ch = current();
        if (ch == null || ch.sources.isEmpty()) return "";
        return ch.streamLabel(active().sourceIndex);
    }

    /**
     * Asks which stream to play when a channel has several, since they can carry different programs. The one
     * chosen before is highlighted; BACK plays nothing.
     */
    private void chooseStream(Channel ch, View returnTo, Runnable play) {
        java.util.Set<String> playing = playingToExclude(splitPickerShowing());
        List<Integer> streams = playing == null ? ch.streams(-1) : freeStreams(ch, -1, playing);
        if (streams.size() < 2 || ch.groupStream() >= 0) { // a group knows which one
            play.run();
            return;
        }
        chooseStream(ch, streams, chosenStream(ch), returnTo, play);
    }

    /** @param at the stream the highlight starts on */
    private void chooseStream(Channel ch, List<Integer> streams, int at, View returnTo, Runnable play) {
        // Hold OK on a stream: its groups, as Hold OK on a channel with one stream (owner, 2026-12-18). BACK there
        // shows the streams again, on that one.
        listPickerLongPick = val -> {
            int held = Integer.parseInt(val);
            listPickerBack = () -> chooseStream(ch, streams, held, returnTo, play); // before its keys are written
            showGroupsOf(ch, held, returnTo, null);
        };
        listPickerHoldKey = I18n.t("Hold OK  ·  add or remove from group");
        pickStream(ch, streams, at, returnTo, stream -> {
            rememberStream(ch, stream, true);
            play.run();
        });
    }

    /** @param at the stream the highlight starts on */
    private void pickStream(Channel ch, List<Integer> streams, int at, View returnTo, java.util.function.IntConsumer done) {
        List<String[]> items = new ArrayList<>();
        java.util.SortedSet<Integer> numbered = ch.streamsNumbered(streams);
        for (int i : streams) items.add(new String[]{String.valueOf(i), streamRow(ch, i, numbered), ""});
        listPickerNote = I18n.f("%d streams. They can show different programs.", items.size());
        listPickerUnmarked = true; // starts on the one chosen before, without a ✓
        // Numbered rows, not names: no letter jumps.
        showListPicker("📡  " + ch.name, items, items.size(), String.valueOf(at),
                val -> done.accept(Integer.parseInt(val)), returnTo);
    }

    private static final int MAX_STREAM_CHOICES = 200;

    /** The stream chosen for this channel before, or the first one. */
    private int chosenStream(Channel ch) {
        if (ch.sources.size() < 2) return 0;
        if (ch.groupStream() >= 0) return ch.groupStream();
        String url = streamChoices().getOrDefault(ch.key(), "");
        List<Integer> streams = ch.streams(-1);
        for (int i : streams) if (url.equals(ch.sources.get(i).url)) return i;
        // Nobody chose one (or it's hidden, as it failed): start with one that didn't fail the last time.
        for (int i = 0; i < ch.sources.size(); i++) if (!stats.streamFailing(ch, i)) return i;
        return 0;
    }

    /** Read once; {@link #rememberStream} keeps it and what is stored the same. */
    private java.util.LinkedHashMap<String, String> streamChoiceCache;

    /** Channel key → address of the stream chosen last, oldest first. */
    private java.util.LinkedHashMap<String, String> streamChoices() {
        if (streamChoiceCache == null) {
            streamChoiceCache = new java.util.LinkedHashMap<>();
            try {
                JSONObject stored = new JSONObject(statePrefs.getString("streamChoices", "{}"));
                for (java.util.Iterator<String> keys = stored.keys(); keys.hasNext(); ) {
                    String key = keys.next();
                    streamChoiceCache.put(key, stored.optString(key));
                }
            } catch (JSONException ignored) {
            }
        }
        return streamChoiceCache;
    }

    /** A channel that was in the open group without a stream gets the one just chosen; its row then shows that. */
    private void tieToGroup(List<Channel> list, int at, boolean pop) {
        boolean inGroup = groupListed(pop);
        Channel c = list.get(at);
        if (!inGroup || c.sources.size() < 2 || c.groupStream() >= 0) return;
        String groupName = openGroupName(pop);
        java.util.Set<String> playing = playingToExclude(pop); // the one left to choose, when another pane plays the one chosen before
        int stream = playing == null ? chosenStream(c) : freeStream(c, chosenStream(c), playing, i -> stats.streamFailing(c, i));
        Channel tied = channelGroups.setStream(groupName, c.radio, c.key(), c.sources.get(stream).url);
        if (tied == null) return;
        for (boolean each : new boolean[]{false, true}) if (rowsOf(each) != null) rowsOf(each).several = null; // "Stream 2 of 5" goes by it
        list.set(at, tied);
        if (pop) {
            if (at >= 0 && at < splitPickerChannels.size() && splitPickerChannels.get(at) == c) {
                splitPickerChannels.set(at, tied);
            }
            refreshVisibleChannelRows(splitPickerList, splitPickerCountries, splitPickerChannels, ROW_META | ROW_PLAYING, tied.key());
            if (onGroupPage() && java.util.Objects.equals(groupName, openGroupName(false))) {
                for (int i = 0; i < shown.size(); i++) {
                    Channel s = shown.get(i);
                    if (s.key().equals(c.key()) && s.groupStream() < 0) shown.set(i, tied);
                }
                if (!fullscreen) refreshVisibleChannelRows(channelList, shownCountries, shown, ROW_META | ROW_PLAYING, tied.key());
            }
        } else {
            refreshVisibleChannelRows(channelList, shownCountries, shown, ROW_META | ROW_PLAYING, tied.key());
        }
    }

    /** @param touch also when it is the same stream as before: chosen again, it is kept the longest */
    private void rememberStream(Channel ch, int index, boolean touch) {
        java.util.LinkedHashMap<String, String> all = streamChoices();
        if (noteStreamChoice(all, ch.key(), ch.sources.get(index).url, touch)) {
            statePrefs.edit().putString("streamChoices", new JSONObject(all).toString()).apply(); // in this order
        }
    }

    /**
     * Notes the stream for a channel in the choices (key → address, oldest first, at most
     * {@link #MAX_STREAM_CHOICES}). Returns whether they changed: not when the address is the one noted already
     * and, with touch, it is the newest already.
     */
    static boolean noteStreamChoice(java.util.LinkedHashMap<String, String> all, String key, String url, boolean touch) {
        if (url.equals(all.get(key))) {
            if (!touch) return false;
            String newest = null;
            for (String k : all.keySet()) newest = k;
            if (key.equals(newest)) return false;
        }
        all.remove(key);
        while (all.size() >= MAX_STREAM_CHOICES) all.remove(all.keySet().iterator().next()); // the oldest
        all.put(key, url);
        return true;
    }

    private void showCaptionMenu(int focus) {
        openSubMenu(option("Closed captions"), "caption", this::showCaptionMenu);
        boolean on = active().options.captions(captionsOn());
        quickRow(I18n.t("Show captions"), I18n.t(on ? "On" : "Off"), this::toggleCaptionsQuick);
        if (on) for (CaptionChoice c : CaptionChoice.values()) { // their looks only while they show, as in Settings (owner, 2026-12-29)
            quickRow(I18n.t(c.title), choiceLabel(c.labels[captionChoice(c)]), () -> {
                List<String> labels = new ArrayList<>();
                for (String label : c.labels) labels.add(choiceLabel(label)); // a place has its icon in front, as in Settings
                showQuickChoices(popupTitle(c.title, icon(OPTION_ICONS, "Closed captions")), labels, captionChoice(c), i -> {
                    prefs.edit().putString("set_" + c.key, c.values[i]).apply();
                    applyCaptionStyle();
                    refreshSettingsRows();
                });
            });
        }
        quickMenuRows.getChildAt(Math.min(focus, quickMenuRows.getChildCount() - 1)).requestFocus();
    }

    private void toggleCaptionsQuick() {
        Pane pane = active();
        boolean defaultOn = captionsOn();
        if (multiView()) {
            pane.options.toggleCaptions(defaultOn);
        } else {
            boolean next = !pane.options.captions(defaultOn);
            pane.options.useDefaultCaptions();
            prefs.edit().putString("set_captions", next ? "on" : "off").apply();
            refreshSettingsRows();
        }
        applyCaptions();
        showCaptionMenu(0);
    }

    private void showQuickMenu() {
        optionsRow = null; // opened anew: from the top
        showQuickMenu(0);
    }

    private void showQuickMenu(int row) {
        if (!fullscreen || current() == null) return;
        ui.removeCallbacks(hideInfo);
        setInfoVisible(false);
        quickMenuOverlay.setVisibility(View.VISIBLE);
        placeReadings();
        populateQuickMenu(row);
    }

    /** The options' own rows are being made: each is known by its title, so the highlight finds it again. */
    private boolean fillingOptions;
    /** The title of the options row chosen last: the highlight goes back to it, also when rows came or went meanwhile. */
    private String optionsRow;
    /** What the options show of the stream's tracks ({@link #trackRows}): they are made again when that changes. */
    private String[] optionsTracks = new String[3];
    /** The titles of the rows {@link #trackRows} are about, in its order. */
    static final String[] TRACK_ROWS = {"Quality", "Closed captions", "Audio track"};
    /** Marks an options row's value among its views, so it can be told something new without the row being made again. */
    private static final Object ROW_VALUE = new Object();

    /**
     * What the rows that depend on the stream say, {Quality, Closed captions, Audio track}, each null when the
     * stream has no such choice. Known only once the stream's tracks are: right after a stream starts there are none.
     */
    private String[] trackRows() {
        Pane p = active();
        Channel ch = current();
        String quality = null, captions = null, audio = null;
        if (ch != null && !ch.radio) {
            VideoLevels levels = videoTracks(p.player);
            if (levels.choices().size() > 1) quality = levels.label(levels.selected(p.options));
            // Only for streams that have captions (declared, or seen arriving).
            if (p.captionsAvailable()) captions = I18n.t(p.options.captions(captionsOn()) ? "On" : "Off");
        }
        List<AudioOption> audios = audioOptions();
        if (audios.size() > 1) audio = audios.get(selectedAudio(audios)).label;
        return new String[]{quality, captions, audio};
    }

    /**
     * The stream's tracks came, or another of them was chosen: the options are made again when they show something
     * else (they were made before the player said so: no Quality, Closed captions or Audio track right after a
     * stream started, the track before right after another was chosen).
     */
    private void tracksChanged() {
        // A list of choices in their place: the options are made again when it closes.
        if (!quickMenuShowing() || current() == null || choiceReturnRow >= 0 || subMenuReturnRow >= 0) return;
        String[] now = trackRows();
        if (Arrays.equals(now, optionsTracks)) return;
        boolean sameRows = true;
        for (int i = 0; i < now.length; i++) sameRows &= (now[i] == null) == (optionsTracks[i] == null);
        if (!sameRows) { // a row comes or goes
            optionsChanged();
            return;
        }
        // The same rows saying something else (another quality, another audio track): only what they say.
        for (int i = 0; i < now.length; i++) {
            View row = now[i] == null ? null : quickMenuRows.findViewWithTag(option(TRACK_ROWS[i]));
            if (row != null) UiWrites.setIfChanged((TextView) row.findViewWithTag(ROW_VALUE), now[i]);
        }
        optionsTracks = now;
    }

    /** What the options show changed under them: they are made again, with the highlight on the row it was on. */
    private void optionsChanged() {
        // Not under a list or form opened from them, which would lose the highlight: they are filled again when it closes.
        if (!quickMenuShowing() || choiceReturnRow >= 0 || subMenuReturnRow >= 0) return;
        // Nor under anything else that has the highlight (another TV's question, an update): OK there must stay theirs.
        optionsOld = anyOverlayOverGuide();
        if (!optionsOld) populateQuickMenu(-1);
    }

    private void populateQuickMenu(int focusIndex) {
        View prevFocus = getCurrentFocus();
        int keepIdx = focusIndex;
        String keep = optionsRow; // back from what a row opened: to that row
        if (keepIdx < 0 && prevFocus != null) {
            keepIdx = quickMenuRows.indexOfChild(prevFocus);
            keep = keepIdx >= 0 && prevFocus.getTag() instanceof String ? (String) prevFocus.getTag() : null;
        }
        quickMenuRows.removeAllViews();
        fillingOptions = true;
        try {
            fillOptions();
        } finally {
            fillingOptions = false;
        }
        int n = quickMenuRows.getChildCount();
        if (n == 0) return;
        // By its title: rows above it come and go with the stream's tracks. Else the row in its place.
        View row = null;
        for (int i = 0; keep != null && row == null && i < n; i++) if (keep.equals(quickMenuRows.getChildAt(i).getTag())) row = quickMenuRows.getChildAt(i);
        if (row == null) row = quickMenuRows.getChildAt(Math.max(0, Math.min(keepIdx < 0 ? 0 : keepIdx, n - 1)));
        row.requestFocus();
    }

    private void fillOptions() {
        choiceReturnRow = subMenuReturnRow = -1;
        subMenu = null;
        Channel ch = current();
        if (ch == null) { hideQuickMenu(); return; }
        quickMenuHead(kindIcon(ch.radio) + "  " + ch.name); // with an icon, as every pop-up's title (owner, 2026-12-30)
        String[] tracks = trackRows();
        optionsTracks = tracks;
        if (!ch.radio) {
            if (splitCount < MAX_SPLIT) {
                View add = quickRow(option("Add stream"), multiView()
                        ? I18n.f("%d of %d streams", splitCount, MAX_SPLIT)
                        : I18n.t("Watch up to 4 channels at once"), () -> openPickerFromMenu(true));
                if (!multiView()) explains(add);
            }
            explains(quickRow(option("Change channel"),
                    I18n.t("Search or pick from groups and recent"), () -> openPickerFromMenu(false)));
        } else {
            // Radio gets the same picker, for stations, without multi-view.
            explains(quickRow(option("Change station"),
                    I18n.t("Search or pick from groups and recent"), () -> openPickerFromMenu(false)));
        }
        if (!ch.radio && tracks[0] != null) quickRow(option(TRACK_ROWS[0]), tracks[0], this::showQualityMenu);
        // The channel's other streams (many channels have several) right below Quality, and the audio track next:
        // what is watched and heard together, before captions (owner, 2026-12-28: "update the switch stream to be below
        // quality and the audio track to be next on the pop-up menu").
        if (freeStreams(ch, active().sourceIndex, streamsOnScreen(active())).size() > 1) {
            quickRow(option("Switch stream"), streamSourceLabel(), this::chooseStreamSource);
        }
        if (tracks[2] != null) quickRow(option(TRACK_ROWS[2]), tracks[2], this::chooseAudioTrack);
        if (!ch.radio && tracks[1] != null) quickRow(option(TRACK_ROWS[1]), tracks[1], () -> showCaptionMenu(0));
        final View[] groupsRow = {null};
        List<String> in = channelGroups.namesWith(ch, active().sourceIndex);
        groupsRow[0] = quickRow(option("Groups"), in.isEmpty() ? I18n.t("Not in a group") : String.join(Channel.BETWEEN, in),
                () -> {
                    int at = quickMenuRows.indexOfChild(groupsRow[0]);
                    showGroupsOf(ch, active().sourceIndex, groupsRow[0], () -> populateQuickMenu(at));
                });
        if (multiView()) { // how the streams are laid out, then this one alone; what takes one away comes last
            quickRow(option("Layout"), choiceLabel(multiLayout.name(splitCount)), this::chooseLayout);
            if (multiLayout.isSide(splitActive)) {
                quickRow(option("Put in main view"), null, () -> {
                    hideQuickMenu();
                    multiLayout.select(splitActive);
                    layoutPlayer();
                    showSplitBar();
                });
            }
            quickRow(option("Watch this one full screen"), ch.name, () -> {
                hideQuickMenu();
                exitSplitScreen(true);
            });
            quickRow(option("Remove this stream"), null, () -> {
                hideQuickMenu();
                removeActiveMultiViewStream();
            });
        }
        // Below all that is about the stream itself, right above Sleep timer (owner, 2026-12-29).
        if (active().hasPrevious()) {
            Channel prev = active().prevChannel;
            String flag = prev.country != null && prev.country.length() == 2 ? Util.flag(prev.country) + " " : "";
            quickRow(option(prev.radio ? "Previous station" : "Previous channel"), flag + prev.name, () -> {
                hideQuickMenu();
                active().previous();
            });
        }
        int left = sleepMinutesLeft();
        quickRow(option("Sleep timer"),
                left > 0 ? timeLeft(left) : I18n.t("Off"), this::chooseSleepTimer);
        // The two tiles of readings end the list, Stream health right above Device status (owner, 2026-12-28).
        addReadingsRow("Stream health", healthShown(), () -> showHealthMenu(0));
        addReadingsRow("Device status", deviceShown(), () -> showDeviceMenu(0));
    }

    /** BACK in the picker then returns to the row it was opened from. */
    private void openPickerFromMenu(boolean adding) {
        int row = Math.max(0, quickMenuRows.indexOfChild(getCurrentFocus()));
        hideQuickMenu();
        showSplitPicker(adding);
        if (splitPickerShowing()) splitPickerMenuRow = row;
    }

    /** Back returns to the options that opened the picker, or to the video. */
    private void backFromSplitPicker() {
        int row = splitPickerMenuRow;
        hideSplitPicker();
        if (row >= 0) showQuickMenu(row); // made once, with the highlight on the row the pop-up was opened from
    }

    /** The options changed (another stream plays) under a list or form opened from them: they are filled again when it closes. */
    private boolean optionsOld;

    private void refillOldOptions() {
        if (!optionsOld || anyOverlayOverGuide()) return; // under another pop-up still: when that closes
        optionsOld = false;
        if (!quickMenuShowing()) return;
        if (subMenuReturnRow >= 0) refillSubMenu();
        else populateQuickMenu(-1);
    }

    /** Closes the options with the list or form opened from them. */
    private void closeOptions() {
        optionsOld = false;
        if (!quickMenuShowing()) return;
        if (addCustomShowing()) hideAddCustom();
        if (listPickerShowing()) hideListPicker();
        hideQuickMenu();
    }

    private void hideQuickMenu() {
        if (!quickMenuShowing()) return;
        choiceReturnRow = subMenuReturnRow = -1;
        subMenu = null;
        quickMenuOverlay.setVisibility(View.GONE);
        placeReadings();
        if (fullscreen) playerFocus.requestFocus();
    }

    // ------------------------------------------------------------------ multi-view (2 to 4 streams)

    private final Runnable hideSplitBar = this::hideSplitHud;

    /**
     * One stream on screen. There is one kind for everything: the preview in the guide, full screen and every
     * multi-view tile are these, so whatever works for one works for all. The first pane is always there; leaving
     * multi-view keeps the chosen pane, with its player, and lets the others go.
     */
    private final class Pane implements Player.Listener {
        /** The address of the stream that plays, when the channel has several: only then is there a choice to note. */
        String streamUrl() {
            return channel != null && channel.sources.size() > 1 && sourceIndex >= 0 && sourceIndex < channel.sources.size()
                    ? channel.sources.get(sourceIndex).url : null;
        }

        final FrameLayout box;
        /** The box's own black, under the picture: left out while the radio stage covers the box (updateRadioStage). */
        final Drawable black = new ColorDrawable(Color.BLACK);
        final SurfaceView surface;
        final View cover;
        final ImageView logo;
        final ProgressBar spinner;
        final TextView status;
        final TextView badge;
        final TextView captions;

        ExoPlayer player; // null until something plays
        /**
         * Built for multi-view: quality steps up sooner (PaneSelection), which media3 lets a player set only when
         * it is built. Its buffering follows multi-view as it starts and ends (PaneLoadControl).
         */
        private boolean smallBuffer;
        private PaneLoadControl buffering;
        private boolean audible;

        Channel channel;
        List<Channel> playlist = new ArrayList<>();
        int playIndex = -1, sourceIndex;
        private final java.util.BitSet streamsFailed = new java.util.BitSet(); // this channel's, since somebody chose it
        private final PlayClock played = new PlayClock();

        /** How long the stream has played since it was loaded: not while it stood still. */
        private long playedMs() {
            return played.playedMs(SystemClock.elapsedRealtime());
        }

        final PlayCounter playTime = new PlayCounter();
        boolean failed;
        /** It gave up while the TV had no network: tried again by itself when there is one (lookForNetwork). */
        boolean failedOffline;
        /** One of the streams tried since somebody chose the channel was given up for taking too long. */
        private boolean failedSlow;
        /** The stream being given up right now reached "Give up on a stream after"; failover takes it in. */
        private boolean tookTooLong;
        /**
         * The stream's server answered, with a refusal, and has sent nothing since. The player asks a few times more
         * before it tells of it: with a server that takes seconds for each, the limit is reached first (found in the
         * review of 2026-12-28), and such a stream isn't slow, it is off or blocked.
         */
        private int refused; // the HTTP status; 0: it doesn't
        private boolean recorded; // whether the channel has been added to Recent yet
        String track; // the stream's own title, such as a radio station's song
        String[] song; // the same as the song and its artist (RadioTrack.song)
        String trackArtwork; // optional album artwork URL sent by the stream for the current song

        /** What Previous goes back to: the channel before this one, or in Radio the station before. */
        Channel prevChannel;
        private List<Channel> prevPlaylist;
        private int prevPlayIndex = -1;
        /**
         * Meanwhile, what played last in the other of TV and Radio, and what before that: there it goes on from them (owner,
         * 2026-12-30: "I would've expected it to offer to take me to the previous station"; it offered the TV channel).
         */
        private Played otherLast, otherBefore;

        private static final int MAX_ZAP_SKIPS = 15;
        private int zapDirection, zapSkips;
        private Runnable pendingSkip;
        final RandomPlayback random = new RandomPlayback();
        private List<Channel> randomPool = Collections.emptyList();

        private final StallWatch stall = new StallWatch();
        private final Runnable stallCheck = this::checkStall;

        private int videoW, videoH;
        private float videoPar = 1f;

        StreamOptions options = new StreamOptions();
        StreamHealth health = new StreamHealth();
        private boolean captionsOn;
        /** Caption text has arrived on the current stream (captions are decoded even while hidden). */
        private boolean cuesSeen;

        Pane() {
            box = new FrameLayout(MainActivity.this);
            box.setBackground(black);
            surface = new SurfaceView(MainActivity.this);
            box.addView(surface, new FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER));
            cover = new View(MainActivity.this);
            cover.setBackgroundColor(Color.BLACK);
            box.addView(cover, new FrameLayout.LayoutParams(MATCH, MATCH));
            logo = new ImageView(MainActivity.this);
            logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            logo.setVisibility(View.GONE);
            box.addView(logo, new FrameLayout.LayoutParams(dp(80), dp(80), Gravity.CENTER));
            // updateRadioStage() puts the radio stage here.
            spinner = spinner();
            spinner.setVisibility(View.GONE);
            box.addView(spinner, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER));
            status = text(SUB_SP, TEXT, false);
            status.setGravity(Gravity.CENTER);
            status.setPadding(dp(12), dp(6), dp(12), dp(6));
            status.setBackground(round(0xCC000000, 0, 0));
            status.setVisibility(View.GONE);
            box.addView(status, new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER));
            captions = text(15, Color.WHITE, false);
            captions.setGravity(Gravity.CENTER);
            captions.setPadding(dp(8), dp(3), dp(8), dp(4));
            captions.setBackgroundColor(0xB0000000);
            captions.setVisibility(View.GONE);
            FrameLayout.LayoutParams cap = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            cap.bottomMargin = dp(10);
            cap.leftMargin = cap.rightMargin = dp(12); // long lines wrap short of the pane's sides
            box.addView(captions, cap);
            badge = marquee(badge(340), true); // its look follows the pane: stylePaneBadge()
            badge.setVisibility(View.GONE);
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP | Gravity.START);
            blp.setMargins(dp(10), dp(10), dp(10), dp(10));
            box.addView(badge, blp);
            badge.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> liftOverlays()); // its name changed: readings and captions at the top step below it
            box.setVisibility(View.GONE);
            box.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (r - l != or - ol || b - t != ob - ot) v.post(this::fit);
                if (l != ol || t != ot) liftOverlays(); // it moved, its name with it: readings and captions keep clear of where the name is now
            });
            root.addView(box, new FrameLayout.LayoutParams(1, 1, Gravity.TOP | Gravity.START));
        }

        // -------------------------------------------------------------- playing

        /** Plays a channel somebody chose. */
        void play(List<Channel> list, int index) {
            somethingChosen();
            zapDirection = zapSkips = 0;
            random.cancel();
            randomPool = Collections.emptyList();
            change(list, index);
        }

        private void change(List<Channel> list, int index) {
            if (list == null || index < 0 || index >= list.size()) return;
            Channel next = list.get(index);
            if (channel != null && !channel.key().equals(next.key())) leave(next);
            playlist = list;
            playIndex = index;
            if (list == shown) loadFurther(false, index + shownCountries.size());
            recordPlayTime(); // close out the time for the channel being left
            playTime.chosen();
            channel = next;
            if (options.tune(next.key())) health = new StreamHealth(); // another channel: its choices and readings start over
            clearTrack();
            recorded = false;
            stats.tried(channel);
            int stream = streamHere(firstStream());
            // Also for playing it later from a list without a stream: noted only if it is another than before.
            if (channel.groupStream() == stream) rememberStream(channel, stream, false); // not a backup it comes back on
            start(stream);
            paneChanged(this);
        }

        /** The stream the channel starts on: the one it had in this pane when WorldTV was left, or the one chosen for it. */
        private int firstStream() {
            String left = reopening == null ? "" : reopening.optString(Arrays.asList(panes).indexOf(this));
            for (int i = 0; i < channel.sources.size(); i++) if (channel.sources.get(i).url.equals(left)) return i;
            return chosenStream(channel);
        }

        /** The address of the stream it plays, or null. */
        private String address() {
            return channel == null || channel.sources.isEmpty() ? null : stream().url;
        }

        /** Previous channel then goes back to what that pane plays now, unless it doesn't work. */
        void before(Pane from) {
            if (!from.failed && from.channel.radio == channel.radio) goBackTo(new Played(from.channel, from.playlist, from.playIndex));
        }

        private void goBackTo(Played to) {
            prevChannel = to == null ? null : to.channel;
            prevPlaylist = to == null ? null : to.list;
            prevPlayIndex = to == null ? -1 : to.index;
        }

        /** Another channel than the one that plays: that is the one before now, or the last of its kind when TV and Radio change places. */
        private void leave(Channel next) {
            if (next.radio == channel.radio) {
                before(this);
                return;
            }
            Played last = otherLast, before = otherBefore;
            otherLast = failed ? null : new Played(channel, playlist, playIndex).kept();
            otherBefore = prevChannel == null ? null : new Played(prevChannel, prevPlaylist, prevPlayIndex).kept();
            goBackTo(last == null || last.channel.key().equals(next.key()) ? before : last);
        }

        /** Plays one of the channel's streams with a clean slate. */
        private void start(int stream) {
            cancelTimers();
            if (stream != sourceIndex) {
                clearTrack();
                options.newStream();
            }
            sourceIndex = stream;
            streamsFailed.clear();
            boolean again = failed;
            failed = failedOffline = failedSlow = false;
            options.startOver();
            status(null);
            if (paused) { // playing something here ends the pause for all
                playOn();
                for (Pane p : panes) if (p != this) p.unpause();
            }
            if (again && this == active()) playingChanged(); // tried again by itself or by the Play key: OK opens full screen again
            load();
        }

        /** Tries a channel that stopped working again, from the stream chosen for it. */
        void retry() {
            if (channel != null) switchTo(streamHere(chosenStream(channel)));
        }

        /** Plays on after a pause. */
        void unpause() {
            if (channel != null) switchTo(streamHere(streamAfterPause(failed, sourceIndex, chosenStream(channel))));
        }

        /** This stream of the channel, or another of its streams when another pane plays this one. */
        private int streamHere(int stream) {
            return freeStream(channel, stream, streamsOnScreen(this), i -> stats.streamFailing(channel, i));
        }

        void switchTo(int stream) {
            playTime.settle();
            start(stream);
            if (this == active()) updateNowPlaying();
        }

        /** Plays on when the player had stopped by itself (pausedItself) while WorldTV wasn't in front. */
        void playAgain() { // not playOn: start() means the screen's, and called this one instead (found by Codex, 2026-12-28)
            // Stopped by an error, it is loaded again in a moment (pendingReload), and then plays only if it is told to.
            if (player == null || player.getPlayWhenReady() || player.getPlaybackState() == Player.STATE_IDLE && pendingReload == null) return;
            playTime.settle();
            player.setPlayWhenReady(true);
        }

        /** Carries on after WorldTV was off screen. */
        void resume() {
            if (failed) status(failedMessage()); // a skip to the next channel ended when WorldTV was left
            else if (channel != null) {
                playTime.settle();
                load();
            }
        }

        /** The stream played for a while: the channel's others, also those that failed back then, get their turn again. */
        private void forgetFailuresIfPlayed() {
            if (playedMs() < StallWatch.PLAYED_A_WHILE_MS) return;
            streamsFailed.clear();
            failedSlow = false;
        }

        /** The channel's stream this pane plays, or is trying to. */
        private Channel.Source stream() {
            return channel.sources.get(Math.min(sourceIndex, channel.sources.size() - 1));
        }

        /**
         * The stream isn't a media file the player knows, and nothing in its address says it is a playlist: it may be
         * one all the same (UNNAMED_PLAYLISTS), so it is loaded again as a playlist, once. What isn't a playlist either
         * then fails as one, is told as neither and is no longer taken for one (onPlayerError): a station whose server
         * sent a page for once is read as a media file again the next time.
         */
        private boolean playlistAfterAll(PlaybackException error) {
            String address = address();
            // One that has played as a media file is one: an error page it gets while it is loaded again is told as
            // that, and it keeps the tries a stream that has played is given.
            if (address == null || played.began()) return false;
            boolean unrecognized = false;
            for (Throwable t = error.getCause(); t != null && !unrecognized; t = t.getCause() == t ? null : t.getCause()) {
                unrecognized = t instanceof androidx.media3.exoplayer.source.UnrecognizedInputFormatException;
            }
            if (!unrecognized || UNNAMED_PLAYLISTS.put(address, true) != null) return false;
            log("Not a media file by what it sends: trying it as a playlist, which its address doesn't say it is", true);
            load();
            return true;
        }

        /** What a stream that was tried as a media file and as a playlist (playlistAfterAll), and is neither, leaves in the log. */
        static final String NEITHER = "The stream's server sent neither a media file WorldTV plays nor a playlist";

        private void load() {
            if (channel == null || channel.sources.isEmpty()) return;
            // Off screen nothing plays (onStop): a list that finished loading just then, or a stream found to try
            // next, started playing behind the home screen (found 2026-12-26). It starts when WorldTV is back (resume).
            if (stopped) return;
            ensurePlayer();
            MediaSource source = buildMediaSource(stream(), channel.radio ? radioBytes : tvBytes);
            logLoading();
            resetTracks();
            videoW = videoH = 0;
            fit();
            cover.setVisibility(View.VISIBLE);
            // Without a logo (or one that can't be loaded), 📺 or 📻 as in the lists: a station has no picture to come.
            logo.setVisibility(View.VISIBLE);
            loadRadioArt(logo, channel, channel.radio ? trackArtwork : null);
            spinner.setVisibility(View.VISIBLE);
            player.setMediaSource(source);
            soundAskedAt = 0; // a stream starting isn't a pane being chosen
            stall.start(SystemClock.elapsedRealtime());
            played.reset();
            refused = 0;
            player.prepare();
            player.setPlayWhenReady(true);
            WholePictures.forgetTextError(player); // a subtitle error of the stream before isn't this one's
            awaitTaken();
            armStall();
        }

        /**
         * The stream load() gave the player most recently, until the player has taken it up: what it reports
         * meanwhile (a picture's size, its first frame, a failure) is still of the stream before. Taken for the new
         * stream's, a picture's size hid a station's emoji for good and went into its log (found 2026-12-26: a
         * station started just as the channel before it showed its first picture), and a failure left the new
         * stream never starting: the player had stopped on the old one, and wasn't asked to prepare since nobody
         * here knew.
         */
        private Object awaited;

        /**
         * Notes when the player has taken up the stream just given: a message that goes through the player's own
         * thread comes back behind everything that thread had to tell of the stream before. Stopped by then, on the
         * stream before's failure, it is started for this one.
         */
        private void awaitTaken() {
            Object given = awaited = new Object();
            player.createMessage((type, payload) -> {
                if (awaited != payload) return; // another stream since, or stopped on purpose
                awaited = null;
                if (player != null && player.getPlaybackState() == Player.STATE_IDLE) player.prepare();
            }).setLooper(Looper.getMainLooper()).setPayload(given).send();
        }

        /** Stops the player on purpose: nothing is awaited of it any more. */
        private void stopPlayer() {
            awaited = null;
            if (player != null) player.stop();
        }

        /** The player's Even volume, for Stream health. */
        private VolumeLeveler leveler;

        private void ensurePlayer() {
            if (player != null && smallBuffer == multiView()) return;
            dropPlayer();
            smallBuffer = multiView();
            applyEvenVolume();
            WholePictures renderers = new WholePictures(MainActivity.this);
            leveler = renderers.leveler;
            buffering = new PaneLoadControl();
            applyLowMemory();
            player = panePlayer(MainActivity.this, renderers, limit, buffering, smallBuffer).build();
            player.addListener(this);
            player.addAnalyticsListener(analytics);
            player.setVideoSurfaceView(surface);
            applyVolume();
        }

        private void dropPlayer() {
            if (player == null) return;
            soundAskedAt = 0;
            player.removeListener(this);
            player.release();
            player = null;
            played.playing(false, SystemClock.elapsedRealtime()); // it is no longer listened to, and won't say so
            audible = false;
            recordPlayTime();
        }

        /** Whether it plays this channel, and the stream a group ties it to, if one does (or a backup, when that one failed). */
        boolean plays(Channel c) {
            int tied = c.groupStream();
            return channel != null && !failed && c.key().equals(channel.key())
                    && (tied < 0 || tied == sourceIndex || stats.streamFailing(c, tied));
        }

        boolean running() {
            return player != null && (pendingReload != null || player.isPlaying() || player.getPlaybackState() == Player.STATE_BUFFERING);
        }

        /**
         * Only one pane at a time is heard, and that one asks other apps to be quiet: not while it is silent itself
         * (the preview with Sound in the preview off), when music from another app plays on.
         */
        void setAudible(boolean on) {
            if (player == null) return;
            decodeAudio(decodesAudio(on, multiView()));
            boolean heard = heard(on, fullscreen, on("previewSound", true));
            player.setVolume(heard ? 1f : 0f);
            if (audible == heard) return;
            audible = heard;
            player.setAudioAttributes(AUDIO, heard);
        }

        private void decodeAudio(boolean on) {
            TrackSelectionParameters now = player.getTrackSelectionParameters(), next = withAudio(now, on);
            if (next == now) return;
            long at = SystemClock.elapsedRealtime();
            soundAskedAt = on && player.isPlaying() ? at : 0; // timed only for a pane already playing
            if (on) options.tracksChanged(at); // the sound starting is no reason to lower quality
            player.setTrackSelectionParameters(next);
        }

        /** When a muted pane's sound was switched on, until it plays; 0 otherwise. */
        private long soundAskedAt;

        private final AnalyticsListener analytics = new AnalyticsListener() {
            @Override public void onLoadError(AnalyticsListener.EventTime time, androidx.media3.exoplayer.source.LoadEventInfo load,
                                              androidx.media3.exoplayer.source.MediaLoadData data, IOException error, boolean canceled) {
                // Subtitles that can't be had say nothing of the stream itself.
                if (awaited == null && data.trackType != C.TRACK_TYPE_TEXT
                        && error instanceof androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) {
                    refused = ((androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) error).responseCode;
                }
            }

            @Override public void onLoadCompleted(AnalyticsListener.EventTime time, androidx.media3.exoplayer.source.LoadEventInfo load,
                                                  androidx.media3.exoplayer.source.MediaLoadData data) {
                if (awaited == null && data.trackType != C.TRACK_TYPE_TEXT) refused = 0;
            }

            /** For diagnostics: how long a pane chosen in multi-view took to be heard. */
            @Override public void onAudioPositionAdvancing(AnalyticsListener.EventTime time, long playoutStartSystemTimeMs) {
                if (soundAskedAt == 0) return;
                log("Sound after " + (SystemClock.elapsedRealtime() - soundAskedAt) + " ms");
                soundAskedAt = 0;
            }

            /** A level's size, once it plays: the limit for a small pane needs it when the stream lists rates only. */
            @Override public void onVideoInputFormatChanged(AnalyticsListener.EventTime time, Format format,
                                                            androidx.media3.exoplayer.DecoderReuseEvaluation reuse) {
                if (awaited != null) return; // a level of the stream before
                if (options.saw(format.bitrate, format.height, SystemClock.elapsedRealtime()) && paneHeight > 0) refreshLimits();
            }
        };

        /** Stops, keeping the channel. */
        void halt(String message) {
            random.cancel();
            cancelTimers();
            forgetFailuresIfPlayed(); // now: the time until it plays on isn't time it played
            played.reset();
            stopPlayer();
            // A player that had stopped already (an error, with the stream about to be loaded again) tells of no change
            // that would hide it: it turned on over "Paused" for as long as the pause lasted.
            spinner.setVisibility(View.GONE);
            if (message != null) status(message);
        }

        void cancelTimers() {
            ui.removeCallbacks(stallCheck);
            cancelSkip();
            cancelReload();
        }

        private void cancelSkip() {
            if (pendingSkip != null) ui.removeCallbacks(pendingSkip);
            pendingSkip = null;
        }

        private void skipLater(Runnable skip) {
            cancelSkip();
            pendingSkip = () -> {
                pendingSkip = null;
                skip.run();
            };
            ui.postDelayed(pendingSkip, 600);
        }

        /** Lets go of everything; the pane can be used again. */
        void release() {
            random.cancel();
            randomPool = Collections.emptyList();
            cancelTimers();
            dropPlayer();
            channel = prevChannel = null;
            otherLast = otherBefore = null;
            playlist = new ArrayList<>();
            prevPlaylist = null;
            playIndex = prevPlayIndex = -1;
            zapDirection = zapSkips = 0;
            failed = false;
            clearTrack();
            options = new StreamOptions();
            health = new StreamHealth();
            clearCues();
            logo.setImageDrawable(null);
            logo.setVisibility(View.GONE);
            spinner.setVisibility(View.GONE);
            status(null);
            if (healthPane == this) syncHealth();
            badge.setVisibility(View.GONE);
            box.setVisibility(View.GONE);
            updateKeepScreenOn();
        }

        /** Whether the message is what an empty preview asks for: in the letters of "Nothing playing" under it (owner, 2026-12-30). */
        private boolean asks;

        void status(String message) {
            boolean asking = notPlaying().equals(message);
            if (asking != asks) {
                asks = asking;
                status.setTextSize(TypedValue.COMPLEX_UNIT_SP, asks ? HEADING_SP : SUB_SP);
                status.setTypeface(asks ? Palette.Type.STRONG : android.graphics.Typeface.DEFAULT);
            }
            UiWrites.setIfChanged(status, message == null ? "" : message); // asked again each time a stream starts or plays on
            status.setVisibility(message == null ? View.GONE : View.VISIBLE);
            dimLogo();
        }

        /** Radio's now-playing page lies over this pane: nothing of it is seen. */
        private boolean staged;

        /**
         * The logo's own look, from one place: unseen under the now-playing page, dim behind a message, else whole.
         * (A message and that page each set it, and the last one won: "Paused" over a logo at full strength after
         * leaving full screen, found in the review of 2026-12-28.)
         */
        void dimLogo() {
            logo.setAlpha(logoAlpha(staged, status.getVisibility() == View.VISIBLE));
        }

        // -------------------------------------------------------------- changing channel

        /** The next channel of the list (or, with -1, the one before). */
        void zap(int delta) {
            somethingChosen();
            random.cancel();
            zapSkips = 0;
            zap(delta, false);
        }

        private void zap(int delta, boolean skipping) {
            zapDirection = delta;
            java.util.Set<String> onScreen = multiView() ? streamsOnScreen(null) : null;
            int n = playlist.size();
            // Not in the list (a search or filter left it out): the first channel, or with -1 the last.
            int from = playIndex >= 0 ? playIndex : delta > 0 ? -1 : n;
            for (int step = 1; step <= n; step++) {
                int i = Math.floorMod(from + delta * step, n);
                Channel c = playlist.get(i);
                if (onScreen != null && (i == playIndex || !canAddStream(c, onScreen))) continue;
                if (skipping && (i == playIndex || stats.recentlyFailed(c))) continue;
                change(playlist, i);
                return;
            }
            zapDirection = zapSkips = 0;
            if (failed) status(failedMessage());
        }

        /** Whether there is a channel to go back to (one that isn't in another pane already). */
        boolean hasPrevious() {
            return prevChannel != null && !prevChannel.key().equals(channel.key()) && (!multiView() || canAddStream(prevChannel, streamsOnScreen(this)));
        }

        /** Jumps back and forth between this channel and the one before. */
        void previous() {
            if (!hasPrevious()) {
                toast(I18n.t(channel != null && channel.radio ? "No previous station yet" : "No previous channel yet"));
                return;
            }
            if (prevPlaylist != null && prevPlayIndex >= 0 && prevPlayIndex < prevPlaylist.size()
                    && prevPlaylist.get(prevPlayIndex).key().equals(prevChannel.key())) {
                play(prevPlaylist, prevPlayIndex);
            } else {
                play(Collections.singletonList(prevChannel), 0);
            }
        }

        /** Plays something from these, and keeps picking until a stream actually plays. */
        void playRandom(List<Channel> from) {
            somethingChosen();
            zapDirection = zapSkips = 0;
            random.begin();
            boolean filtered = primeLists.containsKey(from) || from == shown && onSearchPage();
            randomPool = notePrimeList(new ArrayList<>(from), filtered); // let go of in play() and release(): it can be the whole list
            if (channel != null && from.size() > 1) random.tried.add(channel.key()); // something else than now
            playRandomPick();
        }

        private void playRandomPick() {
            int pick = randomPick(randomPool, random.tried);
            if (pick < 0) {
                random.cancel();
                if (!failed) toast(nothingToPlay(randomPool, radioMode));
                else status(failedMessage());
                return;
            }
            random.tried.add(randomPool.get(pick).key());
            change(randomPool, pick);
        }

        // -------------------------------------------------------------- when a stream doesn't work

        /** Starts (or keeps) the once-a-second check, for a stream that buffers. */
        private void armStall() {
            stall.buffering(SystemClock.elapsedRealtime());
            watch();
        }

        private void watch() {
            ui.removeCallbacks(stallCheck);
            ui.postDelayed(stallCheck, 1000);
        }

        /**
         * While a stream buffers: keep waiting as long as data arrives, reload a stalled stream that had been
         * playing (at the live edge), and give up early when nothing has come in for a while.
         */
        private void checkStall() {
            if (player == null) return;
            if (player.getPlaybackState() == Player.STATE_READY) {
                checkFrozen();
                return;
            }
            // While it buffers: a subtitle error that is over (the track was left by the player, then chosen again)
            // would hold it up for good.
            WholePictures.forgetTextError(player);
            long now = SystemClock.elapsedRealtime();
            // How much is loaded ahead of where it stands, not where that ends in the stream: a live stream's
            // positions are counted from the start of its playlist, which moves on every few seconds, so the end
            // of what was loaded "changed" with nothing new and a live stream never stood still (found 2026-12-26).
            StallWatch.Step step = stall.check(now, player.getTotalBufferedDuration(),
                    settingInt("stallSecs", DEFAULT_STALL_SECS) * 1000L, () -> nextStream() >= 0);
            if (decoderRenewed(now) || leftSubtitlesOut(now)) step = StallWatch.Step.WAIT; // it gets its time again
            if (step == StallWatch.Step.FAIL) {
                log("No data arrives: giving up on this stream", true, refused);
                tookTooLong = refused == 0 && stall.waitedLongest(); // not one that stopped sending well before: waiting longer is no help
                failover();
                return;
            }
            if (step == StallWatch.Step.RELOAD) {
                if (frozenLive(player)) {
                    log("The live feed stopped updating long ago: giving up on this stream");
                    failover();
                    return;
                }
                log("Stalled: reloading");
                reloadAtLiveEdge(player);
            }
            ui.removeCallbacks(stallCheck);
            ui.postDelayed(stallCheck, 1000);
        }

        /** While a stream plays: one whose picture (or everything) has stopped is reloaded at the live edge. */
        private void checkFrozen() {
            if (options.playing(SystemClock.elapsedRealtime(), player.isPlaying())) refreshLimits();
            if (subtitlesLeftOut && captionsOn && subtitlesLeftOutTimes < 2 && player.isPlaying()
                    && SystemClock.elapsedRealtime() - subtitlesLeftOutAt >= StallWatch.SUBTITLES_BACK_MS) {
                bringSubtitlesBack();
            }
            if (player.isPlaying()) {
                DecoderCounters video = player.getVideoDecoderCounters();
                int pictures = -1;
                if (video != null && player.getVideoFormat() != null) pictures = pictures(video);
                long now = SystemClock.elapsedRealtime();
                StallWatch.Step step = stall.playing(now, pictures, player.getCurrentPosition());
                if (step != StallWatch.Step.WAIT) playTime.stoodStill(streamUrl(), played.stoodStill(stall.stoodStillMs(), now));
                if (step == StallWatch.Step.FAIL) {
                    log("Frozen: giving up on this stream");
                    failover();
                    return;
                }
                if (step == StallWatch.Step.RELOAD) {
                    log("The picture froze: reloading");
                    reloadAtLiveEdge(player);
                }
            }
            watch();
        }

        /**
         * A stream that hasn't shown a picture though its data is there and its decoder has taken some: the decoder is
         * stuck, not the stream, and it is started again, once (found in the owner's log, 2026-12-28: the channel was
         * given up, its subtitles blamed, and played with a new decoder).
         *
         * @return whether it was started again just now
         */
        private boolean decoderRenewed(long now) {
            // With nowhere to show it, a decoder's first picture waits, and isn't counted as one that came out.
            boolean none = !played.began() && surface.getHolder().getSurface().isValid()
                    && givesNoPicture(player.getVideoDecoderCounters(), player.getTotalBufferedDuration());
            if (!stall.decoderStuck(now, none)) return false;
            log("No picture comes out of the TV's decoder: starting it again");
            reloadAtLiveEdge(player); // stopping the player lets go of the decoder
            stall.restart(now);
            return true;
        }

        /** This stream plays without its subtitles, which held it up; and when, and how often, they were left out. */
        private boolean subtitlesLeftOut;
        private long subtitlesLeftOutAt;
        private int subtitlesLeftOutTimes;

        /**
         * A stream that stands still, with some of it already there, while subtitles with a playlist of their own
         * are chosen plays on without them. The player waits without end for a subtitle piece whose playlist puts
         * a break (an advertisement's start or end) elsewhere than the picture's does, and loads no more picture
         * or sound until that piece is in: the stream showed a picture, or played what it had, then buffered for
         * good (found 2026-12-26 on three channels, all with such subtitles, around their breaks). A stream that
         * hasn't played yet needs something of it to be there: with nothing at all, its server is slow, not its
         * subtitles. They are chosen again when a stream is started (load), and after
         * {@link StallWatch#SUBTITLES_BACK_MS} of playing for someone who has captions on; left out a second time,
         * they stay out. Captions sent inside the picture go with them meanwhile: the player turns text on or off
         * as a whole.
         *
         * @return whether they were left out just now
         */
        private boolean leftSubtitlesOut(long now) {
            if (subtitlesLeftOut || !stall.standsStill(now) || (!played.began() && player.getTotalBufferedDuration() <= 0)
                    || !ownSubtitlesChosen(player.getCurrentTracks())) {
                return false;
            }
            subtitlesLeftOut = true;
            subtitlesLeftOutAt = now;
            subtitlesLeftOutTimes++;
            log("Its subtitles hold the stream up: playing on without them");
            clearCues();
            changeTracks(player.getTrackSelectionParameters().buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build());
            stall.restart(now);
            return true;
        }

        private void bringSubtitlesBack() {
            subtitlesLeftOut = false;
            log("Its subtitles are tried again");
            options.tracksChanged(SystemClock.elapsedRealtime()); // as changeTracks says
            configureText(player.getTrackSelectionParameters().buildUpon());
        }

        /**
         * A stream that has played and then breaks (a live playlist that stops updating, a dropped connection,
         * falling behind the live window) is reloaded after a short pause, a few times, before it fails over.
         */
        private boolean recover(PlaybackException error) {
            ExoPlayer p = player;
            if (p == null) return false;
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                // Rejoin immediately, but let a persistently stale stream fail over.
                if (!stall.retryLiveEdge(SystemClock.elapsedRealtime())) return false;
                p.seekToDefaultPosition();
                p.prepare();
                return true;
            }
            if (frozenLive(p)) return false;
            long now = SystemClock.elapsedRealtime();
            long delay = decoderStumbled(error.errorCode, error.getCause()) ? stall.retryAfterDecoderError(now) : stall.retryAfterError(now);
            if (delay < 0) return false;
            reloadLater(p, delay, () -> p.getPlayerError() != null);
            return true;
        }

        /** The stream is about to be loaded again; until then the player stands still, but the pane doesn't. */
        private Runnable pendingReload;

        /** Loads the stream again after a pause, unless it no longer stands still (as still says) by then. */
        private void reloadLater(ExoPlayer p, long delay, java.util.function.BooleanSupplier still) {
            log("Reloading in " + delay + " ms");
            ui.removeCallbacks(stallCheck);
            // After the idle state that follows an error, which hides the spinner.
            ui.post(() -> {
                if (!paused && !stopped && player == p && still.getAsBoolean()) spinner.setVisibility(View.VISIBLE);
            });
            MediaItem item = p.getCurrentMediaItem();
            cancelReload();
            pendingReload = () -> {
                pendingReload = null;
                // Skipped when something else happened meanwhile: another channel, a retry, or WorldTV left the screen.
                if (paused || stopped || player != p || !still.getAsBoolean() || p.getCurrentMediaItem() != item) return;
                reloadAtLiveEdge(p);
                stall.restart(SystemClock.elapsedRealtime());
                armStall();
            };
            ui.postDelayed(pendingReload, delay);
        }

        private void cancelReload() {
            if (pendingReload != null) ui.removeCallbacks(pendingReload);
            pendingReload = null;
        }

        /**
         * The stream came to an end: a station's server closed the connection, a live playlist says it is over, or a
         * recording has played to its last picture. After it played for a while, none of that is a stream that doesn't
         * work: it is loaded again like after an error (a recording from its start), and one that goes on ending is
         * left without being noted as failing. One that ends sooner (a short clip in place of a channel that is off the
         * air, for one) doesn't work, like any other that fails.
         */
        private void ended() {
            ExoPlayer p = player;
            if (p == null) return;
            long now = SystemClock.elapsedRealtime();
            StallWatch.End end = stall.ended(now, playedMs());
            if (end.reloadIn >= 0) {
                reloadLater(p, end.reloadIn, () -> p.getPlaybackState() == Player.STATE_ENDED);
                return;
            }
            blameless = !end.blame;
            failover();
        }

        /** What stopped the stream wasn't its fault: the TV had no video decoder free, or it played and came to its end. */
        private boolean blameless;

        /** Tries the channel's next stream; gives up with a message when none are left. */
        private void failover() {
            cancelTimers();
            boolean blame = !blameless;
            blameless = false;
            boolean slow = tookTooLong;
            tookTooLong = false;
            if (channel == null || failed) return;
            // Without a network nothing is tried in its place, neither another quality, another of its streams nor
            // another channel: it only says so, and plays when the network is back (owner, 2026-12-28: "with no
            // network, if a channel fails, just tell the user that network issues were detected").
            boolean online = online();
            recordPlayTime(); // what it played up to now, before that is looked at
            if (!online || !blame) playTime.settle(); // not the stream's fault: it was watched
            // Full quality would only ask for a bigger decoder. What it played stays watched until it is given up: it may
            // play on now (found by the audit of 2026-12-29: that time was lost).
            else if (liftCap()) {
                load();
                return;
            } else if (playTime.failed(stats, channel, streamUrl())) recordPlayTime(); // and shown without it
            if (blame) noteStreamFailed(channel, sourceIndex);
            forgetFailuresIfPlayed();
            failedSlow |= slow; // with several streams, waiting longer may help as soon as one of them was slow
            if (online) streamsFailed.set(sourceIndex);
            int backup = online ? nextStream() : -1;
            if (backup >= 0) {
                sourceIndex = backup;
                options.newStream();
                clearTrack();
                List<Integer> streams = channel.streams(sourceIndex);
                status(I18n.f("Trying backup stream %d of %d…", streams.indexOf(sourceIndex) + 1, streams.size()));
                load();
                showFailedMarks(channel);
                if (this == active()) {
                    updateNowPlaying();
                    playingChanged();
                    optionsChanged(); // "Switch stream" shows the new one
                }
                return;
            }
            failed = true;
            failedOffline = !online;
            // Later, never right here: a network back this very moment would start this pane again under the rest of
            // this, which stops it and says it failed.
            if (failedOffline) lookForNetworkLater();
            log(online ? "None of its streams worked" : "No network: it plays again when there is one");
            // Not while another pane plays one of its streams: the channel works.
            java.util.Set<String> elsewhere = streamsOnScreen(this);
            if (online && blame && channel.sources.stream().noneMatch(s -> elsewhere.contains(s.url))) stats.failed(channel);
            site.revisions.failing(stats.hasFailing());
            showFailedMarks(channel);
            if (this == active()) {
                updateRadioStage();
                playingChanged();
                if (fullscreen && infoBar.isShown()) updateInfo(); // OK plays it again now
            }
            stopPlayer();
            played.reset(); // the next failure is judged by what plays then
            spinner.setVisibility(View.GONE);
            // Without a network nothing else would play either: this one stays (found in the review of 2026-12-28: it
            // went on through 15 channels, or 25 random ones, and the one that came back was whichever it had reached).
            if (online && random.retry()) {
                int request = random.token();
                status(I18n.t(channel.radio ? "That station isn't working. Trying another…" : "That channel isn't working. Trying another…"));
                skipLater(() -> {
                    if (!stopped && random.accepts(request)) playRandomPick();
                });
                return;
            }
            random.cancel();
            // Surfing carries on to the next one; a channel somebody chose stays, with the message.
            if (online && fullscreen && zapDirection != 0 && zapSkips < MAX_ZAP_SKIPS && on("skipBrokenZap", true) && playlist.size() > 1) {
                zapSkips++;
                int dir = zapDirection;
                status(I18n.t(channel.radio ? "That station isn't working. Skipping to next…" : "That channel isn't working. Skipping to next…"));
                skipLater(() -> {
                    if (fullscreen && zapDirection == dir) zap(dir, true);
                });
                return;
            }
            zapDirection = zapSkips = 0;
            status(failedMessage());
        }

        /** The next stream to try ({@link MainActivity#backupStream}), or -1 when all have failed now. */
        private int nextStream() {
            return backupStream(channel, sourceIndex, streamsFailed, () -> streamsOnScreen(this), i -> stats.streamFailing(channel, i));
        }

        private String failedMessage() {
            if (channel == null) return "";
            return failedText(channel.radio, failedOffline, failedSlow, settingInt("stallSecs", DEFAULT_STALL_SECS), fullscreen && !multiView());
        }

        /** The message says how to go on, which differs between the guide, full screen and multi-view. */
        void screenChanged() {
            // Four streams share the TV's memory: a pane that was alone buffers less once others join, and more again after.
            if (buffering != null) buffering.multiView = multiView();
            if (!fullscreen) {
                cancelSkip();
                random.cancel(); // its next try was that skip: trying this channel again later mustn't jump to another
                zapDirection = zapSkips = 0;
            }
            if (failed && pendingSkip == null) status(failedMessage());
        }

        // -------------------------------------------------------------- what the player says

        @Override public void onPlaybackStateChanged(int state) {
            long now = SystemClock.elapsedRealtime();
            switch (state) {
                case Player.STATE_BUFFERING:
                    options.playing(now, false);
                    if (bufferingSince == 0) bufferingSince = now;
                    spinner.setVisibility(View.VISIBLE);
                    armStall();
                    break;
                case Player.STATE_READY:
                    if (!logPlayed) {
                        log("Plays after " + (now - loadingSince) + " ms");
                        boolean marked = stats.streamFailing(channel, sourceIndex);
                        stats.worked(channel, sourceIndex);
                        site.revisions.failing(stats.hasFailing());
                        if (marked) showFailedMarks(channel);
                    } else if (bufferingSince > 0 && now - bufferingSince >= 1000) {
                        log("Buffered for " + (now - bufferingSince) + " ms");
                        Format video = player.getVideoFormat();
                        if (video != null && options.canAdapt(bufferingSince)
                                && options.rebuffer(video.bitrate, videoTracks(player).rates.keySet())) {
                            log("Automatic quality: temporarily limiting video to " + options.autoLimit / 1000 + " kbps");
                            refreshLimits();
                        }
                    }
                    logPlayed = true;
                    bufferingSince = 0;
                    played.begin();
                    stall.ready();
                    watch();
                    spinner.setVisibility(View.GONE);
                    failed = false;
                    status(null);
                    if (!recorded && channel != null) {
                        recorded = true;
                        random.cancel();
                        zapDirection = zapSkips = 0;
                        // Only channels that actually played; an open Recent list isn't reshuffled under you.
                        if (recentLimit() > 0) recents.add(channel);
                    }
                    if (this == active()) updateRadioStage();
                    break;
                case Player.STATE_ENDED:
                    log("The stream ended");
                    ended();
                    break;
                default:
                    spinner.setVisibility(View.GONE);
            }
        }

        @Override public void onPlayerError(PlaybackException error) {
            if (awaited != null) return; // the stream before's failure: this one is started once the player has taken it (awaitTaken)
            if (playlistAfterAll(error)) return;
            StringBuilder b = new StringBuilder("Error ").append(error.getErrorCodeName());
            int http = 0;
            for (Throwable t = error.getCause(); t != null; t = t.getCause()) {
                if (t instanceof androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) {
                    http = ((androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) t).responseCode; // told with the stream
                } else {
                    b.append(", ").append(t.getClass().getSimpleName());
                }
                if (t.getCause() == t) break;
            }
            String address = address();
            boolean neither = error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED && address != null
                    && UNNAMED_PLAYLISTS.remove(address) != null;
            log(neither ? NEITHER : Diagnostics.inPlainWords(error.errorCode, http)); // what happened, then the player's own name for it
            log(b.toString(), true, http); // and which stream it was
            if (recover(error)) return;
            androidx.media3.common.Format given = error instanceof ExoPlaybackException ? ((ExoPlaybackException) error).rendererFormat : null;
            blameless = noVideoDecoderFree(error.errorCode, given == null ? null : given.sampleMimeType, error.getCause());
            failover();
        }

        @Override public void onVideoSizeChanged(VideoSize size) {
            if (size.width <= 0) return; // it stopped: the last picture keeps its shape
            if (awaited != null) return; // the stream before's: this one's size comes with its own first picture
            log("Picture " + size.width + "×" + size.height + (cap > 0 ? " (limit for this pane: " + cap + "p"
                    + (rateCap != Integer.MAX_VALUE ? ", " + StreamHealth.video(0, 0, 0, rateCap) : "") + ")" : ""));
            boolean heightChanged = videoH != size.height;
            videoW = size.width;
            videoH = size.height;
            if (heightChanged && this == active() && fullscreen && infoBar.isShown()) updateInfo();
            videoPar = size.pixelWidthHeightRatio > 0 ? size.pixelWidthHeightRatio : 1f;
            fit();
            logo.setVisibility(View.GONE);
        }

        @Override public void onRenderedFirstFrame() {
            if (awaited != null) return; // the stream before's: its picture stays covered
            cover.setVisibility(View.GONE);
        }

        @Override public void onIsPlayingChanged(boolean isPlaying) {
            played.playing(isPlaying, SystemClock.elapsedRealtime());
            recordPlayTime();
            updateKeepScreenOn();
        }

        @Override public void onPlayWhenReadyChanged(boolean playWhenReady, int reason) {
            // After the player is done telling: a pause stops it.
            if (pausedItself(playWhenReady, reason)) ui.post(MainActivity.this::pausedByItself);
        }

        /** Another stream or channel: no song yet. */
        private void clearTrack() {
            track = null;
            trackArtwork = null;
        }

        @Override public void onMediaMetadataChanged(MediaMetadata metadata) {
            if (awaited != null) return; // a song of the station before
            RadioTrack info = RadioTrack.from(metadata).besides(channel == null ? null : channel.name);
            if (java.util.Objects.equals(info.title, track) && java.util.Objects.equals(info.artwork, trackArtwork)) return;
            boolean artChanged = !java.util.Objects.equals(info.artwork, trackArtwork);
            track = info.title;
            song = info.song;
            trackArtwork = info.artwork;
            if (artChanged && channel != null && channel.radio) loadRadioArt(logo, channel, trackArtwork);
            if (this != active()) return;
            updateNowPlaying();
            updateRadioStage();
        }

        // For the companion website's diagnostics.
        private long loadingSince, bufferingSince; // 0 when not
        private boolean logPlayed;

        private void log(String event) {
            log(event, false);
        }

        private void log(String event, boolean stream) {
            log(event, stream, 0);
        }

        /**
         * @param stream with the id and address of the stream it plays: where it starts loading, and where it fails
         * @param status what its server refused it with, or 0
         */
        private void log(String event, boolean stream, int status) {
            Diagnostics.log((multiView() ? "Pane " + (Arrays.asList(panes).indexOf(this) + 1) + " of " + splitCount + ": " : "") + event,
                    channel == null ? null : stream ? Diagnostics.stream(channel, sourceIndex, status) : Diagnostics.named(channel));
        }

        private void logLoading() {
            loadingSince = SystemClock.elapsedRealtime();
            bufferingSince = 0;
            logPlayed = false;
            // From Android 14 on, an app on screen is no longer told (onTrimMemory).
            if (!ranLow && Util.memory(MainActivity.this).lowMemory) memoryRanLow("at the start of a stream");
            log((channel.radio ? "Radio: loading stream " : "TV: loading stream ") + (sourceIndex + 1) + " of " + channel.sources.size()
                    + (buffering != null && buffering.savesMemory() ? ", in low memory mode" : ""), true);
        }

        // -------------------------------------------------------------- on screen

        /** Puts the pane somewhere; MATCH for width and height is the whole screen. */
        private int baseCaptionSize = 15;

        void styleCaptions() {
            CaptionChoice size = CaptionChoice.SIZE, position = CaptionChoice.POSITION;
            int percent = Integer.parseInt(size.values[captionChoice(size)]);
            captions.setTextSize(TypedValue.COMPLEX_UNIT_SP, baseCaptionSize * percent / 100f);
            String where = position.values[captionChoice(position)];
            int vertical = "top".equals(where) ? Gravity.TOP : "center".equals(where) ? Gravity.CENTER_VERTICAL : Gravity.BOTTOM;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) captions.getLayoutParams();
            int gravity = vertical | Gravity.CENTER_HORIZONTAL;
            // Room for two lines and the padding: in the black band beside the picture if that holds them.
            int block = 2 * captions.getLineHeight() + captions.getPaddingTop() + captions.getPaddingBottom();
            int edge = vertical == Gravity.CENTER_VERTICAL ? 0 : captionMargin(pictureBand, block, dp(6), dp(10));
            int top = vertical == Gravity.TOP ? edge : 0, bottom = vertical == Gravity.BOTTOM ? edge : 0;
            if (lp.gravity != gravity || lp.topMargin != top || lp.bottomMargin != bottom) {
                lp.gravity = gravity;
                lp.topMargin = top;
                lp.bottomMargin = bottom;
                captions.setLayoutParams(lp);
            }
        }

        /** The black band above and below the picture (it keeps its shape inside the pane), in pixels. */
        private int pictureBand;

        void place(int x, int y, int w, int h, int captionSize) {
            baseCaptionSize = captionSize;
            styleCaptions();
            box.setVisibility(View.VISIBLE);
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) box.getLayoutParams();
            if (lp.width == w && lp.height == h && lp.leftMargin == x && lp.topMargin == y) return;
            lp.width = w;
            lp.height = h;
            lp.leftMargin = x;
            lp.topMargin = y;
            box.setLayoutParams(lp);
        }

        /** The picture keeps its shape inside the pane. */
        private void fit() {
            int cw = box.getWidth(), ch = box.getHeight();
            int w = MATCH, h = MATCH;
            if (videoW > 0 && videoH > 0 && cw > 0 && ch > 0) {
                float aspect = videoW * videoPar / videoH;
                if ((float) cw / ch > aspect) {
                    h = ch;
                    w = Math.round(ch * aspect);
                } else {
                    w = cw;
                    h = Math.round(cw / aspect);
                }
            }
            resize(surface, w, h);
            int band = h == MATCH ? 0 : Math.max(0, (ch - h) / 2);
            if (band != pictureBand) { // captions follow the picture's edge
                pictureBand = band;
                styleCaptions();
                liftCaptions();
            }
            int side = Math.max(dp(40), Math.round(Math.min(cw, ch) * 0.45f));
            resize(logo, side, side);
        }

        private void resize(View v, int w, int h) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) v.getLayoutParams();
            if (lp.width == w && lp.height == h) return;
            lp.width = w;
            lp.height = h;
            v.setLayoutParams(lp);
        }

        /** Reads the player once, into the Stream health tile. Called only while it shows this pane. */
        void sampleHealth() {
            ExoPlayer p = player;
            StreamHealth.State state = p == null ? StreamHealth.State.LOADING
                    : StreamHealth.state(failed || p.getPlayerError() != null, p.getPlaybackState(),
                    p.getPlayWhenReady(), p.isPlaying(), paused);
            long buffering = health.track(state, SystemClock.uptimeMillis());
            android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder();
            readingsTitle(b, "Stream health", state.label, state.color);
            // With several streams on screen, which one these are.
            if (multiView() && channel != null) b.append('\n').append(channel.name, new android.text.style.StyleSpan(Typeface.BOLD), 0);
            if (p != null) {
                Format v = p.getVideoFormat(), a = p.getAudioFormat();
                if (v != null) {
                    healthRow(b, "Video", StreamHealth.video(v.width, v.height, v.frameRate, v.bitrate));
                    healthRow(b, "Codec", StreamHealth.codec(v.codecs, v.sampleMimeType));
                }
                if (a != null) {
                    healthRow(b, "Audio", StreamHealth.audio(StreamHealth.codec(a.codecs, a.sampleMimeType),
                            a.sampleRate, a.channelCount, a.bitrate));
                    if (VolumeLeveler.enabled && leveler != null) {
                        healthRow(b, "Even volume", String.format(Locale.ROOT, "%+.1f dB", leveler.gainDb()));
                    }
                }
                if (p.getPlaybackState() != Player.STATE_IDLE) {
                    healthRow(b, "Buffer", StreamHealth.seconds(p.getTotalBufferedDuration() / 1000.0));
                }
                long delay = behindLiveEdge(p);
                if (delay != C.TIME_UNSET) {
                    healthRow(b, "Live delay", StreamHealth.delay(delay)
                            + (frozenLive(p) ? Channel.KINDS + I18n.t("feed stopped updating") : ""));
                }
                androidx.media3.exoplayer.DecoderCounters counters = p.getVideoDecoderCounters();
                if (counters != null) {
                    counters.ensureUpdated();
                    healthRow(b, "Dropped frames", String.valueOf(counters.droppedBufferCount));
                }
            }
            healthRow(b, "Time buffering", StreamHealth.seconds(buffering / 1000.0));
            UiWrites.setIfChanged(healthTile, b);
        }

        private void healthRow(android.text.SpannableStringBuilder b, String label, String value) {
            readingsRow(b, I18n.t(label), value);
        }

        void resetTracks() {
            clearCues();
            cuesSeen = false;
            subtitlesLeftOut = false;
            subtitlesLeftOutTimes = 0;
            captionsOn = options.captions(captionsOn());
            TrackSelectionParameters.Builder b = player.getTrackSelectionParameters().buildUpon()
                    .clearOverridesOfType(C.TRACK_TYPE_AUDIO);
            b.clearOverridesOfType(C.TRACK_TYPE_VIDEO);
            setVideoLimits(b, new VideoLevels()); // its levels are known once it loads
            configureText(b);
        }

        /** Multi-view: the tallest picture worth decoding for this pane's size, or 0 for no limit. */
        private int paneHeight;
        /** The limit in use, and whether the stream has quality levels above it. */
        private int cap, rateCap = Integer.MAX_VALUE;
        private boolean tallerThanCap;
        /** What the player's quality choice keeps to; it follows cap and rateCap. */
        private final PaneSelection.Limit limit = new PaneSelection.Limit();

        /**
         * A small pane gets a lower quality level of the stream it is playing, when it has several. Other
         * streams of the channel are never swapped in for this: they can carry different programs.
         */
        private void setVideoLimits(TrackSelectionParameters.Builder b, VideoLevels levels) {
            java.util.Set<Integer> heights = levels.heights.keySet();
            cap = options.cap(paneHeight, heights);
            // Levels without sizes pass any size limit: those are limited by rate instead.
            rateCap = levels.byRate() ? options.rateCap(paneHeight, levels.rates.keySet()) : Integer.MAX_VALUE;
            tallerThanCap = StreamOptions.tallerThan(cap, heights)
                    || (rateCap != Integer.MAX_VALUE && levels.rates.keySet().stream().anyMatch(r -> r > rateCap));
            // The pane's size goes to the quality choice itself (PaneSelection), not to the player's settings.
            limit.height = cap;
            limit.rate = rateCap;
            b.setMaxVideoBitrate(options.autoLimit).clearVideoSizeConstraints();
        }

        void limitTo(int height) {
            if (paneHeight == height) return;
            paneHeight = height;
            refreshLimits();
        }

        /** The lower quality didn't work: true when the same stream is worth another try without the limit. */
        boolean liftCap() {
            if (options.retryWithoutLimit()) {
                log("Retrying the same stream without the temporary bitrate limit");
                return true;
            }
            if (!tallerThanCap || options.uncapped) return false;
            options.uncapped = true;
            log("The lower quality failed: trying the same stream at full quality");
            return true;
        }

        void applyQuality(TrackSelectionOverride choice) {
            if (player == null) return;
            TrackSelectionParameters.Builder b = player.getTrackSelectionParameters().buildUpon()
                    .clearOverridesOfType(C.TRACK_TYPE_VIDEO);
            setVideoLimits(b, videoTracks(player));
            if (choice != null) b.setOverrideForType(choice);
            changeTracks(b.build());
        }

        void refreshLimits() {
            if (player == null) return;
            TrackSelectionParameters.Builder b = player.getTrackSelectionParameters().buildUpon();
            setVideoLimits(b, videoTracks(player));
            changeTracks(b.build());
        }

        /**
         * Other tracks, chosen by WorldTV or by hand. The player may empty what it has loaded for it: the buffering that
         * follows is no sign of a slow connection, and the quality isn't lowered for it (the audio track chosen by hand
         * and subtitles left out or tried again didn't say so, found in the review of 2026-12-28).
         */
        private void changeTracks(TrackSelectionParameters next) {
            if (next.equals(player.getTrackSelectionParameters())) return;
            options.tracksChanged(SystemClock.elapsedRealtime());
            player.setTrackSelectionParameters(next);
        }

        void setCaptions(boolean on) {
            if (player == null || captionsOn == on) return;
            captionsOn = on;
            clearCues();
            if (on && subtitlesLeftOut) bringSubtitlesBack(); // asked for by hand: tried again at once
            if (on) onCues(player.getCurrentCues());
        }

        /**
         * True when the stream has captions: it declares a caption or subtitle track, or caption text has
         * arrived. Streams that don't declare theirs still get an empty caption track from the player, so
         * an undeclared track alone doesn't count.
         */
        boolean captionsAvailable() {
            if (player == null) return false;
            if (cuesSeen) return true;
            for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
                if (group.getType() != C.TRACK_TYPE_TEXT) continue;
                for (int i = 0; i < group.length; i++) {
                    Format f = group.getTrackFormat(i);
                    if (declaresCaptions(f)) return true;
                }
            }
            return false;
        }

        /** Captions are always decoded (cheap), so their arrival can be noticed; they're shown only when on. */
        private void configureText(TrackSelectionParameters.Builder b) {
            b.clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setPreferredTextLanguage(I18n.locale().getLanguage()).setSelectUndeterminedTextLanguage(true);
            player.setTrackSelectionParameters(b.build());
        }

        /** The page over the picture opened or closed (captionsCovered): its captions go, or the one being said shows. */
        void coverCaptions() {
            if (player == null || !captionsOn) return;
            if (captionsCovered) clearCues();
            else onCues(player.getCurrentCues());
        }

        private void clearCues() {
            captions.setText("");
            captions.setVisibility(View.GONE);
        }

        @Override public void onCues(CueGroup cues) {
            if (player == null || awaited != null) return; // or captions of the stream before
            if (!cuesSeen) {
                for (Cue cue : cues.cues) if (cue.text != null && cue.text.length() > 0) cuesSeen = true;
                if (cuesSeen && this == active()) tracksChanged(); // Closed captions has something to offer now
            }
            if (!captionsOn || captionsCovered) return;
            UiWrites.setIfChanged(captions, joinCues(cues.cues));
            captions.setVisibility(captions.length() == 0 ? View.GONE : View.VISIBLE);
        }

        @Override public void onTracksChanged(Tracks tracks) {
            if (player == null) return;
            if (this == active()) tracksChanged();
            if (!tracks.getGroups().isEmpty()) {
                VideoLevels available = videoTracks(player);
                if (!options.automatic() && !available.choices().isEmpty()) {
                    TrackSelectionOverride choice = available.choices().get(available.selected(options));
                    if (choice == null) options.quality(0, false);
                    if (choice == null || !player.getTrackSelectionParameters().overrides.containsValue(choice)) {
                        applyQuality(choice);
                    }
                }
                refreshLimits(); // the pane's limits for these levels; nothing changes when they are the same
            }
            // The audio track chosen for this stream, when it was loaded again (found 2026-12-26: it was back on
            // the first one after every stall, pause or time off screen).
            TrackSelectionOverride audio = chosenAudio(tracks, options.audio);
            if (audio != null && !player.getTrackSelectionParameters().overrides.containsValue(audio)) {
                changeTracks(player.getTrackSelectionParameters().buildUpon().setOverrideForType(audio).build());
            }
            if (subtitlesLeftOut) return; // no caption track for now: they held the stream up
            // A caption track is selected even while captions are off, so their arrival is noticed.
            TrackSelectionOverride fallback = null;
            for (Tracks.Group group : tracks.getGroups()) {
                if (group.getType() != C.TRACK_TYPE_TEXT) continue;
                if (group.isSelected()) return;
                if (fallback != null) continue;
                for (int i = 0; i < group.length; i++) {
                    if (group.isTrackSupported(i)) {
                        fallback = new TrackSelectionOverride(group.getMediaTrackGroup(), i);
                        break;
                    }
                }
            }
            if (fallback != null) player.setTrackSelectionParameters(player.getTrackSelectionParameters()
                    .buildUpon().setOverrideForType(fallback).build());
        }
    }

    /**
     * Caption lines to show, one per cue. HLS subtitle segments repeat a cue that crosses into the next
     * segment (Pluto does), so the player can hold the same line twice at once: show it only once.
     */
    private static String words(CharSequence text) {
        return text.toString().replaceAll("\\s+", " ").trim();
    }

    /**
     * Whether a text track says it has captions that can be shown: a name or a language, and words. Subtitles that
     * are pictures (DVB's, a Blu-ray's or a DVD's) aren't drawn, so they are nothing to offer Closed captions for
     * (found 2026-12-26: turned on, nothing ever showed).
     */
    static boolean declaresCaptions(Format f) {
        for (String kind : new String[]{f.sampleMimeType, f.codecs}) { // the player's own cue format names the stream's in codecs
            if (MimeTypes.APPLICATION_DVBSUBS.equals(kind) || MimeTypes.APPLICATION_PGS.equals(kind) || MimeTypes.APPLICATION_VOBSUB.equals(kind)) return false;
        }
        return f.label != null || (f.language != null && !"und".equals(f.language));
    }

    /**
     * Whether subtitles with a playlist of their own are chosen (an HLS stream's SUBTITLES track): the ones that are
     * loaded apart from the picture and can hold it up. Captions sent inside the picture (CEA-608 and 708) can't.
     */
    static boolean ownSubtitlesChosen(Tracks tracks) {
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() != C.TRACK_TYPE_TEXT || !group.isSelected()) continue;
            for (int i = 0; i < group.length; i++) {
                Format f = group.getTrackFormat(i);
                if (group.isTrackSelected(i) && MimeTypes.APPLICATION_M3U8.equals(f.containerMimeType)
                        && !MimeTypes.APPLICATION_CEA608.equals(f.sampleMimeType) && !MimeTypes.APPLICATION_CEA708.equals(f.sampleMimeType)) {
                    return true;
                }
            }
        }
        return false;
    }

    static CharSequence joinCues(List<Cue> cues) {
        StringBuilder lines = new StringBuilder();
        java.util.Set<String> seenCues = new java.util.HashSet<>(), linesSeen = new java.util.HashSet<>();
        for (Cue cue : cues) {
            if (cue.text == null || cue.text.length() == 0) continue;
            // Copies can differ in spacing or where the line breaks: compare the words only.
            if (!seenCues.add(words(cue.text))) continue;
            for (String line : cue.text.toString().split("\n")) {
                String key = words(line);
                if (key.isEmpty() || !linesSeen.add(key)) continue; // a line already on screen shows once
                if (lines.length() > 0) lines.append('\n');
                lines.append(line.trim());
            }
        }
        return lines;
    }

    private void buildSplitScreen() {
        splitOutline = new SplitOutline(ui, dp(3), ACCENT);

        splitBar = vbox();
        splitBar.setPadding(dp(24), dp(16), dp(24), dp(16));
        splitBar.setBackground(bottomShade());
        splitHint = text(HINT_SP, TEXT, false); // over the picture
        splitHint.setGravity(Gravity.CENTER);
        splitBar.addView(splitHint);
        splitBar.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> liftOverlays());
        splitBar.setVisibility(View.GONE);
        root.addView(splitBar, new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM));
        buildSplitPicker();
    }

    private java.util.Set<String> channelsOnScreen() {
        java.util.Set<String> out = new java.util.HashSet<>();
        for (Pane p : panes) if (p.channel != null) out.add(p.channel.key());
        return out;
    }

    /** The addresses of the streams the panes play, but not {@code but}'s (or null: all of them). */
    private java.util.Set<String> streamsOnScreen(Pane but) {
        if (but != null && !multiView()) return Collections.emptySet(); // asked at every tick of a stall
        java.util.Set<String> out = new java.util.HashSet<>();
        for (Pane p : panes) if (p != but && p.address() != null) out.add(p.address());
        return out;
    }

    /**
     * The stream to try after {@code from} fails, or -1 when none is left: one of its own feed first, which shows the
     * same programs (the Guide's, when it was played from there: owner, 2026-12-21), then any other; within each, one
     * that worked the last time before one that didn't, in the channel's order after {@code from}. Not one that has
     * failed now, nor one another pane plays.
     *
     * @param onScreen the addresses the other panes play: asked for only when there is a stream they decide on, as a
     *                 silent stream's is looked for each second
     */
    static int backupStream(Channel c, int from, java.util.BitSet failedNow, java.util.function.Supplier<java.util.Set<String>> onScreen,
                            java.util.function.IntPredicate failedBefore) {
        int n = c.sources.size(), best = -1, bestRank = Integer.MAX_VALUE;
        String feed = from >= 0 && from < n ? c.sources.get(from).feed : null;
        java.util.Set<String> elsewhere = null;
        for (int k = 1; k < n; k++) {
            int i = (from + k) % n;
            if (failedNow.get(i)) continue;
            if (elsewhere == null) elsewhere = onScreen.get();
            if (elsewhere.contains(c.sources.get(i).url)) continue;
            int rank = (feed != null && feed.equals(c.sources.get(i).feed) ? 0 : 2) + (failedBefore.test(i) ? 1 : 0);
            if (rank < bestRank) {
                best = i;
                bestRank = rank;
            }
        }
        return best;
    }

    /**
     * Whether a channel has a stream for another pane: the same stream never plays in two, but different streams of one
     * channel can (owner, 2026-12-19). One tied to a stream by a group stands for that stream alone.
     */
    static boolean canAddStream(Channel channel, java.util.Set<String> playing) {
        if (channel.radio) return false;
        int tied = channel.groupStream();
        if (tied >= 0) return !playing.contains(channel.sources.get(tied).url);
        for (Channel.Source s : channel.sources) if (!playing.contains(s.url)) return true;
        return false;
    }

    /**
     * The streams of a channel to choose from that no other pane plays: hidden ones too when only those are left.
     *
     * @param keep as for {@link Channel#streams}
     */
    static List<Integer> freeStreams(Channel c, int keep, java.util.Set<String> playing) {
        List<Integer> free = c.streams(keep);
        free.removeIf(i -> playing.contains(c.sources.get(i).url));
        for (int i = 0; free.isEmpty() && i < c.sources.size(); i++) if (!playing.contains(c.sources.get(i).url)) free.add(i);
        return free;
    }

    /** Commit the new pane only after the viewer has chosen its channel. */
    private void addMultiViewStream(List<Channel> choices, int position) {
        // A pane may have gone on to another channel while the picker was open.
        if (!canAddStream(choices.get(position), streamsOnScreen(null))) {
            if (splitPickerShowing()) refreshSplitPickerList();
            return;
        }
        addPane(p -> p.play(choices, position));
    }

    private void addPane(java.util.function.Consumer<Pane> play) {
        if (current() == null || current().radio || splitCount >= MAX_SPLIT) return; // also into the preview, at start
        hideSplitPicker();
        if (!multiView()) {
            layoutAsLeft(on("multiFocus", false) ? 0 : -1);
            setInfoVisible(false);
            ui.removeCallbacks(hideInfo);
        }
        play.accept(panes[splitCount++]);
        panesChanged();
    }

    /** After a pane was added, removed or moved. */
    private void panesChanged() {
        coverBrowse(); // the screen's background shows between panes (into multi-view or out of it)
        layoutPlayer();
        applyVolume();
        updateRadioStage();
        for (int i = 0; i < splitCount; i++) panes[i].screenChanged();
        placeHealth();
        showSplitBar();
    }

    private void removeActiveMultiViewStream() {
        if (!multiView()) return;
        if (splitCount <= 2) {
            // Removing the active stream in 2-stream mode keeps the OTHER stream in full screen.
            splitActive = splitActive == 0 ? 1 : 0;
            exitSplitScreen(true);
            return;
        }
        multiLayout.remove(splitActive);
        Pane gone = active();
        int last = splitCount - 1;
        System.arraycopy(panes, splitActive + 1, panes, splitActive, last - splitActive);
        panes[last] = gone;
        splitCount--;
        splitActive = Math.min(splitActive, splitCount - 1);
        gone.release();
        saveLast();
        panesChanged();
    }

    /** Navigates between Multi-View panes spatially using ◀ ▲ ▼ ▶ (dir: 0=up, 1=right, 2=down, 3=left). */
    private void moveSplitFocus(int dir) {
        if (!multiView()) return;
        // Once the cue has faded, the first direction press reveals the audio source.
        if (splitOutline.visible()) {
            int next = multiLayout.move(splitCount, splitActive, dir);
            if (next != splitActive) {
                splitActive = next;
                recordPlayTime();
                applyVolume();
                syncHealth();
            }
        }
        showSplitBar();
    }

    /** Back to one stream: the active one, or else the first. It plays on without a break. */
    private void exitSplitScreen(boolean keepActive) {
        if (!multiView()) return;
        hideSplitPicker();
        if (keepActive) {
            Pane kept = active();
            panes[splitActive] = panes[0];
            panes[0] = kept;
            if (splitActive > 0) kept.before(panes[splitActive]);
        }
        splitOutline.clear();
        splitCount = 1;
        splitActive = 0;
        ui.removeCallbacks(hideSplitBar);
        hideSplitHud();
        for (int i = 1; i < panes.length; i++) panes[i].release();
        saveLast();
        coverBrowse(); // one stream in full screen covers the screen's background again
        layoutPlayer();
        applyVolume();
        recordPlayTime();
        updateNowPlaying();
        panes[0].screenChanged();
        syncReadings();
        if (!fullscreen) {
            checkPlayingRow();
            refreshVisibleChannelRows(channelList, shownCountries, shown, ROW_PLAYING, null);
            offerUpdateSoon(1000); // one that waited for the end of multi-view in the preview
        }
        if (fullscreen && keepActive) showInfo();
    }

    private void stylePaneBadge(TextView badge, Channel c, boolean active) {
        if (!multiView() || c == null) {
            badge.setVisibility(View.GONE);
            return;
        }
        UiWrites.setIfChanged(badge, (active ? "🔊  " : "🔇  ") + c.name);
        badge.setActivated(active); // its ring and text: badge()
        badge.setVisibility(View.VISIBLE);
    }

    private void showSplitBar() {
        if (!multiView() || !fullscreen || splitBar == null || stopped) return;
        splitOutline.show(active().box);
        for (Pane p : panes) stylePaneBadge(p.badge, p.channel, p == active());
        UiWrites.setIfChanged(splitHint, KeyHints.row(I18n.t("◀ ▲ ▼ ▶  select stream"), I18n.t("OK  change stream"),
                I18n.t("Hold OK  open options"), I18n.t("BACK  keep streams and go back")));
        show(splitBar, KeyHints.shown); // it holds nothing else
        liftOverlays();
        ui.removeCallbacks(hideSplitBar);
        ui.postDelayed(hideSplitBar, settingInt("infoSecs", 5) * 1000L);
    }

    private void hideSplitHud() {
        if (splitBar != null) splitBar.setVisibility(View.GONE);
        for (Pane p : panes) p.badge.setVisibility(View.GONE);
        liftOverlays();
    }

    /** That Random has nothing left to play, by what it picks from: a TV channel can play over Radio's page. */
    static String nothingToPlay(List<Channel> from, boolean radioPage) {
        return I18n.t((from.isEmpty() ? radioPage : from.get(0).radio) ? "No stations found." : "No channels here.");
    }

    /** Random in the pop-up: one of the channels its search and filters leave, or of the open group, for the active pane. */
    private void playRandomFromPicker() {
        if (randomFromAll(true)) {
            playRandomStation(true); // before the pop-up lets go of its list
            hideSplitPicker();
            return;
        }
        List<Channel> pool = new ArrayList<>(splitPickerChannels);
        if (pool.isEmpty() && pickerLoading) { // the stations arrive a moment later, as in Search & browse
            pickerRandomWait.on(splitPickerLoad);
            return;
        }
        boolean filtered = splitPickerTab == TAB_BROWSE; // a group stays what CH+/- go through
        String problem = randomProblem(pool, splitPickerRadio);
        if (problem != null) {
            toast(problem); // the pop-up stays, to choose something else
            return;
        }
        if (splitPickerAdding) {
            addPane(p -> p.playRandom(notePrimeList(pool, filtered)));
            return;
        }
        hideSplitPicker();
        playRandom(notePrimeList(pool, filtered));
    }

    // The channel pop-up's tabs (Random sits after Recent searches in the filter chip row, matching Search & browse).
    private static final int TAB_BROWSE = 0, TAB_GROUPS = 1, TAB_RECENT = 2, TAB_COUNT = 3;

    /** The channel pop-up's tabs, by TAB_ number. */
    private static String[] tabLabels() {
        return new String[]{
                "🔎 " + I18n.t("Search & browse"),
                "📁 " + I18n.t("Groups"),
                "🕘 " + I18n.t("Recent"),
        };
    }

    /** The channel pop-up's tabs. */
    private LinearLayout tabRow(LinearLayout parent, java.util.function.IntConsumer onTab) {
        return tabRow(parent, tabLabels(), onTab);
    }

    /**
     * Tabs, in a row of chips like the filters under them. Only the open tab shows its name beside its icon (the
     * label's part before its first space), so all fit beside each other in any language; every tab's name is its
     * description (read out; the globe's explored list also names a highlighted closed one in its hints).
     */
    private LinearLayout tabRow(LinearLayout parent, String[] labels, java.util.function.IntConsumer onTab) {
        Tray tray = new Tray();
        LinearLayout row = browseChipRow(tray);
        setChipRowVisible(row, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.bottomMargin = dp(8);
        parent.addView(tray, lp);
        for (int i = 0; i < labels.length; i++) {
            final int tab = i;
            TextView t = browseChip(row, "tab" + i, labels[i], false, () -> onTab.accept(tab)); // tabs look like the filters under them
            t.setContentDescription(labels[i]);
            selectTab(t, false);
        }
        return row;
    }

    /** Opens one tab of a row made by tabRow and closes the others; only the two that change are touched. */
    private static void openTab(ViewGroup tabs, int open) {
        for (int i = 0; i < tabs.getChildCount(); i++) selectTab(tabs.getChildAt(i), i == open);
    }

    /**
     * The name of the tab of {@code tabs} that has the highlight, for the hints under the globe's explored list, or
     * null when the highlight is elsewhere or on the open tab, which shows its name itself (owner, 2026-12-29).
     */
    private static String tabName(View f, ViewGroup tabs) {
        return f != null && f.getParent() == tabs && !f.isSelected() ? f.getContentDescription().toString() : null;
    }

    /** Opens or closes a tab's look: chosen, it shows its name beside its icon; else the icon alone. */
    private static void selectTab(View tab, boolean selected) {
        tab.setSelected(selected);
        showName(tab, selected);
    }

    /** Random on Search & browse (its only place, owner 2026-12-17): one of what its search and filters leave. */
    private void playRandomHere() {
        if (randomFromAll(false)) playRandomStation(false);
        else if (loadingMore && shown.isEmpty()) randomWait.on(loadToken); // the stations arrive a moment later
        else playRandom(shown);
    }

    /** Random waits for the list being loaded (by its loadToken). */
    private final LoadWait randomWait = new LoadWait();
    /** How often something to play, or a pause, was chosen, in any pane: Random's answer, when it comes later, must not replace it. */
    private int choices;

    private void somethingChosen() {
        choices++;
        randomWait.cancel();
        pickerRandomWait.cancel();
    }

    /** Plays something from the list just loaded, when Random was chosen while it loaded. */
    private void randomOnceLoaded(int token) {
        // Not under a page or a list opened meanwhile (found 2026-12-26: it went full screen behind Settings), nor over
        // what was opened in full screen.
        if (randomWait.arrived(token) && !fullscreen && !anyOverlayShowing()) playRandom(shown);
    }

    /** The next shown chip or tab to the right (or left) of {@code f} in its row, or null at the end. */
    private static View besideAlongRow(View f, boolean right) {
        if (f == null || !(f.getParent() instanceof ViewGroup)) return null;
        ViewGroup row = (ViewGroup) f.getParent();
        for (int i = row.indexOfChild(f) + (right ? 1 : -1); i >= 0 && i < row.getChildCount(); i += right ? 1 : -1) {
            if (row.getChildAt(i).getVisibility() == View.VISIBLE) return row.getChildAt(i);
        }
        return null;
    }

    /**
     * ← → ↑ ↓ on the single icon/search row above the list, stopping at its ends.
     */
    private boolean browseBarKey(KeyEvent e, int k, boolean down) {
        View f = getCurrentFocus();
        if (fullscreen || f == null || f == channelList || !isInside(f, midPane)) return false;
        if (f == emptyText) { // "nothing found": ▲ goes up to the search and filters, the others have nowhere to go
            if (k == KeyEvent.KEYCODE_DPAD_UP && down && browseBar.getVisibility() == View.VISIBLE) browseFilterTarget().requestFocus();
            if (k == KeyEvent.KEYCODE_DPAD_LEFT) leftToMenu(e);
            return isArrow(k);
        }
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_UP:
                return true; // single row above the list: nothing further up
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (f == searchBox || f == searchChip || isInside(f, browseBar)) {
                    if (down && channelAdapter.getCount() > 0) channelList.requestFocus();
                    return true;
                }
                return false;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT: {
                boolean right = k == KeyEvent.KEYCODE_DPAD_RIGHT;
                View next = null;
                if (f == searchBox) {
                    if (browsePill.caretMoves(right)) return false;
                    next = right ? firstFilterChip(false) : null;
                } else {
                    next = besideAlongRow(f, right);
                    if (!right && next == null && onSearchPage()
                            && (f.getParent() == browseCountryRow || f.getParent() == recentSearchRow)) {
                        if (down) browsePill.focus();
                        return true;
                    }
                }
                if (next != null && down) next.requestFocus();
                else if (next == null && !right) leftToMenu(e);
                return true;
            }
            default:
                return false;
        }
    }

    private void buildSplitPicker() {
        splitPickerOverlay = new FrameLayout(this);
        LinearLayout panel = sidePanel(splitPickerOverlay, 530);

        splitPickerTitle = marquee(titleText(true), true);
        splitPickerCount = countText();
        TitleRow head = new TitleRow(splitPickerTitle, splitPickerCount, true);
        head.setPadding(0, 0, 0, dp(POPUP_HEAD_DP));
        panel.addView(head);

        splitPickerTabs = tabRow(panel, this::selectSplitPickerTab);

        LinearLayout pickerChipsWrap = searchRow(true, 190);
        splitPickerSearch.setOnFocusChangeListener((v, has) -> {
            if (has || !splitPickerShowing() || splitPickerChannels.isEmpty()) return;
            rememberTyped(splitPickerSearch.getText().toString().trim(), true);
        });
        pickerPill.onTyped(this::splitPickerShowing, () -> splitPickerRadio ? 900 : 300, this::refreshSplitPickerList);
        splitPickerFilterRow = browseChipRow(pickerChipsWrap);
        ((ChipRow) splitPickerFilterRow).lead = pickerPill.chip;
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(MATCH, WRAP);
        rlp.bottomMargin = dp(8);
        panel.addView(splitPickerSearchRow, rlp);

        FrameLayout listWrap = new FrameLayout(this);
        splitPickerList = list(); // as in Search & browse
        fadeEdges(splitPickerList, 40);
        splitPickerList.setChoiceMode(ListView.CHOICE_MODE_NONE);
        splitPickerEmpty = text(ROW_SP, MUTED, false); // as Search & browse's
        splitPickerEmpty.setGravity(Gravity.CENTER);
        splitPickerEmpty.setText(I18n.t("No channels here."));
        splitPickerList.setEmptyView(splitPickerEmpty);
        splitPickerAdapter = new ChannelAdapter(true);
        splitPickerList.setAdapter(splitPickerAdapter);
        splitPickerAdapter.registerDataSetObserver(new DataSetObserver() {
            @Override public void onChanged() { // another tab, or a list to go to
                if (isInside(getCurrentFocus(), splitPickerOverlay)) showSplitPickerKeys(getCurrentFocus());
            }
        });
        splitPickerList.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0) return;
            if (position < splitPickerCountries.size()) {
                Group g = splitPickerCountries.get(position);
                rememberSearch(g.type == Group.CATEGORY ? categoryLabel(g.id, splitPickerRadio) : g.name(), true);
                if (splitPickerRadio) {
                    radioBrowse.country(g.id);
                    pickerPill.set("");
                    changeRadioFilter(true);
                    focusPickerResults(); // its stations arrive a moment later: the list is empty until then
                } else if (g.type == Group.CATEGORY) choosePickerCategory(g.id, true);
                else choosePickerCountry(g.id, true);
                return;
            }
            int row = position - splitPickerCountries.size();
            if (row >= splitPickerChannels.size()) return;
            int from = allLists[1].from == null ? 0 : nearFrom(row), at = row - from; // as keepNear
            List<Channel> copy = allLists[1].from == null ? new ArrayList<>(splitPickerChannels) : near(splitPickerChannels, from);
            boolean filtered = splitPickerTab == TAB_BROWSE;
            chooseStream(copy.get(at), splitPickerList, () -> {
                tieToGroup(copy, at, true);
                notePrimeList(copy, filtered);
                if (splitPickerAdding) {
                    addMultiViewStream(copy, at);
                } else if (multiView() && !canAddStream(copy.get(at), playingToExclude(true))) {
                    refreshSplitPickerList(); // another pane went on to it while the pop-up was open
                } else {
                    hideSplitPicker();
                    play(copy, at, false);
                }
            });
        });
        splitPickerList.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                updatePickerCount();
                loadFurther(true, position);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        listWrap.addView(splitPickerList, new FrameLayout.LayoutParams(MATCH, MATCH));
        listWrap.addView(splitPickerEmpty, new FrameLayout.LayoutParams(MATCH, MATCH));
        panel.addView(listWrap, new LinearLayout.LayoutParams(MATCH, 0, 1));
        splitPickerKeys = hintText();
        splitPickerKeys.setGravity(Gravity.CENTER_VERTICAL); // one line of them is in the middle of its box
        splitPickerKeys.setMinLines(2); // as many as most places need: the list over them stays as high
        panel.addView(splitPickerKeys, keysBox(splitPickerKeys, 10, 0));
    }

    /** What the keys do where the highlight is in the pop-up. */
    private TextView splitPickerKeys;

    private void showSplitPickerKeys(View f) {
        // On the tabs, the search and its filters the arrows go where one expects.
        boolean over = f != null && (f == splitPickerSearch || f == splitPickerSearchChip || isInside(f, splitPickerFilterRow) || f.getParent() == splitPickerTabs);
        showKeys(splitPickerKeys, KeyHints.row(over ? null : holdsToFilters() ? toFilters(splitPickerTab == TAB_BROWSE) : I18n.t("▲ at the top  ·  go to tabs")));
    }

    /** Whether ◀ held in the pop-up's list has somewhere to go: the search's filters, or a group's row whatever its order. */
    private boolean holdsToFilters() {
        return splitPickerTab == TAB_BROWSE || splitPickerTab == TAB_GROUPS;
    }

    /** Where a held ◀ or ▶ goes from a list: the filters of a search, or a group's row (sideArrow). */
    private static String toFilters(boolean search) {
        return I18n.t(search ? "Hold ◀  ·  jump to filters" : "Hold ◀  ·  jump to group menu");
    }

    /** Shows the keys for where the highlight is now. Fewer keep the height there was, so that nothing near them moves, and with none the box goes but its place stays. */
    private static void showKeys(TextView view, CharSequence keys) {
        if (view.getHeight() > view.getMinHeight()) view.setMinHeight(view.getHeight());
        UiWrites.setIfChanged(view, keys);
        showKeysBox(view);
    }

    /** The box around a page's keys: with none to tell of it goes but keeps its place, and with the hints turned off it leaves that too. */
    private static void showKeysBox(TextView view) {
        int box = view.length() > 0 ? View.VISIBLE : KeyHints.shown ? View.INVISIBLE : View.GONE;
        if (view.getVisibility() != box) view.setVisibility(box);
    }

    /** Settings, General, Key hints: every page's keys come or go at once, wherever it was changed (the website too). */
    private void keyHintsSet() {
        KeyHints.shown = on("keyHints", true);
        View f = getCurrentFocus();
        updateHints(f);
        showSettingsKeys(f);
        showStatsKeys(f);
        showGuideKeys(f);
        showSplitPickerKeys(f);
        if (globeShowing()) {
            if (menuHasFocus()) showGlobeMenuKeys(f);
            else showGlobeKeys(f != globe);
            if (globeFromStats) showExploredKeys(f);
        }
        if (listPickerShowing() && movingDetail < 0) { // changed on the website while a list is open here
            showListPickerKeys(listPickerFixed >= 0, listPickerSays.getVisibility() == View.VISIBLE ? listPickerSays.getText() : null, listPickerPopup);
        }
        if (!fullscreen) return;
        if (!multiView()) updateInfo();
        else if (!KeyHints.shown) { // its bar holds the keys alone; on again they come with the next key
            show(splitBar, false);
            liftOverlays();
        }
    }

    private boolean splitPickerShowing() {
        return splitPickerOverlay != null && splitPickerOverlay.getVisibility() == View.VISIBLE;
    }

    private void showSplitPicker(boolean adding) {
        if (!fullscreen || (adding && splitCount >= MAX_SPLIT)) return;
        pickerPositions.clear();
        // Its filters are the page's too: what plays from the page's list goes by them (unless that list is from before a change here already).
        if (onSearchPage() && !pickerFiltersChanged && playingFrom(shown)) notePrimeList(shown, true);
        splitPickerAdding = adding;
        splitPickerMenuRow = -1;
        Channel shownCh = current();
        splitPickerRadio = !adding && shownCh != null && shownCh.radio;
        // Starts with the country, category and language chosen in Search & browse.
        pickCountry = browseCountry;
        pickCategory = browseCategory;
        pickLang = setting("broadcastLang", "any");
        pickGroup = pageGroup != null ? pageGroup : statePrefs.getString("group", null);
        ui.removeCallbacks(hideSplitBar);
        pickerPill.open = false;
        pickerPill.set("");
        selectSplitPickerTab(0);
        // Start on the channel that's playing, when it's in the list.
        if (!adding && shownCh != null) {
            int at = indexOfKey(splitPickerChannels, shownCh.key());
            if (at >= 0) splitPickerList.setSelection(at);
        }
        splitPickerOverlay.setVisibility(View.VISIBLE);
        placeReadings();
        if (splitPickerAdapter.getCount() > 0) {
            splitPickerList.requestFocus();
        } else {
            splitPickerTabs.getChildAt(0).requestFocus();
        }
    }

    private void hideSplitPicker() {
        if (!splitPickerShowing()) return;
        hideKeyboard();
        splitPickerOverlay.setVisibility(View.GONE);
        placeReadings();
        pickerFocusWhenLoaded = false;
        splitPickerLoad++;
        pickerPill.cancel();
        splitPickerAdding = false;
        letGoOfPickerLists();
        if (multiView()) showSplitBar();
        if (fullscreen) playerFocus.requestFocus();
    }

    /**
     * The closed pop-up holds no channels: its rows, and what its filters would do, kept the whole list of channels
     * they came from, so after a refresh the old one stayed in memory beside the new one until the pop-up was opened
     * again (found 2026-12-26). It is filled again when it opens.
     */
    private void letGoOfPickerLists() {
        allLists[1].start(null);
        addedIn[1] = null;
        pickerRadioBase.clear();
        // Prime time's stations too when only the pop-up listed them: with TV chosen and a station still playing, no
        // list of Radio's is there to show them (found in the audit of 2026-12-28: they stayed, tens of megabytes).
        if (!radioMode) radio.letGoOfSeveral();
        if (!splitPickerChannels.isEmpty() || !splitPickerCountries.isEmpty()) {
            splitPickerChannels.clear();
            splitPickerCountries.clear();
            splitPickerAdapter.notifyDataSetChanged();
        }
        if (splitPickerFilterRow.getTag() instanceof FilterChips) splitPickerFilterRow.setTag(chipsOf(splitPickerFilterRow).idle());
    }

    private void selectSplitPickerTab(int tab) {
        showSplitPickerTab(tab);
        if (!splitPickerShowing()) return;
        if (splitPickerAdapter.getCount() > 0) splitPickerList.requestFocus();
        else splitPickerTabs.getChildAt(tab).requestFocus();
    }

    /** Fills the list for a tab without moving the highlight. */
    private void showSplitPickerTab(int tab) {
        if (splitPickerShowing()) {
            int at = splitPickerList.getSelectedItemPosition();
            if (at >= 0) pickerPositions.put(splitPickerTab, new ListCursor(splitPickerCountries, splitPickerChannels, at));
        }
        splitPickerTab = tab;
        if (tab == TAB_BROWSE) pickerPill.open = false;
        openTab(splitPickerTabs, tab);
        refreshSplitPickerList();
        restorePickerPosition();
        if (isInside(getCurrentFocus(), splitPickerOverlay)) showSplitPickerKeys(getCurrentFocus()); // each tab's own
    }

    private void restorePickerPosition() {
        if (splitPickerAdapter.getCount() == 0) return;
        ListCursor previous = pickerPositions.get(splitPickerTab);
        splitPickerList.setSelection(previous == null ? 0 : previous.resolve(splitPickerCountries, splitPickerChannels));
    }

    private int nextSplitPickerTab(int from, boolean right) {
        return (from + (right ? 1 : TAB_COUNT - 1)) % TAB_COUNT;
    }

    /** Typing in the pop-up, as in Search & browse. */
    private void focusPickerSearch() {
        pickerPill.type(old -> {
            rememberTyped(old, true);
            refreshSplitPickerList();
        });
    }

    private View pickerFilterTarget(View otherwise) {
        return filterBarTarget(true, otherwise);
    }

    /** @param fromList chosen from the results: the search is cleared and focus goes to the channels */
    private void choosePickerCountry(String code, boolean fromList) {
        pickCountry = code;
        pickCategory = categoryFor(code, pickCategory);
        openPickerResults(fromList);
    }

    private void choosePickerCategory(String id, boolean fromList) {
        pickCategory = id;
        openPickerResults(fromList);
    }

    private void openPickerResults(boolean focusResults) {
        savePickerFilters();
        if (focusResults) pickerPill.set("");
        refreshSplitPickerList();
        if (focusResults) focusPickerResults();
    }

    /** The highlight goes to the pop-up's results; while there are none it waits on the filters, for radio's to arrive. */
    private void focusPickerResults() {
        hideKeyboard();
        if (splitPickerAdapter.getCount() > 0) splitPickerList.setSelection(0);
        if (!focusPickerList()) pickerFilterTarget(splitPickerSearch).requestFocus();
    }

    /**
     * The highlight goes to the pop-up's results when there are some. With none, it goes there once they arrive,
     * but only when some are on their way (radio's): nothing else is to move it there later.
     *
     * @return whether it is there
     */
    private boolean focusPickerList() {
        if (splitPickerAdapter.getCount() > 0) {
            splitPickerList.requestFocus();
            return true;
        }
        pickerFocusWhenLoaded = splitPickerRadio && pickerLoading;
        return false;
    }

    /** What the pop-up is for; the channel playing is named on the options pop-up it opens from (owner, 2026-12-16). */
    private void updatePickerTitle() {
        // Named and marked as the options row that opens it.
        UiWrites.setIfChanged(splitPickerTitle, option(splitPickerRadio ? "Change station"
                : splitPickerAdding ? "Add stream" : "Change channel"));
    }

    /** Neither Add stream nor Change channel offers what another pane plays. */
    private void leaveOutPlaying(List<Channel> channels) {
        java.util.Set<String> playing = playingToExclude(true);
        if (playing != null) channels.removeIf(c -> !canAddStream(c, playing));
    }

    /** The pop-up's stations are still being fetched: none may be there yet. */
    private boolean pickerLoading;
    private final LoadWait pickerRandomWait = new LoadWait();

    /** Random was chosen in the pop-up while this load was under way: now it has something to pick from (or says there is nothing). */
    private void pickerRandomOnceLoaded(int load) {
        if (pickerRandomWait.arrived(load) && !overPicker()) playRandomFromPicker();
    }

    /** A list of choices or a form lies over the pop-up: what arrives under it leaves the highlight and the screen alone. */
    private boolean overPicker() {
        return listPickerShowing() || addCustomShowing();
    }

    private void refreshSplitPickerList() {
        pickerPill.cancel();
        allLists[1].start(null);
        pickerLoading = false;
        pickerListOld = false;
        addedIn[1] = null;
        splitPickerChannels.clear();
        splitPickerCountries.clear();
        // Searching and filtering belong to the first tab; the others are plain lists.
        boolean searching = splitPickerTab == TAB_BROWSE;
        String q = searching ? splitPickerSearch.getText().toString().trim() : "";
        final int load = ++splitPickerLoad;
        if (splitPickerTab == TAB_GROUPS) {
            updatePickerTitle();
            String name = openGroupName(true);
            fillGroupRow(name, true);
            splitPickerChannels.addAll(groupChannels(name, true));
            UiWrites.setIfChanged(splitPickerEmpty, nothingInGroup(name, splitPickerRadio));
            splitPickerAdapter.notifyDataSetChanged();
            applySearchRowVisibility(true);
            return;
        }
        if (splitPickerRadio) {
            if (searching) radioFilterChips(splitPickerFilterRow, true);
            applySearchRowVisibility(true);
            refreshRadioPicker(q, load);
            return;
        }
        updatePickerTitle();
        UiWrites.setIfChanged(splitPickerEmpty, nothingListed(false, "No channels here."));
        TvRepository.Data d = tv.data();
        if (!searching) {
            UiWrites.setIfChanged(splitPickerEmpty, nothingRecent(false));
            splitPickerChannels.addAll(recents.list(false, recentLimit()));
            leaveOutPlaying(splitPickerChannels);
        } else if (d == null) {
            UiWrites.setIfChanged(splitPickerEmpty, I18n.t("Loading…"));
        } else {
            BrowseResult found = browseResult(d, q, true);
            splitPickerCountries.addAll(found.rows);
            splitPickerChannels.addAll(found.channels);
            keepAdded(true, sortListed(splitPickerChannels, newestFirst(true)));
            fillBrowseChips(d, found, true);
            if (!q.isEmpty()) UiWrites.setIfChanged(splitPickerEmpty, I18n.f("No channels or countries match “%s”.", q));
        }
        splitPickerAdapter.notifyDataSetChanged();
        applySearchRowVisibility(true);
        if (!splitPickerList.hasFocus()) splitPickerList.setSelection(0);
    }

    /**
     * Change station: the same picker as for TV, filled from the radio directory. Searches and countries
     * load in the background; the global Broadcast language applies, as in the radio lists.
     */
    private void refreshRadioPicker(String q, int load) {
        updatePickerTitle();
        String lang = broadcastLang();
        if (splitPickerTab == TAB_BROWSE) {
            RadioBrowse.Query query = radioBrowse.query(q, lang, primeOnly(), addedOnly(true));
            String from = query.source();
            pickerRadioBase.start(from);
            AllList all = allLists[1];
            RadioRepository.AllStations every = query.everything() ? radio.allStations() : null;
            all.start(every, query.once());
            pickerLoading = true;
            splitPickerCountries.addAll(matchCountries(q));
            UiWrites.setIfChanged(splitPickerEmpty, I18n.t("Loading…"));
            splitPickerAdapter.notifyDataSetChanged();
            runBg(() -> {
                RadioRepository.PageListener page = RadioRepository.whileWanted(() -> load == splitPickerLoad, added -> {
                    postUi(() -> {
                        if (load != splitPickerLoad || !splitPickerShowing()) return;
                        all.told += added.size();
                        if (addPickerPage(added, q)) pickerRandomOnceLoaded(load);
                    });
                    return true;
                });
                boolean loaded = false;
                try {
                    if (every != null) every.load(0, 1, page); // as in loadPaged
                    else query.load(radio, page, feed(pickerRadioBase, from));
                    loaded = true;
                    if (every != null && load == splitPickerLoad) runBg(this::marksAhead);
                } catch (IOException ignored) {
                    // Keep pages already shown if the directory becomes unavailable.
                }
                boolean complete = loaded;
                postUi(() -> {
                    if (load != splitPickerLoad) return;
                    all.loading = pickerLoading = false;
                    all.once = null; // nothing more comes
                    if (!complete && every != null) all.failedAt = SystemClock.elapsedRealtime(); // as in loadPaged
                    if (complete && every == null) pickerRadioBase.done(from);
                    if (splitPickerShowing()) {
                        UiWrites.setIfChanged(splitPickerEmpty, q.isEmpty() && complete ? nothingListed(true, "No stations here.") : I18n.t("No stations here."));
                        if (addNewCountries(q)) splitPickerAdapter.notifyDataSetChanged(); // no station matched, but a country does
                        else updatePickerCount();
                        pickerRandomOnceLoaded(load); // says nothing was found
                        loadFurther(true);
                    }
                });
            });
            return;
        }
        splitPickerChannels.addAll(recents.list(true, recentLimit()));
        UiWrites.setIfChanged(splitPickerEmpty, nothingRecent(true));
        splitPickerAdapter.notifyDataSetChanged();
    }

    /** Another page of the pop-up's stations, as {@link #addPage}. @return whether these are the first in its list */
    private boolean addPickerPage(List<Channel> page, String q) {
        List<Channel> matches = eachOnce(true, filterChannels(page, true, broadcastLang(), primeOnly(), addedOnly(true), current()));
        if (matches.isEmpty()) return false;
        boolean first = splitPickerChannels.isEmpty();
        ListCursor cursor = new ListCursor(splitPickerCountries, splitPickerChannels, splitPickerList.getSelectedItemPosition());
        RadioBrowse.Query.Once once = allLists[1].once;
        List<Channel> merged = withPageSorted(once == null ? splitPickerChannels : once.left(splitPickerChannels), matches, true);
        addNewCountries(q);
        splitPickerChannels.clear(); // played from a copy of it, never from this one
        splitPickerChannels.addAll(merged);
        splitPickerAdapter.notifyDataSetChanged();
        if (pickerFocusWhenLoaded) {
            pickerFocusWhenLoaded = false;
            // Not from a list of choices opened meanwhile: its keys would act on the stations under it.
            if (!overPicker()) splitPickerList.requestFocus();
        }
        if (!first) selectInPlace(splitPickerList, cursor.resolve(splitPickerCountries, splitPickerChannels));
        else if (!splitPickerList.hasFocus()) restorePickerPosition();
        else {
            int index = indexOf(splitPickerChannels, current());
            if (index >= 0) splitPickerList.setSelection(index + splitPickerCountries.size());
        }
        return first;
    }

    /** With Recently added, the pop-up's country rows come with the new stations ({@link #matchCountries}); false if there are none to add. */
    private boolean addNewCountries(String q) {
        return addedOnly(true) && splitPickerCountries.isEmpty() && splitPickerCountries.addAll(matchCountries(q));
    }

    private void toggleInfo() {
        if (!dismissInfo()) showInfo();
    }

    /** Hides the full-screen info; false if it wasn't showing. */
    private boolean dismissInfo() {
        if (infoBar.getVisibility() != View.VISIBLE) return false;
        ui.removeCallbacks(hideInfo);
        setInfoVisible(false);
        return true;
    }

    /**
     * BACK in full screen first closes the channel's info when it is up (owner, 2026-12-29: "have back or ok to close
     * the overlay"), and else goes back to the page it came from; from a station at once, which has only its keys there.
     * So does multi-view, its streams all kept, side by side in the preview.
     */
    private void backFromFullscreen() {
        boolean closed = dismissInfo();
        if (!closed || !multiView() && active().channel != null && active().channel.radio) exitFullscreen();
    }

    /**
     * A pane's player, as every pane gets one: the device tests make theirs here too.
     *
     * @param multiView whether it starts in multi-view, which sets how soon quality steps up for good
     */
    static ExoPlayer.Builder panePlayer(Context context, WholePictures renderers, PaneSelection.Limit limit,
            PaneLoadControl buffering, boolean multiView) {
        buffering.multiView = multiView;
        return new ExoPlayer.Builder(context, renderers).setAudioAttributes(AUDIO, false).setHandleAudioBecomingNoisy(true)
                .setTrackSelector(new androidx.media3.exoplayer.trackselection.DefaultTrackSelector(context,
                        new PaneSelection(limit, multiView ? MULTI_VIEW_BETTER_AFTER_MS
                                : androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection.DEFAULT_MIN_DURATION_FOR_QUALITY_INCREASE_MS)))
                .setLoadControl(buffering);
    }

    /**
     * Smaller buffers for multi-view, where up to four streams share the TV's memory. They are kept full, as
     * one stream's are: a buffer that drains to a few seconds before loading again stalled on servers that send
     * a segment barely faster than it plays, and it can fall out of a short live window meanwhile.
     */
    static DefaultLoadControl multiViewLoadControl(androidx.media3.exoplayer.upstream.DefaultAllocator allocator) {
        return new DefaultLoadControl.Builder().setAllocator(allocator)
                .setBufferDurationsMs(MULTI_VIEW_BUFFER_MS, MULTI_VIEW_BUFFER_MS, 1500, 2500).build();
    }

    static final int MULTI_VIEW_BUFFER_MS = 12_000;

    /**
     * Buffered before a multi-view pane takes a better level (PaneSelection). HLS counts the buffer without the
     * segment a switch loads again, so a full 12 s buffer of 10 s segments counts as 2 s: the default 10 s would
     * never be reached. The measured bandwidth still has to allow the level.
     */
    static final int MULTI_VIEW_BETTER_AFTER_MS = 1000;

    /** An HLS stream whose playlists are repaired as they load; the item carries the repair, which knows the feed's age. */
    static MediaSource repairedHls(androidx.media3.datasource.DataSource.Factory data, MediaItem.Builder item) {
        PlaylistRepair repair = new PlaylistRepair();
        item.setMimeType(MimeTypes.APPLICATION_M3U8).setTag(repair);
        return new HlsMediaSource.Factory(data).setPlaylistParserFactory(repair).createMediaSource(item.build());
    }

    /**
     * The TV had no video decoder free for this stream: every one it has, shared by all panes and apps, is in
     * use (the Google TV Streamer has four, and an app paused in the background can keep one). Not the
     * stream's fault, so it isn't pushed down, kept out of Random or counted as a failure in Stats. A stream
     * no decoder on the TV can play at all fails otherwise and still counts.
     *
     * @param rendererMime the type the failing renderer was given, or null when it wasn't a renderer's error
     */
    static boolean noVideoDecoderFree(int errorCode, String rendererMime, Throwable cause) {
        if (errorCode != PlaybackException.ERROR_CODE_DECODER_INIT_FAILED || !MimeTypes.isVideo(rendererMime)) return false;
        for (Throwable t = cause; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof MediaCodec.CodecException
                    && ((MediaCodec.CodecException) t).getErrorCode() == MediaCodec.CodecException.ERROR_INSUFFICIENT_RESOURCE) return true;
            if (t.getMessage() != null && t.getMessage().contains("NO_MEMORY")) return true; // MediaTek's refusal
        }
        return false;
    }

    /**
     * The TV's decoder couldn't be started or stopped working, where another try can go well: not when the TV has
     * none free (every pane would ask again and again) nor for a format it can't play at all.
     */
    static boolean decoderStumbled(int errorCode, Throwable cause) {
        switch (errorCode) {
            case PlaybackException.ERROR_CODE_DECODER_INIT_FAILED:
                return !noVideoDecoderFree(errorCode, MimeTypes.VIDEO_H264, cause); // any picture's type: the cause decides
            case PlaybackException.ERROR_CODE_DECODING_FAILED:
            case PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED:
                return true;
            default:
                return false;
        }
    }

    /** Pictures out of a decoder: not only those shown, as one too late or with nowhere to go still came out. */
    static int pictures(DecoderCounters video) {
        video.ensureUpdated();
        return video.renderedOutputBufferCount + video.skippedOutputBufferCount + video.droppedBufferCount;
    }

    /** With this much loaded ahead a decoder has had enough for its first picture. */
    static final long ENOUGH_FOR_A_PICTURE_MS = 2_000;

    /** Whether a decoder has taken pictures of a stream with enough of it there, and none has come out. */
    static boolean givesNoPicture(DecoderCounters video, long loadedMs) {
        return video != null && loadedMs >= ENOUGH_FOR_A_PICTURE_MS && pictures(video) == 0 && video.queuedInputBufferCount > 0;
    }

    /** Whether the pane that has the sound can be heard: in the preview only with Sound in the preview on. */
    static boolean heard(boolean hasSound, boolean fullscreen, boolean previewSound) {
        return hasSound && (fullscreen || previewSound);
    }

    /**
     * Multi-view panes that aren't heard leave their sound undecoded. Muted, each still kept a software
     * audio decoder and a silent track in the TV's mixer, which with four panes slowed the whole TV.
     * A chosen pane is heard within a second (MultiViewSoundTest), its picture playing on.
     */
    static boolean decodesAudio(boolean heard, boolean multiView) {
        return heard || !multiView;
    }

    /**
     * This stream of the channel if no other pane plays it, or else one that none does (or this one, when all are taken),
     * one that worked the last time before one that didn't ({@code failing}).
     */
    static int freeStream(Channel c, int stream, java.util.Set<String> playing, java.util.function.IntPredicate failing) {
        if (stream >= c.sources.size() || !playing.contains(c.sources.get(stream).url)) return stream;
        List<Integer> free = freeStreams(c, -1, playing);
        for (int i : free) if (!failing.test(i)) return i;
        return free.isEmpty() ? stream : free.get(0);
    }

    /** The same parameters with sound on or off; the very same object when nothing changes. */
    static TrackSelectionParameters withAudio(TrackSelectionParameters p, boolean on) {
        if (p.disabledTrackTypes.contains(C.TRACK_TYPE_AUDIO) != on) return p;
        return p.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, !on).build();
    }

    // ------------------------------------------------------------------ remote control

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (startCover != null) return coveredKey(e);
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        boolean up = e.getAction() == KeyEvent.ACTION_UP;
        if (down) {
            keyPressed = true;
            lastKeyAt = SystemClock.uptimeMillis();
        }
        if (down && k != KeyEvent.KEYCODE_BACK) stay();
        if (leaving() && k == KeyEvent.KEYCODE_BACK) { // before the page, where BACK opens the menu
            if (up && !e.isCanceled()) onBackPressed();
            return true;
        }
        if (k == heldAway) {
            if (down && e.getRepeatCount() > 0) return true;
            heldAway = -1;
            if (up) return true;
        }

        if (syncQuestionShowing()) {
            View f = getCurrentFocus();
            boolean onBtn = f == syncAllowButton || f == syncDeclineButton;
            if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
                if (up) declineSync();
                return true;
            }
            if (isOk(k) && onBtn) return super.dispatchKeyEvent(e);
            if (k >= KeyEvent.KEYCODE_DPAD_UP && k <= KeyEvent.KEYCODE_DPAD_CENTER || isOk(k)) {
                if (down) (k == KeyEvent.KEYCODE_DPAD_LEFT ? syncAllowButton : syncDeclineButton).requestFocus();
                return true;
            }
            return super.dispatchKeyEvent(e);
        }

        if (k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || k == KeyEvent.KEYCODE_MEDIA_PLAY || k == KeyEvent.KEYCODE_MEDIA_PAUSE) {
            if (down && e.getRepeatCount() == 0) {
                if (current() != null) togglePause(k);
                else if (k != KeyEvent.KEYCODE_MEDIA_PLAY) somethingChosen(); // Random may still be looking for the first one
            }
            return true;
        }
        if ((k == KeyEvent.KEYCODE_CHANNEL_UP || k == KeyEvent.KEYCODE_CHANNEL_DOWN) && current() != null) {
            if (down && zapKeyActs(e)) {
                int delta = k == KeyEvent.KEYCODE_CHANNEL_UP ? 1 : -1;
                active().zap(delta);
            }
            return true;
        }

        if (updatePopupShowing()) {
            switch (k) {
                case KeyEvent.KEYCODE_BACK:
                case KeyEvent.KEYCODE_ESCAPE:
                    if (up) hideUpdatePopup();
                    return true;
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    if (down) updateInstallButton.requestFocus();
                    return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    if (down) updateLaterButton.requestFocus();
                    return true;
                case KeyEvent.KEYCODE_DPAD_UP:
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    if (down && updateNotesScroll.isShown()) {
                        updateNotesByHand = true;
                        updateNotesMover.stop();
                        int step = Math.max(dp(32), updateNotesScroll.getHeight() * 2 / 3);
                        updateNotesScroll.scrollBy(0, k == KeyEvent.KEYCODE_DPAD_DOWN ? step : -step);
                    }
                    return true;
                default:
                    return super.dispatchKeyEvent(e);
            }
        }

        // A row being moved in its group takes the arrows, OK and BACK for as long as the list has the highlight.
        if (movingRow >= 0) {
            if (channelList.hasFocus() && onGroupPage() && !fullscreen) return moveKey(e, k, down, up, channelList, movingRow, this::moveRowTo, this::endMove);
            endMove(false);
        } else if (movingDetail >= 0) {
            if (listPickerList.hasFocus()) return moveKey(e, k, down, up, listPickerList, movingDetail, this::moveDetailTo, this::endDetailMove);
            endDetailMove(false);
        } else if (moveEndKey != 0) {
            // The move ended under a key that was down (the list was filled again): its release does nothing more.
            boolean released = up && k == moveEndKey;
            if (released || down && e.getRepeatCount() == 0) moveEndKey = 0;
            if (released) return true;
        }

        // The menu open over the Guide has its own keys, further down, as it has over the lists.
        if (guideShowing() && !listPickerShowing() && !addCustomShowing() && !menuHasFocus() && k != KeyEvent.KEYCODE_SEARCH) {
            if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
                if (up) backToMenu(); // from its filters too: ▼ goes back to the rows, which a filter may have changed (owner, 2026-12-30)
                return true;
            }
            if (isInside(getCurrentFocus(), guidePill.row)) {
                if (!isArrow(k)) return super.dispatchKeyEvent(e); // OK chooses, or types
                if (guidePill.box.hasFocus() && (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT)
                        && guidePill.caretMoves(k == KeyEvent.KEYCODE_DPAD_RIGHT)) return super.dispatchKeyEvent(e);
                if (down && k == KeyEvent.KEYCODE_DPAD_DOWN && !guideChannels.isEmpty()) guideList.requestFocus();
                if (down && (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT)) alongFilters(e, guidePill);
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_UP && down && e.getRepeatCount() == 0 && guideList.getSelectedItemPosition() <= 0) {
                focusGuideFilters();
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_LEFT) { // held, to the filters as in every list (sideArrow; owner, 2026-12-30)
                int act = listSides.key(down, e.getRepeatCount(), e.isLongPress());
                if (act == PressOrHold.PRESS) {
                    guideLeft();
                } else if (act == PressOrHold.HOLD) {
                    heldAway = k;
                    focusGuideFilters();
                }
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (down) moveGuide(1);
                return true;
            }
            // Holding ▲ ▼ jumps by letter: the Guide's channels are from A to Z.
            if (holdLetterKey(e, guideList, Collections.emptyList(), guideChannels)) return true;
            if (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (down) moveGuideRow(k == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1);
                return true;
            }
            if (k == KeyEvent.KEYCODE_MENU) {
                if (down && e.getRepeatCount() == 0) guideRowOptions(guideList.getSelectedItemPosition());
                return true;
            }
            if (isOk(k)) { // OK plays (again: full screen), holding it shows the channel's options
                int at = guideList.getSelectedItemPosition();
                int act = guideOk.key(down, e.getRepeatCount(), e.isLongPress());
                if (act == PressOrHold.HOLD) {
                    guideRowOptions(at);
                } else if (act == PressOrHold.PRESS) {
                    playFromGuide(at);
                }
                return true;
            }
            return super.dispatchKeyEvent(e);
        }

        // The filters above the globe, or TV / radio above the countries explored: ▼ goes back to the globe, and BACK does what
        // it does there, as on every page's filters (owner, 2026-12-30: "it's inconsistent"; until then it went to the globe).
        if (globeShowing() && !listPickerShowing() && k != KeyEvent.KEYCODE_SEARCH && (globeFromStats ? exploredFilterRow : globeFilterRow).hasFocus()) {
            switch (k) {
                case KeyEvent.KEYCODE_DPAD_LEFT:
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    if (down) alongFilters(e, null);
                    return true;
                case KeyEvent.KEYCODE_DPAD_UP:
                    return true; // nothing is above the filters, as on every page (owner, 2026-12-29; until then it went back to the globe)
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    if (down && globeFromStats) globe.requestFocus();
                    else if (down) focusGlobe();
                    return true;
                case KeyEvent.KEYCODE_BACK:
                case KeyEvent.KEYCODE_ESCAPE:
                    if (up && globeFromStats) hideGlobe();
                    else if (up) backToMenu();
                    return true;
                default:
                    return super.dispatchKeyEvent(e); // OK chooses
            }
        }
        if (globeShowing() && !listPickerShowing() && globeFromStats && k != KeyEvent.KEYCODE_SEARCH) {
            switch (k) {
                case KeyEvent.KEYCODE_DPAD_UP:
                    // ↑ from the first country goes up to TV / radio; holding ↑ stops at the first country.
                    if (down && exploredIndex == 0 && e.getRepeatCount() == 0) focusExploredFilters();
                    else if (down) moveExplored(-1);
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    if (down) moveExplored(1);
                    return true;
                case KeyEvent.KEYCODE_DPAD_LEFT:
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_NUMPAD_ENTER:
                    globeOkKey(e, down, up, () -> showExploredKeys(getCurrentFocus()), this::showExploredPlays);
                    return true;
                case KeyEvent.KEYCODE_BACK:
                case KeyEvent.KEYCODE_ESCAPE:
                    if (up) hideGlobe();
                    return true;
                default:
                    return super.dispatchKeyEvent(e);
            }
        }
        if (globeShowing() && !listPickerShowing() && !menuHasFocus() && k != KeyEvent.KEYCODE_SEARCH) {
            switch (k) {
                case KeyEvent.KEYCODE_DPAD_UP:
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    // A press moves north or west when it is let go; holding it goes to the filters: ◀ as in every list
                    // (owner, 2026-12-30), ▲ as they are above.
                    if (down || up) {
                        int act = globeToFilters.key(down, e.getRepeatCount(), e.isLongPress());
                        if (act == PressOrHold.HOLD) {
                            heldAway = k;
                            focusGlobeFilters();
                        } else if (act == PressOrHold.PRESS) {
                            globe.move(k == KeyEvent.KEYCODE_DPAD_UP ? 0 : 3);
                        }
                    }
                    return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    // Held, it hops on at a pace the eye can follow.
                    if (down && heldKeyActsAt(e, globeHoppedAt, GlobeView.HOP_MS)) {
                        globeHoppedAt = e.getEventTime();
                        globe.move(k == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : 2);
                    }
                    return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_NUMPAD_ENTER:
                    globeOkKey(e, down, up, () -> showGlobeKeys(false), () -> {
                        GlobeView.Country c = globe.selected();
                        if (c == null || c.group != null) { // none chosen: All countries, Search & browse with every one
                            hideGlobe();
                            openCountry(c != null ? c.group : null);
                        }
                    });
                    return true;
                case KeyEvent.KEYCODE_BACK:
                case KeyEvent.KEYCODE_ESCAPE:
                    // From the globe only BACK leads to the menu: the arrows are its own (owner, 2026-12-18). ◀ does from the first filter over it.
                    if (up) backToMenu();
                    return true;
                default:
                    return super.dispatchKeyEvent(e);
            }
        }

        if (backupShowing()) {
            if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
                if (up) {
                    boolean license = licensesShowing();
                    hideBackup();
                    if (license) showLicenses(licenseShown); // one back: the list it was opened from
                }
                return true;
            }
            if (licensesShowing() && k >= KeyEvent.KEYCODE_DPAD_UP && k <= KeyEvent.KEYCODE_DPAD_CENTER) {
                if (down && k == KeyEvent.KEYCODE_DPAD_DOWN) licenseScroll.smoothScrollBy(0, dp(200));
                else if (down && k == KeyEvent.KEYCODE_DPAD_UP) licenseScroll.smoothScrollBy(0, dp(-200));
                return true;
            }
            if (k >= KeyEvent.KEYCODE_DPAD_UP && k <= KeyEvent.KEYCODE_DPAD_RIGHT) {
                backupCloseButton.requestFocus(); // the only thing to choose
                return true;
            }
            return super.dispatchKeyEvent(e);
        }

        if (listPickerShowing()) {
            if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
                if (up) {
                    Runnable back = listPickerBack; // one screen back: the list this one was opened from
                    hideListPicker();
                    if (back != null) back.run();
                }
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (down) listPickerJumpLetter(k == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
                return true;
            }
            if (listPickerFixed >= 0 && holdLetterKey(e, listPickerList, this::listPickerLetters, listPickerItems.size())) return true;
            if (k == KeyEvent.KEYCODE_DPAD_UP && down
                    && listPickerList.getSelectedItemPosition() <= 0) return true;
            if (k == KeyEvent.KEYCODE_DPAD_DOWN && down
                    && listPickerList.getSelectedItemPosition() >= listPickerItems.size() - 1) return true;
            if (isOk(k) && listPickerList.hasFocus()) {
                // Where holding does nothing it goes on being the press it began as.
                if (!down || e.getRepeatCount() == 0 || holdsChoice(listPickerList.getSelectedItemPosition())) okOnRow(e, listPickerList, choiceOk, this::holdChoice);
                return true;
            }
            return super.dispatchKeyEvent(e);
        }

        // The menu open over Settings has its own keys, further down, as it has over Stats and the lists.
        if (settingsShowing() && !menuHasFocus() && k != KeyEvent.KEYCODE_SEARCH) {
            View f = getCurrentFocus();
            boolean inNav = settingsNavHasFocus();
            if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
                if (up) {
                    if (inNav) leaveSettings();
                    else focusSettingsNav();
                }
                return true;
            }
            if (inNav) {
                // The list on the left: ↑ ↓ show each section, OK goes into it.
                if (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) {
                    if (down) {
                        int next = settingsSectionIndex + (k == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1);
                        if (next >= 0 && next < settingsNavItems.size()) settingsNavItems.get(next).requestFocus();
                    }
                    return true;
                }
                if (k == KeyEvent.KEYCODE_DPAD_RIGHT || k == KeyEvent.KEYCODE_DPAD_LEFT) { // the settings on one side, the menu on the other
                    if (down && e.getRepeatCount() == 0) {
                        heldAway = k;
                        if (k == KeyEvent.KEYCODE_DPAD_RIGHT) focusSettingsRow(0);
                        else leaveSettings();
                    }
                    return true;
                }
                return super.dispatchKeyEvent(e);
            }
            // Explicit row-by-row navigation avoids FocusFinder getting stuck on off-screen ScrollView rows.
            if (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (down) moveSettingsFocus(k == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1);
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_LEFT) { // back to the sections, as BACK
                if (down && e.getRepeatCount() == 0) {
                    heldAway = k; // held, it doesn't go on to the menu
                    focusSettingsNav();
                }
                return true;
            }
            if (isArrow(k) && f != null) return true;
            if (f == null || !isInside(f, settingsOverlay)) {
                if (!sectionRows().isEmpty()) focusSettingsRow(settingsFocusIndex);
                else focusSettingsNav();
            }
            return super.dispatchKeyEvent(e);
        }
        if (addCustomShowing()) {
            View f = getCurrentFocus();
            boolean onButton = f == addSaveButton || f == addCancelButton;
            switch (k) {
                case KeyEvent.KEYCODE_BACK:
                case KeyEvent.KEYCODE_ESCAPE:
                    if (up) hideAddCustom();
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    if (down) {
                        if (f == addName && formDone == null) focusField(addLink);
                        else if (f == addLink || f == addName) addSaveButton.requestFocus();
                        else if (!onButton) focusField(addName);
                    }
                    return true;
                case KeyEvent.KEYCODE_DPAD_UP:
                    if (down) {
                        if (onButton) focusField(formDone == null ? addLink : addName);
                        else if (f == addLink) focusField(addName);
                        else if (f != addName) focusField(addName);
                    }
                    return true;
                case KeyEvent.KEYCODE_DPAD_LEFT:
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    if (!onButton) return super.dispatchKeyEvent(e); // moves the cursor in a field
                    if (down) (k == KeyEvent.KEYCODE_DPAD_LEFT ? addSaveButton : addCancelButton).requestFocus();
                    return true;
                default:
                    return super.dispatchKeyEvent(e);
            }
        }
        if (statsShowing() && !menuHasFocus() && k != KeyEvent.KEYCODE_SEARCH) {
            if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
                if (up) {
                    if (statsRecap) showStats(); // from the recap, back to the main page
                    else backToMenu();
                }
                return true;
            }
            // ↑ ↓ move between the rows that do something, scrolling through everything in between.
            if (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (down) statsMove(k == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1);
                return true;
            }
            if (isOk(k)) {
                View f = getCurrentFocus();
                if (up && f != null && statsActions.contains(f) && f.getTag() instanceof Runnable) ((Runnable) f.getTag()).run();
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_LEFT) leftToMenu(e);
            if (isArrow(k)) return true;
            return super.dispatchKeyEvent(e);
        }

        // Moves around the header are fixed, since the list column has focusable chips and a search box
        // at about the same height and Android's nearest-view search would otherwise hop sideways into them.
        // The open menu lies over that column, so ◀ ▶ and ▲ from its top are fixed too: the nearest view is often under it.
        if (!fullscreen && !splitPickerShowing() && isArrow(k) && menuHasFocus()) {
            boolean first = down && e.getRepeatCount() == 0;
            // ▶ closes it, as BACK does: the page is beside it. From the switch too, once there is no Radio further right.
            if (k == KeyEvent.KEYCODE_DPAD_RIGHT && !modeTv.hasFocus()) {
                if (first) {
                    heldAway = k; // held, it doesn't go on over the page
                    foldMenu();
                }
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_LEFT && leftList.hasFocus()) return true; // nothing is further left
            if (!leftList.hasFocus()) {
                // The switch is the top of the screen; ↓ goes back to the menu, ← → move between TV and Radio.
                if (first && k == KeyEvent.KEYCODE_DPAD_DOWN) focusLeft();
                else if (first && k == KeyEvent.KEYCODE_DPAD_LEFT) modeTv.requestFocus();
                else if (first && k == KeyEvent.KEYCODE_DPAD_RIGHT) modeRadio.requestFocus();
                return true; // the rest of a held ↑ stays on the switch
            }
            if (k == KeyEvent.KEYCODE_DPAD_UP && leftList.getSelectedItemPosition() <= 0) {
                if (first) focusSwitch();
                return true;
            }
            // Nor is there anything below it: the nearest view would be a row of Stats, further down its page.
            if (k == KeyEvent.KEYCODE_DPAD_DOWN && leftList.getSelectedItemPosition() >= groups.size() - 1) return true;
        }

        // Holding ↑ ↓ in a list jumps by letter; in the menu it goes entry by entry and stops at its top (owner, 2026-12-29).
        if (!fullscreen && !splitPickerShowing() && channelList.hasFocus()
                && holdLetterKey(e, channelList, shownCountries, shown)) return true;

        if (splitPickerShowing()) {
            View f = getCurrentFocus();
            boolean inFilters = f != null && isInside(f, splitPickerFilterRow);
            if (inFilters && (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT)) {
                if (down) {
                    boolean right = k == KeyEvent.KEYCODE_DPAD_RIGHT;
                    View next = besideAlongRow(f, right);
                    if (next != null) {
                        next.requestFocus();
                    } else if (!right && splitPickerTab == TAB_BROWSE) {
                        pickerPill.focus();
                    }
                }
                return true;
            }
            if (inFilters && k == KeyEvent.KEYCODE_DPAD_UP) {
                if (down && e.getRepeatCount() == 0) splitPickerTabs.getChildAt(splitPickerTab).requestFocus(); // a held ▲ from the list stops here
                return true;
            }
            if (inFilters && k == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (down && splitPickerAdapter.getCount() > 0) splitPickerList.requestFocus();
                return true;
            }
            if (f == splitPickerSearch && k == KeyEvent.KEYCODE_DPAD_LEFT && !pickerPill.caretMoves(false)) {
                return true;
            }
            if (f == splitPickerSearch && k == KeyEvent.KEYCODE_DPAD_RIGHT && !pickerPill.caretMoves(true)) {
                View first = firstFilterChip(true);
                if (down && first != null) first.requestFocus();
                return true;
            }
            if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
                if (up) backFromSplitPicker();
                return true;
            }
            if (f == splitPickerList && holdsToFilters() && (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT)) {
                sideArrow(e, splitPickerList);
                return true;
            }
            if (f != splitPickerSearch && (f == null || !isInside(f, splitPickerTabs))
                    && (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT)) {
                if (down) {
                    int next = nextSplitPickerTab(splitPickerTab, k == KeyEvent.KEYCODE_DPAD_RIGHT);
                    selectSplitPickerTab(next);
                }
                return true;
            }
            if (f != null && isInside(f, splitPickerTabs)
                    && (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT)) {
                if (down) {
                    int next = nextSplitPickerTab(splitPickerTabs.indexOfChild(f), k == KeyEvent.KEYCODE_DPAD_RIGHT);
                    splitPickerTabs.getChildAt(next).requestFocus();
                    showSplitPickerTab(next);
                }
                return true;
            }
            if (k == KeyEvent.KEYCODE_SEARCH) {
                if (down && e.getRepeatCount() == 0) {
                    if (splitPickerTab != TAB_BROWSE) showSplitPickerTab(TAB_BROWSE);
                    focusPickerSearch();
                }
                return true;
            }
            if (f == splitPickerList && k == KeyEvent.KEYCODE_MENU) {
                if (down && e.getRepeatCount() == 0) pickerRowOptions(); // as Hold OK
                return true;
            }
            // OK plays, holding it shows its options, as in the Guide.
            if (f == splitPickerList && isOk(k)) {
                okOnRow(e, splitPickerList, pickerOk, pos -> pickerRowOptions());
                return true;
            }
            // Holding ↑ ↓ jumps by letter where the tab's list is from A to Z, as in the channel list.
            if (f == splitPickerList && holdLetterKey(e, splitPickerList, splitPickerCountries, splitPickerChannels)) return true;
            if (f == splitPickerList && k == KeyEvent.KEYCODE_DPAD_UP && down
                    && splitPickerList.getSelectedItemPosition() <= 0) {
                if (e.getRepeatCount() == 0) pickerFilterTarget(splitPickerTab == TAB_BROWSE ? splitPickerSearch : splitPickerTabs.getChildAt(splitPickerTab)).requestFocus();
                return true;
            }
            if (f == splitPickerSearch && k == KeyEvent.KEYCODE_DPAD_UP && down) {
                if (e.getRepeatCount() == 0) splitPickerTabs.getChildAt(splitPickerTab).requestFocus();
                return true;
            }
            if (f == splitPickerSearch && k == KeyEvent.KEYCODE_DPAD_DOWN && down) {
                if (splitPickerAdapter.getCount() > 0) splitPickerList.requestFocus();
                return true;
            }
            if (f != null && isInside(f, splitPickerTabs) && k == KeyEvent.KEYCODE_DPAD_DOWN && down) {
                if (splitPickerTab == TAB_BROWSE) {
                    pickerFilterTarget(splitPickerSearch).requestFocus();
                } else {
                    pickerFilterTarget(splitPickerAdapter.getCount() > 0 ? splitPickerList : f).requestFocus();
                }
                return true;
            }
            if (f != null && isInside(f, splitPickerTabs) && k == KeyEvent.KEYCODE_DPAD_UP) return true;
            return super.dispatchKeyEvent(e);
        }

        if (quickMenuShowing()) {
            if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
                if (up) backFromQuickMenu();
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (down) {
                    int n = quickMenuRows.getChildCount();
                    if (n > 0) {
                        int idx = quickMenuRows.indexOfChild(getCurrentFocus());
                        if (idx < 0) idx = 0;
                        int next = Math.max(0, Math.min(n - 1, idx + (k == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1)));
                        quickMenuRows.getChildAt(next).requestFocus();
                    }
                }
                return true;
            }
            if (isArrow(k)) return true;
            return super.dispatchKeyEvent(e);
        }

        if (fullscreen) {
            if (multiView()) {
                int direction = k == KeyEvent.KEYCODE_DPAD_UP ? 0 : k == KeyEvent.KEYCODE_DPAD_RIGHT ? 1
                        : k == KeyEvent.KEYCODE_DPAD_DOWN ? 2 : k == KeyEvent.KEYCODE_DPAD_LEFT ? 3 : -1;
                if (direction >= 0) {
                    if (down) moveSplitFocus(direction);
                    return true;
                }
            }
            switch (k) {
                case KeyEvent.KEYCODE_DPAD_UP:
                    if (down && zapKeyActs(e)) active().zap(-1);
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    if (down && zapKeyActs(e)) active().zap(1);
                    return true;
                case KeyEvent.KEYCODE_LAST_CHANNEL:
                case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                    if (down && e.getRepeatCount() == 0) active().previous();
                    return true;
                case KeyEvent.KEYCODE_DPAD_LEFT: // back at once, with its info up too; in multi-view it goes between the streams (owner, 2026-12-30)
                    if (down && e.getRepeatCount() == 0) {
                        heldAway = k; // held, it doesn't go on to the filters or the menu
                        exitFullscreen();
                    }
                    return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_NUMPAD_ENTER:
                    int act = down || up ? fullscreenOk.key(down, e.getRepeatCount(), e.isLongPress()) : PressOrHold.NOTHING;
                    if (act == PressOrHold.HOLD) {
                        showQuickMenu();
                    } else if (act == PressOrHold.PRESS) {
                        if (multiView()) showSplitPicker(false);
                        else if (paused) togglePause(KeyEvent.KEYCODE_MEDIA_PLAY); // many remotes have no Play key
                        else if (active().failed) active().retry();
                        else toggleInfo();
                    }
                    return true;
                case KeyEvent.KEYCODE_MENU:
                    if (down && e.getRepeatCount() == 0 && current() != null) showQuickMenu();
                    return true;
                case KeyEvent.KEYCODE_BOOKMARK:
                    if (down && e.getRepeatCount() == 0 && current() != null) showGroupsOf(current(), active().sourceIndex, playerFocus, null);
                    return true;
                case KeyEvent.KEYCODE_BACK:
                case KeyEvent.KEYCODE_ESCAPE:
                    if (up) backFromFullscreen();
                    return true;
                default:
                    return super.dispatchKeyEvent(e);
            }
        }

        if (k == KeyEvent.KEYCODE_MENU || k == KeyEvent.KEYCODE_BOOKMARK) {
            if (down && e.getRepeatCount() == 0 && channelList.hasFocus()) {
                longPressRow(channelList.getSelectedItemPosition()); // as Hold OK
            }
            return true;
        }
        if (browseBarKey(e, k, down)) return true;
        // ↑ from the top of Search & browse or Groups focuses the single icon/search row above the list.
        if (k == KeyEvent.KEYCODE_DPAD_UP && channelList.hasFocus() && channelList.getSelectedItemPosition() <= 0) {
            if (down && e.getRepeatCount() == 0 && browseBar.getVisibility() == View.VISIBLE) browseFilterTarget().requestFocus();
            return true;
        }
        // OK in a list: a short press plays (or opens), holding it is the long action.
        if (!fullscreen && channelList.hasFocus() && isOk(k)) {
            okOnRow(e, channelList, listOk, this::longPressRow);
            return true;
        }
        if ((k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) && channelList.hasFocus()) {
            sideArrow(e, channelList);
            return true;
        }
        // A remote's Search key opens Search from anywhere but the Guide, which has its own, as the pop-up does.
        if (k == KeyEvent.KEYCODE_SEARCH) {
            if (down && e.getRepeatCount() == 0 && guideShowing()) {
                focusGuideSearch();
            } else if (down && e.getRepeatCount() == 0) {
                closePage();
                openSearch(true);
            }
            return true;
        }
        // BACK opens the menu from a list, and leaves WorldTV from the menu (onBackPressed).
        if (k == KeyEvent.KEYCODE_BACK && !menuHasFocus()) {
            if (up) backToMenu();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        // The BACK key is handled screen by screen in dispatchKeyEvent and only gets here with nothing to go back to, to leave
        // WorldTV. Going back any other way (a voice command, accessibility) takes that same path, one screen at a time.
        if (replayingBack) return; // nothing took it: stay
        if (leaving()) {
            stay();
            super.onBackPressed();
            return;
        }
        if (menuHasFocus() && !overlayOverPage() && !fullscreen) {
            foldMenu();
            backLeaves();
            return;
        }
        replayingBack = true;
        try {
            long now = SystemClock.uptimeMillis();
            dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0));
            dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0));
        } finally {
            replayingBack = false;
        }
    }

    private boolean replayingBack;

    /**
     * True for a few seconds after BACK in the open menu folded it: another BACK then leaves WorldTV
     * (owner, 2026-12-29: "set press back twice to leave"). Any other key, or those seconds without one, and BACK opens the
     * menu again. The menu's keys say so; no note does (owner, 2026-12-30: "can that toast message not pop-up").
     */
    private boolean mayLeave;
    private final Runnable stay = this::stay;
    private static final int LEAVE_MS = 3500;

    /** Whether BACK leaves WorldTV now: the first one was a moment ago, and nothing opened over the page since. */
    private boolean leaving() {
        return mayLeave && !overlayOverPage() && !fullscreen;
    }

    /** The first BACK: another one within {@link #LEAVE_MS} leaves. */
    private void backLeaves() {
        mayLeave = true;
        ui.postDelayed(stay, LEAVE_MS);
    }

    private void stay() {
        if (!mayLeave) return;
        ui.removeCallbacks(stay);
        mayLeave = false;
    }

    /** Whether the highlight is in the menu on the left, or on the TV / Radio switch above it. */
    private boolean menuHasFocus() {
        return leftList.hasFocus() || modeTv.hasFocus() || modeRadio.hasFocus();
    }

    // ------------------------------------------------------------------ adapters

    /** Spreads the left menu's rows evenly over the list's height, so the menu fills its pane. */
    private void fitMenu() {
        if (refitMenu()) groupAdapter.notifyDataSetChanged();
    }

    /** Works out the row height again and gives it to Settings' section list too; true when it changed. */
    private boolean refitMenu() {
        int row = menuRowPx();
        if (row == menuRowPx) return false;
        menuRowPx = row;
        for (TextView t : settingsNavItems) settingsNavRow(t);
        if (leftCollapsed) showModeButtons();
        alignSettingsNav();
        return true;
    }

    /** The gap between entries in the left menu and Settings' section list: Sidestream's, as their icons' size and place are (owner, 2026-12-29). */
    private static final int MENU_GAP_DP = 4;
    /** How far in an entry's icon starts. */
    private static final int MENU_ROW_SIDE = 10;

    /** The text of an entry of the left menu or of Settings' section list. */
    private TextView menuText() {
        TextView t = text(MENU_SP, TEXT, true);
        ((ArrowText) t).icons(MENU_ICON_EM, dp(MENU_ICON_ROOM_DP));
        return t;
    }

    /** An entry of the left menu or of Settings' section list: one height and padding for both. */
    private void menuRow(View row) {
        menuRow(row, dp(MENU_ROW_SIDE));
    }

    private void menuRow(View row, int side) {
        menuRow(row, side, 0);
    }

    /** As menuRow(row, side), taller by extra pixels under the entry's line. */
    private void menuRow(View row, int side, int extra) {
        int pad = menuRowPx > 0 ? 0 : dp(7);
        row.setPadding(side, pad, side, pad); // asks for a new layout only when it changes
        int height = menuRowPx > 0 ? menuRowPx + extra : 0;
        if (row.getMinimumHeight() != height) row.setMinimumHeight(height); // which always would
    }

    /**
     * Refresh's note in the left menu, when the list was last updated (owner, 2026-12-20): small and dim, under the
     * entry's name and inside its highlight, with nothing of an entry's own (no background, no icon), so it doesn't
     * look like one to choose. Hidden but on Refresh with the highlight.
     */
    private TextView menuNote() {
        TextView note = text(HINT_SP, MUTED, false);
        note.setIncludeFontPadding(false); // no higher than its lines, which the menu keeps room for
        note.setMaxLines(MENU_NOTE_LINES); // with its date it is wider than the menu (owner, 2026-12-30: "gets cut off")
        note.setEllipsize(android.text.TextUtils.TruncateAt.END);
        note.setVisibility(View.GONE);
        return note;
    }

    /**
     * Shows or hides the note under a menu row's name (h: its label, count and note): only on Refresh, with the
     * highlight on it in the open menu, and once the list was ever updated. Returns how high it is, 0 while hidden.
     */
    private int showRefreshNote(TextView[] h, int position) {
        boolean on = !leftCollapsed && position < groups.size() && groups.get(position).type == Group.REFRESH
                && leftList.hasFocus() && leftList.getSelectedItemPosition() == position;
        String text = on ? updatedLine(radioMode, false) : null;
        if (text != null) {
            // Under the name, past the icon in front of it.
            CharSequence label = h[0].getText();
            int name = label.toString().indexOf("  ");
            int in = h[0].getPaddingLeft() + (name < 0 ? 0 : (int) android.text.Layout.getDesiredWidth(label, 0, name + 2, h[0].getPaint()));
            if (h[2].getPaddingLeft() != in) h[2].setPadding(in, 0, 0, 0);
            // The room in the open menu: the row may not have been laid out open yet. Its two lines are told apart here, so they never break within the date.
            if (android.text.Layout.getDesiredWidth(text, h[2].getPaint()) > dp(leftOpenDp - 2 * (MENU_SIDE + LIST_SIDE + MENU_ROW_SIDE)) - in) {
                text = updatedLine(radioMode, true);
            }
            UiWrites.setIfChanged(h[2], text);
        }
        int shows = text != null ? View.VISIBLE : View.GONE;
        if (h[2].getVisibility() != shows) h[2].setVisibility(shows);
        return text == null ? 0 : menuNoteHigh(text);
    }

    /**
     * How high Refresh's note is with this text, in the letters it is written in: a line of Chinese, Japanese, Korean, Hindi
     * or Thai is higher than the font alone says, and the name over it moved (found 2026-12-30). Measured by a note of its own.
     */
    private int menuNoteHigh(String text) {
        if (menuNoteRuler == null) {
            menuNoteRuler = menuNote();
            menuNoteRuler.setLayoutParams(new ViewGroup.LayoutParams(WRAP, WRAP)); // it is in no layout, and another text asks for them
        }
        if (!text.contentEquals(menuNoteRuler.getText()) || menuNoteRuler.getMeasuredHeight() == 0) {
            menuNoteRuler.setText(text);
            menuNoteRuler.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        }
        return menuNoteRuler.getMeasuredHeight();
    }

    private TextView menuNoteRuler;

    /**
     * A left menu row's height and padding: once fitted, its share of the list's height with the text centred in it;
     * Refresh's grows down by its note while it has the highlight. Folded, the icon gets the rail's whole width.
     */
    private void fitMenuRow(View row, int position) {
        menuRow(row, leftCollapsed ? 0 : dp(MENU_ROW_SIDE), showRefreshNote((TextView[]) row.getTag(), position));
    }

    /** Puts Refresh's note right after the highlight or the list's time changed: that row alone, as it is shown. */
    private void showRefreshNote() {
        for (int i = 0; i < leftList.getChildCount(); i++) {
            int at = leftList.getFirstVisiblePosition() + i;
            View row = leftList.getChildAt(i);
            if (at < groups.size() && groups.get(at).type == Group.REFRESH && row.getTag() instanceof TextView[]) fitMenuRow(row, at);
        }
    }

    /** The left menu's row height: its share of the list, or 0 (rows keep their own height) when too short for a line. */
    private int menuRowPx() {
        int rows = groups.size();
        menuNotePx = menuNoteHigh(I18n.f("Last updated: %s", "\n" + clockFormat("MMMd").format(new java.util.Date()))); // with its date, whenever that was
        // Room is kept for Refresh's note: the row with it grows down into it, and the menu still fits.
        int row = MenuFit.rowPx(leftList.getHeight() - leftList.getPaddingTop() - leftList.getPaddingBottom()
                - leftList.getDividerHeight() * Math.max(0, rows - 1) - menuNotePx, rows);
        menuPaint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, MENU_SP, getResources().getDisplayMetrics()));
        return MenuFit.orNatural(row, menuPaint.getFontMetricsInt(null));
    }

    /** Measures the menu's text for menuRowPx(), each time the list's height changes. */
    private final Paint menuPaint = new Paint();
    /** The room the menu keeps for Refresh's note, on two lines. */
    private int menuNotePx;
    /** The most lines that note has: the words, then the date and time. */
    private static final int MENU_NOTE_LINES = 2;

    /** The keys on the globe's list of countries you explored, each a line of its own; zoom is Hold OK's, or null. */
    static String[] exploredKeys(String zoom) {
        return new String[]{I18n.t("▲ at the top  ·  go to TV/Radio switch"),
                I18n.t("OK  ·  show played"), zoom};
    }

    /** What is in a logo's place on its tile when a channel or station has none: its initials, else its kind's icon (owner, 2026-12-30). */
    private static String noLogo(Channel c) {
        String initials = LogoShade.initials(c.name);
        return initials.isEmpty() ? kindIcon(c.radio) : initials;
    }

    /** A channel's or station's mark: beside its name, and in its picture's place on the preview when it has none. */
    static String kindIcon(boolean radio) {
        return radio ? "📻" : "📺";
    }

    private final class GroupAdapter extends BaseAdapter {
        @Override public int getCount() { return groups.size(); }
        @Override public Object getItem(int position) { return groups.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Group g = groups.get(position);
            View row = convertView;
            TextView[] h;
            if (row == null || !(row.getTag() instanceof TextView[])) {
                LinearLayout l = new LinearLayout(MainActivity.this);
                l.setOrientation(LinearLayout.VERTICAL);
                l.setGravity(Gravity.CENTER_VERTICAL);
                l.setBackground(shadedRow(android.R.attr.state_selected, glow(), null, PANEL2, true));
                LinearLayout line = hbox();
                line.setGravity(Gravity.CENTER_VERTICAL);
                TextView label = menuText();
                marquee(label, false);
                TextView count = text(NOTE_SP, MUTED, false);
                count.setPadding(dp(10), 0, 0, 0); // a gap where a long, scrolling name meets the count
                line.addView(label, new LinearLayout.LayoutParams(0, WRAP, 1));
                line.addView(count);
                l.addView(line, new LinearLayout.LayoutParams(MATCH, WRAP));
                TextView note = menuNote();
                l.addView(note, new LinearLayout.LayoutParams(MATCH, WRAP));
                h = new TextView[]{label, count, note};
                l.setTag(h);
                row = l;
            } else {
                h = (TextView[]) row.getTag();
            }
            UiWrites.setIfChanged(h[0], leftCollapsed ? g.icon() : g.label); // folded: a rail of icons
            fitMenuRow(row, position);
            int n = leftCollapsed ? 0 : countOf(g, radioMode);
            UiWrites.setIfChanged(h[1], n > 0 ? String.valueOf(n) : "");
            h[1].setVisibility(n > 0 ? View.VISIBLE : View.GONE); // its gap would squeeze the rail's icon
            h[0].setGravity(leftCollapsed ? Gravity.CENTER : Gravity.START | Gravity.CENTER_VERTICAL);
            return row;
        }
    }

    private static final class ChannelHolder {
        TextView name, meta, badge, added;
        ImageView logo;
    }

    /** The channel rows, with any countries and categories found above them: on the main page and in the pop-up. */
    private final class ChannelAdapter extends BaseAdapter {
        private final boolean pop;

        ChannelAdapter(boolean pop) {
            this.pop = pop;
        }

        @Override
        public void notifyDataSetChanged() {
            several = null;
            super.notifyDataSetChanged();
            if (pop) updatePickerCount();
        }

        /**
         * The channels the open group has several streams of, looked for once for each list; null until a row asks. Of the group,
         * not of the rows: Add stream leaves out one that plays already (found by the review of 2026-12-30).
         */
        private java.util.Map<String, java.util.Set<String>> several;

        java.util.Map<String, java.util.Set<String>> severalStreams() {
            if (several == null) several = Channel.severalStreams(channelGroups.list(openGroupName(pop), isRadioList(pop)));
            return several;
        }

        private List<Group> countries() { return pop ? splitPickerCountries : shownCountries; }
        private List<Channel> channels() { return pop ? splitPickerChannels : shown; }

        @Override public int getCount() { return countries().size() + channels().size(); }
        @Override public long getItemId(int position) { return position; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int position) { return position < countries().size() ? 0 : 1; }

        @Override
        public Object getItem(int position) {
            int nc = countries().size();
            return position < nc ? countries().get(position) : channels().get(position - nc);
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            int nc = countries().size();
            if (position < nc) return countryRow(countries().get(position), convertView);
            position -= nc;
            ChannelHolder h;
            View row = convertView;
            if (row == null) {
                LinearLayout l = hbox();
                l.setGravity(Gravity.CENTER_VERTICAL);
                l.setPadding(dp(10), dp(8), dp(12), dp(8));
                l.setBackground(itemBackground());
                h = new ChannelHolder();
                h.logo = rowLogo();
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(70), dp(42));
                lp.rightMargin = dp(13);
                l.addView(h.logo, lp);
                TextView[] texts = rowTexts(l, MUTED);
                h.name = marquee(texts[0], false);
                h.meta = marquee(texts[1], false);
                h.badge = rowBadge();
                // On the title's line, so that what is under the title has the whole width (owner, 2026-12-30: "so the description
                // under the title doesn't run into them").
                LinearLayout words = (LinearLayout) h.name.getParent();
                words.removeView(h.name);
                LinearLayout top = hbox();
                top.setGravity(Gravity.CENTER_VERTICAL);
                top.addView(h.name, new LinearLayout.LayoutParams(0, WRAP, 1));
                words.addView(top, 0, new LinearLayout.LayoutParams(MATCH, WRAP));
                top.addView(h.badge, badgePlace());
                // When it was added, under the badge and in line with its words (owner, 2026-12-31, mock-up 1).
                words.removeView(h.meta);
                LinearLayout under = hbox();
                under.setGravity(Gravity.END);
                under.addView(h.meta, new LinearLayout.LayoutParams(0, WRAP, 1));
                h.added = text(SUB_SP, MUTED, false);
                h.added.setTextColor(rowColours(MUTED));
                h.added.setSingleLine(true);
                ArrowText.sameHeight(h.added);
                h.added.setPadding(0, 0, h.badge.getPaddingRight(), 0);
                h.added.setVisibility(View.GONE);
                under.addView(h.added, badgePlace());
                words.addView(under, new LinearLayout.LayoutParams(MATCH, WRAP));
                l.setTag(h);
                row = l;
            } else {
                h = (ChannelHolder) row.getTag();
            }
            Channel c = channels().get(position);
            UiWrites.setIfChanged(h.name, rowName(c, !pop && position == movingRow));
            PlayingMark.show(h.name, playingRow(c));
            showRowDetails(h, c, pop); // after its name, whose room it leaves
            images.load(c.logo, h.logo, ImageLoader.TILE_PX, noLogo(c));
            return row;
        }

        private View countryRow(Group g, View convertView) {
            TextView[] h;
            View row = convertView;
            if (row == null) {
                LinearLayout l = cardRow();
                l.setBackground(litCard(android.R.attr.state_selected, glow())); // as the channels below it
                h = rowTexts(l, MUTED);
                marquee(h[0], false);
                marquee(h[1], false);
                rowValue(l, VALUE).setText("›");
                l.setTag(h);
                row = l;
            } else {
                h = (TextView[]) row.getTag();
            }
            UiWrites.setIfChanged(h[0], g.label);
            UiWrites.setIfChanged(h[1], countryLine(g, pop));
            return row;
        }
    }
}
