// SPDX-License-Identifier: GPL-3.0-or-later

package dev.idroid.panel;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * The Setup Assistant's own state, put back before a boot.
 *
 * <p>A root made by fwprep already carries <code>com.apple.purplebuddy.plist</code> saying the
 * setup has run, so SpringBoard goes to its Home Screen the way it does on iOS 27. On an older
 * system - iOS 18.6.2 is one - that file is the one the setup migrators rewrite: once it is gone
 * or reset, the phone opens Setup, and Setup's activation has no way out here: the device is a
 * vphone with no SEP identity and no baseband, so mobileactivationd has nothing to report and the
 * assistant stops on "this iPhone cannot be activated without an Internet connection" no matter
 * what the network does.
 *
 * <p>So the file is written again for a root that lost it. What is there is kept; this only fills
 * a missing setup state in, and it runs before every boot of a phone's iOS, so an erase that
 * brought Setup back is undone at the next start instead of needing the system installed again.
 */
final class GuestSetup {
    private static final String BUDDY =
            "private/var/mobile/Library/Preferences/com.apple.purplebuddy.plist";

    private GuestSetup() {}

    /** Writes the setup state in when the root has none. Never throws. */
    static void ensure(Device device, File home) {
        if (device == null || !device.ios() || home == null) return;
        File root = new File(home, "root");
        if (!root.isDirectory()) return;
        File buddy = new File(root, BUDDY);
        try {
            if (buddy.isFile() && read(buddy).contains("SetupDone")) return;
            File dir = buddy.getParentFile();
            if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return;
            try (FileOutputStream out = new FileOutputStream(buddy)) {
                out.write(PLIST.getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException | SecurityException ignored) {
            // A root the app cannot write is the one fwprep made: it already has the file.
        }
    }

    private static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.ISO_8859_1);
    }

    /**
     * The same setup state fwprep writes (see tools/fwprep/data.go): SetupDone and its friends in
     * com.apple.purplebuddy, ForceNoBuddy for the mini buddies an update would queue. XML rather
     * than the binary format fwprep uses - CFPreferences reads both, and this one is readable in
     * a text editor on the phone.
     */
    private static final String PLIST = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" "
            + "\"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">\n"
            + "<plist version=\"1.0\">\n"
            + "<dict>\n"
            + "\t<key>SetupDone</key><true/>\n"
            + "\t<key>SetupFinishedAllSteps</key><true/>\n"
            + "\t<key>SetupState</key><string>SetupUsingAssistant</string>\n"
            + "\t<key>SetupVersion</key><integer>11</integer>\n"
            + "\t<key>ForceNoBuddy</key><true/>\n"
            + "\t<key>HSA2UpgradeMiniBuddy3Ran</key><true/>\n"
            + "\t<key>PaymentMiniBuddy4Ran</key><true/>\n"
            + "\t<key>setupMigratorVersion</key><integer>13</integer>\n"
            + "\t<key>Language</key><string>en-US</string>\n"
            + "\t<key>Locale</key><string>en_US</string>\n"
            + "</dict>\n"
            + "</plist>\n";
}
