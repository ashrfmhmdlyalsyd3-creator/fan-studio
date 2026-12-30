#include <jni.h>
#include <stdio.h>
#include <stdlib.h>
#include "lame.h"

/* Encodes two float channels (-1..1) to a constant bit-rate MP3 file with LAME. */
JNIEXPORT jboolean JNICALL
Java_com_fan_studio_Mp3_encode(JNIEnv *env, jobject self, jfloatArray left, jfloatArray right,
                               jint rate, jint kbps, jstring path) {
    const char *name = (*env)->GetStringUTFChars(env, path, NULL);
    FILE *out = fopen(name, "w+b");
    (*env)->ReleaseStringUTFChars(env, path, name);
    if (!out) return JNI_FALSE;
    lame_t lame = lame_init();
    lame_set_in_samplerate(lame, rate);
    lame_set_num_channels(lame, 2);
    lame_set_brate(lame, kbps);
    lame_set_quality(lame, 2);
    jboolean ok = lame_init_params(lame) >= 0;
    jsize total = (*env)->GetArrayLength(env, left);
    float l[4096], r[4096];
    unsigned char buffer[16384];
    for (jsize at = 0; ok && at < total; at += 4096) {
        jsize n = total - at < 4096 ? total - at : 4096;
        (*env)->GetFloatArrayRegion(env, left, at, n, l);
        (*env)->GetFloatArrayRegion(env, right, at, n, r);
        int bytes = lame_encode_buffer_ieee_float(lame, l, r, n, buffer, sizeof(buffer));
        ok = bytes >= 0 && fwrite(buffer, 1, bytes, out) == (size_t) bytes;
    }
    if (ok) {
        int bytes = lame_encode_flush(lame, buffer, sizeof(buffer));
        ok = bytes >= 0 && fwrite(buffer, 1, bytes, out) == (size_t) bytes;
        lame_mp3_tags_fid(lame, out);
    }
    lame_close(lame);
    fclose(out);
    return ok;
}
