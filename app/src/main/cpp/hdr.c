// Uno strato che per il telefono è un video HDR10: nero, 10 bit YUV, con i dati HDR che Java non sa mandare.
#include <jni.h>
#include <dlfcn.h>
#include <stdint.h>
#include <android/hardware_buffer.h>
#include <android/hardware_buffer_jni.h>
#include <android/hdr_metadata.h>

// <android/surface_control.h> si compila solo come C++: qui bastano queste
typedef struct ASurfaceControl ASurfaceControl;
typedef struct ASurfaceTransaction ASurfaceTransaction;
void ASurfaceControl_release(ASurfaceControl *);
void ASurfaceTransaction_setHdrMetadata_smpte2086(ASurfaceTransaction *, ASurfaceControl *, struct AHdrMetadata_smpte2086 *);
void ASurfaceTransaction_setHdrMetadata_cta861_3(ASurfaceTransaction *, ASurfaceControl *, struct AHdrMetadata_cta861_3 *);

typedef ASurfaceControl *(*ControlFrom)(JNIEnv *, jobject);
typedef ASurfaceTransaction *(*TransactionFrom)(JNIEnv *, jobject);

// Riempie di nero un buffer P010. 0 = ok.
JNIEXPORT jint JNICALL Java_com_rayneodex_render_HdrVeil_black(JNIEnv *env, jobject self, jobject buffer) {
    AHardwareBuffer *b = AHardwareBuffer_fromHardwareBuffer(env, buffer);
    if (!b) return 1;
    AHardwareBuffer_Desc d;
    AHardwareBuffer_describe(b, &d);
    AHardwareBuffer_Planes p;
    if (AHardwareBuffer_lockPlanes(b, AHARDWAREBUFFER_USAGE_CPU_WRITE_RARELY, -1, NULL, &p) != 0) return 2;
    int ok = p.planeCount >= 2;
    for (uint32_t k = 0; ok && k < p.planeCount; k++) {
        const uint32_t h = k ? d.height / 2 : d.height, w = k ? d.width / 2 : d.width;
        const uint16_t v = (uint16_t) ((k ? 512 : 64) << 6);
        for (uint32_t y = 0; y < h; y++) {
            uint8_t *row = (uint8_t *) p.planes[k].data + (size_t) y * p.planes[k].rowStride;
            for (uint32_t x = 0; x < w; x++) *(uint16_t *) (row + (size_t) x * p.planes[k].pixelStride) = v;
        }
    }
    AHardwareBuffer_unlock(b, NULL);
    return ok ? 0 : 3;
}

// Schermo di riferimento BT.2020 da 1000 nit, come nei video HDR10. 0 = ok.
JNIEXPORT jint JNICALL Java_com_rayneodex_render_HdrVeil_describe(JNIEnv *env, jobject self, jobject transaction, jobject control) {
    void *lib = dlopen("libandroid.so", RTLD_NOW);
    if (!lib) return 1;
    ControlFrom controlFrom = (ControlFrom) dlsym(lib, "ASurfaceControl_fromJava");
    TransactionFrom transactionFrom = (TransactionFrom) dlsym(lib, "ASurfaceTransaction_fromJava");
    if (!controlFrom || !transactionFrom) return 2; // prima di Android 14 non ci sono
    ASurfaceControl *c = controlFrom(env, control);
    ASurfaceTransaction *t = transactionFrom(env, transaction);
    if (!c || !t) return 3;
    struct AHdrMetadata_smpte2086 s = {
        .displayPrimaryRed = {0.708f, 0.292f}, .displayPrimaryGreen = {0.170f, 0.797f}, .displayPrimaryBlue = {0.131f, 0.046f},
        .whitePoint = {0.3127f, 0.3290f}, .maxLuminance = 1000.0f, .minLuminance = 0.005f,
    };
    struct AHdrMetadata_cta861_3 m = {.maxContentLightLevel = 1000.0f, .maxFrameAverageLightLevel = 400.0f};
    ASurfaceTransaction_setHdrMetadata_smpte2086(t, c, &s);
    ASurfaceTransaction_setHdrMetadata_cta861_3(t, c, &m);
    ASurfaceControl_release(c);
    return 0;
}
