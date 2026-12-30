package dev.bork.hub;

public final class FrameTimesTest {
    private static final long MS = 1_000_000;

    public static void main(String[] args) {
        FrameTimes f = new FrameTimes();
        check("nothing yet", f.fps(0) == -1 && f.onePercentLow() == -1);
        long t = 5000 * MS;
        long[] all = new long[1000];
        // 100 fps, with 1 frame in 100 taking 50 ms.
        for (int i = 0; i < all.length; i++) all[i] = t += i % 100 == 99 ? 50 * MS : 10 * MS;
        for (int i = 0; i < all.length; i += 40) f.add(java.util.Arrays.copyOfRange(all, Math.max(0, i - 20), Math.min(1000, i + 40)));
        check("overlapping reads count once, 1% low is 20 fps", Math.abs(f.onePercentLow() - 20) < .6);
        check("about 96 to 100 fps", f.fps(t) > 95 && f.fps(t) <= 100.1);
        check("stops when nothing is shown", f.fps(t + 1100 * MS) == -1);

        f.clear();
        for (int part = 0; part < 6; part++) {
            long[] some = new long[60];
            // A missed stretch of 200 ms between reads is not a slow frame. Neither is a 3 s pause.
            t += (part == 3 ? 3000 : 200) * MS;
            for (int i = 0; i < 60; i++) some[i] = t += 10 * MS;
            f.add(some);
        }
        check("missed frames and pauses are left out", Math.abs(f.onePercentLow() - 100) < .1);
    }

    private static void check(String what, boolean ok) {
        if (!ok) throw new AssertionError(what);
        System.out.println("ok  " + what);
    }
}
