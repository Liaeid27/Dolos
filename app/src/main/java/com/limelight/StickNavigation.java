package com.limelight;

import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

/** Menu-only navigation. Never attach to the game surface or the system window. */
final class StickNavigation implements View.OnGenericMotionListener, Runnable {
    private final View target;
    private int direction, repeatDevice;
    private boolean leftTrigger, rightTrigger;

    StickNavigation(View target) { this.target = target; }

    static void attach(View view) {
        StickNavigation nav = new StickNavigation(view);
        view.setOnGenericMotionListener(nav);
        view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            public void onViewAttachedToWindow(View v) {}
            public void onViewDetachedFromWindow(View v) { nav.cancel(); }
        });
    }

    static int direction(float x, float y, int previous) {
        float magnitude = Math.max(Math.abs(x), Math.abs(y));
        if (magnitude < .36f) return 0;
        if (magnitude < .60f) return previous;
        if (Math.abs(Math.abs(x)-Math.abs(y)) < .12f && previous != 0) {
            if (previous == KeyEvent.KEYCODE_DPAD_LEFT && x < 0 ||
                    previous == KeyEvent.KEYCODE_DPAD_RIGHT && x > 0 ||
                    previous == KeyEvent.KEYCODE_DPAD_UP && y < 0 ||
                    previous == KeyEvent.KEYCODE_DPAD_DOWN && y > 0) return previous;
        }
        if (Math.abs(x)>Math.abs(y)) return x<0 ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT;
        return y<0 ? KeyEvent.KEYCODE_DPAD_UP : KeyEvent.KEYCODE_DPAD_DOWN;
    }

    private void send(int key) {
        target.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
        target.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
    }

    void cancel() {
        direction=0;
        leftTrigger=rightTrigger=false;
        target.removeCallbacks(this);
    }

    @Override public void run() {
        if (direction == 0 || !target.hasWindowFocus() || !target.isShown() || !target.hasFocus()
                || (repeatDevice > 0 && InputDevice.getDevice(repeatDevice) == null)) {
            cancel();
            return;
        }
        send(direction);
        target.postDelayed(this, 135);
    }

    @Override public boolean onGenericMotion(View view, MotionEvent e) {
        if (!e.isFromSource(InputDevice.SOURCE_JOYSTICK)) return false;
        if (e.getAction() != MotionEvent.ACTION_MOVE) { cancel(); return false; }
        boolean left=Math.max(e.getAxisValue(MotionEvent.AXIS_LTRIGGER),e.getAxisValue(MotionEvent.AXIS_BRAKE))>.65f;
        boolean right=Math.max(e.getAxisValue(MotionEvent.AXIS_RTRIGGER),e.getAxisValue(MotionEvent.AXIS_GAS))>.65f;
        if (left && !leftTrigger) send(KeyEvent.KEYCODE_BUTTON_L2);
        if (right && !rightTrigger) send(KeyEvent.KEYCODE_BUTTON_R2);
        leftTrigger=left;
        rightTrigger=right;
        // Some TV gamepads expose their D-pad only as joystick HAT axes.
        // Consuming MOVE also suppresses Android's fallback D-pad key events.
        int next = direction(e.getAxisValue(MotionEvent.AXIS_HAT_X),
                e.getAxisValue(MotionEvent.AXIS_HAT_Y), direction);
        if (next == 0) next = direction(e.getAxisValue(MotionEvent.AXIS_X),
                e.getAxisValue(MotionEvent.AXIS_Y), direction);
        repeatDevice = e.getDeviceId();
        if (next != direction) {
            target.removeCallbacks(this);
            direction = next;
            if (next != 0) {
                send(next);
                target.postDelayed(this, 345);
            }
        }
        return true;
    }
}
