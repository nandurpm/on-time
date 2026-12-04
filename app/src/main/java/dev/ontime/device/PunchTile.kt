package dev.ontime.device

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.TileService
import dev.ontime.ui.MainActivity

/** Opens the normal swipe and biometric flow without modifying attendance from System UI. */
class PunchTile : TileService() {
    override fun onClick() {
        super.onClick()
        unlockAndRun {
            val home = Intent(this, MainActivity::class.java).setAction(OPEN_PUNCH)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 0, home, PendingIntent.FLAG_IMMUTABLE))
            } else {
                openOnOlderAndroid(home)
            }
        }
    }

    // The PendingIntent overload was added in API 34.
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun openOnOlderAndroid(intent: Intent) = startActivityAndCollapse(intent)

    internal companion object {
        const val OPEN_PUNCH = "dev.ontime.action.OPEN_PUNCH"
    }
}
