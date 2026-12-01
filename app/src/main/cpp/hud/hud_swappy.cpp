// Proof-only bridge: one owner thread and one clear HUD window.
// AndroidX AGDK Frame Pacing 2.1.3 (Apache-2.0).
#include <jni.h>
#include <EGL/egl.h>
#include <android/native_window_jni.h>
#include <swappy/swappyGL.h>
#include <swappy/swappyGL_extra.h>
#include <thread>
namespace {
ANativeWindow* window = nullptr;
std::thread::id owner;
EGLContext context = EGL_NO_CONTEXT;
}
extern "C" JNIEXPORT jboolean JNICALL
Java_app_apexview_HudSwappy_nativeOpen(JNIEnv* env,jclass,jobject activity,jobject surface) {
    if(window || eglGetCurrentContext()==EGL_NO_CONTEXT)return JNI_FALSE;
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
    return JNI_TRUE;
}
extern "C" JNIEXPORT jboolean JNICALL
Java_app_apexview_HudSwappy_nativeSwap(JNIEnv*,jclass) {
    if(!window || owner!=std::this_thread::get_id() || context!=eglGetCurrentContext())return JNI_FALSE;
    return SwappyGL_swap(eglGetCurrentDisplay(),eglGetCurrentSurface(EGL_DRAW))?JNI_TRUE:JNI_FALSE;
}
extern "C" JNIEXPORT void JNICALL
Java_app_apexview_HudSwappy_nativeClose(JNIEnv*,jclass) {
    if(!window || owner!=std::this_thread::get_id())return;
    SwappyGL_destroy();ANativeWindow_release(window);window=nullptr;context=EGL_NO_CONTEXT;
}
