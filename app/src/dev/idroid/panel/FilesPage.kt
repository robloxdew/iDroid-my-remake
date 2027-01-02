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
import dev.idroid.panel.ui.Item
import dev.idroid.panel.ui.Mark
import dev.idroid.panel.ui.NoteItem
import dev.idroid.panel.ui.RowItem
import dev.idroid.panel.ui.Section
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * The files of both sides in one page: Android's storage above, the tree the kernel boots from
 * below, each walked in a pane of its own and both open at once, so what is on one can be copied,
 * moved, renamed, packed or deleted onto the other without a shell in either.
 *
 * <p>The guest's tree is a directory on this storage ({@code Kernel.home(c)/root}), so all of
 * this is an ordinary file operation done by [FileOps] - which never follows a link out of what it
 * was asked to touch, and leaves a copy that failed part way deleted rather than half there.
 * Sharing hands a file to another app through [FilesProvider], without a second copy of it.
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
     * Where the Android side starts: the top of shared storage, or - while that is not allowed -
     * the app's own folder, which every app reads without asking. What is open is kept relative to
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

    private fun open(side: Int, relative: String) {
        panel.edit().putString(if (side == ANDROID) KEY_ANDROID else KEY_IOS, relative.trim('/')).apply()
        a.changed()
    }

    /** A name inside [relative]; a listing's names never hold a separator, so this cannot leave it. */
    private fun child(relative: String, name: String) = if (relative.isEmpty()) name else "$relative/$name"

    private fun other(side: Int) = if (side == ANDROID) IOS else ANDROID

    private fun name(side: Int) = text(if (side == ANDROID) R.string.settings_files_android else R.string.settings_files_ios)

    private fun where(side: Int, relative: String): String =
        if (side == ANDROID) here(side)?.absolutePath.orEmpty() else "/" + relative

    // ---- what the page shows ----

    override fun sections(): List<Section> {
        val sections = ArrayList<Section>(3)
        if (!allowed()) sections += Section(
            listOf(action(R.string.settings_files_allow, "permission storage all files 权限 授权 存储") { ask() }),
            footer = text(R.string.settings_files_allow_detail),
        )
        sections += pane(ANDROID)
        sections += pane(IOS)
        return sections
    }

    private fun pane(side: Int): Section {
        val dir = here(side)
        if (dir == null) return Section(listOf(NoteItem(text(R.string.settings_files_none))))
        val relative = path(side)
        val rows = ArrayList<Item>()
        if (relative.isNotEmpty()) rows += RowItem(
            text(R.string.settings_files_up), mark = Mark.NEXT, keywords = "parent back 上一级 返回",
        ) { open(side, relative.substringBeforeLast('/', "")) }
        val files = FileOps.list(dir)
        if (files == null) {
            rows += NoteItem(text(R.string.settings_files_denied), mark = Mark.WARNING)
        } else {
            for (f in files.take(MOST)) {
                val folder = !FileOps.isLink(f) && f.isDirectory
                rows += RowItem(
                    f.name,
                    value = if (folder) null else ByteSize.bytes(f.length()),
                    mark = if (folder) Mark.NEXT else null,
                    keywords = if (folder) "folder 文件夹" else "file 文件",
                ) {
                    if (folder) open(side, child(relative, f.name)) else actions(side, f)
                }
            }
            rows += action(R.string.settings_files_here_actions, "menu folder 目录 操作 新建 压缩 删除") {
                folderActions(side, dir)
            }
        }
        return Section(
            rows,
            header = name(side) + " · " + where(side, relative),
            footer = when {
                files == null -> null
                side == ANDROID && !allowed() -> text(R.string.settings_files_limited)
                else -> text(R.string.settings_files_counts, files.count { !FileOps.isLink(it) && it.isDirectory }, files.size)
            },
        )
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

    private companion object {
        const val ANDROID = 0
        const val IOS = 1
        const val ASK = 0x4646
        const val KEY_ANDROID = "files-android"
        const val KEY_IOS = "files-ios"

        /** Enough for a folder anyone reads on a phone; the rest is reached by walking on. */
        const val MOST = 300
        const val TEXT_BYTES = 64 * 1024
    }
}
