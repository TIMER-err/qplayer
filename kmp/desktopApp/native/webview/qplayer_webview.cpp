#include "webview_platform.hh"

#include <jni.h>

#include <codecvt>
#include <locale>
#include <stdexcept>
#include <utility>

namespace qplayer {
namespace {
using Utf8 = std::wstring_convert<std::codecvt_utf8_utf16<char16_t>, char16_t>;

std::string toUtf8(JNIEnv *env, jstring value) {
    auto *chars = env->GetStringChars(value, nullptr);
    if (!chars) throw std::runtime_error("Could not read WebView argument");
    struct Release {
        JNIEnv *env;
        jstring value;
        const jchar *chars;
        ~Release() { env->ReleaseStringChars(value, chars); }
    } release{env, value, chars};
    std::u16string text(chars, chars + env->GetStringLength(value));
    return Utf8{}.to_bytes(text);
}

jstring toJava(JNIEnv *env, const std::string &value) {
    auto text = Utf8{}.from_bytes(value);
    return env->NewString(reinterpret_cast<const jchar *>(text.data()), static_cast<jsize>(text.size()));
}

class AttachedEnv {
public:
    explicit AttachedEnv(JavaVM *vm) : vm(vm) {
        if (vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) == JNI_EDETACHED) {
            attached = vm->AttachCurrentThreadAsDaemon(reinterpret_cast<void **>(&env), nullptr) == JNI_OK;
        }
    }
    ~AttachedEnv() { if (attached) vm->DetachCurrentThread(); }
    JNIEnv *env = nullptr;

private:
    JavaVM *vm;
    bool attached = false;
};

class Callback {
public:
    Callback(JNIEnv *env, jobject target, const char *name, const char *signature) {
        env->GetJavaVM(&vm);
        auto cls = env->GetObjectClass(target);
        method = env->GetMethodID(cls, name, signature);
        env->DeleteLocalRef(cls);
        if (!method) throw std::runtime_error("Missing Java WebView callback");
        ref = env->NewGlobalRef(target);
        if (!ref) throw std::runtime_error("Could not retain Java WebView callback");
    }
    ~Callback() {
        AttachedEnv env(vm);
        if (env.env) env.env->DeleteGlobalRef(ref);
    }
    Callback(const Callback &) = delete;
    Callback &operator=(const Callback &) = delete;

    void message(const char *payload) const noexcept {
        AttachedEnv attached(vm);
        auto *env = attached.env;
        if (!env) return;
        if (env->PushLocalFrame(2) < 0) { env->ExceptionClear(); return; }
        try { env->CallVoidMethod(ref, method, toJava(env, payload), jlong{0}); }
        catch (const std::range_error &) { /* Reject malformed UTF-8 from web content. */ }
        env->ExceptionClear();
        env->PopLocalFrame(nullptr);
    }

    void cookies(const std::string &header, const char *error) const noexcept {
        AttachedEnv attached(vm);
        auto *env = attached.env;
        if (!env) return;
        if (env->PushLocalFrame(2) < 0) { env->ExceptionClear(); return; }
        try {
            auto value = toJava(env, header);
            auto reason = error ? env->NewStringUTF(error) : nullptr;
            env->CallVoidMethod(ref, method, value, reason);
        } catch (const std::range_error &) {
            env->CallVoidMethod(ref, method, nullptr, env->NewStringUTF("Invalid cookie encoding"));
        }
        env->ExceptionClear();
        env->PopLocalFrame(nullptr);
    }

private:
    JavaVM *vm = nullptr;
    jobject ref = nullptr;
    jmethodID method = nullptr;
};

void check(webview_error_t error, const char *operation) {
    if (error < 0) throw std::runtime_error(operation);
}

struct Session {
    // Destroy the platform view before releasing its binding callback.
    Callback bridge;
    PlatformBrowser platform;

    Session(JNIEnv *env, bool visible, jstring title, jstring profile, jobject target)
        : bridge(env, target, "invoke", "(Ljava/lang/String;J)V"),
          platform(visible, toUtf8(env, title), toUtf8(env, profile)) {
        platform.invoke([this](webview_t browser) {
            view = browser;
            check(webview_bind(browser, "__qplayer", [](const char *id, const char *args, void *data) {
                auto *session = static_cast<Session *>(data);
                session->bridge.message(args);
                webview_return(session->view, id, 0, "");
            }, this), "Could not bind WebView JavaScript results");
        });
    }

    webview_t view = nullptr;
};

Session *session(jlong peer) { return reinterpret_cast<Session *>(peer); }

void fail(JNIEnv *env, const std::exception &error) {
    if (!env->ExceptionCheck()) {
        auto cls = env->FindClass("java/lang/IllegalStateException");
        if (cls) env->ThrowNew(cls, error.what());
    }
}
} // namespace
} // namespace qplayer

using namespace qplayer;
#define API(name) Java_dev_t1m3_qplayer_desktop_kmp_files_DesktopNativeBrowser_##name
extern "C" {
JNIEXPORT jlong JNICALL API(create)(JNIEnv *env, jclass, jboolean visible, jstring title,
                                    jstring profile, jobject bridge) {
    try { return reinterpret_cast<jlong>(new Session(env, visible, title, profile, bridge)); }
    catch (const std::exception &error) { fail(env, error); return 0; }
}

JNIEXPORT void JNICALL API(navigate)(JNIEnv *env, jclass, jlong peer, jstring url) {
    try {
        auto text = toUtf8(env, url);
        session(peer)->platform.invoke([&](webview_t w) { check(webview_navigate(w, text.c_str()), "WebView navigation failed"); });
    } catch (const std::exception &error) { fail(env, error); }
}

JNIEXPORT void JNICALL API(evaluate)(JNIEnv *env, jclass, jlong peer, jstring js) {
    try {
        auto text = toUtf8(env, js);
        session(peer)->platform.invoke([&](webview_t w) { check(webview_eval(w, text.c_str()), "WebView evaluation failed"); });
    } catch (const std::exception &error) { fail(env, error); }
}

JNIEXPORT void JNICALL API(cookies)(JNIEnv *env, jclass, jlong peer, jstring url, jobject target) {
    try {
        auto callback = std::make_shared<Callback>(env, target, "completed", "(Ljava/lang/String;Ljava/lang/String;)V");
        session(peer)->platform.getCookies(toUtf8(env, url), [callback](std::string header, const char *error) {
            callback->cookies(header, error);
        });
    } catch (const std::exception &error) { fail(env, error); }
}

JNIEXPORT jboolean JNICALL API(isOpen)(JNIEnv *, jclass, jlong peer) {
    return session(peer)->platform.isOpen();
}

JNIEXPORT void JNICALL API(focus)(JNIEnv *env, jclass, jlong peer) {
    try { session(peer)->platform.focus(); }
    catch (const std::exception &error) { fail(env, error); }
}

JNIEXPORT void JNICALL API(destroy)(JNIEnv *, jclass, jlong peer) { delete session(peer); }
}
