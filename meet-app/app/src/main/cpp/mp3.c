// MP3 for audio-only recordings (64 or 96 kbps mono, like the website's), with LAME 3.100 (lame/, LGPL).
#include <jni.h>
#include <stdlib.h>
#include <stdint.h>
#include "lame/lame.h"

JNIEXPORT jlong JNICALL Java_com_olexweb_meet_app_call_Mp3_open(JNIEnv *env, jclass cls, jint rate, jint kbps) {
    lame_global_flags *g = lame_init();
    if (!g) return 0;
    lame_set_in_samplerate(g, rate); lame_set_out_samplerate(g, rate);
    lame_set_num_channels(g, 1); lame_set_mode(g, MONO); lame_set_brate(g, kbps); lame_set_VBR(g, vbr_off); lame_set_quality(g, 5);
    lame_set_write_id3tag_automatic(g, 0); lame_set_bWriteVbrTag(g, 0);
    if (lame_init_params(g) < 0) { lame_close(g); return 0; }
    return (jlong) (intptr_t) g;
}
JNIEXPORT jint JNICALL Java_com_olexweb_meet_app_call_Mp3_encode(JNIEnv *env, jclass cls, jlong h, jshortArray pcm, jint n, jbyteArray out) {
    lame_global_flags *g = (lame_global_flags *) (intptr_t) h; if (!g) return -1;
    jshort *in = (*env)->GetShortArrayElements(env, pcm, NULL); jbyte *o = (*env)->GetByteArrayElements(env, out, NULL);
    int r = lame_encode_buffer(g, in, NULL, n, (unsigned char *) o, (*env)->GetArrayLength(env, out));
    (*env)->ReleaseShortArrayElements(env, pcm, in, JNI_ABORT); (*env)->ReleaseByteArrayElements(env, out, o, 0);
    return r;
}
JNIEXPORT jint JNICALL Java_com_olexweb_meet_app_call_Mp3_flush(JNIEnv *env, jclass cls, jlong h, jbyteArray out) {
    lame_global_flags *g = (lame_global_flags *) (intptr_t) h; if (!g) return -1;
    jbyte *o = (*env)->GetByteArrayElements(env, out, NULL);
    int r = lame_encode_flush(g, (unsigned char *) o, (*env)->GetArrayLength(env, out));
    (*env)->ReleaseByteArrayElements(env, out, o, 0);
    return r;
}
JNIEXPORT void JNICALL Java_com_olexweb_meet_app_call_Mp3_close(JNIEnv *env, jclass cls, jlong h) {
    lame_global_flags *g = (lame_global_flags *) (intptr_t) h; if (g) lame_close(g);
}
