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

/* Scalar, stateless adaptive governor. JVM owns the lifecycle and no JNI
   allocation or object access is needed for one pressured-session update. */
extern int32_t aay_perf_step(int32_t,int32_t,uint8_t,int32_t,uint8_t,int32_t,int64_t,int32_t,
        int64_t,int64_t,int64_t,int64_t,int64_t);
JNIEXPORT jint JNICALL Java_com_aayoutube_app_NativeTimedTextBridge_performanceStep(
        JNIEnv *env,jclass type,jint thermal,jint battery,jboolean charging,jint memory,jboolean cpu,
        jint dropped,jlong buffering,jint current,jlong changed,jlong calm,jlong now,jlong window,jlong dwell) {
    (void)env; (void)type;
    return aay_perf_step(thermal,battery,charging != JNI_FALSE,memory,cpu != JNI_FALSE,dropped,buffering,
        current,changed,calm,now,window,dwell);
}

extern int64_t aay_song_decision(int32_t, int64_t);
extern int64_t aay_song_average(int64_t, int64_t, double);
JNIEXPORT jlong JNICALL Java_com_aayoutube_app_NativeTimedTextBridge_songDecision(
        JNIEnv *env,jclass type,jint flags,jlong average) {
    (void)env; (void)type;
    return aay_song_decision(flags,average);
}
JNIEXPORT jlong JNICALL Java_com_aayoutube_app_NativeTimedTextBridge_songAverage(
        JNIEnv *env,jclass type,jlong current,jlong latest,jdouble alpha) {
    (void)env; (void)type;
    return aay_song_average(current,latest,alpha);
}

extern int32_t aay_player_state(const uint16_t*,size_t,int64_t*,size_t);
JNIEXPORT jlongArray JNICALL Java_com_aayoutube_app_NativeTimedTextBridge_playerState(
        JNIEnv *env,jclass type,jstring input) {
    (void)type;
    if(!input)return NULL;
    jsize n=(*env)->GetStringLength(env,input);
    if(n<=0||n>65536)return NULL;
    const jchar *chars=(*env)->GetStringChars(env,input,NULL);
    if(!chars)return NULL;
    int64_t fields[131];
    int32_t used=aay_player_state((const uint16_t*)chars,(size_t)n,fields,131);
    (*env)->ReleaseStringChars(env,input,chars);
    if(used<11||used>131||(used-11)%3)return NULL;
    jlongArray result=(*env)->NewLongArray(env,used);
    if(result)(*env)->SetLongArrayRegion(env,result,0,used,(const jlong*)fields);
    return result;
}

/* Bounded read-only compatibility diagnostic; no Android object ownership. */
extern int32_t aay_media_version_valid(const uint16_t *, size_t);
JNIEXPORT jboolean JNICALL Java_com_aayoutube_app_NativeTimedTextBridge_mediaVersionValid(
        JNIEnv *env, jclass type, jstring input) {
    (void)type;
    if (!input) return JNI_FALSE;
    const jsize n = (*env)->GetStringLength(env, input);
    if (n <= 0 || n > 80) return JNI_FALSE;
    const jchar *chars = (*env)->GetStringChars(env, input, NULL);
    if (!chars) return JNI_FALSE;
    const int32_t accepted = aay_media_version_valid((const uint16_t *)chars, (size_t)n);
    (*env)->ReleaseStringChars(env, input, chars);
    return accepted == 1 ? JNI_TRUE : JNI_FALSE;
}

/* Pure scalar audio/media policy; no state ownership or Android object access. */
extern int64_t aay_media_policy(int32_t, int32_t, int64_t, int64_t);
JNIEXPORT jlong JNICALL Java_com_aayoutube_app_NativeTimedTextBridge_mediaPolicy(
        JNIEnv *env, jclass type, jint op, jint flags, jlong a, jlong b) {
    (void)env; (void)type;
    return aay_media_policy(op, flags, a, b);
}

extern int64_t aay_media_clock(int32_t,int64_t,int64_t,int64_t,int64_t,float);
JNIEXPORT jlong JNICALL Java_com_aayoutube_app_NativeTimedTextBridge_mediaClock(
        JNIEnv *env,jclass type,jint op,jlong a,jlong b,jlong c,jlong d,jfloat rate) {
    (void)env; (void)type;
    return aay_media_clock(op,a,b,c,d,rate);
}

extern int32_t aay_queue_unique(const int32_t*,size_t,int32_t*,size_t);
JNIEXPORT jintArray JNICALL Java_com_aayoutube_app_NativeTimedTextBridge_queueUnique(
        JNIEnv *env,jclass type,jintArray input) {
    (void)type;
    if (!input) return NULL;
    jsize n=(*env)->GetArrayLength(env,input);
    if(n<0||n>4096)return NULL;
    jintArray out;
    if(n==0)return (*env)->NewIntArray(env,0);
    jint *ids=(*env)->GetIntArrayElements(env,input,NULL);
    if(!ids)return NULL;
    int32_t indices[40];
    int32_t used=aay_queue_unique((const int32_t*)ids,(size_t)n,indices,40);
    (*env)->ReleaseIntArrayElements(env,input,ids,JNI_ABORT);
    if(used<0||used>40)return NULL;
    out=(*env)->NewIntArray(env,used);
    if(out&&used)(*env)->SetIntArrayRegion(env,out,0,used,(const jint*)indices);
    return out;
}

extern int32_t aay_library_keep(const int32_t*,size_t,int32_t*,size_t);
JNIEXPORT jintArray JNICALL Java_com_aayoutube_app_NativeTimedTextBridge_libraryKeep(
        JNIEnv *env,jclass type,jintArray input,jint limit) {
    (void)type;
    if(!input||limit<0)return NULL;
    jsize n=(*env)->GetArrayLength(env,input);
    if(n<0||n>4096)return NULL;
    jsize cap=limit<n?limit:n;
    if(cap==0)return (*env)->NewIntArray(env,0);
    int32_t *indices=calloc((size_t)cap,sizeof(*indices));
    if(!indices)return NULL;
    jint *matches=(*env)->GetIntArrayElements(env,input,NULL);
    if(!matches){free(indices);return NULL;}
    int32_t used=aay_library_keep((const int32_t*)matches,(size_t)n,indices,(size_t)cap);
    (*env)->ReleaseIntArrayElements(env,input,matches,JNI_ABORT);
    jintArray result=NULL;
    if(used>=0&&used<=cap){
        result=(*env)->NewIntArray(env,used);
        if(result&&used)(*env)->SetIntArrayRegion(env,result,0,used,(const jint*)indices);
    }
    free(indices);
    return result;
}

extern int64_t aay_app_dispatch(uint8_t*,size_t,int32_t,int64_t,int64_t);
JNIEXPORT jlong JNICALL Java_com_aayoutube_app_NativeTimedTextBridge_appDispatch(
        JNIEnv *env,jclass type,jobject state,jint op,jlong a,jlong b) {
    (void)type;
    if(!state||(*env)->GetDirectBufferCapacity(env,state)!=64)return INT64_MIN;
    void *ptr=(*env)->GetDirectBufferAddress(env,state);
    if(!ptr)return INT64_MIN;
    return aay_app_dispatch((uint8_t*)ptr,64,op,a,b);
}

extern int32_t aay_decoder_bit(const uint16_t *, size_t);
JNIEXPORT jint JNICALL Java_com_aayoutube_app_NativeTimedTextBridge_decoderBit(
        JNIEnv *env, jclass type, jstring mime) {
    (void)type;
    if (!mime) return 0;
    const jsize n = (*env)->GetStringLength(env, mime);
    if (n <= 0 || n > 64) return 0;
    const jchar *chars = (*env)->GetStringChars(env, mime, NULL);
    if (!chars) return 0;
    const int32_t bit = aay_decoder_bit((const uint16_t *)chars, (size_t)n);
    (*env)->ReleaseStringChars(env, mime, chars);
    return bit;
}
