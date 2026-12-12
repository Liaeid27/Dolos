package com.limelight;

import android.app.Activity;
import android.app.Dialog;
import android.content.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import java.util.ArrayList;
import java.util.Arrays;
import java.io.File;
import static android.view.KeyEvent.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,qualifiers="land-television",shadows=StudioSettingsTest.NoNativeStreaming.class)
public class ConsoleNavigationTest {
    public static class Targets extends Activity {
        final ArrayList<String> calls=new ArrayList<>();
        boolean missing,blocked;
        @Override public void startActivity(Intent i){
            calls.add(i.getAction());
            if(blocked)throw new SecurityException();
            if(missing&&!Settings.ACTION_SETTINGS.equals(i.getAction()))throw new ActivityNotFoundException();
        }
    }

    private static void key(Dialog d,int code){
        d.dispatchKeyEvent(new KeyEvent(ACTION_DOWN,code));
        d.dispatchKeyEvent(new KeyEvent(ACTION_UP,code));
    }

    @Test public void gameDispatchOpensStartMenuAndSuppressesReleaseAfterReveal(){
        // Attach the real activity without onCreate, which would start a network stream.
        Game game=Robolectric.buildActivity(Game.class).get();
        FrameLayout root=new FrameLayout(game);
        game.setContentView(root);
        GameStatus status=new GameStatus(game,root,"Hollow Knight");
        org.robolectric.util.ReflectionHelpers.setField(game,"gameStatus",status);
        for(int code:new int[]{KEYCODE_BUTTON_A,KEYCODE_DPAD_CENTER}){
            assertTrue(game.dispatchKeyEvent(new KeyEvent(ACTION_DOWN,code)));
            assertTrue(game.dispatchKeyEvent(new KeyEvent(ACTION_UP,code)));
            Dialog menu=ShadowDialog.getLatestDialog();
            assertEquals("Weiter warten",((Button)menu.getCurrentFocus()).getText().toString());
            key(menu,KEYCODE_BUTTON_B);
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            assertFalse(menu.isShowing());
        }
        assertTrue(game.dispatchKeyEvent(new KeyEvent(ACTION_DOWN,KEYCODE_BUTTON_A)));
        org.robolectric.util.ReflectionHelpers.setField(game,"waitingForGame",false);
        assertTrue(game.dispatchKeyEvent(new KeyEvent(ACTION_UP,KEYCODE_BUTTON_A)));
        assertFalse(ShadowDialog.getLatestDialog().isShowing());
    }

    @Test public void connectedGameAcceptsTheConfiguredStadiaMenuKey() {
        Game game=Robolectric.buildActivity(Game.class).get();
        FrameLayout root=new FrameLayout(game);
        game.setContentView(root);
        org.robolectric.util.ReflectionHelpers.setField(game,"gameStatus",new GameStatus(game,root,"Hollow Knight"));
        org.robolectric.util.ReflectionHelpers.setField(game,"waitingForGame",false);
        org.robolectric.util.ReflectionHelpers.setField(game,"connected",true);
        ConsoleHome.appearance(game).edit().putInt("menuBinding",1).commit(); // Select, not Start
        assertTrue(game.dispatchKeyEvent(pad(7,100,100,ACTION_DOWN,KEYCODE_BUTTON_SELECT,0,0)));
        assertTrue(game.dispatchKeyEvent(pad(7,100,900,ACTION_UP,KEYCODE_BUTTON_SELECT,0,0)));
        Dialog menu=ShadowDialog.getLatestDialog();
        assertNotNull(menu);
        assertEquals("Weiterspielen",((Button)menu.getCurrentFocus()).getText().toString());
        key(menu,KEYCODE_BUTTON_B);
        assertFalse(menu.isShowing());
    }

    @Test public void menuOpensAtResumeAndBDoesNotSelect(){
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        int[] clicked={0};
        Dialog d=ConsoleDock.panel(a,"Spielmenü",null,new GameMenu(false,true,false,false,false,false).labels(),
            i->clicked[0]++,-1);
        assertEquals("Weiterspielen",((Button)d.getCurrentFocus()).getText().toString());
        key(d,KEYCODE_BUTTON_B);
        assertEquals(0,clicked[0]);assertFalse(d.isShowing());
        Dialog confirm=ConsoleDock.panel(a,"Spiel verlassen?",null,new String[]{"Abbrechen","Beenden"},
            i->clicked[0]+=i+1,-1);
        key(confirm,KEYCODE_BUTTON_A);assertEquals(1,clicked[0]);assertFalse(confirm.isShowing());
    }

    @Test public void settingsRouteAndFallbackNeverToggleRadios(){
        Targets a=Robolectric.buildActivity(Targets.class).setup().get();
        ControllerPairing.wifi(a);
        Dialog dialog=ShadowDialog.getLatestDialog();
        key(dialog,KEYCODE_BUTTON_A);
        assertEquals(Arrays.asList(Settings.ACTION_WIFI_SETTINGS),a.calls);
        key(dialog,KEYCODE_BACK);
        assertFalse(dialog.isShowing());
        a.missing=true;
        ControllerPairing.show(a);
        dialog=ShadowDialog.getLatestDialog();
        key(dialog,KEYCODE_BUTTON_A);
        assertEquals(Arrays.asList(Settings.ACTION_WIFI_SETTINGS,ControllerPairing.TV_PAIR,
                Settings.ACTION_BLUETOOTH_SETTINGS,Settings.ACTION_SETTINGS),a.calls);
        key(dialog,KEYCODE_BUTTON_B);
        a.blocked=true;
        ControllerPairing.openSettings(a,Settings.ACTION_WIFI_SETTINGS);
        assertEquals(6,a.calls.size());
    }

    @Test public void normalLaunchIsClearAndOnlySlowConnectionsShowText(){
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout root=new FrameLayout(a);
        a.setContentView(root);
        GameStatus status=new GameStatus(a,root,"Hollow Knight");
        org.robolectric.shadows.ShadowLooper main=Shadows.shadowOf(android.os.Looper.getMainLooper());
        assertNull(status.getBackground());
        main.idleFor(java.time.Duration.ofMillis(GameStatus.DELAY_MS-1));
        assertEquals(View.GONE,status.getVisibility());
        main.idleFor(java.time.Duration.ofMillis(1));
        assertEquals(View.VISIBLE,status.getVisibility());
        assertEquals("Verbinde …",status.getText().toString());
        status.waiting(false);
        assertEquals(View.GONE,status.getVisibility());
        status.waiting(true);
        main.idleFor(java.time.Duration.ofSeconds(2));
        status.waiting(false);
        main.idleFor(java.time.Duration.ofSeconds(15));
        assertEquals(View.GONE,status.getVisibility());
    }

    @Test public void gamepadKeysBelongToStreamOutsideCurtain(){
        for(int code:new int[]{KEYCODE_BUTTON_A,KEYCODE_BUTTON_B,KEYCODE_BUTTON_X,KEYCODE_BUTTON_Y,
                KEYCODE_DPAD_CENTER,KEYCODE_BUTTON_START,KEYCODE_BUTTON_SELECT,KEYCODE_BUTTON_L1,
                KEYCODE_BUTTON_R1,KEYCODE_BUTTON_THUMBR,KEYCODE_HOME,KEYCODE_BUTTON_MODE})
            assertFalse(GameStatus.menuKey(code,false));
        assertTrue(GameStatus.menuKey(KEYCODE_DPAD_CENTER,true));
        assertTrue(GameStatus.menuKey(KEYCODE_BUTTON_A,true));
        assertFalse(GameStatus.menuKey(KEYCODE_BUTTON_START,true));
    }

    @Test public void pendingWindowIsNotFocusableAndCancelReturns(){
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        Dialog d=new GameMenu(false,true,false,true,false,false).show(a,"Test",i->fail());
        View window=d.getWindow().getDecorView().findViewWithTag("windowAction");
        assertEquals(View.GONE,window.getVisibility());
        assertFalse(window.requestFocus());
        assertEquals("Weiterspielen",((Button)d.getCurrentFocus()).getText().toString());
        key(d,KEYCODE_BUTTON_B);
        assertFalse(d.isShowing());
    }

    private static KeyEvent pad(int device,long start,long time,int action,int key,int repeat,int flags) {
        return new KeyEvent(start,time,action,key,repeat,0,device,0,flags,InputDevice.SOURCE_GAMEPAD);
    }

    @Test public void explicitHoldOpensMenuShortTapDoesNotLatchStream(){
        StreamMenuBinding binding=new StreamMenuBinding();
        ArrayList<KeyEvent> sent=new ArrayList<>();
        int[] opened={0};
        Runnable open=()->opened[0]++;
        int key=KEYCODE_BUTTON_START;
        KeyEvent tapDown=pad(3,10,10,ACTION_DOWN,key,0,0);
        KeyEvent tapUp=pad(3,10,130,ACTION_UP,key,0,0);
        assertTrue(binding.dispatch(tapDown,key,true,sent::add,open));
        assertTrue(sent.isEmpty());
        assertTrue(binding.dispatch(tapUp,key,true,sent::add,open));
        assertEquals(2,sent.size());
        assertNotSame(tapDown,sent.get(0));
        assertEquals(ACTION_DOWN,sent.get(0).getAction());
        assertEquals(tapDown.getDownTime(),sent.get(0).getDownTime());
        assertEquals(tapDown.getDeviceId(),sent.get(0).getDeviceId());
        assertEquals(tapDown.getKeyCode(),sent.get(0).getKeyCode());
        assertSame(tapUp,sent.get(1));
        assertEquals(0,opened[0]);
        sent.clear();
        assertTrue(binding.dispatch(pad(3,800,800,ACTION_DOWN,key,0,0),key,true,sent::add,open));
        assertTrue(binding.dispatch(pad(3,800,1240,ACTION_DOWN,key,1,0),key,true,sent::add,open));
        assertFalse(binding.dispatch(pad(3,900,900,ACTION_DOWN,KEYCODE_BUTTON_X,0,0),key,true,sent::add,open));
        assertTrue(binding.dispatch(pad(4,800,2200,ACTION_UP,key,0,0),key,true,sent::add,open));
        assertEquals(0,opened[0]);
        assertTrue(binding.dispatch(pad(3,800,2200,ACTION_UP,key,0,0),key,true,sent::add,open));
        assertTrue(sent.isEmpty());
        assertEquals(1,opened[0]);
        assertTrue(binding.dispatch(pad(3,2400,2400,ACTION_DOWN,key,0,0),key,true,sent::add,open));
        assertTrue(binding.dispatch(pad(3,2400,3400,ACTION_UP,key,0,FLAG_CANCELED),key,true,sent::add,open));
        assertTrue(binding.dispatch(pad(3,3600,3600,ACTION_DOWN,key,0,0),key,true,sent::add,open));
        binding.reset();
        assertTrue(binding.dispatch(pad(3,3600,4600,ACTION_UP,key,0,0),key,true,sent::add,open));
        assertFalse(binding.dispatch(tapDown,StreamMenuBinding.key(4),true,sent::add,open));
        assertFalse(binding.dispatch(tapDown,key,false,sent::add,open));
        assertTrue(sent.isEmpty());
        assertEquals(1,opened[0]);
    }

    @Test public void matchingDirectSessionCanResumeButLegacyCannot() throws Exception {
        org.json.JSONObject status=new org.json.JSONObject();
        assertFalse(Catalog.directResume(status,0,"367520"));
        status.put("directProfiles",new org.json.JSONArray().put("367520"));
        assertTrue(Catalog.directResume(status,0,"1030300"));
        assertTrue(Catalog.directResume(status,1,"367520"));
        assertFalse(Catalog.directResume(status,1,"1030300"));
        assertFalse(Catalog.directResume(status,0,"s367520"));
    }

    @Test public void onlyActionableRows(){
        assertArrayEquals(new String[]{"Weiter warten","Zur Bibliothek"},
                new GameMenu(true,false,false,false,false,false).labels());
        GameMenu waiting=new GameMenu(true,true,true,true,false,false);
        assertTrue(waiting.actions.contains(GameMenu.Action.WINDOW));
        assertFalse(waiting.actions.contains(GameMenu.Action.END));
        assertFalse(waiting.actions.contains(GameMenu.Action.TERMS));
        GameMenu play=new GameMenu(false,true,true,false,true,true);
        assertFalse(play.actions.contains(GameMenu.Action.WINDOW));
        assertEquals(GameMenu.Action.PLAY,play.actions.get(0));
        assertEquals(GameMenu.Action.END,play.actions.get(play.actions.size()-1));
    }

    @Test public void deadZoneAndHysteresis(){
        assertEquals(0,StickNavigation.direction(.51f,.3f,0));
        assertEquals(KEYCODE_DPAD_LEFT,StickNavigation.direction(-.61f,0,0));
        assertEquals(KEYCODE_DPAD_LEFT,StickNavigation.direction(-.49f,0,KEYCODE_DPAD_LEFT));
        assertEquals(0,StickNavigation.direction(.26f,0,KEYCODE_DPAD_LEFT));
        assertEquals(KEYCODE_DPAD_DOWN,StickNavigation.direction(.72f,.7f,KEYCODE_DPAD_DOWN));
    }

    @Test public void retireOnlyOldPresetsPreservingCustomAndFallback() throws Exception {
        Context a=RuntimeEnvironment.getApplication();
        SharedPreferences owner=ConsoleHome.appearance(a);
        for(String key:new String[]{"dolos","galerie","helm","portikus","signet","stich","maske"}){
            owner.edit().putString("on",key).putString("off",key).commit();
            assertEquals(Medley.available(a,"on")?Medley.KEY:"dolos",Medley.choice(a,"on"));
            assertFalse(owner.contains("on"));assertFalse(owner.contains("off"));
            assertNull(ConsoleStudio.film(a,key,"on"));
        }
        for(String key:new String[]{"deck_helm","swap_dolos","paired_pc_start","orbit","aster"}){
            owner.edit().putString("on",key).putString("off","orbit").commit();
            if(key.startsWith("deck_")||key.startsWith("swap_")){
                new File(a.getFilesDir(),key+".webm").createNewFile();
                assertNotNull(ConsoleStudio.film(a,key,"on"));
            }
            assertEquals(key,Medley.choice(a,"on"));assertEquals("orbit",Medley.choice(a,"off"));
        }
        assertNotNull(ConsoleStudio.film(a,"orbit","off"));
        assertTrue(R.raw.dolos_on_compat!=0&&R.raw.dolos_off_compat!=0);
    }
}
