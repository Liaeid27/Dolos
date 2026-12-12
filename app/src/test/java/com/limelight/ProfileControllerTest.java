package com.limelight;

import android.app.AlertDialog;
import android.app.Dialog;
import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.EditText;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.util.ReflectionHelpers.ClassParameter;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import static android.view.KeyEvent.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28, qualifiers="w960dp-h540dp-land-television", shadows=StudioSettingsTest.NoNativeStreaming.class)
public class ProfileControllerTest {
    private AppView activity;
    private ConsoleHome home;

    @Before public void setup() {
        Application app=RuntimeEnvironment.getApplication();
        shadowOf(app).declareComponentUnbindable(new ComponentName(app,
                com.limelight.computers.ComputerManagerService.class));
        Intent intent=new Intent().putExtra("afterGame",true)
                .putExtra(AppView.UUID_EXTRA,"paired-test").putExtra(AppView.NAME_EXTRA,"Wohnzimmer");
        activity=Robolectric.buildActivity(AppView.class,intent).setup().visible().get();
        home=ReflectionHelpers.getField(activity,"home");
        WebView web=home.console.web;
        shadowOf(web).getWebViewClient().onPageFinished(web,"https://aster.invalid/index.html");
        shadowOf(web).getLastEvaluatedJavascriptCallback().onReceiveValue("true");
        assertTrue(home.console.ready);
        View root=activity.getWindow().getDecorView();
        root.measure(View.MeasureSpec.makeMeasureSpec(960,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(540,View.MeasureSpec.EXACTLY));
        root.layout(0,0,960,540);
        // Robolectric's WebView provider is stubbed. Focus the actual Android View as in MedleyLauncherTest.
        web.setRight(960);
        web.setBottom(540);
        assertTrue((Boolean)org.robolectric.shadow.api.Shadow.directlyOn(web,View.class,"requestFocus",
                ClassParameter.from(int.class,View.FOCUS_FORWARD),ClassParameter.from(android.graphics.Rect.class,null)));
        assertTrue(web.hasFocus());
    }

    private Dialog open() {
        WebView web=home.console.web;
        assertTrue(activity.dispatchKeyEvent(pad(ACTION_DOWN,KEYCODE_BUTTON_A,0)));
        assertTrue(activity.dispatchKeyEvent(pad(ACTION_UP,KEYCODE_BUTTON_A,0)));
        assertTrue(shadowOf(web).getLastEvaluatedJavascript().contains("el.click()"));
        // Robolectric does not run JS; feed the profile button's URL into the real WebViewClient.
        assertTrue(shadowOf(web).getWebViewClient().shouldOverrideUrlLoading(web,"aster://profile/0"));
        shadowOf(Looper.getMainLooper()).idle();
        Dialog d=ShadowDialog.getLatestDialog();
        assertTrue(d.isShowing());
        return d;
    }

    private static KeyEvent pad(int action,int code,int flags) {
        return new KeyEvent(1,2,action,code,0,0,7,0,flags,InputDevice.SOURCE_GAMEPAD);
    }

    private static View decor(Dialog d) {
        return d.getWindow().getDecorView();
    }

    private static void press(Dialog d,int code) {
        decor(d).dispatchKeyEvent(pad(ACTION_DOWN,code,0));
        decor(d).dispatchKeyEvent(pad(ACTION_UP,code,0));
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void axis(Dialog d,int axis,float value) {
        MotionEvent.PointerCoords c=new MotionEvent.PointerCoords();
        c.setAxisValue(axis,value);
        MotionEvent e=MotionEvent.obtain(0,1,MotionEvent.ACTION_MOVE,1,
                new MotionEvent.PointerProperties[]{new MotionEvent.PointerProperties()},
                new MotionEvent.PointerCoords[]{c},0,0,1,1,7,0,InputDevice.SOURCE_JOYSTICK,0);
        try { assertTrue(decor(d).dispatchGenericMotionEvent(e)); }
        finally { e.recycle(); }
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void focused(Dialog d,String text) {
        View focus=decor(d).findFocus();
        assertTrue("Unexpected focus: "+focus,focus instanceof Button);
        assertEquals(text,((Button)focus).getText().toString());
    }

    @Test public void hatAndLeftStickMoveTheActualFocusAndASelectsOnce() {
        Dialog d=open();
        focused(d,"Standard");
        axis(d,MotionEvent.AXIS_HAT_Y,1);
        axis(d,MotionEvent.AXIS_HAT_Y,1);
        focused(d,"Spieler 2");
        axis(d,MotionEvent.AXIS_HAT_Y,0);
        axis(d,MotionEvent.AXIS_Y,.8f);
        focused(d,"Spieler 3");
        axis(d,MotionEvent.AXIS_Y,0);
        press(d,KEYCODE_BUTTON_A);
        assertFalse(d.isShowing());
        assertEquals(2,home.profile);
        assertEquals(2,home.profiles().getInt("active",-1));
    }

    @Test public void dpadAndBOrCanceledADoNotSwitchOrLaunch() {
        Dialog d=open();
        press(d,KEYCODE_DPAD_DOWN);
        press(d,KEYCODE_DPAD_DOWN);
        press(d,KEYCODE_DPAD_UP);
        focused(d,"Spieler 2");
        decor(d).dispatchKeyEvent(pad(ACTION_DOWN,KEYCODE_BUTTON_A,0));
        decor(d).dispatchKeyEvent(pad(ACTION_UP,KEYCODE_BUTTON_A,FLAG_CANCELED));
        assertTrue(d.isShowing());
        press(d,KEYCODE_BUTTON_B);
        assertFalse(d.isShowing());
        assertFalse(home.profiles().contains("active"));
        assertFalse(activity.isFinishing());
        assertNull(shadowOf(activity).peekNextStartedActivity());
    }

    @Test public void remoteCenterAndBackStillWork() {
        Dialog d=open();
        for(int code:new int[]{KEYCODE_DPAD_DOWN,KEYCODE_DPAD_CENTER}) {
            decor(d).dispatchKeyEvent(new KeyEvent(ACTION_DOWN,code));
            decor(d).dispatchKeyEvent(new KeyEvent(ACTION_UP,code));
            shadowOf(Looper.getMainLooper()).idle();
        }
        assertFalse(d.isShowing());
        assertEquals(1,home.profile);
        d=open();
        decor(d).dispatchKeyEvent(new KeyEvent(ACTION_DOWN,KEYCODE_BACK));
        decor(d).dispatchKeyEvent(new KeyEvent(ACTION_UP,KEYCODE_BACK));
        assertFalse(d.isShowing());
        assertEquals(1,home.profile);
    }

    @Test public void orphanReleaseAndFocusChangesCannotSelectAnotherPlayer() {
        Dialog d=open();
        decor(d).dispatchKeyEvent(pad(ACTION_UP,KEYCODE_BUTTON_A,0));
        assertTrue(d.isShowing());
        decor(d).dispatchKeyEvent(pad(ACTION_DOWN,KEYCODE_BUTTON_A,0));
        press(d,KEYCODE_DPAD_DOWN);
        decor(d).dispatchKeyEvent(pad(ACTION_UP,KEYCODE_BUTTON_A,0));
        assertTrue(d.isShowing());
        focused(d,"Spieler 2");
        assertFalse(home.profiles().contains("active"));
        press(d,KEYCODE_BUTTON_A);
        assertEquals(1,home.profile);
    }

    @Test public void studioReturnAndBInNameEditorDoNotPersistAnUnconfirmedName() {
        activity.onActivityResult(7323,AppView.RESULT_OK,new Intent().putExtra("destination","profile"));
        shadowOf(Looper.getMainLooper()).idle();
        Dialog d=ShadowDialog.getLatestDialog();
        press(d,KEYCODE_DPAD_UP);
        focused(d,"Standard");
        for (int i=0;i<5;i++) press(d,KEYCODE_DPAD_DOWN);
        focused(d,"Profil umbenennen");
        press(d,KEYCODE_BUTTON_A);
        Dialog rename=ShadowDialog.getLatestDialog();
        assertTrue(decor(rename).findFocus() instanceof EditText);
        press(rename,KEYCODE_BUTTON_A);
        InputMethodManager ime=(InputMethodManager)activity.getSystemService(Context.INPUT_METHOD_SERVICE);
        assertTrue(shadowOf(ime).isSoftInputVisible());
        EditText input=(EditText)decor(rename).findFocus();
        ime.hideSoftInputFromWindow(input.getWindowToken(),0);
        input.setText("Verwerfen");
        press(rename,KEYCODE_DPAD_DOWN);
        press(rename,KEYCODE_DPAD_RIGHT);
        focused(rename,"Speichern");
        press(rename,KEYCODE_DPAD_LEFT);
        focused(rename,"Abbrechen");
        press(rename,KEYCODE_DPAD_UP);
        assertSame(input,decor(rename).findFocus());
        press(rename,KEYCODE_BUTTON_B);
        assertFalse(rename.isShowing());
        assertFalse(home.profiles().contains("name0"));
        assertFalse(home.link.prefs().contains("pendingName0"));
    }

    @Test public void renameButtonsAcceptJoystickAndGamepadWithoutChangingSlot() {
        Dialog d=open();
        for(int i=0;i<4;i++)press(d,KEYCODE_DPAD_DOWN);
        focused(d,"Profil umbenennen");
        press(d,KEYCODE_BUTTON_A);
        AlertDialog rename=(AlertDialog)ShadowDialog.getLatestDialog();
        assertTrue(rename.isShowing());
        assertTrue(decor(rename).findFocus() instanceof EditText);
        ((EditText)decor(rename).findFocus()).setText("Gast");
        axis(rename,MotionEvent.AXIS_HAT_Y,1);
        axis(rename,MotionEvent.AXIS_HAT_Y,0);
        focused(rename,"Abbrechen");
        press(rename,KEYCODE_DPAD_RIGHT);
        focused(rename,"Speichern");
        press(rename,KEYCODE_BUTTON_A);
        assertEquals("Gast",home.profileName(0));
        assertEquals("Gast",home.link.prefs().getString("pendingName0",null));
        assertEquals(0,home.profile);
        assertFalse(rename.isShowing());
    }
}
