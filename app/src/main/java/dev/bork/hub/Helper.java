package dev.bork.hub;

import android.content.AttributionSource;
import android.content.Context;
import android.content.ContextWrapper;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.hardware.display.VirtualDisplayConfig;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Looper;
import android.os.Parcel;
import android.os.Process;
import android.view.Surface;

import android.hardware.input.InputManager;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.MotionEvent;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;

/**
 * Runs outside the app, as adb's shell user, because an ordinary app may not open other apps on a
 * virtual display. It works only for BORK, and only does this: create the display, resize it,
 * open an app there, touch it, type in it, act as a game controller, name the Wi-Fi network,
 * set the monitor's refresh rate, read clocks, temperatures and frame times, and quit. It ends at a phone restart. See start-helper.sh.
 */
public final class Helper extends Binder {
    static final int CREATE = 1, OPEN = 2, RELEASE = 3, QUIT = 4, TOUCH = 5, PAD_CONNECT = 6, PAD = 7, WIFI_NAME = 8, STATS = 9, RATE = 10, STEADY = RATE + 1, CURTAIN = RATE + 2, TEXT = RATE + 3, KEY = RATE + 4;
    private static final int SHELL_UID = 2000;
    // Hidden DisplayManager flags: supports touch, destroy content on removal. Since Android 13 the shell may also ask
    // for: trusted, own display group, always unlocked, no touch feedback. Since 14: own focus.
    private static final int FLAGS = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
            | DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
            | 1 << 6 | 1 << 8
            | (Build.VERSION.SDK_INT >= 33 ? 1 << 10 | 1 << 11 | 1 << 12 | 1 << 13 : 0)
            | (Build.VERSION.SDK_INT >= 34 ? 1 << 14 : 0);
    /** Added to what {@link #open} returns when the phone doesn't let the helper touch or type. */
    static final String NO_INPUT = "BORK may not touch";

    private final Context context;
    private final int borkUid;
    private VirtualDisplay display;
    private android.os.PowerManager.WakeLock awake;
    private VirtualPad pad;
    /** Since Android 14 the shell may tie controllers to a screen, which works for real ones too. */
    private final DirectPad direct = Build.VERSION.SDK_INT >= 34 ? null : new DirectPad(this::steer);
    private final Stats stats = new Stats();
    private final OutputRate rate = new OutputRate();
    private final OutputRate phoneRate = new OutputRate();
    /** The rate the phone's screen is held at, or 0. */
    private volatile float held;
    private int retries;
    private Object input;
    private final Set<String> tied = new HashSet<>();
    private Method inject, setDisplay;
    private long touchedAt;

    private Helper(Context context, int borkUid) {
        this.context = context;
        this.borkUid = borkUid;
    }

    public static void main(String[] args) throws Exception {
        if (Process.myUid() != SHELL_UID) throw new IllegalStateException("Run this through adb");
        Looper.prepareMainLooper();
        Class<?> thread = Class.forName("android.app.ActivityThread");
        Object system = thread.getMethod("systemMain").invoke(null);
        Context base = (Context) thread.getMethod("getSystemContext").invoke(system);
        Context shell = new ShellContext(base);
        int uid = base.getPackageManager().getPackageUid("dev.bork.hub", 0);
        Helper helper = new Helper(shell, uid);
        helper.watchControllers();
        helper.watchSleep();
        new Thread(Helper::compile).start();
        // A helper that was killed can leave this on.
        Stats.stopTracing("0");
        deliver(helper);
        System.out.println("BORK helper is running");
        Looper.loop();
    }

    /** Hands this binder to BORK's Link provider. */
    private static void deliver(Helper helper) throws Exception {
        Object am = Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null);
        Method get = am.getClass().getMethod("getContentProviderExternal",
                String.class, int.class, IBinder.class, String.class);
        Object holder = get.invoke(am, Link.AUTHORITY, 0, new Binder(), "bork");
        if (holder == null) throw new IllegalStateException("BORK did not answer");
        java.lang.reflect.Field field = holder.getClass().getField("provider");
        Object provider = field.get(holder);
        Bundle extras = new Bundle();
        extras.putBinder("helper", helper);
        Method call = Class.forName("android.content.IContentProvider").getMethod("call",
                AttributionSource.class, String.class, String.class, String.class, Bundle.class);
        call.invoke(provider, new AttributionSource.Builder(SHELL_UID).setPackageName("com.android.shell").build(),
                Link.AUTHORITY, "helper", null, extras);
        // If Android ends BORK's process, connect again when it can run.
        ((IInterface) provider).asBinder().linkToDeath(() -> new Handler(Looper.getMainLooper()).postDelayed(() -> {
            helper.release();
            try {
                deliver(helper);
            } catch (Exception e) {
                System.out.println("BORK is gone: " + e);
                System.exit(0);
            }
        }, 3000), 0);
    }

    @Override protected boolean onTransact(int code, Parcel in, Parcel out, int flags) {
        if (code < CREATE || code > KEY || Binder.getCallingUid() != borkUid) return false;
        long identity = Binder.clearCallingIdentity();
        try {
            switch (code) {
                case CREATE:
                    out.writeInt(create(Surface.CREATOR.createFromParcel(in), in.readInt(), in.readInt(), in.readInt(), in.readFloat()));
                    return true;
                case OPEN:
                    out.writeString(open(in.readString()));
                    return true;
                case RELEASE:
                    release();
                    return true;
                case TOUCH:
                    touch(in.readInt(), in.readFloat(), in.readFloat());
                    return true;
                case TEXT:
                    type(in.readString());
                    return true;
                case KEY:
                    press(in.readInt());
                    return true;
                case PAD_CONNECT:
                    if (pad == null || !pad.isAlive()) pad = new VirtualPad();
                    return true;
                case PAD:
                    if (direct != null) {
                        if (display != null) direct.send(in.readInt(), in.readInt(), in.readInt());
                    } else if (pad != null) {
                        pad.send(in.readInt(), in.readInt(), in.readInt());
                    }
                    return true;
                case WIFI_NAME:
                    out.writeString(wifiName());
                    return true;
                case RATE:
                    out.writeInt(setRate(in.readInt(), in.readInt(), in.readInt(), in.readFloat()) ? 1 : 0);
                    return true;
                case CURTAIN:
                    System.out.println(run("am", "start", "-W", "--display", String.valueOf(in.readInt()), "--windowingMode", "1",
                            "-n", "dev.bork.hub/.CurtainActivity"));
                    return true;
                case STEADY:
                    out.writeInt(steady(in.readInt(), in.readFloat()));
                    return true;
                case STATS:
                    out.writeBundle(stats.read(in.readInt() == 1));
                    return true;
                default:
                    release();
                    System.exit(0);
                    return true;
            }
        } catch (Throwable t) {
            t.printStackTrace();
            return false;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    private int create(Surface surface, int width, int height, int dpi, float hz) throws Exception {
        if (display == null) {
            Constructor<DisplayManager> c = DisplayManager.class.getDeclaredConstructor(Context.class);
            c.setAccessible(true);
            DisplayManager dm = c.newInstance(context);
            if (Build.VERSION.SDK_INT >= 34) {
                display = dm.createVirtualDisplay(new VirtualDisplayConfig.Builder("BORK", width, height, dpi)
                        .setSurface(surface).setFlags(FLAGS).setRequestedRefreshRate(hz).build());
            } else {
                display = dm.createVirtualDisplay("BORK", width, height, dpi, surface, FLAGS);
            }
            keepAwake();
        } else {
            display.resize(width, height, dpi);
            display.setSurface(surface);
        }
        holdPhoneRate(hz);
        tieControllers();
        System.out.println("display " + display.getDisplay().getDisplayId() + " " + width + "x" + height);
        return display.getDisplay().getDisplayId();
    }

    /**
     * The monitor moves to the rhythm of the phone's screen, and drops pictures when the two don't run at the same
     * rate. Android makes the phone's screen faster when a page opens and slower when nothing moves, so while BORK
     * has the monitor, it stays at the monitor's rate. Nothing is saved, and a phone without that rate is left alone.
     */
    private synchronized void holdPhoneRate(float hz) {
        try {
            android.view.Display d = context.getSystemService(DisplayManager.class).getDisplay(0);
            ModePicker.Mode m = ModePicker.sameRate(Monitor.modes(d), Monitor.current(d), hz);
            held = 0;
            if (m == null) {
                phoneRate.restore();
                return;
            }
            String id = (String) android.view.Display.class.getMethod("getUniqueId").invoke(d);
            boolean done = phoneRate.set(id, m.width, m.height, m.hz);
            if (done) held = m.hz;
            System.out.println("phone at " + m.hz + " Hz: " + done);
        } catch (Exception | LinkageError e) {
            System.out.println("Could not hold the phone's refresh rate: " + e);
        }
    }

    /** Android can set its own rate again, for example after the screen was off. A few tries only, so this is never a fight. */
    private void checkPhoneRate() {
        android.view.Display d = context.getSystemService(DisplayManager.class).getDisplay(0);
        if (held == 0 || retries >= 20 || d.getState() != android.view.Display.STATE_ON
                || Math.abs(Monitor.current(d).hz - held) < .5f) return;
        retries++;
        holdPhoneRate(held);
    }

    /** Android counts idle time for this display alone, where touching the phone doesn't count, and turns it off. */
    private void keepAwake() {
        try {
            android.os.PowerManager power = context.getSystemService(android.os.PowerManager.class);
            // SCREEN_BRIGHT_WAKE_LOCK, for one display.
            awake = (android.os.PowerManager.WakeLock) android.os.PowerManager.class
                    .getMethod("newWakeLock", int.class, String.class, int.class)
                    .invoke(power, 10, "BORK:monitor", display.getDisplay().getDisplayId());
            awake.setReferenceCounted(false);
            awake.acquire();
        } catch (Exception e) {
            awake = null;
            System.out.println("Could not keep the display awake: " + e);
        }
    }

    /** Android only does this some night after an install, and until then everything moves less smoothly the first time. */
    private static void compile() {
        try {
            // Returns at once when it is already done.
            run("cmd", "package", "compile", "-m", "speed", "dev.bork.hub");
        } catch (Exception e) {
            System.out.println("Could not compile BORK: " + e);
        }
    }

    /** The power button turns the display off with the phone, but on again only the phone. */
    private void watchSleep() {
        DisplayManager dm = context.getSystemService(DisplayManager.class);
        dm.registerDisplayListener(new DisplayManager.DisplayListener() {
            @Override public void onDisplayAdded(int id) {}
            @Override public void onDisplayRemoved(int id) {}
            @Override public void onDisplayChanged(int id) {
                if (id == 0) checkPhoneRate();
                VirtualDisplay d = display;
                if (d == null || d.getDisplay().getState() != android.view.Display.STATE_OFF
                        || dm.getDisplay(0).getState() != android.view.Display.STATE_ON) return;
                String target = String.valueOf(d.getDisplay().getDisplayId());
                new Thread(() -> {
                    try {
                        run("input", "-d", target, "keyevent", "KEYCODE_WAKEUP");
                        System.out.println("Woke display " + target);
                    } catch (Exception e) {
                        System.out.println("Could not wake the display: " + e);
                    }
                }).start();
            }
        }, new Handler(Looper.getMainLooper()));
    }

    private synchronized boolean setRate(int monitor, int width, int height, float hz) throws Exception {
        android.view.Display d = context.getSystemService(DisplayManager.class).getDisplay(monitor);
        if (d == null) return false;
        String id = (String) android.view.Display.class.getMethod("getUniqueId").invoke(d);
        boolean done = rate.set(id, width, height, hz);
        System.out.println("monitor " + width + "x" + height + " at " + hz + " Hz: " + done);
        return done;
    }

    /**
     * Makes sure Android's clock follows the monitor. If it is stuck, the monitor is turned off and on, which
     * takes half a second and leaves its apps open. 0 if it was right or that isn't known, 1 if it was
     * repaired, 2 if that failed.
     */
    private synchronized int steady(int monitor, float hz) throws Exception {
        android.view.Display d = context.getSystemService(DisplayManager.class).getDisplay(monitor);
        String unique = d == null ? null : (String) android.view.Display.class.getMethod("getUniqueId").invoke(d);
        if (unique == null || !unique.startsWith("local:")) return 0;
        String screen = unique.substring(6);
        // It also waits for a moment when all is well, so it has to be seen twice.
        for (int turn = 0; turn < 2; turn++) {
            if (!Boolean.TRUE.equals(VsyncClock.isStuck(dump("SurfaceFlinger"), screen, hz))) return 0;
            Thread.sleep(300);
        }
        String id = String.valueOf(monitor);
        for (int turn = 0; turn < 2; turn++) {
            // Not every version of Android has this.
            if (run("cmd", "display", "power-off", id).contains("Unknown command")) break;
            try {
                Thread.sleep(400);
            } finally {
                run("cmd", "display", "power-reset", id);
            }
            Thread.sleep(1200);
            if (!Boolean.TRUE.equals(VsyncClock.isStuck(dump("SurfaceFlinger"), screen, hz))) {
                System.out.println("repaired the monitor's clock at " + hz + " Hz");
                return 1;
            }
        }
        System.out.println("the monitor's clock is stuck at " + hz + " Hz");
        return 2;
    }

    private static String wifiName() throws Exception {
        String s = run("cmd", "wifi", "status");
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("Wifi is connected to \"(.*)\"").matcher(s);
        return m.find() ? m.group(1) : "";
    }

    /** What "dumpsys" prints, without starting a program for it. */
    static String dump(String service, String... args) throws Exception {
        IBinder s = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, service);
        if (s == null) return "";
        android.os.ParcelFileDescriptor[] pipe = android.os.ParcelFileDescriptor.createPipe();
        try (java.io.InputStream in = new android.os.ParcelFileDescriptor.AutoCloseInputStream(pipe[0])) {
            try {
                s.dumpAsync(pipe[1].getFileDescriptor(), args);
            } finally {
                pipe[1].close();
            }
            java.io.ByteArrayOutputStream text = new java.io.ByteArrayOutputStream();
            android.os.FileUtils.copy(in, text);
            return text.toString();
        }
    }

    static String run(String... command) throws Exception {
        java.io.ByteArrayOutputStream text = new java.io.ByteArrayOutputStream();
        android.os.FileUtils.copy(new ProcessBuilder(command).redirectErrorStream(true).start().getInputStream(), text);
        return text.toString();
    }

    /** Returns what Android's own "am start" says, so BORK can report a refusal. */
    private String open(String component) throws Exception {
        if (display == null) return "Error: no display";
        String result = run("am", "start", "-W", "--display",
                String.valueOf(display.getDisplay().getDisplayId()), "--windowingMode", "1",
                "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER", "-n", component);
        System.out.println(result);
        stats.watch(component.substring(0, component.indexOf('/')));
        return mayTouch() ? result : result + NO_INPUT;
    }

    /** Xiaomi's phones, and some others, forbid it until a second switch in Developer options is on. */
    private boolean mayTouch() {
        try {
            inject(new android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_UNKNOWN));
            return true;
        } catch (java.lang.reflect.InvocationTargetException e) {
            return !(e.getCause() instanceof SecurityException);
        } catch (Exception e) {
            return true;
        }
    }

    private Object input() throws Exception {
        if (input != null) return input;
        Class<?> manager;
        try {
            manager = Class.forName("android.hardware.input.InputManagerGlobal");
        } catch (ClassNotFoundException e) {
            manager = Class.forName("android.hardware.input.InputManager");
        }
        return input = manager.getMethod("getInstance").invoke(null);
    }

    private void watchControllers() {
        // A helper that was killed can't untie its controllers, and they do nothing until someone does.
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (isController(d)) untie(d.getDescriptor());
        }
        context.getSystemService(InputManager.class).registerInputDeviceListener(new InputManager.InputDeviceListener() {
            @Override public void onInputDeviceAdded(int id) { tieControllers(); }
            @Override public void onInputDeviceRemoved(int id) {}
            @Override public void onInputDeviceChanged(int id) {}
        }, new Handler(Looper.getMainLooper()));
    }

    private static boolean isController(InputDevice d) {
        return d != null && (d.supportsSource(InputDevice.SOURCE_GAMEPAD) || d.supportsSource(InputDevice.SOURCE_JOYSTICK));
    }

    /**
     * Sends every controller to the game on the monitor, whatever is being touched on the phone. Without
     * this, Android gives controllers to the screen that was used last.
     */
    private synchronized void tieControllers() {
        if (display == null || direct != null) return;
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (!isController(d) || tied.contains(d.getDescriptor())) continue;
            try {
                String screen = (String) android.view.Display.class.getMethod("getUniqueId").invoke(display.getDisplay());
                try {
                    input().getClass().getMethod("addUniqueIdAssociationByDescriptor", String.class, String.class)
                            .invoke(input(), d.getDescriptor(), screen);
                } catch (NoSuchMethodException e) {
                    // Up to Android 14, a controller is only known by where it is plugged in.
                    String at = location(d.getDescriptor());
                    if (at == null) throw new IllegalStateException("its place is unknown");
                    input().getClass().getMethod("addUniqueIdAssociation", String.class, String.class).invoke(input(), at, screen);
                }
                tied.add(d.getDescriptor());
                System.out.println(d.getName() + " plays on " + screen);
            } catch (Exception e) {
                System.out.println("Could not tie " + d.getName() + ": " + e);
            }
        }
    }

    private void untie(String descriptor) {
        if (direct != null) return;
        try {
            try {
                input().getClass().getMethod("removeUniqueIdAssociationByDescriptor", String.class).invoke(input(), descriptor);
            } catch (NoSuchMethodException e) {
                String at = location(descriptor);
                if (at != null) input().getClass().getMethod("removeUniqueIdAssociation", String.class).invoke(input(), at);
            }
        } catch (Exception e) {
            System.out.println("Could not untie a controller: " + e);
        }
    }

    /** Android tells apps a controller's descriptor, but its location only in this report. */
    private static String location(String descriptor) throws Exception {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("Descriptor: " + java.util.regex.Pattern.quote(descriptor)
                + "\\s+Location: (\\S[^\n]*)").matcher(dump("input"));
        return m.find() ? m.group(1).trim() : null;
    }

    /** Touches BORK's own display, never the phone's. */
    private void touch(int action, float x, float y) throws Exception {
        if (display == null) return;
        long now = SystemClock.uptimeMillis();
        if (action == MotionEvent.ACTION_DOWN) touchedAt = now;
        MotionEvent e = MotionEvent.obtain(touchedAt, now, action, x, y, 1, 1, 0, 1, 1, 0, 0);
        e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        inject(e);
        e.recycle();
    }

    /**
     * Up to Android 13, touching the phone takes the focus from the monitor. A key brings it back by itself, but stick
     * movements are dropped, so they are sent again after a key that does nothing.
     */
    private void steer(InputEvent e) throws Exception {
        if (e instanceof android.view.KeyEvent) {
            inject(e);
            return;
        }
        for (int i = 0; i < 3 && !inject(e, 1); i++) {
            inject(new android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_UNKNOWN));
        }
    }

    private void inject(InputEvent e) throws Exception {
        inject(e, 0);
    }

    /** @param mode 0 returns at once, 1 waits until Android knows whether a window gets the event */
    private boolean inject(InputEvent e, int mode) throws Exception {
        if (inject == null) {
            setDisplay = InputEvent.class.getMethod("setDisplayId", int.class);
            inject = input().getClass().getMethod("injectInputEvent", InputEvent.class, int.class);
        }
        setDisplay.invoke(e, display.getDisplay().getDisplayId());
        return (boolean) inject.invoke(input, e, mode);
    }

    /** Must never print the text: it can be a password. */
    private void type(String s) throws Exception {
        if (display == null || s == null) return;
        android.view.KeyCharacterMap keys = android.view.KeyCharacterMap.load(android.view.KeyCharacterMap.VIRTUAL_KEYBOARD);
        for (int i = 0, next; i < s.length(); i = next) {
            next = s.offsetByCodePoints(i, 1);
            String one = s.substring(i, next);
            android.view.KeyEvent[] events = keys.getEvents(one.toCharArray());
            long now = SystemClock.uptimeMillis();
            // No key makes this character, so it is sent as text.
            if (events == null) inject(new android.view.KeyEvent(now, one, android.view.KeyCharacterMap.VIRTUAL_KEYBOARD, 0));
            else for (android.view.KeyEvent e : events) {
                android.view.KeyEvent timed = android.view.KeyEvent.changeTimeRepeat(e, now, 0);
                timed.setSource(InputDevice.SOURCE_KEYBOARD);
                inject(timed);
            }
        }
    }

    private void press(int code) throws Exception {
        if (display == null) return;
        long now = SystemClock.uptimeMillis();
        for (int action = android.view.KeyEvent.ACTION_DOWN; action <= android.view.KeyEvent.ACTION_UP; action++) {
            inject(new android.view.KeyEvent(now, now, action, code, 0, 0,
                    android.view.KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD));
        }
    }

    private synchronized void release() {
        for (String descriptor : tied) untie(descriptor);
        tied.clear();
        if (pad != null) pad.close();
        pad = null;
        rate.restore();
        held = 0;
        phoneRate.restore();
        if (awake != null) awake.release();
        awake = null;
        if (display != null) display.release();
        display = null;
    }

    private static final class ShellContext extends ContextWrapper {
        ShellContext(Context base) { super(base); }
        @Override public String getPackageName() { return "com.android.shell"; }
        @Override public String getOpPackageName() { return "com.android.shell"; }
        @Override public Context getApplicationContext() { return this; }
        @Override public AttributionSource getAttributionSource() {
            return new AttributionSource.Builder(SHELL_UID).setPackageName("com.android.shell").build();
        }
    }
}
