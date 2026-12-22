package com.olexweb.meet;

import android.content.Context;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * The call's top bar and controls, drawn by the app as native views. They look exactly like the website's call bars
 * because they are drawn from them: a few times a second the page reports what its own bars show (mirror.js: where
 * each piece sits, its colours, words, icons and badges), and a tap here presses the matching button in the call.
 * While a menu, panel or window is open over the bars, the website's own bars show instead.
 */
final class CallBars extends View {
    private final WebView web;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private List<Item> items = new ArrayList<>();
    private String last = "";
    private float scale = 1;
    private boolean running;
    private int downTap = -1;

    /** One piece of the bars: a box, an icon, a picture or words. */
    private static final class Item {
        RectF box; float o = 1; int bg, bc, ringC, glowC; float bw, ringW, glowY, glowBlur; float[] r;
        int tap = -1;
        List<Object[]> texts; float fs, ell; int fw = 400, fc; String ff = "mona"; boolean num; String fst = "";
        JSONObject svg; boolean img; RectF clip;
    }

    CallBars(Context c, WebView web) {
        super(c);
        this.web = web;
        setLayerType(LAYER_TYPE_SOFTWARE, null);          // soft glows (BlurMaskFilter) need it
        setVisibility(GONE);
    }

    void start() { if (running) return; running = true; h.post(poll); }
    void stop() {
        running = false; h.removeCallbacks(poll);
        items = new ArrayList<>(); last = ""; setVisibility(GONE);
        web.evaluateJavascript("window.__olexMirrorOff&&__olexMirrorOff()", null);
    }

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!running) return;
            web.evaluateJavascript("window.__olexMirror?__olexMirror():null", v -> {
                try { if (v != null && !"null".equals(v)) take(new JSONArray("[" + v + "]").getString(0)); } catch (Exception ignored) { }
            });
            h.postDelayed(this, 250);
        }
    };

    private void take(String json) throws Exception {
        if (json.equals(last)) return;
        last = json;
        JSONObject j = new JSONObject(json);
        if (!j.optBoolean("on")) { items = new ArrayList<>(); setVisibility(GONE); return; }
        scale = (float) j.optDouble("dpr", getResources().getDisplayMetrics().density);
        JSONArray a = j.optJSONArray("items");
        List<Item> list = new ArrayList<>();
        for (int i = 0; a != null && i < a.length(); i++) list.add(item(a.getJSONObject(i)));
        items = list;
        setVisibility(VISIBLE);
        invalidate();
    }

    private Item item(JSONObject o) {
        Item it = new Item();
        float x = f(o, "x"), y = f(o, "y");
        it.box = new RectF(x, y, x + f(o, "w"), y + f(o, "h"));
        it.o = (float) o.optDouble("o", 1);
        it.bg = (int) o.optLong("bg", 0);
        if (o.has("bw")) { it.bw = f(o, "bw"); it.bc = (int) o.optLong("bc"); }
        JSONArray r = o.optJSONArray("r");
        if (r != null) it.r = new float[] { (float) r.optDouble(0), (float) r.optDouble(1), (float) r.optDouble(2), (float) r.optDouble(3) };
        JSONArray ring = o.optJSONArray("ring");
        if (ring != null) { it.ringW = (float) ring.optDouble(0); it.ringC = (int) ring.optLong(1); }
        JSONArray g = o.optJSONArray("glow");
        if (g != null) { it.glowC = (int) g.optLong(0); it.glowY = (float) g.optDouble(1); it.glowBlur = (float) g.optDouble(2); }
        it.tap = o.optInt("tap", -1);
        JSONArray cl = o.optJSONArray("cl");
        if (cl != null) it.clip = new RectF((float) cl.optDouble(0), (float) cl.optDouble(1), (float) cl.optDouble(2), (float) cl.optDouble(3));
        it.svg = o.optJSONObject("svg");
        it.img = o.has("img");
        JSONArray t = o.optJSONArray("tx");
        if (t != null) {
            it.texts = new ArrayList<>();
            for (int i = 0; i < t.length(); i++) { JSONObject s = t.optJSONObject(i); it.texts.add(new Object[] { s.optString("s"), f(s, "x"), f(s, "y"), f(s, "h") }); }
            it.fs = f(o, "fs"); it.fw = o.optInt("fw", 400); it.fc = (int) o.optLong("fc"); it.ff = o.optString("ff", "mona"); it.num = o.optBoolean("num"); it.fst = o.optString("fst", ""); it.ell = f(o, "ell");
        }
        return it;
    }
    private static float f(JSONObject o, String k) { return (float) o.optDouble(k, 0); }

    // ---------- drawing ----------
    @Override protected void onDraw(Canvas c) {
        c.save();
        c.scale(scale, scale);
        for (Item it : items) { if (it.clip != null) { c.save(); c.clipRect(it.clip); } draw(c, it); if (it.clip != null) c.restore(); }
        c.restore();
    }

    private Path round(RectF b, float[] r, float inset) {
        Path path = new Path();
        RectF x = new RectF(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset);
        float[] rr = new float[8];
        for (int i = 0; i < 4; i++) { float v = r == null ? 0 : Math.max(0, Math.min(r[i] - inset, Math.min(x.width(), x.height()) / 2)); rr[i * 2] = v; rr[i * 2 + 1] = v; }
        path.addRoundRect(x, rr, Path.Direction.CW);
        return path;
    }

    private static int alpha(int col, float o) { int a = Math.round(((col >>> 24) & 255) * o); return (a << 24) | (col & 0xffffff); }

    private void draw(Canvas c, Item it) {
        if (it.glowC != 0) {
            glowPaint.setColor(alpha(it.glowC, it.o));
            glowPaint.setMaskFilter(new BlurMaskFilter(Math.max(1, it.glowBlur / 2), BlurMaskFilter.Blur.NORMAL));
            c.save(); c.translate(0, it.glowY); c.drawPath(round(it.box, it.r, 0), glowPaint); c.restore();
        }
        if (it.bg != 0) { p.setStyle(Paint.Style.FILL); p.setColor(alpha(it.bg, it.o)); c.drawPath(round(it.box, it.r, 0), p); }
        if (it.bw > 0) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(it.bw); p.setColor(alpha(it.bc, it.o)); c.drawPath(round(it.box, it.r, it.bw / 2), p); }
        if (it.ringW > 0) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(it.ringW); p.setColor(alpha(it.ringC, it.o)); c.drawPath(round(it.box, it.r, it.ringW / 2), p); }
        if (it.img) {
            android.graphics.Bitmap logo = Look.logo(getContext());
            c.save(); c.clipPath(round(it.box, it.r, 0));
            p.setAlpha(Math.round(255 * it.o));
            c.drawBitmap(logo, null, it.box, p);
            p.setAlpha(255);
            c.restore();
        }
        if (it.svg != null) drawSvg(c, it);
        if (it.texts != null) drawText(c, it);
    }

    private void drawText(Canvas c, Item it) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(alpha(it.fc, it.o));
        p.setTextSize(it.fs);
        p.setTypeface(font(it));
        p.setFontFeatureSettings(it.num ? "'tnum'" : null);
        Paint.FontMetrics fm = p.getFontMetrics();
        for (Object[] t : it.texts) {
            float h = (float) t[3], content = fm.descent - fm.ascent;
            float base = (float) t[2] + (h - content) / 2 - fm.ascent;
            String s = (String) t[0];
            float x = (float) t[1];
            if (it.ell > 0 && p.measureText(s) > it.ell - x)                 // the website cuts long names with "…"
                s = cut(s, it.ell - x);
            c.drawText(s, x, base, p);
        }
    }

    private String cut(String s, float room) {
        int n = s.length();
        while (n > 0 && p.measureText(s.substring(0, n).trim() + "…") > room) n--;
        return s.substring(0, n).trim() + "…";
    }

    private Typeface font(Item it) {
        if ("hubot".equals(it.ff)) return Look.font(getContext(), it.fw >= 800 ? "hubot-850" : "hubot-700");
        int w = it.fw;
        String n = w >= 850 ? "mona-850" : w >= 800 ? "mona-800" : w >= 750 ? "mona-750" : w >= 700 ? "mona-700" : w >= 600 ? "mona-600" : "mona-400";
        return Look.font(getContext(), n);
    }

    private void drawSvg(Canvas c, Item it) {
        JSONArray vb = it.svg.optJSONArray("vb"), parts = it.svg.optJSONArray("p");
        if (parts == null) return;
        float vx = vb == null ? 0 : (float) vb.optDouble(0), vy = vb == null ? 0 : (float) vb.optDouble(1), vw = vb == null ? 24 : (float) vb.optDouble(2, 24), vh = vb == null ? 24 : (float) vb.optDouble(3, 24);
        float s = Math.min(it.box.width() / vw, it.box.height() / vh);
        c.save();
        c.translate(it.box.left + (it.box.width() - vw * s) / 2, it.box.top + (it.box.height() - vh * s) / 2);
        c.scale(s, s);
        c.translate(-vx, -vy);
        for (int i = 0; i < parts.length(); i++) {
            JSONObject part = parts.optJSONObject(i);
            Path path = Svg.shape(part.optString("t"), part.optJSONObject("a"));
            if (path == null) continue;
            int fill = (int) part.optLong("f", 0), stroke = (int) part.optLong("s", 0);
            if ((fill >>> 24) != 0) { p.setStyle(Paint.Style.FILL); p.setColor(alpha(fill, it.o)); c.drawPath(path, p); }
            if ((stroke >>> 24) != 0) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth((float) part.optDouble("w", 2));
                String cap = part.optString("cap"), join = part.optString("join");
                p.setStrokeCap("round".equals(cap) ? Paint.Cap.ROUND : "square".equals(cap) ? Paint.Cap.SQUARE : Paint.Cap.BUTT);
                p.setStrokeJoin("round".equals(join) ? Paint.Join.ROUND : "bevel".equals(join) ? Paint.Join.BEVEL : Paint.Join.MITER);
                p.setColor(alpha(stroke, it.o));
                c.drawPath(path, p);
            }
        }
        c.restore();
    }

    // ---------- taps: press the matching button in the call ----------
    private int hit(float x, float y) {
        float cx = x / scale, cy = y / scale;
        int found = -1;
        for (Item it : items) if (it.tap >= 0 && it.box.contains(cx, cy)) found = it.tap;   // the last one drawn is on top
        return found;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downTap = hit(e.getX(), e.getY());
                if (downTap < 0) { boolean onBar = false; float cy = e.getY() / scale; for (Item it : items) if (it.box.contains(e.getX() / scale, cy)) { onBar = true; break; } return onBar; }
                return true;
            case MotionEvent.ACTION_UP:
                int k = hit(e.getX(), e.getY());
                if (k >= 0 && k == downTap) { performClick(); web.evaluateJavascript("window.__olexMirrorTap&&__olexMirrorTap(" + k + ")", null); last = ""; }
                downTap = -1;
                return true;
            case MotionEvent.ACTION_CANCEL: downTap = -1; return true;
            default: return downTap >= 0;
        }
    }
    @Override public boolean performClick() { super.performClick(); return true; }
}
