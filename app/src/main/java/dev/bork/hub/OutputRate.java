package dev.bork.hub;

import android.os.Build;
import android.os.IBinder;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Runs in the helper. Sets the video mode of one screen in SurfaceFlinger itself. While a phone mirrors to a
 * monitor, vivo's display manager accepts an app's wish for a mode but never passes it on, so the monitor
 * stays at 60 Hz.
 */
final class OutputRate {
    private static final String SPECS = "android.view.SurfaceControl$DesiredDisplayModeSpecs";
    private static final String RANGE = "android.view.SurfaceControl$RefreshRateRange";
    /** Shared, because Android loads the library behind it only once. */
    private static Class<?> control;
    private long changed;
    private Object before;

    /** True if SurfaceFlinger took it. The monitor follows a moment later. */
    boolean set(String uniqueId, int width, int height, float hz) throws Exception {
        if (uniqueId == null || !uniqueId.startsWith("local:")) return false;
        long id = Long.parseUnsignedLong(uniqueId.substring(6));
        IBinder token = token(id);
        if (token == null) return false;
        int mode = mode(id, token, width, height, hz);
        if (mode < 0) return false;
        Class<?> surface = Class.forName("android.view.SurfaceControl"), specs = Class.forName(SPECS);
        Object now = surface.getMethod("getDesiredDisplayModeSpecs", IBinder.class).invoke(null, token);
        if (before == null || changed != id) before = now;
        changed = id;
        Object next = specs.getConstructor(specs).newInstance(now);
        // Only this rate. With a wider range, Android goes back to 60 Hz when the picture is calm.
        Class<?> ranges = null;
        Object both = null;
        if (Build.VERSION.SDK_INT >= 34) {
            Class<?> range = Class.forName(RANGE);
            ranges = Class.forName(RANGE + "s");
            Object only = range.getConstructor(float.class, float.class).newInstance(hz - .5f, hz + .5f);
            both = ranges.getConstructor(range, range).newInstance(only, only);
        }
        for (Field f : specs.getDeclaredFields()) {
            f.setAccessible(true);
            if (f.getName().equals("defaultMode")) f.setInt(next, mode);
            else if (f.getType() == ranges) f.set(next, both);
            // Up to Android 13.
            else if (f.getType() == float.class && f.getName().endsWith("Min")) f.setFloat(next, hz - .5f);
            else if (f.getType() == float.class && f.getName().endsWith("Max")) f.setFloat(next, hz + .5f);
        }
        return apply(token, next);
    }

    /** Gives the monitor back as it was found. */
    void restore() {
        if (before == null) return;
        try {
            IBinder token = token(changed);
            if (token != null) apply(token, before);
        } catch (Exception e) {
            System.out.println("Could not restore the monitor's mode: " + e);
        }
        before = null;
    }

    private static boolean apply(IBinder token, Object specs) throws Exception {
        Class<?> surface = Class.forName("android.view.SurfaceControl");
        for (Method m : surface.getMethods()) {
            if (!m.getName().equals("setDesiredDisplayModeSpecs")) continue;
            Object value = specs;
            if (m.getParameterTypes()[1].isArray()) {
                value = Array.newInstance(specs.getClass(), 1);
                Array.set(value, 0, specs);
            }
            return (Boolean) m.invoke(null, token, value);
        }
        return false;
    }

    /**
     * SurfaceFlinger numbers the modes differently from the ids that apps see. A phone can list the same mode several
     * times in different groups, and only within a group does it switch without a flicker.
     */
    private static int mode(long id, IBinder token, int width, int height, float hz) throws Exception {
        Class<?> surface = Class.forName("android.view.SurfaceControl");
        Object info = Build.VERSION.SDK_INT >= 34 ? surface.getMethod("getDynamicDisplayInfo", long.class).invoke(null, id)
                : surface.getMethod("getDynamicDisplayInfo", IBinder.class).invoke(null, token);
        if (info == null) return -1;
        Object modes = info.getClass().getField("supportedDisplayModes").get(info);
        int active = info.getClass().getField("activeDisplayModeId").getInt(info), group = -1, found = -1;
        boolean sameGroup = false;
        for (int i = 0; i < Array.getLength(modes); i++) {
            Object m = Array.get(modes, i);
            if (number(m, "id") == active) group = number(m, "group");
        }
        for (int i = 0; i < Array.getLength(modes); i++) {
            Object m = Array.get(modes, i);
            float rate;
            try {
                rate = m.getClass().getField("peakRefreshRate").getFloat(m);
            } catch (NoSuchFieldException e) {
                rate = m.getClass().getField("refreshRate").getFloat(m);
            }
            if (number(m, "width") != width || number(m, "height") != height || Math.abs(rate - hz) >= .02f) continue;
            if (number(m, "id") == active) return active;
            boolean same = number(m, "group") == group;
            if (found < 0 || same && !sameGroup) found = number(m, "id");
            sameGroup |= same;
        }
        return found;
    }

    private static int number(Object mode, String field) throws Exception {
        return mode.getClass().getField(field).getInt(mode);
    }

    /** Since Android 14 only the system server's own classes can name a display to SurfaceFlinger. */
    private static synchronized IBinder token(long id) throws Exception {
        if (control == null) {
            try {
                Class<?> plain = Class.forName("android.view.SurfaceControl");
                plain.getMethod("getPhysicalDisplayToken", long.class);
                control = plain;
            } catch (NoSuchMethodException e) {
                ClassLoader services = (ClassLoader) Class.forName("com.android.internal.os.ClassLoaderFactory")
                        .getMethod("createClassLoader", String.class, String.class, String.class, ClassLoader.class,
                                int.class, boolean.class, String.class)
                        .invoke(null, "/system/framework/services.jar", null, null,
                                ClassLoader.getSystemClassLoader(), 0, true, null);
                Class<?> found = services.loadClass("com.android.server.display.DisplayControl");
                Method load = Runtime.class.getDeclaredMethod("loadLibrary0", Class.class, String.class);
                load.setAccessible(true);
                load.invoke(Runtime.getRuntime(), found, "android_servers");
                control = found;
            }
        }
        return (IBinder) control.getMethod("getPhysicalDisplayToken", long.class).invoke(null, id);
    }
}
