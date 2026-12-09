package app.worldtv;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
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
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.source.MediaSource;

import org.json.JSONObject;

import java.text.Normalizer;
import java.util.ArrayList;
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
    private TextView modeTv, modeRadio, searchButton, globeButton, globeName, globeMeta, middleTitle, emptyText, nowName, nowMeta, statusText, infoName, infoMeta, infoHint;
    private EditText searchBox;
    private FrameLayout globeOverlay;
    private GlobeView globe;
    private View previewSlot;
    private SurfaceView surface;
    private ImageView audioLogo;
    private ProgressBar spinner;
    private GroupAdapter groupAdapter;
    private ChannelAdapter channelAdapter;

    private final Runnable hideInfo = () -> infoBar.setVisibility(View.GONE);
    private final Runnable stallCheck = () -> failover();
    private Runnable pendingGroup, pendingSearch;

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setBackgroundDrawable(new ColorDrawable(BG));
        prefs = getSharedPreferences("worldtv", MODE_PRIVATE);
        tv = new TvRepository();
        radio = new RadioRepository();
        favorites = new Favorites(prefs);
        images = new ImageLoader();
        buildUi();
        setContentView(root);
        initPlayer();
        radioMode = prefs.getBoolean("radioMode", false);
        showMode();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (stopped && current != null && !failed) startSource();
        stopped = false;
    }

    @Override
    protected void onStop() {
        super.onStop();
        stopped = true;
        ui.removeCallbacks(stallCheck);
        if (player != null) player.stop();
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

        // Left column: title, mode switch, countries/categories
        LinearLayout left = vbox();
        TextView title = text(22, TEXT, true);
        title.setText("🌍  WorldTV");
        title.setPadding(dp(6), 0, 0, dp(12));
        left.addView(title);

        LinearLayout modes = new LinearLayout(this);
        modeTv = modeButton("📺 TV");
        modeRadio = modeButton("📻 Radio");
        searchButton = modeButton("🔍");
        globeButton = modeButton("🌍");
        LinearLayout.LayoutParams m1 = new LinearLayout.LayoutParams(0, WRAP, 1);
        m1.rightMargin = dp(6);
        modes.addView(modeTv, m1);
        LinearLayout.LayoutParams m2 = new LinearLayout.LayoutParams(0, WRAP, 1);
        m2.rightMargin = dp(6);
        modes.addView(modeRadio, m2);
        LinearLayout.LayoutParams m3 = new LinearLayout.LayoutParams(dp(46), WRAP);
        m3.rightMargin = dp(6);
        modes.addView(searchButton, m3);
        modes.addView(globeButton, new LinearLayout.LayoutParams(dp(46), WRAP));
        left.addView(modes);

        leftList = list();
        groupAdapter = new GroupAdapter();
        leftList.setAdapter(groupAdapter);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(MATCH, 0, 1);
        llp.topMargin = dp(12);
        left.addView(leftList, llp);
        browse.addView(left, new LinearLayout.LayoutParams(dp(262), MATCH));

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

        searchBox = new EditText(this);
        searchBox.setSingleLine(true);
        searchBox.setHint("Type a name…");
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

        // Right column: preview + now playing + remote hints
        LinearLayout right = vbox();
        previewSlot = new View(this);
        right.addView(previewSlot, new LinearLayout.LayoutParams(dp(320), dp(180)));
        nowName = text(18, TEXT, true);
        nowName.setPadding(0, dp(14), 0, dp(4));
        nowName.setMaxLines(2);
        nowName.setEllipsize(TextUtils.TruncateAt.END);
        nowName.setText("Nothing playing");
        right.addView(nowName);
        nowMeta = text(14, MUTED, false);
        nowMeta.setMaxLines(3);
        right.addView(nowMeta);
        TextView hints = text(14, MUTED, false);
        hints.setLineSpacing(dp(5), 1f);
        hints.setPadding(0, dp(22), 0, 0);
        hints.setText("OK  ·  play, then full screen\n"
                + "←  in the menu  ·  search\n"
                + "BACK in the menu  ·  🌍 globe\n"
                + "Hold OK  ·  add / remove favorite\n"
                + "↑ ↓ in full screen  ·  change channel\n"
                + "BACK  ·  return to the guide");
        right.addView(hints);
        TextView credit = text(12, 0xFF5B6573, false);
        credit.setPadding(0, dp(22), 0, 0);
        credit.setText("Streams: iptv-org community list and radio-browser.info. "
                + "WorldTV hosts no video; some channels may be offline or region-locked.");
        right.addView(credit);
        browse.addView(right, new LinearLayout.LayoutParams(dp(320), MATCH));

        // Player (moves between the preview slot and full screen)
        playerBox = new FrameLayout(this);
        playerBox.setBackgroundColor(Color.BLACK);
        playerBox.setFocusable(true);
        surface = new SurfaceView(this);
        playerBox.addView(surface, new FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER));
        audioLogo = new ImageView(this);
        audioLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        audioLogo.setVisibility(View.GONE);
        playerBox.addView(audioLogo, new FrameLayout.LayoutParams(dp(80), dp(80), Gravity.CENTER));
        spinner = new ProgressBar(this);
        spinner.setIndeterminate(true);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(ACCENT));
        spinner.setVisibility(View.GONE);
        playerBox.addView(spinner, new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER));
        statusText = text(15, TEXT, false);
        statusText.setGravity(Gravity.CENTER);
        statusText.setPadding(dp(16), dp(10), dp(16), dp(10));
        statusText.setBackground(round(0xCC000000, 0, 0));
        FrameLayout.LayoutParams stp = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER);
        stp.setMargins(dp(12), dp(12), dp(12), dp(12));
        playerBox.addView(statusText, stp);
        statusText.setText("Pick a channel");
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
        infoBar.setVisibility(View.GONE);
        root.addView(infoBar, new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM));

        // Behaviour
        modeTv.setOnClickListener(v -> switchMode(false));
        modeRadio.setOnClickListener(v -> switchMode(true));
        searchButton.setOnClickListener(v -> openSearch());
        globeButton.setOnClickListener(v -> showGlobe());

        leftList.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < groups.size()) scheduleGroup(groups.get(position));
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        leftList.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= groups.size()) return;
            Group g = groups.get(position);
            if (g.type == Group.RANDOM) { playRandom(); return; }
            if (g.type == Group.REFRESH) { refresh(); return; }
            if (g.type == Group.GLOBE) { showGlobe(); return; }
            if (pendingGroup != null) ui.removeCallbacks(pendingGroup);
            if (g != currentGroup) openGroup(g);
            if (g.type == Group.SEARCH) {
                focusSearchBox();
            } else if (!shown.isEmpty()) {
                channelList.requestFocus();
            }
        });

        channelList.setOnItemClickListener((parent, view, position, id) -> {
            int nc = shownCountries.size();
            if (position < nc) openCountry(shownCountries.get(position));
            else onChannelClicked(position - nc);
        });
        channelList.setOnItemLongClickListener((parent, view, position, id) -> {
            int i = position - shownCountries.size();
            if (i >= 0 && i < shown.size()) toggleFavorite(shown.get(i));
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

        previewSlot.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (!fullscreen) v.post(this::layoutPlayer);
        });
        playerBox.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> v.post(this::fitVideo));
    }

    private void buildGlobe() {
        globeOverlay = new FrameLayout(this);
        globeOverlay.setVisibility(View.GONE);
        globe = new GlobeView(this);
        globeOverlay.addView(globe, new FrameLayout.LayoutParams(MATCH, MATCH));
        LinearLayout info = vbox();
        info.setPadding(dp(28), dp(22), dp(32), dp(24));
        info.setBackground(round(0xD90D1117, 0x333B82F6, dp(1)));
        TextView heading = text(15, MUTED, true);
        heading.setLetterSpacing(0.1f);
        heading.setText("PICK A COUNTRY");
        globeName = text(30, TEXT, true);
        globeName.setPadding(0, dp(6), 0, dp(2));
        globeMeta = text(16, MUTED, false);
        TextView keys = text(14, MUTED, false);
        keys.setPadding(0, dp(18), 0, 0);
        keys.setLineSpacing(dp(4), 1f);
        keys.setText("◀ ▲ ▼ ▶  move to the next country\nOK  open its channels\nBACK  close the globe");
        info.addView(heading);
        info.addView(globeName);
        info.addView(globeMeta);
        info.addView(keys);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP | Gravity.START);
        ilp.setMargins(dp(32), dp(28), dp(32), dp(28));
        globeOverlay.addView(info, ilp);
        globe.setListener(c -> {
            Group g = c.group;
            globeName.setText(g != null ? g.label : c.name);
            String unit = radioMode ? "station" : "channel";
            globeMeta.setText(g != null && g.count > 0 ? g.count + " " + unit + (g.count == 1 ? "" : "s") : "");
        });
        root.addView(globeOverlay, new FrameLayout.LayoutParams(MATCH, MATCH));
    }

    private boolean globeShowing() {
        return globeOverlay != null && globeOverlay.getVisibility() == View.VISIBLE;
    }

    /** Opens the globe on the current country (or this TV's country), for whichever mode is active. */
    private void showGlobe() {
        if (fullscreen) return;
        try {
            globe.load();
        } catch (Exception e) {
            toast("Couldn't load the map");
            return;
        }
        Map<String, Group> byCode = new HashMap<>();
        for (Group g : groups) {
            if (g.type != Group.COUNTRY) continue;
            byCode.put(g.id.equalsIgnoreCase("UK") ? "GB" : g.id.toUpperCase(Locale.ROOT), g);
        }
        globe.setGroups(byCode);
        if (!globe.hasAnyCountry()) {
            toast(radioMode ? "The station list is still loading" : "The channel list is still loading");
            return;
        }
        focusChannelsWhenLoaded = false;
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(searchBox.getWindowToken(), 0);
        String start = currentGroup != null && currentGroup.type == Group.COUNTRY ? currentGroup.id : deviceCountry();
        if (start.equalsIgnoreCase("UK")) start = "GB";
        globeOverlay.setVisibility(View.VISIBLE);
        globe.requestFocus();
        globe.selectCode(start.toUpperCase(Locale.ROOT), false);
    }

    private void hideGlobe() {
        globeOverlay.setVisibility(View.GONE);
        leftList.requestFocus();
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
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, round(ACCENT, 0, 0));
        s.addState(new int[]{android.R.attr.state_selected}, round(PANEL2, ACCENT, dp(2)));
        s.addState(new int[]{}, round(PANEL, 0, 0));
        b.setBackground(s);
        return b;
    }

    private ListView list() {
        ListView lv = new ListView(this);
        lv.setDivider(new ColorDrawable(Color.TRANSPARENT));
        lv.setDividerHeight(dp(3));
        lv.setSelector(round(0x403B82F6, ACCENT, dp(3)));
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
            leftList.requestFocus();
            return;
        }
        radioMode = toRadio;
        prefs.edit().putBoolean("radioMode", radioMode).apply();
        showMode();
    }

    private void showMode() {
        modeTv.setSelected(!radioMode);
        modeRadio.setSelected(radioMode);
        currentGroup = null;
        searchBox.setText("");
        searchBox.setVisibility(View.GONE);
        if (radioMode) buildRadioGroups();
        else if (tv.data() != null) buildTvGroups();
        else startTvLoad(false);
    }

    private void startTvLoad(boolean force) {
        if (tvLoading) return;
        tvLoading = true;
        setGroups(new ArrayList<>(), null, false);
        loadToken++;
        setChannels("TV channels", new ArrayList<>(),
                "Loading the channel list…\nThe first launch takes a little longer.");
        bg.execute(() -> {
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
                    setChannels("TV channels", new ArrayList<>(), "Couldn't load the channel list.\n" + error
                            + "\n\nCheck the internet connection, then choose “Refresh channel list”.");
                }
            });
        });
    }

    private void buildTvGroups() {
        TvRepository.Data d = tv.data();
        List<Group> g = new ArrayList<>();
        g.add(new Group(Group.FAVORITES, "fav", "★  Favorites", 0));
        g.add(new Group(Group.SEARCH, "search", "🔍  Search", 0));
        g.add(new Group(Group.GLOBE, "globe", "🌍  Globe", 0));
        g.add(new Group(Group.RANDOM, "random", "🎲  Random channel", 0));
        if (d != null) {
            g.add(Group.header("COUNTRIES"));
            g.addAll(d.countries);
            g.add(Group.header("CATEGORIES"));
            g.addAll(d.categories);
        }
        g.add(Group.header(" "));
        g.add(new Group(Group.REFRESH, "refresh", "↻  Refresh channel list", 0));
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
        setChannels("Radio", new ArrayList<>(), "Loading radio stations…");
        bg.execute(() -> {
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
        g.add(new Group(Group.FAVORITES, "fav", "★  Favorites", 0));
        g.add(new Group(Group.SEARCH, "search", "🔍  Search", 0));
        g.add(new Group(Group.GLOBE, "globe", "🌍  Globe", 0));
        g.add(new Group(Group.RANDOM, "random", "🎲  Random station", 0));
        g.add(new Group(Group.POPULAR, "popular", "🔥  Popular worldwide", 0));
        if (!countries.isEmpty()) {
            g.add(Group.header("COUNTRIES"));
            g.addAll(countries);
        }
        g.add(Group.header(" "));
        g.add(new Group(Group.REFRESH, "refresh", "↻  Refresh stations", 0));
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
            if (!fullscreen) leftList.requestFocus();
            return;
        }
        int idx = -1;
        for (int i = 0; i < list.size(); i++) if (list.get(i).id.equals(preferredId)) { idx = i; break; }
        if (idx < 0) for (int i = 0; i < list.size(); i++) if (list.get(i).type == Group.COUNTRY) { idx = i; break; }
        if (idx < 0) idx = 0;
        leftList.setSelection(idx);
        openGroup(list.get(idx));
        if (!fullscreen) leftList.requestFocus();
        if (!resumedLast) {
            resumedLast = true;
            resumeLastChannel();
        }
    }

    private void scheduleGroup(Group g) {
        if (g == currentGroup || g.type == Group.HEADER || g.type == Group.RANDOM || g.type == Group.REFRESH
                || g.type == Group.GLOBE) return;
        focusChannelsWhenLoaded = false; // browsing the menu; don't pull focus away later
        if (pendingGroup != null) ui.removeCallbacks(pendingGroup);
        pendingGroup = () -> openGroup(g);
        ui.postDelayed(pendingGroup, 350);
    }

    private void openGroup(Group g) {
        currentGroup = g;
        int pos = groups.indexOf(g);
        if (pos >= 0) leftList.setItemChecked(pos, true);
        // Hiding a focused view lets Android pick any focusable (often the 🔍 button), so hand focus over first.
        if (g.type != Group.SEARCH && searchBox.hasFocus()) leftList.requestFocus();
        searchBox.setVisibility(g.type == Group.SEARCH ? View.VISIBLE : View.GONE);
        final int token = ++loadToken;
        String unit = radioMode ? "stations" : "channels";
        switch (g.type) {
            case Group.FAVORITES:
                setChannels("★  Favorites", favorites.list(radioMode),
                        "No favorites yet.\nHold OK on a " + (radioMode ? "station" : "channel") + " to add it here.");
                break;
            case Group.SEARCH:
                runSearch(searchBox.getText().toString());
                break;
            case Group.POPULAR:
                loadAsync(token, g.label, () -> radio.popular(), "No stations found.");
                break;
            case Group.COUNTRY:
                if (radioMode) {
                    loadPaged(token, g.label, null, l -> radio.byCountry(g.id, l), "No stations found.");
                } else {
                    TvRepository.Data d = tv.data();
                    setChannels(g.label, d != null ? d.byCountry.get(g.id) : null, "No " + unit + " here.");
                }
                break;
            case Group.CATEGORY: {
                TvRepository.Data d = tv.data();
                setChannels(g.label, d != null ? d.byCategory.get(g.id) : null, "No " + unit + " here.");
                break;
            }
            default:
                break;
        }
    }

    private void loadAsync(int token, String title, Callable<List<Channel>> job, String emptyMessage) {
        loadAsync(token, title, null, job, emptyMessage);
    }

    /** @param countries country rows to show above the channels (search results), or null */
    private void loadAsync(int token, String title, List<Group> countries, Callable<List<Channel>> job, String emptyMessage) {
        setResults(title, countries, new ArrayList<>(), "Loading…");
        bg.execute(() -> {
            List<Channel> result;
            String err = null;
            try {
                result = job.call();
            } catch (Exception e) {
                result = new ArrayList<>();
                err = "Couldn't load this list.\nCheck the internet connection and try again.";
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
            setChannels("🔍  Search", new ArrayList<>(), radioMode
                    ? "Type a station or country name, then press Search."
                    : "Type part of a channel or country name.");
            return;
        }
        String title = "🔍  “" + q + "”";
        List<Group> countries = matchCountries(q);
        if (radioMode) {
            loadPaged(token, title, countries, l -> radio.search(q, l), "No stations match “" + q + "”.");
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
        setResults(title, countries, out, "No channels or countries match “" + q + "”.");
    }

    /** Countries in the current menu whose name contains the query, or whose code equals it (e.g. "uk"). */
    private List<Group> matchCountries(String q) {
        String nq = norm(q);
        List<Group> out = new ArrayList<>();
        if (nq.isEmpty()) return out;
        for (Group g : groups) {
            if (g.type != Group.COUNTRY) continue;
            if (norm(countryName(g)).contains(nq) || g.id.equalsIgnoreCase(q.trim())) out.add(g);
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
        shownCountries = countries != null ? countries : new ArrayList<>();
        shown = list != null ? list : new ArrayList<>();
        resultsTitle = title;
        loadingMore = false;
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
        if (focusChannelsWhenLoaded && channelAdapter.getCount() > 0 && !fullscreen) {
            focusChannelsWhenLoaded = false;
            channelList.requestFocus();
        }
    }

    private void updateTitle() {
        int nc = shownCountries.size();
        String count = "";
        if (nc > 0) count += nc + (nc == 1 ? " country" : " countries");
        if (!shown.isEmpty()) count += (count.isEmpty() ? "" : "  ·  ") + (nc > 0
                ? shown.size() + " " + (radioMode ? "stations" : "channels")
                : String.valueOf(shown.size()));
        if (loadingMore && !shown.isEmpty()) count += "  ·  loading more…";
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
        setResults(title, countries, new ArrayList<>(), "Loading…");
        loadingMore = true;
        final boolean[] first = {true}; // touched only on the UI thread
        bg.execute(() -> {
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
                            shown.addAll(page);
                            channelAdapter.notifyDataSetChanged();
                            updateTitle();
                        }
                    });
                    return true;
                });
            } catch (Exception e) {
                err = "Couldn't load this list.\nCheck the internet connection and try again.";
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
                    if (fe != null) toast("Couldn't load the rest of this list");
                }
            });
        });
    }

    /** Jumps to Search from anywhere in the guide and opens the keyboard. */
    private void openSearch() {
        if (fullscreen) return;
        focusChannelsWhenLoaded = false;
        for (int i = 0; i < groups.size(); i++) {
            Group g = groups.get(i);
            if (g.type != Group.SEARCH) continue;
            if (pendingGroup != null) ui.removeCallbacks(pendingGroup);
            leftList.setSelection(i);
            if (g != currentGroup) openGroup(g);
            else leftList.setItemChecked(i, true);
            focusSearchBox();
            return;
        }
    }

    private void focusSearchBox() {
        searchBox.requestFocus();
        searchBox.setSelection(searchBox.getText().length());
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(searchBox, InputMethodManager.SHOW_IMPLICIT);
    }

    /** Opens a country picked from search results, as if it had been chosen in the left menu. */
    private void openCountry(Group g) {
        int idx = groups.indexOf(g);
        if (idx < 0) return; // menu was rebuilt since the search ran
        if (pendingGroup != null) ui.removeCallbacks(pendingGroup);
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
            leftList.requestFocus(); // stays here until the station list arrives
        }
    }

    private static int indexOf(List<Channel> list, Channel c) {
        if (c == null || list == null) return -1;
        String key = c.key();
        for (int i = 0; i < list.size(); i++) if (list.get(i).key().equals(key)) return i;
        return -1;
    }

    private void refresh() {
        if (radioMode) {
            radio.clear();
            buildRadioGroups();
        } else {
            startTvLoad(true);
        }
    }

    private void playRandom() {
        if (radioMode) {
            bg.execute(() -> {
                try {
                    List<Channel> l = radio.popular();
                    ui.post(() -> {
                        if (!l.isEmpty()) play(l, random.nextInt(l.size()), true);
                    });
                } catch (Exception e) {
                    ui.post(() -> toast("Couldn't reach the radio directory"));
                }
            });
            return;
        }
        TvRepository.Data d = tv.data();
        if (d == null || d.all.isEmpty()) {
            toast("The channel list is still loading");
            return;
        }
        play(d.all, random.nextInt(d.all.size()), true);
    }

    private void resumeLastChannel() {
        String json = prefs.getString("last", null);
        if (json == null) return;
        try {
            Channel c = Channel.fromJson(new JSONObject(json));
            if (c.radio != radioMode || c.sources.isEmpty()) return;
            int idx = indexOf(shown, c);
            if (idx >= 0) play(shown, idx, false);
            else play(Collections.singletonList(c), 0, false);
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------------ favorites

    private void toggleFavorite(Channel c) {
        boolean added = favorites.toggle(c);
        toast(added ? "★  Added to favorites" : "Removed from favorites");
        if (currentGroup != null && currentGroup.type == Group.FAVORITES && !fullscreen) {
            int sel = channelList.getSelectedItemPosition();
            setChannels("★  Favorites", favorites.list(radioMode), "No favorites yet.\nHold OK on a "
                    + (radioMode ? "station" : "channel") + " to add it here.");
            if (sel >= 0 && !shown.isEmpty()) channelList.setSelection(Math.min(sel, shown.size() - 1));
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
        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_BUFFERING) {
                    spinner.setVisibility(View.VISIBLE);
                    ui.removeCallbacks(stallCheck);
                    ui.postDelayed(stallCheck, 25000);
                } else if (state == Player.STATE_READY) {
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
            public void onIsPlayingChanged(boolean isPlaying) {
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
        current = list.get(index);
        sourceIndex = 0;
        failed = false;
        status(null);
        startSource();
        updateNowPlaying();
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
        ui.postDelayed(stallCheck, 25000);
    }

    /** Tries the channel's next stream URL; gives up with a message when none are left. */
    private void failover() {
        ui.removeCallbacks(stallCheck);
        if (current == null || failed) return;
        if (sourceIndex + 1 < current.sources.size()) {
            sourceIndex++;
            status("Trying backup stream " + (sourceIndex + 1) + " of " + current.sources.size() + "…");
            startSource();
            updateNowPlaying();
            return;
        }
        failed = true;
        player.stop();
        spinner.setVisibility(View.GONE);
        status("This " + (current.radio ? "station" : "channel") + " isn't working right now.\n"
                + "It may be offline or blocked in your region."
                + (fullscreen ? "\n\nPress ↑ or ↓ for another one." : ""));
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
                status("Paused  ·  press ▶ to resume");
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
            meta += (meta.isEmpty() ? "" : "\n") + "Stream " + (sourceIndex + 1) + " of " + current.sources.size();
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
        browse.setVisibility(View.INVISIBLE);
        layoutPlayer();
        playerBox.requestFocus();
        if (failed) status(statusText.getText() + "\n\nPress ↑ or ↓ for another one.");
        showInfo();
    }

    private void exitFullscreen() {
        fullscreen = false;
        ui.removeCallbacks(hideInfo);
        infoBar.setVisibility(View.GONE);
        browse.setVisibility(View.VISIBLE);
        layoutPlayer();
        if (playlist == shown && playIndex >= 0 && playIndex < shown.size()) {
            channelList.setItemChecked(playIndex + shownCountries.size(), true);
            channelList.setSelection(playIndex + shownCountries.size());
        }
        if (channelAdapter.getCount() > 0) channelList.requestFocus();
        else leftList.requestFocus();
    }

    private void showInfo() {
        if (current == null) return;
        String number = playlist != null && playlist.size() > 1 ? (playIndex + 1) + "    " : "";
        infoName.setText(number + current.name + (favorites.contains(current.key()) ? "   ★" : ""));
        infoMeta.setText(current.meta());
        infoHint.setText("↑ ↓  change " + (current.radio ? "station" : "channel")
                + "      Hold OK  favorite      BACK  guide");
        infoBar.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hideInfo);
        ui.postDelayed(hideInfo, 5000);
    }

    private void toggleInfo() {
        if (infoBar.getVisibility() == View.VISIBLE) {
            ui.removeCallbacks(hideInfo);
            infoBar.setVisibility(View.GONE);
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

        if (fullscreen) {
            switch (k) {
                case KeyEvent.KEYCODE_DPAD_UP:
                    if (down) zap(-1);
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    if (down) zap(1);
                    return true;
                case KeyEvent.KEYCODE_DPAD_LEFT:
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
        // Shortcuts to Search: ← in the left menu (nothing is further left), or a Search key.
        if (k == KeyEvent.KEYCODE_SEARCH
                || (k == KeyEvent.KEYCODE_DPAD_LEFT && leftList.hasFocus())) {
            if (down && e.getRepeatCount() == 0) openSearch();
            return true;
        }
        // BACK in the menu goes up to the top row (landing on 🌍); BACK there exits the app.
        if (k == KeyEvent.KEYCODE_BACK && leftList.hasFocus()) {
            if (up) globeButton.requestFocus();
            return true;
        }
        if (k == KeyEvent.KEYCODE_BACK && !leftList.hasFocus() && !modeTv.hasFocus() && !modeRadio.hasFocus()
                && !searchButton.hasFocus() && !globeButton.hasFocus()) {
            if (up) leftList.requestFocus();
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
            String unit = radioMode ? "station" : "channel";
            h[1].setText("Country  ·  " + (g.count > 0 ? g.count + " " + unit + (g.count == 1 ? "" : "s") + "  ·  " : "")
                    + "OK to open");
            return row;
        }
    }
}
