// Puente entre Kotlin (WhisperNativo) y whisper.cpp.
//
// Kotlin le pasa el audio como números decimales (float, 16 kHz, mono) y
// recibe los segmentos transcritos como texto "inicio\tfin\ttexto"
// (inicio y fin en centésimas de segundo).

#include <jni.h>
#include <atomic>
#include <string>
#include <vector>

#include "whisper.h"

#ifdef __ANDROID__
#include <android/log.h>
#define LOG(...) __android_log_print(ANDROID_LOG_INFO, "EduWhisper", __VA_ARGS__)
#else
#include <cstdio>
#define LOG(...) do { std::fprintf(stderr, __VA_ARGS__); std::fprintf(stderr, "\n"); } while (0)
#endif

namespace {

// Se pone en true para detener la transcripción en curso (solo hay una a la vez)
std::atomic<bool> g_cancelar{false};

struct DatosAvance {
    JNIEnv *env;
    jobject callback;   // objeto Kotlin con fun avance(pct: Int): Boolean
    jmethodID metodo;
};

void alAvanzar(struct whisper_context *, struct whisper_state *, int progreso, void *user) {
    auto *d = static_cast<DatosAvance *>(user);
    if (d == nullptr || d->callback == nullptr) return;
    jboolean seguir = d->env->CallBooleanMethod(d->callback, d->metodo, (jint) progreso);
    if (d->env->ExceptionCheck()) {
        d->env->ExceptionClear();
        seguir = JNI_FALSE;
    }
    if (!seguir) g_cancelar.store(true);
}

bool debeAbortar(void *) {
    return g_cancelar.load();
}

void alRegistrar(enum ggml_log_level nivel, const char *texto, void *) {
    // Solo advertencias y errores, para no llenar el registro
    if (nivel >= GGML_LOG_LEVEL_WARN && texto != nullptr) LOG("%s", texto);
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_crishunk_eduapuntes_WhisperNativo_cargar(JNIEnv *env, jclass, jstring jruta) {
    whisper_log_set(alRegistrar, nullptr);
    const char *ruta = env->GetStringUTFChars(jruta, nullptr);
    whisper_context_params cp = whisper_context_default_params();
    cp.use_gpu = false;
    cp.flash_attn = true; // menos memoria y más rápido en CPU
    whisper_context *ctx = whisper_init_from_file_with_params(ruta, cp);
    env->ReleaseStringUTFChars(jruta, ruta);
    if (ctx == nullptr) LOG("No se pudo cargar el modelo");
    return reinterpret_cast<jlong>(ctx);
}

JNIEXPORT void JNICALL
Java_com_crishunk_eduapuntes_WhisperNativo_liberar(JNIEnv *, jclass, jlong ptr) {
    auto *ctx = reinterpret_cast<whisper_context *>(ptr);
    if (ctx != nullptr) whisper_free(ctx);
}

JNIEXPORT void JNICALL
Java_com_crishunk_eduapuntes_WhisperNativo_cancelar(JNIEnv *, jclass) {
    g_cancelar.store(true);
}

JNIEXPORT jstring JNICALL
Java_com_crishunk_eduapuntes_WhisperNativo_infoSistema(JNIEnv *env, jclass) {
    return env->NewStringUTF(whisper_print_system_info());
}

/**
 * Transcribe [audio] (float, 16 kHz, mono) en español.
 * [jvad]: ruta del modelo Silero VAD, o "" para no usarlo. Con VAD, los tiempos
 * de los segmentos siguen siendo los del audio original.
 * Regresa los segmentos ("inicio\tfin\ttexto", en centésimas de segundo)
 * o null si se canceló o hubo un error.
 */
JNIEXPORT jobjectArray JNICALL
Java_com_crishunk_eduapuntes_WhisperNativo_transcribir(
        JNIEnv *env, jclass, jlong ptr, jfloatArray jaudio, jint hilos,
        jstring jprompt, jstring jvad, jobject avance) {

    auto *ctx = reinterpret_cast<whisper_context *>(ptr);
    if (ctx == nullptr || jaudio == nullptr) return nullptr;
    g_cancelar.store(false);

    const jsize n = env->GetArrayLength(jaudio);
    std::vector<float> audio(n);
    env->GetFloatArrayRegion(jaudio, 0, n, audio.data());

    std::string prompt;
    if (jprompt != nullptr) {
        const char *p = env->GetStringUTFChars(jprompt, nullptr);
        prompt = p;
        env->ReleaseStringUTFChars(jprompt, p);
    }

    // VAD (Silero): salta silencios y ruido. Menos tiempo y menos frases inventadas.
    std::string vad;
    if (jvad != nullptr) {
        const char *v = env->GetStringUTFChars(jvad, nullptr);
        vad = v;
        env->ReleaseStringUTFChars(jvad, v);
    }

    DatosAvance datos{env, nullptr, nullptr};
    if (avance != nullptr) {
        jclass cls = env->GetObjectClass(avance);
        datos.callback = avance;
        datos.metodo = env->GetMethodID(cls, "avance", "(I)Z");
        if (datos.metodo == nullptr) { env->ExceptionClear(); datos.callback = nullptr; }
    }

    whisper_full_params wp = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    wp.n_threads        = hilos > 0 ? hilos : 4;
    wp.language         = "es";
    wp.translate        = false;
    wp.print_progress   = false;
    wp.print_realtime   = false;
    wp.print_special    = false;
    wp.print_timestamps = false;
    wp.no_context       = true;   // el contexto lo manda Kotlin en el prompt (evita que se arrastren repeticiones)
    wp.suppress_blank   = true;
    wp.suppress_nst     = true;   // no inventa "[Música]", "(risas)", etc.
    wp.initial_prompt   = prompt.empty() ? nullptr : prompt.c_str();
    wp.progress_callback = alAvanzar;
    wp.progress_callback_user_data = &datos;
    wp.abort_callback = debeAbortar;
    wp.abort_callback_user_data = nullptr;
    if (!vad.empty()) {
        wp.vad = true;
        wp.vad_model_path = vad.c_str();
        wp.vad_params = whisper_vad_default_params();
        wp.vad_params.min_silence_duration_ms = 600; // pausas del profesor al escribir en el pizarrón
        wp.vad_params.speech_pad_ms = 250;           // no cortar el inicio ni el final de las palabras
    }

    const int r = whisper_full(ctx, wp, audio.data(), (int) audio.size());
    if (r != 0 || g_cancelar.load()) {
        LOG("whisper_full terminó con %d (cancelado: %d)", r, (int) g_cancelar.load());
        return nullptr;
    }

    const int ns = whisper_full_n_segments(ctx);
    jclass strCls = env->FindClass("java/lang/String");
    jobjectArray res = env->NewObjectArray(ns, strCls, nullptr);
    for (int i = 0; i < ns; i++) {
        std::string linea = std::to_string(whisper_full_get_segment_t0(ctx, i)) + "\t" +
                            std::to_string(whisper_full_get_segment_t1(ctx, i)) + "\t" +
                            whisper_full_get_segment_text(ctx, i);
        // NewStringUTF espera "UTF-8 modificado"; los acentos normales pasan sin problema,
        // pero un carácter cortado a la mitad podría fallar: lo armamos como byte[] → String.
        jbyteArray bytes = env->NewByteArray((jsize) linea.size());
        env->SetByteArrayRegion(bytes, 0, (jsize) linea.size(), reinterpret_cast<const jbyte *>(linea.data()));
        jclass charsetCls = env->FindClass("java/nio/charset/StandardCharsets");
        jfieldID utf8Id = env->GetStaticFieldID(charsetCls, "UTF_8", "Ljava/nio/charset/Charset;");
        jobject utf8 = env->GetStaticObjectField(charsetCls, utf8Id);
        jmethodID ctor = env->GetMethodID(strCls, "<init>", "([BLjava/nio/charset/Charset;)V");
        jobject s = env->NewObject(strCls, ctor, bytes, utf8);
        env->SetObjectArrayElement(res, i, s);
        env->DeleteLocalRef(s);
        env->DeleteLocalRef(utf8);
        env->DeleteLocalRef(charsetCls);
        env->DeleteLocalRef(bytes);
    }
    return res;
}

} // extern "C"
