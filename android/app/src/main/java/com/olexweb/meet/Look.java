package com.olexweb.meet;

import android.content.Context;
import android.graphics.BitmapFactory;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The website's look for the app's own screens: the same fonts (Mona Sans and Hubot Sans), colours, rounded boxes,
 * gradients and line icons as the Meet pages on a phone, so the app and the website look the same.
 */
final class Look {
    private Look() { }

    // the Meet website's colours: these change with the light or dark look (the website's sun button)
    static int BG, BG2, CARD, CARD2, FG, DIM, FAINT, LINE, LINE2, LINK, CHIP, T3, T3LINE;
    static boolean light;
    static final int G = 0xff8fe36a, INK = 0xff0e1a0b, MINT = 0xffc9f2a8, CORAL = 0xffef7a6a, SUN = 0xffe9c46a, WHITE = 0xffffffff;
    static { theme(false); }

    /** The website's [data-theme] colours. */
    static void theme(boolean isLight) {
        light = isLight;
        if (isLight) {
            BG = 0xfff7f5f0; BG2 = 0xffefece5; CARD = 0xffffffff; CARD2 = 0xfff6f4ee; FG = 0xff0a0b0a;
            DIM = Color.argb(153, 10, 11, 10); FAINT = Color.argb(107, 10, 11, 10); LINE = Color.argb(20, 10, 11, 10); LINE2 = Color.argb(38, 10, 11, 10);
            LINK = 0xff2f7a1c; CHIP = Color.argb(26, 47, 122, 28); T3 = 0xffffffff; T3LINE = Color.argb(26, 10, 11, 10);
        } else {
            BG = 0xff0a0b0a; BG2 = 0xff0d0f0d; CARD = 0xff121512; CARD2 = 0xff171b17; FG = 0xfff2efe9;
            DIM = Color.argb(158, 244, 242, 238); FAINT = Color.argb(102, 244, 242, 238); LINE = Color.argb(20, 242, 239, 233); LINE2 = Color.argb(38, 242, 239, 233);
            LINK = G; CHIP = Color.argb(36, 143, 227, 106); T3 = 0xff0a0b0a; T3LINE = 0;
        }
    }

    static int a(float alpha, int rgb) { return (Math.round(alpha * 255) << 24) | (rgb & 0xffffff); }

    static float px(Context c, float dp) { return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, c.getResources().getDisplayMetrics()); }
    static int dp(Context c, float dp) { return Math.round(px(c, dp)); }

    // ---------- fonts ----------
    private static final Map<String, Typeface> FONTS = new HashMap<>();
    /** mona-400/600/700/750/800/850, hubot-700 (110% wide), hubot-700w (112%), hubot-850 (112%). */
    static Typeface font(Context c, String name) {
        Typeface t = FONTS.get(name);
        if (t == null) {
            try { t = Typeface.createFromAsset(c.getAssets(), "fonts/" + name + ".ttf"); } catch (Exception e) { t = Typeface.DEFAULT; }
            FONTS.put(name, t);
        }
        return t;
    }

    /** Text like the website's: size and line height in CSS pixels, letter spacing in pixels. */
    static TextView text(Context c, CharSequence s, float size, String font, int color, float lineHeight, float spacing) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTypeface(font(c, font));
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        if (spacing != 0) t.setLetterSpacing(spacing / size);
        lineHeight(t, lineHeight <= 0 ? size * 1.5f : lineHeight);
        return t;
    }
    static TextView text(Context c, CharSequence s, float size, String font, int color) { return text(c, s, size, font, color, 0, 0); }

    /** CSS line-height: the text sits in the middle of each line. */
    static void lineHeight(TextView t, float lh) {
        Paint.FontMetrics fm = t.getPaint().getFontMetrics();
        float natural = fm.descent - fm.ascent, want = px(t.getContext(), lh), extra = want - natural;
        t.setLineSpacing(extra, 1f);
        if (extra < 0) {
            // tighter than the letters themselves (headings): keep the whole letters (g, y, commas) inside the text and
            // pull the neighbours closer instead, so the spacing is the website's
            t.setPadding(t.getPaddingLeft(), 0, t.getPaddingRight(), 0);
            int top = Math.round(extra / 2), bottom = Math.round(extra) - top;
            t.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View v) {
                    v.removeOnAttachStateChangeListener(this);
                    if (v.getLayoutParams() instanceof android.view.ViewGroup.MarginLayoutParams) {
                        android.view.ViewGroup.MarginLayoutParams m = (android.view.ViewGroup.MarginLayoutParams) v.getLayoutParams();
                        m.topMargin += top; m.bottomMargin += bottom; v.setLayoutParams(m);
                    }
                }
                @Override public void onViewDetachedFromWindow(View v) { }
            });
            return;
        }
        int half = Math.round(extra / 2);
        t.setPadding(t.getPaddingLeft(), half, t.getPaddingRight(), Math.round(extra) - half);
    }

    // ---------- boxes (background, gradients, border, round corners, glow) ----------
    static final class Box extends Drawable {
        private final Context c;
        int fill; int[] grad; float[] stops; float angle = 135;
        int border; float bw = 1;
        float[] radii = new float[4];                 // top-left, top-right, bottom-right, bottom-left (dp)
        final List<float[]> radials = new ArrayList<>();  // cx, cy (0..1), rx, ry (dp), stop (0..1)
        final List<Integer> radialColors = new ArrayList<>();
        int decor; float decorSize = 110, decorOff = 30;  // the soft circle in the corner of the Home tiles
        boolean dots;                                 // the speckles on the Home greeting
        int shadow; float sBlur, sDy;                 // box-shadow: 0 dy blur colour
        boolean oval;
        float sweep = -1; int sweepOn, sweepOff;      // conic ring (level)
        float inset;                                  // draw the box this far inside (room for a glow around it)

        Box(Context c) { this.c = c; }
        Box fill(int f) { fill = f; return this; }
        Box grad(float angle, int... colors) { this.angle = angle; grad = colors; return this; }
        Box stops(float... s) { stops = s; return this; }
        Box border(int col) { border = col; return this; }
        Box border(int col, float w) { border = col; bw = w; return this; }
        Box r(float all) { radii = new float[] { all, all, all, all }; return this; }
        Box r(float tl, float tr, float br, float bl) { radii = new float[] { tl, tr, br, bl }; return this; }
        Box radial(float cx, float cy, float rx, float ry, int col, float stop) { radials.add(new float[] { cx, cy, rx, ry, stop }); radialColors.add(col); return this; }
        Box decor(int col) { decor = col; return this; }
        Box dots() { dots = true; return this; }
        Box shadow(int col, float dy, float blur) { shadow = col; sDy = dy; sBlur = blur; return this; }
        Box oval() { oval = true; return this; }
        Box ring(float pct, int on, int off) { sweep = pct; sweepOn = on; sweepOff = off; return this; }
        Box inset(float dp) { inset = dp; return this; }
        /** Puts this box behind a view (a glow needs the view drawn without the hardware's shortcuts). */
        <V extends View> V on(V v) { v.setBackground(this); if (shadow != 0) v.setLayerType(View.LAYER_TYPE_SOFTWARE, null); return v; }

        private Path shape(RectF r) {
            Path p = new Path();
            if (oval) { p.addOval(r, Path.Direction.CW); return p; }
            float[] rr = new float[8];
            for (int i = 0; i < 4; i++) { float v = Math.min(px(c, radii[i]), Math.min(r.width(), r.height()) / 2); rr[i * 2] = v; rr[i * 2 + 1] = v; }
            p.addRoundRect(r, rr, Path.Direction.CW);
            return p;
        }

        @Override public void draw(Canvas cv) {
            Rect b = getBounds();
            RectF r = new RectF(b);
            r.inset(px(c, inset), px(c, inset));
            Path p = shape(r);
            Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);
            if (shadow != 0) {
                Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG);
                sp.setColor(shadow);
                sp.setMaskFilter(new BlurMaskFilter(Math.max(1, px(c, sBlur) / 2), BlurMaskFilter.Blur.NORMAL));
                cv.save(); cv.translate(0, px(c, sDy)); cv.drawPath(p, sp); cv.restore();
            }
            cv.save();
            cv.clipPath(p);
            if (sweep >= 0) {
                float cx = r.centerX(), cy = r.centerY();
                SweepGradient sg = new SweepGradient(cx, cy, new int[] { sweepOn, sweepOn, sweepOff, sweepOff }, new float[] { 0, sweep / 100f, sweep / 100f, 1 });
                Matrix m = new Matrix(); m.setRotate(-90, cx, cy); sg.setLocalMatrix(m);
                pt.setColor(0xff000000); pt.setShader(sg); cv.drawRect(r, pt); pt.setShader(null);
            }
            if (fill != 0) { pt.setColor(fill); cv.drawRect(r, pt); }
            if (grad != null) {
                // CSS linear-gradient(angle): 0deg points up, 90deg right; the line is long enough to reach the corners
                double rad = Math.toRadians(angle);
                float dx = (float) Math.sin(rad), dy = (float) -Math.cos(rad);
                float half = (Math.abs(r.width() * dx) + Math.abs(r.height() * dy)) / 2;
                float cx = r.centerX(), cy = r.centerY();
                pt.setColor(0xff000000);
                pt.setShader(new LinearGradient(cx - dx * half, cy - dy * half, cx + dx * half, cy + dy * half, grad, stops, Shader.TileMode.CLAMP));
                cv.drawRect(r, pt); pt.setShader(null);
            }
            if (dots) {
                pt.setColor(a(0.18f, WHITE));
                float step = px(c, 120), rad = px(c, 1.2f), o = px(c, 2);
                for (float y = r.top + o; y < r.bottom; y += step) for (float x = r.left + o; x < r.right; x += step) cv.drawCircle(x, y, rad, pt);
            }
            if (decor != 0) {
                pt.setColor(decor);
                float s = px(c, decorSize), off = px(c, decorOff);
                cv.drawOval(new RectF(r.right + off - s, r.bottom + off - s, r.right + off, r.bottom + off), pt);
            }
            for (int i = radials.size() - 1; i >= 0; i--) {
                float[] g = radials.get(i);
                float cx = r.left + g[0] * r.width(), cy = r.top + g[1] * r.height(), rx = px(c, g[2]), ry = px(c, g[3]);
                int col = radialColors.get(i);
                RadialGradient rg = new RadialGradient(0, 0, rx, new int[] { col, col & 0xffffff }, new float[] { 0, g[4] }, Shader.TileMode.CLAMP);
                Matrix m = new Matrix(); m.setScale(1, ry / rx); m.postTranslate(cx, cy); rg.setLocalMatrix(m);
                pt.setColor(0xff000000); pt.setShader(rg); cv.drawRect(r, pt); pt.setShader(null);
            }
            cv.restore();
            if (border != 0) {
                float w = px(c, bw);
                RectF in = new RectF(r); in.inset(w / 2, w / 2);
                Path bp = new Path();
                if (oval) bp.addOval(in, Path.Direction.CW);
                else { float[] rr = new float[8]; for (int i = 0; i < 4; i++) { float v = Math.max(0, Math.min(px(c, radii[i]), Math.min(r.width(), r.height()) / 2) - w / 2); rr[i * 2] = v; rr[i * 2 + 1] = v; } bp.addRoundRect(in, rr, Path.Direction.CW); }
                Paint bpnt = new Paint(Paint.ANTI_ALIAS_FLAG);
                bpnt.setStyle(Paint.Style.STROKE); bpnt.setStrokeWidth(w); bpnt.setColor(border);
                cv.drawPath(bp, bpnt);
            }
        }
        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter cf) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
    static Box box(Context c) { return new Box(c); }

    /**
     * A box-shadow that spills outside a view (the website's glows under green buttons and tiles): the view goes in a
     * holder that is bigger by the blur on every side and draws the shadow; the holder's negative margins keep the
     * layout exactly where it was.
     */
    static android.widget.FrameLayout glow(View v, int color, float dy, float blur, float radius) {
        android.widget.FrameLayout f = new android.widget.FrameLayout(v.getContext());
        int p = dp(v.getContext(), blur);
        f.setPadding(p, p, p, p);
        box(v.getContext()).r(radius).shadow(color, dy, blur).inset(blur).on(f);
        f.addView(v, new android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        f.setTag(Pops.R_GLOWHOLD, Boolean.TRUE);
        return f;
    }
    /** Layout for a glow holder: the size of the view inside, pulled out by the blur on every side. */
    static android.widget.LinearLayout.LayoutParams glowLp(Context c, int w, int h, float weight, float blur) {
        int p = dp(c, blur);
        android.widget.LinearLayout.LayoutParams l = new android.widget.LinearLayout.LayoutParams(w > 0 ? w + 2 * p : w, h > 0 ? h + 2 * p : h, weight);
        l.leftMargin = -p; l.rightMargin = -p; l.topMargin = -p; l.bottomMargin = -p;
        return l;
    }

    // ---------- icons ----------
    /** One of the website's line icons, drawn at a size (dp) with a colour; stroke 1.9 on a 24 grid, round ends. */
    static final class Icon extends Drawable {
        private final List<Path> paths = new ArrayList<>(); private final List<Integer> fills = new ArrayList<>();
        private final Context c; private final int size; private int color; private final boolean filled; private final float stroke;
        Icon(Context c, String name, int sizeDp, int color, float stroke) {
            this.c = c; this.size = dp(c, sizeDp); this.color = color; this.stroke = stroke;
            String[] logo = IconData.logo(name);
            filled = logo.length > 0;
            if (filled) for (int i = 0; i + 1 < logo.length; i += 2) { fills.add(logo[i].isEmpty() ? 0 : Color.parseColor(logo[i])); paths.add(parse(logo[i + 1])); }
            else for (String d : IconData.line(name)) { paths.add(parse(d)); fills.add(0); }
        }
        Icon color(int col) { color = col; invalidateSelf(); return this; }
        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }
        @Override public void draw(Canvas cv) {
            Rect b = getBounds();
            float s = Math.min(b.width(), b.height()) / 24f;
            cv.save();
            cv.translate(b.left + (b.width() - 24 * s) / 2, b.top + (b.height() - 24 * s) / 2);
            cv.scale(s, s);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            for (int i = 0; i < paths.size(); i++) {
                if (filled) { p.setStyle(Paint.Style.FILL); p.setColor(fills.get(i) == 0 ? color : fills.get(i)); }
                else { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(stroke); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND); p.setColor(color); }
                cv.drawPath(paths.get(i), p);
            }
            cv.restore();
        }
        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter cf) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

        // "M x y", "L x y", "C x1 y1 x2 y2 x y", "Z" (absolute, from the website's SVG)
        static Path parse(String d) {
            Path p = new Path();
            int i = 0, n = d.length();
            char cmd = 'M';
            float[] v = new float[6];
            while (i < n) {
                char ch = d.charAt(i);
                if (Character.isLetter(ch)) { cmd = ch; i++; if (cmd == 'Z') p.close(); continue; }
                int need = cmd == 'C' ? 6 : 2;
                for (int k = 0; k < need; k++) {
                    while (i < n && (d.charAt(i) == ' ' || d.charAt(i) == ',')) i++;
                    int s = i;
                    if (i < n && d.charAt(i) == '-') i++;
                    while (i < n && (Character.isDigit(d.charAt(i)) || d.charAt(i) == '.')) i++;
                    v[k] = Float.parseFloat(d.substring(s, i));
                }
                if (cmd == 'M') { p.moveTo(v[0], v[1]); cmd = 'L'; }
                else if (cmd == 'L') p.lineTo(v[0], v[1]);
                else p.cubicTo(v[0], v[1], v[2], v[3], v[4], v[5]);
                while (i < n && d.charAt(i) == ' ') i++;
            }
            return p;
        }
    }
    static Icon icon(Context c, String name, int sizeDp, int color) { return new Icon(c, name, sizeDp, color, 1.9f); }

    /** A view that shows one icon in the middle of a rounded square (the website's .ni / .ti / .ib). */
    static View iconBox(Context c, String name, int boxDp, int iconDp, int iconColor, Box bg) {
        View v = new View(c) {
            final Icon ic = icon(c, name, iconDp, iconColor);
            @Override protected void onDraw(Canvas cv) {
                super.onDraw(cv);
                int s = dp(c, iconDp), l = (getWidth() - s) / 2, t = (getHeight() - s) / 2;
                ic.setBounds(l, t, l + s, t + s); ic.draw(cv);
            }
        };
        v.setWillNotDraw(false);
        if (bg != null) bg.on(v);
        v.setMinimumWidth(dp(c, boxDp)); v.setMinimumHeight(dp(c, boxDp));
        return v;
    }

    /** The Meet logo (the same picture as the website's /meet/logo-96.png). */
    static Bitmap logo(Context c) {
        try { return BitmapFactory.decodeStream(c.getAssets().open("logo.png")); } catch (Exception e) { return null; }
    }

    static void center(TextView t) { t.setGravity(Gravity.CENTER); }
}
