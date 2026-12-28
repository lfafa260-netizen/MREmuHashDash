#include "Android.h"

#ifdef ANDROID
#include <jni.h>
#include "AppContext.h"
#include "AppManagerEvents.h"
#include "MREApi/IO.h"
#include <algorithm>
#include <atomic>
#include <SFML/Window.hpp>
#include <SFML/Graphics.hpp>
#include <spdlog/spdlog.h>
#include <spdlog/sinks/ringbuffer_sink.h>
#include <vmio.h>
#include "App.h"
#include "Graphic.h"

extern std::atomic<int> g_screenRotation;

// Called by MainActivity when a game has been opened (file descriptor
// transferred from the library, or from an ACTION_VIEW intent). The fd
// stays valid for the lifetime of the process and ownership passes to the
// engine. This blocks until the app manager exists, so Kotlin calls it from
// a background thread.
extern "C" JNIEXPORT void JNICALL
Java_com_ximikboda_mremu_MainActivity_nativeLoadVxpFile(JNIEnv* env, jobject thiz, jint fd, jstring j_path) {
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

// Called by the Material gameplay overlay (MainActivity) for every
// virtual key press/release/repeat. Delivery goes through AppContext's
// thread-safe event queue, exactly like the SFML keyboard handler, so it
// is safe to call from the Android UI thread.
extern "C" JNIEXPORT void JNICALL
Java_com_ximikboda_mremu_MainActivity_nativeSendKey(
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
Java_com_ximikboda_mremu_MainActivity_nativeSetScreenRotation(
        JNIEnv* /*env*/,
        jobject /*thiz*/,
        jint rotation
) {
    g_screenRotation.store(static_cast<int>(rotation), std::memory_order_relaxed);
}

namespace {

std::shared_ptr<spdlog::sinks::ringbuffer_sink_mt> engine_log_sink;

std::string join_log_lines(const std::vector<std::string>& lines) {
    std::string out;
    for (const auto& line : lines) {
        if (!out.empty())
            out += '\n';
        out += line;
    }
    return out;
}

} // namespace

void Android::install_log_sink() {
    if (engine_log_sink)
        return;
    engine_log_sink = std::make_shared<spdlog::sinks::ringbuffer_sink_mt>(512);
    if (auto logger = spdlog::default_logger())
        logger->sinks().push_back(engine_log_sink);
}

// Returns the most recent engine log lines (used by the in-app engine log
// panel in the library screen, so failures can be diagnosed on-device).
extern "C" JNIEXPORT jstring JNICALL
Java_com_ximikboda_mremu_MainActivity_nativeGetEngineLog(JNIEnv* env, jobject thiz) {
    std::string text;
    if (engine_log_sink)
        text = join_log_lines(engine_log_sink->last_formatted(120));
    return env->NewStringUTF(text.c_str());
}

// Returns the name of the currently foreground (running) app, or an empty
// string when no game is running. Polled by the UI while playing.
extern "C" JNIEXPORT jstring JNICALL
Java_com_ximikboda_mremu_MainActivity_nativeGetForegroundAppName(JNIEnv* env, jobject thiz) {
    if (!AppContext::get_app_manager())
        return env->NewStringUTF("");

    const auto name_view = AppContext::get_foreground_app_name();
    const std::string name((const char*)name_view.data(), name_view.size());
    return env->NewStringUTF(name.c_str());
}

// Closes the foreground game (if any) and clears the emulated screen so
// the library UI can be shown again in the same activity.
extern "C" JNIEXPORT void JNICALL
Java_com_ximikboda_mremu_MainActivity_nativeExitGame(JNIEnv* /*env*/, jobject /*thiz*/) {
    if (AppContext::get_app_manager()) {
        if (App* foreground = AppContext::get_foreground_app())
            AppContext::close_app_by_phandle(foreground->phandle, false, true);
    }

    if (auto* graphic = Graphic::getPtr()) {
        std::fill(graphic->screen.begin(), graphic->screen.end(), uint16_t{0});
        graphic->screen_changed = true;
    }
}

#endif
