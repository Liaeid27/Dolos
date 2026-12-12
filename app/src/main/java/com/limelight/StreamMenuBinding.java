package com.limelight;

import android.util.SparseArray;
import android.view.KeyEvent;

/** Keep normal buttons with the game. Only the chosen menu key can be held for Dolos. */
final class StreamMenuBinding {
    static final int OPTIONS=5;
    private static final long HOLD_MS=550;
    private static final int[] KEYS={KeyEvent.KEYCODE_BUTTON_START,KeyEvent.KEYCODE_BUTTON_SELECT,
            KeyEvent.KEYCODE_BUTTON_THUMBR,KeyEvent.KEYCODE_BUTTON_THUMBL,KeyEvent.KEYCODE_UNKNOWN};
    interface Replay { void send(KeyEvent event); }
    private final SparseArray<KeyEvent> pending=new SparseArray<>();

    static int key(int preference) {
        return preference>=0 && preference<KEYS.length ? KEYS[preference] : KEYS[0];
    }

    boolean dispatch(KeyEvent event,int key,boolean active,Replay replay,Runnable open) {
        int device=event.getDeviceId();
        KeyEvent prior=pending.get(device);
        boolean bound=key!=KeyEvent.KEYCODE_UNKNOWN && event.getKeyCode()==key;
        if(!bound && (prior==null || event.getKeyCode()!=prior.getKeyCode())) return false;
        if(event.getAction()==KeyEvent.ACTION_DOWN) {
            if(!active || !bound) return false;
            // Android can recycle the dispatcher's event before the button is released.
            if(event.getRepeatCount()==0) pending.put(device,new KeyEvent(event));
            return true;
        }
        if(event.getAction()!=KeyEvent.ACTION_UP) return false;
        if(prior==null) return active && bound; // Release after focus was lost.
        if(prior.getKeyCode()!=event.getKeyCode() || prior.getDownTime()!=event.getDownTime())return active && bound;
        pending.remove(device);
        if(!active || !bound || event.isCanceled())return true;
        if(event.getEventTime()-prior.getDownTime()>=HOLD_MS)open.run();
        else {
            replay.send(prior);
            replay.send(event);
        }
        return true;
    }

    void reset() { pending.clear(); }
}
