package com.limelight;

import android.app.Application;
import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.VideoView;
import com.limelight.nvstream.http.ComputerDetails;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,qualifiers="land-television",shadows=StudioSettingsTest.NoNativeStreaming.class)
public class MedleyLauncherTest {
    @org.junit.Before public void freshProcess() {
        Medley.end(Medley.currentSession());
    }

    @org.junit.After public void clearProcess() {
        Medley.end(Medley.currentSession());
    }

    @org.junit.Before public void noDiscoveryService(){
        Application app=RuntimeEnvironment.getApplication();
        shadowOf(app).declareComponentUnbindable(new android.content.ComponentName(app,
            com.limelight.computers.ComputerManagerService.class));
    }

    private Intent launch(boolean manual) {return launch(manual,false);}
    private Intent launch(boolean manual,boolean lateHost) {
        Application app=RuntimeEnvironment.getApplication();
        app.getSharedPreferences("GlPreferences",0).edit().putString("Fingerprint",Build.FINGERPRINT)
            .putString("Renderer","test").commit();
        app.getSharedPreferences("console",0).edit().putBoolean("setup",true).putBoolean("wake",false).commit();
        if(lateHost)app.getSharedPreferences("console",0).edit().putString("host","paired-test").commit();
        if(manual)ConsoleHome.appearance(app).edit().putString("on","orbit").commit();
        Intent launcher=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
            .setPackage(app.getPackageName());
        android.content.pm.ResolveInfo entry=app.getPackageManager().resolveActivity(launcher,0);
        assertNotNull(entry);
        assertEquals(PcView.class.getName(),entry.activityInfo.name);
        launcher.setClass(app,PcView.class);
        PcView pc=Robolectric.buildActivity(PcView.class,launcher).setup().get();
        ViewGroup content=pc.findViewById(android.R.id.content);
        ViewGroup layer=(ViewGroup)content.getChildAt(content.getChildCount()-1);
        VideoView video=(VideoView)layer.getChildAt(0);
        String uri=shadowOf(video).getVideoURIString();
        String medley="android.resource://"+pc.getPackageName()+"/"+Medley.current(pc,"dolos_medley");
        boolean uses=!manual&&Medley.available(pc,"on");
        assertEquals(uses,medley.equals(uri));
        if(manual)assertTrue(uri.endsWith("/"+R.raw.orbit_on));
        // Simulate the binder's known host callback, without discovery or a network request.
        ComputerDetails paired=new ComputerDetails();
        paired.uuid="paired-test";paired.name="Wohnzimmer";
        if(lateHost){
            shadowOf(video).getOnCompletionListener().onCompletion(null);
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(720));
            assertNull(shadowOf(pc).peekNextStartedActivity());
            assertEquals(1f,layer.getChildAt(1).getAlpha(),0f);
        }
        ReflectionHelpers.callInstanceMethod(pc,"openLibrary",ClassParameter.from(ComputerDetails.class,paired),
            ClassParameter.from(boolean.class,false),ClassParameter.from(boolean.class,false));
        // The built-in movie has already faded after 720 ms. Only a package
        // holds its outgoing still for a late host.
        assertEquals(!lateHost || uses, pc.openingLibraryAfterBoot());
        if(!lateHost)shadowOf(video).getOnCompletionListener().onCompletion(null);
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(120));
        Intent library=shadowOf(pc).getNextStartedActivity();
        assertNotNull(library);
        assertEquals(AppView.class.getName(),library.getComponent().getClassName());
        assertEquals(paired.uuid,library.getStringExtra(AppView.UUID_EXTRA));
        assertEquals(uses,library.hasExtra(Medley.EXTRA));
        assertFalse(pc.medleyHandoff);
        if(uses){
            assertSame(layer,pc.outgoingPlate);
            assertEquals(1f,layer.getChildAt(1).getAlpha(),0f);
        }
        return library;
    }

    private static android.widget.Button button(android.view.View view, String title) {
        if (view instanceof android.widget.Button &&
                title.contentEquals(((android.widget.Button) view).getText())) return (android.widget.Button) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                android.widget.Button result = button(group.getChildAt(i), title);
                if (result != null) return result;
            }
        }
        return null;
    }

    @Test public void leanbackGamepadAndRemoteReachCatalogActions(){
        Intent library=launch(false).putExtra("afterGame",true);
        AppView a=Robolectric.buildActivity(AppView.class,library).setup().visible().get();
        ConsoleHome home=ReflectionHelpers.getField(a,"home");
        android.webkit.WebView web=home.console.web;
        shadowOf(web).getWebViewClient().onPageFinished(web,"https://aster.invalid/index.html");
        assertFalse(home.console.ready);
        assertTrue(shadowOf(web).getLastEvaluatedJavascript().contains("dolosCatalogReady"));
        shadowOf(web).getLastEvaluatedJavascriptCallback().onReceiveValue("true");
        assertTrue(home.console.ready);
        android.view.View decor=a.getWindow().getDecorView();
        decor.measure(android.view.View.MeasureSpec.makeMeasureSpec(1280,android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(720,android.view.View.MeasureSpec.EXACTLY));
        decor.layout(0,0,1280,720);
        // The WebView provider is stubbed. Set the View bounds and ask the Android
        // View itself for focus rather than the missing provider focus delegate.
        web.setRight(1280);
        web.setBottom(720);
        assertTrue(web.isShown());
        assertTrue((Boolean) org.robolectric.shadow.api.Shadow.directlyOn(web,android.view.View.class,
                "requestFocus",ClassParameter.from(int.class,android.view.View.FOCUS_FORWARD),
                ClassParameter.from(android.graphics.Rect.class,null)));
        assertTrue("Android View has input focus",web.hasFocus());
        int[] keys={android.view.KeyEvent.KEYCODE_BUTTON_START,android.view.KeyEvent.KEYCODE_MENU,
            android.view.KeyEvent.KEYCODE_BUTTON_B,android.view.KeyEvent.KEYCODE_BACK,
            android.view.KeyEvent.KEYCODE_BUTTON_L1,android.view.KeyEvent.KEYCODE_BUTTON_R1,
            android.view.KeyEvent.KEYCODE_BUTTON_X,android.view.KeyEvent.KEYCODE_BUTTON_Y,
            android.view.KeyEvent.KEYCODE_BUTTON_L2,android.view.KeyEvent.KEYCODE_BUTTON_R2};
        String[] commands={"controls()","controls()","back()","back()","shoulder('home')",
            "shoulder('store')","gameOptionsForFocus()","storeSearch()","shoulder('previous')","shoulder('next')"};
        for(int i=0;i<keys.length;i++){
            String before=shadowOf(web).getLastEvaluatedJavascript();
            assertTrue("key down "+keys[i],a.dispatchKeyEvent(new android.view.KeyEvent(0,keys[i])));
            assertEquals("no action on down "+keys[i],before,shadowOf(web).getLastEvaluatedJavascript());
            assertTrue("key up "+keys[i],a.dispatchKeyEvent(new android.view.KeyEvent(1,keys[i])));
            assertEquals(commands[i],shadowOf(web).getLastEvaluatedJavascript());
        }
    }

    @Test public void delayedLauncherAndPowerMenuUseOnePackageAcrossProfiles() {
        Application app = RuntimeEnvironment.getApplication();
        Intent intent = launch(false, true);
        AppView a = Robolectric.buildActivity(AppView.class, intent).setup().get();
        Medley.Session session = Medley.currentSession();
        if (Medley.available(app, "on")) {
            MedleyCover cover = ReflectionHelpers.getField(a, "medleyCover");
            assertNotNull(cover);
            assertEquals((Integer) session.part(a, "dolos_after"), ReflectionHelpers.getField(cover,"clip"));
            ImageView still = (ImageView) cover.getChildAt(cover.getChildCount()-1);
            assertEquals(session.part(a,"dolos_hold"),shadowOf(still.getDrawable()).getCreatedFromResId());
            a.onNewIntent(new Intent(intent).putExtra("afterGame", true));
        }
        app.getSharedPreferences("profiles",0).edit().putInt("active",1).commit();
        a.onActivityResult(7323, Activity.RESULT_OK, new Intent().putExtra("destination", "power"));
        android.app.Dialog dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog();
        android.widget.Button close = button(dialog.getWindow().getDecorView(), "Konsole schließen");
        assertNotNull(close);
        close.performClick();
        ViewGroup root = a.findViewById(android.R.id.content);
        int count = root.getChildCount();
        close.performClick();
        assertEquals(count, root.getChildCount());
        VideoView player = (VideoView)((ViewGroup)root.getChildAt(count-1)).getChildAt(0);
        int down = session.part(a,"dolos_down");
        String uri = shadowOf(player).getVideoURIString();
        if (down != 0) assertTrue(uri.endsWith("/"+down));
        else assertTrue(uri.endsWith("/"+R.raw.dolos_off_compat) || uri.endsWith("/"+R.raw.dolos_off));
        assertSame(session, Medley.currentSession());
        shadowOf(player).getOnCompletionListener().onCompletion(null);
        shadowOf(player).getOnCompletionListener().onCompletion(null);
        assertNull(Medley.currentSession());
        assertTrue(a.isFinishing());
    }

    @Test public void launcherRecreationAndResumeDoNotDrawAgain() {
        Application app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences("GlPreferences",0).edit().putString("Fingerprint",Build.FINGERPRINT)
                .putString("Renderer","test").commit();
        app.getSharedPreferences("console",0).edit().putBoolean("setup",true).putBoolean("wake",false).commit();
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
                .setClass(app, PcView.class);
        org.robolectric.android.controller.ActivityController<PcView> pc =
                Robolectric.buildActivity(PcView.class,i).setup();
        Medley.Session first = Medley.currentSession();
        assertNotNull(first);
        java.util.Map<String,?> history = app.getSharedPreferences(Medley.HISTORY,0).getAll();
        pc.pause().resume();
        pc.recreate();
        assertSame(first,Medley.currentSession());
        assertEquals(history,app.getSharedPreferences(Medley.HISTORY,0).getAll());
    }

    @Test public void actualLeanbackLauncherCarriesEndFrameIntoLibrary(){
        Intent intent=launch(false);
        AppView activity=Robolectric.buildActivity(AppView.class,intent).create().get();
        MedleyCover cover=ReflectionHelpers.getField(activity,"medleyCover");
        if(Medley.available(activity,"on")){
            assertNotNull(cover);
            ImageView still=(ImageView)cover.getChildAt(cover.getChildCount()-1);
            assertEquals(Medley.current(activity,"dolos_hold"),shadowOf(still.getDrawable()).getCreatedFromResId());
            // Simulate a texture callback from the platform before the decoder has started.
            ReflectionHelpers.setField(cover,"player",new android.media.MediaPlayer());
            cover.onSurfaceTextureUpdated(null);
            assertEquals(1f,still.getAlpha(),0f);
            activity.onNewIntent(new Intent(intent).putExtra("afterGame",true));
            assertNull(cover.getParent());
            assertNull(ReflectionHelpers.getField(activity,"medleyCover"));
        }else assertNull(cover);
    }

    @Test public void manualOrbitSelectionSkipsThePrivateLoop(){
        assertFalse(launch(true).hasExtra(Medley.EXTRA));
    }

    @Test public void delayedKnownHostStillGetsFilmHandoff(){
        if(!Medley.available(RuntimeEnvironment.getApplication(),"on"))return;
        assertTrue(launch(false,true).hasExtra(Medley.EXTRA));
    }

    @Test public void controllerCannotClickHiddenLibraryOrLeakReleaseAcrossFade(){
        if(!Medley.available(RuntimeEnvironment.getApplication(),"on"))return;
        Intent intent=launch(false);
        AppView activity=Robolectric.buildActivity(AppView.class,intent).setup().get();
        ConsoleHome home=ReflectionHelpers.getField(activity,"home");
        int[] events={0};
        // Robolectric's WebView shadow has no browser focus engine. Use a focused
        // native target under the real cover to check the activity's dispatch.
        android.widget.Button tile=new android.widget.Button(activity);
        tile.setFocusableInTouchMode(true);
        home.addView(tile,0,new android.widget.FrameLayout.LayoutParams(100,100));
        tile.setOnKeyListener((v,k,e)->{events[0]++;return true;});
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(70));
        assertTrue(tile.requestFocus());
        assertSame(tile,activity.getWindow().getDecorView().findFocus());
        int center=android.view.KeyEvent.KEYCODE_DPAD_CENTER;
        assertTrue(activity.dispatchKeyEvent(new android.view.KeyEvent(0,center)));
        assertTrue(activity.dispatchKeyEvent(new android.view.KeyEvent(1,center)));
        assertEquals(0,events[0]);
        assertTrue(activity.dispatchKeyEvent(new android.view.KeyEvent(0,center)));
        activity.onNewIntent(new Intent(intent).putExtra("afterGame",true));
        assertTrue(activity.dispatchKeyEvent(new android.view.KeyEvent(1,center)));
        assertEquals(0,events[0]);
        assertSame(tile,activity.getWindow().getDecorView().findFocus());
        activity.dispatchKeyEvent(new android.view.KeyEvent(0,center));
        activity.dispatchKeyEvent(new android.view.KeyEvent(1,center));
        assertEquals(2,events[0]);
    }

    @Test public void returningFromGameNeverPlaysStartupLoop(){
        Intent i=new Intent().putExtra("afterGame",true).putExtra(Medley.EXTRA,"expired")
            .putExtra(AppView.UUID_EXTRA,"paired-test").putExtra(AppView.NAME_EXTRA,"Wohnzimmer");
        AppView activity=Robolectric.buildActivity(AppView.class,i).create().get();
        assertNull(ReflectionHelpers.getField(activity,"medleyCover"));
        assertNull(ReflectionHelpers.getField(activity,"startupStill"));
    }

    @Test public void restoredLibraryAfterProcessDeathStartsFreshAtLauncher() {
        Application app = RuntimeEnvironment.getApplication();
        if (!Medley.available(app,"on")) return;
        Intent intent=launch(false);
        android.os.Bundle state = new android.os.Bundle();
        org.robolectric.android.controller.ActivityController<AppView> controller =
                Robolectric.buildActivity(AppView.class,intent).setup();
        controller.pause().saveInstanceState(state).stop().destroy();
        Medley.end(Medley.currentSession());
        AppView restored = Robolectric.buildActivity(AppView.class,intent).create(state).get();
        Intent restart = shadowOf(restored).getNextStartedActivity();
        assertNotNull(restart);
        assertEquals(PcView.class.getName(),restart.getComponent().getClassName());
        assertTrue(restored.isFinishing());
        assertNull(Medley.currentSession());
    }
}
