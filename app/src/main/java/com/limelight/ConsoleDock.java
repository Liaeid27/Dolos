package com.limelight;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.*;
import android.widget.*;

final class ConsoleDock {
    static final int GOLD = 0xffffdaa0, PAPER = 0xfff5f2eb, MATTE = 0xff151e2a;

    static boolean isTV(Activity activity) {
        return activity.getPackageManager().hasSystemFeature("android.software.leanback") ||
                (activity.getResources().getConfiguration().uiMode & 15) ==
                        android.content.res.Configuration.UI_MODE_TYPE_TELEVISION;
    }

    interface Pick { void select(int index); }

    static void show(Activity a,String[] labels,Pick pick) {
        show(a,"Kontrollzentrum",labels,pick);
    }

    static void show(Activity a,String title,String[] labels,Pick pick) {
        panel(a,title,null,labels,pick,-1);
    }

    static Dialog panel(Activity a,String title,TextView detail,String[] labels,Pick pick,int dismissIndex) {
        return panel(a,title,detail,labels,pick,dismissIndex,-1,-1);
    }

    static Dialog panel(Activity a,String title,TextView detail,String[] labels,Pick pick,int dismissIndex,
                        int divider,int deferred) {
        Dialog sheet = new Dialog(a) {
            StickNavigation stick;
            @Override public boolean dispatchGenericMotionEvent(MotionEvent e) {
                if (stick == null) stick = new StickNavigation(getWindow().getDecorView());
                return stick.onGenericMotion(getWindow().getDecorView(),e) || super.dispatchGenericMotionEvent(e);
            }
            @Override public void dismiss() {
                if (stick != null) stick.cancel();
                super.dismiss();
            }
        };
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ScrollView scroll = content(a,title,detail,labels,index -> {
            if (!sheet.isShowing()) return;
            if (dismissIndex < 0 || dismissIndex == index) sheet.dismiss();
            pick.select(index);
        },divider,deferred);
        sheet.setContentView(scroll);
        Window window = sheet.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(MATTE));
        window.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        window.setDimAmount(.58f);
        sheet.setOnKeyListener((dialog,key,e) -> {
            if (key == KeyEvent.KEYCODE_BUTTON_B || key == KeyEvent.KEYCODE_BACK) {
                if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled()) sheet.cancel();
                return true;
            }
            if (key == KeyEvent.KEYCODE_BUTTON_A) {
                View focus = sheet.getCurrentFocus();
                if (focus instanceof Button) {
                    if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled()) focus.performClick();
                    return true;
                }
            }
            return false;
        });
        sheet.show();
        int width = a.getResources().getDisplayMetrics().widthPixels;
        window.setLayout(Math.min(width,Math.max(Math.round(width * .36f),
                Math.round(320*a.getResources().getDisplayMetrics().density))),-1);
        View first = scroll.findViewWithTag("firstAction");
        if (first != null) {
            first.requestFocusFromTouch();
            first.post(()->{
                if(sheet.isShowing() && !(sheet.getCurrentFocus() instanceof Button))first.requestFocusFromTouch();
            });
        }
        return sheet;
    }

    private static ScrollView content(Activity a,String title,TextView detail,String[] labels,Pick pick,
                                      int divider,int deferred) {
        float d = a.getResources().getDisplayMetrics().density;
        int pad = Math.round(22*d);
        ScrollView scroll = new ScrollView(a);
        scroll.setBackgroundColor(MATTE);
        scroll.setClipToPadding(false);
        scroll.setFillViewport(true);
        LinearLayout panel = new LinearLayout(a);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(pad,2*pad,pad*2,2*pad);
        scroll.addView(panel);
        ImageView mark = new ImageView(a);
        mark.setImageResource(R.drawable.dolos_flat);
        panel.addView(mark,new LinearLayout.LayoutParams(pad,pad));
        TextView heading = new TextView(a);
        heading.setText(title);
        heading.setTextSize(25);
        heading.setTextColor(PAPER);
        heading.setPadding(0,pad,0,pad);
        panel.addView(heading);
        if (detail != null) {
            detail.setTextSize(16);
            detail.setTextColor(0xffc7c6c1);
            detail.setPadding(0,0,0,pad);
            ScrollView description = new ScrollView(a);
            description.addView(detail);
            detail.measure(View.MeasureSpec.makeMeasureSpec(Math.round(330*d),View.MeasureSpec.AT_MOST),0);
            panel.addView(description,new LinearLayout.LayoutParams(-1,Math.min(
                    a.getResources().getDisplayMetrics().heightPixels/3,detail.getMeasuredHeight()+pad/2)));
        }
        for (int i=0;i<labels.length;i++) {
            final int index=i;
            if (i>0 && i==divider) {
                View separator = new View(a);
                separator.setBackgroundColor(0xff393b3b);
                LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(d)));
                line.setMargins(0,pad/2,0,pad/2);
                panel.addView(separator,line);
            }
            Button b = new Button(a);
            b.setText(labels[i]);
            b.setTextSize(17);
            b.setAllCaps(false);
            b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            b.setPadding(pad/2,pad/2,pad/2,pad/2);
            b.setMinimumHeight(Math.round(52*d));
            b.setBackgroundColor(Color.TRANSPARENT);
            b.setTextColor(PAPER);
            b.setFocusable(true);
            b.setOnFocusChangeListener((v,on) -> {
                android.graphics.drawable.GradientDrawable frame = new android.graphics.drawable.GradientDrawable();
                frame.setColor(on ? 0xff283343 : Color.TRANSPARENT);
                frame.setStroke(Math.round(2*d),on ? GOLD : Color.TRANSPARENT);
                frame.setCornerRadius(3*d);
                b.setBackground(frame);
                b.setTextColor(on ? GOLD : PAPER);
            });
            b.setOnClickListener(v -> pick.select(index));
            if (i == 0) b.setTag("firstAction");
            else if (i==deferred) {
                b.setTag("windowAction");
                b.setVisibility(View.GONE);
            }
            panel.addView(b,new LinearLayout.LayoutParams(-1,-2));
        }
        return scroll;
    }
}
