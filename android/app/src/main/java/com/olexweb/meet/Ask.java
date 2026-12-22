package com.olexweb.meet;

import android.app.Activity;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** The website's own window for questions and notices (WhyCard: "Something went wrong on our side", "Get the full Meet
 *  app too"): a dim cover, a dark card with a thin edge, a bold title, dim words, a full-width green button, and a plain
 *  "Not now" / "Cancel" / "OK" underneath. "Are you sure?" questions use it too, with the website's own words (the
 *  website asks those with the browser's box, which an app can't show). */
final class Ask {
    private Ask() { }
    private static final int SCRIM = 0xb8050605, CARD = 0xff151815, EDGE = 0xff2a3028, FG = 0xffeef3ea, DIM = 0xffb9c3b4, PLAIN = 0xffa9b3a4, GREEN = 0xff8fe36a, INK = 0xff0a0b0a, LINE = 0xff2f362c;

    /** A question: the website's words, the button that goes ahead, and Cancel. */
    static View show(Activity a, FrameLayout parent, String question, String yes, Runnable ok, Runnable cancel) {
        return card(a, parent, null, question, yes, ok, null, null, "Cancel", cancel);
    }

    /** The full window: title (or null), words, a green button (or null), a bordered second button (or null), and the plain one at the bottom. */
    static View card(Activity a, FrameLayout parent, String title, String text, String primary, Runnable onPrimary, String second, Runnable onSecond, String plain, Runnable onPlain) {
        FrameLayout layer = new FrameLayout(a);
        layer.setBackgroundColor(SCRIM);
        layer.setClickable(true);
        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.setFillViewport(true);
        FrameLayout center = new FrameLayout(a);
        int pad = Look.dp(a, 16);
        center.setPadding(pad, pad, pad, pad);
        sv.addView(center, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        layer.addView(sv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(Look.dp(a, 21), Look.dp(a, 21), Look.dp(a, 21), Look.dp(a, 13));
        Look.box(a).fill(CARD).border(EDGE).r(18).on(c);
        c.setElevation(Look.dp(a, 12));
        c.setClickable(true);
        if (title != null) c.addView(Look.text(a, title, 18, "mona-700", FG, 23.4f, 0), full());
        TextView t = Look.text(a, text, 15, "mona-400", title == null ? FG : DIM, 21.75f, 0);
        LinearLayout.LayoutParams tl = full(); tl.topMargin = title == null ? 0 : Look.dp(a, 8);
        c.addView(t, tl);

        Runnable close = () -> { if (layer.getParent() != null) parent.removeView(layer); };
        LinearLayout acts = new LinearLayout(a);
        acts.setOrientation(LinearLayout.VERTICAL);
        if (primary != null) acts.addView(btn(a, primary, true, () -> { close.run(); if (onPrimary != null) onPrimary.run(); }), top(a, 8));
        if (second != null) acts.addView(btn(a, second, false, () -> { close.run(); if (onSecond != null) onSecond.run(); }), top(a, 8));
        LinearLayout.LayoutParams al = full(); al.topMargin = Look.dp(a, 14);
        c.addView(acts, al);
        TextView p = Look.text(a, plain, 15, "mona-400", PLAIN, 0, 0);
        p.setGravity(Gravity.CENTER);
        p.setPadding(Look.dp(a, 12), Look.dp(a, 12), Look.dp(a, 12), Look.dp(a, 12));
        p.setTag(Pops.R_BTN, Boolean.TRUE);
        Runnable cancel = () -> { close.run(); if (onPlain != null) onPlain.run(); };
        p.setOnClickListener(v -> cancel.run());
        c.addView(p, top(a, 4));
        layer.setOnClickListener(v -> cancel.run());
        center.setOnClickListener(v -> cancel.run());

        int w = Math.min(Look.dp(a, 380), a.getResources().getDisplayMetrics().widthPixels - 2 * pad);
        center.addView(c, new FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        layer.setTag(cancel);
        parent.addView(layer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return layer;
    }

    private static TextView btn(Activity a, String s, boolean primary, Runnable on) {
        TextView b = Look.text(a, s, primary ? 16 : 15, primary ? "mona-700" : "mona-600", primary ? INK : FG, 0, 0);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Look.dp(a, 16), Look.dp(a, primary ? 13 : 12), Look.dp(a, 16), Look.dp(a, primary ? 13 : 12));
        if (primary) Look.box(a).fill(GREEN).r(14).on(b); else Look.box(a).border(LINE).r(14).on(b);
        b.setTag(Pops.R_BTN, Boolean.TRUE);
        b.setOnClickListener(v -> on.run());
        return b;
    }
    private static LinearLayout.LayoutParams full() { return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); }
    private static LinearLayout.LayoutParams top(Activity a, int dp) { LinearLayout.LayoutParams l = full(); l.topMargin = Look.dp(a, dp); return l; }

    /** Back closes an open window as its plain button would. Returns true if one was open. */
    static boolean back(FrameLayout parent) {
        for (int i = parent.getChildCount() - 1; i >= 0; i--) {
            View v = parent.getChildAt(i);
            if (v.getTag() instanceof Runnable && v.getBackground() instanceof android.graphics.drawable.ColorDrawable && ((android.graphics.drawable.ColorDrawable) v.getBackground()).getColor() == SCRIM) {
                ((Runnable) v.getTag()).run();
                return true;
            }
        }
        return false;
    }
}
