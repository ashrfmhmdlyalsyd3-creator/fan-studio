#include <jni.h>
#include <string.h>
#include "rnnoise.h"

#define FRAME 480

/* Input and output are 48 kHz mono floats in -1..1. The network delays by one frame; that is removed here. */
JNIEXPORT jfloatArray JNICALL
Java_com_fan_studio_Rnnoise_process(JNIEnv *env, jobject self, jfloatArray input) {
    jsize n = (*env)->GetArrayLength(env, input);
    jfloatArray result = (*env)->NewFloatArray(env, n);
    if (!result) return NULL;
    jfloat *in = (*env)->GetFloatArrayElements(env, input, NULL);
    jfloat *out = (*env)->GetFloatArrayElements(env, result, NULL);
    DenoiseState *state = rnnoise_create(NULL);
    float a[FRAME], b[FRAME];
    /* Warm the network up on the first second, so the opening is cleaned too. */
    for (int start = 0; start + FRAME <= n && start < 48000; start += FRAME) {
        for (int i = 0; i < FRAME; i++) a[i] = in[start + i] * 32768.f;
        rnnoise_process_frame(state, b, a);
    }
    for (int start = 0; start < n + FRAME; start += FRAME) {
        for (int i = 0; i < FRAME; i++) a[i] = start + i < n ? in[start + i] * 32768.f : 0.f;
        rnnoise_process_frame(state, b, a);
        for (int i = 0; i < FRAME; i++) {
            int at = start + i - FRAME;
            if (at >= 0 && at < n) out[at] = b[i] / 32768.f;
        }
    }
    rnnoise_destroy(state);
    (*env)->ReleaseFloatArrayElements(env, input, in, JNI_ABORT);
    (*env)->ReleaseFloatArrayElements(env, result, out, 0);
    return result;
}
