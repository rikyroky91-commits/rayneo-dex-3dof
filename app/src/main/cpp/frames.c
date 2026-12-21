// Quando ogni fotogramma è stato ritirato dal compositore e quando si è visto (EGL_ANDROID_get_frame_timestamps).
// Java non espone questa estensione. Da chiamare sul thread OpenGL, con la superficie corrente.
#include <jni.h>
#include <stdint.h>
#include <string.h>
#include <EGL/egl.h>
#include <EGL/eglext.h>

#define TIMESTAMPS 0x3430
#define LATCH_TIME 0x3436
#define PRESENT_TIME 0x343A

typedef EGLBoolean (*NextId)(EGLDisplay, EGLSurface, uint64_t *);
typedef EGLBoolean (*Times)(EGLDisplay, EGLSurface, uint64_t, EGLint, const EGLint *, int64_t *);
typedef EGLBoolean (*Supported)(EGLDisplay, EGLSurface, EGLint);

static NextId nextId;
static Times times;

// 0 = ok, altrimenti il passo che non è riuscito
JNIEXPORT jint JNICALL Java_com_rayneodex_render_FrameTimes_enable(JNIEnv *env, jobject self) {
    EGLDisplay d = eglGetCurrentDisplay();
    EGLSurface s = eglGetCurrentSurface(EGL_DRAW);
    if (d == EGL_NO_DISPLAY || s == EGL_NO_SURFACE) return 1;
    const char *ext = eglQueryString(d, EGL_EXTENSIONS);
    if (!ext || !strstr(ext, "EGL_ANDROID_get_frame_timestamps")) return 2;
    nextId = (NextId) eglGetProcAddress("eglGetNextFrameIdANDROID");
    times = (Times) eglGetProcAddress("eglGetFrameTimestampsANDROID");
    Supported ok = (Supported) eglGetProcAddress("eglGetFrameTimestampSupportedANDROID");
    if (!nextId || !times || !ok) return 3;
    if (!ok(d, s, LATCH_TIME) || !ok(d, s, PRESENT_TIME)) return 4;
    return eglSurfaceAttrib(d, s, TIMESTAMPS, EGL_TRUE) ? 0 : 5;
}

JNIEXPORT jlong JNICALL Java_com_rayneodex_render_FrameTimes_next(JNIEnv *env, jobject self) {
    uint64_t id = 0;
    if (!nextId || !nextId(eglGetCurrentDisplay(), eglGetCurrentSurface(EGL_DRAW), &id)) return -1;
    return (jlong) id;
}

// out = ritirato, visto (ns; negativi = non ancora o mai). Falso = fotogramma non più in memoria.
JNIEXPORT jboolean JNICALL Java_com_rayneodex_render_FrameTimes_read(JNIEnv *env, jobject self, jlong id, jlongArray out) {
    static const EGLint names[2] = {LATCH_TIME, PRESENT_TIME};
    int64_t v[2] = {-1, -1};
    if (!times || !times(eglGetCurrentDisplay(), eglGetCurrentSurface(EGL_DRAW), (uint64_t) id, 2, names, v)) {
        eglGetError();
        return JNI_FALSE;
    }
    jlong j[2] = {v[0], v[1]};
    (*env)->SetLongArrayRegion(env, out, 0, 2, j);
    return JNI_TRUE;
}
