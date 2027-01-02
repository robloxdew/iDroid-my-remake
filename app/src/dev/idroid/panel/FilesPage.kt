// SPDX-License-Identifier: GPL-3.0-or-later

package dev.idroid.panel

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.view.ViewGroup
import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.idroid.panel.ui.CustomItem
import dev.idroid.panel.ui.LocalPalette
import dev.idroid.panel.ui.Section
import dev.idroid.panel.ui.Sign
import dev.idroid.panel.ui.Signs
import dev.idroid.panel.ui.Text
import dev.idroid.panel.ui.Type
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * The files of both sides at once: Android's storage in the left pane, the tree the kernel boots
 * from in the right, so what is on one can be copied, moved, renamed, packed or deleted onto the
 * other while both are in sight.
 *
 * <p>The guest's tree is a directory on this storage ({@code Kernel.home(c)/root}), so all of this
 * is an ordinary file operation done by [FileOps] - which never follows a link out of what it was
 * asked to touch, and leaves a copy that failed part way deleted rather than half there. Sharing
 * hands a file to another app through [FilesProvider], without a second copy of it.
 *
 * <p>Drawn as a page of its own rows rather than as two settings sections: a pane is a list of
 * names with sizes, which is narrower than a settings row and reads better in half the width.
 */
internal class FilesPage(a: SettingsActivity) : SettingsPage(a) {
    override val title = R.string.settings_files_title

    private val guest = File(Kernel.home(a), "root")
    override val available get() = guest.isDirectory || androidRoot() != null

    // ---- the two sides ----

    /** Whether Android lets this app read the storage that is not its own: all files, or the old permission. */
    private fun allowed(): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else a.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    /**
     * Where the left pane starts: the top of shared storage, or - while that is not allowed - the
     * app's own folder, which every app reads without asking. What is open is kept relative to
     * whichever of the two was walked, so switching between them lands in a folder that is there.
     */
    private fun androidRoot(): File? {
        if (allowed()) {
            @Suppress("DEPRECATION")
            val shared = Environment.getExternalStorageDirectory()
            if (shared != null && shared.canRead()) return shared
        }
        return a.getExternalFilesDir(null)
    }

    private fun root(side: Int): File? = if (side == ANDROID) androidRoot() else guest.takeIf { it.isDirectory }

    private fun path(side: Int): String =
        panel.getString(if (side == ANDROID) KEY_ANDROID else KEY_IOS, "").orEmpty().trim('/')

    private fun here(side: Int): File? {
        val root = root(side) ?: return null
        val relative = path(side)
        return if (relative.isEmpty()) root else File(root, relative)
    }

    private fun enter(side: Int, relative: String) {
        panel.edit().putString(if (side == ANDROID) KEY_ANDROID else KEY_IOS, relative.trim('/')).apply()
        a.changed()
    }

    /** A name inside [relative]; a listing's names never hold a separator, so this cannot leave it. */
    private fun child(relative: String, name: String) = if (relative.isEmpty()) name else "$relative/$name"

    private fun other(side: Int) = if (side == ANDROID) IOS else ANDROID

    private fun name(side: Int) = text(if (side == ANDROID) R.string.settings_files_android else R.string.settings_files_ios)

    private fun where(side: Int, relative: String): String =
        if (side == ANDROID) here(side)?.absolutePath.orEmpty() else "/" + relative

    /** The end of a path, which is what tells one folder from another in half a screen. */
    private fun short(where: String): String =
        if (where.length <= SHOWN) where else "…" + where.takeLast(SHOWN - 1)

    // ---- what the page shows ----

    override fun sections(): List<Section> {
        val panes = listOf(pane(ANDROID), pane(IOS))
        val sections = ArrayList<Section>(2)
        if (!allowed()) sections += Section(
            listOf(action(R.string.settings_files_allow, "permission storage all files 权限 授权 存储") { ask() }),
            footer = text(R.string.settings_files_allow_detail),
        )
        sections += Section(
            listOf(
                CustomItem(
                    text(R.string.settings_files_title),
                    keywords = "files manager android ios 文件 文件管理器 安卓 客体",
                ) { TwoPanes(panes) },
            ),
        )
        return sections
    }

    /** One side as it is now: what its pane is called, where it is, and every line of it. */
    private fun pane(side: Int): Pane {
        val dir = here(side)
        val relative = path(side)
        val lines = ArrayList<Line>()
        if (dir != null) {
            if (relative.isNotEmpty()) lines += Line(text(R.string.settings_files_up), folder = true) {
                enter(side, relative.substringBeforeLast('/', ""))
            }
            val files = FileOps.list(dir)
            if (files == null) {
                lines += Line(text(R.string.settings_files_denied), warn = true)
            } else {
                for (f in files.take(MOST)) {
                    val folder = !FileOps.isLink(f) && f.isDirectory
                    lines += Line(f.name, if (folder) null else ByteSize.bytes(f.length()), folder) {
                        if (folder) enter(side, child(relative, f.name)) else actions(side, f)
                    }
                }
                lines += Line(text(R.string.settings_files_here_actions), action = true) { folderActions(side, dir) }
            }
        }
        val footer = when {
            dir == null -> text(R.string.settings_files_none)
            side == ANDROID && !allowed() -> text(R.string.settings_files_limited)
            else -> null
        }
        return Pane(name(side), if (dir == null) "" else short(where(side, relative)), footer, lines)
    }

    // ---- a pane, drawn ----

    @Composable
    private fun TwoPanes(panes: List<Pane>) {
        Row(
            Modifier.fillMaxWidth().padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            for (pane in panes) Box(Modifier.weight(1f)) { OnePane(pane) }
        }
    }

    @Composable
    private fun OnePane(pane: Pane) {
        val palette = LocalPalette.current
        // Each pane keeps its own place in its own list: a finger on one moves that one only,
        // which is the whole point of having both open. A new folder starts at its top.
        val scroll = rememberScrollState()
        LaunchedEffect(pane.path) { scroll.scrollTo(0) }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(palette.fill).padding(vertical = 8.dp),
        ) {
            Text(
                pane.title, Modifier.padding(horizontal = 10.dp), style = Type.section, color = palette.secondary,
                maxLines = 1,
            )
            if (pane.path.isNotEmpty()) Text(
                pane.path, Modifier.padding(start = 10.dp, end = 10.dp, top = 1.dp), style = Type.footnote,
                color = palette.tint, maxLines = 1,
            )
            Column(Modifier.fillMaxWidth().heightIn(max = PANE).verticalScroll(scroll)) {
                for (line in pane.lines) PaneLine(line)
            }
            pane.footer?.let {
                Text(
                    it, Modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp), style = Type.footnote,
                    color = palette.secondary,
                )
            }
        }
    }

    @Composable
    private fun PaneLine(line: Line) {
        val palette = LocalPalette.current
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = line.run)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                line.label, Modifier.weight(1f), style = Type.footnote,
                color = when {
                    line.warn -> palette.warn
                    line.action -> palette.tint
                    else -> palette.ink
                },
                maxLines = 1,
            )
            line.size?.let { Text(it, style = Type.footnote, color = palette.secondary, maxLines = 1) }
            if (line.folder) Sign(Signs.Next, 13.dp, palette.secondary)
        }
    }

    // ---- one file, everything that can be done to it ----

    private fun actions(side: Int, f: File) {
        val labels = ArrayList<String>()
        val work = ArrayList<() -> Unit>()
        fun add(label: Int, then: () -> Unit) {
            labels += text(label)
            work += then
        }
        if (FileOps.previewable(f)) add(R.string.settings_files_preview) { preview(f) }
        add(R.string.settings_files_open_with) { openWith(f) }
        add(R.string.settings_files_share) { share(f) }
        add(if (side == ANDROID) R.string.settings_files_copy_to_ios else R.string.settings_files_copy_to_android) {
            transfer(side, f, false)
        }
        add(if (side == ANDROID) R.string.settings_files_move_to_ios else R.string.settings_files_move_to_android) {
            transfer(side, f, true)
        }
        add(R.string.settings_files_rename) { rename(f) }
        add(R.string.settings_files_pack) { pack(f) }
        if (FileOps.archive(f)) add(R.string.settings_files_unpack) { unpack(f) }
        add(R.string.settings_files_properties) { properties(f) }
        add(R.string.settings_files_delete) { confirmDelete(f) }
        Dialogs.builder(a).setTitle(f.name).setItems(labels.toTypedArray(), null) { _, which -> work[which]() }.show()
    }

    private fun folderActions(side: Int, dir: File) {
        val labels = ArrayList<String>()
        val work = ArrayList<() -> Unit>()
        fun add(label: Int, then: () -> Unit) {
            labels += text(label)
            work += then
        }
        add(R.string.settings_files_new_folder) { newFolder(dir) }
        add(if (side == ANDROID) R.string.settings_files_copy_to_ios else R.string.settings_files_copy_to_android) {
            transfer(side, dir, false)
        }
        add(if (side == ANDROID) R.string.settings_files_move_to_ios else R.string.settings_files_move_to_android) {
            transfer(side, dir, true)
        }
        add(R.string.settings_files_rename) { rename(dir) }
        add(R.string.settings_files_pack) { pack(dir) }
        add(R.string.settings_files_properties) { properties(dir) }
        if (path(side).isNotEmpty()) add(R.string.settings_files_delete) { confirmDelete(dir) }
        Dialogs.builder(a).setTitle(where(side, path(side))).setItems(labels.toTypedArray(), null) { _, which ->
            work[which]()
        }.show()
    }

    // ---- copying and moving between the sides ----

    private fun transfer(side: Int, f: File, move: Boolean) {
        val target = here(other(side))
        if (target == null) return a.say(R.string.settings_files_none)
        val title = if (move) R.string.settings_files_moving else R.string.settings_files_copying
        a.work(
            "files-transfer",
            Dialogs.builder(a).setTitle(title).setMessage(a.getString(R.string.settings_files_working, f.name)),
            {
                val to = FileOps.unique(target, f.name)
                if (move) FileOps.move(f, to) else FileOps.copy(f, to)
                to
            },
        ) { result ->
            result.onFailure { failed(it) }.onSuccess { done(a.getString(R.string.settings_files_landed, it.name)) }
        }
    }

    // ---- packing, unpacking, renaming, deleting ----

    private fun pack(f: File) {
        val parent = f.parentFile ?: return
        val target = FileOps.unique(parent, f.name + ".zip")
        a.work(
            "files-pack",
            Dialogs.builder(a).setTitle(R.string.settings_files_pack)
                .setMessage(a.getString(R.string.settings_files_working, f.name)),
            { FileOps.pack(f, target) to target },
        ) { result ->
            result.onFailure { failed(it) }.onSuccess {
                done(a.getString(R.string.settings_files_packed, it.second.name, it.first))
            }
        }
    }

    private fun unpack(f: File) {
        val target = FileOps.unpacked(f)
        a.work(
            "files-unpack",
            Dialogs.builder(a).setTitle(R.string.settings_files_unpack)
                .setMessage(a.getString(R.string.settings_files_working, f.name)),
            { FileOps.unpack(f, target) to target },
        ) { result ->
            result.onFailure { failed(it) }.onSuccess {
                done(a.getString(R.string.settings_files_unpacked, it.first, it.second.name))
            }
        }
    }

    private fun rename(f: File) {
        val field = Dialogs.field(a).apply {
            setText(f.name)
            setSelection(f.name.length)
        }
        Dialogs.builder(a).setTitle(R.string.settings_files_rename).setView(field)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.settings_files_rename) { _, _ ->
                val newName = field.text.toString()
                if (newName.trim() == f.name) return@setPositiveButton
                a.work(
                    "files-rename",
                    Dialogs.builder(a).setTitle(R.string.settings_files_rename)
                        .setMessage(a.getString(R.string.settings_files_working, f.name)),
                    { FileOps.rename(f, newName) },
                ) { result -> result.onFailure { failed(it) }.onSuccess { a.changed() } }
            }.show()
    }

    private fun newFolder(dir: File) {
        val field = Dialogs.field(a).apply { setText(a.getString(R.string.settings_files_new_folder_name)) }
        field.setSelectAllOnFocus(true)
        Dialogs.builder(a).setTitle(R.string.settings_files_new_folder).setView(field)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.settings_files_new_folder) { _, _ ->
                val newName = field.text.toString().trim()
                a.work("files-mkdir", null, {
                    if (newName.isEmpty() || newName.contains('/')) throw IOException("bad name")
                    FileOps.ensureDir(File(dir, newName))
                }) { result -> result.onFailure { failed(it) }.onSuccess { a.changed() } }
            }.show()
    }

    private fun confirmDelete(f: File) {
        val folder = !FileOps.isLink(f) && f.isDirectory
        val dialog = Dialogs.builder(a).setTitle(R.string.settings_files_delete)
            .setMessage(
                a.getString(
                    if (folder) R.string.settings_files_delete_folder_detail else R.string.settings_files_delete_detail, f.name,
                ),
            )
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.settings_files_delete) { _, _ ->
                a.work(
                    "files-delete",
                    Dialogs.builder(a).setTitle(R.string.settings_files_delete)
                        .setMessage(a.getString(R.string.settings_files_working, f.name)),
                    { FileOps.delete(f) },
                ) { result -> result.onFailure { failed(it) }.onSuccess { a.changed() } }
            }.show()
        Dialogs.danger(dialog)
    }

    // ---- what a file is ----

    private fun properties(f: File) {
        thread(name = "files-properties") {
            val info = FileOps.full(f)
            val body = StringBuilder()
            body.append(info.path).append('\n')
            if (info.link.isNotEmpty()) {
                body.append(a.getString(R.string.settings_files_prop_link, info.link)).append('\n')
            } else {
                body.append(a.getString(R.string.settings_files_prop_type, info.type)).append('\n')
            }
            body.append(a.getString(R.string.settings_files_prop_size, ByteSize.bytes(info.bytes)))
            if (info.directory && info.entries >= 0) {
                body.append(" · ").append(a.getString(R.string.settings_files_prop_entries, info.entries))
            }
            body.append('\n')
            if (info.modified.isNotEmpty()) {
                body.append(a.getString(R.string.settings_files_prop_modified, stamp(info.modified.toLongOrNull()))).append('\n')
            }
            if (info.mode.isNotEmpty()) body.append(a.getString(R.string.settings_files_prop_mode, info.mode)).append('\n')
            if (!info.readable) body.append(a.getString(R.string.settings_files_denied)).append('\n')
            a.runOnUiThread {
                Dialogs.sheet(a).setTitle(f.name).setMessage(body.trim())
                    .setPositiveButton(android.R.string.ok, null).show()
            }
        }
    }

    private fun stamp(time: Long?): String =
        if (time == null || time <= 0) a.getString(R.string.settings_files_time_unknown)
        else SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(time))

    // ---- showing a file, or handing it to another app ----

    private fun preview(f: File) {
        when (FileOps.kind(f)) {
            "image" -> thread(name = "files-preview") {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(f.absolutePath, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2
                val bitmap = BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
                a.runOnUiThread {
                    if (bitmap == null) return@runOnUiThread a.say(R.string.settings_files_preview_failed)
                    val view = ImageView(a).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                        )
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        adjustViewBounds = true
                        setImageBitmap(bitmap)
                    }
                    Dialogs.builder(a).setTitle(f.name).setView(view)
                        .setPositiveButton(android.R.string.ok, null).show()
                }
            }
            "text" -> thread(name = "files-preview") {
                val bytes = try {
                    FileOps.head(f, TEXT_BYTES)
                } catch (_: IOException) {
                    null
                }
                a.runOnUiThread {
                    if (bytes == null) return@runOnUiThread a.say(R.string.settings_files_preview_failed)
                    if (bytes.isEmpty()) return@runOnUiThread a.say(R.string.settings_files_empty)
                    Dialogs.sheet(a).setTitle(f.name).setMessage(String(bytes, Charsets.UTF_8))
                        .setPositiveButton(android.R.string.ok, null).show()
                }
            }
            else -> properties(f)
        }
    }

    private fun share(f: File) {
        val uri = FilesProvider.uri(f)
        val intent = Intent(Intent.ACTION_SEND).setType(FilesProvider.type(f))
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = ClipData.newRawUri(f.name, uri)
        try {
            a.startActivity(Intent.createChooser(intent, a.getString(R.string.settings_files_share)))
        } catch (_: ActivityNotFoundException) {
            a.say(R.string.settings_files_no_app)
        }
    }

    private fun openWith(f: File) {
        val uri = FilesProvider.uri(f)
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, FilesProvider.type(f))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            a.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            a.say(R.string.settings_files_no_app)
        }
    }

    // ---- asking, telling ----

    private fun ask() {
        if (Build.VERSION.SDK_INT >= 30) {
            a.openAndroid(
                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", a.packageName, null)),
                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
            )
        } else {
            a.requestPermissions(
                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE), ASK,
            )
        }
    }

    override fun answered(request: Int, permission: String, granted: Boolean) {
        if (request == ASK) {
            panel.edit().putString(KEY_ANDROID, "").apply()
            a.changed()
        }
    }

    private fun failed(e: Throwable) {
        a.say(a.getString(R.string.settings_files_failed, e.message ?: "$e"))
        a.changed()
    }

    private fun done(message: String) {
        a.say(message)
        a.changed()
    }

    /** A pane as it stands: its name, the end of its path, a note under it, and its lines. */
    private class Pane(val title: String, val path: String, val footer: String?, val lines: List<Line>)

    /** One line of a pane: a name, its size, and what tapping it does. */
    private class Line(
        val label: String,
        val size: String? = null,
        val folder: Boolean = false,
        val action: Boolean = false,
        val warn: Boolean = false,
        val run: () -> Unit = {},
    )

    private companion object {
        const val ANDROID = 0
        const val IOS = 1
        const val ASK = 0x4646
        const val KEY_ANDROID = "files-android"
        const val KEY_IOS = "files-ios"

        /** Enough for a folder anyone reads on a phone; the rest is reached by walking on. */
        const val MOST = 200
        const val TEXT_BYTES = 64 * 1024

        /** How much of a path a pane's header has room for. */
        const val SHOWN = 26

        /** How tall a pane's list grows before it scrolls on its own. */
        val PANE = 320.dp
    }
}
