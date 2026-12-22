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

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        setContentView(root);
        if (saved != null) tab = saved.getString("tab", "home");
        if (!handle(getIntent())) start();
    }

    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); out.putString("tab", tab); }
    @Override protected void onNewIntent(Intent intent) { super.onNewIntent(intent); setIntent(intent); handle(intent); }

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
        if (home != null) showMain(); else showLoading("Opening your meetings…");
        refresh();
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
                (m, s) -> { showSignIn(); Ui.toast(this, m); });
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
        if (token == null || token.isEmpty()) { showSignIn(); Ui.toast(this, "That sign-in didn’t finish. Try again."); return; }
        Api.signIn(this, token);
        tab = "home"; home = null; meetings = null;
        showLoading("Opening your meetings…");
        refresh();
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
            home = r; Api.keep(this, "home", r.toString());
            Api.call(this, "/api/meet/mine", body("action", "list").o, m -> {
                meetings = m.optJSONArray("meetings"); morePast = m.optInt("morePast", 0);
                Api.keep(this, "meetings", m.toString());
                showMain();
            }, (msg, s) -> showMain());
            showMain();
        }, (msg, s) -> {
            if (s == 401) { Api.forget(this); showSignIn(); return; }
            if (home == null) showProblem(msg); else Ui.toast(this, msg);
        });
    }

    // ================= screens =================
    private void show(View v) { root.removeAllViews(); root.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)); }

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
        Ui.add(col, Ui.button(this, "Try again", true, v -> { showLoading("Opening your meetings…"); refresh(); }), 20);
        Ui.add(col, Ui.button(this, "Join a meeting with a code", false, v -> askCode()), 10);
        show(h[0]);
    }

    // ---------- signing in ----------
    private void showSignIn() {
        ScrollView[] h = new ScrollView[1];
        LinearLayout col = page(h);
        Ui.add(col, brand(), 24);
        TextView lead = Ui.text(this, "Voice and video meetings that keep going, even with your screen off.", 16, Ui.SOFT, false);
        Ui.add(col, lead, 8);

        LinearLayout providers = Ui.column(this);
        Ui.add(col, providers, 24);
        addProviders(providers, null);
        Api.call(this, "/api/meet/me", null, r -> addProviders(providers, r.optJSONArray("providers")), (m, s) -> { });

        Ui.add(col, Ui.text(this, "Or with your email", 14, Ui.SOFT, true), 24);
        EditText email = Ui.field(this, "Email", Ui.EMAIL);
        EditText pw = Ui.field(this, "Password", Ui.PASSWORD);
        pw.setImeOptions(EditorInfo.IME_ACTION_GO);
        Ui.add(col, email, 10);
        Ui.add(col, pw, 10);
        View.OnClickListener go = v -> {
            String e = email.getText().toString().trim(), p = pw.getText().toString();
            if (e.isEmpty() || p.isEmpty()) { Ui.toast(this, "Type your email and password."); return; }
            run(body("action", "password").put2("email", e).put2("password", p), "/api/meet/email", r -> signedIn(r.optString("token")));
        };
        pw.setOnEditorActionListener((v, id, ev) -> { go.onClick(v); return true; });
        Ui.add(col, Ui.button(this, "Sign in", true, go), 12);
        Ui.add(col, Ui.link(this, "Email me a sign-in code instead", v -> askEmailCode(email.getText().toString().trim(), "signin")), 6);
        Ui.add(col, Ui.link(this, "Forgot your password?", v -> askEmailCode(email.getText().toString().trim(), "reset")), 0);
        Ui.add(col, Ui.link(this, "New here? Create an account", v -> showSignUp()), 0);

        LinearLayout join = Ui.card(this);
        join.addView(Ui.text(this, "Joining someone’s meeting?", 16, Ui.TEXT, true));
        TextView sub = Ui.text(this, "You don’t need an account to join.", 14, Ui.SOFT, false);
        Ui.add(join, sub, 4);
        Ui.add(join, Ui.button(this, "Join with a code or link", false, v -> askCode()), 12);
        Ui.add(col, join, 24);
        Ui.add(col, footer(), 20);
        show(h[0]);
    }

    private View brand() {
        LinearLayout r = Ui.row(this);
        TextView dot = Ui.initial(this, "O", 40);
        r.addView(dot);
        TextView t = Ui.text(this, "Olexweb Meet", 26, Ui.TEXT, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.dp(this, 12);
        r.addView(t, lp);
        return r;
    }

    private View footer() {
        LinearLayout r = Ui.row(this);
        r.setGravity(Gravity.CENTER);
        TextView p = Ui.link(this, "Privacy", v -> Ui.page(this, "Privacy policy", "/privacy"));
        TextView c = Ui.link(this, "Community rules", v -> Ui.page(this, "Community rules", "/meet/legal/community"));
        p.setTextColor(Ui.SOFT); c.setTextColor(Ui.SOFT);
        r.addView(p); r.addView(Ui.text(this, "  ·  ", 14, Ui.SOFT, false)); r.addView(c);
        return r;
    }

    private void addProviders(LinearLayout box, JSONArray list) {
        box.removeAllViews();
        List<String[]> ps = new ArrayList<>();
        if (list == null) ps.add(new String[] { "google", "Google" });
        else for (int i = 0; i < list.length(); i++) { JSONObject o = list.optJSONObject(i); if (o != null) ps.add(new String[] { o.optString("id"), o.optString("name") }); }
        for (String[] p : ps) Ui.add(box, Ui.button(this, "Continue with " + p[1], true, v -> signInOutside(p[0])), box.getChildCount() == 0 ? 0 : 10);
    }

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
        } catch (Exception e) { Ui.toast(this, "Couldn’t open the browser to sign in."); }
    }
    static String b64u(byte[] b) { return Base64.encodeToString(b, Base64.NO_WRAP | Base64.NO_PADDING | Base64.URL_SAFE); }

    private void showSignUp() {
        ScrollView[] h = new ScrollView[1];
        LinearLayout col = page(h);
        Ui.add(col, Ui.link(this, "‹ Back", v -> showSignIn()), 0);
        Ui.add(col, Ui.text(this, "Create your account", 24, Ui.TEXT, true), 8);
        Ui.add(col, Ui.text(this, "We’ll email you a code to confirm it’s you.", 15, Ui.SOFT, false), 6);
        EditText name = Ui.field(this, "Your name", Ui.NAME);
        EditText email = Ui.field(this, "Email", Ui.EMAIL);
        EditText pw = Ui.field(this, "Password (8 or more characters)", Ui.PASSWORD);
        Ui.add(col, name, 20); Ui.add(col, email, 10); Ui.add(col, pw, 10);
        Ui.add(col, Ui.button(this, "Create account", true, v -> {
            String e = email.getText().toString().trim();
            run(body("action", "signup").put2("name", name.getText().toString().trim()).put2("email", e).put2("password", pw.getText().toString()), "/api/meet/email",
                r -> showCode(e, "signup", r.optString("message")));
        }), 16);
        Ui.add(col, footer(), 20);
        show(h[0]);
    }

    private void askEmailCode(String email, String purpose) {
        EditText e = Ui.field(this, "Email", Ui.EMAIL);
        e.setText(email);
        new AlertDialog.Builder(this).setTitle(purpose.equals("reset") ? "Reset your password" : "Sign in with a code")
            .setMessage("We’ll email you a 6-digit code.").setView(pad(e))
            .setPositiveButton("Send code", (d, w) -> {
                String a = e.getText().toString().trim();
                run(body("action", "code").put2("email", a).put2("purpose", purpose), "/api/meet/email", r -> showCode(a, purpose, r.optString("message")));
            }).setNegativeButton("Cancel", null).show();
    }

    private void showCode(String email, String purpose, String message) {
        ScrollView[] h = new ScrollView[1];
        LinearLayout col = page(h);
        Ui.add(col, Ui.link(this, "‹ Back", v -> showSignIn()), 0);
        Ui.add(col, Ui.text(this, "Check your email", 24, Ui.TEXT, true), 8);
        Ui.add(col, Ui.text(this, message != null && !message.isEmpty() ? message : "If " + email + " can sign in, a code is on its way.", 15, Ui.SOFT, false), 6);
        EditText code = Ui.field(this, "6-digit code", Ui.NUMBER);
        Ui.add(col, code, 20);
        EditText pw = Ui.field(this, "New password (8 or more characters)", Ui.PASSWORD);
        if (purpose.equals("reset")) Ui.add(col, pw, 10);
        Ui.add(col, Ui.button(this, purpose.equals("reset") ? "Save password and sign in" : "Confirm", true, v -> {
            Json b = body("action", "verify").put2("email", email).put2("code", code.getText().toString().trim());
            if (purpose.equals("reset")) b.put2("password", pw.getText().toString());
            run(b, "/api/meet/email", r -> signedIn(r.optString("token")));
        }), 16);
        Ui.add(col, Ui.link(this, "Send a new code", v -> run(body("action", "code").put2("email", email).put2("purpose", purpose.equals("reset") ? "reset" : "signin"), "/api/meet/email",
            r -> Ui.toast(this, "A new code is on its way."))), 6);
        show(h[0]);
    }

    // ---------- signed in: Home, Meetings, More ----------
    private void showMain() {
        if (home == null) return;
        LinearLayout frame = Ui.column(this);
        if (CallScreen.inCall) {
            TextView bar = Ui.text(this, "●  You’re in a call. Tap to go back", 15, Ui.BG, true);
            bar.setGravity(Gravity.CENTER);
            bar.setBackgroundColor(Ui.GREEN);
            bar.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
            bar.setOnClickListener(v -> CallScreen.back(this));
            frame.addView(bar);
        }
        ScrollView[] h = new ScrollView[1];
        LinearLayout col = page(h);
        if ("meetings".equals(tab)) meetingsTab(col);
        else if ("more".equals(tab)) moreTab(col);
        else homeTab(col);
        frame.addView(h[0], new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        frame.addView(tabs());
        show(frame);
    }

    private View tabs() {
        LinearLayout r = Ui.row(this);
        r.setBackgroundColor(Ui.CARD);
        String[][] all = { { "home", "Home" }, { "meetings", "Meetings" }, { "more", "More" } };
        for (String[] t : all) {
            TextView b = Ui.text(this, t[1], 15, t[0].equals(tab) ? Ui.GREEN : Ui.SOFT, true);
            b.setGravity(Gravity.CENTER);
            b.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 16));
            b.setOnClickListener(v -> { tab = t[0]; showMain(); });
            r.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        return r;
    }

    private void homeTab(LinearLayout col) {
        JSONObject me = home.optJSONObject("me"), lvl = home.optJSONObject("level"), dash = home.optJSONObject("dash");
        String name = me == null ? "" : me.optString("name", "");
        LinearLayout hi = Ui.row(this);
        hi.addView(Ui.initial(this, name, 48));
        LinearLayout who = Ui.column(this);
        who.addView(Ui.text(this, "Hi, " + first(name), 22, Ui.TEXT, true));
        if (lvl != null) who.addView(Ui.text(this, "Level " + lvl.optInt("level", 1) + " · " + lvl.optString("title", ""), 14, Ui.GOLD, true));
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        wl.leftMargin = Ui.dp(this, 12);
        hi.addView(who, wl);
        col.addView(hi);
        if (Updater.available(this)) Ui.add(col, Updater.card(this), 20);   // never during a call

        Ui.add(col, Ui.button(this, "Start a call now", true, v -> startNow()), 24);
        Ui.add(col, Ui.button(this, "Schedule a meeting", false, v -> schedule()), 10);
        Ui.add(col, Ui.button(this, "Join with a code or link", false, v -> askCode()), 10);

        JSONObject st = dash == null ? null : dash.optJSONObject("stats");
        if (st != null) {
            LinearLayout r = Ui.row(this);
            r.addView(stat(st.optInt("meetings"), "meetings"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            r.addView(stat(st.optInt("minutes"), "minutes"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            r.addView(stat(st.optInt("people"), "people met"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            Ui.add(col, r, 24);
        }
        int unread = dash == null ? 0 : dash.optInt("unread", 0);
        if (unread > 0) Ui.add(col, Ui.button(this, unread + (unread == 1 ? " new notice" : " new notices"), false, v -> Ui.page(this, "Notices", "/#home")), 16);

        List<JSONObject> soon = new ArrayList<>();
        if (meetings != null) for (int i = 0; i < meetings.length(); i++) { JSONObject m = meetings.optJSONObject(i); if (m != null && m.isNull("endedAt")) soon.add(m); }
        Ui.add(col, Ui.text(this, "Coming up", 18, Ui.TEXT, true), 28);
        if (soon.isEmpty()) Ui.add(col, Ui.text(this, meetings == null ? "Loading your meetings…" : "Nothing scheduled. Start a call or schedule one above.", 15, Ui.SOFT, false), 8);
        for (int i = 0; i < Math.min(3, soon.size()); i++) Ui.add(col, meetingRow(soon.get(i)), 10);
        if (soon.size() > 3) Ui.add(col, Ui.link(this, "See all your meetings", v -> { tab = "meetings"; showMain(); }), 6);
    }

    private View stat(int n, String label) {
        LinearLayout c = Ui.column(this);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView a = Ui.text(this, String.valueOf(n), 22, Ui.GREEN, true); a.setGravity(Gravity.CENTER);
        TextView b = Ui.text(this, label, 13, Ui.SOFT, false); b.setGravity(Gravity.CENTER);
        c.addView(a); c.addView(b);
        return c;
    }

    private void meetingsTab(LinearLayout col) {
        Ui.add(col, Ui.text(this, "Your meetings", 24, Ui.TEXT, true), 0);
        LinearLayout r = Ui.row(this);
        TextView a = Ui.button(this, "Start now", true, v -> startNow());
        TextView b = Ui.button(this, "Schedule", false, v -> schedule());
        LinearLayout.LayoutParams la = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        lb.leftMargin = Ui.dp(this, 10);
        r.addView(a, la); r.addView(b, lb);
        Ui.add(col, r, 16);
        if (meetings == null) { Ui.add(col, Ui.text(this, "Loading…", 15, Ui.SOFT, false), 20); return; }
        List<JSONObject> live = new ArrayList<>(), soon = new ArrayList<>(), past = new ArrayList<>();
        for (int i = 0; i < meetings.length(); i++) {
            JSONObject m = meetings.optJSONObject(i); if (m == null) continue;
            if (!m.isNull("endedAt")) past.add(m); else if (!m.isNull("startedAt")) live.add(m); else soon.add(m);
        }
        section(col, "Live now", live);
        section(col, "Coming up", soon);
        section(col, "Ended", past);
        if (morePast > 0) Ui.add(col, Ui.link(this, morePast + " older meetings are kept with Pro. See Pro", v -> Ui.page(this, "Billing and Pro", "/#billing")), 10);
        if (meetings.length() == 0) Ui.add(col, Ui.text(this, "No meetings yet. Start one now, or schedule one and share the link.", 15, Ui.SOFT, false), 20);
    }

    private void section(LinearLayout col, String title, List<JSONObject> list) {
        if (list.isEmpty()) return;
        Ui.add(col, Ui.text(this, title, 17, Ui.TEXT, true), 24);
        for (JSONObject m : list) Ui.add(col, meetingRow(m), 10);
    }

    private View meetingRow(JSONObject m) {
        LinearLayout c = Ui.card(this);
        boolean live = m.isNull("endedAt") && !m.isNull("startedAt"), ended = !m.isNull("endedAt");
        TextView t = Ui.text(this, m.optString("title", "Meeting"), 16, Ui.TEXT, true);
        t.setMaxLines(2);
        c.addView(t);
        String when;
        if (live) when = "● Live now";
        else if (ended) when = "Ended " + nice(m.optString("endedAt")) + (m.optInt("joins") > 0 ? " · " + m.optInt("joins") + " joined" : "");
        else if (!m.isNull("startsAt")) when = nice(m.optString("startsAt")) + (m.optInt("minutes") > 0 ? " · " + m.optInt("minutes") + " min" : "");
        else when = "Not started yet";
        TextView w = Ui.text(this, when, 14, live ? Ui.GREEN : Ui.SOFT, live);
        Ui.add(c, w, 4);
        TextView code = Ui.text(this, m.optString("code"), 13, Ui.SOFT, false);
        Ui.add(c, code, 2);
        c.setClickable(true);
        c.setOnClickListener(v -> meetingActions(m));
        return c;
    }

    private void meetingActions(JSONObject m) {
        String code = m.optString("code"), link = m.optString("link", Api.BASE + "/" + code), title = m.optString("title", "Meeting");
        boolean ended = !m.isNull("endedAt"), live = !ended && !m.isNull("startedAt"), unused = ended ? false : m.isNull("startedAt");
        List<String> items = new ArrayList<>();
        List<Runnable> acts = new ArrayList<>();
        if (!ended) { items.add(live ? "Go to the meeting" : "Start the meeting"); acts.add(() -> CallScreen.open(this, Api.BASE + "/" + code)); }
        items.add("Share the link"); acts.add(() -> Ui.share(this, title, link));
        items.add("Copy the link"); acts.add(() -> Ui.copy(this, link));
        if (ended && !m.isNull("notesAt")) { items.add("Recordings and notes"); acts.add(() -> Ui.page(this, "Recordings and notes", "/#notes")); }
        if (!ended) { items.add("Change details, price or options"); acts.add(() -> Ui.page(this, "Meetings", "/#meetings")); }
        if (live) { items.add("End it for everyone"); acts.add(() -> confirm("End this meeting for everyone?", "End it", () -> run(body("action", "end").put2("code", code), "/api/meet/mine", r -> { Ui.toast(this, "Meeting ended."); refresh(); }))); }
        if (unused) { items.add("Delete"); acts.add(() -> confirm("Delete “" + title + "”? Its link will stop working.", "Delete", () -> run(body("action", "delete").put2("code", code), "/api/meet/mine", r -> { Ui.toast(this, "Deleted."); refresh(); }))); }
        new AlertDialog.Builder(this).setTitle(title).setItems(items.toArray(new String[0]), (d, i) -> acts.get(i).run()).show();
    }

    private void moreTab(LinearLayout col) {
        JSONObject me = home.optJSONObject("me");
        String name = me == null ? "" : me.optString("name", "");
        LinearLayout hi = Ui.row(this);
        hi.addView(Ui.initial(this, name, 44));
        LinearLayout who = Ui.column(this);
        who.addView(Ui.text(this, name, 18, Ui.TEXT, true));
        if (me != null && !me.optString("handle").isEmpty()) who.addView(Ui.text(this, "@" + me.optString("handle"), 14, Ui.SOFT, false));
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        wl.leftMargin = Ui.dp(this, 12);
        hi.addView(who, wl);
        col.addView(hi);
        String[][] items = {
            { "My profile", "/#profile" }, { "My room", "/#room" }, { "Recordings and notes", "/#notes" },
            { "Earn", "/#earn" }, { "Community", "/#community" }, { "Leaderboard", "/#leaders" }, { "Mentors", "/mentors" },
            { "Billing and Pro", "/#billing" }, { "What’s new", "/#whatsnew" }, { "Settings", "/#settings" }, { "Help", "/#help" },
            { "Privacy policy", "/privacy" }, { "Community rules", "/meet/legal/community" }, { "Refunds", "/meet/legal/refunds" },
        };
        LinearLayout list = Ui.card(this);
        list.setPadding(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 4));
        for (String[] it : items) {
            TextView t = Ui.text(this, it[0], 16, Ui.TEXT, false);
            t.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 14));
            t.setOnClickListener(v -> Ui.page(this, it[0], it[1]));
            list.addView(t);
        }
        Ui.add(col, list, 20);
        Ui.add(col, Ui.button(this, "Sign out", false, v -> confirm("Sign out of Olexweb Meet on this phone?", "Sign out", this::signOut)), 20);
        TextView ver = Ui.text(this, "Olexweb Meet app " + BuildConfig.VERSION_NAME, 13, Ui.SOFT, false);
        ver.setGravity(Gravity.CENTER);
        Ui.add(col, ver, 16);
    }

    // ---------- start, schedule, join ----------
    private void startNow() {
        new AlertDialog.Builder(this).setTitle("Start a call")
            .setItems(new String[] { "Audio call", "Video meeting (Pro)" }, (d, i) -> {
                String mode = i == 0 ? "audio" : "video";
                String title = (first(myName()).isEmpty() ? "My" : first(myName()) + "’s") + (i == 0 ? " call" : " meeting");
                run(body("action", "create").put2("mode", mode).put2("kind", "instant").put2("title", title), "/api/meet/mine",
                    r -> { CallScreen.open(this, Api.BASE + "/" + r.optString("code")); refresh(); });
            }).show();
    }

    private void schedule() {
        LinearLayout box = Ui.column(this);
        int p = Ui.dp(this, 20);
        box.setPadding(p, Ui.dp(this, 8), p, 0);
        EditText title = Ui.field(this, "What’s it about?", Ui.PLAIN);
        box.addView(title);
        Calendar when = Calendar.getInstance();
        when.add(Calendar.HOUR_OF_DAY, 1); when.set(Calendar.MINUTE, 0); when.set(Calendar.SECOND, 0); when.set(Calendar.MILLISECOND, 0);
        int[] minutes = { 60 };
        TextView day = Ui.button(this, "", false, null), time = Ui.button(this, "", false, null), len = Ui.button(this, "", false, null);
        Runnable label = () -> {
            day.setText(new SimpleDateFormat("EEE d MMM yyyy", Locale.getDefault()).format(when.getTime()));
            time.setText(new SimpleDateFormat("h:mm a", Locale.getDefault()).format(when.getTime()));
            len.setText(minutes[0] + " minutes");
        };
        label.run();
        day.setOnClickListener(v -> new DatePickerDialog(this, (dp, y, mo, d) -> { when.set(y, mo, d); label.run(); }, when.get(Calendar.YEAR), when.get(Calendar.MONTH), when.get(Calendar.DAY_OF_MONTH)).show());
        time.setOnClickListener(v -> new TimePickerDialog(this, (tp, hh, mm) -> { when.set(Calendar.HOUR_OF_DAY, hh); when.set(Calendar.MINUTE, mm); label.run(); }, when.get(Calendar.HOUR_OF_DAY), when.get(Calendar.MINUTE), false).show());
        int[] opts = { 30, 45, 60, 90, 120, 180 };
        len.setOnClickListener(v -> {
            String[] names = new String[opts.length]; for (int i = 0; i < opts.length; i++) names[i] = opts[i] + " minutes";
            new AlertDialog.Builder(this).setItems(names, (d, i) -> { minutes[0] = opts[i]; label.run(); }).show();
        });
        Ui.add(box, day, 10); Ui.add(box, time, 8); Ui.add(box, len, 8);
        new AlertDialog.Builder(this).setTitle("Schedule a meeting").setView(box)
            .setPositiveButton("Schedule", (d, w) -> {
                if (when.getTimeInMillis() < System.currentTimeMillis() - 60000) { Ui.toast(this, "Pick a time that hasn’t passed."); return; }
                String t = title.getText().toString().trim();
                run(body("action", "create").put2("title", t.isEmpty() ? "Meeting" : t).put2("startsAt", iso(when.getTime())).put2("minutes", minutes[0]).put2("mode", "audio").put2("kind", "meeting"),
                    "/api/meet/mine", r -> {
                        refresh();
                        String link = r.optString("link", Api.BASE + "/" + r.optString("code"));
                        new AlertDialog.Builder(this).setTitle("Meeting scheduled").setMessage(link)
                            .setPositiveButton("Share the link", (a, b) -> Ui.share(this, t, link))
                            .setNeutralButton("Copy", (a, b) -> Ui.copy(this, link))
                            .setNegativeButton("Done", null).show();
                    });
            }).setNegativeButton("Cancel", null).show();
    }

    private void askCode() {
        EditText e = Ui.field(this, "abc-defg-hjk or a meeting link", Ui.PLAIN);
        new AlertDialog.Builder(this).setTitle("Join a meeting").setView(pad(e))
            .setPositiveButton("Join", (d, w) -> {
                String s = e.getText().toString().trim();
                String url = meetingUrl(s);
                if (url == null) { Ui.toast(this, "That doesn’t look like a meeting code or link."); return; }
                CallScreen.open(this, url);
            }).setNegativeButton("Cancel", null).show();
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
        busy = true;
        AlertDialog wait = new AlertDialog.Builder(this).setMessage("One moment…").setCancelable(false).show();
        Api.call(this, path, b.o, r -> { busy = false; wait.dismiss(); done.ok(r); },
            (m, s) -> {
                busy = false; wait.dismiss();
                if (s == 401 && Api.signedIn(this) && !path.equals("/api/meet/email")) { Api.forget(this); showSignIn(); }
                if (s == 402) { new AlertDialog.Builder(this).setTitle("Part of Pro").setMessage(m).setPositiveButton("See Pro", (d, w) -> Ui.page(this, "Billing and Pro", "/#billing")).setNegativeButton("Not now", null).show(); return; }
                new AlertDialog.Builder(this).setMessage(m).setPositiveButton("OK", null).show();
            });
    }

    private void confirm(String q, String yes, Runnable then) {
        new AlertDialog.Builder(this).setMessage(q).setPositiveButton(yes, (d, w) -> then.run()).setNegativeButton("Cancel", null).show();
    }

    private View pad(View v) {
        FrameLayout f = new FrameLayout(this);
        int p = Ui.dp(this, 20);
        f.setPadding(p, Ui.dp(this, 8), p, 0);
        f.addView(v);
        return f;
    }

    private String myName() { JSONObject me = home == null ? null : home.optJSONObject("me"); return me == null ? "" : me.optString("name", ""); }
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
