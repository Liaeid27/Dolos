package com.limelight;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;

import static android.view.KeyEvent.*;

/** Native profile windows only. No interception of game, library or system input. */
final class ProfileInput implements DialogInterface.OnKeyListener {
    private final Dialog dialog;
    private final View decor, first;
    private final EditText editor;
    private View pressed;

    static void attach(Dialog chooser) {
        chooser.setOnKeyListener(new ProfileInput(chooser,null));
    }

    static void attach(AlertDialog rename, EditText editor) {
        rename.setOnKeyListener(new ProfileInput(rename,editor));
        // ConsoleDock already forwards stick/HAT events; a plain AlertDialog doesn't.
        StickNavigation.attach(rename.getWindow().getDecorView());
        editor.requestFocusFromTouch();
    }

    private ProfileInput(Dialog dialog, EditText editor) {
        this.dialog=dialog;
        this.editor=editor;
        decor=dialog.getWindow().getDecorView();
        first=editor!=null ? editor : decor.findViewWithTag("firstAction");
    }

    private void move(View focus, int key) {
        // Joystick-generated D-pad keys enter through DecorView, not ViewRoot's
        // fallback focus search. Move the actual Android focus, not a second index.
        if (focus==null) {
            if (first!=null) first.requestFocusFromTouch();
        } else if (editor!=null) {
            AlertDialog rename=(AlertDialog)dialog;
            if (key==KEYCODE_DPAD_UP) editor.requestFocusFromTouch();
            else if ((key==KEYCODE_DPAD_DOWN && focus==editor) || key==KEYCODE_DPAD_LEFT)
                rename.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocusFromTouch();
            else if (key==KEYCODE_DPAD_RIGHT)
                rename.getButton(AlertDialog.BUTTON_POSITIVE).requestFocusFromTouch();
        } else {
            ViewGroup list=(ViewGroup)focus.getParent();
            int step=key==KEYCODE_DPAD_UP ? -1 : 1;
            View next=list.getChildAt(list.indexOfChild(focus)+step);
            if (next instanceof Button && next.isEnabled() && next.getVisibility()==View.VISIBLE)
                next.requestFocusFromTouch();
        }
    }

    @Override public boolean onKey(DialogInterface ignored,int key,KeyEvent event) {
        View focus=decor.findFocus();
        if (!(focus instanceof Button) && focus!=editor) focus=null;
        if (key==KEYCODE_DPAD_UP || key==KEYCODE_DPAD_DOWN ||
                editor!=null && focus!=editor && (key==KEYCODE_DPAD_LEFT || key==KEYCODE_DPAD_RIGHT)) {
            if (event.getAction()==ACTION_DOWN) {
                pressed=null;
                move(focus,key);
            }
            return true;
        }
        if (key==KEYCODE_BUTTON_B || key==KEYCODE_BACK) {
            if (event.getAction()==ACTION_UP && !event.isCanceled()) dialog.cancel();
            return true;
        }
        // Keep cursor keys, Enter and the soft keyboard native in the name field.
        if (key!=KEYCODE_BUTTON_A) return false;
        if (event.getAction()==ACTION_DOWN && event.getRepeatCount()==0) {
            if (focus==null && first!=null) first.requestFocusFromTouch();
            pressed=focus;
        } else if (event.getAction()==ACTION_UP) {
            View target=pressed;
            pressed=null;
            if (!event.isCanceled() && target!=null && target==focus && target.isEnabled()) {
                if (target==editor) {
                    InputMethodManager ime=(InputMethodManager)editor.getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (ime!=null) ime.showSoftInput(editor,InputMethodManager.SHOW_IMPLICIT);
                } else target.performClick();
            }
        }
        return true;
    }
}
