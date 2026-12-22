package com.olexweb.meet;

import android.app.AlertDialog;
import android.app.Dialog;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The app's own call screen: the top bar (meeting name, encryption, people, time, recording), the controls (microphone,
 * camera, hand, reactions, chat, people, more, leave), and the chat and people sheets. The meeting itself (voices, video,
 * encryption) runs in the page underneath, which reports its state here a few times a second and does what the
 * buttons ask (window.__olexCall on the page).
 */
final class CallBars {
    private final CallScreen a;
    private final WebView web;
    final LinearLayout top, bottom;
    private final TextView title, sub, rec;
    private final TextView mic, cam, hand, chat, people;
    private JSONObject s = new JSONObject();
    private Dialog chatSheet, peopleSheet;
    private LinearLayout chatList, peopleList;
    private ScrollView chatScroll;
    private String chatSeen = "";

    CallBars(CallScreen a, WebView web) {
        this.a = a; this.web = web;
        top = Ui.row(a);
        top.setBackgroundColor(Ui.BG);
        top.setPadding(Ui.dp(a, 4), Ui.dp(a, 6), Ui.dp(a, 12), Ui.dp(a, 6));
        TextView home = Ui.text(a, "⌂", 24, Ui.TEXT, false);
        home.setGravity(Gravity.CENTER);
        home.setContentDescription("Meet home (the call carries on)");
        home.setOnClickListener(v -> a.goHome());
        top.addView(home, new LinearLayout.LayoutParams(Ui.dp(a, 48), Ui.dp(a, 48)));
        LinearLayout names = Ui.column(a);
        title = Ui.text(a, "", 17, Ui.TEXT, true); title.setSingleLine(true);
        sub = Ui.text(a, "", 13, Ui.SOFT, false); sub.setSingleLine(true);
        names.addView(title); names.addView(sub);
        names.setOnClickListener(v -> { if (s.optBoolean("safety", true)) js("security", null); });
        top.addView(names, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        rec = Ui.text(a, "● REC", 13, Ui.RED, true);
        rec.setVisibility(View.GONE);
        top.addView(rec);

        bottom = Ui.row(a);
        bottom.setBackgroundColor(Ui.CARD);
        bottom.setPadding(Ui.dp(a, 4), Ui.dp(a, 8), Ui.dp(a, 4), Ui.dp(a, 10));
        mic = control("🎤", "Mute", v -> js("mic", null));
        cam = control("📷", "Camera", v -> js(s.optBoolean("camOk") ? "cam" : "ask", null));
        hand = control("✋", "Hand", v -> js("hand", null));
        TextView react = control("😊", "React", v -> reactions());
        chat = control("💬", "Chat", v -> openChat());
        people = control("👥", "People", v -> openPeople());
        TextView more = control("⋯", "More", v -> more());
        TextView leave = control("✕", "Leave", v -> js("leave", null));
        leave.setTextColor(Ui.RED);
        for (TextView t : new TextView[] { mic, cam, hand, react, chat, people, more, leave })
            bottom.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        show(false);
    }

    private TextView control(String icon, String label, View.OnClickListener on) {
        TextView t = Ui.text(a, icon + "\n" + label, 11, Ui.TEXT, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 6));
        t.setOnClickListener(on);
        return t;
    }

    void show(boolean on) {
        top.setVisibility(on ? View.VISIBLE : View.GONE);
        bottom.setVisibility(on ? View.VISIBLE : View.GONE);
        if (!on) { dismiss(chatSheet); dismiss(peopleSheet); }
    }
    private static void dismiss(Dialog d) { try { if (d != null && d.isShowing()) d.dismiss(); } catch (Exception ignored) { } }

    /** The page's report: what to show. */
    void update(JSONObject st) {
        s = st;
        show(true);
        title.setText(st.optString("title", "Meeting"));
        paintSub();
        sub.removeCallbacks(tick); sub.postDelayed(tick, 1000);
        rec.setVisibility(st.optBoolean("recording") ? View.VISIBLE : View.GONE);
        rec.setText(st.optBoolean("recPaused") ? "❚❚ REC" : "● REC");
        boolean speak = st.optBoolean("canSpeak");
        mic.setVisibility(speak ? View.VISIBLE : View.GONE);
        mic.setText(st.optBoolean("mic") ? "🎤\nMute" : "🔇\nUnmute");
        mic.setTextColor(st.optBoolean("mic") ? Ui.TEXT : Ui.RED);
        boolean camOk = st.optBoolean("camOk"), canAsk = st.optBoolean("canAsk");
        cam.setVisibility(camOk || canAsk ? View.VISIBLE : View.GONE);
        if (camOk) cam.setText(st.optBoolean("cam") ? "📷\nCamera off" : "📷\nCamera");
        else cam.setText(st.optBoolean("asked") ? "📷\nAsked" : "📷\nAsk cam");
        hand.setTextColor(st.optBoolean("hand") ? Ui.GOLD : Ui.TEXT);
        hand.setText(st.optBoolean("hand") ? "✋\nLower" : "✋\nHand");
        int unread = st.optInt("unread", 0);
        chat.setText(unread > 0 ? "💬\nChat (" + unread + ")" : "💬\nChat");
        chat.setTextColor(unread > 0 ? Ui.GREEN : Ui.TEXT);
        int hands = 0; JSONArray ps = st.optJSONArray("people");
        if (ps != null) for (int i = 0; i < ps.length(); i++) { JSONObject p = ps.optJSONObject(i); if (p != null && !p.optBoolean("me") && p.optBoolean("hand")) hands++; }
        people.setText(hands > 0 && st.optBoolean("boss") ? "👥\n" + hands + " ✋" : "👥\nPeople");
        if (chatSheet != null && chatSheet.isShowing()) { fillChat(); js("read", null); }
        if (peopleSheet != null && peopleSheet.isShowing()) fillPeople();
    }

    // the time keeps moving even when the page has nothing new to say
    private final Runnable tick = new Runnable() { @Override public void run() { if (top.getVisibility() != View.VISIBLE) return; paintSub(); sub.postDelayed(this, 1000); } };
    private void paintSub() {
        int n = s.optInt("count", 1);
        long at = s.optLong("startedAt", System.currentTimeMillis());
        long sec = Math.max(0, (System.currentTimeMillis() - at) / 1000);
        String time = sec >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", sec / 3600, (sec / 60) % 60, sec % 60) : String.format(Locale.ROOT, "%02d:%02d", sec / 60, sec % 60);
        String lock = s.optBoolean("keyBad") ? "⚠ Check security" : s.optBoolean("secured") ? "🔒 Encrypted" : s.optBoolean("safety", true) ? "Securing…" : "🔒 Secure link";
        sub.setText(lock + "  ·  " + n + (n == 1 ? " person" : " people") + "  ·  " + time + (s.optBoolean("weak") ? "  ·  weak connection" : ""));
    }

    private void js(String action, String arg) {
        String a1 = JSONObject.quote(action), a2 = arg == null ? "null" : JSONObject.quote(arg);
        web.evaluateJavascript("window.__olexCall&&window.__olexCall(" + a1 + "," + a2 + ")", null);
    }

    private void reactions() {
        JSONArray r = s.optJSONArray("reactions");
        List<String> all = new ArrayList<>();
        if (r != null) for (int i = 0; i < r.length(); i++) all.add(r.optString(i));
        if (all.isEmpty()) return;
        new AlertDialog.Builder(a).setTitle("React").setItems(all.toArray(new String[0]), (d, i) -> js("react", all.get(i))).show();
    }

    private void more() {
        List<String> items = new ArrayList<>(); List<Runnable> acts = new ArrayList<>();
        String link = s.optString("link", "");
        if (!link.isEmpty()) { items.add("Invite people (share the link)"); acts.add(() -> Ui.share(a, s.optString("title"), link)); }
        if (s.optBoolean("canShare")) { items.add(s.optBoolean("screen") ? "■ Stop sharing your screen" : "Share your screen"); acts.add(() -> js("share", null)); }
        boolean pro = s.optBoolean("pro"), boss = s.optBoolean("boss");
        String P = pro ? "" : "  · PRO";
        if (s.optBoolean("canRec")) {
            if (s.optBoolean("myRec")) {
                items.add("■ Stop recording (saves to your phone)"); acts.add(() -> js("rec", null));
                items.add(s.optBoolean("myRecPaused") ? "● Resume recording" : "❚❚ Pause recording"); acts.add(() -> js("pause", null));
            } else { items.add("● Record this meeting"); acts.add(() -> js("rec", null)); }
            items.add(s.optBoolean("noting") ? "Stop AI notes" : "AI notes"); acts.add(() -> js("notes", null));
        }
        if (boss) {
            items.add("Poll or quiz" + P); acts.add(() -> js("poll", null));
            if (s.optBoolean("files", true)) { items.add("Share a file" + P); acts.add(() -> js("file", null)); }
            items.add((s.optBoolean("cc") ? "Live captions: on (turn off)" : "Live captions") + (s.optBoolean("cc") ? "" : P)); acts.add(() -> js("captions", null));
        }
        if (s.optBoolean("videoSwitch")) { items.add("Switch to video" + P); acts.add(() -> js("video", null)); }
        if (s.optBoolean("qa")) { items.add("Questions"); acts.add(() -> js("questions", null)); }
        items.add(s.optBoolean("saver") ? "Data saver: on (turn off)" : "Data saver (voices only, no cameras)"); acts.add(() -> js("saver", null));
        if (s.optBoolean("safety", true)) { items.add("Safety check (encryption)"); acts.add(() -> js("security", null)); }
        items.add("More tools (slides, music, breakout rooms…)"); acts.add(() -> js("tools", null));
        items.add("Back to Meet home (the call carries on)"); acts.add(a::goHome);
        new AlertDialog.Builder(a).setItems(items.toArray(new String[0]), (d, i) -> acts.get(i).run()).show();
    }

    // ---------- sheets ----------
    private Dialog sheet(String heading, LinearLayout body, View footer) {
        Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = Ui.column(a);
        box.setBackground(Ui.round(a, Ui.BG, Ui.LINE, 18));
        box.setPadding(Ui.dp(a, 16), Ui.dp(a, 14), Ui.dp(a, 16), Ui.dp(a, 14));
        LinearLayout head = Ui.row(a);
        head.addView(Ui.text(a, heading, 18, Ui.TEXT, true), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView x = Ui.text(a, "✕", 20, Ui.TEXT, false);
        x.setPadding(Ui.dp(a, 12), 0, Ui.dp(a, 4), 0);
        x.setOnClickListener(v -> d.dismiss());
        head.addView(x);
        box.addView(head);
        ScrollView sv = new ScrollView(a);
        sv.addView(body);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        sl.topMargin = Ui.dp(a, 10);
        box.addView(sv, sl);
        if (footer != null) Ui.add(box, footer, 10);
        d.setContentView(box);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawableResource(android.R.color.transparent);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, (int) (a.getResources().getDisplayMetrics().heightPixels * 0.75));
            w.setGravity(Gravity.BOTTOM);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        if (body == chatList) chatScroll = sv;
        return d;
    }

    private void openChat() {
        chatList = Ui.column(a);
        LinearLayout foot = Ui.column(a);
        LinearLayout r = Ui.row(a);
        EditText in = Ui.field(a, "Message everyone", Ui.PLAIN);
        in.setImeOptions(EditorInfo.IME_ACTION_SEND);
        TextView send = Ui.button(a, "Send", true, null);
        View.OnClickListener go = v -> { String t = in.getText().toString().trim(); if (t.isEmpty()) return; js("chat", t); in.setText(""); };
        send.setOnClickListener(go);
        in.setOnEditorActionListener((v, id, e) -> { go.onClick(v); return true; });
        r.addView(in, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.leftMargin = Ui.dp(a, 8);
        r.addView(send, bl);
        foot.addView(r);
        foot.addView(Ui.link(a, "Files and polls: open the full chat", v -> { chatSheet.dismiss(); js("panel", "chat"); }));
        chatSeen = "";
        chatSheet = sheet("Chat", chatList, foot);
        fillChat();
        js("read", null);
        chatSheet.show();
    }

    private void fillChat() {
        JSONArray m = s.optJSONArray("chat");
        String key = m == null ? "" : m.length() + ":" + (m.length() > 0 ? m.optJSONObject(m.length() - 1).optString("id") : "");
        if (key.equals(chatSeen)) return;
        chatSeen = key;
        chatList.removeAllViews();
        if (m == null || m.length() == 0) { chatList.addView(Ui.text(a, "No messages yet. Say hello.", 15, Ui.SOFT, false)); return; }
        for (int i = 0; i < m.length(); i++) {
            JSONObject o = m.optJSONObject(i); if (o == null) continue;
            boolean mine = o.optBoolean("me");
            TextView who = Ui.text(a, mine ? "You" : o.optString("name"), 12, mine ? Ui.GREEN : Ui.SOFT, true);
            TextView t = Ui.text(a, o.optString("text"), 15, Ui.TEXT, false);
            t.setTextIsSelectable(true);
            LinearLayout b = Ui.column(a);
            b.setPadding(Ui.dp(a, 12), Ui.dp(a, 8), Ui.dp(a, 12), Ui.dp(a, 8));
            b.setBackground(Ui.round(a, mine ? Ui.LINE : Ui.CARD, 0, 12));
            b.addView(who); b.addView(t);
            Ui.add(chatList, b, 8);
        }
        if (chatScroll != null) chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void openPeople() {
        peopleList = Ui.column(a);
        View foot = s.optBoolean("boss") ? Ui.button(a, "Manage people (mute, let speak, remove)", false, v -> { peopleSheet.dismiss(); js("panel", "people"); }) : null;
        peopleSheet = sheet("People", peopleList, foot);
        fillPeople();
        peopleSheet.show();
    }

    private void fillPeople() {
        peopleList.removeAllViews();
        JSONArray ps = s.optJSONArray("people");
        if (ps == null) return;
        for (int i = 0; i < ps.length(); i++) {
            JSONObject p = ps.optJSONObject(i); if (p == null) continue;
            LinearLayout r = Ui.row(a);
            r.setPadding(0, Ui.dp(a, 8), 0, Ui.dp(a, 8));
            TextView av = Ui.initial(a, p.optString("name"), 36);
            if (p.optBoolean("talk")) av.setBackground(Ui.round(a, Ui.GREEN, Ui.TEXT, 18));
            r.addView(av);
            String tag = p.optBoolean("host") ? "  Host" : p.optBoolean("co") ? "  Co-host" : "";
            TextView n = Ui.text(a, p.optString("name") + (p.optBoolean("me") ? " (you)" : "") + tag, 15, Ui.TEXT, false);
            if (!tag.isEmpty()) n.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            nl.leftMargin = Ui.dp(a, 12);
            r.addView(n, nl);
            String marks = (p.optBoolean("hand") ? "✋ " : "") + ("joining".equals(p.optString("link")) ? "connecting… " : "") + (p.optBoolean("mic") ? "🎤" : "🔇");
            r.addView(Ui.text(a, marks, 15, Ui.SOFT, false));
            peopleList.addView(r);
        }
    }
}
