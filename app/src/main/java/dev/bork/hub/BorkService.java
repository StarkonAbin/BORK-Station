package dev.bork.hub;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

/**
 * Runs while BORK is on. When a monitor appears it opens the console home there, and it keeps the
 * monitor in the wanted video mode whichever app is showing.
 *
 * Android takes the video mode from the windows visible on a display, topmost first. An invisible
 * one-pixel window above every app is therefore enough to hold the resolution.
 */
public final class BorkService extends Service implements DisplayManager.DisplayListener {
    static final String STOP = "dev.bork.hub.STOP";
    static final String HOME = "dev.bork.hub.HOME";
    private static final String CHANNEL = "monitor", ASK_CHANNEL = "ask";
    private static final int ASK_ID = 2, PAIR_ID = 3;
    static final String PAIR = "dev.bork.hub.PAIR";
    private static final String CODE = "dev.bork.hub.CODE";
    private HelperStarter starter;
    private int pairingPort;
    /** What the last attempt to start the helper said, for the phone screen. */
    static HelperStarter.Result helperResult;
    static boolean startingHelper;

    static boolean running;
    static boolean appChosen;
    /** Set while the monitor shows the helper's virtual display. */
    static VirtualScreen screen;
    /** The user said yes for the monitor that is connected now. */
    private static boolean approved;

    private DisplayManager displays;
    private int displayId = Display.INVALID_DISPLAY;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = this::tick;
    private final Runnable forget = this::forget;
    private int ticks, pinFailures;
    private long pinnedAt;
    private WindowManager pinWindows;
    private View pin;
    private WindowManager.LayoutParams pinParams;

    /** Turns BORK on, or makes it re-read the chosen resolution if it already is. */
    static void start(Context c) {
        c.startForegroundService(new Intent(c, BorkService.class));
    }

    @Override public void onCreate() {
        running = true;
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(
                new NotificationChannel(CHANNEL, "Monitor", NotificationManager.IMPORTANCE_LOW));
        nm.createNotificationChannel(new NotificationChannel(
                ASK_CHANNEL, "Ask to take over a monitor", NotificationManager.IMPORTANCE_HIGH));
        starter = new HelperStarter(this);
        Link.lost = () -> handler.post(this::helperLost);
        displays = getSystemService(DisplayManager.class);
        displays.registerDisplayListener(this, null);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        updateNotification();
        String action = intent == null ? null : intent.getAction();
        if (STOP.equals(action)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (PAIR.equals(action)) {
            starter.awaitPairing(port -> {
                pairingPort = port;
                askForCode("Type the 6-digit code from the screen");
            });
            return START_NOT_STICKY;
        }
        if (CODE.equals(action)) {
            Bundle typed = RemoteInput.getResultsFromIntent(intent);
            if (typed != null) pair(String.valueOf(typed.getCharSequence("code")).replaceAll("\\D", ""));
            return START_NOT_STICKY;
        }
        if (HOME.equals(action)) {
            approved = true;
            appChosen = false;
            if (screen != null) screen.home();
            getSystemService(NotificationManager.class).cancel(ASK_ID);
            takeOver();
        }
        if (!Link.isUp() && HelperStarter.hasPaired(this)) startHelper();
        sync();
        return START_NOT_STICKY;
    }

    private void startHelper() {
        if (startingHelper) return;
        startingHelper = true;
        starter.start(this::helperStarted);
    }

    /** The virtual display went with the helper. Show the phone's own picture until it is back. */
    private void helperLost() {
        if (!running || Link.isUp()) return;
        closeScreen();
        if (HelperStarter.hasPaired(this)) startHelper();
    }

    private void helperStarted(HelperStarter.Result r) {
        startingHelper = false;
        helperResult = r;
        // A monitor may have been waiting for it.
        if (running && r == HelperStarter.Result.STARTED && mayTakeOver(this) && screen == null) takeOver();
    }

    private void askForCode(String text) {
        PendingIntent reply = PendingIntent.getService(this, 0,
                new Intent(this, BorkService.class).setAction(CODE), PendingIntent.FLAG_MUTABLE);
        Notification n = new Notification.Builder(this, ASK_CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setColor(Plastic.LAVENDER.mid)
                .setContentTitle("Pair BORK with this phone")
                .setContentText(text)
                .addAction(new Notification.Action.Builder(null, "Enter code", reply)
                        .addRemoteInput(new RemoteInput.Builder("code").setLabel("6-digit code").build()).build())
                .build();
        getSystemService(NotificationManager.class).notify(PAIR_ID, n);
    }

    private void pair(String code) {
        if (code.length() != 6) {
            askForCode("The code has 6 digits. Try again.");
            return;
        }
        showPairing("Pairing…");
        starter.pair(pairingPort, code, r -> {
            helperStarted(r);
            switch (r) {
                case STARTED:
                    showPairing("Done. BORK can now start its helper by itself.");
                    break;
                case WRONG_CODE:
                    // Android closes the code after a wrong try, so wait for a new one.
                    showPairing("Wrong code. Tap Pair device with pairing code again for a new one.");
                    startService(new Intent(this, BorkService.class).setAction(PAIR));
                    break;
                default:
                    showPairing("That didn't work. Open BORK to try again.");
            }
        });
    }

    private void showPairing(String text) {
        getSystemService(NotificationManager.class).notify(PAIR_ID, new Notification.Builder(this, ASK_CHANNEL)
                .setSmallIcon(R.drawable.ic_stat).setColor(Plastic.LAVENDER.mid).setOnlyAlertOnce(true).setAutoCancel(true)
                .setContentTitle("Pair BORK with this phone").setContentText(text)
                .setContentIntent(PendingIntent.getActivity(this, 0,
                        new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
                .build());
    }

    /** Phones can refuse an app on the monitor without telling the app that asked. */
    static void checkLaunched(Context c, String label) {
        Context app = c.getApplicationContext();
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (!TvHomeActivity.resumed) return;
            Log.i("BORK", label + " did not open on the monitor");
            Toast.makeText(app, "The phone refused to open " + label + " on the monitor", Toast.LENGTH_LONG).show();
        }, 3000);
    }

    static boolean mayTakeOver(Context c) {
        return approved || Monitor.prefs(c).getBoolean("always", false);
    }

    private void sync() {
        Display d = Monitor.find(this);
        int id = d == null ? Display.INVALID_DISPLAY : d.getDisplayId();
        if (id != displayId) {
            Log.i("BORK", "Monitor " + displayId + " -> " + id
                    + (d == null ? "" : ", runs apps: " + Monitor.canRunApps(this, d)));
            // It was just switched in the settings, so an older choice in BORK no longer counts.
            if (d != null && Monitor.onlyInSettings(this)) Monitor.saveMode(this, d, null);
            boolean lostByPin = pin != null && SystemClock.elapsedRealtime() - pinnedAt < 5000;
            if (lostByPin) pinFailures++;
            unpin();
            closeScreen();
            displayId = id;
            appChosen = false;
            handler.removeCallbacks(forget);
            // The phone can replace the display while setting it up, so a short gap is not an unplug.
            if (d == null) handler.postDelayed(forget, 15000);
            else if (mayTakeOver(this)) takeOver();
            else if (!MainActivity.visible) ask(d);
        } else if (d != null && pin != null) {
            pin(d);
        } else if (d != null && screen != null && screen.isOutdated()) {
            closeScreen();
            takeOver();
        }
        updateNotification();
    }

    private void forget() {
        approved = false;
        pinFailures = 0;
        getSystemService(NotificationManager.class).cancel(ASK_ID);
    }

    private void ask(Display d) {
        Notification n = new Notification.Builder(this, ASK_CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setColor(Plastic.LAVENDER.mid)
                .setAutoCancel(true)
                .setContentTitle("Take over this monitor?")
                .setContentText("BORK replaces the phone's mirroring or desktop on " + Monitor.name(d))
                .setContentIntent(PendingIntent.getActivity(this, 0,
                        new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
                .addAction(action("Take over", HOME))
                .build();
        getSystemService(NotificationManager.class).notify(ASK_ID, n);
    }

    private void takeOver() {
        ticks = 40;
        handler.removeCallbacks(tick);
        tick();
    }

    /**
     * With the helper, cover the monitor with its virtual display. Without it, use the monitor directly
     * if the phone allows that: for 20 seconds keep home in front, because the phone's own desktop
     * launcher may open after it. The resolution is set last. Doing it while the phone is
     * still setting up the display made the display disappear.
     */
    private void tick() {
        Display d = Monitor.find(this);
        if (d == null || ticks-- <= 0) return;
        if (screen != null) return;
        if (Link.isUp() && Settings.canDrawOverlays(this)) {
            unpin();
            screen = VirtualScreen.show(this, d);
            if (screen != null) return;
        }
        if (!Monitor.canRunApps(this, d)) {
            Log.i("BORK", "Monitor takes no apps and the helper is not running");
            return;
        } else if (TvHomeActivity.resumed || appChosen) {
            if (ticks < 36 && pin == null) pin(d);
        } else {
            Monitor.showHome(this, d);
        }
        handler.postDelayed(tick, 500);
    }

    private void pin(Display d) {
        ModePicker.Mode mode = Monitor.wanted(this, d);
        if (mode == null || pinFailures >= 2 || !Settings.canDrawOverlays(this)) return;
        if (pin != null) {
            if (pinParams.preferredDisplayModeId == mode.id) return;
            pinParams.preferredDisplayModeId = mode.id;
            pinWindows.updateViewLayout(pin, pinParams);
            return;
        }
        int type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(1, 1, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        p.preferredDisplayModeId = mode.id;
        p.setTitle("BORK resolution");
        try {
            Context onMonitor = createDisplayContext(d).createWindowContext(type, null);
            WindowManager wm = onMonitor.getSystemService(WindowManager.class);
            View v = new View(onMonitor);
            wm.addView(v, p);
            pinWindows = wm;
            pinParams = p;
            pin = v;
            pinnedAt = SystemClock.elapsedRealtime();
            Log.i("BORK", "Holding " + mode.label());
        } catch (RuntimeException e) {
            Log.w("BORK", "Could not hold the resolution", e);
        }
    }

    /** Call it on the main thread. See FpsCounter.setPlace. */
    static void placeCounter(float place) {
        if (screen != null) screen.counter.setPlace(place);
    }

    static void alignCounter() {
        if (screen != null) screen.counter.align(true);
    }

    private void closeScreen() {
        if (screen != null) screen.close();
        screen = null;
    }

    private void unpin() {
        if (pin == null) return;
        try {
            pinWindows.removeViewImmediate(pin);
        } catch (RuntimeException ignored) {
            // The monitor was unplugged and took the window with it.
        }
        pin = null;
    }

    private void updateNotification() {
        Display d = Monitor.find(this);
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setColor(Plastic.LAVENDER.mid)
                .setOngoing(true)
                .setContentIntent(open)
                .setContentTitle(d == null ? "Waiting for a monitor" : "Playing on " + Monitor.name(d))
                .setContentText(d == null ? "Plug in HDMI to start" : Monitor.current(d).label());
        if (d != null) n.addAction(action("Monitor home", HOME));
        n.addAction(action("Turn off", STOP));
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(1, n.build());
        }
    }

    private Notification.Action action(String label, String action) {
        PendingIntent p = PendingIntent.getService(this, 0,
                new Intent(this, BorkService.class).setAction(action), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(null, label, p).build();
    }

    @Override public void onDisplayAdded(int id) { sync(); }
    @Override public void onDisplayRemoved(int id) { sync(); }

    @Override public void onDisplayChanged(int id) {
        if (id != displayId) return;
        updateNotification();
        // Some phones turn mirroring off without replacing the display.
        Display d = Monitor.find(this);
        if (d != null && pin == null && !appChosen && !TvHomeActivity.resumed && ticks <= 0
                && mayTakeOver(this) && Monitor.canRunApps(this, d)) takeOver();
    }

    @Override public void onDestroy() {
        running = startingHelper = false;
        Link.lost = null;
        starter.stopAwaiting();
        displays.unregisterDisplayListener(this);
        handler.removeCallbacksAndMessages(null);
        forget();
        unpin();
        closeScreen();
        // With nothing of ours left on the monitor, Android goes back to mirroring the phone.
        TvHomeActivity.close();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
