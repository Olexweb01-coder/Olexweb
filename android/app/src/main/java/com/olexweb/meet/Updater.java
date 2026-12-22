package com.olexweb.meet;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;

/**
 * Updates for the app downloaded from meet.olexweb.com (the "direct" build only; store builds have no updater).
 * Checks at most once a day, never offers or installs during a call, and only installs a file that comes from
 * meet.olexweb.com, is this same app, is newer, and is signed with the same key. Android then installs it over this
 * one, so people stay signed in.
 */
final class Updater {
    private static final String CHECK = "https://meet.olexweb.com/api/meet/android?check=1";
    private static final String APK = "https://meet.olexweb.com/app.apk";
    private static final long DAY = 24L * 60 * 60 * 1000;
    static final String FILE = "meet.apk";

    private Updater() { }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("updates", Context.MODE_PRIVATE); }
    static File file(Context c) { return new File(new File(c.getCacheDir(), "update"), FILE); }

    /** "1.0.57" → 57 */
    static int code(String version) {
        if (version == null) return 0;
        String[] p = version.trim().split("\\.");
        try { return Integer.parseInt(p[p.length - 1]); } catch (Exception e) { return 0; }
    }

    /** a newer version is known and can be offered now */
    static boolean available(Context c) {
        return BuildConfig.UPDATER && !CallScreen.inCall && prefs(c).getInt("code", 0) > BuildConfig.VERSION_CODE;
    }

    /** asks meet.olexweb.com once a day; runs found on the main thread when a newer version turns up */
    static void check(Activity a, Runnable found) {
        if (!BuildConfig.UPDATER) return;
        SharedPreferences p = prefs(a);
        if (System.currentTimeMillis() - p.getLong("at", 0) < DAY) return;
        p.edit().putLong("at", System.currentTimeMillis()).apply();
        new Thread(() -> {
            try {
                HttpURLConnection h = (HttpURLConnection) new URL(CHECK).openConnection();
                h.setConnectTimeout(10000); h.setReadTimeout(10000); h.setInstanceFollowRedirects(false);
                h.setRequestProperty("User-Agent", "OlexwebMeetApp/" + BuildConfig.VERSION_NAME + " (Android; upd)");
                if (h.getResponseCode() != 200) { h.disconnect(); return; }
                InputStream in = h.getInputStream();
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[4096]; int n;
                while ((n = in.read(buf)) > 0 && out.size() < 10000) out.write(buf, 0, n);
                in.close(); h.disconnect();
                JSONObject r = new JSONObject(out.toString("UTF-8"));
                int newest = r.optBoolean("ok") ? code(r.optString("version")) : 0;
                p.edit().putInt("code", newest).putString("mb", r.optString("mb", "")).apply();
                if (newest > BuildConfig.VERSION_CODE) a.runOnUiThread(() -> { if (!a.isFinishing()) found.run(); });
            } catch (Exception ignored) { }
        }).start();
    }

    /** the card on Home */
    static View card(Activity a) {
        LinearLayout c = Ui.card(a);
        c.addView(Ui.text(a, "A new version of Meet is ready", 17, Ui.TEXT, true));
        String mb = prefs(a).getString("mb", "");
        TextView t = Ui.text(a, "Version 1.0." + prefs(a).getInt("code", 0) + (mb.isEmpty() ? "" : " · " + mb + " MB") + ". You stay signed in.", 14, Ui.SOFT, false);
        Ui.add(c, t, 4);
        Ui.add(c, Ui.button(a, "Update", true, v -> start(a)), 12);
        return c;
    }

    static void start(Activity a) {
        if (CallScreen.inCall) { Toast.makeText(a, "Finish your call first, then update.", Toast.LENGTH_LONG).show(); return; }
        if (Build.VERSION.SDK_INT >= 26 && !a.getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(a)
                .setTitle("Allow Meet to update itself")
                .setMessage("Android asks once. On the next screen, turn on \"Allow from this source\" for Olexweb Meet, then come back and tap Update again.")
                .setPositiveButton("Continue", (d, w) -> {
                    try { a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.getPackageName()))); }
                    catch (Exception e) { Toast.makeText(a, "Open Settings › Apps › Olexweb Meet › Install unknown apps, and allow it.", Toast.LENGTH_LONG).show(); }
                })
                .setNegativeButton("Not now", null).show();
            return;
        }
        LinearLayout box = Ui.column(a);
        box.setPadding(Ui.dp(a, 24), Ui.dp(a, 20), Ui.dp(a, 24), Ui.dp(a, 8));
        TextView note = Ui.text(a, "Downloading the new version…", 15, Ui.TEXT, false);
        ProgressBar bar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        box.addView(note);
        Ui.add(box, bar, 12);
        AlertDialog dlg = new AlertDialog.Builder(a).setView(box).setCancelable(false).show();
        new Thread(() -> {
            String err = null;
            File f = file(a);
            try {
                download(f, pct -> a.runOnUiThread(() -> bar.setProgress(pct)));
                err = verify(a, f);
            } catch (Exception e) { err = "The download didn’t finish. Check your connection and try again."; }
            String fail = err;
            a.runOnUiThread(() -> {
                try { dlg.dismiss(); } catch (Exception ignored) { }
                if (fail != null) { f.delete(); new AlertDialog.Builder(a).setMessage(fail).setPositiveButton("OK", null).show(); return; }
                if (CallScreen.inCall) { Toast.makeText(a, "Finish your call first, then update.", Toast.LENGTH_LONG).show(); return; }
                Intent i = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(Uri.parse("content://" + a.getPackageName() + ".apk/" + FILE), "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                try { a.startActivity(i); } catch (Exception e) { Ui.openOutside(a, Uri.parse(APK)); }
            });
        }).start();
    }

    interface Progress { void at(int pct); }

    /** only from meet.olexweb.com itself: no redirects to anywhere else */
    private static void download(File f, Progress p) throws Exception {
        File dir = f.getParentFile();
        if (dir != null) { dir.mkdirs(); File[] old = dir.listFiles(); if (old != null) for (File o : old) o.delete(); }
        HttpURLConnection h = (HttpURLConnection) new URL(APK).openConnection();
        h.setConnectTimeout(15000); h.setReadTimeout(30000); h.setInstanceFollowRedirects(false);
        h.setRequestProperty("User-Agent", "OlexwebMeetApp/" + BuildConfig.VERSION_NAME + " (Android; upd)");
        if (h.getResponseCode() != 200) { h.disconnect(); throw new Exception("status " + h.getResponseCode()); }
        long total = h.getContentLengthLong(), got = 0;
        File part = new File(f.getPath() + ".part");
        try (InputStream in = h.getInputStream(); FileOutputStream out = new FileOutputStream(part)) {
            byte[] buf = new byte[65536]; int n, last = -1;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n); got += n;
                if (got > 300L * 1024 * 1024) throw new Exception("too big");
                int pct = total > 0 ? (int) (got * 100 / total) : 0;
                if (pct != last) { last = pct; p.at(pct); }
            }
        } finally { h.disconnect(); }
        if (total > 0 && got != total) { part.delete(); throw new Exception("short"); }
        if (!part.renameTo(f)) throw new Exception("rename");
    }

    /** null when the file is this app, newer, and signed with the same key; otherwise what to tell the person */
    @SuppressWarnings("deprecation")
    static String verify(Context c, File f) {
        PackageManager pm = c.getPackageManager();
        int flag = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        PackageInfo got = pm.getPackageArchiveInfo(f.getPath(), flag);
        if (got == null && flag != PackageManager.GET_SIGNATURES) got = pm.getPackageArchiveInfo(f.getPath(), PackageManager.GET_SIGNATURES);
        if (got == null || !c.getPackageName().equals(got.packageName)) return "That file isn’t the Meet app, so it wasn’t installed.";
        long v = Build.VERSION.SDK_INT >= 28 ? got.getLongVersionCode() : got.versionCode;
        if (v <= BuildConfig.VERSION_CODE) return "You already have the newest version.";
        try {
            PackageInfo mine = pm.getPackageInfo(c.getPackageName(), flag);
            if (!Arrays.equals(sigs(mine), sigs(got))) {
                PackageInfo a = pm.getPackageInfo(c.getPackageName(), PackageManager.GET_SIGNATURES);
                PackageInfo b = pm.getPackageArchiveInfo(f.getPath(), PackageManager.GET_SIGNATURES);
                if (b == null || !Arrays.equals(sort(a.signatures), sort(b.signatures))) return "That file isn’t signed like this app, so it wasn’t installed.";
            }
        } catch (Exception e) { return "That file couldn’t be checked, so it wasn’t installed."; }
        return null;
    }

    @SuppressWarnings("deprecation")
    private static Signature[] sigs(PackageInfo p) {
        if (p == null) return null;
        if (Build.VERSION.SDK_INT >= 28 && p.signingInfo != null) return sort(p.signingInfo.hasMultipleSigners() ? p.signingInfo.getApkContentsSigners() : p.signingInfo.getSigningCertificateHistory());
        return sort(p.signatures);
    }

    private static Signature[] sort(Signature[] s) {
        if (s == null || s.length == 0) return null;
        Signature[] o = s.clone();
        Arrays.sort(o, (x, y) -> x.toCharsString().compareTo(y.toCharsString()));
        return o;
    }
}
