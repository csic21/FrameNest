#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#include "tinyasr.h"

#define TINYASR_ERR_BUF_LEN 512

typedef struct {
    char *data;
    size_t len;
    size_t cap;
} json_buf_t;

static int json_buf_reserve(json_buf_t *buf, size_t extra) {
    if (extra > SIZE_MAX - buf->len - 1) return 0;
    size_t needed = buf->len + extra + 1;
    if (needed <= buf->cap) return 1;
    size_t new_cap = buf->cap == 0 ? 1024 : buf->cap;
    while (new_cap < needed) {
        if (new_cap > SIZE_MAX / 2) {
            new_cap = needed;
            break;
        }
        new_cap *= 2;
    }
    char *next = (char *)realloc(buf->data, new_cap);
    if (next == NULL) return 0;
    buf->data = next;
    buf->cap = new_cap;
    return 1;
}

static int json_buf_append_bytes(json_buf_t *buf, const char *s, size_t n) {
    if (!json_buf_reserve(buf, n)) return 0;
    if (n > 0) {
        memcpy(buf->data + buf->len, s, n);
        buf->len += n;
    }
    buf->data[buf->len] = '\0';
    return 1;
}

static int json_buf_append_word_array(json_buf_t *buf, const char *chunk_json, int *has_items) {
    if (chunk_json == NULL) return 1;
    size_t len = strlen(chunk_json);
    if (len < 2 || chunk_json[0] != '[' || chunk_json[len - 1] != ']') return 1;
    const char *inner = chunk_json + 1;
    size_t inner_len = len - 2;
    while (inner_len > 0 && (*inner == ' ' || *inner == '\t' || *inner == '\r' || *inner == '\n')) {
        inner++;
        inner_len--;
    }
    while (inner_len > 0 &&
           (inner[inner_len - 1] == ' ' || inner[inner_len - 1] == '\t' ||
            inner[inner_len - 1] == '\r' || inner[inner_len - 1] == '\n')) {
        inner_len--;
    }
    if (inner_len == 0) return 1;
    if (*has_items) {
        if (!json_buf_append_bytes(buf, ",", 1)) return 0;
    }
    if (!json_buf_append_bytes(buf, inner, inner_len)) return 0;
    *has_items = 1;
    return 1;
}

static void throw_illegal_state(JNIEnv *env, const char *msg) {
    jclass ex = (*env)->FindClass(env, "java/lang/IllegalStateException");
    if (ex != NULL) {
        (*env)->ThrowNew(env, ex, msg != NULL && msg[0] != '\0' ? msg : "TinyASR native error");
        (*env)->DeleteLocalRef(env, ex);
    }
}

JNIEXPORT jint JNICALL
Java_com_framenest_feature_listen_1translate_asr_TinyAsrNative_nativeVersion(
    JNIEnv *env,
    jobject thiz
) {
    (void)env;
    (void)thiz;
    return (jint)tinyasr_version();
}

JNIEXPORT jlong JNICALL
Java_com_framenest_feature_listen_1translate_asr_TinyAsrNative_nativeLoadModel(
    JNIEnv *env,
    jobject thiz,
    jstring j_asr_path,
    jstring j_vad_path,
    jint num_threads
) {
    (void)thiz;
    if (j_asr_path == NULL || j_vad_path == NULL) {
        throw_illegal_state(env, "TinyASR model or VAD path is null");
        return 0;
    }
    const char *asr_path = (*env)->GetStringUTFChars(env, j_asr_path, NULL);
    const char *vad_path = (*env)->GetStringUTFChars(env, j_vad_path, NULL);
    if (asr_path == NULL || vad_path == NULL) {
        if (asr_path != NULL) (*env)->ReleaseStringUTFChars(env, j_asr_path, asr_path);
        if (vad_path != NULL) (*env)->ReleaseStringUTFChars(env, j_vad_path, vad_path);
        throw_illegal_state(env, "Failed to read TinyASR model paths");
        return 0;
    }

    char err[TINYASR_ERR_BUF_LEN];
    err[0] = '\0';
    tinyasr_models *models = tinyasr_load_file(asr_path, vad_path, err, sizeof(err));
    (*env)->ReleaseStringUTFChars(env, j_asr_path, asr_path);
    (*env)->ReleaseStringUTFChars(env, j_vad_path, vad_path);

    if (models == NULL) {
        throw_illegal_state(env, err[0] != '\0' ? err : "tinyasr_load_file failed");
        return 0;
    }
    if (num_threads > 0) {
        tinyasr_set_threads(models, (uint32_t)num_threads);
    }
    return (jlong)(uintptr_t)models;
}

JNIEXPORT void JNICALL
Java_com_framenest_feature_listen_1translate_asr_TinyAsrNative_nativeFreeModel(
    JNIEnv *env,
    jobject thiz,
    jlong handle
) {
    (void)env;
    (void)thiz;
    if (handle != 0) {
        tinyasr_free((tinyasr_models *)(uintptr_t)handle);
    }
}

JNIEXPORT jobjectArray JNICALL
Java_com_framenest_feature_listen_1translate_asr_TinyAsrNative_nativeSupportedLanguages(
    JNIEnv *env,
    jobject thiz,
    jlong handle
) {
    (void)thiz;
    jclass str_cls = (*env)->FindClass(env, "java/lang/String");
    if (str_cls == NULL) return NULL;
    if (handle == 0) {
        jobjectArray empty = (*env)->NewObjectArray(env, 0, str_cls, NULL);
        (*env)->DeleteLocalRef(env, str_cls);
        return empty;
    }
    const tinyasr_models *models = (const tinyasr_models *)(uintptr_t)handle;
    uint32_t count = tinyasr_lang_count(models);
    jobjectArray arr = (*env)->NewObjectArray(env, (jsize)count, str_cls, NULL);
    if (arr != NULL) {
        for (uint32_t i = 0; i < count; i++) {
            const char *lang = tinyasr_lang(models, i);
            jstring s = (*env)->NewStringUTF(env, lang != NULL ? lang : "");
            if (s != NULL) {
                (*env)->SetObjectArrayElement(env, arr, (jsize)i, s);
                (*env)->DeleteLocalRef(env, s);
            }
        }
    }
    (*env)->DeleteLocalRef(env, str_cls);
    return arr;
}

JNIEXPORT jstring JNICALL
Java_com_framenest_feature_listen_1translate_asr_TinyAsrNative_nativeRecognizeFile(
    JNIEnv *env,
    jobject thiz,
    jlong handle,
    jstring j_lang,
    jfloatArray j_pcm,
    jint beam
) {
    (void)thiz;
    if (handle == 0) {
        throw_illegal_state(env, "TinyASR model handle is closed");
        return NULL;
    }
    if (j_lang == NULL || j_pcm == NULL) {
        throw_illegal_state(env, "TinyASR language or PCM input is null");
        return NULL;
    }
    jsize total_samples = (*env)->GetArrayLength(env, j_pcm);
    if (total_samples <= 0) {
        return (*env)->NewStringUTF(env, "[]");
    }
    const char *lang = (*env)->GetStringUTFChars(env, j_lang, NULL);
    if (lang == NULL) {
        throw_illegal_state(env, "Failed to read TinyASR language code");
        return NULL;
    }

    char err[TINYASR_ERR_BUF_LEN];
    err[0] = '\0';
    const tinyasr_models *models = (const tinyasr_models *)(uintptr_t)handle;
    tinyasr_file *file = tinyasr_file_new(models, lang, beam > 0 ? (uint32_t)beam : 0u, err, sizeof(err));
    (*env)->ReleaseStringUTFChars(env, j_lang, lang);

    if (file == NULL) {
        throw_illegal_state(env, err[0] != '\0' ? err : "tinyasr_file_new failed");
        return NULL;
    }

    jfloat *pcm = (*env)->GetFloatArrayElements(env, j_pcm, NULL);
    if (pcm == NULL) {
        tinyasr_file_free(file);
        throw_illegal_state(env, "Failed to pin PCM float array");
        return NULL;
    }

    json_buf_t out = {NULL, 0, 0};
    int has_items = 0;
    int ok = json_buf_append_bytes(&out, "[", 1);

    const jsize chunk_size = 16000;
    for (jsize offset = 0; ok && offset < total_samples; offset += chunk_size) {
        jsize n = total_samples - offset;
        if (n > chunk_size) n = chunk_size;
        tinyasr_file_push(file, (const float *)(pcm + offset), (size_t)n);
        const char *piece;
        while (ok && (piece = tinyasr_file_next(file)) != NULL) {
            ok = json_buf_append_word_array(&out, piece, &has_items);
        }
    }

    (*env)->ReleaseFloatArrayElements(env, j_pcm, pcm, JNI_ABORT);

    if (ok) {
        tinyasr_file_finish(file);
        const char *piece;
        while (ok && (piece = tinyasr_file_next(file)) != NULL) {
            ok = json_buf_append_word_array(&out, piece, &has_items);
        }
        if (ok) {
            ok = json_buf_append_bytes(&out, "]", 1);
        }
    }

    tinyasr_file_free(file);

    if (!ok || out.data == NULL) {
        free(out.data);
        throw_illegal_state(env, "Out of memory collecting TinyASR JSON output");
        return NULL;
    }

    jstring result = (*env)->NewStringUTF(env, out.data);
    free(out.data);
    return result;
}

JNIEXPORT jlong JNICALL
Java_com_framenest_feature_listen_1translate_asr_TinyAsrNative_nativeSessionNew(
    JNIEnv *env,
    jobject thiz,
    jlong handle,
    jstring j_lang,
    jint beam,
    jboolean low_cpu
) {
    (void)thiz;
    if (handle == 0 || j_lang == NULL) {
        throw_illegal_state(env, "TinyASR model handle or language is null");
        return 0;
    }
    const char *lang = (*env)->GetStringUTFChars(env, j_lang, NULL);
    if (lang == NULL) {
        throw_illegal_state(env, "Failed to read TinyASR language code");
        return 0;
    }
    char err[TINYASR_ERR_BUF_LEN];
    err[0] = '\0';
    const tinyasr_models *models = (const tinyasr_models *)(uintptr_t)handle;
    tinyasr_session *session = tinyasr_session_new(
        models,
        lang,
        NULL,
        beam > 0 ? (uint32_t)beam : 0u,
        low_cpu == JNI_TRUE ? 1 : 0,
        err,
        sizeof(err)
    );
    (*env)->ReleaseStringUTFChars(env, j_lang, lang);
    if (session == NULL) {
        throw_illegal_state(env, err[0] != '\0' ? err : "tinyasr_session_new failed");
        return 0;
    }
    return (jlong)(uintptr_t)session;
}

JNIEXPORT jstring JNICALL
Java_com_framenest_feature_listen_1translate_asr_TinyAsrNative_nativeSessionPush(
    JNIEnv *env,
    jobject thiz,
    jlong session_handle,
    jfloatArray j_pcm
) {
    (void)thiz;
    if (session_handle == 0 || j_pcm == NULL) {
        return (*env)->NewStringUTF(env, "[]");
    }
    jsize len = (*env)->GetArrayLength(env, j_pcm);
    if (len <= 0) {
        return (*env)->NewStringUTF(env, "[]");
    }
    jfloat *pcm = (*env)->GetFloatArrayElements(env, j_pcm, NULL);
    if (pcm == NULL) {
        throw_illegal_state(env, "Failed to pin PCM float array");
        return NULL;
    }
    const char *events = tinyasr_session_push(
        (tinyasr_session *)(uintptr_t)session_handle,
        (const float *)pcm,
        (size_t)len
    );
    (*env)->ReleaseFloatArrayElements(env, j_pcm, pcm, JNI_ABORT);
    return (*env)->NewStringUTF(env, events != NULL ? events : "[]");
}

JNIEXPORT jstring JNICALL
Java_com_framenest_feature_listen_1translate_asr_TinyAsrNative_nativeSessionFinish(
    JNIEnv *env,
    jobject thiz,
    jlong session_handle
) {
    (void)thiz;
    if (session_handle == 0) {
        return (*env)->NewStringUTF(env, "[]");
    }
    const char *events = tinyasr_session_finish((tinyasr_session *)(uintptr_t)session_handle);
    return (*env)->NewStringUTF(env, events != NULL ? events : "[]");
}

JNIEXPORT void JNICALL
Java_com_framenest_feature_listen_1translate_asr_TinyAsrNative_nativeSessionFree(
    JNIEnv *env,
    jobject thiz,
    jlong session_handle
) {
    (void)env;
    (void)thiz;
    if (session_handle != 0) {
        tinyasr_session_free((tinyasr_session *)(uintptr_t)session_handle);
    }
}
