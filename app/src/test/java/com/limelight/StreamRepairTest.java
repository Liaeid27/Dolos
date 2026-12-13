package com.limelight;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import com.limelight.nvstream.ResumeOnly;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.PairingManager;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import java.security.KeyStore;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,qualifiers="land-television",shadows=StudioSettingsTest.NoNativeStreaming.class)
public class StreamRepairTest {
    private static ComputerDetails session(String host,int id){
        ComputerDetails pc=new ComputerDetails();
        pc.uuid=host;
        pc.runningGameId=id;
        pc.pairState=PairingManager.PairState.PAIRED;
        return pc;
    }

    @Test public void resumeNeedsSamePairedHostAndPositiveActiveAppId() throws Exception {
        ResumeOnly repair=new ResumeOnly("pc");
        ComputerDetails other=session("pc",42);
        other.pairState=PairingManager.PairState.NOT_PAIRED;
        for(ComputerDetails pc:new ComputerDetails[]{null,session("other",42),session("pc",0),
                session("pc",99),other}){
            assertFalse(repair.send(pc,42,id->{fail("No /resume on unconfirmed session");return true;}));
        }
        assertFalse(new ResumeOnly(null).matches(session(null,42),42));
        assertFalse(new ResumeOnly("").matches(session("",42),42));
        assertFalse(repair.matches(session("pc",0),0));
        assertFalse(repair.matches(session("pc",-2),-2));
    }

    @Test public void successfulPreflightDoesNotAuthorizeAChangedSession() throws Exception {
        ResumeOnly repair=new ResumeOnly("pc");
        ComputerDetails pc=session("pc",42);
        assertTrue(repair.matches(pc,42));
        pc.runningGameId=0;
        assertFalse(repair.send(pc,42,id->{fail("Never relaunch");return true;}));
        pc.runningGameId=77;
        assertFalse(repair.send(pc,42,id->{fail("Never replace");return true;}));
    }

    @Test public void onlyOneResumeRequestNoRetryOnFailure() throws Exception {
        ResumeOnly repair=new ResumeOnly("pc");
        ComputerDetails pc=session("pc",42);
        int[] sent={0};
        assertTrue(repair.send(pc,42,id->{sent[0]++;assertEquals(42,id);return true;}));
        assertFalse(repair.send(pc,42,id->{sent[0]++;return false;}));
        try{
            repair.send(pc,42,id->{sent[0]++;throw new IOException("peer gone");});
            fail("Expected closed transport");
        }catch(IOException expected){assertEquals("peer gone",expected.getMessage());}
        assertEquals(3,sent[0]);
    }

    private static Button button(View v,String label){
        if(v instanceof Button&&label.contentEquals(((Button)v).getText()))return (Button)v;
        if(v instanceof ViewGroup){
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++){
                Button found=button(group.getChildAt(i),label);
                if(found!=null)return found;
            }
        }
        return null;
    }
    private static void press(Dialog d,int key){
        d.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,key));
        d.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,key));
    }

    @Test public void controllerCanChooseRepairButItIsNotTheDefault() {
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        GameMenu menu=new GameMenu(true,true,true,true,false,false,true);
        int[] choice={-1};
        Dialog d=menu.show(a,"GTA",i->choice[0]=i);
        assertEquals("Weiter warten",((Button)d.getCurrentFocus()).getText().toString());
        Button repair=button(d.getWindow().getDecorView(),"Stream wiederherstellen");
        assertNotNull(repair);
        assertTrue(repair.requestFocus());
        press(d,KeyEvent.KEYCODE_BUTTON_A);
        assertEquals(GameMenu.Action.REPAIR,menu.actions.get(choice[0]));
        assertFalse(d.isShowing());
        assertFalse(new GameMenu(true,true,false,true,false,false,true).actions.contains(GameMenu.Action.REPAIR));
        assertFalse(new GameMenu(true,false,true,true,false,false,true).actions.contains(GameMenu.Action.REPAIR));
        assertFalse(new GameMenu(true,true,true,true,false,false,false).actions.contains(GameMenu.Action.REPAIR));
    }

    @Test public void gameOffersOnlyDedicatedSessionNoManagedLaunchNoRepeat() throws Exception {
        Game game=Robolectric.buildActivity(Game.class).get();
        FrameLayout root=new FrameLayout(game);
        game.setContentView(root);
        Intent intent=new Intent(game,Game.class).putExtra(Game.EXTRA_PC_UUID,"pc").putExtra(Game.EXTRA_APP_ID,42);
        game.setIntent(intent);
        ReflectionHelpers.setField(game,"gameStatus",new GameStatus(game,root,"GTA"));
        ReflectionHelpers.setField(game,"screenKey","known-game");
        ReflectionHelpers.setField(game,"connected",true);
        ReflectionHelpers.setField(game,"delayedPicture",true);
        assertFalse((boolean)ReflectionHelpers.callInstanceMethod(game,"canRepair"));
        TrustManagerFactory f=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        f.init((KeyStore)null);
        ReflectionHelpers.setField(game,"consoleHostCert",((X509TrustManager)f.getTrustManagers()[0]).getAcceptedIssuers()[0]);
        for(String mode:new String[]{"direct","managedLaunch","dolos.resumeOnly"}){
            intent.removeExtra("managedLaunch");intent.removeExtra("dolos.resumeOnly");
            if(mode.equals("managedLaunch"))intent.putExtra(mode,"nonce");
            if(mode.equals("dolos.resumeOnly"))intent.putExtra(mode,true);
            game.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_BUTTON_A));
            game.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_BUTTON_A));
            Dialog d=ShadowDialog.getLatestDialog();
            assertEquals(!BuildConfig.REMOTE_BUILD && mode.equals("direct"),
                    button(d.getWindow().getDecorView(),"Stream wiederherstellen")!=null);
            press(d,KeyEvent.KEYCODE_BUTTON_B);
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        }
        intent.removeExtra("dolos.resumeOnly");
        ReflectionHelpers.setField(game,"connected",false);
        ReflectionHelpers.callInstanceMethod(game,"connectionFailure",
                ReflectionHelpers.ClassParameter.from(String.class,"Verbindung beendet"),
                ReflectionHelpers.ClassParameter.from(String.class,"Fehler -1"));
        Dialog failed=ShadowDialog.getLatestDialog();
        assertEquals(!BuildConfig.REMOTE_BUILD,
                button(failed.getWindow().getDecorView(),"Stream wiederherstellen")!=null);
        assertTrue((boolean) ReflectionHelpers.getField(game,"stopCurtainMonitor"));
        press(failed,KeyEvent.KEYCODE_BUTTON_B);
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertFalse(failed.isShowing());
        assertTrue(game.isFinishing());
    }
}
