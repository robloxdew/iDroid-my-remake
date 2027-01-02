// SPDX-License-Identifier: GPL-3.0-or-later

package dev.idroid.panel

import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import dev.idroid.panel.ui.Palette
import dev.idroid.panel.ui.shape

/**
 * The settings as a window over the running system instead of a screen of their own: the same pages
 * and the same rows, in a rounded sheet the panel stays visible behind, which the quick actions'
 * settings button opens. A page opened from one is another sheet, so going back closes it.
 */
class FloatingSettingsActivity : SettingsActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sheet()
    }

    override fun onResume() {
        super.onResume()
        // Android may lay a floating window out again on the way back to it.
        if (!isFinishing) sheet()
    }

    /** The sheet's size, in the middle of the screen, over a dimmed panel. */
    private fun sheet() {
        val screen = resources.displayMetrics
        // A sheet that leaves the panel around it: not the whole screen, not a strip of it either.
        window.setLayout((screen.widthPixels * .92f).toInt(), (screen.heightPixels * .86f).toInt())
        window.setGravity(Gravity.CENTER)
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setDimAmount(.35f)
    }

    /** Its sheet is the ground of the theme, rounded, not the whole screen behind it. */
    override fun background(dark: Boolean): Drawable {
        val ground = if (dark) Palette.Dark else Palette.Light
        return shape(ground.background, (resources.displayMetrics.density * 28f).toInt())
    }

    /** The same sheet for the page it leads to, rather than a screen that covers the system. */
    override fun open(page: Pages, focus: String?) = startActivity(
        Intent(this, FloatingSettingsActivity::class.java)
            .putExtra(EXTRA_PAGE, page.name).putExtra(EXTRA_FOCUS, focus),
    )

    @Composable
    override fun Content() {
        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(CORNER))) { super.Content() }
    }

    private companion object {
        /** The sheet's corner, in dp: the panel's own board is rounder than a page, this one is a page. */
        val CORNER = 28.dp
    }
}
