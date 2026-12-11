// SPDX-License-Identifier: GPL-3.0-or-later
#include <windows.h>
#include <roapi.h>
#include <systemmediatransportcontrolsinterop.h>
#include <winrt/Windows.Foundation.h>
#include <winrt/Windows.Media.h>
#include <jni.h>
#include <deque>
#include <memory>
#include <mutex>

using namespace winrt::Windows::Media;

struct Commands {
    std::mutex lock;
    std::deque<int> pending;
};

struct MediaSession {
    bool apartment = false;
    SystemMediaTransportControls control{nullptr};
    winrt::event_token buttons{};
    std::shared_ptr<Commands> commands = std::make_shared<Commands>();
    ~MediaSession() {
        if (control) {
            try {
                control.ButtonPressed(buttons);
                control.IsEnabled(false);
            } catch (...) {}
            control = nullptr;
        }
        if (apartment) RoUninitialize();
    }
};

static winrt::hstring text(JNIEnv* env, jstring value) {
    auto chars = env->GetStringChars(value, nullptr);
    if (!chars) throw std::bad_alloc{};
    try {
        winrt::hstring result(reinterpret_cast<const wchar_t*>(chars), env->GetStringLength(value));
        env->ReleaseStringChars(value, chars);
        return result;
    } catch (...) {
        env->ReleaseStringChars(value, chars);
        throw;
    }
}

extern "C" {
JNIEXPORT jlong JNICALL Java_com_prism_desktop_audio_NativeAudio_mediaOpen(JNIEnv*, jclass, jlong hwnd) {
    try {
        auto session = std::make_unique<MediaSession>();
        auto hr = RoInitialize(RO_INIT_SINGLETHREADED);
        if (FAILED(hr) && hr != RPC_E_CHANGED_MODE) return 0;
        session->apartment = SUCCEEDED(hr);
        auto factory = winrt::get_activation_factory<SystemMediaTransportControls, ISystemMediaTransportControlsInterop>();
        winrt::check_hresult(factory->GetForWindow(reinterpret_cast<HWND>(hwnd),
            winrt::guid_of<SystemMediaTransportControls>(), winrt::put_abi(session->control)));
        auto commands = session->commands;
        session->buttons = session->control.ButtonPressed([commands](auto const&, auto const& event) {
            int command;
            switch (event.Button()) {
                case SystemMediaTransportControlsButton::Play: command = 1; break;
                case SystemMediaTransportControlsButton::Pause: command = 2; break;
                case SystemMediaTransportControlsButton::Previous: command = 3; break;
                case SystemMediaTransportControlsButton::Next: command = 4; break;
                default: return;
            }
            std::lock_guard<std::mutex> guard(commands->lock);
            if (commands->pending.size() < 32) commands->pending.push_back(command);
        });
        return reinterpret_cast<jlong>(session.release());
    } catch (...) { return 0; }
}

JNIEXPORT void JNICALL Java_com_prism_desktop_audio_NativeAudio_mediaUpdate(JNIEnv* env, jclass, jlong ptr,
        jstring title, jstring artist, jboolean playing, jboolean active, jboolean next, jboolean previous) {
    try {
        auto& control = reinterpret_cast<MediaSession*>(ptr)->control;
        control.IsEnabled(active);
        control.IsPlayEnabled(active);
        control.IsPauseEnabled(active);
        control.IsNextEnabled(next);
        control.IsPreviousEnabled(previous);
        control.PlaybackStatus(!active ? MediaPlaybackStatus::Closed : playing ? MediaPlaybackStatus::Playing : MediaPlaybackStatus::Paused);
        auto display = control.DisplayUpdater();
        if (active) {
            display.Type(MediaPlaybackType::Music);
            display.MusicProperties().Title(text(env, title));
            display.MusicProperties().Artist(text(env, artist));
        } else display.ClearAll();
        display.Update();
    } catch (...) {}
}

JNIEXPORT jint JNICALL Java_com_prism_desktop_audio_NativeAudio_mediaCommand(JNIEnv*, jclass, jlong ptr) {
    auto commands = reinterpret_cast<MediaSession*>(ptr)->commands;
    std::lock_guard<std::mutex> guard(commands->lock);
    if (commands->pending.empty()) return 0;
    int command = commands->pending.front();
    commands->pending.pop_front();
    return command;
}
JNIEXPORT void JNICALL Java_com_prism_desktop_audio_NativeAudio_mediaClose(JNIEnv*, jclass, jlong ptr) {
    delete reinterpret_cast<MediaSession*>(ptr);
}
}
