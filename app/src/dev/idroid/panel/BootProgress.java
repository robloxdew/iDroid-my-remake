// SPDX-License-Identifier: GPL-3.0-or-later

package dev.idroid.panel;

/**
 * Where a start of iOS has got to, as the panel says it under its animation: which step, and how
 * much of the way. The steps are the ones the app can see from here - the kernel answering, the
 * panel connecting, SpringBoard saying it runs, the Home Screen drawn - so the percentage is an
 * estimate of the time a step takes, not a count of its own work.
 *
 * <p>That estimate is this device's own: {@link BootTimes} keeps how long the last starts took, so
 * the four steps are placed where they usually fall on this phone, and a step's own creep is
 * measured against how long that step usually takes here.
 */
final class BootProgress {
    /** 1-based, of [steps]. */
    final int step, steps;
    /** The name of the step, a string resource. */
    final int name;
    /** 0 to 100; 100 only once iOS is there. */
    final int percent;

    private BootProgress(int step, int steps, int name, int percent) {
        this.step = step;
        this.steps = steps;
        this.name = name;
        this.percent = percent;
    }

    /**
     * [sinceStart] is how long the panel has waited, [sinceConnected] how long the guest's side
     * has been connected (0 before it is). Both in milliseconds.
     */
    static BootProgress of(boolean connected, boolean ready, boolean bootShown, boolean up,
                           long sinceStart, long sinceConnected) {
        return of(connected, ready, bootShown, up, sinceStart, sinceConnected, BootTimes.Expect.DEFAULT);
    }

    /** The same, measured against this device's own starts ([expect]). */
    static BootProgress of(boolean connected, boolean ready, boolean bootShown, boolean up,
                           long sinceStart, long sinceConnected, BootTimes.Expect expect) {
        if (up) return new BootProgress(4, 4, R.string.boot_step_done, 100);
        BootTimes.Expect e = expect == null ? BootTimes.Expect.DEFAULT : expect;
        // The four steps cover the bar from 3% to 97%, and where they meet is where they end on
        // this device: a phone whose kernel answers slowly spends more of the bar on step one.
        int base1 = 3;
        int base2 = base1 + Math.round(94 * e.first);
        int base3 = base2 + Math.round(94 * (e.second - e.first));
        int base4 = base3 + Math.round(94 * (e.third - e.second));
        int step, base, span, name;
        long into, typical;
        if (bootShown) {
            step = 4; base = base4; span = 97 - base4; name = R.string.boot_step_home;
            into = Math.max(sinceConnected, sinceStart);
            typical = e.home;
        } else if (ready) {
            step = 3; base = base3; span = base4 - base3; name = R.string.boot_step_springboard;
            into = Math.max(sinceConnected, sinceStart);
            typical = e.springboard;
        } else if (connected) {
            step = 2; base = base2; span = base3 - base2; name = R.string.boot_step_panel;
            into = sinceConnected;
            typical = e.panel;
        } else {
            step = 1; base = base1; span = base2 - base1; name = R.string.boot_step_kernel;
            into = sinceStart;
            typical = e.kernel;
        }
        // A step fills its part of the bar over the time it usually takes here, then creeps on
        // towards the next one, so a slow boot still moves instead of standing still.
        float through = Math.max(0, Math.min(1, into / (float) typical));
        float past = through < 1 ? 0 : (into - typical) / (float) typical;
        float crept = (float) (1 - Math.exp(-past));
        int percent = base + (int) (span * (through < 1 ? cubicOut(through) : 0.86f + 0.13f * crept));
        return new BootProgress(step, 4, name, Math.min(97, Math.max(base1, percent)));
    }

    private static float cubicOut(float u) {
        return 1 - (1 - u) * (1 - u) * (1 - u);
    }
}
