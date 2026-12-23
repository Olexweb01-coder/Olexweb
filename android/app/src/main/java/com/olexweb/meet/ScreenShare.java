package com.olexweb.meet;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Base64;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Sharing the phone's screen in a call. Android's own screen recording (the person allows it each time) makes the
 * pictures; as soon as the screen changes (at most ~12 times a second) the newest one is made smaller,
 * turned into a JPEG and handed to the call page, which sends it like any shared screen (components/meet/appScreen.js).
 * Runs inside CallService, which Android requires.
 */
final class ScreenShare {
    interface Sink { void frame(String b64, int w, int h); }   // b64 null: sharing stopped

    private static final int MAX_SIDE = 1280, EVERY_MS = 80, KEEP_MS = 2000, QUALITY = 60, WAIT_MS = 1500;
    private static MediaProjection projection;
    private static VirtualDisplay display;
    private static ImageReader reader;
    private static HandlerThread thread;
    private static Handler handler;
    static volatile Sink sink;
    private static byte[] last;
    private static long sentAt, grabbedAt;
    private static boolean fresh, waiting;                       // the screen changed since the last picture; a grab is planned
    private static final AtomicInteger inPage = new AtomicInteger();   // pictures the call page hasn't taken yet

    private ScreenShare() { }

    static boolean on() { return projection != null; }

    static void begin(Context c, int code, Intent data) {
        stop(false);
        MediaProjectionManager m = (MediaProjectionManager) c.getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        try { projection = m.getMediaProjection(code, data); } catch (Exception e) { projection = null; }
        if (projection == null) { tell(null, 0, 0); return; }
        thread = new HandlerThread("screen"); thread.start(); handler = new Handler(thread.getLooper());
        projection.registerCallback(new MediaProjection.Callback() { @Override public void onStop() { stop(true); } }, handler);
        DisplayMetrics dm = new DisplayMetrics();
        ((WindowManager) c.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(dm);
        float k = Math.min(1f, MAX_SIDE / (float) Math.max(dm.widthPixels, dm.heightPixels));
        int w = Math.max(2, Math.round(dm.widthPixels * k) & ~1), h = Math.max(2, Math.round(dm.heightPixels * k) & ~1);
        reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3);
        try {
            display = projection.createVirtualDisplay("olexweb-meet-screen", w, h, dm.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, handler);
        } catch (Exception e) { stop(true); return; }
        last = null; sentAt = 0; grabbedAt = 0; fresh = true; waiting = false; inPage.set(0);
        reader.setOnImageAvailableListener((r) -> { fresh = true; plan(); }, handler);   // Android says when the screen changed
        handler.postDelayed(ScreenShare::beat, 200);
    }

    /** the page has taken a picture (CallScreen): the next one may go. Never more than one waits, so nothing piles up late */
    static void taken() { inPage.set(0); Handler h = handler; if (h != null) h.post(ScreenShare::plan); }

    // at once when the last picture was long enough ago and the page has it; otherwise as soon as both are true
    private static void plan() {
        Handler h = handler; if (h == null || waiting || !fresh) return;
        long now = System.currentTimeMillis();
        if (inPage.get() > 0 && now - sentAt < WAIT_MS) return;   // taken() plans the next one
        waiting = true; h.postDelayed(ScreenShare::grab, Math.max(0, EVERY_MS - (now - grabbedAt)));
    }
    // twice a second: the same picture again for people who just joined, and a safety net if a picture was never taken
    private static void beat() {
        Handler h = handler; if (h == null) return;
        if (fresh) plan(); else if (last != null && System.currentTimeMillis() - sentAt > KEEP_MS) { sentAt = System.currentTimeMillis(); tell(Base64.encodeToString(last, Base64.NO_WRAP), -1, -1); }
        h.postDelayed(ScreenShare::beat, 500);
    }

    private static void grab() {
        waiting = false; fresh = false; grabbedAt = System.currentTimeMillis();
        ImageReader r = reader;
        if (r == null) return;
        try (Image img = r.acquireLatestImage()) {
            if (img != null) {
                Image.Plane p = img.getPlanes()[0];
                int w = img.getWidth(), ht = img.getHeight(), px = p.getPixelStride(), row = p.getRowStride();
                ByteBuffer buf = p.getBuffer();
                Bitmap wide = Bitmap.createBitmap(row / px, ht, Bitmap.Config.ARGB_8888);
                wide.copyPixelsFromBuffer(buf);
                Bitmap bmp = wide.getWidth() == w ? wide : Bitmap.createBitmap(wide, 0, 0, w, ht);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                bmp.compress(Bitmap.CompressFormat.JPEG, QUALITY, out);
                if (bmp != wide) bmp.recycle(); wide.recycle();
                byte[] jpg = out.toByteArray();
                long now = System.currentTimeMillis();
                if (!Arrays.equals(jpg, last)) {
                    last = jpg; sentAt = now; inPage.set(1);
                    tell(Base64.encodeToString(jpg, Base64.NO_WRAP), w, ht);
                }
            }
        } catch (Exception ignored) { }
    }

    private static int lastW, lastH;
    private static void tell(String b64, int w, int h) {
        if (w > 0) { lastW = w; lastH = h; } else if (b64 != null) { w = lastW; h = lastH; }
        Sink s = sink; if (s != null) s.frame(b64, w, h);
    }

    /** stops sharing; tellPage: let the call page know (stopped on the phone, not from the page) */
    static synchronized void stop(boolean tellPage) {
        boolean was = projection != null;
        try { if (display != null) display.release(); } catch (Exception ignored) { }
        try { if (reader != null) reader.close(); } catch (Exception ignored) { }
        MediaProjection p = projection; projection = null; display = null; reader = null;
        try { if (p != null) p.stop(); } catch (Exception ignored) { }
        if (thread != null) { thread.quitSafely(); thread = null; handler = null; }
        last = null;
        if (was && tellPage) tell(null, 0, 0);
    }
}
