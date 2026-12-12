package com.limelight;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.webkit.ValueCallback;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Scanner;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import static android.view.KeyEvent.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28, qualifiers="land-television", shadows=StudioSettingsTest.NoNativeStreaming.class)
public class LauncherRecoveryTest {
    private static final String INDEX="https://aster.invalid/index.html";

    private Catalog create(Activity activity) {
        ConsoleHome home=new ConsoleHome(activity,"Wohnzimmer",new ConsoleHome.Actions() {
            public void play(AppView.AppObject game) { fail("unexpected launch"); }
            public void quit() { fail("unexpected quit"); }
        });
        activity.setContentView(home);
        return home.console;
    }

    private ValueCallback<String> check(WebView web) {
        WebViewClient client=shadowOf(web).getWebViewClient();
        client.onPageStarted(web,INDEX,null);
        client.onPageFinished(web,INDEX);
        assertTrue(shadowOf(web).getLastEvaluatedJavascript().contains("dolosCatalogReady"));
        return shadowOf(web).getLastEvaluatedJavascriptCallback();
    }

    private void click(Dialog dialog,String text) {
        ArrayList<View> buttons=new ArrayList<>();
        dialog.getWindow().getDecorView().findViewsWithText(buttons,text,View.FIND_VIEWS_WITH_TEXT);
        assertEquals(1,buttons.size());
        assertTrue(buttons.get(0).performClick());
    }

    @Test public void brokenPageRetriesOnceThenOffersUpdateWithoutTheBrokenWebView(){
        Activity activity=Robolectric.buildActivity(Activity.class).setup().get();
        Catalog catalog=create(activity);
        WebView web=catalog.web;
        check(web).onReceiveValue("false");
        assertFalse(catalog.ready);
        assertEquals(1,shadowOf(web).getReloadInvocations());
        check(web).onReceiveValue("null");
        assertFalse(catalog.ready);
        assertEquals(1,shadowOf(web).getReloadInvocations());
        Dialog sheet=ShadowDialog.getLatestDialog();
        assertTrue(sheet.isShowing());
        click(sheet,"Systemupdate");
        Intent intent=shadowOf(activity).getNextStartedActivity();
        assertEquals(ConsoleStudio.class.getName(),intent.getComponent().getClassName());
        assertEquals("updates",intent.getStringExtra("section"));
        assertTrue(sheet.isShowing());
        click(sheet,"Erneut versuchen");
        assertEquals(2,shadowOf(web).getReloadInvocations());
        assertFalse(sheet.isShowing());
        check(web).onReceiveValue("true");
        assertTrue(catalog.ready);
    }

    @Test public void stalePageOrDisposedCatalogNeverBecomesReady(){
        Activity activity=Robolectric.buildActivity(Activity.class).setup().get();
        Catalog catalog=create(activity);
        ValueCallback<String> first=check(catalog.web);
        ValueCallback<String> replacement=check(catalog.web);
        first.onReceiveValue("true");
        assertFalse(catalog.ready);
        catalog.dispose();
        replacement.onReceiveValue("true");
        assertFalse(catalog.ready);
        assertEquals(0,shadowOf(catalog.web).getReloadInvocations());
    }

    private String read(String name) throws Exception {
        try(InputStream in=RuntimeEnvironment.getApplication().getAssets().open("catalog/"+name);
                Scanner reader=new Scanner(in,"UTF-8").useDelimiter("\\A")) {
            return reader.next();
        }
    }

    @Test public void mergedFlavorHasTheActualControlsBeforeInitialization() throws Exception {
        String index=read("index.html"), script=read("catalog.js");
        for(String id:new String[]{"quick","actionsKey","center","gameOptions","pairPad"})
            assertTrue(id,index.contains("id=\""+id+"\""));
        for(String dep:new String[]{"catalog.js","store-media.js","manage.js","tv-keyboard.js"})
            assertTrue(dep,index.contains("src=\""+dep+"\""));
        assertTrue(script.contains("window.dolosCatalogReady=true"));
        assertEquals(BuildConfig.REMOTE_BUILD,index.contains("remote-media.js"));
        assertEquals(BuildConfig.REMOTE_BUILD,index.contains("hls-light.js"));
    }

    @Test public void appCodeIsNotCachedAndRecoveryPreservesAppearanceAndHost() {
        WebResourceResponse r=Catalog.packagedCode("text/javascript",new ByteArrayInputStream(new byte[0]));
        assertEquals("no-store",r.getResponseHeaders().get("Cache-Control"));
        Activity activity=Robolectric.buildActivity(Activity.class).setup().get();
        SharedPreferences owner=ConsoleHome.appearance(activity);
        owner.edit().putString("theme","enhanced").putString("on","deck_test")
                .putString("off","orbit").putInt("menuBinding",2).commit();
        SharedPreferences studio=activity.getSharedPreferences("studio",Context.MODE_PRIVATE);
        studio.edit().putString("lastUuid","fixture").putString("lastHost","Wohnzimmer").commit();
        SharedPreferences rotation=activity.getSharedPreferences(Medley.HISTORY,Context.MODE_PRIVATE);
        rotation.edit().putString("last","dolos_medley_07").putLong("dolos_medley_12",3L).commit();
        SharedPreferences pairing=activity.getSharedPreferences("dolos-control-fixture",Context.MODE_PRIVATE);
        pairing.edit().putString("cert","fixture-cert").commit();
        Catalog catalog=create(activity);
        check(catalog.web).onReceiveValue("false");
        check(catalog.web).onReceiveValue("true");
        assertTrue(catalog.ready);
        assertEquals("enhanced",owner.getString("theme",null));
        assertEquals("deck_test",owner.getString("on",null));
        assertEquals("orbit",owner.getString("off",null));
        assertEquals(2,owner.getInt("menuBinding",-1));
        assertEquals("fixture",studio.getString("lastUuid",null));
        assertEquals("Wohnzimmer",studio.getString("lastHost",null));
        assertEquals("fixture-cert",pairing.getString("cert",null));
        assertEquals("dolos_medley_07",rotation.getString("last",null));
        assertEquals(3L,rotation.getLong("dolos_medley_12",-1));
    }

    private static void press(Activity activity,int key) {
        assertTrue(activity.dispatchKeyEvent(new KeyEvent(ACTION_DOWN,key)));
        assertTrue(activity.dispatchKeyEvent(new KeyEvent(ACTION_UP,key)));
        shadowOf(android.os.Looper.getMainLooper()).idle();
    }

    @Test public void setupAcceptsGamepadAndCanReturnWithoutStartingDiscovery() {
        SetupGuide guide=Robolectric.buildActivity(SetupGuide.class).setup().visible().get();
        View root=guide.getWindow().getDecorView();
        int exact=View.MeasureSpec.EXACTLY;
        root.measure(View.MeasureSpec.makeMeasureSpec(1280,exact),View.MeasureSpec.makeMeasureSpec(720,exact));
        root.layout(0,0,1280,720);
        shadowOf(android.os.Looper.getMainLooper()).idle();
        assertTrue(ConsoleDock.isTV(guide));
        assertNotNull("TV needs initial focus",root.findFocus());
        assertEquals("Eingabe testen",((android.widget.Button)root.findFocus()).getText().toString());
        press(guide,KEYCODE_BUTTON_A);
        ArrayList<View> feedback=new ArrayList<>();
        root.findViewsWithText(feedback,"Eingabe erkannt",View.FIND_VIEWS_WITH_TEXT);
        assertEquals(1,feedback.size());
        for(int i=0;i<2;i++) {
            View next=root.findFocus().focusSearch(View.FOCUS_DOWN);
            assertNotNull(next);
            assertTrue(next.requestFocusFromTouch());
        }
        assertEquals("Weiter",((android.widget.Button)root.findFocus()).getText().toString());
        press(guide,KEYCODE_BUTTON_A);
        ArrayList<View> connect=new ArrayList<>();
        root.findViewsWithText(connect,"PC verbinden",View.FIND_VIEWS_WITH_TEXT);
        assertEquals(1,connect.size());
        press(guide,KEYCODE_BUTTON_B);
        assertFalse(guide.isFinishing());
        assertEquals("Eingabe testen",((android.widget.Button)root.findFocus()).getText().toString());
    }

    @Test public void selectIsAtomicAndCanceledActionsDoNotClick() {
        Activity activity=Robolectric.buildActivity(Activity.class).setup().get();
        Catalog catalog=create(activity);
        check(catalog.web).onReceiveValue("true");
        for(int key:new int[]{KEYCODE_BUTTON_A,KEYCODE_DPAD_CENTER}) {
            String before=shadowOf(catalog.web).getLastEvaluatedJavascript();
            assertTrue(catalog.handleShortcut(new KeyEvent(ACTION_DOWN,key)));
            assertTrue(catalog.handleShortcut(new KeyEvent(1,3,ACTION_UP,key,0,0,1,0,FLAG_CANCELED)));
            assertEquals(before,shadowOf(catalog.web).getLastEvaluatedJavascript());
            assertTrue(catalog.handleShortcut(new KeyEvent(ACTION_DOWN,key)));
            assertTrue(catalog.handleShortcut(new KeyEvent(ACTION_UP,key)));
            String action=shadowOf(catalog.web).getLastEvaluatedJavascript();
            assertTrue(action.contains("document.activeElement"));
            assertTrue(action.contains("el.click()"));
            assertTrue(action.contains("openTvKeyboard(el)"));
            shadowOf(catalog.web).getLastEvaluatedJavascriptCallback().onReceiveValue("false");
            assertEquals(action,shadowOf(catalog.web).getLastEvaluatedJavascript());
        }
    }

    private void move(StickNavigation nav,View target,float x,float y,float hatX,float hatY) {
        MotionEvent.PointerCoords c=new MotionEvent.PointerCoords();
        c.x=x; c.y=y;
        c.setAxisValue(MotionEvent.AXIS_HAT_X,hatX);
        c.setAxisValue(MotionEvent.AXIS_HAT_Y,hatY);
        MotionEvent e=MotionEvent.obtain(0,1,MotionEvent.ACTION_MOVE,1,
                new MotionEvent.PointerProperties[]{new MotionEvent.PointerProperties()},
                new MotionEvent.PointerCoords[]{c},0,0,1,1,0,0,InputDevice.SOURCE_JOYSTICK,0);
        try { assertTrue(nav.onGenericMotion(target,e)); }
        finally { e.recycle(); }
    }

    @Test public void hatOnlyDpadMovesOnceAndReleaseDoesNotLatch() {
        ArrayList<Integer> down=new ArrayList<>(),up=new ArrayList<>();
        View v=new View(RuntimeEnvironment.getApplication()){
            @Override public boolean dispatchKeyEvent(KeyEvent event) {
                (event.getAction()==ACTION_DOWN?down:up).add(event.getKeyCode());
                return true;
            }
        };
        StickNavigation nav=new StickNavigation(v);
        move(nav,v,0,0,1,0);
        move(nav,v,0,0,1,0);
        move(nav,v,0,0,0,0);
        move(nav,v,1,0,0,-1);
        move(nav,v,-1,0,0,0);
        move(nav,v,0,0,0,0);
        nav.run();
        assertEquals(Arrays.asList(KEYCODE_DPAD_RIGHT,KEYCODE_DPAD_UP,KEYCODE_DPAD_LEFT),down);
        assertEquals(down,up);
    }
}
