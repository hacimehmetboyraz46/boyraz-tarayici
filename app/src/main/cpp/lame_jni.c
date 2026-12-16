#include <jni.h>
#include <stdint.h>
#include "lame.h"

/* Kotlin tarafı: com.boyraz.tarayici.Mp3Encoder */

JNIEXPORT jlong JNICALL
Java_com_boyraz_tarayici_Mp3Encoder_nativeInit(JNIEnv *env, jclass cls,
                                              jint sampleRate, jint channels, jint kbps) {
    lame_global_flags *g = lame_init();
    if (!g) return 0;
    lame_set_in_samplerate(g, sampleRate);
    lame_set_num_channels(g, channels);
    lame_set_out_samplerate(g, sampleRate == 48000 ? 48000 : 44100);
    lame_set_brate(g, kbps);
    lame_set_mode(g, channels == 1 ? MONO : JOINT_STEREO);
    lame_set_quality(g, 2);
    lame_set_write_id3tag_automatic(g, 0); /* etiketleri Kotlin yazar (Türkçe harfler için) */
    if (lame_init_params(g) < 0) {
        lame_close(g);
        return 0;
    }
    return (jlong) (intptr_t) g;
}

JNIEXPORT jint JNICALL
Java_com_boyraz_tarayici_Mp3Encoder_nativeEncode(JNIEnv *env, jclass cls, jlong h,
                                                jshortArray pcm, jint frames, jint channels,
                                                jbyteArray out) {
    lame_global_flags *g = (lame_global_flags *) (intptr_t) h;
    jshort *in = (*env)->GetShortArrayElements(env, pcm, NULL);
    jbyte *o = (*env)->GetByteArrayElements(env, out, NULL);
    jsize outLen = (*env)->GetArrayLength(env, out);
    int n;
    if (channels == 1)
        n = lame_encode_buffer(g, in, in, frames, (unsigned char *) o, outLen);
    else
        n = lame_encode_buffer_interleaved(g, in, frames, (unsigned char *) o, outLen);
    (*env)->ReleaseShortArrayElements(env, pcm, in, JNI_ABORT);
    (*env)->ReleaseByteArrayElements(env, out, o, 0);
    return n;
}

JNIEXPORT jint JNICALL
Java_com_boyraz_tarayici_Mp3Encoder_nativeFlush(JNIEnv *env, jclass cls, jlong h, jbyteArray out) {
    lame_global_flags *g = (lame_global_flags *) (intptr_t) h;
    jbyte *o = (*env)->GetByteArrayElements(env, out, NULL);
    int n = lame_encode_flush(g, (unsigned char *) o, (*env)->GetArrayLength(env, out));
    (*env)->ReleaseByteArrayElements(env, out, o, 0);
    return n;
}

JNIEXPORT void JNICALL
Java_com_boyraz_tarayici_Mp3Encoder_nativeClose(JNIEnv *env, jclass cls, jlong h) {
    lame_close((lame_global_flags *) (intptr_t) h);
}
