// SPDX-License-Identifier: GPL-3.0-or-later

package dev.idroid.panel

import android.text.format.Formatter
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import dev.idroid.panel.ui.ChoiceItem
import dev.idroid.panel.ui.Item
import dev.idroid.panel.ui.Mark
import dev.idroid.panel.ui.Option
import dev.idroid.panel.ui.RowItem
import dev.idroid.panel.ui.Section
import dev.idroid.panel.ui.SwitchItem
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread

/** The bootstrap: what packages and tweaks need in the system, put there and removed by the daemon in it. */
internal class PackagesPage(a: SettingsActivity) : SettingsPage(a) {
    override val title = R.string.settings_bootstrap_section
    // iOS 18.6.2 也放进来：bootstrap 装在 /var/jb，与系统版本无关；Irisin 的注入在 18 上
    // 上游只核过符号、没实跑过，所以第一页的说明照实写。
    override val available get() = (device.ios() || device == Device.TV) && device.installed(a)

    private val root = File(Kernel.home(a), "root")
    /** What the running system says of it; until it does, its files are asked. */
    private var live: DaemonClient.BootstrapInfo? = null
    private var asked = 0
    // RootHide has no iOS 18 in its supported range: there the rootless layout is the one that works,
    // so it is chosen from the start instead of being left for the user to find under a warning.
    private var layout = if (device.latest()) DaemonClient.LAYOUT_ROOTHIDE else DaemonClient.LAYOUT_ROOTLESS
    private var ownGoal = true

    private fun installed() = (live ?: DaemonClient.readLocalBootstrap(root))?.takeIf { it.installed }

    /** How it is, for the row that leads here. */
    fun summary(): String {
        val now = installed()?.takeIf { it.isCompleted } ?: return text(R.string.settings_packages_none)
        return text(name(now.layout))
    }

    private fun name(layout: String?) =
        if (layout == DaemonClient.LAYOUT_ROOTLESS) R.string.settings_bootstrap_layout_rootless
        else R.string.settings_bootstrap_layout_roothide

    override fun shown() {
        val turn = ++asked
        thread(name = "bootstrap-probe") {
            val said = if (!DaemonClient.socketFile(root).exists()) null else try {
                DaemonClient.forRoot(root).installedBootstrap(DaemonClient.PROBE_TIMEOUT_MS)
            } catch (_: IOException) {
                null
            }
            a.runOnUiThread {
                if (turn != asked || said == null && live == null) return@runOnUiThread
                live = said
                a.changed()
            }
        }
    }

    /** Its files are others than before. */
    private fun again() {
        live = null
        shown()
        a.changed()
    }

    override fun sections(): List<Section> {
        val now = installed()
        if (now != null && now.isCompleted) return completed(now)
        val some = now != null && now.roots.isNotEmpty()
        return listOfNotNull(
            Section(
                listOf(action(R.string.settings_bootstrap_legacy_title, danger = true, onClick = ::deleteLegacy)),
                footer = text(R.string.settings_bootstrap_legacy_detail),
            ).takeIf { !some && DaemonClient.hasLegacyBootstrap(root) },
        ) + choices() + listOfNotNull(
            Section(listOf(action(R.string.settings_bootstrap_uninstall, danger = true, onClick = ::uninstall))).takeIf { some },
        )
    }

    private fun completed(now: DaemonClient.BootstrapInfo): List<Section> {
        val tweaks = DaemonClient.TWEAKS_ENABLED + device.key()
        val pending = BootstrapAccounts.pending(root) && !BootstrapAccounts.usesDefaultPassword(root)
        return listOf(
            Section(
                listOfNotNull(
                    RowItem(text(R.string.settings_bootstrap_status), now.jbroot, value = text(name(now.layout)), keywords = NAMES),
                    link(R.string.bootstrap_password_row, keywords = "ssh sudo root 密码") {
                        BootstrapPassword(a, root).change({ a.changed() }, { })
                    }.takeIf { BootstrapAccounts.file(root) != null },
                ),
                footer = if (pending) words(R.string.bootstrap_password_pending) else null,
            ),
            Section(
                listOf(SwitchItem(text(R.string.settings_tweaks), panel.getBoolean(tweaks, false), "inject substrate 注入 插件") {
                    if (it) allowTweaks(tweaks) else {
                        panel.edit().putBoolean(tweaks, false).apply()
                        a.changed()
                    }
                }),
                footer = text(R.string.settings_tweaks_detail),
            ),
            Section(
                listOf(RowItem(
                    text(R.string.settings_sources_title),
                    value = if (GuestSources.current(root)) text(R.string.settings_sources_present, GuestSources.REPOS.size)
                    else text(R.string.settings_sources_none),
                    mark = Mark.NEXT,
                    keywords = "source repo apt irisin sileo deb 源 软件源 插件",
                    onClick = { writeSources() },
                )),
                footer = text(R.string.settings_sources_detail),
            ),
            Section(listOf(action(R.string.settings_bootstrap_uninstall, "remove 卸载", danger = true, onClick = ::uninstall))),
        )
    }

    private fun choices(): List<Section> {
        val tv = device == Device.TV
        fun layout(name: Int, its: String) = RowItem(text(name), selected = layout == its, keywords = "bootstrap 越狱") {
            layout = its
            a.changed()
        }
        val install = action(R.string.settings_bootstrap_install, NAMES, onClick = ::install)
        if (tv) return listOf(Section(listOf(install), footer = text(R.string.settings_bootstrap_install_message_tv)))
        return listOf(
            Section(
                // On iOS 18 rootless is the layout that has it; on the newer system RootHide is.
                listOf(
                    if (device.latest())
                        layout(R.string.settings_bootstrap_layout_roothide_recommended, DaemonClient.LAYOUT_ROOTHIDE)
                    else
                        layout(R.string.settings_bootstrap_layout_rootless_recommended, DaemonClient.LAYOUT_ROOTLESS),
                    if (device.latest())
                        layout(R.string.settings_bootstrap_layout_rootless_deprecated, DaemonClient.LAYOUT_ROOTLESS)
                    else
                        layout(R.string.settings_bootstrap_layout_roothide, DaemonClient.LAYOUT_ROOTHIDE),
                ),
                footer = text(when {
                    !device.latest() -> R.string.settings_bootstrap_ios18_roothide_note
                    layout == DaemonClient.LAYOUT_ROOTLESS -> R.string.settings_bootstrap_rootless_warning
                    else -> R.string.settings_bootstrap_install_message
                }),
            ),
            Section(listOf(
                SwitchItem(text(R.string.settings_bootstrap_also_owngoal), ownGoal) { ownGoal = it; a.changed() },
                install,
            )),
            Section(listOf(mirror()), footer = text(R.string.settings_github_mirror_note)),
        )
    }

    /**
     * The GitHub mirror downloads go through where GitHub is slow (GithubMirror): the APK the
     * update check offers and the files the package environment fetches on the host. What a
     * mirror answers is still checked against the size and SHA-256 fwprep names, and GitHub
     * itself is tried where the mirror does not answer.
     */
    private fun mirror(): Item = ChoiceItem(
        text(R.string.settings_github_mirror),
        GithubMirror.get(panel).ifEmpty { text(R.string.settings_github_mirror_direct) },
        {
            GithubMirror.PRESETS.map {
                Option(if (it.isEmpty()) text(R.string.settings_github_mirror_direct) else it.removePrefix("https://"))
            }
        },
        GithubMirror.PRESETS.indexOf(GithubMirror.get(panel)).coerceAtLeast(0),
        keywords = "mirror proxy github 镜像 加速 代理 直连",
    ) {
        GithubMirror.set(panel, GithubMirror.PRESETS[it])
        a.changed()
    }

    /** Writes the fork's repositories into the guest's apt configuration, on a thread of its own. */
    private fun writeSources() {
        thread(name = "guest-sources") {
            val wrote = GuestSources.ensure(root)
            val there = GuestSources.current(root)
            a.runOnUiThread {
                say(
                    R.string.settings_sources_title,
                    if (there) a.getString(R.string.settings_sources_written, GuestSources.REPOS.size)
                    else a.getString(R.string.settings_sources_none),
                )
                if (wrote || there) a.changed()
            }
        }
    }

    private fun allowTweaks(key: String) {
        Dialogs.builder(a).setTitle(R.string.settings_tweaks_confirm).setMessage(device.words(a.getString(R.string.settings_tweaks_warning)))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.settings_tweaks_enable) { _, _ ->
                panel.edit().putBoolean(key, true).apply()
                a.changed()
            }.show()
    }

    // ---- what the daemon does ----

    private class NotRunning : IOException()

    private fun say(title: Int, message: CharSequence) {
        Dialogs.builder(a).setTitle(title).setMessage(message).setPositiveButton(android.R.string.ok, null).show()
    }

    private fun failed(title: Int, message: Int, e: Throwable) =
        if (e is NotRunning) say(
            R.string.settings_bootstrap_not_running_title,
            device.words(a.getString(R.string.settings_bootstrap_not_running_message)),
        ) else say(title, a.getString(message, e.message ?: "$e"))

    private fun install() {
        if (DaemonClient.hasLegacyBootstrap(root)) return deleteLegacy()
        val client = DaemonClient.forRoot(root)
        val wanted = if (device == Device.TV) DaemonClient.LAYOUT_ROOTHIDE else layout
        val also = device != Device.TV && ownGoal
        val progress = Progress()
        fun told(status: DaemonClient.BootstrapStatus) = a.runOnUiThread { progress.show(status) }
        a.work(
            "bootstrap-install", Dialogs.builder(a).setTitle(R.string.settings_bootstrap_install_title).setView(progress.view),
            {
                try {
                    client.bootstrapStatus(DaemonClient.PROBE_TIMEOUT_MS)
                } catch (_: IOException) {
                    throw NotRunning()
                }
                val watch = thread(name = "bootstrap-status-poll", isDaemon = true) {
                    while (true) {
                        try {
                            told(client.bootstrapStatus(DaemonClient.PROBE_TIMEOUT_MS))
                        } catch (_: IOException) {
                            // It answers again, or the installation fails for the same reason.
                        }
                        try {
                            Thread.sleep(300)
                        } catch (_: InterruptedException) {
                            break
                        }
                    }
                }
                try {
                    val installed = client.installBootstrap(wanted, also, null, ::told)
                    // Irisin comes with the Procursus sources only: the rest are the host's to write,
                    // and it does so with the bootstrap still fresh rather than on the next boot.
                    GuestSources.ensure(root)
                    // What the work returns, for the caller below: the sources are a side effect.
                    installed
                } finally {
                    watch.interrupt()
                }
            },
        ) { result ->
            again()
            // Named rather than a reference: installed() and installed(InstallResult) share a name.
            result.onSuccess { installed(it) }.onFailure {
                if (it is DaemonClient.RpcException && it.isAlreadyInstalled) say(
                    R.string.settings_bootstrap_install_title, a.getString(R.string.settings_bootstrap_already_installed),
                ) else failed(R.string.settings_bootstrap_install_failed_title, R.string.settings_bootstrap_install_failed, it)
            }
        }
    }

    private fun installed(result: DaemonClient.InstallResult) {
        val where = result.jbroot.orEmpty()
        val message = mutableListOf(
            if (result.version.isNullOrEmpty()) a.getString(R.string.settings_bootstrap_installed_summary_no_version, where)
            else a.getString(R.string.settings_bootstrap_installed_summary, result.version, where),
        )
        if (result.serviceStartWarning != null) message += a.getString(R.string.settings_bootstrap_service_warning)
        if (result.packagesAttempted) when {
            result.packagesError != null ->
                message += a.getString(R.string.settings_bootstrap_packages_failed, result.packagesError)
            result.packagesSkipped != null ->
                message += a.getString(R.string.settings_bootstrap_packages_skipped, result.packagesSkipped)
            result.installedPackages.isNotEmpty() ->
                message += a.getString(R.string.settings_bootstrap_packages_installed, result.installedPackages.joinToString(", "))
        }
        val dialog = Dialogs.builder(a).setTitle(R.string.settings_bootstrap_installed_title)
        if (BootstrapAccounts.usesDefaultPassword(root)) {
            message += device.words(a.getString(R.string.bootstrap_password_default)).toString()
            dialog.setNegativeButton(android.R.string.ok, null).setPositiveButton(R.string.bootstrap_password_change) { _, _ ->
                BootstrapPassword(a, root).change({ a.changed() }, { })
            }
        } else dialog.setPositiveButton(android.R.string.ok, null)
        dialog.setMessage(message.joinToString("\n\n")).show()
    }

    private fun uninstall() = a.work(
        "bootstrap-inspect", null,
        {
            try {
                DaemonClient.forRoot(root).installedBootstrap(DaemonClient.DEFAULT_TIMEOUT_MS)
            } catch (_: IOException) {
                throw NotRunning()
            }
        },
    ) { result ->
        val title = R.string.settings_bootstrap_uninstall_title
        result.onFailure { failed(title, R.string.settings_bootstrap_uninstall_failed, it) }.onSuccess { found ->
            if (!found.installed || found.roots.isEmpty()) {
                again()
                return@onSuccess say(title, a.getString(R.string.settings_bootstrap_uninstall_none))
            }
            val dialog = Dialogs.builder(a).setTitle(title)
                .setMessage(a.getString(R.string.settings_bootstrap_uninstall_confirm, found.roots.joinToString("\n")))
                .setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton(R.string.settings_bootstrap_uninstall_only) { _, _ -> uninstall(found.roots, false) }
                .setPositiveButton(R.string.settings_bootstrap_uninstall_restart) { _, _ -> uninstall(found.roots, true) }
                .show()
            Dialogs.danger(dialog)
            Dialogs.danger(dialog, android.content.DialogInterface.BUTTON_NEUTRAL)
        }
    }

    private fun uninstall(roots: List<String>, restart: Boolean) {
        val title = R.string.settings_bootstrap_uninstall_title
        a.work(
            "bootstrap-uninstall", Dialogs.builder(a).setTitle(title).setMessage(R.string.settings_bootstrap_uninstalling),
            { DaemonClient.forRoot(root).uninstallBootstrap(roots, restart) },
        ) { result ->
            result.onSuccess { forgetTweaks() }
            again()
            result.onSuccess {
                say(title, a.getString(
                    if (restart) R.string.settings_bootstrap_uninstalled_restarting else R.string.settings_bootstrap_uninstalled,
                ))
            }.onFailure { failed(title, R.string.settings_bootstrap_uninstall_failed, it) }
        }
    }

    /** What versions before the daemon installed: it has to go first. */
    private fun deleteLegacy() {
        val title = R.string.settings_bootstrap_legacy_title
        Dialogs.danger(Dialogs.builder(a).setTitle(title).setMessage(R.string.settings_bootstrap_legacy_confirm)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.settings_bootstrap_legacy_delete) { _, _ ->
                a.work(
                    "bootstrap-legacy-clean",
                    Dialogs.builder(a).setTitle(title).setMessage(R.string.settings_bootstrap_legacy_deleting),
                    { DaemonClient.deleteLegacyBootstrap(root) },
                ) { result ->
                    if (result.getOrDefault(false)) forgetTweaks()
                    else say(title, a.getString(R.string.settings_bootstrap_legacy_failed))
                    again()
                }
            }.show())
    }

    private fun forgetTweaks() = panel.edit().putBoolean(DaemonClient.TWEAKS_ENABLED + device.key(), false).apply()

    /** What the daemon says of an installation while it goes on. */
    private inner class Progress {
        private val status = TextView(a).apply { textSize = 15f; setText(R.string.settings_bootstrap_phase_preparing) }
        private val bar = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            isIndeterminate = true
        }
        private val detail = TextView(a).apply { textSize = 13f; maxLines = 2; visibility = View.GONE }
        val view = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            for (part in listOf(status, bar, detail)) addView(part)
        }

        fun show(now: DaemonClient.BootstrapStatus) {
            var words: String? = null
            var done = -1
            when (now.phase) {
                "preparing" -> words = a.getString(R.string.settings_bootstrap_phase_preparing)
                "downloading" -> if (now.totalBytes > 0) {
                    done = (now.downloadedBytes * 1000 / now.totalBytes).coerceIn(0, 1000).toInt()
                    words = a.getString(
                        R.string.settings_bootstrap_phase_downloading_progress,
                        Formatter.formatShortFileSize(a, now.downloadedBytes), Formatter.formatShortFileSize(a, now.totalBytes),
                    )
                } else words = a.getString(R.string.settings_bootstrap_phase_downloading)
                "extracting" -> { words = a.getString(R.string.settings_bootstrap_phase_extracting); done = 700 }
                "installing" -> { words = a.getString(R.string.settings_bootstrap_phase_installing); done = 850 }
                "firmware" -> { words = a.getString(R.string.settings_bootstrap_phase_firmware); done = 950 }
                "packages" -> {
                    words = a.getString(R.string.settings_bootstrap_phase_packages)
                    done = now.progressPermille.coerceAtMost(1000)
                }
            }
            if (words != null) {
                status.text = words
                bar.isIndeterminate = done < 0
                if (done >= 0) bar.progress = done
            }
            detail.text = now.detail
            detail.visibility = if (now.detail.isNullOrEmpty()) View.GONE else View.VISIBLE
        }
    }

    companion object {
        /** What people look for it by. */
        const val NAMES = "bootstrap irisin owngoal sileo cydia apt dpkg procursus roothide rootless jailbreak tweak ssh 越狱 插件 包管理"
    }
}
