package com.olexweb.meet;

import android.graphics.Path;
import android.graphics.RectF;

import org.json.JSONObject;

/** Turns the website's SVG icon shapes (path, circle, rect, line, polyline, polygon, ellipse) into Android paths. */
final class Svg {
    private Svg() { }

    static Path shape(String tag, JSONObject a) {
        if (a == null) return null;
        try {
            Path p = new Path();
            switch (tag) {
                case "path": return path(a.optString("d"));
                case "circle": p.addCircle(n(a, "cx"), n(a, "cy"), n(a, "r"), Path.Direction.CW); return p;
                case "ellipse": p.addOval(new RectF(n(a, "cx") - n(a, "rx"), n(a, "cy") - n(a, "ry"), n(a, "cx") + n(a, "rx"), n(a, "cy") + n(a, "ry")), Path.Direction.CW); return p;
                case "rect": {
                    float x = n(a, "x"), y = n(a, "y"), w = n(a, "width"), h = n(a, "height");
                    float rx = a.has("rx") ? n(a, "rx") : n(a, "ry"), ry = a.has("ry") ? n(a, "ry") : rx;
                    p.addRoundRect(new RectF(x, y, x + w, y + h), rx, ry, Path.Direction.CW); return p;
                }
                case "line": p.moveTo(n(a, "x1"), n(a, "y1")); p.lineTo(n(a, "x2"), n(a, "y2")); return p;
                case "polyline": case "polygon": {
                    float[] v = numbers(a.optString("points"));
                    for (int i = 0; i + 1 < v.length; i += 2) { if (i == 0) p.moveTo(v[0], v[1]); else p.lineTo(v[i], v[i + 1]); }
                    if ("polygon".equals(tag)) p.close();
                    return p;
                }
                default: return null;
            }
        } catch (Exception e) { return null; }
    }
    private static float n(JSONObject a, String k) { try { return Float.parseFloat(a.optString(k, "0")); } catch (Exception e) { return 0; } }

    private static float[] numbers(String s) {
        java.util.List<Float> out = new java.util.ArrayList<>();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("-?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?").matcher(s);
        while (m.find()) out.add(Float.parseFloat(m.group()));
        float[] v = new float[out.size()]; for (int i = 0; i < v.length; i++) v[i] = out.get(i); return v;
    }

    /** SVG path data: all commands, upper and lower case, arcs included. */
    static Path path(String d) {
        Path p = new Path();
        int i = 0, n = d.length();
        char cmd = 0;
        float x = 0, y = 0, sx = 0, sy = 0, cx = 0, cy = 0;          // current point, start of the shape, last control point
        char prev = 0;
        while (i < n) {
            char ch = d.charAt(i);
            if (Character.isWhitespace(ch) || ch == ',') { i++; continue; }
            if (Character.isLetter(ch) && ch != 'e' && ch != 'E') { cmd = ch; i++; if (cmd == 'Z' || cmd == 'z') { p.close(); x = sx; y = sy; prev = cmd; } continue; }
            int need;
            switch (Character.toUpperCase(cmd)) { case 'H': case 'V': need = 1; break; case 'M': case 'L': case 'T': need = 2; break; case 'S': case 'Q': need = 4; break; case 'C': need = 6; break; case 'A': need = 7; break; default: return p; }
            float[] v = new float[need];
            for (int k = 0; k < need; k++) {
                while (i < n && (Character.isWhitespace(d.charAt(i)) || d.charAt(i) == ',')) i++;
                if (Character.toUpperCase(cmd) == 'A' && (k == 3 || k == 4)) { v[k] = d.charAt(i) - '0'; i++; continue; }   // arc flags can be written without spaces
                int s = i;
                if (i < n && (d.charAt(i) == '-' || d.charAt(i) == '+')) i++;
                boolean dot = false;
                while (i < n) {
                    char c = d.charAt(i);
                    if (Character.isDigit(c)) i++;
                    else if (c == '.' && !dot) { dot = true; i++; }
                    else if ((c == 'e' || c == 'E') && i + 1 < n) { i++; if (d.charAt(i) == '-' || d.charAt(i) == '+') i++; }
                    else break;
                }
                v[k] = Float.parseFloat(d.substring(s, i));
            }
            boolean rel = Character.isLowerCase(cmd);
            float ox = rel ? x : 0, oy = rel ? y : 0;
            switch (Character.toUpperCase(cmd)) {
                case 'M': x = ox + v[0]; y = oy + v[1]; p.moveTo(x, y); sx = x; sy = y; cmd = rel ? 'l' : 'L'; break;
                case 'L': x = ox + v[0]; y = oy + v[1]; p.lineTo(x, y); break;
                case 'H': x = (rel ? x : 0) + v[0]; p.lineTo(x, y); break;
                case 'V': y = (rel ? y : 0) + v[0]; p.lineTo(x, y); break;
                case 'C': p.cubicTo(ox + v[0], oy + v[1], ox + v[2], oy + v[3], ox + v[4], oy + v[5]); cx = ox + v[2]; cy = oy + v[3]; x = ox + v[4]; y = oy + v[5]; break;
                case 'S': {
                    float c1x = "CcSs".indexOf(prev) >= 0 ? 2 * x - cx : x, c1y = "CcSs".indexOf(prev) >= 0 ? 2 * y - cy : y;
                    p.cubicTo(c1x, c1y, ox + v[0], oy + v[1], ox + v[2], oy + v[3]); cx = ox + v[0]; cy = oy + v[1]; x = ox + v[2]; y = oy + v[3]; break;
                }
                case 'Q': p.quadTo(ox + v[0], oy + v[1], ox + v[2], oy + v[3]); cx = ox + v[0]; cy = oy + v[1]; x = ox + v[2]; y = oy + v[3]; break;
                case 'T': {
                    float qx = "QqTt".indexOf(prev) >= 0 ? 2 * x - cx : x, qy = "QqTt".indexOf(prev) >= 0 ? 2 * y - cy : y;
                    p.quadTo(qx, qy, ox + v[0], oy + v[1]); cx = qx; cy = qy; x = ox + v[0]; y = oy + v[1]; break;
                }
                case 'A': { float ex = ox + v[5], ey = oy + v[6]; arc(p, x, y, v[0], v[1], v[2], v[3] != 0, v[4] != 0, ex, ey); x = ex; y = ey; break; }
                default: break;
            }
            prev = cmd;
        }
        return p;
    }

    // an elliptical arc as cubic curves (the SVG specification's endpoint to centre conversion)
    private static void arc(Path p, float x1, float y1, float rx, float ry, float angle, boolean large, boolean sweep, float x2, float y2) {
        if (rx == 0 || ry == 0) { p.lineTo(x2, y2); return; }
        if (x1 == x2 && y1 == y2) return;
        double phi = Math.toRadians(angle), cos = Math.cos(phi), sin = Math.sin(phi);
        double dx = (x1 - x2) / 2.0, dy = (y1 - y2) / 2.0;
        double x1p = cos * dx + sin * dy, y1p = -sin * dx + cos * dy;
        double arx = Math.abs(rx), ary = Math.abs(ry);
        double lam = (x1p * x1p) / (arx * arx) + (y1p * y1p) / (ary * ary);
        if (lam > 1) { arx *= Math.sqrt(lam); ary *= Math.sqrt(lam); }
        double num = arx * arx * ary * ary - arx * arx * y1p * y1p - ary * ary * x1p * x1p, den = arx * arx * y1p * y1p + ary * ary * x1p * x1p;
        double co = Math.sqrt(Math.max(0, num / den)) * (large == sweep ? -1 : 1);
        double cxp = co * arx * y1p / ary, cyp = -co * ary * x1p / arx;
        double ccx = cos * cxp - sin * cyp + (x1 + x2) / 2.0, ccy = sin * cxp + cos * cyp + (y1 + y2) / 2.0;
        double t1 = Math.atan2((y1p - cyp) / ary, (x1p - cxp) / arx), t2 = Math.atan2((-y1p - cyp) / ary, (-x1p - cxp) / arx);
        double dt = t2 - t1;
        if (sweep && dt < 0) dt += 2 * Math.PI; else if (!sweep && dt > 0) dt -= 2 * Math.PI;
        int segs = (int) Math.ceil(Math.abs(dt) / (Math.PI / 2));
        double step = dt / segs, k = 4.0 / 3.0 * Math.tan(step / 4);
        double t = t1;
        for (int s = 0; s < segs; s++) {
            double c1 = Math.cos(t), s1 = Math.sin(t), c2 = Math.cos(t + step), s2 = Math.sin(t + step);
            double ax = arx * (c1 - k * s1), ay = ary * (s1 + k * c1), bx = arx * (c2 + k * s2), by = ary * (s2 - k * c2), ex = arx * c2, ey = ary * s2;
            p.cubicTo((float) (ccx + cos * ax - sin * ay), (float) (ccy + sin * ax + cos * ay), (float) (ccx + cos * bx - sin * by), (float) (ccy + sin * bx + cos * by), (float) (ccx + cos * ex - sin * ey), (float) (ccy + sin * ex + cos * ey));
            t += step;
        }
    }
}
