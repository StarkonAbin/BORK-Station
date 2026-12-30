package dev.bork.hub;

import java.util.ArrayDeque;
import java.util.Arrays;

/** Turns the moments frames reached the screen into a frame rate and 1% lows. */
final class FrameTimes {
    static final long SECOND = 1_000_000_000L, WINDOW = 60 * SECOND;
    /** With fewer frames than this, the slowest 1% would be a single frame. */
    static final int ENOUGH = 200;

    /** Each frame: when it was shown and how long the one before it stayed. 0 is unknown. */
    private final ArrayDeque<long[]> frames = new ArrayDeque<>();
    private long last;

    void clear() {
        frames.clear();
        last = 0;
    }

    /** Takes the latest frames in order. They may overlap with those from the last call. */
    void add(long[] shown) {
        boolean joined = false;
        for (long t : shown) {
            if (t <= last) {
                joined |= t == last;
                continue;
            }
            // Without an overlap some frames were missed, so this gap says nothing.
            long took = last == 0 || !joined ? 0 : t - last;
            // Over a second is a pause, not a slow frame.
            frames.add(new long[] {t, took > SECOND ? 0 : took});
            last = t;
            joined = true;
        }
        while (!frames.isEmpty() && frames.peek()[0] < last - WINDOW) frames.poll();
    }

    /** Frames in the last second, or -1 if nothing was shown in it. */
    float fps(long now) {
        long first = 0, end = 0;
        int count = 0;
        for (long[] f : frames) {
            if (f[0] <= now - SECOND) continue;
            if (count++ == 0) first = f[0];
            end = f[0];
        }
        if (count == 0) return -1;
        return count < 3 ? count : (count - 1) * (float) SECOND / (end - first);
    }

    /** The frame rate during the slowest 1% of frames, or -1 while there are too few. */
    float onePercentLow() {
        long[] took = frames.stream().mapToLong(f -> f[1]).filter(t -> t > 0).toArray();
        if (took.length < ENOUGH) return -1;
        Arrays.sort(took);
        int slowest = took.length / 100;
        long sum = 0;
        for (int i = took.length - slowest; i < took.length; i++) sum += took[i];
        return slowest * (float) SECOND / sum;
    }
}
