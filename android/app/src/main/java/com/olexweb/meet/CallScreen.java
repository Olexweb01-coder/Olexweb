package com.olexweb.meet;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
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
import android.widget.LinearLayout;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.concurrent.ConcurrentHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The call screen of the Olexweb Meet app (stage 1 of the native app, 2026-12-18). Until the native call arrives (stage 2),
 * the call itself is the website's call page, signed in with the app's own sign-in. Around it, the app adds what a browser
 * can't do: the call keeps going with the screen off or in another app (CallService), on the loudspeaker; Back and
 * "Meet home" go to the app's own home while the call carries on; recordings and shared files are saved to Downloads.
 * WebPage (a small subclass) uses the same screen, with a title bar, for the parts that stay on the website (Earn,
 * payments, certificates, community, mentors, help, policies).
 */
public class CallScreen extends Activity {
    static final String HOST = Api.HOST;
    static final String HOME = Api.BASE + "/";
    static final Pattern MEETING = Pattern.compile("^/(meet/)?[a-hj-km-np-z]{3}-[a-hj-km-np-z]{4}-[a-hj-km-np-z]{3}(/.*)?$");
    static final Pattern SIGN_IN = Pattern.compile("^/api/meet/auth/(google|linkedin|github|facebook|microsoft)/?$");
    static final int REQ_PERM = 1, REQ_FILE = 2, REQ_CALL_PERMS = 3, REQ_SCREEN = 4;

    static CallScreen current;                     // the open call screen (one at a time)
    static boolean inCall = false;                 // the website says a call is going on
    static String callTitle = "";

    /** Open a meeting (a full https link to it) in the call screen. */
    static void open(Context c, String url) {
        Intent i = new Intent(c, CallScreen.class).putExtra("url", url);
        if (current != null) i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        if (!(c instanceof Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(i);
    }
    /** Back to the call that is going on. */
    static void back(Context c) {
        Intent i = new Intent(c, CallScreen.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        if (!(c instanceof Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(i);
    }

    protected WebView web;
    protected FrameLayout root;
    private PermissionRequest pendingPerm;
    private boolean callPermsLater = false;      // Android shows one permission question at a time: the call's own ones wait for the microphone's
    private boolean askedAgain = false;
    private ValueCallback<Uri[]> fileCb;
    private final Map<String, OutputStream> saving = new ConcurrentHashMap<>();
    private final Map<String, Uri> savingUri = new ConcurrentHashMap<>();
    private final Map<String, File> savingFile = new ConcurrentHashMap<>();

    protected boolean isPage() { return false; }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG);
        Api.shareWithPages(this);
        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        web = makeWeb(isPage());
        FrameLayout.LayoutParams wl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        if (isPage()) {
            root.addView(web, wl);                                       // the website's page as it is, with its own top bar (Back returns to the app)
        } else {
            current = this;
            root.addView(web, wl);
            bars = new CallBars(this, web);                              // the call's top bar and controls, drawn by the app from the website's own (CallBars, mirror.js)
            root.addView(bars, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        setContentView(root);
        String url = getIntent().getStringExtra("url");
        web.loadUrl(url != null && url.startsWith(HOME) ? url : HOME);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent); setIntent(intent);
        String url = intent.getStringExtra("url");
        if (url == null || !url.startsWith(HOME)) return;
        if (inCall && !samePage(url, web.getUrl())) askLeaveFor(url);
        else if (!inCall) web.loadUrl(url);
    }
    private static boolean samePage(String a, String b) {
        if (a == null || b == null) return false;
        return String.valueOf(Uri.parse(a).getPath()).replaceFirst("^/meet/", "/").equals(String.valueOf(Uri.parse(b).getPath()).replaceFirst("^/meet/", "/"));
    }

    void goHome() {
        startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }

    private CallBars bars;

    private WebView makeWeb(boolean isPage) {
        WebView w = new WebView(this);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setSupportMultipleWindows(false);
        s.setUserAgentString(s.getUserAgentString() + " OlexwebMeetApp/" + BuildConfig.VERSION_NAME + (BuildConfig.UPDATER ? " upd" : " store"));   // upd/store: the website then knows not to show its own update note
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, false);
        w.setBackgroundColor(Ui.BG);
        w.addJavascriptInterface(new Bridge(isPage), "OlexApp");
        w.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return route(r.getUrl()); }
            @Override public void onPageStarted(WebView v, String url, android.graphics.Bitmap icon) { if (isPage) remember(v); }
            @Override public void onPageFinished(WebView v, String url) { if (isPage) { remember(v); openSheet(v); } inject(v); }
        });
        w.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(PermissionRequest r) { runOnUiThread(() -> askMedia(r)); }
            // the website's "Are you sure?" questions and notices (the browser's own box) in the website's window design
            @Override public boolean onJsConfirm(WebView v, String url, String message, android.webkit.JsResult r) {
                boolean[] done = { false };
                Ask.show(CallScreen.this, content(), message, "OK", () -> { if (!done[0]) { done[0] = true; r.confirm(); } }, () -> { if (!done[0]) { done[0] = true; r.cancel(); } });
                return true;
            }
            @Override public boolean onJsAlert(WebView v, String url, String message, android.webkit.JsResult r) {
                boolean[] done = { false };
                Ask.card(CallScreen.this, content(), null, message, null, null, null, null, "OK", () -> { if (!done[0]) { done[0] = true; r.confirm(); } });
                return true;
            }
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                try { startActivityForResult(p.createIntent(), REQ_FILE); } catch (ActivityNotFoundException e) { fileCb = null; return false; }
                return true;
            }
        });
        w.setDownloadListener((url, ua, disposition, mime, length) -> {
            if (url.startsWith("http")) Ui.openOutside(this, Uri.parse(url));
        });
        return w;
    }

    // where a link goes: meetings open in the call screen; the website's home is the app's own home; signing in again
    // happens in the app; other Meet pages stay here; everything else opens in the phone's browser
    private boolean route(Uri u) {
        String scheme = String.valueOf(u.getScheme());
        if (!scheme.startsWith("http") || !HOST.equals(u.getHost())) { Ui.openOutside(this, u); return true; }
        String path = String.valueOf(u.getPath());
        if (SIGN_IN.matcher(path).matches()) {                                // signed out on the website: sign in again in the app
            Api.forget(this);
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            finish(); return true;
        }
        if (MEETING.matcher(path).matches()) {
            if (isPage()) { open(this, u.toString()); return true; }
            if (inCall && !samePage(u.toString(), web.getUrl())) { askLeaveFor(u.toString()); return true; }
            return false;
        }
        boolean home = ("/".equals(path) || "/meet".equals(path) || "/meet/".equals(path) || path.isEmpty()) && u.getFragment() == null;
        if (home) {                                                          // the website's home = the app's own home
            String paid = u.getQueryParameter("paid");
            if (paid != null) {                                              // back from paying: the app's home says how it went, like the website
                startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra("paid", paid).putExtra("member", u.getQueryParameter("member") != null));
            } else goHome();
            if (isPage() || !inCall) finish();
            return true;
        }
        return false;
    }

    // the app's own pop-ups already showed the update news and the tour: the website's pages inside the app know it too,
    // so they don't show them a second time
    private void remember(WebView v) {
        String tour = Api.kept(this, Pops.TOUR_KEY), ann = Api.kept(this, Pops.ANN_KEY);
        StringBuilder js = new StringBuilder("try{");
        if (tour != null) js.append("localStorage.setItem('").append(Pops.TOUR_KEY).append("',").append(org.json.JSONObject.quote(tour)).append(");");
        if (ann != null) js.append("localStorage.setItem('").append(Pops.ANN_KEY).append("',").append(org.json.JSONObject.quote(ann)).append(");");
        js.append("}catch(e){}");
        v.evaluateJavascript(js.toString(), null);
    }

    // Watermark, Notes, Attendance from the app's Meetings page: the website's Meetings page opens with that meeting's
    // sheet already open (the website's own button is pressed); when the sheet closes, the app's page is back
    private boolean sheetAsked;
    private void openSheet(WebView v) {
        String b = getIntent().getStringExtra("sheet");
        if (b == null || sheetAsked) return;
        sheetAsked = true;
        String js = "(function(L,S,N,T){var t0=Date.now(),opened=false,seen=false;"
            + "function row(){var s=document.querySelectorAll('section.card')[S];if(!s)return null;var r=s.querySelectorAll('.mrow')[N];if(!r)return null;var t=r.querySelector('.t b');return t&&t.textContent.trim()===T?r:null}"
            + "function tick(){if(!opened){var r=row();if(r){var b=[].slice.call(r.querySelectorAll('.acts button')).filter(function(x){return x.textContent.trim().indexOf(L)===0})[0];if(b){b.click();opened=true}}"
            + "if(!opened&&Date.now()-t0>15000)return;setTimeout(tick,opened?250:120);return}"
            + "if(document.querySelector('.sheet.on,.ga-modal')){seen=true}else if(seen){setTimeout(function(){var t=document.querySelector('.toast');OlexApp.sheetDone(t?t.textContent:'')},80);return}"
            + "else if(Date.now()-t0>20000)return;setTimeout(tick,200)}tick()})("
            + org.json.JSONObject.quote(b) + "," + getIntent().getIntExtra("section", 0) + "," + getIntent().getIntExtra("index", 0) + "," + org.json.JSONObject.quote(String.valueOf(getIntent().getStringExtra("meeting")).trim()) + ")";
        v.evaluateJavascript(js, null);
    }
    private void sheetDone(String toast) {
        Intent i = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (toast != null && !toast.trim().isEmpty()) i.putExtra("say", toast.trim());
        startActivity(i);
        finish();
        overridePendingTransition(0, 0);
    }

    // small additions to every page: downloads of recordings and files (blob: links) are saved to Downloads
    private void inject(WebView v) {
        try {
            InputStream in = getAssets().open("inject.js");
            byte[] b = new byte[in.available()]; int n = 0, r; while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r; in.close();
            v.evaluateJavascript(new String(b, "UTF-8"), null);
            if (!isPage()) {
                in = getAssets().open("mirror.js");
                b = new byte[in.available()]; n = 0; while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r; in.close();
                v.evaluateJavascript(new String(b, "UTF-8"), null);
            }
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
        if (code == REQ_SCREEN) {
            if (result == RESULT_OK && data != null && inCall) CallService.screen(this, result, data);
            else { if (web != null) web.evaluateJavascript("window.__olexScreenWhy='denied'", null); screenFrame(null, 0, 0); }   // not allowed: the page says why and stops waiting
        }
    }

    // ---------- sharing the phone's screen (ScreenShare.java) ----------
    private void startScreen() {
        if (!inCall) { screenFrame(null, 0, 0); return; }
        ScreenShare.sink = (b64, w, h) -> { CallScreen c = current; if (c != null) c.runOnUiThread(() -> c.screenFrame(b64, w, h)); };
        try {
            MediaProjectionManager m = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            startActivityForResult(m.createScreenCaptureIntent(), REQ_SCREEN);
        } catch (Exception e) { screenFrame(null, 0, 0); }
    }
    private void screenFrame(String b64, int w, int h) {
        if (web == null) return;
        web.evaluateJavascript(b64 == null ? "window.__olexFrame&&window.__olexFrame(null)" : "window.__olexFrame&&window.__olexFrame('" + b64 + "'," + w + "," + h + ")", b64 == null ? null : (x) -> ScreenShare.taken());
        if (b64 == null && inCall) CallService.start(this, callTitle);               // back to a plain call notice
    }

    // ---------- the call ----------
    private void callOn(boolean on, String title) {
        if (on == inCall) { if (on && title != null && !title.equals(callTitle)) { callTitle = title; CallService.start(this, title); } return; }
        inCall = on; callTitle = title == null ? "" : title;
        if (on) {
            List<String> ask = callPerms();
            if (!ask.isEmpty()) { if (pendingPerm != null) callPermsLater = true; else requestPermissions(ask.toArray(new String[0]), REQ_CALL_PERMS); }
            CallService.start(this, callTitle);
            setVolumeControlStream(AudioManager.STREAM_VOICE_CALL);
        } else {
            ScreenShare.stop(false); CallService.stop(this);
            setVolumeControlStream(AudioManager.USE_DEFAULT_STREAM_TYPE);
        }
    }

    private List<String> callPerms() {
        List<String> ask = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) ask.add(Manifest.permission.POST_NOTIFICATIONS);
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) ask.add(Manifest.permission.BLUETOOTH_CONNECT);
        return ask;
    }
    private void askCallPerms() { List<String> ask = callPerms(); if (!ask.isEmpty()) requestPermissions(ask.toArray(new String[0]), REQ_CALL_PERMS); }

    private void askLeaveFor(String url) {
        Ask.card(this, content(), "Leave your call?", "Opening another meeting ends the call you’re in.", "Leave and open it", () -> web.loadUrl(url), null, null, "Stay in the call", null);
    }

    private android.widget.FrameLayout content() { return (android.widget.FrameLayout) findViewById(android.R.id.content); }

    @Override public void onBackPressed() {
        if (Ask.back(content())) return;
        if (!isPage() && inCall) { goHome(); return; }                      // like a phone call: Back keeps it going
        if (web.canGoBack()) { web.goBack(); return; }
        if (!isPage()) goHome();
        finish();
    }

    @Override protected void onPause() { super.onPause(); if (bars != null) bars.stop(); if (isPage() || !inCall) web.onPause(); }
    @Override protected void onResume() { super.onResume(); web.onResume(); if (bars != null) bars.start(); }
    @Override protected void onDestroy() {
        if (!isPage()) { if (current == this) current = null; if (inCall) { inCall = false; CallService.stop(this); } }
        web.destroy(); super.onDestroy();
    }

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
        @JavascriptInterface public boolean nativeCall() { return false; }          // the call page shows the website's own bars (top bar, controls, chat, people)
        @JavascriptInterface public void startScreen() { if (!isBrowse) runOnUiThread(CallScreen.this::startScreen); }
        @JavascriptInterface public void stopScreen() { ScreenShare.stop(false); runOnUiThread(() -> { if (inCall) CallService.start(CallScreen.this, callTitle); }); }
        @JavascriptInterface public void openHome() { runOnUiThread(CallScreen.this::goHome); }
        @JavascriptInterface public void sheetDone(String toast) { if (isBrowse && getIntent().getStringExtra("sheet") != null) runOnUiThread(() -> sheetDone(toast)); }
        // why something can't work: the page asks what Android allows, and can open this app's settings page
        @JavascriptInterface public boolean micAllowed() { return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED; }
        @JavascriptInterface public boolean camAllowed() { return checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED; }
        @JavascriptInterface public void openSettings() {
            runOnUiThread(() -> { try { startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); } catch (Exception ignored) { } });
        }
        @JavascriptInterface public void backToCall() { runOnUiThread(() -> back(CallScreen.this)); }
        @JavascriptInterface public boolean saveStart(String id, String name, String mime) {
            try { CallScreen.this.saveStart(id, name, mime); return true; } catch (Exception e) { return false; }
        }
        @JavascriptInterface public boolean saveChunk(String id, String b64) {
            try { OutputStream o = saving.get(id); if (o == null) return false; o.write(Base64.decode(b64, Base64.DEFAULT)); return true; } catch (Exception e) { return false; }
        }
        @JavascriptInterface public void saveEnd(String id, boolean ok) {
            runOnUiThread(() -> { try { CallScreen.this.saveEnd(id, ok); } catch (Exception ignored) { } });
        }
    }
}
