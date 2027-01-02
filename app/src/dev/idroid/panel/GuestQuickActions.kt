// SPDX-License-Identifier: GPL-3.0-or-later

package dev.idroid.panel

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.Toast
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import dev.idroid.panel.ui.GlassTier
import dev.idroid.panel.ui.Palette
import dev.idroid.panel.ui.dp
import dev.idroid.panel.ui.pressed
import dev.idroid.panel.ui.shape

/** What the running system can be told without its gestures: a panel of buttons over it, and the button that opens it. */
internal class GuestQuickActions(private val activity: MainActivity, private val panel: PanelView) {
    private val prefs = activity.getSharedPreferences("panel", Context.MODE_PRIVATE)
    private val changed = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == QuickButton.ENABLED) updateButton()
    }
    private var floating: QuickButton? = null
    private var active = false
    private var dialog: Dialog? = null
    /** The power menu a tap on the panel's last button opens. */
    private val power = GuestPowerMenu(activity, ::updateButton)

    fun setActive(active: Boolean) {
        this.active = active
        if (active) prefs.registerOnSharedPreferenceChangeListener(changed)
        else {
            prefs.unregisterOnSharedPreferenceChangeListener(changed)
            close()
        }
        updateButton()
    }

    private fun updateButton() {
        val show = active && dialog == null && !power.isOpen && prefs.getBoolean(QuickButton.ENABLED, true)
        if (show && floating == null) {
            floating = QuickButton(activity, prefs, ::show, panel)
                .also { it.attach(activity.findViewById(android.R.id.content)) }
        }
        floating?.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun close() {
        dialog?.dismiss()
        dialog = null
    }

    fun show() {
        if (power.isOpen || dialog?.isShowing == true) return
        val shown = Board()
        dialog = shown
        shown.setOnDismissListener {
            if (it === dialog) dialog = null
            updateButton()
        }
        shown.show()
        updateButton()
    }

    private fun guest(command: Char) {
        if (!Installer.quickAction(activity, command.code.toByte()))
            Toast.makeText(activity, R.string.nav_unavailable, Toast.LENGTH_SHORT).show()
    }

    /** The panel, which lets the picture behind it through where Android blurs that. */
    private inner class Board : Dialog(activity, R.style.Idroid_Dialog_Transparent) {
        private val palette = Dialogs.palette(activity)

        init {
            setTitle(R.string.nav_title)
            val blurs = Build.VERSION.SDK_INT >= 31 && GlassTier.of(activity) != GlassTier.SOLID &&
                activity.windowManager.isCrossWindowBlurEnabled
            val width = dp((activity.resources.configuration.screenWidthDp - 32).coerceAtMost(344))
            val rows = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(14), dp(14), dp(14))
            }
            val actions = actions()
            val size = (width / actions.size - dp(12)).coerceAtMost(dp(52))
            rows.addView(LinearLayout(activity).apply {
                for ((i, action) in actions.withIndex()) {
                    if (i > 0) addView(Space(activity), LinearLayout.LayoutParams(0, 0, 1f))
                    addView(action, LinearLayout.LayoutParams(size, size))
                }
            })
            val more = more()
            rows.addView(LinearLayout(activity).apply {
                for (action in more) addView(action, LinearLayout.LayoutParams(0, size, 1f).apply { marginEnd = dp(GAP) })
                // 电源：点一下弹出重启、注销主屏幕、关机、重建图标缓存的菜单。
                addView(button(R.drawable.nav_restart, R.string.nav_power_menu).to(::openPower),
                    LinearLayout.LayoutParams(0, size, 1f))
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(14) })
            setContentView(ScrollView(activity).apply {
                isVerticalScrollBarEnabled = false
                addView(rows)
            })
            window?.apply {
                setBackgroundDrawable(shape(if (blurs) palette.glass.copy(alpha = .66f) else palette.solidGlass, dp(34))
                    .apply { setStroke(dp(1), palette.separator.toArgb()) })
                if (blurs) setBackgroundBlurRadius(dp(28))
                setLayout(width, WRAP_CONTENT)
                addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                setDimAmount(.2f)
            }
        }

        private fun actions() = listOf(
            button(R.drawable.nav_home, R.string.tv_home).to(panel::home),
            button(R.drawable.ic_tray_back, R.string.nav_back).to {
                if (panel.backStart(0f, panel.height / 2f)) panel.backEnd(true)
            },
            button(R.drawable.ic_tray_switcher, R.string.nav_switcher).to(panel::appSwitcher),
            button(R.drawable.nav_control, R.string.nav_control_hint).to { guest('C') }.apply {
                setOnLongClickListener {
                    close()
                    guest('N')
                    true
                }
            },
            activity.isScreenPinned.let { on ->
                button(R.drawable.nav_pin, if (on) R.string.nav_unpin else R.string.nav_pin, on).to(activity::toggleScreenPin)
            },
            // 宿主剪贴板的文字，一下按钮就送到 iOS，不用去设置里找「剪贴板」。
            button(R.drawable.nav_clip, R.string.nav_clip).to { GuestClipboard.sendToGuest(activity) },
        )

        /** What leaves the system, beside its restart. */
        private fun more() = buildList {
            if (WatchActivity.available(activity)) {
                add(button(R.drawable.nav_watch, R.string.companion_open).to {
                    activity.unpinIfPinned()
                    activity.startActivity(Intent(activity, WatchActivity::class.java))
                })
                add(button(R.drawable.nav_remote, R.string.companion_remote).to { CompanionRemote.show(activity, Device.WATCH) })
            }
            add(button(R.drawable.nav_settings, R.string.settings_title).to {
                activity.unpinIfPinned()
                // 设置作为悬浮窗口盖在 iOS 上，不再另开一整页。
                activity.startActivity(
                    Intent(activity, FloatingSettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            })
        }

        /** Closes the board, then opens the power menu over the panel. */
        private fun openPower() {
            close()
            power.show()
        }

        private fun <T : View> T.to(action: () -> Unit) = apply {
            setOnClickListener {
                close()
                action()
            }
        }

        private fun dp(value: Int) = activity.dp(value)

        private fun icon(of: Int, color: Color) = ImageView(activity).apply {
            setImageResource(of)
            setColorFilter(color.toArgb())
            scaleType = ImageView.ScaleType.CENTER
        }

        /** A button with no name on it: it [says] what it is to a finger that rests on it. [on]: what it does is in effect. */
        private fun button(icon: Int, says: Int, on: Boolean = false) = ImageButton(activity).apply {
            setImageResource(icon)
            setColorFilter((if (on) Color.White else palette.ink).toArgb())
            scaleType = ImageView.ScaleType.CENTER
            setPadding(0, 0, 0, 0)
            background = pressed(palette, shape(if (on) Palette.Action else palette.fill, dp(26)))
            contentDescription = activity.getString(says)
            tooltipText = contentDescription
        }

    }

    companion object {
        const val ACTION = "dev.idroid.panel.GUEST_QUICK_ACTIONS"
        /** Between the buttons of the last row, in dp. */
        private const val GAP = 10
    }
}
