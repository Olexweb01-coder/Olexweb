// Background blur: Meet's own selfie model (the website's selfie_segmenter.tflite, turned into a list of steps by
// tools/seg/convert.py), run on the phone itself. 256x256 picture in (RGB, 0..1), 256x256 "how sure this is the
// person" out. No outside library, nothing sent anywhere.
#include <jni.h>
#include <math.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

typedef struct { int isConst, id, n, h, w, c; } Ref;
typedef struct { int op, nin; Ref in[3]; int out, on, oh, ow, oc; int pad, sw, sh, act, extra; } Step;
typedef struct { int nslots, nconst, nsteps, result; float **slot; float **cst; Step *steps; } Net;

static int rd(const uint8_t **p) { int v; memcpy(&v, *p, 4); *p += 4; return v; }
static float *ptr(Net *n, Ref r) { return r.isConst ? n->cst[r.id] : n->slot[r.id]; }
static void act(float *x, int k, int a) { if (a == 1) for (int i = 0; i < k; i++) if (x[i] < 0) x[i] = 0; }
// SAME padding: as TensorFlow places it (the extra row/column at the end)
static int padOf(int in, int out, int k, int s, int same) { if (!same) return 0; int t = (out - 1) * s + k - in; return t > 0 ? t / 2 : 0; }

static void conv(Net *n, Step *s) {
    const float *x = ptr(n, s->in[0]), *w = ptr(n, s->in[1]), *b = ptr(n, s->in[2]); float *y = n->slot[s->out];
    int H = s->in[0].h, W = s->in[0].w, C = s->in[0].c, O = s->in[1].n, KH = s->in[1].h, KW = s->in[1].w;
    int pt = padOf(H, s->oh, KH, s->sh, s->pad == 0), pl = padOf(W, s->ow, KW, s->sw, s->pad == 0);
    if (KH == 1 && KW == 1 && s->sw == 1 && s->sh == 1) {               // 1x1: most of the work
        int P = s->oh * s->ow;
        for (int p = 0; p < P; p++) {
            const float *xi = x + (size_t) p * C; float *yo = y + (size_t) p * O;
            for (int o = 0; o < O; o++) { const float *wo = w + (size_t) o * C; float a = b[o]; for (int c = 0; c < C; c++) a += xi[c] * wo[c]; yo[o] = a; }
        }
    } else {
        for (int oy = 0; oy < s->oh; oy++) for (int ox = 0; ox < s->ow; ox++) {
            float *yo = y + ((size_t) oy * s->ow + ox) * O;
            for (int o = 0; o < O; o++) yo[o] = b[o];
            for (int ky = 0; ky < KH; ky++) { int iy = oy * s->sh + ky - pt; if (iy < 0 || iy >= H) continue;
                for (int kx = 0; kx < KW; kx++) { int ix = ox * s->sw + kx - pl; if (ix < 0 || ix >= W) continue;
                    const float *xi = x + ((size_t) iy * W + ix) * C;
                    for (int o = 0; o < O; o++) { const float *wo = w + (((size_t) o * KH + ky) * KW + kx) * C; float a = 0; for (int c = 0; c < C; c++) a += xi[c] * wo[c]; yo[o] += a; } } }
        }
    }
    act(y, s->oh * s->ow * O, s->act);
}
static void dwconv(Net *n, Step *s) {
    const float *x = ptr(n, s->in[0]), *w = ptr(n, s->in[1]), *b = ptr(n, s->in[2]); float *y = n->slot[s->out];
    int H = s->in[0].h, W = s->in[0].w, C = s->in[0].c, KH = s->in[1].h, KW = s->in[1].w;
    int pt = padOf(H, s->oh, KH, s->sh, s->pad == 0), pl = padOf(W, s->ow, KW, s->sw, s->pad == 0);
    for (int oy = 0; oy < s->oh; oy++) for (int ox = 0; ox < s->ow; ox++) {
        float *yo = y + ((size_t) oy * s->ow + ox) * C;
        for (int c = 0; c < C; c++) yo[c] = b[c];
        for (int ky = 0; ky < KH; ky++) { int iy = oy * s->sh + ky - pt; if (iy < 0 || iy >= H) continue;
            for (int kx = 0; kx < KW; kx++) { int ix = ox * s->sw + kx - pl; if (ix < 0 || ix >= W) continue;
                const float *xi = x + ((size_t) iy * W + ix) * C, *wk = w + ((size_t) ky * KW + kx) * C;
                for (int c = 0; c < C; c++) yo[c] += xi[c] * wk[c]; } }
    }
    act(y, s->oh * s->ow * C, s->act);
}
// a + b, or a * b, where b may be one value per channel
static void binop(Net *n, Step *s, int mul) {
    const float *a = ptr(n, s->in[0]), *b = ptr(n, s->in[1]); float *y = n->slot[s->out];
    int P = s->oh * s->ow, C = s->oc, bn = s->in[1].h * s->in[1].w, an = s->in[0].h * s->in[0].w;
    if (an < bn) { const float *t = a; a = b; b = t; int q = an; an = bn; bn = q; }
    for (int p = 0; p < P; p++) for (int c = 0; c < C; c++) { float u = a[(size_t) p * C + c], v = b[(bn == 1 ? 0 : (size_t) p * C) + c]; y[(size_t) p * C + c] = mul ? u * v : u + v; }
    act(y, P * C, s->act);
}
static void meanAll(Net *n, Step *s) {
    const float *x = ptr(n, s->in[0]); float *y = n->slot[s->out]; int P = s->in[0].h * s->in[0].w, C = s->in[0].c;
    for (int c = 0; c < C; c++) { double a = 0; for (int p = 0; p < P; p++) a += x[(size_t) p * C + c]; y[c] = (float) (a / P); }
}
// bilinear, half-pixel centres (TensorFlow's)
static void resize(Net *n, Step *s) {
    const float *x = ptr(n, s->in[0]); float *y = n->slot[s->out]; int H = s->in[0].h, W = s->in[0].w, C = s->in[0].c;
    float fy = (float) H / s->oh, fx = (float) W / s->ow;
    for (int oy = 0; oy < s->oh; oy++) {
        float sy = (oy + 0.5f) * fy - 0.5f; int y0 = (int) floorf(sy); float dy = sy - y0; int y1 = y0 + 1; if (y0 < 0) y0 = 0; if (y1 > H - 1) y1 = H - 1; if (y0 > H - 1) y0 = H - 1;
        for (int ox = 0; ox < s->ow; ox++) {
            float sx = (ox + 0.5f) * fx - 0.5f; int x0 = (int) floorf(sx); float dx = sx - x0; int x1 = x0 + 1; if (x0 < 0) x0 = 0; if (x1 > W - 1) x1 = W - 1; if (x0 > W - 1) x0 = W - 1;
            const float *a = x + ((size_t) y0 * W + x0) * C, *b = x + ((size_t) y0 * W + x1) * C, *c = x + ((size_t) y1 * W + x0) * C, *d = x + ((size_t) y1 * W + x1) * C;
            float *o = y + ((size_t) oy * s->ow + ox) * C;
            for (int k = 0; k < C; k++) { float top = a[k] + (b[k] - a[k]) * dx, bot = c[k] + (d[k] - c[k]) * dx; o[k] = top + (bot - top) * dy; }
        }
    }
}
// MediaPipe's Convolution2DTransposeBias (here: 2x2, step 2, so each input pixel makes its own 2x2 block)
static void upconv(Net *n, Step *s) {
    const float *x = ptr(n, s->in[0]), *w = ptr(n, s->in[1]), *b = ptr(n, s->in[2]); float *y = n->slot[s->out];
    int H = s->in[0].h, W = s->in[0].w, C = s->in[0].c, O = s->in[1].n, KH = s->in[1].h, KW = s->in[1].w;
    int pt = padOf(s->oh, H, KH, s->sh, s->pad == 0), pl = padOf(s->ow, W, KW, s->sw, s->pad == 0);   // as for a forward step from out to in
    for (int i = 0; i < s->oh * s->ow; i++) for (int o = 0; o < O; o++) y[(size_t) i * O + o] = b[o];
    for (int iy = 0; iy < H; iy++) for (int ix = 0; ix < W; ix++) {
        const float *xi = x + ((size_t) iy * W + ix) * C;
        for (int ky = 0; ky < KH; ky++) { int oy = iy * s->sh + ky - pt; if (oy < 0 || oy >= s->oh) continue;
            for (int kx = 0; kx < KW; kx++) { int ox = ix * s->sw + kx - pl; if (ox < 0 || ox >= s->ow) continue;
                for (int o = 0; o < O; o++) { const float *wk = w + (((size_t) o * KH + ky) * KW + kx) * C; float a = 0; for (int c = 0; c < C; c++) a += xi[c] * wk[c]; y[((size_t) oy * s->ow + ox) * O + o] += a; } } }
    }
}

Net *seg_load(const uint8_t *p, size_t len) {
    if (len < 20 || memcmp(p, "MSEG", 4)) return NULL;
    p += 4; Net *n = calloc(1, sizeof(Net));
    n->nslots = rd(&p); n->nconst = rd(&p); n->nsteps = rd(&p); n->result = rd(&p);
    n->slot = calloc(n->nslots, sizeof(float *)); n->cst = calloc(n->nconst, sizeof(float *)); n->steps = calloc(n->nsteps, sizeof(Step));
    for (int i = 0; i < n->nslots; i++) n->slot[i] = malloc((size_t) rd(&p) * 4);
    for (int i = 0; i < n->nconst; i++) { int k = rd(&p); n->cst[i] = malloc((size_t) k * 4); memcpy(n->cst[i], p, (size_t) k * 4); p += (size_t) k * 4; }
    for (int i = 0; i < n->nsteps; i++) {
        Step *s = &n->steps[i]; s->op = rd(&p); s->nin = rd(&p);
        for (int k = 0; k < s->nin; k++) { Ref *r = &s->in[k]; r->isConst = rd(&p); r->id = rd(&p); r->n = rd(&p); r->h = rd(&p); r->w = rd(&p); r->c = rd(&p); }
        s->out = rd(&p); s->on = rd(&p); s->oh = rd(&p); s->ow = rd(&p); s->oc = rd(&p);
        s->pad = rd(&p); s->sw = rd(&p); s->sh = rd(&p); s->act = rd(&p); s->extra = rd(&p);
    }
    return n;
}
/** rgb: 256*256*3 floats 0..1; out: 256*256 */
void seg_run(Net *n, const float *rgb, float *out) {
    memcpy(n->slot[0], rgb, 256 * 256 * 3 * 4);
    for (int i = 0; i < n->nsteps; i++) {
        Step *s = &n->steps[i]; int k = s->oh * s->ow * s->oc; float *y = n->slot[s->out]; const float *x = ptr(n, s->in[0]);
        switch (s->op) {
            case 1: conv(n, s); break;
            case 2: dwconv(n, s); break;
            case 3: for (int j = 0; j < k; j++) y[j] = x[j] > 0 ? x[j] : 0; break;
            case 4: for (int j = 0; j < k; j++) { float v = x[j], r = v + 3; r = r < 0 ? 0 : r > 6 ? 6 : r; y[j] = v * r / 6; } break;
            case 5: for (int j = 0; j < k; j++) y[j] = 1 / (1 + expf(-x[j])); break;
            case 6: binop(n, s, 0); break;
            case 7: binop(n, s, 1); break;
            case 8: meanAll(n, s); break;
            case 9: resize(n, s); break;
            case 10: upconv(n, s); break;
        }
    }
    memcpy(out, n->slot[n->result], 256 * 256 * 4);
}
void seg_free(Net *n) { if (!n) return; for (int i = 0; i < n->nslots; i++) free(n->slot[i]); for (int i = 0; i < n->nconst; i++) free(n->cst[i]); free(n->slot); free(n->cst); free(n->steps); free(n); }

JNIEXPORT jlong JNICALL Java_com_olexweb_meet_app_call_Blur_load(JNIEnv *env, jclass cls, jbyteArray model) {
    jsize len = (*env)->GetArrayLength(env, model); jbyte *b = (*env)->GetByteArrayElements(env, model, NULL);
    Net *n = seg_load((const uint8_t *) b, (size_t) len);
    (*env)->ReleaseByteArrayElements(env, model, b, JNI_ABORT);
    return (jlong) (intptr_t) n;
}
JNIEXPORT void JNICALL Java_com_olexweb_meet_app_call_Blur_run(JNIEnv *env, jclass cls, jlong h, jfloatArray rgb, jfloatArray out) {
    Net *n = (Net *) (intptr_t) h; if (!n) return;
    jfloat *i = (*env)->GetFloatArrayElements(env, rgb, NULL), *o = (*env)->GetFloatArrayElements(env, out, NULL);
    seg_run(n, i, o);
    (*env)->ReleaseFloatArrayElements(env, rgb, i, JNI_ABORT); (*env)->ReleaseFloatArrayElements(env, out, o, 0);
}
JNIEXPORT void JNICALL Java_com_olexweb_meet_app_call_Blur_free(JNIEnv *env, jclass cls, jlong h) { seg_free((Net *) (intptr_t) h); }

// ---------- the camera picture: the model's input from it, and the blurred background behind the person ----------
// rot: the picture's turn (0, 90, 180, 270) to stand upright, as the camera reports it. (u, v) are upright places
// 0..1, (x, y) places in the picture as it arrives.
static void toPic(int rot, float u, float v, int w, int h, float *x, float *y) {
    switch (rot) {
        case 90: *x = v * w; *y = (1 - u) * h; break;
        case 180: *x = (1 - u) * w; *y = (1 - v) * h; break;
        case 270: *x = (1 - v) * w; *y = u * h; break;
        default: *x = u * w; *y = v * h;
    }
}
static void toUp(int rot, float x, float y, int w, int h, float *u, float *v) {
    float a = x / w, b = y / h;
    switch (rot) {
        case 90: *u = 1 - b; *v = a; break;
        case 180: *u = 1 - a; *v = 1 - b; break;
        case 270: *u = b; *v = 1 - a; break;
        default: *u = a; *v = b;
    }
}
static inline float px(const uint8_t *p, int stride, int w, int h, float x, float y) {   // bilinear
    x -= 0.5f; y -= 0.5f; if (x < 0) x = 0; if (y < 0) y = 0; if (x > w - 1) x = w - 1; if (y > h - 1) y = h - 1;
    int x0 = (int) x, y0 = (int) y, x1 = x0 + 1 < w ? x0 + 1 : x0, y1 = y0 + 1 < h ? y0 + 1 : y0; float fx = x - x0, fy = y - y0;
    float a = p[y0 * stride + x0], b = p[y0 * stride + x1], c = p[y1 * stride + x0], d = p[y1 * stride + x1];
    return (a + (b - a) * fx) + ((c + (d - c) * fx) - (a + (b - a) * fx)) * fy;
}
/** the upright picture, 256x256 RGB 0..1, as the browser hands MediaPipe a camera frame (BT.601, video range) */
void blur_prep(const uint8_t *Y, int sy, const uint8_t *U, int su, const uint8_t *V, int sv, int w, int h, int rot, float *rgb) {
    for (int j = 0; j < 256; j++) for (int i = 0; i < 256; i++) {
        float x, y; toPic(rot, (i + 0.5f) / 256, (j + 0.5f) / 256, w, h, &x, &y);
        float yy = px(Y, sy, w, h, x, y) - 16, uu = px(U, su, (w + 1) / 2, (h + 1) / 2, x / 2, y / 2) - 128, vv = px(V, sv, (w + 1) / 2, (h + 1) / 2, x / 2, y / 2) - 128;
        float r = 1.164f * yy + 1.596f * vv, g = 1.164f * yy - 0.392f * uu - 0.813f * vv, b = 1.164f * yy + 2.017f * uu;
        float *o = rgb + ((size_t) j * 256 + i) * 3;
        o[0] = (r < 0 ? 0 : r > 255 ? 255 : r) / 255; o[1] = (g < 0 ? 0 : g > 255 ? 255 : g) / 255; o[2] = (b < 0 ? 0 : b > 255 ? 255 : b) / 255;
    }
}
// a soft blur of one plane: a quarter-size copy, three box passes (close to a Gaussian), sized back up
static uint8_t *bufA, *bufB; static int bufN;
static void boxH(const uint8_t *s, uint8_t *d, int w, int h, int r) {
    for (int y = 0; y < h; y++) { const uint8_t *a = s + y * w; uint8_t *o = d + y * w; int acc = 0, n = 2 * r + 1;
        for (int k = -r; k <= r; k++) acc += a[k < 0 ? 0 : k >= w ? w - 1 : k];
        for (int x = 0; x < w; x++) { o[x] = (uint8_t) ((acc + n / 2) / n); int add = x + r + 1, sub = x - r; acc += a[add >= w ? w - 1 : add] - a[sub < 0 ? 0 : sub]; } }
}
static void boxV(const uint8_t *s, uint8_t *d, int w, int h, int r) {
    for (int x = 0; x < w; x++) { int acc = 0, n = 2 * r + 1;
        for (int k = -r; k <= r; k++) acc += s[(k < 0 ? 0 : k >= h ? h - 1 : k) * w + x];
        for (int y = 0; y < h; y++) { d[y * w + x] = (uint8_t) ((acc + n / 2) / n); int add = y + r + 1, sub = y - r; acc += s[(add >= h ? h - 1 : add) * w + x] - s[(sub < 0 ? 0 : sub) * w + x]; } }
}
/**
 * sigma: how soft, in the plane's own pixels; out: the blurred plane, full size. wt (0..255 per pixel, or NULL): how much
 * each pixel counts, so the person's own colours don't bleed into the blurred room around them (no halo)
 */
static uint16_t *bufW, *bufV; static int bufWN;
static void blurPlane(const uint8_t *p, int stride, int w, int h, float sigma, const uint8_t *wt, uint8_t *out, int ostride) {
    int f = 4, sw = (w + f - 1) / f, sh = (h + f - 1) / f, n = sw * sh;
    if (n > bufN) { free(bufA); free(bufB); bufA = malloc(n); bufB = malloc(n); bufN = n; }
    if (n > bufWN) { free(bufW); free(bufV); bufW = malloc(n * 2); bufV = malloc(n * 2); bufWN = n; }
    uint8_t *wa = malloc(n), *wb = malloc(n);
    for (int y = 0; y < sh; y++) for (int x = 0; x < sw; x++) {
        int s = 0, c = 0, ws = 0;
        for (int j = 0; j < f; j++) for (int i = 0; i < f; i++) { int X = x * f + i, Y = y * f + j; if (X < w && Y < h) { int k = wt ? wt[Y * w + X] : 255; s += p[Y * stride + X] * k; ws += k; c++; } }
        bufA[y * sw + x] = (uint8_t) (ws ? (s + ws / 2) / ws : p[(y * f < h ? y * f : h - 1) * stride + (x * f < w ? x * f : w - 1)]);
        wa[y * sw + x] = (uint8_t) ((ws + (c ? c : 1) / 2) / (c ? c : 1));
    }
    // premultiplied by the weight: value * weight / 255, blurred alongside the weight, then divided back
    for (int k = 0; k < n; k++) bufB[k] = (uint8_t) ((bufA[k] * wa[k] + 127) / 255);
    float s = sigma / f; int r = (int) ((sqrtf(12 * s * s / 3 + 1) - 1) / 2 + 0.5f); if (r < 1) r = 1;
    uint8_t *t = malloc(n);
    for (int k = 0; k < 3; k++) { boxH(bufB, t, sw, sh, r); boxV(t, bufB, sw, sh, r); boxH(wa, t, sw, sh, r); boxV(t, wa, sw, sh, r); }
    for (int k = 0; k < n; k++) { int v = (bufB[k] * 255 + wa[k] / 2) / (wa[k] ? wa[k] : 1); bufA[k] = wa[k] > 2 ? (uint8_t) (v > 255 ? 255 : v) : bufA[k]; }
    free(t); free(wa); free(wb);
    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) out[y * ostride + x] = (uint8_t) (px(bufA, sw, sw, sh, (x + 0.5f) / f, (y + 0.5f) / f) + 0.5f);
}
static inline float maskAt(const float *m, int rot, float x, float y, int w, int h) {
    float u, v; toUp(rot, x, y, w, h, &u, &v);
    float X = u * 256 - 0.5f, Yv = v * 256 - 0.5f; if (X < 0) X = 0; if (Yv < 0) Yv = 0; if (X > 255) X = 255; if (Yv > 255) Yv = 255;
    int x0 = (int) X, y0 = (int) Yv, x1 = x0 < 255 ? x0 + 1 : x0, y1 = y0 < 255 ? y0 + 1 : y0; float fx = X - x0, fy = Yv - y0;
    float a = m[y0 * 256 + x0], b = m[y0 * 256 + x1], c = m[y1 * 256 + x0], d = m[y1 * 256 + x1];
    return (a + (b - a) * fx) + ((c + (d - c) * fx) - (a + (b - a) * fx)) * fy;
}
/** the person sharp, everything behind them blurred (the website: blurRadius 14 on its 640-wide camera picture) */
void blur_apply(const uint8_t *Y, int sy, const uint8_t *U, int su, const uint8_t *V, int sv, int w, int h, int rot, const float *mask,
                uint8_t *oY, int osy, uint8_t *oU, int osu, uint8_t *oV, int osv) {
    float sigma = 14.0f * (w > h ? w : h) / 640.0f;
    int cw = (w + 1) / 2, ch = (h + 1) / 2;
    float *mY = malloc((size_t) w * h * 4); uint8_t *bg = malloc((size_t) w * h), *bgC = malloc((size_t) cw * ch); float *mC = malloc((size_t) cw * ch * 4);
    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { float m = maskAt(mask, rot, x + 0.5f, y + 0.5f, w, h); mY[y * w + x] = m; bg[y * w + x] = (uint8_t) ((1 - m) * 255 + 0.5f); }
    for (int y = 0; y < ch; y++) for (int x = 0; x < cw; x++) { float m = maskAt(mask, rot, x * 2 + 1.0f, y * 2 + 1.0f, w, h); mC[y * cw + x] = m; bgC[y * cw + x] = (uint8_t) ((1 - m) * 255 + 0.5f); }
    blurPlane(Y, sy, w, h, sigma, bg, oY, osy); blurPlane(U, su, cw, ch, sigma / 2, bgC, oU, osu); blurPlane(V, sv, cw, ch, sigma / 2, bgC, oV, osv);
    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { float m = mY[y * w + x]; uint8_t *o = oY + y * osy + x; *o = (uint8_t) (*o + (Y[y * sy + x] - *o) * m + 0.5f); }
    for (int y = 0; y < ch; y++) for (int x = 0; x < cw; x++) {
        float m = mC[y * cw + x];
        uint8_t *a = oU + y * osu + x, *b = oV + y * osv + x; *a = (uint8_t) (*a + (U[y * su + x] - *a) * m + 0.5f); *b = (uint8_t) (*b + (V[y * sv + x] - *b) * m + 0.5f);
    }    free(mY); free(bg); free(bgC); free(mC);
}
JNIEXPORT void JNICALL Java_com_olexweb_meet_app_call_Blur_prep(JNIEnv *env, jclass cls, jobject Y, jint sy, jobject U, jint su, jobject V, jint sv, jint w, jint h, jint rot, jfloatArray rgb) {
    jfloat *o = (*env)->GetFloatArrayElements(env, rgb, NULL);
    blur_prep((*env)->GetDirectBufferAddress(env, Y), sy, (*env)->GetDirectBufferAddress(env, U), su, (*env)->GetDirectBufferAddress(env, V), sv, w, h, rot, o);
    (*env)->ReleaseFloatArrayElements(env, rgb, o, 0);
}
JNIEXPORT void JNICALL Java_com_olexweb_meet_app_call_Blur_apply(JNIEnv *env, jclass cls, jobject Y, jint sy, jobject U, jint su, jobject V, jint sv, jint w, jint h, jint rot, jfloatArray mask,
                                                                 jobject oY, jint osy, jobject oU, jint osu, jobject oV, jint osv) {
    jfloat *m = (*env)->GetFloatArrayElements(env, mask, NULL);
    blur_apply((*env)->GetDirectBufferAddress(env, Y), sy, (*env)->GetDirectBufferAddress(env, U), su, (*env)->GetDirectBufferAddress(env, V), sv, w, h, rot, m,
               (*env)->GetDirectBufferAddress(env, oY), osy, (*env)->GetDirectBufferAddress(env, oU), osu, (*env)->GetDirectBufferAddress(env, oV), osv);
    (*env)->ReleaseFloatArrayElements(env, mask, m, JNI_ABORT);
}
