// SPDX-License-Identifier: GPL-3.0-or-later

package dev.idroid.panel;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * What the files page does to files, on this side of the guest: copying between Android's storage
 * and the tree the kernel boots from, moving, deleting, renaming, packing and unpacking. Written
 * against java.io and java.nio only, so that it can be compiled and run on a computer as it is
 * (the tests in .github/workflows do), and written to never follow a symbolic link out of what it
 * was asked to touch.
 *
 * <p>Nothing here is quiet about failing: an interrupted copy is deleted rather than left half
 * there, and a link that points out of the tree is copied as a link, not as its target.
 */
final class FileOps {
    private FileOps() { }

    /** A file or folder as the page tells it; filled in where each is cheap to ask. */
    static final class Info {
        String name = "";
        String path = "";
        String parent = "";
        String type = "";
        String mode = "";
        String link = "";
        String modified = "";
        long bytes;
        int entries;
        boolean directory;
        boolean readable = true;
        boolean writable;
    }

    /** What one file is, without walking a folder's contents. */
    static Info info(File f) {
        Info info = new Info();
        info.name = f.getName();
        info.path = f.getAbsolutePath();
        info.parent = f.getParent() == null ? "" : f.getParent();
        boolean link = isLink(f);
        info.link = link ? target(f) : "";
        info.directory = !link && f.isDirectory();
        info.bytes = info.directory ? -1 : f.length();
        info.readable = f.canRead();
        info.writable = f.canWrite();
        info.modified = f.lastModified() > 0 ? Long.toString(f.lastModified()) : "";
        info.mode = mode(f);
        if (!link) info.type = kind(f);
        else info.type = "link";
        return info;
    }

    /** A folder's own entries, not its size: the page counts them where it lists them. */
    static int entries(File dir) {
        String[] names = dir.list();
        return names == null ? -1 : names.length;
    }

    /** Everything [f] holds, links not followed: a folder's whole tree, a file's own bytes. */
    static long size(File f) {
        if (isLink(f)) return 0;
        if (!f.isDirectory()) return f.length();
        long total = 0;
        File[] children = f.listFiles();
        if (children != null) for (File child : children) total += size(child);
        return total;
    }

    static boolean isLink(File f) {
        try {
            return Files.isSymbolicLink(f.toPath());
        } catch (RuntimeException e) {
            return false;
        }
    }

    static String target(File f) {
        try {
            return Files.readSymbolicLink(f.toPath()).toString();
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }

    /** rwxr-xr-x where the file system has modes; empty on Android's own storage, which has none. */
    static String mode(File f) {
        try {
            Set<PosixFilePermission> perms = Files.getPosixFilePermissions(f.toPath(), LinkOption.NOFOLLOW_LINKS);
            char[] out = new char[9];
            PosixFilePermission[] order = {
                PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE,
                PosixFilePermission.GROUP_READ, PosixFilePermission.GROUP_WRITE, PosixFilePermission.GROUP_EXECUTE,
                PosixFilePermission.OTHERS_READ, PosixFilePermission.OTHERS_WRITE, PosixFilePermission.OTHERS_EXECUTE,
            };
            char[] letters = {'r', 'w', 'x', 'r', 'w', 'x', 'r', 'w', 'x'};
            for (int i = 0; i < order.length; i++) out[i] = perms.contains(order[i]) ? letters[i] : '-';
            return new String(out);
        } catch (IOException | RuntimeException e) {
            // FAT storage and a few providers have no modes at all.
            return "";
        }
    }

    /** "folder", "image", "text" or the extension in words: what the page says of a file. */
    static String kind(File f) {
        if (f.isDirectory()) return "folder";
        String name = f.getName().toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        String ext = dot < 0 ? "" : name.substring(dot + 1);
        switch (ext) {
            case "png": case "jpg": case "jpeg": case "gif": case "webp": case "heic": case "bmp":
                return "image";
            case "txt": case "md": case "log": case "json": case "xml": case "plist": case "ini": case "conf": case "list":
                return "text";
            case "zip": case "deb": case "ipa": case "ipsw": case "apk": case "jar":
                return "archive";
            case "gz": case "tgz": case "tar": case "xz": case "zst": case "bz2":
                return "archive";
            case "sh": case "dylib": case "so": case "bin": case "plistxml":
                return "binary";
            case "mp4": case "mov": case "m4v": case "avi": case "mkv":
                return "video";
            case "mp3": case "m4a": case "wav": case "caf": case "aac": case "flac":
                return "audio";
            default:
                return ext.isEmpty() ? "file" : ext;
        }
    }

    /** A name in [dir] that is not taken yet: {@code name}, then {@code name-2}, {@code name-3}… */
    static File unique(File dir, String name) {
        File once = new File(dir, name);
        if (!once.exists() && !isLink(once)) return once;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 2; i < 1000; i++) {
            File next = new File(dir, base + "-" + i + ext);
            if (!next.exists() && !isLink(next)) return next;
        }
        return new File(dir, base + "-" + System.currentTimeMillis() + ext);
    }

    // ---- copying, moving, deleting ----

    /**
     * Copies [from] to [to], which must not exist: a link as a link, a folder with its contents,
     * a file's bytes and its time. A copy that fails part way is removed, so that a full disk
     * leaves nothing that looks like a whole file.
     */
    static void copy(File from, File to) throws IOException {
        if (!from.exists() && !isLink(from)) throw new IOException("there is no " + from.getName());
        if (to.exists() || isLink(to)) throw new IOException(to.getName() + " is there already");
        File parent = to.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("cannot make " + parent);
        try {
            copyInto(from, to);
        } catch (IOException e) {
            deleteQuietly(to);
            throw e;
        }
    }

    private static void copyInto(File from, File to) throws IOException {
        if (isLink(from)) {
            link(from, to);
            return;
        }
        if (from.isDirectory()) {
            if (!to.mkdirs() && !to.isDirectory()) throw new IOException("cannot make " + to.getName());
            File[] children = from.listFiles();
            if (children == null) throw new IOException("cannot read " + from.getName());
            for (File child : children) copyInto(child, new File(to, child.getName()));
            to.setLastModified(from.lastModified());
            return;
        }
        copyBytes(from, to);
    }

    /** A symbolic link to what [from] points at, so that copying a tree does not follow it out. */
    private static void link(File from, File to) throws IOException {
        String target = target(from);
        if (target.isEmpty()) throw new IOException("cannot read the link " + from.getName());
        Files.createSymbolicLink(to.toPath(), new File(target).toPath());
    }

    private static void copyBytes(File from, File to) throws IOException {
        try (InputStream in = new BufferedInputStream(new FileInputStream(from), 65536);
             OutputStream out = new BufferedOutputStream(new FileOutputStream(to), 65536)) {
            byte[] buffer = new byte[65536];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
        }
        to.setLastModified(from.lastModified());
    }

    /** Moves [from] to [to]: a rename where the two are on one file system, a copy then a delete elsewhere. */
    static void move(File from, File to) throws IOException {
        if (isLink(from)) {
            copy(from, to);
            delete(from);
            return;
        }
        if (from.renameTo(to)) return;
        copy(from, to);
        delete(from);
    }

    /**
     * Removes [f] and what it holds. A symbolic link is removed as a link: what it points at, in
     * or out of the tree, is left alone.
     */
    static void delete(File f) throws IOException {
        if (!isLink(f) && f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) for (File child : children) delete(child);
        }
        if (!f.delete() && (f.exists() || isLink(f))) throw new IOException("cannot remove " + f.getName());
    }

    private static void deleteQuietly(File f) {
        try {
            delete(f);
        } catch (IOException ignored) {
            // The copy already failed: what is left of it is the first thing to report.
        }
    }

    /** [f] under the name [name] in the same folder, kept as what it was (a file, a folder, a link). */
    static File rename(File f, String name) throws IOException {
        String clean = name.trim();
        if (clean.isEmpty() || clean.contains("/") || clean.contains("\0")) throw new IOException("bad name");
        File to = new File(f.getParentFile(), clean);
        if (to.exists() || isLink(to)) throw new IOException(clean + " is there already");
        if (isLink(f)) {
            link(f, to);
            delete(f);
            return to;
        }
        if (isLink(f.getParentFile())) throw new IOException("cannot rename here");
        if (!f.renameTo(to)) {
            copy(f, to);
            delete(f);
        }
        return to;
    }

    // ---- packing and unpacking ----

    /** What of a name says it is an archive this can unpack. */
    static boolean archive(File f) {
        String name = f.getName().toLowerCase(Locale.ROOT);
        return !f.isDirectory() && (name.endsWith(".zip") || name.endsWith(".tar")
                || name.endsWith(".tar.gz") || name.endsWith(".tgz"));
    }

    /** Where an archive unpacks: {@code thing.zip} to {@code thing}, made unique if that is taken. */
    static File unpacked(File archive) {
        String name = archive.getName();
        String lower = name.toLowerCase(Locale.ROOT);
        int strip = lower.endsWith(".tar.gz") ? 7 : 4;  // .tar.gz, .tgz, .tar, .zip
        String base = name.substring(0, Math.max(name.length() - strip, 0));
        return unique(archive.getParentFile(), base.isEmpty() ? "unpacked" : base);
    }

    /** Packs [source] into [target] and returns how many entries it holds. Links are not followed. */
    static int pack(File source, File target) throws IOException {
        int count = 0;
        try (ZipOutputStream out = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(target), 65536))) {
            File root = source.isDirectory() ? source : source.getParentFile();
            count = add(source, root, out);
        } catch (IOException e) {
            deleteQuietly(target);
            throw e;
        }
        return count;
    }

    private static int add(File f, File root, ZipOutputStream out) throws IOException {
        String name = relative(root, f);
        if (isLink(f)) return 0;
        if (f.isDirectory()) {
            if (!name.isEmpty()) out.putNextEntry(new ZipEntry(name + "/"));
            if (!name.isEmpty()) out.closeEntry();
            int count = name.isEmpty() ? 0 : 1;
            File[] children = f.listFiles();
            if (children != null) for (File child : children) count += add(child, root, out);
            return count;
        }
        out.putNextEntry(new ZipEntry(name));
        try (InputStream in = new BufferedInputStream(new FileInputStream(f), 65536)) {
            byte[] buffer = new byte[65536];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
        }
        out.closeEntry();
        return 1;
    }

    private static String relative(File root, File f) {
        String base = root.getAbsolutePath();
        String path = f.getAbsolutePath();
        if (path.equals(base)) return "";
        return path.startsWith(base + File.separator) ? path.substring(base.length() + 1) : f.getName();
    }

    /**
     * Unpacks [archive] into [dir], which is made: zip, tar and tar.gz. An entry that would land
     * outside [dir] is refused rather than written, so an archive made to escape its folder cannot.
     */
    static int unpack(File archive, File dir) throws IOException {
        String name = archive.getName().toLowerCase(Locale.ROOT);
        if (name.endsWith(".zip")) return unzip(archive, dir);
        if (name.endsWith(".tar.gz") || name.endsWith(".tgz")) {
            try (InputStream in = new GZIPInputStream(new BufferedInputStream(new FileInputStream(archive), 65536))) {
                return untar(in, dir);
            }
        }
        try (InputStream in = new BufferedInputStream(new FileInputStream(archive), 65536)) {
            return untar(in, dir);
        }
    }

    private static int unzip(File archive, File dir) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot make " + dir.getName());
        String base = dir.getCanonicalPath();
        int count = 0;
        try (ZipFile zip = new ZipFile(archive)) {
            java.util.Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                File target = inside(base, entry.getName());
                if (target == null) throw new IOException("entry outside the folder: " + entry.getName());
                if (entry.isDirectory()) {
                    if (!target.isDirectory() && !target.mkdirs()) throw new IOException("cannot make " + target.getName());
                    continue;
                }
                File parent = target.getParentFile();
                if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("cannot make " + parent);
                try (InputStream in = zip.getInputStream(entry);
                     OutputStream out = new BufferedOutputStream(new FileOutputStream(target), 65536)) {
                    byte[] buffer = new byte[65536];
                    for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
                }
                count++;
            }
        }
        return count;
    }

    /** Where [name] of an archive lands, or null where it would land outside [base]. */
    private static File inside(String base, String name) {
        if (name == null || name.indexOf('\0') >= 0) return null;
        String clean = name;
        while (clean.startsWith("./")) clean = clean.substring(2);
        while (clean.startsWith("/")) clean = clean.substring(1);
        if (clean.isEmpty()) return new File(base);
        File target = new File(base, clean);
        try {
            String path = target.getCanonicalPath();
            return path.equals(base) || path.startsWith(base + File.separator) ? target : null;
        } catch (IOException e) {
            return null;
        }
    }

    private static int untar(InputStream in, File dir) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot make " + dir.getName());
        String base = dir.getCanonicalPath();
        int count = 0;
        byte[] block = new byte[512];
        String longName = null;
        while (true) {
            int got = readFully(in, block);
            if (got < 512) break;
            if (zero(block)) break;
            String name = longName != null ? longName : tarName(block);
            longName = null;
            long size = octal(block, 124, 12);
            int type = block[156] & 0xff;
            if (size < 0) break;
            long padded = size + ((512 - size % 512) % 512);
            if (type == 'L') {  // GNU's name for the entry that follows
                byte[] text = new byte[(int) Math.min(size, 4096)];
                if (readFully(in, text) < text.length) break;
                int end = 0;
                while (end < text.length && text[end] != 0) end++;
                longName = new String(text, 0, end, StandardCharsets.UTF_8);
                skip(in, padded - text.length);
                continue;
            }
            if (type == 'x' || type == 'g' || type == 'K') {  // pax headers: not needed for what this unpacks
                skip(in, padded);
                continue;
            }
            if (type == '5') {
                File target = inside(base, name);
                if (target == null) throw new IOException("entry outside the folder: " + name);
                if (!target.isDirectory() && !target.mkdirs()) throw new IOException("cannot make " + target.getName());
                skip(in, padded);
                continue;
            }
            if (type == '0' || type == 0 || type == '7') {
                File target = inside(base, name);
                if (target == null) throw new IOException("entry outside the folder: " + name);
                File parent = target.getParentFile();
                if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("cannot make " + parent);
                try (OutputStream out = new BufferedOutputStream(new FileOutputStream(target), 65536)) {
                    copy(in, out, size);
                }
                skip(in, padded - size);
                count++;
                continue;
            }
            skip(in, padded);  // links and the rest: the archive's own business, not this page's
        }
        return count;
    }

    private static void copy(InputStream in, OutputStream out, long count) throws IOException {
        byte[] buffer = new byte[65536];
        long left = count;
        while (left > 0) {
            int want = (int) Math.min(buffer.length, left);
            int n = in.read(buffer, 0, want);
            if (n <= 0) break;
            out.write(buffer, 0, n);
            left -= n;
        }
    }

    private static String tarName(byte[] block) {
        String name = new String(block, 0, 100, StandardCharsets.UTF_8);
        int end = name.indexOf('\0');
        name = (end < 0 ? name : name.substring(0, end));
        if (!new String(block, 257, 5, StandardCharsets.US_ASCII).equals("ustar")) return name;
        String prefix = new String(block, 345, 155, StandardCharsets.UTF_8);
        int cut = prefix.indexOf('\0');
        prefix = (cut < 0 ? prefix : prefix.substring(0, cut));
        return prefix.isEmpty() ? name : prefix + "/" + name;
    }

    private static long octal(byte[] block, int offset, int length) {
        long value = 0;
        boolean some = false;
        for (int i = offset; i < offset + length && i < block.length; i++) {
            int c = block[i] & 0xff;
            if (c == ' ' || c == 0) {
                if (some) break;
                continue;
            }
            if (c < '0' || c > '7') return -1;
            value = value * 8 + (c - '0');
            some = true;
        }
        return some ? value : 0;
    }

    private static boolean zero(byte[] block) {
        for (byte b : block) if (b != 0) return false;
        return true;
    }

    private static int readFully(InputStream in, byte[] into) throws IOException {
        int n = 0;
        while (n < into.length) {
            int i = in.read(into, n, into.length - n);
            if (i <= 0) break;
            n += i;
        }
        return n;
    }

    private static void skip(InputStream in, long count) throws IOException {
        long left = count;
        while (left > 0) {
            long skipped = in.skip(left);
            if (skipped <= 0) {
                if (in.read() < 0) return;
                skipped = 1;
            }
            left -= skipped;
        }
    }

    /** The files of [dir], folders first and each by name, links as what they are; null when unreadable. */
    static List<File> list(File dir) {
        File[] entries = dir.listFiles();
        if (entries == null) return null;
        List<File> files = new ArrayList<>(Arrays.asList(entries));
        Collections.sort(files, (a, b) -> {
            boolean ad = !FileOps.isLink(a) && a.isDirectory();
            boolean bd = !FileOps.isLink(b) && b.isDirectory();
            if (ad != bd) return ad ? -1 : 1;
            return a.getName().compareToIgnoreCase(b.getName());
        });
        return files;
    }

    /** Kept for the page: the same file, told with everything that takes a walk to ask. */
    static Info full(File f) {
        Info info = info(f);
        if (info.directory) {
            info.entries = entries(f);
            info.bytes = size(f);
        }
        return info;
    }

    static void ensureDir(File dir) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot make " + dir.getName());
    }

    /** A file that a preview can show, or null where the type is not one this shows. */
    static boolean previewable(File f) {
        String kind = kind(f);
        return kind.equals("image") || kind.equals("text");
    }

    /** The file's bytes, bounded: a preview of a huge log reads what it shows and no more. */
    static byte[] head(File f, int limit) throws IOException {
        byte[] out = new byte[(int) Math.min(Math.max(f.length(), 0), limit)];
        try (InputStream in = new BufferedInputStream(new FileInputStream(f), 65536)) {
            int n = 0;
            while (n < out.length) {
                int i = in.read(out, n, out.length - n);
                if (i <= 0) break;
                n += i;
            }
            return n == out.length ? out : Arrays.copyOf(out, n);
        }
    }
}
