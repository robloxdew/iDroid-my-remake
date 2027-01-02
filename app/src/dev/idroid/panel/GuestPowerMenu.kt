// SPDX-License-Identifier: GPL-3.0-or-later

package dev.idroid.panel

import android.app.Dialog
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.compose.ui.graphics.toArgb
import dev.idroid.panel.ui.GlassTier
import dev.idroid.panel.ui.dp
import dev.idroid.panel.ui.name
import dev.idroid.panel.ui.pressed
import dev.idroid.panel.ui.shape
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread

/**
 * What the panel's power button opens with a tap: the system's own restart, logout, power off and
 * icon cache, each in the guest rather than in Android (Restart is Kernel.restartPhone, the others
 * go through the running system's daemon or its bootstrap).
 */
internal class GuestPowerMenu(private val activity: MainActivity, private val changed: () -> Unit) {
    private var dialog: Dialog? = null
    private var busy = false

    /** Whether its menu is up: the panel's own board stays away while it is. */
    val isOpen get() = dialog?.isShowing == true

    fun show() {
        if (dialog?.isShowing == true) return
        val shown = Menu()
        dialog = shown
        shown.setOnDismissListener {
            if (it === dialog) dialog = null
            changed()
        }
        shown.show()
        changed()
    }

    private fun close() {
        dialog?.dismiss()
        dialog = null
        changed()
    }

    // ---- what the four rows do ----

    private fun restart() {
        if (busy) return
        busy = true
        close()
        val app = activity.applicationContext
        thread(name = "restart guest") {
            Kernel.restartPhone(app)
            activity.runOnUiThread {
                busy = false
                if (!activity.isFinishing && !activity.isDestroyed) activity.recreate()
            }
        }
    }

    private fun confirmRestart() {
        Dialogs.danger(
            Dialogs.builder(activity)
                .setMessage(if (Kernel.companionRunning(activity)) R.string.companion_restart else R.string.nav_confirm_restart)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok) { _, _ -> restart() }.show(),
        )
    }

    /**
     * A logout of the Home Screen: SpringBoard stops and launchd starts it again. The bootstrap's
     * launchctl is the shim that turns that into sbreload; where there is no bootstrap, SpringBoard
     * is signalled itself, which launchd answers the same way.
     */
    private fun respring() {
        if (busy) return
        busy = true
        close()
        val app = activity.applicationContext
        thread(name = "respring guest") {
            val told = try {
                val daemon = daemon(app) ?: throw IOException(activity.getString(R.string.nav_unavailable))
                try {
                    daemon.spawn("launchctl", arrayOf("kickstart", "-k", "system/com.apple.SpringBoard"),
                        RESPRING_TIMEOUT_MS)
                } catch (e: IOException) {
                    // No bootstrap to kick it through, or its launchctl not there: SpringBoard itself.
                    val springboard = daemon.processes("SpringBoard", RESPRING_TIMEOUT_MS)
                        .firstOrNull { it.name.contains("SpringBoard", ignoreCase = true) } ?: throw e
                    daemon.signalProcess(springboard.pid, "KILL", RESPRING_TIMEOUT_MS)
                }
                null
            } catch (e: Exception) {
                e.message ?: e.toString()
            }
            done(R.string.nav_respring, told)
        }
    }

    /**
     * The guest's own way of rebuilding its icon cache: what uicache does here, a byte on the
     * installer daemon's wake FIFO, which makes it scan the inbox and register the apps again.
     */
    private fun rebuildIcons() {
        if (busy) return
        busy = true
        close()
        val app = activity.applicationContext
        thread(name = "rebuild icons") {
            val told = if (Installer.rebuildIconCache(app)) null else activity.getString(R.string.nav_unavailable)
            done(R.string.nav_rebuild_icons, told)
        }
    }

    /** Power off: the system stops as it does when iOS itself is switched off, and the app goes home. */
    private fun powerOff() {
        if (busy) return
        busy = true
        close()
        val app = activity.applicationContext
        thread(name = "power off guest") {
            Kernel.switchTo(app, Device.current(app))
            activity.runOnUiThread {
                busy = false
                if (!activity.isFinishing && !activity.isDestroyed) MainActivity.toHome(activity)
            }
        }
    }

    private fun confirmPowerOff() = Dialogs.danger(
        Dialogs.builder(activity)
            .setTitle(R.string.nav_power_off)
            .setMessage(activity.getString(R.string.nav_power_off_confirm, Device.current(activity).title()))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ -> powerOff() }.show(),
    )

    private fun daemon(app: android.content.Context): DaemonClient? {
        val root = File(Kernel.home(app), "root")
        return if (DaemonClient.isReachable(root)) DaemonClient.forRoot(root) else null
    }

    private fun done(action: Int, failure: String?) {
        activity.runOnUiThread {
            busy = false
            if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
            Toast.makeText(
                activity,
                if (failure == null) activity.getString(R.string.nav_action_done, activity.getString(action))
                else activity.getString(R.string.nav_action_failed, activity.getString(action), failure),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    // ---- the menu itself ----

    /** The same glass as the panel's own board, with a row for each of the four. */
    private inner class Menu : Dialog(activity, R.style.Idroid_Dialog_Transparent) {
        private val palette = Dialogs.palette(activity)

        init {
            val blurs = Build.VERSION.SDK_INT >= 31 && GlassTier.of(activity) != GlassTier.SOLID &&
                activity.windowManager.isCrossWindowBlurEnabled
            val width = activity.dp((activity.resources.configuration.screenWidthDp - 48).coerceAtMost(300))
            val rows = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(activity.dp(10), activity.dp(10), activity.dp(10), activity.dp(10))
            }
            rows.addView(title())
            rows.addView(entry(R.drawable.power_reboot, R.string.nav_power_restart, danger = true) {
                if (Kernel.companionRunning(activity)) confirmRestart() else restart()
            })
            rows.addView(entry(R.drawable.power_logout, R.string.nav_respring) { respring() })
            rows.addView(entry(R.drawable.nav_restart, R.string.nav_power_off, danger = true) { confirmPowerOff() })
            rows.addView(entry(R.drawable.power_icons, R.string.nav_rebuild_icons) { rebuildIcons() })
            setContentView(rows)
            window?.apply {
                setBackgroundDrawable(shape(if (blurs) palette.glass.copy(alpha = .8f) else palette.solidGlass,
                    activity.dp(26)).apply { setStroke(activity.dp(1), palette.separator.toArgb()) })
                if (blurs) setBackgroundBlurRadius(activity.dp(24))
                setLayout(width, WRAP_CONTENT)
                setGravity(Gravity.CENTER)
                addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                setDimAmount(.25f)
            }
        }

        private fun title() = TextView(activity).apply {
            setText(R.string.nav_power_menu)
            setTextColor(palette.secondary.toArgb())
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, activity.dp(4), 0, activity.dp(8))
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        }

        /** One row: its icon, its words, and the whole of it as the button. */
        private fun entry(icon: Int, says: Int, danger: Boolean = false, action: () -> Unit) = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(activity.dp(12), activity.dp(11), activity.dp(12), activity.dp(11))
            isClickable = true
            isFocusable = true
            background = pressed(palette, shape(palette.fill, activity.dp(16)))
            contentDescription = activity.getString(says)
            val ink = if (danger) palette.danger else palette.ink
            val sign: Drawable = activity.getDrawable(icon)!!.mutate()
            sign.setTint(ink.toArgb())
            addView(ImageView(activity).apply {
                setImageDrawable(sign)
                scaleType = ImageView.ScaleType.CENTER
            }, LinearLayout.LayoutParams(activity.dp(22), activity.dp(22)))
            addView(name(activity, activity.getString(says), 16f, 20f, 500, ink).apply {
                setPadding(activity.dp(12), 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            })
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = activity.dp(2) }
        }

        private fun dp(value: Int) = activity.dp(value)
    }

    companion object {
        private const val RESPRING_TIMEOUT_MS = 5000
    }
}
