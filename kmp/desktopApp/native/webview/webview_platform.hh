#pragma once

#define WEBVIEW_HEADER
#include <webview.h>
#undef WEBVIEW_HEADER

#include <functional>
#include <memory>
#include <string>

namespace qplayer {
inline constexpr int width = 1100;
inline constexpr int height = 800;
using CookieCallback = std::function<void(std::string, const char *)>;

// JNI calls are serialized by Java. Native operations use the engine's UI thread.
class PlatformBrowser {
public:
    PlatformBrowser(bool visible, const std::string &title, const std::string &profile);
    ~PlatformBrowser();
    void invoke(std::function<void(webview_t)> action);
    bool isOpen() const;
    void focus();
    void getCookies(const std::string &url, CookieCallback callback);

private:
    struct Impl;
    std::unique_ptr<Impl> impl;
};
} // namespace qplayer
