package com.olexweb.meet;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.concurrent.ConcurrentHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Olexweb Meet for Android. The website (meet.olexweb.com) is the whole app; this adds what a browser can't do:
 * - calls keep going with the screen off or in another app (CallService), on the loudspeaker;
 * - Back during a call sends the app to the background instead of hanging up;
 * - "Meet home" during a call opens the rest of the app on top while the call carries on underneath;
 * - recordings and shared files are saved to Downloads;
 * - Google, LinkedIn and GitHub sign-in happen in the browser (they don't allow sign-in inside apps like this) and come
 *   back here with a one-time code (see lib/meet/apphandoff.js on the website).
 * The website talks to the app through window.OlexApp (the Bridge below).
 */
public class MainActivity extends Activity {
    static final String HOST = "meet.olexweb.com";
    static final String HOME = "https://" + HOST + "/";
    static final Pattern MEETING = Pattern.compile("^/(meet/)?[a-hj-km-np-z]{3}-[a-hj-km-np-z]{4}-[a-hj-km-np-z]{3}(/.*)?$");
    static final Pattern SIGN_IN = Pattern.compile("^/api/meet/auth/(google|linkedin|github|facebook|microsoft)/?$");
    static final int REQ_PERM = 1, REQ_FILE = 2, REQ_CALL_PERMS = 3;

    private WebView call, browse;
    private FrameLayout root, browseBox;
    private boolean inCall = false;
    private String callTitle = "";
    private PermissionRequest pendingPerm;
    private boolean callPermsLater = false;      // Android shows one permission question at a time: the call's own ones wait for the microphone's
    private boolean askedAgain = false;
    private ValueCallback<Uri[]> fileCb;
    private String signInVerifier;                 // the secret half of a sign-in started in the browser (never leaves the app)
    private final Map<String, OutputStream> saving = new ConcurrentHashMap<>();
    private final Map<String, Uri> savingUri = new ConcurrentHashMap<>();
    private final Map<String, File> savingFile = new ConcurrentHashMap<>();

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG);
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#0a0b0a"));
        call = makeWeb(false);
        root.addView(call, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);
        if (saved != null) signInVerifier = saved.getString("verifier");
        if (!handle(getIntent())) call.loadUrl(HOME + "?source=android");
    }

    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); if (signInVerifier != null) out.putString("verifier", signInVerifier); }

    @Override protected void onNewIntent(Intent intent) { super.onNewIntent(intent); setIntent(intent); handle(intent); }

    // a meeting link, or the way back from signing in. Returns true when it loaded something.
    private boolean handle(Intent intent) {
        Uri u = intent == null ? null : intent.getData();
        if (u == null) return false;
        if ("olexwebmeet".equals(u.getScheme()) && "signin".equals(u.getHost())) {
            String c = u.getQueryParameter("c");
            if (c != null && signInVerifier != null) {
                String v = signInVerifier; signInVerifier = null;
                call.loadUrl(HOME + "api/meet/auth/app?c=" + Uri.encode(c) + "&v=" + Uri.encode(v));
                return true;
            }
            return false;
        }
        if ("https".equals(u.getScheme()) && HOST.equals(u.getHost())) {
            if (inCall && MEETING.matcher(String.valueOf(u.getPath())).matches()) { askLeaveFor(u.toString()); return true; }
            if (!inCall) call.loadUrl(u.toString());
            return true;
        }
        return false;
    }

    private WebView makeWeb(boolean isBrowse) {
        WebView w = new WebView(this);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setSupportMultipleWindows(false);
        s.setUserAgentString(s.getUserAgentString() + " OlexwebMeetApp/" + BuildConfig.VERSION_NAME);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, false);
        w.setBackgroundColor(Color.parseColor("#0a0b0a"));
        w.addJavascriptInterface(new Bridge(isBrowse), "OlexApp");
        w.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return route(v, r.getUrl(), isBrowse); }
            @Override public void onPageFinished(WebView v, String url) { inject(v); }
        });
        w.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(PermissionRequest r) { runOnUiThread(() -> askMedia(r)); }
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                try { startActivityForResult(p.createIntent(), REQ_FILE); } catch (ActivityNotFoundException e) { fileCb = null; return false; }
                return true;
            }
        });
        w.setDownloadListener((url, ua, disposition, mime, length) -> {
            if (url.startsWith("http")) openOutside(Uri.parse(url));
        });
        return w;
    }

    // where a link goes: our pages stay in the app; sign-in goes through the browser; everything else opens outside
    private boolean route(WebView v, Uri u, boolean isBrowse) {
        String scheme = String.valueOf(u.getScheme());
        if (!scheme.startsWith("http")) { openOutside(u); return true; }
        if (!HOST.equals(u.getHost())) { openOutside(u); return true; }
        String path = String.valueOf(u.getPath());
        if (SIGN_IN.matcher(path).matches()) { signInOutside(u); return true; }
        if (isBrowse && MEETING.matcher(path).matches()) {
            if (inCall) askLeaveFor(u.toString()); else { closeBrowse(); call.loadUrl(u.toString()); }
            return true;
        }
        return false;
    }

    private void openOutside(Uri u) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (Exception e) { Toast.makeText(this, "No app can open that link.", Toast.LENGTH_SHORT).show(); }
    }

    // sign-in in the browser: the app keeps a random secret and sends only its fingerprint; the one-time code that
    // comes back is useless without the secret
    private void signInOutside(Uri u) {
        try {
            byte[] raw = new byte[32]; new SecureRandom().nextBytes(raw);
            signInVerifier = b64u(raw);
            String challenge = b64u(MessageDigest.getInstance("SHA-256").digest(signInVerifier.getBytes("UTF-8")));
            Uri out = u.buildUpon().appendQueryParameter("app", challenge).build();
            Intent i = new Intent(Intent.ACTION_VIEW, out).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            String browser = browserPackage();                              // always the phone's browser, never back into this app
            if (browser != null) i.setPackage(browser);
            startActivity(i);
        } catch (Exception e) { Toast.makeText(this, "Couldn’t open the browser to sign in.", Toast.LENGTH_SHORT).show(); }
    }

    // the phone's web browser (its default one when set), so a sign-in page is never opened by this app or another app
    // that also claims meet.olexweb.com links. Null: none found (Android then asks which app to use).
    private String browserPackage() {
        PackageManager pm = getPackageManager();
        Intent probe = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.example.com/")).addCategory(Intent.CATEGORY_BROWSABLE);
        ResolveInfo def = pm.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY);
        if (def != null && def.activityInfo != null && isBrowser(def.activityInfo.packageName)) return def.activityInfo.packageName;
        List<ResolveInfo> all = pm.queryIntentActivities(probe, 0);
        for (ResolveInfo r : all) if (r.activityInfo != null && isBrowser(r.activityInfo.packageName)) return r.activityInfo.packageName;
        return null;
    }
    private boolean isBrowser(String pkg) { return pkg != null && !pkg.equals(getPackageName()) && !pkg.equals("android"); }

    static String b64u(byte[] b) { return Base64.encodeToString(b, Base64.NO_WRAP | Base64.NO_PADDING | Base64.URL_SAFE); }

    // small additions to every page: downloads of recordings and files (blob: links) are saved to Downloads
    private void inject(WebView v) {
        try {
            InputStream in = getAssets().open("inject.js");
            byte[] b = new byte[in.available()]; int n = 0, r; while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r; in.close();
            v.evaluateJavascript(new String(b, "UTF-8"), null);
        } catch (Exception ignored) { }
    }

    // ---------- microphone and camera ----------
    private void askMedia(PermissionRequest r) {
        List<String> need = new ArrayList<>();
        for (String res : r.getResources()) {
            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(res) && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.RECORD_AUDIO);
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(res) && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.CAMERA);
        }
        if (need.isEmpty()) { r.grant(r.getResources()); return; }
        if (pendingPerm != null) pendingPerm.deny();
        pendingPerm = r;
        requestPermissions(need.toArray(new String[0]), REQ_PERM);
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (code != REQ_PERM || pendingPerm == null) return;
        if (results.length == 0 && !askedAgain) { askedAgain = true; requestPermissions(perms, REQ_PERM); return; }   // the question was cut off by another one: ask again
        askedAgain = false;
        PermissionRequest r = pendingPerm; pendingPerm = null;
        if (inCall) CallService.start(this, callTitle);                          // now allowed the microphone: the call notice keeps it on in the background too
        if (callPermsLater) { callPermsLater = false; askCallPerms(); }
        List<String> ok = new ArrayList<>();
        for (String res : r.getResources()) {
            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(res) && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) ok.add(res);
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(res) && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) ok.add(res);
        }
        if (ok.isEmpty()) r.deny(); else r.grant(ok.toArray(new String[0]));
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code == REQ_FILE && fileCb != null) { fileCb.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result, data)); fileCb = null; }
    }

    // ---------- the call ----------
    private void callOn(boolean on, String title) {
        if (on == inCall) { if (on && title != null && !title.equals(callTitle)) { callTitle = title; CallService.start(this, title); } return; }
        inCall = on; callTitle = title == null ? "" : title;
        if (on) {
            List<String> ask = new ArrayList<>();
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) ask.add(Manifest.permission.POST_NOTIFICATIONS);
            if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) ask.add(Manifest.permission.BLUETOOTH_CONNECT);
            if (!ask.isEmpty()) { if (pendingPerm != null) callPermsLater = true; else requestPermissions(ask.toArray(new String[0]), REQ_CALL_PERMS); }
            CallService.start(this, callTitle);
            setVolumeControlStream(AudioManager.STREAM_VOICE_CALL);
        } else {
            CallService.stop(this);
            setVolumeControlStream(AudioManager.USE_DEFAULT_STREAM_TYPE);
            closeBrowse();
        }
    }

    private void askCallPerms() {
        List<String> ask = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) ask.add(Manifest.permission.POST_NOTIFICATIONS);
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) ask.add(Manifest.permission.BLUETOOTH_CONNECT);
        if (!ask.isEmpty()) requestPermissions(ask.toArray(new String[0]), REQ_CALL_PERMS);
    }

    private void askLeaveFor(String url) {
        new AlertDialog.Builder(this).setTitle("Leave your call?").setMessage("Opening another meeting ends the call you’re in.")
            .setPositiveButton("Leave and open it", (d, w) -> { closeBrowse(); call.loadUrl(url); })
            .setNegativeButton("Stay in the call", null).show();
    }

    // the rest of the app on top while the call carries on underneath, with a green bar back to the call
    private void openBrowse() {
        if (browseBox != null) { browseBox.setVisibility(View.VISIBLE); return; }
        browseBox = new FrameLayout(this);
        browseBox.setBackgroundColor(Color.parseColor("#0a0b0a"));
        TextView bar = new TextView(this);
        bar.setText("●  You’re in a call. Tap to go back");
        bar.setTextColor(Color.parseColor("#0a0b0a"));
        bar.setBackgroundColor(Color.parseColor("#8fe36a"));
        bar.setTextSize(15);
        bar.setGravity(Gravity.CENTER);
        int pad = (int) (12 * getResources().getDisplayMetrics().density);
        bar.setPadding(pad, pad, pad, pad);
        bar.setOnClickListener(x -> closeBrowse());
        browse = makeWeb(true);
        FrameLayout.LayoutParams wl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        wl.topMargin = (int) (48 * getResources().getDisplayMetrics().density);
        browseBox.addView(browse, wl);
        browseBox.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (48 * getResources().getDisplayMetrics().density)));
        root.addView(browseBox, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        browse.loadUrl(HOME + "?source=android");
    }

    private void closeBrowse() {
        if (browseBox == null) return;
        root.removeView(browseBox);
        if (browse != null) { browse.destroy(); browse = null; }
        browseBox = null;
    }

    @Override public void onBackPressed() {
        if (browseBox != null) { if (browse != null && browse.canGoBack()) browse.goBack(); else closeBrowse(); return; }
        if (inCall) { moveTaskToBack(true); return; }                       // like a phone call: Back keeps it going
        if (call.canGoBack()) { call.goBack(); return; }
        super.onBackPressed();
    }

    @Override protected void onPause() { super.onPause(); if (!inCall) call.onPause(); }
    @Override protected void onResume() { super.onResume(); call.onResume(); }
    @Override protected void onDestroy() { CallService.stop(this); closeBrowse(); call.destroy(); super.onDestroy(); }

    // ---------- saving files (recordings, shared files) to Downloads ----------
    private void saveStart(String id, String name, String mime) throws Exception {
        String safe = name.replaceAll("[\\\\/:*?\"<>|]", " ").trim();
        if (safe.isEmpty()) safe = "Olexweb Meet file";
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.MediaColumns.DISPLAY_NAME, safe);
            cv.put(MediaStore.MediaColumns.MIME_TYPE, mime == null || mime.isEmpty() ? "application/octet-stream" : mime);
            cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Olexweb Meet");
            cv.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) throw new Exception("no uri");
            savingUri.put(id, uri);
            saving.put(id, getContentResolver().openOutputStream(uri));
        } else {
            File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            File f = new File(dir, safe);
            savingFile.put(id, f);
            saving.put(id, new FileOutputStream(f));
        }
    }

    private void saveEnd(String id, boolean ok) throws Exception {
        OutputStream o = saving.remove(id);
        if (o != null) o.close();
        Uri uri = savingUri.remove(id);
        File f = savingFile.remove(id);
        if (uri != null) {
            if (ok) { ContentValues cv = new ContentValues(); cv.put(MediaStore.MediaColumns.IS_PENDING, 0); getContentResolver().update(uri, cv, null, null); }
            else getContentResolver().delete(uri, null, null);
        } else if (f != null && !ok) f.delete();
        if (ok) Toast.makeText(this, uri != null ? "Saved to Downloads › Olexweb Meet" : "Saved in the app’s Downloads folder", Toast.LENGTH_LONG).show();
    }

    /** What the website can ask of the app (window.OlexApp). */
    class Bridge {
        final boolean isBrowse;
        Bridge(boolean b) { isBrowse = b; }
        @JavascriptInterface public String version() { return BuildConfig.VERSION_NAME; }
        @JavascriptInterface public void callState(boolean on, String title) { if (!isBrowse) runOnUiThread(() -> callOn(on, title)); }
        @JavascriptInterface public boolean inCall() { return inCall; }
        @JavascriptInterface public void openHome() { if (!isBrowse) runOnUiThread(MainActivity.this::openBrowse); }
        @JavascriptInterface public void backToCall() { runOnUiThread(MainActivity.this::closeBrowse); }
        @JavascriptInterface public boolean saveStart(String id, String name, String mime) {
            try { MainActivity.this.saveStart(id, name, mime); return true; } catch (Exception e) { return false; }
        }
        @JavascriptInterface public boolean saveChunk(String id, String b64) {
            try { OutputStream o = saving.get(id); if (o == null) return false; o.write(Base64.decode(b64, Base64.DEFAULT)); return true; } catch (Exception e) { return false; }
        }
        @JavascriptInterface public void saveEnd(String id, boolean ok) {
            runOnUiThread(() -> { try { MainActivity.this.saveEnd(id, ok); } catch (Exception ignored) { } });
        }
    }
}
