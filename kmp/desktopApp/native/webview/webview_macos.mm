#import <AppKit/AppKit.h>
#import <WebKit/WebKit.h>
#import <dispatch/dispatch.h>

#include "webview_platform.hh"

#include <algorithm>
#include <atomic>
#include <exception>
#include <stdexcept>
#include <utility>
#include <vector>

namespace qplayer {
namespace {

template <typename Action>
void onMain(Action action) {
    if ([NSThread isMainThread]) {
        @autoreleasepool { action(); }
        return;
    }
    auto *task = &action;
    __block std::exception_ptr error;
    dispatch_sync(dispatch_get_main_queue(), ^{
        @autoreleasepool {
            try {
                (*task)();
            } catch (...) {
                error = std::current_exception();
            }
        }
    });
    if (error) std::rethrow_exception(error);
}

std::string utf8(NSString *text) {
    const char *value = [text UTF8String];
    return value ? value : "";
}

struct CookieScope {
    std::string host;
    std::string path;
    bool secure;
};

bool matches(NSHTTPCookie *cookie, const CookieScope &scope, const std::string &path) {
    if ([cookie isSecure] && !scope.secure) return false;
    NSDate *expires = [cookie expiresDate];
    if (expires && [expires timeIntervalSinceNow] <= 0) return false;

    // Foundation exposes domain cookies with a leading dot; otherwise the
    // cookie is host-only. A suffix match must begin at a label boundary.
    const auto domain = utf8([[cookie domain] lowercaseString]);
    if (domain.empty()) return false;
    if (domain.front() == '.') {
        if (domain.size() == 1 ||
            !(scope.host.compare(0, scope.host.size(), domain, 1, std::string::npos) == 0 ||
              (scope.host.size() > domain.size() &&
               scope.host.compare(scope.host.size() - domain.size(), domain.size(), domain) == 0))) {
            return false;
        }
    } else if (scope.host != domain) {
        return false;
    }

    return scope.path.compare(0, path.size(), path) == 0 &&
           (scope.path.size() == path.size() || path.back() == '/' || scope.path[path.size()] == '/');
}

std::string cookieHeader(NSArray<NSHTTPCookie *> *cookies, const CookieScope &scope) {
    struct Match {
        size_t pathLength;
        NSHTTPCookie *cookie;
    };
    std::vector<Match> matchesForUrl;
    for (NSHTTPCookie *cookie in cookies) {
        auto path = utf8([cookie path]);
        if (path.empty()) path = "/";
        if (matches(cookie, scope, path) && [[cookie name] length] != 0) {
            matchesForUrl.push_back({path.size(), cookie});
        }
    }
    // RFC 6265: longer paths first; retain native order for equal paths.
    std::stable_sort(matchesForUrl.begin(), matchesForUrl.end(), [](const Match &a, const Match &b) {
        return a.pathLength > b.pathLength;
    });
    std::string header;
    for (const auto &match : matchesForUrl) {
        if (!header.empty()) header += "; ";
        header += utf8([match.cookie name]);
        header += '=';
        header += utf8([match.cookie value]);
    }
    return header;
}

} // namespace

struct PlatformBrowser::Impl {
    explicit Impl(bool visible) : visible(visible) {}

    const bool visible;
    std::atomic<bool> open{true};
    NSWindow *window = nil;
    id closeObserver = nil;
    webview_t view = nullptr;

    void show() const {
        if (!visible || !open.load()) return;
        if ([window isMiniaturized]) [window deminiaturize:nil];
        [window makeKeyAndOrderFront:nil];
        [[NSApplication sharedApplication] activateIgnoringOtherApps:YES];
    }

    void destroy() {
        if (closeObserver) {
            [[NSNotificationCenter defaultCenter] removeObserver:closeObserver];
            [closeObserver release];
        }
        if (view) webview_destroy(view);
        if (open.exchange(false)) [window close];
        [window release];
    }
};

PlatformBrowser::PlatformBrowser(bool visible, const std::string &title, const std::string &)
    : impl(std::make_unique<Impl>(visible)) {
    onMain([&] {
        auto *browser = impl.get();
        try {
            [NSApplication sharedApplication];
            const NSWindowStyleMask style = visible
                ? NSWindowStyleMaskTitled | NSWindowStyleMaskClosable |
                    NSWindowStyleMaskMiniaturizable | NSWindowStyleMaskResizable
                : NSWindowStyleMaskBorderless;
            browser->window = [[NSWindow alloc] initWithContentRect:NSMakeRect(0, 0, width, height)
                                                          styleMask:style
                                                            backing:NSBackingStoreBuffered
                                                              defer:NO];
            if (!browser->window) throw std::runtime_error("NSWindow initialization failed");
            [browser->window setReleasedWhenClosed:NO];
            NSString *caption = [NSString stringWithUTF8String:title.c_str()];
            [browser->window setTitle:caption ?: @""];
            if (visible) {
                [browser->window setContentMinSize:NSMakeSize(640, 560)];
                [browser->window center];
            }
            browser->view = webview_create(0, browser->window);
            if (!browser->view) throw std::runtime_error("WKWebView initialization failed");
            auto *view = static_cast<WKWebView *>(
                webview_get_native_handle(browser->view, WEBVIEW_NATIVE_HANDLE_KIND_UI_WIDGET));
            if (!view) throw std::runtime_error("WKWebView is not available");
            [view setAutoresizingMask:NSViewWidthSizable | NSViewHeightSizable];
            // A close is final; minimizing or hiding the app is not. Keep the
            // external window alive until Java requests teardown.
            browser->closeObserver = [[[NSNotificationCenter defaultCenter]
                addObserverForName:NSWindowWillCloseNotification object:browser->window queue:nil
                usingBlock:^(NSNotification *) { browser->open.store(false); }] retain];
            browser->show();
        } catch (...) {
            browser->destroy();
            throw;
        }
    });
}

PlatformBrowser::~PlatformBrowser() {
    onMain([&] { impl->destroy(); });
}

void PlatformBrowser::invoke(std::function<void(webview_t)> action) {
    onMain([&] { action(impl->view); });
}

bool PlatformBrowser::isOpen() const {
    return impl->open.load();
}

void PlatformBrowser::focus() {
    onMain([&] { impl->show(); });
}

void PlatformBrowser::getCookies(const std::string &url, CookieCallback callback) {
    invoke([&](webview_t handle) {
        NSString *text = [NSString stringWithUTF8String:url.c_str()];
        NSURLComponents *components = text ? [NSURLComponents componentsWithString:text] : nil;
        NSString *scheme = [[components scheme] lowercaseString];
        CookieScope scope{utf8([[components host] lowercaseString]),
                          utf8([components percentEncodedPath]),
                          [scheme isEqualToString:@"https"] == YES};
        if (scope.host.empty() || (!scope.secure && ![scheme isEqualToString:@"http"])) {
            callback({}, "Invalid HTTP cookie URL");
            return;
        }
        if (scope.path.empty()) scope.path = "/";
        auto *view = static_cast<WKWebView *>(
            webview_get_native_handle(handle, WEBVIEW_NATIVE_HANDLE_KIND_UI_WIDGET));
        WKHTTPCookieStore *store = [[[view configuration] websiteDataStore] httpCookieStore];
        if (!store) {
            callback({}, "WKHTTPCookieStore is not available");
            return;
        }
        auto completion = std::move(callback);
        // WebKit copies the block. It owns the callback and scope until it
        // completes or drops the request; neither depends on the window.
        [store getAllCookies:^(NSArray<NSHTTPCookie *> *cookies) {
            std::string header;
            try {
                // The native store includes HttpOnly cookies, unlike document.cookie.
                header = cookieHeader(cookies, scope);
            } catch (const std::exception &error) {
                completion({}, error.what());
                return;
            }
            completion(std::move(header), nullptr);
        }];
    });
}

} // namespace qplayer
