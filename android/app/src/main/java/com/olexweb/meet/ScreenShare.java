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

/**
 * Sharing the phone's screen in a call. Android's own screen recording (the person allows it each time) makes the
 * pictures; a few times a second the newest one is made smaller, turned into a JPEG and handed to the call page, which
 * sends it like any shared screen (components/meet/appScreen.js). Runs inside CallService, which Android requires.
 */
final class ScreenShare {
    interface Sink { void frame(String b64, int w, int h); }   // b64 null: sharing stopped

    private static final int MAX_SIDE = 1280, EVERY_MS = 333, KEEP_MS = 2000, QUALITY = 60;
    private static MediaProjection projection;
    private static VirtualDisplay display;
    private static ImageReader reader;
    private static HandlerThread thread;
    private static Handler handler;
    static volatile Sink sink;
    private static byte[] last;
    private static long sentAt;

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
        reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2);
        try {
            display = projection.createVirtualDisplay("olexweb-meet-screen", w, h, dm.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, handler);
        } catch (Exception e) { stop(true); return; }
        last = null; sentAt = 0;
        handler.postDelayed(ScreenShare::grab, 200);
    }

    private static void grab() {
        ImageReader r = reader; Handler h = handler;
        if (r == null || h == null) return;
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
                if (!Arrays.equals(jpg, last) || now - sentAt > KEEP_MS) {   // the same picture again only now and then (for people who just joined)
                    last = jpg; sentAt = now;
                    tell(Base64.encodeToString(jpg, Base64.NO_WRAP), w, ht);
                }
            } else if (last != null && System.currentTimeMillis() - sentAt > KEEP_MS) {
                sentAt = System.currentTimeMillis();
                tell(Base64.encodeToString(last, Base64.NO_WRAP), -1, -1);
            }
        } catch (Exception ignored) { }
        h.postDelayed(ScreenShare::grab, EVERY_MS);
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
