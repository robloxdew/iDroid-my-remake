// SPDX-License-Identifier: GPL-3.0-or-later

package dev.idroid.panel;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * How long this phone's starts of iOS have taken, kept across boots so that the panel's percentage
 * is this device's own clock rather than a guess: each finished start writes its four steps down,
 * and the next one is measured against their middle value.
 *
 * <p>The record is small on purpose - the last {@link #KEEP} starts, one line each - because it is
 * only ever read as an average: a boot that grew slower for a reason (a new release, a cold cache)
 * becomes the middle value once enough of them agree, and the panel starts to match it.
 */
final class BootTimes {
    static final String PREFS = "boot-times", RECENT = "recent";
    /** How many finished starts the middle value is taken from. */
    static final int KEEP = 8;

    private BootTimes() {}

    /** What a finished start took, in milliseconds; -1 where a step was never seen. */
    static final class Record {
        final long kernel, panel, springboard, home, total;

        Record(long kernel, long panel, long springboard, long home, long total) {
            this.kernel = kernel;
            this.panel = panel;
            this.springboard = springboard;
            this.home = home;
            this.total = total;
        }

        boolean whole() {
            return kernel >= 0 && panel >= 0 && springboard >= 0 && home >= 0 && total > 0
                    && total <= 30 * 60_000L;
        }

        @Override
        public String toString() {
            return kernel + "," + panel + "," + springboard + "," + home + "," + total;
        }

        static Record parse(String line) {
            String[] parts = line.split(",");
            if (parts.length != 5) return null;
            try {
                return new Record(Long.parseLong(parts[0]), Long.parseLong(parts[1]),
                        Long.parseLong(parts[2]), Long.parseLong(parts[3]), Long.parseLong(parts[4]));
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    /**
     * What the next start is measured against: where each step ended as a fraction of the whole
     * boot, and how long each step took, both in this device's own history when there is one.
     */
    static final class Expect {
        final float first, second, third;      // cumulative fractions, rising
        final long kernel, panel, springboard, home;

        /** A start of iOS on a phone that has never finished one here. */
        static final Expect DEFAULT = new Expect(0.28f, 0.60f, 0.87f, 8_000, 6_000, 15_000, 5_000);

        Expect(float first, float second, float third,
               long kernel, long panel, long springboard, long home) {
            this.first = first;
            this.second = second;
            this.third = third;
            this.kernel = Math.max(1_000, kernel);
            this.panel = Math.max(1_000, panel);
            this.springboard = Math.max(1_000, springboard);
            this.home = Math.max(1_000, home);
        }

        /** Whether these four steps came from this device's own starts. */
        boolean measured() {
            return this != DEFAULT;
        }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Writes a finished start down, keeping only the last {@link #KEEP}. */
    static void record(Context c, Record r) {
        if (c == null || r == null || !r.whole()) return;
        SharedPreferences p = prefs(c);
        StringBuilder out = new StringBuilder();
        String old = p.getString(RECENT, "");
        int kept = 0;
        for (String line : old.split("\n")) {
            if (line.isEmpty() || kept >= KEEP - 1) continue;
            out.append(line).append('\n');
            ++kept;
        }
        out.append(r);
        p.edit().putString(RECENT, out.toString()).apply();
    }

    /** The last start written down, or null. */
    static Record last(Context c) {
        String all = prefs(c).getString(RECENT, "");
        Record found = null;
        for (String line : all.split("\n")) {
            Record r = Record.parse(line);
            if (r != null) found = r;
        }
        return found;
    }

    /**
     * The middle of the last few starts: a slow boot that ended up discarded by the user, or one
     * interrupted, does not move it, and a device that boots steadily gets a steady clock.
     */
    static Expect expect(Context c) {
        String all = c == null ? "" : prefs(c).getString(RECENT, "");
        java.util.List<Record> records = new java.util.ArrayList<>();
        for (String line : all.split("\n")) {
            Record r = Record.parse(line);
            if (r != null && r.whole()) records.add(r);
        }
        if (records.isEmpty()) return Expect.DEFAULT;
        long kernel = median(records, 0), panel = median(records, 1);
        long springboard = median(records, 2), home = median(records, 3), total = median(records, 4);
        if (total <= 0) return Expect.DEFAULT;
        // Steps that were seen but are missing from the middle value still need a width, and the
        // fractions have to rise: the panel's percentage cannot go backwards.
        float f1 = clamp((float) kernel / total);
        float f2 = Math.max(f1 + 0.04f, clamp((float) (kernel + panel) / total));
        float f3 = Math.max(f2 + 0.04f, clamp((float) (kernel + panel + springboard) / total));
        return new Expect(f1, Math.min(f2, 0.94f), Math.min(f3, 0.96f),
                kernel, panel, springboard, home);
    }

    private static float clamp(float f) {
        return Math.max(0.04f, Math.min(0.94f, f));
    }

    private static long median(java.util.List<Record> records, int field) {
        long[] values = new long[records.size()];
        for (int i = 0; i < records.size(); ++i) {
            Record r = records.get(i);
            values[i] = field == 0 ? r.kernel : field == 1 ? r.panel : field == 2 ? r.springboard
                    : field == 3 ? r.home : r.total;
        }
        java.util.Arrays.sort(values);
        int n = values.length;
        return n % 2 == 1 ? values[n / 2] : (values[n / 2 - 1] + values[n / 2]) / 2;
    }
}
