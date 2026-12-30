package dev.bork.hub;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.hardware.input.InputManager;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.InputDevice;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Wi-Fi with its name, battery, and a pill for each earbud set or controller, kept up to date while the
 * monitor's home is showing. Sizes are for a 1080-line screen.
 */
final class StatusIcons {
    private static final float RIGHT = 50, TOP = 41, HEIGHT = 72, DEVICE_HEIGHT = 60, GAP = 12;
    /** What the Wi-Fi and battery take up, for whatever shares the top of the screen. */
    static float width;
    private static final int MOST_DEVICES = 4;
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();

    static final class Device {
        final String name;
        final boolean controller;

        Device(String name, boolean controller) {
            this.name = name;
            this.controller = controller;
        }
    }

    private final Context context;
    private final Runnable changed;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private boolean charging, started;
    /** 0 is no Wi-Fi, 1 to 3 is the signal. */
    private int wifi;
    private String wifiName = "";
    private float battery = 1;
    private List<Device> devices = new ArrayList<>();

    private final BroadcastReceiver power = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            battery = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 100)
                    / (float) Math.max(1, i.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
            charging = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
            changed.run();
        }
    };
    private final ConnectivityManager.NetworkCallback network = new ConnectivityManager.NetworkCallback() {
        private Network named;

        @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities c) {
            int dbm = c.getSignalStrength();
            setWifi(dbm == NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED || dbm > -62 ? 3 : dbm > -74 ? 2 : 1);
            if (n.equals(named) && !wifiName.isEmpty()) return;
            named = n;
            readWifiName();
        }
        @Override public void onLost(Network n) {
            named = null;
            wifiName = "";
            setWifi(0);
        }
    };
    private final AudioDeviceCallback audio = new AudioDeviceCallback() {
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] d) { readDevices(); }
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] d) { readDevices(); }
    };
    private final InputManager.InputDeviceListener inputs = new InputManager.InputDeviceListener() {
        @Override public void onInputDeviceAdded(int id) { readDevices(); }
        @Override public void onInputDeviceRemoved(int id) { readDevices(); }
        @Override public void onInputDeviceChanged(int id) { readDevices(); }
    };

    StatusIcons(Context c, Runnable changed) {
        context = c;
        this.changed = changed;
        text.setTypeface(Plastic.font(c));
        text.setColor(Plastic.INK);
    }

    void start() {
        started = true;
        context.registerReceiver(power, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        context.getSystemService(ConnectivityManager.class).registerNetworkCallback(new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), network, main);
        context.getSystemService(AudioManager.class).registerAudioDeviceCallback(audio, main);
        context.getSystemService(InputManager.class).registerInputDeviceListener(inputs, main);
        readDevices();
    }

    void stop() {
        started = false;
        context.unregisterReceiver(power);
        context.getSystemService(ConnectivityManager.class).unregisterNetworkCallback(network);
        context.getSystemService(AudioManager.class).unregisterAudioDeviceCallback(audio);
        context.getSystemService(InputManager.class).unregisterInputDeviceListener(inputs);
        wifi = 0;
        wifiName = "";
    }

    /** Android tells apps the network's name only with the location permission, so the helper asks. */
    private void readWifiName() {
        WORK.execute(() -> {
            String name = Link.wifiName();
            main.post(() -> {
                if (!started || name == null || name.equals(wifiName)) return;
                wifiName = name;
                changed.run();
            });
        });
    }

    private void setWifi(int level) {
        wifi = level;
        changed.run();
    }

    private void readDevices() {
        Map<String, Device> found = new LinkedHashMap<>();
        for (AudioDeviceInfo d : context.getSystemService(AudioManager.class).getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            int type = d.getType();
            boolean wireless = type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                    || type == AudioDeviceInfo.TYPE_HEARING_AID || Build.VERSION.SDK_INT >= 31
                    && (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER);
            if (!wireless) continue;
            String name = d.getProductName() == null ? "" : d.getProductName().toString().trim();
            if (name.isEmpty() || name.equals(Build.MODEL)) name = "Earbuds";
            found.put(name, new Device(name, false));
        }
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            // BORK's own on-screen gamepad isn't something you connected.
            if (d == null || d.isVirtual() || VirtualPad.NAME.equals(d.getName())
                    || !d.supportsSource(InputDevice.SOURCE_GAMEPAD)) continue;
            found.put(d.getName(), new Device(d.getName(), true));
        }
        devices = new ArrayList<>(found.values());
        if (devices.size() > MOST_DEVICES) devices = devices.subList(0, MOST_DEVICES);
        changed.run();
    }

    /** The plates behind the icons, first the status one, then one for each device. */
    List<RectF> panes(float width) {
        List<RectF> out = new ArrayList<>();
        text.setTextSize(26 * Plastic.FIT);
        float w = 28 + 44 + 20 + 84 + 26 + (wifiLabel().isEmpty() ? 0 : text.measureText(wifiLabel()) + 16);
        StatusIcons.width = w;
        out.add(new RectF(width - RIGHT - w, TOP, width - RIGHT, TOP + HEIGHT));
        float y = TOP + HEIGHT + GAP;
        for (Device d : devices) {
            text.setTextSize(23 * Plastic.FIT);
            w = 24 + 40 + 14 + text.measureText(short_(d.name)) + 26;
            out.add(new RectF(width - RIGHT - w, y, width - RIGHT, y + DEVICE_HEIGHT));
            y += DEVICE_HEIGHT + GAP;
        }
        return out;
    }

    private String wifiLabel() {
        text.setTextSize(26 * Plastic.FIT);
        return wifi == 0 ? "No Wi-Fi" : short_(wifiName);
    }

    private String short_(String s) { return TextUtils.ellipsize(s, text, 520, TextUtils.TruncateAt.END).toString(); }

    void draw(Canvas c, List<RectF> panes) {
        RectF status = panes.get(0);
        float y = status.centerY(), x = status.right - 26 - 84;
        drawBattery(c, x, y);
        x -= 20 + 22;
        drawWifi(c, x, y + 15);
        text.setTextSize(26 * Plastic.FIT);
        c.drawText(wifiLabel(), status.left + 28, y + 10, text);
        for (int i = 0; i < devices.size() && i + 1 < panes.size(); i++) {
            RectF p = panes.get(i + 1);
            Device d = devices.get(i);
            if (d.controller) drawController(c, p.left + 44, p.centerY());
            else drawEarbuds(c, p.left + 44, p.centerY());
            text.setTextSize(23 * Plastic.FIT);
            c.drawText(short_(d.name), p.left + 78, p.centerY() + 9, text);
        }
    }

    private void drawWifi(Canvas c, float x, float y) {
        paint.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 1; i <= 3; i++) {
            paint.setColor(i <= wifi ? Plastic.INK : 0x4038325A);
            if (i == 1) {
                paint.setStyle(Paint.Style.FILL);
                c.drawCircle(x, y - 2, 4.5f, paint);
                continue;
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(5.5f);
            float r = (i - 1) * 12.5f + 1;
            c.drawArc(x - r, y - 2 - r, x + r, y - 2 + r, 225, 90, false, paint);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawBattery(Canvas c, float x, float y) {
        Path body = new Path();
        box.set(x, y - 19, x + 77, y + 19);
        body.addRoundRect(box, 11, 11, Path.Direction.CW);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xD9FFFFFF);
        c.drawPath(body, paint);
        c.save();
        c.clipPath(body);
        paint.setColor((charging ? Plastic.MINT : battery <= .15f ? Plastic.CARNATION : Plastic.LAVENDER).mid);
        c.drawRect(x, y - 19, x + 77 * Math.max(.06f, battery), y + 19, paint);
        c.restore();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3);
        paint.setColor(Plastic.INK);
        box.inset(1.5f, 1.5f);
        c.drawRoundRect(box, 10, 10, paint);
        paint.setStyle(Paint.Style.FILL);
        c.drawRoundRect(x + 79, y - 7, x + 84, y + 7, 2.5f, 2.5f, paint);
        text.setTextSize(20 * Plastic.FIT);
        String s = Math.round(battery * 100) + "%";
        c.drawText(s, x + 39.500f - text.measureText(s) / 2, y + 7, text);
    }

    private void drawController(Canvas c, float x, float y) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Plastic.INK);
        Path p = new Path();
        p.moveTo(x - 11, y - 12);
        p.lineTo(x + 11, y - 12);
        p.cubicTo(x + 19, y - 12, x + 21, y + 4, x + 20, y + 10);
        p.cubicTo(x + 19, y + 16, x + 13, y + 15, x + 8, y + 7);
        p.lineTo(x - 8, y + 7);
        p.cubicTo(x - 13, y + 15, x - 19, y + 16, x - 20, y + 10);
        p.cubicTo(x - 21, y + 4, x - 19, y - 12, x - 11, y - 12);
        p.close();
        c.drawPath(p, paint);
        paint.setColor(Plastic.LAVENDER.light);
        c.drawRect(x - 14, y - 4.5f, x - 4, y - 1.500f, paint);
        c.drawRect(x - 10.5f, y - 8, x - 7.5f, y + 2, paint);
        paint.setColor(Plastic.CARNATION.light);
        c.drawCircle(x + 7, y - .5f, 2.6f, paint);
        c.drawCircle(x + 12, y - 5.5f, 2.6f, paint);
    }

    private void drawEarbuds(Canvas c, float x, float y) {
        paint.setStyle(Paint.Style.FILL);
        for (int side : new int[] {-1, 1}) {
            paint.setColor(Plastic.INK);
            c.drawCircle(x + side * 9, y - 6, 8, paint);
            box.set(x + side * 6 - 3, y - 6, x + side * 6 + 3, y + 15);
            c.drawRoundRect(box, 3, 3, paint);
            paint.setColor(side < 0 ? Plastic.LAVENDER.light : Plastic.CARNATION.light);
            c.drawCircle(x + side * 11, y - 7, 3, paint);
        }
    }
}
