#include <jni.h>

// Phase 3 JNI stub for RNNoise (48 kHz mono, 480 samples per 10 ms frame).
// Replace pass-through copy with rnnoise_create / rnnoise_process_frame / rnnoise_destroy
// after adding the RNNoise C sources.

extern "C" JNIEXPORT jlong JNICALL
Java_com_example_calmbuds_audio_RnnoiseBridge_nativeCreate(JNIEnv*, jobject) {
    return 0L;
}

extern "C" JNIEXPORT jfloat JNICALL
Java_com_example_calmbuds_audio_RnnoiseBridge_nativeProcessFrame(
    JNIEnv* env,
    jobject,
    jlong /*handle*/,
    jshortArray input,
    jshortArray output
) {
    jsize len = env->GetArrayLength(input);
    jshort* inPtr = env->GetShortArrayElements(input, nullptr);
    jshort* outPtr = env->GetShortArrayElements(output, nullptr);

    if (inPtr != nullptr && outPtr != nullptr) {
        for (jsize i = 0; i < len; ++i) {
            outPtr[i] = inPtr[i];
        }
    }

    if (inPtr != nullptr) env->ReleaseShortArrayElements(input, inPtr, JNI_ABORT);
    if (outPtr != nullptr) env->ReleaseShortArrayElements(output, outPtr, 0);
    return 0.0f;
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_calmbuds_audio_RnnoiseBridge_nativeDestroy(JNIEnv*, jobject, jlong /*handle*/) {
}
