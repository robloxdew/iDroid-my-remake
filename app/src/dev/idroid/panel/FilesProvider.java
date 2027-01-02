// SPDX-License-Identifier: GPL-3.0-or-later

package dev.idroid.panel;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A file of either side - Android's storage or the guest's tree - to the app the settings hand it
 * to: what "share" and "open with" send. Not exported, and only the intent that names one grants
 * the read, so an app that was never given the link cannot ask for anything.
 *
 * <p>Files are served as they are, without a copy: the tree the kernel boots from is a directory
 * on this storage, and a gigabyte of it need not be copied twice to be opened once.
 */
public final class FilesProvider extends ContentProvider {
    static final String AUTHORITY = "dev.idroid.panel.share";

    /** The file as a URI whose path is its own absolute path, separators kept. */
    static Uri uri(File f) {
        return Uri.parse("content://" + AUTHORITY + Uri.encode(f.getAbsolutePath(), "/"));
    }

    /** The type Android knows the file by, from its extension; generic where there is none. */
    static String type(File f) {
        String name = f.getName().toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        String ext = dot < 0 ? "" : name.substring(dot + 1);
        switch (ext) {
            case "png": return "image/png";
            case "jpg": case "jpeg": return "image/jpeg";
            case "gif": return "image/gif";
            case "webp": return "image/webp";
            case "heic": return "image/heic";
            case "bmp": return "image/bmp";
            case "svg": return "image/svg+xml";
            case "txt": case "log": case "list": case "conf": case "ini": return "text/plain";
            case "json": return "application/json";
            case "xml": case "plist": return "text/xml";
            case "html": case "htm": return "text/html";
            case "md": return "text/markdown";
            case "mp4": case "m4v": return "video/mp4";
            case "mov": return "video/quicktime";
            case "mkv": return "video/x-matroska";
            case "mp3": return "audio/mpeg";
            case "m4a": return "audio/mp4";
            case "wav": return "audio/wav";
            case "caf": return "audio/x-caf";
            case "flac": return "audio/flac";
            case "aac": return "audio/aac";
            case "zip": return "application/zip";
            case "deb": return "application/vnd.debian.binary-package";
            case "ipa": case "apk": return "application/vnd.android.package-archive";
            case "gz": case "tgz": return "application/gzip";
            case "tar": return "application/x-tar";
            case "pdf": return "application/pdf";
            case "dylib": case "so": case "bin": return "application/octet-stream";
            default: return "application/octet-stream";
        }
    }

    private File file(Uri uri) throws FileNotFoundException {
        String path = uri.getPath();
        if (path == null || path.isEmpty() || path.contains("..")) throw new FileNotFoundException(String.valueOf(uri));
        File f = new File(path);
        if (!f.isFile()) throw new FileNotFoundException(String.valueOf(uri));
        return f;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        try {
            return type(file(uri));
        } catch (FileNotFoundException e) {
            return "application/octet-stream";
        }
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new SecurityException("read-only: " + uri);
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
        File f;
        try {
            f = file(uri);
        } catch (FileNotFoundException e) {
            return null;
        }
        if (projection == null) projection = new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        List<String> columns = new ArrayList<>();
        List<Object> values = new ArrayList<>();
        for (String col : projection) {
            if (OpenableColumns.DISPLAY_NAME.equals(col)) {
                columns.add(col);
                values.add(f.getName());
            } else if (OpenableColumns.SIZE.equals(col)) {
                columns.add(col);
                values.add(f.length());
            }
        }
        MatrixCursor c = new MatrixCursor(columns.toArray(new String[0]), 1);
        c.addRow(values.toArray());
        return c;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int delete(Uri uri, String selection, String[] args) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] args) {
        throw new UnsupportedOperationException();
    }
}
