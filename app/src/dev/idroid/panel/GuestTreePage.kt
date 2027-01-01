// SPDX-License-Identifier: GPL-3.0-or-later

package dev.idroid.panel

import dev.idroid.panel.ui.Item
import dev.idroid.panel.ui.Mark
import dev.idroid.panel.ui.NoteItem
import dev.idroid.panel.ui.RowItem
import dev.idroid.panel.ui.Section
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The guest system's own files, as the phone holds them: the tree the kernel boots from
 * ({@code Kernel.home(c)/root}), read from the host without a shell in the guest and without it
 * being up.
 *
 * It is a browser, not an editor: nothing here writes into the guest, so a wrong tap cannot break
 * a system that took minutes to install. Where something is not readable for Android's own
 * permission rules, the row says so instead of failing the page.
 */
internal class GuestTreePage(a: SettingsActivity) : SettingsPage(a) {
    override val title = R.string.settings_files_title

    private val root = File(Kernel.home(a), "root")
    override val available get() = root.isDirectory

    override fun sections(): List<Section> {
        val here = here()
        val rows = mutableListOf<Item>()
        if (here.isNotEmpty()) rows += RowItem(
            text(R.string.settings_files_up), mark = Mark.NEXT, keywords = "parent back 上一级 返回",
            onClick = { open(here.substringBeforeLast('/', "")) },
        )
        val dirs = mutableListOf<File>()
        val files = mutableListOf<File>()
        val denied = list(here, dirs, files) == null
        if (denied) rows += NoteItem(text(R.string.settings_files_denied), mark = Mark.WARNING)
        dirs.forEach { d ->
            rows += RowItem(d.name, mark = Mark.NEXT, onClick = { open(child(here, d.name)) })
        }
        files.forEach { f -> rows += RowItem(f.name, size(f), onClick = { show(here, f) }) }
        return listOfNotNull(
            Section(
                listOf(NoteItem(guestPath(here) + (if (denied) "" else text(R.string.settings_files_counts, dirs.size, files.size)))),
                footer = text(R.string.settings_files_detail),
            ),
            Section(rows, header = text(R.string.settings_files_here)).takeIf { rows.isNotEmpty() },
        )
    }

    private fun here(): String = panel.getString(KEY, "").orEmpty().trim('/')

    private fun open(path: String) {
        panel.edit().putString(KEY, path.trim('/')).apply()
        a.changed()
    }

    /** A name inside [path]; the names of a listing never hold a separator, so this cannot leave it. */
    private fun child(path: String, name: String) = if (path.isEmpty()) name else "$path/$name"

    private fun guestPath(relative: String) = "/" + relative

    private fun dir(relative: String) = if (relative.isEmpty()) root else File(root, relative)

    /**
     * What is in [relative], directories first and each by name; null where Android does not let
     * the app read it. A file that a link of the guest points at counts as what it points at, and
     * a link that leads nowhere (an absolute path of the guest's own, like {@code /var/jb}) shows as
     * a file of no size rather than as a directory that cannot be opened.
     */
    private fun list(relative: String, dirs: MutableList<File>, files: MutableList<File>): Unit? {
        val entries = dir(relative).listFiles() ?: return null
        val sorted = entries.sortedWith(compareBy({ if (it.isDirectory) 0 else 1 }, { it.name.lowercase(Locale.ROOT) }))
        for (f in sorted) {
            if (dirs.size + files.size >= MOST) break
            if (f.isDirectory) dirs += f else files += f
        }
        return Unit
    }

    private fun size(f: File): String = try {
        if (f.isDirectory) text(R.string.settings_files_folder) else ByteSize.bytes(f.length())
    } catch (_: SecurityException) {
        text(R.string.settings_files_denied)
    }

    /** What is to know of one file: where it is, how big, when, and - when it is text - how it starts. */
    private fun show(relative: String, f: File) {
        val where = guestPath(child(relative, f.name))
        val body = StringBuilder(where).append('\n')
        body.append(text(R.string.settings_files_size, ByteSize.bytes(f.length()))).append('\n')
        body.append(text(R.string.settings_files_time, when (f.lastModified()) {
            0L -> text(R.string.settings_files_time_unknown)
            else -> SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(f.lastModified()))
        }))
        head(f)?.let { body.append("\n\n").append(it) }
        Dialogs.sheet(a).setTitle(f.name).setMessage(body.trim()).setPositiveButton(android.R.string.ok, null).show()
    }

    /**
     * The first lines of a file small enough to read here, and only when it reads as text: a
     * binary would fill the sheet with noise. Null for everything else.
     */
    private fun head(f: File): String? {
        if (f.length() > TEXT_BYTES) return null
        val bytes = try {
            RandomAccessFile(f, "r").use { raf ->
                val out = ByteArray(f.length().toInt().coerceAtLeast(0))
                raf.readFully(out)
                out
            }
        } catch (_: IOException) {
            return null
        } catch (_: SecurityException) {
            return null
        }
        if (bytes.isEmpty()) return text(R.string.settings_files_empty)
        for (b in bytes) if (b == 0.toByte()) return null
        val text = String(bytes, Charsets.UTF_8)
        if (text.count { it.code in 1..6 || it.code in 14..31 } > text.length / 20) return null
        return text.lineSequence().take(LINES).joinToString("\n").trimEnd()
    }

    private companion object {
        const val KEY = "files-path"
        /** Enough for a directory that anyone reads on a phone; deeper ones are rare and slow. */
        const val MOST = 400
        const val TEXT_BYTES = 16L * 1024
        const val LINES = 24
    }
}
