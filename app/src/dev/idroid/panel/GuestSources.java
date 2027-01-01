// SPDX-License-Identifier: GPL-3.0-or-later

package dev.idroid.panel;

import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * The package repositories this fork's package manager uses by default, written into the guest's
 * apt configuration by the host: the bootstrap and Irisin are installed as they come, with the
 * default Procursus sources only, and the rows a user needs next (OwnGoal, iauth, ElleKit,
 * Chariz, Havoc, and the rest) would otherwise have to be typed in Irisin, one URL at a time, on
 * a phone keyboard.
 *
 * <p>Written as a file of apt's own, in {@code etc/apt/sources.list.d}, so that it survives an
 * upgrade of the bootstrap (which owns {@code etc/apt/sources.list} and replaces it), can be read
 * and changed by whoever opens the guest's terminal, and is exactly what the standalone
 * {@code com.robloxdew.idroid-sources} package writes - one list, whether it arrives with the app
 * or as a deb. All of them are flat, unsigned repositories, hence {@code trusted=yes}.
 *
 * <p>The guest's tree is a directory on Android storage ({@code Kernel.home(c)/root}), so this
 * runs on the host, without the daemon and without the guest being up.
 */
final class GuestSources {
    private static final String TAG = "iDroid";

    /** Where the file goes, inside the guest. */
    static final String PATH = "etc/apt/sources.list.d/idroid-extra.list";

    /** The repositories, in the order Irisin lists them. A flat archive with Packages at its root. */
    static final String[] REPOS = {
        "https://apt.owngoal.dev/",
        "https://iauth.cc/",
        "https://ellekit.space/",
        "https://repo.chariz.com/",
        "https://havoc.app/",
        "https://repo.co.kr/",
        "https://ios.jjolano.me/",
        "https://repo.twickd.com/",
        "https://repo.dynastic.co/",
    };

    private GuestSources() { }

    /** What the file holds: the comment says who wrote it, then one line a repository. */
    static String content() {
        StringBuilder out = new StringBuilder("# Written by iDroid 个人修改版 (robloxdew/iDroid-my-remake).\n");
        out.append("# Irisin reads this as its default sources. Edit or delete it freely; iDroid writes\n");
        out.append("# it back only when 设置 - 包管理 - 软件源 asks it to.\n");
        for (String repo : REPOS) out.append("deb [trusted=yes] ").append(repo).append(" ./\n");
        return out.toString();
    }

    /**
     * The rootless bootstrap's root in the guest's tree, or null when no bootstrap is installed
     * there. Both layouts are looked for: rootless under {@code private/var/jb}, RootHide under
     * the container the bootstrap names after itself.
     */
    static File jbroot(File root) {
        File rootless = new File(root, "private/var/jb");
        if (new File(rootless, "etc/apt").isDirectory()) return rootless;
        File containers = new File(root, "private/var/containers/Bundle/Application");
        File[] apps = containers.listFiles();
        if (apps == null) return null;
        for (File app : apps) {
            if (!app.getName().startsWith(".jbroot-")) continue;
            if (new File(app, "etc/apt").isDirectory()) return app;
        }
        return null;
    }

    /** The file in the guest's tree, whether or not it is there yet. */
    static File file(File root) {
        File jb = jbroot(root);
        return jb == null ? new File(root, "private/var/jb/" + PATH) : new File(jb, PATH);
    }

    /** Whether the guest has the list already, and with these repositories. */
    static boolean current(File root) {
        File f = file(root);
        if (!f.isFile()) return false;
        try {
            return content().equals(new String(PackageBootstrap.readAll(f), StandardCharsets.UTF_8));
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Writes the list into an installed bootstrap. Returns whether it had to write: false when no
     * bootstrap is there to write into, or when the file already says this.
     */
    static boolean ensure(File root) {
        File jb = jbroot(root);
        if (jb == null) return false;
        File f = new File(jb, PATH);
        if (current(root)) return false;
        File dir = f.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
            Log.w(TAG, "Cannot make " + dir);
            return false;
        }
        byte[] bytes = content().getBytes(StandardCharsets.UTF_8);
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(bytes);
            out.flush();
        } catch (IOException e) {
            Log.w(TAG, "Cannot write " + f, e);
            return false;
        }
        try {
            PackageBootstrap.setPosixMode(f, 0644, false);
        } catch (IOException e) {
            // The file is written; apt reads it either way, and a mode that did not take is logged.
            Log.w(TAG, "Cannot set the mode of " + f, e);
        }
        Log.i(TAG, "Wrote " + REPOS.length + " package sources to " + f);
        return true;
    }

    /** The rows shown on the settings page: what the guest has now, in the words of its own file. */
    static String summary(File root) {
        if (jbroot(root) == null) return null;
        return current(root) ? Integer.toString(REPOS.length) : null;
    }
}
