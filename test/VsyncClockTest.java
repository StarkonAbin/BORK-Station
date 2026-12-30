package dev.bork.hub;

final class VsyncClockTest {
    static String report(String to, String now) {
        return "x\nVsyncSchedule for pacesetter 46:\nmModePtrTransitioningTo=" + to + "\nVSyncTracker:\n\tmDisplayModePtr={id=0, resolution=1920x1080, vsyncRate="
                + now + " Hz, dpi=1}\nVsyncSchedule for follower 47:\nmModePtrTransitioningTo=nullptr\n\tmDisplayModePtr={id=1, vsyncRate=60.00 Hz}\n";
    }

    static void check(String what, Boolean expected, Boolean got) {
        if (expected != got) throw new AssertionError(what + ": " + got);
        System.out.println("ok  " + what);
    }

    public static void main(String[] a) {
        String to = "{id=4, resolution=1920x1080, vsyncRate=120.00 Hz, group=0}";
        check("clock stuck at 60", true, VsyncClock.isStuck(report(to, "60.00"), "46", 120));
        check("clock right", false, VsyncClock.isStuck(report("nullptr", "120.00"), "46", 119.98f));
        check("right rate, still waiting", true, VsyncClock.isStuck(report("nullptr", "120.00").replace("VSyncTracker", "mPeriodConfirmationInProgress=1\nVSyncTracker"), "46", 120));
        check("rate never changed", true, VsyncClock.isStuck(report("nullptr", "60.00"), "46", 120));
        check("the phone's own screen is changing", false, VsyncClock.isStuck(report(to, "60.00"), "47", 60));
        check("monitor not in the report", null, VsyncClock.isStuck(report(to, "60.00"), "4", 120));
        check("unknown report", null, VsyncClock.isStuck("nothing", "46", 120));
    }
}
