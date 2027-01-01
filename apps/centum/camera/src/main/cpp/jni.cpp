#include <jni.h>

#include <new>

#include "stack.h"

namespace {

Plane plane(JNIEnv* env, jobject buffer, jint stride, jint step) {
    return {static_cast<const uint8_t*>(env->GetDirectBufferAddress(buffer)), stride, step};
}

Stack* stack(jlong handle) { return reinterpret_cast<Stack*>(handle); }

void noMemory(JNIEnv* env) { env->ThrowNew(env->FindClass("java/lang/OutOfMemoryError"), "pictures do not fit into memory"); }

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL Java_org_centumos_camera_Stack_create(JNIEnv*, jclass, jint width, jint height) {
    return reinterpret_cast<jlong>(new (std::nothrow) Stack(width, height));
}

JNIEXPORT void JNICALL Java_org_centumos_camera_Stack_destroy(JNIEnv*, jclass, jlong handle) { delete stack(handle); }

JNIEXPORT void JNICALL Java_org_centumos_camera_Stack_add(JNIEnv* env, jclass, jlong handle,
        jobject y, jint yStride, jint yStep, jobject u, jint uStride, jint uStep, jobject v, jint vStride, jint vStep) {
    try {
        stack(handle)->add(plane(env, y, yStride, yStep), plane(env, u, uStride, uStep), plane(env, v, vStride, vStep));
    } catch (const std::bad_alloc&) {
        noMemory(env);
    }
}

JNIEXPORT void JNICALL Java_org_centumos_camera_Stack_finish(JNIEnv* env, jclass, jlong handle,
        jfloat minGain, jfloat maxGain, jfloat detail, jfloat sharpen, jbyteArray out) {
    jbyte* data = env->GetByteArrayElements(out, nullptr);
    if (data == nullptr) return;
    try {
        stack(handle)->finish({minGain, maxGain, detail, sharpen}, reinterpret_cast<uint8_t*>(data));
    } catch (const std::bad_alloc&) {
        noMemory(env);
    }
    env->ReleaseByteArrayElements(out, data, 0);
}

JNIEXPORT jdouble JNICALL Java_org_centumos_camera_Stack_sharpness(JNIEnv* env, jclass, jobject y, jint stride, jint step, jint width, jint height) {
    return Stack::sharpness(plane(env, y, stride, step), width, height);
}

}
