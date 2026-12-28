#include "Android.h"

#ifdef ANDROID
#include <jni.h>
#include "AppContext.h"
#include "AppManagerEvents.h"
#include "MREApi/IO.h"
#include <atomic>
#include <SFML/Window.hpp>
#include <SFML/Graphics.hpp>
#include <vmio.h>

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

// Maps the overlay's stable key ids (see GameplayControls.kt, VmKeys)
// to VM key codes. Ids are intentionally decoupled from VM_* values so
// the Kotlin side never needs the SDK header numbers.
static int overlay_key_to_vm(int key_id) {
    switch (key_id) {
        case 0:  return VM_KEY_UP;
        case 1:  return VM_KEY_DOWN;
        case 2:  return VM_KEY_LEFT;
        case 3:  return VM_KEY_RIGHT;
        case 4:  return VM_KEY_OK;
        case 5:  return VM_KEY_LEFT_SOFTKEY;
        case 6:  return VM_KEY_RIGHT_SOFTKEY;
        case 7:  return VM_KEY_CLEAR;
        case 8:  return VM_KEY_BACK;
        case 9:  return VM_KEY_NUM0;
        case 10: return VM_KEY_NUM1;
        case 11: return VM_KEY_NUM2;
        case 12: return VM_KEY_NUM3;
        case 13: return VM_KEY_NUM4;
        case 14: return VM_KEY_NUM5;
        case 15: return VM_KEY_NUM6;
        case 16: return VM_KEY_NUM7;
        case 17: return VM_KEY_NUM8;
        case 18: return VM_KEY_NUM9;
        case 19: return VM_KEY_STAR;
        case 20: return VM_KEY_POUND;
        case 21: return VM_KEY_VOL_UP;
        case 22: return VM_KEY_VOL_DOWN;
        default: return -1;
    }
}

// Called by the Material gameplay overlay (EmulatorActivity) for every
// virtual key press/release/repeat. Delivery goes through AppContext's
// thread-safe event queue, exactly like the SFML keyboard handler, so it
// is safe to call from the Android UI thread.
extern "C" JNIEXPORT void JNICALL
Java_com_ximikboda_mremu_EmulatorActivity_nativeSendKey(
        JNIEnv* /*env*/,
        jobject /*thiz*/,
        jint key_id,
        jint event_type) // 0 = down, 1 = up, 2 = repeat
{
    const int vm_key = overlay_key_to_vm(key_id);
    if (vm_key < 0)
        return;

    const int vm_event = (event_type == 0) ? VM_KEY_EVENT_DOWN
                       : (event_type == 1) ? VM_KEY_EVENT_UP
                                           : VM_KEY_EVENT_REPEAT;

    if (AppContext::get_app_manager())
        AppContext::push_event(Event::input{ Event::keyboard{ vm_event, vm_key } });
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
