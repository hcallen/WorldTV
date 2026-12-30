package app.worldtv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.AnimationUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TimeZone;

/**
 * A 3D globe for picking a country with a TV remote.
 *
 * The arrow keys hop to the nearest country in that direction (rather than spinning freely, which
 * makes small countries impossible to hit), and the globe turns and zooms to centre it.
 * Country shapes come from Natural Earth (public domain), simplified into assets/countries.json, and so do the time
 * zones inside countries that span several (assets/timezones.json, made by tools/globe_timezones.py).
 */
final class GlobeView extends View {

    interface Listener {
        void onSelectionChanged(Country c);
    }

    static final class Country {
        final String code, name;
        final double lon, lat, radiusDeg;
        // Ring points as unit vectors (x, y, z), so rotating the globe needs no trigonometry per point.
        final float[][] px, py, pz;
        final double lx, ly, lz; // label point as a unit vector
        /** Each ring's bounding cap, CAP floats a ring: see caps(). Lets a frame skip rings out of sight unprojected. */
        final float[] caps;
        /** The country around this one (South Africa around Lesotho), which it is drawn over; null for most. */
        Country host;
        /**
         * Its outline as drawn, as unit vectors: the parts of its rings that no country drawn after it covers (see
         * setOutline()), each closed (a whole ring) or not, with their bounding caps. Its whole rings unless set.
         */
        float[][] ox, oy, oz;
        boolean[] oClosed;
        float[] oCaps;
        Group group;             // the menu entry for this country in the current mode, or null
        /** The index in FILLS of its time zone's colour, while the globe shows times: see tellTimes(). */
        int zoneFill;
        /** The time zones inside it, the one most of its people live in first; null for a country with one. */
        Zone[] zones;
        /** The borders between those zones, as an outline's lines are, and which two zones each is between. */
        float[][] bx, by, bz;
        float[] bCaps;
        int[][] between;

        Country(String code, String name, double lon, double lat, double radiusDeg, float[][] px, float[][] py, float[][] pz) {
            this.code = code;
            this.name = name;
            this.lon = lon;
            this.lat = lat;
            this.radiusDeg = radiusDeg;
            this.px = px;
            this.py = py;
            this.pz = pz;
            double[] at = unit(lon, lat);
            lx = at[0];
            ly = at[1];
            lz = at[2];
            caps = caps(px, py, pz);
            ox = px;
            oy = py;
            oz = pz;
            oClosed = new boolean[px.length];
            java.util.Arrays.fill(oClosed, true);
            oCaps = caps;
        }
    }

    /** One of the time zones inside a country. */
    static final class Zone {
        /** A name, or its hours from UTC all year (GMT-07:00). */
        final String id;
        final double lx, ly, lz, radiusDeg; // where its time is written, and how large it is
        /** Its land, drawn over the country's; none for the first zone, which the whole country is filled with. */
        final float[][] px, py, pz;
        final float[] caps;
        int fill, offset;

        Zone(String id, double lon, double lat, double radiusDeg, float[][][] land) {
            this.id = id;
            this.radiusDeg = radiusDeg;
            double[] at = unit(lon, lat);
            lx = at[0];
            ly = at[1];
            lz = at[2];
            px = land[0];
            py = land[1];
            pz = land[2];
            caps = caps(px, py, pz);
        }
    }

    /** A place as a unit vector. */
    private static double[] unit(double lon, double lat) {
        double la = Math.toRadians(lat), lo = Math.toRadians(lon);
        return new double[]{Math.cos(la) * Math.cos(lo), Math.cos(la) * Math.sin(lo), Math.sin(la)};
    }

    private static final int OCEAN_IN = 0xFF1B3C63, OCEAN_OUT = 0xFF0A1729, LAND = 0xFF4F7CA8,
            LAND_EMPTY = 0xFF22303F, BORDER = 0x66C9D6E3, SELECTED = Palette.ACCENT, GLOW = Palette.EDGE,
            EXPLORED = Palette.RADIO;
    /** The colours countries other than the chosen one are filled in, in the order they're drawn. */
    private static final int[] FILLS = {LAND_EMPTY, LAND, EXPLORED,
            // As on a map of time zones, neighbours with another time have another colour: see zoneFill().
            0xFF4A7196, 0xFF3B8577, 0xFF75639F, 0xFF9A6072, 0xFF8C7D4C, 0xFF6B8748, 0xFFA06B45};
    /** Where the time zones' colours start in FILLS, how many whole hours take turns, and where those in between start. */
    private static final int ZONE_FILL = 3, ZONE_TURNS = 4, ZONE_BETWEEN = ZONE_FILL + ZONE_TURNS;
    /** Laid over the time zones' colours in the chosen country. */
    private static final int CHOSEN_ZONE = 0x38FFFFFF;
    /** Every other time zone's band on the sea, and the time (and its edge) where it is prime time. */
    private static final int BAND = 0x16FFFFFF, PRIME = Palette.RADIO;

    private final List<Country> countries = new ArrayList<>();
    private final Map<String, Country> byCode = new HashMap<>();
    private Country selected;
    /** The hops that led here, newest last: the opposite arrow goes back along them. Forgotten at a jump. */
    private final ArrayDeque<Hop> trail = new ArrayDeque<>();
    private static final int TRAIL_MAX = 100;

    private static final class Hop {
        final Country from;
        final int dir;

        Hop(Country from, int dir) {
            this.from = from;
            this.dir = dir;
        }
    }

    private Listener listener;
    /** Countries drawn in a highlight colour (the ones you've tuned in to, opened from Stats). */
    private final Map<String, Integer> ranks = new HashMap<>();
    private List<Map.Entry<String, Long>> ranking = java.util.Collections.emptyList();
    private List<Label> rankLabels = java.util.Collections.emptyList();
    /** How times are written, or null while the globe shows none (its Time zones pill is off, or it is Stats' globe). */
    private SimpleDateFormat times;
    private List<Label> timeLabels = java.util.Collections.emptyList();
    /** See setPrimeTimesOnly(). */
    private boolean primeTimesOnly;
    /** The minute timeLabels are of. */
    private long timesMinute = Long.MIN_VALUE;
    /** Whether the globe is on screen, and whether a page lies over all of it: it follows the clock only while it is seen. */
    private boolean onScreen, covered;
    private final Runnable minuteTick = () -> {
        tellTimes();
        followMinutes();
    };
    /** The ring round a chosen country smaller than it. */
    private static final int RING_DP = 14;
    /** Where this frame's labels are (x, y, the room each takes to its side and above, then its half width and height), LABEL floats each. */
    private float[] placed = new float[0];
    static final int LABEL = 6;
    /** How many floats of placed this frame's labels fill. */
    private int placedCount;
    /** How many labels the chosen country's outline was asked about, in the frame drawn last. */
    private int outlineAsks;
    /** The chosen country as drawn this frame (with the ring round a tiny one), and the box round it; empty for none. */
    private final android.graphics.Region chosenArea = new android.graphics.Region();
    private final RectF chosenBounds = new RectF(), cutBounds = new RectF();
    private final Rect ringBox = new Rect();
    private final android.graphics.Region scratchArea = new android.graphics.Region(), clipArea = new android.graphics.Region();
    /** The times of the chosen country's time zones may reach this much over their sides: 1 not at all, less more. */
    private static final float CHOSEN_FIT = 0.6f;
    private final Paint labelText = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** A country's rank or time, written on it. */
    private static final class Label {
        final String code, text;
        final int ink, edge;
        /** Text size, half its width and height, and the room it needs around its middle, in pixels. */
        final float size, halfW, halfH, roomW, roomH;
        /**
         * A time is written on every country large enough on screen for it, and always on the chosen one; with the
         * Prime time filter on, only where it is prime time, in Palette.RADIO (owner, 2026-12-20; until then only where it was
         * prime time). A rank always is.
         */
        final boolean time, prime;
        /** The time zone inside the country that the time is of; null for the whole country. */
        final Zone zone;
        /** Of the country's times, the one it always has while it is chosen: the TV's own there, else most people's. */
        final boolean main;

        Label(String code, String text, int ink, int edge, float size, float halfW, float halfH, float roomW, float roomH, boolean time, boolean prime,
              Zone zone, boolean main) {
            this.code = code;
            this.zone = zone;
            this.main = main;
            this.text = text;
            this.ink = ink;
            this.edge = edge;
            this.size = size;
            this.halfW = halfW;
            this.halfH = halfH;
            this.roomW = roomW;
            this.roomH = roomH;
            this.time = time;
            this.prime = prime;
        }
    }

    private double viewLon, viewLat, zoom = 1;
    /**
     * How far apart a held arrow's hops are (MainActivity.heldKeyActs), and how long a turn takes at least and at most. The next
     * hop comes before a turn has ended: the globe goes on at the speed it has, without a stop at every country (owner,
     * 2026-12-30: "not so jerky"; until then each turn began at full speed and was all but over in half its time).
     */
    static final int HOP_MS = 400;
    static final int TURN_MS = 550, LONG_TURN_MS = 850;
    /** What moves on a turn: longitude, latitude, the zoom's logarithm (evenly in scale), and {@link #shiftX}, {@link #shiftY}. */
    private static final int MOVES = 5;
    private final double[] turnFrom = new double[MOVES], turnBy = new double[MOVES], startSpeed = new double[MOVES], speed = new double[MOVES];
    private double toZoom;
    private int turnMs = TURN_MS;
    /** Whether the turn has yet to be drawn: its time starts with its first frame, or that would skip a piece of the way. */
    private boolean turnUnseen;
    /** Where the globe's centre (so the chosen country) sits, from the view's centre, in pixels: the middle of what the panels leave free. */
    private float shiftX, shiftY;
    /** The panels drawn over the globe, and the part of the view they leave free as last aimed at. */
    private View[] covers = new View[0];
    private final Rect free = new Rect(), aimedAt = new Rect();
    /** The width kept clear for a panel however narrow it is, so that what it says changing doesn't turn the globe. */
    private int coverReserve;
    /** Whether the globe has been drawn since it last jumped (no animation): moving it then is seen, so it glides. */
    private boolean drawnSinceJump;
    /**
     * When the turn to the chosen country started (AnimationUtils' clock), or -1 when it isn't turning. Its own clock,
     * not an Animator's: a TV with its animations off in the system settings still turns the globe, so where a hop led
     * can be followed (owner, 2026-12-18; the TiVo has them off).
     */
    private long turnStart = -1;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ocean = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint star = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint marker = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    /**
     * The countries (all but the chosen one) of each colour in FILLS gathered into one path a frame, then enclaves of
     * each colour (drawn over the country around them), with the time zones inside countries between the two, then all their outlines: a frame takes a handful of draws
     * rather than two per ring (over 800 zoomed out).
     */
    private final Path[] lands = new Path[FILLS.length], zones = new Path[FILLS.length], enclaves = new Path[FILLS.length];
    private final Path outlines = new Path();
    /** The graticule, gathered into one path. */
    private final Path gridPath = new Path();
    /** One ring's points on screen (x, y pairs), reused from ring to ring and frame to frame. */
    private float[] ringXY = new float[256];
    private final float[] stars;
    private final RadialGradient oceanShader = new RadialGradient(-0.35f, -0.4f, 1.5f, OCEAN_IN, OCEAN_OUT, Shader.TileMode.CLAMP);
    private final RadialGradient glowShader = new RadialGradient(0f, 0f, 1.12f, new int[]{GLOW, GLOW, 0x00000000},
            new float[]{0f, 0.89f, 1f}, Shader.TileMode.CLAMP);
    private final Matrix shaderMatrix = new Matrix();
    private float shaderR = -1, shaderCx, shaderCy;
    private volatile boolean loaded, zonesLoaded;

    GlobeView(Context ctx) {
        super(ctx);
        setFocusable(true);
        setFocusableInTouchMode(true);
        fill.setStyle(Paint.Style.FILL);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setColor(BORDER);
        grid.setStyle(Paint.Style.STROKE);
        grid.setColor(0x1FFFFFFF);
        marker.setStyle(Paint.Style.STROKE);
        marker.setColor(Color.WHITE);
        labelText.setTextAlign(Paint.Align.CENTER);
        labelText.setFakeBoldText(true);
        star.setColor(0xFFFFFFFF);
        ocean.setShader(oceanShader);
        glow.setShader(glowShader);
        for (int i = 0; i < FILLS.length; i++) {
            lands[i] = new Path();
            zones[i] = new Path();
            enclaves[i] = new Path();
        }
        Random r = new Random(7);
        stars = new float[180 * 3];
        for (int i = 0; i < stars.length; i += 3) {
            stars[i] = r.nextFloat();
            stars[i + 1] = r.nextFloat();
            stars[i + 2] = 0.15f + r.nextFloat() * 0.6f;
        }
    }

    /** Whether the globe is turning to the chosen country now. */
    boolean turning() {
        return turnStart >= 0;
    }

    /**
     * How far something has come at a part t (0 to 1) of its way {@code by}: it starts at the speed it had (per whole turn) and comes
     * to rest at the end, without a jump in its speed at either.
     */
    static double glide(double by, double startSpeed, double t) {
        return startSpeed * t * (1 - t) * (1 - t) + by * t * t * (3 - 2 * t);
    }

    /** The speed there, per whole turn: {@link #glide}'s slope. */
    static double glideSpeed(double by, double startSpeed, double t) {
        return startSpeed * (1 - t) * (1 - 3 * t) + by * 6 * t * (1 - t);
    }

    /** Moves the view along the turn to the time now; on, a frame later, until it is there. */
    private void stepTurn(long now) {
        if (turnStart < 0) return;
        double t = Math.min(1, Math.max(0, (now - turnStart) / (double) turnMs));
        viewLon = wrap180(turnFrom[0] + glide(turnBy[0], startSpeed[0], t));
        viewLat = turnFrom[1] + glide(turnBy[1], startSpeed[1], t);
        zoom = t >= 1 ? toZoom : Math.exp(turnFrom[2] + glide(turnBy[2], startSpeed[2], t));
        shiftX = (float) (turnFrom[3] + glide(turnBy[3], startSpeed[3], t));
        shiftY = (float) (turnFrom[4] + glide(turnBy[4], startSpeed[4], t));
        for (int i = 0; i < MOVES; i++) speed[i] = glideSpeed(turnBy[i], startSpeed[i], t) / turnMs;
        if (t >= 1) turnStart = -1;
        else postInvalidateOnAnimation();
    }

    /** Starts a turn from where the globe is, at the speed it has. */
    private void startTurn(double lon, double lat, double zoom, float shiftX, float shiftY) {
        toZoom = zoom;
        double[] from = {viewLon, viewLat, Math.log(this.zoom), this.shiftX, this.shiftY};
        double[] by = {wrap180(lon - viewLon), lat - viewLat, Math.log(zoom) - from[2], shiftX - this.shiftX, shiftY - this.shiftY};
        turnMs = (int) Math.min(LONG_TURN_MS, TURN_MS + 5 * Math.hypot(by[0] * Math.cos(Math.toRadians(lat)), by[1])); // a little longer for a long way
        for (int i = 0; i < MOVES; i++) {
            turnFrom[i] = from[i];
            turnBy[i] = by[i];
            startSpeed[i] = speed[i] * turnMs;
        }
        turnStart = AnimationUtils.currentAnimationTimeMillis();
        turnUnseen = true;
        invalidate();
    }

    /**
     * The panels laid over the globe (siblings in the same parent). The chosen country is centred, and zoomed to fit,
     * in the largest part of the view beside, above or below the one showing, from its real laid-out bounds; when that
     * panel's size changes, the globe moves along.
     */
    void setCovers(int reserve, View... panels) {
        coverReserve = reserve;
        covers = panels;
        for (View p : panels) {
            p.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> coversMoved());
        }
    }

    /** A panel over the globe moved or changed size: the chosen country turns to where is free now, if that changed. */
    void coversMoved() {
        if (!aimedAt.isEmpty() && getWidth() > 0 && !freeArea().equals(aimedAt)) select(selected, isShown() && drawnSinceJump, false);
    }

    /** The view's size, or a TV screen's before it is laid out. */
    private int w() {
        return getWidth() > 0 ? getWidth() : 1920;
    }

    private int h() {
        return getHeight() > 0 ? getHeight() : 1080;
    }

    /** The largest rectangle of the view that the showing panel leaves free (the whole view when none shows). */
    Rect freeArea() {
        int w = w(), h = h();
        free.set(0, 0, w, h);
        for (View p : covers) {
            if (p.getVisibility() != VISIBLE || p.getWidth() == 0) continue;
            // Where it is laid out: moved aside for a moment (beside the menu open over the globe), it leaves the globe
            // still, rather than turning and zooming it away and back each time the menu opens and closes.
            int l = p.getLeft() - getLeft(), t = p.getTop() - getTop(), r = p.getRight() - getLeft(), b = p.getBottom() - getTop();
            r = Math.max(r, l + coverReserve); // narrower, it leaves the globe where it is: a new line of text doesn't move it
            // Right of it, left of it, below, above: the one with the longest shorter side (the country fits that).
            int right = Math.min(w - r, h), left = Math.min(l, h), below = Math.min(w, h - b), above = Math.min(w, t);
            int best = Math.max(Math.max(right, left), Math.max(below, above));
            if (best == right) free.set(r, 0, w, h);
            else if (best == left) free.set(0, 0, l, h);
            else if (best == below) free.set(0, b, w, h);
            else free.set(0, 0, w, t);
            break;
        }
        return free;
    }

    /** A new size (the screen turned, a window resized): aimed again at what's free now. */
    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (!aimedAt.isEmpty() && !freeArea().equals(aimedAt)) select(selected, false, false);
    }

    void setListener(Listener l) {
        listener = l;
    }

    @Override
    protected void onDetachedFromWindow() {
        stepTurn(Long.MAX_VALUE / 2); // there at once: no frames come while it is off screen
        super.onDetachedFromWindow();
    }

    /** @param zones with the time zones inside countries, which only a globe with times needs */
    boolean isLoaded(boolean zones) {
        return loaded && (zonesLoaded || !zones);
    }

    /** Loads the bundled country shapes, and the time zones inside them if asked. Thread-safe and idempotent; only the first call of each does any work. */
    synchronized void load(boolean zones) throws Exception {
        if (!loaded) loadCountries();
        if (zonesLoaded || !zones) return;
        JSONArray zoned = asset("timezones.json");
        for (int i = 0; i < zoned.length(); i++) setZones(byCode.get(zoned.getJSONObject(i).getString("c")), zoned.getJSONObject(i));
        zonesLoaded = true;
    }

    private void loadCountries() throws Exception {
        List<Country> parsed = new ArrayList<>();
        Map<String, Country> map = new HashMap<>();
        JSONArray a = asset("countries.json");
        for (int i = 0; i < a.length(); i++) {
            Country c = country(a.getJSONObject(i));
            parsed.add(c);
            map.put(c.code, c);
        }
        // Enclaves (Lesotho in South Africa) are drawn over the country around them.
        for (int i = 0; i < a.length(); i++) {
            String host = a.getJSONObject(i).optString("e", null);
            if (host != null) parsed.get(i).host = map.get(host);
        }
        countries.clear();
        countries.addAll(parsed);
        byCode.clear();
        byCode.putAll(map);
        loaded = true;
    }

    private JSONArray asset(String name) throws Exception {
        try (InputStream in = getContext().getAssets().open(name)) {
            return new JSONArray(new String(Util.readAll(in, 16 * 1024 * 1024), StandardCharsets.UTF_8));
        }
    }

    /** Gives a country the time zones inside it, from its entry in timezones.json. */
    static void setZones(Country c, JSONObject o) throws org.json.JSONException {
        JSONArray zones = o.getJSONArray("z"), lines = o.getJSONArray("l");
        List<double[]> edges = longEdges(c);
        c.zones = new Zone[zones.length()];
        for (int i = 0; i < c.zones.length; i++) {
            JSONObject z = zones.getJSONObject(i);
            JSONArray rings = z.has("p") ? z.getJSONArray("p") : new JSONArray();
            float[][][] land = new float[3][rings.length()][];
            for (int r = 0; r < rings.length(); r++) {
                JSONArray own = rings.optJSONArray(r);
                if (own != null) {
                    line(own, 0, land, r, edges);
                } else { // a whole ring of the country's
                    land[0][r] = c.px[rings.getInt(r)];
                    land[1][r] = c.py[rings.getInt(r)];
                    land[2][r] = c.pz[rings.getInt(r)];
                }
            }
            c.zones[i] = new Zone(z.getString("z"), z.getDouble("x"), z.getDouble("y"), z.getDouble("r"), land);
        }
        float[][][] borders = new float[3][lines.length()][];
        c.between = new int[lines.length()][];
        for (int i = 0; i < lines.length(); i++) {
            c.between[i] = new int[]{lines.getJSONArray(i).getInt(0), lines.getJSONArray(i).getInt(1)};
            line(lines.getJSONArray(i), 2, borders, i, edges);
        }
        c.bx = borders[0];
        c.by = borders[1];
        c.bz = borders[2];
        c.bCaps = caps(c.bx, c.by, c.bz);
    }

    /**
     * c's edges longer than 3 degrees, such as the United States' along the 49th parallel: from x1, y1, z1 to x2, y2, z2
     * and from lon1, lat1 to lon2, lat2.
     */
    private static List<double[]> longEdges(Country c) {
        List<double[]> out = new ArrayList<>();
        for (int r = 0; r < c.px.length; r++) {
            float[] x = c.px[r], y = c.py[r], z = c.pz[r];
            for (int k = 0, j = x.length - 1; k < x.length; j = k++) {
                if (Math.hypot(Math.hypot(x[k] - x[j], y[k] - y[j]), z[k] - z[j]) < Math.toRadians(3)) continue;
                out.add(new double[]{x[j], y[j], z[j], x[k], y[k], z[k], Math.toDegrees(Math.atan2(y[j], x[j])), Math.toDegrees(Math.asin(z[j])),
                        Math.toDegrees(Math.atan2(y[k], x[k])), Math.toDegrees(Math.asin(z[k]))});
            }
        }
        return out;
    }

    /**
     * Puts a line's points (hundredths of a degree, from index from on) at index at of into's x, y and z, as unit vectors;
     * those on one of edges (see longEdges()) right on the straight line it is drawn as, or a strip would show beside it.
     */
    private static void line(JSONArray line, int from, float[][][] into, int at, List<double[]> edges) throws org.json.JSONException {
        int n = (line.length() - from) / 2;
        for (int axis = 0; axis < 3; axis++) into[axis][at] = new float[n];
        for (int k = 0; k < n; k++) {
            double lon = line.getInt(from + 2 * k) / 100.0, lat = line.getInt(from + 2 * k + 1) / 100.0;
            double[] p = unit(lon, lat);
            for (double[] e : edges) {
                double dx = e[8] - e[6], dy = e[9] - e[7], length = Math.hypot(dx, dy);
                double along = ((lon - e[6]) * dx + (lat - e[7]) * dy) / (length * length);
                if (along <= 0 || along >= 1 || Math.abs((lon - e[6]) * dy - (lat - e[7]) * dx) > 0.02 * length) continue;
                for (int axis = 0; axis < 3; axis++) p[axis] = e[axis] + along * (e[3 + axis] - e[axis]);
            }
            for (int axis = 0; axis < 3; axis++) into[axis][at][k] = (float) p[axis];
        }
    }

    /** A country from its entry in countries.json, with its outline as listed there (see setOutline()). */
    static Country country(JSONObject o) throws org.json.JSONException {
        JSONArray rings = o.getJSONArray("p");
        float[][][] p = new float[3][rings.length()][];
        for (int r = 0; r < rings.length(); r++) line(rings.getJSONArray(r), 0, p, r, java.util.Collections.emptyList());
        Country c = new Country(o.getString("c"), o.getString("n"), o.getDouble("x"), o.getDouble("y"),
                o.getDouble("r"), p[0], p[1], p[2]);
        JSONArray outline = o.optJSONArray("o");
        if (outline != null) {
            int[][] lines = new int[outline.length()][];
            for (int i = 0; i < lines.length; i++) {
                JSONArray line = outline.getJSONArray(i);
                lines[i] = new int[line.length()];
                for (int j = 0; j < lines[i].length; j++) lines[i][j] = line.getInt(j);
            }
            setOutline(c, lines);
        }
        return c;
    }

    /** How finely countries.json gives where an outline starts or ends along an edge: in 10,000ths of it. */
    static final int ALONG = 10_000;

    /**
     * Sets what of c's outline is drawn. Drawn one by one in the list's order, each filled then outlined, a later
     * neighbour's fill hid an earlier one's outline wherever their simplified borders differ; now all the fills are
     * drawn first and then all the outlines in one go, so countries.json lists for each country the parts of its rings
     * that no country drawn after it covers (enclaves count as drawn after the country around them), worked out by
     * GlobeOutlinesTest. Each line is {ring, edge, along, edge, along}: from a point along an edge of the ring (an
     * edge k goes from point k to the next), round the ring to a point along another; {ring} alone means the ring is
     * all covered. Rings not listed are drawn whole.
     */
    static void setOutline(Country c, int[][] lines) {
        List<float[]> xs = new ArrayList<>(), ys = new ArrayList<>(), zs = new ArrayList<>();
        List<Boolean> closed = new ArrayList<>();
        boolean[] listed = new boolean[c.px.length];
        for (int[] line : lines) listed[line[0]] = true;
        for (int r = 0; r < c.px.length; r++) {
            if (listed[r]) continue;
            xs.add(c.px[r]);
            ys.add(c.py[r]);
            zs.add(c.pz[r]);
            closed.add(true);
        }
        for (int[] line : lines) {
            if (line.length == 1) continue;
            float[] px = c.px[line[0]], py = c.py[line[0]], pz = c.pz[line[0]];
            int m = px.length, k0 = line[1], k1 = line[3];
            float s0 = line[2] / (float) ALONG, s1 = line[4] / (float) ALONG;
            int steps = Math.floorMod(k1 - k0, m);
            if (steps == 0 && s1 <= s0) steps = m;
            int count = steps + 1 + (s1 > 0 ? 1 : 0);
            float[] lx = new float[count], ly = new float[count], lz = new float[count];
            int n = 0;
            // From along edge k0, through the points after it up to k1, then along edge k1.
            for (int i = 0; i <= steps; i++) along(px, py, pz, (k0 + i) % m, i == 0 ? s0 : 0, lx, ly, lz, n++);
            if (s1 > 0) along(px, py, pz, k1, s1, lx, ly, lz, n);
            xs.add(lx);
            ys.add(ly);
            zs.add(lz);
            closed.add(false);
        }
        c.ox = xs.toArray(new float[0][]);
        c.oy = ys.toArray(new float[0][]);
        c.oz = zs.toArray(new float[0][]);
        c.oClosed = new boolean[closed.size()];
        for (int i = 0; i < c.oClosed.length; i++) c.oClosed[i] = closed.get(i);
        c.oCaps = caps(c.ox, c.oy, c.oz);
    }

    /** Puts the point s of the way along a ring's edge k (from point k to the next) at index n of lx, ly, lz. */
    private static void along(float[] px, float[] py, float[] pz, int k, float s, float[] lx, float[] ly, float[] lz, int n) {
        int next = (k + 1) % px.length;
        lx[n] = px[k] + s * (px[next] - px[k]);
        ly[n] = py[k] + s * (py[next] - py[k]);
        lz[n] = pz[k] + s * (pz[next] - pz[k]);
    }

    /** Links each country to its menu entry for the current mode; countries without one are dimmed and skipped. */
    void setGroups(Map<String, Group> groupsByIsoCode) {
        setGroups(groupsByIsoCode, null);
    }

    /**
     * @param times how to write the time in these countries (see setPrimeTimesOnly()): with it the globe looks like a map of time
     *              zones (owner, 2026-12-19), each in its colour, with bands on the sea. Null for neither.
     */
    void setGroups(Map<String, Group> groupsByIsoCode, SimpleDateFormat times) {
        for (Country c : countries) c.group = groupsByIsoCode.get(c.code);
        if (selected != null && selected.group == null) selected = null;
        setTimes(times);
        invalidate();
    }

    /**
     * With the Prime time filter on, only prime time's times are written, in Palette.RADIO, and the chosen country's (owner,
     * 2026-12-20); with it off, every country's, all in white: a colour would mean nothing then.
     */
    void setPrimeTimesOnly(boolean only) {
        if (only == primeTimesOnly) return;
        primeTimesOnly = only;
        invalidate();
    }

    /** Tells the times anew, as setGroups() does: prime time, the TV's clock or the countries have changed. */
    void setTimes(SimpleDateFormat times) {
        if (times == null && this.times == null) return;
        boolean comeOrGo = times == null || this.times == null;
        this.times = times;
        timesMinute = Long.MIN_VALUE;
        timeLabels = java.util.Collections.emptyList();
        tellTimes();
        followMinutes();
        if (comeOrGo && selected != null && zonesLoaded && selected.zones != null && !aimedAt.isEmpty()) select(selected, false, false); // closer with them, see targetZoom()
        invalidate();
    }

    /** The index in FILLS for a time zone this many minutes from UTC: whole hours take turns, then half hours, and quarters. */
    static int zoneFill(int offset) {
        int hour = Math.floorDiv(offset, 60), past = Math.floorMod(offset, 60);
        return past == 0 ? ZONE_FILL + Math.floorMod(hour, ZONE_TURNS) : ZONE_BETWEEN + (past == 30 ? Math.floorMod(hour, 2) : 2);
    }

    /** The time in each country that can be chosen, and its time zone's colour; worked out once a minute. */
    private void tellTimes() {
        if (times == null) return;
        long now = PrimeTime.clock.getAsLong(), minute = Math.floorDiv(now, Util.MINUTE_MS);
        if (minute == timesMinute) return;
        timesMinute = minute;
        float density = getResources().getDisplayMetrics().density;
        labelText.setTextSize(13 * density);
        Map<Integer, String> written = new HashMap<>(); // by how far from UTC: far fewer than there are countries
        Set<String> inPrime = PrimeTime.countries();
        List<Label> labels = new ArrayList<>();
        Map<Label, Double> sizes = new HashMap<>();
        for (Country c : countries) {
            String zone = PrimeTime.zone(c.code);
            c.zoneFill = 1;
            if (c.group == null || zone == null) continue;
            int offset = offset(zone, now);
            c.zoneFill = zoneFill(offset);
            if (!showsZones(c)) {
                Label label = timeLabel(c.code, offset, written, now, inPrime.contains(c.code), density, null, true);
                labels.add(label);
                sizes.put(label, c.radiusDeg);
                continue;
            }
            Map<Integer, Zone> largest = new HashMap<>(); // of those with the same time now, such as Arizona's and Denver's in winter
            for (Zone z : c.zones) {
                z.offset = offset(z.id, now);
                z.fill = zoneFill(z.offset);
                Zone other = largest.get(z.offset);
                if (other == null || z.radiusDeg > other.radiusDeg) largest.put(z.offset, z);
            }
            c.zoneFill = c.zones[0].fill;
            Zone main = largest.get(largest.containsKey(offset) ? offset : c.zones[0].offset);
            for (Zone z : largest.values()) {
                Label label = timeLabel(c.code, z.offset, written, now, PrimeTime.in(z.offset, now), density, z, z == main);
                labels.add(label);
                sizes.put(label, z.radiusDeg);
            }
        }
        labels.sort((a, b) -> Double.compare(sizes.get(b), sizes.get(a))); // where two don't fit beside each other, the larger one's
        timeLabels = labels;
        invalidate();
    }

    /** A time zone's minutes from UTC now. */
    private static int offset(String zone, long now) {
        return Math.round(TimeZone.getTimeZone(zone).getOffset(now) / (float) Util.MINUTE_MS);
    }

    private Label timeLabel(String code, int offset, Map<Integer, String> written, long now, boolean prime, float density, Zone zone, boolean main) {
        String text = written.get(offset);
        if (text == null) {
            times.setTimeZone(new java.util.SimpleTimeZone((int) (offset * Util.MINUTE_MS), "there"));
            written.put(offset, text = times.format(new Date(now)));
        }
        float halfW = labelText.measureText(text) / 2 + 7 * density, halfH = 10 * density;
        return new Label(code, text, prime ? PRIME : Color.WHITE, prime ? PRIME : BORDER, labelText.getTextSize(), halfW, halfH,
                1.15f * halfW, 1.4f * halfH, true, prime, zone, main);
    }

    /** Looks at the clock again as the next minute starts, while the globe shows times and is on screen. */
    private void followMinutes() {
        removeCallbacks(minuteTick);
        if (times != null && onScreen && !covered) postDelayed(minuteTick, Util.untilNext(PrimeTime.clock.getAsLong(), Util.MINUTE_MS));
    }

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        onScreen = isVisible;
        seen();
    }

    /** A page opened over all of the globe, or closed again. */
    void setCovered(boolean covered) {
        if (covered == this.covered) return;
        this.covered = covered;
        seen();
    }

    private void seen() {
        if (onScreen && !covered) tellTimes(); // minutes may have passed
        followMinutes();
    }

    void setRanking(List<Map.Entry<String, Long>> ordered) {
        ranking = ordered;
        ranks.clear();
        rankLabels = new ArrayList<>(ordered.size());
        float density = getResources().getDisplayMetrics().density, r = 13 * density;
        for (int i = 0; i < ordered.size(); i++) {
            String code = ordered.get(i).getKey();
            ranks.put(code, i + 1);
            rankLabels.add(new Label(code, Integer.toString(i + 1), Color.WHITE, EXPLORED, (i >= 99 ? 10 : 13) * density,
                    r, r, 1.15f * r, 1.15f * r, false, false, null, true));
        }
        invalidate();
    }

    int rank(String code) {
        return ranks.getOrDefault(code, 0);
    }

    long timeAt(int rank) {
        return ranking.get(rank - 1).getValue();
    }

    boolean hasAnyCountry() {
        for (Country c : countries) if (c.group != null) return true;
        return false;
    }

    Country selected() {
        return selected;
    }

    /** Whether the globe has this country and it can be chosen in this mode. */
    boolean selectable(String code) {
        Country c = byCode.get(code);
        return c != null && c.group != null;
    }

    /** Selects a country by ISO code (falling back to any available one) and turns the globe to it. */
    void selectCode(String code, boolean animate) {
        Country c = byCode.get(code);
        if (c == null || c.group == null) c = selected;
        if (c == null) {
            for (Country k : countries) if (k.group != null) { c = k; break; }
        }
        trail.clear();
        if (c != null) select(c, animate, true);
    }

    /** All countries: no country chosen, the whole earth in view, turned as it is now. An arrow chooses one again. */
    void selectNone(boolean animate) {
        trail.clear();
        select(null, animate, true);
    }

    /**
     * Turns to c, or zooms out to the whole earth for none (All countries); tell says whether it's a new choice (the
     * listener hears it) or the same one re-aimed after a panel moved.
     */
    private void select(Country c, boolean animate, boolean tell) {
        boolean turning = turning(), other = c != selected, had = selected != null;
        stepTurn(AnimationUtils.currentAnimationTimeMillis()); // where a turn under way has got to is where the next starts
        if (!turning) java.util.Arrays.fill(speed, 0);
        selected = c;
        if (other && animate) opening = false;
        boolean exact = exactZoom || opening;
        Rect area = freeArea();
        aimedAt.set(area);
        double tLon = c != null ? c.lon : viewLon, tLat = c != null ? Math.max(-75, Math.min(75, c.lat)) : viewLat;
        double tZoom = c != null ? targetZoom(c, area, closeUp) : wholeEarth(area);
        // The same country again, after a filter or a new list, never jumps to another zoom.
        if (c != null && closeUp && (exactZoom || other)) {
            double own = targetZoom(c, area, false);
            boolean goesOn = !exactZoom && animate && had;
            if (!exactZoom) farZoom = goesOn ? steadyZoom(farZoom, c, area, own) : own; // for the way out again
            double close = closer(farZoom, own, tZoom);
            tZoom = goesOn ? steadyClose(turning ? toZoom : zoom, close, tZoom) : close;
        } else if (c != null && closeUp) tZoom = turning ? toZoom : zoom;
        else if (c != null && exactZoom) tZoom = steadyZoom(farZoom, c, area, tZoom);
        else if (c != null && (animate || !other) && !exact && had) tZoom = steadyZoom(turning ? toZoom : zoom, c, area, tZoom);
        if (other) chosenZoom = Math.max(zoom, tZoom);
        float tShiftX = area.exactCenterX() - w() / 2f, tShiftY = area.exactCenterY() - h() / 2f;
        turnStart = -1;
        if (animate && getWidth() > 0) {
            startTurn(tLon, tLat, tZoom, tShiftX, tShiftY);
        } else {
            viewLon = tLon;
            viewLat = tLat;
            zoom = tZoom;
            shiftX = tShiftX;
            shiftY = tShiftY;
            drawnSinceJump = false;
            invalidate();
        }
        if (tell && listener != null) listener.onSelectionChanged(c);
    }

    /**
     * Zooms so the country fills a comfortable part of the free area, with the land around it: in for Luxembourg, out
     * for Russia, never more than {@link #MAX_ZOOM} (owner, 2026-12-21: half as far in as before, when it went up to 7).
     */
    private double targetZoom(Country c, Rect area, boolean closeUp) {
        double base = baseRadius(w(), h());
        // Closer to one whose time zones show, so that their times have room.
        double wantPx = Math.min(area.width(), area.height()) * (showsZones(c) ? 0.28 : 0.085);
        double r = Math.sin(Math.toRadians(Math.max(c.radiusDeg, 0.3)));
        // Zoomed out all the way (Russia, the United States), the whole globe fits in the free area too.
        double want = wantPx / (base * r);
        // Hold OK's close-up: CLOSE_UP times closer, a small country (held back by MAX_ZOOM) by up to twice as much again
        // (owner, 2026-12-21: a bit more for small countries).
        return Math.max(wholeEarth(area), Math.min(closeUp ? 2 * MAX_ZOOM : MAX_ZOOM, want)) * (closeUp ? CLOSE_UP : 1);
    }

    /**
     * The zoom to go on to a country with from the one there is: the same, as long as the country can be seen well at it, else only as
     * far in or out as that takes. Each country at a zoom of its own had the globe zooming in and out at every hop (owner, 2026-12-30).
     *
     * @param ideal its own zoom, {@link #targetZoom}
     */
    private double steadyZoom(double now, Country c, Rect area, double ideal) {
        double whole = 0.4 * Math.min(area.width(), area.height()) / (baseRadius(w(), h()) * Math.sin(Math.toRadians(Math.min(90, Math.max(c.radiusDeg, 0.3)))));
        return steady(now, ideal, whole, showsZones(c), wholeEarth(area));
    }

    /** @param whole at which all of the country is in view; {@code zones}: the times inside it need their room; {@code least}: at which the whole earth is */
    static double steady(double now, double ideal, double whole, boolean zones, double least) {
        double most = Math.max(ideal, Math.min(2 * ideal, whole)), fewest = Math.max(least, ideal / (zones ? 1.3 : 2));
        return Math.max(fewest, Math.min(most, now));
    }

    /**
     * The close-up from the distance there is: as much closer as the country's own close-up is than its own distance, and
     * never past the closest there is.
     */
    static double closer(double far, double own, double ownClose) {
        return Math.min(2 * MAX_ZOOM * CLOSE_UP, far * ownClose / own);
    }

    /**
     * The close-up to go on to another country with: the one there is, like {@link #steady}, unless the country would be small
     * or large in it. A country's own went in and out at every hop, as a small one comes closer than others (review of 2026-12-30).
     *
     * @param close the close-up from where the globe would be without it; {@code own}: the country's own
     */
    static double steadyClose(double now, double close, double own) {
        return Math.max(Math.min(close, own / 1.3), Math.min(2 * own, now));
    }

    /** While Hold OK's close-up comes or goes: so much closer than it was, and back to that. */
    private boolean exactZoom;
    /** The distance the close-up is taken from: the one there would be without it (review of 2026-12-30: it could come six times closer, and went back to another one). */
    private double farZoom;

    /** The closest the globe zooms in to a country, but for a small one's close-up. */
    static final double MAX_ZOOM = 3.5;

    /** How much closer Hold OK's close-up is than the usual distance (owner, 2026-12-21: 2 was too little). */
    static final double CLOSE_UP = 3;

    /** Whether Hold OK brought the chosen country close (owner, 2026-12-21): until the globe closes. */
    private boolean closeUp;

    boolean closeUp() {
        return closeUp;
    }

    /** Hold OK: {@link #CLOSE_UP} times closer to the chosen country, or back out again; false with none chosen (All countries). */
    boolean toggleCloseUp() {
        if (selected == null) return false;
        if (!closeUp) farZoom = turning() ? toZoom : zoom;
        closeUp = !closeUp;
        exactZoom = true;
        select(selected, true, false);
        exactZoom = false;
        return true;
    }

    /** From opening until the first turn to another country: at the country's own zoom, also when the card beside it finds its place only after that. */
    private boolean opening;

    /** The globe opens at the usual distance again. */
    void farView() {
        closeUp = false;
        opening = true;
    }

    /** Whether a country is drawn as the time zones inside it. */
    private boolean showsZones(Country c) {
        return times != null && zonesLoaded && c.zones != null && c.group != null;
    }

    /** The zoom at which the whole globe fits in the free area. */
    private double wholeEarth(Rect area) {
        return Math.min(1, baseRadius(area.width(), area.height()) / baseRadius(w(), h()));
    }

    private static double baseRadius(int w, int h) {
        return Math.min(w, h) * 0.44;
    }

    /**
     * Moves to the next available country in a screen direction (0 up, 1 right, 2 down, 3 left): see next().
     * The arrow opposite the last hop's undoes it: the next country that way is often another one.
     */
    boolean move(int dir) {
        if (selected == null) { // All countries: the one nearest the middle of the view is chosen first
            Country near = nearestToView();
            if (near != null) select(near, true, true);
            return near != null;
        }
        Hop last = trail.peekLast();
        if (last != null && last.dir == (dir + 2) % 4 && last.from.group != null) {
            trail.removeLast();
            select(last.from, true, true);
            return true;
        }
        Country best = next(countries, selected, dir);
        if (best == null) return false;
        if (trail.size() == TRAIL_MAX) trail.removeFirst();
        trail.addLast(new Hop(selected, dir));
        select(best, true, true);
        return true;
    }

    /** The available country whose centre is nearest the middle of the globe as it is turned now, or null. */
    private Country nearestToView() {
        double[] at = unit(viewLon, viewLat);
        Country best = null;
        double most = -2;
        for (Country c : countries) {
            if (c.group == null) continue;
            double dot = c.lx * at[0] + c.ly * at[1] + c.lz * at[2];
            if (dot > most) {
                most = dot;
                best = c;
            }
        }
        return best;
    }

    /** How far off an arrow a country may lie: within 45° if any is, else wider, so that every one can be reached. */
    private static final double[] CONES = {45, 60, 85};
    /** A country off the arrow by up to this much is still taken if the land of all those within the cone is FAR times as far. */
    private static final double SIDE_CONE = 60, FAR = 6;
    /** A country this many degrees off the arrow counts as twice as far as one straight ahead. */
    private static final double SPREAD = 40;

    /**
     * The available country an arrow (0 up, 1 right, 2 down, 3 left) leads to from one, or null. The globe shows that
     * one centred with north up, so an arrow's direction on screen is the compass bearing, and the globe turns towards
     * the next one's centre: that centre must lie within the cone around the arrow, so the hop goes the arrow's way.
     * Only when the land of every country there is FAR times as far as a neighbour's a little more to the side is that
     * neighbour taken: ▲ from Mongolia is Russia, not Norway beyond it; ◀ from Gibraltar is Portugal, not Antigua.
     *
     * Among them, a country counts as far as the mean of the way to its centre and the way to the nearest piece of its
     * land lying that way, each stretched by how far off the arrow it lies. The land is what the eye sees beside the
     * country shown: ▲ from Mongolia is Russia (whose centre lies far to the west), ▶ from Ireland is Britain rather
     * than the tiny Isle of Man in between. The same arrow pressed again never comes back.
     */
    static Country next(List<Country> countries, Country from, int dir) {
        double lo = Math.toRadians(from.lon), la = Math.toRadians(from.lat);
        double cl = Math.cos(lo), sl = Math.sin(lo), cp = Math.cos(la), sp = Math.sin(la);
        int ux = dir == 1 ? 1 : dir == 3 ? -1 : 0, uy = dir == 0 ? 1 : dir == 2 ? -1 : 0;
        Country best = null;
        double[] at = new double[4]; // turn()'s, for every point looked at
        for (int i = 0; i < CONES.length && best == null; i++) {
            double cone = CONES[i], tanCone = Math.tan(Math.toRadians(cone)), sideCone = Math.max(cone, SIDE_CONE);
            double bestScore = Double.MAX_VALUE, sideScore = Double.MAX_VALUE;
            Country side = null; // the best one within the wider side cone
            double bestLand = 0, sideLand = 0;
            for (Country c : countries) {
                if (c == from || c.group == null) continue;
                double d = distance(from, c);
                if (d < 1e-6) continue;
                // Up and down must go north and south: by a degree, or less between close neighbours (the Caribbean).
                if (uy != 0 && (c.lat - from.lat) * uy < Math.min(1, 0.4 * Math.toDegrees(d))) continue;
                double off = Math.abs(wrap180(bearing(from, c) - dir * 90.0));
                if (off > sideCone) continue;
                double centre = d * stretch(off);
                if (centre / 2 >= (off <= cone ? Math.max(bestScore, sideScore) : sideScore)) continue; // can't win
                double land = nearestLand(c, cl, sl, cp, sp, ux, uy, tanCone, at);
                if (land == Double.MAX_VALUE) continue;
                double score = (land + centre) / 2;
                if (off <= cone && score < bestScore) {
                    bestScore = score;
                    bestLand = land;
                    best = c;
                }
                if (score < sideScore) {
                    sideScore = score;
                    sideLand = land;
                    side = c;
                }
            }
            if (best != null && side != best && bestLand > FAR * sideLand) best = side;
        }
        return best;
    }

    private static double stretch(double degreesOff) {
        double t = degreesOff / SPREAD;
        return 1 + t * t;
    }

    /**
     * How far c's nearest point (outline or centre) within the cone around the arrow (ux, uy on screen) lies from the
     * screen's centre, in radians stretched by how far off the arrow it lies; MAX_VALUE when none does. The centre's
     * longitude and latitude give cl, sl, cp, sp (cosines and sines), as project() takes them.
     */
    private static double nearestLand(Country c, double cl, double sl, double cp, double sp, int ux, int uy, double tanCone,
                                      double[] at) {
        double best = landAt(c.lx, c.ly, c.lz, cl, sl, cp, sp, ux, uy, tanCone, at);
        for (int r = 0; r < c.px.length; r++) {
            float[] xs = c.px[r], ys = c.py[r], zs = c.pz[r];
            for (int k = 0; k < xs.length; k++) best = Math.min(best, landAt(xs[k], ys[k], zs[k], cl, sl, cp, sp, ux, uy, tanCone, at));
        }
        return best;
    }

    private static double landAt(double x, double y, double z, double cl, double sl, double cp, double sp, int ux, int uy,
                                 double tanCone, double[] at) {
        turn(x, y, z, cl, sl, cp, sp, at);
        double east = at[0], north = at[1], depth = at[2], toward = at[3];
        double along = east * ux + north * uy, across = Math.abs(east * uy - north * ux);
        if (along <= 0 || across > tanCone * along) return Double.MAX_VALUE;
        // More than 90° of longitude away, up and down would lead over the pole: north of Canada isn't Scandinavia.
        if (uy != 0 && toward < 0) return Double.MAX_VALUE;
        return Math.atan2(Math.sqrt(east * east + north * north), depth) * stretch(Math.toDegrees(Math.atan(across / along)));
    }

    private static double distance(Country a, Country b) {
        double dot = a.lx * b.lx + a.ly * b.ly + a.lz * b.lz;
        return Math.acos(Math.max(-1, Math.min(1, dot)));
    }

    /** Initial compass bearing from a to b, in degrees (0 = north, 90 = east). */
    private static double bearing(Country a, Country b) {
        double la1 = Math.toRadians(a.lat), la2 = Math.toRadians(b.lat), dl = Math.toRadians(b.lon - a.lon);
        double y = Math.sin(dl) * Math.cos(la2);
        double x = Math.cos(la1) * Math.sin(la2) - Math.sin(la1) * Math.cos(la2) * Math.cos(dl);
        return Math.toDegrees(Math.atan2(y, x));
    }

    private static double wrap180(double d) {
        d = d % 360;
        if (d > 180) d -= 360;
        if (d < -180) d += 360;
        return d;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        long now = AnimationUtils.currentAnimationTimeMillis();
        if (turnUnseen && turning()) turnStart = now;
        turnUnseen = false;
        stepTurn(now);
        drawnSinceJump = true;
        float cx = w / 2f + shiftX, cy = h / 2f + shiftY;
        float R = (float) (baseRadius(w, h) * zoom);
        // Zoomed in, the (opaque) ocean covers the whole view: the sky, its stars and the glow would all be hidden.
        boolean sky = !coversView(cx, cy, R, w, h);
        if (sky) {
            canvas.drawColor(0xFF05080F);
            for (int i = 0; i < stars.length; i += 3) {
                star.setAlpha((int) (255 * stars[i + 2]));
                canvas.drawCircle(stars[i] * w, stars[i + 1] * h, 1.6f, star);
            }
        }

        if (R != shaderR || cx != shaderCx || cy != shaderCy) {
            shaderMatrix.setScale(R, R);
            shaderMatrix.postTranslate(cx, cy);
            oceanShader.setLocalMatrix(shaderMatrix);
            glowShader.setLocalMatrix(shaderMatrix);
            shaderR = R;
            shaderCx = cx;
            shaderCy = cy;
        }
        if (sky) canvas.drawCircle(cx, cy, R * 1.12f, glow);
        canvas.drawCircle(cx, cy, R, ocean);

        double l0 = Math.toRadians(viewLon), p0 = Math.toRadians(viewLat);
        float cl = (float) Math.cos(l0), sl = (float) Math.sin(l0), cp = (float) Math.cos(p0), sp = (float) Math.sin(p0);

        float density = getResources().getDisplayMetrics().density, thin = Math.max(1f, 0.6f * density);
        if (times != null) drawBands(canvas, cx, cy, R, cl, sl, cp, sp, w, h);
        drawGraticule(canvas, cx, cy, R, cl, sl, cp, sp, thin);

        stroke.setStrokeWidth(thin);
        for (int i = 0; i < FILLS.length; i++) {
            lands[i].rewind();
            zones[i].rewind();
            enclaves[i].rewind();
        }
        outlines.rewind();
        for (Country c : countries) {
            // The chosen country, and enclaves of it (Lesotho in South Africa), are drawn after it, over the rest.
            if (c == selected || (c.host != null && c.host == selected) || farSide(c, cl, sl, cp, sp)) continue;
            Path into = (c.host == null ? lands : enclaves)[fillOf(c)];
            for (int r = 0; r < c.px.length; r++) addRing(into, c.px[r], c.py[r], c.pz[r], c.caps, r, true, cx, cy, R, cl, sl, cp, sp, w, h, MIN_STEP);
            if (showsZones(c)) {
                addZones(c, cx, cy, R, cl, sl, cp, sp, w, h, MIN_STEP);
                addBorders(outlines, c, cx, cy, R, cl, sl, cp, sp, w, h, MIN_STEP);
            }
            for (int r = 0; r < c.ox.length; r++) addRing(outlines, c.ox[r], c.oy[r], c.oz[r], c.oCaps, r, c.oClosed[r], cx, cy, R, cl, sl, cp, sp, w, h, MIN_STEP);
        }
        fillAll(canvas, lands, 0);
        fillAll(canvas, zones, 0);
        fillAll(canvas, enclaves, 0);
        if (!outlines.isEmpty()) canvas.drawPath(outlines, stroke);
        chosenArea.setEmpty();
        chosenBounds.setEmpty();
        if (selected != null) {
            boolean zoned = showsZones(selected);
            shape(selected, cx, cy, R, cl, sl, cp, sp, w, h);
            fill.setColor(zoned ? Palette.over(CHOSEN_ZONE, FILLS[fillOf(selected)]) : SELECTED);
            canvas.drawPath(path, fill);
            stroke.setColor(Color.WHITE);
            if (zoned) { // its time zones' colours, lighter than the others', within its white outline
                for (Path zone : zones) zone.rewind();
                addZones(selected, cx, cy, R, cl, sl, cp, sp, w, h, MIN_STEP);
                fillAll(canvas, zones, CHOSEN_ZONE);
                outlines.rewind();
                addBorders(outlines, selected, cx, cy, R, cl, sl, cp, sp, w, h, MIN_STEP);
                canvas.drawPath(outlines, stroke);
            }
            stroke.setStrokeWidth(2f * density);
            canvas.drawPath(path, stroke);
            if (times != null) noteChosenArea(w, h);
            stroke.setColor(BORDER);
            stroke.setStrokeWidth(thin);
            for (Country c : countries) {
                if (c.host != selected || c == selected) continue;
                fill.setColor(FILLS[fillOf(c)]);
                drawCountry(canvas, c, cx, cy, R, cl, sl, cp, sp, w, h);
                if (times != null && !chosenArea.isEmpty()) cutFromChosen(w, h); // Lesotho's border isn't the chosen one's inside
            }
            // Tiny countries (Vatican, Monaco…) would be a few pixels: ring them so the selection is visible.
            float px = (float) Math.sin(Math.toRadians(selected.radiusDeg)) * R;
            if (px < RING_DP * density) {
                marker.setStrokeWidth(2.5f * density);
                float[] p = onScreen(selected, cx, cy, R, cl, sl, cp, sp);
                if (p[2] >= 0) {
                    canvas.drawCircle(p[0], p[1], RING_DP * density, marker);
                    if (times != null) { // the ring is the country's mark: no time over it either
                        float ring = RING_DP * density + marker.getStrokeWidth();
                        ringBox.set((int) (p[0] - ring), (int) (p[1] - ring), (int) Math.ceil(p[0] + ring), (int) Math.ceil(p[1] + ring));
                        chosenArea.op(ringBox, android.graphics.Region.Op.UNION);
                        chosenBounds.union(ringBox.left, ringBox.top, ringBox.right, ringBox.bottom);
                    }
                }
            }
        }
        drawLabels(canvas, times != null ? timeLabels : rankLabels, cx, cy, R, cl, sl, cp, sp, density);
    }

    /**
     * Where the chosen country lies this frame, as path has it drawn: no other country's time goes over it, and its
     * own not where it is too small for one.
     */
    private void noteChosenArea(int w, int h) {
        areaOfPath(chosenArea, chosenBounds, w, h);
    }

    /** Takes the country path has drawn (one inside the chosen country) out of chosenArea. */
    private void cutFromChosen(int w, int h) {
        if (areaOfPath(scratchArea, cutBounds, w, h)) chosenArea.op(scratchArea, android.graphics.Region.Op.DIFFERENCE);
    }

    /** Makes into the part of path on the screen (w by h), and bounds path's bounds; whether any of it is there. */
    private boolean areaOfPath(android.graphics.Region into, RectF bounds, int w, int h) {
        path.computeBounds(bounds, true);
        clipArea.set(Math.max(0, (int) Math.floor(bounds.left)), Math.max(0, (int) Math.floor(bounds.top)),
                Math.min(w, (int) Math.ceil(bounds.right)), Math.min(h, (int) Math.ceil(bounds.bottom)));
        if (!clipArea.isEmpty()) return into.setPath(path, clipArea);
        into.setEmpty();
        return false;
    }

    /** How close the globe came to the chosen country, or was as it was chosen, whichever is closer: what is decided by it stays so. */
    private double chosenZoom = 1;

    /** Half the width c takes on screen with its middle in view, about. */
    private double halfWidth(Country c, double zoom) {
        return Math.sin(Math.toRadians(Math.min(90, c.radiusDeg))) * baseRadius(w(), h()) * zoom;
    }

    /** Whether a box on screen would cover any of the chosen country. */
    private boolean coversChosen(float left, float top, float right, float bottom) {
        // Most labels are nowhere near it: the box around it says so, without asking its outline for each of them
        // at every frame.
        RectF b = chosenBounds;
        if (chosenArea.isEmpty() || right + 1 < b.left || left - 1 > b.right || bottom + 1 < b.top || top - 1 > b.bottom) return false;
        outlineAsks++;
        scratchArea.set((int) left, (int) top, (int) Math.ceil(right), (int) Math.ceil(bottom));
        return scratchArea.op(chosenArea, android.graphics.Region.Op.INTERSECT);
    }

    /**
     * Where the chosen country's own time goes when the country is too small for it, in at: under the country
     * (or the ring round a tiny one), else over it, else to one side (owner, 2026-12-21). Only where none of those has
     * room is it left on the country.
     */
    private void besideChosen(float[] at, float across, float up, float gap) {
        RectF b = chosenBounds;
        if (b.isEmpty()) return;
        float x = at[0], y = at[1];
        if (b.bottom + gap + 2 * up <= getHeight()) at[1] = b.bottom + gap + up;
        else if (b.top - gap - 2 * up >= 0) at[1] = b.top - gap - up;
        else if (b.right + gap + 2 * across <= getWidth()) at[0] = b.right + gap + across;
        else if (b.left - gap - 2 * across >= 0) at[0] = b.left - gap - across;
        if (at[0] != x || at[1] != y) at[0] = Math.max(across, Math.min(getWidth() - across, at[0]));
    }

    /** Whether a label may lie at x, y: wholly on the screen, and a time not over the chosen country unless it is its own. */
    private boolean mayLieAt(Label label, Country c, float x, float y) {
        float across = label.halfW, up = label.halfH;
        if (x < across || x > getWidth() - across || y < up || y > getHeight() - up) return false;
        return !label.time || c == selected || !coversChosen(x - across, y - up, x + across, y + up);
    }

    /** For inTheWay(): the labels' boxes don't matter, only their room. */
    private static final float NO_BOX = Float.NEGATIVE_INFINITY;

    /**
     * Which of the labels placed (the first used floats of placed) one at x, y would be too close to; -1 for none. Too
     * close is inside the oval that both their rooms make, or, for a label that is moved, with their boxes less than a
     * gap apart both ways (boxW and boxH: its half width and height with that gap; NO_BOX for one at its own spot).
     */
    private static int inTheWay(float[] placed, int used, float x, float y, float roomW, float roomH, float boxW, float boxH) {
        for (int o = 0; o < used; o += LABEL) {
            float ax = Math.abs(x - placed[o]), ay = Math.abs(y - placed[o + 1]);
            float dx = ax / (roomW + placed[o + 2]), dy = ay / (roomH + placed[o + 3]);
            if (dx * dx + dy * dy < 1 || ax < boxW + placed[o + 4] && ay < boxH + placed[o + 5]) return o;
        }
        return -1;
    }

    /**
     * Where a label wanted at x, y goes beside those placed, into at: there, or straight away from the one in its way,
     * just far enough for both (out of its oval, and their boxes gap apart) and never more than reach (owner,
     * 2026-12-25: a wide time such as "11:57 AM" left the time zone beside it without its own; now that one moves
     * over the little it takes). False when it fits nowhere that near.
     */
    static boolean fitBeside(float[] placed, int used, float x, float y, float roomW, float roomH, float halfW, float halfH,
                             float reach, float gap, float[] at) {
        at[0] = x;
        at[1] = y;
        int o = inTheWay(placed, used, x, y, roomW, roomH, NO_BOX, NO_BOX);
        if (o < 0) return true;
        float dx = x - placed[o], dy = y - placed[o + 1], ax = Math.abs(dx), ay = Math.abs(dy);
        if (reach <= 0 || ax == 0 && ay == 0) return false;
        double oval = 1 / Math.hypot(dx / (roomW + placed[o + 2]), dy / (roomH + placed[o + 3])); // times as far: out of the oval
        double boxes = Math.min(ax == 0 ? Double.MAX_VALUE : (halfW + gap + placed[o + 4]) / ax,
                ay == 0 ? Double.MAX_VALUE : (halfH + gap + placed[o + 5]) / ay); // their boxes clear one way
        float further = (float) (1.001 * Math.max(oval, boxes) - 1);
        if (Math.hypot(dx * further, dy * further) > reach) return false;
        at[0] = x + dx * further;
        at[1] = y + dy * further;
        return inTheWay(placed, used, at[0], at[1], roomW, roomH, halfW + gap, halfH + gap) < 0;
    }

    /** Times left out for another in their way, until the rest are placed: WAIT floats each (which label, x, y, how far it may move). */
    private float[] waiting = new float[0];
    private static final int WAIT = 4;

    /**
     * The labels that fit beside each other: the chosen country's first, then in their order (the most watched, the
     * largest). Then the times that had another in their way, a little aside where that leaves them room: so none
     * that fits at its own spot gives way to one that doesn't.
     */
    private void drawLabels(Canvas canvas, List<Label> labels, float cx, float cy, float radius, float cl, float sl,
                            float cp, float sp, float density) {
        placedCount = outlineAsks = 0;
        if (labels.isEmpty()) return;
        if (placed.length < LABEL * labels.size()) placed = new float[LABEL * labels.size()];
        int used = 0, selectedIndex = -1, wait = 0;
        if (selected != null) {
            for (int i = 0; i < labels.size() && selectedIndex < 0; i++) if (labels.get(i).main && labels.get(i).code.equals(selected.code)) selectedIndex = i;
        }
        marker.setStrokeWidth(1.5f * density);
        for (int i = -1; i < labels.size(); i++) {
            int index = i < 0 ? selectedIndex : i;
            if (index < 0 || (i >= 0 && index == selectedIndex)) continue;
            Label label = labels.get(index);
            Country c = byCode.get(label.code);
            if (c == null) continue;
            Zone z = label.zone;
            float[] point = z == null ? onScreen(c, cx, cy, radius, cl, sl, cp, sp) : onScreen(z.lx, z.ly, z.lz, cx, cy, radius, cl, sl, cp, sp);
            float x = point[0], y = point[1], across = label.halfW, up = label.halfH, reach = 0;
            if (point[2] <= 0) continue;
            if (label.time) {
                float size = (float) Math.sin(Math.toRadians(Math.min(90, z == null ? c.radiusDeg : z.radiusDeg))) * radius;
                // The chosen country's always has the main one, and those of its other time zones large enough.
                if (primeTimesOnly && c != selected && !label.prime
                        || index != selectedIndex && size * point[2] < (c == selected ? CHOSEN_FIT * across : across)) continue;
                // On a country large enough for a time it stays where it was before it was chosen (owner, 2026-12-30: "I don't
                // like that the timezone for the country I select moves"); one too small for one had none, and gets it beside.
                if (c == selected && z == null && halfWidth(c, chosenZoom) < across) {
                    spot[0] = x;
                    spot[1] = y;
                    besideChosen(spot, across, up, 4 * density);
                    x = spot[0];
                    y = spot[1];
                }
                reach = Math.min(up, size * point[2] / 4); // still on its own land
            }
            if (!mayLieAt(label, c, x, y)) continue;
            if (inTheWay(placed, used, x, y, label.roomW, label.roomH, NO_BOX, NO_BOX) < 0) {
                used = put(canvas, label, c, x, y, used);
            } else if (reach > 0) {
                if (waiting.length < wait + WAIT) waiting = java.util.Arrays.copyOf(waiting, Math.max(4 * WAIT, 2 * waiting.length));
                waiting[wait] = index;
                waiting[wait + 1] = x;
                waiting[wait + 2] = y;
                waiting[wait + 3] = reach;
                wait += WAIT;
            }
        }
        for (int w = 0; w < wait; w += WAIT) {
            Label label = labels.get((int) waiting[w]);
            Country c = byCode.get(label.code);
            if (fitBeside(placed, used, waiting[w + 1], waiting[w + 2], label.roomW, label.roomH, label.halfW, label.halfH,
                    waiting[w + 3], 2 * density, spot) && mayLieAt(label, c, spot[0], spot[1])) {
                used = put(canvas, label, c, spot[0], spot[1], used);
            }
        }
        marker.setColor(Color.WHITE);
    }

    /** Draws a label at x, y and notes it as placed after the first used floats of placed; how many are in use then. */
    private int put(Canvas canvas, Label label, Country c, float x, float y, int used) {
        float across = label.halfW, up = label.halfH;
        placed[used] = x;
        placed[used + 1] = y;
        placed[used + 2] = label.roomW;
        placed[used + 3] = label.roomH;
        placed[used + 4] = across;
        placed[used + 5] = up;
        placedCount = used + LABEL;
        fill.setColor(0xFA101927);
        canvas.drawRoundRect(x - across, y - up, x + across, y + up, up, up, fill);
        boolean plain = label.time && !primeTimesOnly; // prime time's teal only with its filter on
        marker.setColor(c == selected ? Color.WHITE : plain ? BORDER : label.edge);
        canvas.drawRoundRect(x - across, y - up, x + across, y + up, up, up, marker);
        labelText.setColor(plain ? Color.WHITE : label.ink);
        labelText.setTextSize(label.size);
        canvas.drawText(label.text, x, y - (labelText.ascent() + labelText.descent()) / 2, labelText);
        return placedCount;
    }

    private final float[] tmp = new float[3], spot = new float[2];
    private final double[] turned = new double[4];

    /**
     * A unit vector seen from above the point whose longitude and latitude have these cosines and sines (cl, sl, cp,
     * sp), north up: out gets how far east, north and towards the viewer (depth, below 0 on the far side) it lies, and
     * how far towards that point's meridian (below 0 more than 90° of longitude away). The orthographic projection.
     */
    static void turn(double x, double y, double z, double cl, double sl, double cp, double sp, double[] out) {
        double toward = x * cl + y * sl;     // cos(lat) * cos(lon - lon0)
        out[0] = y * cl - x * sl;            // cos(lat) * sin(lon - lon0)
        out[1] = cp * z - sp * toward;
        out[2] = sp * z + cp * toward;
        out[3] = toward;
    }

    /** Orthographic projection of a unit vector; returns (x, y, depth) with depth < 0 on the far side. */
    private float[] project(double x, double y, double z, float cl, float sl, float cp, float sp) {
        turn(x, y, z, cl, sl, cp, sp, turned);
        tmp[0] = (float) turned[0];
        tmp[1] = (float) turned[1];
        tmp[2] = (float) turned[2];
        return tmp;
    }

    /** Where a country's centre is drawn: (x, y) in the view, and its depth (below 0 on the far side). */
    private float[] onScreen(Country c, float cx, float cy, float R, float cl, float sl, float cp, float sp) {
        return onScreen(c.lx, c.ly, c.lz, cx, cy, R, cl, sl, cp, sp);
    }

    private float[] onScreen(double x, double y, double z, float cx, float cy, float R, float cl, float sl, float cp, float sp) {
        float[] p = project(x, y, z, cl, sl, cp, sp);
        p[0] = cx + p[0] * R;
        p[1] = cy - p[1] * R;
        return p;
    }

    /**
     * Where the chosen country is drawn right now, in the view's pixels: its centre (x, y), depth (below 0 on the far
     * side), the radius it's zoomed to fit in, then the globe's own centre (x, y) and radius. Null when none is chosen.
     */
    float[] selectedOnScreen() {
        return selected == null ? null : onScreenNow(selected);
    }

    /** Where a country is drawn right now, as selectedOnScreen() tells it of the chosen one; null before the first layout. */
    float[] onScreenNow(Country c) {
        if (getWidth() == 0) return null;
        double l0 = Math.toRadians(viewLon), p0 = Math.toRadians(viewLat);
        float R = (float) (baseRadius(w(), h()) * zoom), cx = w() / 2f + shiftX, cy = h() / 2f + shiftY;
        float[] p = onScreen(c, cx, cy, R, (float) Math.cos(l0), (float) Math.sin(l0), (float) Math.cos(p0), (float) Math.sin(p0));
        return new float[]{p[0], p[1], p[2], (float) (Math.sin(Math.toRadians(Math.max(c.radiusDeg, 0.3))) * R), cx, cy, R};
    }

    /** Floats a ring takes in Country.caps: see caps(). */
    static final int CAP = 5;
    /**
     * An outline's points closer than this on screen, in pixels, to the last one kept are left out: zoomed out, most of
     * a coast's points fall within a pixel of each other, and leaving them out can't be seen.
     */
    private static final float MIN_STEP = 0.5f;

    /**
     * Each ring's bounding cap, CAP floats a ring: its centre as a unit vector (x, y, z), then the sine of its angular
     * radius and the chord from its centre to its edge (both 2, so it's never skipped, when it's half the globe or more).
     */
    static float[] caps(float[][] px, float[][] py, float[][] pz) {
        float[] caps = new float[px.length * CAP];
        for (int r = 0; r < px.length; r++) {
            float[] xs = px[r], ys = py[r], zs = pz[r];
            int o = r * CAP;
            caps[o + 3] = 2;
            caps[o + 4] = 2;
            double x = 0, y = 0, z = 0;
            for (int k = 0; k < xs.length; k++) {
                x += xs[k];
                y += ys[k];
                z += zs[k];
            }
            double len = Math.sqrt(x * x + y * y + z * z);
            if (len < 1e-9) continue;
            x /= len;
            y /= len;
            z /= len;
            double min = 1; // the cosine of the angle to the farthest point
            for (int k = 0; k < xs.length; k++) min = Math.min(min, x * xs[k] + y * ys[k] + z * zs[k]);
            caps[o] = (float) x;
            caps[o + 1] = (float) y;
            caps[o + 2] = (float) z;
            if (min > 0) {
                caps[o + 3] = (float) (Math.sqrt(1 - min * min) + 1e-4);
                caps[o + 4] = (float) (Math.sqrt(2 * (1 - min)) + 1e-4);
            }
        }
        return caps;
    }

    /** The index in FILLS of the colour c is filled in, when it isn't the chosen one. */
    private int fillOf(Country c) {
        return ranks.containsKey(c.code) ? 2 : c.group == null ? 0 : times != null ? c.zoneFill : 1;
    }

    /** Whether the circle covers the whole view, its anti-aliased edge too. */
    static boolean coversView(float cx, float cy, float R, int w, int h) {
        float dx = Math.max(cx, w - cx), dy = Math.max(cy, h - cy), in = R - 1;
        return in > 0 && dx * dx + dy * dy < in * in;
    }

    /** Adds the land of the time zones inside c to the paths of their colours. */
    private void addZones(Country c, float cx, float cy, float R, float cl, float sl, float cp, float sp, int w, int h, float minStep) {
        for (Zone z : c.zones) {
            for (int r = 0; r < z.px.length; r++) addRing(zones[z.fill], z.px[r], z.py[r], z.pz[r], z.caps, r, true, cx, cy, R, cl, sl, cp, sp, w, h, minStep);
        }
    }

    /** Adds the borders between the time zones inside c, where the time is another on either side now, to into. */
    private void addBorders(Path into, Country c, float cx, float cy, float R, float cl, float sl, float cp, float sp, int w, int h, float minStep) {
        for (int r = 0; r < c.bx.length; r++) {
            if (c.zones[c.between[r][0]].offset == c.zones[c.between[r][1]].offset) continue;
            addRing(into, c.bx[r], c.by[r], c.bz[r], c.bCaps, r, false, cx, cy, R, cl, sl, cp, sp, w, h, minStep);
        }
    }

    /** Fills each colour's countries, one colour after the other, with tint laid over the colours. */
    private void fillAll(Canvas canvas, Path[] byFill, int tint) {
        for (int i = 0; i < FILLS.length; i++) {
            if (byFill[i].isEmpty()) continue;
            fill.setColor(tint == 0 ? FILLS[i] : Palette.over(tint, FILLS[i]));
            canvas.drawPath(byFill[i], fill);
        }
    }

    /** Whether c lies wholly on the far side of the globe. */
    private static boolean farSide(Country c, float cl, float sl, float cp, float sp) {
        double labelDepth = sp * c.lz + cp * (c.lx * cl + c.ly * sl);
        return labelDepth < -Math.sin(Math.toRadians(Math.min(c.radiusDeg, 89)));
    }

    /** Fills c and outlines it (the whole of its rings), on its own, every point kept. */
    private void drawCountry(Canvas canvas, Country c, float cx, float cy, float R, float cl, float sl, float cp, float sp, int w, int h) {
        shape(c, cx, cy, R, cl, sl, cp, sp, w, h);
        canvas.drawPath(path, fill);
        canvas.drawPath(path, stroke);
    }

    /** Makes path the whole of c's rings as they show now, every point kept. */
    private void shape(Country c, float cx, float cy, float R, float cl, float sl, float cp, float sp, int w, int h) {
        path.rewind();
        if (farSide(c, cl, sl, cp, sp)) return;
        for (int r = 0; r < c.px.length; r++) addRing(path, c.px[r], c.py[r], c.pz[r], c.caps, r, true, cx, cy, R, cl, sl, cp, sp, w, h, 0);
    }

    /**
     * Adds a ring (closed) or a line of an outline, where it shows as the globe is turned now, to into, leaving out
     * points within minStep pixels of the last one kept.
     */
    private void addRing(Path into, float[] xs, float[] ys, float[] zs, float[] cap, int r, boolean closed,
                         float cx, float cy, float R, float cl, float sl, float cp, float sp, int w, int h, float minStep) {
        int o = r * CAP;
        float capC = cap[o] * cl + cap[o + 1] * sl, depth = sp * cap[o + 2] + cp * capC;
        if (depth < -cap[o + 3]) return; // all of it on the far side
        if (depth > cap[o + 3]) {
            // All of it on the near side, so on screen within its chord of where its centre is: off screen when zoomed?
            float sx = cx + (cap[o + 1] * cl - cap[o] * sl) * R, sy = cy - (cp * cap[o + 2] - sp * capC) * R, reach = cap[o + 4] * R + 2;
            if (sx + reach < 0 || sx - reach > w || sy + reach < 0 || sy - reach > h) return;
        }
        int least = closed ? 3 : 2;
        int n = projectRing(xs, ys, zs, cx, cy, R, cl, sl, cp, sp, minStep * minStep);
        if (n < 0) return; // none of it on the near side
        // A speck of an island is drawn with every point it has, as before.
        if (n < least && minStep > 0) n = projectRing(xs, ys, zs, cx, cy, R, cl, sl, cp, sp, 0);
        float[] p = ringXY;
        float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        float area = 0;
        for (int k = 0, j = n - 1; k < n; j = k++) {
            float x = p[2 * k], y = p[2 * k + 1];
            if (x < minX) minX = x;
            if (x > maxX) maxX = x;
            if (y < minY) minY = y;
            if (y > maxY) maxY = y;
            area += p[2 * j] * y - x * p[2 * j + 1];
        }
        if (maxX < 0 || minX > w || maxY < 0 || minY > h) return; // off screen when zoomed
        // All rings go round the same way, so where they overlap in one path they add up rather than cancel out.
        if (area >= 0 || !closed) {
            into.moveTo(p[0], p[1]);
            for (int k = 1; k < n; k++) into.lineTo(p[2 * k], p[2 * k + 1]);
        } else {
            into.moveTo(p[2 * n - 2], p[2 * n - 1]);
            for (int k = n - 2; k >= 0; k--) into.lineTo(p[2 * k], p[2 * k + 1]);
        }
        if (closed) into.close();
    }

    /**
     * Projects a ring's points into ringXY, leaving out each within sqrt(minStep2) pixels of the last one kept. Returns
     * how many it kept, or -1 when none of it is on the near side.
     */
    private int projectRing(float[] xs, float[] ys, float[] zs, float cx, float cy, float R,
                            float cl, float sl, float cp, float sp, float minStep2) {
        if (ringXY.length < 2 * xs.length) ringXY = new float[2 * xs.length];
        float[] out = ringXY;
        boolean anyVisible = false;
        int n = 0;
        float lastX = 0, lastY = 0;
        double[] at = turned;
        for (int k = 0; k < xs.length; k++) {
            turn(xs[k], ys[k], zs[k], cl, sl, cp, sp, at);
            float X = (float) at[0], Y = (float) at[1];
            if (at[2] >= 0) {
                anyVisible = true;
            } else {
                // Behind the globe: pin the point to the horizon so the shape is cut off cleanly.
                float len = (float) Math.sqrt(X * X + Y * Y);
                if (len > 1e-6f) {
                    X /= len;
                    Y /= len;
                }
            }
            float sx = cx + X * R, sy = cy - Y * R;
            if (n > 0) {
                float dx = sx - lastX, dy = sy - lastY;
                if (dx * dx + dy * dy < minStep2) continue;
            }
            out[2 * n] = sx;
            out[2 * n + 1] = sy;
            n++;
            lastX = sx;
            lastY = sy;
        }
        return anyVisible ? n : -1;
    }

    /**
     * Every other hour's 15° of longitude, in pieces of 30° of latitude as unit vectors: none is so large that its
     * part behind the globe, pinned to the horizon, could go round it. Made once the globe first shows times.
     */
    private static final class Bands {
        static final float[][] X = new float[12 * 6][], Y = new float[12 * 6][], Z = new float[12 * 6][];
        static final float[] CAPS;

        static {
            int ring = 0;
            for (int west = -180; west < 180; west += 30) {
                for (int south = -90; south < 90; south += 30) fill(ring++, west + 7.5, south);
            }
            CAPS = caps(X, Y, Z);
        }

        /** Round one piece, a point every 5°. */
        private static void fill(int ring, double west, int south) {
            int n = 2 * (3 + 6);
            float[] x = X[ring] = new float[n], y = Y[ring] = new float[n], z = Z[ring] = new float[n];
            for (int i = 0; i < n; i++) {
                int s = 5 * i; // along the bottom, up the east side, back along the top, down the west side
                double[] at = unit(west + (s < 15 ? s : s < 45 ? 15 : s < 60 ? 60 - s : 0), south + (s < 15 ? 0 : s < 45 ? s - 15 : s < 60 ? 30 : 90 - s));
                x[i] = (float) at[0];
                y[i] = (float) at[1];
                z[i] = (float) at[2];
            }
        }
    }

    /** The time zones at sea: every other one a little lighter. */
    private void drawBands(Canvas canvas, float cx, float cy, float R, float cl, float sl, float cp, float sp, int w, int h) {
        path.rewind();
        for (int r = 0; r < Bands.X.length; r++) {
            addRing(path, Bands.X[r], Bands.Y[r], Bands.Z[r], Bands.CAPS, r, true, cx, cy, R, cl, sl, cp, sp, w, h, MIN_STEP);
        }
        fill.setColor(BAND);
        canvas.drawPath(path, fill);
    }

    /** The graticule as unit vectors (x, y, z), a line each: MERIDIANS every 30°, then parallels, a point every 4°. */
    private static final int MERIDIANS = 12;
    private static final float[][] GRID = graticule();

    private static float[][] graticule() {
        List<float[]> lines = new ArrayList<>();
        for (int lon = -180; lon < 180; lon += 30) lines.add(gridLine(lon, true));
        for (int lat = -60; lat <= 60; lat += 30) lines.add(gridLine(lat, false));
        return lines.toArray(new float[0][]);
    }

    private static float[] gridLine(int fixed, boolean meridian) {
        List<Float> p = new ArrayList<>();
        for (int s = -180; s <= 180; s += 4) {
            if (meridian && (s < -90 || s > 90)) continue;
            for (double axis : unit(meridian ? fixed : s, meridian ? s : fixed)) p.add((float) axis);
        }
        float[] a = new float[p.size()];
        for (int i = 0; i < a.length; i++) a[i] = p.get(i);
        return a;
    }

    private void drawGraticule(Canvas canvas, float cx, float cy, float R, float cl, float sl, float cp, float sp, float thin) {
        grid.setStrokeWidth(thin);
        gridPath.rewind();
        for (int l = times != null ? MERIDIANS : 0; l < GRID.length; l++) { // the time zones' bands instead of the meridians
            float[] line = GRID[l];
            boolean pen = false;
            for (int i = 0; i < line.length; i += 3) {
                float[] p = project(line[i], line[i + 1], line[i + 2], cl, sl, cp, sp);
                if (p[2] < 0) {
                    pen = false;
                    continue;
                }
                float sx = cx + p[0] * R, sy = cy - p[1] * R;
                if (!pen) gridPath.moveTo(sx, sy);
                else gridPath.lineTo(sx, sy);
                pen = true;
            }
        }
        canvas.drawPath(gridPath, grid);
    }
}
