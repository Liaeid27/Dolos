package com.limelight;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** One rotation for the console, independent of the current library profile. */
final class Medley {
    static final String KEY = "dolos_medley";
    static final String EXTRA = "dolos.medley.end";
    static final String HISTORY = "dolos.rotation";
    private static final String LAST = "last";
    private static final Random random = new Random();
    private static Session live;

    static int resource(Context c, String name) {
        if (BuildConfig.REMOTE_BUILD || BuildConfig.ROOT_BUILD) return 0;
        return c.getResources().getIdentifier(name, name.startsWith("dolos_hold") ? "drawable" : "raw", c.getPackageName());
    }

    static boolean complete(Context c, String key) {
        if (key == null || !key.matches("dolos_medley_[0-9]+")) return false;
        String suffix = key.substring(KEY.length());
        for (String part : new String[]{KEY, "dolos_hold", "dolos_after", "dolos_down"}) {
            if (resource(c, part + suffix) == 0) return false;
        }
        return true;
    }

    private static String failed(String key) {
        return "failed." + BuildConfig.VERSION_CODE + "." + BuildConfig.PACK_REVISION + "." + key;
    }

    static List<String> pool(Context c) {
        SharedPreferences history = c.getSharedPreferences(HISTORY, 0);
        List<String> films = new ArrayList<>();
        for (String key : c.getResources().getStringArray(R.array.dolos_packages)) {
            if (!films.contains(key) && complete(c, key) && !history.contains(failed(key))) films.add(key);
        }
        return films;
    }

    static boolean available(Context c, String mode) {
        return ("on".equals(mode) || "off".equals(mode)) && !pool(c).isEmpty();
    }

    static String choice(Context c, String mode) {
        SharedPreferences owner = ConsoleHome.appearance(c);
        migrate(owner);
        return owner.getString(mode, available(c, mode) ? KEY : "dolos");
    }

    // Clear only explicit retired IDs. The internal compatibility movie still exists.
    private static void migrate(SharedPreferences owner) {
        for (String slot : new String[]{"on", "off"}) {
            String key = owner.getString(slot, "");
            if (key.matches("dolos|galerie|helm|portikus|signet|stich|maske")) {
                owner.edit().remove(slot).apply();
            }
        }
    }

    // Ages count intervening starts. Negative means unseen. Avoid a global timestamp
    // and saturate the increment so even damaged or very old counters cannot wrap.
    static long older(long age) {
        return age < 0 ? -1 : age == Long.MAX_VALUE ? age : age + 1;
    }

    static double weight(long age, boolean last, int count) {
        if (count > 1 && last) return 0;
        return 1 + Math.log1p(age < 0 ? 2L * count : age);
    }

    static int draw(long[] ages, int last, Random rng) {
        if (ages.length == 0) return -1;
        double total = 0;
        for (int i = 0; i < ages.length; i++) total += weight(ages[i], i == last, ages.length);
        double ticket = rng.nextDouble() * total;
        int eligible = -1;
        for (int i = 0; i < ages.length; i++) {
            double w = weight(ages[i], i == last, ages.length);
            if (w == 0) continue;
            eligible = i;
            if (ticket < w) return i;
            ticket -= w;
        }
        return eligible;
    }

    static final class Session {
        final String id = java.util.UUID.randomUUID().toString();
        final SharedPreferences owner;
        final String startup;
        private String key;
        boolean started, closing;

        Session(Context c, String mode) {
            owner = ConsoleHome.appearance(c);
            startup = mode;
        }

        int part(Context c, String name) {
            return key == null ? 0 : resource(c, name + key.substring(KEY.length()));
        }

        String shutdown() {
            return owner.getString("off", key == null ? "dolos" : KEY);
        }
    }

    // Called on the main thread at launcher entry, before GL probing and video setup.
    // The session itself is process-local: Android may restore an old Intent after a kill.
    static synchronized Session open(Context c) {
        if (live != null) return live;
        Session result = new Session(c, choice(c, "on"));
        live = result;
        List<String> films = pool(c);
        if (films.isEmpty()) return result;
        SharedPreferences h = c.getSharedPreferences(HISTORY, 0);
        long[] ages = new long[films.size()];
        for (int i = 0; i < ages.length; i++) ages[i] = h.getLong(films.get(i), -1);
        int pick = KEY.equals(result.startup)
                ? draw(ages, films.indexOf(h.getString(LAST, "")), random) : -1;
        SharedPreferences.Editor change = h.edit().putString("session", result.id);
        for (int i = 0; i < ages.length; i++) {
            if (i == pick || ages[i] >= 0) change.putLong(films.get(i), i == pick ? 0 : older(ages[i]));
        }
        if (pick >= 0) change.putString(LAST, films.get(pick));
        // A failed durable write must not start an unrecorded rotation.
        if (change.commit() && pick >= 0) result.key = films.get(pick);
        return result;
    }

    // A direct game shortcut can request power-off without ever opening the launcher.
    static synchronized Session closing(Context c) {
        if (live == null) live = new Session(c, "dolos");
        if (live.closing) return null;
        live.closing = true;
        return live;
    }

    static synchronized Session currentSession() { return live; }

    static synchronized void end(Session expected) {
        if (live == expected) live = null;
    }

    static synchronized void quarantine(Context c, Session expected) {
        if (live == expected && expected != null && expected.key != null) {
            c.getSharedPreferences(HISTORY, 0).edit().putBoolean(failed(expected.key), true).apply();
        }
    }

    static synchronized void reject(Context c, Session expected) {
        if (live != expected || expected == null || expected.key == null) return;
        quarantine(c, expected);
        expected.key = null;
    }

    static synchronized int current(Context c, String part) {
        return live == null ? 0 : live.part(c, part);
    }

    // Studio previews never open a session and never advance the random generator.
    private static synchronized int preview(Context c, String part) {
        if (live != null && live.key != null) return live.part(c, part);
        List<String> films = pool(c);
        return films.isEmpty() ? 0 : resource(c, part + films.get(0).substring(KEY.length()));
    }

    static int thumbnail(Context c) { return preview(c, "dolos_hold"); }

    static Uri film(Context c, String mode) {
        int id = preview(c, "off".equals(mode) ? "dolos_down" : KEY);
        return id == 0 ? null : Uri.parse("android.resource://" + c.getPackageName() + "/" + id);
    }
}
