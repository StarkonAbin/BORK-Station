package dev.bork.hub;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayDeque;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * How the phone is coping with the game on the monitor, updated every second. Made of the same plastic as
 * the gamepad. The simple version leaves out the charts and makes the numbers larger.
 */
public final class PerformanceActivity extends Activity {
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static final long MINUTE = 60_000;

    /** The frame rate of the game that is running. Kept while BORK runs, so leaving this screen loses nothing. */
    private static final class Session {
        private static String game;
        private static float highest;
        /** When, and how many. */
        private static final ArrayDeque<float[]> FPS = new ArrayDeque<>();
        private static final long START = SystemClock.elapsedRealtime();

        static float now() { return SystemClock.elapsedRealtime() - START; }

        static void add(String app, float fps) {
            if (!app.equals(game)) {
                game = app;
                highest = 0;
                FPS.clear();
            }
            highest = Math.max(highest, fps);
            FPS.add(new float[] {now(), fps});
            while (FPS.peek()[0] < now() - MINUTE - 2000) FPS.poll();
        }
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable next = this::update;
    private Panel cpu, gpu, fps, batteryTemp, ram;
    private Piece battery;
    private boolean started, simple;

    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(base);
        Ui.enlarge(this, base);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setDecorFitsSystemWindows(false);
        simple = Monitor.prefs(this).getBoolean("simplePerformance", false);
        cpu = new Panel(this, "CPU Clock", "Temp", Plastic.CARNATION);
        gpu = new Panel(this, "GPU Clock", "Temp", Plastic.TOPAZ);
        fps = new Panel(this, "FPS", "1% Lows", Plastic.LAVENDER);
        batteryTemp = new Panel(this, "Battery Temp", null, Plastic.MINT);
        ram = new Panel(this, "RAM Usage", null, Plastic.WHITE);
        batteryTemp.toRight = ram.toRight = true;

        int gap = Ui.dp(this, 12), bar = Ui.dp(this, 42);
        LinearLayout left = new LinearLayout(this), right = new LinearLayout(this);
        left.setClipChildren(false);
        right.setClipChildren(false);
        right.setGravity(Gravity.END);
        left.addView(Ui.close(this, v -> finish()), new LinearLayout.LayoutParams(bar, bar));
        Piece toggle = new Piece(this, Plastic.WHITE);
        toggle.label = "Simple";
        toggle.setContentDescription("Simple version");
        toggle.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            simple = !simple;
            Monitor.prefs(this).edit().putBoolean("simplePerformance", simple).apply();
            applySimple(toggle);
        });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(this, 96), bar);
        p.leftMargin = gap;
        left.addView(toggle, p);
        battery = new Piece(this, Plastic.WHITE);
        right.addView(battery, new LinearLayout.LayoutParams(Ui.dp(this, 128), bar));
        TextView title = Ui.title(this, "Performance Monitor", 17);
        title.setGravity(Gravity.CENTER);
        title.setSingleLine();

        LinearLayout header = row(gap, left, title, right), panels = row(gap, column(gap, cpu, gpu), withMover(fps), column(gap, batteryTemp, ram));
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        open(page);
        page.addView(header, new LinearLayout.LayoutParams(-1, bar));
        p = new LinearLayout.LayoutParams(-1, 0, 1);
        p.topMargin = gap;
        page.addView(panels, p);

        FrameLayout root = new FrameLayout(this);
        root.addView(new Ui.Backdrop(this));
        root.addView(page);
        int edge = Ui.dp(this, 18);
        // The backdrop runs behind the camera, and the panels stay clear of it.
        page.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            page.setPadding(bars.left + edge, bars.top + Ui.dp(this, 16), bars.right + edge, bars.bottom + Ui.dp(this, 10));
            return insets;
        });
        setContentView(root);
        Ui.hideTopBar(getWindow());
        applySimple(toggle);
    }

    /** The frame rate's panel, with the button for the counter on the monitor at the bottom of its display. */
    private View withMover(Panel panel) {
        CounterMover mover = new CounterMover(this, BorkService::placeCounter,
                () -> Toast.makeText(this, "Take over a monitor with BORK first", Toast.LENGTH_SHORT).show());
        mover.possible = () -> BorkService.screen != null;
        int height = Ui.dp(this, 34), side = Ui.dp(this, 20), bottom = Ui.dp(this, 19);
        panel.foot = height + Ui.dp(this, 15);
        FrameLayout out = new FrameLayout(this);
        open(out);
        out.addView(panel);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-1, height, Gravity.BOTTOM);
        p.setMargins(side, 0, side, bottom);
        out.addView(mover, p);
        return out;
    }

    private void applySimple(Piece toggle) {
        toggle.on = simple;
        toggle.setStateDescription(simple ? "On" : "Off");
        toggle.invalidate();
        for (Panel p : new Panel[] {cpu, gpu, fps, batteryTemp, ram}) {
            p.simple = simple;
            p.invalidate();
        }
    }

    /** Shadows fall outside the pieces that cast them. */
    private static void open(ViewGroup g) {
        g.setClipChildren(false);
        g.setClipToPadding(false);
    }

    private LinearLayout row(int gap, View... columns) {
        LinearLayout out = new LinearLayout(this);
        open(out);
        for (View v : columns) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1);
            if (out.getChildCount() > 0) p.leftMargin = gap;
            out.addView(v, p);
        }
        return out;
    }

    private LinearLayout column(int gap, View top, View bottom) {
        LinearLayout out = new LinearLayout(this);
        out.setOrientation(LinearLayout.VERTICAL);
        open(out);
        out.addView(top, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, 0, 1);
        p.topMargin = gap;
        out.addView(bottom, p);
        return out;
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) Ui.hideTopBar(getWindow());
    }

    @Override protected void onStart() {
        super.onStart();
        started = true;
        update();
    }

    @Override protected void onStop() {
        started = false;
        main.removeCallbacks(next);
        super.onStop();
    }

    private void update() {
        WORK.execute(() -> {
            Bundle b = Link.stats(true);
            main.post(() -> {
                if (!started) return;
                show(b == null ? new Bundle() : b, b != null);
                main.removeCallbacks(next);
                main.postDelayed(next, 1000);
            });
        });
    }

    private void show(Bundle b, boolean helper) {
        String off = helper ? "" : "Helper is off";
        long hz = b.getLong("cpu");
        cpu.value(hz == 0 ? null : number(hz / 1e9, 2), "GHz", b.containsKey("cpuLoad") ? b.getInt("cpuLoad") + "% busy" : off);
        cpu.second(degrees(b.getFloat("cpuTemp")), "°C");
        cpu.bar(hz, 0, Math.max(hz, b.getLong("cpuMax")));
        hz = b.getLong("gpu");
        gpu.value(hz == 0 ? null : String.valueOf(Math.round(hz / 1e6)), "MHz",
                b.containsKey("gpuLoad") ? b.getInt("gpuLoad") + "% busy" : off);
        gpu.second(degrees(b.getFloat("gpuTemp")), "°C");
        gpu.bar(hz, 0, 1.2e9f);

        boolean playing = b.containsKey("fps");
        float now = b.getFloat("fps"), low = b.getFloat("low");
        if (playing) Session.add(b.getString("game"), now);
        fps.value(playing ? String.valueOf(Math.round(now)) : null, "",
                playing ? label(b.getString("game")) : helper ? "No game drawing" : off);
        fps.second(low > 0 ? String.valueOf(Math.round(low)) : null, "");
        fps.invalidate();

        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        getSystemService(ActivityManager.class).getMemoryInfo(m);
        long used = m.totalMem - m.availMem;
        ram.value(number(used / 1073741824.0, 1), "GB", Math.round(100f * used / m.totalMem) + "% of "
                + number(m.totalMem / 1073741824.0, 1) + " GB");
        ram.bar(used, 0, m.totalMem);

        Intent i = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (i == null) return;
        int level = 100 * i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) / Math.max(1, i.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
        battery.label = "Battery " + level + "%";
        battery.setContentDescription(battery.label);
        battery.invalidate();
        float temp = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f;
        batteryTemp.value(temp == 0 ? null : number(temp, 1), "°C", "");
        batteryTemp.bar(temp, 15, 50);
    }

    private static String degrees(float t) { return t == 0 ? null : number(t, 0); }

    private static String number(double v, int decimals) { return String.format(Locale.US, "%." + decimals + "f", v); }

    private String label(String app) {
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(app, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    /** A button or name plate. One that is switched on stays pressed in, and is mint. */
    private static final class Piece extends View {
        private final Plastic plastic = new Plastic();
        private final Plastic.Tone tone;
        private String label = "";
        private boolean on;

        Piece(Context c, Plastic.Tone tone) {
            super(c);
            this.tone = tone;
        }

        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            boolean down = isPressed() || on;
            RectF r = new RectF(h * .03f, h * .05f, w - h * .03f, h * .92f);
            if (down) r.offset(0, h * .04f);
            plastic.slab(c, r, h * .38f, down ? Plastic.MINT : tone, h * .08f, !down);
            plastic.label(c, Plastic.font(getContext()), label, r.centerX(), r.centerY(), h * .3f, Plastic.INK);
        }
    }

    /** A plastic case with a display in it. */
    private static final class Panel extends View {
        private static final int BARS = 30, STEPS = 8;
        private final Plastic plastic = new Plastic();
        private final String name, secondName;
        private final Plastic.Tone tone;
        private final android.graphics.Typeface small, large;
        private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        private final ArrayDeque<Float> history = new ArrayDeque<>();
        private String value, unit = "", detail = "", second, secondUnit = "";
        private float from, to = 1;
        private boolean simple, toRight;
        /** Room at the bottom for something else. */
        private int foot;

        Panel(Context c, String name, String secondName, Plastic.Tone tone) {
            super(c);
            this.name = name;
            this.secondName = secondName;
            this.tone = tone;
            small = Plastic.font(c);
            large = Plastic.titleFont(c);
        }

        void value(String value, String unit, String detail) {
            this.value = value;
            this.unit = unit;
            this.detail = detail;
            describe();
        }

        void second(String value, String unit) {
            second = value;
            secondUnit = unit;
            describe();
        }

        private void describe() {
            setContentDescription(name + " " + (value == null ? "unknown" : value + " " + unit) + ", " + detail
                    + (secondName == null ? "" : ", " + secondName + " " + (second == null ? "unknown" : second + " " + secondUnit)));
        }

        void bar(float now, float from, float to) {
            this.from = from;
            this.to = Math.max(Math.max(to, now), this.to);
            history.add(Math.max(from, now));
            if (history.size() > BARS) history.poll();
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            float dp = Ui.dp(getContext(), 1);
            box.set(0, 0, getWidth(), getHeight());
            plastic.casing(c, box, dp, tone);
            box.inset(13 * dp, 11 * dp);
            box.bottom -= foot;
            if (this.secondName != null && secondUnit.isEmpty()) drawFrames(c, dp);
            else drawReading(c, dp);
        }

        private void drawReading(Canvas c, float dp) {
            // The sizes suit a display of this height, and shrink with it.
            float s = Math.min(1.35f * dp, box.height() / (simple ? 92 : 104)), y = box.top;
            float big = simple ? 37 : 28;
            if (simple) y = box.centerY() - 36 * s;
            float side = toRight ? box.right : box.left;
            write(c, name, side, y + 9 * s, 11 * s, Plastic.SOFT, toRight);
            y += (simple ? 22 : 17) * s + big * .66f * s;
            String shown = value == null ? "-" : value;
            if (toRight) {
                float at = value == null ? side : side - 5 * s - write(c, unit, side, y, 12 * s, tone.mid, true);
                number(c, shown, at, y, big * s, Plastic.TEXT, true);
            } else {
                float at = side + number(c, shown, side, y, big * s, Plastic.TEXT, false);
                if (value != null) write(c, unit, at + 5 * s, y, 12 * s, tone.mid, false);
            }
            write(c, detail, side, y + 17 * s, 10 * s, Plastic.SOFT, toRight);
            if (secondName != null) {
                float at = box.right - (second == null ? 0 : 5 * s + write(c, secondUnit, box.right, y, 12 * s, tone.mid, true));
                number(c, second == null ? "-" : second, at, y, big * s, Plastic.TEXT, true);
                write(c, secondName, box.right, (simple ? box.centerY() - 36 * s : box.top) + 9 * s, 11 * s, Plastic.SOFT, true);
            }
            if (!simple) drawBars(c, y + 26 * s, dp);
        }

        private void drawBars(Canvas c, float top, float dp) {
            float step = box.width() / BARS, block = (box.bottom - top) / STEPS;
            if (block < 1) return;
            int i = BARS - history.size();
            for (float v : history) {
                int blocks = Math.max(1, Math.min(STEPS, Math.round(STEPS * (v - from) / (to - from))));
                paint.setColor(i == BARS - 1 ? tone.light : tone.mid);
                c.drawRect(box.left + i * step, box.bottom - blocks * block, box.left + (i + 1) * step - dp, box.bottom, paint);
                i++;
            }
        }

        private void drawFrames(Canvas c, float dp) {
            float s = Math.min(1.2f * dp, box.height() / 235);
            String shown = value == null ? "-" : value, lows = second == null ? "-" : second;
            if (simple) {
                float x = box.centerX(), y = box.centerY() - 92 * s;
                center(c, name, x, y, 13 * s, Plastic.SOFT);
                centerNumber(c, shown, x, y + 76 * s, 80 * s, Plastic.MINT.mid);
                center(c, detail, x, y + 100 * s, 11 * s, Plastic.SOFT);
                center(c, secondName, x, y + 138 * s, 13 * s, Plastic.SOFT);
                centerNumber(c, lows, x, y + 180 * s, 46 * s, Plastic.TEXT);
                return;
            }
            float y = box.top + 9 * s;
            write(c, name, box.left, y, 11 * s, Plastic.SOFT, false);
            write(c, secondName, box.right, y, 11 * s, Plastic.SOFT, true);
            y += 44 * s;
            number(c, shown, box.left, y, 38 * s, Plastic.MINT.mid, false);
            number(c, lows, box.right, y, 38 * s, Plastic.TEXT, true);
            write(c, detail, box.left, y + 18 * s, 10 * s, Plastic.SOFT, false);
            drawLine(c, y + 46 * s, box.bottom - 15 * s, s);
        }

        /** The last minute. The top is the highest frame rate since the game started. */
        private void drawLine(Canvas c, float top, float bottom, float s) {
            write(c, Session.highest == 0 ? "Highest" : "Highest " + Math.round(Session.highest), box.left, top - 6 * s, 10 * s, Plastic.MINT.mid, false);
            write(c, "1 minute ago", box.left, box.bottom, 9 * s, Plastic.SOFT, false);
            write(c, "Now", box.right, box.bottom, 9 * s, Plastic.SOFT, true);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(s);
            paint.setColor(0x40FFFFFF);
            c.drawLine(box.left, bottom, box.right, bottom, paint);
            paint.setPathEffect(new DashPathEffect(new float[] {5 * s, 4 * s}, 0));
            c.drawLine(box.left, top, box.right, top, paint);
            paint.setPathEffect(null);
            if (Session.highest > 0) {
                Path line = new Path();
                float before = Float.NEGATIVE_INFINITY, now = Session.now();
                for (float[] f : Session.FPS) {
                    float x = box.right - (now - f[0]) / MINUTE * box.width(), y = bottom - f[1] / Session.highest * (bottom - top);
                    // Nothing was read during a gap, so don't draw across it.
                    if (f[0] - before > 3000) line.moveTo(x, y);
                    else line.lineTo(x, y);
                    before = f[0];
                }
                c.save();
                c.clipRect(box.left, top - 3 * s, box.right, bottom + 3 * s);
                paint.setStrokeWidth(2.4f * s);
                paint.setStrokeJoin(Paint.Join.ROUND);
                paint.setColor(Plastic.MINT.mid);
                c.drawPath(line, paint);
                c.restore();
            }
            paint.setStyle(Paint.Style.FILL);
        }

        private void center(Canvas c, String t, float x, float y, float size, int color) {
            text.setTypeface(small);
            text.setTextSize(size * Plastic.FIT);
            write(c, t, x - Math.min(box.width(), text.measureText(t)) / 2, y, size, color, false);
        }

        private void centerNumber(Canvas c, String t, float x, float y, float size, int color) {
            text.setTypeface(large);
            text.setTextSize(size);
            number(c, t, x - Math.min(box.width(), text.measureText(t)) / 2, y, size, color, false);
        }

        private float write(Canvas c, String t, float x, float y, float size, int color, boolean fromRight) {
            return draw(c, small, t, x, y, size * Plastic.FIT, color, fromRight);
        }

        private float number(Canvas c, String t, float x, float y, float size, int color, boolean fromRight) {
            return draw(c, large, t, x, y, size, color, fromRight);
        }

        private float draw(Canvas c, android.graphics.Typeface font, String t, float x, float y, float size, int color, boolean fromRight) {
            text.setTypeface(font);
            text.setTextSize(size);
            text.setColor(color);
            String fits = TextUtils.ellipsize(t, text, box.width(), TextUtils.TruncateAt.END).toString();
            float w = text.measureText(fits);
            c.drawText(fits, fromRight ? x - w : x, y, text);
            return w;
        }
    }
}
