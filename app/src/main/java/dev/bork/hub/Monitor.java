package dev.bork.hub;

import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.hardware.display.DeviceProductInfo;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Display;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** Everything about the external display: finding it, its modes, and starting apps on it. */
final class Monitor {
    private static final int WINDOWING_MODE_FULLSCREEN = 1;

    private Monitor() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("bork", Context.MODE_PRIVATE);
    }

    static Display find(Context c) {
        DisplayManager dm = c.getSystemService(DisplayManager.class);
        for (Display d : dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)) {
            boolean isPrivate = (d.getFlags() & Display.FLAG_PRIVATE) != 0;
            if (d.getDisplayId() != Display.DEFAULT_DISPLAY && !isPrivate && d.isValid()) return d;
        }
        return null;
    }

    /** Where apps are: the helper's virtual display if it is in use, otherwise the monitor itself. */
    static Display target(Context c) {
        VirtualScreen s = BorkService.screen;
        return s == null ? find(c) : c.getSystemService(DisplayManager.class).getDisplay(s.displayId);
    }

    static String name(Display d) {
        if (Build.VERSION.SDK_INT >= 31) {
            DeviceProductInfo info = d.getDeviceProductInfo();
            if (info != null && info.getName() != null && !info.getName().trim().isEmpty()) {
                return info.getName().trim();
            }
        }
        return d.getName();
    }

    static List<ModePicker.Mode> modes(Display d) {
        List<ModePicker.Mode> out = new ArrayList<>();
        for (Display.Mode m : d.getSupportedModes()) out.add(convert(m));
        out.sort((a, b) -> ModePicker.compare(b, a));
        return out;
    }

    static ModePicker.Mode current(Display d) {
        return convert(d.getMode());
    }

    private static ModePicker.Mode convert(Display.Mode m) {
        return new ModePicker.Mode(
                m.getModeId(), m.getPhysicalWidth(), m.getPhysicalHeight(), m.getRefreshRate());
    }

    static ModePicker.Mode automatic(Display d) {
        DisplayMetrics dm = new DisplayMetrics();
        d.getRealMetrics(dm);
        float aspect = ModePicker.panelAspect(dm.widthPixels, dm.heightPixels, dm.xdpi, dm.ydpi);
        ModePicker.Mode best = ModePicker.best(modes(d), aspect);
        // A faster rate heats the phone, so it is only used when someone chose it.
        return best == null ? null : ModePicker.upTo(modes(d), best, 60);
    }

    /** The user's choice for this monitor if it still offers that mode, otherwise the automatic one. */
    static ModePicker.Mode chosen(Context c, Display d) {
        String saved = savedMode(c, d);
        for (ModePicker.Mode m : modes(d)) if (m.key().equals(saved)) return m;
        return onlyInSettings(c) ? current(d) : automatic(d);
    }

    /** The mode to ask the device for. */
    static ModePicker.Mode wanted(Context c, Display d) {
        // Asking would only fail, one mode after the other.
        return onlyInSettings(c) ? current(d) : chosen(c, d);
    }

    /**
     * Lenovo's tablets ignore everyone else's wishes for a monitor, the helper's included. Only their own page
     * can switch it, which reconnects the monitor.
     */
    static boolean onlyInSettings(Context c) {
        return new Intent("com.zui.settings.SCREEN_CAST_SETTINGS").resolveActivity(c.getPackageManager()) != null;
    }

    static String savedMode(Context c, Display d) {
        return prefs(c).getString(modeKey(d), null);
    }

    static void saveMode(Context c, Display d, String key) {
        prefs(c).edit().putString(modeKey(d), key).apply();
    }

    private static String modeKey(Display d) {
        String id = d.getName();
        if (Build.VERSION.SDK_INT >= 31 && d.getDeviceProductInfo() != null) {
            DeviceProductInfo p = d.getDeviceProductInfo();
            id = p.getManufacturerPnpId() + "/" + p.getProductId() + "/" + p.getName();
        }
        return "mode:" + id;
    }

    static boolean showHome(Context c, Display d) {
        if (BorkService.screen != null) {
            BorkService.screen.home();
            return true;
        }
        return launch(c, new Intent(c, TvHomeActivity.class), d);
    }

    /** False while Android only mirrors the phone to this display. */
    static boolean canRunApps(Context c, Display d) {
        return c.getSystemService(ActivityManager.class).isActivityStartAllowedOnDisplay(
                c, d.getDisplayId(), new Intent(c, TvHomeActivity.class));
    }

    static void launchApp(Context c, AppList.App app) {
        if (BorkService.screen != null) {
            BorkService.screen.open(app.component, app.label);
            return;
        }
        Display d = find(c);
        if (d == null) {
            Toast.makeText(c, "Connect a monitor first", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!canRunApps(c, d)) {
            Toast.makeText(c, "The monitor is still mirroring the phone", Toast.LENGTH_LONG).show();
            return;
        }
        BorkService.appChosen = true;
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(app.component)
                .addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        Log.i("BORK", "Opening " + app.label + " on monitor " + d.getDisplayId());
        if (launch(c, i, d)) {
            BorkService.checkLaunched(c, app.label);
        } else {
            Toast.makeText(c, app.label + " can't run on a second screen", Toast.LENGTH_LONG).show();
        }
    }

    private static boolean launch(Context c, Intent i, Display d) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        ActivityManager am = c.getSystemService(ActivityManager.class);
        if (!am.isActivityStartAllowedOnDisplay(c, d.getDisplayId(), i)) return false;
        Bundle options = ActivityOptions.makeBasic().setLaunchDisplayId(d.getDisplayId()).toBundle();
        // Phones with a desktop mode would otherwise open a floating window on the monitor.
        options.putInt("android.activity.windowingMode", WINDOWING_MODE_FULLSCREEN);
        try {
            c.startActivity(i, options);
            return true;
        } catch (RuntimeException e) {
            Log.w("BORK", "Could not start " + i, e);
            return false;
        }
    }
}
