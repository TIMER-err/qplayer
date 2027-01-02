package dev.t1m3.qplayer.android.kmp.update;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

import dev.t1m3.qplayer.util.Logger;

/**
 * Result of the install-on-exit {@link PackageInstaller} session. When the system needs the
 * user to confirm, it hands back its own confirmation activity, which is started from here.
 */
public final class UpdateInstallStatusReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm == null) return;
            try {
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Throwable e) {
                Logger.warn("open install confirmation failed: {}", e.toString());
            }
            return;
        }
        if (status != PackageInstaller.STATUS_SUCCESS) {
            Logger.warn("install-on-exit finished with status {}: {}", status,
                    intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
        }
    }
}
