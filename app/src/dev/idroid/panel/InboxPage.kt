// SPDX-License-Identifier: GPL-3.0-or-later

package dev.idroid.panel

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import dev.idroid.panel.ui.Mark
import dev.idroid.panel.ui.NoteItem
import dev.idroid.panel.ui.RowItem
import dev.idroid.panel.ui.Section
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Package files put into the guest from Android's own storage: a .deb the user has downloaded is
 * copied into the guest's Media folder ({@code Kernel.home(c)/root}) as it is, and the host reads
 * its control file - an ar archive whose control.tar.* member holds it - to say what the package
 * is, what it is built for, and which packages it wants that the guest does not have.
 *
 * <p>Nothing is installed from here: dpkg's database belongs to the guest, and a tweak installed
 * halfway breaks a system that takes minutes to boot. The file lands where the guest's own file
 * browser or its package manager finds it, and the sheet says what installing it will ask for.
 */
internal class InboxPage(a: SettingsActivity) : SettingsPage(a) {
    override val title = R.string.settings_debs_title

    private val root = File(Kernel.home(a), "root")
    private val dir = File(root, DIR)
    override val available get() = root.isDirectory

    override fun sections(): List<Section> {
        val files = files()
        return listOf(
            Section(
                listOf(action(R.string.settings_debs_pick, "deb dpkg apt irisin sileo 安装 投放 本地 包 文件") { pick(a) }),
                footer = text(R.string.settings_debs_detail),
            ),
            if (files.isEmpty()) Section(listOf(NoteItem(text(R.string.settings_debs_empty))))
            else Section(
                files.map { f ->
                    RowItem(f.name, value = ByteSize.bytes(f.length()), mark = Mark.NEXT, onClick = { show(f) })
                },
                header = text(R.string.settings_debs_here),
                footer = text(R.string.settings_debs_hint),
            ),
        )
    }

    /** What was put there, newest first; empty where Android does not let this app read it. */
    private fun files(): List<File> =
        dir.listFiles { f -> f.isFile && f.name.lowercase(Locale.ROOT).endsWith(".deb") }
            ?.sortedByDescending { it.lastModified() }
            ?.take(MOST)
            .orEmpty()

    /** What one file says of itself, read on a thread of its own and shown once it is known. */
    private fun show(file: File) {
        thread(name = "deb-inspect") {
            val message = describe(a, file, GuestDeb.read(file))
            a.runOnUiThread {
                Dialogs.sheet(a).setTitle(file.name).setMessage(message)
                    .setPositiveButton(android.R.string.ok, null).show()
            }
        }
    }

    internal companion object {
        /** The guest's own Media folder, beside the inbox iDroid installs apps from. */
        const val DIR = "private/var/mobile/Media/iDroidDeb"

        private const val PICK = 0x4442
        private const val MOST = 40
        private const val MOST_WANTS = 24

        /** Android's picker, for any file: providers disagree on what a deb is called. */
        internal fun pick(a: Activity) {
            val choose = Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*")
            try {
                a.startActivityForResult(choose, PICK)
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(a, R.string.ipa_no_picker, Toast.LENGTH_LONG).show()
            }
        }

        /**
         * Takes what the picker answered, copies it into the guest and says what it is. Called from
         * the settings' {@code onActivityResult}; false where the result is not this page's.
         */
        internal fun picked(a: SettingsActivity, request: Int, result: Int, data: Intent?): Boolean {
            if (request != PICK) return false
            val uri = data?.data
            if (result != Activity.RESULT_OK || uri == null) return true
            val root = File(Kernel.home(a), "root")
            thread(name = "deb-land") {
                val landed = try {
                    land(a, uri, root)
                } catch (e: IOException) {
                    a.runOnUiThread { failed(a, e.message ?: e.toString()) }
                    return@thread
                } catch (_: SecurityException) {
                    a.runOnUiThread { failed(a, a.getString(R.string.settings_debs_denied)) }
                    return@thread
                }
                val message = StringBuilder(describe(a, landed, GuestDeb.read(landed)))
                message.append('\n').append(a.getString(R.string.settings_debs_after))
                a.runOnUiThread {
                    Dialogs.builder(a).setTitle(a.getString(R.string.settings_debs_added_title))
                        .setMessage(message.trim()).setPositiveButton(android.R.string.ok, null).show()
                    a.changed()
                }
            }
            return true
        }

        /** The name the provider gives the file, made safe for the guest's file system. */
        private fun name(a: Activity, uri: Uri): String {
            var found: String? = null
            try {
                a.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) found = c.getString(0)
                }
            } catch (_: RuntimeException) {
                // A provider that will not answer: what its URI ends with is the next best name.
            }
            val raw = found ?: uri.lastPathSegment.orEmpty()
            val safe = raw.substringAfterLast('/')
                .map { if (it.isLetterOrDigit() || it in "._+-") it else '_' }.joinToString("")
                .trimStart('.')
            val name = safe.ifEmpty { "package.deb" }
            return if (name.lowercase(Locale.ROOT).endsWith(".deb")) name else "$name.deb"
        }

        /** Copies [uri] into the guest's Media folder and returns the file there. */
        private fun land(a: Activity, uri: Uri, root: File): File {
            val dir = File(root, DIR)
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("cannot create /$DIR")
            val target = File(dir, name(a, uri))
            val part = File(dir, target.name + ".part")
            val input: InputStream = a.contentResolver.openInputStream(uri)
                ?: throw IOException("cannot read the file")
            input.use { source -> FileOutputStream(part).use { out -> source.copyTo(out, 64 * 1024) } }
            if (!part.renameTo(target)) {
                part.delete()
                throw IOException("cannot keep " + target.name)
            }
            try {
                PackageBootstrap.setPosixMode(target, 420, false)  // 0644: Kotlin has no octal literals
            } catch (_: IOException) {
                // The file is there; a mode that did not take does not keep the guest from reading it.
            }
            return target
        }

        /**
         * A package as the sheet tells it: what it is, whether this device can install it, what it
         * wants that the guest does not have, and where in the guest the file is.
         */
        internal fun describe(a: SettingsActivity, file: File, info: GuestDeb.Info): String {
            val installed = GuestDeb.installed(File(Kernel.home(a), "root"))
            val body = StringBuilder()
            info.error?.let { body.append(a.getString(R.string.settings_debs_unread, it)).append('\n') }
            if (info.packageName.isNotEmpty()) {
                body.append(a.getString(R.string.settings_debs_package, info.packageName, info.version)).append('\n')
                body.append(
                    a.getString(
                        R.string.settings_debs_arch, info.architecture,
                        a.getString(if (info.fits()) R.string.settings_debs_arch_ok else R.string.settings_debs_arch_odd),
                    ),
                ).append('\n')
                if (info.summary.isNotEmpty()) body.append(info.summary).append('\n')
            }
            body.append(a.getString(R.string.settings_debs_size, ByteSize.bytes(file.length()))).append('\n')
            body.append(a.getString(R.string.settings_debs_path, "/$DIR/${file.name}"))
            if (info.wants.isNotEmpty()) {
                body.append('\n').append(a.getString(R.string.settings_debs_depends)).append('\n')
                info.wants.take(MOST_WANTS).forEach { group ->
                    val there = group.firstOrNull { installed.containsKey(it) }
                    if (there != null) {
                        body.append("✓ ").append(there)
                        installed[there]?.takeIf { it.isNotEmpty() }?.let { body.append(' ').append(it) }
                        body.append('\n')
                    } else {
                        body.append("· ").append(group.joinToString(" | ")).append(' ')
                        body.append(a.getString(R.string.settings_debs_missing)).append('\n')
                    }
                }
                if (info.wants.size > MOST_WANTS) {
                    body.append(a.getString(R.string.settings_debs_more, info.wants.size - MOST_WANTS)).append('\n')
                }
            }
            if (installed.isEmpty()) body.append('\n').append(a.getString(R.string.settings_debs_no_bootstrap))
            return body.trim().toString()
        }

        private fun failed(a: SettingsActivity, why: String) {
            Dialogs.builder(a).setTitle(a.getString(R.string.settings_debs_failed_title))
                .setMessage(why).setPositiveButton(android.R.string.ok, null).show()
        }
    }
}
