package app.worldtv;

import android.app.ActivityManager;
import android.content.Context;
import android.net.TrafficStats;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;

import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Device status: the TV's own readings (CPU, memory, network, storage, heat), for a tile like Stream health's.
 * It is sampled only while the tile shows. Only what the TV really tells is shown; the rest is left out.
 */
final class DeviceStatus {
    /** How often it is sampled while it shows: the TV's state moves slower than a stream's. */
    static final long EVERY_MS = 2000;
    /** Across from Stream health's, and on the side no pop-up covers. */
    static final String DEFAULT_CORNER = "bottom-left";
    /** What barely moves (free storage, the kind of network, the picture sent to the TV) is looked up this often. */
    static final long SLOW_MS = 30_000;

    enum State {
        NORMAL("Normal", StreamHealth.State.PLAYING.color), WARM("Warm", StreamHealth.State.LOADING.color),
        LOW_MEMORY("Low on memory", StreamHealth.State.BUFFERING.color), HOT("Hot", StreamHealth.State.ERROR.color);

        final String label;
        final int color;

        State(String label, int color) {
            this.label = label;
            this.color = color;
        }
    }

    private long cpuMs = -1, cpuAt, rx = -1, rxAt, slowAt = -1;
    /** The TV refused /proc/loadavg once: it isn't asked again (the system logs each refusal). */
    private static volatile boolean noLoad;
    private String storage = "", network = "", display = "";
    State state = State.NORMAL;
    /** Each reading's name, in the menu language, and its value, in the order they show. */
    final Map<String, String> rows = new LinkedHashMap<>();

    /** Reads the TV once, into {@link #state} and {@link #rows}. */
    void sample(Context c) {
        rows.clear();
        long now = SystemClock.uptimeMillis();
        int cores = Runtime.getRuntime().availableProcessors();
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mem = new ActivityManager.MemoryInfo();
        if (am != null) am.getMemoryInfo(mem);
        int thermal = -1;
        float headroom = Float.NaN;
        if (Build.VERSION.SDK_INT >= 29) {
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            if (pm != null) thermal = pm.getCurrentThermalStatus();
            // How near the TV is to slowing itself down (1 = there); its temperatures themselves aren't open to apps.
            if (pm != null && Build.VERSION.SDK_INT >= 30) headroom = pm.getThermalHeadroom(0);
        }
        state = state(mem.lowMemory, thermal);

        rows.put(I18n.t("Device"), join(Diagnostics.model(), Diagnostics.android()));
        long cpu = android.os.Process.getElapsedCpuTime();
        int share = cpuMs < 0 ? -1 : cpuPercent(cpu - cpuMs, now - cpuAt, cores);
        cpuMs = cpu;
        cpuAt = now;
        String avg = noLoad ? null : read("/proc/loadavg");
        if (avg == null) noLoad = true;
        rows.put(I18n.t("CPU"), join(share < 0 ? "" : share + "%", load(avg), I18n.f("%d cores", cores)));
        long rss = vmRss(read("/proc/self/status"));
        rows.put(I18n.t("Memory"), join(rss > 0 ? I18n.f("Using %s", Stats.formatBytes(rss)) : "",
                mem.totalMem > 0 ? I18n.f("%1$s free of %2$s", Stats.formatBytes(mem.availMem), Stats.formatBytes(mem.totalMem)) : ""));
        Runtime rt = Runtime.getRuntime();
        rows.put(I18n.t("Java heap"), I18n.f("%1$s of %2$s", Stats.formatBytes(rt.totalMemory() - rt.freeMemory()), Stats.formatBytes(rt.maxMemory())));
        if (slowAt < 0 || now - slowAt > SLOW_MS) {
            storage = I18n.f("%s free", Stats.formatBytes(Diagnostics.freeStorage(c)));
            network = network(Diagnostics.networkKinds());
            int[] mode = Diagnostics.outputMode(c);
            display = mode == null ? "" : join(mode[0] + "×" + mode[1], mode[2] + " Hz");
            slowAt = now;
        }
        long got = TrafficStats.getUidRxBytes(android.os.Process.myUid());
        String down = rx < 0 || got < 0 ? "" : down(got - rx, now - rxAt);
        rx = got;
        rxAt = now;
        rows.put(I18n.t("Network"), join(network, down));
        rows.put(I18n.t("Storage"), storage);
        rows.put(I18n.t("Display"), display);
        if (thermal >= 0) rows.put(I18n.t("Heat"), join(I18n.t(heat(thermal)), nearLimit(headroom)));
        rows.values().removeIf(String::isEmpty);
    }

    /** Hidden: the next sample starts new spans, and looks up again what it kept. */
    void suspend() {
        cpuMs = rx = slowAt = -1;
    }

    /** Worst first: too hot, low on memory, warm, else normal. */
    static State state(boolean lowMemory, int thermal) {
        if (thermal >= 2) return State.HOT;
        if (lowMemory) return State.LOW_MEMORY;
        return thermal == 1 ? State.WARM : State.NORMAL;
    }

    /** Android's thermal status (0 none … 6 shutdown) in words. */
    static String heat(int thermal) {
        switch (thermal) {
            case 0: return State.NORMAL.label;
            case 1: return State.WARM.label;
            case 2: return State.HOT.label;
            case 3: return "Very hot";
            default: return "Too hot";
        }
    }

    /** Thermal headroom (0 cool … 1 where the TV slows itself down) as "48% of its limit"; "" when the TV can't tell. */
    static String nearLimit(float headroom) {
        if (Float.isNaN(headroom) || headroom <= 0) return "";
        return I18n.f("%s of its limit", Math.min(999, Math.round(headroom * 100)) + "%");
    }

    /** WorldTV's share of all the cores (0 to 100) over a span: {@code cpuMs} of processor time in {@code wallMs}; -1 for no span. */
    static int cpuPercent(long cpuMs, long wallMs, int cores) {
        if (wallMs <= 0 || cpuMs < 0 || cores <= 0) return -1;
        return (int) Math.min(100, Math.round(100.0 * cpuMs / ((double) wallMs * cores)));
    }

    private static final Pattern LOAD = Pattern.compile("^\\s*(\\d+(?:\\.\\d+)?)\\s");
    private static final Pattern RSS = Pattern.compile("(?m)^VmRSS:\\s+(\\d+)\\s+kB");

    /** "Load 6.7" from /proc/loadavg's first number (the last minute's), or "" when it can't be read. */
    static String load(String loadavg) {
        Matcher m = loadavg == null ? null : LOAD.matcher(loadavg);
        return m != null && m.find() ? I18n.f("Load %s", String.format(Locale.ROOT, "%.1f", Double.parseDouble(m.group(1)))) : "";
    }

    /** The memory WorldTV holds now (its resident set), from /proc/self/status; 0 when it isn't there. */
    static long vmRss(String status) {
        Matcher m = status == null ? null : RSS.matcher(status);
        return m != null && m.find() ? Long.parseLong(m.group(1)) * 1024 : 0;
    }

    /** {@code bytes} received over {@code ms} as "6.40 Mbps down"; "" for no span. */
    static String down(long bytes, long ms) {
        if (ms <= 0 || bytes < 0) return "";
        return I18n.f("%s down", StreamHealth.rate(Math.round(bytes * 8000.0 / ms)));
    }

    /**
     * The networks the TV is on ("Ethernet", "Wi-Fi / VPN"), "Not connected" for none, and "" when it can't tell
     * or is on a network of a kind it has no name for.
     */
    static String network(List<String> kinds) {
        if (kinds == null) return "";
        if (kinds.isEmpty()) return I18n.t("Not connected");
        List<String> named = new java.util.ArrayList<>(kinds);
        named.remove(Diagnostics.OTHER_NETWORK);
        return String.join(Channel.BETWEEN, named);
    }

    /** The parts that have something, " · " between. */
    static String join(String... parts) {
        StringBuilder b = new StringBuilder();
        for (String p : parts) if (p != null && !p.isEmpty()) Channel.sep(b, Channel.KINDS_TIGHT).append(p);
        return b.toString();
    }

    /**
     * How far (down is +) a tile of readings moves from where it is laid out so that it covers none of
     * {@code others}, starting {@code start} from there: whatever is in its way it steps past, leaving that one's
     * gap, going away from its corner ({@code up} from a bottom corner, down from a top one). So in Stream health's
     * corner Device status is below it at the top and above it at the bottom, and Stream health stays where it is.
     * With {@code gaps}, coming nearer to something than its gap counts as being in its way (Device status);
     * without, only covering it does (Stream health and the streams' names, as it always was at the top).
     * {@code tile} is {left, top, right, bottom}; each of the others {left, top, right, bottom, gap}.
     */
    static float clear(float[] tile, float start, boolean up, List<float[]> others, boolean gaps) {
        float move = start;
        for (int pass = 0; pass <= others.size(); pass++) { // each pass steps past one more, at least
            boolean moved = false;
            for (float[] o : others) {
                float near = gaps ? o[4] : 0;
                if (o[0] >= tile[2] || o[2] <= tile[0]) continue; // beside it
                if (o[1] - near >= tile[3] + move || o[3] + near <= tile[1] + move) continue; // clear of it
                move = up ? o[1] - o[4] - tile[3] : o[3] + o[4] - tile[1];
                moved = true;
            }
            if (!moved) break;
        }
        return move;
    }

    /**
     * Where Device status goes, as {sideways, down} from where it is laid out, or null while there is no room for
     * it. First in its own column, stepping past what is in its way ({@link #clear}). When that leaves the room
     * ({@code room}: {left, top, right, bottom}), as in multi-view's narrow column of small streams with their
     * names up, it goes beside everything in that column instead, toward the middle of the screen ({@code right}:
     * its corner is a right one), and steps past what is in its way there.
     */
    static float[] place(float[] tile, float start, boolean up, boolean right, List<float[]> others, float gap, float[] room) {
        float down = clear(tile, start, up, others, true);
        if (fits(tile, down, room[1], room[3])) return new float[]{0, down};
        float edge = right ? tile[0] : tile[2];
        for (float[] o : others) {
            if (o[0] >= tile[2] || o[2] <= tile[0]) continue; // not in its column
            edge = right ? Math.min(edge, o[0]) : Math.max(edge, o[2]);
        }
        float sideways = right ? edge - gap - tile[2] : edge + gap - tile[0];
        float[] moved = {tile[0] + sideways, tile[1], tile[2] + sideways, tile[3]};
        if (moved[0] < room[0] || moved[2] > room[2]) return null;
        down = clear(moved, start, up, others, true);
        return fits(moved, down, room[1], room[3]) ? new float[]{sideways, down} : null;
    }

    /** Whether the tile, moved so, is whole between {@code ceiling} and {@code floor} (the screen's top and its bottom, or a bar's top). */
    static boolean fits(float[] tile, float move, float ceiling, float floor) {
        return tile[1] + move >= ceiling && tile[3] + move <= floor;
    }

    /** The widest Device status gets on a screen this wide: half of it, so tiles in two corners of a row never meet. */
    static int maxWidth(int screen, int margin, int gap) {
        return Math.max(0, (screen - 2 * margin - gap) / 2);
    }

    /** A small file's text, or null when the app may not read it. */
    private static String read(String path) {
        try (FileInputStream in = new FileInputStream(path)) {
            byte[] b = new byte[4096];
            int n = in.read(b);
            return n <= 0 ? null : new String(b, 0, n, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }
}
