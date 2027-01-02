// SPDX-License-Identifier: GPL-3.0-or-later

package dev.idroid.panel

import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.idroid.panel.ui.IconTile
import dev.idroid.panel.ui.LocalPalette
import dev.idroid.panel.ui.Palette
import dev.idroid.panel.ui.Screen
import dev.idroid.panel.ui.Sign
import dev.idroid.panel.ui.Signs
import dev.idroid.panel.ui.Text
import dev.idroid.panel.ui.Tile
import dev.idroid.panel.ui.Type
import dev.idroid.panel.ui.sides
import kotlin.concurrent.thread

/**
 * Where the app opens: a page of its own, before iOS, with the systems to start and a settings of
 * its own. The two are the pills at the bottom ([Tab.HOME], [Tab.SETTINGS]); opening a system in
 * [MainActivity] leaves this one behind it, as the settings are (/HomeActivity in AndroidManifest.xml).
 */
class HomeActivity : ScreenActivity() {
    private enum class Tab(val sign: Signs, val label: Int) {
        HOME(Signs.Power, R.string.home_tab_home),
        SETTINGS(Signs.Gear, R.string.home_tab_settings),
    }

    private var tab by mutableIntStateOf(Tab.HOME.ordinal)
    /** The opening is playing over the page: the Apple logo, a drop onto it, and the logo wrapped. */
    private var splash by mutableStateOf(false)
    /** A start of another system is under way: the second tap on a row waits for it. */
    private var switching by mutableStateOf(false)

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        tab = savedInstanceState?.getInt("tab") ?: Tab.HOME.ordinal
        // Once an opening: a rotation, or the way back from a system that ended, is the page alone.
        val skip = intent.getBooleanExtra(SKIP_INTRO, false) || introShown
        introShown = true
        splash = !skip && savedInstanceState == null
    }

    override fun onSaveInstanceState(out: android.os.Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("tab", tab)
    }

    override fun onResume() {
        super.onResume()
        // What may have changed while a system was starting: which one is current, what is installed.
        revision++
    }

    @Composable
    override fun Content() {
        val insets = WindowInsets.safeDrawing.asPaddingValues()
        Screen(
            behind = {
                val shown by animateFloatAsState(if (splash) 0f else 1f, tween(360), label = "home")
                Column(
                    Modifier.fillMaxSize().alpha(shown).verticalScroll(rememberScrollState()).sides().padding(
                        top = insets.calculateTopPadding() + 14.dp,
                        bottom = insets.calculateBottomPadding() + 92.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    if (tab == Tab.SETTINGS.ordinal) SettingsTab() else HomeTab()
                }
            },
            over = {
                Tabs(
                    Modifier.align(Alignment.BottomCenter)
                        .padding(bottom = insets.calculateBottomPadding() + 14.dp).sides(),
                )
                if (splash) Opening()
            },
        )
    }

    // ---- the first page: the systems ----

    @Composable
    private fun HomeTab() {
        val palette = LocalPalette.current
        val device = Device.current(this)
        Mark(112.dp)
        Header(getString(R.string.home_title), getString(R.string.home_subtitle))
        SectionLabel(getString(R.string.home_systems))
        Card {
            Device.listed().forEachIndexed { i, d ->
                if (i > 0) Separator()
                SystemRow(d, d == device)
            }
        }
        SectionLabel(getString(R.string.home_more))
        Card {
            Line(Signs.Box, getString(R.string.home_setup), getString(R.string.home_setup_note)) {
                startActivity(Intent(this@HomeActivity, SetupActivity::class.java))
            }
            Separator()
            Line(Signs.Gear, getString(R.string.home_all_settings), getString(R.string.home_all_settings_note)) {
                tab = Tab.SETTINGS.ordinal
            }
        }
    }

    @Composable
    private fun SystemRow(d: Device, current: Boolean) {
        val palette = LocalPalette.current
        val installed = d.installed(this)
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { start(d) }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTile(d.tile(), 34.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(d.name)
                Text(
                    "${d.system} ${d.version} · " + if (installed) getString(R.string.welcome_installed)
                    else getString(R.string.welcome_download, Setup.bytes(d.downloadTotal())),
                    style = Type.footnote,
                    color = if (installed) palette.secondary else palette.warn,
                )
            }
            if (current) Badge(getString(R.string.home_current), palette.ok)
            else Sign(Signs.Next, 15.dp, palette.secondary)
        }
    }

    // ---- the second page: the settings, drawn anew ----

    @Composable
    private fun SettingsTab() {
        Header(getString(R.string.settings_title), getString(R.string.home_settings_note))
        SectionLabel(getString(R.string.home_settings_groups))
        val groups = listOf(
            Pages.DEVICE to R.string.home_group_device,
            Pages.DISPLAY to R.string.home_group_display,
            Pages.CONTROLS to R.string.home_group_controls,
            Pages.APPS to R.string.home_group_apps,
            Pages.HARDWARE to R.string.home_group_hardware,
            Pages.PACKAGES to R.string.home_group_packages,
            Pages.FILES to R.string.home_group_files,
            Pages.DEBS to R.string.home_group_debs,
            Pages.LANGUAGE to R.string.home_group_language,
            Pages.SUPPORT to R.string.home_group_support,
            Pages.ABOUT to R.string.home_group_about,
        )
        groups.chunked(2).forEachIndexed { i, pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { (page, label) -> GroupCard(page.icon, getString(label)) { open(page) } }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        SectionLabel(getString(R.string.home_settings_all))
        Card {
            Line(Signs.Power, getString(R.string.settings_title), getString(R.string.home_settings_all_note)) {
                open(Pages.MAIN)
            }
        }
        Text(
            getString(R.string.home_version, version()),
            Modifier.padding(top = 4.dp), Type.footnote, LocalPalette.current.secondary,
        )
    }

    @Composable
    private fun RowScope.GroupCard(tile: Tile, label: String, tap: () -> Unit) = Column(
        Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).background(LocalPalette.current.card)
            .clickable(role = Role.Button, onClick = tap).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        IconTile(tile, 34.dp)
        Text(label, style = Type.subhead, maxLines = 2)
    }

    // ---- what a tap does ----

    private fun open(page: Pages) {
        startActivity(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, page.name))
    }

    /**
     * Opens [d], or the guide for it where its firmware is not installed. A change of device is
     * made as Settings makes it: what runs is ended first (Kernel.switchTo).
     */
    private fun start(d: Device) {
        if (DownloadService.running()) {
            Toast.makeText(this, getString(R.string.welcome_choose), Toast.LENGTH_SHORT).show()
            return
        }
        if (!d.installed(this)) {
            startActivity(Intent(this, SetupActivity::class.java))
            return
        }
        if (d == Device.current(this)) {
            startActivity(Intent(this, MainActivity::class.java))
            return
        }
        if (switching) return
        switching = true
        val app = applicationContext
        thread(name = "home switch") {
            val ok = runCatching { Kernel.switchTo(app, d) }.isSuccess
            runOnUiThread {
                switching = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (ok) startActivity(Intent(app, MainActivity::class.java))
                else Toast.makeText(app, getString(R.string.home_start_failed), Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun version(): String = runCatching {
        packageManager.getPackageInfo(packageName, 0).versionName
    }.getOrNull() ?: ""

    // ---- the opening, and the mark the page shows ----

    /** The app's opening over the page: [BootAnimation]'s story, told once. */
    @Composable
    private fun Opening() = AndroidView(
        factory = { context -> SplashView(context, false).also { view -> view.play { splash = false } } },
        modifier = Modifier.fillMaxSize(),
    )

    /** The same picture held still: the Apple logo wrapped in the app's tile. */
    @Composable
    private fun Mark(size: androidx.compose.ui.unit.Dp) = Box(Modifier.fillMaxWidth(), Alignment.Center) {
        AndroidView(factory = { context -> SplashView(context, true) }, modifier = Modifier.size(size))
    }

    /** How the rest of the app opens this page, and how an end of a system comes back to it. */
    companion object {
        /** An opening was shown in this process: a page opened again is not the app's start. */
        private var introShown = false
        private const val SKIP_INTRO = "skip_intro"

        @JvmStatic
        fun intent(context: android.content.Context): Intent = Intent(context, HomeActivity::class.java)
            // A task of its own (AndroidManifest.xml): the system's task can be removed under it.
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(SKIP_INTRO, true)
    }

    // ---- the parts of the two pages ----

    @Composable
    private fun Header(title: String, subtitle: String) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, Modifier.semantics { heading() }, Type.largeTitle)
            Text(subtitle, style = Type.subhead, color = LocalPalette.current.secondary)
        }
    }

    @Composable
    private fun SectionLabel(text: String) =
        Text(text, Modifier.padding(start = 32.dp), Type.section, LocalPalette.current.secondary)

    @Composable
    private fun Card(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) =
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(LocalPalette.current.card),
            content = content,
        )

    @Composable
    private fun Separator() = Box(
        Modifier.fillMaxWidth().padding(start = 62.dp).height(1.dp).background(LocalPalette.current.separator),
    )

    @Composable
    private fun Line(sign: Signs, title: String, note: String, tap: () -> Unit) {
        val palette = LocalPalette.current
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = tap)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)).background(palette.fill), Alignment.Center) {
                Sign(sign, 19.dp, palette.secondary)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(title)
                Text(note, style = Type.footnote, color = palette.secondary)
            }
            Sign(Signs.Next, 15.dp, palette.secondary)
        }
    }

    @Composable
    private fun Badge(text: String, color: androidx.compose.ui.graphics.Color) = Box(
        Modifier.clip(RoundedCornerShape(9.dp)).background(color.copy(alpha = .14f))
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) { Text(text, style = Type.footnote, color = color) }

    /** The two pills at the bottom: which page is shown, and the way to the other. */
    @Composable
    private fun Tabs(modifier: Modifier) {
        val palette = LocalPalette.current
        Row(
            modifier.clip(RoundedCornerShape(26.dp))
                .background(if (palette.dark) palette.card else palette.card.copy(alpha = .96f))
                .padding(5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Tab.entries.forEach { t ->
                val picked = tab == t.ordinal
                val width = animateDpAsState(if (picked) 104.dp else 74.dp, label = "pill")
                Row(
                    Modifier.width(width.value).height(46.dp)
                        .clip(RoundedCornerShape(21.dp))
                        .background(if (picked) Palette.Action else palette.fill.copy(alpha = 0f))
                        .clickable(role = Role.Tab) { tab = t.ordinal },
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Sign(t.sign, 19.dp, if (picked) androidx.compose.ui.graphics.Color.White else palette.secondary)
                    if (picked) {
                        Spacer(Modifier.width(7.dp))
                        Text(getString(t.label), style = Type.footnote, color = androidx.compose.ui.graphics.Color.White)
                    }
                }
            }
        }
    }
}
