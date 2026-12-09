package app.worldtv;

import org.json.JSONObject;

import java.util.Locale;

final class Util {
    private Util() {}

    /** Emoji flag for a two-letter country code. */
    static String flag(String code) {
        if (code == null || code.length() != 2) return "🌐";
        String c = code.toUpperCase(Locale.US);
        if (c.equals("UK")) c = "GB";
        char a = c.charAt(0), b = c.charAt(1);
        if (a < 'A' || a > 'Z' || b < 'A' || b > 'Z') return "🌐";
        return new String(Character.toChars(0x1F1E6 + (a - 'A'))) + new String(Character.toChars(0x1F1E6 + (b - 'A')));
    }

    /** JSON string value, "" when missing or null (org.json's optString turns null into "null"). */
    static String opt(JSONObject o, String key) {
        Object v = o.opt(key);
        return (v == null || v == JSONObject.NULL) ? "" : v.toString();
    }

    static String optNull(JSONObject o, String key) {
        String s = opt(o, key).trim();
        return s.isEmpty() ? null : s;
    }
}
