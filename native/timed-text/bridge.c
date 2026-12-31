/* Tiny JNI adapter. Rust reads and writes pre-sized, zeroed scratch; no
   allocator, JNI table or Java object is owned by Rust. */
#include <jni.h>
#include <stdint.h>
#include <stddef.h>
#include <limits.h>
#include <stdlib.h>

typedef struct { int32_t ms; int32_t row; } AayPair;
extern size_t aay_timed_text_parse(const uint16_t *, size_t, uint8_t,
        int32_t *, size_t, uint16_t *, size_t, AayPair *, size_t);

JNIEXPORT jintArray JNICALL Java_com_aayoutube_app_NativeTimedTextBridge_parsePacked(
        JNIEnv *env, jclass type, jstring input, jboolean unicode_space) {
    (void)type;
    if (input == NULL) return NULL;
    const jsize n = (*env)->GetStringLength(env, input);
    if (n < 0 || n > 512000) return NULL;
    const size_t len = (size_t)n;
    /* n <= 512k; all size computations are bounded before allocations.
       Every timestamp is at least 6 units; each source row is emitted once. */
    const size_t out_len = 2 * len + 3, pair_len = len / 6 + 1;
    int32_t *result = calloc(out_len, sizeof(*result));
    uint16_t *visible = calloc(len > 0 ? len : 1, sizeof(*visible));
    AayPair *pairs = calloc(pair_len, sizeof(*pairs));
    jintArray out = NULL;
    if (result == NULL || visible == NULL || pairs == NULL) goto done;
    const jchar *chars = (*env)->GetStringChars(env, input, NULL);
    if (chars == NULL) goto done;
    size_t size = aay_timed_text_parse((const uint16_t *)chars, len,
        (uint8_t)(unicode_space != JNI_FALSE), result, out_len,
        visible, len, pairs, pair_len);
    (*env)->ReleaseStringChars(env, input, chars);
    if (size != 0 && size <= out_len && size <= INT_MAX) {
        out = (*env)->NewIntArray(env, (jsize)size);
        if (out != NULL) (*env)->SetIntArrayRegion(env, out, 0, (jsize)size, (const jint *)result);
    }
done:
    free(result);
    free(visible);
    free(pairs);
    return out;
}
