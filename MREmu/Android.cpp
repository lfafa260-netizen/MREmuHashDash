#include "Android.h"

#ifdef ANDROID
#include <jni.h>
#include "AppContext.h"
#include "AppManagerEvents.h"
#include "MREApi/IO.h"
#include <atomic>
#include <SFML/Window.hpp>
#include <SFML/Graphics.hpp>

extern std::atomic<int> g_screenRotation;

// Called by EmulatorActivity when a game has been opened (file descriptor
// transferred from LauncherActivity or from an ACTION_VIEW intent). The fd
// stays valid for the lifetime of the process and ownership passes to the
// engine. This blocks until the app manager exists, so Kotlin calls it from
// a background thread.
extern "C" JNIEXPORT void JNICALL
Java_com_ximikboda_mremu_EmulatorActivity_nativeLoadVxpFile(JNIEnv* env, jobject thiz, jint fd, jstring j_path) {
    const char* path_cstr = env->GetStringUTFChars(j_path, nullptr);

    while (!AppContext::get_app_manager())
        sf::sleep(sf::seconds(0.2));

    AppContext::push_event(Event::launch{ Event::fd_app{fd, path_cstr} });

    env->ReleaseStringUTFChars(j_path, path_cstr);
}

extern "C" JNIEXPORT void JNICALL
Java_com_ximikboda_mremu_ImeController_nativeOnImeTextChanged(
    JNIEnv* env, jobject thiz, jstring jText,
    jint selStart, jint selEnd, jint compStart, jint compEnd)
{
    const jchar* chars = env->GetStringChars(jText, nullptr);
    jsize len = env->GetStringLength(jText);

    std::u16string text(reinterpret_cast<const char16_t*>(chars), len);
    env->ReleaseStringChars(jText, chars);

    AppContext::push_event(Event::input{ 
        Event::andoid_ime{ text, selStart, selEnd, compStart, compEnd } });
}

extern "C" JNIEXPORT void JNICALL
Java_com_ximikboda_mremu_EmulatorActivity_nativeSetScreenRotation(
        JNIEnv* /*env*/,
        jobject /*thiz*/,
        jint rotation
) {
    g_screenRotation.store(static_cast<int>(rotation), std::memory_order_relaxed);
}

#endif
