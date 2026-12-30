package dev.bork.hub;

import java.util.Arrays;

public final class ModePickerTest {
    static ModePicker.Mode m(int w, int h, float hz) { return new ModePicker.Mode(0, w, h, hz); }

    static void check(String what, String expected, float aspect, ModePicker.Mode... modes) {
        ModePicker.Mode got = ModePicker.best(Arrays.asList(modes), aspect);
        String key = got == null ? "none" : got.width + "x" + got.height + "@" + Math.round(got.hz);
        if (!key.equals(expected)) throw new AssertionError(what + ": expected " + expected + ", got " + key);
        System.out.println("ok  " + what + " -> " + key);
    }

    static void same(String what, String expected, java.util.List<ModePicker.Mode> modes, boolean rate) {
        StringBuilder got = new StringBuilder();
        for (ModePicker.Mode m : modes) got.append(rate ? Math.round(m.hz) : m.width).append(' ');
        if (!got.toString().equals(expected)) throw new AssertionError(what + ": expected " + expected + ", got " + got);
        System.out.println("ok  " + what);
    }

    public static void main(String[] a) {
        check("4K TV", "3840x2160@60", 0, m(1920, 1080, 60), m(3840, 2160, 30), m(3840, 2160, 60), m(1280, 720, 60));
        check("fastest rate wins", "1920x1080@144", 16 / 9f, m(1920, 1080, 60), m(1920, 1080, 144), m(1280, 720, 240));
        // 34" ultrawide, 800 x 335 mm, currently showing 1080p. It also accepts 4K.
        float wide = ModePicker.panelAspect(1920, 1080, 1920 / 31.5f, 1080 / 13.2f);
        check("ultrawide that also accepts 4K", "3440x1440@100", wide,
                m(3840, 2160, 60), m(3440, 1440, 60), m(3440, 1440, 100), m(1920, 1080, 60));
        check("16:10 panel", "1920x1200@60", 1.6f, m(1920, 1200, 60), m(1920, 1080, 60));
        check("shape matches nothing", "1920x1080@60", 3.5f, m(1920, 1080, 60), m(1280, 720, 60));
        check("no modes", "none", 0);
        if (ModePicker.panelAspect(1920, 1080, 160, 160) != 0) throw new AssertionError("fallback dpi");
        System.out.println("ok  fallback dpi ignored");
        java.util.List<ModePicker.Mode> all = Arrays.asList(m(1920, 1080, 60), m(3840, 2160, 60), m(1920, 1080, 200),
                m(1920, 1080, 59.94f), m(1280, 720, 60), m(3840, 2160, 30), m(1920, 1080, 120));
        same("resolutions, largest first", "3840 1920 1280 ", ModePicker.resolutions(all), false);
        same("rates, fastest first", "200 120 60 60 ", ModePicker.rates(all, m(1920, 1080, 0)), true);
        java.util.List<ModePicker.Mode> phone = Arrays.asList(m(1, 2, 120), m(1, 2, 144), m(1, 2, 60.000004f), m(2, 4, 90), m(1, 2, 30));
        same("phone at the monitor's 60", "60 ", Arrays.asList(ModePicker.sameRate(phone, m(1, 2, 144), 59.94f)), true);
        same("phone at the monitor's 120", "120 ", Arrays.asList(ModePicker.sameRate(phone, m(1, 2, 144), 120)), true);
        if (ModePicker.sameRate(phone, m(1, 2, 144), 200) != null || ModePicker.sameRate(phone, m(1, 2, 144), 90) != null) {
            throw new AssertionError("phone has no such rate");
        }
        System.out.println("ok  phone without the monitor's rate");
        same("default rate", "60 ", Arrays.asList(ModePicker.upTo(all, m(1920, 1080, 0), 60)), true);
        same("keeps the rate when it can", "120 ", Arrays.asList(ModePicker.upTo(all, m(1920, 1080, 0), 120)), true);
        same("lowers the rate when it must", "60 ", Arrays.asList(ModePicker.upTo(all, m(3840, 2160, 0), 200)), true);
        same("back to 1080p", "1920 ", Arrays.asList(ModePicker.modest(all)), false);
        if (ModePicker.isFast(m(1, 1, 60.000004f)) || !ModePicker.isFast(m(1, 1, 75)) || ModePicker.isLarge(m(1920, 1080, 60))
                || !ModePicker.isLarge(m(2560, 1440, 60))) throw new AssertionError("what needs a warning");
        System.out.println("ok  what needs a warning");
        ModePicker.Mode m = m(1920, 1080, 200);
        StringBuilder steps = new StringBuilder();
        while ((m = ModePicker.slower(Arrays.asList(m(1920, 1080, 60), m(1920, 1080, 200), m(1280, 720, 180),
                m(1920, 1080, 165), m(1920, 1080, 120)), m)) != null) steps.append(Math.round(m.hz)).append(' ');
        if (!steps.toString().equals("165 120 60 ")) throw new AssertionError("steps down: " + steps);
        System.out.println("ok  steps down from 200 Hz -> " + steps);
    }
}
