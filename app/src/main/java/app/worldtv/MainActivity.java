package app.worldtv;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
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

import androidx.media3.common.MediaItem;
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
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.source.MediaSource;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.regex.Pattern;
import java.util.concurrent.Executors;

/**
 * WorldTV: a remote-friendly live TV + radio guide for Google TV / Android TV.
 * Left: TV/Radio switch and countries/categories. Middle: channels. Right: live preview.
 */
public class MainActivity extends Activity {

    static final int BG = 0xFF0D1117, PANEL = 0xFF161B22, PANEL2 = 0xFF243042, ACCENT = 0xFF3B82F6,
            TEXT = 0xFFE6EDF3, MUTED = 0xFF8B949E, GOLD = 0xFFF5C451, LOGO_BG = 0xFFDCE1E8;
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    static final String PLAYER_UA = "WorldTV/1.0 (Linux; Android TV) Media3";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newFixedThreadPool(3);
    private final Random random = new Random();

    private SharedPreferences prefs;
    private TvRepository tv;
    private RadioRepository radio;
    private Favorites favorites;
    private Recents recents;
    private Customs customs;
    private Stats stats;
    private Channel countedChannel; // what play time is currently being counted for
    private long countingSince;
    private boolean recorded; // whether the current channel has been added to Recent yet
    private ImageLoader images;
    private ExoPlayer player;

    private boolean radioMode, fullscreen, tvLoading, stopped, failed, resumedLast, centerLongHandled;
    private List<Group> groups = new ArrayList<>();
    private List<Channel> shown = new ArrayList<>();
    // Countries listed above the channels in search results. Channel rows in channelList
    // start after these, so list positions are offset by shownCountries.size().
    private List<Group> shownCountries = new ArrayList<>();
    private boolean focusChannelsWhenLoaded;
    private Group currentGroup;
    private String resultsTitle = "";
    // Category filter for a country's list: countryAll is the whole list, shown the filtered view.
    private List<Channel> countryAll;
    private String filterKey; // null = all categories
    private HorizontalScrollView chipScroll;
    private LinearLayout chipRow;
    private boolean loadingMore;
    private int loadToken;

    private List<Channel> playlist = new ArrayList<>();
    private int playIndex = -1, sourceIndex;
    private Channel current;
    private int videoW, videoH;
    private float videoPar = 1f;

    private FrameLayout root, playerBox;
    private LinearLayout browse, infoBar;
    private ListView leftList, channelList;
    private TextView middleCount;
    private LinearLayout leftPane, midPane, rightPane;
    private boolean leftCollapsed;
    private TextView modeTv, modeRadio, searchButton, globeButton, globeName, globeMeta, middleTitle, emptyText, nowName, nowMeta, statusText, infoName, infoMeta, infoHint;
    private EditText searchBox;
    private FrameLayout globeOverlay;
    private GlobeView globe;
    private View previewSlot;
    private SurfaceView surface;
    private ImageView audioLogo;
    private TextView captionView;
    private View videoCover;
    private ProgressBar spinner;
    private GroupAdapter groupAdapter;
    private ChannelAdapter channelAdapter;

    private final Runnable hideInfo = () -> setInfoVisible(false);
    private final Runnable stallCheck = () -> failover();
    private Runnable pendingSearch;

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setBackgroundDrawable(new ColorDrawable(BG));
        prefs = getSharedPreferences("worldtv", MODE_PRIVATE);
        tv = new TvRepository();
        radio = new RadioRepository();
        applyRefreshInterval();
        favorites = new Favorites(prefs);
        recents = new Recents(prefs);
        customs = new Customs(prefs);
        stats = new Stats(prefs);
        images = new ImageLoader();
        I18n.set(setting("lang", "auto"));
        buildUi();
        setContentView(root);
        initPlayer();
        String start = setting("startMode", "last");
        radioMode = start.equals("radio") || (start.equals("last") && prefs.getBoolean("radioMode", false));
        if (prefs.getBoolean("reopenSettings", false)) {
            prefs.edit().remove("reopenSettings").apply();
            reopeningSettings = true;
        }
        showMode();
        if (reopeningSettings) showSettings();
        else ui.postDelayed(this::checkForUpdateAtStart, 4000);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (stopped && current != null && !failed) startSource();
        stopped = false;
        ui.removeCallbacks(statsTick);
        ui.postDelayed(statsTick, 30_000);
    }

    @Override
    protected void onStop() {
        super.onStop();
        stopped = true;
        ui.removeCallbacks(stallCheck);
        recordPlayTime();
        countingSince = 0; // the player stops below; nothing to count until it plays again
        ui.removeCallbacks(statsTick);
        stats.save();
        if (player != null) player.stop();
    }

    /** Adds the time since the last call to whatever was playing, then starts counting again if still playing. */
    private void recordPlayTime() {
        long now = android.os.SystemClock.elapsedRealtime();
        if (countingSince > 0 && countedChannel != null) stats.add(countedChannel, now - countingSince);
        boolean playing = player != null && player.isPlaying() && current != null;
        countingSince = playing ? now : 0;
        countedChannel = playing ? current : null;
    }

    private final Runnable statsTick = new Runnable() {
        @Override
        public void run() {
            recordPlayTime();
            stats.save();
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
    protected void onDestroy() {
        super.onDestroy();
        ui.removeCallbacksAndMessages(null);
        bg.shutdownNow();
        images.shutdown();
        if (player != null) player.release();
    }

    // ------------------------------------------------------------------ UI construction

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);

        browse = new LinearLayout(this);
        browse.setOrientation(LinearLayout.HORIZONTAL);
        browse.setPadding(dp(40), dp(24), dp(40), dp(24));
        root.addView(browse, new FrameLayout.LayoutParams(MATCH, MATCH));

        // Left column: title with the 🔍 / 🌍 shortcuts, the TV / Radio switch, then countries/categories
        LinearLayout left = vbox();
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        // The app's globe icon, with slightly rounded corners, then the name. (Its own copy: the Fire TV
        // build's launcher icon carries the name, which would be unreadable at this size.)
        android.widget.ImageView logo = new android.widget.ImageView(this);
        logo.setImageResource(R.drawable.app_logo);
        logo.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        logo.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(7));
            }
        });
        logo.setClipToOutline(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(32), dp(32));
        lp.leftMargin = dp(4);
        header.addView(logo, lp);
        TextView title = text(22, TEXT, true);
        title.setText("WorldTV");
        title.setSingleLine(true);
        title.setPadding(dp(10), 0, 0, 0);
        header.addView(title, new LinearLayout.LayoutParams(0, WRAP, 1));
        searchButton = modeButton("🔍");
        globeButton = modeButton("🌍");
        LinearLayout.LayoutParams h1 = new LinearLayout.LayoutParams(dp(46), WRAP);
        h1.rightMargin = dp(6);
        header.addView(searchButton, h1);
        header.addView(globeButton, new LinearLayout.LayoutParams(dp(46), WRAP));
        left.addView(header);

        // TV / Radio sit on their own row, in one tray, so they read as a switch rather than more buttons.
        LinearLayout modes = new LinearLayout(this);
        modes.setPadding(dp(4), dp(4), dp(4), dp(4));
        modes.setBackground(round(PANEL, 0xFF2A3341, dp(1)));
        modeTv = modeButton("📺 TV");
        modeRadio = modeButton("📻 " + I18n.t("Radio"));
        LinearLayout.LayoutParams m1 = new LinearLayout.LayoutParams(0, WRAP, 1);
        m1.rightMargin = dp(4);
        modes.addView(modeTv, m1);
        modes.addView(modeRadio, new LinearLayout.LayoutParams(0, WRAP, 1));
        LinearLayout.LayoutParams mlpModes = new LinearLayout.LayoutParams(MATCH, WRAP);
        mlpModes.topMargin = dp(12);
        left.addView(modes, mlpModes);

        leftList = list();
        groupAdapter = new GroupAdapter();
        leftList.setAdapter(groupAdapter);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(MATCH, 0, 1);
        llp.topMargin = dp(12);
        left.addView(leftList, llp);
        browse.addView(left, new LinearLayout.LayoutParams(dp(262), MATCH));
        leftPane = left;

        // Middle column: channel list
        LinearLayout mid = vbox();
        middleTitle = text(18, TEXT, true);
        middleTitle.setSingleLine(true);
        middleTitle.setEllipsize(TextUtils.TruncateAt.END);
        middleTitle.setPadding(dp(6), dp(4), 0, dp(10));
        // The count sits apart from the title so a long country name can't push it off screen.
        middleCount = text(16, MUTED, false);
        middleCount.setSingleLine(true);
        middleCount.setPadding(dp(12), dp(6), dp(4), dp(10));
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setGravity(Gravity.BOTTOM);
        titleRow.addView(middleTitle, new LinearLayout.LayoutParams(0, WRAP, 1));
        titleRow.addView(middleCount, new LinearLayout.LayoutParams(WRAP, WRAP));
        mid.addView(titleRow);

        chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        chipScroll.setClipToPadding(false);
        chipScroll.setPadding(dp(2), dp(2), dp(2), dp(2));
        chipRow = new LinearLayout(this);
        chipScroll.addView(chipRow);
        chipScroll.setVisibility(View.GONE);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(MATCH, WRAP);
        clp.bottomMargin = dp(8);
        mid.addView(chipScroll, clp);

        searchBox = new EditText(this);
        searchBox.setSingleLine(true);
        searchBox.setHint(I18n.t("Type a name…"));
        searchBox.setTextColor(TEXT);
        searchBox.setHintTextColor(MUTED);
        searchBox.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        searchBox.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchBox.setPadding(dp(14), dp(10), dp(14), dp(10));
        StateListDrawable sb = new StateListDrawable();
        sb.addState(new int[]{android.R.attr.state_focused}, round(PANEL, ACCENT, dp(2)));
        sb.addState(new int[]{}, round(PANEL, 0, 0));
        searchBox.setBackground(sb);
        searchBox.setVisibility(View.GONE);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(MATCH, WRAP);
        slp.bottomMargin = dp(10);
        mid.addView(searchBox, slp);

        FrameLayout listFrame = new FrameLayout(this);
        channelList = list();
        channelAdapter = new ChannelAdapter();
        channelList.setAdapter(channelAdapter);
        emptyText = text(16, MUTED, false);
        emptyText.setGravity(Gravity.CENTER);
        emptyText.setPadding(dp(24), dp(24), dp(24), dp(24));
        listFrame.addView(channelList, new FrameLayout.LayoutParams(MATCH, MATCH));
        listFrame.addView(emptyText, new FrameLayout.LayoutParams(MATCH, MATCH));
        channelList.setEmptyView(emptyText);
        mid.addView(listFrame, new LinearLayout.LayoutParams(MATCH, 0, 1));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, MATCH, 1);
        mlp.leftMargin = dp(18);
        mlp.rightMargin = dp(18);
        browse.addView(mid, mlp);
        midPane = mid;

        // Right column: preview + now playing + remote hints
        LinearLayout right = vbox();
        previewSlot = new View(this);
        right.addView(previewSlot, new LinearLayout.LayoutParams(dp(320), dp(180)));
        nowName = text(18, TEXT, true);
        nowName.setPadding(0, dp(14), 0, dp(4));
        nowName.setMaxLines(2);
        nowName.setEllipsize(TextUtils.TruncateAt.END);
        nowName.setText(I18n.t("Nothing playing"));
        right.addView(nowName);
        nowMeta = text(14, MUTED, false);
        nowMeta.setMaxLines(3);
        right.addView(nowMeta);
        hintsView = text(14, MUTED, false);
        hintsView.setLineSpacing(dp(3), 1f);
        hintsView.setPadding(0, dp(18), 0, 0);
        right.addView(hintsView);
        // The data sources and disclaimer are on the Settings page; here they would run off the bottom.
        browse.addView(right, new LinearLayout.LayoutParams(dp(320), MATCH));
        rightPane = right;
        // The menu folds away while browsing a list, so the list and preview get the whole screen.
        root.getViewTreeObserver().addOnGlobalFocusChangeListener((was, now) -> {
            if (now == null || fullscreen) return;
            if (isInside(now, midPane)) setLeftCollapsed(on("foldMenu", true));
            else if (isInside(now, leftPane)) setLeftCollapsed(false);
            updateHints(now);
        });

        // Player (moves between the preview slot and full screen)
        playerBox = new FrameLayout(this);
        playerBox.setBackgroundColor(Color.BLACK);
        // Focusable only in full screen; in the guide it would catch → from the menu (it sits to the right).
        playerBox.setFocusable(false);
        surface = new SurfaceView(this);
        playerBox.addView(surface, new FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER));
        // Hides the previous stream's last frame until the new one draws (radio never does).
        videoCover = new View(this);
        videoCover.setBackgroundColor(Color.BLACK);
        playerBox.addView(videoCover, new FrameLayout.LayoutParams(MATCH, MATCH));
        audioLogo = new ImageView(this);
        audioLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        audioLogo.setVisibility(View.GONE);
        playerBox.addView(audioLogo, new FrameLayout.LayoutParams(dp(80), dp(80), Gravity.CENTER));
        spinner = new ProgressBar(this);
        spinner.setIndeterminate(true);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(ACCENT));
        spinner.setVisibility(View.GONE);
        playerBox.addView(spinner, new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER));
        captionView = text(15, Color.WHITE, false);
        captionView.setGravity(Gravity.CENTER);
        captionView.setPadding(dp(8), dp(3), dp(8), dp(4));
        captionView.setBackgroundColor(0xB0000000);
        captionView.setVisibility(View.GONE);
        FrameLayout.LayoutParams cap = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        cap.bottomMargin = dp(10);
        playerBox.addView(captionView, cap);
        statusText = text(15, TEXT, false);
        statusText.setGravity(Gravity.CENTER);
        statusText.setPadding(dp(16), dp(10), dp(16), dp(10));
        statusText.setBackground(round(0xCC000000, 0, 0));
        FrameLayout.LayoutParams stp = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER);
        stp.setMargins(dp(12), dp(12), dp(12), dp(12));
        playerBox.addView(statusText, stp);
        statusText.setText(I18n.t("Pick a channel"));
        root.addView(playerBox, new FrameLayout.LayoutParams(1, 1, Gravity.TOP | Gravity.START));

        // Full-screen info bar
        infoBar = vbox();
        infoBar.setPadding(dp(56), dp(48), dp(56), dp(32));
        infoBar.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{0xE6000000, 0x00000000}));
        infoName = text(26, Color.WHITE, true);
        infoMeta = text(16, 0xFFD0D7DE, false);
        infoMeta.setPadding(0, dp(4), 0, dp(8));
        infoHint = text(13, 0xFFA0A8B0, false);
        infoBar.addView(infoName);
        infoBar.addView(infoMeta);
        infoBar.addView(infoHint);
        setInfoVisible(false);
        root.addView(infoBar, new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM));

        // Behaviour
        modeTv.setOnClickListener(v -> switchMode(false));
        modeRadio.setOnClickListener(v -> switchMode(true));
        searchButton.setOnClickListener(v -> openSearch());
        globeButton.setOnClickListener(v -> showGlobe());

        // Moving through the menu only highlights entries; OK opens one.
        leftList.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= groups.size()) return;
            Group g = groups.get(position);
            if (g.type == Group.RANDOM) { playRandom(); return; }
            if (g.type == Group.REFRESH) { refresh(); return; }
            if (g.type == Group.GLOBE) { showGlobe(); return; }
            if (g.type == Group.SETTINGS) { showSettings(); return; }
            if (g.type == Group.STATS) { showStats(); return; }
            if (g != currentGroup) openGroup(g);
            if (g.type == Group.SEARCH) {
                focusSearchBox();
            } else if (!shown.isEmpty()) {
                channelList.requestFocus();
            } else if (radioMode && (g.type == Group.COUNTRY || g.type == Group.POPULAR)) {
                focusChannelsWhenLoaded = true; // radio lists arrive a moment later
            }
        });

        channelList.setOnItemClickListener((parent, view, position, id) -> {
            int nc = shownCountries.size();
            if (position < nc) {
                Group g = shownCountries.get(position);
                if (g.type == Group.ADD_CUSTOM) showAddCustom();
                else openCountry(g);
            } else {
                onChannelClicked(position - nc);
            }
        });
        channelList.setOnItemLongClickListener((parent, view, position, id) -> {
            longPressRow(position);
            return true;
        });

        searchBox.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                if (currentGroup == null || currentGroup.type != Group.SEARCH) return;
                if (pendingSearch != null) ui.removeCallbacks(pendingSearch);
                final String q = s.toString();
                pendingSearch = () -> runSearch(q);
                ui.postDelayed(pendingSearch, radioMode ? 900 : 300);
            }
        });
        searchBox.setOnEditorActionListener((v, actionId, event) -> {
            if (pendingSearch != null) ui.removeCallbacks(pendingSearch);
            runSearch(searchBox.getText().toString());
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(searchBox.getWindowToken(), 0);
            if (channelAdapter.getCount() > 0) channelList.requestFocus();
            else focusChannelsWhenLoaded = true; // radio results arrive later
            return true;
        });

        buildGlobe();
        buildSettings();
        buildModeBanner();
        buildStats();
        buildUpdatePopup();
        buildAddCustom();

        previewSlot.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (!fullscreen) v.post(this::layoutPlayer);
        });
        playerBox.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> v.post(this::fitVideo));
    }

    private boolean listLongHandled;

    /** Holding OK on a row: in My channels / My stations it removes the entry; elsewhere it's a favorite. */
    private void longPressRow(int position) {
        int i = position - shownCountries.size();
        if (i < 0 || i >= shown.size()) return;
        if (currentGroup != null && currentGroup.type == Group.CUSTOM) removeCustom(shown.get(i));
        else toggleFavorite(shown.get(i));
    }

    private static boolean isArrow(int k) {
        return k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN
                || k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT;
    }

    /** True when this arrow would move focus off a full-screen page onto what's hidden behind it. */
    private boolean leavesPage(View page, int k) {
        View f = getCurrentFocus();
        if (f == null || !isInside(f, page)) return true;
        int dir = k == KeyEvent.KEYCODE_DPAD_UP ? View.FOCUS_UP : k == KeyEvent.KEYCODE_DPAD_DOWN ? View.FOCUS_DOWN
                : k == KeyEvent.KEYCODE_DPAD_LEFT ? View.FOCUS_LEFT : View.FOCUS_RIGHT;
        View next = android.view.FocusFinder.getInstance().findNextFocus(root, f, dir);
        return next == null || !isInside(next, page);
    }

    private TextView hintsView;

    /** The remote keys under the preview, for wherever focus is right now. */
    private void updateHints(View f) {
        if (hintsView == null) return;
        List<String> h = new ArrayList<>();
        if (f == leftList) {
            h.add("OK  ·  open");
            h.add("→  ·  go into the list");
            h.add("Hold ↑  ·  jump to the TV / Radio switch");
            h.add("BACK  ·  exit");
        } else if (f == modeTv || f == modeRadio) {
            h.add("OK  ·  switch between TV and Radio");
            h.add("↑  ·  🔍 search and 🌍 globe");
            h.add("↓  ·  back to the menu");
        } else if (f == searchButton || f == globeButton) {
            h.add(f == searchButton ? "OK  ·  search" : "OK  ·  open the globe");
            h.add("↓  ·  TV / Radio switch");
        } else if (f == searchBox) {
            h.add("Type a name, then ✓ on the keyboard");
            h.add("↓  ·  results");
            h.add(leftCollapsed ? "←  ·  show the menu" : "←  ·  back to the menu");
        } else if (f != null && f.getParent() == chipRow) {
            h.add("← →  ·  pick a category");
            h.add("OK  ·  show only this category");
            h.add("↓  ·  back to the list");
        } else {
            // The channel / station list (also the default before anything has focus).
            boolean custom = currentGroup != null && currentGroup.type == Group.CUSTOM;
            h.add("OK  ·  play, then full screen");
            if (current != null) h.add("→  ·  full screen");
            h.add(custom ? "Hold OK  ·  remove from this list" : "Hold OK  ·  add / remove favorite");
            if (chipScroll.getVisibility() == View.VISIBLE) h.add("↑ at the top  ·  category filters");
            h.add("Hold ↑  ·  top of the list");
            h.add(leftCollapsed ? "←  ·  show the menu" : "←  ·  back to the menu");
            // ↑ ↓ to change channel is shown on the full-screen info bar itself.
        }
        StringBuilder sb = new StringBuilder();
        for (String line : h) sb.append(sb.length() > 0 ? "\n" : "").append(I18n.t(line));
        hintsView.setText(bigArrows(sb));
    }

    /**
     * The arrow characters in on-screen instructions are small in the system font; draw them larger. The
     * line height is left alone, so lines with arrows are spaced like the others.
     */
    private static CharSequence bigArrows(CharSequence s) {
        android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder(s);
        for (int i = 0; i < b.length(); i++) {
            if ("←→↑↓".indexOf(b.charAt(i)) >= 0) {
                b.setSpan(new BigGlyphSpan(), i, i + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        return b;
    }

    private static final class BigGlyphSpan extends android.text.style.ReplacementSpan {
        private static final float SCALE = 1.45f;

        @Override
        public int getSize(android.graphics.Paint paint, CharSequence text, int start, int end,
                           android.graphics.Paint.FontMetricsInt fm) {
            float size = paint.getTextSize();
            paint.setTextSize(size * SCALE);
            float w = paint.measureText(text, start, end);
            paint.setTextSize(size);
            return (int) Math.ceil(w);
        }

        @Override
        public void draw(android.graphics.Canvas canvas, CharSequence text, int start, int end, float x,
                         int top, int y, int bottom, android.graphics.Paint paint) {
            float size = paint.getTextSize();
            paint.setTextSize(size * SCALE);
            // Growing from the baseline lifts the arrow; nudge it down so it stays centred on the text.
            canvas.drawText(text, start, end, x, y + size * 0.12f, paint);
            paint.setTextSize(size);
        }
    }

    private static boolean isInside(View v, View parent) {
        for (View p = v; p != null; p = p.getParent() instanceof View ? (View) p.getParent() : null) {
            if (p == parent) return true;
        }
        return false;
    }

    /** Hides the left menu and widens the list and preview, or brings the menu back. */
    private void setLeftCollapsed(boolean collapsed) {
        if (collapsed == leftCollapsed) return;
        leftCollapsed = collapsed;
        leftPane.setVisibility(collapsed ? View.GONE : View.VISIBLE);
        LinearLayout.LayoutParams m = (LinearLayout.LayoutParams) midPane.getLayoutParams();
        m.leftMargin = collapsed ? 0 : dp(18);
        midPane.setLayoutParams(m);
        int w = collapsed ? dp(440) : dp(320);
        rightPane.getLayoutParams().width = w;
        rightPane.setLayoutParams(rightPane.getLayoutParams());
        previewSlot.setLayoutParams(new LinearLayout.LayoutParams(w, w * 9 / 16));
    }

    /** Moves focus to the left menu, unfolding it first if it is hidden. */
    /** Back to the menu from the list or full screen, with the highlight on the entry that is open. */
    private void backToMenu() {
        int pos = currentGroup == null ? -1 : groups.indexOf(currentGroup);
        if (pos >= 0) leftList.setSelection(pos);
        focusLeft();
    }

    private void focusLeft() {
        if (settingsShowing() || statsShowing() || globeShowing() || updatePopupShowing() || addCustomShowing()) return; // don't pull focus out from under an overlay
        setLeftCollapsed(false);
        leftList.requestFocus();
    }

    // ------------------------------------------------------------------ settings

    private FrameLayout settingsOverlay;
    private ScrollView settingsScroll;
    private LinearLayout settingsRows;
    private final List<Runnable> settingsRefreshers = new ArrayList<>();

    private String setting(String key, String def) {
        return prefs.getString("set_" + key, def);
    }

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

    /** Settings, Refresh lists: hours between downloads of the TV and radio lists (default weekly). */
    private void applyRefreshInterval() {
        long ms = settingInt("refreshHours", 168) * 60L * 60 * 1000;
        TvRepository.maxAgeMs = ms;
        radio.setMaxAge(ms);
    }

    private int recentShown() {
        return recents.count(settingInt("recentCount", 10));
    }

    private static String secs(int n) {
        return I18n.f("%d seconds", n);
    }

    private boolean reopeningSettings;

    /** Rebuilds the whole screen in the new language, then comes back to Settings. */
    private final Runnable applyLanguage = () -> {
        prefs.edit().putBoolean("reopenSettings", true).apply();
        recreate();
    };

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

    private void applyCaptions() {
        if (player == null) return;
        boolean on = captionsOn();
        TrackSelectionParameters.Builder b = player.getTrackSelectionParameters().buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !on);
        if (on) b.setPreferredTextLanguage(Locale.getDefault().getLanguage()).setSelectUndeterminedTextLanguage(true);
        player.setTrackSelectionParameters(b.build());
        if (!on && captionView != null) captionView.setVisibility(View.GONE);
    }

    private void applyVolume() {
        if (player != null) player.setVolume(fullscreen || on("previewSound", true) ? 1f : 0f);
    }

    private static final String[] ON_OFF = {"on", "off"};

    private void buildSettings() {
        settingsOverlay = new FrameLayout(this);
        settingsOverlay.setBackgroundColor(BG);
        settingsOverlay.setVisibility(View.GONE);
        settingsScroll = new ScrollView(this);
        settingsScroll.setVerticalScrollBarEnabled(false);
        // Keeps the focused row clear of the screen edges (and fades rows scrolling out of view).
        settingsScroll.setVerticalFadingEdgeEnabled(true);
        settingsScroll.setFadingEdgeLength(dp(56));
        settingsScroll.setClipToPadding(true); // drawing into the padding misplaced the edge fade
        settingsScroll.setPadding(0, dp(28), 0, dp(28));
        LinearLayout col = vbox();
        TextView title = text(24, TEXT, true);
        title.setText("⚙  " + I18n.t("Settings"));
        col.addView(title);
        TextView sub = text(14, MUTED, false);
        sub.setText(bigArrows(I18n.t("OK or ← → to change  ·  BACK to close")));
        sub.setPadding(0, dp(4), 0, dp(16));
        col.addView(sub);
        settingsRows = vbox();
        col.addView(settingsRows);

        header("Language");
        choice("lang", "Menu language", "Language for menus and messages", I18n.CODES, I18n.NAMES, "auto",
                this::changeLanguage);

        header("Start-up");
        choice("startMode", "Start in", "Which mode WorldTV opens in",
                new String[]{"last", "tv", "radio"}, new String[]{"Last used", "TV", "Radio"}, "last", null);
        choice("resume", "Resume the last channel", "Keep playing what was on when you left",
                ON_OFF, new String[]{"On", "Off"}, "on", null);
        choice("startFull", "Start in full screen", "When resuming, go straight to full screen",
                ON_OFF, new String[]{"On", "Off"}, "off", null);

        header("Browsing");
        choice("foldMenu", "Fold the menu while browsing", "Hide the left menu when you move into a list",
                ON_OFF, new String[]{"On", "Off"}, "on", () -> setLeftCollapsed(false));
        choice("hideGeo", "Hide region-locked TV channels", "Channels marked as working only in some countries",
                ON_OFF, new String[]{"On", "Off"}, "off", () -> {
                    if (currentGroup != null && !radioMode) {
                        Group g = currentGroup;
                        currentGroup = null;
                        openGroup(g);
                    }
                });

        choice("hideFailed", "Hide streams that failed", "Channels and stations that didn't play the last time; they're tried again after a week",
                ON_OFF, new String[]{"On", "Off"}, "off", () -> {
                    if (currentGroup != null) {
                        Group g = currentGroup;
                        currentGroup = null;
                        openGroup(g);
                    }
                });

        choice("randomFrom", "Random picks from", "Where Random channel and Random station choose from",
                new String[]{"all", "country"}, new String[]{"All countries", "The country you're on"}, "all", null);

        choice("sortOrder", "Sort lists", "Radio popularity uses listener counts; TV has none, so it uses your viewing",
                new String[]{"popular", "mine", "az"}, new String[]{"Most popular", "Most played by you", "A–Z"},
                "popular", () -> {
                    if (currentGroup != null) {
                        Group g = currentGroup;
                        currentGroup = null;
                        openGroup(g);
                    }
                });
        choice("recentCount", "Recently played", "How many to remember, for TV and for radio",
                new String[]{"0", "5", "10", "20", "50"}, new String[]{"Off", "5", "10", "20", "50"}, "10", () -> {
                    int limit = settingInt("recentCount", 10);
                    // The Recent entry is hidden when set to Off: rebuild the menu only when that flips.
                    boolean shown = false;
                    for (Group g : groups) if (g.type == Group.RECENT) shown = true;
                    if (shown != (limit > 0)) {
                        if (radioMode) buildRadioGroups();
                        else if (tv.data() != null) buildTvGroups();
                    }
                });

        header("Playback");
        choice("previewSound", "Sound in the preview", "Turn off to hear sound only in full screen",
                ON_OFF, new String[]{"On", "Off"}, "on", this::applyVolume);
        choice("captions", "Closed captions", "Shown when a channel includes them",
                new String[]{"system", "on", "off"}, new String[]{"Same as the TV", "On", "Off"}, "system",
                this::applyCaptions);
        choice("stallSecs", "Give up on a stream after", "How long to wait before trying the backup stream",
                new String[]{"10", "15", "25", "40"},
                new String[]{secs(10), secs(15), secs(25), secs(40)}, "25", null);
        choice("infoSecs", "Channel info in full screen", "How long the name stays up after changing channel",
                new String[]{"3", "5", "10"}, new String[]{secs(3), secs(5), secs(10)}, "5", null);

        header("Data");
        choice("refreshHours", "Refresh lists", "How often the TV and radio lists are downloaded again",
                new String[]{"6", "12", "24", "72", "168"},
                new String[]{I18n.f("Every %d hours", 6), I18n.f("Every %d hours", 12), I18n.t("Daily"),
                        I18n.f("Every %d days", 3), I18n.t("Weekly")}, "168", this::applyRefreshInterval);
        action("Refresh lists now", () -> I18n.t("Download the latest TV channels and radio stations"),
                () -> I18n.t("Refresh"), () -> {
                    hideSettings();
                    toast(I18n.t("Refreshing the lists…"));
                    refreshAllNow();
                }, () -> { });
        final int[] presses = {0};
        action("Clear favorites", () -> favorites.size() == 0 ? I18n.t("No favorites saved")
                        : I18n.f("Removes all %d TV and radio favorites", favorites.size()),
                () -> presses[0] == 1 ? I18n.t("Press OK again") : favorites.size() == 0 ? "" : I18n.t("Clear"),
                () -> {
                    if (favorites.size() == 0) return;
                    if (++presses[0] < 2) return;
                    presses[0] = 0;
                    favorites.clear();
                    toast(I18n.t("Favorites cleared"));
                    if (currentGroup != null && currentGroup.type == Group.FAVORITES) {
                        Group g = currentGroup;
                        currentGroup = null;
                        openGroup(g);
                    } else {
                        channelAdapter.notifyDataSetChanged();
                    }
                }, () -> presses[0] = 0);
        final int[] statsPresses = {0};
        action("Clear stats", () -> I18n.t("Clears all watching and listening times"),
                () -> statsPresses[0] == 1 ? I18n.t("Press OK again") : I18n.t("Clear"),
                () -> {
                    if (++statsPresses[0] < 2) return;
                    statsPresses[0] = 0;
                    stats.clear();
                    countingSince = 0;
                    recordPlayTime(); // start counting the current channel again from zero
                    toast(I18n.t("Stats cleared"));
                }, () -> statsPresses[0] = 0);
        final int[] recentPresses = {0};
        action("Clear recently played", () -> recentShown() == 0 ? I18n.t("Nothing played yet")
                        : I18n.f("Removes %d recently played channels and stations", recentShown()),
                () -> recentPresses[0] == 1 ? I18n.t("Press OK again") : recentShown() == 0 ? "" : I18n.t("Clear"),
                () -> {
                    if (recentShown() == 0) return;
                    if (++recentPresses[0] < 2) return;
                    recentPresses[0] = 0;
                    recents.clear();
                    toast(I18n.t("Recently played cleared"));
                    if (currentGroup != null && currentGroup.type == Group.RECENT) {
                        Group g = currentGroup;
                        currentGroup = null;
                        openGroup(g);
                    }
                }, () -> recentPresses[0] = 0);

        header("About");
        action("Check for updates", () -> I18n.f("Installed version: %s", installedVersion())
                        + (updateState == UPDATE_AVAILABLE ? "  ·  " + I18n.f("Version %s is available", updateVersion) : ""),
                this::updateLabel, this::checkOrInstallUpdate, () -> { });

        String version = "";
        try {
            version = " " + getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        TextView about = text(13, 0xFF5B6573, false);
        about.setPadding(dp(4), dp(24), 0, 0);
        about.setText("WorldTV" + version + "  ·  " + I18n.t("TV channels: iptv-org  ·  Radio: radio-browser.info") + "\n"
                + I18n.t("WorldTV hosts no video or audio; it only plays publicly listed streams."));
        col.addView(about);

        settingsScroll.addView(col);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(620), MATCH, Gravity.CENTER_HORIZONTAL);
        settingsOverlay.addView(settingsScroll, lp);
        root.addView(settingsOverlay, new FrameLayout.LayoutParams(MATCH, MATCH));
    }

    // ------------------------------------------------------------------ updates

    /** The newest release of this app on GitHub (the same place the download link points to). */
    private static final String UPDATE_API = "https://api.github.com/repos/hcallen/WorldTV/releases/latest";
    private static final String ACTION_INSTALL_STATUS = "app.worldtv.INSTALL_STATUS";
    private static final int UPDATE_IDLE = 0, UPDATE_CHECKING = 1, UPDATE_CURRENT = 2, UPDATE_AVAILABLE = 3,
            UPDATE_DOWNLOADING = 4, UPDATE_CHECK_FAILED = 5, UPDATE_INSTALL_FAILED = 6;
    private int updateState = UPDATE_IDLE;
    private String updateVersion, updateUrl;

    private String installedVersion() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    /** Compares dotted versions numerically: 1.1.10 is newer than 1.1.9. */
    static int compareVersions(String a, String b) {
        String[] x = a.split("\\D+"), y = b.split("\\D+");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length && !x[i].isEmpty() ? Integer.parseInt(x[i]) : 0;
            int q = i < y.length && !y[i].isEmpty() ? Integer.parseInt(y[i]) : 0;
            if (p != q) return Integer.compare(p, q);
        }
        return 0;
    }

    private String updateLabel() {
        switch (updateState) {
            case UPDATE_CHECKING: return I18n.t("Checking…");
            case UPDATE_CURRENT: return I18n.t("Up to date");
            case UPDATE_AVAILABLE: return I18n.f("Install %s", updateVersion);
            case UPDATE_DOWNLOADING: return I18n.t("Downloading…");
            case UPDATE_CHECK_FAILED: return I18n.t("Couldn't check");
            case UPDATE_INSTALL_FAILED: return I18n.t("Try again");
            default: return I18n.t("Check");
        }
    }

    private void refreshSettingsRows() {
        for (Runnable r : settingsRefreshers) r.run();
    }

    /** Looks up the newest release on GitHub; calls back on the UI thread with (version, apk url), or nulls. */
    private void fetchLatestRelease(java.util.function.BiConsumer<String, String> done) {
        runBg(() -> {
            String tag = null, url = null;
            try {
                JSONObject o = new JSONObject(Http.getString(UPDATE_API));
                tag = o.optString("tag_name").replaceFirst("^v", "");
                JSONArray assets = o.optJSONArray("assets");
                if (assets != null) {
                    for (int i = 0; i < assets.length(); i++) {
                        JSONObject a = assets.getJSONObject(i);
                        // Each build updates from its own file (Google TV / Fire TV), so it never switches to the other.
                        if (BuildConfig.UPDATE_FILE.equals(a.optString("name"))) url = a.optString("browser_download_url");
                    }
                }
            } catch (Exception e) {
                tag = null;
            }
            final String latest = tag == null || tag.isEmpty() ? null : tag, apk = url;
            ui.post(() -> done.accept(latest, apk));
        });
    }

    /** First OK checks GitHub; if a newer version is there, the next OK downloads and installs it. */
    private void checkOrInstallUpdate() {
        if (updateState == UPDATE_CHECKING || updateState == UPDATE_DOWNLOADING) return;
        if (updateState == UPDATE_AVAILABLE || updateState == UPDATE_INSTALL_FAILED) {
            downloadAndInstall();
            return;
        }
        updateState = UPDATE_CHECKING;
        refreshSettingsRows();
        fetchLatestRelease((latest, apk) -> {
            if (latest == null) {
                updateState = UPDATE_CHECK_FAILED;
            } else if (apk != null && compareVersions(latest, installedVersion()) > 0) {
                updateState = UPDATE_AVAILABLE;
                updateVersion = latest;
                updateUrl = apk;
            } else {
                updateState = UPDATE_CURRENT;
            }
            refreshSettingsRows();
        });
    }

    // ------------------------------------------------------------------ my channels / my stations

    private FrameLayout addCustomOverlay;
    private TextView addTitle, addHint, addSaveButton, addCancelButton;
    private EditText addName, addLink;
    private boolean addBusy;

    private EditText formField(String hint, boolean url) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setHint(hint);
        e.setTextColor(TEXT);
        e.setHintTextColor(MUTED);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        e.setPadding(dp(14), dp(10), dp(14), dp(10));
        if (url) e.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        StateListDrawable sb = new StateListDrawable();
        sb.addState(new int[]{android.R.attr.state_focused}, round(PANEL2, ACCENT, dp(2)));
        sb.addState(new int[]{}, round(PANEL2, 0, 0));
        e.setBackground(sb);
        return e;
    }

    private void buildAddCustom() {
        addCustomOverlay = new FrameLayout(this);
        addCustomOverlay.setBackgroundColor(0x99000000);
        addCustomOverlay.setVisibility(View.GONE);
        LinearLayout card = vbox();
        card.setPadding(dp(28), dp(22), dp(28), dp(22));
        card.setBackground(round(0xFF161B22, ACCENT, dp(2)));
        addTitle = text(20, TEXT, true);
        card.addView(addTitle);
        addHint = text(13, MUTED, false);
        addHint.setPadding(0, dp(6), 0, dp(14));
        card.addView(addHint);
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
            focusField(addLink);
            return true;
        });
        addLink.setOnEditorActionListener((v, id, ev) -> {
            hideKeyboard();
            addSaveButton.requestFocus();
            return true;
        });
        LinearLayout buttons = new LinearLayout(this);
        addSaveButton = modeButton(I18n.t("Save"));
        addSaveButton.setSelected(true);
        addSaveButton.setPadding(dp(22), dp(10), dp(22), dp(10));
        addCancelButton = modeButton(I18n.t("Cancel"));
        addCancelButton.setPadding(dp(22), dp(10), dp(22), dp(10));
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(WRAP, WRAP);
        b1.rightMargin = dp(10);
        buttons.addView(addSaveButton, b1);
        buttons.addView(addCancelButton, new LinearLayout.LayoutParams(WRAP, WRAP));
        card.addView(buttons);
        addSaveButton.setOnClickListener(v -> saveCustom());
        addCancelButton.setOnClickListener(v -> hideAddCustom());
        addCustomOverlay.addView(card, new FrameLayout.LayoutParams(dp(520), WRAP, Gravity.CENTER));
        root.addView(addCustomOverlay, new FrameLayout.LayoutParams(MATCH, MATCH));
    }

    private boolean addCustomShowing() {
        return addCustomOverlay != null && addCustomOverlay.getVisibility() == View.VISIBLE;
    }

    /** Focuses a text field and brings up the on-screen keyboard (Fire TV needs the explicit request). */
    private void focusField(EditText e) {
        e.requestFocus();
        e.setSelection(e.getText().length());
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(e, InputMethodManager.SHOW_IMPLICIT);
            ui.postDelayed(() -> { if (e.hasFocus()) imm.showSoftInput(e, 0); }, 150);
        }
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(root.getWindowToken(), 0);
    }

    private void showAddCustom() {
        addTitle.setText("＋  " + I18n.t(radioMode ? "Add a station" : "Add a channel"));
        addHint.setText(I18n.t(radioMode ? "A stream link (.mp3, .aac, .m3u8, .pls, .m3u)"
                : "A stream link, or an .m3u playlist to add many at once"));
        addName.setText("");
        addLink.setText("");
        addBusy = false;
        addSaveButton.setText(I18n.t("Save"));
        addCustomOverlay.setVisibility(View.VISIBLE);
        focusField(addName);
    }

    private void hideAddCustom() {
        hideKeyboard();
        addCustomOverlay.setVisibility(View.GONE);
        if (channelAdapter.getCount() > 0) channelList.requestFocus();
        else focusLeft();
    }

    private void saveCustom() {
        if (addBusy) return;
        final String name = addName.getText().toString().trim();
        final String link = addLink.getText().toString().trim();
        if (!link.matches("(?i)https?://\\S+")) {
            toast(I18n.t("Enter a link that starts with http:// or https://"));
            focusField(addLink);
            return;
        }
        addBusy = true;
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
            ui.post(() -> {
                addBusy = false;
                addSaveButton.setText(I18n.t("Save"));
                if (result == null || result.isEmpty()) {
                    toast(I18n.t("Couldn't read that link"));
                    return;
                }
                customs.addAll(result);
                toast(result.size() == 1 ? I18n.f("Added %s", result.get(0).name)
                        : I18n.f(radio ? "Added %d stations" : "Added %d channels", result.size()));
                hideAddCustom();
                if (radio == radioMode && currentGroup != null && currentGroup.type == Group.CUSTOM) {
                    Group g = currentGroup;
                    currentGroup = null;
                    openGroup(g);
                    // Land on the newest entry (they're listed in the order added).
                    channelList.setSelection(channelAdapter.getCount() - 1);
                    channelList.requestFocus();
                }
            });
        });
    }

    private void removeCustom(Channel c) {
        customs.remove(c);
        toast(I18n.f("Removed %s", c.name));
        int sel = channelList.getSelectedItemPosition();
        Group g = currentGroup;
        currentGroup = null;
        openGroup(g);
        if (sel >= 0) channelList.setSelection(Math.min(sel, channelAdapter.getCount() - 1));
        channelList.requestFocus();
    }

    // A small pop-up when the app opens and a newer version is out.
    private FrameLayout updatePopup;
    private TextView updatePopupText, updateInstallButton, updateLaterButton;

    private void buildUpdatePopup() {
        updatePopup = new FrameLayout(this);
        updatePopup.setBackgroundColor(0x99000000);
        updatePopup.setVisibility(View.GONE);
        LinearLayout card = vbox();
        card.setPadding(dp(28), dp(22), dp(28), dp(22));
        card.setBackground(round(0xFF161B22, ACCENT, dp(2)));
        TextView title = text(20, TEXT, true);
        title.setText(I18n.t("Update available"));
        card.addView(title);
        updatePopupText = text(14, MUTED, false);
        updatePopupText.setPadding(0, dp(8), 0, dp(18));
        card.addView(updatePopupText);
        LinearLayout buttons = new LinearLayout(this);
        updateInstallButton = modeButton(I18n.t("Install now"));
        updateInstallButton.setSelected(true); // shown as the main choice
        updateInstallButton.setPadding(dp(18), dp(10), dp(18), dp(10));
        updateLaterButton = modeButton(I18n.t("Later"));
        updateLaterButton.setPadding(dp(18), dp(10), dp(18), dp(10));
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(WRAP, WRAP);
        b1.rightMargin = dp(10);
        buttons.addView(updateInstallButton, b1);
        buttons.addView(updateLaterButton, new LinearLayout.LayoutParams(WRAP, WRAP));
        card.addView(buttons);
        updateInstallButton.setOnClickListener(v -> {
            hideUpdatePopup();
            toast(I18n.t("Downloading…"));
            downloadAndInstall();
        });
        updateLaterButton.setOnClickListener(v -> hideUpdatePopup());
        updatePopup.addView(card, new FrameLayout.LayoutParams(dp(460), WRAP, Gravity.CENTER));
        root.addView(updatePopup, new FrameLayout.LayoutParams(MATCH, MATCH));
    }

    private boolean updatePopupShowing() {
        return updatePopup != null && updatePopup.getVisibility() == View.VISIBLE;
    }

    private View focusBeforePopup;

    /** Checks quietly a few seconds after start; shows the pop-up only when there's something newer. */
    private void checkForUpdateAtStart() {
        fetchLatestRelease((latest, apk) -> {
            if (latest == null || apk == null || compareVersions(latest, installedVersion()) <= 0) return;
            updateState = UPDATE_AVAILABLE;
            updateVersion = latest;
            updateUrl = apk;
            updatePopupText.setText(I18n.f("WorldTV %s is ready to install. You have %s.", latest, installedVersion()));
            focusBeforePopup = getCurrentFocus();
            updatePopup.setVisibility(View.VISIBLE);
            updateInstallButton.requestFocus();
        });
    }

    private void hideUpdatePopup() {
        updatePopup.setVisibility(View.GONE);
        if (focusBeforePopup != null && focusBeforePopup.isShown()) focusBeforePopup.requestFocus();
        else focusLeft();
    }

    private void downloadAndInstall() {
        updateState = UPDATE_DOWNLOADING;
        refreshSettingsRows();
        runBg(() -> {
            File apk = new File(getCacheDir(), "update.apk");
            String error = null;
            try {
                Http.download(updateUrl, apk);
            } catch (IOException e) {
                error = e.getMessage();
            }
            final String err = error;
            ui.post(() -> {
                if (err == null) {
                    try {
                        installApk(apk);
                        updateState = UPDATE_AVAILABLE; // still offered if the install is cancelled
                    } catch (IOException e) {
                        updateState = UPDATE_INSTALL_FAILED;
                        toast(I18n.t("Couldn't install the update"));
                    }
                } else {
                    updateState = UPDATE_INSTALL_FAILED;
                    toast(I18n.t("Couldn't install the update"));
                }
                refreshSettingsRows();
            });
        });
    }

    /** Hands the APK to Android's installer, which asks the viewer to confirm (and to allow WorldTV, the first time). */
    private void installApk(File apk) throws IOException {
        PackageInstaller pi = getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        int id = pi.createSession(params);
        PackageInstaller.Session session = pi.openSession(id);
        try {
            try (OutputStream out = session.openWrite("WorldTV.apk", 0, apk.length());
                 InputStream in = new FileInputStream(apk)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                session.fsync(out);
            }
            Intent status = new Intent(this, MainActivity.class).setAction(ACTION_INSTALL_STATUS);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            session.commit(PendingIntent.getActivity(this, 7, status, flags).getIntentSender());
        } catch (IOException | RuntimeException e) {
            session.abandon();
            throw e instanceof IOException ? (IOException) e : new IOException(e);
        } finally {
            session.close();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (!ACTION_INSTALL_STATUS.equals(intent.getAction())) return;
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(confirm);
            }
        } else if (status != PackageInstaller.STATUS_SUCCESS) {
            updateState = UPDATE_INSTALL_FAILED;
            refreshSettingsRows();
            String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            toast(I18n.t("Couldn't install the update") + (msg != null && !msg.isEmpty() ? ": " + msg : ""));
        }
    }

    private void header(String label) {
        TextView t = text(12, MUTED, true);
        t.setLetterSpacing(0.12f);
        t.setText(I18n.upper(label));
        t.setPadding(dp(4), dp(14), 0, dp(4));
        settingsRows.addView(t);
    }

    private LinearLayout settingRow(TextView[] out) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(9), dp(14), dp(9));
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused}, round(0x403B82F6, ACCENT, dp(3)));
        bg.addState(new int[]{}, round(PANEL, 0, 0));
        row.setBackground(bg);
        row.setFocusable(true);
        LinearLayout texts = vbox();
        TextView name = text(16, TEXT, true);
        TextView desc = text(12, MUTED, false);
        texts.addView(name);
        texts.addView(desc);
        row.addView(texts, new LinearLayout.LayoutParams(0, WRAP, 1));
        TextView value = text(15, ACCENT, true);
        value.setPadding(dp(12), 0, 0, 0);
        row.addView(value);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.bottomMargin = dp(4);
        settingsRows.addView(row, lp);
        out[0] = name;
        out[1] = desc;
        out[2] = value;
        return row;
    }

    private static boolean isOk(int code) {
        return code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
                || code == KeyEvent.KEYCODE_NUMPAD_ENTER;
    }

    /** A setting with a fixed set of values; OK and → step forward, ← steps back. */
    private void choice(String key, String title, String desc, String[] values, String[] labels, String def,
                        Runnable onChange) {
        TextView[] t = new TextView[3];
        LinearLayout row = settingRow(t);
        t[0].setText(I18n.t(title));
        t[1].setText(I18n.t(desc));
        Runnable refresh = () -> {
            int i = Arrays.asList(values).indexOf(setting(key, def));
            t[2].setText("‹  " + I18n.t(labels[Math.max(i, 0)]) + "  ›");
        };
        refresh.run();
        settingsRefreshers.add(refresh);
        row.setOnKeyListener((v, code, ev) -> {
            boolean left = code == KeyEvent.KEYCODE_DPAD_LEFT;
            if (!left && code != KeyEvent.KEYCODE_DPAD_RIGHT && !isOk(code)) return false;
            if (ev.getAction() == KeyEvent.ACTION_DOWN && ev.getRepeatCount() == 0) {
                int i = Math.max(Arrays.asList(values).indexOf(setting(key, def)), 0);
                i = (i + (left ? values.length - 1 : 1)) % values.length;
                prefs.edit().putString("set_" + key, values[i]).apply();
                refresh.run();
                if (onChange != null) onChange.run();
            }
            return true;
        });
    }

    /** A button-like row: OK runs the action. */
    private void action(String title, java.util.function.Supplier<String> desc, java.util.function.Supplier<String> value,
                        Runnable run, Runnable onLeave) {
        TextView[] t = new TextView[3];
        LinearLayout row = settingRow(t);
        t[0].setText(I18n.t(title));
        Runnable refresh = () -> {
            t[1].setText(desc.get());
            t[2].setText(value.get());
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
    }

    // ------------------------------------------------------------------ stats

    private TextView globeHeading;
    private boolean globeFromStats; // the globe was opened from Stats to show the countries you've explored
    private FrameLayout statsOverlay;
    private ScrollView statsScroll;
    private LinearLayout statsCol;
    /** The rows on the Stats page that do something with OK, top to bottom. */
    private final List<View> statsActions = new ArrayList<>();
    private boolean statsRecap; // showing the yearly recap instead of the main page
    /** The row last selected, so ↑ ↓ continue from it after scrolling instead of landing on it again. */
    private View lastStatsRow;
    private int statsLeaveDir; // which way the page was going when it scrolled away from lastStatsRow
    private static final int RADIO_COLOR = 0xFFE0A33A;

    private void buildStats() {
        statsOverlay = new FrameLayout(this);
        statsOverlay.setBackgroundColor(BG);
        statsOverlay.setVisibility(View.GONE);
        statsScroll = new ScrollView(this);
        statsScroll.setVerticalScrollBarEnabled(false);
        statsScroll.setVerticalFadingEdgeEnabled(true);
        statsScroll.setFadingEdgeLength(dp(56));
        // Keep the content inside the padding: drawing into it put the edge fade across a row on Fire TV.
        statsScroll.setClipToPadding(true);
        // The page itself holds focus while you scroll; only rows that do something take it.
        statsScroll.setFocusable(true);
        statsScroll.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        statsScroll.setPadding(0, dp(28), 0, dp(28));
        statsCol = vbox();
        statsScroll.addView(statsCol);
        statsOverlay.addView(statsScroll, new FrameLayout.LayoutParams(dp(620), MATCH, Gravity.CENTER_HORIZONTAL));
        root.addView(statsOverlay, new FrameLayout.LayoutParams(MATCH, MATCH));
    }

    private boolean statsShowing() {
        return statsOverlay != null && statsOverlay.getVisibility() == View.VISIBLE;
    }

    /** "2 h 5 min", "12 min", "under a minute". */
    private static String duration(long ms) {
        long min = ms / 60_000;
        if (min < 1) return ms > 0 ? I18n.t("under a minute") : I18n.f("%d min", 0);
        return min >= 60 ? I18n.f("%d h %d min", min / 60, min % 60) : I18n.f("%d min", min);
    }

    private static String days(int n) {
        return n == 1 ? I18n.t("1 day") : I18n.f("%d days", n);
    }

    private void statsHeader(String label) {
        TextView t = text(12, MUTED, true);
        t.setLetterSpacing(0.12f);
        t.setText(I18n.upper(label));
        t.setPadding(dp(4), dp(16), 0, dp(4));
        statsCol.addView(t);
    }

    /** One line of the stats page. With an action, the row can be selected and OK runs it. */
    private View statsRow(CharSequence title, String desc, String value, float share, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(8), dp(14), dp(8));
        if (action != null) {
            StateListDrawable bg = new StateListDrawable();
            bg.addState(new int[]{android.R.attr.state_focused}, round(0x403B82F6, ACCENT, dp(3)));
            bg.addState(new int[]{}, round(PANEL, 0, 0));
            row.setBackground(bg);
            row.setFocusable(true);
            row.setTag(action);
            statsActions.add(row);
        } else {
            row.setBackground(round(PANEL, 0, 0));
        }
        LinearLayout texts = vbox();
        TextView name = text(15, TEXT, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setText(title);
        texts.addView(name);
        if (desc != null && !desc.isEmpty()) {
            TextView d = text(12, MUTED, false);
            d.setSingleLine(true);
            d.setEllipsize(TextUtils.TruncateAt.END);
            d.setText(desc);
            texts.addView(d);
        }
        if (share > 0) {
            // A thin bar showing this entry's share of the top entry's time.
            FrameLayout track = new FrameLayout(this);
            View bar = new View(this);
            bar.setBackground(round(ACCENT, 0, 0));
            track.addView(bar, new FrameLayout.LayoutParams(Math.max(dp(4), Math.round(dp(300) * share)), dp(4)));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(MATCH, dp(4));
            tlp.topMargin = dp(5);
            texts.addView(track, tlp);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, WRAP, 1));
        TextView v = text(15, ACCENT, true);
        v.setPadding(dp(12), 0, 0, 0);
        v.setText(value);
        row.addView(v);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.bottomMargin = dp(4);
        statsCol.addView(row, lp);
        return row;
    }

    /** A stacked bar chart (TV below, radio on top) with a label under each bar. */
    private static final class BarChart extends View {
        private final List<long[]> data;
        private final String[] labels;
        private final int highlight;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF r = new android.graphics.RectF();

        BarChart(Context ctx, List<long[]> data, String[] labels, int highlight) {
            super(ctx);
            this.data = data;
            this.labels = labels;
            this.highlight = highlight;
        }

        @Override
        protected void onDraw(Canvas c) {
            float d = getResources().getDisplayMetrics().density;
            float w = getWidth(), h = getHeight();
            float labelH = 22 * d, top = 6 * d, base = h - labelH;
            long max = 1;
            for (long[] v : data) max = Math.max(max, v[0] + v[1]);
            int n = data.size();
            float slot = w / n, bw = Math.min(slot * 0.62f, 26 * d), rad = 3 * d;
            paint.setColor(0x22FFFFFF);
            c.drawRect(0, base, w, base + Math.max(1, d), paint);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(11 * d);
            for (int i = 0; i < n; i++) {
                float cx = slot * i + slot / 2, x0 = cx - bw / 2, x1 = cx + bw / 2;
                long tv = data.get(i)[0], radio = data.get(i)[1];
                float hTv = (base - top) * tv / max, hRadio = (base - top) * radio / max;
                if (tv + radio > 0 && hTv + hRadio < 2 * d) hTv = 2 * d; // a sliver still shows
                if (hTv > 0) {
                    paint.setColor(ACCENT);
                    r.set(x0, base - hTv, x1, base);
                    c.drawRoundRect(r, rad, rad, paint);
                }
                if (hRadio > 0) {
                    paint.setColor(RADIO_COLOR);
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
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, dp(150));
        statsCol.addView(chart, lp);
        TextView legend = text(12, MUTED, false);
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
        appendSwatch(sb, ACCENT);
        sb.append(I18n.t("Live TV")).append("      ");
        appendSwatch(sb, RADIO_COLOR);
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
        LinearLayout row = vbox();
        row.setPadding(dp(14), dp(10), dp(14), dp(10));
        row.setBackground(round(PANEL, 0, 0));
        LinearLayout line = new LinearLayout(this);
        TextView name = text(15, TEXT, true);
        name.setText(I18n.t("TV and radio"));
        line.addView(name, new LinearLayout.LayoutParams(0, WRAP, 1));
        TextView v = text(15, TEXT, true);
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
        int s = sb.length();
        sb.append(I18n.t("TV")).append(" ").append(String.valueOf(pTv)).append("%");
        sb.setSpan(new android.text.style.ForegroundColorSpan(ACCENT), s, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.append("   ·   ");
        s = sb.length();
        sb.append(I18n.t("Radio")).append(" ").append(String.valueOf(pRadio)).append("%");
        sb.setSpan(new android.text.style.ForegroundColorSpan(RADIO_COLOR), s, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        v.setText(sb);
        line.addView(v);
        row.addView(line);
        LinearLayout bar = new LinearLayout(this);
        bar.setClipToOutline(true);
        bar.setBackground(round(0x22FFFFFF, 0, 0));
        View a = new View(this);
        a.setBackgroundColor(ACCENT);
        View b = new View(this);
        b.setBackgroundColor(RADIO_COLOR);
        bar.addView(a, new LinearLayout.LayoutParams(0, MATCH, Math.max(pTv, 0)));
        bar.addView(b, new LinearLayout.LayoutParams(0, MATCH, Math.max(pRadio, 0)));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(MATCH, dp(8));
        blp.topMargin = dp(8);
        row.addView(bar, blp);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.bottomMargin = dp(4);
        statsCol.addView(row, lp);
    }

    /** "🇺🇸  United States", or "" when the country isn't known. */
    private static String place(String code) {
        return code != null && code.length() == 2 ? Util.flag(code) + "  " + I18n.country(code, I18n.countryEnglish(code)) : "";
    }

    /** Ranked channel or station rows; OK plays one (and ↑ ↓ in full screen go through the list). */
    private void statsTopList(List<Stats.Entry> top, boolean yearOnly, int year) {
        if (top.isEmpty()) {
            statsRow(I18n.t("Nothing yet"), null, "", 0, null);
            return;
        }
        List<Channel> playable = new ArrayList<>();
        for (Stats.Entry en : top) {
            Channel c = statsChannel(en);
            if (c != null) playable.add(c);
        }
        long first = yearOnly ? top.get(0).yearMs(year) : top.get(0).ms;
        for (int i = 0; i < top.size(); i++) {
            Stats.Entry en = top.get(i);
            long ms = yearOnly ? en.yearMs(year) : en.ms;
            Channel c = statsChannel(en);
            int idx = c == null ? -1 : indexOfKey(playable, c.key());
            statsRow((i + 1) + ".  " + en.name, place(en.country), duration(ms), (float) ms / Math.max(1, first),
                    idx < 0 ? null : () -> playFromStats(playable, idx));
        }
    }

    /**
     * The channel for a stats entry. Entries recorded before Stats kept the channel itself are looked up
     * in the TV list, Recent, Favorites and your own channels.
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
        sources.add(favorites.list(en.radio));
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

    private void playFromStats(List<Channel> list, int index) {
        statsOverlay.setVisibility(View.GONE);
        statsRecap = false;
        play(list, index, true);
    }

    private void statsTitle(String title, String subtitle) {
        TextView t = text(24, TEXT, true);
        t.setText(title);
        statsCol.addView(t);
        TextView sub = text(14, MUTED, false);
        sub.setText(bigArrows(subtitle));
        sub.setPadding(0, dp(4), 0, dp(4));
        sub.setLineSpacing(dp(2), 1f);
        statsCol.addView(sub);
    }

    private static int year() {
        return java.util.Calendar.getInstance().get(java.util.Calendar.YEAR);
    }

    private void showStats() {
        if (fullscreen) return;
        recordPlayTime(); // include what's playing right now
        statsRecap = false;
        statsCol.removeAllViews();
        statsActions.clear();
        lastStatsRow = null;
        statsTitle("📊  " + I18n.t("Stats"), I18n.t("Time spent watching and listening on this TV  ·  BACK to close")
                + "  ·  " + I18n.t("↑ ↓  scroll") + "\n" + I18n.t("OK on a channel or station plays it"));
        int y = year();
        statsRow("✨  " + I18n.f("Your %d in WorldTV", y), I18n.t("Time, busiest month, favorites and more"), "›", 0,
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

        for (boolean radio : new boolean[]{false, true}) {
            statsHeader(radio ? "Radio" : "Live TV");
            statsRow(I18n.t(radio ? "Listened in total" : "Watched in total"), null, duration(stats.total(radio)), 0, null);
            statsRow(I18n.t("Last 7 days"), null, duration(stats.lastDays(7, radio)), 0, null);
            statsRow(I18n.t(radio ? "Stations listened to" : "Channels watched"), null,
                    String.valueOf(stats.count(radio)), 0, null);
            statsHeader(radio ? "Most played stations" : "Most watched channels");
            statsTopList(stats.top(radio, 5), false, 0);
        }

        List<Map.Entry<String, Long>> explored = stats.countriesBy(0, 0);
        if (!explored.isEmpty()) {
            statsHeader("Top countries");
            statsRow("🌍  " + I18n.t("Countries explored"), I18n.t("OK to see them on the globe"),
                    String.valueOf(explored.size()), 0, this::showExploredGlobe);
            List<Map.Entry<String, Long>> top = explored.size() > 5 ? explored.subList(0, 5) : explored;
            for (Map.Entry<String, Long> c : top) {
                statsRow(place(c.getKey()), null, duration(c.getValue()), (float) c.getValue() / top.get(0).getValue(), null);
            }
        }

        List<Stats.Entry> failing = stats.failing(5);
        if (!failing.isEmpty()) {
            statsHeader("Streams that failed most");
            List<Channel> playable = new ArrayList<>();
            for (Stats.Entry en : failing) {
                Channel c = statsChannel(en);
                if (c != null) playable.add(c);
            }
            for (Stats.Entry en : failing) {
                Channel c = statsChannel(en);
                int idx = c == null ? -1 : indexOfKey(playable, c.key());
                String where = place(en.country);
                String tries = I18n.f("Failed %d of %d tries", en.fails, Math.max(en.tries, en.fails));
                statsRow((en.radio ? "📻  " : "📺  ") + en.name, where.isEmpty() ? tries : where + "  ·  " + tries,
                        "", 0, idx < 0 ? null : () -> playFromStats(playable, idx));
            }
        }

        TextView note = text(13, 0xFF5B6573, false);
        note.setPadding(dp(4), dp(20), 0, 0);
        note.setText(I18n.t("Stats are kept only on this TV."));
        statsCol.addView(note);
        statsOverlay.setVisibility(View.VISIBLE);
        statsScroll.scrollTo(0, 0);
        statsScroll.requestFocus();
    }

    /** The yearly recap: time, days, streak, month by month, busiest month and day, favourites. */
    private void showRecap() {
        statsRecap = true;
        statsCol.removeAllViews();
        statsActions.clear();
        lastStatsRow = null;
        int y = year();
        statsTitle("✨  " + I18n.f("Your %d in WorldTV", y), I18n.t("BACK to return to Stats") + "  ·  "
                + I18n.t("↑ ↓  scroll") + "\n" + I18n.t("OK on a channel or station plays it"));
        long tv = stats.yearTotal(y, false), radio = stats.yearTotal(y, true);
        statsRow(I18n.t("Time tuned in"), null, duration(tv + radio), 0, null);
        statsSplit(tv, radio);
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
            statsRow(I18n.t("Busiest month"), name.substring(0, 1).toUpperCase(I18n.locale()) + name.substring(1),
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
        statsTopList(stats.topForYear(false, y, 5), true, y);
        statsHeader("Most played stations");
        statsTopList(stats.topForYear(true, y, 5), true, y);

        TextView note = text(13, 0xFF5B6573, false);
        note.setPadding(dp(4), dp(20), 0, 0);
        note.setText(I18n.t("Stats are kept only on this TV."));
        statsCol.addView(note);
        statsScroll.scrollTo(0, 0);
        statsScroll.requestFocus();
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
        int bottom = top + statsScroll.getHeight() - statsScroll.getPaddingTop() - statsScroll.getPaddingBottom();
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
            if (onRow) {
                statsScroll.requestFocus();
                statsLeaveDir = dir;
            }
            statsScroll.smoothScrollBy(0, dir * step);
        }
    }

    private void hideStats() {
        statsOverlay.setVisibility(View.GONE);
        statsRecap = false;
        focusLeft();
    }

    /** Opens the globe from Stats, with every country you've tuned in to highlighted. */
    private void showExploredGlobe() {
        java.util.Set<String> codes = new java.util.HashSet<>();
        List<Map.Entry<String, Long>> list = stats.countriesBy(statsRecap ? year() : 0, 0);
        for (Map.Entry<String, Long> c : list) {
            String code = c.getKey().toUpperCase(Locale.ROOT);
            codes.add(code.equals("UK") ? "GB" : code);
        }
        if (codes.isEmpty()) return;
        globeFromStats = true;
        globe.setHighlighted(codes);
        globeHeading.setText(I18n.upper("Countries you've tuned in to") + "  ·  " + codes.size());
        statsOverlay.setVisibility(View.GONE);
        String first = list.get(0).getKey().toUpperCase(Locale.ROOT);
        showGlobe(first.equals("UK") ? "GB" : first);
        if (!globeShowing()) leaveExploredGlobe(true); // the lists haven't loaded yet
    }

    /** Clears the Stats highlight from the globe; back to Stats unless a country was opened. */
    private void leaveExploredGlobe(boolean backToStats) {
        globeFromStats = false;
        globe.setHighlighted(null);
        globeHeading.setText(I18n.upper("Pick a country"));
        if (backToStats) {
            statsOverlay.setVisibility(View.VISIBLE);
            if (lastStatsRow != null && statsActions.contains(lastStatsRow)) lastStatsRow.requestFocus();
            else statsScroll.requestFocus();
        }
    }

    private boolean settingsShowing() {
        return settingsOverlay != null && settingsOverlay.getVisibility() == View.VISIBLE;
    }

    private void showSettings() {
        if (fullscreen) return;
        for (Runnable r : settingsRefreshers) r.run();
        settingsOverlay.setVisibility(View.VISIBLE);
        settingsScroll.scrollTo(0, 0);
        for (int i = 0; i < settingsRows.getChildCount(); i++) {
            View v = settingsRows.getChildAt(i);
            if (v.isFocusable()) {
                v.requestFocus();
                break;
            }
        }
    }

    private void hideSettings() {
        settingsOverlay.setVisibility(View.GONE);
        focusLeft();
    }

    private void buildGlobe() {
        globeOverlay = new FrameLayout(this);
        globeOverlay.setVisibility(View.GONE);
        globe = new GlobeView(this);
        globeOverlay.addView(globe, new FrameLayout.LayoutParams(MATCH, MATCH));
        LinearLayout info = vbox();
        info.setPadding(dp(16), dp(12), dp(18), dp(13));
        info.setBackground(round(0xD90D1117, 0x333B82F6, dp(1)));
        TextView heading = text(10, MUTED, true);
        globeHeading = heading;
        heading.setLetterSpacing(0.1f);
        heading.setText(I18n.upper("Pick a country"));
        globeName = text(19, TEXT, true);
        globeName.setPadding(0, dp(3), 0, dp(1));
        globeName.setMaxWidth(dp(240));
        globeMeta = text(12, MUTED, false);
        TextView keys = text(10, MUTED, false);
        keys.setPadding(0, dp(9), 0, 0);
        keys.setLineSpacing(dp(2), 1f);
        keys.setText(I18n.t("◀ ▲ ▼ ▶  next country") + "\n" + I18n.t("OK  open   ·   BACK  close"));
        info.addView(heading);
        info.addView(globeName);
        info.addView(globeMeta);
        info.addView(keys);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP | Gravity.START);
        ilp.setMargins(dp(20), dp(18), dp(20), dp(18));
        globeOverlay.addView(info, ilp);
        globe.setListener(c -> {
            Group g = c.group;
            globeName.setText(g != null ? g.label : c.name);
            globeMeta.setText(g != null && g.count > 0 ? I18n.count(g.count, radioMode) : "");
        });
        root.addView(globeOverlay, new FrameLayout.LayoutParams(MATCH, MATCH));
    }

    private boolean globeShowing() {
        return globeOverlay != null && globeOverlay.getVisibility() == View.VISIBLE;
    }

    /** Opens the globe on the current country (or this TV's country), for whichever mode is active. */
    private void showGlobe() {
        showGlobe(null);
    }

    private void showGlobe(String startCode) {
        if (fullscreen) return;
        try {
            globe.load();
        } catch (Exception e) {
            toast(I18n.t("Couldn't load the map"));
            return;
        }
        Map<String, Group> byCode = new HashMap<>();
        for (Group g : groups) {
            if (g.type != Group.COUNTRY) continue;
            byCode.put(g.id.equalsIgnoreCase("UK") ? "GB" : g.id.toUpperCase(Locale.ROOT), g);
        }
        globe.setGroups(byCode);
        if (!globe.hasAnyCountry()) {
            toast(I18n.t(radioMode ? "The station list is still loading" : "The channel list is still loading"));
            return;
        }
        focusChannelsWhenLoaded = false;
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(searchBox.getWindowToken(), 0);
        String start = startCode != null ? startCode
                : currentGroup != null && currentGroup.type == Group.COUNTRY ? currentGroup.id : deviceCountry();
        if (start.equalsIgnoreCase("UK")) start = "GB";
        globeOverlay.setVisibility(View.VISIBLE);
        globe.requestFocus();
        globe.selectCode(start.toUpperCase(Locale.ROOT), false);
    }

    private void hideGlobe() {
        globeOverlay.setVisibility(View.GONE);
        if (globeFromStats) leaveExploredGlobe(true);
        else focusLeft();
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private LinearLayout vbox() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private TextView text(float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private GradientDrawable round(int fill, int stroke, int strokeWidth) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(10));
        if (strokeWidth > 0) g.setStroke(strokeWidth, stroke);
        return g;
    }

    private TextView modeButton(String label) {
        TextView b = text(16, TEXT, true);
        b.setText(label);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(4), dp(10), dp(4), dp(10));
        b.setSingleLine(true);
        b.setFocusable(true);
        b.setClickable(true);
        stylePill(b);
        return b;
    }

    /**
     * The look shared by the mode buttons and category chips: the active one is solid blue,
     * focus is a white ring (on top of either), the rest are dim.
     */
    private void stylePill(TextView b) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_selected, android.R.attr.state_focused}, round(ACCENT, Color.WHITE, dp(3)));
        s.addState(new int[]{android.R.attr.state_selected}, round(ACCENT, 0, 0));
        s.addState(new int[]{android.R.attr.state_focused}, round(PANEL2, Color.WHITE, dp(3)));
        s.addState(new int[]{}, round(PANEL, 0, 0));
        b.setBackground(s);
        b.setTextColor(new ColorStateList(new int[][]{
                {android.R.attr.state_selected}, {android.R.attr.state_focused}, {}},
                new int[]{Color.WHITE, TEXT, MUTED}));
    }

    private ListView list() {
        ListView lv = new ListView(this);
        lv.setDivider(new ColorDrawable(Color.TRANSPARENT));
        lv.setDividerHeight(dp(3));
        // Only the list that has focus shows the bright ring, so there is never more than one focus mark.
        StateListDrawable sel = new StateListDrawable();
        sel.addState(new int[]{android.R.attr.state_focused}, round(0x403B82F6, ACCENT, dp(3)));
        sel.addState(new int[]{}, new ColorDrawable(Color.TRANSPARENT));
        lv.setSelector(sel);
        lv.setDrawSelectorOnTop(true);
        lv.setChoiceMode(ListView.CHOICE_MODE_SINGLE);
        lv.setCacheColorHint(Color.TRANSPARENT);
        lv.setItemsCanFocus(false);
        lv.setFocusable(true);
        lv.setVerticalScrollBarEnabled(false);
        lv.setPadding(dp(2), dp(2), dp(2), dp(2));
        lv.setClipToPadding(false);
        return lv;
    }

    private Drawable itemBackground() {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_activated}, round(PANEL2, 0, 0));
        s.addState(new int[]{}, new ColorDrawable(Color.TRANSPARENT));
        return s;
    }

    // ------------------------------------------------------------------ modes & groups

    private void switchMode(boolean toRadio) {
        if (toRadio == radioMode) {
            focusLeft();
            return;
        }
        radioMode = toRadio;
        prefs.edit().putBoolean("radioMode", radioMode).apply();
        showMode();
        showModeBanner();
    }

    private LinearLayout modeBanner;
    private TextView modeBannerTitle, modeBannerText;
    private final Runnable hideModeBanner = () -> modeBanner.animate().alpha(0f).setDuration(250)
            .withEndAction(() -> modeBanner.setVisibility(View.GONE)).start();

    private void buildModeBanner() {
        // A small pill near the bottom, like a toast: just the new mode, and what's still playing if anything.
        modeBanner = vbox();
        modeBanner.setGravity(Gravity.CENTER_HORIZONTAL);
        modeBanner.setPadding(dp(20), dp(9), dp(20), dp(10));
        modeBanner.setBackground(round(0xF2161B22, ACCENT, dp(1)));
        modeBannerTitle = text(17, TEXT, true);
        modeBannerTitle.setGravity(Gravity.CENTER);
        modeBannerText = text(12, MUTED, false);
        modeBannerText.setGravity(Gravity.CENTER);
        modeBannerText.setSingleLine(true);
        modeBannerText.setEllipsize(TextUtils.TruncateAt.END);
        modeBannerText.setMaxWidth(dp(360));
        modeBanner.addView(modeBannerTitle);
        modeBanner.addView(modeBannerText);
        modeBanner.setVisibility(View.GONE);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        blp.bottomMargin = dp(28);
        root.addView(modeBanner, blp);
    }

    /** Says plainly which mode is now on, and that the old channel keeps playing until a new one is picked. */
    private void showModeBanner() {
        modeBannerTitle.setText(radioMode ? "📻  " + I18n.t("Radio") : "📺  " + I18n.t("Live TV"));
        boolean otherPlaying = current != null && current.radio != radioMode;
        modeBannerText.setText(otherPlaying ? I18n.f("Still playing: %s", current.name) : "");
        modeBannerText.setVisibility(otherPlaying ? View.VISIBLE : View.GONE);
        ui.removeCallbacks(hideModeBanner);
        modeBanner.animate().cancel();
        modeBanner.setAlpha(0f);
        modeBanner.setVisibility(View.VISIBLE);
        modeBanner.animate().alpha(1f).setDuration(150).start();
        ui.postDelayed(hideModeBanner, 1800);
    }

    private void showMode() {
        modeTv.setSelected(!radioMode);
        modeRadio.setSelected(radioMode);
        currentGroup = null;
        searchBox.setText("");
        searchBox.setVisibility(View.GONE);
        if (radioMode) buildRadioGroups();
        else if (tv.data() != null && !tvRefreshPending) buildTvGroups();
        else {
            startTvLoad(tvRefreshPending);
            tvRefreshPending = false;
        }
    }

    private void startTvLoad(boolean force) {
        if (tvLoading) return;
        tvLoading = true;
        setGroups(new ArrayList<>(), null, false);
        loadToken++;
        setChannels(I18n.t("TV channels"), new ArrayList<>(),
                I18n.t("Loading the channel list…\nThe first launch takes a little longer."));
        runBg(() -> {
            String err = null;
            try {
                tv.load(getFilesDir(), force, msg -> ui.post(() -> {
                    if (!radioMode && tvLoading) emptyText.setText(msg);
                }));
            } catch (Exception e) {
                err = e.getMessage() != null ? e.getMessage() : e.toString();
            }
            final String error = err;
            ui.post(() -> {
                tvLoading = false;
                if (radioMode) return;
                buildTvGroups();
                if (error != null && tv.data() == null) {
                    loadToken++;
                    setChannels(I18n.t("TV channels"), new ArrayList<>(), I18n.t("Couldn't load the channel list.") + "\n" + error
                            + "\n\n" + I18n.t("Check the internet connection, then choose “Refresh channel list”."));
                }
            });
        });
    }

    private void buildTvGroups() {
        TvRepository.Data d = tv.data();
        List<Group> g = new ArrayList<>();
        g.add(new Group(Group.FAVORITES, "fav", "★  " + I18n.t("Favorites"), 0));
        if (settingInt("recentCount", 10) > 0) g.add(new Group(Group.RECENT, "recent", "🕘  " + I18n.t("Recent"), 0));
        g.add(new Group(Group.CUSTOM, "custom", "➕  " + I18n.t(radioMode ? "My stations" : "My channels"), 0));
        g.add(new Group(Group.SEARCH, "search", "🔍  " + I18n.t("Search"), 0));
        g.add(new Group(Group.GLOBE, "globe", "🌍  " + I18n.t("Globe"), 0));
        g.add(new Group(Group.RANDOM, "random", "🎲  " + I18n.t("Random channel"), 0));
        g.add(new Group(Group.STATS, "stats", "📊  " + I18n.t("Stats"), 0));
        g.add(new Group(Group.SETTINGS, "settings", "⚙  " + I18n.t("Settings"), 0));
        if (d != null) {
            g.add(Group.header(I18n.upper("TV channels by country")));
            g.addAll(d.countries);
            g.add(Group.header(I18n.upper("TV channels by category")));
            g.addAll(d.categories);
        }
        g.add(Group.header(" "));
        g.add(new Group(Group.REFRESH, "refresh", "↻  " + I18n.t("Refresh channel list"), 0));
        String country = deviceCountry();
        if (country.equals("GB")) country = "UK";
        setGroups(g, d != null ? country : null, d != null);
    }

    private void buildRadioGroups() {
        List<Group> countries = radio.cachedCountries();
        if (countries != null) {
            setRadioGroups(countries);
            return;
        }
        setGroups(new ArrayList<>(), null, false);
        loadToken++;
        setChannels(I18n.t("Radio"), new ArrayList<>(), I18n.t("Loading radio stations…"));
        runBg(() -> {
            List<Group> result;
            try {
                result = radio.countries();
            } catch (Exception e) {
                result = new ArrayList<>();
            }
            final List<Group> fr = result;
            ui.post(() -> {
                if (radioMode) setRadioGroups(fr);
            });
        });
    }

    private void setRadioGroups(List<Group> countries) {
        List<Group> g = new ArrayList<>();
        g.add(new Group(Group.FAVORITES, "fav", "★  " + I18n.t("Favorites"), 0));
        if (settingInt("recentCount", 10) > 0) g.add(new Group(Group.RECENT, "recent", "🕘  " + I18n.t("Recent"), 0));
        g.add(new Group(Group.CUSTOM, "custom", "➕  " + I18n.t(radioMode ? "My stations" : "My channels"), 0));
        g.add(new Group(Group.SEARCH, "search", "🔍  " + I18n.t("Search"), 0));
        g.add(new Group(Group.GLOBE, "globe", "🌍  " + I18n.t("Globe"), 0));
        g.add(new Group(Group.RANDOM, "random", "🎲  " + I18n.t("Random station"), 0));
        g.add(new Group(Group.POPULAR, "popular", "🔥  " + I18n.t("Popular worldwide"), 0));
        g.add(new Group(Group.STATS, "stats", "📊  " + I18n.t("Stats"), 0));
        g.add(new Group(Group.SETTINGS, "settings", "⚙  " + I18n.t("Settings"), 0));
        if (!countries.isEmpty()) {
            g.add(Group.header(I18n.upper("Radio stations by country")));
            g.addAll(countries);
        }
        g.add(Group.header(" "));
        g.add(new Group(Group.REFRESH, "refresh", "↻  " + I18n.t("Refresh stations"), 0));
        setGroups(g, countries.isEmpty() ? "popular" : deviceCountry(), true);
    }

    private String deviceCountry() {
        String c = getResources().getConfiguration().getLocales().get(0).getCountry();
        return c == null ? "" : c.toUpperCase(Locale.US);
    }

    /** Replaces the left menu and opens the preferred entry (a country code or special id). */
    private void setGroups(List<Group> list, String preferredId, boolean open) {
        groups = list;
        groupAdapter.notifyDataSetChanged();
        leftList.clearChoices();
        if (list.isEmpty()) return;
        if (!open) {
            if (!fullscreen) focusLeft();
            return;
        }
        int idx = -1;
        for (int i = 0; i < list.size(); i++) if (list.get(i).id.equals(preferredId)) { idx = i; break; }
        if (idx < 0) for (int i = 0; i < list.size(); i++) if (list.get(i).type == Group.COUNTRY) { idx = i; break; }
        if (idx < 0) idx = 0;
        leftList.setSelection(idx);
        openGroup(list.get(idx));
        if (!fullscreen) focusLeft();
        if (!resumedLast) {
            resumedLast = true;
            resumeLastChannel();
        }
    }

    private void openGroup(Group g) {
        currentGroup = g;
        if (g.type == Group.COUNTRY) {
            if (radioMode) lastRadioCountry = g.id;
            else lastTvCountry = g.id;
        }
        int pos = groups.indexOf(g);
        if (pos >= 0) leftList.setItemChecked(pos, true);
        // Hiding a focused view lets Android pick any focusable (often the 🔍 button), so hand focus over first.
        if (g.type != Group.SEARCH && searchBox.hasFocus()) focusLeft();
        searchBox.setVisibility(g.type == Group.SEARCH ? View.VISIBLE : View.GONE);
        final int token = ++loadToken;
        String nothingHere = I18n.t(radioMode ? "No stations here." : "No channels here.");
        switch (g.type) {
            case Group.CUSTOM: {
                List<Group> add = new ArrayList<>();
                add.add(new Group(Group.ADD_CUSTOM, "add", "＋  " + I18n.t(radioMode ? "Add a station" : "Add a channel"), 0));
                setResults("➕  " + I18n.t(radioMode ? "My stations" : "My channels"), add, customs.list(radioMode), "");
                break;
            }
            case Group.RECENT:
                setChannels("🕘  " + I18n.t("Recent"), recents.list(radioMode, settingInt("recentCount", 10)), I18n.t(radioMode
                        ? "Nothing here yet.\nStations you listen to show up here."
                        : "Nothing here yet.\nChannels you watch show up here."));
                break;
            case Group.FAVORITES:
                setChannels("★  " + I18n.t("Favorites"), favorites.list(radioMode), noFavorites());
                break;
            case Group.SEARCH:
                runSearch(searchBox.getText().toString());
                break;
            case Group.POPULAR:
                loadAsync(token, g.label, () -> radio.popular(), I18n.t("No stations found."));
                break;
            case Group.COUNTRY:
                if (radioMode) {
                    loadPaged(token, g.label, null, l -> radio.byCountry(g.id, l), I18n.t("No stations found."));
                } else {
                    TvRepository.Data d = tv.data();
                    setChannels(g.label, d != null ? d.byCountry.get(g.id) : null, nothingHere);
                }
                break;
            case Group.CATEGORY: {
                TvRepository.Data d = tv.data();
                setChannels(g.label, d != null ? d.byCategory.get(g.id) : null, nothingHere);
                break;
            }
            default:
                break;
        }
    }

    private boolean sortAz() {
        return "az".equals(setting("sortOrder", "popular"));
    }

    /** Saved lists (favorites, recent, your own) keep their own order; Sort lists applies to the rest. */
    private boolean sortableGroup() {
        return currentGroup == null || (currentGroup.type != Group.FAVORITES && currentGroup.type != Group.RECENT
                && currentGroup.type != Group.CUSTOM);
    }

    private void sortForDisplay(List<Channel> list) {
        String order = setting("sortOrder", "popular");
        if (order.equals("az")) {
            I18n.sortByName(list);
        } else if ((order.equals("mine") || !radioMode) && !stats.isEmpty()) {
            // What's been played most on this TV comes first; the stable sort keeps everything else in
            // its usual order (radio by listener clicks, TV A–Z). TV has no popularity data of its own,
            // so this is also what "most popular" means for TV.
            Collections.sort(list, (a, b) -> Long.compare(stats.msFor(b.key()), stats.msFor(a.key())));
        }
        // Otherwise radio keeps the directory's own order, which is by listener clicks.
    }

    private String noFavorites() {
        return I18n.t(radioMode ? "No favorites yet.\nHold OK on a station to add it here."
                : "No favorites yet.\nHold OK on a channel to add it here.");
    }

    private void loadAsync(int token, String title, Callable<List<Channel>> job, String emptyMessage) {
        loadAsync(token, title, null, job, emptyMessage);
    }

    /** @param countries country rows to show above the channels (search results), or null */
    private void loadAsync(int token, String title, List<Group> countries, Callable<List<Channel>> job, String emptyMessage) {
        setResults(title, countries, new ArrayList<>(), I18n.t("Loading…"));
        runBg(() -> {
            List<Channel> result;
            String err = null;
            try {
                result = job.call();
            } catch (Exception e) {
                result = new ArrayList<>();
                err = I18n.t("Couldn't load this list.\nCheck the internet connection and try again.");
            }
            final List<Channel> fr = result;
            final String fe = err;
            ui.post(() -> {
                if (token == loadToken) setResults(title, countries, fr, fe != null ? fe : emptyMessage);
            });
        });
    }

    private void runSearch(String query) {
        final int token = ++loadToken;
        final String q = query.trim();
        if (q.isEmpty()) {
            setChannels("🔍  " + I18n.t("Search"), new ArrayList<>(), I18n.t(radioMode
                    ? "Type a station or country name, then press Search."
                    : "Type part of a channel or country name."));
            return;
        }
        String title = "🔍  “" + q + "”";
        List<Group> countries = matchCountries(q);
        if (radioMode) {
            loadPaged(token, title, countries, l -> radio.search(q, l), I18n.f("No stations match “%s”.", q));
            return;
        }
        TvRepository.Data d = tv.data();
        List<Channel> out = new ArrayList<>();
        if (d != null) {
            String nq = norm(q);
            String[] names = searchNames(d);
            for (int i = 0; i < names.length; i++) {
                if (names[i].contains(nq)) {
                    out.add(d.all.get(i));
                }
            }
        }
        setResults(title, countries, out, I18n.f("No channels or countries match “%s”.", q));
    }

    /** Countries in the current menu whose name contains the query, or whose code equals it (e.g. "uk"). */
    private List<Group> matchCountries(String q) {
        String nq = norm(q);
        List<Group> out = new ArrayList<>();
        if (nq.isEmpty()) return out;
        for (Group g : groups) {
            if (g.type != Group.COUNTRY) continue;
            // The shown (possibly translated) name, the English name, or the code all match.
            if (norm(countryName(g)).contains(nq) || g.id.equalsIgnoreCase(q.trim())
                    || norm(I18n.aliases(g.id)).contains(nq)
                    || (!I18n.locale().getLanguage().equals("en") && norm(I18n.countryEnglish(g.id)).contains(nq))) {
                out.add(g);
            }
        }
        return out;
    }

    /** A country row's label without its leading flag, e.g. "🇩🇪  Germany" → "Germany". */
    private static String countryName(Group g) {
        int i = g.label.indexOf("  ");
        return i >= 0 ? g.label.substring(i + 2) : g.label;
    }

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private TvRepository.Data searchNamesFor;
    private String[] searchNames;

    /** Lower-cases and strips accents, so "cote" finds "Côte". */
    private static String norm(String s) {
        boolean ascii = true;
        for (int i = 0; i < s.length() && ascii; i++) ascii = s.charAt(i) < 128;
        if (ascii) return s.toLowerCase(Locale.ROOT);
        return MARKS.matcher(Normalizer.normalize(s, Normalizer.Form.NFD)).replaceAll("").toLowerCase(Locale.ROOT);
    }

    /** Normalized channel names, computed once per channel list rather than on every keystroke. */
    private String[] searchNames(TvRepository.Data d) {
        if (searchNamesFor != d || searchNames == null) {
            String[] n = new String[d.all.size()];
            for (int i = 0; i < n.length; i++) n[i] = norm(d.all.get(i).name);
            searchNames = n;
            searchNamesFor = d;
        }
        return searchNames;
    }

    private void setChannels(String title, List<Channel> list, String emptyMessage) {
        setResults(title, null, list, emptyMessage);
    }

    private void setResults(String title, List<Group> countries, List<Channel> list, String emptyMessage) {
        if (list != null && !radioMode && on("hideGeo", false)
                && (currentGroup == null || (currentGroup.type != Group.FAVORITES && currentGroup.type != Group.RECENT
                        && currentGroup.type != Group.CUSTOM))) {
            List<Channel> open = new ArrayList<>();
            for (Channel c : list) if (!c.allGeoBlocked()) open.add(c);
            list = open;
        }
        if (list != null && on("hideFailed", false)
                && (currentGroup == null || (currentGroup.type != Group.FAVORITES && currentGroup.type != Group.RECENT
                        && currentGroup.type != Group.CUSTOM))) {
            // Streams that didn't play the last time (within a week); your own lists always show everything.
            List<Channel> working = new ArrayList<>();
            for (Channel c : list) if (!stats.recentlyFailed(c.key()) || c == current) working.add(c);
            list = working;
        }
        if (list != null && sortableGroup()) {
            list = new ArrayList<>(list); // never reorder the repository's own list
            sortForDisplay(list);
        }
        shownCountries = countries != null ? countries : new ArrayList<>();
        shown = list != null ? list : new ArrayList<>();
        resultsTitle = title;
        loadingMore = false;
        filterKey = null;
        boolean countryView = countries == null && currentGroup != null && currentGroup.type == Group.COUNTRY;
        countryAll = countryView ? shown : null;
        buildChips();
        int nc = shownCountries.size();
        updateTitle();
        emptyText.setText(emptyMessage);
        channelAdapter.notifyDataSetChanged();
        channelList.clearChoices();
        int idx = indexOf(shown, current);
        if (idx >= 0) {
            channelList.setItemChecked(idx + nc, true);
            channelList.setSelection(idx + nc);
        } else {
            channelList.setSelection(0);
        }
        updateHints(getCurrentFocus());
        if (focusChannelsWhenLoaded && channelAdapter.getCount() > 0 && !fullscreen) {
            focusChannelsWhenLoaded = false;
            channelList.requestFocus();
        }
    }

    private void updateTitle() {
        int nc = shownCountries.size();
        String count = "";
        int realCountries = 0;
        for (Group g : shownCountries) if (g.type == Group.COUNTRY) realCountries++;
        if (realCountries > 0) count += realCountries == 1 ? I18n.t("1 country") : I18n.f("%d countries", realCountries);
        nc = realCountries;
        // Kept short so a long count never squeezes the title down to "…".
        if (!shown.isEmpty()) count += (count.isEmpty() ? "" : " · ") + shown.size();
        if (filterKey != null && countryAll != null) count = shown.size() + " of " + countryAll.size();
        if (loadingMore && !shown.isEmpty()) count += "  ·  " + I18n.t("loading more…");
        middleTitle.setText(resultsTitle);
        middleCount.setText(count);
    }

    /** A radio query that delivers its stations page by page. */
    private interface PagedJob {
        List<Channel> run(RadioRepository.PageListener listener) throws Exception;
    }

    /**
     * Like loadAsync, but shows the first page as soon as it arrives and appends the rest,
     * so a country with thousands of stations is browsable within a second or two.
     */
    private void loadPaged(int token, String title, List<Group> countries, PagedJob job, String emptyMessage) {
        setResults(title, countries, new ArrayList<>(), I18n.t("Loading…"));
        loadingMore = true;
        final boolean[] first = {true}; // touched only on the UI thread
        runBg(() -> {
            String err = null;
            try {
                job.run(added -> {
                    if (token != loadToken) return false; // user moved on; stop downloading
                    final List<Channel> page = new ArrayList<>(added);
                    ui.post(() -> {
                        if (token != loadToken) return;
                        if (first[0]) {
                            first[0] = false;
                            setResults(title, countries, page, emptyMessage);
                            loadingMore = true;
                            updateTitle();
                        } else if (!page.isEmpty()) {
                            int sel = channelList.getSelectedItemPosition() - shownCountries.size();
                            Channel keep = sel >= 0 && sel < shown.size() ? shown.get(sel) : null;
                            if (countryAll != null && countryAll != shown) {
                                countryAll.addAll(page);
                                for (Channel c : page) if (inCategory(c, filterKey)) shown.add(c);
                                if (sortAz()) I18n.sortByName(countryAll);
                            } else {
                                shown.addAll(page);
                            }
                            if (sortAz()) {
                                // A–Z: new pages slot in among the others; keep the highlighted station selected.
                                I18n.sortByName(shown);
                                int idx = keep != null ? shown.indexOf(keep) : -1;
                                if (idx >= 0) channelList.setSelection(idx + shownCountries.size());
                            }
                            if (countryAll != null && chipRow.getChildCount() > 0) {
                                ((TextView) chipRow.getChildAt(0)).setText(I18n.t("All") + "  " + countryAll.size());
                            }
                            channelAdapter.notifyDataSetChanged();
                            updateTitle();
                        }
                    });
                    return true;
                });
            } catch (Exception e) {
                err = I18n.t("Couldn't load this list.\nCheck the internet connection and try again.");
            }
            final String fe = err;
            ui.post(() -> {
                if (token != loadToken) return;
                if (first[0]) {
                    first[0] = false;
                    setResults(title, countries, new ArrayList<>(), fe != null ? fe : emptyMessage);
                } else {
                    loadingMore = false;
                    updateTitle();
                    buildChips(); // counts are final now that every page is in
                    if (fe != null) toast(I18n.t("Couldn't load the rest of this list"));
                }
            });
        });
    }

    // ------------------------------------------------------------------ category filter

    /** Category keys for a channel: iptv-org category ids for TV, genre tags for radio. */
    private List<String> categoryKeys(Channel c) {
        List<String> out = new ArrayList<>();
        if (c.radio) {
            // Radio tags are free-form ("ny", "new york", "top 40") so map them onto fixed genres.
            for (String t : c.allTags.split(",")) {
                t = t.trim();
                if (t.isEmpty()) continue;
                for (String[] g : RADIO_GENRES) {
                    for (int i = 2; i < g.length; i++) {
                        if (t.contains(g[i]) && !out.contains(g[0])) out.add(g[0]);
                    }
                }
            }
        } else {
            for (String id : c.categories) if (id != null && !id.isEmpty()) out.add(id);
        }
        if (out.isEmpty()) out.add("");
        return out;
    }

    /** Radio genre buckets: key, label, then tag fragments that belong to it. */
    private static final String[][] RADIO_GENRES = {
            {"news", "News", "news"},
            {"talk", "Talk", "talk", "podcast", "comedy"},
            {"sports", "Sports", "sport", "football", "soccer"},
            {"pop", "Pop", "pop"},
            {"hits", "Hits & top 40", "hits", "top 40", "top40", "chart", "contemporary"},
            {"rock", "Rock", "rock", "alternative", "indie", "grunge"},
            {"metal", "Metal", "metal"},
            {"country", "Country music", "country", "bluegrass", "americana"},
            {"oldies", "Oldies & classics", "oldies", "50s", "60s", "70s", "classic hits", "golden"},
            {"80s", "80s", "80s", "80er"},
            {"90s", "90s", "90s", "90er"},
            {"dance", "Dance & electronic", "dance", "electronic", "edm", "house", "techno", "trance", "dubstep", "electro"},
            {"hiphop", "Hip-hop & rap", "hip hop", "hiphop", "hip-hop", "rap"},
            {"rnb", "R&B & soul", "r&b", "rnb", "soul", "funk", "motown"},
            {"jazz", "Jazz", "jazz", "swing", "big band"},
            {"blues", "Blues", "blues"},
            {"classical", "Classical", "classical", "opera", "baroque", "symphon"},
            {"latin", "Latin", "latin", "salsa", "bachata", "reggaeton", "cumbia", "tejano", "mexican", "banda", "merengue"},
            {"reggae", "Reggae", "reggae", "dancehall", "ska"},
            {"christian", "Christian & gospel", "christian", "gospel", "worship", "catholic", "praise", "religio"},
            {"chill", "Chill & lounge", "chill", "lounge", "ambient", "relax", "easy listening", "smooth"},
            {"world", "World & folk", "world", "folk", "celtic", "african", "traditional"},
            {"kids", "Kids", "kids", "children"},
    };

    private boolean inCategory(Channel c, String key) {
        return key == null || categoryKeys(c).contains(key);
    }

    private String categoryLabel(String key) {
        if (key.isEmpty()) return I18n.t("Other");
        for (String[] g : RADIO_GENRES) if (radioMode && g[0].equals(key)) return I18n.t(g[1]);
        if (!radioMode) {
            TvRepository.Data d = tv.data();
            if (d != null) for (Group g : d.categories) if (g.id.equals(key)) return g.label;
        }
        return key.substring(0, 1).toUpperCase(Locale.ROOT) + key.substring(1);
    }

    /** Rebuilds the category chips for the current country, keeping focus on the same chip. */
    private void buildChips() {
        String focusedKey = null;
        boolean chipFocused = false;
        for (int i = 0; i < chipRow.getChildCount(); i++) {
            View v = chipRow.getChildAt(i);
            if (v.hasFocus()) {
                chipFocused = true;
                focusedKey = (String) v.getTag();
            }
        }
        chipRow.removeAllViews();
        if (countryAll == null || countryAll.isEmpty()) {
            chipScroll.setVisibility(View.GONE);
            return;
        }
        Map<String, Integer> counts = new HashMap<>();
        for (Channel c : countryAll) for (String k : categoryKeys(c)) counts.merge(k, 1, Integer::sum);
        List<Map.Entry<String, Integer>> cats = new ArrayList<>(counts.entrySet());
        // Alphabetical by name, with "Other" always last.
        Collections.sort(cats, (a, b) -> a.getKey().isEmpty() != b.getKey().isEmpty()
                ? (a.getKey().isEmpty() ? 1 : -1)
                : I18n.compare(categoryLabel(a.getKey()), categoryLabel(b.getKey())));
        if (radioMode) { // skip genres with only a couple of stations
            List<Map.Entry<String, Integer>> top = new ArrayList<>();
            for (Map.Entry<String, Integer> e : cats) {
                if (!e.getKey().isEmpty() && e.getValue() >= 3) top.add(e);
            }
            cats = top;
        }
        if (cats.size() < 2 && filterKey == null) { // nothing to choose between
            chipScroll.setVisibility(View.GONE);
            return;
        }
        chipRow.addView(chip(null, I18n.t("All") + "  " + countryAll.size()));
        for (Map.Entry<String, Integer> e : cats) chipRow.addView(chip(e.getKey(), categoryLabel(e.getKey()) + "  " + e.getValue()));
        chipScroll.setVisibility(View.VISIBLE);
        if (chipFocused) {
            for (int i = 0; i < chipRow.getChildCount(); i++) {
                Object tag = chipRow.getChildAt(i).getTag();
                if (tag == null ? focusedKey == null : tag.equals(focusedKey)) chipRow.getChildAt(i).requestFocus();
            }
        }
    }

    private TextView chip(String key, String label) {
        TextView b = text(14, TEXT, true);
        b.setText(label);
        b.setTag(key);
        b.setSingleLine(true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(14), dp(7), dp(14), dp(7));
        b.setFocusable(true);
        b.setClickable(true);
        stylePill(b);
        b.setSelected(key == null ? filterKey == null : key.equals(filterKey));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        lp.rightMargin = dp(8);
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> applyFilter(key));
        return b;
    }

    /** Narrows the country's list to one category (null shows everything). */
    private void applyFilter(String key) {
        if (countryAll == null) return;
        filterKey = key;
        if (key == null) {
            shown = countryAll;
        } else {
            List<Channel> f = new ArrayList<>();
            for (Channel c : countryAll) if (inCategory(c, key)) f.add(c);
            shown = f;
        }
        for (int i = 0; i < chipRow.getChildCount(); i++) {
            Object tag = chipRow.getChildAt(i).getTag();
            chipRow.getChildAt(i).setSelected(tag == null ? key == null : tag.equals(key));
        }
        channelAdapter.notifyDataSetChanged();
        channelList.clearChoices();
        int idx = indexOf(shown, current);
        if (idx >= 0) channelList.setItemChecked(idx, true);
        channelList.setSelection(Math.max(0, idx));
        updateTitle();
    }

    /** Jumps to Search from anywhere in the guide and opens the keyboard. */
    private void openSearch() {
        if (fullscreen) return;
        focusChannelsWhenLoaded = false;
        for (int i = 0; i < groups.size(); i++) {
            Group g = groups.get(i);
            if (g.type != Group.SEARCH) continue;
            leftList.setSelection(i);
            if (g != currentGroup) openGroup(g);
            else leftList.setItemChecked(i, true);
            focusSearchBox();
            return;
        }
    }

    private void focusSearchBox() {
        searchBox.requestFocus();
        // Select the previous query so typing starts a new search instead of appending to it.
        searchBox.selectAll();
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(searchBox, InputMethodManager.SHOW_IMPLICIT);
        // Fire TV ignores an implicit request made while focus is still moving; ask again explicitly
        // once the box has focus. Google TV's keyboard is already up by then, so this changes nothing there.
        ui.postDelayed(() -> {
            if (imm != null && searchBox.hasFocus()) imm.showSoftInput(searchBox, 0);
        }, 150);
        // The on-screen keyboard moves the cursor to the end when it attaches; select again after.
        ui.postDelayed(() -> { if (searchBox.hasFocus()) searchBox.selectAll(); }, 250);
    }

    /** Opens a country picked from search results, as if it had been chosen in the left menu. */
    private void openCountry(Group g) {
        int idx = groups.indexOf(g);
        if (idx < 0) return; // menu was rebuilt since the search ran
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(searchBox.getWindowToken(), 0);
        leftList.setSelection(idx);
        focusChannelsWhenLoaded = true; // radio countries load in the background
        openGroup(g);
        if (!shown.isEmpty()) {
            focusChannelsWhenLoaded = false;
            channelList.requestFocus();
            channelList.setSelection(Math.max(0, indexOf(shown, current)));
            // The keyboard closing can shuffle focus after this returns; claim it again once settled.
            final Group opened = g;
            channelList.postDelayed(() -> {
                if (currentGroup == opened && !fullscreen && !shown.isEmpty() && !channelList.hasFocus()) {
                    channelList.requestFocus();
                }
            }, 300);
        } else {
            focusLeft(); // stays here until the station list arrives
        }
    }

    private static int indexOf(List<Channel> list, Channel c) {
        if (c == null || list == null) return -1;
        String key = c.key();
        for (int i = 0; i < list.size(); i++) if (list.get(i).key().equals(key)) return i;
        return -1;
    }

    /** Set by "Refresh lists now" in radio mode: the TV list downloads afresh on the next switch to TV. */
    private boolean tvRefreshPending;

    /** Settings, Refresh lists now: fresh TV and radio lists, ignoring the refresh interval. */
    private void refreshAllNow() {
        radio.clear();
        if (radioMode) tvRefreshPending = true;
        refresh();
    }

    private void refresh() {
        if (radioMode) {
            radio.clear();
            buildRadioGroups();
        } else {
            startTvLoad(true);
        }
    }

    /** The last country opened in each mode, for random picks limited to "the country you're on". */
    private String lastTvCountry, lastRadioCountry;

    /** Random picks so far for the current Random channel / station press; -1 when not picking. */
    private int randomAttempts = -1;
    private boolean pickingRandom;
    private static final int RANDOM_MAX_ATTEMPTS = 25;

    /** A random index, skipping streams that recently failed (and region-locked ones when those are hidden). */
    private int randomPick(List<Channel> l) {
        int pick = random.nextInt(l.size());
        for (int tries = 0; tries < 50 && (stats.recentlyFailed(l.get(pick).key())
                || (on("hideGeo", false) && l.get(pick).allGeoBlocked())); tries++) {
            pick = random.nextInt(l.size());
        }
        return pick;
    }

    private void playRandomPick(List<Channel> l) {
        pickingRandom = true;
        play(l, randomPick(l), true);
        pickingRandom = false;
    }

    /** Random channel / station: keeps picking another one until a stream actually plays. */
    private void playRandom() {
        randomAttempts = 0;
        playRandomNext();
    }

    private void playRandomNext() {
        boolean oneCountry = setting("randomFrom", "all").equals("country");
        if (radioMode) {
            String country = lastRadioCountry != null ? lastRadioCountry : deviceCountry();
            runBg(() -> {
                try {
                    List<Channel> fromCountry = oneCountry ? radio.byCountry(country, added -> true) : null;
                    List<Channel> l = fromCountry != null && !fromCountry.isEmpty() ? fromCountry : radio.popular();
                    ui.post(() -> {
                        if (!l.isEmpty()) playRandomPick(l);
                    });
                } catch (Exception e) {
                    ui.post(() -> toast(I18n.t("Couldn't reach the radio directory")));
                }
            });
            return;
        }
        TvRepository.Data d = tv.data();
        if (d == null || d.all.isEmpty()) {
            toast(I18n.t("The channel list is still loading"));
            return;
        }
        List<Channel> pool = d.all;
        if (oneCountry) {
            List<Channel> c = d.byCountry.get(lastTvCountry != null ? lastTvCountry : deviceCountry());
            if (c != null && !c.isEmpty()) pool = c;
        }
        playRandomPick(pool);
    }

    private void resumeLastChannel() {
        String json = prefs.getString("last", null);
        if (json == null || !on("resume", true)) return;
        boolean full = on("startFull", false) && !reopeningSettings;
        try {
            Channel c = Channel.fromJson(new JSONObject(json));
            if (c.radio != radioMode || c.sources.isEmpty()) return;
            int idx = indexOf(shown, c);
            if (idx >= 0) play(shown, idx, full);
            else play(Collections.singletonList(c), 0, full);
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------------ favorites

    private void toggleFavorite(Channel c) {
        boolean added = favorites.toggle(c);
        toast(added ? "★  " + I18n.t("Added to favorites") : I18n.t("Removed from favorites"));
        if (currentGroup != null && currentGroup.type == Group.FAVORITES && !fullscreen) {
            int sel = channelList.getSelectedItemPosition();
            setChannels("★  " + I18n.t("Favorites"), favorites.list(radioMode), noFavorites());
            if (sel >= 0 && !shown.isEmpty()) channelList.setSelection(Math.min(sel, shown.size() - 1));
            // Removing the last favorite empties the list, which can't hold focus; go back to the menu.
            if (shown.isEmpty()) focusLeft();
        } else {
            channelAdapter.notifyDataSetChanged();
        }
        if (fullscreen) showInfo();
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    // ------------------------------------------------------------------ playback

    private void initPlayer() {
        player = new ExoPlayer.Builder(this).build();
        player.setVideoSurfaceView(surface);
        applyVolume();
        applyCaptions();
        player.addListener(new Player.Listener() {
            @Override
            public void onCues(CueGroup cueGroup) {
                StringBuilder sb = new StringBuilder();
                for (Cue c : cueGroup.cues) {
                    if (c.text == null) continue;
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(c.text);
                }
                boolean show = captionsOn() && sb.length() > 0;
                captionView.setText(sb);
                captionView.setVisibility(show ? View.VISIBLE : View.GONE);
            }

            @Override
            public void onTracksChanged(Tracks tracks) {
                // If captions are wanted and the stream has a caption track the player didn't pick on its
                // own (e.g. no language match), pick the first one.
                if (!captionsOn()) return;
                Tracks.Group first = null;
                for (Tracks.Group g : tracks.getGroups()) {
                    if (g.getType() != C.TRACK_TYPE_TEXT) continue;
                    if (g.isSelected()) return;
                    if (first == null && g.isTrackSupported(0)) first = g;
                }
                if (first != null) {
                    player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                            .setOverrideForType(new TrackSelectionOverride(first.getMediaTrackGroup(), 0)).build());
                }
            }

            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_BUFFERING) {
                    spinner.setVisibility(View.VISIBLE);
                    ui.removeCallbacks(stallCheck);
                    ui.postDelayed(stallCheck, settingInt("stallSecs", 25) * 1000L);
                } else if (state == Player.STATE_READY) {
                    if (!recorded && current != null) {
                        recorded = true;
                        stats.worked(current);
                        randomAttempts = -1;
                        int limit = settingInt("recentCount", 10);
                        // Only channels that actually played; the open Recent list isn't reshuffled under you.
                        if (limit > 0) recents.add(current);
                    }
                    spinner.setVisibility(View.GONE);
                    ui.removeCallbacks(stallCheck);
                    failed = false;
                    status(null);
                } else if (state == Player.STATE_ENDED) {
                    ui.removeCallbacks(stallCheck);
                    if (current != null) failover();
                } else {
                    spinner.setVisibility(View.GONE);
                }
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                failover();
            }

            @Override
            public void onVideoSizeChanged(VideoSize size) {
                videoW = size.width;
                videoH = size.height;
                videoPar = size.pixelWidthHeightRatio > 0 ? size.pixelWidthHeightRatio : 1f;
                fitVideo();
                if (size.width > 0) audioLogo.setVisibility(View.GONE);
            }

            @Override
            public void onRenderedFirstFrame() {
                videoCover.setVisibility(View.GONE);
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                recordPlayTime();
                if (isPlaying) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            }
        });
    }

    private void onChannelClicked(int position) {
        if (position < 0 || position >= shown.size()) return;
        Channel c = shown.get(position);
        if (current != null && c.key().equals(current.key())) {
            playlist = shown;
            playIndex = position;
            if (failed) retry();
            else enterFullscreen();
        } else {
            play(shown, position, false);
        }
    }

    private void play(List<Channel> list, int index, boolean goFullscreen) {
        if (list == null || index < 0 || index >= list.size()) return;
        playlist = list;
        playIndex = index;
        recordPlayTime(); // close out the time for the channel being left
        current = list.get(index);
        stats.tried(current);
        if (!pickingRandom) randomAttempts = -1;
        recorded = false;
        sourceIndex = 0;
        failed = false;
        status(null);
        startSource();
        updateNowPlaying();
        updateHints(getCurrentFocus());
        if (list == shown) channelList.setItemChecked(index + shownCountries.size(), true);
        channelAdapter.notifyDataSetChanged();
        try {
            prefs.edit().putString("last", current.toJson().toString()).apply();
        } catch (Exception ignored) {
        }
        if (goFullscreen && !fullscreen) enterFullscreen();
        else if (fullscreen) showInfo();
    }

    private void retry() {
        failed = false;
        sourceIndex = 0;
        status(null);
        startSource();
        updateNowPlaying();
    }

    private void startSource() {
        if (current == null || current.sources.isEmpty()) return;
        Channel.Source s = current.sources.get(Math.min(sourceIndex, current.sources.size() - 1));
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent(s.userAgent != null ? s.userAgent : PLAYER_UA)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(12000)
                .setReadTimeoutMs(20000);
        if (s.referrer != null) {
            Map<String, String> headers = new HashMap<>();
            headers.put("Referer", s.referrer);
            http.setDefaultRequestProperties(headers);
        }
        MediaItem.Builder item = new MediaItem.Builder().setUri(s.url);
        String u = s.url.toLowerCase(Locale.US);
        if (u.contains(".m3u8")) item.setMimeType(MimeTypes.APPLICATION_M3U8);
        else if (u.contains(".mpd")) item.setMimeType(MimeTypes.APPLICATION_MPD);
        MediaSource source = new DefaultMediaSourceFactory(http).createMediaSource(item.build());

        videoW = videoH = 0;
        fitVideo();
        videoCover.setVisibility(View.VISIBLE);
        captionView.setText("");
        captionView.setVisibility(View.GONE);
        if (current.logo != null) {
            audioLogo.setVisibility(View.VISIBLE);
            images.load(current.logo, audioLogo, 400);
        } else {
            audioLogo.setImageDrawable(null);
            audioLogo.setVisibility(View.GONE);
        }
        spinner.setVisibility(View.VISIBLE);
        player.setMediaSource(source);
        player.prepare();
        player.setPlayWhenReady(true);
        ui.removeCallbacks(stallCheck);
        ui.postDelayed(stallCheck, settingInt("stallSecs", 25) * 1000L);
    }

    /** Tries the channel's next stream URL; gives up with a message when none are left. */
    private void failover() {
        ui.removeCallbacks(stallCheck);
        if (current == null || failed) return;
        if (sourceIndex + 1 < current.sources.size()) {
            sourceIndex++;
            status(I18n.f("Trying backup stream %d of %d…", sourceIndex + 1, current.sources.size()));
            startSource();
            updateNowPlaying();
            return;
        }
        failed = true;
        stats.failed(current);
        stats.save();
        if (randomAttempts >= 0 && randomAttempts < RANDOM_MAX_ATTEMPTS) {
            randomAttempts++;
            player.stop();
            status(I18n.t(current.radio ? "That station isn't working. Trying another…" : "That channel isn't working. Trying another…"));
            ui.postDelayed(() -> { if (randomAttempts >= 0) playRandomNext(); }, 600);
            return;
        }
        randomAttempts = -1;
        player.stop();
        spinner.setVisibility(View.GONE);
        status(I18n.t(current.radio ? "This station isn't working right now.\nIt may be offline or blocked in your region."
                : "This channel isn't working right now.\nIt may be offline or blocked in your region.")
                + (fullscreen ? "\n\n" + I18n.t("Press ↑ or ↓ for another one.") : ""));
    }

    private void zap(int delta) {
        if (playlist == null || playlist.isEmpty()) return;
        int n = playlist.size();
        int i = ((playIndex + delta) % n + n) % n;
        play(playlist, i, false);
    }

    private void togglePause(int keyCode) {
        boolean playing = player.isPlaying();
        if (keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE || (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE && playing)) {
            if (playing) {
                ui.removeCallbacks(stallCheck);
                player.stop();
                status(I18n.t("Paused  ·  press ▶ to resume"));
            }
        } else if (!playing) {
            retry();
        }
    }

    private void status(String message) {
        if (message == null) {
            statusText.setVisibility(View.GONE);
        } else {
            statusText.setText(message);
            statusText.setVisibility(View.VISIBLE);
        }
    }

    private void updateNowPlaying() {
        if (current == null) return;
        nowName.setText(current.name);
        String meta = current.meta();
        if (current.sources.size() > 1) {
            meta += (meta.isEmpty() ? "" : "\n") + I18n.f("Stream %d of %d", sourceIndex + 1, current.sources.size());
        }
        nowMeta.setText(meta);
    }

    // ------------------------------------------------------------------ layout of the player

    private void layoutPlayer() {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) playerBox.getLayoutParams();
        int w, h, x, y;
        if (fullscreen) {
            w = MATCH;
            h = MATCH;
            x = 0;
            y = 0;
        } else {
            int[] a = new int[2], b = new int[2];
            previewSlot.getLocationInWindow(a);
            root.getLocationInWindow(b);
            w = Math.max(1, previewSlot.getWidth());
            h = Math.max(1, previewSlot.getHeight());
            x = a[0] - b[0];
            y = a[1] - b[1];
        }
        if (lp.width != w || lp.height != h || lp.leftMargin != x || lp.topMargin != y) {
            lp.width = w;
            lp.height = h;
            lp.leftMargin = x;
            lp.topMargin = y;
            lp.gravity = Gravity.TOP | Gravity.START;
            playerBox.setLayoutParams(lp);
        }
    }

    private void fitVideo() {
        int cw = playerBox.getWidth(), ch = playerBox.getHeight();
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
        FrameLayout.LayoutParams sp = (FrameLayout.LayoutParams) surface.getLayoutParams();
        if (sp.width != w || sp.height != h) {
            sp.width = w;
            sp.height = h;
            sp.gravity = Gravity.CENTER;
            surface.setLayoutParams(sp);
        }
        int logo = Math.max(dp(40), Math.round(Math.min(cw, ch) * 0.45f));
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) audioLogo.getLayoutParams();
        if (lp.width != logo) {
            lp.width = logo;
            lp.height = logo;
            audioLogo.setLayoutParams(lp);
        }
    }

    private void enterFullscreen() {
        if (current == null) return;
        fullscreen = true;
        applyVolume();
        captionView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        browse.setVisibility(View.INVISIBLE);
        layoutPlayer();
        playerBox.setFocusable(true);
        playerBox.requestFocus();
        if (failed) status(statusText.getText() + "\n\n" + I18n.t("Press ↑ or ↓ for another one."));
        showInfo();
    }

    private void exitFullscreen() {
        fullscreen = false;
        applyVolume();
        captionView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        ui.removeCallbacks(hideInfo);
        setInfoVisible(false);
        browse.setVisibility(View.VISIBLE);
        layoutPlayer();
        if (playlist == shown && playIndex >= 0 && playIndex < shown.size()) {
            channelList.setItemChecked(playIndex + shownCountries.size(), true);
            channelList.setSelection(playIndex + shownCountries.size());
        }
        if (channelAdapter.getCount() > 0) channelList.requestFocus();
        else focusLeft();
        playerBox.setFocusable(false);
    }

    /** Shows or hides the full-screen info bar, lifting the captions above it while it is up. */
    private void setInfoVisible(boolean show) {
        infoBar.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) infoBar.post(() -> captionView.setTranslationY(-infoBar.getHeight()));
        else captionView.setTranslationY(0);
    }

    private void showInfo() {
        if (current == null) return;
        String number = playlist != null && playlist.size() > 1 ? (playIndex + 1) + "    " : "";
        infoName.setText(number + current.name + (favorites.contains(current.key()) ? "   ★" : ""));
        infoMeta.setText(current.meta());
        infoHint.setText(bigArrows(I18n.t(current.radio ? "↑ ↓  change station" : "↑ ↓  change channel")
                + "      " + I18n.t("Hold OK  favorite") + "      " + I18n.t("←  menu") + "      " + I18n.t("BACK  guide")));
        setInfoVisible(true);
        ui.removeCallbacks(hideInfo);
        ui.postDelayed(hideInfo, settingInt("infoSecs", 5) * 1000L);
    }

    private void toggleInfo() {
        if (infoBar.getVisibility() == View.VISIBLE) {
            ui.removeCallbacks(hideInfo);
            setInfoVisible(false);
        } else {
            showInfo();
        }
    }

    // ------------------------------------------------------------------ remote control

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        boolean up = e.getAction() == KeyEvent.ACTION_UP;

        if (k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || k == KeyEvent.KEYCODE_MEDIA_PLAY || k == KeyEvent.KEYCODE_MEDIA_PAUSE) {
            if (down && e.getRepeatCount() == 0 && current != null) togglePause(k);
            return true;
        }
        if ((k == KeyEvent.KEYCODE_CHANNEL_UP || k == KeyEvent.KEYCODE_CHANNEL_DOWN) && current != null) {
            if (down) zap(k == KeyEvent.KEYCODE_CHANNEL_UP ? 1 : -1);
            return true;
        }

        if (globeShowing()) {
            switch (k) {
                case KeyEvent.KEYCODE_DPAD_UP:
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                case KeyEvent.KEYCODE_DPAD_DOWN:
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    if (down) {
                        int dir = k == KeyEvent.KEYCODE_DPAD_UP ? 0 : k == KeyEvent.KEYCODE_DPAD_RIGHT ? 1
                                : k == KeyEvent.KEYCODE_DPAD_DOWN ? 2 : 3;
                        globe.move(dir);
                    }
                    return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_NUMPAD_ENTER:
                    if (up) {
                        GlobeView.Country c = globe.selected();
                        if (c != null && c.group != null) {
                            if (globeFromStats) leaveExploredGlobe(false);
                            hideGlobe();
                            openCountry(c.group);
                        }
                    }
                    return true;
                case KeyEvent.KEYCODE_BACK:
                case KeyEvent.KEYCODE_ESCAPE:
                    if (up) hideGlobe();
                    return true;
                default:
                    return super.dispatchKeyEvent(e);
            }
        }

        if (settingsShowing()) {
            if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
                if (up) hideSettings();
                return true;
            }
            // ↑ / ↓ past the first or last row would land on the guide hidden behind the page.
            // (← / → belong to the rows, which change their value.)
            if ((k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) && leavesPage(settingsOverlay, k)) return true;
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
                        if (f == addName) focusField(addLink);
                        else if (f == addLink) addSaveButton.requestFocus();
                    }
                    return true;
                case KeyEvent.KEYCODE_DPAD_UP:
                    if (down) {
                        if (onButton) focusField(addLink);
                        else if (f == addLink) focusField(addName);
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
                    return true;
                default:
                    return super.dispatchKeyEvent(e);
            }
        }
        if (statsShowing()) {
            if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
                if (up) {
                    if (statsRecap) showStats(); // from the recap, back to the main page
                    else hideStats();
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
            if (isArrow(k)) return true;
            return super.dispatchKeyEvent(e);
        }

        // Moves around the header are fixed, since the list column has focusable chips and a search box
        // at about the same height and Android's nearest-view search would otherwise hop sideways into them.
        if (!fullscreen && (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN)) {
            boolean upKey = k == KeyEvent.KEYCODE_DPAD_UP;
            if (searchButton.hasFocus() || globeButton.hasFocus()) {
                // 🔍 / 🌍 are the top of the screen; ↓ goes to the TV / Radio switch.
                if (down && !upKey) (searchButton.hasFocus() ? modeTv : modeRadio).requestFocus();
                return true;
            }
            if (modeTv.hasFocus() || modeRadio.hasFocus()) {
                if (down && e.getRepeatCount() == 0) {
                    if (upKey) (modeTv.hasFocus() ? searchButton : globeButton).requestFocus();
                    else focusLeft();
                }
                return true; // the rest of a held ↑ stays on the switch
            }
        }

        // Holding ↑: in the menu, jump straight to the TV / Radio / 🔍 / 🌍 row; in a list, to its top.
        if (k == KeyEvent.KEYCODE_DPAD_UP && down && !fullscreen) {
            if (e.getRepeatCount() > 0 && leftList.hasFocus()) {
                if (e.getRepeatCount() == 1) {
                    // Park the menu highlight at its top (Favorites, Search, Globe, …).
                    leftList.setSelection(0);
                    (radioMode ? modeRadio : modeTv).requestFocus();
                }
                return true;
            } else if (e.getRepeatCount() > 0 && channelList.hasFocus()) {
                if (e.getRepeatCount() == 1) channelList.setSelection(0);
                return true;
            }
        }

        if (fullscreen) {
            switch (k) {
                case KeyEvent.KEYCODE_DPAD_UP:
                    if (down) zap(-1);
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    if (down) zap(1);
                    return true;
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    // Back to the guide, with the menu open.
                    if (down && e.getRepeatCount() == 0) {
                        exitFullscreen();
                        backToMenu();
                    }
                    return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    if (down) showInfo();
                    return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_NUMPAD_ENTER:
                    if (down) {
                        if (e.getRepeatCount() == 0) {
                            centerLongHandled = false;
                        } else if (e.isLongPress() && !centerLongHandled) {
                            centerLongHandled = true;
                            if (current != null) toggleFavorite(current);
                        }
                    } else if (up && !centerLongHandled) {
                        if (failed) retry();
                        else toggleInfo();
                    }
                    return true;
                case KeyEvent.KEYCODE_MENU:
                case KeyEvent.KEYCODE_BOOKMARK:
                    if (down && e.getRepeatCount() == 0 && current != null) toggleFavorite(current);
                    return true;
                case KeyEvent.KEYCODE_BACK:
                case KeyEvent.KEYCODE_ESCAPE:
                    if (up) exitFullscreen();
                    return true;
                default:
                    return super.dispatchKeyEvent(e);
            }
        }

        if (k == KeyEvent.KEYCODE_MENU || k == KeyEvent.KEYCODE_BOOKMARK) {
            if (down && e.getRepeatCount() == 0 && channelList.hasFocus()) {
                int p = channelList.getSelectedItemPosition() - shownCountries.size();
                if (p >= 0 && p < shown.size()) toggleFavorite(shown.get(p));
            }
            return true;
        }
        // ↑ from the top of a country's list goes to the active category chip, not the nearest one.
        if (k == KeyEvent.KEYCODE_DPAD_UP && channelList.hasFocus() && chipScroll.getVisibility() == View.VISIBLE
                && channelList.getSelectedItemPosition() <= 0) {
            if (down) {
                for (int i = 0; i < chipRow.getChildCount(); i++) {
                    if (chipRow.getChildAt(i).isSelected()) chipRow.getChildAt(i).requestFocus();
                }
            }
            return true;
        }
        // OK in a list: a short press plays (or opens), holding it is the long action. Handled here rather
        // than by the list itself, which misses the hold on some remotes (seen on Fire TV).
        if (!fullscreen && channelList.hasFocus() && isOk(k)) {
            int pos = channelList.getSelectedItemPosition();
            if (down) {
                if (e.getRepeatCount() == 0) {
                    listLongHandled = false;
                } else if (!listLongHandled && (e.isLongPress() || e.getRepeatCount() >= 2)) {
                    listLongHandled = true;
                    longPressRow(pos);
                }
            } else if (up) {
                if (!listLongHandled && pos != AdapterView.INVALID_POSITION) {
                    channelList.performItemClick(channelList.getSelectedView(), pos, channelList.getItemIdAtPosition(pos));
                }
                listLongHandled = false;
            }
            return true;
        }
        // → in a list, with something playing, goes to full screen (nothing in the guide is further right).
        if (k == KeyEvent.KEYCODE_DPAD_RIGHT && channelList.hasFocus() && !fullscreen && current != null) {
            if (down && e.getRepeatCount() == 0) enterFullscreen();
            return true;
        }
        // → in the menu goes into the list that is showing. It never opens the highlighted entry: only OK does.
        if (k == KeyEvent.KEYCODE_DPAD_RIGHT && leftList.hasFocus() && !fullscreen) {
            if (down && e.getRepeatCount() == 0) {
                if (currentGroup != null && currentGroup.type == Group.SEARCH) {
                    focusSearchBox();
                } else if (channelAdapter.getCount() > 0) {
                    channelList.requestFocus();
                } else if (radioMode && currentGroup != null
                        && (currentGroup.type == Group.COUNTRY || currentGroup.type == Group.POPULAR)) {
                    focusChannelsWhenLoaded = true; // radio lists arrive a moment later
                }
                // An empty list (no favorites yet, say) keeps focus in the menu.
            }
            return true;
        }
        // ← with nothing further left in the list column brings back the folded menu.
        if (k == KeyEvent.KEYCODE_DPAD_LEFT && leftCollapsed && !fullscreen && getCurrentFocus() != null
                && isInside(getCurrentFocus(), midPane)) {
            View f = getCurrentFocus();
            boolean atStart = f != searchBox || (searchBox.getSelectionStart() == 0 && searchBox.getSelectionEnd() == 0);
            View next = atStart ? android.view.FocusFinder.getInstance().findNextFocus(root, f, View.FOCUS_LEFT) : null;
            if (atStart && (next == null || !isInside(next, midPane))) {
                if (down) backToMenu();
                return true;
            }
        }
        // A remote's Search key opens Search from anywhere in the guide.
        if (k == KeyEvent.KEYCODE_SEARCH) {
            if (down && e.getRepeatCount() == 0) openSearch();
            return true;
        }
        // Nothing is left of the menu, so ← stays put there. (BACK in the menu exits, as usual on a TV.)
        if (k == KeyEvent.KEYCODE_DPAD_LEFT && leftList.hasFocus()) return true;
        if (k == KeyEvent.KEYCODE_BACK && !leftList.hasFocus() && !modeTv.hasFocus() && !modeRadio.hasFocus()
                && !searchButton.hasFocus() && !globeButton.hasFocus()) {
            if (up) backToMenu();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    // ------------------------------------------------------------------ adapters

    private final class GroupAdapter extends BaseAdapter {
        @Override public int getCount() { return groups.size(); }
        @Override public Object getItem(int position) { return groups.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int position) { return groups.get(position).type != Group.HEADER; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int position) { return groups.get(position).type == Group.HEADER ? 0 : 1; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Group g = groups.get(position);
            if (g.type == Group.HEADER) {
                TextView t = convertView instanceof TextView ? (TextView) convertView : null;
                if (t == null) {
                    t = text(12, MUTED, true);
                    t.setLetterSpacing(0.12f);
                    t.setPadding(dp(10), dp(16), dp(10), dp(4));
                }
                t.setText(g.label);
                return t;
            }
            View row = convertView;
            TextView[] h;
            if (row == null || !(row.getTag() instanceof TextView[])) {
                LinearLayout l = new LinearLayout(MainActivity.this);
                l.setGravity(Gravity.CENTER_VERTICAL);
                l.setPadding(dp(10), dp(9), dp(10), dp(9));
                l.setBackground(itemBackground());
                TextView label = text(15, TEXT, false);
                label.setSingleLine(true);
                label.setEllipsize(TextUtils.TruncateAt.END);
                TextView count = text(12, MUTED, false);
                l.addView(label, new LinearLayout.LayoutParams(0, WRAP, 1));
                l.addView(count);
                h = new TextView[]{label, count};
                l.setTag(h);
                row = l;
            } else {
                h = (TextView[]) row.getTag();
            }
            h[0].setText(g.label);
            h[1].setText(g.count > 0 ? String.valueOf(g.count) : "");
            return row;
        }
    }

    private static final class ChannelHolder {
        TextView number, name, meta, star;
        ImageView logo;
    }

    /** Channel rows, preceded by country rows when showing search results. */
    private final class ChannelAdapter extends BaseAdapter {
        @Override public int getCount() { return shownCountries.size() + shown.size(); }
        @Override public long getItemId(int position) { return position; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int position) { return position < shownCountries.size() ? 0 : 1; }

        @Override
        public Object getItem(int position) {
            int nc = shownCountries.size();
            return position < nc ? shownCountries.get(position) : shown.get(position - nc);
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            int nc = shownCountries.size();
            if (position < nc) return countryRow(shownCountries.get(position), convertView);
            position -= nc;
            ChannelHolder h;
            View row = convertView;
            if (row == null) {
                LinearLayout l = new LinearLayout(MainActivity.this);
                l.setGravity(Gravity.CENTER_VERTICAL);
                l.setPadding(dp(10), dp(8), dp(12), dp(8));
                l.setBackground(itemBackground());
                h = new ChannelHolder();
                h.number = text(13, MUTED, false);
                h.number.setMinWidth(dp(36));
                l.addView(h.number);
                h.logo = new ImageView(MainActivity.this);
                h.logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
                h.logo.setPadding(dp(3), dp(3), dp(3), dp(3));
                GradientDrawable lb = new GradientDrawable();
                lb.setColor(LOGO_BG);
                lb.setCornerRadius(dp(6));
                h.logo.setBackground(lb);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(60), dp(36));
                lp.rightMargin = dp(12);
                l.addView(h.logo, lp);
                LinearLayout col = vbox();
                h.name = text(16, TEXT, true);
                h.name.setSingleLine(true);
                h.name.setEllipsize(TextUtils.TruncateAt.END);
                h.meta = text(12, MUTED, false);
                h.meta.setSingleLine(true);
                h.meta.setEllipsize(TextUtils.TruncateAt.END);
                col.addView(h.name);
                col.addView(h.meta);
                l.addView(col, new LinearLayout.LayoutParams(0, WRAP, 1));
                h.star = text(18, GOLD, false);
                h.star.setPadding(dp(8), 0, 0, 0);
                l.addView(h.star);
                l.setTag(h);
                row = l;
            } else {
                h = (ChannelHolder) row.getTag();
            }
            Channel c = shown.get(position);
            h.number.setText(String.valueOf(position + 1));
            boolean playing = current != null && c.key().equals(current.key());
            h.name.setText(playing ? "▶  " + c.name : c.name);
            h.meta.setText(c.meta());
            h.star.setText(favorites.contains(c.key()) ? "★" : "");
            images.load(c.logo, h.logo, 160);
            return row;
        }

        private View countryRow(Group g, View convertView) {
            TextView[] h;
            View row = convertView;
            if (row == null) {
                LinearLayout l = new LinearLayout(MainActivity.this);
                l.setGravity(Gravity.CENTER_VERTICAL);
                l.setPadding(dp(14), dp(12), dp(16), dp(12));
                l.setBackground(round(PANEL, 0, 0));
                LinearLayout col = vbox();
                TextView name = text(17, TEXT, true);
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.END);
                TextView meta = text(12, MUTED, false);
                col.addView(name);
                col.addView(meta);
                l.addView(col, new LinearLayout.LayoutParams(0, WRAP, 1));
                TextView arrow = text(22, ACCENT, true);
                arrow.setText("›");
                l.addView(arrow);
                h = new TextView[]{name, meta};
                l.setTag(h);
                row = l;
            } else {
                h = (TextView[]) row.getTag();
            }
            h[0].setText(g.label);
            if (g.type == Group.ADD_CUSTOM) {
                h[1].setText(I18n.t(radioMode ? "A stream link (.mp3, .aac, .m3u8, .pls, .m3u)"
                        : "A stream link, or an .m3u playlist to add many at once"));
            } else {
                h[1].setText(I18n.t("Country") + "  ·  " + (g.count > 0 ? I18n.count(g.count, radioMode) + "  ·  " : "")
                        + I18n.t("OK to open"));
            }
            return row;
        }
    }
}
