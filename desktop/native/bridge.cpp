// SPDX-License-Identifier: GPL-3.0-or-later
#define MA_NO_DECODING
#define MA_NO_ENCODING
#define MA_NO_RESOURCE_MANAGER
#define MA_NO_ENGINE
#define MINIAUDIO_IMPLEMENTATION
#include "miniaudio.h"
#include "sonic.h"
#include <jni.h>
#include <memory>
#include <algorithm>
#include <vector>
#include <cwchar>
#include <cmath>
#include <windows.h>
#include <wincrypt.h>
#include "PcmRing.hpp"
static_assert(std::atomic<uint64_t>::is_always_lock_free && std::atomic<float>::is_always_lock_free);
struct Output {
    PcmRing ring{16384};
    ma_context context{}; ma_device device{};
    bool contextReady=false, deviceReady=false;
    std::atomic<bool> paused{true};
    std::atomic<float> volume{0.8f};
    std::atomic<bool> stopped{false};
    std::atomic<uint64_t> underruns{0};
    ~Output(){ if(deviceReady) ma_device_uninit(&device); if(contextReady) ma_context_uninit(&context); }
};
static void callback(ma_device* device,void* out,const void*,ma_uint32 frames) {
    auto* p=static_cast<Output*>(device->pUserData); auto* dst=static_cast<float*>(out);
    if(p->paused.load(std::memory_order_relaxed)) {std::fill(dst,dst+frames*2,0.0f);return;}
    auto n=p->ring.read(dst,frames); if(n<frames) p->underruns.fetch_add(1,std::memory_order_relaxed);
    float v=p->volume.load(std::memory_order_relaxed);
    for(uint64_t i=0;i<n*2;i++) dst[i]=std::clamp(dst[i]*v,-1.0f,1.0f);
}
static Output* output(jlong p){return reinterpret_cast<Output*>(p);}
static sonicStream sonic(jlong p){return reinterpret_cast<sonicStream>(p);}
extern "C" {
JNIEXPORT jobjectArray JNICALL Java_com_prism_desktop_audio_NativeAudio_devices(JNIEnv* env,jclass) {
    try {
        Output output;
        ma_backend backend = ma_backend_wasapi;
        if (ma_context_init(&backend, 1, nullptr, &output.context) != MA_SUCCESS) return nullptr;
        output.contextReady = true;
        ma_device_info* devices = nullptr;
        ma_uint32 count = 0;
        if (ma_context_get_devices(&output.context, &devices, &count, nullptr, nullptr) != MA_SUCCESS) return nullptr;
        auto result = env->NewObjectArray(count * 2, env->FindClass("java/lang/String"), nullptr);
        if (!result) return nullptr;
        for (ma_uint32 i = 0; i < count; ++i) {
            const auto& device = devices[i];
            size_t idLen = 0;
            while (idLen < sizeof(device.id.wasapi)/sizeof(device.id.wasapi[0]) && device.id.wasapi[idLen]) ++idLen;
            auto id = env->NewString(reinterpret_cast<const jchar*>(device.id.wasapi), static_cast<jsize>(idLen));
            wchar_t label[MA_MAX_DEVICE_NAME_LENGTH + 1]{};
            MultiByteToWideChar(CP_UTF8, 0, device.name, -1, label, MA_MAX_DEVICE_NAME_LENGTH + 1);
            auto name = env->NewString(reinterpret_cast<const jchar*>(label), static_cast<jsize>(wcslen(label)));
            if (!id || !name) return nullptr;
            env->SetObjectArrayElement(result, 2*i, id);
            env->SetObjectArrayElement(result, 2*i+1, name);
            env->DeleteLocalRef(id);
            env->DeleteLocalRef(name);
            if (env->ExceptionCheck()) return nullptr;
        }
        return result;
    } catch(...) { return nullptr; }
}

static jlong openOutput(const ma_device_id* id) {
    auto p = std::make_unique<Output>();
    ma_backend backend = ma_backend_wasapi;
    if (ma_context_init(&backend, 1, nullptr, &p->context) != MA_SUCCESS) return 0;
    p->contextReady = true;
    auto cfg = ma_device_config_init(ma_device_type_playback);
    cfg.playback.pDeviceID = id;
    cfg.playback.format = ma_format_f32;
    cfg.playback.channels = 2;
    cfg.sampleRate = 48000;
    cfg.periodSizeInFrames = 480;
    cfg.dataCallback = callback;
    cfg.pUserData = p.get();
    cfg.notificationCallback = [](const ma_device_notification* n) {
        auto* output = static_cast<Output*>(n->pDevice->pUserData);
        if (n->type == ma_device_notification_type_stopped) output->stopped.store(true);
        if (n->type == ma_device_notification_type_started) output->stopped.store(false);
    };
    if (ma_device_init(&p->context, &cfg, &p->device) != MA_SUCCESS) return 0;
    p->deviceReady = true;
    if (ma_device_start(&p->device) != MA_SUCCESS) return 0;
    return reinterpret_cast<jlong>(p.release());
}

JNIEXPORT jlong JNICALL Java_com_prism_desktop_audio_NativeAudio_open(JNIEnv*,jclass) {
    try { return openOutput(nullptr); } catch(...) { return 0; }
}
JNIEXPORT jlong JNICALL Java_com_prism_desktop_audio_NativeAudio_openSelected(JNIEnv* env,jclass,jstring value) {
    try {
        ma_device_id id{};
        const auto len = env->GetStringLength(value);
        if (len > 0 && static_cast<size_t>(len) < sizeof(id.wasapi)/sizeof(id.wasapi[0])) {
            env->GetStringRegion(value, 0, len, reinterpret_cast<jchar*>(id.wasapi));
            if (env->ExceptionCheck()) return 0;
            if (auto handle = openOutput(&id)) return handle;
        }
        return openOutput(nullptr);
    } catch(...) { return 0; }
}
JNIEXPORT jboolean JNICALL Java_com_prism_desktop_audio_NativeAudio_stopped(JNIEnv*,jclass,jlong handle) {
    return output(handle)->stopped.load();
}
JNIEXPORT void JNICALL Java_com_prism_desktop_audio_NativeAudio_close(JNIEnv*,jclass,jlong p){delete output(p);}
JNIEXPORT void JNICALL Java_com_prism_desktop_audio_NativeAudio_pause(JNIEnv*,jclass,jlong p,jboolean v){output(p)->paused.store(v!=0);}
JNIEXPORT void JNICALL Java_com_prism_desktop_audio_NativeAudio_volume(JNIEnv*,jclass,jlong p,jfloat v){output(p)->volume.store(std::clamp(v,0.0f,1.0f));}
JNIEXPORT jlong JNICALL Java_com_prism_desktop_audio_NativeAudio_queued(JNIEnv*,jclass,jlong p){return output(p)->ring.queued();}
JNIEXPORT jlong JNICALL Java_com_prism_desktop_audio_NativeAudio_consumed(JNIEnv*,jclass,jlong p){return output(p)->ring.consumed();}
JNIEXPORT jlong JNICALL Java_com_prism_desktop_audio_NativeAudio_underruns(JNIEnv*,jclass,jlong p){return output(p)->underruns.load();}
JNIEXPORT jint JNICALL Java_com_prism_desktop_audio_NativeAudio_write(JNIEnv* e,jclass,jlong p,jfloatArray data,jint offset,jint frames){
    if(offset<0 || frames<0 || (static_cast<int64_t>(offset)+frames)*2>e->GetArrayLength(data)) return -1;
    auto* src=e->GetFloatArrayElements(data,nullptr);if(!src)return -1;
    auto n=output(p)->ring.write(src+offset*2,frames);e->ReleaseFloatArrayElements(data,src,JNI_ABORT);return static_cast<jint>(n);
}
JNIEXPORT jlong JNICALL Java_com_prism_desktop_audio_NativeAudio_sonicOpen(JNIEnv*,jclass,jfloat speed,jfloat pitch){
    auto s=sonicCreateStream(48000,2);if(!s)return 0; sonicSetSpeed(s,speed);sonicSetPitch(s,pitch);return reinterpret_cast<jlong>(s);
}
JNIEXPORT void JNICALL Java_com_prism_desktop_audio_NativeAudio_sonicClose(JNIEnv*,jclass,jlong p){sonicDestroyStream(sonic(p));}
JNIEXPORT jboolean JNICALL Java_com_prism_desktop_audio_NativeAudio_sonicWrite(JNIEnv* e,jclass,jlong p,jfloatArray data,jint frames){
    if(frames<0||static_cast<int64_t>(frames)*2>e->GetArrayLength(data))return false; auto* d=e->GetFloatArrayElements(data,nullptr);if(!d)return false;
    int ok=sonicWriteFloatToStream(sonic(p),d,frames);e->ReleaseFloatArrayElements(data,d,JNI_ABORT);return ok!=0;
}
JNIEXPORT jint JNICALL Java_com_prism_desktop_audio_NativeAudio_sonicRead(JNIEnv* e,jclass,jlong p,jfloatArray data){
    auto* d=e->GetFloatArrayElements(data,nullptr);if(!d)return -1; int n=sonicReadFloatFromStream(sonic(p),d,e->GetArrayLength(data)/2);e->ReleaseFloatArrayElements(data,d,0);return n;
}
JNIEXPORT jboolean JNICALL Java_com_prism_desktop_audio_NativeAudio_sonicFlush(JNIEnv*,jclass,jlong p){return sonicFlushStream(sonic(p))!=0;}
// Current-user DPAPI. No plaintext fallback. This is a storage primitive, not provider sign-in.
JNIEXPORT jbyteArray JNICALL Java_com_prism_desktop_audio_NativeAudio_dpapi(JNIEnv* e,jclass,jbyteArray bytes,jboolean encrypt){
    auto n=e->GetArrayLength(bytes);if(n<1||n>1048576)return nullptr;
    std::vector<BYTE> buf(n); e->GetByteArrayRegion(bytes,0,n,reinterpret_cast<jbyte*>(buf.data()));
    DATA_BLOB in{static_cast<DWORD>(n),buf.data()},out{};
    BOOL ok=encrypt?CryptProtectData(&in,L"Prism Glass",nullptr,nullptr,nullptr,CRYPTPROTECT_UI_FORBIDDEN,&out):CryptUnprotectData(&in,nullptr,nullptr,nullptr,nullptr,CRYPTPROTECT_UI_FORBIDDEN,&out);
    SecureZeroMemory(buf.data(),buf.size());if(!ok)return nullptr;
    auto result=e->NewByteArray(out.cbData);if(result)e->SetByteArrayRegion(result,0,out.cbData,reinterpret_cast<jbyte*>(out.pbData));
    SecureZeroMemory(out.pbData,out.cbData);LocalFree(out.pbData);return result;
}
}
