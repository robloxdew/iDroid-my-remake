// SPDX-License-Identifier: GPL-3.0-or-later

package dev.idroid.panel;

import android.content.Context;
import android.os.Build;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * EXPERIMENTAL, off unless asked for in Settings: what a MediaTek Dimensity 700 (MT6833, two
 * Cortex-A76 and six A55, Mali-G57 MC2) does better when the guest is kept on the big cores and
 * the host helpers on the little ones.
 *
 * <p>Two A76 at 2.2 GHz against six A55 at 2.0 GHz: the scheduler happily puts a guest thread on
 * a little core while a big one idles, and a single iOS thread that lands there loses a third of
 * its speed. Pinning ikernel - and so every thread of it, which inherits the affinity - to the
 * A76 pair keeps the CPU-bound side where the clock is, while the display host, the video
 * decoder and the audio links, which are throughput work with slack, stay on the A55s and leave
 * the big cores to the guest.
 *
 * <p>The mechanism is the upstream one for a device that needs a pin: {@code /system/bin/taskset}
 * in front of the command, exactly as {@link Pin} does for the Exynos 990 (#1961). Nothing here
 * touches the kernel or the scheduler, so the mask is computed from /proc/cpuinfo and the SoC the
 * build reports, and only a device that is an MT6833 with an A76/A55 pair is offered the switch.
 * Everything else - every other SoC, an A76-only or A55-only listing, a phone without taskset -
 * reads as unsupported and the app is left as it was.
 */
final class Cores {
    /** Off by default: this is an experiment with the scheduler, not a setting for everyone. */
    static final String PREF = "cores-dimensity700";

    private static final String TASKSET = "/system/bin/taskset";
    private static final String PREFS = "panel";

    /** MIDR part numbers: Cortex-A76 and Cortex-A55, from util-linux's lscpu-arm.c. */
    private static final long A76 = 0xd0b;
    private static final long A55 = 0xd05;

    private static volatile Context app;
    private static volatile String[] masks;  // big, little; null until computed or where unsupported

    private Cores() { }

    /** Kept for the preference and the SoC: the application context, from IdroidApp. */
    static void bind(Context c) {
        app = c.getApplicationContext();
    }

    /** Whether the user turned the experiment on. */
    static boolean enabled() {
        Context c = app;
        return c != null && c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(PREF, false);
    }

    /** Whether this device can be offered the switch: an MT6833 with both cores, and taskset. */
    static boolean supported() {
        return masks() != null && new File(TASKSET).exists();
    }

    /** The SoC as the build reports it, for the page to say what it found. */
    static String soc() {
        String soc = Build.HARDWARE == null ? "" : Build.HARDWARE;
        if (Build.VERSION.SDK_INT >= 31 && Build.SOC_MODEL != null && !Build.SOC_MODEL.isEmpty()) soc = Build.SOC_MODEL;
        return soc;
    }

    /** The guest's command, on the big cores where the experiment is on and this device can. */
    static List<String> guest(List<String> cmd) {
        String[] m = masks();
        return pin(cmd, m != null && enabled() ? m[0] : null);
    }

    /** A host helper's command, on the little cores where the experiment is on and this device can. */
    static List<String> hosts(List<String> cmd) {
        String[] m = masks();
        return pin(cmd, m != null && enabled() ? m[1] : null);
    }

    /**
     * Prepends taskset with {@code mask} to a command, or - where a pin is already there, as
     * {@link Pin} leaves on an Exynos 990 - replaces its mask, so the two never argue.
     */
    private static List<String> pin(List<String> cmd, String mask) {
        if (mask == null || mask.isEmpty()) return cmd;
        int at = cmd.indexOf(TASKSET);
        if (at >= 0 && at + 1 < cmd.size()) {
            cmd.set(at + 1, mask);
            return cmd;
        }
        cmd.add(0, mask);
        cmd.add(0, TASKSET);
        return cmd;
    }

    /**
     * The masks for this device: the cores whose part is an A76, and the rest. Null where the
     * device is not an MT6833, where either cluster is missing from /proc/cpuinfo (a core offline
     * at the time leaves no block), or where every core reads the same.
     */
    private static String[] masks() {
        String[] known = masks;
        if (known != null) return known;
        if (!isDimensity700()) return null;
        Map<Integer, Long> parts = parts();
        if (parts.isEmpty()) return null;
        long big = 0;
        long little = 0;
        for (Map.Entry<Integer, Long> e : parts.entrySet()) {
            int cpu = e.getKey();
            if (cpu < 0 || cpu > 63) continue;  // one word of mask
            if (e.getValue() == A76) big |= 1L << cpu;
            else if (e.getValue() == A55) little |= 1L << cpu;
            else return null;  // an unfamiliar core: this is not the SoC this was written for
        }
        if (big == 0 || little == 0) return null;
        String[] made = {Long.toHexString(big), Long.toHexString(little)};
        masks = made;
        return made;
    }

    private static boolean isDimensity700() {
        String soc = soc().toLowerCase(Locale.ROOT);
        String hardware = Build.HARDWARE == null ? "" : Build.HARDWARE.toLowerCase(Locale.ROOT);
        String board = Build.BOARD == null ? "" : Build.BOARD.toLowerCase(Locale.ROOT);
        boolean mt6833 = soc.contains("mt6833") || hardware.contains("mt6833") || board.contains("mt6833")
                || soc.contains("dimensity 700") || soc.contains("mt6833v");
        if (!mt6833) return false;
        // And the cores itself, so a board string that names the wrong SoC does not decide it.
        Map<Integer, Long> parts = parts();
        boolean a76 = false;
        boolean a55 = false;
        for (long part : parts.values()) {
            if (part == A76) a76 = true;
            if (part == A55) a55 = true;
        }
        return a76 && a55;
    }

    /** Each online core's MIDR part, by its number, from /proc/cpuinfo. */
    private static Map<Integer, Long> parts() {
        Map<Integer, Long> parts = new HashMap<>();
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/cpuinfo"))) {
            int cpu = -1;
            long implementer = -1;
            String line;
            while ((line = r.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("processor")) {
                    cpu = trimmed.startsWith("processor") ? (int) hexOrDec(trimmed) : -1;
                    implementer = -1;
                } else if (trimmed.startsWith("CPU implementer")) {
                    implementer = hexOrDec(trimmed);
                } else if (trimmed.startsWith("CPU part") && implementer == 0x41 && cpu >= 0) {
                    // ARM's own parts only: a vendor core (Kryo, Mongoose) is not this SoC.
                    parts.put(cpu, hexOrDec(trimmed));
                }
            }
        } catch (IOException e) {
            return new HashMap<>();
        }
        return parts;
    }

    /** The number after the colon of a /proc line, decimal for "processor", hex for "CPU part". */
    private static long hexOrDec(String line) {
        int colon = line.indexOf(':');
        if (colon < 0) return -1;
        String value = line.substring(colon + 1).trim();
        if (value.startsWith("0x") || value.startsWith("0X")) {
            try {
                return Long.parseLong(value.substring(2), 16);
            } catch (NumberFormatException e) {
                return -1;
            }
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** The masks as the page says them, for the row's own text: "6-7 上，0-5 上" or empty. */
    static String describe() {
        String[] m = masks();
        if (m == null) return "";
        long big = Long.parseLong(m[0], 16);
        long little = Long.parseLong(m[1], 16);
        return "A76 " + numbers(big) + " / A55 " + numbers(little);
    }

    private static String numbers(long mask) {
        List<String> parts = new ArrayList<>();
        for (int i = 0; i < 64; i++) if ((mask & (1L << i)) != 0) parts.add(String.valueOf(i));
        return String.join(",", parts);
    }
}
