package com.limelight;

import android.graphics.Color;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.webkit.WebView;
import java.io.IOException;

/** The optional silent loop only replaces the matching still once it has decoded pixels. */
final class MedleyCover extends FrameLayout implements TextureView.SurfaceTextureListener {
    private final ConsoleHome home;
    private final Runnable revealed;
    private final TextureView loop;
    private final ImageView still;
    private final int clip;
    private final Medley.Session session;
    private MediaPlayer player;
    private Button back;
    private Surface surface;
    private boolean closed, paused, fading, checking, started, rendering;
    private long firstLayout;

    MedleyCover(ConsoleHome home, Runnable revealed) {
        super(home.host);
        this.home=home;
        session=Medley.currentSession();
        this.revealed=revealed;
        setBackgroundColor(Color.BLACK);
        setClickable(true);
        still=new ImageView(getContext());
        still.setBackgroundColor(Color.BLACK);
        still.setImageResource(Medley.current(getContext(),"dolos_hold"));
        still.setScaleType(ImageView.ScaleType.FIT_CENTER);
        clip=Medley.current(getContext(),"dolos_after");
        loop=new TextureView(getContext());
        loop.setOpaque(false);
        if(clip!=0){
            loop.setSurfaceTextureListener(this);
            addView(loop,new LayoutParams(-1,-1,Gravity.CENTER));
        }
        // A TextureView at alpha zero may never receive its first texture update.
        // Keep it drawable beneath the opaque still instead.
        addView(still,new LayoutParams(-1,-1));
        // The user can leave even when a WebView never returns its readiness callback.
        postDelayed(this::offerReturn,15000);
        post(this::probe);
    }

    private void offerReturn(){
        if(closed||fading)return;
        back=new Button(getContext());
        back.setText("Zurück zur PC-Auswahl");
        back.setAllCaps(false);
        back.setOnClickListener(v->home.host.finish());
        LayoutParams params=new LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
        params.bottomMargin=Math.round(36*getResources().getDisplayMetrics().density);
        addView(back,params);
        back.requestFocus();
    }

    void acknowledge(){
        if(!closed&&!paused&&!fading&&back!=null&&back.hasFocus())back.performClick();
    }

    private void probe(){
        if(closed||paused||fading||checking||session!=Medley.currentSession())return;
        WebView web=home.console.web;
        if(!home.console.ready||home.library==null||web.getWidth()==0||web.getHeight()==0){
            postDelayed(this::probe,120);
            return;
        }
        checking=true;
        // A store-only shelf is valid, an uninitialised document with no tiles is not.
        web.evaluateJavascript("(function(){var t=document.querySelector('#rail .tile');"+
            "if(!t||!t.getBoundingClientRect().width)return 0;"+
            "return !document.querySelector('#rail .tile:not(.bag)')||document.querySelector('#rail .atlasCover')"+
            "||Array.from(document.querySelectorAll('#rail img')).some(i=>i.naturalWidth>0)?2:1})()",state->{
            checking=false;
            if(closed||paused||fading)return;
            long now=SystemClock.uptimeMillis();
            if("1".equals(state)&&firstLayout==0)firstLayout=now;
            // Do not wait forever for optional artwork after the library has laid out.
            if(!"2".equals(state)&&!("1".equals(state)&&now-firstLayout>=2000)){
                postDelayed(this::probe,140);
                return;
            }
            if(Build.VERSION.SDK_INT>=23)web.postVisualStateCallback(1,new WebView.VisualStateCallback(){
                @Override public void onComplete(long id){afterDraw();}
            });
            else afterDraw();
        });
    }

    private void afterDraw(){
        if(closed||paused||fading)return;
        home.console.web.invalidate();
        postOnAnimation(()->postOnAnimation(()->{
            if(closed||paused||fading)return;
            fading=true;
            animate().alpha(0f).setDuration(380).withEndAction(()->{
                if(closed)return;
                dispose();
                home.removeView(this);
                revealed.run();
            });
        }));
    }

    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
        if(clip==0||w==0||h==0)return;
        int width=Math.min(w,Math.round(h*16f/9));
        loop.setLayoutParams(new LayoutParams(width,Math.round(width*9f/16),Gravity.CENTER));
    }
    @Override public void onSurfaceTextureAvailable(SurfaceTexture texture,int width,int height){
        if(closed||paused||fading||player!=null)return;
        try {
            surface=new Surface(texture);
            MediaPlayer mp=new MediaPlayer();
            player=mp;
            mp.setSurface(surface);
            mp.setVolume(0f,0f);
            mp.setLooping(true);
            mp.setOnErrorListener((p,what,extra)->{if(p==player){Medley.quarantine(getContext(),session);release();}return true;});
            mp.setOnInfoListener((p,what,extra)->{
                if(p==player&&started&&what==MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START)rendering=true;
                return false;
            });
            mp.setOnPreparedListener(p->{
                if(p!=player||closed||paused||fading)return;
                try{p.start();started=true;}catch(RuntimeException failure){release();}
            });
            try(android.content.res.AssetFileDescriptor fd=getResources().openRawResourceFd(clip)){
                if(fd==null)throw new IOException("Missing clip");
                mp.setDataSource(fd.getFileDescriptor(),fd.getStartOffset(),fd.getLength());
            }
            mp.prepareAsync();
        }catch(IOException|RuntimeException unavailable){release();}
    }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture texture){
        // The surface can update during preparation or while it is being cleared.
        // Devices without VIDEO_RENDERING_START retain the matching still instead.
        if(session==Medley.currentSession()&&!closed&&!paused&&!fading&&player!=null&&rendering&&texture==loop.getSurfaceTexture()
                &&still.getAlpha()!=0f)still.setAlpha(0f);
    }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture,int width,int height){}
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture){release();return true;}

    private void release(){
        started=false;rendering=false;
        still.setAlpha(1f);
        if(player!=null){player.release();player=null;}
        if(surface!=null){surface.release();surface=null;}
    }
    void pauseCover(){paused=true;release();}
    void resumeCover(){
        if(!paused||closed)return;
        paused=false;
        if(loop.isAvailable())onSurfaceTextureAvailable(loop.getSurfaceTexture(),loop.getWidth(),loop.getHeight());
        post(this::probe);
    }
    void dispose(){
        closed=true;
        animate().cancel();
        loop.setSurfaceTextureListener(null);
        release();
    }
}
