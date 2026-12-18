package com.olexweb.meet;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/** The app's look, built in code: dark background, Meet green, rounded cards and buttons. */
final class Ui {
    static final int BG = Color.parseColor("#0a0b0a");
    static final int CARD = Color.parseColor("#161816");
    static final int LINE = Color.parseColor("#262a26");
    static final int GREEN = Color.parseColor("#8fe36a");
    static final int GOLD = Color.parseColor("#f2c14e");
    static final int TEXT = Color.parseColor("#f2f4f1");
    static final int SOFT = Color.parseColor("#a3aaa1");
    static final int RED = Color.parseColor("#ff7a6b");

    static int dp(Context c, float v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()); }

    static GradientDrawable round(Context c, int fill, int stroke, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill); g.setCornerRadius(dp(c, radius));
        if (stroke != 0) g.setStroke(dp(c, 1), stroke);
        return g;
    }

    static TextView text(Context c, String s, float size, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s); t.setTextSize(size); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    /** A big rounded button: green (main) or dark (other). */
    static TextView button(Context c, String s, boolean main, View.OnClickListener on) {
        TextView b = text(c, s, 16, main ? BG : TEXT, true);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(c, 52));
        b.setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12));
        b.setBackground(round(c, main ? GREEN : CARD, main ? 0 : LINE, 14));
        b.setClickable(true); b.setFocusable(true);
        b.setOnClickListener(on);
        return b;
    }

    static TextView link(Context c, String s, View.OnClickListener on) {
        TextView t = text(c, s, 15, GREEN, true);
        t.setPadding(dp(c, 4), dp(c, 10), dp(c, 4), dp(c, 10));
        t.setOnClickListener(on);
        return t;
    }

    static EditText field(Context c, String hint, int type) {
        EditText e = new EditText(c);
        e.setHint(hint); e.setHintTextColor(SOFT); e.setTextColor(TEXT); e.setTextSize(16);
        e.setSingleLine(true); e.setInputType(type);
        e.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12));
        e.setBackground(round(c, CARD, LINE, 12));
        return e;
    }
    static int EMAIL = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS;
    static int PASSWORD = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD;
    static int NAME = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS;
    static int PLAIN = InputType.TYPE_CLASS_TEXT;
    static int NUMBER = InputType.TYPE_CLASS_NUMBER;

    static LinearLayout column(Context c) { LinearLayout l = new LinearLayout(c); l.setOrientation(LinearLayout.VERTICAL); return l; }
    static LinearLayout row(Context c) { LinearLayout l = new LinearLayout(c); l.setOrientation(LinearLayout.HORIZONTAL); l.setGravity(Gravity.CENTER_VERTICAL); return l; }

    /** Adds a view to a column with a gap above it. */
    static View add(LinearLayout parent, View v, int gapDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(parent.getContext(), gapDp);
        parent.addView(v, lp);
        return v;
    }

    static LinearLayout card(Context c) {
        LinearLayout l = column(c);
        l.setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14));
        l.setBackground(round(c, CARD, LINE, 16));
        return l;
    }

    /** A round picture with the person's first letter. */
    static TextView initial(Context c, String name, int sizeDp) {
        String n = name == null ? "" : name.trim();
        TextView t = text(c, n.isEmpty() ? "?" : n.substring(0, 1).toUpperCase(), sizeDp * 0.4f, BG, true);
        t.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable(); g.setShape(GradientDrawable.OVAL); g.setColor(GREEN);
        t.setBackground(g);
        t.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        return t;
    }

    /** The bar at the top of a web page inside the app: ✕ and its name. */
    static View titleBar(Activity a, String title, View.OnClickListener close) {
        LinearLayout bar = row(a);
        bar.setBackgroundColor(BG);
        bar.setPadding(dp(a, 6), 0, dp(a, 16), 0);
        TextView x = text(a, "✕", 20, TEXT, false);
        x.setGravity(Gravity.CENTER);
        x.setContentDescription("Close");
        x.setOnClickListener(close);
        bar.addView(x, new LinearLayout.LayoutParams(dp(a, 48), dp(a, 48)));
        TextView t = text(a, title == null ? "Olexweb Meet" : title, 18, TEXT, true);
        t.setSingleLine(true);
        bar.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return bar;
    }

    static void toast(Context c, String s) { Toast.makeText(c, s, Toast.LENGTH_LONG).show(); }

    /** A part of Meet that stays on the website, inside the app (signed in). path starts with "/". */
    static void page(Context c, String title, String path) {
        Intent i = new Intent(c, WebPage.class).putExtra("title", title).putExtra("url", Api.BASE + path);
        if (!(c instanceof Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(i);
    }

    static void share(Context c, String title, String link) {
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, (title == null || title.isEmpty() ? "" : title + "\n") + link);
        c.startActivity(Intent.createChooser(i, "Share the meeting link"));
    }

    static void copy(Context c, String link) {
        ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("Meeting link", link));
        Toast.makeText(c, "Link copied", Toast.LENGTH_SHORT).show();
    }

    /** Opens a link in the phone's web browser (never back into this app). */
    static void openOutside(Context c, Uri u) {
        Intent i = new Intent(Intent.ACTION_VIEW, u).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if ("https".equals(u.getScheme()) || "http".equals(u.getScheme())) { String b = browser(c); if (b != null) i.setPackage(b); }
        try { c.startActivity(i); } catch (Exception e) { Toast.makeText(c, "No app can open that link.", Toast.LENGTH_SHORT).show(); }
    }

    // the phone's web browser (its default one when set)
    static String browser(Context c) {
        PackageManager pm = c.getPackageManager();
        Intent probe = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.example.com/")).addCategory(Intent.CATEGORY_BROWSABLE);
        ResolveInfo def = pm.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY);
        if (def != null && def.activityInfo != null && isBrowser(c, def.activityInfo.packageName)) return def.activityInfo.packageName;
        List<ResolveInfo> all = pm.queryIntentActivities(probe, 0);
        for (ResolveInfo r : all) if (r.activityInfo != null && isBrowser(c, r.activityInfo.packageName)) return r.activityInfo.packageName;
        return null;
    }
    private static boolean isBrowser(Context c, String pkg) { return pkg != null && !pkg.equals(c.getPackageName()) && !pkg.equals("android"); }
}
