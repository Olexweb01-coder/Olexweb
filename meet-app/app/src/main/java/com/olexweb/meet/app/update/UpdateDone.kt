package com.olexweb.meet.app.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast

/** What Android's installer says about the update Meet handed it. */
class UpdateDone : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            // older phones (and any phone that wants it): Android's own "Install" window, shown over Meet
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) else i.getParcelableExtra(Intent.EXTRA_INTENT)
                if (confirm != null) runCatching { c.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { Updater.failed(c) }
                else Updater.failed(c)
            }
            PackageInstaller.STATUS_SUCCESS -> Unit   // Meet has been replaced; Updated says so
            PackageInstaller.STATUS_FAILURE_ABORTED -> Updater.failed(c)   // "Cancel" in Android's window: offered again next time
            else -> { Updater.failed(c); Toast.makeText(c, "The update didn’t install. Meet will offer it again.", Toast.LENGTH_LONG).show() }
        }
    }
}
