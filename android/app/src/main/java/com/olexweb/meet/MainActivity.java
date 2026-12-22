package com.olexweb.meet;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Olexweb Meet for Android, the app's own screens (stage 1 of the native app, 2026-12-18): signing in (Google, LinkedIn,
 * GitHub through the phone's browser; email and password, emailed codes, new accounts, password reset in the app), the
 * home, your meetings, starting a call, scheduling, joining with a code or link, and the menu. It talks to the same Meet
 * services as the website (Api), so everything you do here is the same account and the same meetings.
 * The call itself is CallScreen; the parts that stay on the website open in WebPage.
 */
public class MainActivity extends Activity {
    static final Pattern CODE = Pattern.compile("([a-hj-km-np-z]{3})-?([a-hj-km-np-z]{4})-?([a-hj-km-np-z]{3})");

    private FrameLayout root;
    private String tab = "home";
    private JSONObject home;                 // what /api/meet/home says (kept on the phone for opening fast)
    private JSONArray meetings;              // your meetings (/api/meet/mine list)
    private int morePast = 0;
    private boolean busy = false;
    final Pops pops = new Pops(this);           // the website's pop-ups and little movements
    private String shownTab = null;             // the tab on screen (the page fades in when it changes)
    private boolean pinged = false;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        setContentView(root);
        if (saved != null) tab = saved.getString("tab", "home");
        if (!handle(getIntent())) start();
    }

    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); out.putString("tab", tab); }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent); setIntent(intent);
        if (intent != null && intent.hasExtra("paid")) {                    // the website's words after a payment
            boolean ok = "1".equals(intent.getStringExtra("paid"));
            toast(ok ? (intent.getBooleanExtra("member", false) ? "Payment received. Welcome to the community!" : "Payment received. Thank you!") : "The payment didn’t go through. Nothing was charged.");
            setIntent(new Intent(this, MainActivity.class));
            return;
        }
        if (intent != null && intent.hasExtra("say")) {                     // the website's toast after one of its sheets closed
            String said = intent.getStringExtra("say");
            setIntent(new Intent(this, MainActivity.class));
            root.post(() -> toast(said));
            return;
        }
        handle(intent);
    }

    @Override protected void onResume() {
        super.onResume();
        if (Api.signedIn(this) && home != null) { showMain(); refresh(); }   // back from a call or a page: fresh numbers, call bar
        Updater.check(this, () -> { if (Api.signedIn(this) && home != null && "home".equals(tab)) showMain(); });   // once a day; app from meet.olexweb.com only
    }

    private void start() {
        if (!Api.signedIn(this)) { showSignIn(); return; }
        home = parse(Api.kept(this, "home"));
        JSONObject m = parse(Api.kept(this, "meetings"));
        if (m != null) { meetings = m.optJSONArray("meetings"); morePast = m.optInt("morePast", 0); }
        showMain();                                                     // Home, or the website's grey blocks until it arrives
        refresh();
        ping();
    }

    // "came back" for the notifications agent (the website says it once each time Meet opens)
    private void ping() { if (pinged || !Api.signedIn(this)) return; pinged = true; post("/api/meet/push", body("action", "open").o); }

    /** The copy kept on the phone: without the one-time pop-ups (they come from the fresh data only). */
    private static String kept(JSONObject r) {
        try { JSONObject k = new JSONObject(r.toString()); k.put("celebrate", new JSONObject().put("welcome", false).put("badges", new JSONArray()).put("level", JSONObject.NULL)); k.put("news", JSONObject.NULL); return k.toString(); }
        catch (Exception e) { return r.toString(); }
    }

    // a meeting link, or the way back from signing in with Google, LinkedIn or GitHub in the browser
    private boolean handle(Intent intent) {
        Uri u = intent == null ? null : intent.getData();
        if (u == null) return false;
        setIntent(new Intent(this, MainActivity.class));                     // handled once, not again after turning the phone
        if ("olexwebmeet".equals(u.getScheme()) && "signin".equals(u.getHost())) {
            String c = u.getQueryParameter("c"), v = Api.kept(this, "verifier");
            if (c == null || v == null) { start(); return true; }
            Api.keep(this, "verifier", null);
            showLoading("Signing you in…");
            Api.call(this, "/api/meet/auth/app?json=1&c=" + Uri.encode(c) + "&v=" + Uri.encode(v), null,
                r -> signedIn(r.optString("token", "")),
                (m, s) -> { showSignIn(); toast(m); });
            return true;
        }
        if ("https".equals(u.getScheme()) && Api.HOST.equals(u.getHost())) {
            if (root.getChildCount() == 0) start();
            CallScreen.open(this, u.toString());
            return true;
        }
        return false;
    }

    private void signedIn(String token) {
        if (token == null || token.isEmpty()) { showSignIn(); toast("That sign-in didn’t finish. Try again."); return; }
        Api.signIn(this, token);
        tab = "home"; home = null; meetings = null; meName = null;
        showMain();
        Api.call(this, "/api/meet/me", null, r -> {                       // the first letter of the name on the avatar while Home loads, like the website
            JSONObject u = r.optJSONObject("user");
            if (u != null && home == null) { meName = u.optString("name", ""); showMain(); }
        }, (m, s) -> { });
        refresh();
        ping();
    }

    private void signOut() {
        Api.call(this, "/api/meet/me", body("action", "sign-out").o, r -> { }, (m, s) -> { });
        Api.forget(this);
        home = null; meetings = null; tab = "home";
        showSignIn();
    }

    // fresh home and meetings from Meet
    private void refresh() {
        Api.call(this, "/api/meet/home", null, r -> {
            home = r; Api.keep(this, "home", kept(r));
            Api.call(this, "/api/meet/mine", body("action", "list").o, m -> {
                meetings = m.optJSONArray("meetings"); morePast = m.optInt("morePast", 0);
                Api.keep(this, "meetings", m.toString());
                showMain();
            }, (msg, s) -> showMain());
            showMain();
            pops.after(r);
        }, (msg, s) -> {
            if (s == 401) { Api.forget(this); showSignIn(); return; }
            if (home == null) showProblem(msg); else toast(msg);
        });
    }

    // ================= screens =================
    private void show(View v) { if (closeSheet != null) closeSheet.run(); pops.closeBell(); menuLayer = null; TextView keep = toastView; root.removeAllViews(); root.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)); pops.reattach(root); if (keep != null) root.addView(keep); }   // a toast stays its six seconds when the screen refreshes

    private LinearLayout page(ScrollView[] holder) {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout col = Ui.column(this);
        int p = Ui.dp(this, 20);
        col.setPadding(p, Ui.dp(this, 24), p, Ui.dp(this, 32));
        sv.addView(col, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        holder[0] = sv;
        return col;
    }

    private void showLoading(String what) {
        LinearLayout col = Ui.column(this);
        col.setGravity(Gravity.CENTER);
        col.addView(new ProgressBar(this));
        TextView t = Ui.text(this, what, 15, Ui.SOFT, false);
        t.setGravity(Gravity.CENTER);
        Ui.add(col, t, 16);
        show(col);
    }

    private void showProblem(String msg) {
        ScrollView[] h = new ScrollView[1];
        LinearLayout col = page(h);
        col.setGravity(Gravity.CENTER);
        TextView t = Ui.text(this, msg, 16, Ui.TEXT, false); t.setGravity(Gravity.CENTER);
        Ui.add(col, t, 40);
        Ui.add(col, Ui.button(this, "Try again", true, v -> { showMain(); refresh(); }), 20);
        Ui.add(col, Ui.button(this, "Join a meeting with a code", false, v -> askCode()), 10);
        show(h[0]);
    }

    // ---------- signing in (the website's sign-in sheet, the same words, sizes and colours) ----------
    private String mode = "signin", purpose = "signin", email = "", name = "", password = "";

    private void showSignIn() { mode = "signin"; signSheet(null); }
    private void showSignUp() { mode = "signup"; signSheet(null); }
    private void showCode(String mail, String why, String message) { email = mail; purpose = why; mode = "code"; signSheet(message); }

    /** The sheet: dark panel with round top corners over the page, like the website on a phone. */
    private void signSheet(String note) {
        Look.theme(false);
        FrameLayout screen = new FrameLayout(this);
        Look.box(this).fill(Look.BG).radial(0.85f, -0.1f, 700, 460, Look.a(0.12f, Look.G), 0.6f).on(screen);
        // what's behind the sheet: the Meet name and the way to join someone's meeting without an account
        LinearLayout top = Ui.row(this);
        top.setPadding(Look.dp(this, 18), 0, Look.dp(this, 16), 0);
        top.addView(brandRow(34, 19), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView join = Look.text(this, "Join a meeting", 14, "mona-750", Look.INK, 21, 0);
        join.setPadding(Look.dp(this, 14), Look.dp(this, 9), Look.dp(this, 14), Look.dp(this, 9));
        Look.box(this).fill(Look.G).r(999).on(join); join.setTag(Pops.R_BTN, Boolean.TRUE);
        join.setOnClickListener(v -> askCode());
        top.addView(join);
        screen.addView(top, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Look.dp(this, 77)));

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout col = Ui.column(this);
        int pad = Look.dp(this, 23);
        col.setPadding(pad, pad, pad, Look.dp(this, 30));
        Look.box(this).fill(Look.CARD).border(Look.LINE2).r(24, 24, 0, 0).on(col);
        sv.addView(col, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        sl.topMargin = Look.dp(this, 77);
        screen.addView(sv, sl);

        // title row: 34 tall like the website's ✕ button beside the title
        LinearLayout head = Ui.row(this);
        head.setMinimumHeight(Look.dp(this, 34));
        head.addView(Look.text(this, "Sign in to Olexweb Meet", 19, "hubot-700w", Look.FG, 19.4f, -0.475f));
        col.addView(head);
        TextView intro = Look.text(this, "New here? The same buttons create your free account. You need one to host; people joining your meetings never do.", 15, "mona-400", Look.DIM, 22.5f, 0);
        add(col, intro, 10);

        LinearLayout providers = Ui.column(this);
        add(col, providers, 10);
        addProviders(providers, null);
        Api.call(this, "/api/meet/me", null, r -> addProviders(providers, r.optJSONArray("providers")), (m, s) -> { });

        add(col, orLine(), 13);
        LinearLayout form = Ui.column(this);
        add(col, form, 15);
        col.setClipChildren(false); col.setClipToPadding(false); form.setClipChildren(false); form.setClipToPadding(false);
        TextView err = Look.text(this, "", 14, "mona-400", 0xfff3a296, 21, 0);
        err.setPadding(Look.dp(this, 12), Look.dp(this, 10), Look.dp(this, 12), Look.dp(this, 10));
        Look.box(this).fill(Look.a(0.12f, Look.CORAL)).r(12).on(err);
        err.setVisibility(View.GONE);

        if ("signup".equals(mode)) {
            EditText n = field(form, "Your name", Ui.NAME, false, name, 0);
            n.requestFocus();
            EditText e = field(form, "Email", Ui.EMAIL, false, email, 14);
            EditText p = field(form, "Password (at least 8 characters)", Ui.PASSWORD, true, password, 14);
            TextView[] cb = new TextView[1];
            add(form, cb[0] = pill("Create account", v -> {
                name = n.getText().toString().trim(); email = e.getText().toString().trim(); password = p.getText().toString();
                sendWith(cb[0], "Sending a code…", err, body("action", "signup").put2("name", name).put2("email", email).put2("password", password), r -> showCode(email, "signup", r.optString("message")));
            }), 17);
            add(form, switchLine("Have an account? ", "Sign in", v -> showSignIn()), 12);
        } else if ("code".equals(mode)) {
            TextView nt = Look.text(this, codeNote(note), 14, "mona-400", Look.FG, 21, 0);
            nt.setPadding(Look.dp(this, 14), Look.dp(this, 12), Look.dp(this, 14), Look.dp(this, 12));
            Look.box(this).fill(Look.a(0.08f, Look.G)).r(12).on(nt);
            form.addView(nt);
            EditText c = field(form, "6-digit code", Ui.NUMBER, false, "", 14);
            c.setTypeface(android.graphics.Typeface.MONOSPACE); c.setTextSize(26); c.setLetterSpacing(0.35f); c.setGravity(Gravity.CENTER);
            c.setFilters(new android.text.InputFilter[] { (src, st, en, dst, ds, de) -> { StringBuilder k = new StringBuilder(); for (int i = st; i < en; i++) if (Character.isDigit(src.charAt(i))) k.append(src.charAt(i)); int room = 6 - (dst.length() - (de - ds)); return k.length() > room ? k.substring(0, Math.max(0, room)) : k.toString(); } });
            c.getLayoutParams().height = Look.dp(this, 65);               // the website's big code box
            c.requestFocus();
            EditText np = "reset".equals(purpose) ? field(form, "New password (at least 8 characters)", Ui.PASSWORD, true, "", 14) : null;
            TextView[] vb = new TextView[1];
            add(form, vb[0] = pill("reset".equals(purpose) ? "Save and sign in" : "signup".equals(purpose) ? "Confirm and create account" : "Sign in", v -> {
                if (c.getText().length() != 6) return;
                Json b = body("action", "verify").put2("email", email).put2("code", c.getText().toString().trim());
                if (np != null) b.put2("password", np.getText().toString());
                sendWith(vb[0], "Checking…", err, b, r -> signedIn(r.optString("token")));
            }), 17);
            vb[0].setAlpha(0.5f); vb[0].setEnabled(false);                 // like the website: ready once all 6 digits are in
            c.addTextChangedListener(new android.text.TextWatcher() {
                public void beforeTextChanged(CharSequence q, int a1, int b1, int c1) { }
                public void onTextChanged(CharSequence q, int a1, int b1, int c1) { }
                public void afterTextChanged(android.text.Editable q) { boolean ok = q.length() == 6; vb[0].setEnabled(ok); if (busyBtn != vb[0]) vb[0].setAlpha(ok ? 1f : 0.5f); }
            });
            View lk = links("Send the code again", null, "Use another email", v -> showSignIn());
            TextView again = (TextView) ((ViewGroup) lk).getChildAt(0);
            int[] wait = { 60 };                                           // the website waits a minute before sending again
            Runnable[] tick = new Runnable[1];
            tick[0] = () -> {
                if (!again.isAttachedToWindow() && wait[0] < 60) return;
                again.setText(wait[0] > 0 ? "Send again in " + wait[0] + "s" : "Send the code again");
                again.setTextColor(wait[0] > 0 ? Look.a(0.216f, 0xf2efe9) : Look.FG);     // the website: faint while it waits
                again.setEnabled(wait[0] <= 0);
                if (wait[0] > 0) { wait[0]--; again.postDelayed(tick[0], 1000); }
            };
            tick[0].run();
            again.setOnClickListener(v -> send(err, "signup".equals(purpose)
                    ? body("action", "signup").put2("name", name).put2("email", email).put2("password", password)
                    : body("action", "code").put2("email", email).put2("purpose", purpose), r -> { nt.setText(codeNote(r.optString("message"))); wait[0] = 60; again.removeCallbacks(tick[0]); tick[0].run(); }));
            add(form, lk, 12);
        } else {
            EditText e = field(form, "Email", Ui.EMAIL, false, email, 0);
            EditText p = field(form, "Password", Ui.PASSWORD, true, "", 14);
            View.OnClickListener go = v -> {
                email = e.getText().toString().trim();
                send(err, body("action", "password").put2("email", email).put2("password", p.getText().toString()), r -> signedIn(r.optString("token")));
            };
            p.setImeOptions(EditorInfo.IME_ACTION_GO);
            p.setOnEditorActionListener((v, id, ev) -> { go.onClick(v); return true; });
            TextView[] sb = new TextView[1];
            View.OnClickListener go2 = v -> { email = e.getText().toString().trim(); sendWith(sb[0], "Signing in…", err, body("action", "password").put2("email", email).put2("password", p.getText().toString()), r -> signedIn(r.optString("token"))); };
            p.setOnEditorActionListener((v, id, ev) -> { go2.onClick(v); return true; });
            add(form, sb[0] = pill("Sign in", go2), 21);
            View.OnClickListener code = v -> askEmailCode(e, err, "signin"), reset = v -> askEmailCode(e, err, "reset");
            add(form, links("Email me a code instead", code, "Forgot password?", reset), 12);
            add(form, switchLine("New here? ", "Create an account", v -> { email = e.getText().toString().trim(); showSignUp(); }), 14);
        }
        add(form, err, 12);
        TextView terms = Look.text(this, "By continuing you agree to Olexweb’s terms and privacy policy.", 13, "mona-400", Look.DIM, 19.5f, 0);
        terms.setOnClickListener(v -> Ui.page(this, "Privacy policy", "/privacy"));
        add(col, terms, 26);
        show(screen);
    }

    private View brandRow(int logoDp, float size) {
        LinearLayout r = Ui.row(this);
        android.widget.ImageView img = new android.widget.ImageView(this);
        img.setImageBitmap(Look.logo(this));
        img.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        img.setClipToOutline(true);
        img.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Look.px(MainActivity.this, 10)); }
        });
        r.addView(img, new LinearLayout.LayoutParams(Look.dp(this, logoDp), Look.dp(this, logoDp)));
        TextView t = Look.text(this, "Meet", size, "hubot-850", Look.FG, size * 1.5f, 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Look.dp(this, 10);
        r.addView(t, lp);
        return r;
    }

    private View orLine() {
        LinearLayout r = Ui.row(this);
        View a = new View(this), b = new View(this);
        a.setBackgroundColor(Look.LINE2); b.setBackgroundColor(Look.LINE2);
        r.addView(a, new LinearLayout.LayoutParams(0, Look.dp(this, 1), 1));
        TextView t = Look.text(this, "or with email", 13, "mona-400", Look.FAINT, 19.5f, 0);
        t.setPadding(Look.dp(this, 10), t.getPaddingTop(), Look.dp(this, 10), t.getPaddingBottom());
        r.addView(t);
        r.addView(b, new LinearLayout.LayoutParams(0, Look.dp(this, 1), 1));
        return r;
    }

    /** A labelled box like the website's (label 13.5 semibold, box 49 tall, green edge while typing). */
    private EditText field(LinearLayout form, String label, int type, boolean secret, String value, int gap) {
        add(form, Look.text(this, label, 13.5f, "mona-600", Look.DIM, 20.25f, 0), gap);
        EditText e = new EditText(this);
        e.setTypeface(Look.font(this, "mona-400"));
        e.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 16);
        e.setTextColor(Look.FG); e.setHintTextColor(Look.FAINT);
        e.setSingleLine(true); e.setInputType(type); e.setText(value);
        e.setIncludeFontPadding(false);
        e.setPadding(Look.dp(this, 13), 0, Look.dp(this, secret ? 46 : 13), 0);
        e.setGravity(Gravity.CENTER_VERTICAL);
        Look.Box idle = Look.box(this).border(Look.LINE).r(12), on = Look.box(this).border(Look.a(0.6f, Look.G)).r(12);
        e.setBackground(idle);
        if (android.os.Build.VERSION.SDK_INT >= 29) { android.graphics.drawable.GradientDrawable cur = new android.graphics.drawable.GradientDrawable(); cur.setColor(Look.FG); cur.setSize(Look.dp(this, 1), 0); e.setTextCursorDrawable(cur); }
        // the website's focus: a green edge and a ring just outside the box
        FrameLayout wrap = new FrameLayout(this);
        int ring = Look.dp(this, 3);
        wrap.setPadding(ring, ring, ring, ring);
        Look.Box glow = Look.box(this).border(Look.G, 2.5f).r(15);
        e.setOnFocusChangeListener((v, f) -> { v.setBackground(f ? on : idle); wrap.setBackground(f ? glow : null); });
        wrap.addView(e, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Look.dp(this, 49)));
        if (secret) {
            boolean[] shown = { false };
            Look.Icon open = new Look.Icon(this, "eye", 20, Look.a(0.75f, Look.FG), 1.8f), shut = new Look.Icon(this, "eyeoff", 20, Look.a(0.75f, Look.FG), 1.8f);
            View btn = new View(this) {
                @Override protected void onDraw(android.graphics.Canvas c) {
                    Look.Icon i = shown[0] ? shut : open; int s = Look.dp(MainActivity.this, 20), l = (getWidth() - s) / 2, t = (getHeight() - s) / 2;
                    i.setBounds(l, t, l + s, t + s); i.draw(c);
                }
            };
            btn.setWillNotDraw(false);
            btn.setContentDescription("Show password");
            btn.setOnClickListener(v -> {
                shown[0] = !shown[0];
                int at = e.getSelectionEnd();
                e.setInputType(shown[0] ? (android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD) : type);
                e.setTypeface(Look.font(this, "mona-400"));
                e.setSelection(Math.max(0, at));
                v.setContentDescription(shown[0] ? "Hide password" : "Show password");
                v.invalidate();
            });
            FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(Look.dp(this, 40), Look.dp(this, 49), Gravity.END);
            bl.rightMargin = Look.dp(this, 4); bl.topMargin = 0;
            wrap.addView(btn, bl);
        }
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wl.topMargin = Look.dp(this, 6) - ring; wl.leftMargin = -ring; wl.rightMargin = -ring; wl.bottomMargin = -ring;
        form.addView(wrap, wl);
        return e;
    }

    /** The website's sheet button: an outlined pill, 49 tall. */
    private TextView pill(String s, View.OnClickListener on) {
        TextView b = Look.text(this, s, 15, "mona-400", Look.FG, 22.5f, 0);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(Look.dp(this, 49));
        Look.box(this).border(Look.FG).r(999).on(b); b.setTag(Pops.R_BTN, Boolean.TRUE);
        b.setOnClickListener(on);
        return b;
    }

    private View links(String a, View.OnClickListener onA, String b, View.OnClickListener onB) {
        LinearLayout r = Ui.row(this);
        TextView x = Look.text(this, a, 15, "mona-400", Look.FG, 22.5f, 0), y = Look.text(this, b, 15, "mona-400", Look.FG, 22.5f, 0);
        x.setOnClickListener(onA); y.setOnClickListener(onB);
        x.setPadding(0, Look.dp(this, 4), 0, Look.dp(this, 4)); y.setPadding(0, Look.dp(this, 4), 0, Look.dp(this, 4));
        r.addView(x, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        r.addView(y);
        return r;
    }

    private View switchLine(String lead, String action, View.OnClickListener on) {
        TextView t = Look.text(this, lead + action, 14, "mona-400", Look.DIM, 21, 0);
        t.setPadding(0, Look.dp(this, 4), 0, Look.dp(this, 4));
        t.setOnClickListener(on);
        return t;
    }

    private void addProviders(LinearLayout box, JSONArray list) {
        box.removeAllViews();
        List<String[]> ps = new ArrayList<>();
        if (list == null) { ps.add(new String[] { "google", "Google" }); ps.add(new String[] { "linkedin", "LinkedIn" }); ps.add(new String[] { "github", "GitHub" }); }
        else for (int i = 0; i < list.length(); i++) { JSONObject o = list.optJSONObject(i); if (o != null) ps.add(new String[] { o.optString("id"), o.optString("name") }); }
        for (String[] p : ps) {
            LinearLayout r = Ui.row(this);
            r.setPadding(Look.dp(this, 12), 0, Look.dp(this, 12), 0);
            r.setMinimumHeight(Look.dp(this, 49));
            Look.box(this).border(Look.LINE).r(14).on(r);
            View logo = new View(this) {
                final Look.Icon ic = new Look.Icon(MainActivity.this, p[0], 20, Look.FG, 0);
                @Override protected void onDraw(android.graphics.Canvas c) { ic.setBounds(0, 0, getWidth(), getHeight()); ic.draw(c); }
            };
            logo.setWillNotDraw(false);
            r.addView(logo, new LinearLayout.LayoutParams(Look.dp(this, 20), Look.dp(this, 20)));
            TextView t = Look.text(this, "Continue with " + p[1], 15, "mona-400", Look.FG, 22.5f, 0);
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tl.leftMargin = Look.dp(this, 12);
            r.addView(t, tl);
            r.setOnClickListener(v -> signInOutside(p[0]));
            add(box, r, box.getChildCount() == 0 ? 0 : 7);
        }
    }

    /** "Check your inbox…" with the email in bold, like the website. */
    private CharSequence codeNote(String note) {
        android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder((note == null || note.isEmpty() ? "Check your inbox for a 6-digit code." : note) + " The code is for ");
        int at = b.length(); b.append(email); b.setSpan(new Pops.FontSpan(Look.font(this, "mona-700")), at, b.length(), 0); b.append(".");
        return b;
    }

    private void askEmailCode(EditText e, TextView err, String why) {
        email = e.getText().toString().trim();
        if (email.isEmpty()) { err.setText("Type your email first."); err.setVisibility(View.VISIBLE); return; }
        send(err, body("action", "code").put2("email", email).put2("purpose", why), r -> showCode(email, why, r.optString("message")));
    }

    /** Sends a sign-in step; a refusal shows under the form, like on the website. */
    private void send(TextView err, Json b, Api.Done done) {
        if (busy) return;
        busy = true;
        err.setVisibility(View.GONE);
        Api.call(this, "/api/meet/email", b.o, r -> { busy = false; idle(); done.ok(r); }, (m, s) -> { busy = false; idle(); err.setText(m); err.setVisibility(View.VISIBLE); });
    }
    // the website's button says what it's doing while it waits (Signing in…, Sending a code…, Checking…)
    private TextView busyBtn; private CharSequence busyWas;
    private void sendWith(TextView btn, String label, TextView err, Json b, Api.Done done) {
        if (busy) return;
        busyBtn = btn; busyWas = btn.getText(); btn.setText(label); btn.setAlpha(0.5f);
        send(err, b, done);
    }
    private void idle() { if (busyBtn != null) { busyBtn.setText(busyWas); busyBtn.setAlpha(1f); busyBtn = null; } }

    private static void add(LinearLayout col, View v, int gapDp) { Ui.add(col, v, gapDp); }

    // Google, LinkedIn and GitHub don't allow signing in inside apps: it happens in the phone's browser, which comes back
    // here with a one-time code. The app keeps a random secret and sends only its fingerprint, so the code is useless
    // to anyone else.
    private void signInOutside(String provider) {
        try {
            byte[] raw = new byte[32]; new SecureRandom().nextBytes(raw);
            String verifier = b64u(raw);
            String challenge = b64u(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes("UTF-8")));
            Api.keep(this, "verifier", verifier);
            Ui.openOutside(this, Uri.parse(Api.BASE + "/api/meet/auth/" + provider + "?app=" + challenge));
        } catch (Exception e) { toast("Couldn’t open the browser to sign in."); }
    }
    static String b64u(byte[] b) { return Base64.encodeToString(b, Base64.NO_WRAP | Base64.NO_PADDING | Base64.URL_SAFE); }

    // ---------- signed in: the website's top bar, menu and Home ----------
    private void showMain() {
        if (home == null && !Api.signedIn(this)) return;
        Look.theme("light".equals(Api.kept(this, "theme")));
        FrameLayout screen = new FrameLayout(this);
        Look.box(this).fill(Look.BG).radial(0.85f, -0.1f, 700, 460, Look.a(0.12f, Look.G), 0.6f).radial(0f, 1.1f, 600, 420, Look.a(0.07f, Look.G), 0.6f).on(screen);
        LinearLayout frame = Ui.column(this);
        int edge = Look.dp(this, 8);                 // the website's page edge on a phone
        frame.setPadding(edge, edge, edge, 0);
        if (CallScreen.inCall) {
            TextView bar = Look.text(this, "●  You’re in a call. Tap to go back", 15, "mona-750", Look.INK, 22.5f, 0);
            bar.setGravity(Gravity.CENTER);
            bar.setBackgroundColor(Look.G);
            bar.setPadding(0, Look.dp(this, 10), 0, Look.dp(this, 10));
            bar.setOnClickListener(v -> CallScreen.back(this));
            frame.addView(bar);
        }
        frame.addView(topBar());
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout col = Ui.column(this);
        col.setPadding(Look.dp(this, 14), Look.dp(this, 16), Look.dp(this, 14), Look.dp(this, 40));
        col.setClipChildren(false); col.setClipToPadding(false);
        sv.addView(col, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        JSONObject pause = home == null ? null : home.optJSONObject("pause");
        if (home == null) skeleton(col);                                // the website's grey blocks while Home loads
        else if (pause != null && pause.optBoolean("restricted")) {          // the website shows it above every page
            LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pl.leftMargin = pl.rightMargin = Look.dp(this, 2); pl.bottomMargin = Look.dp(this, 16);
            col.addView(pops.paused(pause, this::refresh), pl);
        }
        if (home == null) { } else if ("meetings".equals(tab)) meetingsTab(col); else homeTab(col);
        if (home != null && !tab.equals(shownTab)) { if (shownTab != null) Pops.fadeUp(col, 180, 4); shownTab = tab; }
        frame.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        screen.addView(frame);
        screen.setFocusableInTouchMode(true);
        show(screen);
        screen.requestFocus();
    }

    /** The website's Home while it loads: the greeting and the four tiles as grey blocks with a slow shine. */
    private void skeleton(LinearLayout col) {
        FrameLayout hello = skel(24, Look.box(this).r(24).dots());
        LinearLayout.LayoutParams hl = Look.glowLp(this, ViewGroup.LayoutParams.MATCH_PARENT, Look.dp(this, 220), 0, 60);
        col.addView(Look.glow(hello, Look.a(0.28f, 0), 24, 60, 24), hl);
        for (int r = 0; r < 2; r++) {
            LinearLayout row = Ui.row(this);
            for (int i = 0; i < 2; i++) {
                LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, Look.dp(this, 120), 1);
                if (i == 1) l.leftMargin = Look.dp(this, 10);
                row.addView(skel(18, Look.box(this).r(18).decor(Look.a(0.12f, Look.WHITE))), l);
            }
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rl.topMargin = Look.dp(this, r == 0 ? 16 : 10);
            col.addView(row, rl);
        }
    }

    /** .skel: card colours in a band that slides across every 1.4 s, a thin edge, and the block's own decoration on top. */
    private FrameLayout skel(float radiusDp, Look.Box decor) {
        final float rad = Look.px(this, radiusDp), edge = Look.px(this, 1);
        final long t0 = android.os.SystemClock.uptimeMillis();
        FrameLayout f = new FrameLayout(this) {
            final android.graphics.Paint fill = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG), line = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            final android.graphics.Matrix m = new android.graphics.Matrix();
            android.graphics.LinearGradient g; int gw;
            { setWillNotDraw(false); line.setStyle(android.graphics.Paint.Style.STROKE); line.setStrokeWidth(edge); }
            @Override protected void onDraw(android.graphics.Canvas c) {
                int w = getWidth(), h = getHeight();
                if (g == null || gw != w) { gw = w; g = new android.graphics.LinearGradient(0, 0, 2f * w, 0, new int[] { Look.CARD, Look.CARD2, Look.CARD }, null, android.graphics.Shader.TileMode.REPEAT); }
                float ph = Pops.still ? 0 : ((android.os.SystemClock.uptimeMillis() - t0) % 1400) / 1400f;
                m.setTranslate(ph * 2f * w, 0); g.setLocalMatrix(m);
                fill.setShader(g);
                c.drawRoundRect(0, 0, w, h, rad, rad, fill);
                line.setColor(Look.LINE);
                c.drawRoundRect(edge / 2, edge / 2, w - edge / 2, h - edge / 2, rad - edge / 2, rad - edge / 2, line);
                if (!Pops.still && isAttachedToWindow()) postInvalidateOnAnimation();
            }
        };
        View top = new View(this);
        decor.on(top);
        f.addView(top, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return f;
    }

    /** .ib: a 42 x 42 rounded square button with a line icon. */
    private View ib(String icon, String label, View.OnClickListener on) {
        View v = Look.iconBox(this, icon, 42, 20, Look.FG, Look.box(this).fill(Look.CARD).border(Look.LINE).r(14));
        v.setContentDescription(label);
        v.setOnClickListener(on);
        return v;
    }

    private View topBar() {
        LinearLayout r = Ui.row(this);
        r.setPadding(Look.dp(this, 12), Look.dp(this, 10), Look.dp(this, 12), Look.dp(this, 10));
        Look.box(this).fill(Look.a(0.78f, Look.BG)).on(r);
        LinearLayout wrap = Ui.column(this);
        r.addView(ib("menu", "Open the menu", v -> openMenu()), sq(42, 0));
        View brand = brandRow(30, 17);
        brand.setOnClickListener(v -> { tab = "home"; showMain(); });
        r.addView(brand, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 6));
        r.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        r.addView(ib("sun", Look.light ? "Switch to dark" : "Switch to light", v -> { Api.keep(this, "theme", Look.light ? "dark" : "light"); showMain(); }), sq(42, 6));
        int unread = home == null || home.optJSONObject("dash") == null ? 0 : home.optJSONObject("dash").optInt("unread", 0);
        // the bell is 42 x 42; its holder is 4 bigger all round so the red count isn't cut off
        FrameLayout bell = new FrameLayout(this);
        int o = Look.dp(this, 4);
        View bellBtn = ib("bell", unread > 0 ? unread + " new notifications" : "Notifications", null);
        bellView = bellBtn;
        bell.addView(bellBtn, new FrameLayout.LayoutParams(Look.dp(this, 42), Look.dp(this, 42), Gravity.CENTER));
        TextView[] dotRef = new TextView[1];
        bellBtn.setOnClickListener(v -> { if (home != null) pops.bell((FrameLayout) root.getChildAt(0), home, () -> { if (dotRef[0] != null) dotRef[0].setVisibility(View.GONE); bellBtn.setContentDescription("Notifications"); Api.keep(this, "home", kept(home)); }); });
        if (unread > 0) {
            TextView dot = Look.text(this, unread > 9 ? "9+" : String.valueOf(unread), 11, "mona-850", Look.WHITE, 16.5f, 0);
            dot.setGravity(Gravity.CENTER);
            dot.setPadding(Look.dp(this, 5), 0, Look.dp(this, 5), 0);
            dot.setMinWidth(Look.dp(this, 20));
            Look.box(this).fill(Look.CORAL).border(Look.BG, 2).r(10).on(dot);
            bell.addView(dot, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Look.dp(this, 20), Gravity.END | Gravity.TOP));
            dotRef[0] = dot;
        }
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(Look.dp(this, 50), Look.dp(this, 50));
        bl.leftMargin = Look.dp(this, 6) - o; bl.topMargin = -o; bl.rightMargin = -o; bl.bottomMargin = -o;
        r.setClipChildren(false); r.setClipToPadding(false);
        r.addView(bell, bl);
        FrameLayout av = new FrameLayout(this);
        av.setPadding(Look.dp(this, 3), Look.dp(this, 3), Look.dp(this, 3), Look.dp(this, 3));
        Look.box(this).fill(Look.CARD).border(Look.LINE).oval().on(av);
        av.addView(ring(34, 28, 13));
        av.setOnClickListener(v -> Ui.page(this, "My profile", "/#profile"));
        r.addView(av, sq(42, 6));
        wrap.addView(r);
        View line = new View(this); line.setBackgroundColor(Look.LINE);
        wrap.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Look.dp(this, 1)));
        return wrap;
    }

    /** The level ring around the first letter of your name (the website's Ring). */
    private View ring(int outer, int inner, float size) {
        JSONObject lvl = home == null ? null : home.optJSONObject("level");
        FrameLayout f = new FrameLayout(this);
        Look.box(this).oval().ring(lvl == null ? 0 : lvl.optInt("pct"), Look.G, Look.LINE2).on(f);
        JSONObject me = home == null ? null : home.optJSONObject("me");
        f.addView(avatar(myName(), me == null || me.isNull("picture") ? null : me.optString("picture"), inner, size));
        f.setLayoutParams(new FrameLayout.LayoutParams(Look.dp(this, outer), Look.dp(this, outer), Gravity.CENTER));
        return f;
    }

    private LinearLayout.LayoutParams sq(int sizeDp, int leftDp) { LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(Look.dp(this, sizeDp), Look.dp(this, sizeDp)); l.leftMargin = Look.dp(this, leftDp); return l; }
    private LinearLayout.LayoutParams lp(int w, int h, int leftDp) { LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(w, h); l.leftMargin = Look.dp(this, leftDp); return l; }

    // ---------- the menu (the website's side menu) ----------
    private void openMenu() {
        FrameLayout screen = (FrameLayout) root.getChildAt(0);
        if (screen == null) return;
        FrameLayout layer = new FrameLayout(this);
        View scrim = new View(this);
        scrim.setBackgroundColor(Look.a(0.5f, 0));
        layer.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setFillViewport(true);
        sv.setBackgroundColor(Look.CARD);
        LinearLayout sb = Ui.column(this);
        sb.setPadding(Look.dp(this, 14), Look.dp(this, 16), Look.dp(this, 14), Look.dp(this, 14));
        sv.addView(sb, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        int w = Math.min(Look.dp(this, 310), (int) (getResources().getDisplayMetrics().widthPixels * 0.86f));
        layer.addView(sv, new FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.MATCH_PARENT));
        menuItems.clear();
        menuLayer = layer;
        Runnable close = () -> closeMenu(true);
        scrim.setOnClickListener(v -> close.run());

        // brand: logo + "Olexweb Meet" (Meet in green)
        LinearLayout brand = Ui.row(this);
        brand.setPadding(Look.dp(this, 8), Look.dp(this, 4), Look.dp(this, 8), Look.dp(this, 16));
        android.widget.ImageView img = new android.widget.ImageView(this);
        img.setImageBitmap(Look.logo(this));
        img.setClipToOutline(true);
        img.setOutlineProvider(new android.view.ViewOutlineProvider() { @Override public void getOutline(View v, android.graphics.Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Look.px(MainActivity.this, 10)); } });
        brand.addView(img, new LinearLayout.LayoutParams(Look.dp(this, 34), Look.dp(this, 34)));
        android.text.SpannableString bn = new android.text.SpannableString("Olexweb Meet");
        bn.setSpan(new android.text.style.ForegroundColorSpan(Look.G), 8, 12, 0);
        brand.addView(Look.text(this, bn, 19, "hubot-850", Look.FG, 28.5f, 0), lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 10));
        sb.addView(brand);

        // New meeting
        LinearLayout nb = Ui.row(this);
        nb.setGravity(Gravity.CENTER);
        nb.setMinimumHeight(Look.dp(this, 49));
        Look.box(this).grad(135, Look.G, 0xffc6f56a).r(16).on(nb);
        View plus = Look.iconBox(this, "plus", 20, 20, Look.INK, null);
        nb.addView(plus, new LinearLayout.LayoutParams(Look.dp(this, 20), Look.dp(this, 20)));
        nb.addView(Look.text(this, "New meeting", 15, "mona-750", Look.INK, 22.5f, 0), lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 8));
        nb.setOnClickListener(v -> { close.run(); newMeeting(); });
        menuItems.put("new", nb);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nl.leftMargin = Look.dp(this, 2); nl.rightMargin = Look.dp(this, 2); nl.bottomMargin = Look.dp(this, 14);
        sb.setClipChildren(false); sb.setClipToPadding(false);
        LinearLayout.LayoutParams gl = Look.glowLp(this, ViewGroup.LayoutParams.MATCH_PARENT, Look.dp(this, 49), 0, 30);
        gl.leftMargin += nl.leftMargin; gl.rightMargin += nl.rightMargin; gl.bottomMargin += nl.bottomMargin; gl.topMargin += Look.dp(this, 3);
        sb.addView(Look.glow(nb, Look.a(0.3f, Look.G), 10, 30, 16), gl);

        JSONObject rank = home.optJSONObject("rank");
        Object[][] pages = {
            { "home", "Home", "home", null }, { "meetings", "Meetings", "cal", null }, { "room", "My room", "door", null }, { "notes", "Recordings and notes", "spark", null },
            { "-Grow" }, { "profile", "My profile", "user", null }, { "leaders", "Leaderboard", "trophy", rank != null && rank.has("rank") ? "#" + rank.optInt("rank") : null },
            { "community", "Community", "users", null }, { "earn", "Earn", "wallet", null },
            { "-More" }, { "billing", "Billing", "coin", null }, { "help", "Help", "help", null }, { "whatsnew", "What’s new", "rocket", null }, { "settings", "Settings", "gear", null },
        };
        JSONObject pricing = home.optJSONObject("dash") == null ? null : home.optJSONObject("dash").optJSONObject("pricing");
        for (Object[] p : pages) {
            String id = (String) p[0];
            if (id.startsWith("-")) {
                TextView sl = Look.text(this, id.substring(1).toUpperCase(Locale.ROOT), 11, "mona-850", Look.FAINT, 16.5f, 1.1f);
                sl.setPadding(Look.dp(this, 12), Look.dp(this, 16) + sl.getPaddingTop(), Look.dp(this, 12), Look.dp(this, 6) + sl.getPaddingBottom());
                LinearLayout.LayoutParams sll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                sll.topMargin = Look.dp(this, 3);
                sb.addView(sl, sll);
                continue;
            }
            boolean on = id.equals(tab) || ("home".equals(id) && !"meetings".equals(tab));
            LinearLayout row = Ui.row(this);
            row.setPadding(Look.dp(this, 12), Look.dp(this, 11), Look.dp(this, 12), Look.dp(this, 11));
            if (on) Look.box(this).fill(Look.CARD2).r(14).on(row);
            row.addView(Look.iconBox(this, (String) p[2], 32, 20, on ? Look.INK : Look.DIM, Look.box(this).fill(on ? Look.G : Look.CARD).r(10)), sq(32, 0));
            row.addView(Look.text(this, (String) p[1], 14.5f, "mona-700", on ? Look.FG : Look.DIM, 21.75f, 0), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1) {{ leftMargin = Look.dp(MainActivity.this, 12); }});
            String badge = (String) p[3];
            if ("earn".equals(id) && pricing != null && pricing.optBoolean("on")) badge = "New";
            if (badge != null) {
                TextView b = Look.text(this, badge, 10.5f, "mona-850", Look.LINK, 15.75f, 0);
                b.setPadding(Look.dp(this, 7), Look.dp(this, 2) + b.getPaddingTop(), Look.dp(this, 7), Look.dp(this, 2) + b.getPaddingBottom());
                Look.box(this).fill(Look.light ? Look.CHIP : Look.a(0.16f, Look.G)).r(999).on(b);
                row.addView(b);
            }
            row.setOnClickListener(v -> { close.run(); go(id); });
            menuItems.put(id, row);
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rl.topMargin = Look.dp(this, 3);
            sb.addView(row, rl);
        }
        sb.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        // you: ring, name, level
        JSONObject lvl = home.optJSONObject("level");
        LinearLayout me = Ui.row(this);
        me.setPadding(Look.dp(this, 12), Look.dp(this, 12), Look.dp(this, 12), Look.dp(this, 12));
        Look.box(this).fill(Look.CARD).border(Look.LINE).r(16).on(me);
        FrameLayout rg = new FrameLayout(this);
        rg.setClipChildren(false);
        rg.addView(ring(44, 36, 15));
        if (lvl != null) {
            TextView lv = Look.text(this, String.valueOf(lvl.optInt("level")), 11, "hubot-850", 0xff3a2a00, 16.5f, 0);
            lv.setGravity(Gravity.CENTER);
            Look.box(this).fill(Look.SUN).border(Look.BG, 2).r(7).on(lv);
            FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(Look.dp(this, 20), Look.dp(this, 20), Gravity.END | Gravity.BOTTOM);
            ll.rightMargin = -Look.dp(this, 4); ll.bottomMargin = -Look.dp(this, 4);
            rg.addView(lv, ll);
        }
        me.setClipChildren(false);
        me.addView(rg, sq(44, 0));
        LinearLayout who = Ui.column(this);
        who.addView(Look.text(this, myName(), 14, "mona-700", Look.FG, 21, 0));
        if (lvl != null) who.addView(Look.text(this, lvl.optString("title") + " · " + String.format(Locale.US, "%,d", lvl.optInt("xp")) + " XP", 12, "mona-400", Look.DIM, 18, 0));
        me.addView(who, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1) {{ leftMargin = Look.dp(MainActivity.this, 10); }});
        me.setOnClickListener(v -> { close.run(); go("profile"); });
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ml.topMargin = Look.dp(this, 12);
        sb.addView(me, ml);
        screen.addView(layer);
        if (!Pops.still) {                       // the website's drawer slides in (.38 s) while the dim fades in (.3 s)
            sv.setTranslationX(-w * 1.04f);
            sv.animate().translationX(0).setDuration(380).setInterpolator(Pops.EASE).start();
            scrim.setAlpha(0f);
            scrim.animate().alpha(1f).setDuration(300).start();
        }
    }

    private FrameLayout menuLayer;
    private final java.util.Map<String, View> menuItems = new java.util.HashMap<>();
    private View bellView;
    View menuItem(String id) { return menuLayer == null ? null : menuItems.get(id); }
    View bellView() { return bellView; }
    void openMenuNow() { if (menuLayer == null) openMenu(); }
    /** Closes the menu: it slides back out like the website's (or at once). */
    void closeMenu(boolean slide) {
        FrameLayout layer = menuLayer;
        if (layer == null) return;
        menuLayer = null;
        ViewGroup parent = (ViewGroup) layer.getParent();
        if (!slide || Pops.still || parent == null) { if (parent != null) parent.removeView(layer); return; }
        View scrim = layer.getChildAt(0), sv = layer.getChildAt(1);
        scrim.animate().alpha(0f).setDuration(300).start();
        sv.animate().translationX(-sv.getWidth() * 1.04f).setDuration(380).setInterpolator(Pops.EASE).withEndAction(() -> parent.removeView(layer)).start();
    }

    /** A menu choice: Home and Meetings are the app's own screens; the rest are the website's pages, signed in. */
    private void go(String id) {
        switch (id) {
            case "home": case "meetings": tab = id; showMain(); return;
            case "room": openRoom(); return;
            case "notes": Ui.page(this, "Recordings and notes", "/#notes"); return;
            case "profile": Ui.page(this, "My profile", "/#profile"); return;
            case "leaders": Ui.page(this, "Leaderboard", "/#leaders"); return;
            case "community": Ui.page(this, "Community", "/#community"); return;
            case "earn": Ui.page(this, "Earn", "/#earn"); return;
            case "billing": Ui.page(this, "Billing", "/#billing"); return;
            case "help": Ui.page(this, "Help", "/#help"); return;
            case "whatsnew": pops.announce(true); return;
            case "settings": Ui.page(this, "Settings", "/#settings"); return;
            default: return;
        }
    }

    private void openRoom() { Ui.page(this, "My room", "/#room"); }

    // ---------- Home ----------
    private void homeTab(LinearLayout col) {
        JSONObject lvl = home.optJSONObject("level"), dash = home.optJSONObject("dash"), comm = home.optJSONObject("community");
        JSONObject st = dash == null ? null : dash.optJSONObject("stats");
        int hosted = st == null ? 0 : st.optInt("meetings");
        List<JSONObject> upcoming = upcoming();
        JSONObject next = null;
        for (JSONObject m : upcoming) if (!m.isNull("startedAt") || !m.isNull("startsAt")) { next = m; break; }

        col.addView(joinBox());
        if (Updater.available(this)) add(col, Updater.card(this), 16);   // never during a call

        // the greeting card
        LinearLayout hello = Ui.column(this);
        int p20 = Look.dp(this, 21);
        hello.setPadding(p20, p20, p20, p20);
        Look.box(this).grad(135, 0xff163a1e, 0xff0b140d, 0xff0b140d).stops(0, 0.7f, 1).radial(1, 0, 520, 340, Look.a(0.32f, Look.G), 0.65f)
            .border(Look.a(0.22f, Look.G)).r(24).dots().on(hello);
        int hr = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        String hi = hr < 12 ? "Good morning" : hr < 17 ? "Good afternoon" : "Good evening";
        String firstName = first(myName()).isEmpty() ? "there" : first(myName());
        hello.addView(Look.text(this, hi + ", " + firstName, 26, "hubot-700", Look.WHITE, 27.3f, -0.52f));
        int streak = comm == null ? 0 : comm.optInt("streak");
        String line = (streak >= 2 ? streak + " weeks in a row. " : "")
            + (lvl != null && lvl.optInt("toNext") > 0 ? String.format(Locale.US, "%,d", lvl.optInt("toNext")) + " XP to level " + (lvl.optInt("level") + 1) + "." : "You’re at the top level.")
            + " " + (hosted > 0 ? hosted + " meeting" + (hosted == 1 ? "" : "s") + " hosted so far." : "Your first meeting is one tap away.");
        add(hello, Look.text(this, line, 15, "mona-400", Look.a(0.8f, Look.WHITE), 22.5f, 0), 8);
        if (next != null) {
            JSONObject nx = next;
            LinearLayout card = Ui.column(this);
            int p14 = Look.dp(this, 15);
            card.setPadding(p14, p14, p14, p14);
            Look.box(this).fill(Look.a(0.12f, Look.WHITE)).border(Look.a(0.18f, Look.WHITE)).r(18).on(card);
            LinearLayout r = Ui.row(this);
            r.setGravity(Gravity.TOP);
            r.addView(Look.iconBox(this, "video", 44, 20, Look.MINT, Look.box(this).fill(0xff1d4426).r(14)), sq(44, 0));
            LinearLayout t = Ui.column(this);
            TextView tt = Look.text(this, nx.optString("title", "Meeting"), 15, "mona-700", Look.WHITE, 22.5f, 0);
            t.addView(tt);
            boolean live = !nx.isNull("startedAt");
            if (live) t.addView(Look.text(this, "Happening now", 12.5f, "mona-400", Look.a(0.75f, Look.WHITE), 18.75f, 0));
            else {                                                       // "Starts in" and the website's big ticking clock
                LinearLayout cdRow = Ui.row(this);
                cdRow.setGravity(Gravity.NO_GRAVITY); cdRow.setBaselineAligned(true);
                cdRow.addView(Look.text(this, "Starts in ", 12.5f, "mona-400", Look.a(0.75f, Look.WHITE), 18.75f, 0));
                TextView cd = Look.text(this, countdown(nx.optString("startsAt")), 22, "mona-850", Look.a(0.75f, Look.WHITE), 33, 0.44f);
                cd.setFontFeatureSettings("tnum");
                cdRow.addView(cd);
                t.addView(cdRow);
                String at = nx.optString("startsAt");
                Runnable[] tick = new Runnable[1];
                tick[0] = () -> { if (!cd.isAttachedToWindow()) return; cd.setText(countdown(at)); cd.postDelayed(tick[0], 1000); };
                cd.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                    public void onViewAttachedToWindow(View v) { cd.removeCallbacks(tick[0]); cd.postDelayed(tick[0], 1000); }
                    public void onViewDetachedFromWindow(View v) { cd.removeCallbacks(tick[0]); }
                });
            }
            r.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1) {{ leftMargin = Look.dp(MainActivity.this, 10); }});
            card.addView(r);
            TextView join = Look.text(this, live ? "Join" : "Open room", 14, "mona-750", 0xff111111, 21, 0);
            join.setGravity(Gravity.CENTER);
            join.setPadding(Look.dp(this, 15), 0, Look.dp(this, 15), 0);
            join.setMinHeight(Look.dp(this, 41));
            Look.box(this).fill(Look.WHITE).r(999).on(join); join.setTag(Pops.R_BTN, Boolean.TRUE);
            join.setOnClickListener(v -> CallScreen.open(this, Api.BASE + "/" + nx.optString("code")));
            LinearLayout.LayoutParams jl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            jl.gravity = Gravity.END; jl.topMargin = Look.dp(this, 10);
            card.addView(join, jl);
            add(hello, card, 18);
        }
        if (lvl != null) {
            LinearLayout lv = Ui.row(this);
            lv.setPadding(Look.dp(this, 12), Look.dp(this, 10), Look.dp(this, 12), Look.dp(this, 10));
            Look.box(this).fill(Look.a(0.12f, Look.WHITE)).r(16).on(lv);
            lv.addView(Look.text(this, "Lv " + lvl.optInt("level"), 15, "mona-700", Look.WHITE, 22.5f, 0));
            int pct = Math.max(0, Math.min(100, lvl.optInt("pct")));
            View bar = new View(this) {
                @Override protected void onDraw(android.graphics.Canvas c) {
                    android.graphics.Paint pt = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                    float h = getHeight(), w = getWidth();
                    pt.setColor(Look.a(0.2f, Look.WHITE));
                    c.drawRoundRect(0, 0, w, h, h / 2, h / 2, pt);
                    pt.setColor(Look.WHITE);
                    float fw = w * pct / 100f;
                    c.save(); c.clipPath(roundPath(w, h)); 
                    pt.setShader(new android.graphics.LinearGradient(0, 0, fw, 0, Look.G, 0xffd7ff8a, android.graphics.Shader.TileMode.CLAMP));
                    c.drawRect(0, 0, fw, h, pt);
                    c.restore();
                }
            };
            bar.setWillNotDraw(false);
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(0, Look.dp(this, 8), 1);
            bl.leftMargin = Look.dp(this, 10); bl.rightMargin = Look.dp(this, 10);
            lv.addView(bar, bl);
            lv.addView(Look.text(this, pct + "%", 12.5f, "mona-400", Look.WHITE, 18.75f, 0));
            add(hello, lv, 14);
        }
        LinearLayout.LayoutParams hl = Look.glowLp(this, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 60);
        hl.topMargin += Look.dp(this, 16);
        col.addView(Look.glow(hello, Look.a(0.28f, 0), 24, 60, 24), hl);

        // four tiles
        LinearLayout r1 = Ui.row(this), r2 = Ui.row(this);
        r1.setClipChildren(false);
        r1.addView(Look.glow(tile("New meeting", "video", Look.INK, Look.a(0.12f, Look.INK), Look.box(this).grad(135, 0xffa6ee84, Look.G).r(18).decor(Look.a(0.06f, Look.INK)), Look.INK, v -> startNow("audio")), Look.a(0.25f, Look.G), 14, 30, 18),
            Look.glowLp(this, 0, Look.dp(this, 112), 1, 30));
        LinearLayout.LayoutParams sl2 = Look.glowLp(this, 0, Look.dp(this, 112), 1, 30);
        sl2.leftMargin += Look.dp(this, 10);
        r1.addView(Look.glow(tile("Schedule", "cal", Look.G, Look.a(0.14f, Look.G), Look.box(this).grad(135, 0xff1d4426, 0xff13301a).r(18).decor(Look.a(0.12f, Look.WHITE)), 0xfff2efe9, v -> schedule()), 0, 0, 30, 18), sl2);
        r2.addView(tile("My room", "door", Look.G, Look.a(0.12f, Look.G), (Look.light ? Look.box(this).fill(Look.T3).border(Look.T3LINE) : Look.box(this).fill(Look.T3)).r(18).decor(Look.a(0.12f, Look.WHITE)), Look.FG, v -> openRoom()), tl(0));
        r2.addView(tile("Earn", "wallet", Look.SUN, Look.a(0.14f, Look.SUN), Look.box(this).grad(135, 0xff2b2a1e, 0xff151510).r(18).decor(Look.a(0.12f, Look.WHITE)), 0xfff2efe9, v -> go("earn")), tl(10));
        add(col, r1, 16);
        add(col, r2, 10);
        if (Pops.lockedFor(home)) add(col, pops.proLocked(home), 16);   // the website's "You're on Free" card

        // Coming up
        LinearLayout card = section("Coming up", "All meetings", v -> { tab = "meetings"; showMain(); });
        if (upcoming.isEmpty()) card.addView(Look.text(this, meetings == null ? "Loading your meetings…" : "Nothing scheduled. Start a meeting or schedule one, and it shows here.", 15, "mona-400", Look.DIM, 22.5f, 0));
        for (int i = 0; i < Math.min(5, upcoming.size()); i++) card.addView(comingRow(upcoming.get(i), i == 0));
        add(col, card, 16);

        // the streak
        JSONArray heat = home.optJSONArray("heat");
        LinearLayout sk = section(null, null, (View.OnClickListener) null);
        sk.setGravity(Gravity.CENTER_HORIZONTAL);
        View flame = Look.iconBox(this, "flame", 70, 38, Look.SUN, null);
        new Look.Box(this).r(22).radial(0.5f, 0.7f, 49.5f, 49.5f, Look.a(0.45f, Look.SUN), 1f).fill(Look.a(0.1f, Look.G)).on(flame);
        sk.addView(flame, new LinearLayout.LayoutParams(Look.dp(this, 70), Look.dp(this, 70)));
        Pops.flicker(flame);                                            // the website's flame flickers
        TextView n = Look.text(this, String.valueOf(streak), 34, "mona-850", Look.FG, 34, 0);
        add(sk, center(n), 10);
        add(sk, center(Look.text(this, "week" + (streak == 1 ? "" : "s") + " in a row", 15, "mona-400", Look.DIM, 22.5f, 0)), 10);
        LinearLayout days = Ui.row(this);
        days.setGravity(Gravity.CENTER);
        days.setClipChildren(false); days.setClipToPadding(false);
        int len = heat == null ? 0 : heat.length();
        for (int i = 0; i < 8; i++) {
            int v = len - 8 + i >= 0 && heat != null ? heat.optInt(len - 8 + i) : 0;
            TextView d = Look.text(this, v > 0 ? String.valueOf(v) : "", 11, "mona-850", v > 0 ? Look.INK : Look.FAINT, 16.5f, 0);
            d.setGravity(Gravity.CENTER);
            Look.box(this).fill(v > 0 ? Look.G : Look.CARD2).r(10).on(d);
            View cell = d;
            if (i == 7) cell = dashed(d);   // this week: the website's dashed green outline
            LinearLayout.LayoutParams dl = i == 7 ? new LinearLayout.LayoutParams(Look.dp(this, 38), Look.dp(this, 38)) : new LinearLayout.LayoutParams(Look.dp(this, 30), Look.dp(this, 30));
            dl.leftMargin = Look.dp(this, i == 0 ? 0 : i == 7 ? 2 : 6);
            if (i == 7) dl.rightMargin = -Look.dp(this, 4);
            days.addView(cell, dl);
        }
        LinearLayout.LayoutParams dl0 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dl0.topMargin = Look.dp(this, 6);         // the row is 8 taller for this week's outline: 4 above, 4 below
        sk.addView(days, dl0);
        add(sk, center(Look.text(this, "The last 8 weeks", 12.5f, "mona-400", Look.DIM, 18.75f, 0)), 6);
        add(sk, center(Look.text(this, streak > 0 ? "Host at least once a week to keep it. 4 weeks in a row earns a day of Pro." : "Host this week to start a streak.", 12.5f, "mona-400", Look.DIM, 18.75f, 0)), 10);
        add(col, sk, 20);

        // Next steps
        LinearLayout ns = section("Next steps", lvl == null ? null : String.format(Locale.US, "%,d", lvl.optInt("xp")) + " XP", null);
        int earned = 0;
        JSONArray badges = comm == null ? null : comm.optJSONArray("badges");
        if (badges != null) for (int i = 0; i < badges.length(); i++) { JSONObject b = badges.optJSONObject(i); if (b != null && b.optBoolean("earned") && !"public".equals(b.optString("id"))) earned++; }
        int tenth = Math.min(10, earned);
        boolean profileDone = comm != null && comm.optBoolean("public") && !comm.optString("handle").isEmpty();
        ns.addView(quest(hosted > 0, "Host your first meeting", "Any length. Start one now.", 50, -1, v -> startNow("audio")));
        ns.addView(quest(profileDone, "Show your profile", "Join the leaderboard and let people follow you.", 100, -1, v -> go("profile")));
        ns.addView(quest(earned >= 10, "Earn 10 badges", tenth + " of 10. 10 badges earn you a free Pro meeting.", 0, tenth * 10, v -> go("profile")));
        String invite = comm == null ? "" : comm.optString("invite");
        ns.addView(quest(false, "Invite a friend", "Earn 15% of their Pro payments for 6 months.", 0, -1, v -> { Ui.copy(this, invite); }));
        add(col, ns, 16);

        // Spotlight
        LinearLayout sp = section("Spotlight", "Leaderboard", v -> go("leaders"));
        JSONArray spots = home.optJSONArray("spots");
        JSONObject spotlight = comm == null ? null : comm.optJSONObject("spotlight");
        JSONObject winners = spotlight == null ? null : spotlight.optJSONObject("winners");
        boolean any = false;
        if (spots != null) for (int i = 0; i < spots.length(); i++) { JSONObject x = spots.optJSONObject(i); if (x != null) { sp.addView(spot(x.optString("name"), x.optString("reason"), x.optString("handle"), x.optString("picture", null))); any = true; } }
        if (winners != null) for (java.util.Iterator<String> it = winners.keys(); it.hasNext(); ) { JSONObject w = winners.optJSONObject(it.next()); if (w != null) { sp.addView(spot(w.optString("name"), w.optString("label"), w.optString("handle"), w.optString("picture", null))); any = true; } }
        if (!any) sp.addView(Look.text(this, "This month’s top hosts appear here on the 1st. Could it be you?", 15, "mona-400", Look.DIM, 22.5f, 0));
        add(col, sp, 20);

        // What's new
        JSONArray news = dash == null ? null : dash.optJSONArray("news");
        if (news != null && news.length() > 0) {
            LinearLayout wn = section("What’s new", null, (View.OnClickListener) null);
            for (int i = 0; i < Math.min(3, news.length()); i++) {
                JSONObject it = news.optJSONObject(i); if (it == null) continue;
                LinearLayout item = Ui.column(this);
                View sep = new View(this); sep.setBackgroundColor(Look.LINE);
                item.addView(sep, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Look.dp(this, 1)));
                add(item, Look.text(this, it.optString("title"), 15, "mona-700", Look.FG, 22.5f, 0), 10);
                if (!it.optString("body").isEmpty()) add(item, Look.text(this, it.optString("body"), 15, "mona-400", Look.DIM, 22.5f, 0), 4);
                Date d = parseIso(it.optString("at"));
                add(item, Look.text(this, d == null ? "" : new SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(d), 13, "mona-400", Look.DIM, 19.5f, 0), 4);
                item.setPadding(0, 0, 0, Look.dp(this, 10));
                wn.addView(item);
            }
            add(col, wn, 16);
        }
    }

    private TextView center(TextView t) { t.setGravity(Gravity.CENTER); t.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)); return t; }

    /** A square with the website's 2px dashed green outline, 2px away (this week's streak box). */
    private View dashed(View inner) {
        FrameLayout f = new FrameLayout(this) {
            final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override protected void dispatchDraw(android.graphics.Canvas c) {
                super.dispatchDraw(c);
                float w = Look.px(MainActivity.this, 2);
                p.setStyle(android.graphics.Paint.Style.STROKE); p.setStrokeWidth(w); p.setColor(Look.G);
                p.setPathEffect(new android.graphics.DashPathEffect(new float[] { w * 3, w * 2 }, 0));
                float rr = Look.px(MainActivity.this, 14);
                c.drawRoundRect(w / 2, w / 2, getWidth() - w / 2, getHeight() - w / 2, rr, rr, p);
            }
        };
        f.setWillNotDraw(false);
        f.addView(inner, new FrameLayout.LayoutParams(Look.dp(this, 30), Look.dp(this, 30), Gravity.CENTER));
        return f;
    }

    /** A Next steps row (.quest): icon square, words, an optional progress bar and an XP chip. */
    private View quest(boolean done, String title, String text, int xp, int pct, View.OnClickListener on) {
        LinearLayout q = Ui.row(this);
        int p = Look.dp(this, 12);
        q.setPadding(p, p, p, p);
        Look.box(this).fill(Look.CARD2).r(16).on(q);
        View qi = done ? Look.iconBox(this, "check", 38, 20, Look.INK, Look.box(this).fill(Look.G).r(12))
            : Look.iconBox(this, "spark", 38, 20, Look.G, Look.box(this).fill(0xff13301a).border(Look.a(0.3f, Look.G)).r(12));
        q.addView(qi, sq(38, 0));
        LinearLayout t = Ui.column(this);
        TextView b = Look.text(this, title, 14.5f, "mona-700", Look.FG, 21.75f, 0);
        if (done) b.setPaintFlags(b.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
        t.addView(b);
        t.addView(Look.text(this, text, 12.5f, "mona-400", Look.DIM, 23, 0));   // the website's small sits in a 15px line
        if (pct >= 0 && !done) {
            View bar = new View(this) {
                @Override protected void onDraw(android.graphics.Canvas c) {
                    android.graphics.Paint pt = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                    float h = getHeight(), w = getWidth(), r = Look.px(MainActivity.this, 6);
                    pt.setColor(Look.LINE); c.drawRoundRect(0, 0, w, h, r, r, pt);
                    float fw = w * pct / 100f;
                    if (fw > 0) { pt.setColor(0xff000000); pt.setShader(new android.graphics.LinearGradient(0, 0, fw, 0, Look.G, 0xffd7ff8a, android.graphics.Shader.TileMode.CLAMP)); c.drawRoundRect(0, 0, fw, h, r, r, pt); }
                }
            };
            bar.setWillNotDraw(false);
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Look.dp(this, 6));
            bl.topMargin = Look.dp(this, 6);
            t.addView(bar, bl);
        }
        q.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1) {{ leftMargin = Look.dp(MainActivity.this, 12); }});
        if (xp > 0) {
            TextView chip = Look.text(this, "+" + xp + " XP", 12, "mona-850", Look.LINK, 18, 0);
            chip.setPadding(Look.dp(this, 10), Look.dp(this, 5), Look.dp(this, 10), Look.dp(this, 5));
            Look.box(this).fill(Look.light ? Look.CHIP : Look.a(0.14f, Look.G)).r(999).on(chip);
            q.addView(chip, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        }
        if (done) q.setAlpha(0.6f); else q.setOnClickListener(on);
        LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ql.bottomMargin = Look.dp(this, 8);
        q.setLayoutParams(ql);
        return q;
    }

    /** A Spotlight host: gold-edged card with their picture and why they're here. */
    private View spot(String name, String why, String handle, String picture) {
        LinearLayout s = Ui.row(this);
        int p = Look.dp(this, 18);
        s.setPadding(p, p, p, p);
        Look.box(this).grad(120, Look.a(0.16f, Look.SUN), Look.a(0.06f, Look.G)).border(Look.a(0.32f, Look.SUN)).r(22).on(s);
        FrameLayout av = new FrameLayout(this);
        int ring = Look.dp(this, 3);
        av.setPadding(ring, ring, ring, ring);
        Look.box(this).fill(Look.SUN).oval().on(av);
        av.addView(avatar(name, picture, 54, 20));
        s.addView(av, new LinearLayout.LayoutParams(Look.dp(this, 60), Look.dp(this, 60)));
        LinearLayout t = Ui.column(this);
        t.addView(Look.text(this, name, 15, "mona-700", Look.FG, 22.5f, 0));
        t.addView(Look.text(this, why, 13, "mona-400", Look.DIM, 19.5f, 0));
        s.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1) {{ leftMargin = Look.dp(MainActivity.this, 14); }});
        s.setOnClickListener(v -> Ui.page(this, name, "/meet/h/" + handle));
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.bottomMargin = Look.dp(this, 8);
        s.setLayoutParams(sl);
        return s;
    }

    /** The website's Avatar: the photo when there is one, else the first letter on green. */
    private View avatar(String name, String picture, int sizeDp, float font) {
        FrameLayout f = new FrameLayout(this);
        String n = name == null ? "" : name.trim();
        TextView t = Look.text(this, n.isEmpty() ? (home == null ? "" : "?") : n.substring(0, 1).toUpperCase(Locale.ROOT), font, "hubot-850", 0xff111111, font * 1.5f, 0);
        t.setGravity(Gravity.CENTER);
        Look.box(this).fill(Look.G).oval().on(t);
        f.addView(t, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (picture != null && !picture.isEmpty() && !"null".equals(picture)) f.addView(new Pic(this, picture), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        f.setLayoutParams(new FrameLayout.LayoutParams(Look.dp(this, sizeDp), Look.dp(this, sizeDp), Gravity.CENTER));
        return f;
    }

    private android.graphics.Path roundPath(float w, float h) { android.graphics.Path p = new android.graphics.Path(); p.addRoundRect(0, 0, w, h, h / 2, h / 2, android.graphics.Path.Direction.CW); return p; }

    private LinearLayout.LayoutParams tl(int leftDp) { LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, Look.dp(this, 112), 1); l.leftMargin = Look.dp(this, leftDp); return l; }

    private View tile(String label, String icon, int iconColor, int iconBg, Look.Box bg, int textColor, View.OnClickListener on) {
        LinearLayout t = Ui.column(this);
        int p = Look.dp(this, 15);
        t.setPadding(p, p, p, p);
        bg.on(t);
        t.addView(Look.iconBox(this, icon, 44, 20, iconColor, Look.box(this).fill(iconBg).r(14)), new LinearLayout.LayoutParams(Look.dp(this, 44), Look.dp(this, 44)));
        t.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        t.addView(Look.text(this, label, 16, "mona-700", textColor, 24, 0));
        t.setOnClickListener(on);
        return t;
    }

    /** .card with its heading row (h3 and a green link). */
    private LinearLayout section(String title, String link, View.OnClickListener on) {
        LinearLayout c = Ui.column(this);
        int p = Look.dp(this, 17);
        c.setPadding(p, p, p, p);
        Look.box(this).fill(Look.CARD).border(Look.LINE).r(20).on(c);
        c.setClipChildren(false); c.setClipToPadding(false);
        if (title == null) return c;
        LinearLayout h = Ui.row(this);
        h.addView(Look.text(this, title, 18, "hubot-700", Look.FG, 27, -0.36f), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (link != null && on != null) { TextView a = Look.text(this, link, 13.5f, "mona-750", Look.LINK, 20.25f, 0); a.setOnClickListener(on); h.addView(a); }
        else if (link != null) h.addView(Look.text(this, link, 12.5f, "mona-400", Look.DIM, 18.75f, 0));
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hl.bottomMargin = Look.dp(this, 14);
        c.addView(h, hl);
        return c;
    }

    /** A meeting in Coming up: date box, name and time, then Join / Start and Delete. */
    private View comingRow(JSONObject m, boolean firstRow) {
        LinearLayout row = Ui.column(this);
        {
            View line = new View(this); line.setBackgroundColor(Look.LINE);
            row.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Look.dp(this, 1)));
        }
        row.setPadding(0, 0, 0, Look.dp(this, 12));
        boolean live = !m.isNull("startedAt");
        Date d = m.isNull("startsAt") ? null : parseIso(m.optString("startsAt"));
        LinearLayout top = Ui.row(this);
        LinearLayout when = Ui.column(this);
        when.setGravity(Gravity.CENTER_HORIZONTAL);
        when.setPadding(0, Look.dp(this, 7), 0, Look.dp(this, 7));
        Look.box(this).fill(live ? Look.G : Look.CARD2).r(14).on(when);
        String big = live ? "●" : d != null ? new SimpleDateFormat("d", Locale.getDefault()).format(d) : "–";
        String small = live ? "LIVE" : d != null ? new SimpleDateFormat("MMM", Locale.getDefault()).format(d).toUpperCase(Locale.getDefault()) : "ANY";
        TextView b = Look.text(this, big, 21, "mona-850", live ? Look.INK : Look.FG, 23.1f, 0); b.setGravity(Gravity.CENTER);
        TextView s = Look.text(this, small, 10.5f, "mona-800", live ? Look.WHITE : Look.DIM, 16.5f, 0); s.setGravity(Gravity.CENTER);   // its line is the box's (15 x 1.1)
        when.addView(b, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        when.addView(s, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        top.addView(when, new LinearLayout.LayoutParams(Look.dp(this, 54), ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout t = Ui.column(this);
        TextView name = Look.text(this, m.optString("title", "Meeting"), 15, "mona-700", Look.FG, 22.5f, 0);
        name.setSingleLine(true); name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.addView(name);
        t.addView(Look.text(this, live ? "Happening now" : d != null ? new SimpleDateFormat("h:mm a", Locale.getDefault()).format(d) : "Ready when you are", 13, "mona-400", Look.DIM, 19.5f, 0));
        top.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1) {{ leftMargin = Look.dp(MainActivity.this, 14); }});
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tp.topMargin = Look.dp(this, 12);
        row.addView(top, tp);
        LinearLayout acts = Ui.row(this);
        acts.setClipChildren(false);
        String code = m.optString("code"), title = m.optString("title", "Meeting");
        acts.addView(Look.glow(smallBtn(live ? "Join" : "Start", true, v -> CallScreen.open(this, Api.BASE + "/" + code)), Look.a(0.3f, Look.G), 8, 24, 999), Look.glowLp(this, 0, Look.dp(this, 41), 1, 24));
        // two equal columns, like the website's grid; each in a glow holder so both get the same width
        LinearLayout.LayoutParams dl = Look.glowLp(this, 0, Look.dp(this, 41), 1, 24);
        dl.leftMargin += Look.dp(this, 8);
        View del = live ? new View(this) : smallBtn("Delete", false, v -> confirm("Delete “" + title + "”? Its link will stop working.", "Delete",
            () -> run(body("action", "delete").put2("code", code), "/api/meet/mine", r -> { toast("Deleted."); refresh(); })));
        acts.addView(Look.glow(del, 0, 0, 24, 999), dl);
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        al.topMargin = Look.dp(this, 14);
        row.setClipChildren(false); row.setClipToPadding(false);
        row.addView(acts, al);
        return row;
    }

    /** .btn.sm: green "go" pill with a soft glow, or a quiet outlined one. */
    private TextView smallBtn(String s, boolean go, View.OnClickListener on) {
        TextView b = Look.text(this, s, 14, "mona-750", go ? Look.INK : Look.DIM, 21, 0);
        b.setGravity(Gravity.CENTER);
        if (go) Look.box(this).fill(Look.G).border(Look.G).r(999).on(b);
        else Look.box(this).border(Look.LINE).r(999).on(b);
        b.setTag(Pops.R_BTN, Boolean.TRUE);
        b.setOnClickListener(on);
        return b;
    }

    /** "Join with a code or link": the same box as the website's, joins when you press Go. */
    private View joinBox() {
        LinearLayout r = Ui.row(this);
        r.setPadding(Look.dp(this, 15), Look.dp(this, 7), Look.dp(this, 7), Look.dp(this, 7));
        r.setMinimumHeight(Look.dp(this, 42));
        Look.box(this).fill(Look.CARD).border(Look.LINE).r(14).on(r);
        r.addView(Look.iconBox(this, "link", 20, 20, Look.FAINT, null), sq(20, 0));
        EditText e = new EditText(this);
        e.setBackground(null);
        e.setPadding(0, 0, 0, 0);
        e.setIncludeFontPadding(false);
        e.setTypeface(Look.font(this, "mona-400"));
        e.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 14);
        e.setTextColor(Look.FG); e.setHintTextColor(Look.FAINT);
        e.setHint("Join with a code or link");
        e.setSingleLine(true);
        e.setImeOptions(EditorInfo.IME_ACTION_GO);
        e.setOnEditorActionListener((v, id, ev) -> {
            String url = meetingUrl(e.getText().toString());
            if (url == null) toast("That doesn’t look like a meeting code or link."); else CallScreen.open(this, url);
            return true;
        });
        r.addView(e, new LinearLayout.LayoutParams(0, Look.dp(this, 21), 1) {{ leftMargin = Look.dp(MainActivity.this, 10); }});
        return r;
    }

    /** Meetings not yet ended: live ones first (oldest start first), then by start time, "any time" last. */
    private List<JSONObject> upcoming() {
        List<JSONObject> out = new ArrayList<>();
        if (meetings != null) for (int i = 0; i < meetings.length(); i++) { JSONObject m = meetings.optJSONObject(i); if (m != null && m.isNull("endedAt")) out.add(m); }
        java.util.Collections.sort(out, (a, b) -> {
            boolean la = !a.isNull("startedAt"), lb = !b.isNull("startedAt");
            if (la != lb) return la ? -1 : 1;
            if (la) return a.optString("startedAt").compareTo(b.optString("startedAt"));
            String sa = a.isNull("startsAt") ? "9" : a.optString("startsAt"), sb = b.isNull("startsAt") ? "9" : b.optString("startsAt");
            return sa.compareTo(sb);
        });
        return out;
    }

    static Date parseIso(String iso) {
        try { SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT); f.setTimeZone(TimeZone.getTimeZone("UTC")); return f.parse(iso); } catch (Exception e) { return null; }
    }

    static String countdown(String iso) {
        Date d = parseIso(iso);
        long s = d == null ? 0 : Math.max(0, (d.getTime() - System.currentTimeMillis()) / 1000);
        if (s > 86400) return (s / 86400) + "d " + String.format(Locale.ROOT, "%02d", (s % 86400) / 3600) + "h";
        return String.format(Locale.ROOT, "%02d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60);
    }

    /** The website's New meeting sheet choices. */

    // ---------- Meetings (the website's Meetings page) ----------
    private void meetingsTab(LinearLayout col) {
        col.addView(Look.text(this, "Meetings", 26, "hubot-700", Look.FG, 39, -0.52f));
        add(col, Look.text(this, "Start, schedule and share. Guests never need an account.", 15, "mona-400", Look.DIM, 22.5f, 0), 3);
        TextView sch = bigBtn("Schedule", "cal", v -> schedule());
        LinearLayout.LayoutParams sl = Look.glowLp(this, ViewGroup.LayoutParams.WRAP_CONTENT, Look.dp(this, 49), 0, 24);
        sl.topMargin += Look.dp(this, 12);
        col.addView(Look.glow(sch, Look.a(0.3f, Look.G), 8, 24, 999), sl);

        List<JSONObject> soon = new ArrayList<>(), past = new ArrayList<>();
        if (meetings != null) for (int i = 0; i < meetings.length(); i++) { JSONObject m = meetings.optJSONObject(i); if (m == null) continue; if (m.isNull("endedAt")) soon.add(m); else past.add(m); }
        LinearLayout up = section("Coming up", null, (View.OnClickListener) null);
        if (meetings == null) up.addView(Look.text(this, "Loading…", 15, "mona-400", Look.DIM, 22.5f, 0));
        else if (soon.isEmpty()) up.addView(empty("cal", "No meetings yet", "Start one now, or schedule one and share the invite."));
        for (JSONObject m : soon) up.addView(upcomingRow(m));
        add(col, up, 16);

        LinearLayout ended = section("Ended", null, (View.OnClickListener) null);
        if (past.isEmpty()) ended.addView(empty("spark", "Nothing here yet", "Ended meetings, their AI notes and attendance lists show here."));
        for (int i = 0; i < Math.min(12, past.size()); i++) ended.addView(endedRow(past.get(i)));
        if (morePast > 0) add(ended, Look.text(this, morePast + " older meeting" + (morePast == 1 ? "" : "s") + " and " + (morePast == 1 ? "its transcript" : "their transcripts") + " are kept for you. Pro shows them all.", 15, "mona-400", Look.DIM, 22.5f, 0), 10);
        add(col, ended, 16);
    }

    /** .btn.go: the big green pill with an icon. */
    private TextView bigBtn(String s, String icon, View.OnClickListener on) {
        TextView b = Look.text(this, s, 15, "mona-750", Look.INK, 22.5f, 0);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Look.dp(this, 21), 0, Look.dp(this, 21), 0);
        Look.Icon ic = Look.icon(this, icon, 20, Look.INK);
        ic.setBounds(0, 0, Look.dp(this, 20), Look.dp(this, 20));
        b.setCompoundDrawables(ic, null, null, null);
        b.setCompoundDrawablePadding(Look.dp(this, 8));
        Look.box(this).fill(Look.G).border(Look.G).r(999).on(b);
        b.setOnClickListener(on);
        b.setTag(Pops.R_BTN, Boolean.TRUE);
        return b;
    }

    /** The website's Empty: a small icon square, a bold line and a dim sentence, centred. */
    private View empty(String icon, String title, String text) {
        LinearLayout e = Ui.column(this);
        e.setGravity(Gravity.CENTER_HORIZONTAL);
        e.setPadding(Look.dp(this, 8), Look.dp(this, 18), Look.dp(this, 8), Look.dp(this, 18));
        e.addView(Look.iconBox(this, icon, 46, 20, Look.G, Look.box(this).fill(0xff13301a).border(Look.a(0.3f, Look.G)).r(15)), new LinearLayout.LayoutParams(Look.dp(this, 46), Look.dp(this, 46)));
        add(e, center(Look.text(this, title, 15, "mona-700", Look.FG, 22.5f, 0)), 6);
        add(e, center(Look.text(this, text, 14, "mona-400", Look.DIM, 21, 0)), 6);
        return e;
    }

    private static String pattern(String skeleton) { return android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton); }
    static String fmt(String iso) { Date d = parseIso(iso); return d == null ? "" : new SimpleDateFormat(pattern("EEEMMMdhmm"), Locale.getDefault()).format(d); }
    static String fmtLong(String iso) { Date d = parseIso(iso); return d == null ? "" : new SimpleDateFormat(pattern("EEEEMMMMdhmm"), Locale.getDefault()).format(d); }
    static String tzName() { String z = TimeZone.getDefault().getID(); return (z.startsWith("Etc/") ? z.substring(4) : z).replace('_', ' '); }
    private static String linkOf(JSONObject m) { String l = m.optString("link", ""); return l.isEmpty() || "null".equals(l) ? Api.BASE + "/" + m.optString("code") : l; }

    /** A meeting row: date box, name and when, then the buttons in two equal columns. */
    private LinearLayout meetingRow(JSONObject m, String big, String small, boolean live, String line) {
        LinearLayout row = Ui.column(this);
        View sep = new View(this); sep.setBackgroundColor(Look.LINE);
        row.addView(sep, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Look.dp(this, 1)));
        row.setPadding(0, 0, 0, Look.dp(this, 12));
        row.setClipChildren(false); row.setClipToPadding(false);
        LinearLayout top = Ui.row(this);
        LinearLayout when = Ui.column(this);
        when.setGravity(Gravity.CENTER_HORIZONTAL);
        when.setPadding(0, Look.dp(this, 7), 0, Look.dp(this, 7));
        Look.box(this).fill(live ? Look.G : Look.CARD2).r(14).on(when);
        TextView b = Look.text(this, big, 21, "mona-850", live ? Look.INK : Look.FG, 23.1f, 0); b.setGravity(Gravity.CENTER);
        TextView s = Look.text(this, small.toUpperCase(Locale.getDefault()), 10.5f, "mona-800", live ? Look.WHITE : Look.DIM, 16.5f, 0); s.setGravity(Gravity.CENTER);
        when.addView(b, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        when.addView(s, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        top.addView(when, new LinearLayout.LayoutParams(Look.dp(this, 54), ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout t = Ui.column(this);
        TextView name = Look.text(this, m.optString("title", "Meeting"), 15, "mona-700", Look.FG, 22.5f, 0);
        name.setSingleLine(true); name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.addView(name);
        t.addView(Look.text(this, line, 13, "mona-400", Look.DIM, 19.5f, 0));
        top.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1) {{ leftMargin = Look.dp(MainActivity.this, 14); }});
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tp.topMargin = Look.dp(this, 12);
        row.addView(top, tp);
        return row;
    }

    /** Buttons two to a line (the website's grid), the green one with its glow. */
    private void buttons(LinearLayout row, List<Object[]> list) {
        LinearLayout line = null;
        for (int i = 0; i < list.size(); i++) {
            Object[] it = list.get(i);
            if (i % 2 == 0) {
                line = Ui.row(this);
                line.setClipChildren(false);
                LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                ll.topMargin = Look.dp(this, i == 0 ? 14 : 8);
                row.addView(line, ll);
            }
            String kind = (String) it[1];
            TextView b = Look.text(this, (String) it[0], 14, "mona-750", "go".equals(kind) ? Look.INK : "quiet".equals(kind) ? Look.DIM : Look.FG, 21, 0);
            b.setGravity(Gravity.CENTER);
            if ("go".equals(kind)) Look.box(this).fill(Look.G).border(Look.G).r(999).on(b);
            else Look.box(this).border("quiet".equals(kind) ? Look.LINE : Look.LINE2).r(999).on(b);
        b.setTag(Pops.R_BTN, Boolean.TRUE);
            b.setOnClickListener((View.OnClickListener) it[2]);
            LinearLayout.LayoutParams bl = Look.glowLp(this, 0, Look.dp(this, 41), 1, 24);
            if (i % 2 == 1) bl.leftMargin += Look.dp(this, 8);
            line.addView(Look.glow(b, "go".equals(kind) ? Look.a(0.3f, Look.G) : 0, 8, 24, 999), bl);
        }
        if (list.size() % 2 == 1 && line != null) {
            LinearLayout.LayoutParams bl = Look.glowLp(this, 0, Look.dp(this, 41), 1, 24);
            bl.leftMargin += Look.dp(this, 8);
            line.addView(Look.glow(new View(this), 0, 0, 24, 999), bl);
        }
    }

    private View upcomingRow(JSONObject m) {
        boolean live = !m.isNull("startedAt"), at = !m.isNull("startsAt");
        Date d = at ? parseIso(m.optString("startsAt")) : null;
        String line = (live ? "Happening now" : at ? fmt(m.optString("startsAt")) : "Ready when you are")
            + (m.optInt("price") > 0 ? " · ₦" + String.format(Locale.US, "%,d", m.optInt("price")) + " ticket" : "")
            + (m.optBoolean("membersOnly") ? " · members only" : "") + (m.optBoolean("listed") ? " · on Community" : "") + (!m.isNull("form") && m.opt("form") != null ? " · asks for details" : "");
        LinearLayout row = meetingRow(m, live ? "●" : d != null ? new SimpleDateFormat("d", Locale.getDefault()).format(d) : "–",
            live ? "Live" : d != null ? new SimpleDateFormat("MMM", Locale.getDefault()).format(d) : "Any", live, line);
        String code = m.optString("code"), title = m.optString("title", "Meeting");
        List<Object[]> bs = new ArrayList<>();
        bs.add(new Object[] { live ? "Join" : "Start", "go", (View.OnClickListener) v -> CallScreen.open(this, Api.BASE + "/" + code) });
        bs.add(new Object[] { at ? "Copy invite" : "Copy link", "", (View.OnClickListener) v -> copyInvite(m) });
        bs.add(new Object[] { "WhatsApp", "", (View.OnClickListener) v -> whatsapp(m) });
        bs.add(new Object[] { proLocked() ? "Watermark · Pro" : "Watermark", "", (View.OnClickListener) v -> webSheet("Watermark", m) });
        if (at) bs.add(new Object[] { "Flyer", "", (View.OnClickListener) v -> Ui.openOutside(this, Uri.parse(Api.BASE + "/api/meet/flyer/" + code + "?download")) });
        if (!live) bs.add(new Object[] { at ? "Change" : "Schedule", "", (View.OnClickListener) v -> schedule(m) });
        bs.add(new Object[] { "End", "quiet", (View.OnClickListener) v -> confirm("End “" + title + "” for everyone? The link stops working.", "End",
            () -> run(body("action", "end").put2("code", code), "/api/meet/mine", r -> { toast("Meeting ended."); refresh(); })) });
        if (!live) bs.add(new Object[] { "Delete", "quiet", (View.OnClickListener) v -> confirm("Delete “" + title + "”? Use this for a meeting made by mistake: its link stops working. This can’t be undone.", "Delete",
            () -> run(body("action", "delete").put2("code", code), "/api/meet/mine", r -> { toast("Deleted."); refresh(); })) });
        buttons(row, bs);
        return row;
    }

    /** Watermark, Notes, Attendance: the website's own sheet for this meeting (its row: section 0 = Coming up, 1 = Ended). */
    private void webSheet(String button, JSONObject m) {
        int sec = m.isNull("endedAt") ? 0 : 1, idx = 0;
        if (meetings != null) for (int i = 0; i < meetings.length(); i++) {
            JSONObject x = meetings.optJSONObject(i);
            if (x == null || (x.isNull("endedAt") ? 0 : 1) != sec) continue;
            if (x == m || x.optString("code").equals(m.optString("code"))) break;
            idx++;
        }
        Ui.pageSheet(this, button, sec, idx, m.optString("title", "Meeting"));
    }

    private View endedRow(JSONObject m) {
        Date d = parseIso(m.optString("endedAt"));
        int joins = m.optInt("joins");
        LinearLayout row = meetingRow(m, d == null ? "–" : new SimpleDateFormat("d", Locale.getDefault()).format(d), d == null ? "" : new SimpleDateFormat("MMM", Locale.getDefault()).format(d), false,
            "Ended " + fmt(m.optString("endedAt")) + (joins > 0 ? ", " + joins + " join" + (joins == 1 ? "" : "s") : ""));
        String code = m.optString("code"), title = m.optString("title", "Meeting");
        List<Object[]> bs = new ArrayList<>();
        if (!m.isNull("notesAt")) bs.add(new Object[] { "Notes", "", (View.OnClickListener) v -> webSheet("Notes", m) });
        if (!m.isNull("form") && m.opt("form") != null) bs.add(new Object[] { "Attendance", "", (View.OnClickListener) v -> webSheet("Attendance", m) });
        bs.add(new Object[] { "Delete", "quiet", (View.OnClickListener) v -> confirm("Delete “" + title + "”? This can’t be undone.", "Delete",
            () -> run(body("action", "delete").put2("code", code), "/api/meet/mine", r -> { toast("Deleted."); refresh(); })) });
        buttons(row, bs);
        return row;
    }

    /** Copy invite / Copy link: the same words as the website. */
    private void copyInvite(JSONObject m) {
        String link = linkOf(m);
        boolean at = !m.isNull("startsAt");
        String text = at ? "You’re invited: " + m.optString("title", "Meeting") + "\n" + fmtLong(m.optString("startsAt")) + " (" + tzName() + " time)\nJoin: " + link : "Join my meeting: " + link;
        android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        cm.setPrimaryClip(android.content.ClipData.newPlainText("Invite", text));
        toast(at ? "Invite copied." : "Link copied.");
    }

    /** WhatsApp invite with the right call to action (the website's waText). */
    private void whatsapp(JSONObject m) {
        String t = m.optString("title", "Meeting"), link = linkOf(m);
        if (t.length() > 120) t = t.substring(0, 120);
        boolean live = !m.isNull("startedAt"), at = !m.isNull("startsAt");
        Date d = at ? parseIso(m.optString("startsAt")) : null;
        boolean future = !live && d != null && d.after(new Date()), reg = m.optBoolean("regRequired");
        String when = at ? fmtLong(m.optString("startsAt")) + " (" + tzName() + " time)" : "";
        String text = live ? "🔴 *We’ve started:* " + t + "\n\n👉 *ENTER NOW:* " + link
            : future && reg ? "📅 *" + t + "*\n" + when + "\n\n👉 *REGISTER NOW:* " + link
            : future ? "📅 *" + t + "*\n" + when + "\n\n👉 *JOIN HERE* when it starts: " + link
            : "📞 *" + t + "*\n\n👉 *JOIN NOW:* " + link;
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://api.whatsapp.com/send?text=" + Uri.encode(text)));
        try { startActivity(i); } catch (Exception e) { toast("WhatsApp isn’t on this phone."); }
    }

    // ---------- start, schedule, join ----------
    // ---------- the website's toast: a light pill near the bottom for six seconds ----------
    private TextView toastView;
    private final Runnable toastOff = () -> { if (toastView != null) { root.removeView(toastView); toastView = null; } };
    private void toast(String s) {
        if (s == null || s.isEmpty()) return;
        toastOff.run();
        root.removeCallbacks(toastOff);
        TextView t = Look.text(this, s, 15, "mona-700", Look.BG, 22.5f, 0);
        t.setPadding(Look.dp(this, 18), Look.dp(this, 12), Look.dp(this, 18), Look.dp(this, 12));
        t.setMaxWidth(Math.min(Look.dp(this, 460), getResources().getDisplayMetrics().widthPixels - Look.dp(this, 32)));
        Look.box(this).fill(Look.FG).r(16).on(t);
        t.setElevation(Look.dp(this, 12));
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        l.bottomMargin = Look.dp(this, 22);
        root.addView(t, l);
        if (!Pops.still) {
            t.measure(View.MeasureSpec.makeMeasureSpec(getResources().getDisplayMetrics().widthPixels, View.MeasureSpec.AT_MOST), View.MeasureSpec.UNSPECIFIED);
            t.setAlpha(0f); t.setTranslationX(t.getMeasuredWidth() / 2f); t.setTranslationY(Look.dp(this, 4));
            t.animate().alpha(1f).translationX(0).translationY(0).setDuration(300).setInterpolator(Pops.EASE).start();
        }
        toastView = t;
        root.postDelayed(toastOff, 6000);
    }

    // ---------- sheets (the website's Sheet: a card that rises from the bottom) ----------
    private Runnable closeSheet;

    /** Opens a sheet with a title and a ✕, and returns the column to fill. */
    private LinearLayout sheet(String title) {
        FrameLayout screen = (FrameLayout) root.getChildAt(0);
        if (screen == null) return Ui.column(this);
        if (closeSheet != null) closeSheet.run();
        FrameLayout layer = new FrameLayout(this);
        View scrim = new View(this);
        scrim.setBackgroundColor(Look.a(0.55f, 0));
        layer.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout card = Ui.column(this);
        int p = Look.dp(this, 22);
        card.setPadding(p, p, p, p);
        card.setClipChildren(false); card.setClipToPadding(false);
        Look.box(this).fill(Look.CARD).border(Look.LINE2).r(24, 24, 0, 0).on(card);
        sv.addView(card, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        sl.topMargin = Look.dp(this, 40);
        layer.addView(sv, sl);
        LinearLayout head = Ui.row(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Look.text(this, title, 19, "hubot-700", Look.FG, 28.5f, -0.38f), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView x = Look.text(this, "✕", 11, "mona-400", Look.FG, 21, 0);
        x.setGravity(Gravity.CENTER);
        x.setContentDescription("Close");
        Look.box(this).fill(Look.CARD).border(Look.LINE).r(11).on(x);
        head.addView(x, new LinearLayout.LayoutParams(Look.dp(this, 34), Look.dp(this, 34)));
        card.addView(head, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Look.dp(this, 34)));
        View page = screen.getChildCount() > 0 ? screen.getChildAt(0) : null;
        android.graphics.Bitmap behind = Pops.blurred(screen, 6);   // the website blurs the page behind its sheets
        if (behind != null) {
            android.graphics.drawable.BitmapDrawable bd = new android.graphics.drawable.BitmapDrawable(getResources(), behind);
            bd.setFilterBitmap(true);
            layer.setBackground(bd);
        }
        closeSheet = () -> {
            screen.removeView(layer);
            closeSheet = null;
        };
        scrim.setOnClickListener(v -> { if (closeSheet != null) closeSheet.run(); });
        x.setOnClickListener(v -> { if (closeSheet != null) closeSheet.run(); });
        screen.addView(layer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return card;
    }

    @Override public void onBackPressed() {
        if (Ask.back((FrameLayout) findViewById(android.R.id.content))) return;
        if (pops.back()) return;
        if (closeSheet != null) { closeSheet.run(); return; }
        if (menuLayer != null) { closeMenu(true); return; }
        if (pops.bellOpen()) { pops.closeBell(); return; }
        super.onBackPressed();
    }

    /** .opt: a bordered row with a coloured icon square, a bold line and a dim line. */
    private View opt(String icon, int iconBg, int iconColor, int iconRing, String title, boolean pro, String text, View.OnClickListener on) {
        LinearLayout o = Ui.row(this);
        o.setGravity(Gravity.CENTER_VERTICAL);
        int p = Look.dp(this, 12);
        o.setPadding(p + Look.dp(this, 1), p + Look.dp(this, 1), p, p + Look.dp(this, 1));
        Look.box(this).border(Look.LINE).r(14).on(o);
        Look.Box ib = Look.box(this).fill(iconBg).r(12);
        if (iconRing != 0) ib.border(iconRing);
        o.addView(Look.iconBox(this, icon, 38, 20, iconColor, ib), new LinearLayout.LayoutParams(Look.dp(this, 38), Look.dp(this, 38)));
        LinearLayout t = Ui.column(this);
        LinearLayout tr = Ui.row(this);
        tr.setGravity(Gravity.CENTER_VERTICAL);
        tr.addView(Look.text(this, title, 15, "mona-700", Look.FG, 23, 0));
        if (pro) {
            TextView b = Look.text(this, "PRO", 11, "mona-850", 0xff2a1f00, 16.5f, 0.66f);
            b.setPadding(Look.dp(this, 8), Look.dp(this, 2), Look.dp(this, 8), Look.dp(this, 2));
            b.setIncludeFontPadding(false);
            Look.box(this).fill(0xffe9c46a).r(999).on(b);
            tr.addView(b, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 8));
        }
        t.addView(tr);
        t.addView(Look.text(this, text, 12.5f, "mona-400", Look.DIM, 23, 0));   // the website's small sits in a 15px line
        o.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1) {{ leftMargin = Look.dp(MainActivity.this, 12); }});
        o.setOnClickListener(on);
        return o;
    }

    private boolean proLocked() {
        JSONObject d = home == null ? null : home.optJSONObject("dash");
        if (d == null) return false;
        JSONObject pr = d.optJSONObject("pricing"), pl = d.optJSONObject("plan");
        return pr != null && pr.optBoolean("on") && !(pl != null && (pl.optBoolean("pro") || pl.optBoolean("owner")));
    }

    /** New meeting: the website's four choices. */
    private void newMeeting() {
        LinearLayout s = sheet("New meeting");
        boolean locked = proLocked();
        add(s, opt("mic", 0xff13301a, Look.G, Look.a(0.3f, Look.G), "Start a meeting now", false, "Audio first, light on data. You can still share your screen", v -> startNow("audio")), 10);
        add(s, opt("video", Look.G, Look.INK, 0, "Start a video meeting now", locked, "Everyone can turn on their camera", v -> {
            if (locked) { closeSheet.run(); Ui.page(this, "Billing", "/#billing"); return; }
            startNow("video");
        }), 9);
        add(s, opt("door", 0xff0a0b0a, Look.G, Look.a(0.35f, Look.G), "Open my room", false, "Your own link that never changes", v -> { closeSheet.run(); openRoom(); }), 9);
        add(s, opt("cal", 0xff1d4426, 0xffc9f2a8, 0, "Schedule a meeting", false, "Pick a time, share the invite", v -> { closeSheet.run(); tab = "meetings"; showMain(); schedule(); }), 9);
    }

    private void startNow(String mode) {
        if (closeSheet != null) closeSheet.run();
        String title = (first(myName()).isEmpty() ? "My" : first(myName())) + "’s " + ("audio".equals(mode) ? "call" : "meeting");
        run(body("action", "create").put2("mode", mode).put2("kind", "instant").put2("title", title), "/api/meet/mine",
            r -> { CallScreen.open(this, Api.BASE + "/" + r.optString("code")); refresh(); });
    }

    // ---------- Schedule a meeting (the website's form, field for field) ----------
    private static final String[] TOPICS = { "Design", "Tech and coding", "Business", "Marketing", "Careers", "Finance", "Writing", "Languages", "Music and arts", "Health and fitness", "Faith", "School and exams", "Other" };
    private static final int[] LENGTHS = { 15, 30, 45, 60, 90, 120, 180 };
    private static String lengthName(int m) { return m < 60 ? m + " minutes" : m == 60 ? "1 hour" : (m % 60 == 0 ? String.valueOf(m / 60) : String.valueOf(m / 60f)) + " hours"; }

    /** What the form holds while it's open. */
    private static final class Plan {
        JSONObject edit;
        EditText title, slug, price, question;
        final Calendar when = Calendar.getInstance();
        int minutes = 60, keep = 30;
        String kind = "meeting", mode = "audio", speakers = "everyone", topic = "", phone = "required", email = "optional";
        boolean reg, certs, priv, membersOnly, listed, formOn, org, saving;
    }

    private JSONObject pricing() { JSONObject d = home == null ? null : home.optJSONObject("dash"); return d == null ? null : d.optJSONObject("pricing"); }

    /** .in: the website's input box. */
    private EditText inBox(String hint, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(type);
        e.setTypeface(Look.font(this, "mona-400"));
        e.setTextSize(15);
        e.setTextColor(Look.FG); e.setHintTextColor(Look.FAINT);
        e.setSingleLine(true);
        e.setPadding(Look.dp(this, 15), 0, Look.dp(this, 15), 0);
        e.setMinHeight(Look.dp(this, 47));
        if (android.os.Build.VERSION.SDK_INT >= 29) e.setTextCursorDrawable(cursor());
        Runnable look = () -> Look.box(this).fill(Look.CARD2).border(e.hasFocus() ? Look.G : Look.LINE2).r(14).on(e);
        look.run();
        e.setOnFocusChangeListener((v, f) -> look.run());
        return e;
    }

    private android.graphics.drawable.Drawable cursor() {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(Look.FG); g.setSize(Look.dp(this, 2), Look.dp(this, 20));
        return g;
    }

    /** A box that looks like .in and opens a picker (date, time, a list), with the browser's little icon on the right. */
    private View pickBox(String text, String icon, int heightDp, View.OnClickListener on) {
        LinearLayout r = Ui.row(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(Look.dp(this, 16), 0, Look.dp(this, 14), 0);
        Look.box(this).fill(Look.CARD2).border(Look.LINE2).r(14).on(r);
        r.addView(Look.text(this, text, 15, "mona-400", Look.FG, 22.5f, 0), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        View ic = Look.iconBox(this, icon, 20, "chev".equals(icon) ? 18 : 17, Look.FG, null);
        r.addView(ic, new LinearLayout.LayoutParams(Look.dp(this, 20), Look.dp(this, 20)));
        r.setMinimumHeight(Look.dp(this, heightDp));
        r.setOnClickListener(on);
        return r;
    }

    /** .fld: a label, the box, and a faint hint under it. */
    private View fld(String label, View box, String hint) {
        LinearLayout f = Ui.column(this);
        f.addView(Look.text(this, label, 13, "mona-750", Look.DIM, 19.5f, 0));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.topMargin = Look.dp(this, 6);
        if (box.getParent() != null) ((ViewGroup) box.getParent()).removeView(box);
        f.addView(box, bl);
        if (hint != null) add(f, Look.text(this, hint, 12.5f, "mona-400", Look.FAINT, 18.75f, 0), 6);
        return f;
    }

    /** .seg: equal pills in a rounded tray; the chosen one is light on dark. */
    private View seg(String[] labels, String[] keys, String on, boolean[] pro, java.util.function.Consumer<String> pick) {
        LinearLayout s = Ui.row(this);
        int p = Look.dp(this, 4);
        s.setPadding(p + Look.dp(this, 1), p + Look.dp(this, 1), p + Look.dp(this, 1), p + Look.dp(this, 1));
        Look.box(this).fill(Look.CARD2).border(Look.LINE).r(18).on(s);
        for (int i = 0; i < labels.length; i++) {
            String k = keys[i];
            boolean sel = k.equals(on);
            LinearLayout b = Ui.row(this);
            b.setGravity(Gravity.CENTER);
            b.setPadding(Look.dp(this, 6), Look.dp(this, 9), Look.dp(this, 6), Look.dp(this, 9));
            b.setMinimumHeight(Look.dp(this, 38));
            if (sel) Look.box(this).fill(Look.FG).r(999).on(b);
            TextView t = Look.text(this, labels[i], 14, "mona-700", sel ? Look.BG : Look.DIM, 16.8f, 0);
            t.setGravity(Gravity.CENTER);
            b.addView(t);
            if (pro != null && pro[i]) b.addView(proBadge(), lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 8));
            b.setOnClickListener(v -> pick.accept(k));
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            if (i > 0) l.leftMargin = Look.dp(this, 6);
            s.addView(b, l);
        }
        return s;
    }

    private TextView proBadge() {
        TextView b = Look.text(this, "PRO", 11, "mona-850", 0xff2a1f00, 16.5f, 0.66f);
        b.setPadding(Look.dp(this, 8), Look.dp(this, 2), Look.dp(this, 8), Look.dp(this, 2));
        b.setIncludeFontPadding(false);
        Look.box(this).fill(0xffe9c46a).r(999).on(b);
        return b;
    }

    /** A checkbox drawn like Chrome's (dark grey box, green when ticked). */
    private View tick(boolean on, int sizeDp) {
        View v = new View(this) {
            @Override protected void onDraw(android.graphics.Canvas c) {
                float d = getResources().getDisplayMetrics().density, w = getWidth(), r = 2 * d;
                android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                if (on) {
                    p.setColor(Look.G); c.drawRoundRect(0, 0, w, w, r, r, p);
                    p.setStyle(android.graphics.Paint.Style.STROKE); p.setStrokeWidth(2 * d); p.setStrokeCap(android.graphics.Paint.Cap.ROUND); p.setStrokeJoin(android.graphics.Paint.Join.ROUND); p.setColor(Look.INK);
                    android.graphics.Path k = new android.graphics.Path(); k.moveTo(w * .22f, w * .52f); k.lineTo(w * .42f, w * .72f); k.lineTo(w * .78f, w * .3f); c.drawPath(k, p);
                } else {
                    p.setColor(Look.light ? 0xffffffff : 0xff3b3b3b); c.drawRoundRect(0, 0, w, w, r, r, p);
                    p.setStyle(android.graphics.Paint.Style.STROKE); p.setStrokeWidth(d); p.setColor(Look.light ? 0xff767676 : 0xff858585);
                    c.drawRoundRect(d / 2, d / 2, w - d / 2, w - d / 2, r, r, p);
                }
            }
        };
        v.setWillNotDraw(false);
        v.setMinimumWidth(Look.dp(this, sizeDp)); v.setMinimumHeight(Look.dp(this, sizeDp));
        return v;
    }

    /** .check: a box and the sentence beside it. */
    private View check(boolean on, CharSequence text, Runnable flip) {
        LinearLayout r = Ui.row(this);
        r.setGravity(Gravity.TOP);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(Look.dp(this, 18), Look.dp(this, 18));
        tl.topMargin = Look.dp(this, 3); tl.leftMargin = Look.dp(this, 4);
        r.addView(tick(on, 18), tl);
        r.addView(Look.text(this, text, 14, "mona-400", Look.DIM, 21, 0), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1) {{ leftMargin = Look.dp(MainActivity.this, 13); }});
        r.setOnClickListener(v -> flip.run());
        return r;
    }

    /** .lockline: a struck-through feature with PRO and Unlock; opens Billing. */
    private View lockLine(String what) {
        LinearLayout r = Ui.row(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.addView(Look.iconBox(this, "lock", 16, 16, 0xffc9a44a, null), new LinearLayout.LayoutParams(Look.dp(this, 16), Look.dp(this, 16)));
        android.text.SpannableString s = new android.text.SpannableString(what);
        s.setSpan(new android.text.style.StrikethroughSpan(), 0, what.length(), 0);
        TextView t = Look.text(this, s, 14, "mona-400", Look.FG, 21, 0);
        t.setAlpha(0.9f);
        r.addView(t, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 8));
        r.addView(proBadge(), lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 4));
        android.text.SpannableString u = new android.text.SpannableString("Unlock");
        u.setSpan(new android.text.style.UnderlineSpan(), 0, 6, 0);
        r.addView(Look.text(this, u, 14, "mona-400", Look.FG, 21, 0), lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 4));
        r.setOnClickListener(v -> { if (closeSheet != null) closeSheet.run(); Ui.page(this, "Billing and Pro", "/#billing"); });
        return r;
    }

    private void askPro(String feature) {
        JSONObject pr = pricing(), p = pr == null ? null : pr.optJSONObject("prices");
        String month = "₦" + String.format(Locale.US, "%,d", p == null ? 0 : p.optInt("month")), one = "₦" + String.format(Locale.US, "%,d", p == null ? 0 : p.optInt("meeting"));
        Ask.show(this, (FrameLayout) findViewById(android.R.id.content), feature + " is a Pro feature. Go Pro for " + month + " a month, or get Pro for one meeting for " + one + ". Open Billing now?", "OK",
            () -> { if (closeSheet != null) closeSheet.run(); Ui.page(this, "Billing and Pro", "/#billing"); }, null);
    }

    private static String kobo(long k) { return "₦" + (k % 100 != 0 ? String.format(Locale.US, "%,.2f", k / 100.0) : String.format(Locale.US, "%,d", k / 100)); }

    /** Opens the form; m = a meeting to change, or null for a new one. */
    private void schedule() { schedule(null); }
    private void schedule(JSONObject m) {
        Plan s = new Plan();
        s.edit = m;
        s.title = inBox("Team catch-up", android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        s.title.setFilters(new android.text.InputFilter[] { new android.text.InputFilter.LengthFilter(80) });
        s.slug = inBox("your-link", android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        s.slug.setFilters(new android.text.InputFilter[] { new android.text.InputFilter.LengthFilter(30), (src, a, b, d, x, y) -> { String t = src.subSequence(a, b).toString().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9-]", ""); return t.equals(src.subSequence(a, b).toString()) ? null : t; } });
        s.price = inBox("Free", android.text.InputType.TYPE_CLASS_NUMBER);
        s.question = inBox("e.g. What would you like to learn?", android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        s.question.setFilters(new android.text.InputFilter[] { new android.text.InputFilter.LengthFilter(160) });
        Date at = m != null && !m.isNull("startsAt") ? parseIso(m.optString("startsAt")) : null;
        if (at != null) s.when.setTime(at);
        else { s.when.setTimeInMillis(System.currentTimeMillis() + 90 * 60000L); s.when.set(Calendar.MINUTE, s.when.get(Calendar.MINUTE) < 30 ? 30 : 60); s.when.set(Calendar.SECOND, 0); s.when.set(Calendar.MILLISECOND, 0); }
        if (m != null) {
            s.title.setText(m.optString("title", ""));
            s.minutes = m.optInt("minutes", 60) > 0 ? m.optInt("minutes", 60) : 60;
            s.speakers = m.optString("speakers", "everyone");
            String k = m.optString("kind", "meeting"); s.kind = k.isEmpty() || "instant".equals(k) || "null".equals(k) ? "meeting" : k;
            s.reg = m.optBoolean("regRequired"); s.membersOnly = m.optBoolean("membersOnly"); s.listed = m.optBoolean("listed");
            s.topic = m.isNull("topic") ? "" : m.optString("topic", "");
            if (!m.isNull("slug")) s.slug.setText(m.optString("slug", ""));
            if (m.optInt("price") > 0) s.price.setText(String.valueOf(m.optInt("price")));
            JSONObject f = m.optJSONObject("form");
            if (f != null) { s.formOn = true; s.phone = f.optString("phone", "required"); s.email = f.optString("email", "optional"); s.org = f.optBoolean("org"); s.question.setText(f.optString("question", "")); s.keep = f.has("keep") && !f.isNull("keep") ? f.optInt("keep") : 30; }
        }
        LinearLayout card = sheet(m != null ? "Change the meeting" : "Schedule a meeting");
        drawPlan(card, s);
    }

    private void drawPlan(LinearLayout card, Plan s) {
        while (card.getChildCount() > 1) card.removeViewAt(1);
        boolean locked = proLocked();
        JSONObject me = home == null ? null : home.optJSONObject("me"), pr = pricing();
        boolean membersOn = me != null && me.optBoolean("membersOn"), priceOn = pr != null && pr.optBoolean("on");
        Runnable again = () -> drawPlan(card, s);
        LinearLayout col = Ui.column(this);
        col.setClipChildren(false); col.setClipToPadding(false);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.topMargin = Look.dp(this, 10);
        card.addView(col, cl);
        java.util.function.Consumer<View> put = v -> add(col, v, col.getChildCount() == 0 ? 0 : 12);

        put.accept(fld("Name", s.title, null));
        put.accept(fld("Date", pickBox(new SimpleDateFormat(pattern("MMddyyyy"), Locale.getDefault()).format(s.when.getTime()), "cal", 49,
            v -> new DatePickerDialog(this, (dp, y, mo, d) -> { s.when.set(y, mo, d); again.run(); }, s.when.get(Calendar.YEAR), s.when.get(Calendar.MONTH), s.when.get(Calendar.DAY_OF_MONTH)).show()), null));
        put.accept(fld("Time (" + tzName() + ")", pickBox(new SimpleDateFormat(android.text.format.DateFormat.is24HourFormat(this) ? "HH:mm" : "hh:mm a", Locale.getDefault()).format(s.when.getTime()), "clock", 49,
            v -> new TimePickerDialog(this, (tp, hh, mm) -> { s.when.set(Calendar.HOUR_OF_DAY, hh); s.when.set(Calendar.MINUTE, mm); again.run(); }, s.when.get(Calendar.HOUR_OF_DAY), s.when.get(Calendar.MINUTE), android.text.format.DateFormat.is24HourFormat(this)).show()), null));
        put.accept(fld("Length", pickBox(lengthName(s.minutes), "chev", 47, v -> {
            String[] names = new String[LENGTHS.length]; for (int i = 0; i < LENGTHS.length; i++) names[i] = lengthName(LENGTHS[i]);
            new AlertDialog.Builder(this).setItems(names, (d, i) -> { s.minutes = LENGTHS[i]; again.run(); }).show();
        }), null));

        LinearLayout type = Ui.column(this);
        type.addView(Look.text(this, "Type", 13, "mona-750", Look.DIM, 19.5f, 0));
        boolean webinarShut = locked && (s.edit == null || !"webinar".equals(s.edit.optString("kind")));
        add(type, seg(new String[] { "Meeting", "One-on-one", "Webinar" + (locked ? " · Pro" : "") }, new String[] { "meeting", "one", "webinar" }, s.kind, null, k -> {
            if ("webinar".equals(k) && webinarShut) return;
            s.kind = k; if ("webinar".equals(k)) { s.speakers = "invited"; s.reg = true; } again.run();
        }), 6);
        add(type, Look.text(this, "webinar".equals(s.kind) ? "You and the people you invite speak; everyone else watches, chats and raises a hand. People register first." : "one".equals(s.kind) ? "Just you and one other person." : "Everyone can take part.", 12.5f, "mona-400", Look.FAINT, 18.75f, 0), 6);
        if (locked) add(type, lockLine("Webinars"), 6);
        put.accept(type);

        put.accept(check(s.reg, "People register first. Each person gets their own entry code on screen when they register, good for the whole meeting (one person at a time), and can add it to their calendar.", () -> { s.reg = !s.reg; again.run(); }));

        LinearLayout slug = Ui.row(this);
        slug.setGravity(Gravity.CENTER_VERTICAL);
        Look.box(this).fill(Look.CARD2).border(Look.LINE).r(14).on(slug);
        TextView host = Look.text(this, Api.BASE.replaceFirst("^https?://", "") + "/", 14, "mona-400", 0xff8a8a8a, 21, 0);
        host.setSingleLine(true); host.setEllipsize(android.text.TextUtils.TruncateAt.END);
        host.setPadding(Look.dp(this, 12), 0, Look.dp(this, 4), 0);
        slug.addView(host);
        if (s.slug.getParent() != null) ((ViewGroup) s.slug.getParent()).removeView(s.slug);
        s.slug.setBackground(null);
        s.slug.setOnFocusChangeListener(null);
        s.slug.setPadding(Look.dp(this, 2), 0, Look.dp(this, 14), 0);
        s.slug.setEnabled(!(locked && !(s.edit != null && !s.edit.isNull("slug") && !s.edit.optString("slug").isEmpty())));
        slug.addView(s.slug, new LinearLayout.LayoutParams(0, Look.dp(this, 46), 1));
        put.accept(fld("Branded link (optional)", slug, locked ? null : "Letters, numbers and dashes, like design-class-3."));
        if (locked) put.accept(lockLine("Branded links"));

        if (s.edit == null) put.accept(seg(new String[] { "Audio first", "Video meeting" }, new String[] { "audio", "video" }, s.mode, new boolean[] { false, locked }, k -> {
            if ("video".equals(k) && locked) { askPro("Video meetings"); return; }
            s.mode = k; again.run();
        }));
        put.accept(seg(new String[] { "Everyone can speak", "Only people I let speak" }, new String[] { "everyone", "invited" }, s.speakers, null, k -> { s.speakers = k; again.run(); }));
        if (s.edit == null) {
            put.accept(check(s.certs, "Certificates: everyone who stays at least half the meeting gets one, with its own code anyone can check" + (priceOn ? " (Pro)" : "") + ". Set a price and the design in Earn.", () -> {
                if (!s.certs && locked) { askPro("Certificates"); return; }
                s.certs = !s.certs; again.run();
            }));
            put.accept(check(s.priv, "End-to-end encrypted: only people in the meeting can see and hear it, not even our servers.", () -> { s.priv = !s.priv; again.run(); }));
        }
        if (membersOn) put.accept(check(s.membersOnly, "Members only: only members of your community can join. It counts towards your monthly promise.", () -> { s.membersOnly = !s.membersOnly; again.run(); }));
        boolean isLocked = s.edit != null ? s.edit.optBoolean("locked") : s.priv;
        if (!isLocked && !s.membersOnly) {
            put.accept(check(s.listed, "List publicly on Community: anyone can find this meeting by its title, your name or its topic, and register or join.", () -> { s.listed = !s.listed; again.run(); }));
            if (s.listed) put.accept(fld("Topic", pickBox(s.topic.isEmpty() ? "Choose a topic" : s.topic, "chev", 47, v -> new AlertDialog.Builder(this).setItems(TOPICS, (d, i) -> { s.topic = TOPICS[i]; again.run(); }).show()), null));
        }
        put.accept(formSettings(s, again));
        if (priceOn && !s.membersOnly) {
            long naira = 0; try { naira = Long.parseLong(s.price.getText().toString().trim()); } catch (Exception ignored) { }
            put.accept(fld("Ticket price (₦, empty = free)", s.price, naira >= 100 ? null : "People pay before they join. Add your bank in Earn first."));
            if (naira >= 100) {
                long price = naira * 100, olex = price * 5 / 100, fee = Math.min((long) Math.ceil(price * 150 / 10000.0) + (price >= 250000 ? 10000 : 0), 200000);
                LinearLayout fees = Ui.column(this);
                fees.setPadding(Look.dp(this, 13), Look.dp(this, 11), Look.dp(this, 13), Look.dp(this, 11));
                Look.box(this).fill(Look.CARD2).border(Look.LINE).r(16).on(fees);
                String[][] rows = { { "Ticket", kobo(price) }, { "Paystack’s fee (you pay it)", "− " + kobo(fee) }, { "Olexweb (5%)", "− " + kobo(olex) }, { "You get, per ticket", kobo(price - olex - fee) } };
                for (int i = 0; i < rows.length; i++) {
                    boolean t = i == 3;
                    LinearLayout r = Ui.row(this);
                    r.addView(Look.text(this, rows[i][0], 13, t ? "mona-850" : "mona-400", t ? Look.FG : Look.DIM, 19.5f, 0), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                    r.addView(Look.text(this, rows[i][1], 13, t ? "mona-850" : "mona-700", Look.FG, 19.5f, 0));
                    if (t) { View sep = new View(this); sep.setBackgroundColor(Look.LINE2); add(fees, sep, 7); sep.getLayoutParams().height = Look.dp(this, 1); r.setPadding(0, Look.dp(this, 8), 0, 0); fees.addView(r); }
                    else add(fees, r, i == 0 ? 0 : 7);
                }
                put.accept(fees);
            }
        }
        s.price.addTextChangedListener(new android.text.TextWatcher() {
            boolean big = priceNow(s) >= 100;
            public void beforeTextChanged(CharSequence a, int b, int c, int d) { }
            public void onTextChanged(CharSequence a, int b, int c, int d) { }
            public void afterTextChanged(android.text.Editable e) { if ((priceNow(s) >= 100) != big) { s.price.removeTextChangedListener(this); card.post(() -> { drawPlan(card, s); s.price.requestFocus(); s.price.setSelection(s.price.getText().length()); }); } }
        });

        LinearLayout btns = Ui.row(this);
        btns.setClipChildren(false); btns.setClipToPadding(false);
        TextView go = Look.text(this, s.saving ? "Saving…" : s.edit != null ? "Save" : "Schedule", 15, "mona-750", Look.INK, 22.5f, 0);
        go.setGravity(Gravity.CENTER);
        go.setPadding(Look.dp(this, 21), 0, Look.dp(this, 21), 0);
        Look.box(this).fill(Look.G).border(Look.G).r(999).on(go); go.setTag(Pops.R_BTN, Boolean.TRUE);
        go.setOnClickListener(v -> savePlan(card, s));
        btns.addView(Look.glow(go, Look.a(0.3f, Look.G), 8, 24, 999), Look.glowLp(this, ViewGroup.LayoutParams.WRAP_CONTENT, Look.dp(this, 49), 0, 24));
        TextView no = Look.text(this, "Cancel", 15, "mona-750", Look.DIM, 22.5f, 0);
        no.setGravity(Gravity.CENTER);
        no.setPadding(Look.dp(this, 21), 0, Look.dp(this, 21), 0);
        no.setOnClickListener(v -> { if (closeSheet != null) closeSheet.run(); });
        LinearLayout.LayoutParams nl = Look.glowLp(this, ViewGroup.LayoutParams.WRAP_CONTENT, Look.dp(this, 49), 0, 24);
        nl.leftMargin += Look.dp(this, 8);
        btns.addView(Look.glow(no, 0, 8, 24, 999), nl);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.topMargin = Look.dp(this, 12);
        col.addView(btns, bl);
    }

    private static long priceNow(Plan s) { try { return Long.parseLong(s.price.getText().toString().trim()); } catch (Exception e) { return 0; } }

    /** "Ask people for details when they join" and its settings (the website's FormSettings). */
    private View formSettings(Plan s, Runnable again) {
        LinearLayout g = Ui.column(this);
        g.setPadding(0, Look.dp(this, 4), 0, Look.dp(this, 14));
        LinearLayout on = Ui.row(this);
        on.setGravity(Gravity.TOP);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(Look.dp(this, 17), Look.dp(this, 17));
        tl.topMargin = Look.dp(this, 3); tl.leftMargin = Look.dp(this, 4);
        on.addView(tick(s.formOn, 17), tl);
        LinearLayout words = Ui.column(this);
        words.addView(Look.text(this, "Ask people for details when they join", 15, "mona-700", Look.FG, 22.5f, 0));
        words.addView(Look.text(this, "You get an attendance list after the meeting. Most meetings don’t need this.", 13, "mona-400", Look.DIM, 19.5f, 0));
        on.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1) {{ leftMargin = Look.dp(MainActivity.this, 13); }});
        on.setOnClickListener(v -> { s.formOn = !s.formOn; again.run(); });
        g.addView(on);
        if (!s.formOn) return g;
        LinearLayout b = Ui.column(this);
        b.setPadding(Look.dp(this, 15), Look.dp(this, 13), Look.dp(this, 15), Look.dp(this, 13));
        Look.box(this).border(Look.LINE).r(14).on(b);
        LinearLayout name = Ui.row(this);
        name.addView(Look.text(this, "Name", 14, "mona-600", Look.FG, 21, 0), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        name.addView(Look.text(this, "Always asked", 14, "mona-400", Look.DIM, 21, 0));
        b.addView(name);
        add(b, level("Phone number", s.phone, v -> { s.phone = v; again.run(); }), 10);
        add(b, level("Email", s.email, v -> { s.email = v; again.run(); }), 10);
        LinearLayout org = Ui.row(this);
        org.setGravity(Gravity.CENTER_VERTICAL);
        org.addView(tick(s.org, 17), new LinearLayout.LayoutParams(Look.dp(this, 17), Look.dp(this, 17)));
        org.addView(Look.text(this, "Organisation or role (optional for them)", 14, "mona-400", Look.FG, 21, 0), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1) {{ leftMargin = Look.dp(MainActivity.this, 10); }});
        org.setOnClickListener(v -> { s.org = !s.org; again.run(); });
        add(b, org, 10);
        LinearLayout q = Ui.column(this);
        q.addView(Look.text(this, "Your own question (optional for them)", 13, "mona-600", Look.DIM, 19.5f, 0));
        if (s.question.getParent() != null) ((ViewGroup) s.question.getParent()).removeView(s.question);
        add(q, s.question, 6);
        add(b, q, 10);
        int[] keeps = { 30, 90, 365, 0 }; String[] keepNames = { "30 days", "90 days", "1 year", "Until I delete them" };
        String kn = keepNames[0]; for (int i = 0; i < keeps.length; i++) if (keeps[i] == s.keep) kn = keepNames[i];
        LinearLayout k = Ui.column(this);
        k.addView(Look.text(this, "Keep their details for", 13, "mona-600", Look.DIM, 19.5f, 0));
        add(k, pickBox(kn, "chev", 47, v -> new AlertDialog.Builder(this).setItems(keepNames, (d, i) -> { s.keep = keeps[i]; again.run(); }).show()), 6);
        add(b, k, 10);
        add(b, Look.text(this, "Only you see these details. Guests see exactly what’s asked and how long it’s kept, and they’re deleted automatically after that.", 13, "mona-400", Look.DIM, 19.5f, 0), 10);
        add(g, b, 10);
        return g;
    }

    private View level(String label, String value, java.util.function.Consumer<String> pick) {
        LinearLayout r = Ui.row(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.addView(Look.text(this, label, 14, "mona-600", Look.FG, 21, 0), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout s = Ui.row(this);
        s.setPadding(Look.dp(this, 4), Look.dp(this, 4), Look.dp(this, 4), Look.dp(this, 4));
        Look.box(this).border(Look.LINE).r(999).on(s);
        String[] keys = { "required", "optional", "off" }, names = { "Required", "Optional", "Don’t ask" };
        for (int i = 0; i < 3; i++) {
            String k = keys[i];
            boolean on = k.equals(value);
            TextView t = Look.text(this, names[i], 13, "mona-600", on ? Look.FG : Look.DIM, 19.5f, 0);
            t.setPadding(Look.dp(this, 11), Look.dp(this, 6), Look.dp(this, 11), Look.dp(this, 6));
            if (on) Look.box(this).fill(Look.a(0.16f, Look.G)).r(999).on(t);
            t.setOnClickListener(v -> pick.accept(k));
            s.addView(t, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, i == 0 ? 0 : 2));
        }
        r.addView(s);
        return r;
    }

    private void savePlan(LinearLayout card, Plan s) {
        if (s.saving) return;
        Date at = s.when.getTime();
        String title = s.title.getText().toString().trim(), slug = s.slug.getText().toString().trim().toLowerCase(Locale.ROOT);
        try {
            JSONObject form = new JSONObject();
            if (s.formOn) form.put("on", true).put("phone", s.phone).put("email", s.email).put("org", s.org).put("question", s.question.getText().toString()).put("keep", s.keep);
            else form.put("on", false);
            JSONObject e0 = s.edit;
            Json b = body("action", e0 != null ? "update" : "create").put2("title", title).put2("startsAt", iso(at)).put2("minutes", s.minutes).put2("speakers", s.speakers).put2("form", form);
            if (e0 != null) b.put2("code", e0.optString("code"));
            else { b.put2("mode", s.mode).put2("private", s.priv).put2("certs", s.certs).put2("followup", false).put2("kind", s.kind).put2("regRequired", s.reg); if (!slug.isEmpty()) b.put2("slug", slug); }
            s.saving = true; drawPlan(card, s);
            List<String> warn = new ArrayList<>();
            Runnable fail = () -> { s.saving = false; drawPlan(card, s); };
            Runnable create = () -> Api.call(this, "/api/meet/mine", b.o, r -> {
                String code = e0 != null ? e0.optString("code") : r.optString("code");
                JSONObject done = new JSONObject();
                try { done.put("code", code).put("title", title.isEmpty() ? "Meeting" : title).put("startsAt", iso(at)).put("minutes", s.minutes).put("link", slug.isEmpty() ? JSONObject.NULL : Api.BASE + "/" + slug); } catch (Exception ignored) { }
                afterSave(card, s, code, warn, () -> { s.saving = false; showDone(card, done, warn, e0 != null); refresh(); });
            }, (msg, st) -> { fail.run(); toast(msg); });
            if (e0 != null) {
                String k0 = e0.optString("kind", "meeting"); if (k0.isEmpty() || "instant".equals(k0) || "null".equals(k0)) k0 = "meeting";
                String s0 = e0.isNull("slug") ? "" : e0.optString("slug", "");
                if (!s.kind.equals(k0) || s.reg != e0.optBoolean("regRequired") || !slug.equals(s0))
                    Api.call(this, "/api/meet/mine", body("action", "options").put2("code", e0.optString("code")).put2("kind", s.kind).put2("regRequired", s.reg).put2("slug", slug).o, r -> create.run(), (msg, st) -> { fail.run(); toast(msg); });
                else create.run();
            } else create.run();
        } catch (Exception e) { s.saving = false; toast("Choose a date and time."); }
    }

    /** Price, members only and the Community listing go through their own calls, like the website. */
    private void afterSave(LinearLayout card, Plan s, String code, List<String> warn, Runnable then) {
        JSONObject e0 = s.edit, pr = pricing();
        List<Object[]> steps = new ArrayList<>();
        if (pr != null && pr.optBoolean("on") && !s.price.getText().toString().trim().equals(e0 != null && e0.optInt("price") > 0 ? String.valueOf(e0.optInt("price")) : ""))
            steps.add(new Object[] { "/api/meet/earn", body("action", "price").put2("code", code).put2("price", priceNow(s)) });
        if (s.membersOnly != (e0 != null && e0.optBoolean("membersOnly")))
            steps.add(new Object[] { "/api/meet/earn", body("action", "members-only").put2("code", code).put2("on", s.membersOnly) });
        String t0 = e0 == null || e0.isNull("topic") ? "" : e0.optString("topic", "");
        if (s.listed != (e0 != null && e0.optBoolean("listed")) || (s.listed && !s.topic.equals(t0)))
            steps.add(new Object[] { "/api/meet/mine", body("action", "listing").put2("code", code).put2("listed", s.listed).put2("topic", s.topic) });
        Runnable[] next = new Runnable[1];
        int[] i = { 0 };
        next[0] = () -> {
            if (i[0] >= steps.size()) { if (!warn.isEmpty()) toast(String.join(" ", warn)); then.run(); return; }
            Object[] st = steps.get(i[0]++);
            Api.call(this, (String) st[0], ((Json) st[1]).o, r -> next[0].run(), (msg, code2) -> { warn.add(msg); next[0].run(); });
        };
        next[0].run();
    }

    /** After saving: the invite, the link and the calendar buttons. */
    private void showDone(LinearLayout card, JSONObject m, List<String> warn, boolean changed) {
        while (card.getChildCount() > 1) card.removeViewAt(1);
        ((TextView) ((LinearLayout) card.getChildAt(0)).getChildAt(0)).setText(changed ? "Meeting updated" : "Meeting scheduled");
        LinearLayout col = Ui.column(this);
        col.setClipChildren(false); col.setClipToPadding(false);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.topMargin = Look.dp(this, 10);
        card.addView(col, cl);
        col.addView(Look.text(this, m.optString("title"), 15, "mona-700", Look.FG, 22.5f, 0));
        col.addView(Look.text(this, fmtLong(m.optString("startsAt")) + " (" + tzName() + " time)", 15, "mona-400", Look.FG, 22.5f, 0));
        String link = linkOf(m);
        TextView code = Look.text(this, link, 15, "mono", Look.FG, 22.5f, 0);
        code.setTypeface(android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD));
        code.setPadding(Look.dp(this, 15), Look.dp(this, 13), Look.dp(this, 15), Look.dp(this, 13));
        Look.box(this).fill(Look.CARD2).border(Look.LINE).r(14).on(code);
        add(col, code, 12);
        List<Object[]> bs = new ArrayList<>();
        bs.add(new Object[] { "Copy invite", "go", (View.OnClickListener) v -> copyInvite(m) });
        bs.add(new Object[] { "Google Calendar", "", (View.OnClickListener) v -> Ui.openOutside(this, Uri.parse(googleCal(m))) });
        bs.add(new Object[] { "Apple or Outlook", "", (View.OnClickListener) v -> Ui.openOutside(this, Uri.parse(Api.BASE + "/api/meet?calendar=1&code=" + m.optString("code"))) });
        LinearLayout row = Ui.column(this);
        row.setClipChildren(false); row.setClipToPadding(false);
        flowButtons(row, bs);
        add(col, row, 0);
        add(col, Look.text(this, "Guests can add it to their calendar from the link too, with reminders built in.", 15, "mona-400", Look.DIM, 22.5f, 0), 12);
    }

    /** .row-btns: full-size buttons that wrap onto the next line when they don't fit. */
    private void flowButtons(LinearLayout col, List<Object[]> list) {
        int avail = getResources().getDisplayMetrics().widthPixels - Look.dp(this, 44), used = 0;
        LinearLayout line = null;
        for (Object[] it : list) {
            String kind = (String) it[1];
            TextView b = Look.text(this, (String) it[0], 15, "mona-750", "go".equals(kind) ? Look.INK : Look.FG, 22.5f, 0);
            b.setGravity(Gravity.CENTER);
            b.setPadding(Look.dp(this, 21), 0, Look.dp(this, 21), 0);
            if ("go".equals(kind)) Look.box(this).fill(Look.G).border(Look.G).r(999).on(b); else Look.box(this).border(Look.LINE2).r(999).on(b);
        b.setTag(Pops.R_BTN, Boolean.TRUE);
            b.setOnClickListener((View.OnClickListener) it[2]);
            b.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
            int w = b.getMeasuredWidth() + Look.dp(this, 8);
            if (line == null || used + w > avail) {
                line = Ui.row(this);
                line.setClipChildren(false); line.setClipToPadding(false);
                LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                ll.topMargin = Look.dp(this, col.getChildCount() == 0 ? 12 : 8);
                col.addView(line, ll);
                used = 0;
            }
            LinearLayout.LayoutParams bl = Look.glowLp(this, ViewGroup.LayoutParams.WRAP_CONTENT, Look.dp(this, 49), 0, 24);
            if (used > 0) bl.leftMargin += Look.dp(this, 8);
            line.addView(Look.glow(b, "go".equals(kind) ? Look.a(0.3f, Look.G) : 0, 8, 24, 999), bl);
            used += w;
        }
    }

    private static String googleCal(JSONObject m) {
        Date s = parseIso(m.optString("startsAt"));
        if (s == null) return Api.BASE;
        SimpleDateFormat z = new SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US);
        z.setTimeZone(TimeZone.getTimeZone("UTC"));
        String url = Api.BASE + "/" + m.optString("code");
        long end = s.getTime() + (m.optInt("minutes", 60) > 0 ? m.optInt("minutes", 60) : 60) * 60000L;
        return "https://calendar.google.com/calendar/render?action=TEMPLATE&text=" + Uri.encode(m.optString("title")) + "&dates=" + z.format(s) + "/" + z.format(new Date(end))
            + "&details=" + Uri.encode("Join the meeting: " + url) + "&location=" + Uri.encode(url);
    }

    /** Join with a code: a sheet in the website's style (a field, then Join and Cancel). */
    private void askCode() {
        if (!(root.getChildAt(0) instanceof FrameLayout)) {
            EditText e = Ui.field(this, "abc-defg-hjk or a meeting link", Ui.PLAIN);
            new AlertDialog.Builder(this).setTitle("Join a meeting").setView(pad(e)).setPositiveButton("Join", (d, w) -> joinCode(e.getText().toString())).setNegativeButton("Cancel", null).show();
            return;
        }
        LinearLayout s = sheet("Join a meeting");
        EditText e = inBox("abc-defg-hjk or a meeting link", android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        e.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_GO);
        e.setOnEditorActionListener((v, id, ev) -> { joinCode(e.getText().toString()); return true; });
        add(s, fld("Meeting code or link", e, "Got a code or link from someone? Type it here to join."), 10);
        List<Object[]> bs = new ArrayList<>();
        bs.add(new Object[] { "Join", "go", (View.OnClickListener) v -> joinCode(e.getText().toString()) });
        LinearLayout row = Ui.column(this);
        row.setClipChildren(false); row.setClipToPadding(false);
        flowButtons(row, bs);
        LinearLayout line = (LinearLayout) row.getChildAt(0);
        TextView no = Look.text(this, "Cancel", 15, "mona-750", Look.DIM, 22.5f, 0);
        no.setGravity(Gravity.CENTER);
        no.setPadding(Look.dp(this, 21), 0, Look.dp(this, 21), 0);
        no.setOnClickListener(v -> { if (closeSheet != null) closeSheet.run(); });
        LinearLayout.LayoutParams nl = Look.glowLp(this, ViewGroup.LayoutParams.WRAP_CONTENT, Look.dp(this, 49), 0, 24);
        nl.leftMargin += Look.dp(this, 8);
        line.addView(Look.glow(no, 0, 8, 24, 999), nl);
        add(s, row, 0);
        e.requestFocus();
    }

    private void joinCode(String text) {
        String url = meetingUrl(text.trim());
        if (url == null) { toast("That doesn’t look like a meeting code or link."); return; }
        if (closeSheet != null) closeSheet.run();
        CallScreen.open(this, url);
    }

    /** A typed code (with or without dashes) or a meet.olexweb.com link → the meeting's address. */
    static String meetingUrl(String s) {
        if (s == null) return null;
        s = s.trim();
        Uri u = Uri.parse(s);
        if (("https".equals(u.getScheme()) || "http".equals(u.getScheme())) && Api.HOST.equals(u.getHost())) {
            String path = String.valueOf(u.getPath());
            return path.length() > 1 ? Api.BASE + path : null;
        }
        Matcher m = CODE.matcher(s.toLowerCase(Locale.ROOT).replace(" ", ""));
        if (m.matches()) return Api.BASE + "/" + m.group(1) + "-" + m.group(2) + "-" + m.group(3);
        return null;
    }

    // ================= helpers =================
    /** Sends a change to Meet, with a "please wait" while it goes and the reason shown if it is refused. */
    private void run(Json b, String path, Api.Done done) {
        if (busy) return;
        busy = true;                                                     // like the website: the buttons wait, then a toast says how it went
        Api.call(this, path, b.o, r -> { busy = false; done.ok(r); },
            (m, s) -> {
                busy = false;
                if (s == 401 && Api.signedIn(this) && !path.equals("/api/meet/email")) { Api.forget(this); showSignIn(); return; }
                toast(m);
            });
    }

    private void confirm(String q, String yes, Runnable then) {
        Ask.show(this, (FrameLayout) findViewById(android.R.id.content), q, "OK", then, null);                             // the website's question, in a window drawn like the website's
    }

    private View pad(View v) {
        FrameLayout f = new FrameLayout(this);
        int p = Ui.dp(this, 20);
        f.setPadding(p, Ui.dp(this, 8), p, 0);
        f.addView(v);
        return f;
    }

    // ---------- for the pop-ups ----------
    FrameLayout rootView() { return root; }
    JSONObject homeData() { return home; }
    void say(String s) { toast(s); }
    void goPage(String id) { go(id); }
    /** Sends something to Meet when the answer doesn't matter (seen, read, came back). */
    void post(String path, JSONObject b) { Api.call(this, path, b, r -> { }, (m, s) -> { }); }
    /** A notice's link: a meeting opens the call; a part of the app opens there; other Meet pages open signed in. */
    void openLink(String link) {
        Uri u = Uri.parse(link.startsWith("http") ? link : Api.BASE + (link.startsWith("/") ? "" : "/") + link);
        if (!Api.HOST.equals(u.getHost()) && !"olexweb.com".equals(u.getHost())) { Ui.openOutside(this, u); return; }
        String path = u.getPath() == null ? "/" : u.getPath(), frag = u.getFragment();
        Matcher m = CODE.matcher(path);
        if (m.find() && !path.contains("/h/")) { CallScreen.open(this, u.toString()); return; }
        if (("/".equals(path) || "/meet".equals(path) || path.isEmpty()) && frag != null) {
            if ("home".equals(frag) || "meetings".equals(frag)) { tab = frag; showMain(); return; }
            go(frag); return;
        }
        Ui.page(this, "Olexweb Meet", u.getPath() + (u.getQuery() == null ? "" : "?" + u.getQuery()) + (frag == null ? "" : "#" + frag));
    }

    // the website's buttons shrink a little while pressed (.btn:active)
    private View pressedBtn;
    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { Pops.pressed(pressedBtn, false); pressedBtn = Pops.btnAt(getWindow().getDecorView(), e.getRawX(), e.getRawY()); Pops.pressed(pressedBtn, true); }
        boolean r = super.dispatchTouchEvent(e);
        if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) { Pops.pressed(pressedBtn, false); pressedBtn = null; }
        return r;
    }

    private String meName;                                                // the name from sign-in, until Home arrives
    private String myName() { JSONObject me = home == null ? null : home.optJSONObject("me"); return me == null ? (meName == null ? "" : meName) : me.optString("name", ""); }
    static String first(String name) { String n = name == null ? "" : name.trim(); int i = n.indexOf(' '); return i > 0 ? n.substring(0, i) : n; }

    static JSONObject parse(String s) { try { return s == null ? null : new JSONObject(s); } catch (Exception e) { return null; } }

    static String iso(Date d) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(d);
    }
    static String nice(String iso) {
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date d = f.parse(iso);
            return new SimpleDateFormat("EEE d MMM, h:mm a", Locale.getDefault()).format(d);
        } catch (Exception e) { return ""; }
    }

    /** A small JSON body builder that doesn't make every line catch an exception. */
    static final class Json {
        final JSONObject o = new JSONObject();
        Json put2(String k, Object v) { try { o.put(k, v); } catch (Exception ignored) { } return this; }
    }
    static Json body(String k, Object v) { return new Json().put2(k, v); }
}
