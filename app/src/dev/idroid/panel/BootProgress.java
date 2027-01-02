// SPDX-License-Identifier: GPL-3.0-or-later

package dev.idroid.panel;

/**
 * Where a start of iOS has got to, as the panel says it under its animation: which step, and how
 * much of the way. The steps are the ones the app can see from here - the kernel answering, the
 * panel connecting, SpringBoard saying it runs, the Home Screen drawn - so the percentage is an
 * estimate of the time a step takes, not a count of its own work.
 *
 * <p>That estimate is this device's own: {@link BootTimes} keeps how long the last starts took, and
 * the bar follows one continuous curve over that time rather than stepping between guessed
 * fractions, so it cannot leap when a step is measured short. The step it names is still the
 * step the app can see.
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
        int step, name;
        if (bootShown) {
            step = 4; name = R.string.boot_step_home;
        } else if (ready) {
            step = 3; name = R.string.boot_step_springboard;
        } else if (connected) {
            step = 2; name = R.string.boot_step_panel;
        } else {
            step = 1; name = R.string.boot_step_kernel;
        }
        // 一条只管时间的曲线：起点 3%，随「等了多久 / 这台机器一次启动通常多久」向上，过完预期
        // 只是接近 97%，永远到不了 100。以前按步走，一步的宽度是猜的——猜短了，那一步会在一帧里
        // 从开头走到末尾，二十几就跳到满格；这条曲线在时间上是连续的，不会跳。100 留给客体自己
        // 说 Home Screen 起来了（PanelView 传进来的 up）。
        long into = Math.max(0, connected ? Math.max(sinceStart, sinceConnected) : sinceStart);
        long total = Math.max(20_000L, e.kernel + e.panel + e.springboard + e.home);
        double u = into / (double) total;
        int percent = 3 + (int) Math.round(94 * (1 - Math.exp(-u / 0.6)));
        return new BootProgress(step, 4, name, Math.max(3, Math.min(97, percent)));
    }

}
