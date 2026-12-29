// Drives the app's MP3 (LAME) and background-blur code the way the app calls them, with a stand-in for Java.
#include <jni.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <math.h>
typedef struct { int len; void *data; } Arr;
static jsize gLen(JNIEnv *e, jarray a) { return ((Arr *) a)->len; }
static void *gEl(JNIEnv *e, jarray a, jboolean *c) { return ((Arr *) a)->data; }
static void rEl(JNIEnv *e, jarray a, void *p, jint m) {}
static void *gBuf(JNIEnv *e, jobject b) { return b; }
JNIEXPORT jlong JNICALL Java_com_olexweb_meet_app_call_Mp3_open(JNIEnv *, jclass, jint, jint);
JNIEXPORT jint JNICALL Java_com_olexweb_meet_app_call_Mp3_encode(JNIEnv *, jclass, jlong, jshortArray, jint, jbyteArray);
JNIEXPORT jint JNICALL Java_com_olexweb_meet_app_call_Mp3_flush(JNIEnv *, jclass, jlong, jbyteArray);
JNIEXPORT void JNICALL Java_com_olexweb_meet_app_call_Mp3_close(JNIEnv *, jclass, jlong);
JNIEXPORT jlong JNICALL Java_com_olexweb_meet_app_call_Blur_load(JNIEnv *, jclass, jbyteArray);
JNIEXPORT void JNICALL Java_com_olexweb_meet_app_call_Blur_run(JNIEnv *, jclass, jlong, jfloatArray, jfloatArray);
JNIEXPORT void JNICALL Java_com_olexweb_meet_app_call_Blur_free(JNIEnv *, jclass, jlong);
int main(int argc, char **argv) {
    struct JNINativeInterface f; memset(&f, 0, sizeof f);
    f.GetArrayLength = gLen; f.GetByteArrayElements = (void *) gEl; f.GetShortArrayElements = (void *) gEl; f.GetFloatArrayElements = (void *) gEl;
    f.ReleaseByteArrayElements = (void *) rEl; f.ReleaseShortArrayElements = (void *) rEl; f.ReleaseFloatArrayElements = (void *) rEl; f.GetDirectBufferAddress = gBuf;
    const struct JNINativeInterface *fp = &f; JNIEnv *e = (JNIEnv *) &fp;
    // MP3: 3 s of a 440 Hz tone at 48 kHz, 64 kbps mono, in 20 ms pieces like the recorder
    jlong h = Java_com_olexweb_meet_app_call_Mp3_open(e, 0, 48000, 64); if (!h) { puts("mp3 open failed"); return 1; }
    short pcm[960]; unsigned char out[8192]; Arr ap = {960, pcm}, ao = {8192, out}; FILE *mf = fopen(argv[2], "wb"); long total = 0, t = 0;
    for (int k = 0; k < 150; k++) { for (int i = 0; i < 960; i++, t++) pcm[i] = (short) (12000 * sin(2 * M_PI * 440 * t / 48000.0));
        int n = Java_com_olexweb_meet_app_call_Mp3_encode(e, 0, h, (jshortArray) &ap, 960, (jbyteArray) &ao); if (n < 0) { puts("mp3 encode failed"); return 1; } fwrite(out, 1, n, mf); total += n; }
    int n = Java_com_olexweb_meet_app_call_Mp3_flush(e, 0, h, (jbyteArray) &ao); fwrite(out, 1, n, mf); total += n; fclose(mf);
    Java_com_olexweb_meet_app_call_Mp3_close(e, 0, h);
    printf("mp3: %ld bytes for 3 s (expected about %d)\n", total, 64000 / 8 * 3);
    // Blur: the app's own model on a picture of a bright middle and dark edges
    FILE *m = fopen(argv[1], "rb"); fseek(m, 0, SEEK_END); long ml = ftell(m); rewind(m); char *mb = malloc(ml); fread(mb, 1, ml, m); fclose(m);
    Arr am = {(int) ml, mb}; jlong net = Java_com_olexweb_meet_app_call_Blur_load(e, 0, (jbyteArray) &am); if (!net) { puts("blur model failed to load"); return 1; }
    static float rgb[256 * 256 * 3], mask[256 * 256]; for (int y = 0; y < 256; y++) for (int x = 0; x < 256; x++) { float d = hypotf(x - 128, y - 110) < 70 ? 0.8f : 0.1f; for (int c = 0; c < 3; c++) rgb[(y * 256 + x) * 3 + c] = d; }
    Arr ar = {256 * 256 * 3, rgb}, ak = {256 * 256, mask};
    Java_com_olexweb_meet_app_call_Blur_run(e, 0, net, (jfloatArray) &ar, (jfloatArray) &ak); Java_com_olexweb_meet_app_call_Blur_free(e, 0, net);
    double s = 0; int bad = 0; for (int i = 0; i < 256 * 256; i++) { s += mask[i]; if (!(mask[i] >= -0.001f && mask[i] <= 1.001f)) bad++; }
    FILE *kf = fopen(argv[3], "wb"); fwrite(mask, 4, 256 * 256, kf); fclose(kf);
    printf("blur: mask average %.4f, values outside 0..1: %d\n", s / (256 * 256), bad);
    return bad || total < 20000 ? 1 : 0;
}
