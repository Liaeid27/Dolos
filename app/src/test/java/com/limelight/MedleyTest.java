package com.limelight;

import android.app.Activity;
import android.content.SharedPreferences;
import android.view.ViewGroup;
import android.widget.VideoView;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28, qualifiers="land-television")
public class MedleyTest {
    @org.junit.Before public void freshProcess() {
        Medley.end(Medley.currentSession());
    }

    @org.junit.After public void clearProcess() {
        Medley.end(Medley.currentSession());
    }

    private final Activity a = Robolectric.buildActivity(Activity.class).setup().get();
    private final SharedPreferences history = a.getSharedPreferences(Medley.HISTORY, 0);

    private VideoView player() {
        ViewGroup root = a.findViewById(android.R.id.content);
        return (VideoView)((ViewGroup)root.getChildAt(root.getChildCount()-1)).getChildAt(0);
    }

    private boolean packs() {
        boolean enabled = !"public".equals(BuildConfig.PACK_REVISION);
        assertEquals(enabled, Medley.available(a, "on"));
        return enabled;
    }

    @Test public void weightsGrowAndExcludeLastEvenAtCounterLimit() {
        assertEquals(0, Medley.weight(54, true, 8), 0);
        assertTrue(Medley.weight(0, true, 1) > 0);
        assertTrue(Medley.weight(-1, false, 8) > Medley.weight(1, false, 8));
        assertEquals(Long.MAX_VALUE, Medley.older(Long.MAX_VALUE));
        assertEquals(-1, Medley.older(-1));
        for (long i=0; i<10000; i++) {
            assertTrue(Medley.weight(i, false, 8) > 0);
            assertTrue(Medley.weight(i+1, false, 8) > Medley.weight(i, false, 8));
        }
    }

    @Test public void seededDistributionCoversEightAndFavorsOlder() {
        Random r = new Random(824);
        assertEquals(-1, Medley.draw(new long[0], -1, r));
        assertEquals(0, Medley.draw(new long[]{0}, 0, r));
        long[] ages = {0,1,2,3,4,5,6,7};
        int[] counts = new int[8];
        for (int n=0; n<30000; n++) counts[Medley.draw(ages,0,r)]++;
        assertEquals(0, counts[0]);
        for (int i=1;i<8;i++) assertTrue(counts[i]>0);
        assertTrue(counts[7] > counts[1]*1.6);
        Arrays.fill(ages,-1);
        int last=-1;
        HashSet<Integer> reached = new HashSet<>();
        for (int i=0; i<512; i++) {
            int pick = Medley.draw(ages,last,r);
            assertNotEquals(last,pick);
            reached.add(pick);
            for (int k=0; k<8; k++) ages[k]=k==pick ? 0 : Medley.older(ages[k]);
            last=pick;
        }
        assertEquals(8,reached.size());
    }

    @Test public void coldRestartBeforeFirstFrameUsesDurableChoiceAndIgnoresOldErrors() {
        if (!packs()) return;
        List<String> pool = Medley.pool(a);
        ConsoleBoot.sequence(a,false,()->fail("stale completion"));
        VideoView first = player();
        Medley.Session session = Medley.currentSession();
        String key = history.getString("last","");
        assertEquals(session.id, history.getString("session",""));
        assertTrue(pool.contains(key));
        assertEquals(0,history.getLong(key,-1));
        assertTrue(shadowOf(first).getVideoURIString().endsWith("/"+Medley.resource(a,key)));
        Map<String,?> saved = history.getAll();
        assertSame(session,Medley.open(a));
        assertEquals(saved,history.getAll());
        // Lose only volatile state, exactly as if killed without a callback.
        Medley.end(session);
        ConsoleBoot.sequence(a,false,()->{});
        assertNotEquals(session.id, history.getString("session",""));
        if (pool.size()>1) {
            assertNotEquals(key,history.getString("last",""));
            assertEquals(1,history.getLong(key,-1));
        }
        saved=history.getAll();
        shadowOf(first).getOnErrorListener().onError(null,1,1);
        shadowOf(first).getOnCompletionListener().onCompletion(null);
        assertEquals(saved,history.getAll());
        assertEquals(pool,Medley.pool(a));
    }

    @Test public void previewAndManualChoiceDoNotDraw() {
        ConsoleStudio.film(a,Medley.KEY,"on");
        ConsoleStudio.film(a,Medley.KEY,"off");
        assertTrue(history.getAll().isEmpty());
        assertNull(Medley.currentSession());
        ConsoleHome.appearance(a).edit().putString("on","orbit").putString("off","orbit").commit();
        ConsoleBoot.sequence(a,false,()->{});
        assertTrue(shadowOf(player()).getVideoURIString().endsWith("/"+R.raw.orbit_on));
        assertFalse(history.contains("last"));
        int[] count = {0};
        ConsoleBoot.sequence(a,true,()->count[0]++);
        assertTrue(shadowOf(player()).getVideoURIString().endsWith("/"+R.raw.orbit_off));
        VideoView off = player();
        shadowOf(off).getOnCompletionListener().onCompletion(null);
        shadowOf(off).getOnCompletionListener().onCompletion(null);
        assertEquals(1,count[0]);
    }

    @Test public void missingAndCorruptPacksFallBackWithoutCrossingThemes() {
        assertFalse(Medley.complete(a, "dolos_medley_000000"));
        assertFalse(Medley.complete(a, "../raw/dolos_on"));
        int size = Medley.pool(a).size();
        for (int i=0; i<size; i++) {
            Medley.Session session = Medley.open(a);
            String key = history.getString("last","");
            ConsoleBoot.sequence(a,false,()->{});
            VideoView view = player();
            shadowOf(view).getOnErrorListener().onError(null,1,1);
            assertTrue(shadowOf(view).getVideoURIString().endsWith("/"+R.raw.dolos_on_compat));
            assertEquals(0,Medley.current(a,"dolos_hold"));
            assertEquals(0,Medley.current(a,"dolos_down"));
            assertFalse(Medley.pool(a).contains(key));
            Medley.end(session);
        }
        assertEquals("dolos",Medley.choice(a,"on"));
        ConsoleBoot.sequence(a,false,()->{});
        String uri = shadowOf(player()).getVideoURIString();
        assertTrue(uri.endsWith("/"+R.raw.dolos_on_compat) || uri.endsWith("/"+R.raw.dolos_on));
    }

    @Test public void timeoutAndLateCompletionFinishShutdownExactlyOnce() {
        Medley.open(a);
        int[] count={0};
        ConsoleBoot.sequence(a,true,()->count[0]++);
        VideoView view = player();
        ConsoleBoot.sequence(a,true,()->fail("second shutdown"));
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofSeconds(20));
        shadowOf(view).getOnCompletionListener().onCompletion(null);
        assertEquals(1,count[0]);
        assertNull(Medley.currentSession());
    }

    @Test public void startupTimeoutReleasesLibraryAndPreservesPreference() {
        ConsoleHome.appearance(a).edit().putString("on",Medley.KEY).commit();
        int[] count={0};
        ConsoleBoot.sequence(a,false,()->count[0]++);
        VideoView view=player();
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofSeconds(21));
        assertEquals(1,count[0]);
        assertTrue(shadowOf(view).getVideoURIString().endsWith("/"+R.raw.dolos_on_compat));
        assertEquals(Medley.KEY,Medley.choice(a,"on"));
    }

    @Test public void normalPowerOffAndRestartUseDifferentPackages() {
        Medley.Session first = Medley.open(a);
        String key = history.getString("last","");
        Map<String,?> committed = history.getAll();
        ConsoleBoot.sequence(a,true,()->{});
        assertEquals(committed,history.getAll());
        shadowOf(player()).getOnCompletionListener().onCompletion(null);
        assertEquals(committed,history.getAll());
        Medley.Session next = Medley.open(a);
        assertNotEquals(first.id,next.id);
        if (Medley.pool(a).size()>1) assertNotEquals(key,history.getString("last",""));
    }

    @Test public void explicitShutdownBeatsSessionWithoutChangingHistory() {
        Medley.open(a);
        Map<String,?> before = history.getAll();
        ConsoleHome.appearance(a).edit().putString("off","orbit").commit();
        ConsoleBoot.sequence(a,true,()->{});
        assertTrue(shadowOf(player()).getVideoURIString().endsWith("/"+R.raw.orbit_off));
        assertEquals(before,history.getAll());
    }

    @Test public void loopErrorKeepsStillAndShutdownButExcludesBrokenPackNextTime() {
        if (!packs()) return;
        Medley.Session session = Medley.open(a);
        String key = history.getString("last","");
        Medley.quarantine(a, session);
        assertFalse(Medley.pool(a).contains(key));
        assertTrue(session.part(a,"dolos_hold")!=0);
        assertTrue(session.part(a,"dolos_down")!=0);
        Medley.end(session);
        assertEquals(0, Medley.current(a,"dolos_hold"));
    }

    @Test public void eachListedIdBindsFourMatchingResources() {
        List<String> films = Medley.pool(a);
        String[] catalog = a.getResources().getStringArray(R.array.dolos_packages);
        assertEquals(Arrays.asList(catalog),films);
        for (String id : films) {
            // Leave just one eligible choice for each iteration.
            history.edit().clear().commit();
            for (String other : films) {
                if (id.equals(other)) continue;
                String field = "failed." + BuildConfig.VERSION_CODE + "." + BuildConfig.PACK_REVISION + "." + other;
                history.edit().putBoolean(field,true).commit();
            }
            Medley.Session session=Medley.open(a);
            assertEquals(id,history.getString("last",""));
            for (String part : new String[]{Medley.KEY,"dolos_after","dolos_down","dolos_hold"}) {
                String name = part + id.substring(Medley.KEY.length());
                assertEquals(name,a.getResources().getResourceEntryName(session.part(a,part)));
            }
            Medley.end(session);
        }
    }

    @Test public void failedShutdownUsesCompatibilityFilmThenEndsOnce() {
        if (!packs()) return;
        int[] done={0};
        Medley.open(a);
        ConsoleBoot.sequence(a,true,()->done[0]++);
        VideoView view=player();
        shadowOf(view).getOnErrorListener().onError(null,1,1);
        assertTrue(shadowOf(view).getVideoURIString().endsWith("/"+R.raw.dolos_off_compat));
        shadowOf(view).getOnErrorListener().onError(null,1,1);
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofSeconds(11));
        assertEquals(1,done[0]);
        assertNull(Medley.currentSession());
    }
}
