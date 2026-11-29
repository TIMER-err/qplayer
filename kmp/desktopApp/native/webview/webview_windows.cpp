#include "webview_platform.hh"

#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#include <objbase.h>
#include <WebView2.h>
#include <wrl.h>

#include <algorithm>
#include <atomic>
#include <future>
#include <mutex>
#include <stdexcept>
#include <string_view>
#include <thread>
#include <utility>
#include <vector>

namespace qplayer {
namespace {
using Microsoft::WRL::Callback;
using Microsoft::WRL::ComPtr;

struct CloseHandleDeleter {
    void operator()(HANDLE handle) const { CloseHandle(handle); }
};
using Handle = std::unique_ptr<void, CloseHandleDeleter>;

struct FreeTaskMemory {
    void operator()(wchar_t *value) const { CoTaskMemFree(value); }
};
using TaskString = std::unique_ptr<wchar_t, FreeTaskMemory>;

std::wstring widen(const std::string &text) {
    if (text.empty()) return {};
    const auto length = static_cast<int>(text.size());
    const int size = MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS, text.data(), length, nullptr, 0);
    if (!size) throw std::runtime_error("invalid WebView2 UTF-8 text");
    std::wstring result(size, L'\0');
    MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS, text.data(), length, result.data(), size);
    return result;
}

void appendUtf8(std::string &result, std::wstring_view text) {
    if (text.empty()) return;
    const auto length = static_cast<int>(text.size());
    const int size = WideCharToMultiByte(CP_UTF8, 0, text.data(), length, nullptr, 0, nullptr, nullptr);
    if (!size) throw std::runtime_error("invalid WebView2 cookie text");
    const auto offset = result.size();
    result.resize(offset + size);
    WideCharToMultiByte(CP_UTF8, 0, text.data(), length, result.data() + offset, size, nullptr, nullptr);
}

// The official SDK loader honors this override before its default profile path.
// Keep it set through all of upstream's asynchronous environment/controller setup.
class ProfileOverride {
public:
    explicit ProfileOverride(const std::wstring &profile) {
        if (profile.empty() || profile.find(L'\0') != std::wstring::npos) {
            throw std::runtime_error("missing temporary WebView2 profile");
        }
        SetLastError(ERROR_SUCCESS);
        const DWORD size = GetEnvironmentVariableW(variable, nullptr, 0);
        if (size) {
            previous.resize(size);
            SetLastError(ERROR_SUCCESS);
            const DWORD length = GetEnvironmentVariableW(variable, previous.data(), size);
            if (length >= size || (!length && GetLastError() != ERROR_SUCCESS)) {
                throw std::runtime_error("cannot read the WebView2 profile override");
            }
            previous.resize(length);
            existed = true;
        } else {
            const DWORD error = GetLastError();
            if (error != ERROR_SUCCESS && error != ERROR_ENVVAR_NOT_FOUND) {
                throw std::runtime_error("cannot read the WebView2 profile override");
            }
            existed = error != ERROR_ENVVAR_NOT_FOUND;
        }
        if (!SetEnvironmentVariableW(variable, profile.c_str())) {
            throw std::runtime_error("cannot isolate the temporary WebView2 profile");
        }
    }

    ~ProfileOverride() { SetEnvironmentVariableW(variable, existed ? previous.c_str() : nullptr); }

private:
    static constexpr wchar_t variable[] = L"WEBVIEW2_USER_DATA_FOLDER";
    static inline std::mutex mutex;
    std::lock_guard<std::mutex> lock{mutex};
    std::wstring previous;
    bool existed = false;
};

class Apartment {
public:
    Apartment() {
        if (FAILED(CoInitializeEx(nullptr, COINIT_APARTMENTTHREADED))) {
            throw std::runtime_error("cannot initialize the WebView2 COM apartment");
        }
    }
    ~Apartment() { CoUninitialize(); }
};

class CookieRequest {
public:
    explicit CookieRequest(CookieCallback callback) : callback(std::move(callback)) {}
    ~CookieRequest() { finish({}, "WebView2 cookie query was cancelled"); }

    void finish(std::string header, const char *error) noexcept {
        if (auto reply = std::exchange(callback, {})) {
            try {
                reply(std::move(header), error);
            } catch (...) {
                // A JNI callback must not unwind through a COM callback or destructor.
            }
        }
    }

    HRESULT complete(HRESULT result, ICoreWebView2CookieList *list) noexcept {
        if (FAILED(result) || !list) {
            finish({}, "WebView2 cookie query failed");
            return S_OK;
        }
        UINT count = 0;
        if (FAILED(list->get_Count(&count))) {
            finish({}, "WebView2 cookie list is unavailable");
            return S_OK;
        }
        try {
            struct Match { size_t pathLength; TaskString name, value; };
            std::vector<Match> matches;
            matches.reserve(count);
            for (UINT i = 0; i < count; ++i) {
                ComPtr<ICoreWebView2Cookie> cookie;
                if (FAILED(list->GetValueAtIndex(i, &cookie)) || !cookie) continue;
                LPWSTR rawName = nullptr, rawValue = nullptr, rawPath = nullptr;
                const auto nameResult = cookie->get_Name(&rawName);
                TaskString name(rawName);
                if (FAILED(nameResult) || !name) continue;
                const auto valueResult = cookie->get_Value(&rawValue);
                TaskString value(rawValue);
                if (FAILED(valueResult) || !value) continue;
                const auto pathResult = cookie->get_Path(&rawPath);
                TaskString path(rawPath);
                matches.push_back({SUCCEEDED(pathResult) && path ? std::wstring_view(path.get()).size() : 0,
                                   std::move(name), std::move(value)});
            }
            // RFC 6265 orders longer paths first; preserve WebView2's order for ties.
            std::stable_sort(matches.begin(), matches.end(), [](const Match &a, const Match &b) {
                return a.pathLength > b.pathLength;
            });
            std::string header;
            for (const auto &match : matches) {
                if (!header.empty()) header += "; ";
                appendUtf8(header, match.name.get());
                header += '=';
                appendUtf8(header, match.value.get());
            }
            finish(std::move(header), nullptr);
        } catch (...) {
            finish({}, "WebView2 cookie query failed");
        }
        return S_OK;
    }

private:
    CookieCallback callback;
};
}

struct PlatformBrowser::Impl {
    explicit Impl(bool visible) : visible(visible), wake(CreateEventW(nullptr, FALSE, FALSE, nullptr)) {
        if (!wake) throw std::runtime_error("cannot create the WebView2 worker event");
    }

    const bool visible;
    std::atomic<bool> open{true};
    Handle wake;
    Handle browserProcess;
    std::thread worker;
    // Java serializes calls; an empty task on a wake signals shutdown.
    std::mutex taskMutex;
    std::packaged_task<void()> pending;

    // The HWND and all WebView2 interfaces are confined to worker's STA.
    HWND window = nullptr;
    HWND widget = nullptr;
    webview_t view = nullptr;
    ICoreWebView2Controller *controller = nullptr; // Borrowed from view.

    static LRESULT CALLBACK windowProc(HWND hwnd, UINT message, WPARAM wp, LPARAM lp) {
        if (message == WM_NCCREATE) {
            const auto *params = reinterpret_cast<const CREATESTRUCTW *>(lp);
            SetWindowLongPtrW(hwnd, GWLP_USERDATA, reinterpret_cast<LONG_PTR>(params->lpCreateParams));
        }
        auto *self = reinterpret_cast<Impl *>(GetWindowLongPtrW(hwnd, GWLP_USERDATA));
        if (!self) return DefWindowProcW(hwnd, message, wp, lp);
        switch (message) {
        case WM_CLOSE:
            self->open.store(false);
            ShowWindow(hwnd, SW_HIDE);
            return 0; // Java still owns the browser and can complete in-flight calls.
        case WM_SIZE:
            self->resize();
            break;
        case WM_MOVE:
            if (self->controller) self->controller->NotifyParentWindowPositionChanged();
            break;
        case WM_DPICHANGED: {
            const auto &bounds = *reinterpret_cast<const RECT *>(lp);
            SetWindowPos(hwnd, nullptr, bounds.left, bounds.top, bounds.right - bounds.left,
                         bounds.bottom - bounds.top, SWP_NOZORDER | SWP_NOACTIVATE);
            return 0;
        }
        case WM_ACTIVATE:
            if (self->visible && self->open.load() && LOWORD(wp) != WA_INACTIVE) self->focusView();
            break;
        case WM_NCDESTROY:
            SetWindowLongPtrW(hwnd, GWLP_USERDATA, 0);
            break;
        }
        return DefWindowProcW(hwnd, message, wp, lp);
    }

    void resize() const {
        RECT client{};
        if (widget && GetClientRect(window, &client)) {
            MoveWindow(widget, 0, 0, client.right, client.bottom, TRUE);
        }
    }

    void focusView() const {
        if (controller) controller->MoveFocus(COREWEBVIEW2_MOVE_FOCUS_REASON_PROGRAMMATIC);
    }

    void initialize(const std::wstring &title, const std::wstring &profile) {
        constexpr wchar_t windowClass[] = L"QPlayerWebView2Host";
        const HINSTANCE instance = GetModuleHandleW(nullptr);
        WNDCLASSW wc{};
        wc.lpfnWndProc = windowProc;
        wc.hInstance = instance;
        wc.hCursor = LoadCursorW(nullptr, MAKEINTRESOURCEW(32512)); // IDC_ARROW
        wc.hbrBackground = reinterpret_cast<HBRUSH>(COLOR_WINDOW + 1);
        wc.lpszClassName = windowClass;
        if (!RegisterClassW(&wc) && GetLastError() != ERROR_CLASS_ALREADY_EXISTS) {
            throw std::runtime_error("cannot register the WebView2 host window");
        }
        // A real HWND is needed by WebView2, but neither upstream nor we show
        // this top-level window for a script session. The child may still render.
        window = CreateWindowExW(0, windowClass, title.c_str(), WS_OVERLAPPEDWINDOW | WS_CLIPCHILDREN,
                                 CW_USEDEFAULT, CW_USEDEFAULT, width, height,
                                 nullptr, nullptr, instance, this);
        if (!window) throw std::runtime_error("cannot create the WebView2 host window");
        {
            ProfileOverride override(profile);
            view = webview_create(0, window);
        }
        if (!view) throw std::runtime_error("WebView2 initialization failed");
        controller = static_cast<ICoreWebView2Controller *>(
            webview_get_native_handle(view, WEBVIEW_NATIVE_HANDLE_KIND_BROWSER_CONTROLLER));
        widget = static_cast<HWND>(webview_get_native_handle(view, WEBVIEW_NATIVE_HANDLE_KIND_UI_WIDGET));
        ComPtr<ICoreWebView2> core;
        UINT32 pid = 0;
        if (!controller || FAILED(controller->get_CoreWebView2(&core)) || !core ||
            FAILED(core->get_BrowserProcessId(&pid)) || !pid) {
            throw std::runtime_error("cannot identify the WebView2 browser process");
        }
        browserProcess.reset(OpenProcess(SYNCHRONIZE, FALSE, pid));
        if (!browserProcess) throw std::runtime_error("cannot track the WebView2 browser process");
        if (!widget || webview_set_size(view, width, height, WEBVIEW_HINT_NONE) != WEBVIEW_ERROR_OK) {
            throw std::runtime_error("cannot size the WebView2 host window");
        }
        resize();
        if (visible) ShowWindow(window, SW_SHOW);
    }

    void cleanup() {
        open.store(false);
        if (window) ShowWindow(window, SW_HIDE);
        if (controller) std::exchange(controller, nullptr)->Close();
        widget = nullptr;
        if (view) webview_destroy(std::exchange(view, nullptr));
        if (window) DestroyWindow(std::exchange(window, nullptr));
    }

    void pump() {
        const HANDLE event = wake.get();
        for (;;) {
            const DWORD result = MsgWaitForMultipleObjectsEx(1, &event, INFINITE, QS_ALLINPUT, MWMO_INPUTAVAILABLE);
            if (result == WAIT_OBJECT_0) {
                std::packaged_task<void()> action;
                {
                    std::lock_guard<std::mutex> lock(taskMutex);
                    action = std::move(pending);
                }
                if (!action.valid()) return;
                action();
            } else if (result == WAIT_OBJECT_0 + 1) {
                MSG message{};
                if (PeekMessageW(&message, nullptr, 0, 0, PM_REMOVE)) {
                    TranslateMessage(&message);
                    DispatchMessageW(&message);
                }
            }
        }
    }

    void join() {
        if (worker.joinable()) worker.join();
        // The STA has closed the controller and released its apartment. Retain
        // the process handle across that teardown, then let Java delete the profile.
        // A stuck runtime is bounded as before; Java retries locked-file deletion.
        if (browserProcess) WaitForSingleObject(browserProcess.get(), 10000);
    }
};

PlatformBrowser::PlatformBrowser(bool visible, const std::string &title, const std::string &profile)
    : impl(std::make_unique<Impl>(visible)) {
    USEROBJECTFLAGS flags{};
    DWORD size = 0;
    if (!GetUserObjectInformationW(GetProcessWindowStation(), UOI_FLAGS, &flags, sizeof flags, &size) ||
        !(flags.dwFlags & WSF_VISIBLE)) {
        throw std::runtime_error("no interactive Windows desktop is available");
    }
    std::promise<void> ready;
    auto started = ready.get_future();
    impl->worker = std::thread([state = impl.get(), title = widen(title), profile = widen(profile),
                                ready = std::move(ready)]() mutable {
        try {
            Apartment apartment;
            try {
                state->initialize(title, profile);
            } catch (...) {
                state->cleanup();
                throw;
            }
            ready.set_value();
            state->pump();
            state->cleanup();
        } catch (...) {
            ready.set_exception(std::current_exception());
        }
    });
    try {
        started.get();
    } catch (...) {
        impl->join();
        throw;
    }
}

PlatformBrowser::~PlatformBrowser() {
    SetEvent(impl->wake.get());
    impl->join();
}

void PlatformBrowser::invoke(std::function<void(webview_t)> action) {
    std::packaged_task<void()> task([state = impl.get(), action = std::move(action)] { action(state->view); });
    auto completed = task.get_future();
    {
        std::lock_guard<std::mutex> lock(impl->taskMutex);
        impl->pending = std::move(task);
        SetEvent(impl->wake.get());
    }
    completed.get();
}

bool PlatformBrowser::isOpen() const { return impl->open.load(); }

void PlatformBrowser::focus() {
    if (!impl->visible || !isOpen()) return;
    invoke([state = impl.get()](webview_t) {
        if (!state->open.load()) return;
        ShowWindow(state->window, SW_RESTORE);
        SetForegroundWindow(state->window);
        state->focusView();
    });
}

void PlatformBrowser::getCookies(const std::string &url, CookieCallback callback) {
    auto request = std::make_shared<CookieRequest>(std::move(callback));
    try {
        auto uri = widen(url);
        // An empty URI would ask WebView2 for every cookie, not a scoped header.
        if (uri.empty() || uri.find(L'\0') != std::wstring::npos) {
            request->finish({}, "a URL is required for the WebView2 cookie query");
            return;
        }
        invoke([state = impl.get(), uri = std::move(uri), request](webview_t) {
            ComPtr<ICoreWebView2> core;
            ComPtr<ICoreWebView2_2> extended;
            ComPtr<ICoreWebView2CookieManager> manager;
            if (FAILED(state->controller->get_CoreWebView2(&core)) || !core ||
                FAILED(core.As(&extended)) || FAILED(extended->get_CookieManager(&manager)) || !manager) {
                request->finish({}, "WebView2 cookie manager is unavailable");
                return;
            }
            // The native cookie store includes HttpOnly cookies. The handler
            // owns only the request; it can be released after the host goes away.
            auto handler = Callback<ICoreWebView2GetCookiesCompletedHandler>(
                [request](HRESULT status, ICoreWebView2CookieList *cookies) {
                    return request->complete(status, cookies);
                });
            if (!handler || FAILED(manager->GetCookies(uri.c_str(), handler.Get()))) {
                request->finish({}, "WebView2 cookie query failed");
            }
        });
    } catch (...) {
        request->finish({}, "WebView2 cookie query failed");
    }
}
}
