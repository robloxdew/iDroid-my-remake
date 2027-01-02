// SPDX-License-Identifier: GPL-3.0-or-later

package dev.idroid.panel;

import io.airlift.compress.zstd.ZstdInputStream;
import org.tukaani.xz.XZInputStream;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * What a {@code .deb} says about itself, read here rather than in the guest: a package file is an
 * {@code ar} archive whose {@code control.tar.*} member holds the control file, so the host can
 * name the package, its version and architecture, and list the packages it depends on - without a
 * shell in the guest and without it being up.
 *
 * <p>Read only: nothing of the guest is touched, so a package for another architecture costs an
 * ignored row rather than an installation. A file that is not a deb, or whose control member is
 * compressed in a way this does not read, says so in {@link Info#error} instead of throwing: the
 * file itself is still worth copying into the guest.
 */
final class GuestDeb {
    /** Enough for any control member: they hold one file of a few kilobytes. */
    private static final int CONTROL_LIMIT = 4 * 1024 * 1024;
    private static final int AR_HEADER = 60;
    private static final int TAR_BLOCK = 512;
    /** How much of dpkg's status file is read: a phone's few hundred packages are well inside it. */
    private static final int STATUS_LIMIT = 8 * 1024 * 1024;

    private GuestDeb() { }

    /** What one package file says of itself; [error] where it could not be read, nothing else set. */
    static final class Info {
        String name = "";
        long bytes;
        String packageName = "";
        String version = "";
        String architecture = "";
        String section = "";
        String maintainer = "";
        String summary = "";
        String depends = "";
        String compression = "";
        String error;
        /** One entry a dependency, each with the alternatives that satisfy it ({@code a | b}). */
        List<List<String>> wants = Collections.emptyList();

        /** Whether the guest this app runs can install it: the arm64 packages of a rootless tree. */
        boolean fits() {
            String arch = architecture.toLowerCase(Locale.ROOT);
            return arch.equals("iphoneos-arm64") || arch.equals("iphoneos-arm64e") || arch.equals("darwin-arm64");
        }
    }

    /** The file as it is on the host, and what of it could be read. */
    static Info read(File f) {
        Info info = new Info();
        info.name = f.getName();
        info.bytes = f.length();
        try (InputStream raw = new BufferedInputStream(new FileInputStream(f), 65536)) {
            read(raw, info);
        } catch (IOException e) {
            info.error = e.getMessage();
        } catch (LinkageError e) {
            // 解压的库不在包里：文件仍可投递，只是这里读不出控制信息。
            info.error = "no decompressor";
        }
        return info;
    }

    private static void read(InputStream raw, Info info) throws IOException {
        DataInputStream in = new DataInputStream(raw);
        byte[] magic = new byte[8];
        if (readFully(in, magic) < 8 || !new String(magic, StandardCharsets.US_ASCII).startsWith("!<arch>"))
            throw new IOException("not a deb");
        byte[] header = new byte[AR_HEADER];
        while (readFully(in, header) == AR_HEADER) {
            String name = new String(header, 0, 16, StandardCharsets.US_ASCII).trim();
            // ar writes its sizes in decimal, tar in octal.
            long size = decimal(header, 48, 10);
            if (size < 0) throw new IOException("bad deb header");
            String member = name.endsWith("/") ? name.substring(0, name.length() - 1) : name;
            if (member.startsWith("control.tar")) {
                if (size > CONTROL_LIMIT) throw new IOException("control too large");
                byte[] data = new byte[(int) size];
                if (readFully(in, data) < data.length) throw new IOException("truncated deb");
                info.compression = suffix(member);
                fields(control(data, member), info);
                return;
            }
            if (size > 0) skip(in, size);
            if ((size & 1) == 1) skip(in, 1);
        }
        throw new IOException("no control in deb");
    }

    /** The control file's text, out of the decompressed tar of the control member. */
    private static String control(byte[] archive, String member) throws IOException {
        try (InputStream tar = decompressed(archive, member)) {
            byte[] block = new byte[TAR_BLOCK];
            while (readFully(tar, block) == TAR_BLOCK) {
                if (zero(block)) break;
                String name = name(block);
                long size = octal(block, 124, 12);
                int type = block[156] & 0xff;
                boolean file = type == 0 || type == '0' || type == '7';
                if (size < 0 || size > CONTROL_LIMIT) break;
                if (file && (name.equals("control") || name.equals("./control"))) {
                    byte[] text = new byte[(int) size];
                    if (readFully(tar, text) < text.length) throw new IOException("truncated control");
                    return new String(text, StandardCharsets.UTF_8);
                }
                skip(tar, size + ((TAR_BLOCK - size % TAR_BLOCK) % TAR_BLOCK));
            }
        }
        throw new IOException("no control file");
    }

    /**
     * The control member's tar, decompressed by what its name says: gzip is what most packages
     * use, xz and zstd the rest, and none at all in the rarely seen case.
     */
    private static InputStream decompressed(byte[] data, String member) throws IOException {
        ByteArrayInputStream bytes = new ByteArrayInputStream(data);
        if (member.endsWith(".gz")) return new GZIPInputStream(bytes);
        if (member.endsWith(".xz") || member.endsWith(".lzma")) return new XZInputStream(bytes);
        if (member.endsWith(".zst")) return new ZstdInputStream(bytes);
        if (member.endsWith(".tar")) return bytes;
        throw new IOException("unknown compression");
    }

    private static void fields(String text, Info info) {
        Map<String, String> map = parse(text);
        info.packageName = value(map, "Package");
        info.version = value(map, "Version");
        info.architecture = value(map, "Architecture");
        info.section = value(map, "Section");
        info.maintainer = value(map, "Maintainer").isEmpty() ? value(map, "Author") : value(map, "Maintainer");
        info.depends = value(map, "Depends");
        info.wants = groups(info.depends);
        String first = value(map, "Description");
        if (first.isEmpty()) first = value(map, "Name");
        info.summary = first.split("\n", 2)[0];
    }

    /** The control file as fields, in the order they are written; a line that starts with a space continues one. */
    private static Map<String, String> parse(String text) {
        Map<String, String> out = new LinkedHashMap<>();
        String key = null;
        StringBuilder body = null;
        for (String line : text.split("\n", -1)) {
            if (key != null && (line.startsWith(" ") || line.startsWith("\t"))) {
                body.append('\n').append(line.substring(1));
                continue;
            }
            if (key != null) {
                out.put(key, body.toString().trim());
                key = null;
            }
            int colon = line.indexOf(':');
            if (colon <= 0) continue;
            key = line.substring(0, colon).trim();
            body = new StringBuilder(line.substring(colon + 1).trim());
        }
        if (key != null) out.put(key, body.toString().trim());
        return out;
    }

    private static String value(Map<String, String> fields, String key) {
        String v = fields.get(key);
        return v == null ? "" : v;
    }

    /**
     * What [depends] asks for, one list a dependency and the names in it alternatives of each
     * other: {@code mobilesubstrate | substitute, preferenceloader (>= 1.0)} is two entries, the
     * first of which either package satisfies. Version bounds and {@code :any} are dropped - what
     * is asked is whether the package is there at all.
     */
    static List<List<String>> groups(String depends) {
        List<List<String>> out = new ArrayList<>();
        if (depends == null || depends.trim().isEmpty()) return out;
        for (String group : depends.split(",")) {
            List<String> alternatives = new ArrayList<>();
            for (String one : group.split("\\|")) {
                String name = one.trim();
                int bound = name.indexOf('(');
                if (bound > 0) name = name.substring(0, bound).trim();
                int any = name.indexOf(':');
                if (any > 0) name = name.substring(0, any).trim();
                if (!name.isEmpty()) alternatives.add(name);
            }
            if (!alternatives.isEmpty()) out.add(alternatives);
        }
        return out;
    }

    /**
     * What dpkg has installed in the guest, by name and version, read from its own status file in
     * the bootstrap's tree; empty where no bootstrap is there.
     */
    static Map<String, String> installed(File root) {
        Map<String, String> out = new HashMap<>();
        File jb = GuestSources.jbroot(root);
        if (jb == null) return out;
        File status = new File(jb, "var/lib/dpkg/status");
        if (!status.isFile() || status.length() > STATUS_LIMIT) return out;
        byte[] data;
        try (InputStream in = new BufferedInputStream(new FileInputStream(status), 65536)) {
            data = readBounded(in, STATUS_LIMIT);
        } catch (IOException e) {
            return out;
        }
        String text = new String(data, StandardCharsets.UTF_8);
        for (String stanza : text.split("\n\n")) {
            Map<String, String> fields = parse(stanza);
            String name = value(fields, "Package");
            String state = value(fields, "Status");
            if (name.isEmpty()) continue;
            if (!state.isEmpty() && !state.endsWith("installed")) continue;
            out.put(name, value(fields, "Version"));
        }
        return out;
    }

    // ---- the bits of ar and tar that are needed ----

    /** Octal in [block] from [offset] for [length] characters, as ar and tar write sizes; -1 when it is not. */
    private static long octal(byte[] block, int offset, int length) {
        long value = 0;
        boolean some = false;
        for (int i = offset; i < offset + length && i < block.length; i++) {
            int c = block[i] & 0xff;
            // Old tar ends a number with a NUL and pads with spaces; both end it.
            if (c == ' ' || c == 0) {
                if (some) break;
                continue;
            }
            if (c < '0' || c > '7') return -1;
            value = value * 8 + (c - '0');
            some = true;
        }
        return some ? value : -1;
    }

    /** Decimal in [block] from [offset] for [length] characters, as ar writes sizes; -1 when it is not. */
    private static long decimal(byte[] block, int offset, int length) {
        long value = 0;
        boolean some = false;
        for (int i = offset; i < offset + length && i < block.length; i++) {
            int c = block[i] & 0xff;
            if (c == ' ' || c == 0) {
                if (some) break;
                continue;
            }
            if (c < '0' || c > '9') return -1;
            value = value * 10 + (c - '0');
            some = true;
        }
        return some ? value : -1;
    }

    private static String name(byte[] block) {
        String name = new String(block, 0, 100, StandardCharsets.UTF_8);
        int end = name.indexOf('\0');
        name = (end < 0 ? name : name.substring(0, end)).trim();
        // ustar keeps the longer part of a name in a prefix of its own.
        if (!new String(block, 257, 5, StandardCharsets.US_ASCII).equals("ustar")) return name;
        String prefix = new String(block, 345, 155, StandardCharsets.UTF_8);
        int cut = prefix.indexOf('\0');
        prefix = (cut < 0 ? prefix : prefix.substring(0, cut)).trim();
        return prefix.isEmpty() ? name : prefix + "/" + name;
    }

    private static boolean zero(byte[] block) {
        for (byte b : block) if (b != 0) return false;
        return true;
    }

    /** The suffix a member's name ends in: {@code .xz} of {@code control.tar.xz}. */
    private static String suffix(String member) {
        int dot = member.lastIndexOf('.');
        return dot < 0 ? "" : member.substring(dot);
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

    private static byte[] readBounded(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[65536];
        int n;
        while (out.size() < limit && (n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toByteArray();
    }
}
