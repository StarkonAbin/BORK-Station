package dev.bork.hub;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads from SurfaceFlinger's own report whether its clock follows the monitor. After a change of the
 * refresh rate it can wait for ever for a sign from the monitor, and until then it draws at the old rate:
 * a monitor at 120 Hz only gets 60 pictures a second. Pure Java, so it can be tested on the computer.
 */
final class VsyncClock {
    private VsyncClock() {}

    /**
     * True if the monitor's clock is stuck, false if it is right, null if the report doesn't say. The id is
     * SurfaceFlinger's. The phone's own screen has a clock too, which says nothing about the monitor.
     */
    static Boolean isStuck(String report, String id, float hz) {
        Matcher section = Pattern.compile("VsyncSchedule for \\w+ " + Pattern.quote(id) + "\\b").matcher(report);
        if (!section.find()) return null;
        int to = report.indexOf("VsyncSchedule for ", section.end());
        String s = report.substring(section.end(), to < 0 ? report.length() : to);
        Matcher now = Pattern.compile("mDisplayModePtr=\\{[^\\n]*?vsyncRate=([0-9.]+)").matcher(s);
        if (!now.find()) return null;
        boolean right = Math.abs(Float.parseFloat(now.group(1)) - hz) < 1;
        boolean changing = Pattern.compile("mModePtrTransitioningTo=\\{").matcher(s).find();
        // The right rate, but still waiting: then it doesn't know when the monitor refreshes.
        return !right || changing || s.contains("mPeriodConfirmationInProgress=1");
    }
}
