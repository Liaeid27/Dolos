package com.limelight;

import java.io.IOException;
import org.json.JSONObject;

/** Choose a manifest, never trust it for installation. APK hash, package and signer are checked separately. */
final class UpdateSources {
    static boolean valid(JSONObject m, boolean lan) {
        if (m == null || (lan && m.has("url"))) return false;
        Object build = m.opt("version");
        if (!(build instanceof Integer || build instanceof Long)) return false;
        long v = m.optLong("version", -1);
        if (lan && v == 0) return true;
        Object size = m.opt("size");
        return v > 0 && v <= 999999999L && (size instanceof Integer || size instanceof Long) &&
                m.optLong("size") > 0 && m.optLong("size") <= 256L * 1024 * 1024 &&
                m.optString("sha256").matches("[a-f0-9]{64}") &&
                (lan || m.optString("url").startsWith("https://github.com/"));
    }

    static JSONObject choose(JSONObject github, JSONObject lan) throws IOException {
        if (!valid(github, false)) github = null;
        if (!valid(lan, true)) lan = null;
        if (lan != null && (github == null || lan.optInt("version") > github.optInt("version"))) return lan;
        if (github != null) return github;
        throw new IOException("Kein Update-Dienst erreichbar. Verbindung pr\u00fcfen.");
    }
}
