package app.minimallauncher.demo

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.Bundle
import android.widget.Toast

internal const val UPDATE_INSTALL_RESULT = "update_install_result"

/** Receives install results through the private PendingIntent given to PackageInstaller. */
class UpdateInstallStatusActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            when (status) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    val confirmation = if (Build.VERSION.SDK_INT >= 33) {
                        intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                    }
                    try {
                        if (confirmation == null) reportResult(PackageInstaller.STATUS_FAILURE)
                        else startActivity(confirmation)
                    } catch (_: android.content.ActivityNotFoundException) {
                        reportResult(PackageInstaller.STATUS_FAILURE)
                    }
                }
                else -> reportResult(status)
            }
        } finally {
            finish()
        }
    }
    private fun reportResult(status: Int) {
        getSharedPreferences("launcher", MODE_PRIVATE).edit().putInt(UPDATE_INSTALL_RESULT, status).apply()
        if (status != PackageInstaller.STATUS_SUCCESS && status != PackageInstaller.STATUS_FAILURE_ABORTED) {
            Toast.makeText(this, "Could not install the update", Toast.LENGTH_LONG).show()
        }
    }
}
