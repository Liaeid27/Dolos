package com.limelight;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Color;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.widget.FrameLayout;
import java.io.IOException;

/** The underlying WebView stays mounted and focused. No blank loading panel or preview chrome. */
final class SaverFilm extends FrameLayout implements TextureView.SurfaceTextureListener {
    private final int clip;
    private final boolean music;
    private final Runnable failed;
    private final TextureView screen;
    private MediaPlayer player;
    private Surface surface;
    private boolean disposed, started, visible;

    SaverFilm(Context c, int clip, boolean music, Runnable failed) {
        super(c);
        this.clip = clip;
        this.music = music;
        this.failed = failed;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        screen = new TextureView(c);
        screen.setOpaque(false);
        // Alpha zero can prevent the first texture update on some TV GPUs.
        screen.setAlpha(.004f);
        addView(screen, new LayoutParams(-1, -1, Gravity.CENTER));
    }

    void begin() {
        postDelayed(failed, 9000);
        screen.setSurfaceTextureListener(this);
        if (screen.isAvailable())
            onSurfaceTextureAvailable(screen.getSurfaceTexture(), screen.getWidth(), screen.getHeight());
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        if (w == 0 || h == 0) return;
        int width = Math.min(w, Math.round(h * 16f / 9f));
        screen.setLayoutParams(new LayoutParams(width, Math.round(width * 9f / 16f), Gravity.CENTER));
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int w, int h) {
        if (disposed || player != null || texture == null) return;
        try (AssetFileDescriptor fd = getResources().openRawResourceFd(clip)) {
            if (fd == null) throw new IOException("Missing screensaver resource");
            surface = new Surface(texture);
            player = new MediaPlayer();
            player.setSurface(surface);
            player.setOnErrorListener((p, what, extra) -> {
                if (p == player) failed.run();
                return true;
            });
            player.setOnCompletionListener(p -> { if (p == player) failed.run(); });
            player.setOnPreparedListener(p -> {
                if (p != player || disposed) return;
                try {
                    p.setVolume(0f, 0f);
                    p.setLooping(true);
                    p.start();
                    started = true;
                } catch (RuntimeException error) { failed.run(); }
            });
            player.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
            player.prepareAsync();
        } catch (IOException | RuntimeException error) { post(failed); }
    }

    @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) {
        if (disposed || !started || visible || texture != screen.getSurfaceTexture()) return;
        removeCallbacks(failed);
        visible = true;
        setBackgroundColor(Color.BLACK);
        screen.setAlpha(1f);
        try {
            if (music) player.setVolume(.65f, .65f);
        } catch (RuntimeException error) { post(failed); }
    }

    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int w, int h) {}
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
        if (!disposed) post(failed);
        return true;
    }

    void dispose() {
        disposed = true;
        removeCallbacks(failed);
        screen.setSurfaceTextureListener(null);
        if (player != null) {
            MediaPlayer old = player;
            player = null;
            old.release();
        }
        if (surface != null) {
            surface.release();
            surface = null;
        }
    }
}
