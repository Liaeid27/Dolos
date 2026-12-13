package com.limelight;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.Toast;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Only owned by the two foreground menu activities. No stream or global input hooks. */
final class MenuSaver {
    interface Host {
        boolean ready();
        void sleeping(boolean asleep);
    }

    private static final int[] DELAYS = {0, 1, 3, 5, 10, 15, 30};
    private static final String[] FLAGS = {"saverHome", "saverStore", "saverSettings", "saverMusic"};
    private final Activity activity;
    private final FrameLayout root;
    private final WebView web;
    private final Host host;
    private final int clip;
    private final Handler timer = new Handler(Looper.getMainLooper());
    private final Runnable idle = () -> start(false);
    private final Set<String> wakeKeys = new HashSet<>();
    private boolean foreground, swallowTouch, manual;
    private final Set<Integer> wakeAxes = new HashSet<>();
    private int generation;
    private SaverFilm film;

    MenuSaver(Activity activity, FrameLayout root, WebView web, Host host) {
        this(activity, root, web, host, resource(activity));
    }

    MenuSaver(Activity activity, FrameLayout root, WebView web, Host host, int clip) {
        this.activity = activity;
        this.root = root;
        this.web = web;
        this.host = host;
        this.clip = clip;
    }

    static int resource(Context c) {
        return BuildConfig.REMOTE_BUILD ? 0 :
                c.getResources().getIdentifier("dolos_saver", "raw", c.getPackageName());
    }

    static int delay(SharedPreferences prefs) {
        int value = prefs.getInt("saverDelay", 5);
        for (int d : DELAYS) if (value == d) return value;
        return 5;
    }

    static void describe(Context c, JSONObject state) throws JSONException {
        SharedPreferences prefs = ConsoleHome.appearance(c);
        state.put("saverAvailable", resource(c) != 0).put("saverDelay", delay(prefs));
        for (String flag : FLAGS) state.put(flag, prefs.getBoolean(flag, true));
    }

    static void change(Context c, String key) {
        SharedPreferences prefs = ConsoleHome.appearance(c);
        if ("saverDelay".equals(key)) {
            int current = delay(prefs);
            for (int i = 0; i < DELAYS.length; i++) {
                if (DELAYS[i] == current) {
                    prefs.edit().putInt(key, DELAYS[(i + 1) % DELAYS.length]).apply();
                    return;
                }
            }
        } else if (Arrays.asList(FLAGS).contains(key)) {
            prefs.edit().putBoolean(key, !prefs.getBoolean(key, true)).apply();
        }
    }

    void foreground(boolean on) {
        foreground = on;
        if (!on) {
            wakeKeys.clear();
            wakeAxes.clear();
            swallowTouch = false;
        }
        stop();
    }

    void focus(boolean hasFocus) {
        if (hasFocus) reset();
        else stop();
    }

    void reset() {
        ++generation; // invalidate outstanding JS probes (a key may have just arrived)
        timer.removeCallbacks(idle);
        timer.removeCallbacks(probeTimeout);
        if (clip == 0 || film != null) return;
        SharedPreferences prefs = ConsoleHome.appearance(activity);
        int minutes = delay(prefs);
        boolean area = activity instanceof ConsoleStudio ? prefs.getBoolean("saverSettings", true) :
                prefs.getBoolean("saverHome", true) || prefs.getBoolean("saverStore", true);
        boolean armed = foreground && root.hasWindowFocus() && area && minutes > 0;
        // Don't let Android TV's ambient mode win a race against our idle timer.
        root.setKeepScreenOn(armed);
        if (armed) timer.postDelayed(idle, minutes * 60000L);
    }

    private boolean eligible() {
        Medley.Session session = Medley.currentSession();
        return foreground && root.hasWindowFocus() && !activity.isFinishing() && host.ready()
                && root.isShown() && (session == null || !session.closing);
    }

    void start(boolean requested) {
        if (clip == 0 || film != null) return;
        timer.removeCallbacks(idle);
        if (!eligible()) { reset(); return; }
        final int request = ++generation;
        timer.postDelayed(probeTimeout, 5000);
        web.evaluateJavascript("window.dolosIdle && window.dolosIdle.area()", value -> {
            if (request != generation || !eligible()) return;
            timer.removeCallbacks(probeTimeout);
            String key = "\"home\"".equals(value) ? "saverHome" :
                    "\"store\"".equals(value) ? "saverStore" :
                    "\"settings\"".equals(value) ? "saverSettings" : null;
            SharedPreferences prefs = ConsoleHome.appearance(activity);
            if (key == null) { reset(); return; } // e.g. a user-selected trailer
            if (!requested && (delay(prefs) == 0 || !prefs.getBoolean(key, true))) {
                // Activity on a different page will arm the timer again.
                root.setKeepScreenOn(false);
                return;
            }
            manual = requested;
            film = new SaverFilm(activity, clip, prefs.getBoolean("saverMusic", true), this::failed);
            host.sleeping(true);
            web.evaluateJavascript("window.dolosIdle.sleep()", null);
            root.setKeepScreenOn(true);
            root.addView(film, new FrameLayout.LayoutParams(-1, -1));
            film.begin();
        });
    }

    private final Runnable probeTimeout = () -> { if (!active()) reset(); };

    boolean active() { return film != null; }

    private void failed() {
        if (!active()) return;
        boolean notify = manual && foreground;
        stop();
        if (notify) Toast.makeText(activity, "Bildschirmschoner nicht abspielbar.", Toast.LENGTH_SHORT).show();
    }

    private void stop() {
        timer.removeCallbacks(probeTimeout);
        if (film != null) {
            SaverFilm current = film;
            film = null;
            current.dispose();
            root.removeView(current);
            // Queue a final catalog refresh before restoring WebView focus.
            host.sleeping(false);
            web.evaluateJavascript("window.dolosIdle && window.dolosIdle.wake(" + foreground + ")", null);
        }
        reset();
    }

    boolean back() {
        if (!active()) return false;
        stop();
        return true;
    }

    boolean key(KeyEvent event) {
        if (clip == 0) return false;
        String id = event.getDeviceId() + ":" + event.getKeyCode();
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0)
            wakeKeys.remove(id); // a previous device may have disappeared before key-up
        if (wakeKeys.contains(id)) {
            if (event.getAction() == KeyEvent.ACTION_UP) wakeKeys.remove(id);
            reset();
            return true;
        }
        if (!active()) { reset(); return false; }
        if (event.getAction() == KeyEvent.ACTION_DOWN) wakeKeys.add(id);
        stop();
        return true;
    }

    boolean touch(MotionEvent e) {
        if (clip == 0) return false;
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) swallowTouch = active();
        boolean eat = swallowTouch || active();
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) swallowTouch = false;
        if (active()) stop(); else reset();
        return eat;
    }

    private static final int[] AXES = {MotionEvent.AXIS_X, MotionEvent.AXIS_Y, MotionEvent.AXIS_Z,
            MotionEvent.AXIS_RZ, MotionEvent.AXIS_HAT_X, MotionEvent.AXIS_HAT_Y,
            MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_BRAKE, MotionEvent.AXIS_GAS};

    boolean motion(MotionEvent event) {
        if (clip == 0) return false;
        if (event.isFromSource(InputDevice.SOURCE_JOYSTICK)) {
            float magnitude = 0;
            for (int axis : AXES) magnitude = Math.max(magnitude, Math.abs(event.getAxisValue(axis)));
            int device = event.getDeviceId();
            if (wakeAxes.contains(device)) {
                if (magnitude < .36f) wakeAxes.remove(device);
                return true; // do not pass through even a held direction or trigger
            }
            if (magnitude < .60f) return active(); // controller noise never resets idle
            if (active()) {
                wakeAxes.add(device);
                stop();
                return true;
            }
            reset();
        } else if (event.getActionMasked() == MotionEvent.ACTION_SCROLL ||
                event.getActionMasked() == MotionEvent.ACTION_HOVER_MOVE ||
                event.getActionMasked() == MotionEvent.ACTION_BUTTON_PRESS) {
            if (active()) { stop(); return true; }
            reset();
        }
        return false;
    }
}
