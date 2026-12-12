package com.limelight;

import android.content.SharedPreferences;
import android.app.AlertDialog;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import java.io.*;
import java.nio.file.Files;
import java.util.Arrays;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28, shadows=StudioSettingsTest.NoNativeStreaming.class)
public final class PrivateBootTest {
    private static final String HASH="ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
    private JSONObject manifest() throws Exception {
        return new JSONObject().put("size",3).put("sha256",HASH);
    }
    private JSONObject release(int build, boolean lan) throws Exception {
        JSONObject doc=manifest().put("version",build);
        return lan?doc:doc.put("url","https://github.com/example/releases/download/app.apk");
    }

    @Test public void newerValidPairedReleaseWinsButGitHubWinsTies() throws Exception {
        JSONObject github=release(346,false),lan=release(347,true);
        assertSame(lan,UpdateSources.choose(github,lan));
        assertSame(github,UpdateSources.choose(github,release(346,true)));
        assertSame(github,UpdateSources.choose(github,release(345,true)));
        assertSame(github,UpdateSources.choose(github,null));
        assertSame(lan,UpdateSources.choose(null,lan));
        assertEquals(0,UpdateSources.choose(null,new JSONObject().put("version",0)).getInt("version"));
        assertThrows(IOException.class,()->UpdateSources.choose(null,null));
    }

    @Test public void invalidLanManifestCannotOverrideGitHub() throws Exception {
        JSONObject github=release(346,false);
        for(JSONObject bad:Arrays.asList(
            release(347,true).put("sha256","bad"),
            release(348,true).put("url","https://github.com/bad"),
            release(350,true).put("size",256L*1024*1024+1),
            release(350,true).put("size",-1),
            release(350,true).put("version",99999999999L),
            release(350,true).put("version",345.1))) {
            assertSame(github,UpdateSources.choose(github,bad));
        }
    }

    @Test public void unauthorizedOrMalformedFilmRequestsAreRejected() throws Exception {
        for(JSONObject bad:Arrays.asList(
            manifest().put("url","https://example.org/"),
            manifest().put("sha256","../not-a-digest"),
            manifest().put("size",0),
            manifest().put("size",PrivateBoot.LIMIT+1),
            manifest().put("size",3.2))) {
            assertThrows(IOException.class,()->PrivateBoot.validate(bad));
        }
        assertThrows(IOException.class,()->PrivateBoot.fetch("example.org",null,"test",null));
        assertThrows(IOException.class,()->PrivateBoot.fetch("example.org","test","",null));
    }

    @Test public void badLengthDigestOrDecoderKeepsGoodPreviousFile() throws Exception {
        File dir=Files.createTempDirectory("dolos-java").toFile();
        File movie=new File(dir,"test.mp4");
        byte[] previous={1,2};
        Files.write(movie.toPath(),previous);
        for(String bad:new String[]{"ab","abcdef","abd"}) {
            assertThrows(IOException.class,()->PrivateBoot.save(new ByteArrayInputStream(bad.getBytes("UTF-8")),
                    manifest(),movie,p->fail("must not probe bad files")));
            assertArrayEquals(previous,Files.readAllBytes(movie.toPath()));
        }
        assertThrows(IOException.class,()->PrivateBoot.save(new ByteArrayInputStream("abc".getBytes("UTF-8")),
                manifest(),movie,p->{throw new IOException("invalid MP4");}));
        assertArrayEquals(previous,Files.readAllBytes(movie.toPath()));
        assertEquals(1,dir.list().length);
        PrivateBoot.save(new ByteArrayInputStream("abc".getBytes("UTF-8")),manifest(),movie,p->assertEquals(3L,p.length()));
        assertArrayEquals("abc".getBytes("UTF-8"),Files.readAllBytes(movie.toPath()));
        assertEquals(1,dir.list().length);
    }

    @Test public void importIsOptInPerProfileAndSurvivesReopeningSettings() throws Exception {
        ConsoleStudio studio=Robolectric.buildActivity(ConsoleStudio.class).setup().get();
        File movie=PrivateBoot.target(studio);
        assertEquals(studio.getNoBackupFilesDir(),movie.getParentFile());
        assertNull(ConsoleStudio.film(studio,PrivateBoot.KEY,"on"));
        PrivateBoot.save(new ByteArrayInputStream("abc".getBytes("UTF-8")),manifest(),movie,p->{});
        assertNotNull(ConsoleStudio.film(studio,PrivateBoot.KEY,"on"));
        assertNull(ConsoleStudio.film(studio,PrivateBoot.KEY,"off"));
        JSONObject row=new JSONObject().put("id",PrivateBoot.KEY).put("mode","on");
        assertEquals("dolos",ConsoleHome.appearance(studio).getString("on","dolos"));
        studio.action("apply",row);
        assertEquals(PrivateBoot.KEY,ConsoleHome.appearance(studio).getString("on",""));
        ConsoleStudio again=Robolectric.buildActivity(ConsoleStudio.class).setup().get();
        assertNotNull(ConsoleStudio.film(again,PrivateBoot.KEY,"on"));
        SharedPreferences slots=again.getSharedPreferences("profiles",0);
        slots.edit().putInt("active",1).commit();
        assertNull(ConsoleStudio.film(again,PrivateBoot.KEY,"on"));
        assertThrows(IOException.class,()->again.action("apply",row));
        slots.edit().putInt("active",0).commit();
        again.action("delete",row);
        AlertDialog confirm=ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(confirm);
        assertTrue(movie.exists());
        confirm.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertFalse(movie.exists());
        assertEquals("dolos",ConsoleHome.appearance(again).getString("on","dolos"));
    }

    @Test public void actualBootSelectsLocalFileAndFallsBackOnVideoError() throws Exception {
        android.app.Activity activity=Robolectric.buildActivity(android.app.Activity.class).setup().get();
        File movie=PrivateBoot.target(activity);
        PrivateBoot.save(new ByteArrayInputStream("abc".getBytes("UTF-8")),manifest(),movie,p->{});
        ConsoleHome.appearance(activity).edit().putString("on",PrivateBoot.KEY).commit();
        ConsoleBoot.sequence(activity,false,()->{});
        android.view.ViewGroup root=activity.findViewById(android.R.id.content);
        android.view.ViewGroup top=(android.view.ViewGroup)root.getChildAt(root.getChildCount()-1);
        android.widget.VideoView view=(android.widget.VideoView)top.getChildAt(0);
        org.robolectric.shadows.ShadowVideoView player=org.robolectric.Shadows.shadowOf(view);
        assertEquals(android.net.Uri.fromFile(movie).toString(),player.getVideoURIString());
        assertTrue(player.getOnErrorListener().onError(null,1,1));
        assertEquals("android.resource://"+activity.getPackageName()+"/"+R.raw.dolos_on_compat,player.getVideoURIString());
    }

    @Test public void buttonRequiresPairedHostAndNativeConfirmation() throws Exception {
        ConsoleStudio studio=Robolectric.buildActivity(ConsoleStudio.class).setup().get();
        JSONObject badRow=new JSONObject().put("url","https://example.org").put("id","../");
        studio.action("pcfilm",badRow);
        assertNull(ShadowAlertDialog.getLatestAlertDialog());
        studio.getSharedPreferences("studio",0).edit().putString("lastHost","127.0.0.1").putString("lastUuid","test").commit();
        studio.getSharedPreferences("dolos-control-test",0).edit().putString("cert","demo").putString("token","demo").commit();
        studio.action("pcfilm",badRow);
        AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        assertFalse(PrivateBoot.target(studio).exists());
    }
}
