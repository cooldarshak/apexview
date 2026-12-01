// Proof-only bridge: one owner thread and one clear HUD window.
// AndroidX AGDK Frame Pacing 2.1.3 (Apache-2.0).
#include <jni.h>
#include <EGL/egl.h>
#include <android/native_window_jni.h>
#include <swappy/swappyGL.h>
#include <swappy/swappyGL_extra.h>
#include <thread>
#include <mutex>
namespace {
ANativeWindow* window = nullptr;
std::thread::id owner;
EGLContext context = EGL_NO_CONTEXT;
EGLDisplay display = EGL_NO_DISPLAY;
EGLSurface drawable = EGL_NO_SURFACE;
std::mutex guard;
}
extern "C" JNIEXPORT jboolean JNICALL
Java_app_apexview_HudSwappy_nativeOpen(JNIEnv* env,jclass,jobject activity,jobject surface) {
    std::lock_guard<std::mutex> lock(guard);
    if(window || eglGetCurrentContext()==EGL_NO_CONTEXT || eglGetCurrentSurface(EGL_DRAW)==EGL_NO_SURFACE)return JNI_FALSE;
    auto* target=ANativeWindow_fromSurface(env,surface);
    if(!target)return JNI_FALSE;
    if(!SwappyGL_init(env,activity)) { ANativeWindow_release(target);return JNI_FALSE; }
    if(!SwappyGL_isEnabled() || !SwappyGL_setWindow(target)) {
        SwappyGL_destroy();ANativeWindow_release(target);return JNI_FALSE;
    }
    SwappyGL_setUseAffinity(false);
    SwappyGL_setAutoSwapInterval(false);
    SwappyGL_setSwapIntervalNS(16666667ULL);
    SwappyGL_setFenceTimeoutNS(50000000ULL);
    window=target;owner=std::this_thread::get_id();context=eglGetCurrentContext();
    display=eglGetCurrentDisplay();drawable=eglGetCurrentSurface(EGL_DRAW);
    return JNI_TRUE;
}
extern "C" JNIEXPORT jboolean JNICALL
Java_app_apexview_HudSwappy_nativeSwap(JNIEnv*,jclass) {
    std::lock_guard<std::mutex> lock(guard);
    if(!window || owner!=std::this_thread::get_id() || context!=eglGetCurrentContext() || display!=eglGetCurrentDisplay() || drawable!=eglGetCurrentSurface(EGL_DRAW))return JNI_FALSE;
    return SwappyGL_swap(display,drawable)?JNI_TRUE:JNI_FALSE;
}
extern "C" JNIEXPORT jboolean JNICALL
Java_app_apexview_HudSwappy_nativeClose(JNIEnv*,jclass) {
    std::lock_guard<std::mutex> lock(guard);
    if(!window || owner!=std::this_thread::get_id())return JNI_FALSE;
    SwappyGL_destroy();ANativeWindow_release(window);window=nullptr;context=EGL_NO_CONTEXT;
    display=EGL_NO_DISPLAY;drawable=EGL_NO_SURFACE;
    return JNI_TRUE;
}
