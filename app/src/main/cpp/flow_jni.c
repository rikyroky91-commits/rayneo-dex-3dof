#include <jni.h>
#include <string.h>
#include "flow.h"

#define F(h) ((Flow *) (intptr_t) (h))

JNIEXPORT jlong JNICALL Java_com_rayneodex_hands_FlowEye_create(JNIEnv *e, jclass c, jint w, jint h) {
    return (jlong) (intptr_t) flow_new(w, h);
}

JNIEXPORT void JNICALL Java_com_rayneodex_hands_FlowEye_destroy(JNIEnv *e, jclass c, jlong f) { flow_free(F(f)); }

JNIEXPORT void JNICALL Java_com_rayneodex_hands_FlowEye_feed(JNIEnv *e, jclass c, jlong f, jbyteArray y, jint stride) {
    jbyte *p = (*e)->GetPrimitiveArrayCritical(e, y, NULL);
    if (!p) return;
    flow_feed(F(f), (const uint8_t *) p, stride);
    (*e)->ReleasePrimitiveArrayCritical(e, y, p, JNI_ABORT);
}

JNIEXPORT jint JNICALL Java_com_rayneodex_hands_FlowEye_track(JNIEnv *e, jclass c, jlong f, jfloatArray pts, jint n, jfloat gx, jfloat gy, jbyteArray ok) {
    float p[2 * 64];
    uint8_t k[64];
    if (n < 0 || n > 64) return 0;
    (*e)->GetFloatArrayRegion(e, pts, 0, 2 * n, p);
    int good = flow_track(F(f), p, n, gx, gy, k);
    (*e)->SetFloatArrayRegion(e, pts, 0, 2 * n, p);
    (*e)->SetByteArrayRegion(e, ok, 0, n, (const jbyte *) k);
    return good;
}

JNIEXPORT jint JNICALL Java_com_rayneodex_hands_FlowEye_pick(JNIEnv *e, jclass c, jlong f, jfloatArray poly, jint k, jfloatArray have, jint n, jfloat gap, jfloatArray out, jint max) {
    float a[2 * 16], h[2 * 64], o[2 * 64];
    if (k < 0 || k > 16 || n < 0 || n > 64 || max < 0 || max > 64) return 0;
    (*e)->GetFloatArrayRegion(e, poly, 0, 2 * k, a);
    (*e)->GetFloatArrayRegion(e, have, 0, 2 * n, h);
    int got = flow_pick(F(f), a, k, h, n, gap, o, max);
    (*e)->SetFloatArrayRegion(e, out, 0, 2 * got, o);
    return got;
}
