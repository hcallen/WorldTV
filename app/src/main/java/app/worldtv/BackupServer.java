package app.worldtv;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;

/**
 * Lightweight local Wi-Fi HTTP server used only while Settings → Backup & restore is open.
 * Lets a phone or computer download/upload a JSON backup, or another TV sync directly over LAN.
 */
final class BackupServer {
    static final int DEFAULT_PORT = 8765;

    private final SharedPreferences prefs;
    private final Runnable onRestored;
    private volatile ServerSocket server;
    private volatile boolean running;
    private int port = DEFAULT_PORT;

    BackupServer(SharedPreferences prefs, Runnable onRestored) {
        this.prefs = prefs;
        this.onRestored = onRestored;
    }

    int start() throws IOException {
        stop();
        ServerSocket ss;
        try {
            ss = new ServerSocket(DEFAULT_PORT);
        } catch (IOException e) {
            ss = new ServerSocket(0);
        }
        final ServerSocket bound = ss;
        server = bound;
        port = bound.getLocalPort();
        running = true;
        Thread t = new Thread(() -> {
            while (running) {
                try {
                    Socket sock = bound.accept();
                    new Thread(() -> handle(sock), "wtv-backup-req").start();
                } catch (IOException ignored) {
                    if (!running) break;
                }
            }
        }, "wtv-backup");
        t.setDaemon(true);
        t.start();
        return port;
    }

    void stop() {
        running = false;
        ServerSocket ss = server;
        server = null;
        if (ss != null) {
            try {
                ss.close();
            } catch (IOException ignored) {
            }
        }
    }

    int port() {
        return port;
    }

    private void handle(Socket sock) {
        try (Socket s = sock) {
            s.setSoTimeout(10000);
            InputStream in = new BufferedInputStream(s.getInputStream());
            OutputStream out = s.getOutputStream();
            String requestLine = readLine(in);
            if (requestLine == null || requestLine.isEmpty()) return;
            String[] parts = requestLine.split(" ");
            if (parts.length < 2) return;
            String method = parts[0];
            String path = parts[1].split("\\?")[0];
            int contentLength = 0;
            String line;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                int colon = line.indexOf(':');
                if (colon > 0 && line.substring(0, colon).trim().equalsIgnoreCase("Content-Length")) {
                    try {
                        contentLength = Integer.parseInt(line.substring(colon + 1).trim());
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            if ("GET".equals(method) && "/backup.json".equals(path)) {
                byte[] body = exportBackup(prefs).getBytes(StandardCharsets.UTF_8);
                writeResponse(out, "200 OK", "application/json; charset=utf-8",
                        "Content-Disposition: attachment; filename=\"worldtv-backup.json\"\r\n", body);
            } else if ("POST".equals(method) && "/restore".equals(path)) {
                if (contentLength <= 0 || contentLength > 4 * 1024 * 1024) {
                    writeResponse(out, "400 Bad Request", "application/json", "", "{\"ok\":false,\"error\":\"Invalid size\"}".getBytes(StandardCharsets.UTF_8));
                    return;
                }
                byte[] buf = readExact(in, contentLength);
                String json = new String(buf, StandardCharsets.UTF_8);
                try {
                    importBackup(prefs, json);
                    writeResponse(out, "200 OK", "application/json", "", "{\"ok\":true}".getBytes(StandardCharsets.UTF_8));
                    if (onRestored != null) onRestored.run();
                } catch (JSONException e) {
                    writeResponse(out, "400 Bad Request", "application/json", "", "{\"ok\":false,\"error\":\"Invalid backup file\"}".getBytes(StandardCharsets.UTF_8));
                }
            } else if ("GET".equals(method) && "/".equals(path)) {
                byte[] body = HTML_PAGE.getBytes(StandardCharsets.UTF_8);
                writeResponse(out, "200 OK", "text/html; charset=utf-8", "", body);
            } else {
                writeResponse(out, "404 Not Found", "text/plain", "", "Not found".getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException ignored) {
        }
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') break;
            if (b != '\r') buf.write(b);
            if (buf.size() > 8192) break;
        }
        return b == -1 && buf.size() == 0 ? null : buf.toString("UTF-8");
    }

    private static byte[] readExact(InputStream in, int len) throws IOException {
        byte[] buf = new byte[len];
        int pos = 0;
        while (pos < len) {
            int n = in.read(buf, pos, len - pos);
            if (n < 0) break;
            pos += n;
        }
        if (pos == len) return buf;
        byte[] slim = new byte[pos];
        System.arraycopy(buf, 0, slim, 0, pos);
        return slim;
    }

    private static void writeResponse(OutputStream out, String status, String contentType, String extraHeaders, byte[] body)
            throws IOException {
        String header = "HTTP/1.1 " + status + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + extraHeaders
                + "Connection: close\r\n\r\n";
        out.write(header.getBytes(StandardCharsets.UTF_8));
        out.write(body);
        out.flush();
    }

    /** Exports settings, favorites, custom channels/stations, recents and stats as JSON. */
    static String exportBackup(SharedPreferences prefs) {
        JSONObject root = new JSONObject();
        try {
            root.put("app", "WorldTV");
            root.put("version", 1);
            JSONObject settings = new JSONObject();
            for (Map.Entry<String, ?> e : prefs.getAll().entrySet()) {
                String k = e.getKey();
                if (k != null && k.startsWith("set_") && e.getValue() instanceof String) {
                    settings.put(k, e.getValue());
                }
            }
            root.put("settings", settings);
            root.put("favorites", new JSONArray(prefs.getString("favorites", "[]")));
            root.put("custom", new JSONArray(prefs.getString("custom", "[]")));
            root.put("recents", new JSONArray(prefs.getString("recents", "[]")));
            String st = prefs.getString("stats", null);
            if (st != null && !st.isEmpty()) root.put("stats", new JSONObject(st));
            return root.toString(2);
        } catch (JSONException e) {
            return root.toString();
        }
    }

    /** Validates and restores settings, favorites, custom channels/stations, recents and stats. */
    static void importBackup(SharedPreferences prefs, String raw) throws JSONException {
        JSONObject root = new JSONObject(raw);
        if (!"WorldTV".equals(root.optString("app")) && !root.has("settings") && !root.has("favorites")) {
            throw new JSONException("Not a WorldTV backup");
        }
        SharedPreferences.Editor ed = prefs.edit();
        JSONObject settings = root.optJSONObject("settings");
        if (settings != null) {
            for (Iterator<String> it = settings.keys(); it.hasNext(); ) {
                String k = it.next();
                if (k.startsWith("set_") && settings.opt(k) instanceof String) {
                    ed.putString(k, settings.optString(k));
                }
            }
        }
        JSONArray favs = root.optJSONArray("favorites");
        if (favs != null) ed.putString("favorites", favs.toString());
        JSONArray custom = root.optJSONArray("custom");
        if (custom != null) ed.putString("custom", custom.toString());
        JSONArray recents = root.optJSONArray("recents");
        if (recents != null) ed.putString("recents", recents.toString());
        JSONObject st = root.optJSONObject("stats");
        if (st != null) ed.putString("stats", st.toString());
        ed.commit();
    }

    /** Downloads a backup JSON from another TV's IP/address (e.g. "192.168.1.216" or full URL). */
    static String fetchFromTv(String address) throws IOException {
        String a = address.trim();
        if (a.isEmpty()) throw new IOException("Empty address");
        String url;
        if (a.startsWith("http://") || a.startsWith("https://")) {
            url = a.endsWith(".json") ? a : (a.endsWith("/") ? a + "backup.json" : a + "/backup.json");
        } else if (a.contains(":")) {
            url = "http://" + a + "/backup.json";
        } else {
            url = "http://" + a + ":" + DEFAULT_PORT + "/backup.json";
        }
        return Http.getString(url);
    }

    /** Returns this TV's local IPv4 address (e.g. 192.168.1.216), or null if offline. */
    static String localIp() {
        try {
            String fallback = null;
            Enumeration<NetworkInterface> ifs = NetworkInterface.getNetworkInterfaces();
            while (ifs != null && ifs.hasMoreElements()) {
                NetworkInterface ni = ifs.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        String ip = addr.getHostAddress();
                        if (ip != null && ip.startsWith("192.168.")) return ip;
                        if (fallback == null) fallback = ip;
                    }
                }
            }
            return fallback;
        } catch (Exception e) {
            return null;
        }
    }

    private static final String HTML_PAGE = "<!doctype html><html><head><meta charset='utf-8'>"
            + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
            + "<title>WorldTV Backup &amp; Restore</title>"
            + "<style>body{font-family:system-ui,sans-serif;background:#0D1117;color:#E6EDF3;margin:0;padding:24px;}"
            + ".card{max-width:480px;margin:0 auto;background:#161B22;border:1px solid #30363D;border-radius:12px;padding:24px;}"
            + "h1{margin:0 0 8px;font-size:22px;}p{color:#8B949E;font-size:14px;line-height:1.5;}"
            + "a.btn,button{display:inline-block;background:#3B82F6;color:#fff;border:0;border-radius:8px;padding:12px 18px;"
            + "font-size:15px;font-weight:600;text-decoration:none;cursor:pointer;margin-top:8px;}"
            + "hr{border:0;border-top:1px solid #30363D;margin:22px 0;}input[type=file]{color:#E6EDF3;margin:8px 0;display:block;}"
            + "#msg{margin-top:12px;font-size:14px;color:#58A6FF;}</style></head><body><div class='card'>"
            + "<h1>WorldTV Backup &amp; Restore</h1>"
            + "<p>Back up or restore your Settings, Favorites, My channels / stations, Recent and Stats.</p>"
            + "<a class='btn' href='/backup.json'>Download backup (.json)</a>"
            + "<hr><h2 style='margin:0 0 6px;font-size:17px'>Restore from file</h2>"
            + "<input id='f' type='file' accept='.json,application/json'>"
            + "<button onclick='send()'>Upload &amp; restore</button><div id='msg'></div></div>"
            + "<script>async function send(){const f=document.getElementById('f').files[0];"
            + "const m=document.getElementById('msg');if(!f){m.textContent='Choose a .json backup file first.';return;}"
            + "m.textContent='Uploading…';const t=await f.text();"
            + "const r=await fetch('/restore',{method:'POST',headers:{'Content-Type':'application/json'},body:t});"
            + "m.textContent=r.ok?'Restored! WorldTV is reloading on your TV.':'Could not restore that file.';}"
            + "</script></body></html>";
}
