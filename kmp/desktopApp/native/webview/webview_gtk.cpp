#include "webview_platform.hh"

#include <gtk/gtk.h>
#include <webkit2/webkit2.h>

#include <atomic>
#include <future>
#include <stdexcept>
#include <utility>

namespace qplayer {
namespace {

// Nucleus Tao pumps GTK's default context on the main thread. Do not start gtk_main().
void onGtk(std::function<void()> action) {
    if (g_main_context_is_owner(g_main_context_default())) {
        action();
        return;
    }
    auto *task = new std::packaged_task<void()>(std::move(action));
    auto result = task->get_future();
    g_idle_add_full(G_PRIORITY_HIGH_IDLE, [](gpointer data) -> gboolean {
        (*static_cast<std::packaged_task<void()> *>(data))();
        return G_SOURCE_REMOVE;
    }, task, [](gpointer data) { delete static_cast<std::packaged_task<void()> *>(data); });
    result.get();
}

void ensureScreenDpi() {
    auto *display = gdk_display_get_default();
    if (!display) throw std::runtime_error("GTK has no native display");
    auto *screen = gdk_display_get_default_screen(display);
    if (gdk_screen_get_resolution(screen) > 0) return;
    // Unset GDK DPI (-1) can become negative page zoom in WebKitGTK.
    int dpi = 0;
    g_object_get(gtk_settings_get_for_screen(screen), "gtk-xft-dpi", &dpi, nullptr);
    gdk_screen_set_resolution(screen, dpi > 0 ? dpi / 1024.0 : 96.0);
}

struct SessionWindow {
    GtkWidget *window = nullptr;
    std::atomic<bool> open{true};
};

void configureView(WebKitWebView *view, SessionWindow *session) {
    auto *settings = webkit_web_view_get_settings(view);
    // These login and script views do not need GPU rendering. WebGL can still
    // enter WebKit's GBM path even when accelerated compositing is disabled.
    webkit_settings_set_hardware_acceleration_policy(settings, WEBKIT_HARDWARE_ACCELERATION_POLICY_NEVER);
    webkit_settings_set_enable_webgl(settings, FALSE);
    g_signal_connect(view, "web-process-terminated", G_CALLBACK(+[](
        WebKitWebView *ended, WebKitWebProcessTerminationReason reason, gpointer data) {
        auto *owner = static_cast<SessionWindow *>(data);
        if (owner->open.exchange(false)) {
            g_warning("QPlayer WebKitGTK content process terminated (reason %d)", static_cast<int>(reason));
            gtk_widget_hide(owner->window);
        }
        // Teardown is left to the session poll, after WebKit returns from the signal.
        gtk_widget_hide(gtk_widget_get_toplevel(GTK_WIDGET(ended)));
    }), session);
}

// Login popups share their opener's ephemeral context and close with its window.
GtkWidget *createPopup(WebKitWebView *opener, WebKitNavigationAction *, SessionWindow *session) {
    if (!session->open.load()) return nullptr;
    auto *window = gtk_window_new(GTK_WINDOW_TOPLEVEL);
    gtk_window_set_transient_for(GTK_WINDOW(window), GTK_WINDOW(gtk_widget_get_toplevel(GTK_WIDGET(opener))));
    gtk_window_set_destroy_with_parent(GTK_WINDOW(window), TRUE);
    gtk_window_set_default_size(GTK_WINDOW(window), 780, 620);
    auto *child = webkit_web_view_new_with_related_view(opener);
    configureView(WEBKIT_WEB_VIEW(child), session);
    gtk_container_add(GTK_CONTAINER(window), child);
    g_signal_connect(child, "ready-to-show", G_CALLBACK(+[](WebKitWebView *, GtkWidget *popup) {
        gtk_widget_show_all(popup);
        gtk_window_present(GTK_WINDOW(popup));
    }), window);
    g_signal_connect(child, "close", G_CALLBACK(+[](WebKitWebView *, GtkWidget *popup) {
        gtk_widget_destroy(popup);
    }), window);
    g_signal_connect(child, "create", G_CALLBACK(createPopup), session);
    return child;
}

struct CookieQuery {
    WebKitWebContext *context;
    WebKitCookieManager *manager;
    CookieCallback reply;
};

void finishCookies(GObject *, GAsyncResult *result, gpointer data) {
    std::unique_ptr<CookieQuery> query(static_cast<CookieQuery *>(data));
    // Retain the context until GTask finishes releasing its reference to the cookie manager.
    g_object_set_data_full(G_OBJECT(result), "qplayer-cookie-context", query->context, g_object_unref);
    GError *error = nullptr;
    auto *cookies = webkit_cookie_manager_get_cookies_finish(query->manager, result, &error);
    std::string header;
    if (!error) {
        for (auto *it = cookies; it; it = it->next) {
            auto *cookie = static_cast<SoupCookie *>(it->data);
            if (!header.empty()) header += "; ";
            header += soup_cookie_get_name(cookie);
            header += '=';
            header += soup_cookie_get_value(cookie);
        }
    }
    query->reply(std::move(header), error ? "Could not read WebKitGTK cookies" : nullptr);
    g_list_free_full(cookies, reinterpret_cast<GDestroyNotify>(soup_cookie_free));
    if (error) g_error_free(error);
}
} // namespace

struct PlatformBrowser::Impl : SessionWindow {
    webview_t browser = nullptr;
};

PlatformBrowser::PlatformBrowser(bool visible, const std::string &title, const std::string &)
    : impl(std::make_unique<Impl>()) {
    onGtk([&] {
        ensureScreenDpi();
        impl->window = gtk_window_new(GTK_WINDOW_TOPLEVEL);
        gtk_window_set_default_size(GTK_WINDOW(impl->window), width, height);
        impl->browser = webview_create(0, impl->window);
        if (!impl->browser) {
            gtk_widget_destroy(impl->window);
            throw std::runtime_error("WebKitGTK initialization failed");
        }
        webview_set_title(impl->browser, title.c_str());
        auto *widget = GTK_WIDGET(webview_get_native_handle(impl->browser, WEBVIEW_NATIVE_HANDLE_KIND_BROWSER_CONTROLLER));
        auto *view = WEBKIT_WEB_VIEW(widget);
        configureView(view, impl.get());
        if (visible) {
            // OAuth providers may open the login window after an asynchronous check.
            webkit_settings_set_javascript_can_open_windows_automatically(webkit_web_view_get_settings(view), TRUE);
            gtk_widget_set_size_request(widget, 640, 560);
            gtk_window_set_position(GTK_WINDOW(impl->window), GTK_WIN_POS_CENTER);
            g_signal_connect(view, "create", G_CALLBACK(createPopup), static_cast<SessionWindow *>(impl.get()));
            g_signal_connect(impl->window, "delete-event", G_CALLBACK(+[](GtkWidget *window, GdkEvent *, gpointer data) -> gboolean {
                static_cast<Impl *>(data)->open.store(false);
                gtk_widget_hide(window);
                return TRUE;
            }), impl.get());
            gtk_widget_show_all(impl->window);
            gtk_widget_grab_focus(widget);
        }
    });
}

PlatformBrowser::~PlatformBrowser() {
    onGtk([&] {
        webview_destroy(impl->browser);
        gtk_widget_destroy(impl->window);
    });
}

void PlatformBrowser::invoke(std::function<void(webview_t)> action) {
    onGtk([&] { action(impl->browser); });
}

bool PlatformBrowser::isOpen() const { return impl->open.load(); }

void PlatformBrowser::focus() {
    onGtk([&] { if (isOpen()) gtk_window_present(GTK_WINDOW(impl->window)); });
}

void PlatformBrowser::getCookies(const std::string &url, CookieCallback callback) {
    invoke([&](webview_t browser) {
        auto *view = WEBKIT_WEB_VIEW(webview_get_native_handle(browser, WEBVIEW_NATIVE_HANDLE_KIND_BROWSER_CONTROLLER));
        auto *context = webkit_web_view_get_context(view);
        auto *manager = webkit_web_context_get_cookie_manager(context);
        if (!manager) {
            callback({}, "WebKitGTK cookie manager is unavailable");
            return;
        }
        auto *query = new CookieQuery{WEBKIT_WEB_CONTEXT(g_object_ref(context)), manager, std::move(callback)};
        webkit_cookie_manager_get_cookies(manager, url.c_str(), nullptr, finishCookies, query);
    });
}
} // namespace qplayer
