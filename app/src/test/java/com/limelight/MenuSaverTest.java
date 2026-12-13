package com.limelight;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.webkit.ValueCallback;
import android.webkit.WebView;
import android.widget.FrameLayout;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import static android.view.KeyEvent.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28, qualifiers="w960dp-h540dp-land-television", shadows=StudioSettingsTest.NoNativeStreaming.class)
public class MenuSaverTest {
    private Activity activity;
    private FrameLayout root;
    private WebView web;
    private MenuSaver saver;
    private boolean ready, asleep;
    private final MenuSaver.Host state = new MenuSaver.Host() {
        public boolean ready() { return ready; }
        public void sleeping(boolean on) { asleep = on; }
    };

    @Before public void setup() {
        activity = Robolectric.buildActivity(Activity.class).setup().visible().get();
        root = new FrameLayout(activity) {
            @Override public boolean hasWindowFocus() { return true; }
        };
        web = new WebView(activity);
        root.addView(web);
        activity.setContentView(root);
        ready = true;
        // A raw resource id enables the same menu code in tests of both flavors.
        // No real video decoder or active host session is required.
        saver = new MenuSaver(activity, root, web, state, R.raw.orbit);
        saver.foreground(true);
    }

    private ValueCallback<String> probe() {
        assertTrue(shadowOf(web).getLastEvaluatedJavascript().contains("dolosIdle.area"));
        return shadowOf(web).getLastEvaluatedJavascriptCallback();
    }

    private void start() {
        saver.start(true);
        probe().onReceiveValue("\"store\"");
        assertTrue(asleep);
        assertTrue(saver.active());
        assertEquals(2, root.getChildCount());
        assertSame(web, root.getChildAt(0));
    }

    @Test public void fiveMinutesAfterLastInputNotAfterPageLoad() {
        shadowOf(Looper.getMainLooper()).idleFor(299, TimeUnit.SECONDS);
        assertFalse(asleep);
        assertFalse(saver.key(new KeyEvent(ACTION_DOWN, KEYCODE_DPAD_LEFT)));
        shadowOf(Looper.getMainLooper()).idleFor(299, TimeUnit.SECONDS);
        assertFalse(asleep);
        shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS);
        probe().onReceiveValue("\"home\"");
        assertTrue(asleep);
        saver.foreground(false);
        assertFalse(asleep);
        assertFalse(root.getKeepScreenOn());
        assertSame(web, root.getChildAt(0));
        assertEquals(1, root.getChildCount());
    }

    @Test public void backgroundAndLateProbeNeverCoverMenuOrGame() {
        saver.start(false);
        ValueCallback<String> old = probe();
        saver.key(new KeyEvent(ACTION_DOWN, KEYCODE_BUTTON_A));
        old.onReceiveValue("\"store\"");
        assertFalse(asleep);
        saver.start(false);
        ValueCallback<String> stale = probe();
        saver.foreground(false);
        stale.onReceiveValue("\"home\"");
        saver.start(true);
        assertFalse(asleep);
        ready = false;
        saver.foreground(true);
        saver.start(true);
        assertFalse(asleep);
        ready = true;
        saver.start(false);
        probe().onReceiveValue("\"\"");
        assertFalse(asleep); // manual trailer
    }

    @Test public void unavailableAndDisabledModesDoNotTakeOver() {
        saver.foreground(false);
        MenuSaver absent = new MenuSaver(activity, root, web, state, 0);
        absent.foreground(true);
        absent.start(true);
        assertFalse(root.getKeepScreenOn());
        assertFalse(asleep);
        MenuSaver.change(activity, "saverStore");
        saver.foreground(true);
        saver.start(false);
        probe().onReceiveValue("\"store\"");
        assertFalse(asleep);
        ConsoleHome.appearance(activity).edit().putInt("saverDelay", 0).commit();
        saver.reset();
        assertFalse(root.getKeepScreenOn());
        start(); // manual still works when auto is disabled
        assertTrue(saver.back());
        assertFalse(asleep);
        assertFalse(root.getKeepScreenOn());
    }

    @Test public void wakeKeyDownRepeatUpAreNotClicks() {
        for (int code : new int[]{KEYCODE_BUTTON_A, KEYCODE_BUTTON_B, KEYCODE_DPAD_CENTER, KEYCODE_BUTTON_R1}) {
            start();
            assertTrue(saver.key(new KeyEvent(1, 1, ACTION_DOWN, code, 0)));
            assertFalse(asleep);
            assertTrue(saver.key(new KeyEvent(1, 2, ACTION_DOWN, code, 1)));
            assertTrue(saver.key(new KeyEvent(1, 3, ACTION_UP, code, 0)));
            assertFalse(saver.key(new KeyEvent(1, 1, ACTION_DOWN, code, 0)));
            assertFalse(saver.key(new KeyEvent(1, 3, ACTION_UP, code, 0)));
        }
    }

    private boolean move(int axis, float value) {
        MotionEvent.PointerCoords c = new MotionEvent.PointerCoords();
        c.setAxisValue(axis, value);
        MotionEvent e = MotionEvent.obtain(0, 1, MotionEvent.ACTION_MOVE, 1,
                new MotionEvent.PointerProperties[]{new MotionEvent.PointerProperties()},
                new MotionEvent.PointerCoords[]{c}, 0, 0, 1, 1, 7, 0, InputDevice.SOURCE_JOYSTICK, 0);
        try { return saver.motion(e); } finally { e.recycle(); }
    }

    @Test public void ignoreDriftAndSwallowHeldAxesUntilNeutral() {
        for (int axis : new int[]{MotionEvent.AXIS_X, MotionEvent.AXIS_HAT_Y, MotionEvent.AXIS_RTRIGGER}) {
            start();
            assertTrue(move(axis, .08f));
            assertTrue(asleep);
            assertTrue(move(axis, 1f));
            assertFalse(asleep);
            assertTrue(move(axis, 1f));
            assertTrue(move(axis, 0));
            assertFalse(move(axis, 1f));
        }
    }

    @Test public void failedDecoderReturnsToMountedWebView() {
        start();
        shadowOf(Looper.getMainLooper()).idleFor(10, TimeUnit.SECONDS);
        assertFalse(asleep);
        assertEquals(1, root.getChildCount());
        assertSame(web, root.getChildAt(0));
    }

    @Test public void preferencesArePerProfileAndAllowlisted() throws Exception {
        SharedPreferences owner = ConsoleHome.appearance(activity);
        assertEquals(5, MenuSaver.delay(owner));
        MenuSaver.change(activity, "saverDelay");
        MenuSaver.change(activity, "saverMusic");
        MenuSaver.change(activity, "other");
        assertFalse(owner.contains("other"));
        assertEquals(10, MenuSaver.delay(owner));
        assertFalse(owner.getBoolean("saverMusic", true));
        activity.getSharedPreferences("profiles", 0).edit().putInt("active", 1).commit();
        JSONObject state = new JSONObject();
        MenuSaver.describe(activity, state);
        assertTrue(state.getBoolean("saverMusic"));
        assertEquals(5, state.getInt("saverDelay"));
        if (BuildConfig.REMOTE_BUILD) assertFalse(state.getBoolean("saverAvailable"));
    }

    @Test public void settingsConsumesFirstShoulderBeforeCategoryDispatch() {
        ConsoleStudio studio = Robolectric.buildActivity(ConsoleStudio.class).setup().visible().get();
        ReflectionHelpers.setField(studio, "saver", saver);
        start();
        assertTrue(studio.dispatchKeyEvent(new KeyEvent(ACTION_DOWN, KEYCODE_BUTTON_R1)));
        assertFalse(asleep);
        assertTrue(studio.dispatchKeyEvent(new KeyEvent(ACTION_UP, KEYCODE_BUTTON_R1)));
        WebView settings = ReflectionHelpers.getField(studio, "web");
        String script = shadowOf(settings).getLastEvaluatedJavascript();
        assertTrue(script == null || !script.contains("nextCategory"));
        assertTrue(studio.dispatchKeyEvent(new KeyEvent(ACTION_DOWN, KEYCODE_BUTTON_R1)));
        assertTrue(studio.dispatchKeyEvent(new KeyEvent(ACTION_UP, KEYCODE_BUTTON_R1)));
        assertTrue(shadowOf(settings).getLastEvaluatedJavascript().contains("nextCategory"));
    }
}
