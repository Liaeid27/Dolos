package com.limelight;

import android.app.Activity;
import android.view.Gravity;
import android.view.KeyEvent;
import android.widget.FrameLayout;
import android.widget.TextView;

/** The normal launch is artwork only. A long wait gets one unboxed line. */
final class GameStatus extends TextView {
    static final int DELAY_MS=12000;
    final String title;
    private boolean waiting;
    private final Runnable notice=()->setVisibility(VISIBLE);

    GameStatus(Activity a, FrameLayout curtain, String title) {
        super(a);
        this.title=title;
        setTextSize(16);
        setTextColor(ConsoleDock.PAPER);
        setSingleLine();
        setEllipsize(android.text.TextUtils.TruncateAt.END);
        setShadowLayer(4,0,1,0xff000000);
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,-2,Gravity.LEFT|Gravity.BOTTOM);
        lp.leftMargin=lp.rightMargin=Math.round(a.getResources().getDisplayMetrics().widthPixels*.055f);
        lp.bottomMargin=Math.round(a.getResources().getDisplayMetrics().heightPixels*.07f);
        curtain.addView(this,lp);
        waiting(true);
    }

    void waiting(boolean active){
        if(waiting==active)return;
        waiting=active;
        removeCallbacks(notice);
        setVisibility(GONE);
        if(active){
            setText("Verbinde …");
            postDelayed(notice,DELAY_MS);
        }
    }

    void update(String text) {
        if(waiting&&!text.contentEquals(getText()))setText(text);
    }

    void closing(boolean busy){
        removeCallbacks(notice);
        setText(busy?"Spiel wird beendet …":"Beenden fehlgeschlagen");
        setVisibility(VISIBLE);
    }

    @Override protected void onDetachedFromWindow(){
        removeCallbacks(notice);
        super.onDetachedFromWindow();
    }

    static boolean menuKey(int key, boolean curtain) {
        return curtain && (key==KeyEvent.KEYCODE_BUTTON_A||key==KeyEvent.KEYCODE_DPAD_CENTER||
                key==KeyEvent.KEYCODE_ENTER||key==KeyEvent.KEYCODE_BUTTON_B);
    }
}
