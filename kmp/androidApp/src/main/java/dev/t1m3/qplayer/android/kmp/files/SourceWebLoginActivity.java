package dev.t1m3.qplayer.android.kmp.files;

import android.app.Activity;
import dev.t1m3.qplayer.i18n.I18n;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;

/** Provider-declared website login in Android's app-private system WebView. */
public final class SourceWebLoginActivity extends ComponentActivity {
    static final String EXTRA_COOKIE_HEADER = "sourceCookieHeader";
    static final String EXTRA_LOGIN_URL = "loginUrl";
    static final String EXTRA_COOKIE_URL = "cookieUrl";
    static final String EXTRA_CREDENTIAL_COOKIE = "credentialCookieName";
    static final String EXTRA_PROVIDER_NAME = "providerName";
    private static final String DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
          + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WebView webView;
    private boolean completed;
    private boolean pollingActive;
    private String loginUrl;
    private String cookieUrl;
    private String credentialCookieName;

    private final Runnable cookiePoll = new Runnable() {
        @Override public void run() {
            if (completed || !pollingActive || webView == null) return;
            String header = CookieManager.getInstance().getCookie(cookieUrl);
            if (containsLoginCredential(header, credentialCookieName)) {
                completed = true;
                pollingActive = false;
                Intent result = new Intent();
                result.putExtra(EXTRA_COOKIE_HEADER, header);
                setResult(Activity.RESULT_OK, result);
                clearWebData();
                finish();
                return;
            }
            handler.postDelayed(this, 600L);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        loginUrl = httpsExtra(EXTRA_LOGIN_URL);
        cookieUrl = httpsExtra(EXTRA_COOKIE_URL);
        credentialCookieName = getIntent().getStringExtra(EXTRA_CREDENTIAL_COOKIE);
        if (loginUrl == null || cookieUrl == null || credentialCookieName == null
                || !credentialCookieName.matches("[A-Za-z0-9_.-]{1,64}")) {
            setResult(Activity.RESULT_CANCELED);
            finish();
            return;
        }
        String providerName = getIntent().getStringExtra(EXTRA_PROVIDER_NAME);
        if (providerName == null || providerName.trim().isEmpty()) providerName = I18n.tr("login.defaultProvider");

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);

        FrameLayout toolbar = new FrameLayout(this);
        int barHeight = dp(56);
        root.addView(toolbar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, barHeight));

        TextView title = new TextView(this);
        title.setText(I18n.tr("login.title", providerName));
        title.setTextSize(18f);
        title.setTextColor(Color.rgb(32, 32, 32));
        title.setGravity(Gravity.CENTER);
        toolbar.addView(title, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ImageButton close = new ImageButton(this);
        close.setContentDescription(I18n.tr("common.close"));
        close.setImageResource(android.R.drawable.ic_menu_close_clear_cancel);
        close.setBackgroundColor(Color.TRANSPARENT);
        close.setOnClickListener(view -> finish());
        FrameLayout.LayoutParams closeParams = new FrameLayout.LayoutParams(
                barHeight, barHeight, Gravity.END | Gravity.CENTER_VERTICAL);
        toolbar.addView(close, closeParams);

        webView = new WebView(this);
        root.addView(webView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        fitSystemBars(root);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (webView.canGoBack()) webView.goBack();
                else finish();
            }
        });

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setUserAgentString(DESKTOP_USER_AGENT);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        webView.clearCache(true);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        webView.setWebViewClient(new WebViewClient());

        // No WebStorage.deleteAllData() here: storage is process-wide, so it would also wipe
        // the localStorage/IndexedDB plugins keep in AndroidWebAuthScript's WebView.
        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(true);
        cookieManager.setAcceptThirdPartyCookies(webView, true);
        // This WebView is only a login handoff. Start clean so changing accounts
        // cannot silently reuse an old provider credential, and erase the browser copy again
        // after player-core has received it for encrypted persistence.
        cookieManager.removeAllCookies(ignored -> {
            if (webView != null) {
                cookieManager.flush();
                webView.loadUrl(loginUrl);
                pollingActive = true;
                handler.removeCallbacks(cookiePoll);
                handler.postDelayed(cookiePoll, 800L);
            }
        });
    }

    @Override protected void onPause() {
        handler.removeCallbacks(cookiePoll);
        if (webView != null) {
            webView.onPause();
        }
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        if (webView != null) {
            webView.onResume();
            if (pollingActive && !completed) {
                handler.removeCallbacks(cookiePoll);
                handler.postDelayed(cookiePoll, 300L);
            }
        }
    }

    @Override protected void onDestroy() {
        pollingActive = false;
        handler.removeCallbacks(cookiePoll);
        boolean hadWebView = webView != null;
        if (hadWebView) {
            ViewGroup parent = (ViewGroup) webView.getParent();
            if (parent != null) parent.removeView(webView);
            webView.stopLoading();
            webView.loadUrl("about:blank");
            webView.clearHistory();
            webView.clearCache(true);
            webView.removeAllViews();
            webView.destroy();
            webView = null;
        }
        if (hadWebView) clearWebData();
        super.onDestroy();
    }

    /** Drops the login cookies once the credential is handed over. Cookies only: web
     *  storage is shared with the plugin WebView, see onCreate. */
    private void clearWebData() {
        try {
            CookieManager manager = CookieManager.getInstance();
            manager.removeAllCookies(ignored -> manager.flush());
        } catch (Throwable ignored) {
            // Disabled or missing System WebView should never crash teardown.
        }
    }

    private static boolean containsLoginCredential(String header, String cookieName) {
        if (header == null) return false;
        String prefix = cookieName + "=";
        for (String part : header.split(";")) {
            String pair = part.trim();
            if (pair.startsWith(prefix) && pair.length() > prefix.length()) return true;
        }
        return false;
    }

    private String httpsExtra(String key) {
        String value = getIntent().getStringExtra(key);
        if (value == null) return null;
        try {
            android.net.Uri uri = android.net.Uri.parse(value);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                    ? value : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    /**
     * The window is edge-to-edge (enforced from API 35): keep the white page clear of the
     * system bars and the keyboard, with dark bar icons over it.
     */
    @SuppressWarnings("deprecation")
    private void fitSystemBars(View root) {
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int left, top, right, bottom;
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()
                                | WindowInsets.Type.ime());
                left = bars.left;
                top = bars.top;
                right = bars.right;
                bottom = bars.bottom;
            } else {
                left = insets.getSystemWindowInsetLeft();
                top = insets.getSystemWindowInsetTop();
                right = insets.getSystemWindowInsetRight();
                bottom = insets.getSystemWindowInsetBottom();
            }
            view.setPadding(left, top, right, bottom);
            return insets;
        });
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                controller.setSystemBarsAppearance(light, light);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        root.requestApplyInsets();
    }
}
