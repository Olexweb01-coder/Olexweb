package com.olexweb.meet;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.View;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A round profile photo (the website's .av / ring pictures), loaded in the background and kept in memory. */
final class Pic extends View {
    private static final LruCache<String, Bitmap> CACHE = new LruCache<>(24);
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);
    private Bitmap bmp;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    Pic(Context c, String url) {
        super(c);
        if (url == null || url.isEmpty() || !url.startsWith("https://")) return;
        bmp = CACHE.get(url);
        if (bmp != null) return;
        POOL.execute(() -> {
            Bitmap b = null;
            try {
                HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
                h.setConnectTimeout(8000); h.setReadTimeout(10000); h.setInstanceFollowRedirects(true);
                try (InputStream in = h.getInputStream()) { b = BitmapFactory.decodeStream(in); }
            } catch (Exception ignored) { }
            if (b == null) return;
            Bitmap got = b;
            CACHE.put(url, got);
            new Handler(Looper.getMainLooper()).post(() -> { bmp = got; invalidate(); });
        });
    }

    boolean has() { return bmp != null; }

    @Override protected void onDraw(Canvas c) {
        if (bmp == null) return;
        float w = getWidth(), h = getHeight(), s = Math.max(w / bmp.getWidth(), h / bmp.getHeight());   // cover
        BitmapShader sh = new BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        Matrix m = new Matrix(); m.setScale(s, s); m.postTranslate((w - bmp.getWidth() * s) / 2, (h - bmp.getHeight() * s) / 2);
        sh.setLocalMatrix(m);
        paint.setShader(sh);
        c.drawCircle(w / 2, h / 2, Math.min(w, h) / 2, paint);
    }
}
