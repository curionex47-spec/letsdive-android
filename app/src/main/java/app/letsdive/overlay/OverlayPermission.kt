package app.letsdive.overlay

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.net.toUri

/**
 * Display-over-other-apps access (spec §4.2). This is a special app access
 * the owner grants in Android Settings — it cannot be requested with a
 * runtime-permission dialog and LETSDIVE never pretends otherwise.
 */
object OverlayPermission {

    /** Live grant-state check; call it every time, never cache the answer. */
    fun canDraw(context: Context): Boolean = Settings.canDrawOverlays(context)

    /**
     * Intent to this app's own "Display over other apps" settings screen.
     * The owner makes the decision there; returning to LETSDIVE re-checks
     * [canDraw] live. Denial leaves the main app fully usable.
     */
    fun settingsIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            "package:${context.packageName}".toUri(),
        )
}
