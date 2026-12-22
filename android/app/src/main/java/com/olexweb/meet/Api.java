package com.olexweb.meet;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.webkit.CookieManager;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Talking to meet.olexweb.com from the app. The app keeps its own sign-in (the session token) in its private storage and
 * sends it the way a browser would (the session cookie), with the site's own address as the origin, so every Meet
 * service works the same for the app as for the website.
 */
final class Api {
    static final String HOST = "meet.olexweb.com";
    static final String BASE = "https://" + HOST;
    static final String COOKIE = "__Host-meet_sess";
    private static final ExecutorService POOL = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    interface Done { void ok(JSONObject r); }
    interface Fail { void no(String message, int status); }

    static class Refused extends Exception {
        final int status;
        Refused(String m, int s) { super(m); status = s; }
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("olexweb-meet", Context.MODE_PRIVATE); }
    static String token(Context c) { return prefs(c).getString("token", null); }
    static boolean signedIn(Context c) { return token(c) != null; }
    static void keep(Context c, String key, String value) { prefs(c).edit().putString(key, value).apply(); }
    static String kept(Context c, String key) { return prefs(c).getString(key, null); }

    // signed in: kept here, and given to the in-app web pages (calls, Earn, payments...) so they are signed in too
    static void signIn(Context c, String token) {
        prefs(c).edit().putString("token", token).apply();
        shareWithPages(c);
    }
    static void shareWithPages(Context c) {
        String t = token(c); if (t == null) return;
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setCookie(BASE, COOKIE + "=" + t + "; Path=/; Secure; HttpOnly; SameSite=Lax; Max-Age=" + (60L * 86400));
        cm.flush();
    }
    static void forget(Context c) {
        prefs(c).edit().remove("token").remove("home").remove("meetings").apply();
        CookieManager.getInstance().removeAllCookies(null);
        CookieManager.getInstance().flush();
    }

    /** GET (body null) or POST JSON, on a background thread; the answer comes back on the main thread. */
    static void call(Context c, String path, JSONObject body, Done done, Fail fail) {
        final Context app = c.getApplicationContext();
        POOL.execute(() -> {
            try {
                JSONObject r = Passwords.in(path, body) ? Passwords.send(app, body) : send(app, path, body, token(app));
                MAIN.post(() -> done.ok(r));
            } catch (Refused e) {
                if (e.status >= 500 && body != null && c instanceof android.app.Activity) { MAIN.post(() -> { complaint((android.app.Activity) c, path, e.status); fail.no("Something went wrong on our side.", e.status); }); return; }   // ours: say so, offer a complaint
                MAIN.post(() -> fail.no(e.getMessage(), e.status));
            } catch (Exception e) {
                MAIN.post(() -> fail.no("Can’t reach Olexweb Meet. Check your internet and try again.", 0));
            }
        });
    }

    /** A fault on Meet's own side: a calm message without technical details, and "Lodge a complaint", which sends only
     *  where it happened and the error code (nothing from chats or calls) to Olexweb, who hear about it at once. */
    static void complaint(android.app.Activity a, String path, int status) {
        if (a.isFinishing()) return;
        Ask.card(a, (android.widget.FrameLayout) a.findViewById(android.R.id.content), "Something went wrong on our side",
            "It isn’t anything you did. Lodge a complaint and Olexweb is told right away, so we can fix it. Only the technical details of this problem are sent, nothing from your chat or call.",
            "Lodge a complaint", () -> {
                final Context app = a.getApplicationContext();
                POOL.execute(() -> {
                    String fail;
                    try {
                        JSONObject b = new JSONObject().put("area", "Meet app: " + path).put("detail", "Server " + status + " on " + path)
                            .put("page", "app").put("agent", "Meet app " + BuildConfig.VERSION_NAME + (BuildConfig.UPDATER ? " upd" : " store") + " · Android " + android.os.Build.VERSION.RELEASE);
                        send(app, "/api/meet/complaint", b, token(app)); fail = null;
                    } catch (Refused e) { fail = e.getMessage() == null || e.getMessage().isEmpty() ? "Try again in a minute." : e.getMessage(); }
                    catch (Exception e) { fail = "Meet didn’t answer. Check your internet and try again in a minute."; }
                    final String why = fail;
                    MAIN.post(() -> {                                    // the website's own answer, in the same window
                        if (a.isFinishing()) return;
                        android.widget.FrameLayout at = (android.widget.FrameLayout) a.findViewById(android.R.id.content);
                        if (why == null) Ask.card(a, at, "Complaint sent", "Thank you. Olexweb has been told and will look into it right away.", null, null, null, null, "OK", null);
                        else Ask.card(a, at, "Your complaint didn’t send", why, null, null, null, null, "OK", null);
                    });
                });
            }, null, null, "Not now", null);
    }

    static JSONObject send(Context c, String path, JSONObject body, String t) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(BASE + path).openConnection();
        h.setConnectTimeout(15000);
        h.setReadTimeout(30000);
        h.setInstanceFollowRedirects(false);
        h.setUseCaches(false);
        h.setRequestProperty("Accept", "application/json");
        h.setRequestProperty("User-Agent", "OlexwebMeetApp/" + BuildConfig.VERSION_NAME + (BuildConfig.UPDATER ? " (Android; upd)" : " (Android; store)"));
        h.setRequestProperty("Origin", BASE);                                   // the site only accepts changes from itself
        h.setRequestProperty("x-olexweb-app", "1");
        if (t != null) h.setRequestProperty("Cookie", COOKIE + "=" + t);
        if (body != null) {
            h.setRequestMethod("POST");
            h.setDoOutput(true);
            h.setRequestProperty("Content-Type", "application/json");
            byte[] b = body.toString().getBytes("UTF-8");
            h.setFixedLengthStreamingMode(b.length);
            try (OutputStream o = h.getOutputStream()) { o.write(b); }
        }
        int code = h.getResponseCode();
        InputStream in = code >= 400 ? h.getErrorStream() : h.getInputStream();
        String text = "";
        if (in != null) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            in.close();
            text = out.toString("UTF-8");
        }
        h.disconnect();
        JSONObject r;
        try { r = new JSONObject(text); } catch (Exception e) { r = new JSONObject(); }
        if (code >= 400 || code < 200) {
            String m = r.optString("error", "");
            if (m.isEmpty()) m = code == 401 ? "Please sign in again." : "Something went wrong. Try again.";
            throw new Refused(m, code);
        }
        return r;
    }
}
