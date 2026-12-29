#define _GNU_SOURCE
#include <android/log.h>
#include <jni.h>
#include <pthread.h>
#include <sched.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "tinyasr.h"

#define LOG_TAG "TinyASR-JNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static pthread_mutex_t g_err_mu = PTHREAD_MUTEX_INITIALIZER;
static char g_last_err[512] = "";

static void set_err(const char *msg) {
    pthread_mutex_lock(&g_err_mu);
    if (msg && msg[0]) {
        snprintf(g_last_err, sizeof(g_last_err), "%s", msg);
    } else {
        g_last_err[0] = '\0';
    }
    pthread_mutex_unlock(&g_err_mu);
}

static int pin_to_big_cores(void) {
    int cap[64];
    int n = 0;
    int max_cap = 0;
    for (; n < 64; n++) {
        char path[128];
        snprintf(path, sizeof(path), "/sys/devices/system/cpu/cpu%d/cpu_capacity", n);
        FILE *f = fopen(path, "r");
        if (!f) break;
        if (fscanf(f, "%d", &cap[n]) != 1) cap[n] = 0;
        fclose(f);
        if (cap[n] > max_cap) max_cap = cap[n];
    }
    if (max_cap <= 0 || n <= 0) return 0;

    cpu_set_t set;
    CPU_ZERO(&set);
    int big = 0;
    for (int i = 0; i < n; i++) {
        if (cap[i] * 10 >= max_cap * 9) {
            CPU_SET(i, &set);
            big++;
        }
    }
    if (big > 0) {
        sched_setaffinity(0, sizeof(set), &set);
    }
    return big;
}

JNIEXPORT jstring JNICALL
Java_com_bigdark_tinyasr_TinyAsrEngine_nativeLastError(JNIEnv *env, jclass clazz) {
    (void)clazz;
    char copy[512];
    pthread_mutex_lock(&g_err_mu);
    snprintf(copy, sizeof(copy), "%s", g_last_err);
    pthread_mutex_unlock(&g_err_mu);
    return (*env)->NewStringUTF(env, copy);
}

JNIEXPORT jint JNICALL
Java_com_bigdark_tinyasr_TinyAsrEngine_nativePinBigCores(JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    return (jint)pin_to_big_cores();
}

JNIEXPORT jlong JNICALL
Java_com_bigdark_tinyasr_TinyAsrEngine_nativeLoad(
    JNIEnv *env, jclass clazz, jstring asr_path_j, jstring vad_path_j, jint threads) {
    (void)clazz;
    if (!asr_path_j || !vad_path_j) {
        set_err("Missing model path");
        return 0;
    }
    const char *asr_path = (*env)->GetStringUTFChars(env, asr_path_j, NULL);
    const char *vad_path = (*env)->GetStringUTFChars(env, vad_path_j, NULL);
    if (!asr_path || !vad_path) {
        if (asr_path) (*env)->ReleaseStringUTFChars(env, asr_path_j, asr_path);
        if (vad_path) (*env)->ReleaseStringUTFChars(env, vad_path_j, vad_path);
        set_err("Failed to read UTF path");
        return 0;
    }

    char err[512] = "";
    tinyasr_models *m = tinyasr_load_file(asr_path, vad_path, err, sizeof(err));
    (*env)->ReleaseStringUTFChars(env, asr_path_j, asr_path);
    (*env)->ReleaseStringUTFChars(env, vad_path_j, vad_path);

    if (!m) {
        LOGE("tinyasr_load_file failed: %s", err);
        set_err(err[0] ? err : "tinyasr_load_file failed");
        return 0;
    }

    int t = (int)threads;
    if (t <= 0) {
        int big = pin_to_big_cores();
        t = big > 0 ? big : 2;
    }
    if (t < 1) t = 1;
    if (t > 8) t = 8;
    tinyasr_set_threads(m, (uint32_t)t);
    set_err("");
    LOGI("Loaded model (version=%u, threads=%d)", tinyasr_version(), t);
    return (jlong)(intptr_t)m;
}

JNIEXPORT void JNICALL
Java_com_bigdark_tinyasr_TinyAsrEngine_nativeFree(JNIEnv *env, jclass clazz, jlong handle) {
    (void)env;
    (void)clazz;
    if (handle != 0) {
        tinyasr_free((tinyasr_models *)(intptr_t)handle);
    }
}

JNIEXPORT jlong JNICALL
Java_com_bigdark_tinyasr_TinyAsrEngine_nativeSessionNew(
    JNIEnv *env, jclass clazz, jlong model_handle, jstring lang_j, jint beam) {
    (void)clazz;
    if (model_handle == 0 || !lang_j) {
        set_err("Invalid model handle or language");
        return 0;
    }
    const char *lang = (*env)->GetStringUTFChars(env, lang_j, NULL);
    if (!lang) {
        set_err("Failed to read language");
        return 0;
    }

    char err[512] = "";
    tinyasr_models *m = (tinyasr_models *)(intptr_t)model_handle;
    tinyasr_session *s = tinyasr_session_new(m, lang, NULL, (uint32_t)(beam < 0 ? 1 : beam), 0, err, sizeof(err));
    (*env)->ReleaseStringUTFChars(env, lang_j, lang);

    if (!s) {
        LOGE("tinyasr_session_new failed: %s", err);
        set_err(err[0] ? err : "tinyasr_session_new failed");
        return 0;
    }
    set_err("");
    return (jlong)(intptr_t)s;
}

JNIEXPORT jstring JNICALL
Java_com_bigdark_tinyasr_TinyAsrEngine_nativeSessionPush(
    JNIEnv *env, jclass clazz, jlong session_handle, jshortArray pcm_j, jint len) {
    (void)clazz;
    if (session_handle == 0 || !pcm_j || len <= 0) {
        return (*env)->NewStringUTF(env, "[]");
    }
    jshort *samples = (*env)->GetShortArrayElements(env, pcm_j, NULL);
    if (!samples) {
        return (*env)->NewStringUTF(env, "[]");
    }

    float *buf = (float *)malloc((size_t)len * sizeof(float));
    if (!buf) {
        (*env)->ReleaseShortArrayElements(env, pcm_j, samples, JNI_ABORT);
        return (*env)->NewStringUTF(env, "[]");
    }
    for (int i = 0; i < len; i++) {
        buf[i] = (float)samples[i] / 32768.0f;
    }
    (*env)->ReleaseShortArrayElements(env, pcm_j, samples, JNI_ABORT);

    tinyasr_session *s = (tinyasr_session *)(intptr_t)session_handle;
    const char *json = tinyasr_session_push(s, buf, (size_t)len);
    free(buf);
    return (*env)->NewStringUTF(env, json ? json : "[]");
}

JNIEXPORT jstring JNICALL
Java_com_bigdark_tinyasr_TinyAsrEngine_nativeSessionFinish(
    JNIEnv *env, jclass clazz, jlong session_handle) {
    (void)clazz;
    if (session_handle == 0) {
        return (*env)->NewStringUTF(env, "[]");
    }
    tinyasr_session *s = (tinyasr_session *)(intptr_t)session_handle;
    const char *json = tinyasr_session_finish(s);
    return (*env)->NewStringUTF(env, json ? json : "[]");
}

JNIEXPORT void JNICALL
Java_com_bigdark_tinyasr_TinyAsrEngine_nativeSessionFree(
    JNIEnv *env, jclass clazz, jlong session_handle) {
    (void)env;
    (void)clazz;
    if (session_handle != 0) {
        tinyasr_session_free((tinyasr_session *)(intptr_t)session_handle);
    }
}
