package dev.bork.hub;

import java.util.ArrayList;
import java.util.List;

/** Chooses the video mode that best matches the monitor's panel. Plain Java, so it can be tested on a desktop. */
final class ModePicker {
    static final class Mode {
        final int id, width, height;
        final float hz;

        Mode(int id, int width, int height, float hz) {
            this.id = id;
            this.width = width;
            this.height = height;
            this.hz = hz;
        }

        /** Stable across reconnects, unlike the id. */
        String key() {
            return width + "x" + height + "@" + Math.round(hz * 100);
        }

        String label() { return size() + ", " + rate(); }

        String size() { return width + " × " + height; }

        String rate() {
            String rate = Math.abs(hz - Math.round(hz)) < 0.02f
                    ? String.valueOf(Math.round(hz)) : String.format(java.util.Locale.ROOT, "%.2f", hz);
            return rate + " Hz";
        }
    }

    private ModePicker() {}

    /**
     * Width / height of the physical panel, or 0 when unknown. Android derives the dpi values from the
     * panel size the monitor reports. Identical values mean it had no size and used a fallback.
     */
    static float panelAspect(int width, int height, float xdpi, float ydpi) {
        if (xdpi <= 0 || ydpi <= 0 || xdpi == ydpi) return 0;
        float aspect = (width / xdpi) / (height / ydpi);
        return aspect > 0.4f && aspect < 5f ? aspect : 0;
    }

    /**
     * The largest mode with the panel's shape, at its fastest rate. The shape matters because many
     * ultrawide monitors also accept 4K 16:9, which has more pixels but is not their real resolution.
     */
    static Mode best(List<Mode> modes, float panelAspect) {
        List<Mode> fitting = new ArrayList<>();
        if (panelAspect > 0) {
            for (Mode m : modes) {
                float aspect = (float) m.width / m.height;
                if (Math.abs(aspect / panelAspect - 1) < 0.05f) fitting.add(m);
            }
        }
        Mode best = null;
        for (Mode m : fitting.isEmpty() ? modes : fitting) {
            if (best == null || compare(m, best) > 0) best = m;
        }
        return best;
    }

    /** Above these, a phone has to work noticeably harder. 60.5 lets 60.00-something through. */
    static boolean isFast(Mode m) { return m.hz > 60.5f; }
    static boolean isLarge(Mode m) { return (long) m.width * m.height > 1920 * 1080; }

    /** One mode for each resolution, largest first. */
    static List<Mode> resolutions(List<Mode> modes) {
        List<Mode> out = new ArrayList<>();
        for (Mode m : modes) {
            boolean known = false;
            for (Mode o : out) known |= o.width == m.width && o.height == m.height;
            if (!known) out.add(m);
        }
        out.sort((a, b) -> compare(b, a));
        return out;
    }

    /** The modes at this one's resolution, fastest first. */
    static List<Mode> rates(List<Mode> modes, Mode at) {
        List<Mode> out = new ArrayList<>();
        for (Mode m : modes) if (m.width == at.width && m.height == at.height) out.add(m);
        out.sort((a, b) -> compare(b, a));
        return out;
    }

    /** The mode with this rate at the same resolution as another one, or null. */
    static Mode sameRate(List<Mode> modes, Mode at, float hz) {
        for (Mode m : rates(modes, at)) if (Math.abs(m.hz - hz) < .5f) return m;
        return null;
    }

    /** The fastest rate at a resolution that is no faster than this, or the slowest one. */
    static Mode upTo(List<Mode> modes, Mode at, float hz) {
        Mode slowest = null;
        for (Mode m : rates(modes, at)) {
            if (m.hz < hz + .5f) return m;
            slowest = m;
        }
        return slowest;
    }

    /** 1080p, or the largest resolution below it. Null if everything is larger. */
    static Mode modest(List<Mode> modes) {
        for (Mode m : resolutions(modes)) if (m.width == 1920 && m.height == 1080) return m;
        for (Mode m : resolutions(modes)) if (!isLarge(m)) return m;
        return null;
    }

    /** The next slower rate at the same resolution, or null. */
    static Mode slower(List<Mode> modes, Mode than) {
        Mode best = null;
        for (Mode m : modes) {
            boolean same = m.width == than.width && m.height == than.height;
            if (same && m.hz < than.hz - .02f && (best == null || m.hz > best.hz)) best = m;
        }
        return best;
    }

    static int compare(Mode a, Mode b) {
        int byArea = Long.compare((long) a.width * a.height, (long) b.width * b.height);
        return byArea != 0 ? byArea : Float.compare(a.hz, b.hz);
    }
}
