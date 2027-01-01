// SPDX-License-Identifier: GPL-3.0-or-later

package dev.idroid.panel;

/**
 * Where a start of iOS has got to, as the panel says it under its animation: which step, and how
 * much of the way. The steps are the ones the app can see from here - the kernel answering, the
 * panel connecting, SpringBoard saying it runs, the Home Screen drawn - so the percentage is an
 * estimate of the time a step takes, not a count of its own work.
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
        if (up) return new BootProgress(4, 4, R.string.boot_step_done, 100);
        int step, base, span, name;
        long into;
        if (bootShown) {
            step = 4; base = 87; span = 11; name = R.string.boot_step_home;
            into = Math.max(sinceConnected, sinceStart);
        } else if (ready) {
            step = 3; base = 60; span = 26; name = R.string.boot_step_springboard;
            into = Math.max(sinceConnected, sinceStart);
        } else if (connected) {
            step = 2; base = 28; span = 30; name = R.string.boot_step_panel;
            into = sinceConnected;
        } else {
            step = 1; base = 3; span = 23; name = R.string.boot_step_kernel;
            into = sinceStart;
        }
        // A step's own spread: half a minute at most, so a slow boot still creeps forward.
        float through = Math.max(0, Math.min(1, into / 30000f));
        int percent = base + (int) (span * cubicOut(through));
        return new BootProgress(step, 4, name, Math.min(99, percent));
    }

    private static float cubicOut(float u) {
        return 1 - (1 - u) * (1 - u) * (1 - u);
    }
}
