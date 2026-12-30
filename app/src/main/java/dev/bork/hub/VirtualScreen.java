package dev.bork.hub;

import android.content.ComponentName;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.widget.FrameLayout;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Display;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.WindowManager;
import android.widget.Toast;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Covers the monitor with a full-screen window that shows the helper's virtual display. Apps run on
 * that display, so the phone's own rules for the monitor (mirroring only, no games) don't apply.
 */
final class VirtualScreen implements SurfaceHolder.Callback {
    private static final int SETTLE_MS = 1500, HOLD_MS = 3000, LAUNCHER_MS = 500, MAX_CURTAINS = 3;
    private static final ExecutorService CALLS = Executors.newSingleThreadExecutor();

    private final Context context;
    private final WindowManager windows;
    private final WindowManager.LayoutParams params;
    private final FrameLayout view;
    private final SurfaceView surface;
    private final Pointer pointer;
    final FpsCounter counter;
    private final Display monitor;
    private final Handler main = new Handler(Looper.getMainLooper());
    private ModePicker.Mode wanted, mode;
    private boolean settled, asked;
    private int curtains;
    private volatile boolean closed;
    private int width, height;
    volatile int displayId = -1;

    /**
     * The type of window that Android's Presentation class uses. Permission questions and some login pages hide
     * overlays, and the monitor would go black with them, but this type stays.
     */
    private static final int TYPE_PRESENTATION = 2037;

    static VirtualScreen show(Context c, Display d) {
        for (int type : new int[] {TYPE_PRESENTATION, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY}) {
            try {
                return new VirtualScreen(c, d, type);
            } catch (RuntimeException e) {
                Log.w("BORK", "Could not cover the monitor with window type " + type, e);
            }
        }
        return null;
    }

    private VirtualScreen(Context c, Display d, int type) {
        context = c;
        monitor = d;
        Context onMonitor = c.createDisplayContext(d).createWindowContext(type, null);
        windows = onMonitor.getSystemService(WindowManager.class);
        // Touchable on purpose: Android makes untouchable overlays 20% transparent.
        params = new WindowManager.LayoutParams(-1, -1, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        params.setFitInsetsTypes(0);
        params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        params.setTitle("BORK screen");
        wanted = mode = Monitor.wanted(c, d);
        if (mode != null) params.preferredDisplayModeId = mode.id;
        surface = new SurfaceView(onMonitor);
        surface.getHolder().addCallback(this);
        pointer = new Pointer(onMonitor);
        view = new FrameLayout(onMonitor);
        view.addView(surface);
        counter = new FpsCounter(onMonitor);
        view.addView(counter, new FrameLayout.LayoutParams(-2, -2));
        view.addView(pointer);
        windows.addView(view, params);
        main.postDelayed(this::settle, SETTLE_MS);
    }

    /**
     * A phone can ignore the mode a window asks for, so the helper sets it. If the monitor or the adapter
     * won't take it, the next slower one is tried. The virtual display starts once the mode is final.
     */
    private void settle() {
        if (closed) return;
        ModePicker.Mode now = Monitor.current(monitor);
        if (mode != null && !mode.key().equals(now.key())) {
            if (asked) mode = ModePicker.slower(Monitor.modes(monitor), mode);
            if (mode != null) {
                asked = true;
                ModePicker.Mode m = mode;
                params.preferredDisplayModeId = m.id;
                windows.updateViewLayout(view, params);
                CALLS.execute(() -> {
                    if (!closed) Link.setRate(monitor.getDisplayId(), m.width, m.height, m.hz);
                    main.postDelayed(this::settle, SETTLE_MS);
                });
                return;
            }
        }
        Log.i("BORK", "Monitor settled at " + now.label());
        CALLS.execute(() -> {
            if (closed) return;
            int state = Link.steady(monitor.getDisplayId(), now.hz);
            if (state != 0) Log.i("BORK", "The monitor's clock was stuck, repaired: " + (state == 1));
            main.post(() -> {
                if (closed) return;
                settled = true;
                attach();
                main.postDelayed(this::hold, HOLD_MS);
            });
        });
    }

    /** Something can still open in front of the curtain. A few tries only, so BORK never fights the phone over it. */
    private void keepCurtain() {
        if (closed || curtains >= MAX_CURTAINS || !monitor.isValid()) return;
        main.postDelayed(this::keepCurtain, HOLD_MS);
        // Everything is paused while the phone is locked.
        if (CurtainActivity.resumed || !context.getSystemService(android.os.PowerManager.class).isInteractive()
                || context.getSystemService(android.app.KeyguardManager.class).isKeyguardLocked()
                || !Monitor.canRunApps(context, monitor)) return;
        curtains++;
        Log.i("BORK", "The curtain was covered, opening it again");
        CALLS.execute(() -> {
            if (!closed) Link.curtain(monitor.getDisplayId());
        });
    }

    /** The phone can put the monitor back to 60 Hz, for example after its screen was off. Android
     *  doesn't tell apps when only the rate changes. */
    private void hold() {
        ModePicker.Mode m = mode;
        if (closed || m == null) return;
        main.postDelayed(this::hold, HOLD_MS);
        if (!monitor.isValid() || m.key().equals(Monitor.current(monitor).key())) return;
        CALLS.execute(() -> {
            if (closed) return;
            Log.i("BORK", "Back to " + m.label() + ": " + Link.setRate(monitor.getDisplayId(), m.width, m.height, m.hz));
            android.os.SystemClock.sleep(SETTLE_MS);
            if (!closed) Link.steady(monitor.getDisplayId(), m.hz);
        });
    }

    boolean isOutdated() {
        ModePicker.Mode m = Monitor.wanted(context, monitor);
        return m != null && wanted != null && !m.key().equals(wanted.key());
    }

    @Override public void surfaceCreated(SurfaceHolder h) {}

    @Override public void surfaceChanged(SurfaceHolder h, int format, int width, int height) {
        this.width = width;
        this.height = height;
        attach();
    }

    private void attach() {
        if (!settled || width == 0) return;
        int width = this.width, height = this.height;
        float hz = Monitor.current(monitor).hz;
        SurfaceHolder h = surface.getHolder();
        // A console-like size: 1080p at 240 dpi, scaled with the resolution.
        int dpi = Math.max(160, Math.min(width, height) * 240 / 1080);
        CALLS.execute(() -> {
            boolean first = displayId < 0;
            displayId = Link.create(h.getSurface(), width, height, dpi, hz);
            Log.i("BORK", "Virtual display " + displayId + " at " + width + "x" + height + ", " + hz + " Hz");
            if (!first || displayId < 0) return;
            if (Monitor.canRunApps(context, monitor)) {
                // Android opens the phone's launcher on the monitor whenever a display is added. The curtain has
                // to come after it, and before BORK's home, so that home ends up with the keys and buttons.
                android.os.SystemClock.sleep(LAUNCHER_MS);
                if (closed) return;
                Link.curtain(monitor.getDisplayId());
            }
            home();
            main.postDelayed(this::keepCurtain, HOLD_MS);
        });
    }

    @Override public void surfaceDestroyed(SurfaceHolder h) {}

    void home() {
        open(new ComponentName(context, TvHomeActivity.class), "BORK home");
    }

    void open(ComponentName app, String label) {
        CALLS.execute(() -> {
            String result = Link.open(app);
            boolean failed = result == null || result.contains("Error") || result.contains("Exception");
            Log.i("BORK", "Open " + label + ": " + String.valueOf(result).replace('\n', ' '));
            if (failed) main.post(() -> Toast.makeText(context,
                    "The phone refused to open " + label + " on the monitor", Toast.LENGTH_LONG).show());
            else if (result.contains(Helper.NO_INPUT)) main.post(() -> Toast.makeText(context,
                    "The phone blocks BORK's touchpad and keyboard. Turn on \"USB debugging (Security settings)\" in Developer options.",
                    Toast.LENGTH_LONG).show());
        });
    }

    /** Distances are fractions of the monitor's height, so the speed is the same at any resolution. */
    void movePointer(float dx, float dy) { pointer.move(dx, dy); }

    void touch(int action) {
        if (width == 0) return;
        pointer.show();
        Link.touch(action, pointer.x * width, pointer.y * height);
    }

    /** Drawn over the picture on the monitor, so it can't get in the way of the game's own touches. */
    private static final class Pointer extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Runnable fade = () -> animate().alpha(0).setDuration(300);
        /** Position from 0 to 1. */
        float x = .5f, y = .5f;

        Pointer(Context c) {
            super(c);
            setAlpha(0);
        }

        void move(float dx, float dy) {
            x = Math.max(0, Math.min(.999f, x + dx * getHeight() / Math.max(1, getWidth())));
            y = Math.max(0, Math.min(.999f, y + dy));
            show();
        }

        void show() {
            removeCallbacks(fade);
            animate().cancel();
            setAlpha(1);
            postDelayed(fade, 2500);
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            float r = getHeight() / 64f, px = x * getWidth(), py = y * getHeight();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x59FFFFFF);
            c.drawCircle(px, py, r, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(r * .34f);
            paint.setColor(0x66000000);
            c.drawCircle(px, py, r * 1.17f, paint);
            paint.setStrokeWidth(r * .2f);
            paint.setColor(0xFFFFFFFF);
            c.drawCircle(px, py, r, paint);
        }
    }

    void close() {
        closed = true;
        CurtainActivity.close();
        CALLS.execute(Link::release);
        try {
            windows.removeViewImmediate(view);
        } catch (RuntimeException ignored) {
            // The monitor was unplugged.
        }
    }
}
