package com.olexweb.meet;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.net.Uri;
import android.os.Build;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.TextWatcher;
import android.text.style.AbsoluteSizeSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The website's pop-ups and extras on the app's own screens, drawn the same way and shown at the same moments:
 * celebrations (welcome, badges, levels), What's new, the update announcement, the guided tour, the bell's list,
 * "Your account is paused", "You're on Free", and the website's little movements (menu slide, button press, page fade).
 */
final class Pops {
    /** Tests: draw everything in its final place, without movement. */
    static boolean still = false;
    static final PathInterpolator EASE = new PathInterpolator(0.2f, 0.8f, 0.2f, 1f);   // the website's --ease

    private final MainActivity a;
    private FrameLayout layer;                 // the pop-up on top (celebration, What's new, announcement, tour)
    private final List<Runnable> queue = new ArrayList<>();
    private boolean annChecked = false;        // the announcement is checked once each time the app opens (like a page load)
    private final java.util.Set<String> shown = new java.util.HashSet<>();

    Pops(MainActivity a) { this.a = a; }

    private int dp(float v) { return Look.dp(a, v); }
    private float px(float v) { return Look.px(a, v); }
    private TextView tv(CharSequence s, float size, String font, int color, float lh, float ls) { return Look.text(a, s, size, font, color, lh, ls); }
    private static LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }
    private static final int W = ViewGroup.LayoutParams.WRAP_CONTENT, M = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int PAPER = 0xfff2efe9;

    boolean open() { return layer != null; }

    // ================= what shows after the home data arrives =================
    /** Fresh home data from Meet: celebrations first (once each), then What's new, then the announcement, then the tour. */
    void after(JSONObject h) {
        if (h == null || layer != null || !queue.isEmpty()) return;
        JSONObject c = h.optJSONObject("celebrate");
        JSONObject lvl = h.optJSONObject("level");
        boolean welcome = c != null && c.optBoolean("welcome");
        JSONArray badges = c == null ? null : c.optJSONArray("badges");
        if (c != null) {
            if (welcome) { if (shown.add("welcome")) queue.add(() -> celebrate("welcome", badges, lvl)); }
            else {
                if (badges != null && badges.length() > 0 && shown.add("b" + badges)) queue.add(() -> celebrate("badges", badges, lvl));
                if (!c.isNull("level") && lvl != null && shown.add("l" + lvl.optInt("level"))) queue.add(() -> celebrate("level", null, lvl));
            }
        }
        JSONObject news = h.optJSONObject("news");
        if (news != null && welcome) a.post("/api/meet/home", MainActivity.body("action", "seen").put2("news", news.optLong("id")).o);   // the welcome already says what's new
        else if (news != null && shown.add("n" + news.optLong("id"))) queue.add(() -> whatsNew(news));
        if (!annChecked) { annChecked = true; if (announceDue()) queue.add(() -> announce(false)); }
        queue.add(() -> { if (tourDue(h)) tour(); else next(); });
        next();
    }

    private void next() {
        if (layer != null) return;
        if (queue.isEmpty()) return;
        queue.remove(0).run();
    }

    /** The screen was rebuilt: put the pop-up back on top of it. */
    void reattach(FrameLayout root) {
        if (layer == null) return;
        if (layer.getParent() != null) ((ViewGroup) layer.getParent()).removeView(layer);
        root.addView(layer, new FrameLayout.LayoutParams(M, M));
        float r = blurOf;
        if (r > 0) layer.post(() -> blur(root, r));
    }

    private float blurOf = 0; private int scrimOf = 0;
    /** The website's backdrop-filter: what's behind the pop-up, blurred, under its dim colour (every Android version). */
    private void blur(FrameLayout root, float r) {
        blurOf = r;
        if (layer == null) return;
        View page = root.getChildCount() > 0 ? root.getChildAt(0) : null;
        android.graphics.drawable.Drawable dim = new android.graphics.drawable.ColorDrawable(scrimOf);
        android.graphics.Bitmap b = r > 0 && page != null && page != layer ? blurred(page, r) : null;
        layer.setBackground(b == null ? dim : new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[] { bitmap(b), dim }));
    }
    private android.graphics.drawable.Drawable bitmap(android.graphics.Bitmap b) {
        android.graphics.drawable.BitmapDrawable d = new android.graphics.drawable.BitmapDrawable(a.getResources(), b);
        d.setFilterBitmap(true);
        return d;
    }

    /** A blurred picture of a view (CSS blur(r): a Gaussian blur of r px), made small and smoothed. */
    static android.graphics.Bitmap blurred(View v, float rDp) {
        int w = v.getWidth(), h = v.getHeight();
        if (w <= 0 || h <= 0) return null;
        int k = 4, sw = Math.max(1, w / k), sh = Math.max(1, h / k);
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(sw, sh, android.graphics.Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(Look.BG);
        c.scale(sw / (float) w, sh / (float) h);
        try { v.draw(c); } catch (Exception e) { return null; }
        float sigma = Look.px(v.getContext(), rDp) / k;
        int[] px = new int[sw * sh], tmp = new int[sw * sh];
        b.getPixels(px, 0, sw, 0, 0, sw, sh);
        for (int box : boxes(sigma, 3)) { boxBlur(px, tmp, sw, sh, (box - 1) / 2, true); boxBlur(tmp, px, sw, sh, (box - 1) / 2, false); }
        b.setPixels(px, 0, sw, 0, 0, sw, sh);
        return b;
    }
    private static int[] boxes(float sigma, int n) {
        double wIdeal = Math.sqrt((12 * sigma * sigma / n) + 1);
        int wl = (int) Math.floor(wIdeal); if (wl % 2 == 0) wl--;
        int wu = wl + 2;
        double mIdeal = (12 * sigma * sigma - n * wl * wl - 4 * n * wl - 3 * n) / (-4 * wl - 4);
        long m = Math.round(mIdeal);
        int[] s = new int[n]; for (int i = 0; i < n; i++) s[i] = i < m ? wl : wu;
        return s;
    }
    private static void boxBlur(int[] src, int[] dst, int w, int h, int r, boolean horiz) {
        if (r <= 0) { System.arraycopy(src, 0, dst, 0, src.length); return; }
        int len = horiz ? w : h, lines = horiz ? h : w;
        float inv = 1f / (2 * r + 1);
        for (int ln = 0; ln < lines; ln++) {
            int sa = 0, sr = 0, sg = 0, sb = 0;
            for (int i = -r; i <= r; i++) { int q = src[idx(ln, Math.max(0, Math.min(len - 1, i)), w, horiz)]; sa += q >>> 24; sr += (q >> 16) & 255; sg += (q >> 8) & 255; sb += q & 255; }
            for (int i = 0; i < len; i++) {
                dst[idx(ln, i, w, horiz)] = (Math.round(sa * inv) << 24) | (Math.round(sr * inv) << 16) | (Math.round(sg * inv) << 8) | Math.round(sb * inv);
                int out = src[idx(ln, Math.max(0, i - r), w, horiz)], in = src[idx(ln, Math.min(len - 1, i + r + 1), w, horiz)];
                sa += (in >>> 24) - (out >>> 24); sr += ((in >> 16) & 255) - ((out >> 16) & 255); sg += ((in >> 8) & 255) - ((out >> 8) & 255); sb += (in & 255) - (out & 255);
            }
        }
    }
    private static int idx(int line, int i, int w, boolean horiz) { return horiz ? line * w + i : i * w + line; }

    private FrameLayout cover(int scrim, float blurPx) {
        FrameLayout root = a.rootView();
        FrameLayout l = new FrameLayout(a);
        scrimOf = scrim;
        l.setBackgroundColor(scrim);
        l.setClickable(true);                     // nothing behind it can be pressed
        layer = l;
        root.addView(l, new FrameLayout.LayoutParams(M, M));
        blur(root, blurPx);
        return l;
    }

    private void close() {
        if (layer == null) return;
        FrameLayout root = a.rootView();
        root.removeView(layer);
        layer = null;
        tourEnd = null;
        next();
    }

    /** Back closes the pop-up the way its own button would. Returns true if it handled Back. */
    boolean back() {
        if (tourEnd != null) { tourEnd.run(); return true; }
        if (layer != null) return true;         // the website's pop-ups close only with their own buttons
        return false;
    }

    // ================= celebrations =================
    private static final String[] COMBO = { "", "", "Double win", "Triple win" };

    void celebrate(String kind, JSONArray badges, JSONObject lvl) {
        int n = badges == null ? 0 : badges.length();
        JSONObject one = n > 0 ? badges.optJSONObject(0) : null;
        String combo = "badges".equals(kind) && n >= 2 ? (n < COMBO.length ? COMBO[n] : n + " wins") : "";
        String title = "welcome".equals(kind) ? "Welcome to the new Meet" : "level".equals(kind) ? "Level " + lvl.optInt("level") + ": " + lvl.optString("title")
            : !combo.isEmpty() ? combo + "!" : one != null ? one.optString("name") : "Well done";
        String text = "welcome".equals(kind) ? (n > 0 ? "You’ve already earned " + n + " achievement" + (n == 1 ? "" : "s") + ". They’re yours now, on your profile." : "Host meetings to earn achievements, levels and rewards. Every milestone is celebrated here.")
            : "level".equals(kind) ? "You reached level " + lvl.optInt("level") + ". " + (lvl.optInt("toNext") > 0 ? String.format(Locale.US, "%,d", lvl.optInt("toNext")) + " XP to the next one." : "The top level. Legendary.")
            : !combo.isEmpty() ? "You unlocked these together." : one != null ? one.optString("desc") + "." : "";

        FrameLayout l = cover(Color.argb(178, 4, 4, 10), 8);
        CeleCard card = new CeleCard(a, 36, 97, 12, 0.25f, 2.6f, 5);
        card.setPadding(dp(25), dp(31), dp(25), dp(25));
        LinearLayout col = card.col;
        if (!combo.isEmpty()) { col.addView(comboTag(combo.toUpperCase(Locale.ROOT), "star", false), centered(W, W, 0)); }
        View medal = medal("level".equals(kind) ? String.valueOf(lvl.optInt("level")) : null, "welcome".equals(kind) ? "rocket" : "trophy");
        col.addView(medal, centered(dp(118 + 2 * 60), dp(118 + 2 * 60), combo.isEmpty() ? 4 - 60 : 4 - 60 + 0.3f, -60 + 14));
        col.addView(centerText(tv(title, 28, "hubot-700", PAPER, 42, -0.56f)), lp(M, W));
        LinearLayout.LayoutParams pl = lp(M, W); pl.topMargin = dp(8); pl.bottomMargin = dp(16);
        col.addView(centerText(tv(text, 15, "mona-400", Look.a(0.78f, Look.WHITE), 22.5f, 0)), pl);
        if (n > 0) for (int i = 0; i < Math.min(6, n); i++) {
            JSONObject b = badges.optJSONObject(i);
            col.addView(perk("trophy", "y", b.optString("name"), b.optString("desc"), "+100 XP", 12, 14, 36, 11, 11.6667f, 21), perkLp(8));
        }
        if (n > 6) { LinearLayout.LayoutParams ml = lp(M, W); ml.bottomMargin = dp(8); col.addView(centerText(tv("and " + (n - 6) + " more on your profile", 15, "mona-400", Look.a(0.78f, Look.WHITE), 22.5f, 0)), ml); }
        if ("welcome".equals(kind) && lvl != null) col.addView(perk("star", "g", "Level " + lvl.optInt("level") + ": " + lvl.optString("title"), String.format(Locale.US, "%,d", lvl.optInt("xp")) + " XP from everything you’ve hosted", null, 12, 14, 36, 11, 11.6667f, 21), perkLp(8));
        Flow row = new Flow(a, dp(8), dp(8));
        String shareWhat = "level".equals(kind) ? "I reached level " + lvl.optInt("level") + " (" + lvl.optString("title") + ") on Olexweb Meet" : one != null ? "I earned “" + one.optString("name") + "” on Olexweb Meet" : "I’m on the new Olexweb Meet";
        JSONObject me = a.homeData() == null ? null : a.homeData().optJSONObject("me");
        JSONObject comm = a.homeData() == null ? null : a.homeData().optJSONObject("community");
        String handle = comm == null ? "" : comm.optString("handle", "");
        boolean pub = comm != null && comm.optBoolean("public");
        String url = !handle.isEmpty() && pub && one != null && !"level".equals(kind) ? Api.BASE + "/meet/h/" + handle + "/a/" + one.optString("id") : Api.BASE;
        String done = "welcome".equals(kind) ? "Let’s go" : "Keep going";
        String ck = kind;
        row.addView(btn("go", done, null, false, v -> {
            close();
            a.post("/api/meet/home", MainActivity.body("action", "seen").put2("badges", !"level".equals(ck)).put2("level", lvl == null ? 0 : lvl.optInt("level")).put2("welcome", "welcome".equals(ck)).o);
        }));
        row.addView(btn("w", "Share", "out", false, v -> Ui.share(a, shareWhat, url)));
        if (one != null && "badges".equals(kind) && n == 1) { String id = one.optString("id"); row.addView(btn("white-line", "Save card", null, false, v -> Ui.openOutside(a, Uri.parse(Api.BASE + "/api/meet/card?b=" + Uri.encode(id))))); }
        LinearLayout.LayoutParams rl = lp(M, W); rl.topMargin = dp(n > 0 || "welcome".equals(kind) ? 14 - 8 : 14 - 16 + 16);
        if (n == 0 && !"welcome".equals(kind)) rl.topMargin = 0;                  // the text's 16 px is more than the row's 14
        col.addView(row, rl);
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(M, W, Gravity.CENTER);
        cl.leftMargin = cl.rightMargin = dp(16);
        l.addView(card, cl);
        pop(card); spin(medal);
    }

    private LinearLayout.LayoutParams perkLp(int bottom) { LinearLayout.LayoutParams p = lp(M, W); p.bottomMargin = dp(bottom); return p; }
    private LinearLayout.LayoutParams centered(int w, int h, float top) { return centered(w, h, top, 0); }
    private LinearLayout.LayoutParams centered(int w, int h, float top, float bottom) { LinearLayout.LayoutParams p = lp(w, h); p.gravity = Gravity.CENTER_HORIZONTAL; p.topMargin = Math.round(px(top)); p.bottomMargin = Math.round(px(bottom)); return p; }
    private static TextView centerText(TextView t) { t.setGravity(Gravity.CENTER_HORIZONTAL); return t; }

    /** .combo-tag: the gold pill (Double win, New update, What's new). */
    private TextView comboTag(String s, String icon, boolean wide) {
        TextView t = tv(s, 11, "mona-850", 0xff2b1f00, 16.5f, 0.88f);
        t.setPadding(dp(11), dp(5), dp(11), dp(5));
        t.setGravity(Gravity.CENTER_VERTICAL | (wide ? Gravity.START : Gravity.CENTER_HORIZONTAL));
        Look.Icon ic = Look.icon(a, icon, 14, 0xff2b1f00);
        ic.setBounds(0, 0, dp(14), dp(14));
        t.setCompoundDrawables(ic, null, null, null);
        t.setCompoundDrawablePadding(dp(6));
        Look.box(a).grad(90, 0xfff6e3a6, Look.SUN).r(999).on(t);
        return t;
    }

    /** .medal: the gold rounded square with its glow (a level number, or a trophy or rocket). */
    private View medal(String number, String icon) {
        View v = new View(a) {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG);
            final Look.Icon ic = Look.icon(a, icon, 54, 0xff3a2a00);
            @Override protected void onDraw(Canvas c) {
                float s = px(118), o = px(60), r = px(38);
                RectF box = new RectF(o, o, o + s, o + s);
                glow.setColor(Look.a(0.35f, Look.SUN));
                glow.setMaskFilter(new BlurMaskFilter(px(50) / 2, BlurMaskFilter.Blur.NORMAL));
                RectF g = new RectF(box); g.offset(0, px(20));
                c.drawRoundRect(g, r, r, glow);
                ring.setColor(Look.a(0.18f, Look.SUN));
                RectF rr = new RectF(box); rr.inset(-px(8), -px(8));
                c.drawRoundRect(rr, r + px(8), r + px(8), ring);
                SweepGradient sg = new SweepGradient(box.centerX(), box.centerY(), new int[] { 0xfff6e3a6, Look.SUN, 0xffc9a44a, Look.SUN, 0xfff6e3a6 }, new float[] { 0, 0.25f, 0.5f, 0.75f, 1 });
                Matrix m = new Matrix(); m.setRotate(210 - 90, box.centerX(), box.centerY()); sg.setLocalMatrix(m);
                p.setShader(sg);
                c.drawRoundRect(box, r, r, p);
                if (number != null) {
                    Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
                    t.setTypeface(Look.font(a, "hubot-850")); t.setTextSize(px(52)); t.setColor(0xff3a2a00); t.setTextAlign(Paint.Align.CENTER);
                    Paint.FontMetrics fm = t.getFontMetrics();
                    c.drawText(number, box.centerX(), box.centerY() - (fm.ascent + fm.descent) / 2, t);
                } else {
                    int is = dp(54), l = Math.round(box.centerX() - is / 2f), tp = Math.round(box.centerY() - is / 2f);
                    ic.setBounds(l, tp, l + is, tp + is); ic.draw(c);
                }
            }
        };
        v.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        return v;
    }

    /** .perk: a translucent row with a coloured square, a bold line, a small line and maybe "+100 XP". */
    private View perk(String icon, String bg, String bold, String small, String xp, int padV, int padH, int ni, int niR, float smallSize, float smallLh) {
        PerkRow r = new PerkRow(a, dp(12));
        r.setPadding(dp(padH), dp(padV), dp(padH), dp(padV));
        Look.box(a).fill(Look.a(0.08f, Look.WHITE)).border(Look.a(0.12f, Look.WHITE)).r(16).on(r);
        r.addView(ni(icon, bg, ni, niR, 20), new LinearLayout.LayoutParams(dp(ni), dp(ni)));
        LinearLayout t = new LinearLayout(a); t.setOrientation(LinearLayout.VERTICAL);
        t.addView(tv(bold, 14, "mona-700", PAPER, 21, 0));
        t.addView(tv(small, smallSize, "mona-400", Look.a(0.65f, Look.WHITE), Math.max(smallLh, 0), 0));
        r.addView(t, lp(W, W));
        if (xp != null) { TextView x = tv(xp, 13, "mona-850", Look.SUN, 19.5f, 0); r.addView(x, lp(W, W)); r.xp = x; }
        r.text = t;
        return r;
    }

    /** .ni with one of the website's colour classes (bg-g, bg-b, bg-o, bg-v, bg-y). */
    private View ni(String icon, String bg, int size, int radius, int iconSize) {
        int col; Look.Box b = Look.box(a).r(radius);
        switch (bg) {
            case "g": b.fill(Look.G); col = Look.INK; break;
            case "b": b.fill(0xff13301a).border(Look.a(0.3f, Look.G)); col = Look.G; break;
            case "o": b.fill(0xff1d4426); col = Look.MINT; break;
            case "v": b.fill(0xff0a0b0a).border(Look.a(0.35f, Look.G)); col = Look.G; break;
            default: b.grad(135, 0xfff1d68e, Look.SUN); col = 0xff3a2a00; break;
        }
        return Look.iconBox(a, icon, size, iconSize, col, b);
    }

    /** The website's .btn kinds: go (green), w (white), white-line (Save card), plain, quiet; sm = the small size. */
    TextView btn(String kind, String s, String icon, boolean sm, View.OnClickListener on) { return button(a, kind, s, icon, sm, on); }

    /** The website's .btn (go, w, white-line, plain, quiet; sm = small). */
    static TextView button(Context a, String kind, String s, String icon, boolean sm, View.OnClickListener on) {
        int fg = "go".equals(kind) ? Look.INK : "w".equals(kind) ? 0xff111111 : "white-line".equals(kind) ? Look.WHITE : "quiet".equals(kind) ? Look.DIM : Look.FG;
        TextView b = Look.text(a, s, sm ? 14 : 15, "mona-750", fg, sm ? 21 : 22.5f, 0);
        b.setGravity(Gravity.CENTER);
        int ph = sm ? 15 : 20, pv = sm ? 9 : 12;
        b.setPadding(Look.dp(a, ph + 1), Look.dp(a, pv + 1), Look.dp(a, ph + 1), Look.dp(a, pv + 1));
        if (icon != null) {
            Look.Icon ic = Look.icon(a, icon, 20, fg);
            ic.setBounds(0, 0, Look.dp(a, 20), Look.dp(a, 20));
            b.setCompoundDrawables(ic, null, null, null);
            b.setCompoundDrawablePadding(Look.dp(a, 8));
        }
        Look.Box bx = Look.box(a).r(999);
        switch (kind) {
            case "go": bx.fill(Look.G).border(Look.G).shadow(Look.a(0.3f, Look.G), 8, 24); break;
            case "w": bx.fill(Look.WHITE).border(Look.WHITE); break;
            case "white-line": bx.border(Look.a(0.3f, Look.WHITE)); break;
            case "quiet": break;
            default: bx.border(Look.LINE2); break;
        }
        if ("go".equals(kind)) {                  // the glow spills outside: room for it, drawn inside the view
            int g = Look.dp(a, 24);
            bx.inset(24);
            b.setPadding(b.getPaddingLeft() + g, b.getPaddingTop() + g, b.getPaddingRight() + g, b.getPaddingBottom() + g);
            b.setTag(R_GLOW, g);
        }
        bx.on(b);
        b.setOnClickListener(on);
        b.setTag(R_BTN, Boolean.TRUE);
        return b;
    }
    static final int R_BTN = 0x7f0a0001, R_GLOW = 0x7f0a0002, R_GLOWHOLD = 0x7f0a0003;

    // ================= What's new (the news Olexweb posts) =================
    void whatsNew(JSONObject news) {
        JSONArray items = news.optJSONArray("items");
        List<JSONObject> list = new ArrayList<>();
        if (items != null && items.length() > 0) for (int i = 0; i < items.length(); i++) list.add(items.optJSONObject(i)); else list.add(news);
        FrameLayout l = cover(Look.a(0.55f, 0), 6);
        LinearLayout card = new LinearLayout(a); card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(23), dp(23), dp(23), dp(23));
        Look.box(a).fill(Look.CARD).border(Look.LINE2).r(24, 24, 0, 0).on(card);
        card.addView(tv("What’s new", 19, "hubot-700", Look.FG, 28.5f, -0.38f));
        ScrollView sv = new ScrollView(a); sv.setVerticalScrollBarEnabled(true);
        LinearLayout box = new LinearLayout(a); box.setOrientation(LinearLayout.VERTICAL); box.setPadding(0, 0, dp(4), 0);
        for (int i = 0; i < list.size(); i++) {
            JSONObject n = list.get(i);
            LinearLayout it = new LinearLayout(a); it.setOrientation(LinearLayout.VERTICAL);
            if (i > 0) { it.setPadding(0, 0, 0, 0); View line = new View(a); line.setBackgroundColor(Look.LINE); it.addView(line, new LinearLayout.LayoutParams(M, dp(1)) {{ bottomMargin = dp(16); }}); }
            it.addView(pill(i == 0 ? "New" : "Also new"), lp(W, W));
            LinearLayout.LayoutParams hl = lp(W, W); hl.topMargin = dp(8);
            it.addView(tv(n.optString("title"), 24, "hubot-700", Look.FG, 36, -0.48f), hl);
            if (!n.optString("body").isEmpty()) { LinearLayout.LayoutParams bl = lp(W, W); bl.topMargin = dp(8); it.addView(tv(n.optString("body"), 15, "mona-400", Look.DIM, 22.5f, 0), bl); }
            LinearLayout.LayoutParams il = lp(W, W); if (i > 0) il.topMargin = dp(18);
            box.addView(it, il);
        }
        sv.addView(box);
        int maxH = Math.min(Math.round(a.getResources().getDisplayMetrics().heightPixels * 0.6f), dp(520));
        FrameLayout svHold = new FrameLayout(a) {
            @Override protected void onMeasure(int w, int h) { super.onMeasure(w, MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST)); }
        };
        svHold.addView(sv);
        LinearLayout.LayoutParams sl = lp(M, W); sl.topMargin = dp(10);
        card.addView(svHold, sl);
        TextView got = btn("go", "Scroll to read it all", null, false, null);
        got.setEnabled(false); got.setAlpha(0.55f);
        Runnable check = () -> {
            View c = sv.getChildAt(0);
            if (c == null) return;
            if (sv.getScrollY() + sv.getHeight() >= c.getHeight() - dp(8)) { got.setEnabled(true); got.setAlpha(1f); got.setText("Got it"); }
        };
        sv.getViewTreeObserver().addOnScrollChangedListener(check::run);
        sv.post(check);
        got.setOnClickListener(v -> { close(); a.post("/api/meet/home", MainActivity.body("action", "seen").put2("news", news.optLong("id")).o); });
        int g = dp(24);
        LinearLayout.LayoutParams gl = lp(M, W); gl.topMargin = dp(24) - g; gl.leftMargin = gl.rightMargin = -g; gl.bottomMargin = -g;
        card.addView(got, gl);
        card.setClipChildren(false); card.setClipToPadding(false);
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(M, W, Gravity.BOTTOM);
        l.addView(card, cl);
        if (Build.VERSION.SDK_INT >= 0 && sv.getChildAt(0) != null) sv.post(check);
    }

    /** .pill: a small rounded label with a green dot. */
    private View pill(String s) {
        LinearLayout p = new LinearLayout(a); p.setGravity(Gravity.CENTER_VERTICAL);
        p.setPadding(dp(13), dp(7), dp(13), dp(7));
        Look.box(a).fill(Look.CARD).border(Look.LINE2).r(999).on(p);
        View dot = new View(a) {
            final Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c) { float r = px(4); q.setColor(Look.a(0.2f, Look.G)); c.drawCircle(getWidth() / 2f, getHeight() / 2f, r + px(4), q); q.setColor(Look.G); c.drawCircle(getWidth() / 2f, getHeight() / 2f, r, q); }
        };
        p.setClipChildren(false); p.setClipToPadding(false);
        p.addView(dot, new LinearLayout.LayoutParams(dp(8), dp(8)));
        p.addView(tv(s, 13, "mona-750", Look.FG, 19.5f, 0), new LinearLayout.LayoutParams(W, W) {{ leftMargin = dp(8); }});
        return p;
    }

    // ================= the update announcement =================
    static final String LATEST = "update-2026-12-17";
    static final Object[][] RELEASES = {
        { "update-2026-12-17", "17 December 2026", "Meet just got a lot bigger", "Six things you’ll love.", true, new String[][] {
            { "users", "g", "Bigger calls, less data", "Up to 5,000 people, encrypted, steady on weak networks.", "" },
            { "mic", "o", "Clearer voices", "Quiet voices lifted, noise removed, no jumping tiles.", "" },
            { "play", "v", "Present like a pro", "Slides from your phone, background music, video meetings.", "pro" },
            { "chat", "b", "Bring your room to life", "Polls, quizzes, file sharing and breakout rooms.", "pro" },
            { "search", "y", "Meeting memory", "Search everything said in your meetings.", "pro" },
            { "bell", "g", "Never miss a meeting", "Phone reminders, faster opening, app shortcuts.", "" } } },
        { "update-2026-11-30", "30 November 2026", "Find meetings on Community", null, false, new String[][] {
            { "search", "g", "Community", "A new page where anyone can find public meetings by title, host or topic, with filters for live now, today, this week, free or paid.", "" },
            { "users", "b", "List your meeting publicly", "When you schedule, tick List publicly and pick a topic. Nothing is public unless you tick it; encrypted and members-only meetings stay private.", "" },
            { "trophy", "y", "Top hosts and people", "See this month’s top hosts and everyone with a public profile. No messaging: register, join, or share the link.", "" },
            { "cal", "v", "Add to calendar everywhere", "Every public meeting and booked call has Add to Google Calendar and Apple or Outlook buttons.", "" } } },
        { "update-2026-11-29", "29 November 2026", "Audio first, live captions and your logo", null, false, new String[][] {
            { "mic", "g", "Audio first", "Meetings now start as audio calls, clearer on weak networks and light on data. Audio is free at any size a meeting allows.", "" },
            { "cam", "b", "Up to 5 cameras", "The host and co-hosts can turn on their camera, and anyone else can ask. Video meetings for everyone are part of Pro.", "" },
            { "play", "v", "One screen at a time", "Everyone sees who is sharing, and the host or a co-host can take over.", "" },
            { "chat", "o", "Live captions (Pro)", "See what’s said as text. Speakers need Chrome or Edge on a computer; everyone else just reads.", "" },
            { "link", "g", "WhatsApp invites", "One tap to share with Register now, Join now or Enter now, and every link shows the meeting’s own picture. Free.", "" },
            { "star", "y", "Your logo on your meetings (Pro)", "Add a logo, photo or text, faint over everyone or small in the corner, with a preview first.", "" } } },
        { "big-update-2026-11", "28 November 2026", "Meet just got better", null, false, new String[][] {
            { "star", "y", "Pro, your way", "Pro for just one meeting, a free Pro meeting at your 3rd meeting and another at 10 badges, and a new Billing page with all your payments.", "" },
            { "user", "b", "You, in every call", "Your profile photo shows on the join screen and in the call, and your mic starts off so you join calmly.", "" },
            { "out", "g", "Meet on your home screen", "Install Olexweb Meet like an app with one tap, with easy steps for iPhone.", "" },
            { "trophy", "v", "New badges and the spotlight", "Learner and critic, Super connector and Ambassador badges, a week in the spotlight, and 15% of your friends’ Pro payments for 6 months.", "" },
            { "spark", "o", "Smarter and safer", "Quiet meetings end by themselves (with a warning first), a guided tour of the app, and you can delete your account any time.", "" } } },
    };
    static final String TOUR_KEY = "meet-tour-v1", ANN_KEY = "meet-announce-" + LATEST;
    static final long NEW_FROM = 1764284400000L;   // 2026-11-28T00:00:00+01:00: accounts from then on get the tour by themselves

    private JSONObject annState() { JSONObject s = MainActivity.parse(Api.kept(a, ANN_KEY)); return s == null ? new JSONObject() : s; }
    private boolean announceDue() {
        JSONObject s = annState();
        if (s.optBoolean("off") || s.optInt("times") >= 7) return false;
        return !s.has("last") || System.currentTimeMillis() - s.optLong("last") >= 864e5;
    }

    /** The announcement: the newest update (all = every update, from the menu's What's new). */
    void announce(boolean all) {
        if (!all) { JSONObject s = annState(); try { s.put("times", s.optInt("times") + 1).put("last", System.currentTimeMillis()); } catch (Exception ignored) { } Api.keep(a, ANN_KEY, s.toString()); }
        Object[] latest = RELEASES[0];
        boolean six = !all && (Boolean) latest[4];
        FrameLayout l = cover(Color.argb(178, 4, 4, 10), 8);
        CeleCard card = new CeleCard(a, 30, 89, 10, 0.3f, 2.8f, 4);
        if (six) card.setPadding(dp(17), dp(21), dp(17), dp(15)); else card.setPadding(dp(21), dp(25), dp(21), dp(19));
        LinearLayout col = card.col;
        col.addView(comboTag(all ? "WHAT’S NEW" : "NEW UPDATE", "rocket", true), lp(M, W));
        LinearLayout.LayoutParams hl = lp(M, W); hl.topMargin = dp(six ? 10 : 12);
        col.addView(centerText(tv(all ? "Everything new in Meet" : (String) latest[2], six ? 24 : 28, "hubot-700", PAPER, six ? 36 : 42, six ? -0.48f : -0.56f)), hl);
        LinearLayout.LayoutParams pl = lp(M, W); pl.topMargin = dp(six ? 2 : 6); pl.bottomMargin = dp(six ? 10 : 14);
        col.addView(centerText(tv(all ? "Every update, newest first." : latest[3] != null ? (String) latest[3] : "Here’s everything new, in one place. You can see it again any time from What’s new.", 15, "mona-400", Look.a(0.78f, Look.WHITE), 22.5f, 0)), pl);
        ScrollView sv = new ScrollView(a);
        LinearLayout list = new LinearLayout(a); list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(4), 0, dp(4), 0);
        int k = 0;
        for (Object[] r : all ? RELEASES : new Object[][] { latest }) {
            if (all) {
                SpannableStringBuilder sb = new SpannableStringBuilder();
                sb.append((String) r[2]); sb.setSpan(new FontSpan(Look.font(a, "mona-700")), 0, sb.length(), 0);
                sb.append(" · ").append((String) r[1]);
                TextView h = centerText(tv(sb, 13, "mona-400", Look.a(0.78f, Look.WHITE), 19.5f, 0));
                LinearLayout.LayoutParams rl = lp(M, W); rl.topMargin = dp(10); rl.bottomMargin = dp(4);
                list.addView(h, rl);
            }
            String[][] groups = (String[][]) r[5];
            for (int i = 0; i < groups.length; i++) {
                String[] g = groups[i];
                View p = annItem(g, six);
                list.addView(p, perkLp(six ? 6 : 8));
                rise(p, 150 + i * 90);
                k++;
            }
        }
        sv.addView(list);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(M, 0, 1); sl.leftMargin = sl.rightMargin = -dp(4);   // the list shrinks and scrolls when the card would be taller than the screen
        card.list = sv;
        FrameLayout svClip = new FrameLayout(a);                       // keeps the scrolled list inside its place
        svClip.addView(sv, new FrameLayout.LayoutParams(M, M));
        col.addView(svClip, sl);
        Flow row = new Flow(a, dp(8), dp(8));
        CheckBoxLine never = all ? null : new CheckBoxLine(a, "Don’t show this again");
        row.addView(btn("go", "Let’s go", null, false, v -> { if (never != null && never.on) offAnnounce(); close(); }));
        row.addView(btn("w", "Take the tour", "spark", false, v -> { if (never != null && never.on) offAnnounce(); close(); queue.add(0, this::tour); next(); }));
        LinearLayout.LayoutParams rl = lp(M, W); rl.topMargin = dp(six ? 8 : 12);
        col.addView(row, rl);
        if (never != null) { LinearLayout.LayoutParams nl = lp(W, W); nl.gravity = Gravity.CENTER_HORIZONTAL; nl.topMargin = dp(six ? 8 : 12); col.addView(never, nl); }
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(M, W, Gravity.CENTER);
        cl.leftMargin = cl.rightMargin = cl.topMargin = cl.bottomMargin = dp(16);
        l.addView(card, cl);
        pop(card);
    }

    private void offAnnounce() { JSONObject s = annState(); try { s.put("off", true); } catch (Exception ignored) { } Api.keep(a, ANN_KEY, s.toString()); }

    private View annItem(String[] g, boolean six) {
        PerkRow r = new PerkRow(a, dp(six ? 11 : 12));
        r.top = !six;
        r.setPadding(dp(six ? 13 : 13), dp(six ? 10 : 12), dp(13), dp(six ? 10 : 12));
        Look.box(a).fill(Look.a(0.08f, Look.WHITE)).border(Look.a(0.12f, Look.WHITE)).r(16).on(r);
        r.addView(ni(g[0], g[1], six ? 34 : 36, 11, 20), new LinearLayout.LayoutParams(dp(six ? 34 : 36), dp(six ? 34 : 36)));
        LinearLayout t = new LinearLayout(a); t.setOrientation(LinearLayout.VERTICAL);
        LinearLayout head = new LinearLayout(a); head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(tv(g[2], 14, "mona-700", PAPER, 21, 0));
        if ("pro".equals(g[4])) {
            TextView pro = tv("PRO", 10, "mona-850", 0xff1d1503, 15, 1);
            pro.setPadding(dp(7), dp(2), dp(7), dp(1));
            Look.box(a).grad(135, 0xffffe08a, 0xfff2b33d).r(999).on(pro);
            head.addView(pro, new LinearLayout.LayoutParams(W, W) {{ leftMargin = dp(8); }});
        }
        t.addView(head);
        LinearLayout.LayoutParams sl = lp(M, W); sl.topMargin = dp(six ? 1 : 2);
        t.addView(tv(g[3], six ? 12.5f : 11.6667f, "mona-400", Look.a(0.65f, Look.WHITE), six ? 16.875f : 16.3f, 0), sl);
        r.addView(t, lp(W, W));
        r.text = t;
        return r;
    }

    // ================= the guided tour =================
    private Runnable tourEnd;

    private boolean tourDue(JSONObject h) {
        if (!"done".equals(Api.kept(a, TOUR_KEY)) && h != null) {
            JSONObject me = h.optJSONObject("me");
            Date since = me == null ? null : MainActivity.parseIso(me.optString("since"));
            return since != null && since.getTime() >= NEW_FROM;
        }
        return false;
    }

    static final String[][] TOUR = {
        { "new", "Start or schedule a meeting", "Start a meeting right now (audio first, up to 5 cameras), open your own room, or schedule one for later and share the invite." },
        { "home", "Home", "Your meetings coming up, your progress and quick things to do next." },
        { "meetings", "Meetings", "Every meeting you made: copy the link, edit it, see who signed up and who came." },
        { "room", "My room", "Your own meeting link that never changes. Tap it to go in, and the link is copied for you." },
        { "notes", "Recordings and notes", "Recordings, transcripts and AI notes from your meetings." },
        { "profile", "My profile", "Your photo, your badges and your public page that people can follow." },
        { "leaders", "Leaderboard", "The top hosts this month. Winners get Pro days and the spotlight." },
        { "earn", "Earn", "Sell tickets, course bundles, one-on-one sessions and memberships, and earn from people you invite." },
        { "billing", "Billing", "Your plan, buying Pro, your free Pro meetings and your payments." },
        { "help", "Help", "Ask Olex AI anything about Meet, or send a question to the Olexweb team." },
        { "settings", "Settings", "Light or dark look, installing the app, signing out and your account." },
        { "bell", "Notifications", "New badges, rewards, payments and meetings starting soon show up here." },
    };

    /** The tour: one part lit up at a time with a short note; the menu slides open for the menu parts. */
    void tour() {
        FrameLayout root = a.rootView();
        FrameLayout l = new FrameLayout(a);
        l.setClickable(true);
        layer = l;
        TourHole hole = new TourHole(a);
        l.addView(hole, new FrameLayout.LayoutParams(M, M));
        LinearLayout card = new LinearLayout(a); card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(17), dp(17), dp(17), dp(15));
        Look.box(a).fill(Look.CARD).border(Look.LINE).r(18).shadow(Look.a(0.5f, 0), 20, 60).inset(0).on(card);
        card.setElevation(0);
        TextView count = tv("", 12.5f, "mona-400", Look.DIM, 18.75f, 0);
        TextView title = tv("", 18, "hubot-700", Look.FG, 27, -0.36f);
        TextView text = tv("", 15, "mona-400", Look.DIM, 22.5f, 0);
        card.addView(count);
        card.addView(title, new LinearLayout.LayoutParams(M, W) {{ topMargin = dp(6); }});
        card.addView(text, new LinearLayout.LayoutParams(M, W) {{ topMargin = dp(6); }});
        LinearLayout btns = new LinearLayout(a); btns.setGravity(Gravity.CENTER_VERTICAL);
        btns.setClipChildren(false); btns.setClipToPadding(false); card.setClipChildren(false); card.setClipToPadding(false);
        card.addView(btns, new LinearLayout.LayoutParams(M, W) {{ topMargin = dp(14); }});
        l.addView(card, new FrameLayout.LayoutParams(Math.min(dp(340), a.getResources().getDisplayMetrics().widthPixels - dp(32)), W));
        root.addView(l, new FrameLayout.LayoutParams(M, M));
        int[] i = { 0 };
        Runnable[] show = new Runnable[1];
        tourEnd = () -> { Api.keep(a, TOUR_KEY, "done"); a.closeMenu(true); tourEnd = null; FrameLayout rt = a.rootView(); rt.removeView(l); layer = null; next(); };
        show[0] = () -> {
            String[] s = TOUR[i[0]];
            boolean menu = !"bell".equals(s[0]);
            boolean last = i[0] == TOUR.length - 1;
            count.setText((i[0] + 1) + " of " + TOUR.length);
            title.setText(s[1]); text.setText(s[2]);
            btns.removeAllViews();
            btns.addView(btn("quiet", "Skip", null, true, v -> tourEnd.run()));
            btns.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
            if (i[0] > 0) btns.addView(btn("plain", "Back", null, true, v -> { i[0]--; show[0].run(); }), new LinearLayout.LayoutParams(W, W) {{ rightMargin = dp(8) - dp(24); }});
            TextView nx = btn("go", last ? "Finish" : "Next", null, true, v -> { if (last) tourEnd.run(); else { i[0]++; show[0].run(); } });
            LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(W, W); nl.topMargin = nl.bottomMargin = -dp(24); nl.rightMargin = -dp(24);
            btns.addView(nx, nl);
            Runnable place = () -> {
                View target = menu ? a.menuItem(s[0]) : a.bellView();
                RectF r = null;
                if (target != null && target.isShown()) {
                    int[] at = new int[2], base = new int[2]; target.getLocationInWindow(at); l.getLocationInWindow(base);
                    r = new RectF(at[0] - base[0] - px(6), at[1] - base[1] - px(6), at[0] - base[0] + target.getWidth() + px(6), at[1] - base[1] + target.getHeight() + px(6));
                }
                hole.to(r);
                FrameLayout.LayoutParams cl = (FrameLayout.LayoutParams) card.getLayoutParams();
                int vw = l.getWidth(), vh = l.getHeight(), w = cl.width;
                card.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
                int ch = card.getMeasuredHeight();
                cl.gravity = Gravity.TOP | Gravity.START;
                if (r == null) { cl.leftMargin = dp(16); cl.topMargin = vh - dp(16) - ch; }
                else {
                    float below = r.bottom + px(12);
                    int left = Math.round(Math.max(px(16), Math.min(r.left, vw - w - px(16))));
                    cl.leftMargin = left;
                    if (below + px(200) < vh) cl.topMargin = Math.round(below);
                    else cl.topMargin = Math.round(r.top - px(12) - ch);
                }
                card.setLayoutParams(cl);
            };
            if (menu) { a.openMenuNow(); l.postDelayed(place, still ? 0 : 420); }
            else { a.closeMenu(false); l.postDelayed(place, still ? 0 : 60); }
        };
        l.post(show[0]);
    }

    // ================= the bell's list =================
    private View panel;
    boolean bellOpen() { return panel != null; }
    void closeBell() { if (panel != null && panel.getParent() != null) ((ViewGroup) panel.getParent()).removeView(panel); panel = null; }

    /** .np: the bell's list under the top bar (reminders, then notices), with Close. */
    void bell(FrameLayout screen, JSONObject h, Runnable afterRead) {
        if (panel != null) { closeBell(); return; }
        JSONObject dash = h.optJSONObject("dash");
        if (dash != null && dash.optInt("unread") > 0) {
            a.post("/api/meet/dash", MainActivity.body("action", "read").o);
            try { dash.put("unread", 0); } catch (Exception ignored) { }
            afterRead.run();
        }
        ScrollView sv = new ScrollView(a) {
            @Override protected void onMeasure(int w, int hh) { super.onMeasure(w, MeasureSpec.makeMeasureSpec(getResources().getDisplayMetrics().heightPixels - dp(90), MeasureSpec.AT_MOST)); }
        };
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout col = new LinearLayout(a); col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(9), dp(9), dp(9), dp(9));
        sv.addView(col);
        Look.box(a).fill(Look.light ? 0xffffffff : 0xff121512).border(Look.LINE2).r(24).on(sv);
        LinearLayout head = new LinearLayout(a); head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(12), dp(10), dp(12), dp(6));
        head.addView(tv("Notifications", 17, "hubot-700", Look.FG, 25.5f, -0.34f), new LinearLayout.LayoutParams(0, W, 1));
        TextView cls = tv("Close", 13.5f, "hubot-700", Look.LINK, 20.25f, 0);
        cls.setOnClickListener(v -> closeBell());
        head.addView(cls);
        col.addView(head);
        JSONArray nudges = h.optJSONArray("nudges"), notices = dash == null ? null : dash.optJSONArray("notices");
        int count = 0;
        if (nudges != null) for (int i = 0; i < nudges.length(); i++) {
            JSONObject n = nudges.optJSONObject(i); if (n == null) continue;
            String kind = n.optString("kind");
            String[] ic = "soon".equals(kind) ? new String[] { "clock", "o" } : "streak".equals(kind) ? new String[] { "flame", "y" } : "best".equals(kind) ? new String[] { "rocket", "g" }
                : "rank".equals(kind) ? new String[] { "trophy", "y" } : "spot".equals(kind) ? new String[] { "star", "v" } : "public".equals(kind) ? new String[] { "user", "b" } : new String[] { "spark", "b" };
            List<View> acts = new ArrayList<>();
            String code = n.optString("code", "");
            if (!code.isEmpty() && !n.isNull("code")) {
                acts.add(btnNp("go", "Open room", v -> CallScreen.open(a, Api.BASE + "/" + code)));
                acts.add(btnNp("plain", "Copy link", v -> ((android.content.ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(android.content.ClipData.newPlainText("Meeting link", Api.BASE + "/" + code))));
            }
            if ("public".equals(kind) || "public-auto".equals(kind)) acts.add(btnNp("plain", "Edit profile", v -> { closeBell(); a.goPage("profile"); }));
            col.addView(nt(ic[0], ic[1], n.optString("title"), n.optString("body"), acts, "Reminder", true));
            count++;
        }
        if (notices != null) for (int i = 0; i < notices.length(); i++) {
            JSONObject n = notices.optJSONObject(i); if (n == null) continue;
            List<View> acts = new ArrayList<>();
            String link = n.isNull("link") ? "" : n.optString("link", "");
            if (!link.isEmpty()) acts.add(btnNp("plain", "Open", v -> a.openLink(link)));
            Date at = MainActivity.parseIso(n.optString("at"));
            String when = at == null ? "" : new SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "dMMMhmm"), Locale.getDefault()).format(at);
            col.addView(nt("bell", "b", n.optString("title"), n.isNull("body") ? "" : n.optString("body"), acts, when, !n.optBoolean("read")));
            count++;
        }
        if (count == 0) { TextView e = tv("Nothing yet.", 15, "mona-400", Look.DIM, 22.5f, 0); e.setPadding(dp(12), dp(12), dp(12), dp(12)); col.addView(e); }
        FrameLayout hold = new FrameLayout(a);
        hold.addView(sv, new FrameLayout.LayoutParams(M, W));
        hold.setElevation(dp(30));
        FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(Math.min(dp(400), a.getResources().getDisplayMetrics().widthPixels - dp(24)), W, Gravity.TOP | Gravity.END);
        pl.topMargin = dp(62) + (CallScreen.inCall ? dp(42) : 0); pl.rightMargin = dp(12);
        screen.addView(hold, pl);
        panel = hold;
        fadeUp(hold, 300, 4);
    }

    private TextView btnNp(String kind, String s, View.OnClickListener on) {
        TextView b = btn(kind, s, null, true, on);
        int g = "go".equals(kind) ? dp(24) : 0;
        b.setPadding(dp(13) + g, dp(7) + g, dp(13) + g, dp(7) + g);
        return b;
    }

    /** .nt: one notice (square icon at its top left, bold line, dim line, buttons, small line, green dot when new). */
    private View nt(String icon, String bg, String title, String body, List<View> acts, String small, boolean isNew) {
        FrameLayout f = new FrameLayout(a);
        LinearLayout r = new LinearLayout(a);
        r.setPadding(dp(12), dp(12), dp(12), dp(12));
        View box = niTopLeft(icon, bg);
        r.addView(box, new LinearLayout.LayoutParams(dp(40), dp(40)));
        LinearLayout t = new LinearLayout(a); t.setOrientation(LinearLayout.VERTICAL);
        TextView b = tv(title, 14, "mona-700", Look.FG, 21, 0); b.setPadding(0, 0, dp(14), 0);
        t.addView(b);
        if (body != null && !body.isEmpty()) t.addView(tv(body, 13, "mona-400", Look.DIM, 19.5f, 0));
        if (!acts.isEmpty()) {
            LinearLayout row = new LinearLayout(a); row.setGravity(Gravity.CENTER_VERTICAL);
            row.setClipChildren(false); row.setClipToPadding(false); t.setClipChildren(false); t.setClipToPadding(false); r.setClipChildren(false); r.setClipToPadding(false);
            for (int i = 0; i < acts.size(); i++) {
                View v = acts.get(i);
                boolean glow = v.getTag(R_GLOW) != null;
                LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(W, W);
                int g = glow ? dp(24) : 0;
                l.leftMargin = (i == 0 ? 0 : dp(6)) - g; l.topMargin = l.bottomMargin = -g; l.rightMargin = -g;
                row.addView(v, l);
            }
            t.addView(row, new LinearLayout.LayoutParams(W, W) {{ topMargin = dp(8); }});
        }
        t.addView(tv(small, 11.5f, "mona-400", Look.FAINT, 17.25f, 0), new LinearLayout.LayoutParams(W, W) {{ topMargin = dp(3); }});
        r.addView(t, new LinearLayout.LayoutParams(0, W, 1) {{ leftMargin = dp(12); }});
        f.addView(r);
        if (isNew) {
            View dot = new View(a);
            Look.box(a).fill(Look.G).oval().on(dot);
            FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(dp(8), dp(8), Gravity.TOP | Gravity.END);
            dl.topMargin = dp(16); dl.rightMargin = dp(12);
            f.addView(dot, dl);
        }
        return f;
    }

    /** The website's notice squares keep their icon at the top left (the icon isn't centred there). */
    private View niTopLeft(String icon, String bg) {
        View v = ni(icon, bg, 40, 13, 20);
        View w = new View(a) {
            final Look.Icon ic = Look.icon(a, icon, 20, iconColor(bg));
            @Override protected void onDraw(Canvas c) { super.onDraw(c); ic.setBounds(0, 0, dp(20), dp(20)); ic.draw(c); }
        };
        w.setWillNotDraw(false);
        w.setBackground(v.getBackground());
        return w;
    }
    private static int iconColor(String bg) { switch (bg) { case "g": return Look.INK; case "b": case "v": return Look.G; case "o": return Look.MINT; default: return 0xff3a2a00; } }

    // ================= Your account is paused =================
    View paused(JSONObject p, Runnable reload) {
        LinearLayout c = new LinearLayout(a); c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(17), dp(17), dp(17), dp(17));
        Look.box(a).fill(Look.CARD).border(blend(Look.CORAL, 0.45f)).r(20).on(c);
        c.addView(tv("Your account is paused", 18, "hubot-700", Look.FG, 27, -0.36f), new LinearLayout.LayoutParams(M, W) {{ bottomMargin = dp(14); }});
        c.addView(tv("Nobody else joined " + p.optInt("limit") + " of your meetings, so you can’t make or start meetings for now. Everything else still works.", 15, "mona-400", Look.DIM, 22.5f, 0));
        if (p.optBoolean("appealed")) {
            SpannableStringBuilder sb = new SpannableStringBuilder("Your request was sent.");
            sb.setSpan(new FontSpan(Look.font(a, "mona-700")), 0, sb.length(), 0);
            sb.append(" Olexweb will check it and tell you here.");
            c.addView(tv(sb, 15, "mona-400", Look.FG, 22.5f, 0), new LinearLayout.LayoutParams(M, W) {{ topMargin = dp(15); }});
            return c;
        }
        c.addView(tv("Tell us why, and ask to be let back in", 15, "mona-400", Look.DIM, 22.5f, 0), new LinearLayout.LayoutParams(M, W) {{ topMargin = dp(15); }});
        EditText t = new EditText(a);
        t.setTypeface(Look.font(a, "mona-400")); t.setTextSize(15); t.setTextColor(Look.FG); t.setHintTextColor(Look.FAINT);
        t.setHint("For example: I was testing my camera before my first class.");
        t.setGravity(Gravity.TOP | Gravity.START);
        t.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        t.setFilters(new InputFilter[] { new InputFilter.LengthFilter(1000) });
        t.setMinLines(3); t.setIncludeFontPadding(false); Look.lineHeight(t, 22.5f);
        t.setPadding(dp(15), dp(12), dp(15), dp(12));
        Look.box(a).fill(Look.CARD2).border(Look.LINE2).r(14).on(t);
        t.setMinHeight(dp(91.5f));
        c.addView(t, new LinearLayout.LayoutParams(M, W) {{ topMargin = dp(8); }});
        TextView go = btn("go", "Ask to be let back in", null, false, null);
        go.setEnabled(false); go.setAlpha(0.55f);
        t.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int st, int c1, int a1) { }
            public void onTextChanged(CharSequence s, int st, int b1, int c1) { }
            public void afterTextChanged(Editable s) { boolean ok = s.toString().trim().length() >= 10; go.setEnabled(ok); go.setAlpha(ok ? 1f : 0.55f); }
        });
        go.setOnClickListener(v -> {
            go.setEnabled(false); go.setAlpha(0.55f); go.setText("Sending…");
            Api.call(a, "/api/meet/dash", MainActivity.body("action", "appeal").put2("text", t.getText().toString()).o,
                r -> { t.setText(""); reload.run(); a.say("Sent. Olexweb will check it and tell you."); },
                (m, s) -> { go.setText("Ask to be let back in"); go.setEnabled(true); go.setAlpha(1f); a.say(m); });
        });
        LinearLayout row = new LinearLayout(a); row.setClipChildren(false); row.setClipToPadding(false); c.setClipChildren(false); c.setClipToPadding(false);
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(W, W); gl.leftMargin = gl.topMargin = gl.bottomMargin = gl.rightMargin = -dp(24);
        row.addView(go, gl);
        c.addView(row, new LinearLayout.LayoutParams(M, W) {{ topMargin = dp(8); }});
        return c;
    }
    private static int blend(int col, float alpha) { return Look.a(alpha, col); }

    // ================= You're on Free (what Pro unlocks) =================
    static final String[] PRO_LIST = { "Video recording", "All your past meetings and transcripts", "Sell course bundles", "Paid one-on-one sessions", "Be listed in Find a mentor", "Memberships for your community", "Paid certificates" };
    static boolean lockedFor(JSONObject h) {
        JSONObject d = h == null ? null : h.optJSONObject("dash");
        if (d == null) return false;
        JSONObject pr = d.optJSONObject("pricing"), plan = d.optJSONObject("plan");
        return pr != null && pr.optBoolean("on") && !(plan != null && (plan.optBoolean("pro") || plan.optBoolean("owner")));
    }
    static String naira(long n) { return "₦" + String.format(Locale.US, "%,d", n); }

    View proLocked(JSONObject h) {
        JSONObject prices = h.optJSONObject("dash").optJSONObject("pricing").optJSONObject("prices");
        long month = prices == null ? 0 : prices.optLong("month"), meeting = prices == null ? 0 : prices.optLong("meeting");
        LinearLayout c = new LinearLayout(a); c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(17), dp(17), dp(17), dp(17));
        Look.box(a).grad(160, Look.a(0.10f, Look.SUN), 0x00e9c46a, 0x00e9c46a).stops(0, 0.6f, 1).fill(Look.CARD).border(Look.a(0.45f, Look.SUN)).r(20).on(c);
        LinearLayout head = new LinearLayout(a); head.setGravity(Gravity.CENTER_VERTICAL);
        TextView pro = tv("PRO", 11, "hubot-850", 0xff2a1f00, 16.5f, 0.66f);
        pro.setPadding(dp(8), dp(2), dp(8), dp(2));
        Look.box(a).fill(Look.SUN).r(999).on(pro);
        head.addView(pro, new LinearLayout.LayoutParams(W, W) {{ rightMargin = dp(8); }});
        head.addView(tv("You’re on Free", 18, "hubot-700", Look.FG, 27, -0.36f));
        c.addView(head, new LinearLayout.LayoutParams(M, dp(27)) {{ bottomMargin = dp(14); }});
        c.addView(tv("Everything you use now stays free. Pro unlocks these:", 15, "mona-400", Look.DIM, 22.5f, 0), new LinearLayout.LayoutParams(M, W) {{ bottomMargin = dp(15); }});
        for (int i = 0; i < PRO_LIST.length; i++) {
            LinearLayout li = new LinearLayout(a); li.setGravity(Gravity.CENTER_VERTICAL); li.setAlpha(0.85f);
            li.addView(Look.iconBox(a, "lock", 16, 16, 0xffc9a44a, null), new LinearLayout.LayoutParams(dp(16), dp(16)));
            TextView s = tv(PRO_LIST[i], 15, "mona-400", Look.DIM, 22.5f, 0);
            s.setPaintFlags(s.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            li.addView(s, new LinearLayout.LayoutParams(0, W, 1) {{ leftMargin = dp(8); }});
            int last = PRO_LIST.length - 1, ii = i;
            c.addView(li, new LinearLayout.LayoutParams(M, W) {{ bottomMargin = ii == last ? dp(12) : dp(8); }});
        }
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(M, W); bl.leftMargin = bl.rightMargin = bl.topMargin = -dp(24); bl.bottomMargin = -dp(24) + dp(8);
        c.setClipChildren(false); c.setClipToPadding(false);
        c.addView(btn("go", "Go Pro · " + naira(month) + "/month", null, false, v -> a.goPage("billing")), bl);
        c.addView(btn("plain", "Pro for one meeting · " + naira(meeting), null, false, v -> a.goPage("billing")), new LinearLayout.LayoutParams(M, W));
        return c;
    }

    // ================= the website's movements =================
    /** .cele-card: pops up (scale .7 and 30 px lower, faded) over .6 s. */
    private static void pop(View v) {
        if (still) return;
        v.setAlpha(0f); v.setScaleX(0.7f); v.setScaleY(0.7f); v.setTranslationY(Look.px(v.getContext(), 30));
        v.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0).setDuration(600).setInterpolator(EASE).start();
    }
    /** .medal: spins in from -40° at a third of its size over 1 s. */
    private static void spin(View v) {
        if (still) return;
        v.setRotation(-40); v.setScaleX(0.3f); v.setScaleY(0.3f);
        v.animate().rotation(0).scaleX(1f).scaleY(1f).setDuration(1000).setInterpolator(EASE).start();
    }
    /** .ann-item: rises 14 px into place, each a little after the one before. */
    private static void rise(View v, long delay) {
        if (still) return;
        v.setAlpha(0f); v.setTranslationY(Look.px(v.getContext(), 14));
        v.animate().alpha(1f).translationY(0).setStartDelay(delay).setDuration(500).setInterpolator(EASE).start();
    }
    /** ma-fadeup: fades in from a few pixels lower. */
    static void fadeUp(View v, long ms, float dy) {
        if (still) return;
        v.setAlpha(0f); v.setTranslationY(Look.px(v.getContext(), dy));
        v.animate().alpha(1f).translationY(0).setDuration(ms).setInterpolator(EASE).start();
    }
    /** .flame: flickers for ever (a little bigger and tilted at the middle of each 1.6 s). */
    static void flicker(View v) {
        if (still) return;
        ValueAnimator an = ValueAnimator.ofFloat(0f, 1f);
        an.setDuration(1600); an.setRepeatCount(ValueAnimator.INFINITE);
        an.setInterpolator(new LinearInterpolator());
        android.view.animation.Interpolator io = new PathInterpolator(0.42f, 0f, 0.58f, 1f);
        an.addUpdateListener(x -> {
            float t = (Float) x.getAnimatedValue(), k = t < 0.5f ? io.getInterpolation(t * 2) : io.getInterpolation((1 - t) * 2);
            v.setScaleX(1 + 0.06f * k); v.setScaleY(1 + 0.06f * k); v.setRotation(-3 * k);
        });
        v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            public void onViewAttachedToWindow(View w) { an.start(); }
            public void onViewDetachedFromWindow(View w) { an.cancel(); }
        });
        if (v.isAttachedToWindow()) an.start();
    }
    /** .btn:active: buttons shrink a little while pressed. */
    static void pressed(View v, boolean down) {
        if (v == null) return;
        float s = down ? 0.97f : 1f;
        if (v.getParent() instanceof View && Boolean.TRUE.equals(((View) v.getParent()).getTag(R_GLOWHOLD))) v = (View) v.getParent();
        v.setScaleX(s); v.setScaleY(s);
    }
    /** The button under a finger: the deepest pressable view marked as a .btn. */
    static View btnAt(View v, float x, float y) {
        if (v.getVisibility() != View.VISIBLE) return null;
        int[] at = new int[2]; v.getLocationOnScreen(at);
        if (x < at[0] || y < at[1] || x >= at[0] + v.getWidth() * Math.max(v.getScaleX(), 1) || y >= at[1] + v.getHeight() * Math.max(v.getScaleY(), 1)) return null;
        if (v instanceof ViewGroup) { ViewGroup g = (ViewGroup) v; for (int i = g.getChildCount() - 1; i >= 0; i--) { View c = btnAt(g.getChildAt(i), x, y); if (c != null) return c; } }
        return Boolean.TRUE.equals(v.getTag(R_BTN)) && v.isEnabled() ? v : null;
    }

    // ================= drawing pieces =================
    /** Bold words inside a line (the website's <b>). */
    static final class FontSpan extends android.text.style.MetricAffectingSpan {
        private final android.graphics.Typeface f;
        FontSpan(android.graphics.Typeface f) { this.f = f; }
        @Override public void updateDrawState(android.text.TextPaint p) { p.setTypeface(f); }
        @Override public void updateMeasureState(android.text.TextPaint p) { p.setTypeface(f); }
    }
    /** The celebration card: gold glow on dark green, slowly turning rays, falling confetti; content in col. */
    static final class CeleCard extends FrameLayout {
        final LinearLayout col; boolean flex; ScrollView list;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), ray = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int bits; private final int step, cycle; private final float delayStep, dur0; private final int durCycle;
        private final long born = System.currentTimeMillis();
        private static final int[] CONF = { 0xff8fe36a, 0xffe9c46a, 0xfff2efe9, 0xffc9f2a8 };
        CeleCard(Context c, int bits, int step, int cycle, float delayStep, float dur0, int durCycle) {
            super(c);
            this.bits = bits; this.step = step; this.cycle = cycle; this.delayStep = delayStep; this.dur0 = dur0; this.durCycle = durCycle;
            setWillNotDraw(false);
            setClipToOutline(true);
            setOutlineProvider(new android.view.ViewOutlineProvider() { @Override public void getOutline(View v, android.graphics.Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Look.px(c, 30)); } });
            col = new LinearLayout(c); col.setOrientation(LinearLayout.VERTICAL);
            col.setClipChildren(false); col.setClipToPadding(false); setClipChildren(false);
            addView(col, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        @Override protected void onMeasure(int w, int h) {
            if (flex && list != null) {                           // the card fits the screen; the list scrolls inside it
                int max = MeasureSpec.getSize(h);
                list.getLayoutParams().height = ViewGroup.LayoutParams.WRAP_CONTENT;
                super.onMeasure(w, MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST));
                if (col.getMeasuredHeight() + getPaddingTop() + getPaddingBottom() > max) {
                    int other = col.getMeasuredHeight() + getPaddingTop() + getPaddingBottom() - list.getMeasuredHeight();
                    list.getLayoutParams().height = Math.max(0, max - other);
                    super.onMeasure(w, MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST));
                }
                return;
            }
            super.onMeasure(w, h);
        }
        private final Path shape = new Path();
        @Override public void draw(Canvas c) {
            float r = Look.px(getContext(), 30);
            shape.reset(); shape.addRoundRect(0, 0, getWidth(), getHeight(), r, r, Path.Direction.CW);
            c.save(); c.clipPath(shape); super.draw(c); c.restore();
        }
        @Override protected void onDraw(Canvas c) {
            float wd = getWidth(), ht = getHeight(), d = Look.px(getContext(), 1);
            p.setShader(new LinearGradient(0, 0, 0, ht, 0xff163a1e, 0xff0a0b0a, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, wd, ht, p);
            Matrix m = new Matrix();
            RadialGradient rg = new RadialGradient(0, 0, 1, new int[] { Look.a(0.32f, Look.SUN), 0x00e9c46a }, new float[] { 0, 0.7f }, Shader.TileMode.CLAMP);
            m.setScale(380 * d, 260 * d); m.postTranslate(wd / 2, 0); rg.setLocalMatrix(m);
            p.setShader(rg); c.drawRect(0, 0, wd, ht, p); p.setShader(null);
            // the rays: a 520 px square centred 90 px below the top edge, 18 light wedges of 10°
            float t = Pops.still ? 0 : ((System.currentTimeMillis() - born) % 18000) / 18000f * 360f;
            float cx = wd / 2, cy = d + 90 * d, half = 260 * d;
            c.save();
            c.clipRect(cx - half, cy - half, cx + half, cy + half);
            c.rotate(t, cx, cy);
            ray.setColor(Look.a(0.07f, Look.WHITE));
            RectF big = new RectF(cx - half * 1.5f, cy - half * 1.5f, cx + half * 1.5f, cy + half * 1.5f);
            for (int k = 0; k < 18; k++) c.drawArc(big, -90 + k * 20, 10, true, ray);
            c.restore();
            if (!Pops.still) {                                       // the confetti
                float now = (System.currentTimeMillis() - born) / 1000f;
                Paint cp = new Paint(Paint.ANTI_ALIAS_FLAG);
                for (int i = 0; i < bits; i++) {
                    float delay = (i % cycle) * delayStep, dur = dur0 + (i % durCycle) * 0.5f;
                    if (now < delay) continue;
                    float f = ((now - delay) % dur) / dur;
                    float x = d + (wd - 2 * d) * ((i * step) % 100) / 100f, y = d - 14 * d + f * 700 * d;
                    cp.setColor(CONF[i % 4]);
                    c.save(); c.translate(x + 4 * d, y + 7 * d); c.rotate(f * 720);
                    c.drawRoundRect(-4 * d, -7 * d, 4 * d, 7 * d, 2 * d, 2 * d, cp);
                    c.restore();
                }
            }
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(d); p.setColor(Look.a(0.15f, Look.WHITE));
            float r = Look.px(getContext(), 30);
            c.drawRoundRect(d / 2, d / 2, wd - d / 2, ht - d / 2, r, r, p);
            p.setStyle(Paint.Style.FILL);
            if (!Pops.still) postInvalidateOnAnimation();
        }
    }

    /** A centred row that wraps, like the website's flex-wrap rows (glowing buttons keep their glow room). */
    static final class Flow extends ViewGroup {
        private final int gapX, gapY;
        Flow(Context c, int gapX, int gapY) { super(c); this.gapX = gapX; this.gapY = gapY; setClipChildren(false); setClipToPadding(false); }
        private static int glow(View v) { Object g = v.getTag(R_GLOW); return g instanceof Integer ? (Integer) g : 0; }
        @Override protected void onMeasure(int ws, int hs) {
            int max = MeasureSpec.getSize(ws), x = 0, y = 0, line = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i); v.measure(MeasureSpec.makeMeasureSpec(max + 2 * glow(v), MeasureSpec.AT_MOST), MeasureSpec.UNSPECIFIED);
                int w = v.getMeasuredWidth() - 2 * glow(v), h = v.getMeasuredHeight() - 2 * glow(v);
                if (x > 0 && x + gapX + w > max) { y += line + gapY; x = 0; line = 0; }
                x += (x > 0 ? gapX : 0) + w; line = Math.max(line, h);
            }
            setMeasuredDimension(max, y + line);
        }
        @Override protected void onLayout(boolean ch, int l, int t, int r, int b) {
            int max = r - l; List<View> row = new ArrayList<>(); int x = 0, y = 0, line = 0;
            for (int i = 0; i <= getChildCount(); i++) {
                View v = i < getChildCount() ? getChildAt(i) : null;
                int w = v == null ? 0 : v.getMeasuredWidth() - 2 * glow(v), h = v == null ? 0 : v.getMeasuredHeight() - 2 * glow(v);
                if (v == null || (x > 0 && x + gapX + w > max)) {
                    int left = (max - x) / 2;
                    for (View q : row) { int g = glow(q), qw = q.getMeasuredWidth() - 2 * g; q.layout(left - g, y - g, left + qw + g, y + q.getMeasuredHeight() - g); left += qw + gapX; }
                    row.clear(); y += line + gapY; x = 0; line = 0;
                    if (v == null) break;
                }
                row.add(v); x += (x > 0 ? gapX : 0) + w; line = Math.max(line, h);
            }
        }
    }

    /** A flex row where the text and "+100 XP" share the room the way the website's flex row shares it. */
    static final class PerkRow extends LinearLayout {
        View text, xp; final int gap; boolean top;
        PerkRow(Context c, int gap) { super(c); this.gap = gap; setOrientation(HORIZONTAL); setGravity(Gravity.CENTER_VERTICAL); }
        @Override protected void onMeasure(int ws, int hs) {
            if (top) setGravity(Gravity.TOP);
            View ni = getChildAt(0);
            int avail = MeasureSpec.getSize(ws) - getPaddingLeft() - getPaddingRight() - ((LinearLayout.LayoutParams) ni.getLayoutParams()).width - gap - (xp != null ? gap : 0);
            int tw = natural(text), xw = xp == null ? 0 : natural(xp);
            if (tw + xw > avail) {
                int over = tw + xw - avail;
                int tMin = minContent(text), xMin = xp == null ? 0 : minContent(xp);
                int tCut = Math.round(over * (float) tw / (tw + xw)), xCut = over - tCut;
                int nt = Math.max(tMin, tw - tCut), nx = Math.max(xMin, xw - xCut);
                if (nt + nx > avail) { if (nt == tMin) nx = avail - nt; else nt = avail - nx; }
                tw = nt; xw = nx;
            }
            ((LinearLayout.LayoutParams) text.getLayoutParams()).width = tw;
            ((LinearLayout.LayoutParams) text.getLayoutParams()).leftMargin = gap;
            if (xp != null) {
                LinearLayout.LayoutParams xl = (LinearLayout.LayoutParams) xp.getLayoutParams();
                xl.width = xw; xl.leftMargin = avail - tw - xw + gap;
            }
            super.onMeasure(ws, hs);
        }
        private static int natural(View v) { v.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED); return v.getMeasuredWidth(); }
        private static int minContent(View v) {
            if (v instanceof TextView) return longestWord((TextView) v);
            int m = 0; if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) m = Math.max(m, minContent(((ViewGroup) v).getChildAt(i)));
            return m;
        }
        private static int longestWord(TextView t) {
            float m = 0; for (String w : t.getText().toString().split("\\s+")) m = Math.max(m, t.getPaint().measureText(w));
            return (int) Math.ceil(m) + t.getPaddingLeft() + t.getPaddingRight();
        }
    }

    /** "Don't show this again": a small checkbox and its words. */
    static final class CheckBoxLine extends LinearLayout {
        boolean on;
        CheckBoxLine(Context c, String s) {
            super(c);
            setGravity(Gravity.CENTER_VERTICAL);
            View box = new View(c) {
                final Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
                @Override protected void onDraw(Canvas cv) {
                    float d = Look.px(c, 1), w = getWidth(), r = 2 * d;
                    if (on) {
                        q.setStyle(Paint.Style.FILL); q.setColor(Look.G); cv.drawRoundRect(0, 0, w, w, r, r, q);
                        q.setStyle(Paint.Style.STROKE); q.setStrokeWidth(2 * d); q.setColor(0xff0e1a0b); q.setStrokeCap(Paint.Cap.ROUND); q.setStrokeJoin(Paint.Join.ROUND);
                        Path pa = new Path(); pa.moveTo(w * 0.22f, w * 0.52f); pa.lineTo(w * 0.42f, w * 0.72f); pa.lineTo(w * 0.78f, w * 0.3f); cv.drawPath(pa, q);
                    } else {
                        q.setStyle(Paint.Style.FILL); q.setColor(0xff3b3b3b); cv.drawRoundRect(0, 0, w, w, r, r, q);
                        q.setStyle(Paint.Style.STROKE); q.setStrokeWidth(d); q.setColor(0xff858585); cv.drawRoundRect(d / 2, d / 2, w - d / 2, w - d / 2, r, r, q);
                    }
                }
            };
            addView(box, new LayoutParams(Look.dp(c, 16), Look.dp(c, 16)));
            TextView t = Look.text(c, s, 13, "mona-400", Look.a(0.7f, Look.WHITE), 19.5f, 0);
            addView(t, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT) {{ leftMargin = Look.dp(c, 8); }});
            setOnClickListener(v -> { on = !on; box.invalidate(); });
        }
    }

    /** The tour's lit-up part: everything else dimmed, a green line around the part; moves smoothly between parts. */
    static final class TourHole extends View {
        private RectF now, from, to; private long at;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        TourHole(Context c) { super(c); setLayerType(LAYER_TYPE_SOFTWARE, null); }
        void to(RectF r) { from = now; to = r; at = System.currentTimeMillis(); if (Pops.still || from == null || r == null) now = r; invalidate(); }
        @Override protected void onDraw(Canvas c) {
            float d = Look.px(getContext(), 1), rad = 14 * d;
            if (to != null && from != null && now != to) {
                float k = Math.min(1f, (System.currentTimeMillis() - at) / 300f), e = EASE.getInterpolation(k);
                now = new RectF(from.left + (to.left - from.left) * e, from.top + (to.top - from.top) * e, from.right + (to.right - from.right) * e, from.bottom + (to.bottom - from.bottom) * e);
                if (k >= 1) now = to; else postInvalidateOnAnimation();
            }
            p.setColor(Color.argb(158, 0, 0, 0));
            if (now == null) { c.drawRect(0, 0, getWidth(), getHeight(), p); return; }
            Path hole = new Path(); hole.addRect(0, 0, getWidth(), getHeight(), Path.Direction.CW);
            Path in = new Path(); in.addRoundRect(now, rad, rad, Path.Direction.CW);
            hole.op(in, Path.Op.DIFFERENCE);
            c.drawPath(hole, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2 * d); p.setColor(Look.G);
            RectF ring = new RectF(now); ring.inset(-d, -d);
            c.drawRoundRect(ring, rad + d, rad + d, p);
            p.setStyle(Paint.Style.FILL);
        }
    }
}
