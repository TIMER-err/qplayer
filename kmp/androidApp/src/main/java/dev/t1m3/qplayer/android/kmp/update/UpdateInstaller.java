package dev.t1m3.qplayer.android.kmp.update;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.net.wifi.WifiManager;

import androidx.core.content.FileProvider;

import dev.t1m3.qplayer.bridge.PlayerController;
import dev.t1m3.qplayer.util.Logger;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * The controller's in-app update installer: downloads the release APK into app storage
 * with progress, trying each candidate url (fastest mirror first, then the direct
 * GitHub url) until one succeeds, then hands it to the system package installer
 * through the app's {@link FileProvider}.
 */
public final class UpdateInstaller implements PlayerController.Installer {

    private final Context app;
    private final PlayerController controller;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final java.util.concurrent.atomic.AtomicBoolean downloading =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    /** A downloaded APK awaiting the "install unknown apps" grant; {@link #resumePendingInstall}
     *  retries it (without re-downloading) once the user returns from the settings screen.
     *  Main-thread only. */
    private File pendingInstallApk;

    public UpdateInstaller(Context context, PlayerController controller) {
        this.app = context.getApplicationContext();
        this.controller = controller;
    }

    /** Where the APK lands; {@code res/xml/file_paths.xml} exposes this directory. */
    public static File updatesDir(Context context) {
        return new File(context.getExternalFilesDir(null), "updates");
    }

    /** Network drops on one source before moving to the next mirror. */
    private static final int ATTEMPTS_PER_SOURCE = 6;

    @Override
    public void download(String[] urls, dev.t1m3.qplayer.bridge.ReleaseUpdateChecker.VerifiedWindowsInstaller verified) {
        if (urls == null || urls.length == 0) {
            controller.setUpdateProgress(-2);
            return;
        }
        if (!downloading.compareAndSet(false, true)) return;
        new Thread(() -> {
            // Keep the CPU (and the Wi-Fi radio) awake while the app is backgrounded,
            // otherwise the socket stalls in doze and the download dies.
            PowerManager.WakeLock cpu = null;
            WifiManager.WifiLock wifi = null;
            try {
                PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
                if (pm != null) {
                    cpu = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "qplayer:update-download");
                    cpu.setReferenceCounted(false);
                    cpu.acquire(30 * 60_000L);
                }
                WifiManager wm = (WifiManager) app.getSystemService(Context.WIFI_SERVICE);
                if (wm != null) {
                    wifi = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "qplayer:update-download");
                    wifi.setReferenceCounted(false);
                    wifi.acquire();
                }
            } catch (Throwable e) {
                Logger.warn("update download lock failed: {}", e.toString());
            }
            try {
                File out = new File(updatesDir(app), "qplayer-update.apk");
                File marker = new File(updatesDir(app), "qplayer-update.src");
                File dir = out.getParentFile();
                if (dir != null) dir.mkdirs();
                String source = sourceKey(urls);
                // Installer was dismissed last time: reuse the finished APK for the same
                // release instead of downloading it again.
                if (source.equals(readText(marker)) && isNewerApk(app, out)) {
                    Logger.info("update APK already downloaded, reusing {}", out);
                    controller.updateDownloaded(out.getAbsolutePath());
                    return;
                }
                marker.delete();
                for (String url : urls) {
                    if (downloadWithResume(url, out)) {
                        if (!isNewerApk(app, out)) {
                            Logger.warn("downloaded update APK is not installable: {}", url);
                            out.delete();
                            continue;
                        }
                        writeText(marker, source);
                        controller.updateDownloaded(out.getAbsolutePath());
                        return;
                    }
                    Logger.warn("update source failed, trying next: {}", url);
                }
                controller.setUpdateProgress(-2);
            } finally {
                downloading.set(false);
                try { if (cpu != null && cpu.isHeld()) cpu.release(); } catch (Throwable ignored) {}
                try { if (wifi != null && wifi.isHeld()) wifi.release(); } catch (Throwable ignored) {}
            }
        }, "qplayer-update-dl").start();
    }

    /** The release's direct GitHub url: every mirror candidate wraps it, so it is the
     *  shortest one, and it stays the same whatever the proxy order. */
    private static String sourceKey(String[] urls) {
        String best = "";
        for (String u : urls) if (u != null && (best.isEmpty() || u.length() < best.length())) best = u;
        return best;
    }

    /** True when {@code apk} parses as this app's package with a higher version than
     *  the one installed, i.e. it is still worth installing. */
    public static boolean isNewerApk(Context context, File apk) {
        try {
            if (apk == null || !apk.isFile() || apk.length() == 0) return false;
            android.content.pm.PackageManager pm = context.getPackageManager();
            android.content.pm.PackageInfo archive = pm.getPackageArchiveInfo(apk.getPath(), 0);
            if (archive == null || !context.getPackageName().equals(archive.packageName)) return false;
            android.content.pm.PackageInfo installed = pm.getPackageInfo(context.getPackageName(), 0);
            return versionCode(archive) > versionCode(installed);
        } catch (Throwable e) {
            Logger.warn("update APK check failed: {}", e.toString());
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    private static long versionCode(android.content.pm.PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }

    private static String readText(File f) {
        try {
            if (!f.isFile()) return "";
            return new String(java.nio.file.Files.readAllBytes(f.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8).trim();
        } catch (Throwable e) {
            return "";
        }
    }

    private static void writeText(File f, String text) {
        try {
            java.nio.file.Files.write(f.toPath(), text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (Throwable e) {
            Logger.warn("update marker write failed: {}", e.toString());
        }
    }

    /** Retries one source across network drops, resuming with a Range request from
     *  the bytes already on disk rather than starting over. */
    private boolean downloadWithResume(String url, File out) {
        if (out.exists()) out.delete();
        long[] total = {-1};
        for (int attempt = 0; attempt < ATTEMPTS_PER_SOURCE; attempt++) {
            Result r = downloadOne(url, out, total);
            if (r == Result.DONE) return true;
            if (r == Result.FATAL) return false;
            Logger.warn("update download interrupted at {} bytes (attempt {}), resuming",
                    out.length(), attempt + 1);
            try {
                Thread.sleep(Math.min(16_000L, 1_000L << attempt));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }

    private enum Result { DONE, RETRY, FATAL }

    /** One HTTP pass appending to {@code out}. RETRY on I/O failure (resumable),
     *  FATAL when the source itself is unusable. */
    private Result downloadOne(String url, File out, long[] total) {
        HttpURLConnection conn = null;
        long have = out.isFile() ? out.length() : 0;
        try {
            URL current = new URL(url);
            int code;
            for (int hop = 0; ; hop++) {
                conn = (HttpURLConnection) current.openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(15_000);
                conn.setReadTimeout(60_000);
                conn.setRequestProperty("User-Agent", "qplayer-updater");
                conn.setRequestProperty("Accept-Encoding", "identity");
                if (have > 0) conn.setRequestProperty("Range", "bytes=" + have + "-");
                code = conn.getResponseCode();
                if (code == HttpURLConnection.HTTP_MOVED_PERM
                        || code == HttpURLConnection.HTTP_MOVED_TEMP
                        || code == HttpURLConnection.HTTP_SEE_OTHER
                        || code == 307
                        || code == 308) {
                    if (hop >= 5) return Result.FATAL;
                    String location = conn.getHeaderField("Location");
                    conn.disconnect();
                    conn = null;
                    if (location == null || location.trim().isEmpty()) return Result.FATAL;
                    URL next = new URL(current, location);
                    String nextProto = next.getProtocol();
                    boolean httpsOk = "https".equalsIgnoreCase(nextProto);
                    boolean httpOk = "http".equalsIgnoreCase(nextProto)
                            && "http".equalsIgnoreCase(current.getProtocol());
                    if (!httpsOk && !httpOk) return Result.FATAL;
                    current = next;
                    continue;
                }
                break;
            }
            if (code == 416 && total[0] > 0 && have >= total[0]) return Result.DONE;
            if (code >= 500 || code == 408 || code == 429) return Result.RETRY;
            if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                return Result.FATAL;
            }
            boolean append = have > 0 && code == HttpURLConnection.HTTP_PARTIAL;
            if (!append) have = 0; // server ignored Range: start over
            long len = conn.getContentLengthLong();
            if (len > 0) total[0] = have + len;
            try (InputStream in = conn.getInputStream();
                 FileOutputStream fos = new FileOutputStream(out, append)) {
                byte[] buf = new byte[16384];
                long read = have;
                int n;
                int lastPct = -1;
                while ((n = in.read(buf)) != -1) {
                    if (n == 0) continue;
                    fos.write(buf, 0, n);
                    read += n;
                    if (total[0] > 0) {
                        int pct = (int) Math.min(99, read * 100 / total[0]);
                        if (pct != lastPct) {
                            lastPct = pct;
                            controller.setUpdateProgress(pct);
                        }
                    }
                }
            }
            if (total[0] > 0 && out.length() < total[0]) return Result.RETRY; // truncated
            return out.length() > 0 ? Result.DONE : Result.FATAL;
        } catch (java.io.IOException e) {
            Logger.warn("update download failed {}: {}", url, e.toString());
            return Result.RETRY;
        } catch (Throwable e) {
            Logger.warn("update download failed {}: {}", url, e.toString());
            return Result.FATAL;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    @Override
    public void install(String stagedPath, boolean onExit) {
        File apk = new File(stagedPath);
        if (onExit) {
            // Task removed: the main looper may not get another turn before the process goes,
            // so stream the APK into the install session right away on its own thread.
            new Thread(() -> {
                if (isNewerApk(app, apk)) installFromBackground(apk);
                controller.updateInstallFinished();
            }, "qplayer-update-on-exit").start();
            return;
        }
        main.post(() -> {
            if (!isNewerApk(app, apk)) {
                Logger.warn("staged update APK is no longer installable: {}", apk);
                controller.updateInstallFinished();
                return;
            }
            if (onExit) installFromBackground(apk);
            else installApk(apk);
            controller.updateInstallFinished();
        });
    }

    /**
     * The task was swiped away with install-on-exit on. No activity is left to start the
     * installer UI from, so this commits a {@link android.content.pm.PackageInstaller} session:
     * the system then asks for confirmation itself (Android 12+ can skip it once the user
     * has let QPlayer update itself before). Without the unknown-sources grant nothing can
     * be installed from here; the ready button stays for the next launch.
     */
    public void installFromBackground(File apk) {
        if (!canInstall() || !apk.isFile()) return;
        try {
            android.content.pm.PackageInstaller installer = app.getPackageManager().getPackageInstaller();
            android.content.pm.PackageInstaller.SessionParams params =
                    new android.content.pm.PackageInstaller.SessionParams(
                            android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            params.setAppPackageName(app.getPackageName());
            if (Build.VERSION.SDK_INT >= 31) {
                params.setRequireUserAction(
                        android.content.pm.PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
            }
            int id = installer.createSession(params);
            try (android.content.pm.PackageInstaller.Session session = installer.openSession(id)) {
                try (java.io.InputStream in = new java.io.FileInputStream(apk);
                     java.io.OutputStream out = session.openWrite("qplayer.apk", 0, apk.length())) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    session.fsync(out);
                }
                Intent status = new Intent(app, UpdateInstallStatusReceiver.class);
                int flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT
                        | (Build.VERSION.SDK_INT >= 31 ? android.app.PendingIntent.FLAG_MUTABLE : 0);
                android.app.PendingIntent callback =
                        android.app.PendingIntent.getBroadcast(app, id, status, flags);
                session.commit(callback.getIntentSender());
            }
            Logger.info("install-on-exit session committed");
        } catch (Throwable e) {
            Logger.warn("install-on-exit session failed: {}", e.toString());
        }
    }

    /** Back from the unknown-sources grant: resume the parked install now that the
     *  permission is in place. Main thread (Activity.onResume). */
    public void resumePendingInstall() {
        if (pendingInstallApk == null || !canInstall()) return;
        File apk = pendingInstallApk;
        pendingInstallApk = null;
        if (apk.isFile()) doInstallApk(apk);
    }

    private boolean canInstall() {
        return Build.VERSION.SDK_INT < 26 || app.getPackageManager().canRequestPackageInstalls();
    }

    /** Launch the system package installer for the downloaded APK, requesting the
     *  unknown-sources grant first when needed. */
    private void installApk(File apk) {
        if (!canInstall()) {
            // Park the APK and send the user to grant the permission; resumePendingInstall
            // continues when they come back, so they needn't re-download.
            pendingInstallApk = apk;
            try {
                app.startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + app.getPackageName()))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Throwable e) {
                Logger.error("open install-sources settings failed: {}", e.toString());
            }
            return;
        }
        doInstallApk(apk);
    }

    private void doInstallApk(File apk) {
        try {
            Uri uri = FileProvider.getUriForFile(app, app.getPackageName() + ".fileprovider", apk);
            app.startActivity(new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable e) {
            Logger.error("install apk failed: {}", e.toString());
        }
    }

    // --- "Ready to install" notification -----------------------------------

    private static final String READY_CHANNEL = "qplayer.update";
    private static final int READY_NOTIFICATION_ID = 4201;

    /** Posts the "downloaded, ready to install" notification; tapping it opens the app,
     *  where the "update now" button is waiting. Best effort without POST_NOTIFICATIONS. */
    public void notifyReady(String version) {
        try {
            android.app.NotificationManager nm =
                    (android.app.NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(new android.app.NotificationChannel(READY_CHANNEL,
                        dev.t1m3.qplayer.i18n.I18n.tr("update.ready.title"),
                        android.app.NotificationManager.IMPORTANCE_DEFAULT));
            }
            Intent open = app.getPackageManager().getLaunchIntentForPackage(app.getPackageName());
            android.app.PendingIntent tap = open == null ? null : android.app.PendingIntent.getActivity(
                    app, READY_NOTIFICATION_ID, open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
            androidx.core.app.NotificationCompat.Builder builder =
                    new androidx.core.app.NotificationCompat.Builder(app, READY_CHANNEL)
                            .setSmallIcon(android.R.drawable.stat_sys_download_done)
                            .setContentTitle(dev.t1m3.qplayer.i18n.I18n.tr("update.ready.title"))
                            .setContentText(dev.t1m3.qplayer.i18n.I18n.tr("update.ready.body", version))
                            .setAutoCancel(true);
            if (tap != null) builder.setContentIntent(tap);
            nm.notify(READY_NOTIFICATION_ID, builder.build());
        } catch (Throwable e) {
            Logger.warn("update ready notification failed: {}", e.toString());
        }
    }
}
